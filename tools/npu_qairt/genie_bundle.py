#!/usr/bin/env python3
"""Flat Genie bundle for agent 4 (genie_config.json + ctx bin + lora-<role>.bin + tokenizer.json + host LUTs).
Config layout = SDK examples/Genie/configs/gemma4/gemma4-e2b-htp.json (QAIRT 2.52) with our ctx size, ctx-bin, LUT
encodings (qai-hub-models export_gemma4_embeddings) and the binary.lora block (llama3-3b-htp-loraV1 layout; lora-version 2 = LORA_ADAPTER_WEIGHT_ENABLE in Genie's LoraConfig.cpp,
i.e. adapter weights as ctx-bin sections; 1 = weights as graph inputs).
usage: genie_bundle.py <work> <out> <hf_ckpt> <layers> <ctx> <ctx_bin> <alpha_tensor> [role=bin ...]"""
import json, os, shutil, sys
from pathlib import Path

W, O, ck = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3]); L, CTX = int(sys.argv[4]), int(sys.argv[5])
ctxbin, alpha = Path(sys.argv[6]), sys.argv[7]; ads = dict(a.split("=", 1) for a in sys.argv[8:])
O.mkdir(parents=True, exist_ok=True)
ft = json.load(open(ck / "config.json")); ft = ft.get("text_config", ft)
from qai_hub_models.models.templates.gemma4.model import export_gemma4_embeddings
emb = export_gemma4_embeddings(ck, O, ft["hidden_size"], L, ft["hidden_size_per_layer_input"], perlayer_bitwidth=8)
print("LUTs:", json.dumps(emb)[:800])
# cut graph: keep only the first L layers' PLE columns (the export writes the full 35-layer table, run 47926529873)
import numpy as np
pe = emb["perlayer_embedding"]; pf = O / os.path.basename(str(pe["lut-path"])); nfull = ft["num_hidden_layers"] * ft["hidden_size_per_layer_input"]
bpe = 1 if pe.get("bw", 8) == 8 else 2
if pf.stat().st_size == 262144 * nfull * bpe and pe["size"] < nfull:
    a = np.memmap(pf, dtype=np.uint8 if bpe == 1 else np.uint16, mode="r", shape=(262144, nfull))
    np.ascontiguousarray(a[:, :pe["size"]]).tofile(str(pf) + ".cut"); del a; os.replace(str(pf) + ".cut", pf)
    print("PLE LUT cut to", pe["size"], "columns:", pf.stat().st_size)
shutil.copy(ctxbin, O / ctxbin.name)
for d in ctxbin.parent.glob("*_default_adapter.bin"): shutil.copy(d, O / d.name)   # written by the generator next to the sections
shutil.copy(ck / "tokenizer.json", O / "tokenizer.json")
from genie_lora import lora_block
sec = {}   # role -> its section files in the bundle: lora-<role>.bin (AR-128 graph), lora-<role>-2.bin (AR-1 graph) ...
for r, b in ads.items():
    sec[r] = [f"lora-{r}.bin" if i == 0 else f"lora-{r}-{i + 1}.bin" for i in range(len(b.split(",")))]
    for f, n in zip(b.split(","), sec[r]): shutil.copy(f, O / n)


def lut(e, key):
    e = e.get(key) or {}
    return {"version": 1, "type": "lut", "lut-path": "./" + os.path.basename(str(e.get("lut-path", ""))), "size": e.get("size"),
            "datatype": "ufixed16" if e.get("bw", 16) == 16 else "ufixed8", "quant-param": {"scale": e.get("scale"), "offset": e.get("offset")}}


cfg = {"dialog": {"version": 1, "type": "basic", "max-num-tokens": 500,
    "context": {"version": 1, "size": CTX, "n-vocab": 262144, "bos-token": 2, "eos-token": [1, 106], "pad-token": 0},
    "sampler": {"version": 1, "seed": 42, "temp": 0.8, "top-k": 40, "top-p": 0.95},
    "tokenizer": {"version": 1, "path": "tokenizer.json"},
    "engine": {"version": 1, "n-threads": 3,
        "backend": {"version": 1, "type": "QnnHtp", "QnnHtp": {"version": 1, "use-mmap": True, "spill-fill-bufsize": 0, "mmap-budget": 40,
            "poll": True, "cpu-mask": "0xe0", "kv-dim": 256, "allow-async-init": True, "enable-graph-switching": True}},
        "cache-groups": [{"version": 1, "prefix": "past_", "kv-dim": 512, "attention-mask-tensor-name": "attention_mask"},
                         {"version": 1, "prefix": "swa_", "kv-dim": 256, "attention-mask-tensor-name": "swa_attention_mask",
                          "longcontext": {"version": 1, "type": "sliding-window", "sliding-window": {"version": 1, "window-size": 512}}}],
        "model": {"version": 1, "type": "binary",
            "binary": {"version": 1, "ctx-bins": [ctxbin.name]},
            "positional-encoding": [{"type": "rope", "rope-dim": 256, "rope-theta": 1000000.0,
                                     "rope-scaling": {"rope-type": "proportional", "partial-rotary-factor": 0.25}},
                                    {"prefix": "swa_", "type": "rope", "rope-dim": 128, "rope-theta": 10000.0}]}},
    "embedding": lut(emb, "embedding"), "perlayer-embedding": lut(emb, "perlayer_embedding")}}
lb = lora_block(alpha, sec)   # no adapter -> no lora block; adapters carry bin-sections, never path
if lb: cfg["dialog"]["engine"]["model"]["binary"]["lora"] = lb
json.dump(cfg, open(O / "genie_config.json", "w"), indent=2)
for f in sorted(O.iterdir()): print(f"{f.stat().st_size:>12}  {f.name}")

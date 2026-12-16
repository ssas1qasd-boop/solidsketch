#!/usr/bin/env python3
"""Path 2 (owner 2026-12-13 10:50 UTC "شغل عامل يعمل ١ و عامل يعمل ٢"): the Genie-layout no-LoRA graph (stage 2 adapter merged,
same as trunk_lora.py) calibrated the h2loop way (huggingface.co/h2loop-ai/gemma-4-e2b-a16w8-hexagon, README):
  * calibration = real chat-formatted decode data: each training row is run through the float model in Genie's own order
    (AR-128 prefill chunks that attend to the earlier chunks' KV), and AR-1 samples are single tokens at real positions with
    the filled KV of everything before them (h2loop: noise or empty-cache calibration collapsed the model on hardware);
  * finite attention-mask value H2_NEG (h2loop: -1e4; -inf cannot survive int16);
  * int16 activations / int8 per-channel weights / min-max ranges (set in npu-stage2.sh via S2_MINMAX=1);
  * graph I/O encodings from that same data (h2l_enc.py), identical in AR-128 and AR-1, KV *_in = *_out (Genie Check 4).
Training rows only (TL_CALIB); eval / held-out files are never read.
usage: h2l_graphs.py <hf_ckpt_dir> <out> <layers> <seq> <ctx>   (env TL_ADAPTERS, TL_CALIB, TL_NCAL, H2_*)"""
import json, math, os, re, sys
import numpy as np, torch

H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H)
import trunk_lora as T   # parses the same argv: ck out layers seq ctx
import h2l_enc as E
from qai_hub_models.models.templates.gemma4.model import build_gemma4_genie_inputs, Gemma4RopeEmbedding

ck, out, SEQ, CTX = str(T.ck), T.out, T.SEQ, T.CTX
NEG = float(os.environ.get("H2_NEG", "-1e4")); ROWS = int(os.environ.get("H2_ROWS", "16"))
MAXLEN = int(os.environ.get("H2_MAXLEN", "768")); NCAL = int(os.environ.get("TL_NCAL", "32")); C = 128
torch.set_grad_enabled(False)


def merge_mlp(m, d, ac):
    """The trained adapters also carry mlp gate/up/down LoRA (train.py / grpo.py / stage5 kernel_worker.py target_modules);
    T.load_trained only reads q/k/v/o. Fold W += scale * B @ A into the graph model's mlp convs ([out, in, 1, 1])."""
    from safetensors.torch import load_file
    sd = load_file(f"{d}/adapter_model.safetensors"); r, al = ac.get("r", 16), ac.get("lora_alpha", 32)
    sc = al / (math.sqrt(r) if ac.get("use_rslora") else r); mods = dict(m.model.named_modules()); ok, kinds = 0, {}
    for k, A in sd.items():
        mm = re.search(r"layers\.(\d+)\.(self_attn|mlp)\.(\w+?)_proj\.lora_A\.(?:[^.]+\.)?weight$", k)
        if not mm or re.search(r"vision|audio", k): continue
        kinds[mm.group(3)] = kinds.get(mm.group(3), 0) + 1
        if mm.group(2) != "mlp" or int(mm.group(1)) >= T.L: continue
        name = f"layers.{mm.group(1)}.mlp.{mm.group(3)}_proj"
        hit = [v for kk, v in mods.items() if re.search(r"(^|\.)" + re.escape(name) + "$", kk) and not re.search(r"vision|audio", kk)]
        w = next((x.weight for x in hit if isinstance(getattr(x, "weight", None), torch.Tensor)), None)
        if w is None: raise SystemExit(f"PROBLEM: no {name} weight in the graph model")
        dW = (sd[k.replace("lora_A", "lora_B")].float() @ A.float()) * sc
        if dW.numel() != w.numel(): raise SystemExit(f"PROBLEM: {name} shape {tuple(w.shape)} vs LoRA delta {tuple(dW.shape)}")
        with torch.no_grad(): w.add_(dW.reshape(w.shape).to(w.dtype))
        ok += 1
    print(f"adapter {d}: LoRA tensors by projection {kinds}; mlp merged {ok} (scale {sc:g})", flush=True)


def model():
    from peft import LoraConfig, inject_adapter_in_model
    m = T.build(keep_tables=True)
    d = next(iter(dict(x.split("=", 1) for x in os.environ.get("TL_ADAPTERS", "").split(",") if x).values()), None)
    # TL_MERGE_CHAIN=dir1:dir2 (owner 2026-12-14 06:29 stage 5 the same way): merged into the base in that order, e.g. stage 4 then a
    # stage 5 role LoRA (kernel_worker.py trains the role on base + stage 4 merged)
    chain = [x for x in os.environ.get("TL_MERGE_CHAIN", "").split(":") if x] or ([d] if d else [])
    # H2_ATTACH=1 (owner 2026-12-16 07:04 option 1, switchable role LoRAs): the last adapter of the chain is NOT merged but attached as
    # LoRA branches (attention SHA + mlp, lora_graphs.py), so AI Hub's job gives ranges for the branch tensors too; the calibration
    # rows then run through base + stage 4 + that role, as the phone will
    role = chain.pop() if os.environ.get("H2_ATTACH") == "1" and len(chain) > 1 else None
    for a in chain:
        ac = json.load(open(f"{a}/adapter_config.json"))
        inject_adapter_in_model(LoraConfig(r=ac.get("r", 16), lora_alpha=ac.get("lora_alpha", 32), lora_dropout=0.0,
                                           use_rslora=bool(ac.get("use_rslora")), target_modules=T.TARGET), m.model, adapter_name="a")
        T.load_trained(m, a); T.merge_unload(m)
        if os.environ.get("TL_MLP", "1") == "1": merge_mlp(m, a, ac)
    if role:
        import lora_graphs as LG
        LG.attach(m, role); return m, role
    m.eval(); return m, (chain[-1] if chain else d)


m, AD = model()
rope = Gemma4RopeEmbedding(max_length=CTX, config=m.llm_config)
NAMES = list(m.get_input_spec(sequence_length=SEQ, context_length=CTX)); ONAMES = list(m.get_output_spec())
SHAPES = {k: tuple(v.shape) for k, v in m.get_input_spec(sequence_length=SEQ, context_length=CTX).items()}
from transformers import AutoTokenizer
tok = AutoTokenizer.from_pretrained(ck)


def inputs(ids, seq, kv, npast):
    E2 = T.E2B
    return build_gemma4_genie_inputs(torch.tensor([ids]), m.model.model, m.llm_config, seq, CTX, E2.num_layers, 5,
                                     E2.num_kv_shared_layers, E2.head_dim, E2.global_head_dim, E2.sliding_window, rope,
                                     attn_min=NEG, past_key_values=kv, num_past_tokens=npast)


def step(ids, seq, kv, npast):
    """One graph call in float. Returns (inputs dict, logits, new KV per output in HF layout (1,1,n,hd), real tokens only)."""
    d = inputs(ids, seq, kv, npast); o = m(*[d[k] for k in NAMES]); n = len(ids); new = []
    for name, t in zip(ONAMES[1:], o[1:]):
        t = t.detach().float()
        if "_key_" in name and t.shape[-1] == seq and t.shape[-2] != seq: t = t.transpose(-1, -2)   # graph keys are (hd, seq)
        if t.shape[-2] != seq: raise SystemExit(f"PROBLEM: KV output {name} {tuple(t.shape)} is not the new tokens only (seq {seq})")
        new.append(t[..., seq - n:, :])
    return d, o[0], new


def prefill(ids, on_chunk=None):
    kv = None; logits = None
    for st in range(0, len(ids), C):
        d, logits, new = step(ids[st:st + C], C, kv, st)
        if on_chunk: on_chunk(st, d, new)
        kv = new if kv is None else [torch.cat([a, b], -2) for a, b in zip(kv, new)]
    return kv, logits


STOP = {i for i in (tok.eos_token_id, tok.convert_tokens_to_ids("<turn|>"), tok.convert_tokens_to_ids("<end_of_turn>")) if isinstance(i, int) and i >= 0}


def generate(text, n=60):
    ids = [tok.bos_token_id] + list(tok(text, add_special_tokens=False)["input_ids"])
    kv, lg = prefill(ids); got = []; nxt = int(lg[0, -1].argmax())
    while len(got) < n and nxt not in STOP:
        got.append(nxt); _, lg, new = step([nxt], 1, kv, len(ids) + len(got) - 1)
        kv = [torch.cat([a, b], -2) for a, b in zip(kv, new)]; nxt = int(lg[0, -1].argmax())
    return tok.decode(got)


def rows():
    """ROWS training rows spread evenly over the file (same rows in every job), chat template, >= 64 tokens, cut at MAXLEN."""
    lines = [l for l in open(os.environ["TL_CALIB"], encoding="utf-8") if l.strip()]
    res = []
    for i in range(len(lines)):
        j = (i * 7919) % len(lines) if len(lines) > 1 else 0   # fixed stride (prime) through the file
        r = json.loads(lines[j]); ms = r.get("messages")
        text = tok.apply_chat_template(ms, tokenize=False) if ms else r.get("text", "")
        ids = list(tok(text, add_special_tokens=False)["input_ids"])
        if len(ids) >= 64: res.append(ids[:MAXLEN])
        if len(res) >= ROWS: break
    print(f"calibration: {len(res)} training rows from {os.environ['TL_CALIB']} ({len(lines)} lines), lengths {[len(x) for x in res]}", flush=True)
    if not res: raise SystemExit("PROBLEM: no training row long enough")
    return res


def write(rd, k, d):
    parts = []
    for name in NAMES:
        a = d[name].float().numpy().astype(np.float32).reshape(SHAPES[name]); f = f"{rd}/{name}_{k}.raw"; a.tofile(f)
        parts.append(f"{name}:={f}")
    return " ".join(parts)


def main():
    if os.environ.get("H2_REF") == "1":   # float reference (also proves the KV plumbing the calibration relies on)
        plain = "<|turn>user\nWhat is the capital of France? Answer in one short sentence.<turn|>\n<|turn>model\n"
        app = open(f"{H}/qdc_app_prompt.txt", encoding="utf-8").read()
        for nm, t in (("plain", plain), ("app", app)):
            print(f"FLOAT REFERENCE {nm}: {generate(t)!r}", flush=True)
    R = rows(); rd = f"{out}/calib"; os.makedirs(rd, exist_ok=True); st = E.Stats(); lines = []
    chunks = [(r, s) for r, ids in enumerate(R) for s in range(0, len(ids), C)]
    pick = {chunks[int(i * len(chunks) / NCAL)] for i in range(min(NCAL, len(chunks)))} if SEQ == C else set()
    per = math.ceil(NCAL / len(R))
    for r, ids in enumerate(R):
        def on_chunk(s, d, new):
            for k in NAMES: st.add(k, d[k])
            for name, t in zip(ONAMES[1:], new): st.add(name, t)
            if (r, s) in pick: lines.append(write(rd, len(lines), d))
        kv, _ = prefill(ids, on_chunk)
        if SEQ == 1:   # AR-1 samples: real token at real position p, KV of tokens [0, p)
            lo = max(1, len(ids) // 4)
            for p in sorted({lo + int(i * (len(ids) - 1 - lo) / max(1, per - 1)) for i in range(per)})[: NCAL - len(lines)]:
                d = inputs([ids[p]], 1, [t[..., :p, :] for t in kv], p); lines.append(write(rd, len(lines), d))
        print(f"row {r}: {len(ids)} tokens, samples so far {len(lines)}", flush=True); del kv
    open(f"{out}/input_list.txt", "w").write("\n".join(lines) + "\n")
    names = NAMES + ONAMES[1:]
    fixed = {n: (-1.0, 1.0) for n in NAMES if n.endswith(("_cos", "_sin"))}
    fixed.update({n: (NEG, 0.0) for n in NAMES if "mask" in n})
    ov = st.overrides(names, fixed); json.dump(ov, open(f"{out}/io_overrides.json", "w"), indent=1)
    print(f"calibration: {len(lines)} AR-{SEQ} samples; shared I/O encodings for {len(ov['activation_encodings'])} tensors:", flush=True)
    for n in ("attention_mask", "inputs_embeds", "per_layer_inputs", "past_key_4_h0_in", "swa_key_0_h0_in", "past_value_4_h0_in"):
        e = ov["activation_encodings"].get(n, [{}])[0]; print(f"  {n}: [{e.get('min')}, {e.get('max')}]", flush=True)
    if os.environ.get("H2_NOEXPORT") == "1": return   # lora4.sh: calibration + I/O encodings only, the graph comes from lora_graphs.py
    T.drop_tables(m); T.export(m, f"{out}/nolora/nolora.onnx")
    print("no-LoRA graph:", f"{out}/nolora/nolora.onnx", "merged adapter:", AD, flush=True)


if __name__ == "__main__":
    main()

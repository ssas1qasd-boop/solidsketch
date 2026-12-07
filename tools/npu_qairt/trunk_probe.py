"""Trunk probe (agent 3, agent 1 approval 2026-12-07): Gemma 4 E2B through qai-hub-models 0.68.0 templates/gemma4 (BSD-3),
local CPU only, no AI Hub cloud. Tiny mode (layers cut) first: prints the Genie I/O spec and the ONNX split I/O.
usage: python trunk_probe.py <hf_ckpt_dir> <out_dir> [layers] [seq] [ctx]"""
import json, os, sys, shutil, traceback
from pathlib import Path

ck, out = Path(sys.argv[1]), Path(sys.argv[2]); out.mkdir(parents=True, exist_ok=True)
L = int(sys.argv[3]) if len(sys.argv) > 3 else 4
SEQ = int(sys.argv[4]) if len(sys.argv) > 4 else 128
CTX = int(sys.argv[5]) if len(sys.argv) > 5 else 4096

def cut_ckpt(src, dst, L, shared):
    """Same weights, config cut to L layers (the last `shared` reuse KV), so the probe fits a CPU runner."""
    dst.mkdir(parents=True, exist_ok=True)
    for f in src.iterdir():
        if f.name != "config.json" and not (dst / f.name).exists(): os.symlink(f, dst / f.name)
    c = json.load(open(src / "config.json")); t = c.get("text_config", c)
    t["num_hidden_layers"] = L; t["layer_types"] = t["layer_types"][:L]; t["num_kv_shared_layers"] = shared
    json.dump(c, open(dst / "config.json", "w"), indent=1)
    return dst

full = json.load(open(ck / "config.json")); ft = full.get("text_config", full)
print("E2B text config:", {k: ft.get(k) for k in ("num_hidden_layers", "hidden_size", "num_attention_heads", "num_key_value_heads",
      "head_dim", "global_head_dim", "num_kv_shared_layers", "sliding_window", "hidden_size_per_layer_input", "layer_types")})
shared = 0 if L >= ft["num_hidden_layers"] else max(1, L // 2)
cdir = ck if L >= ft["num_hidden_layers"] else cut_ckpt(ck, Path("/mnt/q/ckpt_cut"), L, shared)  # symlinks to 10 GB weights: never under the artifact dir
lt = (json.load(open(cdir / "config.json")).get("text_config") or {}).get("layer_types", ft["layer_types"])
pattern = next((i + 1 for i, x in enumerate(ft["layer_types"]) if x == "full_attention"), 5)

from qai_hub_models.models.templates.gemma4 import model as G
from qai_hub_models.models.templates.gemma4.model import Gemma4PreSplitBase

class E2B_PreSplit(Gemma4PreSplitBase):
    num_layers = L
    hidden_size = ft["hidden_size"]; num_attention_heads = ft["num_attention_heads"]; num_key_value_heads = ft["num_key_value_heads"]
    head_dim = ft["head_dim"]; global_head_dim = ft.get("global_head_dim") or 512
    num_kv_shared_layers = shared if L < ft["num_hidden_layers"] else ft["num_kv_shared_layers"]
    sliding_window_pattern = pattern; sliding_window = ft["sliding_window"]
    hidden_size_per_layer_input = ft["hidden_size_per_layer_input"]
    hf_repo_name = str(cdir); split_model_name = "Gemma4_E2B"
    num_splits = 2; num_layers_per_split = None; split_lm_head = True; splitting_points = []
    model_id = "gemma_4_e2b_it_local"; model_asset_version = 1; min_memory_recommended = 16

res = {"layers": L, "seq": SEQ, "ctx": CTX, "pattern": pattern, "layer_types": lt}
try:
    m = E2B_PreSplit(checkpoint=str(cdir), load_pretrained=(L >= ft["num_hidden_layers"]))  # cut graph: random init (cut breaks PLE/double-wide MLP shapes, run 47904029237)   # dynamic-shape base: seq/ctx only in get_input_spec
    spec = m.get_input_spec(sequence_length=SEQ, context_length=CTX)
    res["inputs"] = {k: list(v.shape) if hasattr(v, "shape") else str(v) for k, v in spec.items()}
    res["outputs"] = list(m.get_output_spec().keys())
    print("INPUTS", json.dumps(res["inputs"])); print("OUTPUTS", res["outputs"])
    import onnx
    for pid in (1, 2):
        b = m.convert_to_onnx_and_split(part_id=pid)
        p = Path(getattr(b, "onnx_path", None) or getattr(b, "path", None) or b)
        p = p if p.suffix == ".onnx" else next(Path(p).rglob("*.onnx"))
        g = onnx.load(str(p), load_external_data=False).graph
        io = {"in": [(i.name, [d.dim_value for d in i.type.tensor_type.shape.dim]) for i in g.input],
              "out": [(o.name, [d.dim_value for d in o.type.tensor_type.shape.dim]) for o in g.output], "nodes": len(g.node)}
        res[f"part{pid}"] = io; print(f"PART{pid}", json.dumps(io)[:3000])
        shutil.copytree(p.parent, Path("/mnt/q/trunk_parts") / f"part{pid}", dirs_exist_ok=True)  # off the artifact
except Exception:
    res["error"] = traceback.format_exc(); print(res["error"][-4000:])
json.dump(res, open(out / "trunk_probe.json", "w"), indent=1)

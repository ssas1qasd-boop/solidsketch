#!/usr/bin/env python3
"""LoRA v3 creator inputs on the Genie-layout graph (qai-hub-models 0.68.0 templates/gemma4, BSD-3, local CPU):
base ONNX + one ONNX per role with Conv LoRA branches on the SHA projections (q/k/v_proj_sha.<h>, o_proj_conv), static
AR-<seq> / CL-<ctx>, Genie I/O names. Tiny mode (cut layers, random init) for the smoke; full mode loads the E2B weights.
usage: trunk_lora.py <hf_ckpt_dir> <out> <layers> <seq> <ctx>"""
import json, os, sys
from pathlib import Path
import numpy as np, torch

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import re
import smoke_lora as S   # scopes()

# The template's dynamo graph keeps no module scopes on its Conv nodes (run 47913697932), so attach points are named from
# the Conv weight initializer: ...layers.<i>.self_attn.<q|k|v>_proj_sha.<h>[.base_layer].weight or ...o_proj_conv...
AP = re.compile(r"layers[._](\d+)[._]self_attn[._]((?:q|k|v)_proj_sha[._]\d+|o_proj_conv)(?:[._]base_layer)?[._]weight$")


def ap_name(w):
    if "lora" in w: return None
    m = AP.search(w)
    return f"layers.{m.group(1)}.self_attn." + re.sub(r"sha_(\d+)$", r"sha.\1", m.group(2)) if m else None


def rename_ap(path):
    import onnx
    g = onnx.load(path); seen = set()
    for n in g.graph.node:
        if n.op_type == "Conv" and len(n.input) > 1:
            a = ap_name(n.input[1])
            if a and a not in seen: seen.add(a); n.name = a
    onnx.save(g, path, save_as_external_data=True, all_tensors_to_one_file=True, location=os.path.basename(path) + ".data")
    return seen

ck, out = Path(sys.argv[1]), os.path.abspath(sys.argv[2]); L, SEQ, CTX = (int(x) for x in sys.argv[3:6])
ROLES = S.ROLES
S.TS = tuple(f"{p}_proj_sha.{h}" for p in "qkv" for h in range(8)) + ("o_proj_conv",)
TARGET = r"^(?!.*(?:vision|audio)).*layers\.\d+\.self_attn\.((q|k|v)_proj_sha\.\d+|o_proj_conv)$"

full = json.load(open(ck / "config.json")); ft = full.get("text_config", full)
tiny = L < ft["num_hidden_layers"]; shared = L // 2 if tiny else ft["num_kv_shared_layers"]
cdir = ck
if tiny:
    cdir = Path("/mnt/q/ckpt_cut"); cdir.mkdir(parents=True, exist_ok=True)
    for f in ck.iterdir():
        if f.name != "config.json" and not (cdir / f.name).exists(): os.symlink(f, cdir / f.name)
    c = json.load(open(ck / "config.json")); t = c.get("text_config", c)
    t["num_hidden_layers"] = L; t["layer_types"] = t["layer_types"][:L]; t["num_kv_shared_layers"] = shared
    json.dump(c, open(cdir / "config.json", "w"), indent=1)

from qai_hub_models.models.templates.gemma4.model import Gemma4PreSplitBase


class E2B(Gemma4PreSplitBase):
    num_layers = L; hidden_size = ft["hidden_size"]; num_attention_heads = ft["num_attention_heads"]
    num_key_value_heads = ft["num_key_value_heads"]; head_dim = ft["head_dim"]; global_head_dim = ft.get("global_head_dim") or 512
    num_kv_shared_layers = shared; sliding_window_pattern = 5; sliding_window = ft["sliding_window"]
    hidden_size_per_layer_input = ft["hidden_size_per_layer_input"]; hf_repo_name = str(cdir); split_model_name = "Gemma4_E2B"
    num_splits = 1; num_layers_per_split = None; split_lm_head = False; splitting_points = [L]
    model_id = "gemma_4_e2b_it_local"; model_asset_version = 1; min_memory_recommended = 16


def build():
    torch.manual_seed(0); m = E2B(checkpoint=str(cdir), load_pretrained=not tiny); m._exporting_onnx = True; return m


class Wrap(torch.nn.Module):
    def __init__(s, m): super().__init__(); s.m = m
    def forward(s, *a): return tuple(s.m(*a))


def export(m, path):
    spec = m.get_input_spec(sequence_length=SEQ, context_length=CTX)
    args = tuple(torch.zeros(tuple(v.shape), dtype=torch.int32 if "int" in str(v.dtype) else torch.float32) for v in spec.values())
    os.makedirs(os.path.dirname(path), exist_ok=True)
    torch.onnx.export(Wrap(m), args, path, input_names=list(spec), output_names=list(m.get_output_spec()), opset_version=18,
                      dynamo=True, external_data=True)
    print(path, "attach points named:", len(rename_ap(path)), flush=True); return spec


def main():
    import onnx, yaml
    from peft import LoraConfig, inject_adapter_in_model
    spec = export(build(), f"{out}/base/base.onnx")
    g = onnx.load(f"{out}/base/base.onnx", load_external_data=False)
    io = {"inputs": {i.name: [d.dim_value for d in i.type.tensor_type.shape.dim] for i in g.graph.input},
          "outputs": {o.name: [d.dim_value for d in o.type.tensor_type.shape.dim] for o in g.graph.output}}
    json.dump(io, open(f"{out}/genie_io.json", "w"), indent=1); print("IO", json.dumps(io)[:2500], flush=True)
    mapping = {n.name: n.name for n in g.graph.node if n.op_type == "Conv" and n.name.startswith("layers.")}
    print("attach points:", len(mapping), sorted(mapping)[:6], flush=True)
    if not mapping:
        print("conv nodes (first 12):", [(n.name, list(n.input)) for n in g.graph.node if n.op_type == "Conv"][:12]); return 1
    json.dump(mapping, open(f"{out}/base/node_mapping.json", "w"), indent=1)
    use = [{"name": "base", "adapter_names": [], "model_name": f"{out}/base/base.onnx"}]; ad = []
    for r in ROLES:
        m = build(); lc = LoraConfig(r=16, lora_alpha=32, lora_dropout=0.0, target_modules=TARGET)
        inject_adapter_in_model(lc, m.model, adapter_name=r)
        with torch.no_grad():
            for n, p in m.model.named_parameters():
                if "lora_B" in n: p.normal_(0, 0.02)   # smoke: random adapters (stage 2/3: the trained A/B split per head)
        export(m, f"{out}/{r}/{r}.onnx"); del m
        c = {"name": r, "peft_type": "LORA", "rank": 16, "alpha": 32, "r": 16, "lora_alpha": 32, "lora_dropout": 0.0, "bias": "none",
             "target_modules": ["q_proj", "k_proj", "v_proj", "o_proj"], "task_type": "CAUSAL_LM", "target_operator_names": sorted(mapping)}
        json.dump(c, open(f"{out}/{r}/{r}.json", "w"), indent=1)
        ad.append({"name": r, "lora_config": f"{out}/{r}/{r}.json"})
        use.append({"name": r, "adapter_names": [r], "model_name": f"{out}/{r}/{r}.onnx", "adapter_alphas": [1.0]})
    # calibration raw inputs, Genie order and shapes (smoke: placeholder tensors; stage 2/3: training rows only)
    rd = f"{out}/calib"; os.makedirs(rd, exist_ok=True); lines = []; rng = np.random.default_rng(0)
    for k in range(4):
        parts = []
        for name, v in spec.items():
            shp = tuple(v.shape)
            if "mask" in name: a = np.zeros(shp, np.float32)
            elif name.endswith("_cos"): a = np.ones(shp, np.float32)
            elif name.endswith("_sin"): a = np.zeros(shp, np.float32)
            elif name.endswith("_in"): a = (rng.standard_normal(shp) * 0.1).astype(np.float32)
            else: a = (rng.standard_normal(shp) * 0.05).astype(np.float32)
            f = f"{rd}/{name}_{k}.raw"; a.tofile(f); parts.append(f"{name}:={f}")
        lines.append(" ".join(parts))
    open(f"{out}/input_list.txt", "w").write("\n".join(lines) + "\n")
    yaml.safe_dump({"adapter": ad, "attach_point_onnx_mapping": f"{out}/base/node_mapping.json", "use-case": use},
                   open(f"{out}/lora.yaml", "w"), sort_keys=False)
    return 0


if __name__ == "__main__":
    sys.exit(main())

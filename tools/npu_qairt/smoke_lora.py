#!/usr/bin/env python3
"""QAIRT LoRA v3 input artifacts for the smoke (owner 2026-12-07 ~14:45, the documented qairt-lora-model-creator flow):
a base ONNX (no LoRA) + one ONNX per role (PEFT branches active), PEFT-style adapter config JSON per role, the
pytorch2onnx attach-point map, and the top LoRA YAML (adapter / attach_point_onnx_mapping / use-case). Same seed, so the
base weights are identical in every graph. Usage: smoke_lora.py <model dir> <out> [--layers 2]"""
import json, os, sys
import torch

ROLES = ["worker", "retry", "judge", "plan"]
# adapter_only needs the LoRA branch as Conv->Mul->Conv (converter, run 47878778139), so q/k/v/o become 1x1 Conv2d (as in
# Qualcomm's gemma4 template) and the PEFT targets are their .conv children
TARGET = r"^(?!.*(?:vision|audio)).*layers\.\d+\.self_attn\.(q_proj|k_proj|v_proj|o_proj)\.conv$"
TS = ("q_proj.conv", "k_proj.conv", "v_proj.conv", "o_proj.conv")


class LinConv(torch.nn.Module):
    """nn.Linear as a 1x1 Conv2d on [B, C, 1, S]; same weights."""
    def __init__(s, lin):
        super().__init__(); s.conv = torch.nn.Conv2d(lin.in_features, lin.out_features, 1, bias=lin.bias is not None)
        with torch.no_grad():
            s.conv.weight.copy_(lin.weight[:, :, None, None])
            if lin.bias is not None: s.conv.bias.copy_(lin.bias)
    def forward(s, x):
        sh = x.shape; y = s.conv(x.reshape(-1, sh[-1]).T[None, :, None, :])
        return y[0, :, 0, :].T.reshape(*sh[:-1], -1)


def to_conv(m):
    for name, mod in list(m.named_modules()):
        for t in ("q_proj", "k_proj", "v_proj", "o_proj"):
            if name.endswith("self_attn") and isinstance(getattr(mod, t, None), torch.nn.Linear):
                setattr(mod, t, LinConv(getattr(mod, t)))
    return m


def build(mdir, L):
    from transformers import AutoConfig, AutoModelForCausalLM
    cfg = AutoConfig.from_pretrained(mdir); tc = getattr(cfg, "text_config", cfg); tc.num_hidden_layers = L
    if getattr(tc, "layer_types", None): tc.layer_types = list(tc.layer_types)[:L]
    if hasattr(tc, "num_kv_shared_layers"): tc.num_kv_shared_layers = 0
    torch.manual_seed(0); return to_conv(AutoModelForCausalLM.from_config(tc).float().eval())


class AR1(torch.nn.Module):
    def __init__(s, m): super().__init__(); s.m = m
    def forward(s, input_ids, position_ids, attention_mask):
        return s.m(input_ids=input_ids, position_ids=position_ids, attention_mask=attention_mask, use_cache=False).logits


def export(m, path):
    a = (torch.tensor([[2]]), torch.tensor([[0]]), torch.ones((1, 1), dtype=torch.long))
    torch.onnx.export(AR1(m), a, path, input_names=["input_ids", "position_ids", "attention_mask"], output_names=["logits"],
                      opset_version=18, dynamo=True, external_data=True)


def rename(path):
    """Stable node names from the module scopes, the same in the base and the adapter graphs: the attach-point MatMul of
    module X (base graph: scope X; PEFT graph: scope X_base_layer) is named X; other nodes <scope>__<i>."""
    import onnx
    g = onnx.load(path); seen = {}
    for n in g.graph.node:
        sc = scopes(n); segs = [x.split(":")[0].strip() for x in sc.split("/") if x.strip()]
        mod = segs[-2] if len(segs) >= 2 else (segs[-1] if segs else "g")
        mod = mod[2:] if mod.startswith("m_") else mod
        # PEFT graph scopes: m.base_model.model.<X>.base_layer (dotted in torch 2.9) or m_base_model_model_<X>_base_layer
        for a, b in (("m.base_model.model.", "m."), ("base_model_model_", "")):
            if mod.startswith(a): mod = b + mod[len(a):]
        for suf in (".base_layer", "_base_layer"):
            if n.op_type in ("MatMul", "Conv") and mod.endswith(suf): mod = mod[:-len(suf)]
        if n.op_type in ("MatMul", "Conv") and any(mod.endswith(t) for t in TS) and mod not in seen:
            seen[mod] = 1; n.name = mod; continue
        k = seen.get(mod + "#", 0); seen[mod + "#"] = k + 1; n.name = f"{mod}__{n.op_type}_{k}"
    onnx.save(g, path, save_as_external_data=True, all_tensors_to_one_file=True, location=os.path.basename(path) + ".data")


def scopes(node):
    for p in node.metadata_props:
        if p.key in ("pkg.torch.onnx.name_scopes", "namespace"): return p.value
    return ""


def main(a):
    mdir, out = a[0], os.path.abspath(a[1]); L = int(a[a.index("--layers") + 1]) if "--layers" in a else 2
    import onnx
    from peft import LoraConfig, get_peft_model
    os.makedirs(f"{out}/base", exist_ok=True)
    export(build(mdir, L), f"{out}/base/base.onnx"); rename(f"{out}/base/base.onnx")
    g = onnx.load(f"{out}/base/base.onnx", load_external_data=False)
    mapping = {n.name: n.name for n in g.graph.node if n.op_type in ("MatMul", "Conv") and any(n.name.endswith(t) for t in TS)}
    print("base nodes (first 8):", [(n.op_type, n.name, scopes(n)[:120]) for n in g.graph.node if n.op_type == "MatMul"][:8], flush=True)
    print("attach points:", len(mapping), list(mapping.items())[:3], flush=True)
    json.dump(mapping, open(f"{out}/base/node_mapping.json", "w"), indent=1)
    use = [{"name": "base", "adapter_names": [], "model_name": f"{out}/base/base.onnx"}]; ad = []
    for r in ROLES:
        os.makedirs(f"{out}/{r}", exist_ok=True)
        lc = LoraConfig(r=16, lora_alpha=32, lora_dropout=0.0, target_modules=TARGET)
        pm = get_peft_model(build(mdir, L), lc, adapter_name=r)
        with torch.no_grad():
            for n, p in pm.named_parameters():
                if "lora_B" in n: p.normal_(0, 0.02)
        export(pm, f"{out}/{r}/{r}.onnx"); rename(f"{out}/{r}/{r}.onnx")
        c = {"name": r, "peft_type": "LORA", "rank": 16, "alpha": 32, "r": 16, "lora_alpha": 32,   # 'rank' required (run 47852216124) "lora_dropout": 0.0, "bias": "none",
             "target_modules": ["q_proj", "k_proj", "v_proj", "o_proj"], "task_type": "CAUSAL_LM",
             "target_operator_names": sorted(mapping.values())}   # what parse_config reads (run 47860809788)
        json.dump(c, open(f"{out}/{r}/{r}.json", "w"), indent=1)
        ad.append({"name": r, "lora_config": f"{out}/{r}/{r}.json"})   # absolute: the creator reads paths from its cwd
        use.append({"name": r, "adapter_names": [r], "model_name": f"{out}/{r}/{r}.onnx", "adapter_alphas": [1.0]})
    ga = onnx.load(f"{out}/{ROLES[0]}/{ROLES[0]}.onnx", load_external_data=False)
    print("adapter graph lora nodes (first 6):", [(n.op_type, n.name, scopes(n)[:120]) for n in ga.graph.node if "lora" in scopes(n).lower()][:6], flush=True)
    rd = f"{out}/calib"; os.makedirs(rd, exist_ok=True); lines = []
    for k, t in enumerate([2, 106, 1645, 4321]):   # placeholder token ids (no eval text)
        import numpy as np
        np.array([[t]], dtype=np.int64).tofile(f"{rd}/ids{k}.raw"); np.array([[k]], dtype=np.int64).tofile(f"{rd}/pos{k}.raw")
        np.ones((1, 1), dtype=np.int64).tofile(f"{rd}/am{k}.raw")
        lines.append(f"input_ids:={rd}/ids{k}.raw position_ids:={rd}/pos{k}.raw attention_mask:={rd}/am{k}.raw")
    open(f"{out}/input_list.txt", "w").write("\n".join(lines) + "\n")
    import yaml
    yaml.safe_dump({"adapter": ad, "attach_point_onnx_mapping": f"{out}/base/node_mapping.json", "use-case": use}, open(f"{out}/lora.yaml", "w"), sort_keys=False)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

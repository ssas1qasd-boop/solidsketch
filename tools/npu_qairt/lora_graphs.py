#!/usr/bin/env python3
"""Switchable role LoRAs (owner 2026-12-16 07:04 "اختياري رقم ١": base model + 4 LoRAs the app switches through Genie).
LoRA v3 creator inputs on the Genie-layout graph (trunk_lora.py), with two changes against trunk_lora.main():
  * base = E2B + the stage 4 adapter (LG_BASE) merged, attention AND mlp (the h2l/AI Hub models merge both, h2l_graphs.py)
  * the role adapter (LG_ROLE) is attached as a LoRA branch on the attention SHA convs AND the mlp gate/up/down convs:
    the stage 5 role adapters carry 105 mlp of their 205 LoRA tensors (ar128 runs 49683425569 / 49683466307), which
    trunk_lora.py's q/k/v/o-only TARGET would drop.
One role graph per run (disk: every export is ~18 GB); the adapter is always named "role" so every run gives the same names.
usage: lora_graphs.py <hf_ckpt_dir> <out> <layers> <seq> <ctx>   env LG_BASE=<stage 4 adapter dir> LG_ROLE=<role adapter dir>"""
import json, os, re, sys
import torch

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import trunk_lora as T

MLP_AP = re.compile(r"layers[._](\d+)[._]mlp[._](gate|up|down)_proj(?:[._]base_layer)?[._]weight$")
_attn_ap = T.ap_name


def ap_name(w):
    """Attach-point name from a Conv weight initializer: trunk_lora's attention names + layers.<i>.mlp.<gate|up|down>_proj."""
    a = _attn_ap(w)
    if a or "lora" in w: return a
    m = MLP_AP.search(w)
    return f"layers.{m.group(1)}.mlp.{m.group(2)}_proj" if m else None


T.ap_name = ap_name   # T.rename_ap looks it up at call time
TARGET = r"^(?!.*(?:vision|audio)).*layers\.\d+\.(self_attn\.((q|k|v)_proj_sha\.\d+|o_proj_conv)|mlp\.(gate|up|down)_proj)$"
MODULES = ["q_proj", "k_proj", "v_proj", "o_proj", "gate_proj", "up_proj", "down_proj"]
torch.set_grad_enabled(False)


def cfg(d):
    return json.load(open(f"{d}/adapter_config.json"))


def inject(m, ac):
    from peft import LoraConfig, inject_adapter_in_model
    inject_adapter_in_model(LoraConfig(r=ac.get("r", 16), lora_alpha=ac.get("lora_alpha", 32), lora_dropout=0.0,
                                       use_rslora=bool(ac.get("use_rslora")), target_modules=TARGET), m.model, adapter_name="a")


def load_mlp(m, d):
    """HF PEFT mlp LoRA (A [r,in], B [out,r]) -> the injected conv LoRA on layers.<i>.mlp.<p>_proj ([r,in,1,1] / [out,r,1,1])."""
    from safetensors.torch import load_file
    sd = load_file(f"{d}/adapter_model.safetensors"); mods = dict(m.model.named_modules()); ok = 0
    for k, A in sd.items():
        mm = re.search(r"layers\.(\d+)\.mlp\.(\w+?)_proj\.lora_A\.(?:[^.]+\.)?weight$", k)
        if not mm or re.search(r"vision|audio", k) or int(mm.group(1)) >= T.L: continue
        name = f"layers.{mm.group(1)}.mlp.{mm.group(2)}_proj"; B = sd[k.replace("lora_A", "lora_B")]
        mod = next((v for kk, v in mods.items() if re.search(r"(^|\.)" + re.escape(name) + "$", kk) and hasattr(v, "lora_A")
                    and not re.search(r"vision|audio", kk)), None)
        if mod is None: raise SystemExit(f"PROBLEM: no LoRA-injected module for {name} (mlp targets not matched)")
        wa, wb = mod.lora_A["a"].weight, mod.lora_B["a"].weight
        if wa.numel() != A.numel() or wb.numel() != B.numel():
            raise SystemExit(f"PROBLEM: {name} LoRA shapes {tuple(wa.shape)}/{tuple(wb.shape)} vs {tuple(A.shape)}/{tuple(B.shape)}")
        wa.copy_(A.float().reshape(wa.shape)); wb.copy_(B.float().reshape(wb.shape)); ok += 1
    print(f"adapter {d}: mlp LoRA loaded into {ok} convs", flush=True)
    if ok == 0: raise SystemExit("PROBLEM: no mlp LoRA tensor matched")
    return ok


def model():
    """One build: base + stage 4 merged (attention + mlp). The role branches are injected into this same model after the base
    export (one E2B in memory, not two; run 49744508728 lost its runner during this step with two builds, cause not confirmed)."""
    m = T.build()
    kinds = {}
    for n, mod in m.model.named_modules():
        if re.search(r"layers\.\d+\.mlp\.(gate|up|down)_proj$", n) and not re.search(r"vision|audio", n):
            kinds[type(mod).__name__] = kinds.get(type(mod).__name__, 0) + 1
    print("mlp projection modules by type:", kinds, flush=True)
    base = os.environ["LG_BASE"]; inject(m, cfg(base)); T.load_trained(m, base); load_mlp(m, base); T.merge_unload(m)
    print("base: stage 4 adapter merged (attention + mlp):", base, flush=True)
    m.eval(); return m


def attach(m, role):
    inject(m, cfg(role)); T.load_trained(m, role); load_mlp(m, role); m.eval()
    print("role LoRA attached as branches:", role, flush=True)


def main():
    import onnx, yaml
    out = T.out; role = os.environ["LG_ROLE"]; ac = cfg(role)
    print("role adapter config:", {k: ac.get(k) for k in ("r", "lora_alpha", "use_rslora", "target_modules")}, flush=True)
    print("base adapter config:", {k: cfg(os.environ["LG_BASE"]).get(k) for k in ("r", "lora_alpha", "use_rslora", "target_modules")}, flush=True)
    m = model(); T.export(m, f"{out}/base/base.onnx")
    g = onnx.load(f"{out}/base/base.onnx", load_external_data=False)
    import gc; gc.collect()
    io = {"inputs": {i.name: [d.dim_value for d in i.type.tensor_type.shape.dim] for i in g.graph.input},
          "outputs": {o.name: [d.dim_value for d in o.type.tensor_type.shape.dim] for o in g.graph.output}}
    json.dump(io, open(f"{out}/genie_io.json", "w"), indent=1)
    mapping = {n.name: n.name for n in g.graph.node if n.op_type == "Conv" and n.name.startswith("layers.")}
    kinds = {}
    for a in mapping: k = re.sub(r"^layers\.\d+\.\w+\.", "", re.sub(r"\.\d+$", "", a)); kinds[k] = kinds.get(k, 0) + 1
    print("attach points:", len(mapping), kinds, flush=True)
    if not any("mlp" in a for a in mapping): raise SystemExit("PROBLEM: no mlp attach point named in base.onnx")
    json.dump(mapping, open(f"{out}/base/node_mapping.json", "w"), indent=1)
    attach(m, role); gp = f"{out}/g0/g0.onnx"; T.export(m, gp); del m
    rank, alpha = ac.get("r", 16), ac.get("lora_alpha", 32)
    c = {"name": "role", "peft_type": "LORA", "rank": rank, "alpha": alpha, "r": rank, "lora_alpha": alpha, "lora_dropout": 0.0,
         "bias": "none", "use_rslora": bool(ac.get("use_rslora")), "target_modules": MODULES, "task_type": "CAUSAL_LM",
         "target_operator_names": sorted(mapping)}
    os.makedirs(f"{out}/role", exist_ok=True); json.dump(c, open(f"{out}/role/role.json", "w"), indent=1)
    yaml.safe_dump({"adapter": [{"name": "role", "lora_config": f"{out}/role/role.json"}],
                    "attach_point_onnx_mapping": f"{out}/base/node_mapping.json",
                    "use-case": [{"name": "base", "adapter_names": [], "model_name": f"{out}/base/base.onnx"},
                                 {"name": "role", "adapter_names": ["role"], "model_name": gp, "adapter_alphas": [1.0]}]},
                   open(f"{out}/lora.yaml", "w"), sort_keys=False)
    print("lora.yaml written:", f"{out}/lora.yaml", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())

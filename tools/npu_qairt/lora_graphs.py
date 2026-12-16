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
MODULES = ["q_proj", "k_proj", "v_proj", "o_proj", "gate_proj", "up_proj", "down_proj"]
MLP = re.compile(r"layers\.(\d+)\.mlp\.(gate|up|down)_proj$")
torch.set_grad_enabled(False)


class MlpLoRA(torch.nn.Module):
    """LoRA branch on a qai-hub-models ConvInplaceLinear mlp projection. peft cannot wrap it (its forward permutes the input before
    the 1x1 conv; peft's Conv2d LoRA would run the branch on the unpermuted input and builds the branch convs with the base class,
    run 49753495216: ConvInplaceLinear.__init__() got an unexpected keyword argument 'dilation'). Here the branch runs on the same
    permuted tensor as the base conv: base_conv(x) + lora_B(lora_A(x)) * scaling, which is the Conv -> Conv -> Mul -> Add shape
    peft gives the attention SHA convs."""
    def __init__(self, base, r, scaling):
        super().__init__()
        self.base_layer = base
        self.lora_A = torch.nn.Conv2d(base.in_features, r, 1, bias=False)
        self.lora_B = torch.nn.Conv2d(r, base.out_features, 1, bias=False)
        self.scaling = scaling

    def forward(self, x, scale=1.0):
        conv = lambda t: torch.nn.Conv2d.forward(self.base_layer, t) + self.lora_B(self.lora_A(t)) * self.scaling
        n = x.ndim
        if n == 2: return conv(x.unsqueeze(0).unsqueeze(-1).permute(0, 2, 3, 1)).permute(0, 3, 1, 2).squeeze(-1).squeeze(0)
        if n == 3: return conv(x.unsqueeze(-1).permute(0, 2, 3, 1)).permute(0, 3, 1, 2).squeeze(-1)
        if n == 4: return conv(x.permute(0, 3, 1, 2)).permute(0, 2, 3, 1)
        raise NotImplementedError(f"MlpLoRA input shape {tuple(x.shape)}")


def cfg(d):
    return json.load(open(f"{d}/adapter_config.json"))


def scale(ac):
    r, al = ac.get("r", 16), ac.get("lora_alpha", 32)
    return al / (r ** 0.5 if ac.get("use_rslora") else r)


def inject(m, ac):
    """peft LoRA on the attention SHA convs only (real Conv2d); the mlp goes through mlp_lora / merge_mlp."""
    from peft import LoraConfig, inject_adapter_in_model
    inject_adapter_in_model(LoraConfig(r=ac.get("r", 16), lora_alpha=ac.get("lora_alpha", 32), lora_dropout=0.0,
                                       use_rslora=bool(ac.get("use_rslora")), target_modules=T.TARGET), m.model, adapter_name="a")


def mlp_pairs(m, d):
    """(parent module, child name, module, HF A [r,in], HF B [out,r]) for every mlp LoRA tensor pair of adapter d."""
    from safetensors.torch import load_file
    sd = load_file(f"{d}/adapter_model.safetensors"); mods = dict(m.model.named_modules()); out = []
    for k, A in sd.items():
        mm = re.search(r"layers\.(\d+)\.mlp\.(\w+?)_proj\.lora_A\.(?:[^.]+\.)?weight$", k)
        if not mm or re.search(r"vision|audio", k) or int(mm.group(1)) >= T.L: continue
        name = f"layers.{mm.group(1)}.mlp.{mm.group(2)}_proj"
        hit = [kk for kk in mods if re.search(r"(^|\.)" + re.escape(name) + "$", kk) and not re.search(r"vision|audio", kk)]
        if len(hit) != 1: raise SystemExit(f"PROBLEM: {name}: {len(hit)} modules in the graph model")
        pn, cn = hit[0].rsplit(".", 1)
        out.append((mods[pn], cn, mods[hit[0]], A.float(), sd[k.replace("lora_A", "lora_B")].float()))
    if not out: raise SystemExit(f"PROBLEM: no mlp LoRA tensor in {d}")
    return out


def merge_mlp(m, d):
    sc = scale(cfg(d)); n = 0
    for _, _, mod, A, B in mlp_pairs(m, d):
        w = mod.weight; dW = (B @ A) * sc
        if dW.numel() != w.numel(): raise SystemExit(f"PROBLEM: mlp shape {tuple(w.shape)} vs LoRA delta {tuple(dW.shape)}")
        w.add_(dW.reshape(w.shape).to(w.dtype)); n += 1
    print(f"adapter {d}: mlp merged {n} (scale {sc:g})", flush=True)


def mlp_lora(m, d):
    sc = scale(cfg(d)); n = 0
    for parent, cn, mod, A, B in mlp_pairs(m, d):
        lw = MlpLoRA(mod, A.shape[0], sc)
        lw.lora_A.weight.copy_(A[:, :, None, None]); lw.lora_B.weight.copy_(B[:, :, None, None]); setattr(parent, cn, lw); n += 1
    print(f"adapter {d}: mlp LoRA branches {n} (scale {sc:g})", flush=True)


def model():
    """One build: base + stage 4 merged (attention + mlp). The role branches are injected into this same model after the base
    export (one E2B in memory, not two; run 49744508728 lost its runner during this step with two builds, cause not confirmed)."""
    m = T.build()
    kinds = {}
    for n, mod in m.model.named_modules():
        if re.search(r"layers\.\d+\.mlp\.(gate|up|down)_proj$", n) and not re.search(r"vision|audio", n):
            kinds[type(mod).__name__] = kinds.get(type(mod).__name__, 0) + 1
    print("mlp projection modules by type:", kinds, flush=True)
    base = os.environ["LG_BASE"]; inject(m, cfg(base)); T.load_trained(m, base); T.merge_unload(m); merge_mlp(m, base)
    print("base: stage 4 adapter merged (attention + mlp):", base, flush=True)
    m.eval(); return m


def attach(m, role):
    inject(m, cfg(role)); T.load_trained(m, role); mlp_lora(m, role); m.eval()
    print("role LoRA attached as branches:", role, flush=True)


def main():
    """LG_PART=base: base + stage 4 merged -> base.onnx, genie_io.json, node_mapping.json. LG_PART=role: the same base build with the
    role LoRA attached -> g0.onnx, role.json, lora.yaml. One E2B and one export per process: runs 49744508728 and 49758024519 lost
    their runner about 54 min in with two exports in one process (cause not confirmed; nolora_main notes the same for run 48306982675)."""
    import onnx, yaml
    out = T.out; role = os.environ["LG_ROLE"]; ac = cfg(role); part = os.environ.get("LG_PART", "base")
    print("part:", part, "role adapter config:", {k: ac.get(k) for k in ("r", "lora_alpha", "use_rslora", "target_modules")}, flush=True)
    if part == "base":
        print("base adapter config:", {k: cfg(os.environ["LG_BASE"]).get(k) for k in ("r", "lora_alpha", "use_rslora", "target_modules")}, flush=True)
        m = model(); T.export(m, f"{out}/base/base.onnx"); del m
        import gc; gc.collect()
        g = onnx.load(f"{out}/base/base.onnx", load_external_data=False)
        io = {"inputs": {i.name: [d.dim_value for d in i.type.tensor_type.shape.dim] for i in g.graph.input},
              "outputs": {o.name: [d.dim_value for d in o.type.tensor_type.shape.dim] for o in g.graph.output}}
        json.dump(io, open(f"{out}/genie_io.json", "w"), indent=1)
        mapping = {n.name: n.name for n in g.graph.node if n.op_type == "Conv" and n.name.startswith("layers.")}
        kinds = {}
        for a in mapping: k = re.sub(r"^layers\.\d+\.\w+\.", "", re.sub(r"\.\d+$", "", a)); kinds[k] = kinds.get(k, 0) + 1
        print("attach points:", len(mapping), kinds, flush=True)
        if not any("mlp" in a for a in mapping): raise SystemExit("PROBLEM: no mlp attach point named in base.onnx")
        json.dump(mapping, open(f"{out}/base/node_mapping.json", "w"), indent=1)
        return 0
    mapping = json.load(open(f"{out}/base/node_mapping.json"))
    m = model(); attach(m, role); gp = f"{out}/g0/g0.onnx"; T.export(m, gp); del m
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

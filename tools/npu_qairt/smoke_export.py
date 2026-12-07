#!/usr/bin/env python3
"""QAIRT LoRA build path step 2a (owner 2026-12-07 ~13:00): a toolchain smoke. The Gemma 4 E2B text decoder with its real
config but N layers (default 2) and random weights, the role adapters as agent 4 trains them (PEFT r 16, alpha 32,
q/k/v/o of the language model), exported to ONNX as an AR-1 graph (input_ids [1,1], position_ids [1,1] -> logits), so the
QAIRT steps (converter --lora_weight_list, quantizer, lora-importer, context binary v79) meet Gemma 4's ops in minutes.
Writes <out>/model.onnx (+ external data), lora_weights.txt (the LoRA tensor names), adapters/<role>.safetensors,
input_list.txt + raw inputs (calibration placeholders: token ids of training-style text only, never eval rows).
Usage: smoke_export.py <model dir with config.json> <out> [--layers 2] [--roles worker,retry,judge,plan]"""
import json, os, sys
import torch


def opt(a, k, d): return a[a.index(k) + 1] if k in a else d


def main(a):
    mdir, out = a[0], a[1]; L = int(opt(a, "--layers", "2")); roles = opt(a, "--roles", "worker,retry,judge,plan").split(",")
    os.makedirs(os.path.join(out, "adapters"), exist_ok=True)
    from transformers import AutoConfig, AutoModelForCausalLM
    from peft import LoraConfig, get_peft_model
    cfg = AutoConfig.from_pretrained(mdir); tc = getattr(cfg, "text_config", cfg)
    tc.num_hidden_layers = L
    for k in ("layer_types",):
        if getattr(tc, k, None): setattr(tc, k, list(getattr(tc, k))[:L])
    for k in ("num_kv_shared_layers",):
        if hasattr(tc, k): setattr(tc, k, 0)
    torch.manual_seed(0)
    m = AutoModelForCausalLM.from_config(tc).float().eval()   # fp32 for the converter (bf16 KeyError, run 47839244982)
    print("model:", type(m).__name__, sum(p.numel() for p in m.parameters()) / 1e6, "M params,", L, "layers", flush=True)
    lc = LoraConfig(r=16, lora_alpha=32, lora_dropout=0.0, target_modules=r"^(?!.*(?:vision|audio)).*layers\.\d+\.self_attn\.(q_proj|k_proj|v_proj|o_proj)$")
    pm = get_peft_model(m, lc, adapter_name=roles[0])
    for r in roles[1:]: pm.add_adapter(r, lc)
    from safetensors.torch import save_file
    with torch.no_grad():
        for r in roles:
            pm.set_adapter(r); sd = {}
            for n, p in pm.named_parameters():
                if f".{r}." in n and "lora_B" in n: p.normal_(0, 0.02)
                if f".{r}." in n: sd[n.replace(f".{r}", "")] = p.detach().clone().contiguous()
            save_file(sd, os.path.join(out, "adapters", f"{r}.safetensors"))
    pm.set_adapter(roles[0])

    class AR1(torch.nn.Module):
        def __init__(s, m): super().__init__(); s.m = m
        def forward(s, input_ids, position_ids, attention_mask):
            # an explicit mask: without one transformers looks for packed sequences with torch.diff (no ONNX op)
            return s.m(input_ids=input_ids, position_ids=position_ids, attention_mask=attention_mask, use_cache=False).logits
    ids = torch.tensor([[2]], dtype=torch.long); pos = torch.tensor([[0]], dtype=torch.long)
    p = os.path.join(out, "model.onnx")
    am = torch.ones((1, 1), dtype=torch.long)
    try:
        torch.onnx.export(AR1(pm), (ids, pos, am), p, input_names=["input_ids", "position_ids", "attention_mask"], output_names=["logits"], opset_version=17, dynamo=False)
    except Exception as e:   # run 47836929675: "ScalarType ComplexDouble" in the TorchScript exporter; try torch.export
        print("torchscript export failed:", repr(e)[:300], "- trying dynamo", flush=True)
        torch.onnx.export(AR1(pm), (ids, pos, am), p, input_names=["input_ids", "position_ids", "attention_mask"], output_names=["logits"], opset_version=18, dynamo=True, external_data=True)
    import onnx
    g = onnx.load(p, load_external_data=False)
    names = [i.name for i in g.graph.initializer if "lora_a" in i.name.lower() or "lora_b" in i.name.lower()]   # dynamo names: ..._lora_A_worker_weight
    open(os.path.join(out, "lora_weights.txt"), "w").write("\n".join(names) + "\n")
    print("onnx ops:", sorted({n.op_type for n in g.graph.node}), flush=True)
    print("lora tensors:", len(names), names[:2], flush=True)
    rd = os.path.join(out, "calib"); os.makedirs(rd, exist_ok=True); lines = []
    for k, t in enumerate([2, 106, 1645, 4321]):   # placeholder token ids (no eval text)
        torch.tensor([[t]], dtype=torch.int64).numpy().astype("int64").tofile(f"{rd}/ids{k}.raw")
        torch.tensor([[k]], dtype=torch.int64).numpy().astype("int64").tofile(f"{rd}/pos{k}.raw")
        torch.ones((1, 1), dtype=torch.int64).numpy().tofile(f"{rd}/am{k}.raw")
        lines.append(f"input_ids:={rd}/ids{k}.raw position_ids:={rd}/pos{k}.raw attention_mask:={rd}/am{k}.raw")
    open(os.path.join(out, "input_list.txt"), "w").write("\n".join(lines) + "\n")
    json.dump({"layers": L, "roles": roles, "lora_tensors": len(names)}, open(os.path.join(out, "smoke.json"), "w"))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

#!/usr/bin/env python3
"""Stage 5: untrained role adapters (PEFT format) for any base, made from its config alone: the model is built on the
meta device (no weights in memory: Gemma 4 E2B in fp32 is ~20 GB, more than the runner has next to the emulator), the
LoRA layers' shapes are read from it and random A / small B tensors written. Only the language model's attention
projections (q, k, v, o) are targeted (the vision / audio towers of a multimodal base are left out).
Usage: make_lora_meta.py <hf dir with config.json> <out dir> [roles...]   -> <out>/lora-<role>/adapter_{config.json,model.safetensors}"""
import json, os, sys, torch
from safetensors.torch import save_file

TARGET = r"^(?!.*(?:vision|audio)).*layers\.\d+\.self_attn\.(q_proj|k_proj|v_proj|o_proj)$"   # never the vision / audio towers (run 47787486203)


def lora_shapes(cfg_dir, rank=16):
    from accelerate import init_empty_weights
    from transformers import AutoConfig, AutoModelForCausalLM
    from peft import LoraConfig, get_peft_model
    cfg = AutoConfig.from_pretrained(cfg_dir)
    with init_empty_weights():
        try: m = AutoModelForCausalLM.from_config(cfg)
        except Exception:
            from transformers import AutoModelForImageTextToText
            m = AutoModelForImageTextToText.from_config(cfg)
    p = get_peft_model(m, LoraConfig(r=rank, lora_alpha=2 * rank, target_modules=TARGET))
    out = {}
    for n, mod in p.named_modules():
        if hasattr(mod, "lora_A") and "default" in getattr(mod, "lora_A", {}):
            if "vision" in n or "audio" in n: continue
            a = mod.lora_A["default"].weight; b = mod.lora_B["default"].weight
            out[n] = (tuple(a.shape), tuple(b.shape))
    return out, sorted({n.rsplit(".", 1)[1] for n in out})


def write(cfg_dir, out_dir, role, shapes, mods, seed, rank=16):
    g = torch.Generator().manual_seed(seed); d = os.path.join(out_dir, "lora-" + role); os.makedirs(d, exist_ok=True)
    sd = {}
    for n, (sa, sb) in shapes.items():
        key = n.replace("base_model.model.", "base_model.model.", 1)
        sd[key + ".lora_A.weight"] = (torch.randn(sa, generator=g) / sa[1] ** 0.5).contiguous()
        sd[key + ".lora_B.weight"] = (torch.randn(sb, generator=g) * 1e-4).contiguous()   # small: the base still answers
    save_file(sd, os.path.join(d, "adapter_model.safetensors"))
    json.dump({"peft_type": "LORA", "task_type": "CAUSAL_LM", "r": rank, "lora_alpha": 2 * rank, "lora_dropout": 0.0, "bias": "none",
               "target_modules": mods, "base_model_name_or_path": os.path.abspath(cfg_dir), "fan_in_fan_out": False, "inference_mode": True},
              open(os.path.join(d, "adapter_config.json"), "w"), indent=1)
    return len(sd)


def main(argv):
    cfg_dir, out = argv[0], argv[1]; roles = argv[2:] or ["worker", "retry", "judge", "plan"]
    shapes, mods = lora_shapes(cfg_dir)
    if not shapes: print("PROBLEM: no attention projections found"); return 1
    for i, r in enumerate(roles): print(f"lora-{r}: {write(cfg_dir, out, r, shapes, mods, 100 + i)} tensors on {len(shapes)} layers")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

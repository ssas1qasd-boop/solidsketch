"""The binary.lora block of genie_config.json (used by genie_bundle.py). lora-version 2 / 3 = adapter weights as ctx-bin sections:
each adapter names its section file(s) with "bin-sections" and carries NO "path" (owner 2026-12-09; the "path" key belongs to
lora-version 1, weights as graph inputs). No adapter -> no block at all (a ctx bin built without LoRA ops has no LoRA tensors)."""


def lora_block(alpha, roles, lora_version=2):
    if not roles: return None
    return {"version": 1, "alpha-tensor-name": alpha, "lora-version": lora_version,
            "adapters": [{"version": 1, "name": r, "bin-sections": (roles[r] if isinstance(roles, dict) else [f"lora-{r}.bin"])} for r in roles]}

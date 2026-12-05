"""The export kernel's merge (tools/train/export/export.py): W + (alpha / r) * B @ A written into the base's own tensors,
key names kept, must equal PEFT's merge_and_unload; a LoRA pair with no base weight is reported (the kernel stops).
Run: python3 tools/train/tests/test_merge.py"""
import ast, os, torch
src = open(os.path.join(os.path.dirname(__file__), "..", "export", "export.py"), encoding="utf-8").read()
want = ("lora_pairs", "base_key", "merge_file")
fns = [n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name in want]
assert sorted(f.name for f in fns) == sorted(want)
g = {}; exec(compile(ast.Module(fns, []), "export.py", "exec"), g)
from peft import LoraConfig, get_peft_model, get_peft_model_state_dict

class Inner(torch.nn.Module):
    def __init__(self):
        super().__init__(); self.q_proj = torch.nn.Linear(6, 4); self.o_proj = torch.nn.Linear(4, 6)
class Tiny(torch.nn.Module):
    def __init__(self):
        super().__init__(); self.model = Inner(); self.config = type("C", (), {"to_dict": lambda s: {}, "use_return_dict": True})()
torch.manual_seed(0); base = Tiny()
base_sd = {k: v.detach().clone().to(torch.bfloat16) for k, v in base.state_dict().items()}
m = get_peft_model(base, LoraConfig(r=2, lora_alpha=4, target_modules=["q_proj", "o_proj"]))
with torch.no_grad():
    for n, p in m.named_parameters():
        if "lora_B" in n: p.normal_()
ad = get_peft_model_state_dict(m)
assert all(k.startswith("base_model.model.") for k in ad), list(ad)[:2]
pairs = g["lora_pairs"](ad); assert sorted(pairs) == ["model.o_proj", "model.q_proj"], sorted(pairs)
done = set(); out = g["merge_file"](dict(base_sd), pairs, 4 / 2, done)
assert done == set(pairs) and set(out) == set(base_sd), "every pair merged, every key kept"
ref = m.merge_and_unload().state_dict()
for k in ("model.q_proj.weight", "model.o_proj.weight"):
    assert out[k].dtype == torch.bfloat16
    assert torch.allclose(out[k].float(), ref[k].float(), atol=2e-2), (k, (out[k].float() - ref[k].float()).abs().max())
assert torch.equal(out["model.q_proj.bias"], base_sd["model.q_proj.bias"])
assert g["base_key"]("a.q_proj", {"a.q_proj.linear.weight": 0}) == "a.q_proj.linear.weight", "ClippableLinear key"
assert g["base_key"]("a.x", {"a.q_proj.weight": 0}) is None
done2 = set(); g["merge_file"]({"other.weight": torch.zeros(2, 2)}, pairs, 2.0, done2); assert not done2, "no base weight: not merged"
print("merge: 1/1")

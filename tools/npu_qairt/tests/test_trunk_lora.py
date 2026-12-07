# unit test of trunk_lora.load_trained on a fake SHA attention (no qai-hub-models needed)
import os, re, sys, types, json, tempfile, torch
from torch import nn
from peft import LoraConfig, inject_adapter_in_model
from safetensors.torch import save_file
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "trunk_lora.py")).read()
fn = src[src.index("def load_trained"):src.index("def calib")]
TARGET = re.search(r'^TARGET = (r".*")$', src, re.M).group(1)
class Attn(nn.Module):
    def __init__(s, shared=False, hd=4):
        super().__init__()
        s.q_proj_sha = nn.ModuleList([nn.Conv2d(6, hd, 1, bias=False) for _ in range(2)])
        if not shared: s.k_proj_sha = nn.ModuleList([nn.Conv2d(6, hd, 1, bias=False)]); s.v_proj_sha = nn.ModuleList([nn.Conv2d(6, hd, 1, bias=False)])
        s.o_proj_conv = nn.Conv2d(2 * hd, 6, 1, bias=False)
class Layer(nn.Module):
    def __init__(s, shared): super().__init__(); s.self_attn = Attn(shared)
class Inner(nn.Module):
    def __init__(s): super().__init__(); s.layers = nn.ModuleList([Layer(False), Layer(True)])
class LM(nn.Module):
    def __init__(s): super().__init__(); s.model = Inner()
lm = LM(); inject_adapter_in_model(LoraConfig(r=2, lora_alpha=4, target_modules=eval(TARGET)), lm, adapter_name="a")
sd = {}
for i in range(2):
    for p, out, inp in (("q", 8, 6), ("k", 4, 6), ("v", 4, 6), ("o", 6, 8)):
        sd[f"base_model.model.model.language_model.layers.{i}.self_attn.{p}_proj.lora_A.weight"] = torch.randn(2, inp)
        sd[f"base_model.model.model.language_model.layers.{i}.self_attn.{p}_proj.lora_B.weight"] = torch.randn(out, 2)
D = tempfile.mkdtemp(); save_file(sd, f"{D}/adapter_model.safetensors")
g = {"re": re, "torch": torch, "E2B": types.SimpleNamespace(num_attention_heads=2, num_key_value_heads=1), "L": 2}
exec(fn, g)
m = types.SimpleNamespace(model=lm)
with torch.no_grad(): g["load_trained"](m, D)
B = sd["base_model.model.model.language_model.layers.0.self_attn.q_proj.lora_B.weight"]
w = lm.model.layers[0].self_attn.q_proj_sha[1].lora_B["a"].weight[:, :, 0, 0]
assert torch.allclose(w, B[4:8]), "head 1 rows"
assert torch.allclose(lm.model.layers[1].self_attn.o_proj_conv.lora_A["a"].weight[:, :, 0, 0], sd["base_model.model.model.language_model.layers.1.self_attn.o_proj.lora_A.weight"])
print("load_trained ok")

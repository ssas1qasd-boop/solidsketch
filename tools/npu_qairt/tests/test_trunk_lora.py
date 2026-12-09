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
# merge_unload (no-LoRA graph, owner 2026-12-09): the adapter is folded into the base convs; no lora_A/lora_B module or parameter is left,
# and the outputs equal the LoRA-on model's outputs
x = torch.randn(1, 6, 1, 3)
with torch.no_grad():
    want = {i: (lm.model.layers[i].self_attn.o_proj_conv(torch.ones(1, 8, 1, 3)), lm.model.layers[i].self_attn.q_proj_sha[0](x)) for i in (0, 1)}
    g["merge_unload"](m)
    assert not [n for n, _ in lm.named_parameters() if "lora_" in n], "lora parameters left"
    assert not [n for n, mod in lm.named_modules() if hasattr(mod, "lora_A")], "lora modules left"
    for i in (0, 1):
        o, q = lm.model.layers[i].self_attn.o_proj_conv(torch.ones(1, 8, 1, 3)), lm.model.layers[i].self_attn.q_proj_sha[0](x)
        assert torch.allclose(o, want[i][0], atol=1e-5) and torch.allclose(q, want[i][1], atol=1e-5), f"merged output differs in layer {i}"
print("merge_unload ok")
# disk (runs 48286323688 / 48286328148: runner "No space left on device" after 68 min): the no-LoRA path must delete the plain base export
# (base/base.onnx + external data, ~10 GB) BEFORE it builds and exports the merged graph
import tempfile
src2 = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "trunk_lora.py")).read()
assert "def drop_base" in src2, "drop_base missing"
g2 = {"os": os, "shutil": __import__("shutil")}; exec(src2[src2.index("def drop_base"):src2.index("def calib")], g2)
T = tempfile.mkdtemp(); os.makedirs(f"{T}/base"); open(f"{T}/base/base.onnx", "w").write("x"); open(f"{T}/base/base.onnx.data", "w").write("y" * 10)
g2["drop_base"](T); assert not os.path.exists(f"{T}/base"), "base dir left"; g2["drop_base"](T)   # twice is fine
main_src = src2[src2.index("def main"):]; nl = main_src[main_src.index('TL_NOLORA'):main_src.index("mapping = {")]
assert nl.index("drop_base(out)") < nl.index("build()"), "drop_base must run before the merged graph is built"
print("drop_base ok")

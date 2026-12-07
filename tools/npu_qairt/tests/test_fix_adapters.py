import os, subprocess, sys, tempfile, torch
from safetensors.torch import load_file, save_file
d = tempfile.mkdtemp(); f = f"{d}/w.safetensors"
save_file({"l_loraA_Conv__weight": torch.arange(1 * 1 * 6 * 16, dtype=torch.float32).reshape(1, 1, 6, 16),
           "l_indices": torch.arange(3, dtype=torch.int64), "l_alpha": torch.ones(1)}, f)
FX = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "fix_adapters.py")
subprocess.run([sys.executable, FX, "--layout", "oihw", f], check=True, capture_output=True)
t = load_file(f"{d}/w_i32.safetensors")
assert t["l_loraA_Conv__weight"].shape == (16, 6, 1, 1) and t["l_loraA_Conv__weight"][3, 2, 0, 0] == 2 * 16 + 3
assert t["l_indices"].dtype == torch.int32 and t["l_alpha"].shape == (1,)
print("fix_adapters ok")
g = f"{d}/o.safetensors"; save_file({"l_loraA_Conv_.weight": torch.arange(16 * 6, dtype=torch.float32).reshape(16, 6, 1, 1)}, g)
subprocess.run([sys.executable, FX, g], check=True, capture_output=True)
w = load_file(f"{d}/o_i32.safetensors")["l_loraA_Conv_.weight"]
assert w.shape == (1, 1, 6, 16) and w[0, 0, 2, 3] == 3 * 6 + 2
print("hwio ok")

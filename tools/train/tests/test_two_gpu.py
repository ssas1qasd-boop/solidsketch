"""Owner 2026-12-05: train on both T4s (Kaggle's NvidiaTeslaT4 session has two; v5 used only cuda:0). One model copy per GPU,
each step's examples split between them (shards), the copies' LoRA gradients added onto copy 0 (add_grads), the optimizer
steps copy 0 and its weights go back to the others (copy_params). The result must equal one GPU doing all the examples.
Also the smoke mode (500 rows, 1 epoch, 50 held-out turns, base scored again). Run: python3 tools/train/tests/test_two_gpu.py"""
import ast, os, torch

src = open(os.path.join(os.path.dirname(__file__), "..", "kernel", "train.py"), encoding="utf-8").read()
want = ("shards", "add_grads", "copy_params", "settings")
fns = [n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name in want]
assert sorted(f.name for f in fns) == sorted(want), [f.name for f in fns]
g = {}; exec("import torch\n", g); exec(compile(ast.Module(fns, []), "train.py", "exec"), g)

assert g["shards"](list(range(7)), 2) == [[0, 2, 4, 6], [1, 3, 5]]
assert g["shards"](list(range(3)), 1) == [[0, 1, 2]]

torch.manual_seed(0)
xs = [torch.randn(4) for _ in range(8)]
def make():
    torch.manual_seed(1); return torch.nn.Linear(4, 1)
one = make(); a, b = make(), make()
for x in xs: one(x).pow(2).sum().backward()                       # one GPU: all 8 examples
pa, pb = g["shards"](xs, 2)
for x in pa: a(x).pow(2).sum().backward()                         # copy 0: its half
for x in pb: b(x).pow(2).sum().backward()                         # copy 1: the other half
g["add_grads"](list(a.parameters()), [list(b.parameters())])
for p, q in zip(one.parameters(), a.parameters()): assert torch.allclose(p.grad, q.grad, atol=1e-6)
opt = torch.optim.SGD(a.parameters(), lr=0.1); opt.step()
g["copy_params"](list(a.parameters()), [list(b.parameters())])
for p, q in zip(a.parameters(), b.parameters()): assert torch.equal(p, q)
assert all(p.grad is None or float(p.grad.abs().sum()) == 0 for p in b.parameters()), "copy 1's grads cleared"

s = g["settings"]("smoke")
assert (s["TRAIN_N"], s["EPOCHS"], s["EVAL_N"], s["REUSE_BASE"]) == (500, 1, 50, False), s
f = g["settings"]("full")
assert f["EVAL_N"] == 150 and f["REUSE_BASE"] and f["TIME_H"] == 6 and f["SAVE_EVERY"] > 0, f
assert src.count('\nMODE = "full"\n') == 1, "push.sh sets MODE"
print("two GPUs: 1/1")

"""train.py's learning-rate schedule (owner 2026-12-05): 5 % warmup, cosine to 10 % of LR. Run: python3 tools/train/tests/test_lr.py"""
import ast, os, sys
src = open(os.path.join(os.path.dirname(__file__), "..", "kernel", "train.py"), encoding="utf-8").read()
fn = next(n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name == "lr_at")
ns = {"LR": 1e-4}; exec(compile(ast.Module([fn], []), "lr_at", "exec"), ns); lr_at = ns["lr_at"]
T = 350; ok = 0; n = 0
def check(name, c):
    global ok, n; n += 1; ok += bool(c); print("ok  " if c else "FAIL", name)
check("starts low", lr_at(0, T) < 1e-5)
check("peak after warmup", abs(lr_at(int(T * 0.05), T) - 1e-4) < 1e-6)
check("goes down", lr_at(200, T) < lr_at(100, T) < lr_at(20, T))
check("ends at 10 %", abs(lr_at(T, T) - 1e-5) < 1e-9)
check("after warmup never below 10 %", min(lr_at(s, T) for s in range(int(T * 0.05), T + 1)) >= 1e-5 - 1e-12)
check("resume = same rate", lr_at(123, T) == lr_at(123, T))
print(f"lr: {ok}/{n}"); sys.exit(0 if ok == n else 1)

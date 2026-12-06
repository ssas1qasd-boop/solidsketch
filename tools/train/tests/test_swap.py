"""npu.py's shrink_swap (run 47561447013: calibration done, then quantize filled / because the 64 GB swap file sits on
the same disk). After calibration the swap is cut to SS_SWAP_AFTER_CALIB_GB. Run: python3 tools/train/tests/test_swap.py"""
import ast, os, sys
src = open(os.path.join(os.path.dirname(__file__), "..", "export", "npu.py"), encoding="utf-8").read()
fn = next(n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name == "shrink_swap")
ns = {"os": os, "say": lambda *a: None}; exec(compile(ast.Module([fn], []), "shrink_swap", "exec"), ns); shrink_swap = ns["shrink_swap"]
ok = 0; n = 0
def check(name, c):
    global ok, n; n += 1; ok += bool(c); print("ok  " if c else "FAIL", name)
calls = []
def run(cmd, **k): calls.append(cmd); return type("R", (), {"returncode": 0})()
check("no env: nothing done", shrink_swap({}, run) is False and calls == [])
calls.clear(); env = {"SS_SWAP_FILE": "/mnt/swapfile2", "SS_SWAP_AFTER_CALIB_GB": "24"}
check("env set: done", shrink_swap(env, run) is True)
j = [" ".join(c) for c in calls]
check("swapoff first", j and "swapoff /mnt/swapfile2" in j[0])
check("file removed before the new one", any("rm -f /mnt/swapfile2" in c for c in j)
      and [i for i, c in enumerate(j) if "rm -f" in c][0] < [i for i, c in enumerate(j) if "fallocate" in c][0])
check("new size 24G", any("fallocate -l 24G /mnt/swapfile2" in c for c in j))
check("swapon last", "swapon /mnt/swapfile2" in j[-1])
calls.clear(); env["SS_SWAP_AFTER_CALIB_GB"] = "0"
check("0 = swap off only, no new file", shrink_swap(env, run) is True and not any("fallocate" in " ".join(c) for c in calls))
def bad(cmd, **k): calls.append(cmd); return type("R", (), {"returncode": 1})()
calls.clear(); env["SS_SWAP_AFTER_CALIB_GB"] = "24"
check("swapoff fails: stops, keeps the file", shrink_swap(env, bad) is False and len(calls) == 1)
# run 47605916687: / had 31 GB before calibrate (/mnt is on / on this runner): the swap is cut once BEFORE calibrate too
calls.clear(); env = {"SS_SWAP_FILE": "/mnt/swapfile2", "SS_SWAP_AFTER_CALIB_GB": "24"}
check("before-calib key unset: nothing done", shrink_swap(env, run, "SS_SWAP_BEFORE_CALIB_GB") is False and calls == [])
env["SS_SWAP_BEFORE_CALIB_GB"] = "40"
check("before-calib 40G", shrink_swap(env, run, "SS_SWAP_BEFORE_CALIB_GB") is True
      and any("fallocate -l 40G /mnt/swapfile2" in " ".join(c) for c in calls))
src_main = src[src.index("def main("):]
check("main cuts the swap before calibrate()", 0 <= src_main.find('"SS_SWAP_BEFORE_CALIB_GB"') < src_main.find("calibrate(input_litertlm"))
print(f"swap: {ok}/{n}"); sys.exit(0 if ok == n else 1)

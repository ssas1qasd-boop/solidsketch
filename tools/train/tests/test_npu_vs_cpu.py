#!/usr/bin/env python3
"""npu_vs_cpu.py: compares the NPU build's answers with the CPU build's on the same turns (files or a fake asker).
Run: python3 tools/train/tests/test_npu_vs_cpu.py"""
import json, os, sys, tempfile
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "export"))
import npu_vs_cpu as m

d = tempfile.mkdtemp(); ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
kinds = ["right", "task", "fix:target world", "z2c:right"]
ev = [{"kind": kinds[i % 4], "messages": [{"role": "user", "content": f"q{i}"}, {"role": "assistant", "content": f'{{"a":{i}}}'}]} for i in range(100)]
evp = os.path.join(d, "ev.jsonl"); open(evp, "w").write("".join(json.dumps(r) + "\n" for r in ev))
def ans(path, wrong):
    rows = [{"got": "x" if i in wrong else r["messages"][1]["content"], "want": r["messages"][1]["content"]} for i, r in enumerate(ev)]
    json.dump({"rows": rows}, open(path, "w")); return path
cpu = ans(os.path.join(d, "cpu.json"), set(range(10)))                       # 90/100
npu_ok = ans(os.path.join(d, "npu1.json"), set(range(12)))                   # 88: within max(2, 3)
npu_bad = ans(os.path.join(d, "npu2.json"), set(range(20)))                  # 80: loses 10
out = os.path.join(d, "o.json")
check("NPU 88 vs CPU 90 passes (tolerance 3)", m.main([evp, cpu, npu_ok, out]) == 0 and json.load(open(out))["npu"] == 88)
check("NPU 80 vs CPU 90 stops (exit 5)", m.main([evp, cpu, npu_bad, out]) == 5)
r = json.load(open(out))
check("lost turns listed", r["lost"] == list(range(10, 20)) and r["agree"] == 90)
check("per kind incl. each mistake kind", set(r["by_kind"]) == {"right", "task", "fix:target world", "z2c"})
check("--tol 10 lets 80 pass", m.main([evp, cpu, npu_bad, out, "--tol", "10"]) == 0)
check("first n only", m.main([evp, cpu, npu_bad, out, "10"]) == 0 and json.load(open(out))["n"] == 10)
json.dump({"rows": [{"got": "", "want": "other"}] * 100}, open(os.path.join(d, "bad.json"), "w"))
try: m.main([evp, cpu, os.path.join(d, "bad.json"), out]); check("answers for other turns refused", False)
except SystemExit as e: check("answers for other turns refused", "PROBLEM" in str(e))
fake = lambda path: (lambda q: '{"a":%s}' % q[-1]["content"][1:] if path.endswith("cpu.litertlm") else "nope")
check("a .litertlm side runs through the asker", m.main([evp, os.path.join(d, "cpu.litertlm"), npu_ok, out], asker_of=fake) == 5
      and json.load(open(out))["cpu"] == 100)
print(f"npu vs cpu: {ok}/{n}"); sys.exit(0 if ok == n else 1)

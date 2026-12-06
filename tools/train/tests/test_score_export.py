#!/usr/bin/env python3
"""score_export.py: the exported file's answers on 20 held-out turns pass when close to the training score, stop when
near the base (training lost in the export) or far below training, and refuse a held-out set that does not match.
Run: python3 tools/train/tests/test_score_export.py"""
import json, os, sys, tempfile
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "export"))
import score_export as s

d = tempfile.mkdtemp()
rows = [{"kind": "fix", "messages": [{"role": "user", "content": f"q{i}"}, {"role": "assistant", "content": f'{{"a":{i}}}'}]} for i in range(200)]
evp = os.path.join(d, "eval.jsonl"); open(evp, "w").write("".join(json.dumps(r) + "\n" for r in rows))
held = s.held_out(rows)
want = {r["messages"][0]["content"]: r["messages"][1]["content"] for r in rows}
# stage: trained right on 17 of the first 20, base right on none
tr = [{"got": r["messages"][1]["content"] if i % 20 not in (3, 7, 11) else "x", "want": r["messages"][1]["content"]} for i, r in enumerate(held)]
ba = [{"got": "nope", "want": r["messages"][1]["content"]} for r in held]
stp = os.path.join(d, "eval.json"); json.dump({"trained": {"rows": tr}, "base": {"rows": ba}}, open(stp, "w"))
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond)
    if not cond: print("FAIL:", name)
def run(right):   # an exported model that answers `right` of the 20 correctly
    k = {"i": 0}
    def asker(_):
        def ask(u):
            k["i"] += 1; return want[u[-1]["content"]] if k["i"] <= right else "{}"
        return ask
    return s.main(["m", evp, stp, os.path.join(d, "o.json"), str(N)], asker=asker)
N = 20
check("expected from eval.json: training 17, base 0", s.expected(held[:20], json.load(open(stp)), 20) == (17, 0))
check("17/20: passes", run(17) == 0)
check("15/20 (training 17, close): passes", run(15) == 0)
check("13/20: not close, stops", run(13) == 5)
check("1/20: near the base, stops (training lost)", run(1) == 4)
check("score file written", json.load(open(os.path.join(d, "o.json")))["n"] == 20)
# review 2026-12-06: 100 turns by default, margins grow with n
check("thresholds: 20 -> (3, 2), 100 -> (5, 10)", s.thresholds(20) == (3, 2) and s.thresholds(100) == (5, 10))
check("verdict at 100: 80 vs training 85 passes, 79 stops, 10 near base 0 stops",
      s.verdict(80, 85, 0, 100)[0] == 0 and s.verdict(79, 85, 0, 100)[0] == 5 and s.verdict(10, 85, 0, 100)[0] == 4)
N = 100
def run100(right):
    k = {"i": 0}
    def asker(_):
        def ask(u):
            k["i"] += 1; return want[u[-1]["content"]] if k["i"] <= right else "{}"
        return ask
    return s.main(["m", evp, stp, os.path.join(d, "o100.json")], asker=asker)
# a stage eval.json with 150 rows: trained right on 85 of the first 100
tr100 = [{"got": r["messages"][1]["content"] if i < 85 or i >= 100 else "x", "want": r["messages"][1]["content"]} for i, r in enumerate(held[:150])]
json.dump({"trained": {"rows": tr100}, "base": {"rows": ba[:150]}}, open(stp, "w"))
check("default n is 100", run100(85) == 0 and json.load(open(os.path.join(d, "o100.json")))["n"] == 100)
check("100 turns: 75 stops", run100(75) == 5)
bad = json.load(open(stp)); bad["trained"]["rows"][0]["want"] = "other"; json.dump(bad, open(stp, "w"))
check("held-out set mismatch: refused", run(17) == 3)
print(f"score of the exported file: {ok}/{n}"); sys.exit(0 if ok == n else 1)

#!/usr/bin/env python3
"""score_assets.py (owner 2026-12-06 11:45 Cairo, #2): the first 20 of the 150 held-out turns, in the app format (system,
user, want, kind), for the debug score screen's asset; the same 20 and order as score_export.py; never committed.
Run: python3 tools/train/tests/test_score_assets.py"""
import json, os, sys, tempfile
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "export"))
import score_assets as a, score_export as s

d = tempfile.mkdtemp()
rows = [{"kind": "task" if i % 3 else "fix:unknown part", "sample": f"s{i}", "messages": [{"role": "system", "content": f"SYS{i % 2}"},
        {"role": "user", "content": f"q{i}"}, {"role": "assistant", "content": f'{{"a":{i}}}'}]} for i in range(200)]
evp = os.path.join(d, "eval.jsonl"); open(evp, "w").write("".join(json.dumps(r) + "\n" for r in rows))
out = os.path.join(d, "held.json")
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond)
    if not cond: print("FAIL:", name)
check("exit 0", a.main([evp, out]) == 0)
j = json.load(open(out))
held = s.held_out(rows)[:20]
check("20 turns", len(j["turns"]) == 20)
check("same order as score_export", [t["user"] for t in j["turns"]] == [r["messages"][1]["content"] for r in held])
check("want = the answer", all(t["want"] == r["messages"][2]["content"] for t, r in zip(j["turns"], held)))
check("system kept", all(t["system"] == r["messages"][0]["content"] for t, r in zip(j["turns"], held)))
check("kind kept", all(t["kind"] == r["kind"] for t, r in zip(j["turns"], held)))
check("n option", a.main([evp, out, "5"]) == 0 and len(json.load(open(out))["turns"]) == 5)
check("source sha256 noted", len(json.load(open(out))["eval_sha256"]) == 64)
print(f"score assets: {ok}/{n}"); sys.exit(0 if ok == n else 1)

#!/usr/bin/env python3
"""Clean held-out subset (stage 4 prep, 2026-12-06): train-evalsets try 1 found 18 of the 150 held-out turns in a training
file. Every stage must also report its score on the turns never in training. frozen.held_out_clean() gives their indices
from the manifest (held_out_leak), build.py writes them as held_out_clean, and evalsets/clean.py scores an eval.json
(train.py's base/trained rows, the 150 in order) on all 150 and on the clean ones. No GPU, no network.
Run: python3 tools/train/tests/test_clean_subset.py"""
import json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, "..")
sys.path.insert(0, os.path.join(TR, "evalsets"))
import frozen
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp()
KINDS = ["right", "task", "fix:unknown part"]
leak = [{"i": i, "sample": f"plate-{i:03d}", "kind": KINDS[i % 3], "found": ["solidsketch-ai-train-v2:prompt"]} for i in range(0, 150, 8)][:18]
man = {"version": 1, "sets": {"dev": {"n": 300}}, "held_out_leak": leak}
json.dump(man, open(f"{D}/manifest.json", "w"))
clean = frozen.held_out_clean(f"{D}/manifest.json")
check("18 leaked -> 132 clean indices, none of them leaked", len(clean) == 132 and not set(clean) & {x["i"] for x in leak}
      and clean == sorted(clean) and all(0 <= i < 150 for i in clean))
check("no manifest -> no clean subset (None, not all 150)", frozen.held_out_clean(f"{D}/none.json") is None)
# an eval.json as train.py writes it: base + trained, rows in the 150's order; leaked turns right, clean ones half right
def rows(good):
    return [{"kind": KINDS[i % 3], "got": "A" if good(i) else "B", "want": "A"} for i in range(150)]
leaked = {x["i"] for x in leak}
ev = {"base": {"exact": 0, "n": 150, "rows": rows(lambda i: i in leaked)},
      "trained": {"exact": 0, "n": 150, "rows": rows(lambda i: i in leaked or i % 2 == 1)}}
json.dump(ev, open(f"{D}/eval.json", "w"))
s = frozen.clean_score(ev["trained"]["rows"], clean)
want_clean = sum(1 for i in clean if i % 2 == 1)
check("clean_score counts only the clean turns", s == (want_clean, 132))
r = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "clean.py"), f"{D}/manifest.json", f"{D}/eval.json", "--json", f"{D}/c.json"],
                   capture_output=True, text=True)
out = json.load(open(f"{D}/c.json")) if r.returncode == 0 else {}
check("clean.py: all 150 and clean 132 for base and trained", r.returncode == 0 and out.get("eval.json", {}).get("base") ==
      {"all": [18, 150], "clean": [0, 132]} and out["eval.json"]["trained"]["clean"] == [want_clean, 132], )
check("clean.py prints a table row per model", "| eval.json base |" in r.stdout and f"{want_clean}/132" in r.stdout)
# a dev-set eval (EVALSETS_DS: 300 rows, the 150 first) is scored on its first 150 only
ev2 = {"trained": {"rows": rows(lambda i: i % 2 == 1) + [{"kind": "right", "got": "A", "want": "A"}] * 150}}
json.dump(ev2, open(f"{D}/eval300.json", "w"))
r = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "clean.py"), f"{D}/manifest.json", f"{D}/eval300.json", "--json", f"{D}/c2.json"],
                   capture_output=True, text=True)
check("a 300-row dev eval: clean subset from its first 150", r.returncode == 0 and json.load(open(f"{D}/c2.json"))["eval300.json"]["trained"]["clean"] == [want_clean, 132])
# rows that are not the 150 in order (kind of a leaked turn differs) -> PROBLEM, exit 1
bad = {"trained": {"rows": [{"kind": "howto", "got": "A", "want": "A"}] * 150}}
json.dump(bad, open(f"{D}/bad.json", "w"))
r = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "clean.py"), f"{D}/manifest.json", f"{D}/bad.json"], capture_output=True, text=True)
check("rows not in the 150's order: PROBLEM, exit 1", r.returncode == 1 and "PROBLEM" in r.stdout)
r = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "clean.py"), f"{D}/manifest.json", f"{D}/short.json"], capture_output=True, text=True)
check("missing eval file: PROBLEM, exit 1", r.returncode == 1)
print(f"clean subset: {ok}/{n}"); sys.exit(0 if ok == n else 1)

#!/usr/bin/env python3
"""Clean held-out score (stage 4 prep, 2026-12-06). train-evalsets try 1 found 18 of the 150 held-out turns in a training
file, so a stage's score on the 150 can be inflated. This scores each model of train.py eval.json files (base, trained;
rows {kind, got, want} in the 150's order, or a dev-set eval whose first 150 rows are the same) on all 150 and on the
clean subset only (frozen.held_out_clean: the turns never in training). Checks that each leaked turn's kind matches its
row, so rows in another order are refused (PROBLEM, exit 1).
Usage: clean.py <manifest.json> <eval.json>... [--json out.json]"""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from frozen import held_out_clean, clean_score, HELD_N
from tables import same


def main(argv):
    js = None
    if "--json" in argv: i = argv.index("--json"); js = argv[i + 1]; argv = argv[:i] + argv[i + 2:]
    man, files = argv[0], argv[1:]
    clean = held_out_clean(man)
    if clean is None: print(f"PROBLEM: no manifest {man} (plan=train-evalsets)"); return 1
    leak = json.load(open(man, encoding="utf-8")).get("held_out_leak", [])
    out = {}; lines = [f"| model | all {HELD_N} | clean {len(clean)} (never in training) |", "|---|---|---|"]; rc = 0
    for f in files:
        name = os.path.basename(f)
        if not os.path.isfile(f): print(f"PROBLEM: {f} not found"); rc = 1; continue
        ev = json.load(open(f, encoding="utf-8")); out[name] = {}
        for model in ("base", "trained"):
            rows = (ev.get(model) or {}).get("rows")
            if not rows: continue
            if len(rows) < HELD_N: print(f"PROBLEM: {name} {model}: {len(rows)} rows, not the {HELD_N} held-out turns"); rc = 1; continue
            rows = rows[:HELD_N]
            bad = [x["i"] for x in leak if x.get("kind") and rows[x["i"]].get("kind") != x["kind"]]
            if bad: print(f"PROBLEM: {name} {model}: rows are not the 150 in train.py's order (kind differs at {bad[:5]})"); rc = 1; continue
            a = [sum(1 for r in rows if same(r["got"], r["want"])), HELD_N]; c = list(clean_score(rows, clean))
            out[name][model] = {"all": a, "clean": c}
            lines.append(f"| {name} {model} | {a[0]}/{a[1]} ({100 * a[0] / a[1]:.0f} %) | {c[0]}/{c[1]} ({100 * c[0] / max(1, c[1]):.0f} %) |")
    print("\n".join(lines))
    if js: json.dump(out, open(js, "w"), indent=1)
    return rc


if __name__ == "__main__":
    a = sys.argv[1:]
    if len(a) < 2: print(__doc__); sys.exit(2)
    sys.exit(main(a))

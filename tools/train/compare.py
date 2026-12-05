#!/usr/bin/env python3
"""Owner 2026-12-04: versions side by side on the same 150 held-out turns: base -> trained exact match, per kind
(right = map line, task = task call, fix = mistake -> fix, howto = user guide question). A missing eval.json: "running".
Usage: python3 tools/train/compare.py v1/eval.json v2/eval.json"""
import json, os, sys
sys.path.insert(0, os.path.dirname(__file__))
from metrics import table

NAMES = {"right": "map line", "task": "task call", "fix": "fix", "howto": "user guide question"}


def load(p):
    return json.load(open(p)) if os.path.isfile(p) else None


def cell(res, stage, kind=None):
    if res is None or stage not in res: return "running"
    r = res[stage]
    ok, n = (r["exact"], r["n"]) if kind is None else tuple(r["by_kind"].get(kind, [0, 0]))
    return f"{ok}/{n} ({100 * ok / n:.0f} %)" if n else "–"


def main(paths):
    vs = [load(p) for p in paths]
    named = os.environ.get("SS_NAMES")   # e.g. "stage 1,stage 2" (pull.sh); default v1, v2, ...
    names = named.split(",") if named else [f"v{i + 1}" for i in range(len(vs))]
    kinds = sorted({k for v in vs if v for st in ("base", "trained") if st in v for k in v[st]["by_kind"]},
                   key=lambda k: list(NAMES).index(k) if k in NAMES else 9)
    head = "| Kind | Base | " + " | ".join(names[i] if named else f"{names[i]} trained" for i in range(len(vs))) + " |"
    print(head); print("|" + "---|" * (2 + len(vs)))
    base = next((v for v in vs if v), None)
    for k in [None] + kinds:
        print(f"| {'all 150' if k is None else NAMES.get(k, k)} | {cell(base, 'base', k)} | " +
              " | ".join(cell(v, "trained", k) for v in vs) + " |")
    # owner 2026-12-04: progress below a full exact match (tools/train/metrics.py), from the saved answers
    for i, v in enumerate(vs):
        for st in ("base", "trained"):
            if not v or st not in v or "rows" not in v[st]: continue
            print(f"\n{'Base' if st == 'base' else (names[i] if named else f'{names[i]} trained')}: valid line / right tool / right target+ids / numbers ±0.01 / exact")
            print("| Kind | n | valid | tool | ids | numbers | exact |"); print("|---|---|---|---|---|---|---|")
            t = table(v[st]["rows"])
            for k in sorted(t, key=lambda k: list(NAMES).index(k) if k in NAMES else 9):
                print(f"| {NAMES.get(k, k)} | {t[k]['n']} | " + " | ".join("–" if t[k][m] is None else str(t[k][m])
                                                                     for m in ("valid", "tool", "ids", "nums", "exact")) + " |")
    if not named: print("\nv1 was trained on data with 6 CS-4L60 exam-answer turns: never used for the CS-4L60 demo, never shipped.")


if __name__ == "__main__":
    main(sys.argv[1:])

#!/usr/bin/env python3
"""Owner 2026-12-04: versions side by side on the same 150 held-out turns: base -> trained exact match, per kind
(right = map line, task = task call, fix = mistake -> fix, howto = user guide question). A missing eval.json: "running".
Usage: python3 tools/train/compare.py v1/eval.json v2/eval.json"""
import json, os, sys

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
    kinds = sorted({k for v in vs if v for st in ("base", "trained") if st in v for k in v[st]["by_kind"]},
                   key=lambda k: list(NAMES).index(k) if k in NAMES else 9)
    head = "| Kind | Base | " + " | ".join(f"v{i + 1} trained" for i in range(len(vs))) + " |"
    print(head); print("|" + "---|" * (2 + len(vs)))
    base = next((v for v in vs if v), None)
    for k in [None] + kinds:
        print(f"| {'all 150' if k is None else NAMES.get(k, k)} | {cell(base, 'base', k)} | " +
              " | ".join(cell(v, "trained", k) for v in vs) + " |")
    print("\nv1 was trained on data with 6 CS-4L60 exam-answer turns: never used for the CS-4L60 demo, never shipped.")


if __name__ == "__main__":
    main(sys.argv[1:])

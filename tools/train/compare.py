#!/usr/bin/env python3
"""Owner 2026-12-04: versions side by side on the same 150 held-out turns: base -> trained exact match, per kind
(right = map line, task = task call, fix = mistake -> fix, howto = user guide question). A missing eval.json: "running".
Usage: python3 tools/train/compare.py v1/eval.json v2/eval.json"""
import json, os, sys
sys.path.insert(0, os.path.dirname(__file__)); sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "evalsets"))
from metrics import table
from frozen import z2c_eval, MANIFEST, held_out_clean, clean_score, HELD_N

NAMES = {"right": "map line", "task": "task call", "fix": "fix", "howto": "user guide question"}


def load(p):
    return json.load(open(p)) if os.path.isfile(p) else None


def cell(res, stage, kind=None):
    if res is None or stage not in res: return "running"
    r = res[stage]
    ok, n = (r["exact"], r["n"]) if kind is None else tuple(r.get("by_kind", {}).get(kind, [0, 0]))
    return f"{ok}/{n} ({100 * ok / n:.0f} %)" if n else "–"


def main(paths):
    vs = [load(p) for p in paths]
    named = os.environ.get("SS_NAMES")   # e.g. "stage 1,stage 2" (pull.sh); default v1, v2, ...
    names = named.split(",") if named else [f"v{i + 1}" for i in range(len(vs))]
    kinds = sorted({k for v in vs if v for st in ("base", "trained") if st in v for k in v[st].get("by_kind", {})},
                   key=lambda k: list(NAMES).index(k) if k in NAMES else 9)
    head = "| Kind | Base | " + " | ".join(names[i] if named else f"{names[i]} trained" for i in range(len(vs))) + " |"
    print(head); print("|" + "---|" * (2 + len(vs)))
    base = next((v for v in vs if v), None)
    for k in [None] + kinds:
        print(f"| {'factory 150' if k is None else NAMES.get(k, k)} | {cell(base, 'base', k)} | " +
              " | ".join(cell(v, "trained", k) for v in vs) + " |")
    # owner 2026-12-06 rule 1: every stage also on the clean subset (turns never in a training file), from the saved answers
    clean = held_out_clean(os.environ.get("SS_FROZEN_MANIFEST") or MANIFEST)
    def ccell(v, st):
        r = ((v or {}).get(st) or {}).get("rows")
        if not r: return "–"
        if len(r) < HELD_N: return f"{len(r)} rows, not {HELD_N}"
        ok, n = clean_score(r[:HELD_N], clean); return f"{ok}/{n} ({100 * ok / n:.0f} %)"
    if clean:
        print(f"| clean {len(clean)} (never in training) | {ccell(base, 'base')} | " + " | ".join(ccell(v, "trained") for v in vs) + " |")
    # review item #5: Zero-to-CAD on its own row (the 100 frozen turns, manifest z2c_eval); "-" = that run did not score it
    frz = z2c_eval(os.environ.get("SS_FROZEN_MANIFEST") or MANIFEST); want = frz["sig"] if frz else None
    def zcell(v, st):
        z = (v or {}).get("z2c") or {}; r = z.get(st)
        if not r: return "–"
        if want and z.get("sig") != want: return "other turns (not the frozen 100)"
        return f"{r['exact']}/{r['n']} ({100 * r['exact'] / r['n']:.0f} %)" if r.get("n") else "–"
    zb = next((v for v in vs if v and (v.get("z2c") or {}).get("base")), None)
    print(f"| Zero-to-CAD 100 | {zcell(zb, 'base')} | " + " | ".join(zcell(v, "trained") for v in vs) + " |")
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

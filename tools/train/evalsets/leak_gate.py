#!/usr/bin/env python3
"""Review 2026-12-06: refuses training files that hold a frozen dev/test sample or prompt (tools/train/evalsets/manifest.json).
Run on every train.jsonl before it is uploaded (run.sh, stage2.sh) and by calib.py --scan. Exit 1 with the reasons.
Usage: leak_gate.py <train.jsonl>... [--manifest path]"""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from frozen import Frozen, MANIFEST


def main(argv):
    m = MANIFEST
    if "--manifest" in argv: i = argv.index("--manifest"); m = argv[i + 1]; argv = argv[:i] + argv[i + 2:]
    fz = Frozen(m); print(fz.note()); bad = 0
    for p in argv:
        rows = [json.loads(l) for l in open(p, encoding="utf-8") if l.strip()]
        why = [w for w in (fz.why(r) for r in rows) if w]; bad += len(why)
        print(f"{p}: {len(rows)} rows, {len(why)} frozen" + (f" (e.g. {why[0]})" if why else ""))
    if bad: print(f"PROBLEM: leak gate: {bad} training rows are in the frozen eval sets"); return 1
    print("leak gate: OK"); return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

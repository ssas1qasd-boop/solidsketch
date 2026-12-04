#!/usr/bin/env python3
"""Zero-to-CAD after conversion and the build/check gate (owner 2026-12-04: at least 500 each of revolve, loft, sweep, shell,
fillet/chamfer, patterns, holes/threads after the gate; about 10,000 training and 1,000 exam). Reads each shard's
done.jsonl (convert.py: uuid, split, ops, ok, why), its gate's ok markers (<gate>/z2c*/<id8>/ok) and z2c-failed.tsv.
Usage: python3 tools/z2c/summary.py <shard dir>...   (each holds conv/done.jsonl and gate/)"""
import collections, glob, json, os, sys

OPS = ["revolve", "loft", "sweep", "shell", "fillet/chamfer", "patterns", "holes/threads", "extrude"]


def main(dirs):
    rows = {}; passed = set(); gate_why = collections.Counter()
    for d in dirs:
        for l in open(os.path.join(d, "conv", "done.jsonl"), encoding="utf-8"):
            try: r = json.loads(l)
            except ValueError: continue
            rows[r["uuid"]] = r
        passed |= {os.path.basename(os.path.dirname(p)) for p in glob.glob(os.path.join(d, "gate", "z2c*", "*", "ok"))}
        f = os.path.join(d, "gate", "z2c-failed.tsv")
        if os.path.isfile(f):
            for l in open(f, encoding="utf-8"):
                gate_why[l.split("\t", 1)[-1].strip().split(":")[0][:60]] += 1
    t = {k: collections.Counter() for k in OPS}; tot = collections.Counter(); conv_why = collections.Counter()
    for r in rows.values():
        ok = r["ok"] and r["uuid"][:8] in passed; sp = r["split"]
        tot[sp, "picked"] += 1; tot[sp, "converted"] += r["ok"]; tot[sp, "passed"] += ok
        if not r["ok"]: conv_why[(r["why"] or "")[:70]] += 1
        for o in r["ops"]:
            if o in t: t[o]["picked"] += 1; t[o]["converted"] += r["ok"]; t[o][sp] += ok
    print("| Operation | Picked | Converted | Passed: training | Passed: exam |\n|---|---|---|---|---|")
    for o in OPS:
        c = t[o]; flag = " ⚠" if o != "extrude" and c["train"] < 500 else ""
        print(f"| {o} | {c['picked']} | {c['converted']} | {c['train']}{flag} | {c['exam']} |")
    for sp, name in (("train", "training"), ("exam", "exam")):
        print(f"\n{name}: {tot[sp, 'picked']} picked, {tot[sp, 'converted']} converted, {tot[sp, 'passed']} passed the gate")
    print("\n| Not converted because | Samples |\n|---|---|"); [print(f"| {k} | {v} |") for k, v in conv_why.most_common(12)]
    print("\n| Failed the gate because | Samples |\n|---|---|"); [print(f"| {k} | {v} |") for k, v in gate_why.most_common(12)]


if __name__ == "__main__":
    main(sys.argv[1:])

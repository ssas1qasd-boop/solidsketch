#!/usr/bin/env python3
"""Owner 2026-12-05: Zero-to-CAD in the training mix. After the turns (AiMistakeFactoryTest.synthetic per shard), the samples
whose correct map was accepted (they have map-line turns), per operation, against the owner's 500; and the turns per kind.
Each shard dir holds turns.jsonl, clean_maps.txt and ops.tsv (id8 <tab> ops comma-joined, from the gate's features.json).
Usage: python3 tools/z2c/turns_summary.py <shard dir>..."""
import collections, json, os, sys

OPS = ["revolve", "loft", "sweep", "shell", "fillet/chamfer", "patterns", "holes/threads", "extrude"]


def summary(dirs):
    ops = {}; used = set(); kinds = collections.Counter(); maps = [0, 0]
    for d in dirs:
        for l in open(os.path.join(d, "ops.tsv"), encoding="utf-8"):
            i, o = l.rstrip("\n").split("\t"); ops[i] = o.split(",") if o else []
        for l in open(os.path.join(d, "turns.jsonl"), encoding="utf-8"):
            t = json.loads(l); kinds[t["kind"].split(":")[0]] += 1
            if t["kind"] == "right": used.add(t["sample"].split("/")[-1])
        head = open(os.path.join(d, "clean_maps.txt"), encoding="utf-8").readline().split()
        maps[0] += int(head[0]); maps[1] += int(head[3])
    per = collections.Counter(o for i in used for o in ops.get(i, []))
    rows = [f"| {o} | {per[o]}{' ⚠' if o != 'extrude' and per[o] < 500 else ''} |" for o in OPS]
    return "\n".join(["| Operation | Samples in the turns |", "|---|---|"] + rows +
                     [f"\nmaps accepted as they are: {maps[1]} of {maps[0]}; samples with turns: {len(used)}",
                      "turns: " + ", ".join(f"{k} {v}" for k, v in sorted(kinds.items()))])


if __name__ == "__main__":
    print(summary(sys.argv[1:]))

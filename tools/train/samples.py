#!/usr/bin/env python3
"""Owner 2026-12-05: 3 held-out turns with the base answer, the trained answer and the expected one side by side, so the
base score can be checked by eye (one turn of each kind first). Usage: python3 tools/train/samples.py eval.json [n]"""
import json, sys


def pick(res, n=3):
    b, t = res["base"]["rows"], res["trained"]["rows"]
    idx, kinds = [], set()
    for i, r in enumerate(t):                     # one of each kind first, then in order
        k = r["kind"].split(":")[0]
        if k not in kinds and len(idx) < n: kinds.add(k); idx.append(i)
    idx += [i for i in range(len(t)) if i not in idx][:n - len(idx)]
    out = []
    for i in idx[:n]:
        bb = next((x for x in b if x["want"] == t[i]["want"] and x["kind"] == t[i]["kind"]), None)
        out.append({"kind": t[i]["kind"], "want": t[i]["want"], "base": bb["got"] if bb else "(not scored)", "trained": t[i]["got"]})
    return out


if __name__ == "__main__":
    res = json.load(open(sys.argv[1])); n = int(sys.argv[2]) if len(sys.argv) > 2 else 3
    for j, s in enumerate(pick(res, n), 1):
        print(f"### {j}. {s['kind']}\nexpected: {s['want']}\nbase:     {s['base'][:600]}\ntrained:  {s['trained'][:600]}\n")

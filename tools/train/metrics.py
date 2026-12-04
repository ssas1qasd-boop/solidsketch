#!/usr/bin/env python3
"""Owner 2026-12-04: progress below a full exact match, per kind, computed on the host from the answers the kernel saves
(eval.json "rows": kind, got, want), so a new metric never costs GPU time.
  valid: the answer parses as that kind's line (map line / fix: {"name", "call": {"tool"}}; task: {"tool"}; howto: {"answer"})
  tool:  valid and the same tool
  ids:   right tool and every non-number value (name, body names, op, edges, plane, booleans) the same, none missing or extra
  nums:  every number of the wanted line there, within 0.01 (none extra)
  exact: the same JSON (train.py's same())
howto has no tool, ids or numbers (None). Tested by tools/train/tests/test_metrics.py."""
import json

TOL = 0.01


def shape(kind, s):
    try: o = json.loads(s)
    except Exception: return None
    if not isinstance(o, dict): return None
    if kind == "howto": return o if isinstance(o.get("answer"), str) else None
    if kind == "task": return o if isinstance(o.get("tool"), str) else None
    c = o.get("call")
    return o if isinstance(o.get("name"), str) and isinstance(c, dict) and isinstance(c.get("tool"), str) else None


def leaves(x, path=()):
    if isinstance(x, dict):
        for k, v in x.items(): yield from leaves(v, path + (k,))
    elif isinstance(x, list):
        for i, v in enumerate(x): yield from leaves(v, path + (i,))
    else: yield path, x


def is_num(v): return isinstance(v, (int, float)) and not isinstance(v, bool)


def check(kind, got, want):
    k = kind.split(":")[0]; g = shape(k, got); w = shape(k, want)
    try: exact = int(json.loads(got) == json.loads(want))
    except Exception: exact = int(got.strip() == want.strip())
    if k == "howto": return {"valid": int(g is not None), "tool": None, "ids": None, "nums": None, "exact": exact}
    if g is None or w is None: return {"valid": 0, "tool": 0, "ids": 0, "nums": 0, "exact": exact}
    tool = lambda o: o["tool"] if k == "task" else o["call"]["tool"]
    lg, lw = dict(leaves(g)), dict(leaves(w))
    ids = lambda L: {p: v for p, v in L.items() if not is_num(v)}
    nums = lambda L: {p: v for p, v in L.items() if is_num(v)}
    ng, nw = nums(lg), nums(lw)
    right_tool = int(tool(g) == tool(w))
    r = {"valid": 1, "tool": right_tool, "ids": int(bool(right_tool) and ids(lg) == ids(lw)),
         "nums": int(ng.keys() == nw.keys() and all(abs(ng[p] - nw[p]) <= TOL for p in nw))}
    r["exact"] = exact * r["ids"] * r["nums"]   # Python's true == 1: a boolean for a number is no exact match
    return r


def table(rows):
    """{kind: {n, valid, tool, ids, nums, exact}} (None where the kind has no such metric)."""
    out = {}
    for r in rows:
        k = r["kind"].split(":")[0]; c = check(k, r["got"], r["want"])
        t = out.setdefault(k, {"n": 0, **{m: (None if v is None else 0) for m, v in c.items()}})
        t["n"] += 1
        for m, v in c.items():
            if v is not None: t[m] += v
    return out

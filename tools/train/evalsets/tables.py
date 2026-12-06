#!/usr/bin/env python3
"""Review 2026-12-06 eval item f: per-kind score tables for every stage on the same frozen sets. Rows: all, factory,
Zero-to-CAD, each new mistake kind, and factory / Zero-to-CAD by kind group (map line, task call, fix, how-to); columns:
the stages in the order given (base, stage1, ...). A cell = exact/n and % with a 95 % Wilson interval, so a difference
smaller than the intervals is not read as real. Answers come from tools/train/kernel/score.py (answers/<stage>.json:
{"dev": [answer...], "test": [answer...]} in set order, "sha256" of the set file it answered); a stage that did not answer
a set shows "-". The test table is for the final report only, never for a decision (docs/ai/STAGE4.md).
Usage: tables.py <sets dir (dev.jsonl, test.jsonl)> <answers dir> [stage ...] [--json out.json]"""
import json, math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from frozen import NEW_KINDS, file_sha, domain, answer_text

GROUP = {"right": "map line", "task": "task call", "fix": "fix", "howto": "how-to"}


def same(a, b):
    try: return json.loads(a) == json.loads(b)
    except Exception: return str(a).strip() == str(b).strip()


def wilson(k, n, z=1.96):
    if n == 0: return 0.0, 0.0
    p = k / n; d = 1 + z * z / n; c = (p + z * z / (2 * n)) / d; e = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / d
    return max(0.0, c - e), min(1.0, c + e)


def keys(r):
    d = r.get("domain") or domain(r); g = (r.get("kind") or "?").split(":")[0]
    out = ["all", d]
    if d == "factory" and r.get("set", "dev") == "dev":   # the 150 held-out turns: with and without those found in training
        out.append("factory, found in training" if r.get("leak") else "factory, never in training")
    if d in ("factory", "z2c"): out.append(f"{d} {GROUP.get(g, g)}")
    return out


def table(rows, answers):
    """{row key: [ok, n]} for one stage's answers (None = not answered)."""
    if answers is None: return None
    t = {}
    for r, a in zip(rows, answers):
        good = same(a, answer_text(r))
        for k in keys(r): c = t.setdefault(k, [0, 0]); c[0] += good; c[1] += 1
    return t


def order(rows):
    ks = []
    for r in rows:
        for k in keys(r):
            if k not in ks: ks.append(k)
    first = ["all", "factory", "z2c"] + list(NEW_KINDS)
    return [k for k in first if k in ks] + sorted(k for k in ks if k not in first)


def cell(c):
    if c is None: return "-"
    k, n = c; lo, hi = wilson(k, n)
    return f"{k}/{n} ({100 * k / n:.0f} %, {100 * lo:.0f}-{100 * hi:.0f})" if n else "-"


def main(argv):
    js = None
    if "--json" in argv: i = argv.index("--json"); js = argv[i + 1]; argv = argv[:i] + argv[i + 2:]
    sets, ans = argv[0], argv[1]
    stages = argv[2:] or sorted(os.path.splitext(f)[0] for f in os.listdir(ans) if f.endswith(".json"))
    out = {}; text = []
    for name in ("dev", "test"):
        p = os.path.join(sets, f"{name}.jsonl")
        if not os.path.isfile(p): continue
        rows = [json.loads(l) for l in open(p, encoding="utf-8") if l.strip()]; sha = file_sha(p); res = {}
        for st in stages:
            f = os.path.join(ans, f"{st}.json"); a = json.load(open(f, encoding="utf-8")) if os.path.isfile(f) else {}
            got = a.get(name)
            if got is not None and (len(got) != len(rows) or a.get("sha256", {}).get(name) not in (None, sha)):
                raise SystemExit(f"PROBLEM: {st} answered another {name} set (rows {len(got)} of {len(rows)} or sha256 differs)")
            res[st] = table(rows, got)
        out[name] = res
        text.append(f"\n### {name} ({len(rows)} turns{', final report only' if name == 'test' else ''})\n")
        text.append("| part | " + " | ".join(stages) + " |"); text.append("|---|" + "---|" * len(stages))
        for k in order(rows): text.append(f"| {k} | " + " | ".join(cell(res[s][k] if res[s] else None) for s in stages) + " |")
    print("\n".join(text))
    if js: json.dump(out, open(js, "w"), indent=1)
    return 0


if __name__ == "__main__":
    a = sys.argv[1:]
    if len(a) < 2: print(__doc__); sys.exit(2)
    sys.exit(main(a))

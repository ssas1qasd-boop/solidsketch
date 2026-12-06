#!/usr/bin/env python3
"""Owner 2026-12-05 17:48: stage 2's training rows = Zero-to-CAD + the four new factory mistake kinds + REPLAY of stage 1
(against forgetting: the plate risk in the stage 1 report). Writes exactly <n> rows (so the kernel's pick() keeps them all):
  - replay: <replay_frac> of n, random rows of stage 1's train.jsonl (dataset solidsketch-ai-train-v2, its train split only);
  - new kinds: the fix turns of the four new kinds in the stage 2 mix, balanced per kind, at most <new_cap>;
  - the rest from the other stage 2 mix rows, each kind its share (the kernel's own pick() rule).
Appends the counts to <out>/mix.md. Usage: stage2_mix.py <mix dir> <stage1 train.jsonl> <out dir> [n] [replay_frac] [new_cap]"""
import collections, json, os, random, sys
from app_format import to_app, full_prompt
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "evalsets"))
from frozen import Frozen

NEW = ("fix:same feature twice", "fix:subtractKeep reversed", "fix:revolve missing points", "fix:revolve negative r",
       "fix:target world")


def share(rows, n, rnd):
    """The kernel's pick(): each kind its share, at least one of each, shuffled."""
    if n >= len(rows): out = list(rows); rnd.shuffle(out); return out
    by = collections.defaultdict(list)
    for r in rows: by[r["kind"]].append(r)
    want = {k: max(1, round(n * len(v) / len(rows))) for k, v in by.items()}
    while sum(want.values()) > n: want[max(want, key=want.get)] -= 1
    while sum(want.values()) < n: want[max(by, key=lambda k: len(by[k]) - want[k])] += 1
    out = []
    for k in sorted(by): v = list(by[k]); rnd.shuffle(v); out += v[:want[k]]
    rnd.shuffle(out); return out


def main(mix, stage1, out, n=2800, frac=0.25, cap=300, seed=2):
    rnd = random.Random(seed)
    load = lambda p: [json.loads(l) for l in open(p, encoding="utf-8") if l.strip()]
    z = [to_app(r) for r in load(f"{mix}/train.jsonl")]; s1 = [to_app(r) for r in load(stage1)]   # app format (owner 06:21)
    ev = {full_prompt(r) for r in load(f"{mix}/eval.jsonl")} if os.path.exists(f"{mix}/eval.jsonl") else set()
    s1 = [r for r in s1 if full_prompt(r) not in ev]
    fz = Frozen(os.environ.get("SS_FROZEN_MANIFEST") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "evalsets", "manifest.json"))
    s1, _ = fz.split(s1); z, gone = fz.split(z)   # review 2026-12-06: frozen dev/test samples never trained
    if gone: print(f"frozen eval sets: {len(gone)} stage 2 rows left out")
    new = [r for r in z if r.get("kind") in NEW]; rest = [r for r in z if r.get("kind") not in NEW]
    n_rep = min(len(s1), round(n * frac)); rep = rnd.sample(s1, n_rep)
    for r in rep: r["src"] = "replay"
    by = collections.defaultdict(list)
    for r in new: by[r["kind"]].append(r)
    nw, left = [], min(cap, len(new))   # balanced: the same number per kind, a small kind gives its rest to the others
    for i, k in enumerate(sorted(by, key=lambda k: len(by[k]))):
        m = min(len(by[k]), left // (len(by) - i)); nw += rnd.sample(by[k], m); left -= m
    zz = share(rest, n - n_rep - len(nw), rnd)
    rows = rep + nw + zz; rnd.shuffle(rows)
    os.makedirs(out, exist_ok=True)
    with open(f"{out}/train.jsonl", "w", encoding="utf-8") as w:
        for r in rows: w.write(json.dumps(r, ensure_ascii=False) + "\n")
    c = collections.Counter(r["kind"] for r in nw)
    text = (f"\n## Stage 2 rows (stage2_mix.py)\n\n| part | rows |\n|---|---|\n| Zero-to-CAD | {len(zz)} |\n"
            f"| new mistake kinds | {len(nw)} ({', '.join(f'{k[4:]} {c[k]}' for k in NEW)}) |\n"
            f"| replay of stage 1 | {len(rep)} ({100 * len(rep) / max(1, len(rows)):.0f} %) |\n| total | {len(rows)} |\n")
    open(f"{out}/mix.md", "a", encoding="utf-8").write(text); print(text)
    return len(rows)


if __name__ == "__main__":
    a = sys.argv[1:]
    if len(a) < 3: print(__doc__); sys.exit(2)
    main(a[0], a[1], a[2], *(int(a[3]),) if len(a) > 3 else (), *(float(a[4]),) if len(a) > 4 else (), *(int(a[5]),) if len(a) > 5 else ())

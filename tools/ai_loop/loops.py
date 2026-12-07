#!/usr/bin/env python3
"""Owner 2026-12-06 23:30 (stage 2 fixes): why map conversations loop. Reads gemma_server logs (ai-turns.txt: one JSON per
line, {"id","sent","answer"}) and, for every "-map" session that repeated an answer 3 times or ran 40+ turns, prints the
turn count, the most frequent answers and the last replies the app sent before the loop. Test tool only.
Usage: loops.py ai-turns.txt..."""
import collections, json, sys


def sessions(paths):
    s = collections.OrderedDict()
    for p in paths:
        for l in open(p, encoding="utf-8", errors="replace"):
            try: r = json.loads(l)
            except Exception: continue
            if "answer" in r and str(r.get("id", "")).endswith("-map"): s.setdefault(f"{p}:{r['id']}", []).append(r)
    return s


def report(s, out=print):
    for k, turns in s.items():
        ans = [t["answer"].strip() for t in turns]
        rep = max((sum(1 for _ in g) for _, g in __import__("itertools").groupby(ans)), default=0)
        if rep < 3 and len(turns) < 40: continue
        out(f"## {k}: {len(turns)} turns, longest run of one answer {rep}")
        for a, n in collections.Counter(ans).most_common(4): out(f"  {n}x {a[:160]}")
        for t in turns[-3:]:
            reply = t["sent"].split("Write the map", 1)[-1] if "Write the map" in t["sent"] else t["sent"][-400:]
            out(f"  sent ...{reply[-380:]!r}\n    -> {t['answer'].strip()[:160]}")


def hints(s, out=print):
    """Every map turn that got a repeat hint (or the app's own mirror copy) and what the model answered next, with how
    the map ended: did the hint get it out of the loop?"""
    keys = ("You are going round", "You wrote that same", "Added by the app")
    n = collections.Counter()
    for k, turns in s.items():
        for i, t in enumerate(turns):
            h = next((x for x in keys if x in t["sent"]), None)
            if not h: continue
            prev = turns[i - 1]["answer"].strip() if i else ""
            moved = t["answer"].strip() != prev
            n[(h, moved)] += 1
            if n[(h, moved)] <= 3: out(f"## {k} turn {i + 1}/{len(turns)}: {h!r} -> {'a DIFFERENT answer' if moved else 'the same answer'}\n  before: {prev[:150]}\n  after:  {t['answer'].strip()[:150]}")
    out("hint counts (hint, answer changed): " + ", ".join(f"{h[:22]} / {m}: {c}" for (h, m), c in sorted(n.items())))


if __name__ == "__main__":
    a = sys.argv[1:]
    if a and a[0] == "--hints": hints(sessions(a[1:]))
    else: report(sessions(a))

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


if __name__ == "__main__":
    report(sessions(sys.argv[1:]))

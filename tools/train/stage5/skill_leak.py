#!/usr/bin/env python3
"""Owner 2026-12-09: the skill_calls rows that feed the role adapters (roles.py <file>:skill) against EVERY eval text of the stage 5
build, with the near-duplicate index (sample id, drawing id, normalized text, 70 % specific-number 5-grams). The request is the
FIRST user turn (a continue row's last user turn is the shared skill text, which neardup.user_text would compare instead).
Usage: skill_leak.py <stage 4 train.jsonl> <eval.jsonl>...   (eval rows: messages or prompt, with sample)  -> exit 1 on any overlap"""
import json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, "..", "evalsets"))
from neardup import EvalIndex
from frozen import sid


def first_user(r):
    return next((m["content"] for m in r["messages"] if m.get("role") == "user"), "")


def main(argv):
    rows = [r for r in (json.loads(l) for l in open(argv[0], encoding="utf-8") if l.strip()) if r.get("src") == "skill_calls"]
    ix = EvalIndex(); ids = set()
    for p in argv[1:]:
        for l in open(p, encoding="utf-8"):
            if l.strip(): r = json.loads(l); ix.add(os.path.basename(p), r); ids.add(sid(r.get("sample")))
    bad = []
    for r in rows:
        w = ix.why({"sample": r["sample"], "prompt": first_user(r)}) or ("sample id" if sid(r["sample"]) in ids else None)
        if w: bad.append((sid(r["sample"]), w))
    print(f"skill_calls rows {len(rows)}, eval texts {ix.counts()}: {len(bad)} overlaps")
    for s, w in bad[:10]: print(f"PROBLEM: {s} overlaps {w}")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

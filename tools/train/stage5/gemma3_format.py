#!/usr/bin/env python3
"""Stage 5 worker model (Gemma 3 1B, docs/ai/STAGE5.md 10-11): training rows in Gemma 3's own chat. Gemma 3's template has
no system role, so the system prompt goes in front of the first user turn ("system\\n\\nuser", the same text the app's
older one-message format used); "weights" (one per message) lose the system's entry. Worker rows = the team worker
conversations (worker, retry, nudge, skill) and the earlier stages' tool-call rows ("task" turns: one tool's own call).
Usage: gemma3_format.py <mix train.jsonl> <out.jsonl>"""
import json, os, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from app_format import to_app

WORKER_SOURCES = ("team_worker", "team_retry", "team_nudge", "team_skill")


def to_gemma3(r):
    r = to_app(r) if "messages" in r else r
    ms = r["messages"]; w = r.get("weights")
    if ms and ms[0]["role"] == "system":
        sysmsg, rest = ms[0]["content"], ms[1:]
        if w is not None: w = w[1:]
        if rest and rest[0]["role"] == "user":
            rest = [dict(rest[0], content=sysmsg + "\n\n" + rest[0]["content"])] + rest[1:]
        ms = rest
    out = dict(r, messages=ms)
    if w is not None: out["weights"] = w
    return out


def worker_rows(rows):
    def answer(r): return next((m["content"] for m in r["messages"] if m["role"] == "assistant"), "")
    return [r for r in rows if r.get("source") in WORKER_SOURCES or (r.get("kind") == "task" and answer(r).startswith('{"tool"'))]


def block(path):
    t = open(path, encoding="utf-8").read()
    return t.split("# @@MULTITURN begin", 1)[1].split("# @@MULTITURN end", 1)[0]


def main(argv):
    # <file>[,<file>...]: the full clean team pools + the mix (its one-tool task rows); exact duplicates once
    rows, seen = [], set()
    for p in argv[0].split(","):
        for l in open(p, encoding="utf-8"):
            if not l.strip(): continue
            r = json.loads(l); k = json.dumps(r.get("messages"), ensure_ascii=False, sort_keys=True)
            if k not in seen: seen.add(k); rows.append(r)
    out = [to_gemma3(r) for r in worker_rows(rows)]
    with open(argv[1], "w", encoding="utf-8") as f:
        for r in out: f.write(json.dumps(r, ensure_ascii=False) + "\n")
    print(f"{len(out)} worker rows (Gemma 3 format) of {len(rows)} -> {argv[1]}")


if __name__ == "__main__":
    main(sys.argv[1:])

#!/usr/bin/env python3
"""Owner 2026-12-06 11:45 Cairo (#2): the debug score screen's asset = the first n (20) of the 150 held-out turns, the same
turns and order as score_export.py, in the app format: {"turns": [{kind, sample, system, user, want}], "eval_sha256"}.
Made at APK build time from the private eval.jsonl (never committed, never training data).
Usage: python3 score_assets.py <eval.jsonl> <out.json> [n]"""
import hashlib, json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from score_export import held_out
from app_format import prompt_messages, answer_text


def main(argv):
    evp, out = argv[:2]; n = int(argv[2]) if len(argv) > 2 else 20
    ev = held_out(json.loads(l) for l in open(evp, encoding="utf-8") if l.strip())[:n]
    turns = []
    for r in ev:
        ms = prompt_messages(r)
        sy = next((m["content"] for m in ms if m["role"] == "system"), "")
        us = [m["content"] for m in ms if m["role"] == "user"][-1]
        turns.append({"kind": r.get("kind", ""), "sample": r.get("sample", ""), "system": sy, "user": us, "want": answer_text(r)})
    sha = hashlib.sha256(open(evp, "rb").read()).hexdigest()
    os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
    json.dump({"n": len(turns), "eval_sha256": sha, "turns": turns}, open(out, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print(f"score assets: {len(turns)} held-out turns -> {out}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

#!/usr/bin/env python3
"""Owner 2026-12-17: the real Gemma token count of every built-in skill body (not the app's estimate).

Usage: ai_skill_tokens.py <tokenizer.json> <skills dir> <out json>
The body is cut exactly as AiSkills.parse does it (header between "---" lines, CRLF -> LF, trim of chars <= ' '),
keyed by the sha256 of its UTF-8 bytes, so the app uses a count only for the very text it was made from.
Counts are without special tokens (a skill sits inside the prompt, no BOS of its own).
"""
import hashlib, json, os, sys
from tokenizers import Tokenizer

def ktrim(t):  # Kotlin String.trim(): chars <= ' '
    a, b = 0, len(t)
    while a < b and t[a] <= ' ': a += 1
    while b > a and t[b - 1] <= ' ': b -= 1
    return t[a:b]

def body(text):
    t = text.replace("\r\n", "\n")
    if not t.startswith("---\n"): return ktrim(t)
    end = t.find("\n---", 4)
    if end < 0: return ktrim(t)
    nl = t.find("\n", end + 1)
    start = len(t) if nl < 0 else nl + 1
    return ktrim(t[start:])

def main(tok_path, skills_dir, out):
    tok = Tokenizer.from_file(tok_path)
    by_sha, names = {}, {}
    for d in sorted(os.listdir(skills_dir)):
        f = os.path.join(skills_dir, d, "SKILL.md")
        if not os.path.isfile(f): continue
        b = body(open(f, encoding="utf-8").read())
        n = len(tok.encode(b, add_special_tokens=False).ids)
        by_sha[hashlib.sha256(b.encode("utf-8")).hexdigest()] = n
        names[d] = n
    json.dump({"tokenizer": os.path.basename(tok_path), "by_sha": by_sha, "names": names}, open(out, "w"), indent=0, sort_keys=True)
    print(f"{len(names)} skills, {sum(names.values())} tokens in all; biggest: " +
          ", ".join(f"{k} {v}" for k, v in sorted(names.items(), key=lambda x: -x[1])[:5]))

if __name__ == "__main__":
    main(*sys.argv[1:4])

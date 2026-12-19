#!/usr/bin/env python3
"""Stage 7 rows check: counts per kind, rejects, length (real Gemma tokens if the tokenizer loads, else chars/3.2), the
Skill rule (every load_skill has its unload before the answer; nothing unloaded that is not loaded). Exit 1 on a problem.
Usage: check.py <dir with specs.jsonl rows.jsonl rejects.jsonl>"""
import collections, json, os, sys
o = sys.argv[1]; rows = [json.loads(l) for l in open(o + "/rows.jsonl")]; specs = [json.loads(l) for l in open(o + "/specs.jsonl")]
rej = [json.loads(l) for l in open(o + "/rejects.jsonl")] if os.path.exists(o + "/rejects.jsonl") else []
print("SPECS", len(specs), dict(collections.Counter(s["kind"] for s in specs)))
print("ROWS", len(rows), dict(collections.Counter(r["kind"] for r in rows)))
print("REJECTS", len(rej), dict(collections.Counter(r["id"].split("-")[1] for r in rej)))
for w, n in collections.Counter(r["why"][:120] for r in rej).most_common(20): print("  %4d %s" % (n, w))
tok = None
try:
    from transformers import AutoTokenizer
    for name in ("google/gemma-4-E2B-it", "google/gemma-3n-E2B-it"):
        try: tok = AutoTokenizer.from_pretrained(name); print("tokenizer", name); break
        except Exception: pass
except Exception: pass
def n(r):
    t = "".join(m["content"] for m in r["messages"])
    return len(tok.encode(t)) + 8 * len(r["messages"]) if tok else int(len(t) / 3.2)
L = sorted(n(r) for r in rows); q = lambda p: L[min(len(L) - 1, int(p * len(L)))]
print("TOKENS%s p50 %d p90 %d max %d, over 4096: %d" % ("" if tok else " (estimate chars/3.2)", q(.5), q(.9), L[-1], sum(1 for x in L if x > 4096)))
bad = 0
for s in specs:
    st = set()
    for line in s["say"]:
        d = json.loads(line)
        if "load_skill" in d: st.add(d["load_skill"])
        if "unload_skill" in d:
            if d["unload_skill"] not in st: bad += 1
            st.discard(d["unload_skill"])
        if "answer" in d and st: bad += 1
print("SKILL RULE problems:", bad)
sys.exit(1 if bad else 0)

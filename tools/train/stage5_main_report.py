"""Print every failed row of the stage 5 main model (300-turn dev set and Zero-to-CAD 100) with its prompt.
usage: stage5_main_report.py eval.json dev.jsonl"""
import json, sys
e = json.load(open(sys.argv[1]))
try: dev = [json.loads(l) for l in open(sys.argv[2], encoding="utf-8") if l.strip()]
except OSError: dev = []
z2c = [r for r in dev if r.get("domain") == "z2c"][:100]


def prompt_of(r, want):
    ms = r.get("messages") or []
    k = next((j for j, m in enumerate(ms) if m.get("role") == "assistant" and m.get("content") == want), len(ms))
    return next((m.get("content", "") for m in reversed(ms[:k]) if m.get("role") == "user"), "")


for name, res, src in (("dev300", e.get("trained") or {}, dev), ("z2c100", (e.get("z2c") or {}).get("trained") or {}, z2c)):
    print(f"RESULT main {name}: {res.get('exact')}/{res.get('n')} exact, by kind {res.get('by_kind')}")
    for i, r in enumerate(res.get("rows") or []):
        if r.get("got") == r.get("want"): continue
        p = prompt_of(src[i], r.get("want")) if i < len(src) else ""
        print("FAILM " + json.dumps({"set": name, "i": i, "kind": r.get("kind"), "domain": src[i].get("domain") if i < len(src) else None,
                                     "prompt": p[-600:], "want": (r.get("want") or "")[:400], "got": (r.get("got") or "")[:400]}, ensure_ascii=False))

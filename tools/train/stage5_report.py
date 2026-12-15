"""Print a stage 5 role's before/after score and every failed eval row (prompt, wanted, got).
usage: stage5_report.py eval.json [role_eval.jsonl]"""
import json, sys
e = json.load(open(sys.argv[1])); b = e.get("before") or {}
print(f"RESULT {e.get('role')}: after {e.get('exact')}/{e.get('of')} exact, before {b.get('exact', '?')}/{e.get('of')}")
src = []
if len(sys.argv) > 2:
    try: src = [json.loads(l) for l in open(sys.argv[2]) if l.strip()]
    except OSError: pass
bef = {i: r for i, r in enumerate(b.get("rows") or [])}
for i, r in enumerate(e.get("rows") or []):
    if r.get("ok"): continue
    ms = src[i]["messages"] if i < len(src) else []
    k = next((j for j, m in enumerate(ms) if m["role"] == "assistant"), None)
    prompt = next((m["content"] for m in reversed(ms[:k]) if m["role"] == "user"), "") if k is not None else ""
    want = ms[k]["content"] if k is not None else ""
    print("FAIL " + json.dumps({"role": e.get("role"), "i": i, "sample": r.get("sample"), "before_ok": (bef.get(i) or {}).get("ok"),
                                "prompt": prompt[-600:], "want": want[:400], "got": r.get("got")}, ensure_ascii=False))

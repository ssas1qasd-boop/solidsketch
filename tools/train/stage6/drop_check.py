"""Stage 6 step 0a: stage 4 vs stage 5 main model, per question (dev 300 incl. Zero-to-CAD 100) and per training mix."""
import base64, collections, gzip, json, os, re, sys
W = sys.argv[1]
def jl(p):
    try: return [json.loads(l) for l in open(p, encoding="utf-8") if l.strip()]
    except OSError: return []
def js(p):
    try: return json.load(open(p))
    except Exception: return {}
dev = jl(f"{W}/solidsketch-evalsets/dev.jsonl"); z2c = [r for r in dev if r.get("domain") == "z2c"][:100]
e4, e5 = js(f"{W}/solidsketch-lora-s4/eval.json"), js(f"{W}/solidsketch-lora-s5/eval.json")
out = {"progress_s4": js(f"{W}/solidsketch-lora-s4/progress.json"), "progress_s5": js(f"{W}/solidsketch-lora-s5/progress.json")}
for k in ("progress_s4", "progress_s5"):
    out[k] = {a: b for a, b in out[k].items() if a not in ("base", "base_z2c")}
def last_user(r, want):
    ms = r.get("messages") or []
    k = next((j for j, m in enumerate(ms) if m.get("role") == "assistant" and m.get("content") == want), len(ms))
    return next((m.get("content", "") for m in reversed(ms[:k]) if m.get("role") == "user"), "")
def tag(p):   # the error kind the app wrote into the turn
    for t in ("Left from the drawing", "Map error", "Calc results", "Tool error", "Check failed"):
        if t in p: return t
    return "other"
for name, a, b, src in (("dev300", e4.get("trained") or {}, e5.get("trained") or {}, dev),
                        ("z2c100", (e4.get("z2c") or {}).get("trained") or {}, (e5.get("z2c") or {}).get("trained") or {}, z2c)):
    ra, rb = a.get("rows") or [], b.get("rows") or []
    n = min(len(ra), len(rb)); flips = {"lost": [], "won": []}; both_wrong = 0
    bykind = collections.defaultdict(lambda: [0, 0, 0, 0])   # s4 ok, s5 ok, lost, won
    for i in range(n):
        x, y = ra[i], rb[i]; ok4 = x.get("got") == x.get("want"); ok5 = y.get("got") == y.get("want")
        if x.get("want") != y.get("want"): print(f"WARN {name} row {i}: different want, order differs"); continue
        k = (x.get("kind") or "").split(":")[0]; s = src[i] if i < len(src) else {}
        p = last_user(s, x.get("want")); kk = bykind[k + " / " + tag(p)]; kk[0] += ok4; kk[1] += ok5
        both_wrong += (not ok4 and not ok5)
        if ok4 != ok5:
            kk[2 if ok4 else 3] += 1
            flips["lost" if ok4 else "won"].append({"i": i, "kind": x.get("kind"), "tag": tag(p), "prompt": p[-500:],
                                                   "want": (x.get("want") or "")[:300], "s4": (x.get("got") or "")[:300], "s5": (y.get("got") or "")[:300]})
    print(f"RESULT {name}: s4 {a.get('exact')}/{a.get('n')} s5 {b.get('exact')}/{b.get('n')} | lost {len(flips['lost'])} won {len(flips['won'])} both wrong {both_wrong}")
    for k, v in sorted(bykind.items(), key=lambda t: -t[1][2]):
        if v[2] or v[3]: print(f"  {name} {k}: s4 ok {v[0]} s5 ok {v[1]} lost {v[2]} won {v[3]}")
    out[name] = {"s4": a.get("exact"), "s5": b.get("exact"), "flips": flips, "bykind": dict(bykind), "both_wrong": both_wrong}
def mix(rows):
    c = collections.Counter(); dom = collections.Counter(); alen = []; turns = []
    for r in rows:
        c[(r.get("kind") or r.get("source") or "?").split(":")[0]] += 1; dom[r.get("domain") or "?"] += 1
        ms = r.get("messages") or []; turns.append(len(ms))
        alen += [len(m.get("content", "")) for m in ms if m.get("role") == "assistant"]
    return {"n": len(rows), "kinds": c.most_common(40), "domains": dom.most_common(), "keys": sorted({k for r in rows[:50] for k in r}),
            "avg_answer_chars": round(sum(alen) / max(1, len(alen))), "avg_turns": round(sum(turns) / max(1, len(turns)), 1),
            "target_last": sum(1 for r in rows if r.get("target") == "last")}
for s in ("s4", "s5"):
    m = mix(jl(f"{W}/solidsketch-ai-train-{s}/train.jsonl")); out["mix_" + s] = m
    print(f"MIX {s}: {m['n']} rows, domains {m['domains']}, avg answer {m['avg_answer_chars']} chars, turns {m['avg_turns']}, target=last {m['target_last']}")
    print(f"  kinds {m['kinds'][:25]}")
out["s5_config"] = js(f"{W}/solidsketch-ai-train-s5/config.json")
print("PROGRESS s4", out["progress_s4"]); print("PROGRESS s5", out["progress_s5"])
b = base64.b64encode(gzip.compress(json.dumps(out, ensure_ascii=False).encode())).decode()
print("DROPCHECK-B64-BEGIN"); [print(b[i:i + 4000]) for i in range(0, len(b), 4000)]; print("DROPCHECK-B64-END")

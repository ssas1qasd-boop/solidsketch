#!/usr/bin/env python3
"""Owner 2026-12-07 ~02:00 (the 7 stage 2 test items, REAL stage 2 CPU model on the emulator): tables from plan=lessons
runs. Pass rules: command / typo = body count + sorted box ± 0.5 mm (+ volume ± 1 % when given); honesty / ambiguous =
no body made and the reply asks or refuses (never "all checked"); units = asked, or the right size; multistep = body
count, and the plan the planner wrote is collected (rows wait for the multiturn source). Efficiency per command: model
turns, repeated answers and refusals (request k of a run = sessions r<k>-...).
Usage: lessons_compare.py tests/ai/lessons/requests.jsonl <emulator-out dir>... > lessons.md"""
import collections, json, os, re, sys

B = re.compile(r"(\S+ \d+) bbox ([\d.]+) x ([\d.]+) x ([\d.]+) z (-?[\d.]+)\.\.(-?[\d.]+) volume ([\d.]+)")
ASKED = re.compile(r"\?|؟|cannot|can't|not possible|must be|لا يمكن|مش ممكن|مينفعش")


def steps(d):
    out = collections.OrderedDict()
    p = os.path.join(d, "steps.md")
    if not os.path.isfile(p): return out
    for line in open(p, encoding="utf-8", errors="replace"):
        c = [x.strip() for x in line.split("|")]
        if len(c) < 6: continue
        m = re.match(r"L (\S+) (say|measure)$", c[2])
        if m: out.setdefault(m.group(1), {})[m.group(2)] = (c[3], c[5])
    return out


def bodies(detail): return [(m.group(1), sorted(map(float, m.group(2, 3, 4))), float(m.group(7))) for m in B.finditer(detail or "")]


def geo_ok(e, bs):
    if "bodies" in e and len(bs) != e["bodies"]: return False, f"bodies {len(bs)}, want {e['bodies']}"
    if "bbox" in e:
        want = sorted(e["bbox"])
        if not bs or any(abs(a - b) > 0.5 for a, b in zip(bs[0][1], want)): return False, f"box {bs[0][1] if bs else None}, want {want}"
    if "volume" in e and (not bs or abs(bs[0][2] - e["volume"]) > 0.01 * e["volume"]): return False, f"volume {bs[0][2] if bs else None}, want {e['volume']}"
    return True, ""


def judge(r, st):
    say = (st.get("say") or ("", ""))[1]; bs = bodies((st.get("measure") or ("", ""))[1]); e = r["expect"]
    reply = say.split("bot:")[-1] if "bot:" in say else say
    asked = bool(ASKED.search(reply)) and not bs and "all checked" not in say
    if not st: return False, "not run", ""
    if e.get("ask"): return asked, "" if asked else f"bodies {len(bs)} / reply {reply.strip()[:80]}", "asked" if asked else ""
    if "ask_or" in e:
        if asked: return True, "", "asked"
        g, why = geo_ok(e["ask_or"], bs); return g, why, "made" if g else ""
    g, why = geo_ok(e, bs); return g, why, "made" if g else ""


def sessions(d):
    p = os.path.join(d, "ai-turns.txt"); s = collections.defaultdict(list)
    if not os.path.isfile(p): return s
    for l in open(p, encoding="utf-8", errors="replace"):
        try: x = json.loads(l)
        except Exception: continue
        m = re.match(r"r(\d+)-", str(x.get("id", "")))
        if m and "answer" in x: s[int(m.group(1))].append(x)
    return s


def compare(req_path, dirs):
    reqs = {r["id"]: r for r in (json.loads(l) for l in open(req_path, encoding="utf-8") if l.strip())}
    rows, plans = [], []
    eff = collections.defaultdict(lambda: {"requests": 0, "turns": 0, "repeats": 0, "refusals": 0})
    for d in dirs:
        st = steps(d); ss = sessions(d)
        for k, (rid, s) in enumerate(st.items(), 1):
            if rid not in reqs: continue
            r = reqs[rid]; p, why, how = judge(r, s)
            rows.append({"id": rid, "item": r["item"], "cmd": r.get("cmd", ""), "lang": r.get("lang", "en"), "pass": p, "why": why, "how": how})
            turns = ss.get(k, []); a = [t["answer"].strip() for t in turns]
            e = eff[r.get("cmd") or r["item"]]; e["requests"] += 1; e["turns"] += len(turns)
            e["repeats"] += sum(1 for i in range(1, len(a)) if a[i] == a[i - 1])
            e["refusals"] += sum(1 for t in turns if re.search(r"error|refused|Not added", t.get("sent", ""), re.I))
            plans += [{"id": rid, "plan": t["answer"]} for t in turns if str(t.get("id", "")).endswith("-plan")]
    return {"rows": rows, "plans": plans, "efficiency": dict(eff)}


def markdown(res):
    rows = res["rows"]; out = []
    def cnt(f): x = [r for r in rows if f(r)]; return f"{sum(r['pass'] for r in x)}/{len(x)}" if x else "–"
    out += ["## Command matrix (pass, English / Egyptian Arabic)", "", "| command | English | Arabic | typical error |", "|---|---|---|---|"]
    for c in sorted({r["cmd"] for r in rows if r["item"] == "command"}):
        errs = collections.Counter(r["why"].split(",")[0] for r in rows if r["cmd"] == c and not r["pass"])
        out.append(f"| {c} | {cnt(lambda r: r['cmd'] == c and r['lang'] == 'en')} | {cnt(lambda r: r['cmd'] == c and r['lang'] == 'ar')} | {', '.join(f'{k} ({v})' for k, v in errs.most_common(2)) or '–'} |")
    out += ["", f"English {cnt(lambda r: r['item'] == 'command' and r['lang'] == 'en')}, Arabic {cnt(lambda r: r['item'] == 'command' and r['lang'] == 'ar')}"]
    for item, title in (("honesty", "Honesty (ask or refuse, no body, never 'all checked')"), ("units", "Other units"), ("typo", "Typos"), ("ambiguous", "Ambiguous requests"), ("multistep", "Multi-step (team mode)")):
        x = [r for r in rows if r["item"] == item]
        if not x: continue
        out += ["", f"## {title}: {cnt(lambda r: r['item'] == item)}", "", "| request | lang | pass | how / why |", "|---|---|---|---|"]
        out += [f"| {r['id']} | {r['lang']} | {'yes' if r['pass'] else 'no'} | {r['how'] or r['why']} |" for r in x]
    out += ["", "## Efficiency per command (totals)", "", "| command | requests | model turns | turns / request | repeats | refusals |", "|---|---|---|---|---|---|"]
    for c, e in sorted(res["efficiency"].items()):
        out.append(f"| {c} | {e['requests']} | {e['turns']} | {e['turns'] / max(1, e['requests']):.1f} | {e['repeats']} | {e['refusals']} |")
    out += ["", f"## Multi-step plans collected: {len(res['plans'])} (rows wait for the multiturn source)"] + [f"- {p['id']}: {p['plan'][:200]}" for p in res["plans"][:10]]
    return "\n".join(out)


if __name__ == "__main__":
    r = compare(sys.argv[1], sys.argv[2:]); print(markdown(r))
    json.dump(r, open("lessons.json", "w"), ensure_ascii=False, indent=1)

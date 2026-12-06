#!/usr/bin/env python3
"""Owner 2026-12-06 (decision (a), how-to gap): NEW user-guide questions for stage 4's how-to quota (stage4/config.json).
The factory (AiMistakeFactoryTest) asks each guide section three fixed wordings; all of them are in stages 1-2. This
writes new wordings (English and Egyptian Arabic) for the same sections, with the SAME system (the head + that section,
as the factory built it) and the SAME answer (the section's steps), so only the question is new.
Never: the crankshaft exam sections (crankshaft, 9-project, the-check, cs-4l60), an eval-split section, a held-out 150 or
frozen dev/test sample, a prompt already in a training file or in the factory turns. Each question names one of the
section's triggers, so the app's AiSkills.choose loads that section. Least covered sections first (fewest factory how-to
turns), then round after round. Deterministic.
Writes <out>/turns.jsonl + systems.json (turns layout, read by stage4_mix.py --turns) and <out>/guide_questions.md.
Usage: guide_questions.py <factory turns dir> <out> --skills DIR [--held-out eval.jsonl] [--trained train.jsonl...]
       [--manifest manifest.json] [--n 150]"""
import collections, hashlib, json, os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE); sys.path.insert(0, os.path.join(HERE, "evalsets"))
from frozen import Frozen, sid, prompt_hash, MANIFEST

EXAM = re.compile(r"crankshaft|9-project|the-check|cs-4l60", re.I)
EN = ["What are the steps for {t} in SolidSketch?", "Can you walk me through {t}?", "I want to use {t}. What do I tap?",
      "Where is {t} and how does it work?", "Show me how {t} works, please."]
AR = ["إزاي أستخدم {t} في SolidSketch؟", "ممكن تشرحلي {t} خطوة بخطوة؟", "عايز أعمل {t}، أدوس على إيه؟",
      "فين {t} وبيشتغل إزاي؟", "لو سمحت فهمني {t} بيتعمل إزاي؟"]


def wordings(title):
    """The new wordings for a section title, English and Arabic interleaved."""
    return [w.format(t=title) for pair in zip(EN, AR) for w in pair]


def opt(argv, name, default=None, many=False):
    if name not in argv: return default
    i = argv.index(name); vals = []
    for a in argv[i + 1:]:
        if a.startswith("--"): break
        vals.append(a)
    return vals if many else vals[0]


def header(path):
    t = open(path, encoding="utf-8").read(); h = {}
    if t.startswith("---"):
        for l in t.split("---", 2)[1].splitlines():
            if ":" in l: k, v = l.split(":", 1); h[k.strip()] = v.strip()
    title = next((l[2:].strip() for l in t.splitlines() if l.startswith("# ")), "")
    return [x.strip().lower() for x in h.get("triggers", "").split(",") if x.strip()], title


def main(argv):
    tdir, out = argv[0], argv[1]; skills = opt(argv, "--skills"); n = int(opt(argv, "--n", "150"))
    fz = Frozen(opt(argv, "--manifest", MANIFEST))
    held = [json.loads(l) for p in [opt(argv, "--held-out")] if p for l in open(p, encoding="utf-8") if l.strip()]
    held_s = {sid(r.get("sample")) for r in held}; held_p = {prompt_hash(r) for r in held}
    tr_p = {prompt_hash(json.loads(l)) for p in opt(argv, "--trained", [], True) for l in open(p, encoding="utf-8") if l.strip()}
    systems = json.load(open(os.path.join(tdir, "systems.json"), encoding="utf-8"))
    ts = [json.loads(l) for l in open(os.path.join(tdir, "turns.jsonl"), encoding="utf-8") if l.strip()]
    how = collections.defaultdict(list)
    for t in ts:
        if t.get("kind") == "howto": how[t["sample"]].append(t)
    skipped = collections.Counter(); cands = {}
    for s, rows in sorted(how.items()):
        def no(why): skipped[why] += 1
        if EXAM.search(s): no("crankshaft exam section"); continue
        if any(r.get("split") != "train" for r in rows): no("eval split"); continue
        if sid(s) in held_s: no("held-out 150 sample"); continue
        if fz.why({"sample": s}): no("frozen sample"); continue
        p = os.path.join(skills, s, "SKILL.md")
        if not os.path.isfile(p): no("no SKILL.md"); continue
        trig, title = header(p)
        sys_ = systems[rows[0]["sys"]]; old = {r["prompt"] for r in rows}; mine = []
        ws = wordings(title); k = int(hashlib.sha256(s.encode()).hexdigest()[:8], 16) % len(ws); ws = ws[k:] + ws[:k]   # vary language and wording per section
        for q in ws:
            if q in old: continue
            if not any(w in q.lower() for w in trig): skipped["wording names no trigger"] += 1; continue
            r = {"messages": [{"role": "system", "content": sys_}, {"role": "user", "content": q}], "sample": s}
            r["messages"].append({"role": "assistant", "content": rows[0]["answer"]})
            ph = prompt_hash(r)
            if ph in tr_p or ph in held_p or fz.why(r): skipped["prompt already trained / held / frozen"] += 1; continue
            mine.append({"sample": s, "split": "train", "kind": "howto", "sys": rows[0]["sys"], "prompt": q, "answer": rows[0]["answer"]})
        if mine: cands[s] = (len(rows), mine)
    order = sorted(cands, key=lambda s: (cands[s][0], hashlib.sha256(s.encode()).hexdigest()))   # least covered first
    picked = []; rnd = 0
    while len(picked) < n and any(len(cands[s][1]) > rnd for s in order):
        for s in order:
            if len(picked) >= n: break
            if len(cands[s][1]) > rnd: picked.append(cands[s][1][rnd])
        rnd += 1
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "turns.jsonl"), "w", encoding="utf-8") as w:
        for t in picked: w.write(json.dumps(t, ensure_ascii=False) + "\n")
    json.dump({t["sys"]: systems[t["sys"]] for t in picked}, open(os.path.join(out, "systems.json"), "w", encoding="utf-8"), ensure_ascii=False)
    per = collections.Counter(t["sample"] for t in picked)
    md = ["# New user-guide questions (tools/train/guide_questions.py)", "",
          f"{len(picked)} questions (asked {n}) for {len(per)} sections, least covered first; skipped: {dict(skipped)}", "",
          "| section | factory how-to turns | new |", "|---|---|---|"] + [f"| {s} | {cands[s][0]} | {per[s]} |" for s in order if per[s]]
    open(os.path.join(out, "guide_questions.md"), "w", encoding="utf-8").write("\n".join(md) + "\n")
    print(md[2]); return 0


if __name__ == "__main__":
    a = sys.argv[1:]
    if len(a) < 2 or "--skills" not in a: print(__doc__); sys.exit(2)
    sys.exit(main(a))

#!/usr/bin/env python3
"""guide_questions.py (owner 2026-12-06, decision (a)): about 150 NEW user-guide questions for stage 4's how-to quota.
Each is a new wording (English and Egyptian Arabic) of a question about one guide section, with the same system (the
section loaded) and the same answer as the factory's how-to turns of that section. Never the crankshaft exam sections,
never an eval-split section, never a held-out / frozen sample, never a prompt already in a training file or in the
factory turns; the least covered sections first; deterministic. No GPU, no network.
Run: python3 tools/train/tests/test_guide_questions.py"""
import json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, "..")
sys.path.insert(0, TR); sys.path.insert(0, os.path.join(TR, "evalsets"))
import guide_questions as gq, frozen
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp()
SECS = {"guide-c1-circle": ("Circle", "circle, createcylinder"), "guide-c1-loft": ("Loft", "loft"),
        "guide-c1-pattern": ("Pattern", "pattern, array"), "guide-c1-material": ("Material", "material, colour"),
        "guide-c1-crankshaft-step-01-main-journal-m1": ("Step 01 Main journal M1", "main journal"),
        "guide-c1-the-check": ("The check", "check"), "guide-c1-the-drawing-cs-4l60": ("The drawing CS-4L60", "cs-4l60"),
        "guide-c1-eval-one": ("Section view", "section"), "guide-c1-held": ("Mirror", "mirror"), "guide-c1-gestures-help": ("Gestures & help", "gesture")}
for name, (title, trig) in SECS.items():
    os.makedirs(f"{D}/skills/{name}")
    open(f"{D}/skills/{name}/SKILL.md", "w").write(f"---\nname: {name}\nload: match\ntriggers: {trig}\n---\n\n# {title}\nSteps for {title}.\n1. Tap {title}.\n")
systems = {}; turns = []
def howto(sample, q, split="train"):
    sys_ = f"HEAD\n# Skill: {sample}\nbody of {sample}"; h = f"h{abs(hash(sample)) % 10**8}"; systems[h] = sys_
    turns.append({"sample": sample, "split": split, "kind": "howto", "sys": h, "prompt": q, "answer": json.dumps({"answer": f"steps of {sample}"})})
# the factory's three wordings; circle covered 3 times, loft once, pattern/material/gestures twice
for s, k in (("guide-c1-circle", 3), ("guide-c1-loft", 1), ("guide-c1-pattern", 2), ("guide-c1-material", 2), ("guide-c1-gestures-help", 2),
             ("guide-c1-crankshaft-step-01-main-journal-m1", 2), ("guide-c1-the-check", 1), ("guide-c1-the-drawing-cs-4l60", 1), ("guide-c1-held", 2)):
    title = SECS[s][0]
    for q in [f"How do I use {title}?", f'How can I do "{title}" in SolidSketch?', f"ازاي أعمل {title}؟"][:k]: howto(s, q)
howto("guide-c1-eval-one", "How do I use Section view?", split="eval")
turns.append({"sample": "plate/001", "split": "train", "kind": "right", "sys": "s0", "prompt": "map", "answer": "{}"}); systems["s0"] = "S0"
os.makedirs(f"{D}/turns"); json.dump(systems, open(f"{D}/turns/systems.json", "w"))
open(f"{D}/turns/turns.jsonl", "w").write("".join(json.dumps(t, ensure_ascii=False) + "\n" for t in turns))
def row(t): return {"messages": [{"role": "user", "content": systems[t["sys"]] + "\n\n" + t["prompt"]}, {"role": "assistant", "content": t["answer"]}], "kind": t["kind"], "sample": t["sample"]}
held = [row(t) for t in turns if t["sample"] == "guide-c1-held"][:1]
open(f"{D}/held.jsonl", "w").write("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in held))
# a training file that already holds one of the NEW wordings for pattern (so it must be skipped)
pre = {"sample": "guide-c1-pattern", "sys": [k for k, v in systems.items() if "guide-c1-pattern" in v][0], "kind": "howto", "answer": "x",
       "prompt": gq.wordings("Pattern")[0]}
open(f"{D}/train.jsonl", "w").write(json.dumps(row(pre), ensure_ascii=False) + "\n")
args = [f"{D}/turns", f"{D}/out", "--skills", f"{D}/skills", "--held-out", f"{D}/held.jsonl", "--trained", f"{D}/train.jsonl", "--manifest", f"{D}/none.json"]
rc = gq.main(args + ["--n", "8"])
out = [json.loads(l) for l in open(f"{D}/out/turns.jsonl", encoding="utf-8")]; osys = json.load(open(f"{D}/out/systems.json"))
ss = {t["sample"] for t in out}
check("builds 8 new how-to turns", rc == 0 and len(out) == 8 and all(t["kind"] == "howto" and t["split"] == "train" for t in out))
check("never a crankshaft exam section", not any(("crankshaft" in s or "the-check" in s or "cs-4l60" in s) for s in ss))
check("never an eval-split section, never a held-out sample", "guide-c1-eval-one" not in ss and "guide-c1-held" not in ss)
old = {(t["sample"], t["prompt"]) for t in turns}
check("every prompt is new (not a factory wording)", not any((t["sample"], t["prompt"]) in old for t in out))
check("a wording already in a training file is skipped", not any(t["sample"] == "guide-c1-pattern" and t["prompt"] == pre["prompt"] for t in out))
check("same system and answer as the section's factory turns", all(osys[t["sys"]] == systems[next(x["sys"] for x in turns if x["sample"] == t["sample"])]
      and t["answer"] == json.dumps({"answer": f"steps of {t['sample']}"}) for t in out))
check("English and Egyptian Arabic wordings", any(any("؀" <= c <= "ۿ" for c in t["prompt"]) for t in out) and any(t["prompt"].isascii() for t in out))
check("each question names a trigger of its section (so the app loads that section)", all(
      any(w.strip().lower() in t["prompt"].lower() for w in SECS[t["sample"]][1].split(",")) for t in out))
r1 = out[:6]   # round one = one question per section: both languages already, not all the same template
check("round one mixes languages and wordings", len({any("\u0600" <= c <= "\u06ff" for c in t["prompt"]) for t in r1}) == 2
      and len({t["prompt"].replace(next(v[0] for k, v in SECS.items() if k == t["sample"]), "") for t in r1}) > 2)
first = [t["sample"] for t in out][:1]
check("least covered section first (loft: 1 factory turn)", first == ["guide-c1-loft"])
gq.main([f"{D}/turns", f"{D}/out2"] + args[2:] + ["--n", "8"])
check("deterministic", open(f"{D}/out/turns.jsonl").read() == open(f"{D}/out2/turns.jsonl").read())
rc = gq.main([f"{D}/turns", f"{D}/out3"] + args[2:] + ["--n", "500"])
o3 = [json.loads(l) for l in open(f"{D}/out3/turns.jsonl", encoding="utf-8")]
check("asks for more than exist: gives all it can, no duplicates", rc == 0 and len(o3) == len({(t["sample"], t["prompt"]) for t in o3}) and len(o3) > 8)
check("report written", os.path.isfile(f"{D}/out3/guide_questions.md") and "least covered first" in open(f"{D}/out3/guide_questions.md").read())
# a frozen sample is refused too
man = f"{D}/man.json"; json.dump({"sets": {"dev": {"samples": ["guide-c1-loft"], "prompt_hashes": []}}}, open(man, "w"))
gq.main([f"{D}/turns", f"{D}/out4"] + args[2:-2] + ["--manifest", man, "--n", "500"])
check("a frozen sample never gets questions", not any(json.loads(l)["sample"] == "guide-c1-loft" for l in open(f"{D}/out4/turns.jsonl")))
# wiring
sh = open(os.path.join(TR, "stage4_data.sh")).read()
check("stage4_data.sh runs guide_questions.py and adds its turns", "guide_questions.py" in sh and "s4howto" in sh)
cfg = json.load(open(os.path.join(TR, "stage4", "config.json")))
check("config: howto quota 150 from the new guide questions", next(s for s in cfg["sources"] if s["name"] == "howto")["quota"] == 150
      and "guide_questions.py" in next(s for s in cfg["sources"] if s["name"] == "howto")["_"])
print(f"guide questions: {ok}/{n}"); sys.exit(0 if ok == n else 1)

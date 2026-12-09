#!/usr/bin/env python3
"""stage4_mix.py (owner 2026-12-06 06:13): <= 2,800 rows, quotas per source, "new" rows not in stages 1-3, replay of
stages 1-2, every gate (frozen sets, reserved eval samples, the 150 held-out, chat test except emulator_ok, exam),
placeholders spill their quota, reward-filtered rows re-checked, no duplicates, deterministic, mix.md per source and kind.
Run: python3 tools/train/tests/test_stage4_mix.py"""
import json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, "..")
sys.path.insert(0, TR); sys.path.insert(0, os.path.join(TR, "evalsets"))
import stage4_mix as m, frozen
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp(); NEW = frozen.NEW_KINDS
def turn(sample, kind, i): return {"sample": sample, "split": "train", "kind": kind, "sys": "s1", "prompt": f"{sample} {kind} {i}", "answer": f'{{"name":"x","call":{{"tool":"t","n":"{sample}-{i}"}}}}'}
def write_turns(d, ts):
    os.makedirs(d, exist_ok=True); json.dump({"s1": "SYSTEM"}, open(f"{d}/systems.json", "w"))
    open(f"{d}/turns.jsonl", "w").write("".join(json.dumps(t) + "\n" for t in ts))
def msgs(t): return {"messages": [{"role": "user", "content": "SYSTEM\n\n" + t["prompt"]}, {"role": "assistant", "content": t["answer"]}], "kind": t["kind"], "sample": t["sample"]}
def jl(p, rows): open(p, "w").write("".join(json.dumps(r) + "\n" for r in rows)); return p
fac = []
for f in ("plate", "flange", "deepcad"):
    for k in range(240):
        s = f"{f}/{k:03d}"; fac += [turn(s, "right", i) for i in range(4)] + [turn(s, "task", 0), turn(s, "fix:repeat", 0), turn(s, "howto", 0)]
        fac += [turn(s, kk, 0) for kk in NEW if "revolve" not in kk]
z2c = []
for k in range(800):
    s = f"z2c/u{k:04d}"; z2c += [turn(s, "right", i) for i in range(3)] + [turn(s, "fix:repeat", 0)]
    if k % 5 == 0: z2c += [turn(s, kk, 0) for kk in NEW if "revolve" in kk]
write_turns(f"{D}/fac", fac); write_turns(f"{D}/z2c", z2c)
held_s = {f"plate/{k:03d}" for k in range(10, 200, 9)}
held = jl(f"{D}/held.jsonl", [msgs(t) for t in fac if t["sample"] in held_s])
s1 = jl(f"{D}/s1.jsonl", [msgs(t) for t in fac if int(t["sample"][-3:]) < 100 and t["sample"] not in held_s and t["kind"] == "right"])
s2 = jl(f"{D}/s2.jsonl", [msgs(t) for t in z2c if int(t["sample"][-4:]) < 300 and not frozen.reserved(t["sample"])])
chat = jl(f"{D}/chat.txt", []); open(chat, "w").write("\n".join(f"plate-{k}" for k in range(200, 230)) + "\ndeepcad-207\n")
emu = jl(f"{D}/emu.jsonl", [dict(msgs(turn("plate/205", "right", 9)), ok=True), dict(msgs(turn("plate/206", "right", 9)), ok=False),
                            dict(msgs(turn("plate/233", "right", 9)), ok=True)])
gold = '{"name":"tap","call":{"tool":"subtractKeep","target":"N1","with":"BT1"}}'
P = "Drawing F-BOLT_NUT-201 ...\nParts: T1 hex bolt [BT1]; T2 hex nut [N1]"
rf = jl(f"{D}/rf.jsonl", [{"messages": [{"role": "user", "content": P + f" {i}"}], "gold": gold, "got": gold if i % 2 == 0 else "{}", "kind": "fix:subtractKeep reversed", "sample": f"bolt_nut/{i:03d}"} for i in range(20)])
weak = f"{D}/weak.json"; json.dump({"kinds": ["fix:repeat"]}, open(weak, "w"))
nowk = f"{D}/noweak.json"; json.dump({"kinds": [], "families": []}, open(nowk, "w"))   # the placeholder case (the shipped file now names families)
base = [f"{D}/out", "--stage1", s1, "--stage2", s2, "--turns", f"{D}/fac", f"{D}/z2c", "--held-out", held, "--chat", chat]
rc = m.main(base + ["--weak", nowk])
rows = [json.loads(l) for l in open(f"{D}/out/train.jsonl")]; st = json.load(open(f"{D}/out/stats.json"))
md = open(f"{D}/out/mix.md").read()
check("builds, 3,200 rows (owner 2026-12-07 ~02:15)", rc == 0 and len(rows) == 3200)
check("replay 616 of stages 1-2", st["by_source"].get("replay") == 616)
check("placeholders (weak, reward, emulator) spill their quota", "weak_kinds" not in st["by_source"] and st["placeholders"]["emulator_ok"]
      and md.count("PLACEHOLDER: waits for stage 3") == 3)
check("no duplicate rows", len({frozen.row_hash(r) for r in rows}) == len(rows))
s1r = {frozen.row_hash(json.loads(l)) for l in open(s1)} | {frozen.row_hash(json.loads(l)) for l in open(s2)}
check("only replay rows are from stages 1-2", all((frozen.row_hash(r) in s1r) == (r["src"] == "replay") for r in rows))
ss = {frozen.sid(r["sample"]) for r in rows}
check("no reserved eval sample (factory 230+, deepcad 208+, z2c slot 0)", not any(frozen.reserved(s, 208) for s in ss))
check("no held-out 150 sample", not (ss & {frozen.sid(x) for x in held_s}))
check("no chat test sample from the factory", not any(s.startswith("plate-2") and 200 <= int(s[-3:]) < 230 for s in ss))
check("each new mistake kind in the mix", all(st["by_kind"].get(k, 0) > 0 for k in NEW))
check("mix.md counts per source and per kind", "| source | quota | rows | pool | note |" in md and "| kind | rows |" in md)
check("GRPO pool: not in the SFT rows", not ({frozen.row_hash(json.loads(l)) for l in open(f"{D}/out/grpo_pool.jsonl")} & {frozen.row_hash(r) for r in rows}))
m.main([f"{D}/out2"] + base + ["--weak", nowk])
check("deterministic", open(f"{D}/out/train.jsonl").read() == open(f"{D}/out2/train.jsonl").read())
# stage 3 inputs filled
rc = m.main([f"{D}/out3"] + base + ["--weak", weak, "--emulator-ok", emu, "--reward-filtered", rf])
r3 = [json.loads(l) for l in open(f"{D}/out3/train.jsonl")]; st3 = json.load(open(f"{D}/out3/stats.json"))
check("weak kinds quota filled with fix:repeat", st3["by_source"].get("weak_kinds") == 300 and all(r["kind"] == "fix:repeat" for r in r3 if r["src"] == "weak_kinds"))
emus = [frozen.sid(r["sample"]) for r in r3 if r["src"] == "emulator_ok"]
# owner 2026-12-07 (no row seen in any eval/test): chat test answers are eval rows too, so emulator_ok can no longer take them
check("emulator_ok: chat test answers are refused now (near-duplicate: chat test), never a reserved sample", emus == []
      and st3["refused"].get("near-duplicate: chat test", 0) >= 1)
check("reward_filtered: only full-reward answers (10 of 20)", st3["by_source"].get("reward_filtered") == 10 and st3["refused"].get("reward below 3.0") == 10)
check("still 3,200 and clean", rc == 0 and len(r3) == 3200)
# the frozen manifest is obeyed
man = f"{D}/man.json"; json.dump({"sets": {"test": {"samples": ["flange-150"], "prompt_hashes": []}}}, open(man, "w"))
os.environ["SS_FROZEN_MANIFEST"] = man; m.main([f"{D}/out4"] + base); del os.environ["SS_FROZEN_MANIFEST"]
check("frozen sample never in the mix", not any(frozen.sid(json.loads(l)["sample"]) == "flange-150" for l in open(f"{D}/out4/train.jsonl")))
# caps and refusals
c = json.load(open(os.path.join(TR, "stage4", "config.json"))); c["system_role"] = False; json.dump(c, open(f"{D}/c.json", "w"))
check("system_role false refused (the owner decided the app format)", m.main([f"{D}/out5", "--config", f"{D}/c.json"] + base[1:]) == 1)
check("new rows in the app format: [system, user, assistant]", all([x["role"] for x in r["messages"]] == ["system", "user", "assistant"] for r in rows if r["src"] != "replay"))
c["system_role"] = True; c["sources"][0]["quota"] = 3400; c["total"] = 3200; json.dump(c, open(f"{D}/c.json", "w"))
check("over the cap: PROBLEM", m.main([f"{D}/out6", "--config", f"{D}/c.json"] + base[1:]) == 1)
cfg = json.load(open(os.path.join(TR, "stage4", "config.json")))
check("shipped config: quotas sum to 3,200 = total, stage2_lessons 400 spilling to new_kinds then factory_new, skill_calls 300 (owner 2026-12-08, taken from z2c_new 700 -> 400), the others unchanged",
      sum(s["quota"] for s in cfg["sources"]) == cfg["total"] == 3200 and cfg["system_role"]
      and {s["name"]: s["quota"] for s in cfg["sources"]} == {"replay": 616, "weak_kinds": 300, "reward_filtered": 200, "emulator_ok": 150, "howto": 150,
          "new_kinds": 250, "stage2_lessons": 400, "skill_calls": 300, "factory_new": 434, "z2c_new": 400, "multiturn": 0, "vision": 0}
      and next(s for s in cfg["sources"] if s["name"] == "stage2_lessons").get("spill") == ["new_kinds", "factory_new"])
r = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "leak_gate.py"), f"{D}/out4/train.jsonl", "--manifest", man], capture_output=True, text=True)
check("leak_gate.py passes the mix", r.returncode == 0)
# run 47607568524: no new how-to turns, and howto is the last spill source: its 150 were lost (2,650 rows). They go on.
write_turns(f"{D}/fac_nohow", [t for t in fac if t["kind"] != "howto"])
b7 = list(base); b7[b7.index(f"{D}/fac")] = f"{D}/fac_nohow"
rc7 = m.main([f"{D}/out7"] + b7); st7 = json.load(open(f"{D}/out7/stats.json"))
check("last spill source short (no new how-to): the rest still fills 3,200", rc7 == 0 and st7["rows"] == 3200 and "howto" not in st7["by_source"])
# owner 2026-12-06 23:30: weak families (stage 2 chat test: l_bracket 1/30, bushing 15/30, stepped_shaft 19/30) fill weak_kinds
wf = f"{D}/weakf.json"; json.dump({"kinds": [], "families": ["flange", "deepcad"]}, open(wf, "w"))
rc8 = m.main([f"{D}/out8"] + base + ["--weak", wf]); r8 = [json.loads(l) for l in open(f"{D}/out8/train.jsonl")]; st8 = json.load(open(f"{D}/out8/stats.json"))
wk = [r for r in r8 if r["src"] == "weak_kinds"]; fam = __import__("collections").Counter(frozen.sid(r["sample"]).rsplit("-", 1)[0] for r in wk)
check("weak families fill the weak quota, those families only, balanced", rc8 == 0 and len(wk) == 300 and set(fam) == {"flange", "deepcad"} and abs(fam["flange"] - fam["deepcad"]) <= 1)
check("weak families: never a reserved / held-out / chat sample, counts in mix.md", not any(frozen.reserved(frozen.sid(r["sample"]), 208) for r in wk)
      and not ({frozen.sid(r["sample"]) for r in wk} & {frozen.sid(x) for x in held_s}) and "weak families" in open(f"{D}/out8/mix.md").read()
      and st8.get("weak_families") == dict(fam))
# stage2_lessons (owner 2026-12-07 ~02:15) and the near-duplicate gate + leak report (owner 2026-12-07, top priority)
check("no lessons file: its 400 go to new_kinds first", st["by_source"].get("new_kinds", 0) > 250 and "stage2_lessons" not in st["by_source"])
evtxt = f"{D}/ev_chat.jsonl"; jl(evtxt, [msgs(turn("flange/150", "right", 0))])     # an eval text: flange-150's drawing turn
les = [{"messages": [{"role": "system", "content": "SYSTEM"}, {"role": "user", "content": f"lesson {i} fix plate L{i}0 x {i}5.5"},
         {"role": "assistant", "content": f'{{"name":"x","call":{{"tool":"t","n":"lesson-{i}"}}}}'}], "kind": "fix:lesson", "sample": f"lesson-plate-{i:04d}"} for i in range(30)]
les.append(dict(les[0], sample="plate-205"))                                              # a chat test sample id: refused
les.append(dict(msgs(turn("flange/150", "right", 0)), sample="lesson-plate-9999", kind="fix:lesson"))  # planted duplicate of the eval text
lf = jl(f"{D}/lessons.jsonl", les)
rc9 = m.main([f"{D}/out9"] + base + ["--lessons", lf, "--eval-text", f"dev={evtxt}"])
r9 = [json.loads(l) for l in open(f"{D}/out9/train.jsonl")]; st9 = json.load(open(f"{D}/out9/stats.json")); md9 = open(f"{D}/out9/mix.md").read()
l9 = [r for r in r9 if r["src"] == "stage2_lessons"]
check("stage2_lessons: the 30 clean lesson rows, never the chat sample or the planted duplicate", rc9 == 0 and len(l9) == 30
      and not any(frozen.sid(r["sample"]) in ("plate-205", "lesson-plate-9999") for r in l9))
check("its shortfall (370) goes to new_kinds then factory_new; total 3,200", st9["rows"] == 3200 and st9["by_source"]["new_kinds"] > 250)
check("planted duplicate refused by the near-duplicate gate (dev)", st9["refused"].get("near-duplicate: dev", 0) >= 1)
check("no row of any source shares the eval text's drawing (flange-150 turns refused everywhere)", not any(frozen.sid(r["sample"]) == "flange-150" for r in r9))
check("leak report in mix.md: per gate, per eval set, final check 0 overlaps", "## Leak report" in md9 and "final check: 0 overlaps" in md9 and "eval texts:" in md9
      and st9["leak_final_overlaps"] == 0)
import neardup
ix = neardup.EvalIndex(); ix.add("dev", msgs(turn("flange/150", "right", 0)))
check("leak_check finds a planted row (the build fails on it)", len(m.leak_check([dict(msgs(turn("flange/150", "right", 0)), sample="x-1", src="replay")], ix, lambda r: None)) == 1
      and m.leak_check([les[1]], ix, lambda r: None) == [])
# skill_calls (owner 2026-12-08 ~14:40 UTC): on-demand skills rows (skill_rows.py): 300, balanced over the three kinds, target=last kept
import skill_rows as SR
cd = f"{D}/cmd"; os.makedirs(cd)
sysd = {}; tl = []
for k in range(1000, 1012):
    for lang, tx in (("en", f"Drill hole {k} in Box 1"), ("ar", f"اعمل خرم {k} في Box 1")):
        sysd[f"{lang}{k}"] = "BASE\nYou are Agent 1 of 1. Do only this task: " + tx + "\nWork only on R; never.\nWrite your final {\"answer\"} in X."
        tl.append({"sample": f"cmd_hole_{lang}/{k}", "split": "train", "kind": "command:hole", "lang": lang, "sys": f"{lang}{k}", "prompt": "Bodies: none\nTask: " + tx, "answer": '{"tool":"hole","body":"Box 1","d":4}'})
json.dump(sysd, open(f"{cd}/systems.json", "w")); open(f"{cd}/turns.jsonl", "w").write("".join(json.dumps(t, ensure_ascii=False) + "\n" for t in tl))
sk = jl(f"{D}/skill_calls.jsonl", SR.build(os.path.join(TR, "..", "..", "app/src/debug/assets/ai/skills"), [cd], {"call": 140, "continue": 140, "nocall": 20}))
rc10 = m.main([f"{D}/out10"] + base + ["--skill-calls", sk]); r10 = [json.loads(l) for l in open(f"{D}/out10/train.jsonl")]; st10 = json.load(open(f"{D}/out10/stats.json"))
sc = [r for r in r10 if r["src"] == "skill_calls"]; kc = __import__("collections").Counter(r["kind"] for r in sc)
check("skill_calls: 300 rows balanced over call / continue / nocall (nocall short: its rest to the others), total 3,200", rc10 == 0 and len(sc) == 300 and kc["skill:nocall"] == 20 and abs(kc["skill:call"] - kc["skill:continue"]) <= 1 and st10["rows"] == 3200)
check("skill_calls: target=last survives into train.jsonl and the leak final check is 0", all(r.get("target") == "last" for r in sc if r["kind"] == "skill:continue") and st10["leak_final_overlaps"] == 0)
check("no skill_calls file: placeholder note, its 300 spill", "waits for skill_rows.py" in open(f"{D}/out/mix.md").read() and "skill_calls" not in st["by_source"])
# owner 2026-12-09: --maxlen drops rows over the length estimate (chars / 3) while picking; the pools refill, skill_calls stay balanced
ests = sorted(m.est_tokens(r) for r in r10); cut = ests[-1] - 1
rc11 = m.main([f"{D}/out11"] + base + ["--skill-calls", sk, "--maxlen", str(int(cut))]); r11 = [json.loads(l) for l in open(f"{D}/out11/train.jsonl")]; st11 = json.load(open(f"{D}/out11/stats.json"))
sc11 = [r for r in r11 if r["src"] == "skill_calls"]; kc11 = __import__("collections").Counter(r["kind"] for r in sc11)
check("maxlen: no row over the limit, over_maxlen 0, 'too long' counted, leak final check 0", all(m.est_tokens(r) <= cut for r in r11) and st11["over_maxlen"] == 0 and st11["refused"].get("too long", 0) > 0 and st11["leak_final_overlaps"] == 0)
check("maxlen: skill_calls keep the three kinds and the continue rows keep target=last", len(kc11) == 3 and all(r.get("target") == "last" for r in sc11 if r["kind"] == "skill:continue"))
check("maxlen: shipped config has maxlen 3584 (= stage4.sh MAXLEN_SET)", json.load(open(os.path.join(TR, "stage4", "config.json"))).get("maxlen") == 3584)
print(f"stage 4 mix: {ok}/{n}"); sys.exit(0 if ok == n else 1)

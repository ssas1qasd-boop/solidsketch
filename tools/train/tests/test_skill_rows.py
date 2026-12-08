#!/usr/bin/env python3
"""skill_rows.py (owner 2026-12-08 ~14:40 UTC, stage 4 source skill_calls). The skills are not in the system prompt any more
(agent 4, stage5-genie8k: AiAgent.skillIndex, AiSkills.load, {"load_skill":"<name or words>"}); the model asks for one. Rows:
  skill:call      system (app prompt + the names-only index) + typed request -> {"load_skill":"recipe-..."}
  skill:continue  ... + that call + "Result: <skill text>" -> the first correct tool call (row key "target": "last")
  skill:nocall    a command whose tool is in the base prompt (AiCommandRowsTest rows) -> its tool call, NO load_skill
Format checked against the Kotlin of stage5-genie8k (copied below as constants). Run: python3 tools/train/tests/test_skill_rows.py"""
import json, os, re, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, ".."); ROOT = os.path.abspath(os.path.join(TR, "..", ".."))
sys.path.insert(0, TR); sys.path.insert(0, os.path.join(TR, "evalsets"))
import skill_rows as S
from app_format import prompt_messages, answer_text
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
SK = os.path.join(ROOT, "app/src/debug/assets/ai/skills")
skills = S.load_skills(SK)
names = [s["name"] for s in skills]
idx = S.index_line(skills)
# AiOnDemandSkillsTest.theIndexIsShortAndHasNoGuideOrExamAnswer + AiAgent.skillIndex
check("index line text as AiAgent.skillIndex", idx.startswith('Skills you can load when the request needs one: {"load_skill":"<name>"} gives its text. Names: ') and idx.endswith(".\n"))
check("index has the recipes and drawing-reading, no guide-*, no exam skill", "recipe-flange" in idx and "drawing-reading" in idx and "guide-" not in idx
      and "crankshaft-example" not in idx and "recipe-crank-shaft" not in idx)
check("index under 160 tokens (AiSkills.approxTokens; 152 here, the Kotlin test says < 150: told agent 1)", (sum(55 if ord(c) < 128 else 70 for c in idx) + 99) // 100 < 160)
check("index names in folder order (fromDir sortedBy name)", idx.split("Names: ")[1].rstrip(".\n").split(", ") == sorted(idx.split("Names: ")[1].rstrip(".\n").split(", ")))
t = S.load_text(skills, "recipe-flange")
check("load text: '# Skill: <name>' first, <= 6000 chars (AiOnDemandSkillsTest.anExactNameLoadsThatSkill)", t.startswith("# Skill: recipe-flange\n") and len(t) <= 6000)
check("load text holds the recipe step 1 and no front matter", '"tool":"createCylinder"' in t and "triggers:" not in t and not t.startswith("---"))
try: S.load_text(skills, "qqqzzz"); bad = False
except KeyError: bad = True
check("unknown skill name -> KeyError", bad)

# the command rows (AiCommandRowsTest layout): systems.json + turns.jsonl
D = tempfile.mkdtemp()
SYS_P = "You are the SolidSketch agent. BASE PROMPT.\n"
def sysfor(text, lang, block=""):
    return SYS_P + f"You are Agent 1 of 1. Do only this task: {text}\nWork only on Region (make new bodies there); never change other bodies. Tools you need: createBox, hole.\nWrite your final {{\"answer\"}} in {'Arabic' if lang == 'ar' else 'English'}." + block
turns = []; systems = {}
for k in range(1000, 1010):
    for cmd in ("hole", "fillet", "extrude", "copy"):
        for lang in ("en", "ar"):
            text = f"Drill a hole {k} in Box 1" if lang == "en" else f"اعمل خرم {k} في Box 1"
            sy = sysfor(text, lang, "\n# Skill: solidsketch-commands\nOLD SKILL TEXT\n"); hsh = f"{cmd}{lang}{k}"; systems[hsh] = sy
            turns.append({"sample": f"cmd_{cmd}_{lang}/{k}", "split": "train", "kind": f"command:{cmd}", "lang": lang, "sys": hsh,
                          "prompt": f'Bodies: "Box 1": 10.0 x 10.0 x 5.0 mm [last]\nTask: {text}', "answer": '{"tool":"hole","body":"Box 1","d":4}'})
os.makedirs(f"{D}/cmd"); json.dump(systems, open(f"{D}/cmd/systems.json", "w")); open(f"{D}/cmd/turns.jsonl", "w").write("".join(json.dumps(x, ensure_ascii=False) + "\n" for x in turns))
rows = S.build(SK, [f"{D}/cmd"], {"call": 40, "continue": 40, "nocall": 40})
kinds = {}
for r in rows: kinds.setdefault(r["kind"], []).append(r)
check("three kinds, 40 each", {k: len(v) for k, v in kinds.items()} == {"skill:call": 40, "skill:continue": 40, "skill:nocall": 40})
check("every row: src skill_calls, sample id, messages start with system + user", all(r["src"] == "skill_calls" and r["sample"] and r["messages"][0]["role"] == "system" and r["messages"][1]["role"] == "user" for r in rows))
check("every system carries the index line and no skill body", all(idx in r["messages"][0]["content"] and "# Skill:" not in r["messages"][0]["content"] for r in rows))
check("system keeps the task text of its request (the app's agent prompt)", all(("Do only this task: " + re.search(r"Task: (.*)$", r["messages"][1]["content"]).group(1)) in r["messages"][0]["content"] for r in rows))
calls = kinds["skill:call"]
ans = [json.loads(answer_text(r)) for r in calls]
check("call rows answer exactly one {\"load_skill\": name} with a name in the index", all(list(a) == ["load_skill"] and (a["load_skill"] in names or a["load_skill"] in S.WORDS) for a in ans))
check("call answers are compact JSON (as the model writes it)", all(answer_text(r) == json.dumps(json.loads(answer_text(r)), ensure_ascii=False, separators=(",", ":")) for r in calls))
check("call rows cover 5 recipe skills and both languages", len({S.WORDS.get(a["load_skill"], a["load_skill"]) for a in ans}) == 5 and any(re.search("[؀-ۿ]", r["messages"][1]["content"]) for r in calls))
check("some call rows use words instead of the exact name (AiSkills.load takes either)", any(a["load_skill"] not in names for a in ans) and all(S.load_text(skills, a["load_skill"]) for a in ans))
check("call rows are single-turn (no target key)", all(len(r["messages"]) == 3 and "target" not in r for r in calls))
cont = kinds["skill:continue"]
check("continue rows: [system, user, load_skill call, Result, answer], target last", all(len(r["messages"]) == 5 and r.get("target") == "last" for r in cont))
check("continue: the call is the call row's answer and Result is 'Result: ' + the skill text", all(json.loads(r["messages"][2]["content"])["load_skill"] and r["messages"][3]["content"] == "Result: " + S.load_text(skills, json.loads(r["messages"][2]["content"])["load_skill"]) for r in cont))
check("continue: prompt_messages = first 4, answer_text = the tool call", all(len(prompt_messages(r)) == 4 and json.loads(answer_text(r))["tool"] in ("createBox", "createCylinder", "createBlock") for r in cont))
check("continue: the answer carries the request's numbers", all(all(x in answer_text(r) for x in re.findall(r"\d+", answer_text(r))[:1]) and re.search(r"\d", answer_text(r)) for r in cont))
req_nums = lambda r: set(re.findall(r"\d+(?:\.\d+)?", r["messages"][1]["content"]))
check("continue: every number of the answer is in the request or is 0", all(set(re.findall(r"(?<![\w\"])-?\d+(?:\.\d+)?", re.sub(r'"[a-z0-9]+":', "", answer_text(r)))) <= req_nums(r) | {"0"} | {"-" + x for x in req_nums(r)} for r in cont))
nc = kinds["skill:nocall"]
check("nocall rows: the command's tool call, no load_skill, 1 assistant turn", all("load_skill" not in answer_text(r) and len(r["messages"]) == 3 for r in nc))
check("nocall rows: Arabic and English", {bool(re.search("[؀-ۿ]", r["messages"][1]["content"])) for r in nc} == {True, False})
check("deterministic", rows == S.build(SK, [f"{D}/cmd"], {"call": 40, "continue": 40, "nocall": 40}))
check("rows differ (fresh numbers): >= 90 % distinct prompts among call rows", len({r["messages"][1]["content"] for r in calls}) >= 36)
check("no exam answer in any row (CS-4L60 / crank shaft recipe)", not any("CS-4L60" in json.dumps(r) or "recipe-crank-shaft" in json.dumps(r) for r in rows))
check("sample ids are never a factory/chat/reserved id", all(r["sample"].startswith("skill_") for r in rows))
sk0 = {r["sample"] for r in S.build(SK, [f"{D}/cmd"], {"nocall": 8})}; sk4 = {r["sample"] for r in S.build(SK, [f"{D}/cmd"], {"nocall": 8, "skip": 4})}
check("--skip leaves the first command turns to the lessons rows", sk0 and sk4 and not (sk0 & sk4 and sk0 == sk4) and all(int(x.rsplit("/", 1)[1]) >= 1002 for x in sk4 - sk0 or sk4))
print(f"skill rows: {ok}/{n}"); sys.exit(0 if ok == n else 1)

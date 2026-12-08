#!/usr/bin/env python3
"""skill_eval.py (owner 2026-12-09): the load_skill eval set (seeds 9000+, never trained) and its scoring.
  eval:call      worker prompt (system + index, typed request) -> must answer {"load_skill": <right recipe>}
  eval:nocall    commands the base prompt covers -> must NOT call a skill and answer a tool call
  eval:continue  prompt up to the Result -> must answer the tool call (the recipe's first tool)
  eval:json_judge / eval:json_plan  judge / plan system + index + request + call + Result -> must return the role's own JSON
Metrics: call rate, exact skill rate, nocall rate, continue tool rate, JSON-return rate (judge, plan).
Run: python3 tools/train/tests/test_skill_eval.py"""
import json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, ".."); ROOT = os.path.abspath(os.path.join(TR, "..", ".."))
sys.path.insert(0, TR)
import skill_rows as SR, skill_eval as E
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
SK = os.path.join(ROOT, "app/src/debug/assets/ai/skills")
D = tempfile.mkdtemp(); os.makedirs(f"{D}/cmd")
json.dump({"e": "BASE\nYou are Agent 1 of 1. Do only this task: Drill a hole\nWork only on R.\nWrite your final {\"answer\"} in English.", "a": "BASE\nYou are Agent 1 of 1. Do only this task: اعمل خرم\nWork only on R.\nWrite your final {\"answer\"} in Arabic."}, open(f"{D}/cmd/systems.json", "w"))
tl = [{"sample": f"cmd_hole_{l}/1000", "kind": "command:hole", "sys": l[0], "prompt": "Bodies: none\nTask: " + t, "answer": "{}"} for l, t in (("en", "Drill a hole"), ("ar", "اعمل خرم"))]
open(f"{D}/cmd/turns.jsonl", "w").write("".join(json.dumps(t, ensure_ascii=False) + "\n" for t in tl))
rows = E.make(SK, [f"{D}/cmd"], {"call": 20, "nocall": 20, "continue": 10, "judge": 10, "plan": 10})
by = {}
for r in rows: by.setdefault(r["kind"], []).append(r)
check("five kinds with the asked counts", {k: len(v) for k, v in by.items()} == {"eval:call": 20, "eval:nocall": 20, "eval:continue": 10, "eval:json_judge": 10, "eval:json_plan": 10})
check("each row: id, kind, messages (prompt only, no assistant last), want", all(r["id"] and r["messages"][-1]["role"] == "user" and r["want"] for r in rows) and len({r["id"] for r in rows}) == len(rows))
check("every system carries the index line and no skill block", all(SR.index_line(SR.load_skills(SK)) in r["messages"][0]["content"] and "# Skill:" not in r["messages"][0]["content"] for r in rows))
trained = {r["sample"] for r in SR.build(SK, [f"{D}/cmd"], {"call": 100, "continue": 100, "nocall": 0})}
check("seeds 9000+: no eval request equals a trained skill_rows request", not ({r["messages"][1]["content"] for r in rows if r["kind"] in ("eval:call", "eval:continue")} & {m["messages"][1]["content"] for m in SR.build(SK, [f"{D}/cmd"], {"call": 100, "continue": 100, "nocall": 0})}))
check("continue prompts end with the Result of the right recipe", all(r["messages"][-1]["content"].startswith("Result: # Skill: recipe-") and r["messages"][-2]["content"].startswith('{"load_skill"') for r in by["eval:continue"]))
check("judge / plan prompts end with a Result too", all(r["messages"][-1]["content"].startswith("Result: # Skill: ") for r in by["eval:json_judge"] + by["eval:json_plan"]))
check("deterministic", rows == E.make(SK, [f"{D}/cmd"], {"call": 20, "nocall": 20, "continue": 10, "judge": 10, "plan": 10}))
# scoring: perfect answers, then wrong ones
def gold(r): return r["want"]
good = {r["id"]: (r["want"] if r["kind"] != "eval:json_judge" else '{"ok":true}') for r in rows}
good.update({r["id"]: '{"steps":[{"title":"a","do":"b"}]}' for r in by["eval:json_plan"]})
m = E.score(rows, good)
check("perfect answers: every rate 1.0", m["call_rate"] == 1 and m["exact_skill_rate"] == 1 and m["nocall_rate"] == 1 and m["continue_tool_rate"] == 1 and m["json_return_rate"] == 1)
bad = dict(good)
for r in by["eval:call"][:10]: bad[r["id"]] = '{"tool":"createBox","w":1}'
for r in by["eval:nocall"][:5]: bad[r["id"]] = '{"load_skill":"recipe-flange"}'
for r in by["eval:json_judge"][:4]: bad[r["id"]] = "The step is fine."
for r in by["eval:call"][10:12]: bad[r["id"]] = '{"load_skill":"recipe-plate"}' if "plate" not in r["want"] else '{"load_skill":"recipe-flange"}'
m = E.score(rows, bad)
check("json_return_rate counts judge + plan only (16 of 20)", abs(m["json_return_rate"] - 16 / 20) < 1e-9)
check("a missing answer counts as wrong", E.score(rows, {})["call_rate"] == 0)
mk = os.path.join(D, "e.jsonl"); sc = subprocess.run([sys.executable, os.path.join(TR, "skill_eval.py"), "make", SK, f"{D}/cmd", mk, "--call", "6", "--nocall", "6", "--continue", "4", "--judge", "4", "--plan", "4"], capture_output=True, text=True)
check("CLI make writes the jsonl", sc.returncode == 0 and sum(1 for _ in open(mk)) == 24)
gp = os.path.join(D, "got.json"); json.dump({r["id"]: r["want"] if r["kind"] not in ("eval:json_judge", "eval:json_plan") else ('{"ok":true}' if r["kind"].endswith("judge") else '{"steps":[1]}') for r in map(json.loads, open(mk))}, open(gp, "w"))
sc = subprocess.run([sys.executable, os.path.join(TR, "skill_eval.py"), "score", mk, gp], capture_output=True, text=True)
check("CLI score prints the rates, exit 0", sc.returncode == 0 and "call_rate" in sc.stdout)
print(f"skill eval: {ok}/{n}"); sys.exit(0 if ok == n else 1)

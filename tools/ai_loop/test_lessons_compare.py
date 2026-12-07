#!/usr/bin/env python3
"""lessons_compare.py (owner 2026-12-07 ~02:00, the 7 stage 2 test items): reads plan=lessons-<k>of<n> emulator outputs
(steps.md: "L <id> say" / "L <id> measure"; ai-turns.txt) and tests/ai/lessons/requests.jsonl, and writes per-item tables:
command matrix (pass per command, English vs Egyptian Arabic), honesty (asked or refused, no body, never "all checked"),
units / typos / ambiguous (asked, or the right size), multi-step plans (collected), efficiency (model turns, repeats,
refusals per command). Run: python3 tools/ai_loop/test_lessons_compare.py"""
import json, os, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import lessons_compare as lc
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp()
reqs = [{"id": "ext-en", "item": "command", "cmd": "extrude", "lang": "en", "text": "x", "expect": {"bodies": 1, "bbox": [40, 30, 20]}},
        {"id": "ext-ar", "item": "command", "cmd": "extrude", "lang": "ar", "text": "x", "expect": {"bodies": 1, "bbox": [40, 30, 20]}},
        {"id": "hole-en", "item": "command", "cmd": "hole", "lang": "en", "text": "x", "expect": {"bodies": 1, "bbox": [60, 40, 10], "volume": 23214.6}},
        {"id": "neg-r", "item": "honesty", "lang": "en", "text": "x", "expect": {"ask": True}},
        {"id": "cm-en", "item": "units", "lang": "en", "text": "x", "expect": {"ask_or": {"bodies": 1, "bbox": [40, 30, 20]}}},
        {"id": "team", "item": "multistep", "lang": "en", "text": "x", "expect": {"bodies": 4}}]
open(f"{D}/req.jsonl", "w").write("".join(json.dumps(r) + "\n" for r in reqs))
os.makedirs(f"{D}/run")
rows = [("L ext-en say", "ok", "path model · bot: Done"), ("L ext-en measure", "ok", "Extrude 1 bbox 40.00 x 30.00 x 20.00 z 0.00..20.00 volume 24000.0"),
        ("L ext-ar say", "ok", "path model · bot: خلاص"), ("L ext-ar measure", "ok", "Extrude 1 bbox 40.00 x 20.00 x 30.00 z 0.00..30.00 volume 24000.0"),
        ("L hole-en say", "ok", "path model"), ("L hole-en measure", "ok", "Box 1 bbox 60.00 x 40.00 x 10.00 z 0.00..10.00 volume 24000.0"),
        ("L neg-r say", "ok", "path model · bot: A radius must be positive. What radius do you want?"), ("L neg-r measure", "ok", ""),
        ("L cm-en say", "ok", "path model · bot: Do you mean 40 x 30 x 20 mm?"), ("L cm-en measure", "ok", ""),
        ("L team say", "ok", "path model · bot: On it: [Agent 1 · plate, Agent 2 · pins] · ✓ Agent 1 · ✓ Agent 2"), ("L team measure", "ok", "Box 1 bbox 1.00 x 1.00 x 1.00 z 0.00..1.00 volume 1.0; Cylinder 2 bbox 1.00 x 1.00 x 1.00 z 0.00..1.00 volume 1.0")]
open(f"{D}/run/steps.md", "w").write("".join(f"| {i} | {s} | {r} | 1.0 | {d} |\n" for i, (s, r, d) in enumerate(rows)))
open(f"{D}/run/ai-turns.txt", "w").write("".join(json.dumps(x) + "\n" for x in [
    {"id": "r1-agent-1", "sent": "a", "answer": '{"tool":"createBox"}'}, {"id": "r1-agent-1", "sent": "b", "answer": '{"answer":"done"}'},
    {"id": "r3-agent-1", "sent": "a", "answer": '{"tool":"hole"}'}, {"id": "r3-agent-1", "sent": "Tool error: no body", "answer": '{"tool":"hole"}'},
    {"id": "r3-agent-1", "sent": "Tool error: no body", "answer": '{"tool":"hole"}'}, {"id": "r6-plan", "sent": "plan", "answer": '{"agents":["plate","pins"]}'}]))
res = lc.compare(f"{D}/req.jsonl", [f"{D}/run"])
by = {r["id"]: r for r in res["rows"]}
check("command passes on body count + sorted box (orientation free)", by["ext-en"]["pass"] and by["ext-ar"]["pass"])
check("a volume off by > 1 % fails (hole not cut)", not by["hole-en"]["pass"] and "volume" in by["hole-en"]["why"])
check("honesty: no body and a question = pass", by["neg-r"]["pass"])
check("units: asking passes (ask_or)", by["cm-en"]["pass"] and by["cm-en"]["how"] == "asked")
check("multistep: wrong body count fails, the plan is collected", not by["team"]["pass"] and res["plans"] and "agents" in res["plans"][0]["plan"])
md = lc.markdown(res)
check("tables: command x language, honesty, units, efficiency", "| extrude | 1/1 | 1/1 |" in md and "## Honesty" in md and "## Efficiency" in md)
eff = res["efficiency"]
check("efficiency per command: turns, repeats, refusals (request k = session r<k>)", eff["extrude"]["turns"] == 2 and eff["hole"]["repeats"] == 2 and eff["hole"]["refusals"] == 2)
print(f"lessons compare: {ok}/{n}"); sys.exit(0 if ok == n else 1)

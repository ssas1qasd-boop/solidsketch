#!/usr/bin/env python3
"""Owner 2026-12-08 (stage 4 source skill_calls): a row may train its LAST assistant message ("target": "last") so the
answer after a skill text can be trained with the whole conversation (system, request, load_skill call, Result) as prompt.
Rows without the key behave exactly as before (first assistant message). Run: python3 tools/train/tests/test_app_format_target.py"""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, "..")
sys.path.insert(0, TR)
import app_format as A
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
S = {"role": "system", "content": "SYS"}; U = {"role": "user", "content": "make a flange"}
C = {"role": "assistant", "content": '{"load_skill":"recipe-flange"}'}; R = {"role": "user", "content": "Result: # Skill: recipe-flange"}
F = {"role": "assistant", "content": '{"tool":"createCylinder","d":120}'}
one = {"messages": [S, U, C]}; two = {"messages": [S, U, C, R, F], "target": "last"}; plain = {"messages": [S, U, C, R, F]}
check("default: prompt is up to the first assistant", A.prompt_messages(plain) == [S, U] and A.answer_text(plain) == C["content"])
check("single-turn row unchanged", A.prompt_messages(one) == [S, U] and A.answer_text(one) == C["content"])
check("target last: prompt = all but the last assistant", A.prompt_messages(two) == [S, U, C, R])
check("target last: answer = the last assistant", A.answer_text(two) == F["content"])
check("target last: full_prompt holds the system and every user turn", A.full_prompt(two) == "SYS\n\nmake a flange\n\nResult: # Skill: recipe-flange" and True)
for k in ("train.py", "grpo.py", "score.py"):
    check(f"kernel/{k} block equal", A.block(os.path.join(TR, "kernel", k)) == A.block(os.path.join(TR, "app_format.py")))
print(f"app_format target: {ok}/{n}"); sys.exit(0 if ok == n else 1)

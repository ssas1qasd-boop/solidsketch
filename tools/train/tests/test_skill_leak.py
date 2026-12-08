#!/usr/bin/env python3
"""stage5/skill_leak.py (owner 2026-12-09): the skill_calls rows that go into the role adapters' data are checked again against
EVERY eval text of the stage 5 build (dev, test, held-out 150, chat test, stage 5 frozen sets, emulator cases): near-duplicate index
plus sample ids; exit 1 with the reasons when one overlaps. Run: python3 tools/train/tests/test_skill_leak.py"""
import json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, "..")
sys.path.insert(0, TR); sys.path.insert(0, os.path.join(TR, "stage5"))
import skill_rows as S
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp()
rows = [{"messages": [{"role": "system", "content": "S"}, {"role": "user", "content": "Bodies: none\nTask: " + S.request("flange", "en", 3000 + i)[0]},
                      {"role": "assistant", "content": '{"load_skill":"recipe-flange"}'}], "kind": "skill:call", "sample": f"skill_flange_en/{3000 + i}", "src": "skill_calls"} for i in range(5)]
sk = os.path.join(D, "s4.jsonl"); open(sk, "w").write("".join(json.dumps(r) + "\n" for r in rows))
clean = os.path.join(D, "ev.jsonl"); open(clean, "w").write(json.dumps({"sample": "plate-1", "prompt": "make a plate 77 x 55 x 9 with holes 5 and 6"}) + "\n")
dup = os.path.join(D, "ev2.jsonl"); open(dup, "w").write(json.dumps({"sample": "x-9", "prompt": rows[2]["messages"][1]["content"]}) + "\n")
byid = os.path.join(D, "ev3.jsonl"); open(byid, "w").write(json.dumps({"sample": "skill_flange_en-3001", "prompt": "unrelated words"}) + "\n")
run = lambda *ev: subprocess.run([sys.executable, os.path.join(TR, "stage5", "skill_leak.py"), sk] + list(ev), capture_output=True, text=True)
r = run(clean); check("clean eval: exit 0, 0 overlaps", r.returncode == 0 and "0 overlaps" in r.stdout)
r = run(clean, dup); check("an eval text equal to a skill row's request: exit 1 and says which", r.returncode == 1 and "PROBLEM" in r.stdout and "skill_flange_en-3002" in r.stdout)
r = run(byid); check("an eval sample id equal to a skill row: exit 1", r.returncode == 1)
print(f"skill leak: {ok}/{n}"); sys.exit(0 if ok == n else 1)

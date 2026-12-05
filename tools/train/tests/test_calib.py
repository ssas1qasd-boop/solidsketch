#!/usr/bin/env python3
"""Owner 2026-12-05: the quantization calibration set comes from training turns only, never from the 150 held-out turns,
the 240 test samples or any exam set. tools/train/npu/calib.py must refuse each kind of leak and pass a clean set.
Run: python3 tools/train/tests/test_calib.py"""
import json, os, sys, tempfile
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "npu"))
import calib


def row(user, answer="{}"):
    return {"messages": [{"role": "user", "content": user}, {"role": "assistant", "content": answer}]}


d = tempfile.mkdtemp()
files = os.path.join(d, "files"); os.makedirs(files); skills = os.path.join(d, "skills", "exam-x"); os.makedirs(skills)
open(os.path.join(d, "chat.txt"), "w").write("plate-200\ndeepcad-207\n")
json.dump({"drawing": "Plate 70 x 40"}, open(os.path.join(files, "plate-200.truth.json"), "w"))
json.dump({"drawing": "DeepCAD model 0039-00396784"}, open(os.path.join(files, "deepcad-207.truth.json"), "w"))
open(os.path.join(skills, "SKILL.md"), "w").write(
    "---\nname: exam-x\nexclude: crank, CS-4L60\n---\nThe main journal M1 is a cylinder of 60 mm at the origin, 40 long.\n")
ev = os.path.join(d, "eval.jsonl")
with open(ev, "w") as f: f.write(json.dumps(row("Drawing F-PLATE-150 - Sheet 1\nmake it", '{"tool":"x"}')) + "\n")
ctx = calib.Forbidden([ev], os.path.join(d, "chat.txt"), files, os.path.join(d, "skills"))

clean = [row("Drawing F-PLATE-010 - Sheet 1\nmodel it"), row("Drawing DC-0001-00010000 - Sheet 1"), row("How do I fillet?")]
leaks = {
    "held-out turn": row("Drawing F-PLATE-150 - Sheet 1\nmake it", '{"tool":"x"}'),
    "held-out sample, other turn": row("Drawing F-PLATE-150 - Sheet 1\nfix this"),
    "test sample (factory)": row("Drawing F-PLATE-200 - Sheet 1"),
    "test sample (DeepCAD)": row("Drawing DC-0039-00396784 - Sheet 1"),
    "CS-4L60 marker": row("the CS-4L60 crankshaft"),
    "CS-4L60 guide text": row("note: The main journal M1 is a cylinder of 60 mm at the origin, 40 long."),
    "Zero-to-CAD exam": row("sample z2c-exam/abc"),
    "NIST exam": row("NIST test part CTC-01"),
}
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond)
    if not cond: print("FAIL:", name)
check("clean set passes", ctx.problems(clean) == [])
for name, r in leaks.items(): check(f"refuses: {name}", len(ctx.problems(clean + [r])) == 1)
picked = calib.pick([clean * 50], 64, 1)
check("pick takes the asked count from training rows", len(picked) == 64 and all(r in clean for r in picked))
print(f"calibration from training only: {ok}/{n}"); sys.exit(0 if ok == n else 1)

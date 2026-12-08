#!/usr/bin/env python3
"""neardup.py (owner 2026-12-07: no stage 4 row may have been seen in any eval/test): a row is refused when it shares a
sample id or a drawing id (F-PLATE-205) with an eval text, when its normalized user text (lowercase, numbers kept,
whitespace and punctuation stripped) equals one, or when 80 % of its number-bearing word 5-grams are in one eval text
(the same drawing in other words). Template words alone never match. Run: python3 tools/train/tests/test_neardup.py"""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, "..", "evalsets"))
import neardup as nd
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
def row(user, sample="", sys_="SYS"):
    return {"messages": [{"role": "system", "content": sys_}, {"role": "user", "content": user}, {"role": "assistant", "content": "{}"}], "sample": sample}
D205 = ("Model the part in the attached drawing.\nDrawing text (part 1 of 1):\nPlate 130 × 35 × 21, 2 × Ø11\nDrawing F-PLATE-205 - Sheet 1 of 1\n"
        "Plate 130 × 35 × 21: length 130 (X), width 35 (Y), thickness 21 (Z).\n2 through holes Ø11 at x = -54, y = 0; x = 54, y = 0.\n—\nWrite the map: the first task's line.")
idx = nd.EvalIndex()
idx.add("chat test", row(D205, "plate/205")); idx.add("guide preview", row("Show me how Hole works, please."))
idx.add("held-out 150", row("Map: T1 PL1 plate ✓\nTask T2: the hole Ø8 at x = 10, y = 20 on PL1, depth 6.", "plate/031"))
check("same sample id refused", idx.why(row("anything else", "plate-205")) == "chat test")
check("same drawing id in other words refused", idx.why(row("Please build drawing F-PLATE-205 for me.", "plate/999")) == "chat test")
check("same question, other case / punctuation / spaces refused", idx.why(row("show me how HOLE works please")) == "guide preview")
reworded = D205.replace("Model the part in the attached drawing.", "Build this part from the sheet, thanks!").replace("Drawing F-PLATE-205 - Sheet 1 of 1\n", "").replace("—\nWrite the map: the first task's line.", "—\nNext line please.")
check("the same drawing text reworded around (n-gram overlap) refused", idx.why(row(reworded, "plate/777")) == "chat test")
other = D205.replace("130", "140").replace("35", "45").replace("21", "12").replace("-54", "-60").replace("x = 54", "x = 60").replace("205", "212")
check("a new drawing of the same family (template words, other numbers) passes", idx.why(row(other, "plate/212")) is None)
check("a new guide question passes", idx.why(row("What are the steps for Loft in SolidSketch?")) is None)
check("system prompt text is not compared (only the user turn)", idx.why(row("Write the map.", "plate/300", sys_=D205)) is None)
check("counts per eval set", idx.counts() == {"chat test": 1, "guide preview": 1, "held-out 150": 1})
check("normalize keeps numbers and Arabic", nd.norm("Ø11 at x = -54, إزاي؟") == "11atx54إزاي")
multi = {"messages": [{"role": "system", "content": "S"}, {"role": "user", "content": "Show me how HOLE works please"}, {"role": "assistant", "content": '{"load_skill":"x"}'},
                      {"role": "user", "content": "Result: shared skill text"}, {"role": "assistant", "content": "{}"}], "sample": "skill_x-1", "target": "last"}
check("a multi-turn row is compared by every user turn, not only the last (owner 2026-12-09)", idx.why(multi) == "guide preview")
check("multi-turn row with a clean request passes", idx.why(dict(multi, messages=[multi["messages"][0], dict(multi["messages"][1], content="Make a plate 77 x 55")] + multi["messages"][2:])) is None)
mid = {"messages": [{"role": "system", "content": "S"}, {"role": "user", "content": "Make a plate 77 x 55"}, {"role": "assistant", "content": "{}"}, {"role": "user", "content": "Show me how HOLE works please"}, {"role": "assistant", "content": "{}"}], "sample": "m-1"}
check("a middle/last user turn that equals an eval text is refused too", idx.why(mid) == "guide preview")
check("a Result: tool text equal to an eval text is not compared", idx.why(dict(mid, messages=mid["messages"][:3] + [{"role": "user", "content": "Result: Show me how HOLE works please"}, mid["messages"][4]])) is None)
print(f"neardup: {ok}/{n}"); sys.exit(0 if ok == n else 1)

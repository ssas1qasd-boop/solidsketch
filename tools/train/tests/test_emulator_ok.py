#!/usr/bin/env python3
"""emulator_ok from NEW look-alike chat samples (owner 2026-12-07 ~03:20, option c): emulator_ok_samples.py lists new
factory samples (2000+, fresh seeds, never one of the 240 chat-test ids), emulator_ok_rows.py turns the real model's
correct emulator answers on them (body count + box + volume = the sample's truth.json) into rows {sample, messages, ok};
stage4_mix takes them through every gate and the near-duplicate gate (0 overlaps). Run: python3 tools/train/tests/test_emulator_ok.py"""
import json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, ".."); sys.path.insert(0, TR); sys.path.insert(0, os.path.join(TR, "evalsets"))
import emulator_ok_samples as eos, emulator_ok_rows as eor, frozen, neardup
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp()
open(f"{D}/chat.txt", "w").write("plate-205\nplate-2003\nbushing-210\n")
ids = eos.pick(["plate", "bushing"], 2000, 5, f"{D}/chat.txt")
check("new look-alike ids 2000+, 5 per family, never a chat-test id", len(ids) == 9 and "plate-2003" not in ids and all(frozen.sample_number(i) >= 2000 for i in ids))
check("never reserved for the eval sets, not the lessons range", not any(frozen.reserved(i) for i in ids) and all(frozen.sample_number(i) >= frozen.EMULATOR_OK_FROM for i in ids))
# a fake emulator run: two new samples, one built right, one wrong; and a chat-test id slipped into the list
os.makedirs(f"{D}/run"); os.makedirs(f"{D}/truth")
for s, box, vol in (("plate-2000", [130, 35, 21], 91565), ("plate-2001", [100, 50, 10], 50000), ("plate-205", [1, 1, 1], 1)):
    json.dump({"bodies": 1, "check": [{"bbox": box, "volume": vol, "z": [0, box[2]]}]}, open(f"{D}/truth/{s}.truth.json", "w"))
steps = [("C plate-2000 chat", "ok", "bot: ✓ Done"), ("C plate-2000 measure", "ok", "Box 24 bbox 130.00 x 35.00 x 21.00 z 0.00..21.00 volume 91565.0"),
         ("C plate-2001 chat", "ok", "bot: ✓ Done"), ("C plate-2001 measure", "ok", "Box 25 bbox 100.00 x 50.00 x 21.00 z 0.00..21.00 volume 105000.0"),
         ("C plate-205 chat", "ok", "bot: ✓"), ("C plate-205 measure", "ok", "Box 26 bbox 1.00 x 1.00 x 1.00 z 0.00..1.00 volume 1.0")]
open(f"{D}/run/steps.md", "w").write("".join(f"| {i} | {a} | {b} | 1 | {c} |\n" for i, (a, b, c) in enumerate(steps)))
turns = []
for k, s in enumerate(("plate-2000", "plate-2001", "plate-205"), 1):
    turns += [{"id": f"r{k}-agent-1-map", "open": "MAP SYSTEM"}, {"id": f"r{k}-agent-1-map", "sent": f"Model the part.\nDrawing text:\nDrawing F-PLATE-{s[6:]}\nPlate", "answer": '{"name":"plate","call":{}}'},
              {"id": f"r{k}-agent-1-T1", "open": "TASK SYSTEM"}, {"id": f"r{k}-agent-1-T1", "sent": "Task T1", "answer": '{"tool":"createBox"}'}]
open(f"{D}/run/ai-turns.txt", "w").write("".join(json.dumps(t) + "\n" for t in turns))
rows = eor.rows([f"{D}/run"], f"{D}/truth", f"{D}/chat.txt")
ss = {r["sample"] for r in rows}
check("only the correct new sample's turns become rows (plate-2000), never the wrong one or a chat-test id", ss == {"plate-2000"} and len(rows) == 2)
check("rows are [system, user, assistant] from the server log, ok true", all([m["role"] for m in r["messages"]] == ["system", "user", "assistant"] and r["ok"] is True for r in rows)
      and rows[0]["messages"][0]["content"] == "MAP SYSTEM")
# the near-duplicate gate: a row that repeats a chat-test drawing is refused, the new ones pass
ix = neardup.EvalIndex(); ix.add("chat test", {"messages": [{"role": "user", "content": "Drawing F-PLATE-205\nPlate"}], "sample": "plate/205"})
check("near-duplicate gate: 0 overlaps for the new rows, a planted chat drawing refused", all(ix.why(r) is None for r in rows)
      and ix.why({"messages": [{"role": "user", "content": "x Drawing F-PLATE-205"}], "sample": "plate-2009"}) == "chat test")
print(f"emulator_ok: {ok}/{n}"); sys.exit(0 if ok == n else 1)

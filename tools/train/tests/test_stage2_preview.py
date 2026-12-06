#!/usr/bin/env python3
"""stage2_preview.py (owner 2026-12-06 16:40): a few NEW user-guide questions (stage 4's how-to rows, src=howto, never
trained) answered by exported .litertlm files on CPU, printed beside the expected answer. Fake asker here; no model.
Run: python3 tools/train/tests/test_stage2_preview.py"""
import json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, "..", "export"))
import stage2_preview as sp
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
rows = []
for i in range(6):
    q = f"What are the steps for Loft {i}?" if i % 2 else f"إزاي أستخدم Loft {i}؟"
    rows.append({"messages": [{"role": "system", "content": "SYS"}, {"role": "user", "content": q},
                              {"role": "assistant", "content": json.dumps({"answer": f"Tap Loft. step {i}"})}], "kind": "howto", "src": "howto", "sample": f"guide-c1-loft-{i}"})
rows.append({"messages": [{"role": "user", "content": "map"}, {"role": "assistant", "content": "{}"}], "kind": "right", "src": "replay", "sample": "plate-1"})
p = sp.pick(rows, 4)
check("picks only new how-to rows, both languages, in a fixed order", len(p) == 4 and all(r["src"] == "howto" for r in p)
      and any(r["messages"][1]["content"].isascii() for r in p) and any(not r["messages"][1]["content"].isascii() for r in p) and p == sp.pick(rows, 4))
asked = []
def fake(msgs): asked.append(msgs); return json.dumps({"answer": "Tap Loft. step 1"}) if "1" in msgs[-1]["content"] else "no idea"
res = sp.run(p, {"stage 2": fake})
check("asks with [system, user] only (no answer leaked)", all([m["role"] for m in m_] == ["system", "user"] for m_ in asked))
check("each result: question, expected, answer per model, exact flag", all({"question", "expected", "answers"} <= set(r) for r in res)
      and any(r["answers"]["stage 2"]["exact"] for r in res) and not all(r["answers"]["stage 2"]["exact"] for r in res))
md = sp.markdown(res)
check("markdown table with every question", md.count("\n| ") >= 4 and "stage 2" in md)
print(f"stage2 preview: {ok}/{n}"); sys.exit(0 if ok == n else 1)

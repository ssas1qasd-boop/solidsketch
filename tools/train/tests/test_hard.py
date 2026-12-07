#!/usr/bin/env python3
"""Owner 2026-12-07 ~16:30 UTC, stage 3 full on HARD prompts: tools/train/grpo/hard.py (no GPU).
Run: python3 tools/train/tests/test_hard.py"""
import json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, "..", "grpo"))
import hard
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)

def row(kind, user, ans, sys_="You are SolidSketch."):
    return {"kind": kind, "messages": [{"role": "system", "content": sys_}, {"role": "user", "content": user}, {"role": "assistant", "content": ans}]}

# kind failure table from stage 2's eval rows
ev = [{"kind": "task:copy", "got": '{"a":1}', "want": '{"a":1}'}] * 4 + [{"kind": "task:loft", "got": "x", "want": '{"b":2}'}] * 3 \
   + [{"kind": "fix:extrude", "got": '{"c":1}', "want": '{"c":2}'}]
kf = hard.kind_fail(ev)
check("kind_fail: smoothed fail rate, all ok kind low", kf["task:copy"] < 0.2 and kf["task:loft"] > 0.7)
check("kind_fail: top-level prefixes too", "task" in kf and "fix" in kf)
check("fail_of: unknown full kind falls back to its prefix", hard.fail_of("task:new", kf) == kf["task"])
check("fail_of: unknown prefix = the prior 0.5", hard.fail_of("map:x", kf) == 0.5)

check("arabic", hard.arabic("اعمل فلانشة") and not hard.arabic("make a flange"))
check("calls: two objects in a list", hard.n_calls('[{"tool":"a"},{"tool":"b"}]') == 2 and hard.n_calls('{"tool":"a"}') == 1)
check("calls: steps key counts", hard.n_calls('{"steps":[{"a":1},{"a":2},{"a":3}]}') == 3)

easy = row("task:copy", "copy it", '{"tool":"copy"}')
loft = row("task:loft", "loft A and B", '{"tool":"loft","with":"B"}')
ar = row("task:copy", "انسخها مرتين", '{"tool":"copy","repeat":2}')
multi = row("task:copy", "make a box then copy it", '[{"tool":"box"},{"tool":"copy"}]')
check("score: a failing kind beats an easy one", hard.score(loft, kf) > hard.score(easy, kf))
check("score: Arabic and multi-call raise it", hard.score(ar, kf) > hard.score(easy, kf) and hard.score(multi, kf) > hard.score(easy, kf))

pool = [row("task:copy", f"copy {i}", '{"tool":"copy"}') for i in range(50)] + [row("task:loft", f"loft {i}", '{"tool":"loft"}') for i in range(50)] \
     + [row("task:loft", "loft long", '{"x":"' + "y" * 900 + '"}')]
ntok = lambda t: len(t) // 4
p = hard.pick(pool, 20, kf, ntok, max_tok=120, cap=0.6)
check("pick: n rows", len(p) == 20)
check("pick: answers over max_tok are never picked", all(ntok(hard.answer(r)) <= 120 for r in p))
check("pick: per-kind cap keeps variety", sum(r["kind"] == "task:loft" for r in p) <= 12 and any(r["kind"] == "task:copy" for r in p))
check("pick: deterministic", [hard.user(r) for r in p] == [hard.user(r) for r in hard.pick(pool, 20, kf, ntok, max_tok=120, cap=0.6)])
check("pick: no duplicate prompts", len({hard.user(r) for r in p}) == len(p))
fixes = [row("fix:x", f"fix {i}", '{"tool":"fix"}') for i in range(40)]
pf = hard.pick(fixes + pool, 20, {"fix:x": 0.9, **kf}, ntok, max_tok=120, cap=1.0, prefix_cap={"fix": 0.5})
check("pick: prefix cap (fix <= 50 %)", sum(r["kind"].startswith("fix:") for r in pf) == 10 and len(pf) == 20)
check("row_id: stable sha256", hard.row_id("a", "b") == hard.row_id("a", "b") != hard.row_id("a", "c") and len(hard.row_id("a", "b")) == 64)
broad = [row("task", f"t {i}", '{"tool":"t"}') for i in range(40)] + [row("right", f"r {i}", '{"r":1}') for i in range(40)]
pb = hard.pick(fixes + broad, 20, {"fix:x": 0.9, "task": 0.1, "right": 0.05}, ntok, cap=0.15, prefix_cap={"fix": 0.6}, cap_broad=0.25)
check("pick: broad kinds take up to cap_broad (fills n)", len(pb) == 13 and sum(r["kind"] == "task" for r in pb) == 5)
st = hard.stats(p, ntok)
check("stats: counts and token percentiles", st["n"] == 20 and "p95_answer_tokens" in st and "by_kind" in st)

print(f"{ok}/{n}"); sys.exit(0 if ok == n else 1)

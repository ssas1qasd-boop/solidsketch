#!/usr/bin/env python3
"""Owner 2026-12-06 rule (1), review 2026-12-08 proposal 2: compare.py prints every stage on the held-out 150 AND on the
clean subset (held_out_clean, never in training) side by side. Run: python3 tools/train/tests/test_compare_clean.py"""
import io, json, os, sys, tempfile, contextlib
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, "..")
sys.path.insert(0, TR); sys.path.insert(0, os.path.join(TR, "evalsets"))
import compare
from frozen import held_out_clean, MANIFEST
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)

clean = held_out_clean(MANIFEST); cs = set(clean)
def rows(wrong):
    return [{"kind": "right", "got": "x" if i in wrong else f'{{"a":{i}}}', "want": f'{{"a":{i}}}'} for i in range(150)]
leaked = [i for i in range(150) if i not in cs]
wrong = set(leaked[:5]) | set(clean[:7])          # 5 leaked rows wrong (only the 150 sees them), 7 clean rows wrong
d = tempfile.mkdtemp(); p = os.path.join(d, "e.json")
res = {"exact": 150 - len(wrong), "n": 150, "by_kind": {"right": [150 - len(wrong), 150]}, "rows": rows(wrong)}
json.dump({"base": {"exact": 0, "n": 150, "by_kind": {}}, "trained": res}, open(p, "w"))
b = io.StringIO()
with contextlib.redirect_stdout(b): compare.main([p])
out = b.getvalue()
want = f"{len(clean) - 7}/{len(clean)}"
line = next((l for l in out.splitlines() if l.startswith("| clean")), "")
check("a clean row is printed", bool(line))
check("clean row counts only the clean turns (wrong leaked rows do not count)", want in line)
check("clean row names the size and 'never in training'", f"clean {len(clean)}" in line and "never in training" in line)
check("base without answer rows shows a dash, not a number", line.split("|")[2].strip() == "–")
check("factory 150 row still there and counts all 150", f"{150 - len(wrong)}/150" in out)
# a run with the wrong number of rows is refused for the clean row, not scored on a wrong order
json.dump({"base": res, "trained": dict(res, rows=rows(wrong)[:100])}, open(p, "w"))
b = io.StringIO()
with contextlib.redirect_stdout(b): compare.main([p])
line = next((l for l in b.getvalue().splitlines() if l.startswith("| clean")), "")
check("fewer than 150 rows -> clean cell says so", "not 150" in line)
print(f"{ok}/{n}"); sys.exit(0 if ok == n else 1)

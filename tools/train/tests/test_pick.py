"""Owner 2026-12-04: v2 version 5 trained 8 h and saw 1,816 of 19,764 examples (about 1.8 min a step on the T4); the next
run fits in about 6 h. train.py's pick() takes TRAIN_N training rows spread over every kind (each kind its share, at least
one row of each), and a checkpoint is saved every 25 steps. Run: python3 tools/train/tests/test_pick.py"""
import ast, collections, os, random

src = open(os.path.join(os.path.dirname(__file__), "..", "kernel", "train.py"), encoding="utf-8").read()
fns = [n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name == "pick"]
assert fns, "train.py needs pick(rows, n, rnd)"
g = {}; exec("import collections, random\n", g); exec(compile(ast.Module(fns, []), "train.py", "exec"), g)

rows = [{"kind": "fix:a"}] * 9000 + [{"kind": "fix:b"}] * 900 + [{"kind": "task"}] * 90 + [{"kind": "howto"}] * 3
got = g["pick"](rows, 1000, random.Random(1))
c = collections.Counter(r["kind"] for r in got)
assert len(got) == 1000, len(got)
assert c["howto"] >= 1 and c["task"] >= 9 and c["fix:b"] >= 85, c          # rare kinds kept
assert 880 <= c["fix:a"] <= 905, c                                         # the big kind its share
assert len(g["pick"](rows, 10 ** 6, random.Random(1))) == len(rows)        # n above the data: all of it
assert "SAVE_EVERY = 25" in src and 'os.environ.get("TIME_H", "6")' in src, "checkpoint every 25 steps, 6 h budget"
print("pick: 1/1")

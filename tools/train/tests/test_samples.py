"""tools/train/samples.py: the same held-out turn's base, trained and expected answers, one of each kind first."""
import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
import samples

rows = lambda tag: [{"kind": k, "want": w, "got": f"{tag}-{w}"} for k, w in [("fix:a", "1"), ("fix:b", "2"), ("task", "3"), ("right", "4")]]
s = samples.pick({"base": {"rows": rows("b")}, "trained": {"rows": rows("t")}}, 3)
assert [x["kind"] for x in s] == ["fix:a", "task", "right"], s
assert s[1] == {"kind": "task", "want": "3", "base": "b-3", "trained": "t-3"}, s[1]
print("samples: 1/1")

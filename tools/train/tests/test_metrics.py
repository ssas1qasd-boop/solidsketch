"""tools/train/metrics.py (owner 2026-12-04): besides exact match, per kind: valid line (parses), right tool, right
target/ids (every non-number value), numbers within 0.01. Run: python3 tools/train/tests/test_metrics.py"""
import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from metrics import check, table

BOLT = '{"name":"hex bolt","call":{"tool":"hexBolt","d":8,"pitch":1.25,"L":60,"x":0,"y":0,"z":0}}'
CUT = '{"tool":"combine","op":"subtract","target":"Box 1","with":"Cylinder 2"}'
HOW = '{"answer":"1. Tap Circle."}'

cases = [  # kind, got, want, (valid, tool, ids, nums, exact)
    ("right", BOLT, BOLT, (1, 1, 1, 1, 1)),
    ("right", BOLT.replace('"L":60', '"L":60.004'), BOLT, (1, 1, 1, 1, 0)),           # within 0.01
    ("right", BOLT.replace('"L":60', '"L":61'), BOLT, (1, 1, 1, 0, 0)),               # number off
    ("right", BOLT.replace("hex bolt", "bolt"), BOLT, (1, 1, 0, 1, 0)),               # wrong name
    ("right", BOLT.replace("hexBolt", "hexNut"), BOLT, (1, 0, 0, 1, 0)),               # wrong tool: ids not right either
    ("right", BOLT.replace(',"z":0', ''), BOLT, (1, 1, 1, 0, 0)),                     # a number missing
    ("fix", "```json\n" + BOLT + "\n```", BOLT, (0, 0, 0, 0, 0)),                     # fenced: not a valid line
    ("right", '{"tool":"hexBolt","d":8}', BOLT, (0, 0, 0, 0, 0)),                     # task shape for a map line
    ("task", CUT, CUT, (1, 1, 1, 1, 1)),
    ("task", CUT.replace("Cylinder 2", "Cylinder 3"), CUT, (1, 1, 0, 1, 0)),          # wrong body
    ("task", CUT.replace("subtract", "union"), CUT, (1, 1, 0, 1, 0)),
    ("task", "not json", CUT, (0, 0, 0, 0, 0)),
    ("task", '{"tool":"createBox","w":1,"d":2,"h":true}', '{"tool":"createBox","w":1,"d":2,"h":1}', (1, 1, 0, 0, 0)),  # bool is no number
    ("howto", HOW, HOW, (1, None, None, None, 1)),
    ("howto", '{"answer":"Tap Line."}', HOW, (1, None, None, None, 0)),
    ("howto", "Tap Circle.", HOW, (0, None, None, None, 0)),
]
for kind, got, want, exp in cases:
    r = check(kind, got, want)
    assert (r["valid"], r["tool"], r["ids"], r["nums"], r["exact"]) == exp, (kind, got, r, exp)

t = table([{"kind": k, "got": g, "want": w} for k, g, w, _ in cases])
assert t["right"] == {"n": 7, "valid": 6, "tool": 5, "ids": 4, "nums": 4, "exact": 1}, t["right"]
assert t["howto"]["tool"] is None and t["howto"]["valid"] == 2, t["howto"]
print(f"metrics: {len(cases)}/{len(cases)}")

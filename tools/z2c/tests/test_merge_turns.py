import json, os, sys, tempfile
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from merge_turns import merge

def w(p, s): os.makedirs(os.path.dirname(p), exist_ok=True); open(p, "w").write(s)

def run(shard_turns, shard_sys):
    d = tempfile.mkdtemp(); out = os.path.join(d, "out")
    w(os.path.join(out, "turns.jsonl"), '{"sample":"f/1","kind":"right"}\n')
    w(os.path.join(out, "systems.json"), json.dumps({"a": "SYS A"}))
    w(os.path.join(d, "s0", "turns.jsonl"), shard_turns); w(os.path.join(d, "s0", "systems.json"), json.dumps(shard_sys))
    return out, merge(out, [os.path.join(d, "s0"), os.path.join(d, "missing")])

out, (a, s) = run('{"sample":"z2c/ab","kind":"right"}\n{"sample":"z2c/cd","kind":"fix"}', {"a": "SYS A", "b": "SYS B"})
assert (a, s) == (2, 1), (a, s)
assert len(open(os.path.join(out, "turns.jsonl")).read().splitlines()) == 3
assert json.load(open(os.path.join(out, "systems.json"))) == {"a": "SYS A", "b": "SYS B"}
for bad in [('{"sample":"z2c/x"}\n', {"a": "OTHER"}), ('{"sample":"z2c-exam/x"}\n', {})]:
    try: run(*bad); raise AssertionError("not refused: %r" % (bad,))
    except SystemExit as e: assert "PROBLEM" in str(e)
print("merge_turns: 4/4 OK")

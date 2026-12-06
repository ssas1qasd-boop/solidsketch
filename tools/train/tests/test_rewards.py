"""Stage 3 (GRPO) rewards: the stage 1 chat report's mistakes must score below the right answer, and the right answer 3.0.
Run: python3 tools/train/tests/test_rewards.py"""
import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "grpo"))
from rewards import total, r_format, r_refs, r_match

P = "Drawing F-BOLT_NUT-201 ...\nParts: T1 hex bolt [BT1]; T2 hex nut [N1]"
GOLD = '{"name":"tap","call":{"tool":"subtractKeep","target":"N1","with":"BT1"}}'
ok = 0; n = 0
def check(name, cond):
    global ok, n; n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)

check("right answer = 3.0", abs(total(P, GOLD, GOLD) - 3.0) < 1e-9)
check("conversational completion is read", abs(total(P, [{"role": "assistant", "content": GOLD}], GOLD) - 3.0) < 1e-9)
rev = '{"name":"tap","call":{"tool":"subtractKeep","target":"BT1","with":"N1"}}'
check("subtractKeep reversed scores below", total(P, rev, GOLD) < 2.6)
world = '{"name":"tap","call":{"tool":"subtractKeep","target":"world","with":"BT1"}}'
check("target world loses the refs points", r_refs([P], [world])[0] < 0.5 and total(P, world, GOLD) < total(P, rev, GOLD) + 0.5)
check("target == with gets no refs points", r_refs([P], ['{"name":"t","call":{"tool":"subtractKeep","target":"N1","with":"N1"}}'])[0] == 0)
check("fenced JSON = format error", r_format([P], ["```json\n" + GOLD + "\n```"])[0] == 0 and total(P, "```json\n" + GOLD + "\n```", GOLD) == 0)
check("two objects = format error", r_format([P], [GOLD + "\n" + GOLD])[0] == 0)
hole = '{"name":"hole","call":{"tool":"hole","body":"PL1","d":6,"axis":"z","x":0,"y":-5,"z":0,"depth":0,"cbore":0,"cdepth":0}}'
dup = hole.replace('"y":-5', '"y":5')
check("the repeated hole (y=5 again) scores below the y=-5 one", r_match([P], [dup], gold=[hole])[0] < 2.0)
check("a nearly right number gets partial credit", 0 < r_match([P], [dup], gold=[hole])[0] < 1.5)
check("map_done when a line is due scores low", total(P, '{"map_done":true}', GOLD) < 1.1)
check("map_done when map_done is right = 3.0", abs(total(P, '{"map_done":true}', '{"map_done":true}') - 3.0) < 1e-9)
check("no Parts line: a create call keeps refs points", r_refs(["Drawing only"], ['{"name":"p","call":{"tool":"createBox","w":1,"d":1,"h":1}}'])[0] == 0.5)
# review 2026-12-06: no sure score for an empty object / empty answer
for empty in ("{}", "", "   ", "[]", "null"):
    check(f"empty answer {empty!r} = 0", total(P, empty, GOLD) == 0 and r_format([P], [empty], gold=[GOLD])[0] == 0)
check("{} under a map_done gold = 0", total(P, "{}", '{"map_done":true}') == 0)
check("no refs when the gold names parts = 0 refs", r_refs([P], ['{"name":"tap","call":{"tool":"subtractKeep"}}'], gold=[GOLD])[0] == 0)
check("wrong top-level keys lose half the format", r_format([P], ['{"x":1}'], gold=[GOLD])[0] == 0.25)
check("a group of garbage + {} gives {} no edge", total(P, "{}", GOLD) <= total(P, "not json", GOLD))
print(f"rewards: {ok}/{n}"); sys.exit(0 if ok == n else 1)

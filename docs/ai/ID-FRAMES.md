# Fixed ids and frames in the map (owner 2026-12-04)

Applies to every drawing request (AiMap), the tools' check messages, resume (plan.json) and the training data.

## 1. Ids
- **Tasks:** `T1`, `T1.1`, `T1.2`, ... (a dot = a sub-task of that task). Each task says what it acts on and what must be
  done first: `"on":"P1"`, `"after":"T3"`.
- **Parts and features:** a short type prefix + number, unique in the map:
  `J` journal, `P` pin, `W` web, `S` shaft/step, `D` disc, `HB` hub, `PL` plate, `BL` block, `BU` bushing, `F` flange,
  `H` hole, `HC` hole circle, `B` bore, `CB` counterbore, `K` keyway, `C` chamfer, `TH` thread, `BT` bolt, `N` nut,
  `G` group (a frame with sub-parts, e.g. a crank throw: `G1`). Any other part: `X1`, `X2`, ...
- Each part id is linked to the **body name in the app** (`"body":"Cylinder 3"`, filled in when it is built) and to the
  drawing's **parts-list row or balloon number** (`"row":1`, 0 when none).
- **Gemma never writes an id** (plan item 8): the code gives the task id (next top task, or the group's next sub-task when
  the frame is `"in"` a group) and the part id by type (from the first type word of the name: "bore and counterbore" → B,
  "throw 1" group → G; a join/cut is U; nothing fits → X). The reply names them ("Added T2 H1 (hole) on PL1") and every
  map turn ends with `Parts: T1 PL1 plate; T2 H1 hole on PL1`, so Gemma only picks a target, parent or `after` from it.
- Tools take ids, never "the box", "last" or the newest body: `{"tool":"hole","body":"P1",...}`. The code turns the id
  into the body name.

## 2. Frames
Every id has a frame: `"frame":{"in":"<parent id or empty = world>","at":[x,y,z],"axis":[ax,ay,az],"deg":a}`:
origin `at` in the parent's frame, then a turn of `deg` about `axis` (through that origin). The call's numbers are
**local** (in the id's own frame). The code composes parent frames into world positions; Gemma never adds or turns
numbers.
- A part split into sub-parts gives each child's frame relative to its parent, not the part origin.
- **Repeated groups:** one task list + a list of frames:
  `{"name":"throw 2","frame":{"in":"","at":[140,0,0],"axis":[1,0,0],"deg":180},"repeat":"G1"}` copies group G1 and
  its sub-tasks; the copied parts get the next free ids of their type (W1, W2 → W3, W4).
- Moving a parent frame moves all its children (the code applies the change to every built body below it).

## 3. Map line (one per answer)
```
{"name":"web 1","on":"","after":"T2","row":0,
 "frame":{"in":"G1","at":[0,0,-11.5],"axis":[0,0,1],"deg":0},
 "call":{"tool":"createBlock","x0":-13,"x1":39.5,"y0":-13,"y1":13,"z0":0,"z1":7}}
```
The code answers "Added T2.1 W1 (web 1)" (G1 is task T2). A group task has no call: `{"name":"throw 1",...,"frame":{...}}`.

## 4. Checks (in the id's own frame)
`W1 x0 map -13, yours -12`; `P2 deg map 180, drawing 90`; `"on":"P9" is not a part of this map`; `after T7 is not done`.

## Task map of this work
| Task | What | Check |
|---|---|---|
| F1 ✓ | This design + task map | doc |
| F2 ✓ | AiFrame: compose frames, world point/vector, matrix for SsMove.transform, inverse | unit tests (turns, nesting, 180°) |
| F3 ✓ | Map line parser/validator: ids unique, type prefix, parent/on/after exist, row on the parts list, local numbers on the drawing | AiMapTest |
| F4 ✓ | Run: ids → body names, build local then place by the world frame; features (hole...) with local points → world; check messages per id | AiMapTest with the host lib |
| F5 ✓ | Repeat groups (copy sub-tasks, next free ids) and moving a parent frame | AiMapTest |
| F6 ✓ | Planner prompt + grammar + recipes/skills: ids and frames | AiSkillsTest, AiRecipeChoiceTest |
| F7 ✓ | plan.json + resume with ids and body links | AiMapTest resume |
| F8 | Training data: factory maps with ids and frames (calls.jsonl → map.jsonl) | factory REPORT |
| F9 | Loop with real Gemma on development samples, then the spot chat | SPOT-CHECK.md |

Status 2026-12-04: F1–F5 and F7 done (AiFrame, AiMap, internal Place call in both hosts; AiFrameTest 3, AiMapTest 11, whole
unit suite green). Limits: hole/holeCircle/keyway frames must keep the tool's axis on x, y or z (a tilted drill is refused
with the reason). Next: F6 (recipes/skills with ids and frames), F8 (factory maps), F9 (loop with real Gemma).

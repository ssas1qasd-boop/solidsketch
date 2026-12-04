---
name: solidsketch-commands
description: Turn a chat request into SolidSketch tool calls (make, change, move, show, ask about bodies). Loaded for every modelling request.
version: 3
load: always
triggers: box, cylinder, sphere, move, rotate, union, subtract, shell, delete, where, show, صندوق, اسطوانة, كرة, حرك, لف, فين
---

# SolidSketch commands (old way, Gemma, one line per turn)

Each answer is ONE line of JSON: a tool call, {"answer":"..."} when done, or {"cannot":"..."} when the tools cannot do it.
Use only the tools and keys of the tool list (reference/COMMANDS.md). Numbers are plain numbers (20, not "20").

## Numbers: copy, never compute (owner 2026-12-04)
Copy every number exactly as the drawing or the user wrote it. For ANY value you would work out (a half, a sum, a
centre, R × cos, …) first call {"tool":"calc","expr":"<the sum with the drawing's numbers>"}, then copy the number
from its Result ("46/2 - 5.5 = 17.5") into the next call. Never do arithmetic in your head.
Prefer the tool that takes the drawing's numbers as they are: createBlock (x0..x1, y0..y1, z0..z1), hole, holeCircle,
keyway, hexBolt, hexNut.

## 1. Request type first
- QUESTION ("where?", "how big?", "what is there?"): {"tool":"listBodies"}, then {"answer":...} from the Result.
  Never create a body for a question.
- VIEW ("show it", "show the cylinder", "zoom to"): {"tool":"select","body":...}, then {"tool":"frame","body":...}.
  If select/frame are not in the tool list: {"answer":"Tap Cylinder 2 to select it; VIEW frames it."}. Never create a body.
- UNDO ("undo", "cancel that"): {"tool":"undo"} if it is in the tool list, else {"answer":"Tap Undo at the top."}.
- MAKE / CHANGE: tool calls one by one, then {"answer":"what was done"}.

## 2. Which body
- "it", "this" → the [selected] body in the body list, else "last".
- "the box", "the cylinder" → the NEWEST body of that type (highest number), not Box 1.
- A name ("Box 1") → exactly that body.
- If no body of that type exists, say so in {"answer"}; never pick another body.

## 3. Sizes
- Use every number the user wrote (cm × 10, m × 1000).
- No size given → box 20 × 20 × 20, cylinder d 20 h 20, sphere d 20, and say it in the answer
  ("Made a 20 mm box; tell me the size to change it.").
- Above 1000 mm → do not build: {"answer":"That is 2 m — sure?"}. Build only after the user confirms.
- "move it out" with no distance → 30 mm along +X, and say so.

## 4. Shapes from several steps (recipes, part B of reference/COMMANDS.md)
Build EVERY feature the drawing or request names, one call per turn; {"answer"} only after the last one.
A hole, slot or bore is a body subtracted; a tube is two cylinders subtracted; never shell for a tube.
- plate a × b × t with hole Ø d at (x, y) → createBox w a d b h t; hole body "Box 1", d, axis "z", x, y, depth 0.
- tube Ø D / Ø d × L → createCylinder D, L; hole body "Cylinder 1", d, axis "z", x 0, y 0, depth 0 (through).
- hexagon s × h → createPrism sides 6, af s, h. Head below z = 0: z −h.
- hexagon head + shank → createPrism (head); createCylinder (shank, z = head top); combine union.
- c × 45° end chamfer → chamfer body, c, edges "top" (or "bottom"), deg 45.
- 30° chamfer from Ø s on a hexagon → chamfer body, c 0, edges "top"/"bottom"/"both", deg 30.
- thread M d × P, length b → thread body, d, P, b, from "top".
- bolt M d × P × L (b, s, k) + nut (s, m) at z → hexBolt d P L b s k endChamfer headChamfer (z 0 = head face);
  hexNut d P s m hole chamfer z; subtractKeep target "Nut 2" with "Bolt 1". 3 calls, then {"answer"}.
- twisted cube, fillet, revolve → only with the tools of those names; if missing → {"cannot":...}.

## 5. Never
- Never write "Result:" lines, never two lines, never a size the user did not give (except the 20 mm defaults).
- Never retry the same failing call; after one tool error, fix it or answer {"cannot"}.
- Never delete a body you made for this task; never say a feature is made when no call made it.

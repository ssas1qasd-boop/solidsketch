---
name: solidsketch-commands
description: Turn a chat request into SolidSketch tool calls (make, change, move, show, ask about bodies). Loaded for every modelling request.
version: 1
load: always
triggers: box, cylinder, sphere, move, rotate, union, subtract, shell, delete, where, show, صندوق, اسطوانة, كرة, حرك, لف, فين
---

# SolidSketch commands (old way, Gemma, one line per turn)

Each answer is ONE line of JSON: a tool call, {"answer":"..."} when done, or {"cannot":"..."} when the tools cannot do it.
Use only the tools and keys of the tool list (reference/COMMANDS.md). Numbers are plain numbers (20, not "20").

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
- plate with a hole → createBox, createCylinder (same height, at the hole centre), combine subtract.
- tube / washer → createCylinder (outer), createCylinder (inner, 2 longer, z −1), combine subtract.
- hollow box → createBox, shell.
- twisted cube, thread, hexagon, chamfer, fillet, revolve → only with the tools of those names; if missing → {"cannot":...}
  naming the missing tool and the manual way.

## 5. Never
- Never write "Result:" lines, never two lines, never a size the user did not give (except the 20 mm defaults).
- Never retry the same failing call; after one tool error, fix it or answer {"cannot"}.

# The command dictionary (old way, branch `ai-agents`)

Owner 2026-12-03, point 10. One dictionary, in one Kotlin table (`app/src/debug/java/com/solidsketchapp/app/ai/AiCommands.kt`,
`AiCommands.TABLE`), used in three layers. `AiCommandsTest` checks every entry in all three, and that every entry is in this file.

1. **In the prompt** (`AiCommands.promptBlock()`, added to the agent's system prompt): the requests below with their exact
   tool call, two Arabic ones, and a question -> `{"tool":"listBodies"}` -> `{"answer":...}`, so Gemma learns the one format.
2. **Enforced** (`AiCommands.REGEX`): constrained decoding. Each agent turn is sent with LiteRT-LM's
   `ResponseFormat(REGEX, AiCommands.REGEX)`, so the model can write only ONE line that is one of the dictionary's tool calls
   (keys in the order below, numbers only, a body name of letters, digits and spaces), `{"answer":"..."}` or
   `{"cannot":"..."}`. No "Result: ..." lines, no second line, no unknown tool or key. If the engine refuses the grammar,
   the turn is sent again without it and the chat's model line says "grammar off" (only the phone can show which).
   The planner's session is not constrained (its answer is the plan JSON).
3. **In the app, without the model** (`AiCommands.parse`): a message made only of commands like these runs directly
   (fast and exact). Several commands separated by `;`, `؛`, a new line, `then`, `ثم`, `بعدين` or `وبعدين` run in order, as one
   undo step. If any part is not a command, the whole message goes to the model. A command with a wrong or missing value is
   answered with the reason (the model is not asked). The chat says which path was used: "Direct command (no model)" or
   "→ the model (not a dictionary command)".

## The entries

| English | Arabic | Tool call |
| --- | --- | --- |
| `box w 20 d 60 h 100` | `صندوق عرض 20 عمق 60 ارتفاع 100` | `{"tool":"createBox","w":20,"d":60,"h":100}` |
| `box w 20 d 60 h 100 at x 70 y -30 z 0` | `صندوق عرض ٢٠ عمق ٦٠ ارتفاع ١٠٠ عند x 70 y -30 z 0` | `{"tool":"createBox","w":20,"d":60,"h":100,"x":70,"y":-30,"z":0}` |
| `box 40 x 30 x 10` | `مكعب 40 x 30 x 10` | `{"tool":"createBox","w":40,"d":30,"h":10}` |
| `cylinder d 50 h 40 at x -100 y 0 z 40` | `اسطوانة قطر 50 ارتفاع 40 عند x -100 y 0 z 40` | `{"tool":"createCylinder","d":50,"h":40,"x":-100,"y":0,"z":40}` |
| `cylinder radius 10 h 30` | `اسطوانة نصف قطر 10 ارتفاع 30` | `{"tool":"createCylinder","d":20,"h":30}` |
| `sphere d 30 at x 0 y 0 z 50` | `كرة قطر 30 عند x 0 y 0 z 50` | `{"tool":"createSphere","d":30,"x":0,"y":0,"z":50}` |
| `move Box 1 by x 10 z 5` | `حرك Box 1 بمقدار x 10 z 5` | `{"tool":"move","body":"Box 1","dx":10,"dy":0,"dz":5}` |
| `rotate Box 2 about y by 90` | `لف Box 2 حول y بزاوية 90` | `{"tool":"rotate","body":"Box 2","axis":"y","deg":90}` |
| `rotate last about z by -45` | `لف الأخير حول z بزاوية -45` | `{"tool":"rotate","body":"last","axis":"z","deg":-45}` |
| `union Box 1 with Cylinder 2` | `ادمج Box 1 مع Cylinder 2` | `{"tool":"combine","op":"union","target":"Box 1","with":"Cylinder 2"}` |
| `subtract Cylinder 2 from Box 1` | `اطرح Cylinder 2 من Box 1` | `{"tool":"combine","op":"subtract","target":"Box 1","with":"Cylinder 2"}` |
| `intersect Box 1 with Sphere 3` | `تقاطع Box 1 مع Sphere 3` | `{"tool":"combine","op":"intersect","target":"Box 1","with":"Sphere 3"}` |
| `shell Box 1 t 3` | `فرغ Box 1 سمك 3` | `{"tool":"shell","body":"Box 1","t":3}` |
| `delete Sphere 3` | `امسح Sphere 3` | `{"tool":"delete","body":"Sphere 3"}` |
| `where is Box 1?` | `فين Box 1؟` | `{"tool":"listBodies"}` |
| `list bodies` | `اعرض الأجسام` | `{"tool":"listBodies"}` |
| `createPrism sides 6 af 19 h 8 z -8` | `منشور sides 6 af 19 h 8 z -8` | `{"tool":"createPrism","sides":6,"af":19,"h":8,"x":0,"y":0,"z":-8}` |
| `chamfer Cylinder 2 c 1.5 edges top` | `شطف Cylinder 2 c 1.5 edges top` | `{"tool":"chamfer","body":"Cylinder 2","c":1.5,"edges":"top","deg":45}` |
| `thread Cylinder 2 d 12 pitch 1.75 length 60 from top` | `سن Cylinder 2 d 12 pitch 1.75 length 60 from top` | `{"tool":"thread","body":"Cylinder 2","d":12,"pitch":1.75,"length":60,"from":"top","hand":"r"}` |
| `subtractKeep Prism 3 with Bolt 1` | `subtractKeep Prism 3 with Bolt 1` | `{"tool":"subtractKeep","target":"Prism 3","with":"Bolt 1"}` |
| `hexBolt d 12 pitch 1.75 L 80 b 60 s 19 k 8 endChamfer 1.5 headChamfer 30` | `مسمار hexBolt d 12 pitch 1.75 L 80 b 60 s 19 k 8 endChamfer 1.5 headChamfer 30` | `{"tool":"hexBolt","d":12,"pitch":1.75,"L":80,"b":60,"s":19,"k":8,"endChamfer":1.5,"headChamfer":30,"x":0,"y":0,"z":0}` |
| `hexNut d 12 pitch 1.75 s 19 m 7 hole 10.1 chamfer 30 z 40` | `صامولة hexNut d 12 pitch 1.75 s 19 m 7 hole 10.1 chamfer 30 z 40` | `{"tool":"hexNut","d":12,"pitch":1.75,"s":19,"m":7,"hole":10.1,"chamfer":30,"x":0,"y":0,"z":40}` |
| `union all` | `ادمج الكل` | one `combine` union per body: the first visible body with each of the others, in order |

## What the parser understands
- Composite tools (SKILLS-LOOP): `createPrism`, `chamfer`, `thread`, `subtractKeep`, `hexBolt`, `hexNut` (or منشور, شطف, سن, مسمار, صامولة) followed by key value pairs in any order; a body name runs up to the next key.

- Shapes: `box` / `cube` / `صندوق` / `مكعب`: `w` (`width`, `عرض`), `d` (`depth`, `عمق`), `h` (`height`, `ارتفاع`), or `box 40 x 30 x 10`.
  `cylinder` / `اسطوانة`: `d` (`dia`, `diameter`, `قطر`) or `radius` (`نصف قطر`), `h`. `sphere` / `كرة`: `d` or `radius`.
- Position: `at x .. y .. z ..` (any of them, the others 0) or `at (x, y, z)`; `عند` = `at`. A box or cylinder stands on
  its base centre, a sphere on its centre (as for the model).
- `move <body> by x .. y .. z ..` (`up ..`, `down ..`); `حرك` / `انقل`, `بمقدار`.
- `rotate <body> about x|y|z by <deg>`; `لف` / `دور`, `حول`, `بزاوية`.
- `union <a> with <b>`, `intersect <a> with <b>`, `subtract <b> from <a>`, `union all`; `ادمج`, `تقاطع`, `اطرح .. من ..`, `مع`, `الكل`.
- `shell <body> t <mm>` (`فرغ`, `سمك`); `delete <body>` (`امسح`, `احذف`).
- Questions: `where ...`, `list bodies`, `what is there`, `فين ...`, `اعرض الأجسام` -> `listBodies`, and the chat shows the list.
- A body is `last` (`الأخير`) or a kind and a number as the editor names it (`Box 1`, `Cylinder 2`).
- Digits may be Arabic (`٠`-`٩`). Words like `a`, `the`, `new`, `make`, `mm`, `اعمل`, `ارسم` are skipped.

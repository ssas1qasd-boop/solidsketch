---
name: recipe-crank-shaft
description: Recipe for a one-throw crank-like shaft (journals, webs as blocks, pin) (AI plan Phase 1 factory family "crank_shaft").
version: 3
load: match
triggers: crank shaft, crank pin, journals, webs, throw
exclude: CS-4L60, crankshaft
---

# Recipe: crank-like shaft, one throw
Copy each line below as your answer for that turn, with the numbers of THIS drawing in place of <...> (compute the
sums yourself; plain numbers). One line per turn, in this order. FIRST = the exact name the first Result gave
(for example "Cylinder 1" or "Box 44"); never invent a name.
Make one part, then join it at once (create, union, create, union ...). Never a sphere, never move.
1. {"tool":"createCylinder","d":<journal Ø>,"h":<journal length>,"x":0,"y":0,"z":0}
2. {"tool":"createBox","w":<web X size>,"d":<web Y size>,"h":<web Z size>,"x":<(x from + x to) / 2>,"y":0,"z":<first web z>}
3. {"tool":"combine","op":"union","target":"FIRST","with":"<that box>"}
4. {"tool":"createCylinder","d":<pin Ø>,"h":<pin length>,"x":<throw>,"y":0,"z":<pin z from>}
5. {"tool":"combine","op":"union","target":"FIRST","with":"<that cylinder>"}
6. {"tool":"createBox", same sizes as step 2, "z":<second web z>}
7. {"tool":"combine","op":"union","target":"FIRST","with":"<that box>"}
8. {"tool":"createCylinder","d":<journal Ø>,"h":<journal length>,"x":0,"y":0,"z":<second journal z from>}
9. {"tool":"combine","op":"union","target":"FIRST","with":"<that cylinder>"}
10. {"answer":"..."} right after step 9: two webs, one pin, two journals, nothing more. One body.
Example: journals Ø32 × 15 (z 0, z 71), webs 82 × 40 × 16 from x -20 to 62 (x 21) at z 15 and 55, pin Ø24 × 24 at x 46, z 31 →
{"tool":"createCylinder","d":32,"h":15,"x":0,"y":0,"z":0}
{"tool":"createBox","w":82,"d":40,"h":16,"x":21,"y":0,"z":15}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Box 2"}

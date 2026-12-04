---
name: recipe-crank-shaft
description: Recipe for a one-throw crank-like shaft (journals, webs as blocks, pin) (AI plan Phase 1 factory family "crank_shaft").
version: 4
load: match
triggers: crank shaft, crank pin, journals, webs, throw
exclude: CS-4L60, crankshaft
---

# Recipe: crank-like shaft, one throw
One line per turn, in this order; put THIS drawing's numbers in place of <...>. FIRST = the exact name the first
Result gave (for example "Box 1"); never invent a name.
Five parts, each joined right after it is made. Copy the drawing's "z = .. to .." and "x = .. to ..". Webs Y size Wy:
y0 = -Wy/2, y1 = Wy/2. Never a sphere, never move.
1. {"tool":"createCylinder","d":<journal Ø>,"h":<journal length>,"x":0,"y":0,"z":0}
2. {"tool":"createBlock","x0":<web x from>,"x1":<web x to>,"y0":<-Wy/2>,"y1":<Wy/2>,"z0":<first web z>,"z1":<first web z + web Z size>}
3. {"tool":"combine","op":"union","target":"FIRST","with":"<that block>"}
4. {"tool":"createCylinder","d":<pin Ø>,"h":<pin length>,"x":<throw>,"y":0,"z":<pin z from>}
5. {"tool":"combine","op":"union","target":"FIRST","with":"<that cylinder>"}
6. {"tool":"createBlock", same x and y as step 2, "z0":<second web z>,"z1":<second web z + web Z size>}
7. {"tool":"combine","op":"union","target":"FIRST","with":"<that block>"}
8. {"tool":"createCylinder","d":<journal Ø>,"h":<journal length>,"x":0,"y":0,"z":<second journal z from>}
9. {"tool":"combine","op":"union","target":"FIRST","with":"<that cylinder>"}
10. {"answer":"..."} right after step 9.
Example: journals Ø18 × 15 at z = 0 to 15 and 57 to 72; webs 52.5 × 26 × 14, x = -13 to 39.5, at z = 15 and 43;
pin Ø12 × 14 at x 29.5, z = 29 to 43 →
{"tool":"createCylinder","d":18,"h":15,"x":0,"y":0,"z":0}
{"tool":"createBlock","x0":-13,"x1":39.5,"y0":-13,"y1":13,"z0":15,"z1":29}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Box 2"}
{"tool":"createCylinder","d":12,"h":14,"x":29.5,"y":0,"z":29}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Cylinder 3"}
{"tool":"createBlock","x0":-13,"x1":39.5,"y0":-13,"y1":13,"z0":43,"z1":57}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Box 4"}
{"tool":"createCylinder","d":18,"h":15,"x":0,"y":0,"z":57}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Cylinder 5"}

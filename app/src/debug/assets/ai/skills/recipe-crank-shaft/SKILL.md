---
name: recipe-crank-shaft
description: Recipe for a one-throw crank-like shaft (journals, webs as blocks, pin) (AI plan Phase 1 factory family "crank_shaft").
version: 8
load: match
triggers: crank shaft, crank pin, journals, webs, throw
exclude: CS-4L60, crankshaft
---

# Recipe: crank-like shaft, one throw
One line per turn, in this order; put THIS drawing's numbers in place of <...>. FIRST = in the task map, the first part's id from the app's Parts list (e.g. D1, PL1, BU1; never a task id like T1);
in a task conversation, the body name that task gives. Never invent a name.
Five parts, each joined right after it is made. Copy the drawing's "z = .. to .." and "x = .. to ..". Never a sphere,
never move. Never compute in your head: any sum goes to {"tool":"calc","expr":"..."} first; copy its Result number.
0. {"tool":"calc","expr":"<web Y size>/2"} → h (y0 = -h, y1 = h); {"tool":"calc","expr":"<first web z> + <web Z size>"} → top1;
   {"tool":"calc","expr":"<second web z> + <web Z size>"} → top2.
1. {"tool":"createCylinder","d":<journal Ø>,"h":<journal length>,"x":0,"y":0,"z":0}
2. {"tool":"createBlock","x0":<web x from>,"x1":<web x to>,"y0":<-h>,"y1":<h>,"z0":<first web z>,"z1":<top1>}
3. {"tool":"combine","op":"union","target":"FIRST","with":"<that block>"}
4. {"tool":"createCylinder","d":<pin Ø>,"h":<pin length>,"x":<throw>,"y":0,"z":<pin z from>}
5. {"tool":"combine","op":"union","target":"FIRST","with":"<that cylinder>"}
6. {"tool":"createBlock", same x and y as step 2, "z0":<second web z>,"z1":<top2>}
7. {"tool":"combine","op":"union","target":"FIRST","with":"<that block>"}
8. {"tool":"createCylinder","d":<journal Ø>,"h":<journal length>,"x":0,"y":0,"z":<second journal z from>}
9. {"tool":"combine","op":"union","target":"FIRST","with":"<that cylinder>"}
10. {"answer":"..."} right after step 9.
Example: journals Ø18 × 15 at z = 0 to 15 and 57 to 72; webs 52.5 × 26 × 14, x = -13 to 39.5, at z = 15 and 43;
pin Ø12 × 14 at x 29.5, z = 29 to 43 →
{"tool":"calc","expr":"26/2"}   (13)   {"tool":"calc","expr":"15 + 14"}   (29)   {"tool":"calc","expr":"43 + 14"}   (57)
{"tool":"createCylinder","d":18,"h":15,"x":0,"y":0,"z":0}
{"tool":"createBlock","x0":-13,"x1":39.5,"y0":-13,"y1":13,"z0":15,"z1":29}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Box 2"}
{"tool":"createCylinder","d":12,"h":14,"x":29.5,"y":0,"z":29}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Cylinder 3"}
{"tool":"createBlock","x0":-13,"x1":39.5,"y0":-13,"y1":13,"z0":43,"z1":57}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Box 4"}
{"tool":"createCylinder","d":18,"h":15,"x":0,"y":0,"z":57}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Cylinder 5"}

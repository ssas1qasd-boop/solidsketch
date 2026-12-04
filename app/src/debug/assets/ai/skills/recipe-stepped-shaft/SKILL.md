---
name: recipe-stepped-shaft
description: Recipe for a stepped shaft with a keyway (AI plan Phase 1 factory family "stepped_shaft").
version: 7
load: match
triggers: stepped shaft, keyway, step 1, din 6885
---

# Recipe: stepped shaft with keyway
One line per turn, in this order; put THIS drawing's numbers in place of <...>. FIRST = in the task map, the first part's id from the app's Parts list (e.g. D1, PL1, BU1; never a task id like T1);
in a task conversation, the body name that task gives. Never invent a name.
Never compute in your head: any sum goes to {"tool":"calc","expr":"..."} first; copy its Result number.
1. {"tool":"createCylinder","d":<step 1 Ø>,"h":<step 1 length>,"x":0,"y":0,"z":0}
2. For each next step: {"tool":"createCylinder","d":<its Ø>,"h":<its length>,"x":0,"y":0,"z":<its z from>}
   then {"tool":"combine","op":"union","target":"FIRST","with":"<that cylinder>"}
3. {"tool":"keyway","body":"FIRST","b":<keyway width b>,"t1":<keyway depth t1>,"length":<keyway length>,"z":<keyway z from>}
4. {"answer":"..."}
Example: steps Ø34 × 30 (z 0), Ø22 × 15 (z 30), Ø12 × 55 (z 45); keyway b 4, t1 2.5, length 49, from z 48 →
{"tool":"createCylinder","d":34,"h":30,"x":0,"y":0,"z":0}
{"tool":"createCylinder","d":22,"h":15,"x":0,"y":0,"z":30}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Cylinder 2"}
{"tool":"createCylinder","d":12,"h":55,"x":0,"y":0,"z":45}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Cylinder 3"}
{"tool":"keyway","body":"Cylinder 1","b":4,"t1":2.5,"length":49,"z":48}

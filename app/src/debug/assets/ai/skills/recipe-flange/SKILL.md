---
name: recipe-flange
description: Recipe for a flange (disc + hub + bore + holes on a PCD) (AI plan Phase 1 factory family "flange").
version: 7
load: match
triggers: flange, hub, pcd, bore
exclude: bushing
---

# Recipe: flange
One line per turn, in this order; put THIS drawing's numbers in place of <...>. FIRST = in the task map, the first part's id from the app's Parts list (e.g. D1, PL1, BU1; never a task id like T1);
in a task conversation, the body name that task gives. Never invent a name.
Never compute in your head: any sum goes to {"tool":"calc","expr":"..."} first; copy its Result number.
1. {"tool":"createCylinder","d":<disc Ø>,"h":<disc thickness>,"x":0,"y":0,"z":0}
2. {"tool":"createCylinder","d":<hub Ø>,"h":<hub height>,"x":0,"y":0,"z":<disc thickness>}
3. {"tool":"combine","op":"union","target":"FIRST","with":"<the hub cylinder>"}
4. {"tool":"hole","body":"FIRST","d":<bore Ø>,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}
5. {"tool":"holeCircle","body":"FIRST","n":<number of holes>,"d":<hole Ø>,"pcd":<PCD>,"x":0,"y":0,"angle":0,"depth":0}
6. {"answer":"..."}
Example: disc Ø120 × 16, hub Ø56 × 38, bore Ø32, 4 holes Ø11 on PCD 88 →
{"tool":"createCylinder","d":120,"h":16,"x":0,"y":0,"z":0}
{"tool":"createCylinder","d":56,"h":38,"x":0,"y":0,"z":16}
{"tool":"combine","op":"union","target":"Cylinder 1","with":"Cylinder 2"}
{"tool":"hole","body":"Cylinder 1","d":32,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}
{"tool":"holeCircle","body":"Cylinder 1","n":4,"d":11,"pcd":88,"x":0,"y":0,"angle":0,"depth":0}

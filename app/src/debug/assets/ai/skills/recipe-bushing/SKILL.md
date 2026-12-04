---
name: recipe-bushing
description: Recipe for a bushing with bore and counterbore (AI plan Phase 1 factory family "bushing").
version: 7
load: match
triggers: bushing, counterbore, bore
exclude: flange
---

# Recipe: bushing with counterbore
One line per turn, in this order; put THIS drawing's numbers in place of <...>. FIRST = in the task map, the first part's id from the app's Parts list (e.g. D1, PL1, BU1; never a task id like T1);
in a task conversation, the body name that task gives. Never invent a name.
Never compute in your head: any sum goes to {"tool":"calc","expr":"..."} first; copy its Result number.
1. {"tool":"createCylinder","d":<outer Ø>,"h":<length>,"x":0,"y":0,"z":0}
2. {"tool":"hole","body":"FIRST","d":<bore Ø>,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":<counterbore Ø>,"cdepth":<counterbore depth>}
3. {"answer":"..."}
Example: Ø26 × 54, bore Ø11, counterbore Ø21 depth 17 →
{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}
{"tool":"hole","body":"Cylinder 1","d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":21,"cdepth":17}

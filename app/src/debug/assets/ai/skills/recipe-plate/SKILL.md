---
name: recipe-plate
description: Recipe for a flat plate with through holes (AI plan Phase 1 factory family "plate").
version: 8
load: match
triggers: plate, through hole, centred on the origin
exclude: flange, bracket, bushing
---

# Recipe: plate with holes
One line per turn, in this order; put THIS drawing's numbers in place of <...>. FIRST = in the task map, the first part's id from the app's Parts list (e.g. D1, PL1, BU1; never a task id like T1);
in a task conversation, the body name that task gives. Never invent a name.
Never compute in your head: any sum goes to {"tool":"calc","expr":"..."} first; copy its Result number.
1. {"tool":"createBox","w":<length>,"d":<width>,"h":<thickness>,"x":0,"y":0,"z":0}
2. Each hole at (x, y): {"tool":"hole","body":"FIRST","d":<hole Ø>,"axis":"z","x":<x>,"y":<y>,"z":0,"depth":0,"cbore":0,"cdepth":0}
Holes "in each corner, <e> mm from the edges" (or one corner): ONE line, the app works out x and y; never compute them:
   {"tool":"cornerHole","body":"FIRST","d":<hole Ø>,"corner":"all","ex":<e>,"ey":<e>,"depth":0,"cbore":0,"cdepth":0}  (corner +x+y = right back; two distances: ex from the left/right edge, ey from the front/back edge)
3. {"answer":"..."} after the last hole.
Example: plate 45 × 40 × 5, one hole Ø7 at (0, 0) →
{"tool":"createBox","w":45,"d":40,"h":5,"x":0,"y":0,"z":0}
{"tool":"hole","body":"Box 1","d":7,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}

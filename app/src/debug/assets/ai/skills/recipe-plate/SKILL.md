---
name: recipe-plate
description: Recipe for a flat plate with through holes (AI plan Phase 1 factory family "plate").
version: 2
load: match
triggers: plate, through hole, centred on the origin
exclude: flange, bracket, bushing
---

# Recipe: plate with holes
Copy each line below as your answer for that turn, with the numbers of THIS drawing in place of <...> (compute the
sums yourself; plain numbers). One line per turn, in this order. FIRST = the exact name the first Result gave
(for example "Cylinder 1" or "Box 44"); never invent a name.
1. {"tool":"createBox","w":<length>,"d":<width>,"h":<thickness>,"x":0,"y":0,"z":0}
2. For EACH hole listed (x, y of that hole):
   {"tool":"createCylinder","d":<hole Ø>,"h":<thickness + 2>,"x":<x>,"y":<y>,"z":-1}
   {"tool":"combine","op":"subtract","target":"FIRST","with":"<the cylinder just made>"}
3. {"answer":"..."} only after the LAST listed hole. One body.
Example: Plate 45 × 40 × 5, 1 hole Ø7 at x 0, y 0 →
{"tool":"createBox","w":45,"d":40,"h":5,"x":0,"y":0,"z":0}
{"tool":"createCylinder","d":7,"h":7,"x":0,"y":0,"z":-1}
{"tool":"combine","op":"subtract","target":"Box 1","with":"Cylinder 2"}

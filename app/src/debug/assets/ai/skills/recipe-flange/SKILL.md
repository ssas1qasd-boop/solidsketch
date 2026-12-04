---
name: recipe-flange
description: Recipe for a flange (disc + hub + bore + holes on a PCD) (AI plan Phase 1 factory family "flange").
version: 2
load: match
triggers: flange, hub, pcd, bore
exclude: bushing
---

# Recipe: flange
Copy each line below as your answer for that turn, with the numbers of THIS drawing in place of <...> (compute the
sums yourself; plain numbers). One line per turn, in this order. FIRST = the exact name the first Result gave
(for example "Cylinder 1" or "Box 44"); never invent a name.
The disc and the hub are CYLINDERS (never a box).
1. {"tool":"createCylinder","d":<disc Ø>,"h":<disc thickness>,"x":0,"y":0,"z":0}
2. {"tool":"createCylinder","d":<hub Ø>,"h":<hub height>,"x":0,"y":0,"z":<disc thickness>}
3. {"tool":"combine","op":"union","target":"FIRST","with":"<the hub cylinder>"}
4. {"tool":"createCylinder","d":<bore Ø>,"h":<disc thickness + hub height + 2>,"x":0,"y":0,"z":-1}
5. {"tool":"combine","op":"subtract","target":"FIRST","with":"<the bore cylinder>"}
6. n holes on the PCD, R = PCD / 2; hole k at (R × c, R × s), the row for n, 2 decimals:
   n 3: (1, 0) (-0.5, 0.866) (-0.5, -0.866)
   n 4: (1, 0) (0, 1) (-1, 0) (0, -1)
   n 5: (1, 0) (0.309, 0.951) (-0.809, 0.588) (-0.809, -0.588) (0.309, -0.951)
   n 6: (1, 0) (0.5, 0.866) (-0.5, 0.866) (-1, 0) (-0.5, -0.866) (0.5, -0.866)
   n 7: (1, 0) (0.623, 0.782) (-0.223, 0.975) (-0.901, 0.434) (-0.901, -0.434) (-0.223, -0.975) (0.623, -0.782)
   n 8: (1, 0) (0.707, 0.707) (0, 1) (-0.707, 0.707) (-1, 0) (-0.707, -0.707) (0, -1) (0.707, -0.707)
   each: {"tool":"createCylinder","d":<hole Ø>,"h":<disc thickness + 2>,"x":<R × c>,"y":<R × s>,"z":-1}
   then  {"tool":"combine","op":"subtract","target":"FIRST","with":"<that cylinder>"}
7. {"answer":"..."} only after ALL n holes are cut (count them). One body.
Example: disc Ø60 × 20, hub Ø26 × 34, bore Ø17, 8 holes Ø9 on PCD 44 (R 22): holes at (22, 0) (15.56, 15.56) (0, 22) ...
{"tool":"createCylinder","d":60,"h":20,"x":0,"y":0,"z":0}
{"tool":"createCylinder","d":26,"h":34,"x":0,"y":0,"z":20}
{"tool":"createCylinder","d":17,"h":56,"x":0,"y":0,"z":-1}
{"tool":"createCylinder","d":9,"h":22,"x":15.56,"y":15.56,"z":-1}

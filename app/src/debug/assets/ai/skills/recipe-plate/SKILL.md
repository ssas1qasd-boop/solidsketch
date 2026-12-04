---
name: recipe-plate
description: Recipe for a flat plate with through holes (AI plan Phase 1 factory family "plate").
version: 1
load: match
triggers: plate, through hole, centred on the origin
exclude: flange, bracket, bushing
---

# Recipe: plate with holes
Read: length L (X), width W (Y), thickness t (Z); every hole Ø d at (x, y). The plate is centred on the origin, base z = 0.
Box x, y = its centre, z = its bottom. Cylinder x, y = its axis, z = its bottom. One call per turn.
1. createBox w L, d W, h t, x 0, y 0, z 0.
2. For EACH hole, in the order listed: createCylinder d, h t + 2, x, y of that hole, z -1; then combine subtract,
   target = the box's name from step 1's Result, with = the cylinder just made.
3. {"answer"} when every listed hole is cut. One body. No holes listed: answer after step 1.

Example: "Plate 45 × 40 × 5 ... 1 through hole Ø7 at x = 0, y = 0." →
{"tool":"createBox","w":45,"d":40,"h":5,"x":0,"y":0,"z":0}
{"tool":"createCylinder","d":7,"h":7,"x":0,"y":0,"z":-1}
{"tool":"combine","op":"subtract","target":"Box 1","with":"Cylinder 2"}

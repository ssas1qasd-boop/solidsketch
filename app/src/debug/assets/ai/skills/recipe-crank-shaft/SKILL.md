---
name: recipe-crank-shaft
description: Recipe for a one-throw crank-like shaft (journals, webs as blocks, pin) (AI plan Phase 1 factory family "crank_shaft").
version: 1
load: match
triggers: crank shaft, crank pin, journals, webs, throw
exclude: CS-4L60, crankshaft
---

# Recipe: crank-like shaft, one throw
Read: journals Ø dj, length lj (z 0 to lj and the last one); webs: blocks a (X) × b (Y) × tw (Z), x from x1 to x2,
at z w1 and z w2; pin Ø dp, length lp, axis at x = e, from z p1. All joined into ONE body.
Cylinder x, y = axis, z = bottom. Box x, y = its centre, z = bottom. One call per turn. "Crank" = step 1's body name.
1. createCylinder d dj, h lj, x 0, y 0, z 0.
2. Web 1: createBox w a, d b, h tw, x (x1 + x2) / 2, y 0, z w1; combine union target Crank with it.
3. Pin: createCylinder d dp, h lp, x e, y 0, z p1; combine union target Crank with it.
4. Web 2: createBox w a, d b, h tw, x (x1 + x2) / 2, y 0, z w2; combine union target Crank with it.
5. Journal 2: createCylinder d dj, h lj, x 0, y 0, z (its z from); combine union target Crank with it.
6. {"answer"}. Never a sphere, never move.

Example: journals Ø32 × 15 (z 0-15, 71-86); webs 82 × 40 × 16, x -20 to 62 (centre 21), at z 15 and 55;
pin Ø24 × 24 at x 46, z 31 →
{"tool":"createCylinder","d":32,"h":15,"x":0,"y":0,"z":0}
{"tool":"createBox","w":82,"d":40,"h":16,"x":21,"y":0,"z":15}  union
{"tool":"createCylinder","d":24,"h":24,"x":46,"y":0,"z":31}  union
{"tool":"createBox","w":82,"d":40,"h":16,"x":21,"y":0,"z":55}  union
{"tool":"createCylinder","d":32,"h":15,"x":0,"y":0,"z":71}  union

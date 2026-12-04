---
name: recipe-stepped-shaft
description: Recipe for a stepped shaft with a keyway (AI plan Phase 1 factory family "stepped_shaft").
version: 1
load: match
triggers: stepped shaft, keyway, step 1, din 6885
---

# Recipe: stepped shaft with keyway
Read: steps (Ø, z from, z to) along Z; keyway on step k: width b, depth t1, length l, on +X, z from zk.
Cylinder x, y = its axis, z = its bottom. Box x, y = its centre, z = its bottom. One call per turn.
"Shaft" below = the name step 1's Result gave.
1. Step 1: createCylinder d Ø1, h its length, x 0, y 0, z 0.
2. Every next step: createCylinder d Øi, h its length, x 0, y 0, z its z from; combine union target Shaft with it.
3. Keyway (r = Ø of ITS step / 2): createBox w t1 + 2, d b, h l, x r - t1 + (t1 + 2) / 2, y 0, z zk;
   combine subtract target Shaft with it.
4. {"answer"}. One body.

Example: steps Ø54 z 0-15, Ø46 z 15-70, Ø34 z 70-110; keyway on step 2 (r 23): b 14, t1 5.5, l 44, z 20.5 →
cylinders (54, 15, z 0), (46, 55, z 15) union, (34, 40, z 70) union;
{"tool":"createBox","w":7.5,"d":14,"h":44,"x":21.25,"y":0,"z":20.5} then subtract.

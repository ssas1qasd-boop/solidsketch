---
name: recipe-bushing
description: Recipe for a bushing with bore and counterbore (AI plan Phase 1 factory family "bushing").
version: 1
load: match
triggers: bushing, counterbore, bore
exclude: flange
---

# Recipe: bushing with counterbore
Read: outer Ø D, length L (z 0 to L); bore Ø b through; counterbore Ø c, depth e from the top face (z = L).
Cylinder x, y = its axis, z = its bottom. One call per turn. "Bushing" = the name step 1's Result gave.
1. createCylinder d D, h L, x 0, y 0, z 0.
2. createCylinder d b, h L + 2, x 0, y 0, z -1; combine subtract target Bushing with it.
3. createCylinder d c, h e + 1, x 0, y 0, z L - e; combine subtract target Bushing with it.
4. {"answer"}. One body (a tube is two cylinders subtracted; never shell).

Example: Ø26 × 54, bore Ø11, counterbore Ø21 depth 17 →
{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}
{"tool":"createCylinder","d":11,"h":56,"x":0,"y":0,"z":-1}  then subtract
{"tool":"createCylinder","d":21,"h":18,"x":0,"y":0,"z":37}  then subtract

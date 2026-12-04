---
name: recipe-flange
description: Recipe for a flange (disc + hub + bore + holes on a PCD) (AI plan Phase 1 factory family "flange").
version: 1
load: match
triggers: flange, hub, pcd, bore
exclude: bushing
---

# Recipe: flange
Read: disc Ø D, thickness t; hub Ø Dh, height H (on top of the disc); bore Ø b; n holes Ø d on PCD P, the first on +X.
Cylinder x, y = its axis, z = its bottom. One call per turn. "Flange" below = the name step 1's Result gave.
1. createCylinder d D, h t, x 0, y 0, z 0.
2. createCylinder d Dh, h H, x 0, y 0, z t; combine union target Flange with it.
3. createCylinder d b, h t + H + 2, x 0, y 0, z -1; combine subtract target Flange with it.
4. Holes: R = P / 2. For hole k use (x, y) = (R × c, R × s) from the row for n, rounded to 2 decimals:
   n 3: (1, 0) (-0.5, 0.866) (-0.5, -0.866)
   n 4: (1, 0) (0, 1) (-1, 0) (0, -1)
   n 5: (1, 0) (0.309, 0.951) (-0.809, 0.588) (-0.809, -0.588) (0.309, -0.951)
   n 6: (1, 0) (0.5, 0.866) (-0.5, 0.866) (-1, 0) (-0.5, -0.866) (0.5, -0.866)
   n 7: (1, 0) (0.623, 0.782) (-0.223, 0.975) (-0.901, 0.434) (-0.901, -0.434) (-0.223, -0.975) (0.623, -0.782)
   n 8: (1, 0) (0.707, 0.707) (0, 1) (-0.707, 0.707) (-1, 0) (-0.707, -0.707) (0, -1) (0.707, -0.707)
   Each hole: createCylinder d d, h t + 2, x, y, z -1; combine subtract target Flange with it.
5. {"answer"} after the n-th hole. One body.

Example: disc Ø60 t 20, hub Ø26 × 34, bore Ø17, 8 holes Ø9 on PCD 44 (R 22) → disc; hub z 20, union; bore h 56 z -1,
subtract; holes at (22, 0) (15.56, 15.56) (0, 22) (-15.56, 15.56) (-22, 0) (-15.56, -15.56) (0, -22) (15.56, -15.56),
each h 22 z -1, subtract.

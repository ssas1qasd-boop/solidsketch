---
name: recipe-l-bracket
description: Recipe for an L-bracket (base + upright, holes) (AI plan Phase 1 factory family "l_bracket").
version: 1
load: match
triggers: l-bracket, upright, bracket
---

# Recipe: L-bracket
Read: thickness t, width W (Y), base length A (along +X from x 0), height H; base holes Ø d at (x, ±y);
upright holes Ø d along X at height zh, y = ±y. Box x, y = its centre, z = its bottom. Cylinder x, y = axis, z = bottom.
One call per turn. Never shell. "Bracket" = the name step 1's Result gave.
1. Base: createBox w A, d W, h t, x A / 2, y 0, z 0.
2. Upright: createBox w t, d W, h H - t, x t / 2, y 0, z t; combine union target Bracket with it.
3. Each base hole: createCylinder d, h t + 2, x, y, z -1; combine subtract target Bracket with it.
4. Each upright hole: createCylinder d, h t + 2, x t / 2, y, z zh - (t + 2) / 2; rotate it axis "y" deg 90;
   combine subtract target Bracket with it.
5. {"answer"}. One body.

Example: t 8, W 50, A 50, H 120; base holes Ø4 at x 29, y ±12.5; upright holes Ø4 at z 64, y ±12.5 →
{"tool":"createBox","w":50,"d":50,"h":8,"x":25,"y":0,"z":0}
{"tool":"createBox","w":8,"d":50,"h":112,"x":4,"y":0,"z":8}  union
{"tool":"createCylinder","d":4,"h":10,"x":29,"y":-12.5,"z":-1}  subtract (then y 12.5)
{"tool":"createCylinder","d":4,"h":10,"x":4,"y":-12.5,"z":59}  rotate y 90, subtract (then y 12.5)

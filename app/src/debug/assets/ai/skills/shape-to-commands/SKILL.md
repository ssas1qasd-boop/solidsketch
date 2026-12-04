---
name: shape-to-commands
description: The fixed mapping from a shape in the feature table to app commands (sketch on a plane, then extrude, revolve, cut, pattern, mirror, fillet, chamfer).
version: 2
load: match
triggers: build, feature table, recipe, ابني, بناء
---

# From a shape to commands (the builder's table)

The recipe is fixed: the shape type and its numbers decide it, the same way every time.

## Numbers: copy, never compute (owner 2026-12-04)
Copy every number exactly as the drawing or the user wrote it. For ANY value you would work out (a half, a sum, a
centre, R × cos, …) first call {"tool":"calc","expr":"<the sum with the drawing's numbers>"}, then copy the number
from its Result ("46/2 - 5.5 = 17.5") into the next call. Never do arithmetic in your head.
Prefer the tool that takes the drawing's numbers as they are: createBlock (x0..x1, y0..y1, z0..z1), hole, holeCircle,
keyway, hexBolt, hexNut.

- Cylinder Ø d × L on an axis → circle d on the plane at the start face → extrude L (new or add).
- Off-axis cylinder at radius r, angle φ → circle d at (r cos φ, r sin φ) → extrude L, add.
- Turned part with steps → closed half profile on a plane through the axis → revolve 360°.
- Prism (plate, web, rib, hexagon) outline S, thickness t → outline S → extrude t.
- Box → rectangle → extrude.
- Hole Ø d (through or depth h, counterbore) → the hole tool (depth 0 = through).
- Tapped hole M → circle = tap drill → cut. External thread → helical revolve of the V profile, cut.
- n holes on a PCD → holeCircle n, d, pcd (no sums).
- Keyway b × t1 × length on a shaft → keyway b, t1, length, z.
- Symmetric part → build half → mirror → union.
- Fillet / chamfer → after all adds, before the holes. Holes as tool bodies, one subtract at the end.

Full table and the crankshaft applied part by part: reference/SHAPE-TO-COMMANDS.md.

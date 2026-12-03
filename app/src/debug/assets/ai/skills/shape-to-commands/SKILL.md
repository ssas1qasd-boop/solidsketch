---
name: shape-to-commands
description: The fixed mapping from a shape in the feature table to app commands (sketch on a plane, then extrude, revolve, cut, pattern, mirror, fillet, chamfer).
version: 1
load: match
triggers: build, feature table, recipe, ابني, بناء
---

# From a shape to commands (the builder's table)

The recipe is fixed: the shape type and its numbers decide it, the same way every time.

- Cylinder Ø d × L on an axis → circle d on the plane at the start face → extrude L (new or add).
- Off-axis cylinder at radius r, angle φ → circle d at (r cos φ, r sin φ) → extrude L, add.
- Turned part with steps → closed half profile on a plane through the axis → revolve 360°.
- Prism (plate, web, rib, hexagon) outline S, thickness t → outline S → extrude t.
- Box → rectangle → extrude.
- Blind hole Ø d depth h → circle d → cut h (start the tool 1–5 mm outside the face).
- Tapped hole M → circle = tap drill → cut. External thread → helical revolve of the V profile, cut.
- n holes on a PCD → one hole → circular pattern n × 360°/n.
- Symmetric part → build half → mirror → union.
- Fillet / chamfer → after all adds, before the holes. Holes as tool bodies, one subtract at the end.

Full table and the crankshaft applied part by part: reference/SHAPE-TO-COMMANDS.md.

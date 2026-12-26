---
name: scene-tools
description: Scene tools. Rounded shapes, field lines, grooves, windows and vents (openings), mountains, glow and glass materials, studio view, camera lens.
version: 1
triggers: smooth, field line, groove, seam, opening, window, vent, hatch, mountain, glow, graphite, blue glass, studio, lens, wide angle, نعّم, تنعيم, خط مجال, مجرى, فتحة, شباك, جبل, يتوهج, مضيء, زجاج أزرق, استوديو, عدسة
---

# Scene tools (sizes in mm, one JSON line per turn, keys in this order)

- smooth(body, amount (0..1), level (1..3)): rounds the whole shape
- fieldLine(points [[x,y,z],...], thickness, threads (0..8), spread, arrow (true|false)): a new glowing line
- groove(body, path [[x,y,z],...], width, closed (true|false)): a groove along the path on the body
- ringGroove(body, axis (x|y|z), at, width): a groove all round where the plane axis = at cuts the body
- opening(body, outline [[x,y,z],...], depth (+ sunk, - raised), slope (0..0.9)): window, vent or pad
- mountain(body, ridge [[x,y,h],...], width, rough (0..1)): on a box's top face; h = crest height above it
- material(body, mat (glow|graphite|blueGlass))
- studioView(on (true|false))
- lens(kind (normal|wide|veryWide))

Points of a path or outline lie on the body's surface: take them from the body's box in listBodies or the Result.

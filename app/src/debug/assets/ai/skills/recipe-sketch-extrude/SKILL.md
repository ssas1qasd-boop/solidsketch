---
name: recipe-sketch-extrude
description: Recipe for a drawing given as numbered sketches and extrudes (DeepCAD-style sheets): one sketchExtrude call per step.
version: 4
load: match
triggers: sketch 1 on the plane, extrude, along the normal, outline:, deepcad
---

# Recipe: numbered sketches and extrudes
One sketchExtrude line per numbered step, in order; copy every number exactly as printed (never compute; if a sum is
needed, {"tool":"calc","expr":"..."} first). FIRST = in the task map, the first part's id from the app's Parts list (e.g. D1, PL1, BU1; never a task id like T1); in a task conversation, the body name that task gives.
- "plane through (a, b, c)" → "origin":[a,b,c]; "x axis u (..)" → "u"; "y axis v (..)" → "v".
- "line (ax, ay) to (bx, by)" → one item [ax,ay,bx,by] of "lines".
- "arc (sx, sy) to (ex, ey), centre (cx, cy), sweep s°" → one item [sx,sy,ex,ey,cx,cy,s] of "arcs".
- "circle centre (cx, cy) r r" → one item [cx,cy,r] of "circles" (use r, not Ø).
- "Extrude a to b along the normal" → "from":a,"to":b. "new body" → "op":"new"; "joined" → "op":"union","target":"FIRST";
  "cut" → "op":"subtract","target":"FIRST"; "intersected" → "op":"intersect","target":"FIRST".
- Empty lists stay: "lines":[], "circles":[], "arcs":[].
{"answer":"..."} after the last step.
Example: "1. Sketch 1 on the plane through (0, 0, 0), x axis u (1, 0, 0), y axis v (0, 0, 1), normal (0, -1, 0): outline:
line (10, -15) to (10, 15), arc (10, 15) to (-10, 15), centre (0, 15), sweep 180°, line (-10, 15) to (-10, -15),
arc (-10, -15) to (10, -15), centre (0, -15), sweep 180°; circle centre (0, 15) r 2 (Ø4). Extrude 0 to 3 along the normal: new body." →
{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,0,1],"lines":[[10,-15,10,15],[-10,15,-10,-15]],"circles":[[0,15,2]],"arcs":[[10,15,-10,15,0,15,180],[-10,-15,10,-15,0,-15,180]],"from":0,"to":3,"op":"new"}
"2. Sketch 2 ...: circle centre (0, 0) r 5 (Ø10). Extrude 0 to 8 along the normal: joined." →
{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,0,1],"lines":[],"circles":[[0,0,5]],"arcs":[],"from":0,"to":8,"op":"union","target":"X1"} (in the map: the first part's id)

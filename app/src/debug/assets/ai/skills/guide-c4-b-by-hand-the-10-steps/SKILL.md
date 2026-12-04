---
name: guide-c4-b-by-hand-the-10-steps
description: User guide, chapter 4 (from a drawing to a part), page 114: B · By hand: the 10 steps
version: 1
load: match
triggers: hand, steps, hexbolt
---

# B · By hand: the 10 steps
Each picture is from the recording at the end of its step; the banner at the top says the step in Arabic and English.
01 Head 02 Shank 03 End chamfer
Polygon with 6 sides, 19 mm across A Ø12 circle on the head face, centred. Select the shank end edge, Chamfer 1.5
flats, on the Front plane at the origin. Extrude 80 mm (Add). mm.
Extrude 8 mm.
04 Head chamfer 05 Thread profile 06 Thread
A 30° triangle on a plane through the A symmetric 60° V on a plane through Helical revolve of the V: height −60
axis (base 2.4 on the head top, corner the axis, 1.6 high, its tip on Ø10, pitch from the bolt end, 34.3 turns, Subtract:
on Ø19). Revolve 360°, Subtract. 1.75. a right-hand M12 × 1.75 thread.
CHAPTER 4 · EXAMPLE: THE M12 BOLT · PART B
By hand: the 10 steps (continued)
07 Check 08 Nut 09 Nut chamfers
Section View on: the thread profile and An offset plane 10 mm out. Hexagon 19 One 30° triangle, mirrored to the other
depth (Ø12 to Ø10) are seen in the cut. across flats plus a Ø10.1 circle. Extrude face (2 regions). Revolve 360°,
7. Move it to z = 40. Subtract.
10 Tap the nut
Subtract the bolt from the nut with
"keep originals": the nut gets the exact
mating thread.
CHAPTER 4 · EXAMPLE: THE M12 BOLT · PART C

Gemma's tool for this (docs/ai/TOOLS.md), one line:
{"tool":"hexBolt","d":12,"pitch":1.75,"L":80,"b":30,"s":18,"k":7.5,"endChamfer":1,"headChamfer":30,"x":0,"y":0,"z":0}

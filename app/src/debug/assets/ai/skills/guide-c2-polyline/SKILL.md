---
name: guide-c2-polyline
description: User guide, chapter 2 (Sky mode), page 60: Polyline
version: 1
load: match
triggers: polyline, sketchextrude
---

# Polyline
Write P then L
1 Write P then L (or PL in one go).
2 Tap points on the ground.
3 Tap the first point again to close the profile, or double-tap the last point
to leave it open.
A closed polyline can be extruded, revolved, swept, copied and mirrored.
SolidSketch Sky · User guide 6

Gemma's tool for this (docs/ai/TOOLS.md), one line:
{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[[0,0,40,0],[40,0,40,10],[40,10,10,30],[10,30,0,30],[0,30,0,0]],"circles":[],"arcs":[],"from":0,"to":8,"op":"new"}

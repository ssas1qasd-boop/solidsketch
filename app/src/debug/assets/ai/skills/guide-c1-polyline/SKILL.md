---
name: guide-c1-polyline
description: User guide, chapter 1 (the native app), page 10: Polyline
version: 1
load: match
triggers: polyline, sketchextrude
---

# Polyline
A chain of lines that becomes a closed shape.
1. Tap Polyline.
2. Tap the corners one by one.
3. Tap Close profile (or tap the first point again). Undo point
removes the last corner.
Tip A closed shape turns into a region you can extrude.

Gemma's tool for this (docs/ai/TOOLS.md), one line:
{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[[0,0,40,0],[40,0,40,10],[40,10,10,30],[10,30,0,30],[0,30,0,0]],"circles":[],"arcs":[],"from":0,"to":8,"op":"new"}

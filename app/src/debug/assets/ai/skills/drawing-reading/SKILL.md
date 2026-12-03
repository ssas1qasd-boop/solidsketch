---
name: drawing-reading
description: Read an engineering drawing (PDF or picture: views, sections, dimensions) into a feature table. Use when a drawing is attached.
version: 1
load: match
triggers: pdf, drawing, رسمة, رسم, section, مقطع, view, dimensions, أبعاد, sheet
attach: application/pdf, image/*
---

# Reading a drawing into a feature table

Only READ. Write the feature table (format below), never tool calls, never build steps. The app builds from the table.

1. Title block first: units (mm), projection (1st angle: left view on the RIGHT, top view BELOW; 3rd angle: the opposite),
   material. Never measure the picture: only written numbers count. The PDF text list gives the numbers; use it.
2. Lines: thick = visible edge, thin dashed = hidden, dash-dot = centre line / axis, hatching = cut material.
3. Symbols: Ø diameter, R radius, C or × 45° chamfer, M thread (hole = tap drill: M6 5, M8 6.8, M10 8.5, M12 10.2),
   ↓ depth, n × = n equal features, PCD = pitch circle, s = across flats, k = head height, m = nut height, b = thread length.
4. Match views: an edge in one view lines up with the next view. Circle + rectangle = cylinder. Outline + constant depth =
   prism. Half outline about a centre line + circles = turned part (revolve). Hexagon + rectangle = hex prism.
5. Tables on the sheet (parts list, positions, data) first; then check the views against them.
6. Checks before you answer: chain dimensions add to the overall; the same size in two views agrees; counts agree.
7. A value found nowhere → "missing". Never invent a value.

Feature table (one JSON object):
{"part":"...","units":"mm","datum":"...","features":[{"id":"F1","shape":"hex prism|cylinder|box|revolve|hole|chamfer|
fillet|thread|pattern|mirror","size":{...},"position":[x,y,z],"axis":"z","op":"add|cut","of":"F?","source":"sheet, view,
text","confidence":"read|derived|missing"}],"checks":{"overall":[L,W,H],"volume_mm3":null},"missing":[]}

Full rules: reference/GENERAL-DRAWING-RULES.md (ask a section: {"read_skill":"drawing-reading","section":"E"}).

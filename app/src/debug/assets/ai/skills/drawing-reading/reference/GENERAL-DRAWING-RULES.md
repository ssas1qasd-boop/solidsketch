# From any working drawing to a 3D model: the general rules

For any part drawn as orthographic views (front, side, top), sections and detail views, with dimensions and notes.
The crankshaft rules (DRAWING-RULES.md) are one case of these.

**The split, always:** the model only READS the drawing into a feature table (parts A to F). The app's builder makes the
solid from the table WITHOUT the model (parts G and H). The user reviews the table before building. Nothing is guessed:
a value found nowhere is "missing" and is asked for.

---

## A. The sheet

A1 Title block first: units (mm unless stated), projection (1st angle or 3rd angle, or its symbol), scale, material,
   general tolerance. The scale is never used to measure: only written dimensions count.
A2 Projection decides where the views are. 1st angle: the left view is drawn on the RIGHT of the front view, the top view
   BELOW it. 3rd angle: the left view on the LEFT, the top view ABOVE. Labelled views ("View C", "Section A-A",
   "Detail D (2:1)") are placed by their label, not by position.
A3 Fits, tolerances, surface finish, hardness, GD&T frames, runout: notes only; the geometry uses nominal values.
A4 Tables on the sheet (positions, hole tables, specifications, parts list) are the most reliable source: read them first,
   then check the views against them.

## B. Lines and symbols

B1 Thick continuous = visible edge. Thin dashed = hidden edge (a feature inside or behind). Thin dash-dot = centre line or
   axis of symmetry. Thin continuous with hatching = cut material in a section. Thick dash-dot with arrows and letters =
   cutting plane (A-A means the section seen in the arrows' direction). Wavy or zigzag = break line.
B2 Symbols: Ø diameter, R radius, SR sphere radius, □ square, C or "× 45°" chamfer, M thread (M8 = 8 mm metric; use the tap
   drill for the hole: M3 2.5, M4 3.3, M5 4.2, M6 5, M8 6.8, M10 8.5, M12 10.2, M16 14), ↓ depth, ⌴ counterbore, ⌵
   countersink, "thru" through, "n ×" n equal features, PCD / BC pitch circle, EQS equally spaced, TYP typical (applies to
   all similar), (value) reference only, ±/h7/H7 fits (ignore for geometry).
B3 A centre mark (cross) in a circle = a hole or a round boss on that axis. Concentric circles = steps of a turned part,
   a counterbore, or a boss with a hole.

## C. Views and how they match

C1 Every edge seen in one view lines up with the same edge in the next view (horizontally between front and side,
   vertically between front and top). Use this to find which outline in one view belongs to which in another.
C2 A circle in one view and a rectangle of the same width in the next view = a cylinder (solid if outlined thick, a hole if
   its rectangle is drawn with hidden lines or hatched as empty in a section).
C3 A closed outline in one view and a rectangle (constant depth) in the next = a prism: that outline extruded by that depth.
C4 An outline symmetric about a centre line, with concentric circles in the end view = a turned (revolved) part: revolve
   the half outline about the centre line.
C5 An outline whose depth changes in the other view (a slope, a taper) = a sloped face: read its true shape in the
   auxiliary view if there is one; otherwise flag it.
C6 A section shows the inside as cut: hatched = material, white inside the outline = empty (holes, pockets, bores,
   shell walls). A half section shows half outside, half inside. A revolved or removed section shows a cross-section
   shape (a rib, a spoke, a web profile) at the cutting plane.
C7 A detail view enlarges a small area: its dimensions are true sizes; its scale is only for the drawing.

## D. Reading the dimensions

D1 A dimension belongs to the feature its extension lines touch. Chain dimensions add up end to end; baseline
   dimensions start from one datum; ordinate dimensions are distances from 0. Rebuild every position from them.
D2 Checks that must pass before building (otherwise flag the values):
   - chain dimensions add up to the overall dimension;
   - the same size seen in two views or a view and a table agrees;
   - counts agree ("4 ×" means four of the drawn feature);
   - a symmetric part has symmetric values.
D3 A dimension given once applies to every feature marked TYP or "n ×", and to mirrored features on a symmetric part.
D4 Positions of features come from a datum: the one marked (A, B, datum triangle) or, if none, a finished face, an axis,
   or a centre line. Use the same datum for every feature.

## E. Recognising features (view patterns → features)

| Seen on the drawing | Feature | Operation |
|---|---|---|
| Outer outline in one view, constant depth in another | Base block / plate | extrude, new body |
| Half outline about an axis, circles in the end view | Turned body, shaft steps, grooves | revolve |
| Off-axis cylinder with a phase angle | Eccentric / crankpin | extrude a circle at offset and angle |
| A smaller outline standing on a face | Boss, lug, rib, flange | extrude, add |
| A thin wall drawn with thickness t in a section | Rib or web | extrude the section shape by t, add |
| A closed outline inside a face, hidden lines below | Pocket, slot, keyway | extrude, cut, depth |
| A circle with a centre mark, hidden lines behind | Hole (thru or ↓ depth) | hole tool / cylinder cut |
| Two concentric circles + ⌴ / ⌵ note | Counterbore / countersink hole | stepped or conical cut |
| M note | Threaded hole | cut at the tap drill (thread as a note) |
| "n ×" on a circle of diameter PCD | Circular pattern | one feature + rotated copies 360°/n |
| "n ×" with a pitch or EQS along a line | Linear pattern | one feature + copies |
| Centre line with mirrored halves | Symmetry | build half, mirror, union |
| Constant wall in a section, open face | Shell | shell the body, open that face |
| R on an edge or "all fillets R…" | Fillet | fillet those edges |
| C / × 45° on an edge | Chamfer | chamfer those edges |
| A profile along a path (pipe, handle) | Sweep | flag: needs the path and the profile |

## F. The feature table (what the model writes)

```json
{
  "part": "name", "units": "mm", "projection": "1st|3rd", "datum": "where x/y/z = 0 is",
  "base": {"type": "extrude|revolve", "plane_or_axis": "...", "profile": [["line",x1,y1,x2,y2],["arc",cx,cy,r,a1,a2],...],
           "depth": 0, "source": "page, view, text"},
  "features": [
    {"id": "F1", "type": "extrude|revolve|hole|pocket|rib|boss|fillet|chamfer|shell|pattern|mirror",
     "op": "add|cut", "plane_or_axis": "...", "position": [x, y, z], "angle": 0,
     "profile": [...], "size": {"d": 0, "depth": 0, "r": 0, "t": 0}, "count": 1, "pitch_or_pcd": 0,
     "of": "feature id (for pattern / mirror)", "edges": "which edges (for fillet / chamfer)",
     "source": "page, view, the text read", "confidence": "read|derived|missing"}
  ],
  "checks": {"overall": [L, W, H], "volume_mm3": null, "mass_kg": null},
  "missing": ["what could not be found, and where it should be"]
}
```
Every value keeps its source. "derived" values (from a sum, a symmetry, a count) say how. "missing" values are listed and
asked for in the review; standard values may be offered marked "assumed".

## G. Building (the app, no model)

G1 Coordinates: put the origin on the datum (on a symmetry plane if there is one, so Mirror works at 0).
G2 Order: base body → added features (bosses, ribs, flanges, eccentrics) → union into one body → symmetry (mirror half,
   union) → cut features that shape the body (pockets, grooves, slots) → finishing (fillets, then chamfers) → holes and
   threads as tool bodies → ONE subtract at the end. Fillets before holes, so holes do not break fillet edges.
G3 Profiles are built exactly from the table: lines and arcs with their end points; tangent arcs where the drawing shows
   smooth joins; closed before extrude or revolve.
G4 Cut tool bodies start a little outside the face (run-out) so the cut is clean; blind depth is measured from the face.
G5 Patterns copy the finished feature (circular: about its axis by 360°/n from the first angle; linear: by the pitch).
G6 Every step is one undo step, named after the feature id, so the user can find and change it.

## H. Checking (the app)

H1 Bounding box = the overall dimensions; volume / mass when the drawing or the user gives them.
H2 Re-projection: draw the built solid as the same views (silhouettes and hidden edges) and compare them with the drawing
   views at the dimension points; differences point to the wrong feature.
H3 Every dimension of the table measured again on the solid (diameters, distances, depths).
H4 If a check fails: say which value, from which view, and ask; never "fix" geometry silently.

## I. What the model must not do

I1 Never measure the picture with a ruler or a pixel count; only written values.
I2 Never invent a value to make the table complete; use "missing".
I3 Never give build steps or tool calls: the table is the only output of the reading step.
I4 Read one view or one table at a time (crops), then merge; a whole sheet at once loses small text.

## J. Tools the builder needs

extrude(profile, plane, depth, direction, op), revolve(profile, axis, angle, op), hole(d, depth|thru, at, axis,
counterbore|countersink), pocket/slot (an extrude cut), rib(profile, thickness), fillet(edges, r), chamfer(edges, d),
shell(body, t, open faces), pattern_circular(of, axis, n, angle), pattern_linear(of, direction, n, pitch),
mirror(of, plane), union, subtract, intersect. Fillet, chamfer and shell use the OpenCASCADE code already in the app.

## K. Short examples

- **Crankshaft CS-4L60:** turned segments (revolve or extrudes along X), eccentric pins at 0° / 180°, webs from section
  A-A, symmetry about M3, fillets R2.5, flange holes as a circular pattern, keyway as a pocket, oil holes as tool rods.
  See DRAWING-RULES.md.
- **L-bracket:** the L outline in the front view, constant width in the side view → one extrude; "2 × Ø9 thru" on each leg
  → holes; "R5 TYP" on the inner corner → fillet; a rib shown in a section with thickness 6 → rib.
- **Flange:** half outline about the axis → revolve; "6 × Ø11 on PCD 120 EQS" → one hole + circular pattern; "C1" on the
  rim → chamfer; a bore Ø40 H7 → hole (fit as a note).

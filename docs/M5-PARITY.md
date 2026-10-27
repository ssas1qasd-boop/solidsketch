# Milestone 5 parity check (step 5.8, 2026-10-26)

Every M5 row of `docs/FEATURES.md` compared with the web build v27 (`reference/solidsketch_v27.html`, read by grep:
`xtKeypad`, `x24Level`, `snapLine` auto-constraint, `placeSkLengths`, `angOverlay`, `applySession`, the sketch panel's
chip rows). "Native" = the debug Editor in `dist/solidsketch-m5.8-2026-10-26.apk`.

## Rows that match

| FEATURES.md row | Web v27 | Native (m5.8) |
|---|---|---|
| Infinite adaptive grid | grid re-spaces with zoom (gridStep) | same (`ss_snap_grid_step`), since 5.1 |
| Finger: draw / orbit chip | chip; a stylus always draws | chip; **a stylus now always draws (added in 5.8)** |
| Type a value | every number label opens the keypad (xtKeypad) | **keypad (5.8)**: LENGTH, WIDTH, HEIGHT, DIAMETER, EXTRUSION, OFFSET, Height button |
| Sketch planes | Top / Front / Side, a body face, Offset plane, Change plane | same (5.1, 5.7) |
| Line | drag or tap-tap, live length, typed length, auto Horizontal / Vertical within 6 % | same (5.2) |
| Polyline | segment lengths, tap the first point to close | same (5.2) |
| Rectangle | two corners, typed size | same, plus "40 x 25" and both labels tappable (5.3, owner) |
| Circle | centre + rim, typed size, "R 10" | same, circles exact (5.3, owner) |
| Edit sketch | drag points / lines / corners, rectangle stays one, delete line / point / shape | same (5.6) |
| Snapping | endpoints, midpoints, intersections, face edges, grid last | same, circle snaps exact (5.3, 5.7) |
| Constraints: Horizontal, Vertical | chips in the sketch panel, on the selected line | **same (5.8)**; also on the line just drawn with Line |
| Splitting a face | lines across a face make regions | same (5.7) |
| Extrude (arrow) | live drag, 0.1 mm steps, add / cut / new body, push through a body | same (5.5); booleans run on release, the preview is coloured (5.8, below) |
| Extrude all | | same (5.5) |

## Gaps (ranked; none blocks the plate test part)

| # | Gap | Web v27 | Rank | Proposal |
|---|---|---|---|---|
| 1 | Angle label of the last line (tap → ANGLE keypad, the line keeps its start and length) | `angOverlay`, `angEl.onclick` (new in v23+) | medium | **done in 5.8b** (owner) |
| 2 | Extrude taper (draft ±60°, the second handle on the arrow) | `SESSION.draft` | low for M5 | M9 (decision D3) |
| 3 | Line Type: Arc (3-point) | Line Type ▾ Automatic / Line / Arc | medium (crankshaft uses Arc) | M9 (D3) |
| 4 | ⬡ Polygon, sketch Mirror, Revolve from the sketch panel | first chip row of the sketch panel | medium | M9 (D3) |
| 5 | Constraints Symmetry and Lock | same row as Horizontal / Vertical | low | M9 (D3) |
| 6 | Undo / Redo of sketch steps | every step | high, but planned | M6 |

## Deliberate differences (owner decisions, kept)

- Every shape is kept (web v25 replaced the current shape); circles are exact (5.3).
- The extrude mode stays after an extrusion (web v27 resets "New body", 5.5 / 2026-10-26).
- Picking a plane turns the view (Auto view turn, on by default; 5.1, 5.7).
- Snap radius about 24 dp (web 16 px, decision D4).
- **Extrude preview colour (owner addition 5.8):** the web build has no preview colour; it runs the booleans live on
  every drag step, so the hole itself shows. Native draws only the prism while dragging (booleans once on release,
  decided in 5.5 for speed), so the prism is red when letting go will cut (Cut, or Auto going into a body) and drawn
  through the body; otherwise it has the colour of the body it joins (Add, Auto on a face) or of the new body.

## 5.8b (owner phone test 2026-10-26): Horizontal / Vertical agree with the screen on every plane

The owner found H and V swapped on an offset plane made from a top face. Cause: a face's frame followed the web
build's `faceFrame` (u = ref x n, ref = X when n is within 26 degrees of Z), which gives u = -Y on a top face, while the
2D view (web and native `lookAtPlane`: Z stays up, yaw -90 degrees for a face looking up) shows +X to the right. So the
plane's x axis ran up the screen. **The web build v27 has the same swap** (its `x24Level` also works along the
plane's x). Native fix: a face's frame is now u = what the 2D view shows to the right (Z x n; +X / -X for a face looking
straight up / down), v = n x u (up), so Horizontal, Vertical, the auto H/V snap, the angle label and typed rectangle
sizes all agree with the screen; Top / Front / Side keep their frames (the rule gives the same). Host test: every
principal plane, all six box faces, a 20-degree slope and three offset planes, checked on screen in the 2D view; the
same test with the web frame fails with "top face: Horizontal ... (-90.19 deg)".
- **For M7 (.ss files):** the native face frame differs from the web build's for faces that are not vertical. A .ss
  file must carry each plane's u / v (or both apps must convert), so sketches on faces open the right way round.
- Horizontal / Vertical now turn about the line's end that is joined to other lines (the other end moves), so the
  lines joined to it stay as they are; the web build always keeps the first end. The line's own length never changes
  (host test); the length change seen on the phone was most likely the joined line's.

## Keypad: differences from the web keypad

- Keys are 56 x 52 dp (web 47 x 40 px) for the 48 dp rule; same layout, colours and font.
- Extra fifth row: "x" on the rectangle's WIDTH / HEIGHT pad ("40 x 25"), "R" on the DIAMETER pad ("R 10").
- ± as the first key gives "-" and the digits follow ("-5"); in the web build ± first negates the old value and the
  digits are appended to it (± then 5 gives "-15" from 1).
- A value that is not valid keeps the pad open with a message; the web build closes it and does nothing.
- EXTRUSION keeps the side as the web build does (the sign typed there is not used; drag the arrow the other way).
- The Edit sketch side length and the circle's diameter in Edit sketch also use the keypad (web: a text field).
- The circle's X, Y, radius dialog (Edit sketch) still uses text fields, as the web build's circle panel does.
- ANGLE (5.8b): as the web build, the typed angle keeps the side of the x axis the line was on (± flips it).
- The whole Editor is laid out left to right on any phone language (5.8b; an Arabic phone mirrored the keypad rows).

# Milestone 6 plan: selection, move/rotate, undo/redo

**Status: approved by the owner 2026-10-27 with the answers below (E3 corrected after reading the web code). Step 6.1
done (owner phone test passed 2026-10-27); E3 confirmed by the owner 2026-10-27; step 6.2 built 2026-10-27 (`dist/solidsketch-m6.2-2026-10-27.apk`), waiting for the owner's phone test.**
**Status 2026-10-30: 6.1, 6.2, 6.3 and 6.4 done (owner phone test of m6.4 passed); 6.5 done (owner phone test of m6.5 passed 2026-10-30); 6.5b done (owner phone test passed 2026-10-30); 6.6 built; 6.6b (owner 2026-11-03: in-plane face slide fix, web hole lift, smooth bending) built; 6.6c (owner 2026-11-04: Select face kept as the Move/Rotate target, strong target highlight and bold title, taps win over the gizmo, lift slivers fixed) built; 6.6d (owner 2026-11-04: a lifted hole stays one face, flat side walls, a clean mesh) built; 6.6e (owner 2026-11-05: per-face shading as the web build, the rings one face each, the selection follows the moved face; volume and Undo checked) built; 6.6f (owner 2026-11-05: the dark band below a lifted rim: 24-bit depth, front faces only, as the web build) built; **step 6.6 (6.6 to 6.6f) done: owner phone test of m6.6f passed 2026-11-05.** 6.7 (Items list) done (owner phone test of m6.7 passed 2026-11-06). **Milestone 6 done (owner, 2026-11-06); 6.8 not built (milestone declared done after 6.7).** 6.6g (owner 2026-11-06, two m6.7 videos: face turns on a box and a notched body; owner 2026-11-10: a turn about the face's own normal is a 3ds Max twist, differing from the web build) built (`dist/solidsketch-m6.6g-2026-11-10.apk`); **6.6g done: owner phone test of m6.6g passed 2026-11-10.** (6.7 checklist also had: smooth bending of slanted neighbouring faces when a face is moved, Redo cleared after a new action, Translate with Copy, Zoom to).**
**Status 2026-11-12: step 6.6h Bend added by the owner (a deliberate addition beyond the web build v27, which has no
Bend tool, like the twist in 6.6g; the agreed behaviour and UI: `docs/solidsketch-bend-concept.html`). Built
(`dist/solidsketch-m6.6h-2026-11-12.apk`), waiting for the owner's phone test; merged into main only after it passes.**
- **6.6h Bend:** a "Bend" chip in the selected body's panel; panel "Bending: <body>" with three typed fields (start mm
  from the body's start, R mm, angle °), Bend up / down / left / right, Apply (one undo step "Bend") and Cancel. A
  rotary-draw tube bend: the axis along the body's length (its extrusion direction, else its box's longest axis); the
  part before the start stays (the clamp); from there the body wraps round the centre at R (from the centre to the
  neutral axis) by the angle: the held part, an arc R x angle, the straight free leg at the angle; the length along
  the neutral axis kept, every section its shape and size; holes bend with the body. Handles: the free part or the
  green knob = the angle; the orange centre = R (past the axis the bend flips side); the purple double arrow under the
  body = the start; empty space = the camera. Labels "Bend centre", "R 3.0 mm", "start 7.0 mm", "90° · arc 4.71 mm";
  status "Bend 90° · R 3.0 · arc 4.71 · length 16.0 mm". R must be over half the thickness (red body, "invalid · R <
  half thickness", Apply refused); the angle stops where the free part is used up ("Max angle here N°: the free part
  is used up"). Rings at most 3 degrees; only a real self-intersection refused.
**Owner correction (2026-10-27, after the m6.2 build): no feature that the original plan (`docs/FEATURES.md`, rows
marked 6 or 6/9) puts in milestone 6 is postponed. Back in M6: Move / Rotate a face and a hole (E4, step 6.6), Mirror
body with Duplicate (E6, step 6.4), the Items list (E7, step 6.7). The History sheet stays in M9 (it was M9 in the
original plan). E1, E2, E3 (copy the web build v27 code exactly), E5 and E8 stay as approved.**
**Owner rule for M6: follow this plan exactly (steps 6.1 to 6.8, decisions E1-E8 as below). Do not add, move or drop
any feature without asking the owner first and waiting. One step at a time; stop after each APK for the owner's phone
test.**

Milestone 6 in `CLAUDE.md`: "Selection, move/rotate, undo/redo", with the owner's note of 2026-10-26: "better face and
edge picking as in web v27 (thin slivers along an edge are not their own faces; edge picking also tests the triangle's
box)" (`docs/V27-ADDITIONS.md` section 4). Like M5, everything lives in the debug-only native Editor (decision D2); the
release APK stays the web build with its license gate, and `scripts/verify_release_no_bypass.sh` runs every step.

## What the web build v27 does (the spec, read by grep in `reference/solidsketch_v27.html`)

| FEATURES.md row (milestone 6) | Web v27 behaviour |
|---|---|
| Undo / Redo | Every step is one entry (`record` / `step`: a snapshot of bodies, sketch, plane, kept sketches, profiles; camera and selection do not count). A command that changed nothing is dropped again (`settleHistory`). Buttons Undo / Redo at the top, Ctrl+Z / Ctrl+Y, **three-finger swipe left / right**. Up to 2000 steps (`HISTORY_MAX`). A History sheet (clock button) can jump to any step. |
| Select (and "Highlight on press") | See decision E3 for the exact tap rules (they differ between Select and Move/Rotate). A face is a whole smooth surface (a cylinder wall is one face). Whatever a tap would pick lights up while the finger is down (face light blue, edge, sketch line / shape / centre); lift to pick it, drag to turn the view instead. A tap on empty space never moves the camera. Zoom to body is in the body's menu, Reset view in the ⋮ menu. |
| Face and edge detection (v27) | Feature edges are where two **real** triangles meet at more than the edge angle; a **sliver** along an edge (narrower than 1e-3 of the body size and under 8 % of its own length) is not its own face and makes no edge (`featureEdges`, `slim`). Edge picking: the edge chain whose screen distance is under 15 px, bodies whose screen box is far away skipped first (`edgeAt`). When the triangles near an edge point are looked up, the triangle's **box** is tested, not only its corners, so the long triangles of a big flat face are found (`sliceSurface`). |
| Status line | The size of the selection: a face's area (radius / diameter for a round face), a body's surface area and volume. |
| Move / Rotate body | Move/Rotate tool, tap a body: a gizmo at its centre. Arrows move along X / Y / Z (0.1 mm steps, live distance label), arcs rotate about an axis (dashed ring; snaps to 1° and to 15°), the white centre slides in a plane. Tap the label for the DISTANCE / ROTATION keypad. **Copy** (⧉) makes the move or turn on a copy. The relocate dot moves the gizmo itself: its centre snaps to corners, edge middles and face centres; rotations then turn about it. Live preview moves only the drawn mesh; the result is built on release. An invalid result: "Operation failed because the resulting body wouldn't be valid". |
| Move / Rotate face, hole | Tap the body again to pick one face: the gizmo moves or turns just that face, stretching its neighbours (also a cylinder wall: an oblique cylinder; holes the same). Help "Move a hole": "In Move/Rotate, tap a body, then tap the wall of a round hole: dragging the arrows slides the hole through the body and the rings tilt it — the hole keeps its size, like Shapr3D." |
| Move a body (Select) | In Select, drag a selected body across the grid. |
| Translate (point to point), Copy | Select a body, Translate: tap a start point on it (corners, edge middles, face centres snap), tap an end point (any body's corner / edge middle / face centre, or a sketch point; a dashed line shows the distance), Done moves it; Copy keeps the original. |
| Move / Rotate a sketch | In Select, tap inside a shape, then Move/Rotate: the same arrows and rings move the whole drawing in its plane, lift it, tilt or turn it; tap a value to type it. |
| Delete body / line / shape | Body: Delete in its panel. Sketch line / shape: already in native (5.6). "Undo brings anything back." |
| Mirror body, Duplicate | Body panel chips (web `mirrorSelected`, `duplicateSelected`, each one undo step): Mirror adds a new body "Mirror", the body mirrored across the YZ plane (x → -x), toast "Mirrored across the green axis"; Duplicate adds a body "Copy", the body moved along X by its box width + 1 mm. |
| Items list (◫) | Help "Items": "The ◫ button (top bar) opens All Items: every sketch plane, profile and body. Tap the eye to hide or show it (hidden bodies can't be tapped), tap a name to select it." The button sits just before Undo; rows "Sketch plane 01 · n lines", profiles, bodies; eye 👁 / ⊘; delete 🗑 on rows that have it (web `xtItems`). Profiles only exist once Sweep / Loft's "Make profile" lands (M9). |

## What the native Editor has now (end of M5)
Bodies (`Extruder.bodies`, sscore meshes) made by Extrude; Select tool: tap a closed region (extrude arrow) or a **flat**
face (panel Sketch / Offset plane); curved faces are refused. No body selection, no move, no undo ("No Undo before
milestone 6" in the Edit sketch hints), no edge picking.

## Native core (sscore, C++, host-tested), new C API

| Part | What it does |
|---|---|
| Faces | `ss_mesh_faces`: every triangle's face id, with flat faces as today and **smooth curved surfaces as one face** (a cylinder wall), slivers along an edge joined to their neighbour (v27 rule). Face area, centre, and for a round face its radius / axis. |
| Feature edges | `ss_mesh_feature_edges`: the CAD edges (chains), sliver rule as v27; edge middles and corners for snapping. Edge pick helper with the triangle-box test. |
| Measures | Surface area (the volume exists already). |
| Transform | `ss_mesh_transform(m, 4x4)`: a moved / turned copy, checked closed (Manifold first like the booleans; rotations round to double, as Manifold does). |
| Sketch copy | `ss_sketch_clone`, so undo can keep the sketch as it was; and a sketch transform (move / rotate on its plane, or a new plane for lift / tilt). |

## App (Kotlin)
- **Document and history:** one `Document` (bodies, the sketch and its plane, kept sketches, extrude settings). A step
  stores a snapshot: the body list (meshes are shared between snapshots and freed only when no snapshot uses them), a
  sketch clone, the plane. Undo / Redo restore it; selection and camera are not part of it (web).
- **Gizmo** in the GL overlay: three arrows, three arcs, the white centre, the relocate dot, Copy; the same 48 dp touch
  rule (hit areas wider than the drawing). Live preview by a matrix on the drawn mesh, the transform once on release.
- **Keypad** (from 5.8) for DISTANCE and ROTATION.

## Order: small steps, each a debug APK in `dist/` that you test

| Step | Build | Host tests | You test on the phone |
|---|---|---|---|
| **6.1 Undo / Redo** | Document snapshots; Undo / Redo buttons (top bar, 48 dp) and three-finger swipe left / right; every sketch step, edit, delete, plane change, extrusion is one entry; a step that changed nothing is dropped (web `settleHistory`); toast "Undo: Extrude" with the step's name; the limit from decision E1 | `ss_sketch_clone` equals the original and is independent; snapshot / restore of sketches with lines, circles, rectangles, a face plane; meshes freed only when no step uses them (count of live meshes after 200 undo / redo cycles) | draw, extrude, cut, edit, delete, then undo everything back to empty and redo it all; three-finger swipes; nothing lost, no slowdown |
| **6.2 Picking and selection** | faces as whole surfaces (cylinder wall = one face), v27 sliver rule, feature edges, edge picking (15 px, triangle-box test); highlight on press as the web code (`hoverTargetAt` / `setHover`, warm yellow 0xffc53d): face, edge, sketch region (orange), sketch line (14 px) and circle centre (22 px) in the sketch tools (FEATURES row "Highlight on press"; profile / path highlights come with Sweep / Loft, which make them, in M9; a kept sketch's highlight with 6.5, where kept sketches become selectable); the selected face light blue; tap rules exactly as the web code (decision E3); status line (face area, ⌀ for a round face, body area and volume); body panel: Delete, Zoom to body; Reset view in ⋮ | golden meshes: box (6 faces, 12 edges), cylinder (3 faces, 2 rim edges), box with a hole, a boolean with a sliver along an edge (no extra face or edge), extruded plate; face areas, radius of a hole; edge pick on a long triangle of a big face; speed (a body with 20,000 triangles under 5 ms per pick on the PC) | tap faces and edges on boxes, cylinders and the plate; curved walls highlight as one face; the status line numbers; delete and undo a body; **from 6.1: Redo is cleared after a new action** (owner, 2026-10-27) |
| **6.3 Move / Rotate body** | Move/Rotate tool; gizmo at the body centre: arrows, arcs and white centre (sizes and colours read from the web build: MVX, R 38, L 66); 0.1 mm and 1° / 15° snaps; live labels → DISTANCE / ROTATION keypad; Copy; relocate dot with snaps (corners, edge middles, face centres); preview by matrix, transform on release; one undo step per move | transforms: volumes kept, closed, a 90° turn of a box exact to 1e-9, a rotation about a relocated pivot, a copy leaves the original; a moved body still booleans (cut after move) | move and turn a body with one hand, type 20 mm and 90°, copy, pivot on an edge, then extrude-cut into the moved body; undo each |
| **6.4 Move in Select, Translate, Duplicate, Mirror** | drag a selected body across the grid in Select (web); Translate point to point with snaps and a dashed distance line, Done / Copy; Duplicate and Mirror in the body panel (decision E6, web `duplicateSelected` / `mirrorSelected`) | snap points of a body (corners, edge middles, face centres); point-to-point result exact; Mirror: volume kept, closed, outward normals, mirrored box corners exact; Duplicate: moved by width + 1 | stack one box exactly on another's corner with Translate; duplicate and move; mirror a part with a hole off-centre; undo each |
| **6.5 Move / Rotate a sketch** | in Select tap inside a shape, then Move/Rotate: the gizmo on the sketch (slide in plane, lift, turn, tilt as decision E5), typed values; kept sketches move with their plane (each kept sketch kept as its own record: plane and lines, also needed by 6.7); a kept sketch lights up on press and can be tapped (web `keptAt`) | sketch transform: lengths, regions and areas kept; lifted and tilted planes give the same extrusion volume | move a rectangle, turn it 30°, lift it 10 mm, extrude it |
| **6.5 owner fixes** (owner, 2026-10-28) | (1) the ROTATION keypad opens with the current angle and its sign ("-34°"), ± changes it; (2) Mirror becomes the owner's Mirror panel (a change from the web build): "Mirror <body>", X / Y / Z (planes through the origin, X first) / Face (a tapped flat face's plane) / Line (a sketch line: plane through it perpendicular to its sketch plane; a body edge: plane through it perpendicular to the edge face that faces the camera more; the line highlighted) / Next to it (a side of the body's box, the one facing the camera most; tap again for the next side), Keep original (on: a new body "Mirror N" selected; off: the body replaced, same name), live preview (cyan see-through plane, see-through ghost), Done (one step "Mirror <body>", toast "Mirrored across …", the view zooms out to show both) / Cancel | mirror across X, Y, Z, a face, a sketch line, a body edge, next to it, Keep original off: position and volume kept, closed, outward | open Mirror on a part, try every choice and watch the preview, Done with and without Keep original, undo; type a rotation and change its sign with ± |
| **6.5b owner items** (owner, 2026-10-30) | (1) a sketch circle lifts, turns and tilts like the web build (arrows lift it, arcs turn and tilt it, keypad, one undo step each); native equivalent of the web profile: the circle on its own new plane as a kept sketch (exact circle, centre / quadrant snaps, tap and extrude); (2) movable mirror plane: with X / Y / Z / Face one arrow perpendicular to the cyan plane, drag it or the plane (0.1 mm snap), the ghost follows (twice the distance), value label "+12.5 mm" (DISTANCE keypad, ±), Done mirrors across the moved plane, toast "Mirrored across the X plane at +12.5 mm", offset 0 when the choice changes | mirror across X, Y, Z and a face with an offset: position and volume kept; a lifted / tilted circle extrudes to the same volume | lift and tilt a circle, extrude it; move the mirror plane, type an offset, Done |
| **6.6 Move / Rotate a face and a hole** (decision E4) | Move/Rotate tool, tap the selected body again: one face (web code, E3); the gizmo moves or turns just that face, its neighbours stretch (a flat face, a cylinder wall: an oblique cylinder); a round hole slides through the body with the arrows and tilts with the rings, keeping its size; typed values (DISTANCE / ROTATION keypad); an invalid result: "Operation failed because the resulting body wouldn't be valid", the body unchanged; one undo step per move | face moves: a box face pushed 5 mm (volume + 5 x area, closed), a side face turned 10° about its edge (exact volume), a cylinder wall moved sideways (oblique, volume kept); holes: moved 10 mm and tilted 20° keep R and the body's volume; a hole moved into the outside wall is refused, body unchanged | move a box face, turn a face, slide a hole across the plate, tilt it, type 5 mm and 15°; undo each |
| **6.7 Items list** (decision E7) | the ◫ button before Undo; All Items: sketch planes ("Sketch plane 01 · n lines"), bodies (and profiles once M9 makes them); eye: hide / show (hidden bodies are not drawn and cannot be tapped); tap a name to select it; delete where the web row has it; as the web code `xtItems` | hidden bodies: never picked (face, edge, double tap), kept through undo / redo as the web code does; full host suite | hide and show a body and a sketch, tap a body in the list (selected, status line), delete from the list and undo |
| **6.8 Parity check + test session** | every M6 row of FEATURES.md against the web build (`docs/M6-PARITY.md`), gaps ranked; the M5 hints "No Undo before milestone 6" removed | full host suite | a short session: a plate, holes, a boss, move / copy / mirror the boss, move a hole, hide / show in Items, undo / redo the whole history |

After each step: build, `dist/solidsketch-m6.<step>-<date>.apk` (sent as a file card in cloud sessions), the exact
phone checks, `docs/PROGRESS.md`, roadmap Excel (tab "المرحلة 6"), commit, push. A step is done only after your phone
test.

## Decisions (owner, 2026-10-27)

1. **E1 Undo depth:** up to 200 steps or about 300 MB of meshes in the history, whichever comes first (the oldest
   steps go, with a one-time toast).
2. **E2:** no undo after closing the app (M7 autosave brings back the model, not the history).
3. **E3 Selection: copy the web build exactly; a tap on a closed sketch region still selects the region.** The owner
   quoted the help row "Select a body: Tap it. Tap again to select a face." The web v27 **code** (read 2026-10-27) does:
   - **Select tool** (`onTap`, the `S.tool === 'select'` branch, line ~10518, and the pointer-up handler, line ~11449):
     a tap on a body that is not selected selects that body **and the face touched** (the face panel shows; comment
     "Shapr3D: one tap picks the face; a double tap picks the whole body"); a tap on the selected body selects the face
     touched there; a **double tap** (second tap within 320 ms and 30 px) selects the **whole body**, toast "Whole body
     selected"; a double tap on empty space is just a tap. The face panel has a "Whole body" chip.
   - **Move/Rotate tool** (`onTap`, line ~10471): a tap on a body selects the **whole body**; a tap on the same body
     again picks the face touched (toast "Face selected — the gizmo now moves just this face"), tapping that face again
     goes back to the whole body ("Whole body selected").
   - The help row the owner quoted matches the Move/Rotate tool; the "Select" help row ("one tap on a body selects the
     face you touched …; a double tap selects the whole body") matches the Select tool. 6.2 copies both as the code does;
     **Confirmed by the owner 2026-10-27: copy exactly what the web code does.** (Face moves themselves are M9, E4.)
4. **E4 (corrected by the owner 2026-10-27):** Move / Rotate a face and a hole in M6 (step 6.6), as the web build v27
   ("Move a hole", Move/Rotate face). Push / pull stays in M9 (its FEATURES row is M9).
5. **E5:** Move / Rotate a sketch: everything the web build does (slide, lift, turn, tilt).
6. **E6 (corrected by the owner 2026-10-27):** Duplicate and Mirror body in M6 (step 6.4).
7. **E7 (corrected by the owner 2026-10-27):** the Items list (◫) in M6 (step 6.7); the History sheet stays in M9 (it was
   M9 in the original plan).
8. **E8:** Undo / Redo at the top left of the tool row, as the web build, plus the three-finger swipe (web: the mean of
   the three fingers moves over 50 px left = Undo, right = Redo, within 900 ms; toast "Undo" / "Redo").

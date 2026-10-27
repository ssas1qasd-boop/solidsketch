# Milestone 6 plan: selection, move/rotate, undo/redo

**Status: approved by the owner 2026-10-27 with the answers below (E3 corrected after reading the web code). Step 6.1
done (owner phone test passed 2026-10-27); E3 confirmed by the owner 2026-10-27; step 6.2 built 2026-10-27 (`dist/solidsketch-m6.2-2026-10-27.apk`), waiting for the owner's phone test.**
**Owner rule for M6 (2026-10-27): follow this plan exactly (6.1 to 6.6, E1-E8 with the E3 fix). Do not add, move or
drop any feature (Mirror, move face / hole, Items list and History stay in M9); ask the owner first before any change.
One step at a time; stop after each APK for the owner's phone test.**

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
| Move / Rotate face, hole | Tap the body again to pick one face: the gizmo moves or turns just that face, stretching its neighbours (also a cylinder wall: an oblique cylinder; holes the same). |
| Move a body (Select) | In Select, drag a selected body across the grid. |
| Translate (point to point), Copy | Select a body, Translate: tap a start point on it (corners, edge middles, face centres snap), tap an end point (any body's corner / edge middle / face centre, or a sketch point; a dashed line shows the distance), Done moves it; Copy keeps the original. |
| Move / Rotate a sketch | In Select, tap inside a shape, then Move/Rotate: the same arrows and rings move the whole drawing in its plane, lift it, tilt or turn it; tap a value to type it. |
| Delete body / line / shape | Body: Delete in its panel. Sketch line / shape: already in native (5.6). "Undo brings anything back." |
| Mirror body, Duplicate | (6/9 in FEATURES.md) |
| Items list (◫) | (6/9) every sketch plane, profile, body; show / hide; tap to select. |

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
| **6.2 Picking and selection** | faces as whole surfaces (cylinder wall = one face), v27 sliver rule, feature edges, edge picking (15 px, triangle-box test); highlight on press (face light blue, edge); tap rules exactly as the web code (decision E3); status line (face area, ⌀ for a round face, body area and volume); body panel: Delete, Zoom to body; Reset view in ⋮ | golden meshes: box (6 faces, 12 edges), cylinder (3 faces, 2 rim edges), box with a hole, a boolean with a sliver along an edge (no extra face or edge), extruded plate; face areas, radius of a hole; edge pick on a long triangle of a big face; speed (a body with 20,000 triangles under 5 ms per pick on the PC) | tap faces and edges on boxes, cylinders and the plate; curved walls highlight as one face; the status line numbers; delete and undo a body; **from 6.1: Redo is cleared after a new action** (owner, 2026-10-27) |
| **6.3 Move / Rotate body** | Move/Rotate tool; gizmo at the body centre: arrows, arcs and white centre (sizes and colours read from the web build: MVX, R 38, L 66); 0.1 mm and 1° / 15° snaps; live labels → DISTANCE / ROTATION keypad; Copy; relocate dot with snaps (corners, edge middles, face centres); preview by matrix, transform on release; one undo step per move | transforms: volumes kept, closed, a 90° turn of a box exact to 1e-9, a rotation about a relocated pivot, a copy leaves the original; a moved body still booleans (cut after move) | move and turn a body with one hand, type 20 mm and 90°, copy, pivot on an edge, then extrude-cut into the moved body; undo each |
| **6.4 Move in Select, Translate, Duplicate** | drag a selected body across the grid in Select (web); Translate point to point with snaps and a dashed distance line, Done / Copy; Duplicate in the body panel (decision E6) | snap points of a body (corners, edge middles, face centres); point-to-point result exact | stack one box exactly on another's corner with Translate; duplicate and move |
| **6.5 Move / Rotate a sketch** | in Select tap inside a shape, then Move/Rotate: the gizmo on the sketch (slide in plane, lift, turn, tilt as decision E5), typed values; kept sketches move with their plane | sketch transform: lengths, regions and areas kept; lifted and tilted planes give the same extrusion volume | move a rectangle, turn it 30°, lift it 10 mm, extrude it |
| **6.6 Parity check + test session** | every M6 row of FEATURES.md against the web build (`docs/M6-PARITY.md`), gaps ranked; the M5 hints "No Undo before milestone 6" removed | full host suite | a short session: a plate, holes, a boss, move / copy the boss, undo / redo the whole history |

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
4. **E4:** Move / Rotate a face or hole in M9, with push / pull.
5. **E5:** Move / Rotate a sketch: everything the web build does (slide, lift, turn, tilt).
6. **E6:** Duplicate in M6; Mirror body in M9.
7. **E7:** Items list (◫) and the History sheet in M9.
8. **E8:** Undo / Redo at the top left of the tool row, as the web build, plus the three-finger swipe (web: the mean of
   the three fingers moves over 50 px left = Undo, right = Redo, within 900 ms; toast "Undo" / "Redo").

# Milestone 5 plan: sketch plane, sketch tools, extrude

**Status: plan only (2026-10-19). Nothing is built until the owner answers the decisions at the end and says go.**

**Changed 2026-10-26 (owner, after the v27 review `docs/V27-ADDITIONS.md`):** step 5.7 is now sketch on a body face +
offset plane + 2D camera button + Auto view turn switch. The old 5.7 (Horizontal / Vertical + parity check + test part)
becomes 5.8. This changes decision D3: the face-of-a-body sketch plane and the offset plane move from M9 into 5.7.
The extrude mode keeps its current behaviour (the chosen mode stays).

Milestone 5 in `CLAUDE.md`: "Sketch plane: line, polyline, rectangle, circle, numeric dimensions, snapping, edit
sketch. Extrude into solids." The rows marked 5 in `docs/FEATURES.md` are the target. The web build
(`reference/solidsketch_v25.html`) is the spec for behaviour; for each step I grep it for the exact behaviour
(gestures, snap order, texts) before building.

## What I will build

### Native core (`sscore`, C++, host-tested)
Geometry that needs to be exact, fast or tested lives in sscore, behind the C API like the booleans:

| Part | What it does | Notes |
|---|---|---|
| Plane | origin + two axes (u, v) + normal; Top = XY, Front = XZ, Side = YZ | Z is up, as in the web build (`camera.up.set(0, 0, 1)`), so project files can match later (M7) |
| Sketch entities | points, line segments, circles (centre + radius); a rectangle is 4 segments tagged as one shape (so it stays a rectangle when edited), a polyline is joined segments | doubles in plane coordinates (mm) |
| Snapping | for a touch point: endpoints, midpoints, centres, intersections, then grid last (web build order); returns the snapped point and its kind for the marker | called on every touch move; must stay well under 1 ms |
| Regions | turns the lines into closed regions: splits segments at intersections, builds the planar graph, walks its faces; outer boundary + holes; overlapping shapes give separate regions | own code (no new library). Circles are exact in the sketch and become polygons only here (segment count: decision D6) |
| Extrude | region → solid with Manifold's `Extrude` (the web build uses the same call), placed on the plane; height can be negative | Manifold needs non-overlapping polygons with holes wound the other way: the region code produces exactly that |
| Add / cut / new body | the existing `ss_boolean_ex` (Manifold first, CGAL fallback with 10 s limit, cancel, memory guard) | nothing new in the engines |

New C API (sketch side), shaped like the existing one: `ss_sketch_*` (create on a plane, add/move/delete entities,
snap, regions, region outline for drawing), `ss_extrude(sketch, region, height) -> ss_mesh`. Every entity and region
has a stable id so the UI can select it.

### App (Kotlin)
- **Editor screen** (debug-only entry next to "3D viewer", decision D2): the 3D view (the M3 `MeshRenderer`, extended
  to draw lines, points, a grid, the plane, snap markers, the selected region) plus a tool bar and a bottom panel.
- **Document model** in Kotlin: bodies (ss_mesh handles), sketches (plane + entity ids), selection. Kept simple so
  undo (M6) and save/load (M7) can wrap it later.
- **Gestures** as in the web build: in a sketch tool one finger draws (drag, or tap-tap), two fingers orbit / pan /
  zoom; a "look at plane" view when a sketch starts.
- **Numbers**: live length / radius label while drawing; tap it (or the field) to type an exact value
  (e.g. `25`, `R 10`), as in the web build.
- Booleans run through `BooleanJob` (worker thread, Cancel, messages, model unchanged on failure), as in the viewer.

## Order: small steps, each a debug APK in `dist/` that you can test

| Step | Build | Host tests | You test on the phone |
|---|---|---|---|
| **5.1 Editor shell** | editor screen, grid, plane picker (Top / Front / Side), camera orbit / pan / zoom, look-at-plane | plane math | open the editor, switch planes, orbit / pan / zoom with one hand; does it feel like the web build? |
| **5.2 Line + Polyline** | draw by drag or tap-tap, grid snap, live length, typed exact length, polyline closes on its first point | grid snap, typed lengths | draw lines and a closed polyline; type a length; one-handed use |
| **5.3 Rectangle + Circle, full snapping** | rectangle, circle (centre + rim, typed `R …`), snap to endpoints / midpoints / centres / intersections with a marker | snap candidates and order, intersections (line/line, line/circle, circle/circle) | do snaps catch where you expect, with a finger? is the snap radius right? |
| **5.4 Regions** | closed regions found automatically, shaded; tap a region to select it; holes and overlapping shapes split correctly | golden sketches in `tests/models/` (expected region count and areas): rectangle, circle in rectangle (hole), two overlapping rectangles (3 regions), open polyline (none), touching shapes | draw shapes and holes; does the shading match what you drew? |
| **5.5 Extrude** | arrow on the selected region: drag to extrude live (0.1 mm snap), or type the height; new body / add / cut; cut through a body; "Extrude all" | extrude volumes (prism, with hole, cylinder from circle), add / cut volumes, closed solids, timings | extrude, add onto a body, cut a hole through it; speed of the live drag; messages on failure |
| **5.6 Edit sketch** | drag a point, line or corner (rectangle stays a rectangle), Delete line / shape / point, original shape shown faintly while dragging, side lengths shown; tap a length to type it | edits keep shapes valid; regions update after edits | reshape, delete, retype lengths; do regions follow? |
| **5.7 Sketch on a body face + offset plane** (owner 2026-10-26) | tap a flat body face to make it the sketch plane ("Sketching on a face of Extrusion N — tap Change plane to go back"); snaps also catch the face's edges (endpoints, midpoints, crossings); lines across the face split it into regions; extrude on a face: outward adds, inward cuts (Auto), New body / Add / Cut as now; **Offset plane** from a face or from the current plane: see-through plane parallel to it, Distance slider (moves live), "Type offset" keypad, Sketch / Cancel, panel "Sketch plane: Offset plane (-143 mm)", the previous sketch stays on screen; **2D camera button** (round "2D", right above the panel, while sketching; toast "2D view · <plane>"); **Auto view turn** on/off in the menu (saved) for planes, faces and offset planes; **Change plane** | face plane from a body face (normal, axes, outline), face outline snapping, offset planes, regions split by face edges | sketch on the top of a block and extrude up (adds) and into it (cuts); offset plane +22 then sketch and extrude; 2D button and Auto view turn off/on |
| **5.8 Horizontal / Vertical + parity check** (was 5.7) | Horizontal and Vertical constraint chips; check every M5 row of `docs/FEATURES.md` against the web build, list what is missing | — | a short session building a simple part (plate with holes) start to finish; report anything that differs from the web build |

After each step: build, `dist/solidsketch-m5.<step>-<date>.apk`, the exact phone checks, `docs/PROGRESS.md`, commit,
push. Each step is usable on its own, so a later step can be reordered if you want.

## How sketch and extrude connect to sscore

```
touch (Kotlin) ──► ss_sketch_snap(x, y)  ──► snapped point + kind ──► marker, live preview
finish a line  ──► ss_sketch_add_line(...) ──► entity id
redraw         ──► ss_sketch_regions()    ──► region ids + outlines (shaded in the view)
tap region     ──► Kotlin selection (region id)
extrude drag   ──► preview: ss_extrude(sketch, region, h) on a worker, latest height wins (no boolean yet)
release / Done ──► BooleanJob: ss_boolean_ex(body, prism, ADD|SUBTRACT) on the worker (new body: no boolean)
               ──► result mesh ──► ss_mesh_render_data ──► MeshRenderer
```
- The live drag only builds the prism (milliseconds); the boolean runs once, when you let go.
- Regions are recomputed after each change. That is fast for hand-drawn sketches (hundreds of segments).
- A failed, cancelled or refused boolean leaves the body as it was (M4b behaviour).

## What I will need you to test (summary)
Per step as in the table. Every step also: the native self-test dialog (all OK), no freeze while a boolean runs,
and timings you notice (live drag smoothness, boolean ms in the status line). One-handed use and 48 dp targets
throughout.

## Decisions I need from you

1. **D1 UI toolkit.** `CLAUDE.md` names Jetpack Compose; the app has none yet. Recommended: add Compose now
   (Apache-2.0, entry in `docs/LICENSES.md` first) for tool bar, panels and number entry, with the GL view inside
   it; about +2-4 MB APK. Alternative: plain Android views like the M3 viewer (no size cost, more work per screen
   later).
2. **D2 Where the editor lives.** Recommended: debug-only entry ("Editor" button) until the native app can replace
   the web build; the release APK stays the web build with its license gate. Alternative: also reachable in release.
3. **D3 Scope** (changed 2026-10-26: face of a body as sketch plane, offset plane and change plane are now in 5.7). Proposed for M9, not M5: arcs; constraint chips other than Horizontal / Vertical; taper on extrude;
   a face of a body as sketch plane; offset plane; change plane; push/pull face. Move any of them into M5?
4. **D4 Units and snapping.** mm only, extrude snap 0.1 mm (as the web build), grid spacing as in the web build
   (I will read it). Snap radius about 24 dp under the finger. OK?
5. **D5 Bodies and sketches after extrude.** The web build looks like direct modelling: once extruded, the body does
   not change when the sketch is edited later. Recommended: the same (simpler, matches the spec). Alternative:
   bodies re-run from their sketch (parametric), much more work.
6. **D6 Circle resolution for extrude.** Recommended: segments from the size so the facet error stays under
   0.01 mm (capped 32-256); alternative: a fixed number like the web build (I will read what it uses).
7. **D7 Where the sketch lives.** Recommended: entities and geometry in sscore (C++, host-tested, the same code later
   for save/load), Kotlin only keeps ids and selection. Alternative: sketch model in Kotlin, only regions/extrude in
   C++.
8. **D8 Golden corpus.** I add the sketch cases to `tests/models/`. If you have sketches from the web build that
   went wrong or matter to you (exported project files or screenshots), send them and I will add them.

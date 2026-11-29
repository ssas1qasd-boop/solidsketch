# SolidSketch Sky mode: implementation plan

Nov 28, 2026

## Goal and decisions

Sky mode is a switch in SolidSketch native. When it is on, every menu and toolbar is hidden and the handwritten-letter and finger-gesture commands of the Sky prototype take over. When it is off, the normal SolidSketch UI comes back.

Decided by the owner (2026-11-28):

- **One body type.** Sky acts on ordinary SolidSketch bodies; there is no separate Sky body and nothing to convert.
- **Rebuilt, not mapped.** Every Sky effect is ported from the HTML prototype and rebuilt in C++ inside SolidSketch. It does not call the existing SolidSketch features (fillet, shell, array and so on).
- **The HTML prototype is the reference.** `solidsketch-sky.html` (artifact version 1795778815-c614) and its 44 feature videos define what each gesture does.
- **Axis deformers work per vertex.** Twist, Bulge/Bend, Neck, Bend from a point, Taper, Stretch, Wave and Spin move each vertex by its position along the body's axis, with the prototype's ring formulas.
- **Section effects generalise by slicing.** Round, Shell and Emboss slice the body along its axis and apply the prototype's per-ring logic to every slice, then rebuild one closed body.
- **Axis rule.** The Extrude direction if the body was made by Extrude; otherwise the body's longest extent; a gesture can change it.

**Place in the plans:** Sky mode is milestone **M10 of the main native plan** (`CLAUDE.md`), not a separate plan. The steps K0 to K9 below are its sub-milestones (M10 K0 to M10 K9).

**Sky is not a separate program.** It is a set of tools inside SolidSketch. Turning Sky mode on hides SolidSketch's menus and turns on the Sky tools for bodies drawn in SolidSketch, in the same document. There is no new environment: Sky uses SolidSketch's own 3D view, its own axes, camera and orbit. Only the tools are new, and they work only while Sky mode is on. Every Sky change is recorded in SolidSketch's own history, with the same undo and redo. Turning Sky mode off brings the menus back, and the bodies keep every change.

## Architecture

Sky is a thin Kotlin layer for touch and letters on top of a C++ engine, `native/skycore`, that changes SolidSketch bodies through the editor's own document, history and undo.

- **`:sky` (Kotlin, Compose).** The Sky mode switch, the touch layer that sees every touch first while Sky is on, the letter recogniser, one small state machine per gesture, and the overlays drawn on top of SolidSketch's existing 3D view: ink, flash, angle labels, contact patch, padlock, group outline. Sky adds no viewport, camera or axes of its own.
- **`native/skycore` (C++ over JNI, `SsSky`).** Axis and frame, mesh refinement, the per-vertex deformers, the slicer, contact and the section plane. It links Manifold (Apache-2.0) for booleans and watertight checks, and Manifold's CrossSection for 2D offsets on slices. No new library: Sky uses only what SolidSketch already has (Manifold, OpenCASCADE, CGAL).
- **Feature history.** Each Sky effect is a feature node on its body with its own parameters (twist angle, neck scale per height, round amount and so on). Sky nodes are evaluated after the body's other features, so the values can be changed later.
- **File and undo.** Sky nodes are saved in the body's entry in `.ss` (a `sky` field; unknown fields kept) and go through the editor's existing undo.
- **Live preview.** While a finger moves, the deformation runs in the vertex shader from the node's parameters; on release, `skycore` computes the final mesh once.
- **Mode switch.** One flag in the editor state. On: panels hidden, touches routed to the Sky layer. Off: panels back; Sky nodes stay on the bodies and keep working.

## Reference and verification

The HTML prototype is the oracle: on a column, the same gesture must give the same body in the app as in the HTML, within 0.1 mm.

- **Reference files in the repo (never in the APK):** `reference/sky/solidsketch-sky.html`, and the 44 videos from `SolidSketch_Sky_all_videos.zip` in `docs/sky/videos/` (01_box to 44_group).
- **Golden harness:** `tools/sky-golden/` runs the HTML in headless Chromium (Playwright, Apache-2.0, tools only). It replays the same simulated touches that made the 44 videos: finger dots, handwritten letters, drags. Then it dumps the body's state and mesh as JSON to `tests/sky/golden/`. Those recording scripts already exist and are added to the repo as they are.
- **Native golden tests:** each test builds the same column as a SolidSketch body, applies the effect with the dumped parameters, and compares points sampled along the axis (0.1 mm) and face counts.
- **Bodies that are not columns:** property tests. Zero parameter = unchanged body; the result is watertight (Manifold); the volume stays within expected bounds; no self-intersection at moderate values. Test bodies: a revolved part, a body with a through-hole, a branched body, a body with fillets.
- **Letters:** the prototype's noisy synthetic set (20 per letter, all letters must pass) plus strokes recorded on the owner's phone.
- **Gestures on the device:** each feature's acceptance includes an emulator recording of the same gesture, shown beside the frame from its HTML video.

## Shared engines

Four engines in `skycore` carry every effect; they are built first and each effect then reuses them.

1. **Axis and frame.** Axis = Extrude direction, else the longest extent of the body's oriented bounding box. Frame: origin at the bottom end, t from 0 (bottom end) to 1 (top end), u and v across. The "top end" and "bottom end" of the prototype's gestures are the body's extremes along the axis. Z then A moves the axis to the next direction.
2. **Refinement.** Before a deformer runs, the mesh is split so that no edge spans more than 1/64 of the length along the axis (tunable), keeping it manifold. A box with 12 triangles cannot twist; a refined one can.
3. **Per-vertex deformers.** The prototype's `rings()` formulas are rewritten for one vertex: its t and its (u, v) offset give the ring it would sit on, and the same offsets, scale, twist and bend frame move it. Order as in the HTML: scale (Neck, Taper, Bulge), twist, wave, bend and offsets, then spin.
4. **Slicer.** The body is cut into N slices along the axis. Each slice gives closed loops (outer outlines and holes, as a Manifold CrossSection). The prototype's per-ring step runs on each loop: Round blends the corners toward a circle by the HTML amount; Shell offsets inward by the wall thickness, and outward around holes. Neighbouring slices are joined loop to loop where the loops match. Where a slice splits or merges (a branch), the slab is built as an extrusion and joined with Manifold. The result is checked watertight.

Later, for body-to-body work: a **contact engine** on real geometry (distance and collision on the meshes with a BVH, not the bounding box the prototype uses) and a **section plane** (Manifold split by a plane, with exact caps).

## Milestones

Ten milestones, one at a time; each ends with the owner's OK from the phone. The first (K0 to K2) proves the whole chain on one effect, Twist, before the rest are ported.

1. **K0 Groundwork.** Reference HTML, the 44 videos and the recording scripts in the repo; module skeletons `:sky` and `native/skycore` with JNI; the Sky mode switch hides and restores the UI; the build is green. Done when: on the phone, Sky on shows the bare canvas with its axes and the x/y/z triad, Sky off brings the UI back.
2. **K1 Letters and touch.** Touch layer, held-finger anchor (250 ms), letter recogniser (templates, structural H/T/F and Ex), recognition 1 s after the last stroke or on lifting the anchor, ink and flash, keyboard letters on the emulator. Done when: the synthetic set passes 20/20 per letter and the owner's recorded strokes pass.
3. **K2 Twist end to end.** Axis and frame, refinement, the per-vertex deformer, live shader preview, the Sky feature node, undo, `.ss` save and load. Done when: column golden vs HTML within 0.1 mm, twist on the four non-column test bodies passes the property tests, recording matches video 04.
4. **K3 The other deformers.** Spin, Bulge/Bend, Neck, Bend from a point, Taper, Stretch, Wave, top view (T). Videos 02, 03, 05 to 08, 14, 19.
5. **K4 Slicer effects.** The slicer, then Round, Shell, Hole (Q) and Emboss (I). Videos 09, 10, 17, 18.
6. **K5 Body commands.** Copy (C), Array, Mirror (M then R), Polar array (A), Slice, Measure (D), Undo and Redo gestures, Fit (F), Help (H). Videos 11 to 16, 20, 21.
7. **K6 Sketch commands.** Rectangle (R), Circle (O), Square (4), Hexagon (6), Polyline (P then L), axis line (L), Extrude (Ex), Revolve and Helical, 2D copy and mirror, Sweep (W then L), Loft (Y), Save (S), Open (G), STL (P). Videos 22 to 34.
8. **K7 Contact.** Solid contact and sticking, sliding on a face, round the corners, onto the top and under the bottom, Move (M then V: a drag parallel to an axis moves along it, the up axis lifts in steps of 0.01, any other drag moves freely on the level plane), Delete (X), Lock, Group, on real geometry. Videos 35, 36, 40, 42, 44, 45.
9. **K8 Interaction tools.** Push to cut, Hinge, Bridge, Follow path, Section view. Videos 37, 38, 39, 41, 43.
10. **K9 Acceptance.** All 45 videos replayed on the phone; deforming stays live at 30 fps or more on a mid-range phone for a 50,000-triangle body; open → save gives the same data; everything not checked on a device is listed under NOT VERIFIED.

## Feature map

Every feature in the 44 videos has a milestone and an engine; the video is its acceptance reference.

| Video | Feature | Milestone | Engine in `skycore` |
| --- | --- | --- | --- |
| 01 | Box, orbit, Fit | K0 | Mode switch, viewport |
| 02 | Spin | K3 | Deformer |
| 03 | Bulge / Bend | K3 | Deformer |
| 04 | Twist | K2 | Deformer (first, end to end) |
| 05 | Neck | K3 | Deformer |
| 06 | Bend from a point | K3 | Deformer |
| 07 | Taper | K3 | Deformer |
| 08 | Stretch | K3 | Deformer |
| 09 | Round | K4 | Slicer |
| 10 | Shell | K4 | Slicer + CrossSection offset |
| 11 | Array | K5 | Body copies |
| 12 | Slice | K5 | Manifold split |
| 13 | Copy (C) | K5 | Body copies |
| 14 | Top view (T) | K3 | Viewport |
| 15 | Mirror (M then R) | K5 | Body copies |
| 16 | Polar array (A) | K5 | Body copies |
| 17 | Hole (Q) | K4 | Slicer + Manifold |
| 18 | Emboss (I) | K4 | Slicer |
| 19 | Wave | K3 | Deformer |
| 20 | Measure (D) | K5 | Picking |
| 21 | Undo / Redo | K5 | Editor undo |
| 22 | Rectangle (R) | K6 | Sketch |
| 23 | Extrude (Ex) | K6 | Sketch → body (sets the axis) |
| 24 | Revolve | K6 | Sketch → body |
| 25 | Helical | K6 | Sketch → body |
| 26 | 2D copy | K6 | Sketch |
| 27 | 2D mirror | K6 | Sketch |
| 28 | Sweep (W then L) | K6 | Sketch → body |
| 29 | Loft (Y) | K6 | Sketch → body |
| 30 | Save (S), Open (G), STL (P) | K6 | `.ss` and STL |
| 31 | Circle (O) | K6 | Sketch |
| 32 | Polyline (P then L) | K6 | Sketch |
| 33 | Hexagon (6) | K6 | Sketch |
| 34 | Square (4) | K6 | Sketch |
| 35 | Contact, slide, corners, top | K7 | Contact engine |
| 36 | Under the bottom end | K7 | Contact engine |
| 37 | Push to cut | K8 | Contact + Manifold |
| 38 | Hinge | K8 | Contact edge + rotation |
| 39 | Bridge | K8 | Contact + new body |
| 40 | Delete (X) | K7 | Picking + history |
| 41 | Follow path | K8 | Path on faces |
| 42 | Lock | K7 | Body flag |
| 43 | Section view | K8 | Section plane |
| 44 | Group | K7 | Body set |
| 45 | Move (M then V): axis, level plane, lift | K7 | Picking + contact engine |

**AI agents drive Sky.** The on-phone AI assistant (Gemma 4B) can give Sky its commands through agents: one agent for a single task, or several agents working at once, each on its own task, as in the agents video. The owner sets the number of agents and each agent's task. Every agent action goes through the same Sky commands and is recorded in SolidSketch's history with undo and redo.

## Risks and open items

The biggest risks are letters on a real phone and slicing bodies that are not columns; K1 and K4 are where they show up first.

| Risk | Effect | Fallback |
| --- | --- | --- |
| Letters never tested on a phone | Wrong commands, frustration | Owner records strokes in K1; tune templates before K2 |
| Slicing a branched or holed body | Gaps or a non-watertight result | Slab extrusion + Manifold join; refuse the effect with a flash if the result is not watertight |
| Deformed B-rep becomes a mesh | Later fillet or STEP on that body is limited | The Sky node keeps the parameters; the body re-evaluates from its earlier features |
| Contact on real geometry is slower than the prototype's boxes | Lag while sliding | BVH per body; bounding box while the finger moves, exact contact on release |
| Live preview on large bodies | Under 30 fps | Shader preview; a lighter mesh during the gesture |

Open items for the owner:

- [ ] Decided: Sky is M10 in the main native plan.
- [ ] Decided: Z then A (Axis) on a body moves its axis to the next direction (x, y, z). Z alone stays Reset and waits briefly for a second letter, the way P waits for L.
- [ ] Decided: every Sky change is a step in SolidSketch's own history, with the same undo and redo, and it stays editable after Sky mode is turned off.
- [ ] Decided: no new library. 2D offsets use Manifold's CrossSection (check before K4 that SolidSketch's Manifold build has it enabled); nothing new for `docs/LICENSES.md`.

## Delivery rules

A milestone is done only after the owner's OK from the phone; Claude Code delivers everything for it in one message.

1. **Before coding:** list the videos and HTML functions the milestone ports (for example `rings()` and the twist handler for K2), and record each in `docs/sky/LIVE-FUNCTIONS.md`.
2. **Tests:** golden tests against the HTML (0.1 mm on columns), property tests on the four non-column bodies, and the full test suite green.
3. **One message per milestone:** the APK (unzipped, as a file), an emulator recording of each feature's gesture (30–60 s, orbiting front, end, top and 3D), a picture of the app frame beside the HTML video frame, and a short note of what changed.
4. **Not verified:** everything not checked on a device (touch feel, letter recognition, frame rate) is listed under NOT VERIFIED and never claimed to work.
5. **Progress:** `docs/sky/PROGRESS.md` gets a ✓ for the milestone only after the owner's OK.

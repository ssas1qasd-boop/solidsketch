# M9-A: web v27 vs APK, gap report (2026-11-24)

Method: `docs/FEATURES.md` checked item by item against `reference/solidsketch_v27.html` by grep only (102 `chip('…')` labels,
the ⋮ menu buttons, 114 `toast('…')` texts) and against the string literals of `app/src/debug/.../*.kt`. No APK code was changed
for this report. Rule (owner, 2026-11-24): the comparison only **adds**; nothing that is in the APK is removed, locked or changed.

Pictures: `docs/m9-gaps/web-*.jpg` = the web build in headless Chromium (412 × 915, 2×). The licence gate stays in the file; for the
screenshots only, the harness puts an offline licence record in localStorage and blocks the licence server, so the gate starts the app
on its 7-day offline grace (no key, no file change). `docs/m9-gaps/apk-*.png` = the APK on the emulator (plan `m9a` of
`scripts/emulator_check.sh`). One picture often covers several items (a whole panel); the item says which. Video:
`web-arc-trim.mp4` (Line Type → Arc, then Trim).

## 1. Missing in the APK

| # | Item | Web v27 (line) | Importance | Proposed implementation | Risk to existing APK features | Pictures |
|---|---|---|---|---|---|---|
| 1 | **Arc (3-point)** in the Line tool: tap start, end, a point on the curve; toast "Arc added · tap the next start point, or Done" | 11993, `startArc` | High | sscore sketch: arc segment stored as a polyline with an arc tag (the web keeps 3 points), snapping to its ends; region finder already takes polylines | Low: new segment kind; .ss read/write must carry it (web format has it) | web-sketch-panel, web-arc-trim.mp4 / apk-sketch-panel |
| 2 | **Trim**: tap the piece of a line to cut it back to the nearest crossings | 11993, `startTrim` | High | sscore: split a segment at its intersections, remove the tapped piece (one undo step) | Low | web-sketch-panel, web-arc-trim.mp4 / apk-sketch-panel |
| 3 | **Line Type ▾** (Automatic / Line / Arc) | 12851 | Low (only a switch for 1) | Chip row in the sketch panel | None | web-line-type / apk-sketch-panel |
| 4 | **Symmetry** constraint (pick 2 points/lines and the symmetry line; "Symmetry constraint applied") | 12846, 12852 | Medium | Kotlin constraint like H/V (5.8): moves the second item to the mirror image | Low: H/V code shared, tested by its JVM tests | web-symmetry / apk-sketch-panel |
| 5 | **Lock** a point or a line ("Locked point", "That end is locked") | 12852, `x24Lock` | Medium | Flag per sketch point; Edit sketch drags refuse locked points | Medium: touches Edit sketch drag code (5.6) | web-sketch-panel / apk-sketch-panel |
| 6 | **Mirror (sketch lines)**: ① select lines ② Select mirror line, Keep Originals On/Off, Done | 12844 | Medium | Mirror sketch segments about a picked line | Low | web-mirror-sketch / apk-sketch-panel |
| 7 | **Offset Edge**: offset a sketch or face outline, negative inside / positive outside, Apply adds the outline | 11971 | Medium | Polygon offset in sscore (own code for line/arc outlines; or Clipper2, BSL-1.0, a new dependency: Manifold's `CrossSection` needs it and is not built today) | Low | web-offset-edge / apk-face-more |
| 8 | **Reference image** on the sketch plane: Image, size, move, opacity, Hide / Remove image | 11878 | Low | Textured quad in the renderer + a picker | Low: renderer gets one more draw call | web-image / apk-sketch-panel |
| 9 | **Sweep**: Make profile + Make path (Whole path), profile travels along the edges, Sharp / Round corners | 11881, 11888, 12053, 12062 | High | sscore: sweep a closed polygon along a polyline (mitred, or arcs for Round) into a Manifold mesh | Low: new tool; Make profile/path are new sketch states | web-sweep-loft / apk-sketch-panel |
| 10 | **Loft** through 2+ profiles in order, Smooth / Straight | 12063, 12070 | High | sscore: resample profiles to the same count, ruled or Catmull-Rom skin, capped | Low | web-sweep-loft / apk-sketch-panel |
| 11 | **Offset Face** (several faces, distance, Apply) | 12115 | Medium | Move the picked faces along their normals (the face move of 6.6 with distance per face) | Medium: shares the 6.6 face-move code | web-offset-face / apk-face-more |
| 12 | **Scale face** (Uniform / Non-uniform %, green preview) | 12115, 11924 | Medium | Scale the face loop about its centre, walls follow (like the taper of push/pull) | Medium: same code path as tilt/taper | web-scale-face / apk-face-more |
| 13 | **Scale body** (Uniform / Non-uniform, knob, green pivot, Pivot → centre, Copy) | 12126, 12131 | Medium | Transform matrix on the body (Move/Rotate gizmo has the pivot already) | Low | web-scale / apk-body-panel |
| 14 | **Pattern** (Axis X / Y / Z, count, spacing; circular) | 12131 | High | Copies of the body transformed, united (Manifold) or kept as bodies | Low | web-pattern / apk-body-panel |
| 15 | **Rotate axis** (Axis X / Y / Z, Angle °) | 12131, 11899 | Low | Rotation about a world axis through the body centre (exists inside Move/Rotate) | None | web-rotate-axis / apk-body-panel |
| 16 | **Split** (Across X / Y / Z, Position %) | 12131, 11900 | Medium | Two `ss_mesh_trim_plane` calls (Section View already has it) → two bodies | Low | web-split / apk-body-panel |
| 17 | **Material** (Default, Chrome, Brushed steel, Gold, Matte black, Red plastic, White plastic) | 12131, 11901 | Low | Per-body colour + specular in the shader; saved in .ss as the web does | Low: shader change, all views | web-material / apk-body-panel |
| 18 | **Project** (Imprinted Body Edges / Sketches onto a face) + Remove imprint | 12446, 12466 | Low | Project sketch loops onto a flat or cylindrical face; imprint = face split | Medium: face split touches face ids | web-project / apk-face-more (the APK chip says "not in the app yet") |
| 19 | **History: edit a step + Rebuild** (Shell, Offset Face, Fillet/Chamfer, Pattern, Rotate axis, Split, Material; "A later step cannot be replayed yet…") | 11902 | High | Store each editable step's parameters; Rebuild = replay from that step on the stored inputs | Medium: History / Undo store (6.x) | web-history, web-history-edit / apk-history |
| 20 | **DXF import**: Import DXF / DWG…, Paste DXF text…, then Fit to 20 / 1 : 1 / mm → cm (0.1), Centred, Add to body / Cut into body, Use as sketch | 11862–11868 | Medium | DXF only (LINE, LWPOLYLINE, ARC, CIRCLE) parsed in Kotlin → sketch | **Licence: the web's DWG reader is LibreDWG (GPL-3)**; DWG left out unless the owner decides | web-import-dxf, web-paste-dxf / apk-menu |
| 21 | **Export DXF drawing (zip)** (top-view outlines + edges + sketch) | menu `m-export-dxf` | Low | Write DXF R12 text from the outlines; zip like the STL export | None | web-menu / apk-menu |
| 22 | **Gestures & help** dialog | menu `m-help` | Low | Dialog with the gesture list (APK wording) | None | web-gestures-help / apk-menu |
| 23 | **Keep sketch when leaving: on/off** (menu; "Lines kept · sketches are now kept…") | menu `m-keepsketch` | Low | Menu switch around the 6.5 kept-sketch rule (today always on) | Low | web-menu / apk-menu |
| 24 | Exact engine (beta) on/off (menu) | menu `m-exact` | — (not needed) | Not proposed: the APK has Manifold + OCCT always on | — | web-menu |

## 2. Different in look or behaviour (both have it)

| # | Item | Web v27 | APK | Pictures |
|---|---|---|---|---|
| D1 | Fillet **Auto** stroke rule | fillet when the stroke bends more than max(10 px, 0.15 × chord); 3 points, chord ≥ 12 px | chamfer when the bend is under 0.12 × chord; 4 points, chord > 30 dp (details: FEATURES.md, last section) | — (a drag) |
| D2 | **Grid snap** | chip in the bottom tool row | ⋮ menu item "Grid snap: on/off" | web-menu / apk-menu |
| D3 | **Extrude mode** after an extrude | v27 resets "New body" after each extrude | keeps the chosen mode (owner 2026-10-20, already decided) | — |
| D4 | **⋮ menu** contents | Open, Save, Import DXF/DWG, Paste DXF, Export STL+OBJ, Export DXF, Exact engine, Reset view, Gestures & help, Keep sketch, Auto view turn, Clear all | Save, Open, Export STL+OBJ, **Export STEP…**, Reset view, Grid snap, Auto view turn, Clear all (order differs) | web-menu / apk-menu |
| D5 | **Project** chip | opens the Project panel | toast "Project is not in the app yet" | web-project / apk-face-more |

Checked and now equal (were different on 2026-11-17): body status line "1 body · area mm² · volume mm³", typed line angle (ANGLE),
Boolean panel with Keep Originals, Section View, Polygon, Revolve.

## 3. APK-only (protected: stays exactly as it is)
STEP export (with the 5,000-triangle warning and Cancel), Cancel on the busy pill for Fillet / Shell / STEP, free orbit (quaternion,
no pitch stop), Change view (7 directions + orthographic sides), the grid plane button (TOP / FRONT / SIDE), the History icon button,
Boolean with Keep Originals (APK behaviour kept as built), helical Revolve (thread), Section View, the Items panel, Lattice deform
(FFD), Grid snap in the menu, the debug-only DBG row and benchmark. Any M9 change must leave these and their tests passing.

## 4. Conflicts to ask about
None found where a web feature would have to replace an APK one. Close to it: D2 (Grid snap place) and D4 (menu order): the proposal
keeps the APK's places and only adds the missing items (the web's chip row is not copied over the menu item).

## 5. Decision table (owner fills the last column)

| # | Item | Importance | Decision (موافق / مرفوض / بعدين) |
|---|---|---|---|
| 1 | Arc | High | موافق |
| 2 | Trim | High | موافق |
| 3 | Line Type ▾ | Low | موافق |
| 4 | Symmetry | Medium | موافق |
| 5 | Lock | Medium | موافق |
| 6 | Mirror sketch lines | Medium | موافق |
| 7 | Offset Edge | Medium | موافق |
| 8 | Reference image | Low | موافق |
| 9 | Sweep (Round / Sharp) | High | موافق |
| 10 | Loft (Smooth / Straight) | High | موافق |
| 11 | Offset Face | Medium | موافق |
| 12 | Scale face | Medium | موافق |
| 13 | Scale body | Medium | موافق |
| 14 | Pattern | High | موافق |
| 15 | Rotate axis | Low | موافق |
| 16 | Split | Medium | موافق |
| 17 | Material | Low | موافق |
| 18 | Project + Remove imprint | Low | موافق |
| 19 | History edit + Rebuild | High | موافق |
| 20 | DXF import (DXF only; DWG = GPL-3 question) | Medium | موافق |
| 21 | Export DXF drawing | Low | موافق |
| 22 | Gestures & help | Low | موافق |
| 23 | Keep sketch when leaving | Low | موافق |
| 24 | Exact engine toggle (not proposed) | — | مرفوض |
| D1 | Auto stroke rule: web's or keep APK's | — | موافق: web rule |
| D2 | Grid snap: keep in menu (proposed) | — | keep in menu |
| D5 | Project chip (follows item 18) | — | with item 18 |

**Owner's decision (2026-11-24):** items 1–23 approved, order: high (1, 2, 9, 10, 14, 19), then medium, then low. 20 = DXF only
(LINE, LWPOLYLINE, ARC, CIRCLE) + Paste DXF, no DWG (GPL-3). 7 = own code, no Clipper2 unless very hard (ask first). 24 rejected.
D1 take the web's Auto rule. D2 Grid snap stays in the menu. D3 Extrude mode stays (2026-10-20). D4 add the missing menu items only,
keep the order. D5 Project chip works with item 18.

## M9-D result (2026-11-24): the crankshaft in 27 steps
Host test `crankshaft in 27 steps (M9-D)` (sscore/src/crank27.inc, scripts/host_tests.sh): 25 logged steps + Save + Open; one closed
body, **1,112,463.164 mm³ vs the web build's 1,112,579.052 (−0.010 %)**. The sizes come from the web build's own crankshaft.ss
(the video has no numbers): journals Ø50, pins Ø42 (stroke 30, throws 0/180/180/0), webs 12 (Arc R50 + Arc R25 + 2 lines), nose
revolved from the kept sketch, flange Ø100 x 14, Fillet R2.5 on 18 edges (as in the video), Chamfer 1, 6 holes Ø6.8 on PCD 75 +
4 oil holes Ø5 at 22.5° (the 10 tool bodies), bore Ø22 x 12, nose hole Ø8.5 x 20, keyway 8. The app's writer saves it as
`tests/models/crankshaft-27steps.ss` (JVM Crank27SsTest: read back, same volume); the web build opens it (scripts/web_open_ss.js:
1 body, 1,112,462.867 mm³, `docs/m9-gaps/web-opens-crankshaft-27steps.jpg`); the app opens the web's crankshaft.ss (emulator).
Known difference: on the curved root edges the app's Fillet R2.5 meets the web face at r + 1.93; the web build's file shows r + 1.6.
The volume agrees; the fillet shape on a curved edge does not quite (to look at after M9).

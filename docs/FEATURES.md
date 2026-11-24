# SolidSketch web build v25 + v27: feature inventory

Source: `reference/solidsketch_v25.html` (15,268,239 bytes). Found by grep over the help table
(`<table>` in the "How to model" dialog, around line 290-350) and the UI chip labels
(`chip('…')` calls, the `TOOLS` array at about line 11321). This is the parity checklist for milestone 9.
**Updated 2026-10-26 for v27** (`reference/solidsketch_v27.html`, 15,308,128 bytes, the normal file with the
license gate; gate script byte-identical to v25, no DEV marker, same 7 parked `text/x-locked` scripts). The v27 additions
are in the section "New in v27" at the end; everything above is unchanged from v25 except the milestone column.
Status column: `web` = present in the web build; native status gets filled in as milestones land.

## Product
| Feature | Notes | Native milestone |
|---|---|---|
| License gate (Lemon Squeezy) | `<script id="ss-license-gate">`, line 79. Other scripts parked as `text/x-locked` (12 occurrences) until unlocked. localStorage keys `ss_license_v1`, `ss_device_v1` | LicenseManager.kt (with Compose UI) |
| Help dialog "How to model" | gesture and tool reference table | 9 |
| Items list (◫) | every sketch plane, profile, body; show/hide eye; tap to select | 6 (step 6.7; owner 2026-10-27: nothing of M6 postponed; profiles appear with Sweep/Loft, 9) |
| Status line | selection size: face area (radius/diameter for round faces), body surface area and volume | 6 |

## Main tools (`TOOLS` array)
Select, Move/Rotate, Line, Polyline, Rectangle, Circle, Edit sketch, Box, Cylinder, Sphere.

## View and input
| Feature | Notes | Milestone |
|---|---|---|
| Orbit (1 finger), pan/pinch (2 fingers) | zoom unlimited | 3 |
| Infinite adaptive grid | 0.001 … 1,000,000 units, re-spaces with zoom | 5 |
| Finger: draw / orbit chip | stylus always draws | 5 |
| Highlight on press | face, edge, profile/path, sketch line/shape/centre | 6 (step 6.2; profile/path with Sweep/Loft, 9; kept sketch with 6.5) |
| Reset view, Zoom to body, View plane | | 3/6 |
| Type a value | tap any number label to type an exact value | 5 |
| Undo / Redo | every step is one entry; buttons, Ctrl+Z/Y, three-finger swipe | 6 |

## Sketching
| Feature | Notes | Milestone |
|---|---|---|
| Sketch planes | Top / Front / Side, face as plane, Offset plane, Change plane | 5 (face, offset plane: 5.7) |
| Line | drag or tap-tap; live length, typed exact length | 5 |
| Polyline | per-segment length, tap first point to close | 5 |
| Rectangle | | 5 |
| Circle | centre + rim, typed radius "R …" | 5 |
| Arc (3-point) | in Line tool | 5/9 |
| ⬡ Polygon | | 9 |
| Trim | cut back to nearest crossings | 9 |
| Mirror (sketch) | Select mirror line | 9 |
| Edit sketch | drag line/corner, rectangle stays rectangle, delete line/shape/point | 5 |
| Snapping | endpoints, midpoints, intersections, face edges; grid snap last | 5 |
| Constraints chips | Horizontal, Vertical, Equal distance, Symmetry, Lock, Distance + angle, Two distances | H/V done in 5.8 (`docs/M5-PARITY.md`) / rest 9 |
| Offset Edge | offset sketch outline / face outline | 9 |
| Splitting a face | lines across a face make regions | 5.7 |
| Reference image | Image, size, move, opacity, Remove image | 9 |
| Move/Rotate a sketch | | 6 |
| mm → cm (0.1), Fit to 20 | import scale helpers | 9 |

## Solids
| Feature | Notes | Milestone |
|---|---|---|
| Box, Cylinder, Sphere primitives | | 3 |
| Extrude (gizmo) | live drag, 0.1 snap, add/cut/new body, push through body, taper ±60° | 5 |
| Extrude all | | 5 |
| Push/pull face, Extrude face, Stretch body | flat face selected: blue double arrow (push/pull, 0.1 mm), tilt handle on the rim arc (whole degrees, -60..60, web draftMatrix: the face scales about its centre so the walls lean from their base), Stretch body / Extrude face chips, Push/Pull distance slider + Apply; one undo step per session; live preview coarse, release full | done 2026-11-16 (sscore ss_mesh_draft_matrix + ss_mesh_extrude_face, 6 host tests); Extrude face without tilt |
| Revolve (vertical axis or a line, angle) | | 9 |
| Sweep (Make path + Make profile) | | 9 |
| Loft (profiles) | | 9 |
| Booleans: Union, Subtract, Intersect (many bodies, keep originals) | CGAL in native | 3 |
| Move/Rotate body, face, hole; gizmo pivot snapping; Copy | | 6 (body 6.3, face and hole 6.6) |
| Translate (point to point), Copy | | 6 |
| Scale (uniform / non-uniform, pivot), Scale face | | 9 |
| Mirror body, Duplicate | | 6 (step 6.4; owner 2026-10-27) |
| Pattern (linear along X/Y/Z; Circular chip present) | | 9 |
| Rotate axis | | 9 |
| Split (plane across X/Y/Z) | | 9 |
| Shell | web: exact only on convex bodies | 8 (OCCT) |
| Fillet / Chamfer (Auto, Circular, Conic; chamfer Equal / Two distances / Distance + angle) | | 8 (done 8.2, on Manifold; see docs/M8-PARITY.md). Round / Sharp are Sweep chips, Smooth is Loft (9) |
| Offset Face (multiple faces, cylinder radius) | | 9 |
| Project (Imprinted Body Edges / Sketches), Remove imprint | | 9 |
| Material (Chrome, Brushed steel, Gold, Matte black, Red, White plastic, Default) | | 9 |
| History: Edit a step + Rebuild | Shell, Offset Face, Fillet/Chamfer, Pattern, Rotate axis, Split, Material | 9 |
| Delete body/line/shape | | 6 |
| Exact engine (beta) toggle | OpenCascade WASM in web | replaced by CGAL/OCCT |

## Files
| Feature | Notes | Milestone |
|---|---|---|
| Autosave | localStorage `solidsketch.doc` (skipped above 4 MB) | 7 |
| Save / Open model (.ss) | new in v27, see below | 7 |
| Export STL + OBJ (zip) | binary STL header "SolidSketch Web binary STL" | 7 (binary STL) |
| Export DXF drawing (zip) | top-view outlines + edges + current sketch | 9 |
| Import DXF / DWG | LibreDWG WASM for DWG (check license: GPL-3) | 9 |
| Paste DXF text | for phones where the picker is blocked | 9 |
| STEP import/export | **not in web build**; new in native via OCCT | 8 |

## Engines in the web build
three.js (MIT), Manifold (Apache-2.0), OpenCascade.js (LGPL-2.1 with exception), LibreDWG (GPL-3).

## New in v27 (owner review `docs/V27-ADDITIONS.md`, checked by grep in the gated v27 file)
| Feature | v27 behaviour | Native milestone |
|---|---|---|
| Save / Open model (.ss) | Menu (⋮) "Save model as .ss…" / "Open model (.ss)…", Ctrl+S / Ctrl+O, drop a file. Header `{format: 'solidsketch', version: 1, app: 'SolidSketch Web', unit, name, savedAt, doc}`, gzipped; plain JSON also opens; newer versions refused | 7 (same format, both ways) |
| 2D camera button | round "2D" button above the panel while sketching; looks straight at the sketch plane; toast "2D view · <plane>" | 5.7 |
| Auto view turn | picking a plane, a face or an offset plane turns the view face-on; menu "Auto view turn: on/off" (saved) | 5.7 |
| "New body" chip in Extrude | separate tool body even through the part; v27 resets it after each extrude | done (5.5); native keeps the chosen mode (owner 2026-10-20) |
| Exact-engine meshing | `BRepMesh_IncrementalMesh` angle 0.03, triangle budget 150,000 | 8 (OCCT starting values) |
| Face and edge detection | thin slivers along an edge are not split into own faces; edge picking also tests the triangle's box | 6 (5.7 for tapping a face) |
| Crankshaft walkthrough (owner video) | 27 steps, one body, 350 long, Ø110, 1113 cm³ | 9 final parity test |

## Web v27 vs APK: buttons, panels and messages (2026-11-17, bolt/nut M12 task)
Method: `grep -o "chip('…'"`, `toast('…'` and `<button>` in `reference/solidsketch_v27.html` (102 chip labels, 13 menu buttons, ~130 toasts), compared with the string literals in `app/src/debug/.../*.kt`. Bolt column: needed by the M12 bolt + nut scenario (owner videos `bolt.mp4`, `solidsketch_bolt_replay.mp4`, 25 steps). Status: ✅ present · ❌ missing · ≠ different.

### Top bar and ⋮ menu
| Web | APK | Bolt | Note |
|---|---|---|---|
| Title + "N bodies" count | ✅ | | |
| Items ◫, Section View ◧ | ◫ ✅, ◧ ≠ (toast "not in the app yet") | ✔ | web: Section View ON / OFF toasts, X/Y/Z/flip/× bar |
| Undo, Redo, History, 🗑, ⋮ | ✅ | | |
| Status line "1 body · V mm³ · A mm²" | ≠ | ✔ | APK: area before volume, no thousands commas |
| Menu: Save model as .ss…, Open model (.ss)…, Export STL + OBJ (zip), Reset view, Gestures & help, Clear all | ✅ | | |
| Menu: Import DXF / DWG…, Paste DXF text…, Export DXF drawing (zip) | ≠ (Paste DXF only) | | |
| Menu: Exact engine (beta) | ❌ | | M8 decision |

### Sketch panel
| Web chip | APK | Bolt | Note |
|---|---|---|---|
| View plane, Change plane, Edit sketch, Line, Polyline, Rectangle, Circle, Move/Rotate | ✅ | ✔ | |
| Horizontal, Vertical (constraints) | ✅ | ✔ | |
| Undo line, Clear lines, Finish line, Undo point, Close profile, Clear sketch | ✅ | ✔ | |
| ⬡ Polygon (N Sides, Lock center, Done, size label) | ❌ | ✔ | steps 1 and 14 |
| Symmetry | ❌ | ✔ | step 11 ("Symmetry constraint applied") |
| Arc | ❌ | ✔ | panel row only in the videos |
| Trim | ❌ | ✔ | |
| Lock (point / line) | ❌ | | |
| Mirror (sketch: Select mirror line, Keep Originals) | ❌ | ✔ | step 19 ("Mirrored 3 lines") |
| Revolve (X axis / Y axis / Z axis / Vertical axis, Angle, Height, thread note) | ❌ | ✔ | steps 8, 12, 20 |
| Line Type ▾ (Straight/…) | ❌ | | |
| Image, Remove image, 1 : 1, Fit to 20 | ❌ | | |
| Offset Edge | ❌ | | |
| Typed angle on a line (ANGLE keypad) | ≠ | ✔ | APK types length only |
| Extrude, Direction, Extrude all, Cut into body, Add to body, New body | ✅ | ✔ | |
| Use as sketch, Make profile, Make path, Whole path | ❌ | | Loft/Sweep |

### Body / face / edge panels
| Web chip | APK | Bolt | Note |
|---|---|---|---|
| Move/Rotate, Copy, Translate, Delete, Zoom to, Duplicate, Mirror | ✅ | ✔ | |
| Union / Subtract / Intersect (multi-body: red cut, blue kept, Keep Originals: Off/On, Select all, Done, Cancel) | ≠ | ✔ | APK: one other body, no Keep Originals, no Select all |
| Fillet / Chamfer, Auto, Circular, Conic, Equal distance, Two distances, Distance + angle, Deselect all | ✅ | ✔ | |
| Stretch body, Extrude face, Move/Rotate face, Shell, Offset plane, Sketch | ✅ | ✔ | |
| Project (Imprinted Body Edges, Sketches) | ≠ placeholder | | |
| Offset Face, Scale face (Uniform/Non-uniform), Scale, Pivot → centre, Rotate axis | ❌ | | |
| Material, Pattern, Split, Loft, Sweep, Rebuild, Remove imprint | ❌ | | |
| Smooth / Sharp / Round / Default / Automatic (mesh tools) | ❌ | | |
| mm → cm (0.1) (import scale) | ❌ | | |

### Items list (◫)
| Web | APK | Bolt | Note |
|---|---|---|---|
| Sketch rows "Sketch plane 01 · N lines", body rows "Extrusion 1 · solid", eye, trash | ✅ | ✔ | |

### Messages missing in the APK (toasts the scenario shows)
"Section View ON" / "Section View OFF", "Polygon · tap the centre, then a corner", "Symmetry constraint applied", "Mirrored across the green axis", "Tap the line to revolve around", "Revolved around the line", "Right-hand Thread" / "Left-hand Thread", "Subtract N bodies (keep originals)", "Tap at least one body to subtract", "Result is empty", "Tap the piece of a line to cut away", "Arc added · tap the next start point, or Done".

### Status after the bolt task build (2026-11-17)
Done in the APK: multi-body Boolean panel, Revolve (axes, Angle, Height, helix note), Section View, ⬡ Polygon. Still missing for the scenario: Symmetry, sketch Mirror, Arc, Trim, point Lock (Lock center chip only). Look: the new pill, panel and label sizes come from the web CSS (`#x24-sec`, `.x24-pill.big`, chip); not compared on a phone screen yet (no device here).

### Change view (owner 2026-11-17; not in the web build)
| Item | APK | Note |
|---|---|---|
| "VIEW" button, always on screen (any tool) | ✅ | round 52 dp like web #cam-2d; above 2D when that shows |
| Isometric, Top, Front, Right (Side), Back, Left, Bottom | ✅ | menu styled as web #menu (14 px items, 12 px radius) |
| Camera only, eased, free afterwards | ✅ | toast "Viewing from <side>" / "Isometric view"; Change plane still changes the sketch plane |
| Side views flat (orthographic), Isometric perspective | ✅ | orbit returns to perspective; pinch scales the frustum |
| Grid plane button (Top / Front / Side), always on screen | ✅ | grid + axes only; new sketches start on it; toast as web "the grid now lies on it" |
| History button (top bar) | ✅ | vector icon from web #hist SVG; buttons never squeezed |

## Lattice deform (FFD) — owner 2026-11-18, from the 3ds Max FFD tutorial (`ffd_29mb.mp4`, 26 min; looked at through one contact sheet, a frame every 45 s: `docs/ffd-video-sheet.png`)
Not in the web build (grep: no lattice / FFD / deform tool). Panel layout as the native Bend / Shell panels (chips, slider rows, Apply / Cancel).

| In the video | Will do | Will not do (and why) |
|---|---|---|
| FFD 2x2x2, 3x3x3, 4x4x4 box round a selected object | ✅ Box 2x2x2, 3x3x3, 4x4x4 and custom (2..8 a side) | — |
| FFD (cyl) round a cylinder | ✅ Cylinder: 2 rings (axis, rim) x 8 round x 4 levels; custom levels | user-set rings > 2 (later if wanted) |
| Sub-object "Control Points": pick one or many, move them | ✅ tap a point, box select (frame), Select all; move / rotate with the Move/Rotate gizmo; Scale % of the selection about its centre | — |
| Interpolation inside the lattice | ✅ Bernstein (degree = points - 1; 4x4x4 is cubic); cylinder round: periodic cubic B-spline | Max's "All vertices / Only in volume", falloff, tension / continuity |
| Dense mesh first (box with many segments) | ✅ refine long edges on Manifold (flat, no shape change), cap 150,000 triangles with a warning | turbosmooth / mesh smoothing |
| Examples: bulge on a box, ball to a drop, waisted vase, sofa arm and cushion | ✅ host tests: refined cube, ball bulge, waisted bottle, sofa cushion | modelling the whole sofa in the test |
| Lattice / Set Volume mode (move the lattice without deforming) | ❌ | the lattice is set from the body's box; Reset puts it back |
| Animating control points | ❌ | no animation in SolidSketch |
| Result stays a live modifier | ❌ | Apply bakes it into a plain mesh body (one undo step); Undo / Redo as every tool |

**Result type:** a plain triangle-mesh body, not B-rep. A STEP export (8.5) of a deformed body is faceted (its triangles), not smooth surfaces.

**Size and phone estimate:** code only (no new library): about 200 lines C++ (`sscore/src/lattice.cpp`), 600 lines Kotlin; APK: estimated under 50 KB, measured +620 KB (m8.4g 78.75 MB → m8.4h 79.39 MB, arm64; most of it Manifold's refine code now linked in). Speed measured on the host (x86 PC): ball 7,680 triangles deformed in about 30 ms, refine of a 40x20x6 box to 1 mm edges 5,700 triangles. A mid-range phone is about 3 to 5 times slower: a 30,000-triangle body about 0.3 to 0.6 s per update, so the preview is worked out on a worker after each drag (not every frame); 150,000 triangles about 2 to 3 s (warned).

## STEP export (step 8.5, 2026-11-22, branch `step-8.5-restart`; the earlier attempt on `ccr-b8a8a78b-vy5ei1` is abandoned)
| Item | APK | Note |
|---|---|---|
| ⋮ menu "Export STEP…" | ✅ | not in the web build v27 (it only announces STEP); follows its export texts |
| Visible bodies only, one solid each, AP214, mm | ✅ | owner's decisions; hidden bodies are left out |
| True surfaces | ✅ planes, cylinders, spheres, cones, tori (8.1 recovery); free-form blends as filling surfaces | |
| Faceted (triangles) | free-form faces the recovery cannot fit: threads, lattice-deformed bodies, other free-form | the toast says how many triangles |
| Progress, no freeze | ✅ worker, body by body, pill "Exporting STEP · body i of n…" | |
| STEP import | ❌ postponed (owner) | |

Host results (`scripts/host_tests_step.sh`):
| Body | Solids written / read | Faces true (of them filling) / faceted (triangles) | Volume mesh → STEP (Δ vs written) | Δ vs true solid | Bounding box | File | ms | Result |
|---|---|---|---|---|---|---|---|---|
| box 20x30x10 | 1 / 1 | 6 (0) / 0 (0) | 6000.000 → 6000.000 (+0.00000 %) | +0.0000 % | 0.00 0.00 0.00 – 20.00 30.00 10.00 | 15.9 KB | 12 | OK · true surfaces |
| cylinder r10 h20 (64-gon mesh) | 1 / 1 | 3 (0) / 0 (0) | 6273.097 → 6283.185 (+0.00000 %) | +0.0000 % | -10.00 -10.00 0.00 – 10.00 10.00 20.00 | 6.3 KB | 8 | OK · true surfaces |
| plate 60x40x5 with 4 holes r3 | 1 / 1 | 10 (0) / 0 (0) | 11435.421 → 11434.513 (-0.00000 %) | -0.0000 % | 0.00 0.00 0.00 – 60.00 40.00 5.00 | 33.0 KB | 51 | OK · true surfaces |
| box 20x20x10, top 4 edges filleted R3 (mesh fillet, 8.2) | 1 / 1 | 10 (4) / 0 (0) | 3855.450 → 3855.844 (+0.00000 %) | — | -0.00 -0.00 0.00 – 20.00 20.00 10.00 | 36.9 KB | 1109 | OK · true + filling surfaces, no triangles |
| box 20x30x10 shelled 1 mm, top open (8.4) | 1 / 1 | 11 (0) / 0 (0) | 1464.000 → 1464.000 (+0.00000 %) | +0.0000 % | 0.00 0.00 0.00 – 20.00 30.00 10.00 | 30.2 KB | 13 | OK · true surfaces |
| bolt + nut M12 (tests/models/bolt-m12.ss, 2 bodies) | 2 / 2 | 17 (0) / 12 (37943) | 12254.087 → 12254.087 (-0.00000 %) | — | -10.97 -9.50 -8.00 – 10.97 9.50 80.00 | 96105.6 KB | 51272 | OK · partly faceted (triangles) |
| crankshaft (tests/models/crankshaft.ss) | 1 / 1 | 144 (10) / 0 (0) | 1112579.052 → 1113091.589 (-0.00227 %) | — | -193.00 -50.00 5.00 – 157.00 50.00 115.00 | 3517.0 KB | 13925 | OK · true + filling surfaces, no triangles |

## Differences noted, not changed (owner: write them down, change nothing)
- **Fillet Auto: fillet or chamfer from the size stroke (M8 gap 6, 2026-11-24).** Web v27 `classifyStroke` (reference/solidsketch_v27.html
  line 9550): needs 3 points or more and a chord of 12 px or more; **fillet** when the largest distance of the stroke from its chord
  is over max(10 px, 0.15 × chord), else **chamfer**. APK `filRelease` (EditorActivity.kt): needs 4 points or more and a chord over
  30 dp; **chamfer** when that distance is under 0.12 × chord, else fillet (no 10 px floor). So a short stroke (chord 12 to 30) keeps
  the last choice in the APK but decides in the web, and a stroke bent by 12 to 15 % of its chord (or by less than 10 px) is a fillet in
  the APK and a chamfer in the web. Both start as Fillet and keep the last choice when the stroke is too short. **Owner's decision D1
  (2026-11-24): the APK now uses the web's rule (`FilletRules.classifyStroke`).**

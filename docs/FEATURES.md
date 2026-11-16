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
| Fillet / Chamfer (Auto, Conic, Round/Sharp/Smooth) | | 8 (OCCT) |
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

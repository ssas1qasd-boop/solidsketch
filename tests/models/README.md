# Geometry test corpus

The cases are in `sscore/src/tests.cpp` and run through the public C API, on the phone (debug build: the self-test
dialog at app start, each case on its own thread with a 20 s timeout) and on the PC (`bash scripts/host_tests.sh`,
portable clang from `scripts/fetch_host_toolchain.sh`, same flags as Android, 30 s timeout per case).

Every result must be a closed solid (or empty) and match the expected volume: **exactly** for boxes (exact kernel),
within a relative tolerance for round shapes (their vertices come from cos/sin in double precision).

| # | Case | Bodies (box = min corner + size; cyl = base centre, r, h, segments; sphere = centre, r, segments x rings) | Expected volume | Check |
|---|---|---|---|---|
| 1 | box 2x2x2 | box(0,0,0, 2,2,2) | 8 | exact |
| 2 | cylinder r1 h2 n64 | cyl(0,0,0, 1, 2, 64) | 32·sin(2π/64)·2 = 6.2731... | 1e-9 rel |
| 3 | sphere r1 48x24 | sphere(0,0,0, 1, 48x24) | < 4/3·π, within 2 % | 2 % rel |
| 4 | union overlap | box(0,0,0,2,2,2) ∪ box(1,1,1,2,2,2) | 15 | exact |
| 5 | union coplanar | box(0,0,0,2,2,2) ∪ box(1,0,0,2,2,2) (shared coplanar faces) | 12 | exact |
| 6 | subtract corner | box(0,0,0,2,2,2) − box(1,1,1,2,2,2) | 7 | exact |
| 7 | intersect corner | box(0,0,0,2,2,2) ∩ box(1,1,1,2,2,2) | 1 | exact |
| 8 | subtract through | box(0,0,0,2,2,2) − box(0.5,0.5,-1,1,1,4) | 6 | exact |
| 9 | subtract coplanar half | box(0,0,0,2,2,2) − box(0,0,0,1,2,2) (5 coplanar faces) | 4 | exact |
| 10 | union identical | box ∪ the same box | 8 | exact |
| 11 | subtract identical | box − the same box | 0 (empty) | exact |
| 12 | union touching faces | box(0,0,0,1,1,1) ∪ box(1,0,0,1,1,1) | 2 | exact |
| 12a | union edge-touching (Nef) | box(0,0,0,1,1,1) ∪ box(1,1,0,1,1,1) (non-manifold edge) | 2 | exact |
| 12b | union corner-touching (Nef) | box(0,0,0,1,1,1) ∪ box(1,1,1,1,1,1) (non-manifold vertex) | 2 | exact |
| 13 | box − cylinder | box(-1,-1,-1,2,2,2) − cyl(0,0,-2, 0.5, 4, 64) | 8 − 2·prism(0.5, 64) | 1e-9 rel |
| 14 | box & sphere (inside) | box(-1,-1,-1,2,2,2) ∩ sphere(0,0,0, 2, 48x24) | 8 | exact |
| 15 | sphere − box | sphere(0,0,0, 2, 48x24) − box(-1,-1,-1,2,2,2) | V(sphere) − 8 | 1e-9 rel |
| 16 | identity A−C + A∩C | A = case 4, C = cyl(1.5,1,-1, 0.8, 5, 48) | V(A) = 15 | 1e-9 rel |
| 17 | identity A∪C + A∩C | same A, C | V(A) + V(C) | 1e-9 rel |
| 17a | viewer box/cylinder 3 ops | box(-1,-1,-1,2,2,2) with cyl(0.3,0.3,-1.6, 0.7, 3.2, 64): side touches x=1 and y=1 (subtract needs the Nef fallback) | V(A−B)+V(A∩B)=8 and V(A∪B)+V(A∩B)=8+V(B) | 1e-9 rel |
| 17b | viewer box/sphere 3 ops | same box with sphere(0.7,0.7,0.7, 0.95, 64x32) | same identities | 1e-9 rel |
| 18 | plate minus 9 holes | box(0,0,0,10,10,2) − 9 × cyl(r 1, 32), one at a time | 200 − 9·2·prism(1, 32) | 1e-9 rel |

prism(r, n) = n/2 · r² · sin(2π/n) (area of the n-gon that `ss_cylinder` builds).

### Sketch cases (milestone 5; no bodies, checks only)
| Case | What it checks |
|---|---|
| sketch: lines keep their ids (5.2) | ids, shapes, set / remove / clear |
| sketch: grid snap step and rounding (5.2) | 0.5 mm grid, finer when zoomed in, no float dust |
| sketch: snap order like the web build (5.2) | origin, endpoints, chain start, horizontal / vertical, grid |
| sketch: typed lengths (5.2) | "25", "25,5", ".5", "12MM"; refuses 0, negatives, exponents |
| sketch: rectangles and circles keep their ids (5.3) | rectangle = 4 lines of one shape in the web corner order; no rectangle without width or height; circles exact, one id space with lines |
| sketch: midpoints, centres, intersections, edges (5.3) | midpoint (25,0); line/line (40,0); centre; quadrant (65,0); line/circle (64,3) exact; circle/circle (103,±4) exact; on a line; on a rim; where the stroke meets a line or a circle; chain start beats a midpoint |
| sketch: snapping stays fast (5.3) | 400 lines + 60 circles, 2000 snaps, average under 1 ms (PC: ~6.5 us) |
| sketch: typed circle sizes (5.3) | "20", "D 20", "⌀ 12.5 mm", "Ø8" diameters; "R 10", "r2,5" radii; refuses "R", "R -2", "0", "X 5" |
| sketch: typed rectangle sizes (5.3b) | "40 x 25", "40x25 mm", "40mm X 25mm", "12,5*7.5", "40 × 25" = two sides; "40" = the side tapped; refuses "40 x", "x 25", "40 x 0", "40 x -2", "" |

### Region cases (milestone 5.4; golden sketches with expected count and areas, mm²)
Circles are polygons with `ss_circle_segments(r)` sides here, so circle areas are compared with that polygon (or within
0.3 % of the true circle). Every case also checks: triangles counter-clockwise and adding up to each region's area,
and each region's inside point hits that region.

| Case | Sketch | Expected regions (areas) |
|---|---|---|
| circle sides | r 0.5, 2, 10, 50, 200 | 32..256 sides, facet error < 0.01 mm |
| rectangle | 40 x 25 | 1 (1000), 1 outline of 4 points, hit inside / outside |
| open polyline | 3 lines, not closed | 0 |
| circle in a rectangle | 40 x 30, circle r 10 inside | 1 (1200 − circle) with 1 hole; the circle's centre hits nothing |
| two overlapping rectangles | 4 x 4 and 4 x 4 shifted by (2, 2) | 3 (12, 4, 12) |
| touching side to side / corner to corner | two 10 x 10 | 2 (100, 100) each |
| T-junction | 10 x 10 and 6 x 10 sharing part of a side | 2 (100, 60) |
| nested | 40 x 40, 20 x 20 inside, circle r 5 inside that | 2 (1200, circle) |
| dangling lines | 40 x 25 + spurs outside / inside (with a bend) + loose line | 1 (1000) |
| overlapping rectangles inside a rectangle | 20 x 20 with 5 x 5 and 5 x 5 overlapping inside | 1 (354); the inner faces are holes (web) |
| inner rectangle joined by a line | 20 x 20, 10 x 10 inside, line between them | 2 (300, 100) |
| chord across a circle | r 10, line through the centre past both sides | 2 (half, half) |
| lines from the centre to the rim | r 10, two radii at 0° and 90° | 2 (quarter, three quarters) |
| two overlapping circles | r 10 at (0, 0) and (10, 0) | 3 (circle − lens, lens, circle − lens) |
| circle touching all 4 sides | 20 x 20 square, circle r 10 | 5 (circle, 4 corners of (400 − 100π) / 4) |
| speed | 100 rectangles, 60 circles, 1 line across all circles | 220, under 300 ms (PC ~15 ms) |

### Extrude cases (milestone 5.5; volumes in mm³, closed solids)
| Case | Sketch and extrusion | Expected |
|---|---|---|
| rectangle | 40 x 25 on Top, 0..10 | 10000 |
| plate with a hole | 40 x 30 with circle r 10, 0..5 | (1200 − circle) x 5 |
| cylinder | circle r 10, 0..7 | circle x 7; no solid for 0 height |
| every plane | 10 x 10 on Top, Front, Side: 0..4, −4..0, −2..2 | 400 each; all in front / all behind / half in front of the plane |
| cut through a plate | 40 x 25 x 10 plate minus circle r 5 extruded −1..11 | 10000 − circle x 10 |
| cut exactly as deep | the same circle extruded 0..10 (faces on the plate's planes) | 10000 − circle x 10 |
| pocket | the same circle 0..4 | 10000 − circle x 4 |
| add a boss | plate plus circle r 5 extruded 0..20 | 10000 + circle x 10 |
| edges | box from a rectangle; cylinder from a circle | 12 edges; the two rims only |
| speed | 200 x 200 plate with 40 holes r 6, 0..5 | volume right, under 1 s (PC ~150 ms) |

### Edit sketch cases (milestone 5.6)
| Case | Edit | Expected |
|---|---|---|
| corner drag | 40 x 25 rectangle, corner (40, 25) to (50.04, 30.02) | corner at (50, 30), 1500 mm², still a rectangle |
| corner across | the same corner dragged to (-10, 10) | flipped over, 100 mm², still a rectangle |
| side drag | right side grabbed, finger to (45.03, 99) | side at x = 45 (normal only), 1125 mm² |
| side limit | right side dragged far left | stops just short of the left side, still a rectangle; Cancel puts it back |
| typed length | rectangle bottom typed 60; loose line typed 20 | 60 x 25 rectangle; line keeps its start, the joined line follows |
| point drag | triangle corner (10, 0) to (20.1, 0.1), grid 0.5 | on the grid at (20, 0), area 100 |
| point snap | the corner near another line's end | snaps to that end before the grid |
| merge | the corner dragged onto its neighbour | the line between them is dropped at the end |
| line drag | loose line moved by (0.04, 3.02); then onto its own end | moved by (0, 3), joined line follows; both ends move together |
| circle | centre to (20.2, 0.1) grid 0.5; rim to r 4.04 | centre (20, 0) radius kept; radius 4, centre kept |
| delete point | triangle corner | its 2 lines removed |
| delete hole / outline | rectangle with a circle hole | hole: circle removed (1200 mm²); outline: 4 lines, the circle stays as a region |
| shared side | two squares side by side, delete the left one | 3 lines removed, the right square stays closed |

### Step 5.8 cases (Horizontal / Vertical, cut preview, test part)
| Case | Input | Expected |
|---|---|---|
| Horizontal | line (0,0)-(10,1), joined line at (10,1) | (0,0)-(√101,0), joined line follows; again: already horizontal |
| Vertical | the same line; line (20,0)-(17,-4) | (0,0)-(0,√101) (side + when x is 0); (20,0)-(20,-5) keeps the side down |
| rectangle side | 40 x 25 rectangle, bottom side | Horizontal: already; Vertical: refused, the rectangle unchanged |
| reach above / below | 10 x 10 square on Top, long prisms up and down; box at z 10..20 / -30..-20 | reach 10 up, none down / 20 down |
| reach inside / beside / touching | box across the plane; box beside; plate whose top is the plane | 0; none; none outward, 0 inward |
| test part | 80 x 50 x 8 plate on Top, holes r 5 at the 4 corners (10 in) and r 8 in the middle cut through, boss r 6 x 5 on the top face at (25, 25) | holes start inside (reach 0, red), boss only touches (body colour); 32000 − 8·(4·A5 + A8) + 5·A6, one closed solid |

Results 2026-10-26 (Linux cloud host, clang 18.1, -O2): **72/72 passed** (`logs/host_m5.8.log`).

### Step 5.8b cases (owner phone test: H/V swapped on an offset plane of a top face)
| Case | Input | Expected |
|---|---|---|
| joined end stays | line (0,0)-(10,1) whose b is joined to (10,1)-(10,10) | Horizontal turns it about b: (10-√101, 1)-(10, 1), the joined line unchanged; both ends joined: about a |
| angle | line (0,0)-(10,0) with a joined line; 90°, then -30° | (0,0)-(0,10), the joined line follows; (8.66,-5); a rectangle side refused |
| 2D view on every plane | Top/Front/Side, the 6 faces of a box, a 20° slope, offsets 11.2 of the top face, -5 of the slope, 22 of Top | in `ss_camera_look_at_plane`'s view: Horizontal within 1.5° of screen horizontal, Vertical of vertical, lengths kept, angle 30° shows ~30° (with the web build's face frame: top face -90.19°, FAIL) |

Results 2026-10-26 (Linux cloud host): **73/73 passed** (`logs/host_m5.8b.log`).

### Step 6.1 cases (undo / redo)
| Case | Input | Expected |
|---|---|---|
| sketch copy | rectangle, circle hole, loose line, face loops, origin (3, 4) | the copy is the same (5 lines, 1 circle, same region); editing the original leaves the copy; assign brings it back with a newer version; new ids go on from the copy's |
| shared meshes | a 2 mm box held by the model and 200 undo steps | alive (volume 8) and usable in a boolean while any step holds it; one holder left after 199 steps are dropped |

Results 2026-10-27 (Linux cloud host): **74/74 passed** (`logs/host_m6.1.log`).

### Step 6.2 cases (faces and edges, web v27)
| Case | Input | Expected |
|---|---|---|
| box | 40 x 25 x 10 | 6 faces, 12 edges picked, 12 drawn, area 3300, top 1000 mm² flat, centre (20, 12.5, 10) |
| cylinder | R 5, 10 high, 32 sides | 3 faces (the wall is one), 2 closed rims of 32 points, wall R 5 (1e-9), not a hole, areas exact |
| box with a hole | the box minus a R 5 cylinder through it (Manifold) | 7 faces, 14 edges, one round face R 5 that is a hole, top = 1000 - the 32-gon |
| extruded plate | 80 x 50 x 8, holes R 5 (4) and R 8, boss R 6 5 high (test part of 5.8) | 13 faces, 24 edges, holes R 5 / R 8, boss R 6 not a hole; face areas add up to the body's |
| sliver along an edge | hand-made 10 mm cube, a 1e-6 mm needle triangle on the top along the front edge | 6 faces, 12 edges, top 100 mm², still a flat face for sketching |
| long triangles, edge pick | the box top (2 long triangles), start view 400 x 800 | both found near the middle by their box (corners all over 23 mm away); a tap 6 px off the long top-front edge picks it; 40 px off does not; the hidden back edge is not picked |
| speed | 120 x 120 x 10 plate with 100 holes of 64 sides (over 20,000 triangles) | 106 faces, 212 edges, worked out under 2 s; one pick (face + edge) under 5 ms: 2.1 ms |

Results 2026-10-27 (Linux cloud host): **79/79 passed** (`logs/host_m6.2.log`).

### Step 6.3 cases (move / rotate a body)
| Case | Input | Expected |
|---|---|---|
| move | the 40 x 25 x 10 box moved by (12.5, -3, 7) | volume exactly 10000, closed, top at z 17, corner at (52.5, -3); the original unchanged (a copy leaves it) |
| quarter turn | the box turned 90° about Z through the origin | volume exactly 10000; corner at (-25, 40), nothing at x > 0 |
| turn about a pivot | R 5 cylinder turned 33° about (1, 0.5, 0.25) through a point on its top | the pivot stays (1e-12); volume kept (1e-9); closed |
| mirror, flattening | the box mirrored in x; a matrix with z scaled to 0 | volume 10000, outward; no body |
| moved body booleans | the moved box minus a R 4 cylinder through it | 10000 - the 64-gon prism (1e-9) |

Results 2026-10-28 (Linux cloud host): **80/80 passed** (`logs/host_m6.3.log`).

### Step 6.4 cases (snap points, Translate, Mirror, Duplicate)
| Case | Input | Expected |
|---|---|---|
| snap points | the 40 x 25 x 10 box | 27 points: 8 corners, 12 edge middles, 6 face centres, the middle (exact) |
| Translate | a 10 mm cube from its corner (0, 0, 0) onto the top corner (30, 20, 10) of another | its corner exactly there, volume 1000; the union only touches: 2000 |
| Mirror | 40 x 25 x 10 plate at x 5 with a R 4 hole at (15, 8), mirrored x to -x | volume kept, closed, outward; corners (-45, 25, 10), (-5, 0, 0) exact; the hole R 4 at x -15 |
| Duplicate | the box moved by its width + 1 | corners (41, 0, 0) and (81, 25, 10), volume 10000 |

Results 2026-10-28 (Linux cloud host): **81/81 passed** (`logs/host_m6.4.log`).

### Step 6.5 cases (owner's Mirror panel, Move / Rotate a sketch)
| Case | Input | Expected |
|---|---|---|
| Mirror X / Y / Z | the 40 x 25 x 10 box at the origin | volume exactly 10000, closed, outward; boxes (-40, 0, 0)-(0, 25, 10), (0, -25, 0)-(40, 0, 10), (0, 0, -10)-(40, 25, 0) |
| Mirror Face | the box's top | (0, 0, 10)-(40, 25, 20) |
| Mirror Line, sketch line | Top line (0, 30)-(10, 30) | plane y = 30 standing on Top: (0, 35, 0)-(40, 60, 10) |
| Mirror Line, body edge | top-front edge, seen from above / from the front | the plane stands on the top: (0, -25, 0)-(40, 0, 10); on the front: (0, 0, 10)-(40, 25, 20) |
| Mirror Next to it | camera toward (1, 0.2, 0.1), then tapped again | +X side: (40, 0, 0)-(80, 25, 10); +Y side: (0, 25, 0)-(40, 50, 10) |
| Mirror Keep original off | X | the replacement's volume equals the original's |
| move sketch | a 40 x 25 rectangle and a R 8 circle on Top, extruded 10 mm, the plane slid (15, -5), lifted 10, turned 30°, tilted 30°, and turned + lifted + tilted | every line keeps its length (1e-12); both shapes closed, same volume (1e-9); lifted: z 10 to 20; regions and areas unchanged |

Results 2026-10-30 (Linux cloud host): **83/83 passed** (`logs/host_m6.5.log`).

### Step 6.5b cases (owner: movable mirror plane, circle lifted onto its own plane)
| Case | Input | Expected |
|---|---|---|
| Mirror X at +12.5 | the 40 x 25 x 10 box | (-15, 0, 0)-(25, 25, 10), volume exactly 10000, closed, outward |
| Mirror Y at -5 | the box | (0, -35, 0)-(40, -10, 10) |
| Mirror Z at +7 | the box | (0, 0, 4)-(40, 25, 14) |
| Mirror Face at +2 / -5 | the box's top | (0, 0, 14)-(40, 25, 24); at -5 (through the middle) onto itself |
| circle lifted | R 8 circle at (60, 10) taken out of a sketch with a 40 x 25 rectangle, its plane lifted 10, turned 30°, tilted 30° about its centre | the rest keeps the rectangle (1000 mm²); each extrudes 10 mm to a closed solid of the same volume (1e-9); centre at (60, 10, 10), radius 8 (1e-12); the tilted plane leans 30° |

Results 2026-10-30 (Linux cloud host): **85/85 passed** (`logs/host_m6.5b.log`).

### Step 6.6 cases (Move / Rotate a face and a hole)
| Case | Input | Expected |
|---|---|---|
| push | the 40 x 25 x 10 box's top moved up 5 mm | volume 15000 (10000 + 5 x 1000), closed; the moved face found again at z 15, area 1000 |
| pull | the top down 4 mm / 12 mm | 6000 / refused (SS_ERR_INVALID: past the bottom) |
| turn | the +X side turned 10° about its bottom edge | 25 x (400 + 50 tan 10°) exactly (1e-9), closed |
| cylinder wall | R 5 x 10 cylinder (64 sides), its wall moved 3 mm sideways | volume kept (1e-6), closed; the wall round again, R 5 at x 3 |
| hole slid | 40 x 40 x 10 plate with a through R 4 hole at (20, 20), slid 10 mm | volume kept (1e-6), closed; the hole R 4 at (30, 20) |
| hole tilted | the same hole turned 20° about X through its middle | still through: 16000 - hole / cos 20° (1e-6); R 4 |
| hole into the wall | slid 18 mm (past the plate's side) | opens into a slot (web v27), closed, volume between the two |
| hole out of the body | slid 40 mm | refused (SS_ERR_INVALID) |

Results 2026-10-30 (Linux cloud host): **87/87 passed** (`logs/host_m6.6.log`).

### Step 6.6b cases (owner: in-plane slide bug, hole lift, smooth bending)
| Case | Input | Expected |
|---|---|---|
| top slid in its plane (owner bug) | 40 x 25 x 7.9 box, top slid 3.7 mm along X | closed, volume kept (1e-9); top corner at (43.7, 25, 7.9), bottom corner stays at (40, 25, 0); the face found again (centre x 23.7) |
| top twisted | the same top turned 10° about its own normal | closed, top still at z 7.9; the walls are ruled patches (over 48 triangles); while dragging (live) coarser or the same |
| hole lifted | 40 x 40 x 10 plate, through R 4 hole lifted 5 mm along its axis | closed; volume kept to 1e-4 (the lifted hole lies on its true circle, 512 points); top rim at z 15; the hole R 4 with its middle at z 10 |
| lifted again | 3 mm more | rim at z 18, volume kept, the cone rebuilt (triangles within 10 %) |
| lift after a body move | the lifted plate moved 100 mm, then the hole lifted 3 mm | the cone rebuilt: rim at z 18 |
| blind hole lifted | 5 mm deep R 4 blind hole lifted 3 mm | closed, rim at z 13, R 4 |

Results 2026-11-03 (Linux cloud host): **89/89 passed** (`logs/host_m6.6b.log`).

### Step 6.6c case (owner: dark teeth after a lift)
| Case | Input | Expected |
|---|---|---|
| a lifted hole's body is clean | 40 x 40 x 10 plate, through R 4 hole (64 sides) lifted 5 mm | closed and outward; every edge has two triangles, none of zero area; no neighbours folded back; thinnest triangle (area / longest side²) over 5e-4 (before the fix 7.5e-5, after 9.2e-4) |

Results 2026-11-04 (Linux cloud host): **90/90 passed** (`logs/host_m6.6c.log`).

### Step 6.6d case (owner: after a lift the hole was two faces, wrong data, teeth and smudge)
| Case | Input | Expected |
|---|---|---|
| app-made hole lifted 1.4 mm | 7.9 x 7.9 x 3 box from a sketched rectangle, a R 0.75 circle sketched on the top face cut 3 mm down at (3.1, 4.4); the hole lifted 1.4 mm | closed, outward; every edge two triangles; no zero-area, duplicate or crossing triangles; one hole face = exactly the triangles on the cylinder, R 0.75, area 2 pi r h (14.137), found again; four side walls flat (23.7 each), shaded with their own normal |

Results 2026-11-04 (Linux cloud host): **91/91 passed** (`logs/host_m6.6d.log`); the new case fails on the 6.6c code.

### Step 6.6e case (owner: after a lift near an edge, shading split, no R, teeth, volume down)
| Case | Input | Expected |
|---|---|---|
| owner's hole near an edge lifted 1.5 then 0.6 and undone | 6 x 5 x 5 box from a sketched rectangle, a R 1.118 circle at (1.5, 2.5) on the top face cut through; the hole lifted 1.5 mm, then the result's hole 0.6 mm | each time closed, 7 faces (4 flat walls, 2 rings, the hole; no tooth face), the moved face is the hole, R 1.118 at its new height, area 2 pi r h (35.12); every corner of a flat face shaded with its own normal, every corner of the hole pointing at the axis; same volume after 1.5 and 2.1 mm (the cones cancel), 0.125 mm³ less than before = the 32-sided hole made round; a blind hole lifted 1.5 mm gains volume; the body before is the same mesh afterwards |

Per-step report of the diagnostic (`tools/diag/run_lift_case.sh`), 2026-11-05:

| Step | Faces | Triangles | Volume mm³ | Hole face | Hole R mm | Hole area mm² | Axis |
|---|---|---|---|---|---|---|---|
| original | 7 | 144 | 130.492154 | one face, 64 triangles | 1.11800 | 35.0666 | z |
| lifted 1.5 | 7 (was 9 with 2 teeth) | 38920 | 130.366733 | one face, 1024 triangles | 1.11800 | 35.1228 | z, centre z 4.0 |
| lifted again 0.6 | 7 (was 11 with 4 teeth) | 38920 | 130.366733 | one face, 1024 triangles | 1.11800 | 35.1228 | z, centre z 4.6 |
| undone | 7 | 144 | 130.492154 | the same mesh as the original | 1.11800 | 35.0666 | z |

Results 2026-11-05 (Linux cloud host): **92/92 passed** (`logs/host_m6.6e.log`); the new case fails on the 6.6d code.

### Step 6.6f case (owner: a dark band below the lifted rim inside the hole)
| Case | Input | Expected |
|---|---|---|
| owner's R 1.5 hole lifted 1.2 mm | 6 x 5 x 5.6 box from a sketched rectangle, a R 1.5 circle at x 1.8 (0.3 mm from a wall) and at x 3.0 (centred), cut through; lifted 1.2 mm | closed; the hole R 1.5, area 2 pi r h (52.694 -> 52.778 mm², as on the phone); every triangle wound outward as its shading faces (the app draws front faces only); no shoulder point inside the bore; every hole corner shaded towards the axis |

Drawing check (not a host test: `tools/diag/glsim.py`, the phone's camera and depth test): at 16-bit depth with back
faces drawn the shoulder shows through the wall in a band below the far rim; at 24-bit depth, or with back faces
culled, the wall is clean.

Results 2026-11-05 (Linux cloud host): **93/93 passed** (`logs/host_m6.6f.log`).

### Step 6.7: Items list (JVM unit tests, `app/src/testDebug`, `bash scripts/gradlew.sh testDebugUnitTest`)
| Case | Expected |
|---|---|
| hidden bodies are never picked | of two bodies under the point the nearer one hidden: the other is picked; only a hidden one under the point: nothing; shown again: picked again |
| the eye replaces only its own record | the other records stay the same objects; the old record (held by undo) is unchanged |
| visibility through undo / redo | a step taken after hiding brings the body back hidden; a step taken before brings it back shown (web snapshots) |
| row labels | "Sketch plane 01", "1 line", "4 lines", a circle "96 lines" |

Results 2026-11-05: **4/4 passed**; host suite **93/93** (`logs/host_m6.7.log`).

### Step 6.6g cases (owner's m6.7 videos: face turns on a box and a notched body)
| Case | Input | Expected |
|---|---|---|
| a box's end face turned 81, -78, 65 degrees | 3 x 4.75 x 20 box sketched on Side; its end face (14.25 mm²) turned about the face gizmo's in-plane axes u and v, each turn on the last result; and about its normal | about u / v: accepted, the face found again flat with no radius, area 14.25 / cos (91.092, 14.270, 38.040), six flat faces, volume 285, closed, no crossing; about the normal: the face keeps 14.25 mm², walls bend (81 degrees: volume ~ 285 x (2/3 + cos 81 / 3)), no crossing; 114, 85 degrees and a 175 degree twist refused as invalid |
| the owner's stepped body | a 10 x 12 profile with two notches (101.825 mm²) on Front and on Side, extruded 8 mm; end face pulled 17.1 mm, then slid 0.1, 7.89, 3.8, -0.1 mm and tilted 30 degrees about u and v | the pull and every slide accepted (area 101.825, volume 101.825 x 25.1 kept, no crossing); each tilt a flat face with no radius, area 101.825 / cos 30 = 117.58, still 14 faces (the notches kept), every wall flat, volume kept |

Results 2026-11-06 (Linux cloud host): **95/95 passed** (`logs/host_m6.6g.log`); both new cases fail on the m6.7 code.

### Step 6.6g twist (owner decision 2026-11-10: a turn about the face's own normal is a 3ds Max twist)
| Case | Input | Expected |
|---|---|---|
| box 1 at 134 degrees | 21.293 x 19.683 x 47.511 box, top face twisted 134 | every point turned by 134 x h / 47.511 about the axis (back-turned, it lies on the box), distance kept, each section the same rectangle; volume within 0.2 %; corner helix 35.5 degrees from the axis; at least ceil(134 / 5) rings; the face found again with 134 degrees and 47.511 mm; closed, no crossing |
| box 2 at 785 degrees | 190.639 x 175.779 x 1766.132 box, top face 785 | 2.18 turns, 1 turn / 810 mm, helix 45.2 degrees, volume kept, not refused |
| box 1 at 785 degrees | box 1, top face 785 | 1 turn / 21.8 mm, helix 76.6 degrees, 157 rings, not refused |
| 360 + 360 | box 1, top face 360, then the result's top face 360 | the very same body as 720 at once |
| twisted, then pulled | box 1 twisted 134, top face pulled 47.511 mm | 134 degrees in all over 95.022 mm (every point turned by 134 x h / 95.022) |

Results 2026-11-10 (Linux cloud host): **96/96 passed** (`logs/host_m6.6g.log`).

### The owner's two m6.6g checks (done with step 7.1, 2026-11-10)
| Case | Input | Expected |
|---|---|---|
| the owner's box at -146 and -2077 | 3 x 3.6 x 93.176 box (face 10.8 mm², 1006.304 mm³), end face twisted -146, -2077 | as box 1 above (every point on the turned box, volume within 0.2 %, rings, helix, the face found again, no crossing). Before the fix: -0.339 % at -2077 (outside 0.2 %), +0.04 % at +134: the volume depended on the turn direction |
| the twisted end pushed in | that box twisted -2077; its end face pushed in along the face normal (from `ss_mesh_face_info`, as the gizmo's arrow) by 9.2, then 14.9 more; and by 14.9 from the twisted body | volume = 10.8 x (L - d) within 0.2 %, every point turned by -2077 x h / (L - d), -2077 kept, the face at exactly L - d (9.2, 24.1, 14.9 applied) |
| the owner's -2077 body (corrected 2026-11-10) | box 5.86 x 5.23 x 32.83 (section 30.65 mm²), end face twisted -2077, then pushed in 9.2 and 14.9 | as box 1 above for each; 1,007.06 mm³ twisted (+0.089 %); pushed 9.2: 724.85 mm³ (section x (L - d) 724.21), 14.9: 550.00 (549.52); -2077 kept; the face at exactly L - d. The phone's 796.5 / 569.4 were pushes of 6.84 / 14.25 mm (the label ahead of the result) |

Volume after a twist, by direction (`ss_mesh_twist_face`, final, rings of about 5 degrees; the rings' chord alone
loses (1 - cos 5°) / 3 = 0.127 %):

| Box | Angle | Before the fix | After |
|---|---|---|---|
| 21.293 x 19.683 x 47.511 | +134 | +0.037 % | +0.064 % |
| 21.293 x 19.683 x 47.511 | +785 | +0.079 % | +0.084 % |
| 190.639 x 175.779 x 1766.132 | +785 | +0.079 % | +0.084 % |
| 3 x 3.6 x 93.176 (owner) | -146 | -0.284 % | +0.096 % |
| 3 x 3.6 x 93.176 (owner) | -2077 | **-0.339 %** | **+0.091 %** |
| 3 x 3 x 93 | -2077 | -0.326 % | +0.077 % |
| 1 x 3.6 x 93 (thin) | -2077 | -0.461 % | +0.215 % |

### Step 7.1: bodies in .ss files, STL, OBJ (`ss_mesh_encode`, `ss_mesh_decode`, `ss_stl_binary`, `ss_obj_text`)
| Case | Input | Expected |
|---|---|---|
| box | 10 x 20 x 30 | written (welded points, full doubles; the triangles the body's own, corner by corner), read back a closed solid, the same volume (1e-9), the same faces |
| box with a hole | the owner's 6 x 5 x 5 box with a R 1.118 hole (6.6e, made as the app makes it) | the same; the hole still one round face R 1.118 |
| the hole lifted | that hole lifted 1.5 mm (38,920 triangles) | a closed solid; the web clean takes 578 sliver triangles away: volume 7e-9 apart (1e-7 allowed when the clean removed any); the hole still one round face R 1.118; faces 9 (7 before: the file keeps no face runs, as the web build) |
| mirrored | the holed box mirrored in x | the same volume and faces |
| float32 points | the holed box with every point rounded to float32 (as a web file) | a closed solid, volume within 1e-6 |
| seam scrap | a 10 mm cube with a point 1e-9 off a top edge (14 triangles) | read back as 12 triangles, volume 1000 |
| open mesh / bad corner | the same with a triangle missing / a corner number 9 of 9 points | refused, SS_ERR_INVALID |
| binary STL | the box and the holed box | header "SolidSketch Android binary STL", count, 84 + 50 bytes a triangle; every normal unit and the body's own (outward); every corner the body's (float32 LE); attribute 0 |
| OBJ | the same two | "# SolidSketch Android", o body_1 / body_2, every point exact (shortest numbers read back), triangles numbered across the bodies |
| golden file 3 | `tests/models/crankshaft.ss` (web v27, owner; 3,052,236 bytes gzipped; 1 body of 129,785 points and 259,606 triangles, 1 kept sketch) | 1 body, a closed solid, about 1112.6 cm³ within 0.1 %, 350 x 100 x 110 mm (gzip read with zlib on Linux hosts; a note when the file or zlib is missing). **Result: 1 body, closed, 1,112.579 cm³, 350 x 99.9985 x 110 mm, 258,654 triangles after the clean (952 slivers), 144 faces** |

Results 2026-11-10 (Linux cloud host): **98/98 passed** (`logs/host_m7.1b.log`).

### Step 7.2: the .ss document (JVM unit tests, `app/src/testDebug/.../SsDocTest.kt`)
| Case | Input | Expected |
|---|---|---|
| native model back as it was | 2 bodies (one hidden), nextId 4, colorIdx 7, an active sketch on Top (2 lines, a circle), kept sketches on a slanted face plane (hidden; a line, a circle) and an offset plane | gzipped; header app "SolidSketch Android", unit mm, name; every body's id, name, colour, hidden, points (full doubles: 10.000000000000002 stays) and triangles; the planes' origin / u / v / n exactly, names, principal, bodyId, loops; the sketches' lines, shapes and exact circles |
| as the web build reads it | the same model | 96 lines per circle after the lines; sketchPlane key "top"; kept face plane with bodyId and loops ([[x, y], …]), no faceId; paths / profiles [] and nextPathId / nextProfileId 1 as the web writes them |
| face sketch | the active sketch on a face plane | written as one more kept sketch on that face plane; no active sketch |
| web-changed circle | one of a circle's 96 lines moved | back as 98 plain lines, each its own |
| unknown parts | a web doc with 1 path, 2 profiles, nextProfileId 3, a new field, a body's "material", a kept sketch's "label", a face plane's faceId 7 and "tilt" | written back untouched; "2 profiles, 1 path" for the toast; the face plane named "Face of Extrusion 1" |
| plain JSON and errors | plain JSON; "hello"; another format; no doc; broken gzip; version 2; no version | opens; "This is not a SolidSketch file" ×4; "… saved by a newer SolidSketch — update the app to open it"; opens |
| file names | null, "", " .ss", "crankshaft.SS", "my/part:1", "a<>\|b" | model, model, model, crankshaft, my-part-1, a-b (web ssBase) |
| golden file 3 | `tests/models/crankshaft.ss` (web v27) | name crankshaft, app "SolidSketch Web"; 1 body (id 1, Extrusion 1, 129,785 points, 259,606 triangles); 1 kept sketch of 6 lines; no active sketch (a plane without lines); written by this app and read again: the same. PC: read 0.8 s, written 1.3 s |

Results 2026-11-10: **SsDocTest 8/8, all JVM tests 14/14**; host 98/98 (`logs/host_m7.2.log`).

### Step 7.3: autosave (JVM unit tests, `app/src/testDebug/.../AutosaveTest.kt`)
| Case | Input | Expected |
|---|---|---|
| stored copy | a body, an active sketch, a kept sketch with a circle, counters, a profile | written gzipped and read back the same; no .part file left |
| stopped write / bad copy | a half-written .part; then a text file as the copy; a folder that does not exist | the last good copy still read; the next write replaces it; a bad copy ignored; a failed write ignored |
| no size limit | a body of 200,000 points (over the web build's 4,000,000 characters) | written and read back exactly |
| restore message | 0/1/2/3 bodies, 0/1/2 profiles | none; "Restored 1 body from your last session"; "… 2 bodies …"; "… and 1 profile …" (web load) |
| when it saves | bodies added, deleted, moved, hidden; a file opened; Undo / Redo; sketch lines alone; busy; before the restore | saved; saved; saved; saved; saved; always; no; no; no |

Results 2026-11-12: **AutosaveTest 5/5, all JVM tests 19/19**; host 98/98 (`logs/host_m7.3.log`).

### Step 7.4: Export STL + OBJ (zip)
| Case | Input | Expected |
|---|---|---|
| STL volume (host) | a 12.5 x 20 x 7.25 box; a box with a hole and a cylinder (two bodies in one STL) | the triangle count of all bodies; 84 + 50 bytes each; the volume worked out from the STL's float corners equal to the bodies' within 1e-5 |
| zip read back (JVM) | an STL and an OBJ | Java's zip reader: model.stl then model.obj, stored, sizes, CRC-32 and contents |
| zip headers (JVM) | one small file | version 20, flags 0, stored, time 0, date 0x21; 30 + name + data + 46 + name + 22 bytes; one entry in the end record (web zipStore) |

Results 2026-11-12: **host 99/99** (`logs/host_m7.4.log`), **all JVM tests 21/21**.

Model files (the owner's failing models, STL/OFF) go in this folder from milestone 4 on, with their expected
results added to this table.

## Results

### PC (host), 2026-10-12: 22/22 passed, about 1.9 s total
clang 23.1 (llvm-mingw), x86_64, -O2, Boost.Multiprecision. Also passes with the thread stack limited to 256 KB.

| Case | Result | Time |
|---|---|---|
| box 2x2x2 | OK, V = 8 | 0 ms |
| cylinder r1 h2 n64 | OK, V = 6.273096981 | 3 ms |
| sphere r1 48x24 | OK, V = 4.158971436 (true sphere 4.188790205) | 46 ms |
| union overlap / coplanar | OK, 15 / 12 | 2 / 2 ms |
| subtract corner / intersect corner / subtract through | OK, 7 / 1 / 6 | 1 / 1 / 1 ms |
| subtract coplanar half / union identical / subtract identical | OK, 4 / 8 / 0 | 2 / 1 / 2 ms |
| union touching faces / edge-touching (Nef) / corner-touching (Nef) | OK, 2 / 2 / 2 | 1 / 6 / 1 ms |
| box − cylinder | OK, 6.431725755 | 32 ms |
| box & sphere (inside) / sphere − box | OK, 8 / 25.27177149 | 13 / 96 ms |
| identity A−C + A∩C / A∪C + A∩C | OK, 15 / 25.02441156 | 37 / 46 ms |
| viewer box/cylinder 3 ops / box/sphere 3 ops | OK, 8 / 8 | 227 / 669 ms |
| plate minus 9 holes | OK, 143.8139873 | 686 ms |

### Phone
Pending: owner runs `dist/solidsketch-m3b-debug-2026-10-12.apk`.

## Engine benchmark cases (milestone 4, `sscore/src/bench.cpp`)
The benchmark runs all cases above (benchmark index = number above minus 1, so 0-21) plus these (numbered by their benchmark index), each on CGAL and on Manifold
(`ss_boolean_engine`). Results: `docs/BENCHMARK.md`. "closed" = closed solid only, no expected volume (the two
engines are compared on their volume instead).

| # | Case | Bodies | Expected volume | Check |
|---|---|---|---|---|
| 22 | sphere - sphere 128x64 | sphere(0,0,0, 1, 128x64) − sphere(0.4,0.3,0.2, 0.8, 128x64) | - | closed |
| 23 | sphere - sphere 256x128 | same at 256x128 (~65k triangles per input) | - | closed |
| 24 | plate - 60 holes, one at a time | box(0,0,0, 110,70,5) − 60 × cyl(10+10i, 10+10j, -1, 2, 7, 32), i<10, j<6, 60 subtractions | 38500 − 60·prism(2,5,32) | 1e-9 rel |
| 25 | plate - 60 holes as one tool | same holes united first (59 unions), then 1 subtraction | same | 1e-9 rel |
| 26 | 10 chained booleans | box 4³ ∪ sphere − cyl ∪ bar − cyl − sphere ∩ box − cyl − slot ∪ sphere ∩ cyl (see bench.cpp) | - | closed |
| 27 | coplanar: hole as tall as plate | box(0,0,0, 10,10,2) − cyl(5,5,0, 2, 2, 64) (cap faces coplanar with the plate) | 200 − prism(2,2,64) | 1e-9 rel |
| 28 | coplanar: 10 boxes in a row | 9 unions of unit cubes sharing faces | 10 | exact |
| 29 | coplanar: overlapping slabs | box(0,0,0, 4,4,1) ∪ box(2,2,0, 4,4,1) | 28 | exact |
| 30 | subtract leaves edge-touching | 2-cube minus 6 unit octants, keeping (0,0,0) and (1,1,0) | 2 | exact |
| 31 | subtract leaves corner-touching | 2-cube minus 6 unit octants, keeping (0,0,0) and (1,1,1) | 2 | exact |

## fillet-waves-8.2.ss (owner, 2026-11-16)
The owner's test.ss: one body with the old fillet (R 0.5) next to a curved, faceted wall. Its fillet starts at about 19 degrees to both
faces (a 0.025 mm ledge = the old 5 % push) and shows waves. Host test "fillet smoothness: the crease count finds the owner's test.ss" checks
that the crease measure finds it (127 creases of 6 to 45 degrees); the fixed fillet on the same kind of wall has none.
- `bolt-m12.ss` (2026-11-17): M12 bolt + tapped nut from the bolt task's host scenario (same sscore calls as the APK): 2 bodies, bolt 10,789.497 mm³ (31,502 triangles), nut 1,464.591 mm³ (7,220 triangles), both closed. Made by `build/diag/bolt_ss.cpp`.

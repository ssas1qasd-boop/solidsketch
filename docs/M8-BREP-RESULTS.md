# M8 step 8.1 / 8.1b: mesh to B-rep gate, results (2026-11-16)

Host run (x86_64 Linux, clang 18, OCCT V7_9_3 `-O1`, `bash scripts/host_tests_occt.sh [crank]`, runner `tests/host/run_occt_tests.cpp`, code
`sscore/src/occt/brep.cpp`). Not run on the phone yet. Pass rules per case: sewing leaves 0 free edges, `BRepCheck_Analyzer` valid, B-rep volume
against the mesh within 1e-9 (flat) / 1e-6 (faceted) / 2.5e-3 to 4e-3 (true cylinders replace n-gons) / 2.5e-2 (sphere), B-rep face count = mesh face
count when nothing is faceted, the meshed result (angular 0.03, then coarser until it fits 150,000 triangles) is a closed solid and within 5e-4 of the
B-rep volume.

| # | case | tris | faces | planar | cyl | tori / sph / cones / filled | faceted faces / tris | free edges | valid | V mesh | V brep | dV | round trip tris | V round trip | dV rt | ms build / sew / mesh | result |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | box 10x20x30 | 12 | 6 | 6 | 0 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 6000 | 6000 | +0.00e+00 | 12 | 6000 | +0.00e+00 | 3 / 2 / 2 | PASS |
| 2 | cylinder r5 h10 n64 | 256 | 3 | 2 | 1 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 784.137 | 785.398 | +1.61e-03 | 1672 | 785.369 | -3.75e-05 | 4 / 0 / 53 | PASS |
| 3 | sphere r5 48x24 | 2208 | 9 | 0 | 0 | 0 / 0 / 0 / 0 | 9 / 2208 | 0 | 1 | 519.871 | 519.871 | +1.33e-14 | 2208 | 519.871 | -1.33e-14 | 187 / 312 / 197 | PASS |
| 4 | plate 40x30x5, 2 holes r3 n32 | 276 | 8 | 6 | 2 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 5719.07 | 5717.26 | -3.17e-04 | 3372 | 5717.27 | +1.85e-06 | 6 / 1 / 100 | PASS |
| 5 | plate + boss r4 h6 n32 | 142 | 8 | 7 | 1 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 6299.66 | 6301.59 | +3.07e-04 | 1688 | 6301.58 | -1.79e-06 | 10 / 1 / 43 | PASS |
| 6 | L shape (box + box) | 28 | 8 | 8 | 0 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 4000 | 4000 | +0.00e+00 | 24 | 4000 | +0.00e+00 | 2 / 1 / 1 | PASS |
| 7 | plate 80x80x6, 6 holes r3 n32 on a bolt circle | 804 | 12 | 6 | 6 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 37388.7 | 37382.1 | -1.75e-04 | 10092 | 37382.2 | +1.02e-06 | 13 / 2 / 643 | PASS |
| 8 | quarter disc (box & cylinder n64, partial wall) | 68 | 5 | 4 | 1 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 250.924 | 251.327 | +1.61e-03 | 424 | 251.318 | -3.73e-05 | 2 / 1 / 8 | PASS |
| 9 | bent bar 2x2x16 at 7, R3, 90 (faceted rings) | 508 | 6 | 4 | 0 | 0 / 0 / 0 / 0 | 2 / 252 | 0 | 1 | 63.9914 | 63.9914 | +1.11e-16 | 384 | 63.9914 | -1.11e-16 | 1508 / 30 / 19 | PASS |
| 10 | crankshaft.ss (web v27, 1 body) | 258654 | 144 | 44 | 46 | 18 / 0 / 26 / 9 | 1 / 71 | 0 | 1 | 1.11258e+06 | 1.11312e+06 | +4.88e-04 | 114506 | 1.11261e+06 | -4.59e-04 | 7571 / 467 / 33305 | PASS |

## Step 8.1b (the owner's request: recover tori, spheres, cones so the crankshaft passes the gate)
What was added to `brep.cpp`: faces of revolution of any kind (cylinder, torus = a fillet round a circle, sphere, cone) with true circle edges; the
axis of a face comes from a flat neighbour (its normal and the ring's centre, fitted from the shared boundary) or from a neighbour already recovered;
cylinders with holes (rectangle + polyline hole wires); a final `ShapeFix_Shape`; sewing tolerance 1.5e-5 x diagonal (5 mm x 1e-3 on the crankshaft: the
web file's vertices are simplified by 2e-6 x diagonal and float rounded, so they sit that far from the true surfaces); a revolved face next to a face that
stays faceted is faceted too when the chords' sagitta is above half the sewing tolerance (coarse meshes: the UV sphere).

### The crankshaft against the owner's targets, after 8.1c (case 10, host)
| Target | Result |
|---|---|
| no faceted faces | **almost: 143 of 144 faces are exact; 1 face (id 51, 71 triangles = 0.03 % of the mesh) stays faceted** |
| sewing 20 s or less | **met: sewing 0.44 s**, whole recovery 7.0 s (was 415 s) |
| result under 150,000 triangles | **met: 114,506** |
| check valid, 0 free edges | **met** (valid needs the final `ShapeFix_Shape`) |
| volume | B-rep +0.049 % over the web mesh; the meshed result 1112.61 cm3 against the web file's 1112.58 cm3 (within 0.1 % of the 1113 cm3 target) |
| recovered | 44 flat, 46 cylinders (9 with holes), 18 tori, 26 cones, **9 B-spline patches** (the free-form oil-hole blends), 1 faceted |

### Step 8.1c: the free-form blends
The 10 blends turned out to be 82 mm long strips between two straight lines and two curved ends (the walls of the cross-drilled oil holes), each
with 3 to 10 mm profiles and **no interior vertices** (the mesh is a triangulated polygon, 143 triangles for 145 boundary segments). So the mesh gives
no data inside the patch except the boundary: any surface through the boundary is as good as any other; the measure that counts is that the
surface follows the mesh's flat triangles and the boundary exactly.
What works: a Coons (transfinite) grid from the four sides resampled by arc length (or by the union of the sides' vertices), a B-spline surface fitted
through it (`GeomAPI_PointsToBSplineSurface`), four corner rotations tried, and every candidate checked: the farthest triangle centre from the surface,
the four boundary curves against the mesh boundary vertices (within half the sewing tolerance), and the surface staying inside the patch's box.
9 of 10 blends pass with the triangle centres within 0.001 to 0.002 mm and boundaries within 0.002 mm.
**Face 51 is the one that does not**: its two curved ends are 20.0 mm and 4.9 mm long (the others 3 to 10 mm and equal), its best surfaces follow the
mesh only to 0.6 to 0.8 mm, and when it is built as a patch, 4 free edges of 0.18 mm stay open at one corner (the boundary meets the neighbours' chords
at a sharp corner that a smooth iso-curve rounds off by more than the sewing can close). The builder tries all blends as patches, then without the weak ones (face 51),
then none, and keeps the first closed shell: that is the 143 / 1 result. Dropping the one face costs 71 triangles of the fallback.
What would fix it: split that blend at its corner into two patches (a 5-sided patch is not a quadrilateral), or build its boundary curves with the corner kept
sharp. Not done: it is one face of 144 and an open-ended piece of work.

### Step 8.1d: splitting face 51 (the owner's request): not achieved, why
I looked at face 51's boundary first. Its 20 mm run (the side along face 53) is not a smooth curve with a corner: it runs 10 mm, reaches a tip at
(-107.40, 2.75, 110.82) and **turns back 180 degrees along the same line for 7.5 mm** (a hairpin: a zero-width needle of the web mesh, one of its
triangles is a sliver whose two long edges lie on top of each other), then ends at the corner. That spike, and not a smooth corner, is why a Coons
patch cannot follow the boundary: a smooth curve cannot make a 180 degree turn, and splitting the patch at a corner would not help.
Cutting the hairpin off (a shortcut a to b in every loop that has it) made face 51's boundary exact (0.001 mm) but left its neighbours 49, 53 and
63 inconsistent: four faces meet at the tip, the spike's two sides belong to face 53, and the other three see the tip as a real boundary vertex, so
two 7.5 mm edges stayed free, and with the needle-aware check the shell then did not close at all and every blend fell back to triangles. Both
changes are kept in the code behind `SS_BREP_DESPIKE=1` and `SS_BREP_NEEDLES=1` (off), and the default is the 8.1c result again:
**143 of 144 faces exact, one faceted face (71 triangles)**, host corpus 10 of 10, crankshaft sew 0.47 s, 114,506 triangles, valid, 0 free edges.
A real fix is a repair of the mesh itself at the oil-hole mouth (remove the needle triangle and re-link the four faces' boundary at the tip), a
change to the input before recovery; I did not do it because it edits the owner's geometry and I cannot say what the web build meant there.

## Gate verdict, for the owner
All ten corpus cases pass, the crankshaft passes every number the owner set, and **one face of 144 (71 of 258,654 triangles) stays faceted**; I could not
remove it without editing the mesh. Host only, not in the app. Options:
1. **Accept it** and start 8.2 (Fillet): the OCCT shape kept for bodies OCCT made, a faceted face refused as a fillet / chamfer / shell
   target with a clear message, and a limit on faceted triangles (5,000) so the app never freezes. This is my recommendation.
2. Repair the needle at the oil-hole mouth in the mesh before recovery (8.1e: remove the needle triangle, merge the tip into the neighbours' boundary).
3. Stop here.

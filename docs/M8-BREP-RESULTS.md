# M8 step 8.1 / 8.1b: mesh to B-rep gate, results (2026-11-16)

Host run (x86_64 Linux, clang 18, OCCT V7_9_3 `-O1`, `bash scripts/host_tests_occt.sh [crank]`, runner `tests/host/run_occt_tests.cpp`, code
`sscore/src/occt/brep.cpp`). Not run on the phone yet. Pass rules per case: sewing leaves 0 free edges, `BRepCheck_Analyzer` valid, B-rep volume
against the mesh within 1e-9 (flat) / 1e-6 (faceted) / 2.5e-3 to 4e-3 (true cylinders replace n-gons) / 2.5e-2 (sphere), B-rep face count = mesh face
count when nothing is faceted, the meshed result (angular 0.03, then coarser until it fits 150,000 triangles) is a closed solid and within 5e-4 of the
B-rep volume.

| # | case | tris | faces | planar | cyl | tori / sph / cones / filled | faceted faces / tris | free edges | valid | V mesh | V brep | dV | round trip tris | V round trip | dV rt | ms build / sew / mesh | result |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | box 10x20x30 | 12 | 6 | 6 | 0 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 6000 | 6000 | +0.00e+00 | 12 | 6000 | +0.00e+00 | 6 / 2 / 2 | PASS |
| 2 | cylinder r5 h10 n64 | 256 | 3 | 2 | 1 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 784.137 | 785.398 | +1.61e-03 | 1672 | 785.369 | -3.75e-05 | 3 / 0 / 47 | PASS |
| 3 | sphere r5 48x24 | 2208 | 9 | 0 | 0 | 0 / 0 / 0 / 0 | 9 / 2208 | 0 | 1 | 519.871 | 519.871 | +1.33e-14 | 2208 | 519.871 | -1.33e-14 | 177 / 289 / 229 | PASS |
| 4 | plate 40x30x5, 2 holes r3 n32 | 276 | 8 | 6 | 2 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 5719.07 | 5717.26 | -3.17e-04 | 3372 | 5717.27 | +1.85e-06 | 5 / 1 / 109 | PASS |
| 5 | plate + boss r4 h6 n32 | 142 | 8 | 7 | 1 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 6299.66 | 6301.59 | +3.07e-04 | 1688 | 6301.58 | -1.79e-06 | 3 / 1 / 42 | PASS |
| 6 | L shape (box + box) | 28 | 8 | 8 | 0 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 4000 | 4000 | +0.00e+00 | 24 | 4000 | +0.00e+00 | 2 / 1 / 1 | PASS |
| 7 | plate 80x80x6, 6 holes r3 n32 on a bolt circle | 804 | 12 | 6 | 6 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 37388.7 | 37382.1 | -1.75e-04 | 10092 | 37382.2 | +1.02e-06 | 13 / 2 / 598 | PASS |
| 8 | quarter disc (box & cylinder n64, partial wall) | 68 | 5 | 4 | 1 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 250.924 | 251.327 | +1.61e-03 | 424 | 251.318 | -3.73e-05 | 2 / 1 / 9 | PASS |
| 9 | bent bar 2x2x16 at 7, R3, 90 (faceted rings) | 508 | 6 | 4 | 0 | 0 / 0 / 0 / 0 | 2 / 252 | 0 | 1 | 63.9914 | 63.9914 | +1.11e-16 | 384 | 63.9914 | -1.11e-16 | 1451 / 30 / 19 | PASS |
| 10 | crankshaft.ss (web v27, 1 body) | 258654 | 144 | 44 | 46 | 18 / 0 / 26 / 10 | 0 / 0 | 0 | 1 | 1.11258e+06 | 1.11312e+06 | +4.83e-04 | 119696 | 1.1126e+06 | -4.62e-04 | 5081 / 664 / 34410 | PASS |

## Step 8.1b (the owner's request: recover tori, spheres, cones so the crankshaft passes the gate)
What was added to `brep.cpp`: faces of revolution of any kind (cylinder, torus = a fillet round a circle, sphere, cone) with true circle edges; the
axis of a face comes from a flat neighbour (its normal and the ring's centre, fitted from the shared boundary) or from a neighbour already recovered;
cylinders with holes (rectangle + polyline hole wires); a final `ShapeFix_Shape`; sewing tolerance 1.5e-5 x diagonal (5 mm x 1e-3 on the crankshaft: the
web file's vertices are simplified by 2e-6 x diagonal and float rounded, so they sit that far from the true surfaces); a revolved face next to a face that
stays faceted is faceted too when the chords' sagitta is above half the sewing tolerance (coarse meshes: the UV sphere).

### The crankshaft against the owner's targets, after 8.1e (case 10, host): all met
| Target | Result |
|---|---|
| no faceted faces | **met: 0 faceted faces of 144** |
| sewing 20 s or less | **met: sewing 0.66 s**, whole recovery 5.1 s (was 415 s with 231k faceted triangles) |
| result under 150,000 triangles | **met: 119,696** |
| check valid, 0 free edges | **met: 0 free edges, `BRepCheck_Analyzer` valid** (with the final `ShapeFix_Shape`) |
| volume | B-rep +0.048 % over the web mesh; the meshed result 1112.60 cm3 against the web file's 1112.58 cm3 (within 0.1 % of the 1113 cm3 target) |
| recovered | 44 flat, 46 cylinders (9 with holes), 18 tori, 26 cones, 10 B-spline patches (the free-form oil-hole blends) |
Meshing the B-rep back takes 34 s on the host (BRepMesh at angular 0.03, coarsened once to fit the budget); that is the web build's own meshing
number class and is not part of the 20 s sewing limit, but it is the figure to watch on the phone.

### Step 8.1c: the free-form blends
The 10 blends are 82 mm long strips between two straight lines and two curved ends (the walls of the cross-drilled oil holes), each with 3 to 10 mm
profiles and **no interior vertices** (the mesh is a triangulated polygon). So the mesh gives no data inside the patch except the boundary. A Coons
(transfinite) grid from the four sides resampled by arc length (or by the union of the sides' vertices), a B-spline surface fitted through it
(`GeomAPI_PointsToBSplineSurface`), four corner rotations tried, and every candidate checked: the farthest triangle centre from the surface, the four boundary
curves against the mesh boundary vertices (within half the sewing tolerance), and the surface staying inside the patch's box. If the shell does not close with them,
the weak ones and then all of them go back to triangles.

### Step 8.1d / 8.1e: the last face, and the needle triangles
Face 51's boundary had a 7.5 mm 180 degree hairpin: a **needle triangle** of the web mesh. Cutting the hairpin in the boundary loops (8.1d) left the four
faces around it inconsistent (code kept behind `SS_BREP_DESPIKE`, off). The real cause is in the mesh: where two surfaces meet tangentially the web
mesher leaves sliver triangles whose third vertex lies on their longest edge (the crankshaft has 2,635 needles, 1 % of its triangles; 918 of them lie on
such an edge within 0.05 mm). **8.1e repairs them before recovery:** each such triangle is removed by splitting the triangle across its longest edge at that
vertex (the shape does not change by more than the 0.05 mm height of the sliver, the mesh stays closed, the faces keep their ids); this is repeated until none is left
(`needles_fixed` in the report, `SS_BREP_NOFIXNEEDLES=1` turns it off). With that, face 51's boundary is a clean four-sided loop and its Coons patch passes every check
(triangle centres 0.045 mm, boundary 0.005 mm), the shell closes with all ten patches, and the faceted fallback is no longer used on the crankshaft.

## Gate verdict, for the owner
**The gate is passed: all ten corpus cases pass, and the web crankshaft meets every number the owner set**: 0 faceted faces, sewing 0.66 s, 119,696 triangles,
valid with 0 free edges, volume within 0.1 %. Host only, not in the app, not run on the phone. Ready for 8.2 (Fillet) when the owner says go, with these decisions
still to take at that step: the OCCT shape kept for bodies OCCT made (no recovery for their next operation), a limit on faceted triangles (5,000)
so the app never freezes, and the first phone timing of recovery and meshing (the 34 s of meshing on the host is the number to watch).

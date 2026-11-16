# M8 step 8.1 / 8.1b: mesh to B-rep gate, results (2026-11-16)

Host run (x86_64 Linux, clang 18, OCCT V7_9_3 `-O1`, `bash scripts/host_tests_occt.sh [crank]`, runner `tests/host/run_occt_tests.cpp`, code
`sscore/src/occt/brep.cpp`). Not run on the phone yet. Pass rules per case: sewing leaves 0 free edges, `BRepCheck_Analyzer` valid, B-rep volume
against the mesh within 1e-9 (flat) / 1e-6 (faceted) / 2.5e-3 to 4e-3 (true cylinders replace n-gons) / 2.5e-2 (sphere), B-rep face count = mesh face
count when nothing is faceted, the meshed result (angular 0.03, then coarser until it fits 150,000 triangles) is a closed solid and within 5e-4 of the
B-rep volume.

| # | case | tris | faces | planar | cyl | tori / sph / cones / filled | faceted faces / tris | free edges | valid | V mesh | V brep | dV | round trip tris | V round trip | dV rt | ms build / sew / mesh | result |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | box 10x20x30 | 12 | 6 | 6 | 0 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 6000 | 6000 | +0.00e+00 | 12 | 6000 | +0.00e+00 | 2 / 1 / 1 | PASS |
| 2 | cylinder r5 h10 n64 | 256 | 3 | 2 | 1 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 784.137 | 785.398 | +1.61e-03 | 1672 | 785.369 | -3.75e-05 | 3 / 0 / 42 | PASS |
| 3 | sphere r5 48x24 | 2208 | 9 | 0 | 0 | 0 / 0 / 0 / 0 | 9 / 2208 | 0 | 1 | 519.871 | 519.871 | +1.33e-14 | 2208 | 519.871 | -1.33e-14 | 169 / 301 / 208 | PASS |
| 4 | plate 40x30x5, 2 holes r3 n32 | 276 | 8 | 6 | 2 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 5719.07 | 5717.26 | -3.17e-04 | 3372 | 5717.27 | +1.85e-06 | 6 / 1 / 158 | PASS |
| 5 | plate + boss r4 h6 n32 | 142 | 8 | 7 | 1 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 6299.66 | 6301.59 | +3.07e-04 | 1688 | 6301.58 | -1.79e-06 | 4 / 1 / 47 | PASS |
| 6 | L shape (box + box) | 28 | 8 | 8 | 0 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 4000 | 4000 | +0.00e+00 | 24 | 4000 | +0.00e+00 | 2 / 1 / 1 | PASS |
| 7 | plate 80x80x6, 6 holes r3 n32 on a bolt circle | 804 | 12 | 6 | 6 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 37388.7 | 37382.1 | -1.75e-04 | 10092 | 37382.2 | +1.02e-06 | 16 / 3 / 719 | PASS |
| 8 | quarter disc (box & cylinder n64, partial wall) | 68 | 5 | 4 | 1 | 0 / 0 / 0 / 0 | 0 / 0 | 0 | 1 | 250.924 | 251.327 | +1.61e-03 | 424 | 251.318 | -3.73e-05 | 2 / 1 / 14 | PASS |
| 9 | bent bar 2x2x16 at 7, R3, 90 (faceted rings) | 508 | 6 | 4 | 0 | 0 / 0 / 0 / 0 | 2 / 252 | 0 | 1 | 63.9914 | 63.9914 | +1.11e-16 | 384 | 63.9914 | -1.11e-16 | 29 / 33 / 17 | PASS |
| 10 | crankshaft.ss (web v27, 1 body) | 258654 | 144 | 44 | 46 | 18 / 0 / 26 / 0 | 10 / 928 | 0 | 1 | 1.11258e+06 | 1.11312e+06 | +4.89e-04 | 82136 | 1.11258e+06 | -4.84e-04 | 3038 / 426 / 21429 | PASS |

## Step 8.1b (the owner's request: recover tori, spheres, cones so the crankshaft passes the gate)
What was added to `brep.cpp`: faces of revolution of any kind (cylinder, torus = a fillet round a circle, sphere, cone) with true circle edges; the
axis of a face comes from a flat neighbour (its normal and the ring's centre, fitted from the shared boundary) or from a neighbour already recovered;
cylinders with holes (rectangle + polyline hole wires); a final `ShapeFix_Shape`; sewing tolerance 1.5e-5 x diagonal (5 mm x 1e-3 on the crankshaft: the
web file's vertices are simplified by 2e-6 x diagonal and float rounded, so they sit that far from the true surfaces); a revolved face next to a face that
stays faceted is faceted too when the chords' sagitta is above half the sewing tolerance (coarse meshes: the UV sphere).

### The crankshaft against the owner's targets (case 10, host)
| Target | Result |
|---|---|
| no faceted faces | **not met: 10 of 144 faces (928 of 258,654 triangles, 0.36 %) stay faceted** |
| sewing 20 s or less | **met: sewing 0.4 s**, whole recovery 2.8 s (was 415 s) |
| result under 150,000 triangles | **met: 82,136** (the budget loop coarsened the angular deflection once) |
| check valid, 0 free edges | **met: 0 free edges, `BRepCheck_Analyzer` valid** (needs the final `ShapeFix_Shape`; without it 3 faces fail the check) |
| volume | B-rep +0.049 % over the web mesh; the meshed result is 1112.58 cm3 = the web file's 1112.58 cm3 (within 0.1 % of the owner's 1113 cm3 target) |
| recovered | 44 flat, 46 cylinders (9 with holes), 18 tori, 26 cones |

**Why 10 faces stay faceted:** they are the free-form blends round the oil-hole entries (ids 39, 40, 49, 50, 51, 63, 90, 91, 128, 129; 41 to 143 triangles
each, 250 to 820 mm2 of surface): each sits between two cylinders of different radius (23.1 and 19.3 mm) and the cross hole, so its profile is a
variable pipe-like blend, not a surface of revolution (the profile fits leave 1 to 2.6 mm of residual). Nothing in the app can make an analytic surface
for them without fitting a B-spline surface to the mesh.
What I tried: `BRepFill_Filling` through each face's boundary (code kept behind `SS_BREP_FILL=1`). It built 7 of 10 within 1 to 4 % of the mesh area,
but 3 came out on the wrong side or distorted (areas 6,440 and 32,546 mm2 against 800), one filled face fails the check, and the interior
points had no effect. Not robust, so off. A real fix is a mesh-driven B-spline fit per blend (parametrise, least squares, trim): a separate piece of
work, uncertain, and the blends are only the faces around the oil holes.

### What this means for fillet / chamfer / shell (8.2 to 8.4)
The 10 faceted faces are 0.36 % of the triangles; an operation whose selected edges do not touch them works as planned (the whole body is
recovered, the operation runs on exact faces, the result is meshed back). An operation that touches a faceted face is refused with a clear message.
The owner's crankshaft steps (Auto fillet R2.5 on the 18 circular edges, chamfer 1 mm) all work on flat and revolved faces.

## Gate verdict, for the owner
All ten corpus cases pass, including the web crankshaft, on every number the owner set except "no faceted faces": **10 free-form blend faces
(0.36 % of the triangles) stay faceted**. Options:
1. **Accept it** (my recommendation): start 8.2 (Fillet) with the OCCT shape kept for bodies OCCT made, the faceted faces refused as fillet / chamfer /
   shell targets, and a faceted-triangle limit (5,000) so the app never freezes.
2. **Fit B-spline surfaces to the free-form blends first** (step 8.1c, open-ended: parametrisation, fit, trim, then the same sewing check).
3. Stop here and drop the exact engine for bodies that contain such blends.

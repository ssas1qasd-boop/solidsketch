# M8 step 8.1: mesh to B-rep gate, results (2026-11-16)

Host run (x86_64 Linux, clang 18, OCCT V7_9_3 `-O1`, `bash scripts/host_tests_occt.sh`, runner `tests/host/run_occt_tests.cpp`, code
`sscore/src/occt/brep.cpp`). Not run on the phone yet. Pass rules per case: sewing leaves 0 free edges, `BRepCheck_Analyzer` valid,
B-rep volume against the mesh within 1e-9 (all flat) / 1e-6 (faceted) / 0.25 to 0.4 % (true cylinders replace n-gons), B-rep face count =
mesh face count when nothing is faceted, the meshed result (angular 0.03, 150,000-triangle budget) is a closed solid and within 5e-4 of the
B-rep volume.

| # | case | tris | faces | planar | cyl | faceted faces / tris | free edges | valid | V mesh | V brep | dV | round trip tris | V round trip | dV rt | ms build / sew / mesh | result |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | box 10x20x30 | 12 | 6 | 6 | 0 | 0 / 0 | 0 | 1 | 6000 | 6000 | +0.00e+00 | 12 | 6000 | +0.00e+00 | 3 / 2 / 2 | PASS |
| 2 | cylinder r5 h10 n64 | 256 | 3 | 2 | 1 | 0 / 0 | 0 | 1 | 784.137 | 785.398 | +1.61e-03 | 1672 | 785.369 | -3.75e-05 | 5 / 0 / 61 | PASS |
| 3 | sphere r5 48x24 (faceted) | 2208 | 9 | 0 | 0 | 9 / 2208 | 0 | 1 | 519.871 | 519.871 | +1.33e-14 | 2208 | 519.871 | -1.33e-14 | 264 / 369 / 249 | PASS |
| 4 | plate 40x30x5, 2 holes r3 n32 | 276 | 8 | 6 | 2 | 0 / 0 | 0 | 1 | 5719.07 | 5717.26 | -3.17e-04 | 3372 | 5717.27 | +1.85e-06 | 5 / 2 / 136 | PASS |
| 5 | plate + boss r4 h6 n32 | 142 | 8 | 7 | 1 | 0 / 0 | 0 | 1 | 6299.66 | 6301.59 | +3.07e-04 | 1688 | 6301.58 | -1.79e-06 | 3 / 1 / 49 | PASS |
| 6 | L shape (box + box) | 28 | 8 | 8 | 0 | 0 / 0 | 0 | 1 | 4000 | 4000 | +0.00e+00 | 24 | 4000 | +0.00e+00 | 2 / 1 / 1 | PASS |
| 7 | plate 80x80x6, 6 holes r3 n32 on a bolt circle | 804 | 12 | 6 | 6 | 0 / 0 | 0 | 1 | 37388.7 | 37382.1 | -1.75e-04 | 10092 | 37382.2 | +1.02e-06 | 12 / 2 / 630 | PASS |
| 8 | quarter disc (box & cylinder n64, partial wall) | 68 | 5 | 4 | 1 | 0 / 0 | 0 | 1 | 250.924 | 251.327 | +1.61e-03 | 424 | 251.318 | -3.73e-05 | 2 / 1 / 7 | PASS |
| 9 | bent bar 2x2x16 at 7, R3, 90 (faceted rings) | 508 | 6 | 4 | 0 | 2 / 252 | 0 | 1 | 63.9914 | 63.9914 | +1.11e-16 | 384 | 63.9914 | -1.11e-16 | 27 / 31 / 20 | PASS |
| 10 | crankshaft.ss (web v27, 1 body) | 258654 | 144 | 44 | 35 | 65 / 244206 | 0 | 1 | 1.11258e+06 | 1.11308e+06 | +4.49e-04 | 0 | 0 | -1.00e+00 | 20423 / 442020 / 0 | FAIL: round trip: over the triangle budget |

## What it shows
- **Flat faces, true cylinders (full walls, holes, bosses, a partial wall) and faceted rings/spheres all work**: cases 1 to 9 pass: closed,
  valid, 0 free edges, face counts equal, round trip within 4e-5 (a few ms to 0.7 s on the host).
- **True cylinders change the volume a little, by design**: the mesh's n-gon is inscribed in the true circle. A solid 64-gon becomes a true
  cylinder with +0.16 % volume (cases 2, 8); a 32-gon hole becomes a true round hole, which removes a little more material (plate -3e-4, bolt
  plate -1.8e-4); a boss adds (+3e-4). After a fillet or shell the whole body is re-meshed finer (angular 0.03, about 209 sides), so round
  parts move by up to about 0.16 % towards the true value. The owner's 0.1 % crankshaft rule (about 1113 cm3) is met by the web file itself
  (case 10: B-rep +0.045 %).
- **Faceted fallback does not scale.** Case 10 (the web's crankshaft): 258,654 triangles, 144 faces: 44 flat and 35 cylinders recovered, **45
  faces stay faceted and carry 230,877 triangles** (about 11,900 each, area 315.9 mm2: these are the R2.5 fillets, torus patches the web's
  exact engine meshed finely). One B-rep face per triangle: sewing took **415 to 442 s**, and the result is over the 150,000-triangle phone
  budget (the file itself is, too: 258,654). So bodies with many curved non-cylinder faces cannot go through recovery as it is.
- Other measured limits: a UV sphere (2,208 triangles, faceted) 0.35 s to sew; the bent bar 0.03 s.

## Gate verdict (my reading; the owner decides)
**GO for step 8.2 (Fillet) on bodies made of flat faces and cylinders**, with these decisions to take now:
1. **Keep the exact shape for bodies OCCT made** (the plan's fallback, only for those): after a fillet / chamfer / shell the body carries its
   `TopoDS_Shape` next to the mesh (kept through undo, dropped by any move or Manifold boolean), so the next OCCT operation does not need recovery
   and fillets (tori) are never recovered from a mesh. Costs memory (the shape) and a small History change. Recommended.
2. **No recovery of spheres, tori, cones in 8.2.** Faces that stay faceted are left as they are; a fillet / chamfer / shell whose edges touch a
   faceted face is refused with a clear message ("this body has curved faces the exact engine cannot edit"). Adding sphere / cone / torus
   recognition is a separate step (8.1b) if the owner's real parts need it after trying 8.2.
3. **A faceted limit:** refuse recovery above about 5,000 faceted triangles (sewing is about 1.5 ms per face on the host, a phone is 3 to 5
   times slower) so the app never freezes; the message says why. The crankshaft opened from the web file is beyond it; the crankshaft built
   natively in the 27 steps is not recovered at all while it is made with OCCT shapes kept (decision 1).
4. **Phone timing is not measured**: the numbers above are host numbers; the 20 s limit per operation stays and the first phone test of 8.2 reports
   real times.

If the owner prefers recovery of tori / spheres / cones first, that is 8.1b before 8.2 (fit each face, then build its patch with the right surface;
a torus patch has a non-rectangular boundary, so it needs trimming and is more work than the cylinders were).

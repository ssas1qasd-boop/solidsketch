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

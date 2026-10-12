# Geometry test corpus

The cases run on the phone (debug build: the native self-test dialog at app start, "Geometry tests"), from
`sscore/src/tests.cpp`, through the public C API. There is no host C++ compiler on the dev machine yet, so they do
not run on the PC.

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
| 13 | box − cylinder | box(-1,-1,-1,2,2,2) − cyl(0,0,-2, 0.5, 4, 64) | 8 − 2·prism(0.5, 64) | 1e-9 rel |
| 14 | box & sphere (inside) | box(-1,-1,-1,2,2,2) ∩ sphere(0,0,0, 2, 48x24) | 8 | exact |
| 15 | sphere − box | sphere(0,0,0, 2, 48x24) − box(-1,-1,-1,2,2,2) | V(sphere) − 8 | 1e-9 rel |
| 16 | identity A−C + A∩C | A = case 4, C = cyl(1.5,1,-1, 0.8, 5, 48) | V(A) = 15 | 1e-9 rel |
| 17 | identity A∪C + A∩C | same A, C | V(A) + V(C) | 1e-9 rel |
| 18 | plate minus 9 holes | box(0,0,0,10,10,2) − 9 × cyl(r 1, 32), one at a time | 200 − 9·2·prism(1, 32) | 1e-9 rel |

prism(r, n) = n/2 · r² · sin(2π/n) (area of the n-gon that `ss_cylinder` builds).

Model files (the owner's failing models, STL/OFF) go in this folder from milestone 4 on, with their expected
results added to this table.

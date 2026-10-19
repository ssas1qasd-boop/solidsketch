# Engine benchmark: CGAL vs Manifold (milestone 4)

**Status: done. Phone and PC numbers below. Owner's decision (2026-10-19): Manifold is the primary engine, CGAL stays
as a fallback (see "Decision" at the end).**

## How it was run
- Same cases, same C API, same sources as the phone: `sscore/src/bench.cpp` (the 22 self-tests from
  `sscore/src/tests.cpp` + 10 heavier cases), each case once on `SS_ENGINE_CGAL` and once on `SS_ENGINE_MANIFOLD`
  (`ss_boolean_engine`). Case list and expected volumes: `tests/models/README.md`.
- PC: Intel Core i5-6600T 2.7 GHz, 7.9 GB RAM, Windows 10; llvm-mingw clang 23.1, `-O2`, single-threaded (Manifold
  without TBB, as on the phone). `bash scripts/host_tests.sh --bench 120`; each case and engine in its own process,
  killed after 120 s. Run 2026-10-18 on an idle machine. Raw log: `logs/m4-host_bench-120s.log`.
- CGAL 6.2.1, exact kernel (Epeck) with Boost.Multiprecision (no GMP), corefinement + Nef fallback (unchanged M3 path).
  Manifold 3.5.4, double precision; inputs converted from our exact meshes to doubles and the result back.

## Columns
- **result**: OK = closed solid and the expected volume (exact for boxes, 1e-9 relative for round shapes); cases
  without an expected volume only need a closed solid. FAIL/TIMEOUT as stated.
- **booleans**: booleans that succeeded in the case.
- **engine ms**: time inside the boolean kernels only. CGAL: the whole `boolean_op` call. Manifold: the boolean
  itself, without converting meshes in and out.
- **check ms**: verifying every result: closed-solid test (`does_bound_a_volume`, a self-intersection test) and
  exact volume, done with CGAL's exact kernel for both engines.
- **total ms**: the whole case: building primitives, conversions, booleans, checks.
- **peak heap MB**: peak native heap above the start of the case, sampled every 1 ms (short spikes can be missed).
- **volume diff**: Manifold volume − CGAL volume (relative in brackets). "-" if one side has no volume.

## Summary (PC)
| | CGAL | Manifold |
|---|---|---|
| cases passed (of 32) | **27** | **32** |
| failed | 2 (cases 30, 31: "result is not a closed solid (Nef fallback)") | 0 |
| timed out (>120 s) | 3 (23 sphere − sphere 256x128, 24 plate − 60 holes one at a time, 26 ten chained booleans) | 0 |
| same three with 600 s | 23 still times out; 24 OK in 170 s (boolean 9.9 s + check 160 s); 26 OK in 138 s (2.1 s + 135 s) | 24: 1.3 s, 26: 0.14 s, 23: 5.0 s |
| volume agreement where both passed | | identical to the last digit in all 27 (checked to 17 digits on cases 14 and 21) |
| engine ms, 22 self-tests total | 639 | 64 |
| sphere − sphere 128x64: engine / check / total ms | 323 / 72,369 / 72,723 | 35 / 445 / 574 |
| plate − 60 holes as one tool: total ms, peak heap | 3,602 ms, 14.6 MB | 1,720 ms, 5.6 MB |

Observations (facts, not a recommendation):
1. **CGAL's cost appears after the boolean.** Its results carry lazily-exact coordinates; whatever uses them next
   (the check, the exact volume, the next boolean) pays for the exact arithmetic. That is why its check time is huge
   on curved inputs and why chained booleans (cases 24, 26) time out while one boolean of the same size does not
   (case 25). Manifold's results are plain doubles, so the same checks are fast.
2. **CGAL fails cases 30 and 31.** Subtracting octants leaves a body that is still connected but touches itself
   along an edge (30) or at a corner (31). Corefinement refuses such a result, and our M3 Nef fallback then cannot
   rebuild a closed mesh. This is a bug in our fallback, not proven to be a CGAL limit; not fixed in M4 because the
   CGAL path was to stay unchanged.
3. **Same volumes.** Where both engines finished, the volumes match exactly. Most cut points of these cases lie on
   planes the inputs already contain (box faces, z levels), so Manifold's double coordinates lose nothing there.
   The two sphere cases (22, 23) are the real test of rounding; 22 agrees to all printed digits.
4. **Triangle counts differ** (e.g. case 21: CGAL 3,708, Manifold 1,200): CGAL keeps the extra edges that
   corefinement adds, Manifold merges them away. Fewer triangles is not less accurate here (same volume).
5. **Memory:** Manifold uses less in most cases; it uses more on the large sphere cases (22: 16.4 vs 11.4 MB) and
   75 MB for the 256x128 case, which CGAL did not finish.
6. PC numbers are not phone numbers: a mid-range phone is typically several times slower, and the timeout is the
   same 120 s by default.

## Full results (PC, 120 s timeout)
| # | case | engine | result | closed | booleans | engine ms | check ms | total ms | peak heap MB | triangles | volume | volume diff vs CGAL |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 0 | box 2x2x2 | CGAL | OK | yes | 0 | 0.0 | 0.2 | 0.7 | 0.00 | 12 | 8 |  |
| 0 | box 2x2x2 | Manifold | OK | yes | 0 | 0.0 | 0.2 | 0.3 | 0.00 | 12 | 8 | +0 (+0.00e+00) |
| 1 | cylinder r1 h2 n64 | CGAL | OK | yes | 0 | 0.0 | 3.6 | 4.0 | 0.07 | 256 | 6.273096981 |  |
| 1 | cylinder r1 h2 n64 | Manifold | OK | yes | 0 | 0.0 | 3.5 | 3.9 | 0.07 | 256 | 6.273096981 | +0 (+0.00e+00) |
| 2 | sphere r1 48x24 | CGAL | OK | yes | 0 | 0.0 | 44.4 | 47.1 | 0.50 | 2208 | 4.158971436 |  |
| 2 | sphere r1 48x24 | Manifold | OK | yes | 0 | 0.0 | 43.5 | 46.1 | 0.49 | 2208 | 4.158971436 | +0 (+0.00e+00) |
| 3 | union overlap | CGAL | OK | yes | 1 | 1.3 | 0.4 | 1.9 | 0.06 | 36 | 15 |  |
| 3 | union overlap | Manifold | OK | yes | 1 | 0.4 | 0.4 | 1.3 | 0.05 | 36 | 15 | +0 (+0.00e+00) |
| 4 | union coplanar | CGAL | OK | yes | 1 | 2.0 | 0.7 | 2.9 | 0.07 | 44 | 12 |  |
| 4 | union coplanar | Manifold | OK | yes | 1 | 0.4 | 0.3 | 1.2 | 0.05 | 28 | 12 | +0 (+0.00e+00) |
| 5 | subtract corner | CGAL | OK | yes | 1 | 0.9 | 0.3 | 1.4 | 0.06 | 24 | 7 |  |
| 5 | subtract corner | Manifold | OK | yes | 1 | 0.3 | 0.3 | 1.1 | 0.05 | 24 | 7 | +0 (+0.00e+00) |
| 6 | intersect corner | CGAL | OK | yes | 1 | 0.9 | 0.2 | 1.3 | 0.06 | 12 | 1 |  |
| 6 | intersect corner | Manifold | OK | yes | 1 | 0.3 | 0.2 | 0.9 | 0.00 | 12 | 1 | +0 (+0.00e+00) |
| 7 | subtract through | CGAL | OK | yes | 1 | 1.2 | 0.5 | 2.0 | 0.06 | 48 | 6 |  |
| 7 | subtract through | Manifold | OK | yes | 1 | 0.4 | 0.4 | 1.2 | 0.05 | 32 | 6 | +0 (+0.00e+00) |
| 8 | subtract coplanar half | CGAL | OK | yes | 1 | 1.7 | 0.4 | 2.4 | 0.07 | 20 | 4 |  |
| 8 | subtract coplanar half | Manifold | OK | yes | 1 | 0.3 | 0.2 | 1.0 | 0.00 | 12 | 4 | +0 (+0.00e+00) |
| 9 | union identical | CGAL | OK | yes | 1 | 1.4 | 0.1 | 1.7 | 0.07 | 12 | 8 |  |
| 9 | union identical | Manifold | OK | yes | 1 | 0.6 | 0.1 | 1.2 | 0.05 | 12 | 8 | +0 (+0.00e+00) |
| 10 | subtract identical | CGAL | OK | yes | 1 | 1.3 | 0.0 | 1.5 | 0.07 | 0 | 0 |  |
| 10 | subtract identical | Manifold | OK | yes | 1 | 0.2 | 0.0 | 0.6 | 0.00 | 0 | 0 | +0 (+0.00e+00) |
| 11 | union touching faces | CGAL | OK | yes | 1 | 1.0 | 0.2 | 1.4 | 0.06 | 20 | 2 |  |
| 11 | union touching faces | Manifold | OK | yes | 1 | 0.6 | 0.3 | 1.7 | 0.06 | 20 | 2 | +0 (+0.00e+00) |
| 12 | union edge-touching (Nef) | CGAL | OK | yes | 1 | 10.7 | 0.2 | 11.2 | 0.24 | 24 | 2 |  |
| 12 | union edge-touching (Nef) | Manifold | OK | yes | 1 | 0.7 | 0.8 | 2.6 | 0.05 | 24 | 2 | +0 (+0.00e+00) |
| 13 | union corner-touching (Nef) | CGAL | OK | yes | 1 | 0.8 | 0.3 | 1.3 | 0.04 | 24 | 2 |  |
| 13 | union corner-touching (Nef) | Manifold | OK | yes | 1 | 0.4 | 0.3 | 1.2 | 0.05 | 24 | 2 | +0 (+0.00e+00) |
| 14 | box - cylinder | CGAL | OK | yes | 1 | 28.8 | 6.7 | 36.4 | 0.34 | 532 | 6.431725755 |  |
| 14 | box - cylinder | Manifold | OK | yes | 1 | 2.6 | 4.7 | 9.2 | 0.14 | 272 | 6.431725755 | +0 (+0.00e+00) |
| 15 | box & sphere (inside) | CGAL | OK | yes | 1 | 7.0 | 0.1 | 9.4 | 0.62 | 12 | 8 |  |
| 15 | box & sphere (inside) | Manifold | OK | yes | 1 | 0.4 | 0.2 | 6.5 | 0.25 | 12 | 8 | +0 (+0.00e+00) |
| 16 | sphere - box | CGAL | OK | yes | 1 | 8.5 | 39.5 | 92.0 | 0.87 | 2220 | 25.27177149 |  |
| 16 | sphere - box | Manifold | OK | yes | 1 | 2.6 | 45.4 | 95.4 | 0.99 | 2220 | 25.27177149 | +0 (+0.00e+00) |
| 17 | identity A-C + A&C | CGAL | OK | yes | 3 | 23.3 | 12.1 | 36.2 | 0.43 | 396 | 15 |  |
| 17 | identity A-C + A&C | Manifold | OK | yes | 3 | 3.1 | 4.6 | 9.8 | 0.15 | 208 | 15 | +0 (+0.00e+00) |
| 18 | identity A\|C + A&C | CGAL | OK | yes | 3 | 23.5 | 14.0 | 40.1 | 0.44 | 592 | 25.02441156 |  |
| 18 | identity A\|C + A&C | Manifold | OK | yes | 3 | 4.0 | 7.0 | 15.7 | 0.17 | 404 | 25.02441156 | +0 (+0.00e+00) |
| 19 | viewer box/cylinder 3 ops | CGAL | OK | yes | 3 | 203.2 | 29.4 | 237.4 | 1.88 | 272 | 8 |  |
| 19 | viewer box/cylinder 3 ops | Manifold | OK | yes | 3 | 7.6 | 16.5 | 31.9 | 0.20 | 272 | 8 | +0 (+0.00e+00) |
| 20 | viewer box/sphere 3 ops | CGAL | OK | yes | 3 | 85.0 | 506.9 | 660.5 | 1.58 | 1578 | 8 |  |
| 20 | viewer box/sphere 3 ops | Manifold | OK | yes | 3 | 12.9 | 111.8 | 228.8 | 1.58 | 1406 | 8 | +0 (+0.00e+00) |
| 21 | plate minus 9 holes | CGAL | OK | yes | 9 | 236.5 | 482.2 | 721.2 | 2.14 | 3708 | 143.8139873 |  |
| 21 | plate minus 9 holes | Manifold | OK | yes | 9 | 26.4 | 15.4 | 58.1 | 0.59 | 1200 | 143.8139873 | +0 (+0.00e+00) |
| 22 | sphere - sphere 128x64 | CGAL | OK | yes | 1 | 322.9 | 72368.8 | 72722.8 | 11.44 | 23602 | 2.555305549 |  |
| 22 | sphere - sphere 128x64 | Manifold | OK | yes | 1 | 35.3 | 444.5 | 573.7 | 16.37 | 23046 | 2.555305549 | +0 (+0.00e+00) |
| 23 | sphere - sphere 256x128 | CGAL | TIMEOUT >120 s | - | - | - | - | - | - | - | - |  |
| 23 | sphere - sphere 256x128 | Manifold | OK | yes | 1 | 133.0 | 1808.5 | 2336.0 | 75.00 | 91436 | 2.556928701 | - |
| 24 | plate - 60 holes, one at a time | CGAL | TIMEOUT >120 s | - | - | - | - | - | - | - | - |  |
| 24 | plate - 60 holes, one at a time | Manifold | OK | yes | 60 | 916.1 | 181.0 | 1945.7 | 5.58 | 7932 | 34754.26582 | - |
| 25 | plate - 60 holes as one tool | CGAL | OK | yes | 60 | 3314.4 | 258.9 | 3601.5 | 14.63 | 15644 | 34754.26582 |  |
| 25 | plate - 60 holes as one tool | Manifold | OK | yes | 60 | 523.7 | 130.0 | 1720.1 | 5.61 | 7932 | 34754.26582 | +0 (+0.00e+00) |
| 26 | 10 chained booleans | CGAL | TIMEOUT >120 s | - | - | - | - | - | - | - | - |  |
| 26 | 10 chained booleans | Manifold | OK | yes | 10 | 44.1 | 29.6 | 124.2 | 1.57 | 1786 | 43.46260786 | - |
| 27 | coplanar: hole as tall as plate | CGAL | OK | yes | 1 | 28.9 | 3.6 | 33.0 | 0.28 | 276 | 174.9076121 |  |
| 27 | coplanar: hole as tall as plate | Manifold | OK | yes | 1 | 1.8 | 3.3 | 6.5 | 0.12 | 272 | 174.9076121 | +0 (+0.00e+00) |
| 28 | coplanar: 10 boxes in a row | CGAL | OK | yes | 9 | 4.9 | 0.6 | 5.8 | 0.06 | 84 | 10 |  |
| 28 | coplanar: 10 boxes in a row | Manifold | OK | yes | 9 | 2.3 | 0.6 | 4.7 | 0.05 | 84 | 10 | +0 (+0.00e+00) |
| 29 | coplanar: overlapping slabs | CGAL | OK | yes | 1 | 1.3 | 0.5 | 2.0 | 0.07 | 40 | 28 |  |
| 29 | coplanar: overlapping slabs | Manifold | OK | yes | 1 | 0.4 | 0.3 | 1.2 | 0.05 | 36 | 28 | +0 (+0.00e+00) |
| 30 | subtract leaves edge-touching | CGAL | FAIL: boolean: result is not a closed solid (Nef fallback) | no | 1 | 1.3 | 0.0 | 26.5 | 0.36 | - | - |  |
| 30 | subtract leaves edge-touching | Manifold | OK | yes | 6 | 2.4 | 0.7 | 4.4 | 0.06 | 24 | 2 | - |
| 31 | subtract leaves corner-touching | CGAL | FAIL: boolean: result is not a closed solid (Nef fallback) | no | 1 | 1.4 | 0.0 | 17.6 | 0.32 | - | - |  |
| 31 | subtract leaves corner-touching | Manifold | OK | yes | 6 | 2.2 | 0.3 | 3.6 | 0.06 | 24 | 2 | - |

## CGAL timeouts rerun with 600 s
`build/host/sscore_bench.exe 600 23 24 26` (same machine, idle, one process per case and engine). Raw log:
`logs/m4-host_bench-600s.log`. Given time, CGAL finishes 24 and 26 (correct volumes, identical to Manifold), almost
all of it in checking the lazily-exact results; it does not finish 23 in 10 minutes.

| # | case | engine | result | closed | booleans | engine ms | check ms | total ms | peak heap MB | triangles | volume | volume diff vs CGAL |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 23 | sphere - sphere 256x128 | CGAL | TIMEOUT >600 s | - | - | - | - | - | - | - | - |  |
| 23 | sphere - sphere 256x128 | Manifold | OK | yes | 1 | 168.7 | 4263.8 | 4996.3 | 83.27 | 91436 | 2.556928701 | - |
| 24 | plate - 60 holes, one at a time | CGAL | OK | yes | 60 | 9929.3 | 159872.9 | 169851.9 | 23.06 | 36536 | 34754.26582 |  |
| 24 | plate - 60 holes, one at a time | Manifold | OK | yes | 60 | 624.9 | 88.0 | 1279.6 | 4.44 | 7932 | 34754.26582 | +0 (+0.00e+00) |
| 26 | 10 chained booleans | CGAL | OK | yes | 10 | 2124.2 | 135478.1 | 137613.3 | 6.82 | 8806 | 43.46260786 |  |
| 26 | 10 chained booleans | Manifold | OK | yes | 10 | 50.4 | 34.8 | 144.0 | 1.18 | 1786 | 43.46260786 | +0 (+0.00e+00) |

## Phone results (owner, Samsung SM-S938B)
Run by the owner on 2026-10-18 with the debug build's Benchmark screen (`dist/solidsketch-m4-2026-10-18.apk`), pasted
from its Copy button. Same cases and sources as the PC run.

| | CGAL | Manifold |
|---|---|---|
| cases passed (of 32) | **26** | **32** |
| failed | 2 (30, 31: "result is not a closed solid (Nef fallback)") | 0 |
| timed out (>120 s) | 4 (22, 23, 24, 26) | 0 |
| volume agreement where both passed | | identical in all 26 |
| engine ms, 22 self-tests total | 843 | 67 |
| slowest Manifold case (total) | | 24 plate − 60 holes one at a time: 2.4 s; 23 sphere − sphere 256x128: 2.4 s |
| highest peak heap | 18.5 MB (25) | 86.8 MB (23, sphere − sphere 256x128, 91,436 triangles) |

Compared with the PC: this phone is about as fast as the i5-6600T (often slightly slower for CGAL's exact arithmetic,
e.g. case 21 engine 337 vs 237 ms). Case 22 (CGAL) finished on the PC in 72.7 s and timed out on the phone, so CGAL
passes one case fewer there. A mid-range phone will be slower than this flagship.

### Conclusion
- Manifold passed every case, CGAL failed 2 and timed out on 4. Where both finished, the volumes are identical.
- Manifold is about 3x to 30x faster in the booleans, and its results are cheap to use afterwards (no lazy exact
  arithmetic), so whole cases are faster still (case 21: 69 ms vs 998 ms).
- Manifold's memory use is the one cost: up to 87 MB for a 91k-triangle sphere − sphere (case 23).
- Cases 30/31 (6 booleans for Manifold, 1 for CGAL): see "Cases 30 and 31" below.

### Cases 30 and 31: why 6 booleans vs 1, and is Manifold's result right?
Both cases start from a 2x2x2 cube and subtract six of its eight unit octants **one at a time** (octant k is the
unit cube at (k&1, (k>>1)&1, (k>>2)&1)), keeping octant 0 and octant 3 = (1,1,0) (case 30) or octant 7 = (1,1,1)
(case 31). The "booleans" column counts the booleans that **succeeded** before the case ended.
- **Manifold: 6** = all six subtractions succeeded.
- **CGAL: 1** = the first subtraction (octant 1) succeeded, the second failed and the case stopped there. After
  octants 1 and 2 are gone, the bottom layer holds octants 0 and 3, which touch only along the vertical edge x=y=1,
  0<=z<=1, while the full top layer still joins them into one body. Four faces meet at that edge (a non-manifold
  edge). Corefinement refuses such a result by design, and our Nef fallback cannot turn it back into a closed mesh
  ("result is not a closed solid (Nef fallback)"). Both cases reach that state at the second subtraction, which is
  why both show 1. It is a gap in our fallback, not in exact arithmetic (Known problems in `docs/PROGRESS.md`).
- **Manifold's result is correct.** Expected: two unit cubes, octant 0 and octant 3 (touching along an edge) or
  octant 0 and octant 7 (touching at a corner), volume 2. Measured on the phone and the PC: closed, volume
  2.000000000, 24 triangles (= 2 cubes x 6 faces x 2). Two self-tests added in M4b check it on the app's path,
  triangle by triangle ("two cubes left, touching along an edge" / "... at a corner", `sscore/src/tests.cpp`): every
  triangle lies on a face of one of the two expected cubes, and each cube's triangles enclose exactly volume 1.
  Both pass on the PC.

```
SolidSketch engine benchmark, 2026-10-18 22:03
Device: samsung SM-S938B, Android 17 (API 37), arm64-v8a
Core: sscore 0.1.0 | arm64-v8a | clang 21.0 | C++17 | one process per case and engine, timeout 120 s

| # | case | engine | result | closed | booleans | engine ms | check ms | total ms | peak heap MB | triangles | volume | volume diff vs CGAL |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 0 | box 2x2x2 | CGAL | OK | yes | 0 | 0.0 | 0.2 | 0.5 | 0.00 | 12 | 8.000000000 |  |
| 0 | box 2x2x2 | Manifold | OK | yes | 0 | 0.0 | 0.2 | 0.2 | 0.01 | 12 | 8.000000000 | +0.00 (+0.00e+00) |
| 1 | cylinder r1 h2 n64 | CGAL | OK | yes | 0 | 0.0 | 4.5 | 5.1 | 0.13 | 256 | 6.273096981 |  |
| 1 | cylinder r1 h2 n64 | Manifold | OK | yes | 0 | 0.0 | 4.6 | 5.1 | 0.09 | 256 | 6.273096981 | +0.00 (+0.00e+00) |
| 2 | sphere r1 48x24 | CGAL | OK | yes | 0 | 0.0 | 55.3 | 59.2 | 0.63 | 2208 | 4.158971436 |  |
| 2 | sphere r1 48x24 | Manifold | OK | yes | 0 | 0.0 | 55.0 | 58.4 | 0.63 | 2208 | 4.158971436 | +0.00 (+0.00e+00) |
| 3 | union overlap | CGAL | OK | yes | 1 | 1.1 | 0.7 | 1.9 | 0.07 | 36 | 15.00000000 |  |
| 3 | union overlap | Manifold | OK | yes | 1 | 0.4 | 0.5 | 1.3 | 0.02 | 36 | 15.00000000 | +0.00 (+0.00e+00) |
| 4 | union coplanar | CGAL | OK | yes | 1 | 1.8 | 1.0 | 2.8 | 0.08 | 44 | 12.00000000 |  |
| 4 | union coplanar | Manifold | OK | yes | 1 | 0.3 | 0.3 | 0.8 | 0.00 | 28 | 12.00000000 | +0.00 (+0.00e+00) |
| 5 | subtract corner | CGAL | OK | yes | 1 | 0.5 | 0.4 | 0.9 | 0.00 | 24 | 7.000000000 |  |
| 5 | subtract corner | Manifold | OK | yes | 1 | 0.2 | 0.3 | 0.6 | 0.01 | 24 | 7.000000000 | +0.00 (+0.00e+00) |
| 6 | intersect corner | CGAL | OK | yes | 1 | 0.4 | 0.3 | 0.8 | 0.01 | 12 | 1.000000000 |  |
| 6 | intersect corner | Manifold | OK | yes | 1 | 0.1 | 0.2 | 0.5 | 0.01 | 12 | 1.000000000 | +0.00 (+0.00e+00) |
| 7 | subtract through | CGAL | OK | yes | 1 | 0.9 | 0.8 | 1.7 | 0.04 | 48 | 6.000000000 |  |
| 7 | subtract through | Manifold | OK | yes | 1 | 0.2 | 0.4 | 0.8 | 0.01 | 32 | 6.000000000 | +0.00 (+0.00e+00) |
| 8 | subtract coplanar half | CGAL | OK | yes | 1 | 1.3 | 0.7 | 2.1 | 0.06 | 20 | 4.000000000 |  |
| 8 | subtract coplanar half | Manifold | OK | yes | 1 | 0.2 | 0.2 | 0.5 | 0.00 | 12 | 4.000000000 | +0.00 (+0.00e+00) |
| 9 | union identical | CGAL | OK | yes | 1 | 1.1 | 0.2 | 1.3 | 0.04 | 12 | 8.000000000 |  |
| 9 | union identical | Manifold | OK | yes | 1 | 0.3 | 0.1 | 0.6 | 0.00 | 12 | 8.000000000 | +0.00 (+0.00e+00) |
| 10 | subtract identical | CGAL | OK | yes | 1 | 1.0 | 0.0 | 1.0 | 0.00 | 0 | 0.000000000 |  |
| 10 | subtract identical | Manifold | OK | yes | 1 | 0.5 | 0.0 | 0.6 | 0.05 | 0 | 0.000000000 | +0.00 (+0.00e+00) |
| 11 | union touching faces | CGAL | OK | yes | 1 | 0.8 | 0.2 | 1.1 | 0.00 | 20 | 2.000000000 |  |
| 11 | union touching faces | Manifold | OK | yes | 1 | 0.2 | 0.2 | 0.7 | 0.00 | 20 | 2.000000000 | +0.00 (+0.00e+00) |
| 12 | union edge-touching (Nef) | CGAL | OK | yes | 1 | 6.9 | 0.2 | 7.2 | 0.34 | 24 | 2.000000000 |  |
| 12 | union edge-touching (Nef) | Manifold | OK | yes | 1 | 0.2 | 0.4 | 0.8 | 0.02 | 24 | 2.000000000 | +0.00 (+0.00e+00) |
| 13 | union corner-touching (Nef) | CGAL | OK | yes | 1 | 0.9 | 0.4 | 1.3 | 0.07 | 24 | 2.000000000 |  |
| 13 | union corner-touching (Nef) | Manifold | OK | yes | 1 | 0.2 | 0.3 | 0.7 | 0.05 | 24 | 2.000000000 | +0.00 (+0.00e+00) |
| 14 | box - cylinder | CGAL | OK | yes | 1 | 36.2 | 9.2 | 45.9 | 0.57 | 536 | 6.431725755 |  |
| 14 | box - cylinder | Manifold | OK | yes | 1 | 2.2 | 5.2 | 8.6 | 0.22 | 272 | 6.431725755 | +0.00 (+0.00e+00) |
| 15 | box & sphere (inside) | CGAL | OK | yes | 1 | 14.5 | 0.2 | 18.0 | 0.69 | 12 | 8.000000000 |  |
| 15 | box & sphere (inside) | Manifold | OK | yes | 1 | 0.5 | 0.2 | 8.6 | 1.15 | 12 | 8.000000000 | +0.00 (+0.00e+00) |
| 16 | sphere - box | CGAL | OK | yes | 1 | 15.6 | 56.5 | 128.5 | 1.00 | 2220 | 25.27177149 |  |
| 16 | sphere - box | Manifold | OK | yes | 1 | 2.5 | 65.2 | 132.1 | 1.81 | 2220 | 25.27177149 | +0.00 (+0.00e+00) |
| 17 | identity A-C + A&C | CGAL | OK | yes | 3 | 34.2 | 15.2 | 49.8 | 0.59 | 396 | 15.00000000 |  |
| 17 | identity A-C + A&C | Manifold | OK | yes | 3 | 3.4 | 6.4 | 11.7 | 0.19 | 208 | 15.00000000 | +0.00 (+0.00e+00) |
| 18 | identity A\|C + A&C | CGAL | OK | yes | 3 | 34.8 | 18.5 | 56.6 | 0.53 | 592 | 25.02441156 |  |
| 18 | identity A\|C + A&C | Manifold | OK | yes | 3 | 4.1 | 10.0 | 19.5 | 0.25 | 404 | 25.02441156 | +0.00 (+0.00e+00) |
| 19 | viewer box/cylinder 3 ops | CGAL | OK | yes | 3 | 258.8 | 38.0 | 302.1 | 2.99 | 272 | 8.000000000 |  |
| 19 | viewer box/cylinder 3 ops | Manifold | OK | yes | 3 | 7.6 | 21.9 | 38.8 | 0.27 | 272 | 8.000000000 | +0.00 (+0.00e+00) |
| 20 | viewer box/sphere 3 ops | CGAL | OK | yes | 3 | 95.1 | 628.9 | 809.6 | 2.08 | 1578 | 8.000000000 |  |
| 20 | viewer box/sphere 3 ops | Manifold | OK | yes | 3 | 15.4 | 139.7 | 286.1 | 2.84 | 1406 | 8.000000000 | +0.00 (+0.00e+00) |
| 21 | plate minus 9 holes | CGAL | OK | yes | 9 | 337.1 | 656.9 | 997.5 | 3.22 | 3708 | 143.8139873 |  |
| 21 | plate minus 9 holes | Manifold | OK | yes | 9 | 28.8 | 19.7 | 69.1 | 0.92 | 1200 | 143.8139873 | +0.00 (+0.00e+00) |
| 22 | sphere - sphere 128x64 | CGAL | TIMEOUT >120 s | - | - | - | - | - | - | - | - |  |
| 22 | sphere - sphere 128x64 | Manifold | OK | yes | 1 | 41.3 | 469.0 | 639.0 | 20.88 | 23046 | 2.555305549 | - |
| 23 | sphere - sphere 256x128 | CGAL | TIMEOUT >120 s | - | - | - | - | - | - | - | - |  |
| 23 | sphere - sphere 256x128 | Manifold | OK | yes | 1 | 135.5 | 1741.0 | 2369.5 | 86.80 | 91436 | 2.556928701 | - |
| 24 | plate - 60 holes, one at a time | CGAL | TIMEOUT >120 s | - | - | - | - | - | - | - | - |  |
| 24 | plate - 60 holes, one at a time | Manifold | OK | yes | 60 | 1038.2 | 198.2 | 2397.4 | 5.97 | 7932 | 34754.26582 | - |
| 25 | plate - 60 holes as one tool | CGAL | OK | yes | 60 | 5362.3 | 394.7 | 5782.8 | 18.54 | 15644 | 34754.26582 |  |
| 25 | plate - 60 holes as one tool | Manifold | OK | yes | 60 | 468.7 | 197.1 | 1765.4 | 6.96 | 7932 | 34754.26582 | +0.00 (+0.00e+00) |
| 26 | 10 chained booleans | CGAL | TIMEOUT >120 s | - | - | - | - | - | - | - | - |  |
| 26 | 10 chained booleans | Manifold | OK | yes | 10 | 71.3 | 60.0 | 230.7 | 2.07 | 1786 | 43.46260786 | - |
| 27 | coplanar: hole as tall as plate | CGAL | OK | yes | 1 | 22.5 | 9.0 | 32.3 | 0.46 | 276 | 174.9076121 |  |
| 27 | coplanar: hole as tall as plate | Manifold | OK | yes | 1 | 2.7 | 6.7 | 11.4 | 0.20 | 272 | 174.9076121 | +0.00 (+0.00e+00) |
| 28 | coplanar: 10 boxes in a row | CGAL | OK | yes | 9 | 10.6 | 1.4 | 12.5 | 0.05 | 84 | 10.00000000 |  |
| 28 | coplanar: 10 boxes in a row | Manifold | OK | yes | 9 | 3.0 | 1.4 | 7.2 | 0.05 | 84 | 10.00000000 | +0.00 (+0.00e+00) |
| 29 | coplanar: overlapping slabs | CGAL | OK | yes | 1 | 1.4 | 1.2 | 2.7 | 0.05 | 40 | 28.00000000 |  |
| 29 | coplanar: overlapping slabs | Manifold | OK | yes | 1 | 0.4 | 0.6 | 1.4 | 0.02 | 36 | 28.00000000 | +0.00 (+0.00e+00) |
| 30 | subtract leaves edge-touching | CGAL | FAIL: boolean: result is not a closed solid (Nef fallback) | no | 1 | 1.1 | 0.0 | 30.9 | 0.45 | - | - |  |
| 30 | subtract leaves edge-touching | Manifold | OK | yes | 6 | 3.6 | 0.6 | 6.8 | 0.04 | 24 | 2.000000000 | - |
| 31 | subtract leaves corner-touching | CGAL | FAIL: boolean: result is not a closed solid (Nef fallback) | no | 1 | 1.2 | 0.0 | 26.8 | 0.54 | - | - |  |
| 31 | subtract leaves corner-touching | Manifold | OK | yes | 6 | 2.8 | 0.5 | 4.8 | 0.04 | 24 | 2.000000000 | - |
```

## Decision
Owner, 2026-10-19 (`docs/m4-phone-decision.md`): **Manifold is the primary engine; CGAL stays as a fallback.** Every
boolean runs on Manifold first; CGAL runs only if Manifold throws or its result fails the check, off the UI thread,
with a time limit and a Cancel button. Open item for the owner: the CGAL GPL-3 licensing question (commercial license
from GeometryFactory, or drop CGAL) must be settled before any paid release; see `docs/LICENSES.md`.

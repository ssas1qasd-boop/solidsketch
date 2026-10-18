Phone benchmark is done (Samsung SM-S938B). Full table below.

Summary: Manifold 32/32 OK and closed. CGAL 26/32: TIMEOUT >120 s on cases 22, 23, 24, 26, and FAIL (result not a closed solid) on 30 and 31. Wherever both engines succeeded, the volumes match exactly. Manifold is roughly 3x to 30x faster.

My decision: Manifold is the primary engine and CGAL stays as a fallback.
1. Save the phone table to docs/BENCHMARK.md with a short conclusion, and record the decision in docs/PROGRESS.md and CLAUDE.md. The CGAL GPL-3 licensing question stays open and is mine to decide before any paid release; note it as an open item.
2. Every boolean runs on Manifold first. Fall back to CGAL only if Manifold throws, or if its result fails the check (not a closed solid, or empty when it should not be).
3. The CGAL fallback must never freeze the app: run it off the UI thread with a time limit (propose a value, for example 10 s) and make it cancellable. If it times out or also fails, show a clear message and leave the model unchanged.
4. Log which engine produced each result (debug log only), so we can see how often the fallback actually runs.
5. Add host tests for the fallback path: one case where Manifold is forced to fail and CGAL succeeds, and one where both fail and the model stays unchanged.
6. Explain one thing in the table: on cases 30 and 31, Manifold reports 6 booleans and CGAL reports 1. Confirm that the Manifold result there is correct (two solids touching along an edge or at a corner, volume 2).
7. Case 23 used 87 MB of heap. Suggest a simple guard for low-memory phones (for example, a triangle or memory limit with a clear message), and tell me before you add it.
8. Run all checks (host tests, release check, verify_state). Report the release APK size, and copy the debug APK to dist/.
Then stop and wait for me before starting the next milestone.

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

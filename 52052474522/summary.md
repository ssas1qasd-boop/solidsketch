# Emulator check 2026-12-27T04:13:03Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69169003 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 11.2 | open ok 10637 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Native clay tests | fail | 3.1 | native fail 2489 5 cases FAIL lattice on a part: only the framed part of a box bulges, every point outside stays exactly where it was  bulges by up to 5: top 21.296297  83 ms · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 3 | Clear all | ok | 1.1 | clear-all ok 302  · status= · toast=Cleared — Undo brings it back · bodies= |
| 4 | Box 100x40x30 | ok | 1.1 | box ok 806 100.0x40.0x30.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 24=120000.000 |
| 5 | Lattice on the box | ok | 1.0 | part ok 875  · status= · toast=Lattice deform · tap control points, then drag the gizmo · bodies=Extrusion 24=120000.000 |
| 6 |   only the part x 30-70 on top | ok | 1.0 | part ok 898 8218 triangles · status= · toast=Lattice deform · tap control points, then drag the gizmo · bodies=Extrusion 24=120000.000 |
| 7 |   its middle top point up 12 | ok | 1.1 | part ok 604  · status= · toast= · bodies=Extrusion 24=120000.000 |
| 8 |   moved | ok | 1.0 | part ok 802  · status= · toast= · bodies=Extrusion 24=120000.000 |
| 9 |   Apply | ok | 1.0 | part ok 995  · status= · toast=Lattice deform applied · Undo takes it back · bodies=Extrusion 24=121305.486 |
| 10 |   volume outside unchanged | fail | 1.0 | bounds fail 356 0.00, 200.00, 0.00, 100.00, 240.00, 32.64 · status= · toast=Lattice deform applied · Undo takes it back · bodies=Extrusion 24=121305.486 |
| 11 | Undo | ok | 1.1 | undo ok 303  · status= · toast=Undo · Lattice on a part · bodies=Extrusion 24=120000.000 |
| 12 |   the box again | ok | 1.0 | volume ok 300 120000.0 · status= · toast=Undo · Lattice on a part · bodies=Extrusion 24=120000.000 |
| 13 | Redo | ok | 1.1 | redo ok 360  · status= · toast=Redo · Lattice on a part · bodies=Extrusion 24=121305.486 |
| 14 | Clear all | ok | 1.1 | clear-all ok 302  · status= · toast=Cleared — Undo brings it back · bodies= |
| 15 | Box 60x40x30 | ok | 1.1 | box ok 881 60.0x40.0x30.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 25=72000.000 |
| 16 | Clay on the box, 3 parts a side | ok | 1.0 | clay ok 959 56 points · status=1 body · 10,800 mm² · 72,000 mm³ · toast=Done · the new body is kept · bodies=Extrusion 25=72000.000 |
| 17 |   Smooth 3 | ok | 1.1 | clay ok 807 56 points, 0 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 18 |   top points: the middle four | ok | 1.1 | clay ok 605 56 points, 4 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 19 |   up 15 | ok | 1.1 | clay ok 808 56 points, 4 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 20 |   edges | ok | 1.1 | clay ok 604 56 points, 4 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 21 |   the ones along the front, wider | ok | 1.1 | clay ok 603 56 points, 24 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 22 |   scaled | ok | 1.1 | clay ok 807 56 points, 24 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 23 |   Undo step | ok | 1.1 | clay ok 804 56 points, 24 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 24 |   faces: the end | ok | 1.1 | clay ok 604 56 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 25 |   picked | ok | 1.1 | clay ok 603 56 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 26 |   Inset 3 (the rim) | ok | 1.1 | clay ok 826 68 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 27 |   Extrude -15 (a hollow) | ok | 1.1 | clay ok 807 80 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 28 |   Extrude out: the other end | ok | 1.1 | clay ok 605 80 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 29 |   out 12 | ok | 1.1 | clay ok 1020 92 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 30 |   narrower | ok | 1.1 | clay ok 805 92 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 31 |   soft selection | ok | 1.1 | clay ok 602 92 points, 16 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 32 |   one top point | ok | 1.1 | clay ok 601 92 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 33 |   soft 25 | ok | 1.1 | clay ok 602 92 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 34 |   Apply | ok | 1.1 | clay ok 744 92 points, 1 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=Extrusion 25=78394.571 |
| 35 |   volume | ok | 1.0 | status ok 397  · status= · toast= · bodies=Extrusion 25=78394.571 |
| 36 | Save | ok | 2.1 | save ok 1104 105472 bytes · status= · toast=Saved model.ss · 103 KB · bodies=Extrusion 25=78394.571 |
| 37 | Clear all | ok | 1.1 | clear-all ok 303  · status= · toast=Cleared — Undo brings it back · bodies= |
| 38 | Open it again | ok | 1.0 | open ok 831 clay.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 25=78394.570 |
| 39 |   Clay goes on where it was | fail | 1.0 | clay fail 738 null points · status=1 body · 11,951.196 mm² · 78,394.57 mm³ · toast=This body cannot be shaped · bodies=Extrusion 25=78394.570 |
| 40 |   Cancel | ok | 1.0 | clay ok 362  · status=1 body · 11,951.196 mm² · 78,394.57 mm³ · toast= · bodies=Extrusion 25=78394.570 |
| 41 | Clear all | ok | 1.1 | clear-all ok 301  · status= · toast=Cleared — Undo brings it back · bodies= |
| 42 | Box 30x30x10 | ok | 1.1 | box ok 804 30.0x30.0x10.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 26=9000.000 |
| 43 | Clay, 3 x 3 x 1 | ok | 1.0 | clay ok 809 32 points · status=1 body · 3,000 mm² · 9,000 mm³ · toast=Done · the new body is kept · bodies=Extrusion 26=9000.000 |
| 44 |   faces | ok | 1.1 | clay ok 603 32 points, 0 picked · status=1 body · 3,000 mm² · 9,000 mm³ · toast= · bodies=Extrusion 26=9000.000 |
| 45 |   the middle one on top and below | ok | 1.1 | clay ok 603 32 points, 2 picked · status=1 body · 3,000 mm² · 9,000 mm³ · toast= · bodies=Extrusion 26=9000.000 |
| 46 |   Bridge: a hole through | ok | 1.1 | clay ok 809 32 points, 0 picked · status=1 body · 3,000 mm² · 9,000 mm³ · toast= · bodies=Extrusion 26=9000.000 |
| 47 |   Smooth 3 | ok | 1.1 | clay ok 803 32 points, 0 picked · status=1 body · 3,000 mm² · 9,000 mm³ · toast= · bodies=Extrusion 26=9000.000 |
| 48 |   Apply | ok | 1.1 | clay ok 655 32 points, 0 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=Extrusion 26=5686.467 |
| 49 | Clear all | ok | 1.1 | clear-all ok 302  · status= · toast=Cleared — Undo brings it back · bodies= |
| 50 | Box 40x40x40 | ok | 1.1 | box ok 804 40.0x40.0x40.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 27=64000.000 |
| 51 | Clay: a ball round it | ok | 1.0 | clay ok 822 98 points · status=1 body · 9,600 mm² · 64,000 mm³ · toast=Done · the new body is kept · bodies=Extrusion 27=64000.000 |
| 52 |   longer | fail | 1.0 | clay fail 602 unknown · status=1 body · 9,600 mm² · 64,000 mm³ · toast= · bodies=Extrusion 27=64000.000 |
| 53 |   2.2 times along x | ok | 1.0 | clay ok 601 98 points, 0 picked · status=1 body · 9,600 mm² · 64,000 mm³ · toast= · bodies=Extrusion 27=64000.000 |
| 54 |   Apply | ok | 1.1 | clay ok 650 98 points, 0 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=Extrusion 27=33372.444 |
| 55 | Lattice on a part of the ball | ok | 1.0 | part ok 869  · status= · toast=Lattice deform · tap control points, then drag the gizmo · bodies=Extrusion 27=33372.444 |
| 56 |   the front third | ok | 1.0 | part ok 837 3072 triangles · status= · toast=Lattice deform · tap control points, then drag the gizmo · bodies=Extrusion 27=33372.444 |
| 57 |   its end points out | ok | 1.1 | part ok 684  · status= · toast= · bodies=Extrusion 27=33372.444 |
| 58 |   pulled | ok | 1.0 | part ok 836  · status= · toast= · bodies=Extrusion 27=33372.444 |
| 59 |   Apply | ok | 1.0 | part ok 948  · status= · toast=Lattice deform applied · Undo takes it back · bodies=Extrusion 27=33372.444 |
| 60 |   still has its cage | fail | 1.0 | clay fail 676 null points · status=1 body · 5,015.913 mm² · 33,372.444 mm³ · toast=This body cannot be shaped · bodies=Extrusion 27=33372.444 |
| 61 |   Cancel | ok | 1.0 | clay ok 334  · status=1 body · 5,015.913 mm² · 33,372.444 mm³ · toast=This body cannot be shaped · bodies=Extrusion 27=33372.444 |

Crash / ANR: none
App still running at the end: 2387

Timings (SSTIME, M8 gap 2):
- Open model.ss 7931 ms
- Open model.ss 385 ms
STEP clay.ss: 105472 bytes, starts with: �����
Video pieces: 2

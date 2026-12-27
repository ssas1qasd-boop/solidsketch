# Emulator check 2026-12-27T10:03:30Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69187419 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 9.1 | open ok 8566 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Native clay tests | ok | 2.1 | native ok 1961 6 cases  · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 3 | Clear all | ok | 1.0 | clear-all ok 302  · status= · toast=Cleared — Undo brings it back · bodies= |
| 4 | Box 100x40x30 | ok | 1.1 | box ok 810 100.0x40.0x30.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 24=120000.000 |
| 5 | Lattice on the box | ok | 1.0 | part ok 887  · status= · toast=Lattice deform · tap control points, then drag the gizmo · bodies=Extrusion 24=120000.000 |
| 6 |   only the part x 30-70 on top | ok | 1.0 | part ok 897 8218 triangles · status= · toast=Lattice deform · tap control points, then drag the gizmo · bodies=Extrusion 24=120000.000 |
| 7 |   its middle top point up 12 | ok | 1.1 | part ok 603  · status= · toast= · bodies=Extrusion 24=120000.000 |
| 8 |   moved | ok | 1.0 | part ok 803  · status= · toast= · bodies=Extrusion 24=120000.000 |
| 9 |   Apply | ok | 1.0 | part ok 974  · status= · toast=Lattice deform applied · Undo takes it back · bodies=Extrusion 24=121305.486 |
| 10 |   only its top rose; the rest is where it was | ok | 1.0 | bounds ok 345 0.00, 200.00, 0.00, 100.00, 240.00, 32.64 · status= · toast=Lattice deform applied · Undo takes it back · bodies=Extrusion 24=121305.486 |
| 11 | Undo | ok | 1.1 | undo ok 302  · status= · toast=Undo · Lattice on a part · bodies=Extrusion 24=120000.000 |
| 12 |   the box again | ok | 1.0 | volume ok 301 120000.0 · status= · toast=Undo · Lattice on a part · bodies=Extrusion 24=120000.000 |
| 13 | Redo | ok | 1.1 | redo ok 358  · status= · toast=Redo · Lattice on a part · bodies=Extrusion 24=121305.486 |
| 14 | Clear all | ok | 1.0 | clear-all ok 301  · status= · toast=Cleared — Undo brings it back · bodies= |
| 15 | Box 60x40x30 | ok | 1.1 | box ok 810 60.0x40.0x30.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 25=72000.000 |
| 16 | Clay on the box, 3 parts a side | ok | 1.0 | clay ok 883 56 points · status=1 body · 10,800 mm² · 72,000 mm³ · toast=Done · the new body is kept · bodies=Extrusion 25=72000.000 |
| 17 |   Smooth 3 | ok | 1.1 | clay ok 806 56 points, 0 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 18 |   top points: the middle four | ok | 1.1 | clay ok 604 56 points, 4 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 19 |   up 15 | ok | 1.1 | clay ok 805 56 points, 4 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 20 |   edges | ok | 1.0 | clay ok 605 56 points, 4 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 21 |   the ones along the front, wider | ok | 1.1 | clay ok 603 56 points, 24 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 22 |   scaled | ok | 1.1 | clay ok 805 56 points, 24 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 23 |   Undo step | ok | 1.1 | clay ok 805 56 points, 24 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 24 |   faces: the end | ok | 1.1 | clay ok 602 56 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 25 |   picked | ok | 1.0 | clay ok 602 56 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 26 |   Inset 3 (the rim) | ok | 1.1 | clay ok 808 68 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 27 |   Extrude -15 (a hollow) | ok | 1.1 | clay ok 1007 80 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 28 |   Extrude out: the other end | ok | 1.1 | clay ok 603 80 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 29 |   out 12 | ok | 1.0 | clay ok 1010 92 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 30 |   narrower | ok | 1.1 | clay ok 804 92 points, 9 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 31 |   soft selection | ok | 1.0 | clay ok 602 92 points, 16 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 32 |   one top point | ok | 1.0 | clay ok 602 92 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 33 |   soft 25 | ok | 1.0 | clay ok 603 92 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 25=72000.000 |
| 34 |   Apply | ok | 1.1 | clay ok 717 92 points, 1 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=Extrusion 25=78394.571 |
| 35 |   volume | ok | 1.0 | status ok 376  · status= · toast= · bodies=Extrusion 25=78394.571 |
| 36 | Save | ok | 2.0 | save ok 1077 106451 bytes · status= · toast=Saved model.ss · 104 KB · bodies=Extrusion 25=78394.571 |
| 37 | Clear all | ok | 1.1 | clear-all ok 302  · status= · toast=Cleared — Undo brings it back · bodies= |
| 38 | Open it again | ok | 1.0 | open ok 953 clay.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 25=78394.570 |
| 39 |   Clay goes on where it was | ok | 1.0 | clay ok 703 92 points · status=1 body · 11,951.196 mm² · 78,394.57 mm³ · toast=Opened model.ss · 1 body · bodies=Extrusion 25=78394.570 |
| 40 |   Cancel | ok | 1.1 | clay ok 357  · status=1 body · 11,951.196 mm² · 78,394.57 mm³ · toast= · bodies=Extrusion 25=78394.570 |
| 41 | Clear all | ok | 1.1 | clear-all ok 300  · status= · toast=Cleared — Undo brings it back · bodies= |
| 42 | Box 30x30x10 | ok | 1.1 | box ok 809 30.0x30.0x10.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 26=9000.000 |
| 43 | Clay, 3 x 3 x 1 | ok | 1.0 | clay ok 810 32 points · status=1 body · 3,000 mm² · 9,000 mm³ · toast=Done · the new body is kept · bodies=Extrusion 26=9000.000 |
| 44 |   faces | ok | 1.0 | clay ok 601 32 points, 0 picked · status=1 body · 3,000 mm² · 9,000 mm³ · toast= · bodies=Extrusion 26=9000.000 |
| 45 |   the middle one on top and below | ok | 1.0 | clay ok 602 32 points, 2 picked · status=1 body · 3,000 mm² · 9,000 mm³ · toast= · bodies=Extrusion 26=9000.000 |
| 46 |   Bridge: a hole through | ok | 1.0 | clay ok 803 32 points, 0 picked · status=1 body · 3,000 mm² · 9,000 mm³ · toast= · bodies=Extrusion 26=9000.000 |
| 47 |   Smooth 3 | ok | 1.1 | clay ok 802 32 points, 0 picked · status=1 body · 3,000 mm² · 9,000 mm³ · toast= · bodies=Extrusion 26=9000.000 |
| 48 |   Apply | ok | 1.1 | clay ok 642 32 points, 0 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=Extrusion 26=5686.467 |
| 49 | Clear all | ok | 1.1 | clear-all ok 304  · status= · toast=Cleared — Undo brings it back · bodies= |
| 50 | Box 60x40x30 | ok | 1.1 | box ok 803 60.0x40.0x30.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 27=72000.000 |
| 51 | Clay, one part a side | ok | 1.0 | clay ok 810 8 points · status=1 body · 10,800 mm² · 72,000 mm³ · toast=Done · the new body is kept · bodies=Extrusion 27=72000.000 |
| 52 |   edges | ok | 1.1 | clay ok 601 8 points, 0 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 53 |   the long one on top | ok | 1.0 | clay ok 602 8 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 54 |   Connect, live: 2 rings | ok | 1.1 | clay ok 805 16 points, 8 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 55 |   Smooth 3 | ok | 1.1 | clay ok 805 16 points, 8 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 56 |   pinched 57 (the edges hold the shape) | ok | 1.1 | clay ok 808 16 points, 8 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 57 |   and slid 40 | ok | 1.1 | clay ok 811 16 points, 8 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 58 |   Back | ok | 1.1 | clay ok 812 8 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 59 |   Connect 2 57 | ok | 1.1 | clay ok 808 16 points, 8 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 60 |   the long side's short edge | ok | 1.1 | clay ok 603 16 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 61 |   Connect 2 57 | ok | 1.0 | clay ok 828 32 points, 16 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 62 |   the end's edge | ok | 1.1 | clay ok 601 32 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 63 |   Connect 2 57 | ok | 1.1 | clay ok 1007 56 points, 24 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 64 |   faces: the top | ok | 1.1 | clay ok 602 56 points, 12 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 65 |   picked | ok | 1.1 | clay ok 604 56 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 66 |   Bevel, live: up 8, 4 smaller | ok | 1.1 | clay ok 1007 60 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 67 |   up 14, 8 smaller | ok | 1.1 | clay ok 1011 60 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 68 |   OK | ok | 1.0 | clay ok 601 60 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 69 |   Hide cage | ok | 1.1 | clay ok 601 60 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 70 |   Show it | ok | 1.1 | clay ok 603 60 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 71 |   Undo step | ok | 1.1 | clay ok 805 56 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 72 |   Bevel -6 -3 (inwards) | ok | 1.1 | clay ok 805 60 points, 1 picked · status=1 body · 10,800 mm² · 72,000 mm³ · toast= · bodies=Extrusion 27=72000.000 |
| 73 |   Apply | ok | 1.1 | clay ok 683 60 points, 1 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=Extrusion 27=66544.134 |
| 74 | Undo | ok | 1.1 | undo ok 302  · status= · toast=Undo · Clay · bodies=Extrusion 27=72000.000 |
| 75 |   the box again | ok | 1.0 | volume ok 302 72000.0 · status= · toast=Undo · Clay · bodies=Extrusion 27=72000.000 |
| 76 | Redo | ok | 1.1 | redo ok 360  · status= · toast=Redo · Clay · bodies=Extrusion 27=66544.134 |
| 77 | Clear all | ok | 1.1 | clear-all ok 304  · status= · toast=Cleared — Undo brings it back · bodies= |
| 78 | Box 40x40x40 | ok | 1.1 | box ok 818 40.0x40.0x40.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 28=64000.000 |
| 79 | Clay: a finer ball | ok | 2.0 | clay ok 1097 386 points · status=1 body · 9,600 mm² · 64,000 mm³ · toast=Done · the new body is kept · bodies=Extrusion 28=64000.000 |
| 80 |   its middle line by its points | fail | 1.1 | clay fail 603 no such edges: [218, 221] of 768, 64 numbers · status=1 body · 9,600 mm² · 64,000 mm³ · toast= · bodies=Extrusion 28=64000.000 |
| 81 |   the same with everything picked before | ok | 1.1 | clay ok 602 386 points, 0 picked · status=1 body · 9,600 mm² · 64,000 mm³ · toast= · bodies=Extrusion 28=64000.000 |
| 82 |     | ok | 1.0 | clay ok 603 386 points, 386 picked · status=1 body · 9,600 mm² · 64,000 mm³ · toast= · bodies=Extrusion 28=64000.000 |
| 83 |     | fail | 1.1 | clay fail 605 no such edges: [218, 221] of 768, 64 numbers · status=1 body · 9,600 mm² · 64,000 mm³ · toast= · bodies=Extrusion 28=64000.000 |
| 84 |   Cancel | ok | 1.1 | clay ok 302  · status=1 body · 9,600 mm² · 64,000 mm³ · toast= · bodies=Extrusion 28=64000.000 |
| 85 | Clay: a ball round it | ok | 1.0 | clay ok 1013 98 points · status=1 body · 9,600 mm² · 64,000 mm³ · toast= · bodies=Extrusion 28=64000.000 |
| 86 |   longer | ok | 1.1 | clay ok 602 98 points, 98 picked · status=1 body · 9,600 mm² · 64,000 mm³ · toast= · bodies=Extrusion 28=64000.000 |
| 87 |   2.2 times along x | ok | 1.1 | clay ok 804 98 points, 98 picked · status=1 body · 9,600 mm² · 64,000 mm³ · toast= · bodies=Extrusion 28=64000.000 |
| 88 |   Apply | ok | 1.1 | clay ok 637 98 points, 98 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=Extrusion 28=44047.983 |
| 89 | Lattice on a part of the ball | ok | 1.0 | part ok 845  · status= · toast=Lattice deform · tap control points, then drag the gizmo · bodies=Extrusion 28=44047.983 |
| 90 |   the front third | ok | 1.0 | part ok 835 9216 triangles · status= · toast=Lattice deform · tap control points, then drag the gizmo · bodies=Extrusion 28=44047.983 |
| 91 |   its end points out | ok | 1.1 | part ok 667  · status= · toast= · bodies=Extrusion 28=44047.983 |
| 92 |   pulled | ok | 1.0 | part ok 829  · status= · toast= · bodies=Extrusion 28=44047.983 |
| 93 |   Apply | ok | 1.0 | part ok 939  · status= · toast=Lattice deform applied · Undo takes it back · bodies=Extrusion 28=47294.672 |
| 94 |   still has its cage | ok | 1.0 | clay ok 661 98 points · status=1 body · 7,991.765 mm² · 47,294.672 mm³ · toast=Lattice deform applied · Undo takes it back · bodies=Extrusion 28=47294.672 |
| 95 |   Cancel | ok | 1.1 | clay ok 328  · status=1 body · 7,991.765 mm² · 47,294.672 mm³ · toast=Lattice deform applied · Undo takes it back · bodies=Extrusion 28=47294.672 |

Crash / ANR: none
App still running at the end: 2349

Timings (SSTIME, M8 gap 2):
- Open model.ss 6513 ms
- Open model.ss 481 ms
STEP clay.ss: 106451 bytes, starts with: ����K
Video pieces: 3

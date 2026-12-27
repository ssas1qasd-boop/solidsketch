# Emulator check 2026-12-27T04:07:13Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69169003 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 10.2 | open ok 9896 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Clear all | ok | 1.0 | clear-all ok 302  · status= · toast=Cleared — Undo brings it back · bodies= |
| 3 | Box 100x40x30, its corner at 0,200,0 | ok | 1.1 | box ok 867 100.0x40.0x30.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 24=120000.000 |
| 4 | Plan drawing on Top | ok | 1.0 | views ok 309 1 views, 1400 x 800, 100.0 mm · status= · toast=Done · the new body is kept · bodies=Extrusion 24=120000.000 |
| 5 |   a known length: the long side is 100 | ok | 1.1 | views ok 613 139.9999440000224 mm at 14.285699999999999, 5.714272000011201 · status= · toast= · bodies=Extrusion 24=120000.000 |
| 6 |   its place | ok | 1.1 | views ok 602 140.0 mm at 50.0, 220.0 · status= · toast= · bodies=Extrusion 24=120000.000 |
| 7 | Front drawing | ok | 1.0 | views ok 303 2 views, 1400 x 700, 100.0 mm · status= · toast= · bodies=Extrusion 24=120000.000 |
| 8 |   size and place | ok | 1.1 | views ok 604 140.0 mm at 50.0, 15.0 · status= · toast= · bodies=Extrusion 24=120000.000 |
| 9 | Side drawing | ok | 1.0 | views ok 303 3 views, 800 x 700, 100.0 mm · status= · toast= · bodies=Extrusion 24=120000.000 |
| 10 |   size and place | ok | 1.0 | views ok 603 80.0 mm at 220.0, 15.0 · status= · toast= · bodies=Extrusion 24=120000.000 |
| 11 |   three views | ok | 1.0 | views ok 301 Plan 140.00 at 50.00,220.00, Front 140.00 at 50.00,15.00, Side 80.00 at 220.00,15.00 · status= · toast= · bodies=Extrusion 24=120000.000 |
| 12 | Undo: the side drawing back where it came | ok | 1.1 | undo ok 303  · status= · toast=Undo · Move view · bodies=Extrusion 24=120000.000 |
| 13 |   still three | ok | 1.0 | views ok 301 Plan 140.00 at 50.00,220.00, Front 140.00 at 50.00,15.00, Side 100.00 at 0.00,0.00 · status= · toast=Undo · Move view · bodies=Extrusion 24=120000.000 |
| 14 | Undo: no side drawing | ok | 1.1 | undo ok 302  · status= · toast=Undo · Add view · bodies=Extrusion 24=120000.000 |
| 15 |   two | ok | 1.0 | views ok 301 Plan 140.00 at 50.00,220.00, Front 140.00 at 50.00,15.00 · status= · toast=Undo · Add view · bodies=Extrusion 24=120000.000 |
| 16 | Redo | ok | 1.1 | redo ok 301  · status= · toast=Redo · Add view · bodies=Extrusion 24=120000.000 |
| 17 | Redo | ok | 1.1 | redo ok 302  · status= · toast=Redo · Move view · bodies=Extrusion 24=120000.000 |
| 18 |   three | ok | 1.0 | views ok 301 Plan 140.00 at 50.00,220.00, Front 140.00 at 50.00,15.00, Side 80.00 at 220.00,15.00 · status= · toast=Redo · Move view · bodies=Extrusion 24=120000.000 |
| 19 | Save | ok | 1.0 | save ok 814 2177 bytes · status= · toast=Saved model.ss · 2 KB · bodies=Extrusion 24=120000.000 |
| 20 | Clear all | ok | 1.1 | clear-all ok 303  · status= · toast=Cleared — Undo brings it back · bodies= |
| 21 | Open it again | ok | 1.0 | open ok 500 views.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 24=120000.000 |
| 22 |   three views again | ok | 1.0 | views ok 301 Plan 140.00 at 50.00,220.00, Front 140.00 at 50.00,15.00, Side 80.00 at 220.00,15.00 · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 24=120000.000 |
| 23 | Views panel | ok | 1.0 | views ok 601  · status= · toast= · bodies=Extrusion 24=120000.000 |
| 24 |   closed | ok | 1.1 | views ok 606  · status= · toast= · bodies=Extrusion 24=120000.000 |
| 25 | Clay on the box over the views | ok | 1.0 | clay ok 914 34 points · status=1 body · 16,400 mm² · 120,000 mm³ · toast= · bodies=Extrusion 24=120000.000 |
| 26 |   smooth | ok | 1.1 | clay ok 803 34 points, 0 picked · status=1 body · 16,400 mm² · 120,000 mm³ · toast= · bodies=Extrusion 24=120000.000 |
| 27 |   every point near the plan's lines pulled onto them | fail | 1.0 | clay fail 601 unknown · status=1 body · 16,400 mm² · 120,000 mm³ · toast= · bodies=Extrusion 24=120000.000 |
| 28 |   Snap to Plan, within 8 | fail | 1.0 | clay fail 601 Pick the points to pull onto the drawing first · status=1 body · 16,400 mm² · 120,000 mm³ · toast= · bodies=Extrusion 24=120000.000 |
| 29 |   Snap to Front, within 8 | fail | 1.0 | clay fail 602 Pick the points to pull onto the drawing first · status=1 body · 16,400 mm² · 120,000 mm³ · toast= · bodies=Extrusion 24=120000.000 |
| 30 |   Relax | ok | 1.1 | clay ok 805 34 points, 0 picked · status=1 body · 16,400 mm² · 120,000 mm³ · toast= · bodies=Extrusion 24=120000.000 |
| 31 |   Undo step | ok | 1.1 | clay ok 803 34 points, 0 picked · status=1 body · 16,400 mm² · 120,000 mm³ · toast= · bodies=Extrusion 24=120000.000 |
| 32 |   Apply | ok | 1.1 | clay ok 646 34 points, 0 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=Extrusion 24=99900.463 |

Crash / ANR: none
App still running at the end: 2362

Timings (SSTIME, M8 gap 2):
- Open model.ss 7744 ms
- Open model.ss 5 ms
STEP views.ss: 2177 bytes, starts with: ���\]
Video pieces: 1

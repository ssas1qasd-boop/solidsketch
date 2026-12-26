| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 11.2 | open ok 10949 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Clear all | ok | 1.1 | clear-all ok 302  · status= · toast=Cleared — Undo brings it back · bodies= |
| 3 | Ground 200x120x10 | ok | 1.1 | box ok 930 200.0x120.0x10.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 24=240000.000 |
| 4 | Mountain | ok | 1.1 | scene ok 317 Mountain on Extrusion 24 · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 5 |   foot of the ridge | ok | 3.1 | stroke ok 2219 75 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 6 |   skyline | ok | 3.1 | stroke ok 3053 93 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 7 |   second ridge: foot | ok | 2.1 | stroke ok 1380 50 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 8 |   second ridge: pulled up | ok | 2.1 | stroke ok 1894 50 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 9 |   Apply | ok | 1.1 | scene-end ok 939 1 bodies before · status= · toast= · bodies=Extrusion 24=645431.021 |
| 10 | Field line | ok | 1.2 | scene ok 735 FieldLine on Extrusion 24 · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021 |
| 11 |   thickness, threads, arrow | ok | 1.1 | scene-set ok 486 thickness=1 threads=4 spread=8 arrow=1 · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021 |
| 12 |   draw one | ok | 3.1 | stroke ok 2935 93 points · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=96.021 |
| 13 |   and another | ok | 3.1 | stroke ok 2635 93 points · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=96.021;Field line 26=66.638 |
| 14 |   Done | ok | 1.1 | scene-end ok 562 3 bodies before · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=96.021;Field line 26=66.638 |
| 15 | Studio view | ok | 1.0 | studio ok 534 1 · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=96.021;Field line 26=66.638 |
| 16 | Undo (one line) | ok | 1.1 | undo ok 538  · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast=Undo · Field line · bodies=Extrusion 24=645431.021;Field line 25=96.021 |
| 17 | Clear all | ok | 1.1 | clear-all ok 306  · status= · toast=Cleared — Undo brings it back · bodies= |
| 18 | Box 60x60x40 | ok | 1.1 | box ok 817 60.0x60.0x40.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 27=144000.000 |
| 19 | Smooth | ok | 1.1 | scene ok 523 Smooth on Extrusion 27 · status=1 body · 16,800 mm² · 144,000 mm³ · toast= · bodies=Extrusion 27=144000.000 |
| 20 |   drag on the body | fail | 15.3 | (no answer in 300 s) |
| 21 |   Apply | fail | 0.0 | (skipped: the app is not running) |
| 22 | Groove | fail | 0.0 | (skipped: the app is not running) |
| 23 |   around the body | fail | 0.0 | (skipped: the app is not running) |
| 24 |   drawn across | fail | 0.0 | (skipped: the app is not running) |
| 25 |   along the finger | fail | 0.0 | (skipped: the app is not running) |
| 26 |   drawn | fail | 0.0 | (skipped: the app is not running) |
| 27 |   Done | fail | 0.0 | (skipped: the app is not running) |
| 28 | Glow | fail | 0.0 | (skipped: the app is not running) |
| 29 | Lens very wide | fail | 0.0 | (skipped: the app is not running) |
| 30 | Studio view off | fail | 0.0 | (skipped: the app is not running) |

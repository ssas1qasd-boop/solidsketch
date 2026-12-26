# Emulator check 2026-12-26T18:27:53Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (68926635 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 12.2 | open ok 11149 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Clear all | ok | 1.1 | clear-all ok 304  · status= · toast=Cleared — Undo brings it back · bodies= |
| 3 | Ground 200x120x10 | ok | 1.1 | box ok 810 200.0x120.0x10.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 24=240000.000 |
| 4 | Mountain | ok | 1.1 | scene ok 317 Mountain on Extrusion 24 · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 5 |   foot of the ridge | ok | 2.1 | stroke ok 2063 75 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 6 |   skyline | ok | 4.1 | stroke ok 3263 93 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 7 |   second ridge: foot | ok | 2.1 | stroke ok 1401 50 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 8 |   second ridge: pulled up | ok | 2.1 | stroke ok 1983 50 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 9 |   Apply | ok | 2.1 | scene-end ok 1076 1 bodies before · status= · toast= · bodies=Extrusion 24=645431.021 |
| 10 | Field line | ok | 1.2 | scene ok 811 FieldLine on Extrusion 24 · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021 |
| 11 |   thickness, threads, arrow | ok | 1.1 | scene-set ok 521 thickness=1 threads=4 spread=8 arrow=1 · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021 |
| 12 |   draw one | ok | 3.1 | stroke ok 3052 93 points · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=90.814 |
| 13 |   and another | ok | 3.2 | stroke ok 2920 93 points · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=90.814;Field line 26=63.868 |
| 14 |   Done | ok | 1.1 | scene-end ok 567 3 bodies before · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=90.814;Field line 26=63.868 |
| 15 | Studio view | ok | 1.1 | studio ok 573 1 · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=90.814;Field line 26=63.868 |
| 16 | Undo (one line) | ok | 1.1 | undo ok 673  · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast=Undo · Field line · bodies=Extrusion 24=645431.021;Field line 25=90.814 |
| 17 | Clear all | ok | 1.1 | clear-all ok 303  · status= · toast=Cleared — Undo brings it back · bodies= |
| 18 | Box 60x60x40 | ok | 1.1 | box ok 812 60.0x60.0x40.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 27=144000.000 |
| 19 | Smooth | ok | 1.1 | scene ok 505 Smooth on Extrusion 27 · status=1 body · 16,800 mm² · 144,000 mm³ · toast= · bodies=Extrusion 27=144000.000 |
| 20 |   drag on the body | ok | 5.1 | stroke ok 4152 75 points · status=1 body · 16,800 mm² · 144,000 mm³ · toast= · bodies=Extrusion 27=144000.000 |
| 21 |   Apply | ok | 1.1 | scene-end ok 524 1 bodies before · status= · toast= · bodies=Extrusion 27=102846.792 |
| 22 | Groove | ok | 1.1 | scene ok 315 Groove on Extrusion 27 · status=1 body · 11,490.167 mm² · 102,846.792 mm³ · toast= · bodies=Extrusion 27=102846.792 |
| 23 |   around the body | ok | 1.1 | scene-set ok 305 around=1 width=1 · status=1 body · 11,490.167 mm² · 102,846.792 mm³ · toast= · bodies=Extrusion 27=102846.792 |
| 24 |   drawn across | ok | 2.1 | stroke ok 1862 56 points · status= · toast= · bodies=Extrusion 27=102786.640 |
| 25 |   along the finger | ok | 1.1 | scene-set ok 317 around=0 · status= · toast= · bodies=Extrusion 27=102786.640 |
| 26 |   drawn | ok | 2.1 | stroke ok 1871 75 points · status= · toast= · bodies=Extrusion 27=102786.640 |
| 27 |   Done | ok | 1.1 | scene-end ok 317 1 bodies before · status= · toast= · bodies=Extrusion 27=102786.640 |
| 28 | Opening | ok | 1.1 | scene ok 349 Opening on Extrusion 27 · status=1 body · 11,589.478 mm² · 102,786.64 mm³ · toast= · bodies=Extrusion 27=102786.640 |
| 29 |   its outline drawn | ok | 3.1 | stroke ok 3033 100 points · status= · toast= · bodies=Extrusion 27=102592.161 |
| 30 |   Done | ok | 1.1 | scene-end ok 318 1 bodies before · status= · toast= · bodies=Extrusion 27=102592.161 |
| 31 | Glow | ok | 1.1 | paint ok 326 Extrusion 27 · status= · toast= · bodies=Extrusion 27=102592.161 |
| 32 | Lens very wide | ok | 1.1 | lens ok 318 105 · status= · toast= · bodies=Extrusion 27=102592.161 |
| 33 | Studio view off | ok | 1.1 | studio ok 318 0 · status= · toast= · bodies=Extrusion 27=102592.161 |

Crash / ANR: none
App still running at the end: 2336

Timings (SSTIME, M8 gap 2):
- Open model.ss 8310 ms
Video pieces: 1

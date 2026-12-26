# Emulator check 2026-12-26T17:47:57Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (68925403 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 11.2 | open ok 10839 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Clear all | ok | 1.1 | clear-all ok 308  · status= · toast=Cleared — Undo brings it back · bodies= |
| 3 | Ground 200x120x10 | ok | 1.1 | box ok 809 200.0x120.0x10.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 24=240000.000 |
| 4 | Mountain | ok | 1.1 | scene ok 304 Mountain on Extrusion 24 · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 5 |   foot of the ridge | ok | 2.1 | stroke ok 1984 75 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 6 |   skyline | ok | 3.1 | stroke ok 3026 93 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 7 |   second ridge: foot | ok | 2.1 | stroke ok 1365 50 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 8 |   second ridge: pulled up | ok | 2.1 | stroke ok 1737 50 points · status=1 body · 54,400 mm² · 240,000 mm³ · toast= · bodies=Extrusion 24=240000.000 |
| 9 |   Apply | ok | 1.1 | scene-end ok 991 1 bodies before · status= · toast= · bodies=Extrusion 24=645431.021 |
| 10 | Field line | ok | 1.2 | scene ok 764 FieldLine on Extrusion 24 · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021 |
| 11 |   thickness, threads, arrow | ok | 1.1 | scene-set ok 491 thickness=1 threads=4 spread=8 arrow=1 · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021 |
| 12 |   draw one | ok | 3.1 | stroke ok 2989 93 points · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=96.021 |
| 13 |   and another | ok | 3.1 | stroke ok 2952 93 points · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=96.021;Field line 26=66.638 |
| 14 |   Done | ok | 1.1 | scene-end ok 561 3 bodies before · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=96.021;Field line 26=66.638 |
| 15 | Studio view | ok | 1.1 | studio ok 553 1 · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast= · bodies=Extrusion 24=645431.021;Field line 25=96.021;Field line 26=66.638 |
| 16 | Undo (one line) | ok | 1.1 | undo ok 524  · status=1 body · 62,741.676 mm² · 645,431.021 mm³ · toast=Undo · Field line · bodies=Extrusion 24=645431.021;Field line 25=96.021 |
| 17 | Clear all | ok | 1.1 | clear-all ok 307  · status= · toast=Cleared — Undo brings it back · bodies= |
| 18 | Box 60x60x40 | ok | 1.1 | box ok 812 60.0x60.0x40.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 27=144000.000 |
| 19 | Smooth | ok | 1.1 | scene ok 516 Smooth on Extrusion 27 · status=1 body · 16,800 mm² · 144,000 mm³ · toast= · bodies=Extrusion 27=144000.000 |
| 20 |   drag on the body | ok | 4.2 | stroke ok 3957 75 points · status=1 body · 16,800 mm² · 144,000 mm³ · toast= · bodies=Extrusion 27=144000.000 |
| 21 |   Apply | ok | 1.1 | scene-end ok 505 1 bodies before · status= · toast= · bodies=Extrusion 27=102846.792 |
| 22 | Groove | ok | 1.1 | scene ok 311 Groove on Extrusion 27 · status=1 body · 11,490.167 mm² · 102,846.792 mm³ · toast= · bodies=Extrusion 27=102846.792 |
| 23 |   around the body | ok | 1.1 | scene-set ok 305 around=1 width=1 · status=1 body · 11,490.167 mm² · 102,846.792 mm³ · toast= · bodies=Extrusion 27=102846.792 |
| 24 |   drawn across | ok | 2.1 | stroke ok 1729 56 points · status= · toast= · bodies=Extrusion 27=102786.640 |
| 25 |   along the finger | ok | 1.1 | scene-set ok 312 around=0 · status= · toast= · bodies=Extrusion 27=102786.640 |
| 26 |   drawn | ok | 2.1 | stroke ok 1810 75 points · status= · toast= · bodies=Extrusion 27=102786.640 |
| 27 |   Done | ok | 1.1 | scene-end ok 311 1 bodies before · status= · toast= · bodies=Extrusion 27=102786.640 |
| 28 | Opening | ok | 1.1 | scene ok 322 Opening on Extrusion 27 · status=1 body · 11,589.478 mm² · 102,786.64 mm³ · toast= · bodies=Extrusion 27=102786.640 |
| 29 |   its outline drawn | ok | 3.1 | stroke ok 2709 100 points · status= · toast= · bodies=Extrusion 27=102592.161 |
| 30 |   Done | ok | 1.1 | scene-end ok 316 1 bodies before · status= · toast= · bodies=Extrusion 27=102592.161 |
| 31 | Glow | ok | 1.1 | paint ok 319 Extrusion 27 · status= · toast= · bodies=Extrusion 27=102592.161 |
| 32 | Lens very wide | ok | 1.1 | lens ok 316 105 · status= · toast= · bodies=Extrusion 27=102592.161 |
| 33 | Studio view off | ok | 1.1 | studio ok 316 0 · status= · toast= · bodies=Extrusion 27=102592.161 |

Crash / ANR: none
App still running at the end: 2393

Timings (SSTIME, M8 gap 2):
- Open model.ss 8189 ms
Video pieces: 1

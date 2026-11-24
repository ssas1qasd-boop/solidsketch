# Emulator check 2026-11-24T12:49:53Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (80692742 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 21.7 | open ok 21411 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Fillet 2.5 | ok | 24.7 | fillet ok 23959 edge 0 length 128.66 size 2.5 · status=1 body · 168,746.149 mm² · 1,112,459.568 mm³ · toast=Filleted · bodies=Extrusion 1=1112459.568 |
| 3 | Chamfer 1 | ok | 21.8 | chamfer ok 21448 edge 0 length 128.66 size 1 · status=1 body · 168,669.285 mm² · 1,112,395.328 mm³ · toast=Chamfered · bodies=Extrusion 1=1112395.328 |
| 4 | Export STEP (crankshaft) | ok | 81.6 | step ok 81119 crankshaft.step · status=1 body · 168,669.285 mm² · 1,112,395.328 mm³ · toast=Saved crankshaft.step (STEP) · partly faceted: 3544 triangles (free-form faces such as threads or lattice-deformed shapes are not true surfaces) · bodies=Extrusion 1=1112395.328 |
| 5 | Shell 2 (crankshaft), Cancel after 4 s | ok | 24.7 | shell ok 24284 top face 47 wall 2 · status=1 body · 168,669.285 mm² · 1,112,395.328 mm³ · toast=Cancelled · bodies=Extrusion 1=1112395.328 |
| 6 |   model unchanged after Cancel | ok | 5.2 | cancel-check ok 4984 toast Cancelled; model unchanged · status=1 body · 168,669.285 mm² · 1,112,395.328 mm³ · toast= · bodies=Extrusion 1=1112395.328 |
| 7 | Box 40x30x20 (new body) | ok | 4.3 | box ok 4027 40.0x30.0x20.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 1=1112395.328;Extrusion 24=24000.000 |
| 8 | Shell 2 (top open) | ok | 5.3 | shell ok 4809 top face 3 wall 2 · status= · toast=Shelled Extrusion 24 · bodies=Extrusion 1(hidden)=1112395.328;Extrusion 24=7152.000 |
| 9 | Export STEP (box) | ok | 4.2 | step ok 3632 box-shell.step · status= · toast=Saved box-shell.step (STEP) · true surfaces · bodies=Extrusion 1(hidden)=1112395.328;Extrusion 24=7152.000 |
| 10 | Pattern (X, 3 copies) | ok | 7.3 | pattern ok 6527 2 more bodies · status= · toast=3 bodies in a row · bodies=Extrusion 1(hidden)=1112395.328;Extrusion 24=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000 |
| 11 | History edit Pattern to 5 and Rebuild | ok | 6.3 | edit-step ok 5625 Pattern: bodies 4 -> 6 · status= · toast=Step updated · bodies=Extrusion 1(hidden)=1112395.328;Extrusion 24=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000 |
| 12 | Material Gold | ok | 5.3 | material ok 4766 Gold · status= · toast= · bodies=Extrusion 1(hidden)=1112395.328;Extrusion 24=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000 |
| 13 | Split (X, middle) | ok | 7.3 | split ok 6743 1 more bodies · status= · toast=Split into 2 bodies · bodies=Extrusion 1(hidden)=1112395.328;Extrusion 24=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=3576.000;Extrusion 24 copy=3576.000 |
| 14 | Sweep (square, L path, Round 4) | ok | 7.3 | sweep ok 6742 Sweep 31 · status= · toast=Swept · bodies=Extrusion 1=1112395.328;Extrusion 24=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=3576.000;Extrusion 24 copy=3576.000;Sweep 31=4827.870 |
| 15 | Loft (square 10 to square 20) | ok | 7.3 | loft ok 6757 Loft 32 · status= · toast=Lofted · bodies=Extrusion 1=1112395.328;Extrusion 24=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=3576.000;Extrusion 24 copy=3576.000;Sweep 31=4827.870;Loft 32=7000.000 |
| 16 | Arc (3 points) | ok | 4.2 | arc ok 3382 36 arc pieces · status= · toast=Tap the arc start point · bodies=Extrusion 1=1112395.328;Extrusion 24=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=3576.000;Extrusion 24 copy=3576.000;Sweep 31=4827.870;Loft 32=7000.000 |
| 17 | Trim | ok | 3.1 | trim ok 2796 Trimmed back to the crossing · status= · toast= · bodies=Extrusion 1=1112395.328;Extrusion 24=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=3576.000;Extrusion 24 copy=3576.000;Sweep 31=4827.870;Loft 32=7000.000 |
| 18 | STEP warning (over 5,000 triangles) | ok | 5.2 | step-warn ok 4197 warning: 262610 triangles, 9 bodies · status= · toast= · bodies=Extrusion 1=1112395.328;Extrusion 24=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=3576.000;Extrusion 24 copy=3576.000;Sweep 31=4827.870;Loft 32=7000.000 |
| 19 | STEP warning Cancel | ok | 4.1 | step-warn-cancel ok 3525 warning closed with Cancel · status= · toast= · bodies=Extrusion 1=1112395.328;Extrusion 24=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=7152.000;Extrusion 24 copy=3576.000;Extrusion 24 copy=3576.000;Sweep 31=4827.870;Loft 32=7000.000 |
| 20 | Open crankshaft-27steps.ss (written by the app, M9-D) | ok | 13.9 | open ok 13527 crankshaft-27steps.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112462.868 |

Crash / ANR: none
App still running at the end: 2363

Timings (SSTIME, M8 gap 2):
- Open model.ss 16267 ms
- Fillet apply 12489 ms
- Chamfer apply 12207 ms
- STEP export 1 bodies 78551 ms
- Shell preview 14051 ms
- Shell apply (cancelled) 4502 ms
- Shell preview 29 ms
- Shell apply 12 ms
- STEP export 1 bodies 322 ms
- Pattern preview 66 ms
- Rebuild from step 4 59 ms
- Split preview 30 ms
- Sweep preview 5 ms
- Sweep preview 61 ms
- Loft preview 28 ms
- Open model.ss 9741 ms
STEP box-shell.step: 30988 bytes, starts with: ISO-10303-21;
STEP crankshaft.step: 12733171 bytes, starts with: ISO-10303-21;
Video pieces: 5

# Emulator check 2026-11-24T07:11:42Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (80460502 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 23.5 | open ok 23071 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Fillet 2.5, Cancel after 6 s | ok | 14.5 | fillet ok 14381 edge 0 length 128.66 size 2.5 · status=1 body · 168,863.736 mm² · 1,112,579.052 mm³ · toast=Cancelled · bodies=Extrusion 1=1112579.052 |
| 3 |   model unchanged after Cancel | ok | 5.1 | cancel-check ok 4613 toast Cancelled; model unchanged · status=1 body · 168,863.736 mm² · 1,112,579.052 mm³ · toast= · bodies=Extrusion 1=1112579.052 |
| 4 | Shell 2 (crankshaft), Cancel after 4 s | ok | 21.6 | shell ok 21098 top face 45 wall 2 · status=1 body · 168,863.736 mm² · 1,112,579.052 mm³ · toast=Cancelled · bodies=Extrusion 1=1112579.052 |
| 5 |   model unchanged after Cancel | ok | 5.1 | cancel-check ok 4775 toast Cancelled; model unchanged · status=1 body · 168,863.736 mm² · 1,112,579.052 mm³ · toast= · bodies=Extrusion 1=1112579.052 |
| 6 | Export STEP (crankshaft), Cancel after 8 s | ok | 12.4 | step ok 11435 crank-cancel.step · status=1 body · 168,863.736 mm² · 1,112,579.052 mm³ · toast=Cancelled · bodies=Extrusion 1=1112579.052 |
| 7 |   no file, model unchanged after Cancel | ok | 5.1 | cancel-check ok 4368 toast Cancelled; model unchanged; crank-cancel.step not written · status=1 body · 168,863.736 mm² · 1,112,579.052 mm³ · toast= · bodies=Extrusion 1=1112579.052 |
| 8 | Box 40x30x20 (new body) | ok | 6.3 | box ok 5741 40.0x30.0x20.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 1=1112579.052;Extrusion 24=24000.000 |
| 9 | Shell 2 (top open) | ok | 6.2 | shell ok 5788 top face 3 wall 2 · status= · toast=Shelled Extrusion 24 · bodies=Extrusion 1(hidden)=1112579.052;Extrusion 24=7152.000 |
| 10 | Export STEP (box) | ok | 3.1 | step ok 2797 box-shell.step · status= · toast=Saved box-shell.step (STEP) · true surfaces · bodies=Extrusion 1(hidden)=1112579.052;Extrusion 24=7152.000 |
| 11 | STEP warning (crankshaft, over 5,000 triangles) | ok | 5.2 | step-warn ok 4232 warning: 258682 triangles, 2 bodies · status= · toast= · bodies=Extrusion 1=1112579.052;Extrusion 24=7152.000 |
| 12 | STEP warning: Cancel | ok | 4.2 | step-warn-cancel ok 3768 warning closed with Cancel · status= · toast= · bodies=Extrusion 1=1112579.052;Extrusion 24=7152.000 |

Crash / ANR: none
App still running at the end: 2399

Timings (SSTIME, M8 gap 2):
- Fillet apply (cancelled) 8982 ms
- Shell preview 11628 ms
- Shell apply (cancelled) 4332 ms
- STEP export 1 bodies (cancelled) 8991 ms
- Shell preview 6 ms
- Shell apply 10 ms
- STEP export 1 bodies 119 ms
STEP box-shell.step: 30988 bytes, starts with: ISO-10303-21;
Video pieces: 2

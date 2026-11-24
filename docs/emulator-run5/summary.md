# Emulator check 2026-11-24T00:17:12Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (80424782 bytes) · emulator: sdk_gphone64_x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 38.3 | open ok 37581 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Fillet 2.5 | ok | 48.8 | fillet ok 47852 edge 0 length 128.66 size 2.5 · status=1 body · 168,746.149 mm² · 1,112,459.568 mm³ · toast=Filleted · bodies=Extrusion 1=1112459.568 |
| 3 | Chamfer 1 | ok | 14.4 | chamfer ok 13891 edge 0 length 128.66 size 1 · status=1 body · 168,669.285 mm² · 1,112,395.328 mm³ · toast=Chamfered · bodies=Extrusion 1=1112395.328 |
| 4 | Export STEP (crankshaft) | ok | 51.9 | step ok 51251 crankshaft.step · status=1 body · 168,669.285 mm² · 1,112,395.328 mm³ · toast=Saved crankshaft.step (STEP) · partly faceted: 3544 triangles (free-form faces such as threads or lattice-deformed shapes are not true surfaces) · bodies=Extrusion 1=1112395.328 |
| 5 | Box 40x30x20 (new body) | ok | 5.3 | box ok 4594 40.0x30.0x20.0 · status= · toast=Done · the new body is kept · bodies=Extrusion 1=1112395.328;Extrusion 24=24000.000 |
| 6 | Shell 2 (top open) | ok | 5.2 | shell ok 4727 top face 3 wall 2 · status= · toast=Shelled Extrusion 24 · bodies=Extrusion 1(hidden)=1112395.328;Extrusion 24=7152.000 |
| 7 | Export STEP (box) | ok | 6.3 | step ok 5921 box-shell.step · status= · toast=Saved box-shell.step (STEP) · true surfaces · bodies=Extrusion 1(hidden)=1112395.328;Extrusion 24=7152.000 |

Crash / ANR: none
App still running at the end: 2342
STEP box-shell.step: 30988 bytes, starts with: ISO-10303-21;
STEP crankshaft.step: 12733171 bytes, starts with: ISO-10303-21;
Video pieces: 2

## My check (run 45293706792)
- No system dialogs on the screenshots; no crash or ANR; the app was still running at the end.
- Crankshaft screenshots (open, fillet, chamfer, STEP) show the part clearly; volumes match: 1,112,579 → 1,112,460 → 1,112,395 mm³.
- Box: its own body (24,000 mm³), the crankshaft is unchanged. Shell: 7,152 mm³ exactly as expected.
- STEP: crankshaft.step 12.7 MB (3,544 faceted triangles in it), box-shell.step 31 kB with true surfaces; both start with ISO-10303-21.
- Gap: the box and shell screenshots do not show the box (the camera was not fitted to it). Script fixed: fit after every view.
- Video: 2 pieces (ss-rec-01/02.mp4).

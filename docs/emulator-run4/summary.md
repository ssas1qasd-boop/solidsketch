# Emulator check 2026-11-23T21:25:35Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (80424782 bytes) · emulator: sdk_gphone64_x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 69.8 | open ok 67641 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Fillet 2.5 | ok | 19.7 | fillet ok 19548 edge 0 length 128.66 size 2.5 · status=1 body · 168,746.149 mm² · 1,112,459.568 mm³ · toast=Filleted · bodies=Extrusion 1=1112459.568 |
| 3 | Chamfer 1 | ok | 17.6 | chamfer ok 16497 edge 0 length 128.66 size 1 · status=1 body · 168,669.285 mm² · 1,112,395.328 mm³ · toast=Chamfered · bodies=Extrusion 1=1112395.328 |
| 4 | Box 40x30x20 | ok | 14.6 | box ok 13549 40.0x30.0x20.0 · status= · toast=Done · the sketch was pushed through the body and cut it · bodies=Extrusion 1=1107065.056 |
| 5 | Shell 2 (top open) | ok | 35.8 | shell ok 35027 top face 48 wall 2 · status= · toast=Shelled Extrusion 1 · bodies=Extrusion 1=404893.158 |
| 6 | Export STEP (box) | fail | 305.4 | (no answer in 300 s) |
| 7 | Export STEP (crankshaft) | fail | 303.7 | (no answer in 300 s) |

Crash / ANR: none
App still running at the end: NO
STEP box-shell.step: 0 bytes, starts with: 
STEP crankshaft.step: 0 bytes, starts with: 

## My check of the screenshots and logcat (run 45258785239)
- No video: screenrecord produced no file.
- Every screenshot is covered by a system "Pixel Launcher isn't responding" dialog (the emulator is short on memory). The app itself did not crash and had no ANR.
- Step 4 is wrong: the box did not become a new body. It cut into the crankshaft ("the sketch was pushed through the body and cut it"; volume 1,112,395 → 1,107,065).
- So step 5 shelled the crankshaft, not the box (405k mm³ instead of 7,152).
- Steps 6–7: STEP export got no answer within 300 s and wrote 0-byte files; logcat shows lowmemorykiller killing other apps (export of the shelled crankshaft is too heavy for the emulator).

# Emulator check 2026-12-29T20:27:17Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69268299 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 11.2 | open ok 10485 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | fail | 1625.1 | play fail 1624747 2 steps failed, 3 bodies · status=1 body · 102,263.08 mm² · 1,679,075.249 mm³ · toast= · bodies=hull=1679075.249;canopy=237585.935;Extrusion 26=96000.000 |
| 3 | Finish the shape | ok | 5.2 | clay ok 4390 2114 points, 0 picked · status=1 body · 102,263.08 mm² · 1,679,075.249 mm³ · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=hull=1679075.249;canopy=237585.935;Extrusion 26=32940.493 |
| 4 | Save | ok | 8.1 | save ok 7214 4014986 bytes · status=1 body · 102,263.08 mm² · 1,679,075.249 mm³ · toast=Saved model.ss · 3.8 MB · bodies=hull=1679075.249;canopy=237585.935;Extrusion 26=32940.493 |

Crash / ANR: none
App still running at the end: 2386

Timings (SSTIME, M8 gap 2):
- Open model.ss 7818 ms
STEP clay-hand.ss: 4014986 bytes, starts with: ���{W
Video pieces: 11

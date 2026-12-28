# Emulator check 2026-12-28T16:16:16Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69263291 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 8.1 | open ok 7279 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | ok | 7648.5 | play ok 7648216 0 steps failed, 6 bodies · status=1 body · 12,800 mm² · 96,000 mm³ · toast=Too many triangles · use a lower Smooth level · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;Extrusion 29=96000.000 |
| 3 | Finish the shape | ok | 8.5 | clay ok 7880 3264 points, 1 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;Extrusion 29=5887.227 |
| 4 | Save | ok | 14.2 | save ok 13592 10821672 bytes · status= · toast=Saved model.ss · 10.3 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;Extrusion 29=5887.227 |

Crash / ANR: none
App still running at the end: 2338

Timings (SSTIME, M8 gap 2):
- Open model.ss 5472 ms
STEP clay-hand.ss: 10821672 bytes, starts with: �����
Video pieces: 47

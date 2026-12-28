# Emulator check 2026-12-28T16:49:12Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69263291 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 13.3 | open ok 12764 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | ok | 9771.3 | play ok 9771264 0 steps failed, 6 bodies · status=1 body · 12,800 mm² · 96,000 mm³ · toast=Too many triangles · use a lower Smooth level · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;Extrusion 29=96000.000 |
| 3 | Finish the shape | ok | 12.6 | clay ok 11766 3840 points, 1 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;Extrusion 29=5887.098 |
| 4 | Save | ok | 20.4 | save ok 19848 10747345 bytes · status= · toast=Saved model.ss · 10.2 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;Extrusion 29=5887.098 |

Crash / ANR: none
App still running at the end: 2403

Timings (SSTIME, M8 gap 2):
- Open model.ss 10135 ms
STEP clay-hand.ss: 10747345 bytes, starts with: �����
Video pieces: 60

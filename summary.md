# Emulator check 2026-12-28T13:15:27Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69263271 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 11.2 | open ok 10822 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | ok | 4556.4 | play ok 4556136 0 steps failed, 7 bodies · status= · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.045;fin=1549.965 |
| 3 | Finish the shape | fail | 6.1 | clay fail 5182 no Clay session · status= · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.045;fin=1549.965 |
| 4 | Save | ok | 11.2 | save ok 10334 5441383 bytes · status= · toast=Saved model.ss · 5.2 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.045;fin=1549.965 |

Crash / ANR: none
App still running at the end: 2381

Timings (SSTIME, M8 gap 2):
- Open model.ss 8027 ms
STEP clay-hand.ss: 5441383 bytes, starts with: �����
Video pieces: 28

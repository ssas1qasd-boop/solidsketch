# Emulator check 2026-12-29T17:03:50Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69265899 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 11.2 | open ok 10689 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | fail | 1127.3 | play fail 1127215 4 steps failed, 9 bodies · status=1 face · 841.935 mm² · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897 |
| 3 | Finish the shape | fail | 6.1 | clay fail 5105 no Clay session · status=1 face · 841.935 mm² · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897 |
| 4 | Save | ok | 11.2 | save ok 10494 5731471 bytes · status=1 face · 841.935 mm² · toast=Saved model.ss · 5.5 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897 |

Crash / ANR: none
App still running at the end: 2369

Timings (SSTIME, M8 gap 2):
- Open model.ss 7971 ms
STEP clay-hand.ss: 5731471 bytes, starts with: ���{�
Video pieces: 8

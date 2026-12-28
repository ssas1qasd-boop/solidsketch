# Emulator check 2026-12-28T06:50:37Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69261007 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 13.4 | open ok 12681 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | ok | 1418.5 | play ok 1418366 0 steps failed, 9 bodies · status= · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.915 |
| 3 | Finish the shape | fail | 6.1 | clay fail 5347 no Clay session · status= · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.915 |
| 4 | Save | ok | 11.2 | save ok 10542 5731666 bytes · status= · toast=Saved model.ss · 5.5 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.915 |

Crash / ANR: none
App still running at the end: 2358

Timings (SSTIME, M8 gap 2):
- Open model.ss 9953 ms
STEP clay-hand.ss: 5731666 bytes, starts with: ���{�
Video pieces: 9

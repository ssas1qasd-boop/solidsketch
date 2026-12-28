# Emulator check 2026-12-28T05:15:14Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69253939 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 10.2 | open ok 9734 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | fail | 1179.4 | play fail 1178375 1 steps failed, 9 bodies · status= · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=252.515 |
| 3 | Finish the shape | fail | 4.1 | clay fail 4026 no Clay session · status= · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=252.515 |
| 4 | Save | ok | 9.1 | save ok 8259 5731642 bytes · status= · toast=Saved model.ss · 5.5 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=252.515 |

Crash / ANR: none
App still running at the end: 2360

Timings (SSTIME, M8 gap 2):
- Open model.ss 7634 ms
STEP clay-hand.ss: 5731642 bytes, starts with: ���{�
Video pieces: 8

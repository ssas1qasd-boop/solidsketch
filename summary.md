# Emulator check 2026-12-28T04:15:11Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69253063 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 8.1 | open ok 7128 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | fail | 1032.7 | play fail 1031852 1 steps failed, 9 bodies · status= · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=246.705 |
| 3 | Finish the shape | fail | 4.1 | clay fail 3605 no Clay session · status= · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=246.705 |
| 4 | Save | ok | 8.1 | save ok 7809 5731728 bytes · status= · toast=Saved model.ss · 5.5 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=246.705 |

Crash / ANR: none
App still running at the end: 2341

Timings (SSTIME, M8 gap 2):
- Open model.ss 5248 ms
STEP clay-hand.ss: 5731728 bytes, starts with: ���{G
Video pieces: 7

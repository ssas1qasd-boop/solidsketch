# Emulator check 2026-12-29T17:33:36Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69266203 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 9.2 | open ok 8943 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | ok | 1005.7 | play ok 1005301 0 steps failed, 9 bodies · status=1 body · 1,713.345 mm² · 251.897 mm³ · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897 |
| 3 | Finish the shape | fail | 4.1 | clay fail 3325 no Clay session · status=1 body · 1,713.345 mm² · 251.897 mm³ · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897 |
| 4 | Save | ok | 7.1 | save ok 6875 5731471 bytes · status=1 body · 1,713.345 mm² · 251.897 mm³ · toast=Saved model.ss · 5.5 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897 |

Crash / ANR: none
App still running at the end: 2363

Timings (SSTIME, M8 gap 2):
- Open model.ss 7037 ms
STEP clay-hand.ss: 5731471 bytes, starts with: ���{W
Video pieces: 7

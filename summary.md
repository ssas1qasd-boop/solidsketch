# Emulator check 2026-12-29T21:23:30Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69268315 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 9.1 | open ok 8640 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | fail | 6653.7 | play fail 6652674 5 steps failed, 41 bodies · status=1 body · 1,819.761 mm² · 212.266 mm³ · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897;ring0_0=108.315;ring1_0=12.568;ring2_0=9.164;ring3_0=11.983;ring4_0=3.909;ring5_0=3.258;pod_1=16088.629;well_1=263.981;ring0_1=114.068;ring1_1=11.168;ri |
| 3 | Finish the shape | fail | 5.1 | clay fail 4695 no Clay session · status=1 body · 1,819.761 mm² · 212.266 mm³ · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897;ring0_0=108.315;ring1_0=12.568;ring2_0=9.164;ring3_0=11.983;ring4_0=3.909;ring5_0=3.258;pod_1=16088.629;well_1=263.981;ring0_1=114.068;ring1_1=11.168;ring2_1=7.966;r |
| 4 | Save | ok | 10.2 | save ok 10009 7297444 bytes · status=1 body · 1,819.761 mm² · 212.266 mm³ · toast=Saved model.ss · 7.0 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897;ring0_0=108.315;ring1_0=12.568;ring2_0=9.164;ring3_0=11.983;ring4_0=3.909;ring5_0=3.258;pod_1=16088.629;well_1=263.981;ring0_1=114.068;ring1_1=11 |

Crash / ANR: none
App still running at the end: 2358

Timings (SSTIME, M8 gap 2):
- Open model.ss 6555 ms
STEP clay-hand.ss: 7297444 bytes, starts with: ���{G
Video pieces: 41

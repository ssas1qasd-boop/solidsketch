# Emulator check 2026-12-29T23:22:38Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69267879 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 11.2 | open ok 10852 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | fail | 6169.5 | play fail 6168858 2 steps failed, 22 bodies · status=1 body · 12,800 mm² · 96,000 mm³ · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.935;pod_0=14401.665;well_0=251.897;ring0_0=108.308;ring1_0=12.567;ring2_0=9.163;ring3_0=11.982;ring4_0=3.910;ring5_0=3.258;pod_1=16088.629;well_1=263.952;ring0_1=114.595;ring1_1=11.168;ring2_ |
| 3 | Finish the shape | ok | 6.1 | clay ok 6027 96 points, 0 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.935;pod_0=14401.665;well_0=251.897;ring0_0=108.308;ring1_0=12.567;ring2_0=9.163;ring3_0=11.982;ring4_0=3.910;ring5_0=3.258;pod_1=16088.629;well_1=263.952;ring0_1=114.595;ring |
| 4 | Save | ok | 11.2 | save ok 10934 6198180 bytes · status= · toast=Saved model.ss · 5.9 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.073;fin=1549.935;pod_0=14401.665;well_0=251.897;ring0_0=108.308;ring1_0=12.567;ring2_0=9.163;ring3_0=11.982;ring4_0=3.910;ring5_0=3.258;pod_1=16088.629;well_1=263.952;ring0_1=114.595;ring1_1=11.168;ring2_1=7.966;ring3_1=13.762;Ex |

Crash / ANR: none
App still running at the end: 2335

Timings (SSTIME, M8 gap 2):
- Open model.ss 8046 ms
STEP clay-hand.ss: 6198180 bytes, starts with: ���{G
Video pieces: 38

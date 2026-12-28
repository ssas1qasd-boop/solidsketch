# Emulator check 2026-12-28T10:58:24Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69261711 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 11.2 | open ok 10855 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | fail | 11179.3 | play fail 11178774 62 steps failed, 22 bodies · status=1 body · 12,800 mm² · 96,000 mm³ · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.045;fin=96000.000;pod_0=14401.665;well_0=251.915;ring0_0=108.316;ring1_0=12.577;ring2_0=9.155;ring3_0=11.978;ring4_0=3.905;ring5_0=3.245;pod_1=16088.629;well_1=261.998;ring0_1=114.092;ring1_1=11.173;rin |
| 3 | Finish the shape | ok | 6.1 | clay ok 5842 96 points, 0 picked · status= · toast=Clay applied · Undo takes it back · open Clay again to go on · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.045;fin=96000.000;pod_0=14401.665;well_0=251.915;ring0_0=108.316;ring1_0=12.577;ring2_0=9.155;ring3_0=11.978;ring4_0=3.905;ring5_0=3.245;pod_1=16088.629;well_1=261.998;ring0_1=114.092;rin |
| 4 | Save | ok | 11.2 | save ok 11093 6133277 bytes · status= · toast=Saved model.ss · 5.8 MB · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;lining=2433.045;fin=96000.000;pod_0=14401.665;well_0=251.915;ring0_0=108.316;ring1_0=12.577;ring2_0=9.155;ring3_0=11.978;ring4_0=3.905;ring5_0=3.245;pod_1=16088.629;well_1=261.998;ring0_1=114.092;ring1_1=11.173;ring2_1=7.966;ring3_1=13.740;E |

Crash / ANR: none
App still running at the end: 2380

Timings (SSTIME, M8 gap 2):
- Open model.ss 8125 ms
STEP clay-hand.ss: 6133277 bytes, starts with: ���{G
Video pieces: 68

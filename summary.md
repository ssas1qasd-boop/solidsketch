# Emulator check 2026-12-28T08:58:10Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69261711 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 11.2 | open ok 10244 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | fail | 4033.3 | play fail 4032967 5 steps failed, 47 bodies · status= · toast= · bodies=hull=1674875.875;canopy=237585.935;nacelle=23342.734;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897;ring0_0=108.315;ring1_0=12.568;ring2_0=9.164;ring3_0=11.983;ring4_0=3.909;ring5_0=3.258;pod_1=16088.629;well_1=263.981;ring0_1=114.068;ring1_1=11.168;ring2_1=7.966;ring3_1=13.760;ring4_1=4.950;ring5_1=2.511;pod_2=18 |
| 3 | Finish the shape | fail | 6.1 | clay fail 5841 no Clay session · status= · toast= · bodies=hull=1674875.875;canopy=237585.935;nacelle=23342.734;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897;ring0_0=108.315;ring1_0=12.568;ring2_0=9.164;ring3_0=11.983;ring4_0=3.909;ring5_0=3.258;pod_1=16088.629;well_1=263.981;ring0_1=114.068;ring1_1=11.168;ring2_1=7.966;ring3_1=13.760;ring4_1=4.950;ring5_1=2.511;pod_2=18106.704;well_ |
| 4 | Save | ok | 13.2 | save ok 12418 8843503 bytes · status= · toast=Saved model.ss · 8.4 MB · bodies=hull=1674875.875;canopy=237585.935;nacelle=23342.734;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897;ring0_0=108.315;ring1_0=12.568;ring2_0=9.164;ring3_0=11.983;ring4_0=3.909;ring5_0=3.258;pod_1=16088.629;well_1=263.981;ring0_1=114.068;ring1_1=11.168;ring2_1=7.966;ring3_1=13.760;ring4_1=4.950;ring5_1=2.511;p |

Crash / ANR: none
App still running at the end: 2370

Timings (SSTIME, M8 gap 2):
- Open model.ss 8141 ms
- Subtract 2211 ms
- Subtract 2018 ms
- Subtract 2230 ms
- Subtract 2262 ms
STEP clay-hand.ss: 8843503 bytes, starts with: �����
Video pieces: 25

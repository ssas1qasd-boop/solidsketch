# Emulator check 2026-12-29T18:54:51Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69267679 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 10.2 | open ok 9900 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | ok | 2639.9 | play ok 2639281 0 steps failed, 47 bodies · status= · toast= · bodies=hull=1674875.875;canopy=237585.935;nacelle=23342.734;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897;ring0_0=108.315;ring1_0=12.568;ring2_0=9.164;ring3_0=11.983;ring4_0=3.909;ring5_0=3.258;pod_1=16088.629;well_1=263.981;ring0_1=114.068;ring1_1=11.168;ring2_1=7.966;ring3_1=13.760;ring4_1=4.950;ring5_1=2.511;pod_2=1810 |
| 3 | Finish the shape | fail | 6.1 | clay fail 5806 no Clay session · status= · toast= · bodies=hull=1674875.875;canopy=237585.935;nacelle=23342.734;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897;ring0_0=108.315;ring1_0=12.568;ring2_0=9.164;ring3_0=11.983;ring4_0=3.909;ring5_0=3.258;pod_1=16088.629;well_1=263.981;ring0_1=114.068;ring1_1=11.168;ring2_1=7.966;ring3_1=13.760;ring4_1=4.950;ring5_1=2.511;pod_2=18106.704;well_ |
| 4 | Save | ok | 12.1 | save ok 11901 8843520 bytes · status= · toast=Saved model.ss · 8.4 MB · bodies=hull=1674875.875;canopy=237585.935;nacelle=23342.734;lining=2433.073;fin=1549.963;pod_0=14401.665;well_0=251.897;ring0_0=108.315;ring1_0=12.568;ring2_0=9.164;ring3_0=11.983;ring4_0=3.909;ring5_0=3.258;pod_1=16088.629;well_1=263.981;ring0_1=114.068;ring1_1=11.168;ring2_1=7.966;ring3_1=13.760;ring4_1=4.950;ring5_1=2.511;p |

Crash / ANR: none
App still running at the end: 2317

Timings (SSTIME, M8 gap 2):
- Open model.ss 7715 ms
- Subtract 1983 ms
- Subtract 2081 ms
- Subtract 2114 ms
- Subtract 2235 ms
STEP clay-hand.ss: 8843520 bytes, starts with: �����
Video pieces: 17

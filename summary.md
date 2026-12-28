# Emulator check 2026-12-28T08:26:49Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69253939 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 11.2 | open ok 10625 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | fail | 11696.5 | (no answer in 11400 s) |
| 3 | Finish the shape | fail | 9.1 | clay fail 7437 java.lang.OutOfMemoryError: Failed to allocate a 28753936 byte allocation with 14833456 free bytes and 14MB until OOM, target footprint 603979776, growth limit 603979776 · status=1 body · 12,800 mm² · 96,000 mm³ · toast= · bodies=hull=1679074.481;canopy=237585.935;nacelle=23342.734;duct=8464.296;bed=9473.354;Extrusion 29=96000.000 |
| 4 | Save | fail | 15.4 | (no answer in 300 s) |

Crash / ANR: 12-28 08:26:37.835 E/AndroidRuntime( 2374): FATAL EXCEPTION: main
App still running at the end: NO

Timings (SSTIME, M8 gap 2):
- Open model.ss 7987 ms
STEP clay-hand.ss: 0 bytes, starts with: 
Video pieces: 71

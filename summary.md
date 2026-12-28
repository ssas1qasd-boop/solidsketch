# Emulator check 2026-12-28T03:59:42Z

APK: app/build/outputs/apk/debug/solidsketch_v27-debug.apk (69253063 bytes) · emulator: Android SDK built for x86_64, Android 15, abi x86_64

| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 12.2 | open ok 11225 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | Film by hand | ok | 101.5 | play ok 101074 0 steps failed, 2 bodies · status= · toast=Profile 1 made · tap it, then a path (Sweep) or more profiles (Loft) · bodies=hull=1682967.964;canopy=237594.835 |
| 3 | Finish the shape | fail | 2.0 | clay fail 1823 no Clay session · status= · toast= · bodies=hull=1682967.964;canopy=237594.835 |
| 4 | Save | ok | 4.1 | save ok 3939 1631368 bytes · status= · toast=Saved model.ss · 1.6 MB · bodies=hull=1682967.964;canopy=237594.835 |

Crash / ANR: none
App still running at the end: 2374

Timings (SSTIME, M8 gap 2):
- Open model.ss 8003 ms
STEP clay-hand.ss: 1631368 bytes, starts with: �����
Video pieces: 1

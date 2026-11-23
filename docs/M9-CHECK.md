# Emulator check (owner 2026-11-23)

Every M9 feature or fix is checked with `scripts/emulator_check.sh` before it is called done: the debug APK (x86_64) on an
Android 15 emulator (API 35, google_apis, Pixel 6 profile), driven by debug-only adb broadcasts (`EmulatorHooks.kt`: the same
functions the buttons call; no license key or secret), a screenshot after every step from Front, Side and the isometric view,
the screen recorded, logcat kept, crashes and ANRs reported. I look at the screenshots and the video myself before reporting.

Where it runs: this build machine has no KVM (`/dev/kvm` missing; the emulator refuses x86_64 without it), so on GitHub
Actions: `.github/workflows/emulator.yml` (manual: `gh workflow run emulator.yml --ref <branch>`, then `gh run watch`,
`gh run download`). With KVM: start an AVD headless (`-no-window -gpu swiftshader_indirect`) and run the script directly.

## Steps (M8-PARITY.md section 8)
| # | Step | Command | Expected |
|---|---|---|---|
| 1 | Open crankshaft.ss | `open crankshaft.ss` | 1 body, about 1,112,579 mm³ |
| 2 | Fillet 2.5 | `fillet 2.5` (longest straight edge) | body changes, closed, no crash |
| 3 | Chamfer 1 | `chamfer 1` | as above |
| 4 | Box 40 × 30 × 20 | `box 40 30 20` (Top plane, Rectangle, Extrude) | new body 24,000 mm³ |
| 5 | Shell 2, top open | `shell 2` | toast "Shelled …", 7,152 mm³ |
| 6 | Export STEP (box) | `step box-shell.step` | file starts with ISO-10303-21, toast "Saved … (STEP) · true surfaces" |
| 7 | Export STEP (crankshaft) | `step crankshaft.step` | as above |
Add a row here for every M9 feature, and a command in EmulatorHooks / the script.

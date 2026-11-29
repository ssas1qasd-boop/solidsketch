# HTML functions ported per milestone (reference/sky/solidsketch-sky.html)

| K | Video | HTML functions | Native |
| --- | --- | --- | --- |
| K0 | 01 (box, orbit, Fit) | none: the Editor's own camera, orbit and Fit are used (no Sky viewport) | `EditorActivity.skyMode`, `sky/SkyOverlay.kt` (triad x / y / z, the "Sky ON" switch) |
| K1 | (all letters) | block 4: `TPL`, `M`, `resample`, `norm2`, `isEx`, `strokeShape`, `recognise`, `isCross`, `NAMES`; `T`, `anchor`, the pointerdown / pointermove / up handlers (writer part), `finish`, `idraw` (ring, ink, flash), `run` (two-letter rules P/PL, M then R/V, W then L), `keydown` | `sky/SkyLetters.kt`, `sky/SkyInk.kt`, `sky/SkyCommands.kt`, `SkyOverlay.InkLayer`; emulator `sky replay` / `sky key` |
| K2 | 04 (Twist) | block 2: `rings()` (frame u0 / v0, twist rotation), `startTwist`, `applyTwist`, pointermove `'twist'`, pointerup `'twist'` (under 0.07 = none), `holdPtr` / `'mid'` (hold), `hit` (place on the axis) | `sscore/src/sky.cpp` (`sscore_sky_frame`, `_refine`, `_frac`, `_kinks`, `_points`, `_apply`), `sky/SkyTwist.kt` (`TwistGesture`, `SkyState`), `EditorActivity.skyTwist*` |

Golden data: `tools/sky-golden/g_letters.py` (720 letter cases), `g_traces.py` (26 letter finger traces + replay), `g_twist.py`
(video 04 gesture: -720 deg from t0 = 0.300, 964 ring corners) -> `tests/sky/golden/`, `sscore/src/sky_golden_twist.inc`.

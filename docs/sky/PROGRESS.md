# Sky mode (M10) progress

A milestone gets ✓ only after the owner's OK from his phone.

| K | What | State |
| --- | --- | --- |
| K0 | Groundwork, Sky switch, skycore + JNI, Fix 2 (Clipper2), Fix 3 (OCC prefix), Fix 4 (SkyController) | delivered 2026-11-29 (APK m10-k0k1); emulator run k1 33/33; release check OK; waiting for the phone |
| K1 | Letters and touch | delivered 2026-11-29; emulator: 11 two-finger letters in a row + 14 traces read right; JVM: native = HTML on 720 letter cases (26/26 letters 20/20), 26 HTML finger traces read alike; waiting for the phone |
| K2 | Twist end to end on the no-bake layer | delivered 2026-11-29 (APK 26-sky-k2, K2-REPORT.md); interfaces frozen; waiting for the phone |
| K6 | Sketch commands (agent C, branch `sky-c`) | delivered for review 2026-11-30 (APK 26-sky-k6): R, O, 4, 6, PL, L, Ex (extrudeDir), Revolve, Helical, 2D copy / mirror, W-L Sweep, Y Loft, S, G, P, N, B; JVM: 12 HTML finger traces of videos 22-34 replayed, state within 4e-14 mm; emulator run 46361680019 (plan `k6`): 75/75 steps, no crash, golden 10 HTML solids rebuilt (polygons, loft exact; circle +0.10 %, revolve +0.08 %, helical +0.65 %, sweep +0.64 %); waiting for the phone |
| K3-K9 | | not started |

Base: `21137a8` (ai0c APK). Mapping onto the real code: `MAPPING.md`.

## Open for the owner
- `tools/sky-golden/README.md` lists `v_rv.py`, `v_new.py`, `v_ngon.py`, `v_del.py`, `v_group.py`, `sheet.sh`: they are
  not in the handoff zip (needed for the golden data of videos 22-34, 40, 44 in K6 / K7).
- Refinement makes big bodies heavier (a 360-degree revolved vase: 2.7k -> 33k triangles at 1/64); frame rate on the
  phone is NOT VERIFIED.
- DONE (Fix 2): Clipper2 + CrossSection. Was: **CrossSection is not in SolidSketch's Manifold build** (`sscore/CMakeLists.txt`: no CrossSection / Clipper2). Turning it on
  needs Clipper2 (Boost Software License 1.0), a new library, against "no new library". Decide before K4: allow Clipper2,
  or do the slice offsets another way.
- The plan's "feature node" does not exist: undo is whole-model snapshots (`History.kt`). Sky keeps the body's Sky params
  on the body (and in `.ss`) so a Sky step stays editable (see MAPPING.md).

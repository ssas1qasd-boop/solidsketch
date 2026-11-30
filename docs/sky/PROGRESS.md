# Sky mode (M10) progress

A milestone gets ✓ only after the owner's OK from his phone.

| K | What | State |
| --- | --- | --- |
| K0 | Groundwork, Sky switch, skycore + JNI, Fix 2 (Clipper2), Fix 3 (OCC prefix), Fix 4 (SkyController) | delivered 2026-11-29 (APK m10-k0k1); emulator run k1 33/33; release check OK; waiting for the phone |
| K1 | Letters and touch | delivered 2026-11-29; emulator: 11 two-finger letters in a row + 14 traces read right; JVM: native = HTML on 720 letter cases (26/26 letters 20/20), 26 HTML finger traces read alike; waiting for the phone |
| K2 | Twist end to end on the no-bake layer | delivered 2026-11-29 (APK 26-sky-k2, K2-REPORT.md); interfaces frozen; waiting for the phone |
| K3 + K5 | Deformers; body commands (agent A, `sky-a`) | code done; emulator k3 passed (run 46362088024); k5 not run yet; being merged |
| K4 | Slicer: Round, Shell, Hole, Emboss (agent B, `sky-b`) | WIP: agent B finishes it on `sky-b`, then merge |
| K6 | Sketch commands (agent C, `sky-c`) | code done; emulator k6 75/75 on sky-c (run 46361680019): R, O, 4, 6, PL, L, Ex, Revolve, Helical, 2D copy / mirror, W-L Sweep, Y Loft, S, G, P, N, B; JVM: 12 HTML traces of videos 22-34 within 4e-14 mm; golden 10 HTML solids (polygons, loft exact; circle +0.10 %, revolve +0.08 %, helical +0.65 %, sweep +0.64 %); being merged |
| K7 + K8 | Contact, Move, Delete, Lock, Group; push to cut, hinge, bridge, path, section (agent D, `sky-d`) | emulator k7 run 46362273375: 5 fails (touch grabs "Extrusion 1"); agent D fixes it on `sky-d`, then merge |
| K9 | Acceptance on all 45 videos | not started |

Base: `21137a8` (ai0c APK). Mapping onto the real code: `MAPPING.md`.

## Owner decisions (2026-11-30, MAPPING.md approved)
- No bake: base mesh + Sky layer, Sky evaluated last. The four section-4 proposals as written.
- Clipper2 is a direct dependency, shared with Manifold CrossSection.
- Every Sky APK has its own, growing versionCode and versionName; number ranges for op codes and test cases: `RANGES.md`.
- Merge order (integration branch stays green at every step): sky-a + sky-c first (all tests + emulator, k5 too);
  sky-b after K4 passes on sky-b; sky-d after k7 / k8 pass on sky-d. Then deliver K by K from K3.

## Now (2026-11-30)
- Session 2 took over. This container cannot reach dl.google.com (Android SDK): no local Gradle; APKs, JVM tests and
  the emulator run on GitHub Actions (`gh workflow run emulator.yml --ref <branch>`, plan word in `scripts/emulator_plan`).
  Host C++ tests run here (`bash scripts/fetch_deps.sh` then `bash scripts/host_tests.sh 300 <numbers>`).
- Exact next step: merge sky-a into `claude/new-session-d5qosj` (move its K3 / K5 cases into `sky_tests_k3.inc` /
  `sky_tests_k5.inc`), then sky-c; host tests; emulator k3, k5, k6.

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

# Sky mode (M10) progress

A milestone gets ✓ only after the owner's OK from his phone.

| K | What | State |
| --- | --- | --- |
| K0 | Groundwork, Sky switch, skycore + JNI, Fix 2 (Clipper2), Fix 3 (OCC prefix), Fix 4 (SkyController) | delivered 2026-11-29 (APK m10-k0k1); emulator run k1 33/33; release check OK; waiting for the phone |
| K1 | Letters and touch | delivered 2026-11-29; emulator: 11 two-finger letters in a row + 14 traces read right; JVM: native = HTML on 720 letter cases (26/26 letters 20/20), 26 HTML finger traces read alike; waiting for the phone |
| K2 | Twist end to end on the no-bake layer | delivered 2026-11-29 (APK 26-sky-k2, K2-REPORT.md); interfaces frozen; waiting for the phone |
| K3 | Deformers: Spin, Bulge/Bend, Neck, Bend from a point, Taper, Stretch, Wave, T (agent A) | merged; host 1100-1101 pass (golden vs HTML 0.1 mm, 4 property bodies); emulator k3 on the merge run 46386602073 OK; APK next (2603) |
| K5 | Body commands: Copy, Array, Mirror, Polar, Slice, Measure, Undo/Redo taps, F, H, Z (agent A) | merged; k5 crashed (addBodies freed new meshes before setBodies held them) -> fixed e0cf82b; k5 run 46393509679 OK |
| K4 | Slicer: Round, Shell, Hole, Emboss (agent B, `sky-b`) | code done on `sky-b` (merged with 8a5bb9f); host 182/182 (K4 1200-1205: golden vs HTML worst 0.005 mm on the column, properties on the 4 other bodies); JVM 109/109; emulator k4 25/25 (run 46398558364); APK 2604 / 26-sky-k4; phone NOT VERIFIED; ready to merge |
| K6 | Sketch commands (agent C, `sky-c`) | merged; emulator k6 on the merge run 46386626832 OK (75/75 on sky-c, run 46361680019): R, O, 4, 6, PL, L, Ex, Revolve, Helical, 2D copy / mirror, W-L Sweep, Y Loft, S, G, P, N, B; JVM: 12 HTML traces of videos 22-34 within 4e-14 mm; golden 10 HTML solids (polygons, loft exact; circle +0.10 %, revolve +0.08 %, helical +0.65 %, sweep +0.64 %); being merged |
| K7 + K8 | Contact, Move, Delete, Lock, Group; push to cut, hinge, bridge, path, section (agent D, `sky-d`) | code done on `sky-d` (merged with 8a5bb9f); emulator k7 15/15 (run 46398551360), k8 26/26 (run 46398555777), JVM 108/108, host 181/181 (K7 cases 1500-1504). Fixed: setup hides the opened crankshaft (it covered A and B), previews hold the moved body (native crash), Delete X gives up a started Push to cut, Group after restore, a hinged body is not stuck, section skips empty halves (GL crash), skycore_gap touching tolerance. Phone NOT VERIFIED |
| K9 | Acceptance on all 45 videos | not started |

Base: `21137a8` (ai0c APK). Mapping onto the real code: `MAPPING.md`.

## Owner decisions (2026-11-30, MAPPING.md approved)
- No bake: base mesh + Sky layer, Sky evaluated last. The four section-4 proposals as written.
- Clipper2 is a direct dependency, shared with Manifold CrossSection.
- Every Sky APK has its own, growing versionCode and versionName; number ranges for op codes and test cases: `RANGES.md`.
- Merge order (integration branch stays green at every step): sky-a + sky-c first (all tests + emulator, k5 too);
  sky-b after K4 passes on sky-b; sky-d after k7 / k8 pass on sky-d. Then deliver K by K from K3.

## Now (2026-11-30)
- `claude/new-session-d5qosj` = sky-a + sky-c merged and green: host 176/176 (`bash scripts/host_tests.sh 300`), JVM 105/105
  (CI), emulator k3, k5, k6 OK. Agents B (K4, `sky-b`) and D (k7 fix, `sky-d`) still working; merge each when it reports green.
- Local builds: SDK at ~/android-sdk (`bash scripts/setup_cloud_sdk.sh`); Gradle downloads through the proxy fail at random
  (404): retry, never `--refresh-dependencies`. CI is the reference: `gh workflow run emulator.yml --ref <branch> -f plan=k3`.
- Exact next step: K3 delivery: APK (versionCode 2603) from CI (arm64 needs OCC arm64: build or CI), emulator k3 recording
  beside HTML videos 02, 03, 05-08, 14, 19, NOT VERIFIED list; then K5 (2605), K6 (2606).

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

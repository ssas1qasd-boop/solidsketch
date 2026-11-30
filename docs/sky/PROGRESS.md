# Sky mode (M10) progress

A milestone gets ✓ only after the owner's OK from his phone.

| K | What | State |
| --- | --- | --- |
| K0 | Groundwork, Sky switch, skycore + JNI, Fix 2 (Clipper2), Fix 3 (OCC prefix), Fix 4 (SkyController) | delivered 2026-11-29 (APK m10-k0k1); emulator run k1 33/33; release check OK; waiting for the phone |
| K1 | Letters and touch | delivered 2026-11-29; emulator: 11 two-finger letters in a row + 14 traces read right; JVM: native = HTML on 720 letter cases (26/26 letters 20/20), 26 HTML finger traces read alike; waiting for the phone |
| K2 | Twist end to end on the no-bake layer | delivered 2026-11-29 (APK 26-sky-k2, K2-REPORT.md); interfaces frozen; waiting for the phone |
| K3 | Deformers: Spin, Bulge/Bend, Neck, Bend from a point, Taper, Stretch, Wave, T (agent A) | merged; Bend from a point made a Twist (HTML topPend rule half ported) -> fixed + JVM repro; host 1100-1101; k3 OK run 46411309534; APK 2603 delivered 2026-11-30, waiting for the phone |
| K4 | Slicer: Round, Shell, Hole Q, Emboss I (agent B) | merged; host 1200-1205 (golden worst 0.005 mm); k4 OK run 46409012635; double tap = Round / Shell, held still 0.9 s = Lock (HTML 438); k4 OK run 46439335115 on 8c89212; APK 2604 delivered 2026-11-30 (clips dist/k4-videos), waiting for the phone |
| K5 | Body commands: Copy, Array, Mirror, Polar, Slice, Measure, Undo/Redo taps, F, H, Z (agent A) | merged; addBodies freed new meshes before setBodies held them -> fixed; k5 OK run 46411323390 |
| K6 | Sketch commands (agent C) | merged; k6 OK run 46411337600 (twist test circle starts small on an empty side) |
| K7 + K8 | Contact, Move, Delete, Lock, Group; push to cut, hinge, bridge, path, section (agent D) | merged; k7 failures were the crankshaft covering A / B (setup now hides it) + 6 app bugs fixed by agent D; settle looped for ever on a wide body -> fixed + JVM repro; k7 OK run 46409028397, k8 OK run 46409042788; host 1500-1504 |
| K9 | Acceptance on all 45 videos | not started |

Base: `21137a8` (ai0c APK). Mapping onto the real code: `MAPPING.md`.

## Owner decisions (2026-11-30, MAPPING.md approved)
- No bake: base mesh + Sky layer, Sky evaluated last. The four section-4 proposals as written.
- Clipper2 is a direct dependency, shared with Manifold CrossSection.
- Every Sky APK has its own, growing versionCode and versionName; number ranges for op codes and test cases: `RANGES.md`.
- Merge order (integration branch stays green at every step): sky-a + sky-c first (all tests + emulator, k5 too);
  sky-b after K4 passes on sky-b; sky-d after k7 / k8 pass on sky-d. Then deliver K by K from K3.

## Now (2026-11-30)
- `claude/new-session-d5qosj` = all four branches merged (sky-a, sky-b, sky-c, sky-d) + merge fixes; green: host 187/187,
  JVM 116/116, emulator k3, k4, k5, k6, k7, k8 all OK on 4c3335e.
- Local builds: SDK ~/android-sdk (`scripts/setup_cloud_sdk.sh`); OCC arm64 in ~/.cache/solidsketch/occt; Gradle needs
  ~/.gradle/init.d/central-mirror.gradle (Google's Maven Central mirror first; the proxy answers 404 at random).
- Work branch `sky-merge-ac` (Twist/Path rule + K4 version + k2 plan fix) is ahead of `claude/new-session-d5qosj`;
  merged; k2 44/44 run 46455900612, k6 46418533752, k8 46418549811, k4 46439335115 OK on the rule.
- k2 plan: trace S runs Save, which opens the system picker over the app; B..Z then timed out (not a hang, seen also
  before the rule). The plan now presses Back after S.
- Delivery: K3 (2603) and K4 (2604, dist/solidsketch-m10-k4-26-sky-k4-2026-11-30.apk, clips from run 46439335115) sent.
- Exact next step: K5 delivery (versionCode 2605, `26-sky-k5`, arm64 APK `bash scripts/gradlew.sh --max-workers=3
  -Pabis=arm64-v8a assembleDebug`, k5 recording beside its videos), then K6 (2606), K7 (2607), K8 (2608); then K9.

## Open for the owner
- `tools/sky-golden/README.md` lists `v_rv.py`, `v_new.py`, `v_ngon.py`, `v_del.py`, `v_group.py`, `sheet.sh`: they are
  not in the handoff zip (needed for the golden data of videos 22-34, 40, 44 in K6 / K7).
- Refinement makes big bodies heavier (a 360-degree revolved vase: 2.7k -> 33k triangles at 1/64); frame rate on the
  phone is NOT VERIFIED.
- DONE (Fix 2): Clipper2 + CrossSection. Was: **CrossSection is not in SolidSketch's Manifold build** (`sscore/CMakeLists.txt`: no CrossSection / Clipper2). Turning it on
  needs Clipper2 (Boost Software License 1.0), a new library, against "no new library". Decide before K4: allow Clipper2,
  or do the slice offsets another way.
- Twist vs Follow path (owner 2026-11-30): `sky/SkyDxRule.kt`: sweep round the axis point at the stroke's start
  height, 30 deg in one direction AND the stroke turning with it (>= half the sweep) = Twist; no screen distance. The
  turning check was needed: video 41's path sweeps ~90 deg round the copy in one direction (it turns the other way).
  JVM `SkyDxRuleTest` (videos 04 / 41 from `tools/sky-golden/g_dx.py`, big, small, hexagon, pentagon, irregular, paths).
  Open: a finger tracing a deeply concave section outline exactly (star, radius 60-140) reads as Path.
- The plan's "feature node" does not exist: undo is whole-model snapshots (`History.kt`). Sky keeps the body's Sky params
  on the body (and in `.ss`) so a Sky step stays editable (see MAPPING.md).

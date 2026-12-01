# Sky mode (M10) progress

A milestone gets ✓ only after the owner's OK from his phone.

| K | What | State |
| --- | --- | --- |
| K0 | Groundwork, Sky switch, skycore + JNI, Fix 2 (Clipper2), Fix 3 (OCC prefix), Fix 4 (SkyController) | delivered 2026-11-29 (APK m10-k0k1); emulator run k1 33/33; release check OK; waiting for the phone |
| K1 | Letters and touch | delivered 2026-11-29; emulator: 11 two-finger letters in a row + 14 traces read right; JVM: native = HTML on 720 letter cases (26/26 letters 20/20), 26 HTML finger traces read alike; waiting for the phone |
| K2 | Twist end to end on the no-bake layer | delivered 2026-11-29 (APK 26-sky-k2, K2-REPORT.md); interfaces frozen; waiting for the phone |
| K3 | Deformers: Spin, Bulge/Bend, Neck, Bend from a point, Taper, Stretch, Wave, T (agent A) | merged; Bend from a point made a Twist (HTML topPend rule half ported) -> fixed + JVM repro; host 1100-1101; k3 OK run 46411309534; APK 2603, again as 2605 with AI-1, waiting for the phone |
| K4 | Slicer: Round, Shell, Hole Q, Emboss I (agent B) | merged; host 1200-1205 (golden worst 0.005 mm); k4 OK run 46409012635; double tap = Round / Shell, held still 0.9 s = Lock (HTML 438); k4 OK run 46439335115 on 8c89212; APK 2604, again as 2606 with AI-1, waiting for the phone |
| K5 | Body commands: Copy, Array, Mirror, Polar, Slice, Measure, Undo/Redo taps, F, H, Z (agent A) | merged; addBodies freed new meshes before setBodies held them -> fixed; k5 OK run 46411323390 |
| K6 | Sketch commands (agent C) | merged; k6 OK run 46411337600 (twist test circle starts small on an empty side) |
| K7 + K8 | Contact, Move, Delete, Lock, Group; push to cut, hinge, bridge, path, section (agent D) | merged; k7 failures were the crankshaft covering A / B (setup now hides it) + 6 app bugs fixed by agent D; settle looped for ever on a wide body -> fixed + JVM repro; k7 OK run 46409028397, k8 OK run 46409042788; host 1500-1504 |
| K9 | Acceptance on all 50 videos | done 2026-12-01 on APK 2615 26-sky-fin2-ai1 (`K9-REPORT.md`); waiting for the phone |

## Finish plan (owner 2026-12-01, `FINISH-PLAN.md`): state
| Item | Code + tests | Emulator |
| --- | --- | --- |
| Version label = versionName | done | k2 label OK (46595491531, 46599369613) |
| Bug 3 twist dropped (touching body: Push to cut timer) | done, k2 step failed first (46592617932) | k2 OK 46599369613 |
| Bug 3c a final Twist that fails keeps the largest tenth that passes + message | done | k2 OK 46600328108 (kept 72°, message); without the fix: run 46600323496 (branch b3c-old) |
| 23 Plan 2D line, 32 orange cut, pictures 28/30/23 | done | ovl rerun 46602281730 (the first run hit the Mirror crash) |
| 21 Mirror live twin | done (host 1703); k5 crash (axis 12 numbers) fixed | k5 46600889745 |
| L4 loft from a face, tangent 0..3 | done (host 1704, JVM loftFromAFaceTangent) | lf 46602825736 |
| L5 editable + .ss (skySketch) | done (JVM loftStaysEditable failed first) | lf 46602825736 |
| C tilt (46) | done (golden v46, JVM box 0.05 mm) | lf 46602825736 |
| D draw on face + neck (47) | done (golden v47, JVM box 0.05 mm) | lf 46602825736 |
| E Ex on face; inward = hole (owner; the HTML stops at 0) | done (golden v49, JVM box 0.05 mm) | lf 46602825736 |
| F select a face, Ex push / M V slide (50) | done (golden v50, JVM box 0.05 mm) | lf 46602825736 |
| K9 | done: all 50 videos pass on 2615 (`K9-REPORT.md`), clips + sheet delivered | 11 plans OK on 2615 |

Base: `21137a8` (ai0c APK). Mapping onto the real code: `MAPPING.md`.

## Owner decisions (2026-11-30, MAPPING.md approved)
- No bake: base mesh + Sky layer, Sky evaluated last. The four section-4 proposals as written.
- Clipper2 is a direct dependency, shared with Manifold CrossSection.
- Every Sky APK has its own, growing versionCode and versionName; number ranges for op codes and test cases: `RANGES.md`.
- Merge order (integration branch stays green at every step): sky-a + sky-c first (all tests + emulator, k5 too);
  sky-b after K4 passes on sky-b; sky-d after k7 / k8 pass on sky-d. Then deliver K by K from K3.

## Now (2026-11-30)
- Branch `sky-ai1` = Sky + origin/ai-npu (AI-0d + AI-1: Gemma, AgentLoop with 9 tools, one undo step per request), pushed
  to `claude/new-session-d5qosj`. The phone had AI-1: earlier Sky APKs (2603, 2604) did not have it.
- Green on the merge: JVM 140/140, host 187/187 (crankshaft case needs `scripts/host_tests.sh 180 0`: 36 s > 30 s
  default), emulator ai1 46460844022 13/13 (AgentLoop on real geometry, one undo), k3 46460849461, k4 46460854022,
  k5 46460859678, k6 46460866066, k7 46460872459, k8 46460881360; Build APK workflow fixed (46463185357 OK).
- Delivered 2026-11-30 (no model inside; reads it from Download; QNN libs from `scripts/fetch_qnn_libs.sh` inside):
  2605..2610 = K3..K8 `-ai1` (`scripts/sky_apks.sh`), clips `dist/sky-ai1/k*/` (`scripts/sky_clips.py`).
- K6 differences (owner 2026-11-30) checked: the app = the HTML in all three (`sky k6 golden`). Revolve was a full ring;
  the clip was cut 8 s early (recording start guessed): now `rec-start.txt` + `scripts/sky_clips.py` (tests/tools).
  Sweep / Loft: the plan drew other things than videos 28 / 29; now their own numbers; `sky k6 like` failed (run
  46478611676: +151 % / +365 %), passes (run 46488370785: +0.65 % / 0.00 %). Delivered as 2611.
- Bugs (owner 2026-12-01, phone recordings): 1 giant bodies FIXED (EditorRenderer: near / far from the scene each frame,
  far / near <= 1e5, a body around the eye drawn from inside; size warning > 10 m; emulator lf render-check failed in
  46570988446, passes in 46573087481 / 46576320822); 2 Clear all / N in Sky FIXED (the Sky sketch is part of every history
  step; N = Clear all; lf failed 46568787291, passes); 3 Twist kept: NOT REPRODUCED on the emulator (a 1008 deg twist
  stays and draws, also with the hold lifted 2.5 s late); waiting for the owner's APK version / steps.
- Overlays (owner 2026-12-01, Sky_overlays_images.zip): SkyMarks + markers A, B, C; emulator plan ovl (shots during each
  gesture), contact sheet in dist/sky-ai1/overlays-sheet.png. Not matched: see the delivery note.
- Loft / faces step (owner 2026-12-01, approved LOFT-PLAN.md + answers; v3 HTML reference/sky/solidsketch-sky-v3.html,
  videos 46-50 in docs/sky/videos, golden tools/sky-golden/g_v3.py -> tests/sky/golden/v3; emulator plan `lf`; host block
  1700). Order: A, B, L1-L5, C, D, E, F; then overlays (owner's Sky_overlays_images.zip), then K9.
  - DONE A Move a sketch (JVM v48MoveSketch, emulator lf 46555314695), B + L1 + L2 sections / Y through all (Smooth, Y Y =
    Straight; JVM v48LoftThroughSections + sectionsOfDifferentShapes; host 1700-1701; emulator 46556575846, like video 48
    +0.14 %), L3 rail (host 1702, JVM aStrokeBesideTheSectionsIsTheRail; emulator run 46560463000 pending).
  - NEXT L4 face -> profile with tangent end (Tangent ×1.0, drag 0..3), L5 editable + .ss, then C tilt (46), D draw on
    face (47), E Ex on face (49), F face select (50). Each: failing test first, clip beside its video (scripts/sky_clips.py
    "#step|video|name|start s"). APK next versionCode 2612.
- Local builds: SDK ~/android-sdk (`scripts/setup_cloud_sdk.sh`); OCC arm64 in ~/.cache/solidsketch/occt; Gradle needs
  ~/.gradle/init.d/central-mirror.gradle (Google's Maven Central mirror first; the proxy answers 404 at random).
- Exact next step: check emulator lf run 46560463000 (L3 rail); then L4 (see above). Later: Sky commands as
  tools in the AgentLoop (owner's catalog).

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

# Progress

## Current milestone
**NOW (2026-12-03): branch `ai-qwen-vl` (from ai-geniex e02bae3), owner's Qwen3-VL request A-H.** Model = Qwen3-VL-4B-Instruct
Q4_0 + mmproj F16 only (Gemma dropped; check: `docs/ai/QWEN3VL.md`, LICENSES updated). Engine: same AiBatch/llama.cpp, ChatML
(template checked from the GGUF), ONE KV pool of 16,384 cells (`kv_unified`), the agents' system prompt computed once and
`seq_cp`'d, full pool = the biggest agent ends "out of room for this many agents"; GBNF grammar per agent (`AiCommands.GBNF`,
planner free); pictures via libmtmd into one sequence (first model turn of the run takes it, <= 512 px). C fixes: dictionary
(`docs/ai/COMMANDS.md` + `ai/AiCommands`, direct path), `ai/AiFormats` (Qwen <tool_call>, fences, tool_calls, string args,
invented Result lines stripped, short human errors), plan target none/new/empty/missing = free region, no tick without
changed bodies, 0.1-2000 mm, history as context, Developer > Share AI log. Benchmark + crankshaft/question/picture checked on
the bodies (`ai/AiBenchExtras`). Emulator plan `qwen` (cases in `tests/ai/phone_answers.json`). PC steps `docs/ai/PC-BUILD.md`.
Commits 6b7de96, 6f2482c, a76a83e, ef79ddf, 4f0addc. Verified: JVM ai.* tests, compileDebugKotlin + native build.
Emulator run 47153018502 (`qwen`): 55/55 ok, no crash (9 phone/Qwen cases, direct path, AI log, picture, 3/10/50 EN+AR, benchmark).
NOT VERIFIED (phone only): NPU use, speed, memory, the vision part on the phone, answer quality, Arabic through the grammar.
**Next:** the owner builds per `docs/ai/PC-BUILD.md`, runs Developer > Agents benchmark on the phone, sends the table + Share AI log.
## Half done
- Nothing. GMP/MPFR still deferred (see Decisions); not part of this benchmark.

## Next step
- **AI-1 (2026-11-26), code done, waiting for the emulator run and the owner's phone test:** `ai/AiAgent` = 9 tools with a
  ToolValidator each (createBox, createCylinder, createSphere, move, rotate, combine union/subtract/intersect (args target +
  with), shell, delete, listBodies) + the AgentLoop (one JSON line per turn, "Result: …" / "Tool error: …" back to the model,
  3 invalid answers in a row end it, at most 8 calls, final {"answer": …}); all changes of one request = one undo step
  "AI: <request>". Editor `AiHost` runs them on the real bodies (geometry on the worker with retained meshes, list changes on
  the UI thread); `ai/AiGeom` rotation about the body centre (quarter turns exact). JVM 82/82 (AiAgentTest 7 with a fake LLM
  and host, AiGeomTest 2). Emulator plan ai0 adds "ai-script" (the loop on real geometry with a scripted LLM) + one Undo.
  - Emulator run 45724196195 (AI-0d): the 50 MB fake model unpacked (log: "loading 52428800 bytes"), then litertlm 0.20 aborted
    the :ai process ("JNI DETECTED ERROR … input is not valid Modified UTF-8" in its "Invalid magic number" message) and the
    reconnect loaded again (crash loop). Fixed: the LITERTLM magic is checked before the engine (clear error); after a crash
    nothing loads by itself; panel button "Load again (new AI process)". The app itself never stopped.
  - Emulator run 45745450279 (`docs/emulator-ai1/`): 13/13 ok, no crash. AI-0d: fake model unpacked from 4 parts, sha256
    checked, clear "not a LiteRT-LM model" error for both sets. AI-1 loop on real geometry: box 60x40x10, cylinder d12,
    subtract, list, rotate z 90 (now 40 x 60), move dz 5, shell 2 mm (volume 12,021 mm3, expected about 11,980 with the
    64-sided hole), list; one Undo removed the whole request.
  - Next exact step: emulator run, then the owner tries requests such as "plate 60x40x5 with a 10 mm hole in the middle".
- **AI-0 DONE on the S25 Ultra (owner 2026-11-26, video):** set Maven Dispatch 2.4.0 + official QAIRT 2.52.0: "Model ready
  (NPU)", load 8.0 s, first token 0.26 s, 32.5 tokens/s, createBox(40,30,20) right the first time, one Undo step.
  This set is the default; PR #407 stays a debug-only choice.
- **AI-0d (2026-11-26), model inside the debug APK (built on the PC, `docs/BUILD-ON-PC.md`):** `scripts/pack_model.ps1`
  (and `.sh`) checks size + sha256 41dd675f… (HF API, commit 6b78abd0) and splits into 1 GiB `partNNN.litertlm` + manifest.tsv
  in `app/src/debug/assets/model/` (git-ignored, noCompress "litertlm" → Stored); `ai/AiModel` joins the parts into
  files/model on the first start with per-part and whole-file sha256 (progress in the panel; free-space check), then
  loads from there; without the assets it reads Download as before. The DispatchDelegate check now matches LiteRT's real
  line "Replacing N out of N node(s) with delegate (DispatchDelegate)" (this process's log only). JVM 73/73, release
  check OK (no model / NPU assets in release). This machine has 4.8 GB free: tested with a 50 MB fake model only.
  - Next exact step: owner builds on the PC with BUILD-ON-PC.md and tests; meanwhile AI-1 (all tools + AgentLoop).
- **AI-0c (2026-11-25), APK `dist/solidsketch-ai0c-2026-11-25.apk`, waiting for the owner's phone result.**
  - Owner's Maven-set diagnostics: Dispatch 2.4.0 loads, then `Qnn System library version 1.8.0 is mismatched. The minimum
    supported version is 1.16.0` (issue #2226). Checked the official QAIRT runtime (Maven Central com.qualcomm.qti:qnn-runtime)
    with `scripts/qnn_system_api_version.py` (reads the provider struct): 2.44.0 → 1.8.0 (the official 2.44 libQnnSystem is
    also 1.8.0), 2.45 → 1.9.0, 2.47 → 1.11.0, 2.50 → 1.14.0, **2.52.0 → 1.16.0**. So no 2.44 build can satisfy Dispatch 2.4.0.
  - Default set now = Maven Dispatch 2.4.0 + QnnSystem/QnnHtp/V79Skel/V79Stub all from official QAIRT 2.52.0
    (v2.52.0.261104115025); the fetch script refuses a System API < 1.16.0. The model's context binary is QNN 2.44 (a newer
    runtime is expected to load it; the phone test decides). PR #407 set unchanged. Diagnostics: each NPU .so with source,
    QNN build, System API and sha256 check (assets/npu/manifest.tsv).
  - Emulator run 45690435693 (`docs/emulator-ai0c/`): 11/11 ok, no crash.
  - Next exact step: owner's result for the default set. If QAIRT 2.52 refuses the 2.44 context binary, the next options
    are an older Dispatch (litert-npu-runtime-qualcomm 2.3.x, with an older litertlm) or a model compiled for 2.52.
- **AI-0b (2026-11-25), APK `dist/solidsketch-ai0b-2026-11-25.apk`, waiting for the owner's diagnostics.** Phone result of AI-0:
  file access OK, model read, engine failed on the NPU: `LiteRtLmJniException: Failed to create engine: UNKNOWN ...
  llm_litert_npu_compiled_model_executor.cc:3555 ... litert_compiled_model.h:578` (root cause not in the message).
  - Model QAIRT: the sm8750 file at 6b78abd (read by HTTP range from its header) embeds QNN `v2.44.0.260225143659`,
    SoC SM8750, `min_arch=79` = exactly the build of our libQnnHtp (PR #407). So the QNN version matches.
  - Added: panel "NPU libraries" choice Maven 2.4.0 + QNN 2.44 / PR #407 (6 files, its own Dispatch build sha 9c039e24…,
    Maven's is a5cdbc8d…), switched by restarting the :ai process (no reinstall, no CPU/GPU fallback); "Diagnostics": the
    .so names, sizes and QNN build ids in nativeLibraryDir and the set folder, ADSP_LIBRARY_PATH, LD_LIBRARY_PATH, the last 200
    log lines of the :ai process (LiteRt, Qnn, tflite, DispatchDelegate, adsprpc…), "Copy diagnostics".
  - Owner's PR #407 diagnostics (2026-11-25): `Could not load symbol LiteRtDispatchQueryInterface` → "No usable Dispatch
    runtime found" → "Node number 1 (DELEGATE) failed to prepare". PR #407's Dispatch exports only the old
    `LiteRtDispatchGetApi` (it was built for litertlm 0.11); LiteRT 2.4.0 (litertlm 0.20) needs `LiteRtDispatchQueryInterface`,
    which Maven's Dispatch 2.4.0 exports. So PR #407 set = incompatible with 0.20 (proven); the Maven set is the one to fix.
  - Emulator run 45687286834 (`docs/emulator-ai0b/`): 11/11 ok, both sets switch without a crash.
  - Next exact step: owner sends "Copy diagnostics" for the Maven set; fix from its first real error line.
- **AI-0 (branch `ai-npu`, tags ai-s1…): built, waiting for the owner's phone result. NPU problems are solved from that result.**
  - Done: litertlm-android 0.20.0 + litert-npu-runtime-qualcomm 2.4.0 (debugImplementation; Dispatch + CompilerPlugin from Maven),
    QNN 2.44.0 libs from litert-samples 895b13b / PR #407 via `bash scripts/fetch_qnn_libs.sh` (git-ignored, sha256-checked,
    `.done` marker) into `app/src/debug/jniLibs/arm64-v8a`; R8/D8 8.13.25 on the build classpath (litertlm has Java 25 class
    files); debug-only legacy packaging; debug `SolidSketchApp` sets ADSP_LIBRARY_PATH / LD_LIBRARY_PATH (nativeLibraryDir +
    /vendor/lib64/rfs/dsp/snap); `ai/AiService` in process `:ai` (NPU only, vision/audio CPU, sampler null, constrained decoding
    off, benchmark on, exact error back, no GPU fallback, logcat check for the DispatchDelegate line); `ai/AiClient`; Editor menu
    "AI assistant" (file-access button, stats line, Send, Copy); `ai/AiTool` = ToolValidator + 3-try loop + createBox (one undo
    step "AI: Box"); JVM AiToolTest 5/5; verify_release_no_bypass OK (no AI in release).
  - Emulator run 45457181658 (plan ai0, `docs/emulator-ai0/`): 5/5 ok, no crash or ANR. Without the model the panel shows
    "Model not found: …" in red; createBox 40×30×20 added Box (24,000 mm³), one Undo removed it. JVM tests 70/70.
  - Tag `ai-s1` (cc156fd) is local only: this cloud proxy refuses tag pushes. From the PC: `git push origin --tags`.
  - Owner test: copy the model to Download, install the APK, Editor → ⋮ → AI assistant → Allow file access → wait for "Model
    ready (NPU)" → Send → Copy → send the text.
  - Next exact step: read the owner's copied text. If OK → AI-1 (all tools + AgentLoop) and integration. If the load fails →
    fix from the exact error (QAIRT / Dispatch version first, issue LiteRT-LM #2226).
  - M9 notes, postponed (owner 2026-11-24): save profiles, paths, imprints and the reference image in .ss and Undo; the STEP
    size figure in the warning; Material; the curved Fillet; Project on curved faces.
- **M9 DONE on branch `m9` (2026-11-24), waiting for the owner; M10 not started.** APK `dist/solidsketch-m9-2026-11-24.apk`
  (142,174,257 bytes debug, arm64 + x86_64; release 124,282,086). Items 1–23 + D1 built (docs/M9-GAPS.md), M9-C debug overlay,
  M9-D crankshaft in 27 steps, phone checks in docs/M9-CHECK.md.

  | Check (M9-E) | Result |
  |---|---|
  | Host sscore (scripts/host_tests.sh) | 168 / 168 (crankshaft 27 steps: 1 closed body, 1,112,463.164 mm³ = −0.010 % of the web's) |
  | Host OCCT corpus / STEP | 10 / 10, 7 / 7 + Cancel midway |
  | JVM (testDebugUnitTest) | 65 / 65 |
  | verify_release_no_bypass.sh / verify_state.sh | OK / OK |
  | Emulator final (run 45393186844, plan m9, AOSP) | 20 / 20, no crash or ANR: Fillet, Chamfer, crankshaft STEP 12.7 MB, Shell Cancel, box Shell 7,152 + STEP, Pattern → History edit 5, Material, Split, Sweep, Loft, Arc, Trim, STEP warning, the app's crankshaft-27steps.ss opened (1,112,462.868 mm³) |
  | Protected features | STEP export / warning / Cancel, Change view, free orbit, grid button, History icon, Keep Originals, helical Revolve, Section View, Items, Lattice: their host and JVM tests pass; STEP + Cancel + warning on the emulator |
  | Web opens the app's .ss | scripts/web_open_ss.js: 1 body, 1,112,462.867 mm³ |

  After the final run, two small fixes (compiled, JVM and release check passed; not re-run on the emulator to save minutes): the
  debug overlay sat over the status line (moved down), and History kept the old model's editable steps after Open (now cleared on
  Open / Clear all).
  Known: profiles, paths, imprints and the reference image are session-only (not in Undo or .ss); Material is colour only; Fillet
  on a curved edge differs a little from the web's shape (volume equal); the STEP warning's size is the worst case.
- **M8 part 1 (2026-11-24) DONE on the emulator, waiting for the owner:** APK `dist/solidsketch-m8-final-2026-11-24.apk`
  (142,089,473 bytes, debug, both ABIs). Emulator run 11 (https://github.com/ssas1qasd-boop/solidsketch/actions/runs/45343980895,
  plan m8, AOSP image) 12/12, no crash/ANR: Fillet / Shell / STEP Cancel → "Cancelled", model unchanged, no STEP file; box shell
  7,152 mm³; box STEP 30,988 bytes true surfaces; warning 258,682 triangles, Cancel closes it (`docs/emulator-run11/`).
  Host sscore 154/154 (3 cancel tests), STEP 7/7 + cancel; JVM StepRules; release check OK.
  Fixed on the way: Fillet Cancel during the last (lazy) Manifold boolean; emulator ANRs (runs 6, 7, 9) → AOSP `default` image,
  60 s settle, error dialogs closed by the script instead of the system killing the app.
  Open for the owner: the warning's size is the worst case (every triangle a face: "about 673 MB" for the crankshaft, whose real STEP
  is 3.5–12.7 MB). Next: owner's answer → close M8, branch `m9`, emulator plan m9a for the APK shots, send docs/M9-GAPS.md, STOP.
- **Next (later, do not start):** M10 = Sky mode (Bend, Twist, Neck, Taper, SkyGesture with its rules) + release preparation (gap 5:
  leave sscore / OCCT out of the release or split per ABI). After M10: on-device AI (Gemma 4 on the NPU).
- **8.6 parity check done on the host 2026-11-22 (branch `step-8.5-restart`): `docs/M8-PARITY.md`. APK `dist/solidsketch-m8.6-parity-2026-11-22.apk` (78,832,091 bytes, same as 8.5). Waiting for the owner's phone session (M8-PARITY.md section 8), then milestone 8 is done.**
  Suites: sscore 151/151, OCCT corpus 10/10, OCCT fillet 6/6, STEP 7/7, JVM 44/44, release check OK. Release APK 124,098,670 bytes (unused OCCT + sscore for 2 ABIs: gap 5, milestone 10).
  Ranked gaps in M8-PARITY.md §7: phone session, phone timings, huge STEP for faceted bodies (bolt 96 MB), no Cancel for long jobs, release size, Auto stroke rule.
- **8.5 STEP export built 2026-11-22 on branch `step-8.5-restart` (new, from e867f07; owner's order). The earlier 8.5 attempt from another account on `ccr-b8a8a78b-vy5ei1` (727cd19, 5d4982f, d93da7d, ff9eef2) is abandoned: not used, not merged, nothing copied (those commits are not even in this clone). APK `dist/solidsketch-m8.5-step-2026-11-22.apk`; waiting for the owner's check and approval; stop after 8.5.**
  Pushed to `origin/step-8.5-restart` on 2026-11-22 (b46f88a); a 403 earlier that day was fixed by the owner (GitHub access).
  **8.5 approved by the owner (2026-11-22).** Read with a separate OCCT STEPControl_Reader program: plate-with-holes.step: 1 valid solid,
  6 planes + 4 cylinders, 60 x 40 x 5 mm, 11,434.513 mm³ (= 60·40·5 − 4·π·3²·5); crankshaft.step: 1 valid solid, 144 faces (44 planes,
  46 cylinders, 26 cones, 18 tori, 10 B-spline), 350 x 100 x 110 mm, 1,113,091.6 mm³. Not opened in FreeCAD (not installed here).
  Next: 8.6 parity check + test session (docs/M8-PLAN.md).
  Menu "Export STEP…" (the web build v27 has no STEP export; its export pattern is followed: picker, "Nothing to export yet", "Saved <name> (STEP)"). Visible bodies only; AP214 (AUTOMOTIVE_DESIGN), mm; one solid per body; worker body by body with a progress pill ("Exporting STEP · body 2 of 5…", web #xt-busy panel look, does not block the view); STEP import postponed.
  Content: the 8.1 recovery (ss_brep_from_mesh) gives true planes / cylinders / spheres / cones / tori, free-form blends as filling surfaces; anything else stays faceted (triangles), and the toast says how many. Fallback: if recovery fails the body goes out fully faceted.
  Host `bash scripts/host_tests_step.sh` (host OCCT rebuilt with the STEP toolkits: `scripts/build_occt_host.sh step`): 7/7, each file starts with ISO-10303-21, read back with STEPControl_Reader (solid count, volume within 0.1 % of what was written, bounding box):
| Body | Solids written / read | Faces true (of them filling) / faceted (triangles) | Volume mesh → STEP (Δ vs written) | Δ vs true solid | Bounding box | File | ms | Result |
|---|---|---|---|---|---|---|---|---|
| box 20x30x10 | 1 / 1 | 6 (0) / 0 (0) | 6000.000 → 6000.000 (+0.00000 %) | +0.0000 % | 0.00 0.00 0.00 – 20.00 30.00 10.00 | 15.9 KB | 12 | OK · true surfaces |
| cylinder r10 h20 (64-gon mesh) | 1 / 1 | 3 (0) / 0 (0) | 6273.097 → 6283.185 (+0.00000 %) | +0.0000 % | -10.00 -10.00 0.00 – 10.00 10.00 20.00 | 6.3 KB | 8 | OK · true surfaces |
| plate 60x40x5 with 4 holes r3 | 1 / 1 | 10 (0) / 0 (0) | 11435.421 → 11434.513 (-0.00000 %) | -0.0000 % | 0.00 0.00 0.00 – 60.00 40.00 5.00 | 33.0 KB | 51 | OK · true surfaces |
| box 20x20x10, top 4 edges filleted R3 (mesh fillet, 8.2) | 1 / 1 | 10 (4) / 0 (0) | 3855.450 → 3855.844 (+0.00000 %) | — | -0.00 -0.00 0.00 – 20.00 20.00 10.00 | 36.9 KB | 1109 | OK · true + filling surfaces, no triangles |
| box 20x30x10 shelled 1 mm, top open (8.4) | 1 / 1 | 11 (0) / 0 (0) | 1464.000 → 1464.000 (+0.00000 %) | +0.0000 % | 0.00 0.00 0.00 – 20.00 30.00 10.00 | 30.2 KB | 13 | OK · true surfaces |
| bolt + nut M12 (tests/models/bolt-m12.ss, 2 bodies) | 2 / 2 | 17 (0) / 12 (37943) | 12254.087 → 12254.087 (-0.00000 %) | — | -10.97 -9.50 -8.00 – 10.97 9.50 80.00 | 96105.6 KB | 51272 | OK · partly faceted (triangles) |
| crankshaft (tests/models/crankshaft.ss) | 1 / 1 | 144 (10) / 0 (0) | 1112579.052 → 1113091.589 (-0.00227 %) | — | -193.00 -50.00 5.00 – 157.00 50.00 115.00 | 3517.0 KB | 13925 | OK · true + filling surfaces, no triangles |
  Host sscore 151/151; JVM StepRules 1. APK 78,832,091 bytes (+11,944 vs 8.4i: libsscore_jni; the STEP toolkits were packaged since 8.0). Release check OK.
  Known: the bolt's threads are free-form → 37,943 triangles → a 96 MB STEP in 51 s on the host (minutes on a phone). The crankshaft: 144 true faces (10 filling), no triangles, 3.5 MB, 13.9 s.
- **Lattice deform review fixes built 2026-11-18: `dist/solidsketch-m8.4i-lattice-review-2026-11-18.apk`, waiting for the owner's phone test and approval; then 8.5.**
  Scale: "Uniform" chip; off = Scale X % / Y % / Z % sliders (about the picked points' centre). "Control points" / "Lattice" chips: Lattice = the gizmo and Scale work on the whole lattice.
  "Only In Volume" (default: points outside the lattice stay) / "All Vertices" (Bernstein carried on outside). Tension and Continuity sliders 0..100 (sscore `ss_mesh_lattice_ex`: Bernstein mixed toward a clamped cubic B-spline by Continuity and toward straight lines between the points by Tension; weights always sum to 1).
  Look: lattice lines and points 3ds Max orange 0xff9a00, lines 2 dp, points radius 6 dp, picked red radius 7 dp; tap picks the nearest point within 24 dp (48 dp target). Chip rows wrap (FlowRow) instead of being cut.
  Host 151/151 (+2: Tension / Continuity weights sum to 1, tension 1 follows a point exactly; half-cube lattice: Only In Volume moves that half only, All Vertices the whole cube, both closed). JVM LatticeRules 4 (per-axis scale checked).
- **Lattice deform (FFD) built 2026-11-18 (owner moved it before 8.5): `dist/solidsketch-m8.4h-lattice-2026-11-18.apk`, waiting for the owner's phone test and approval; then 8.5 STEP export.**
  Body panel (More) → Lattice deform: the body refined on a worker (edges up to 1/60 of its size, ≤ 150,000 triangles, toast when capped), 4x4x4 box lattice.
  Chips 2×2×2 / 3×3×3 / 4×4×4 / Custom (keypad "5" or "5 4 3", 2..8) / Cylinder (2 rings x 8 round x 4 levels, on the roundest axis); Select all, Frame select (drag a frame), Deselect, Reset; Scale % slider for the picked points; Apply / Cancel.
  Tap a point to pick / unpick (24 dp); the Move/Rotate gizmo moves or turns the picked points; the body updates on a worker after each change. Apply = one undo step (Undo / Redo as usual). Result is a mesh body, not B-rep (STEP of it is faceted; said in the panel and FEATURES).
  sscore `lattice.cpp` (Bernstein box, cylinder with periodic cubic B-spline round, displacement form; `ss_mesh_refine_to`). Host 149/149: cube stretch exact 1500, one corner +125 (1125.3), untouched = same, ball bulge (7,680 tris, 30 ms), waisted bottle (waist r 3.31, base 4.97), sofa cushion (5398.7 vs 5400), refine cap. JVM LatticeRules 4.
  Not done: the table in FEATURES.md was committed after the native code (should have been first); phone timing not measured; no in-session Undo of single point moves (Reset / Cancel instead).
0d. **Ortho colour fix (owner 2026-11-17) built: `dist/solidsketch-m8.4g-ortho-colour-2026-11-17.apk`, waiting for the owner's phone test.**
   Cause of the white bodies in Top/Front/Side: the eye is 1000 x dist away in the orthographic views and `uEye - position` overflowed the fragment shader's mediump float (NaN colour); the direction to the eye is now worked out in the vertex shader (highp).
   Light: 0.45 ambient + 0.55 headlight, capped at 1 (the body colour shows full on a face turned to the eye; no face black). Edge lines fade (alpha 1 down to 0.2) when a body's edges lie under about 8 screen units apart (the thread seen whole); zooming in brings them back.
   Top bar: icon buttons 30 dp wide, Undo/Redo padding 3, bar margin 8, so "SolidSketch" fits whole on a 411 dp phone (the title still gives way rather than squeezing buttons on narrower screens).
   Check: `docs/ortho-colour-after.png` (offline render of `tests/models/bolt-m12.ss` with the same light and edge-fade formulas, `scripts/render_ortho_check.py`); no phone screenshot here.
0c. **Orthographic sides, grid plane button, History button (owner 2026-11-17) built: `dist/solidsketch-m8.4f-ortho-grid-history-2026-11-17.apk`, waiting for the owner's phone test.**
   Change view Top/Front/Right/Back/Left/Bottom land orthographic (`ss_camera.ortho`, camera array 14 numbers): parallel rays, frustum half height dist·tan(fov/2) (same size as perspective at the target), eye 1000·dist back, depth covers ±999·dist; pinch zoom scales the frustum; an orbit returns to perspective; Isometric is perspective.
   Grid button (round 52 dp, above VIEW, label TOP/FRONT/SIDE): moves grid + axes only (axes in the plane both ways); toast "<plane> — the grid now lies on it"; a drawing tool with no sketch plane then starts on it. Menus open to the left of the buttons.
   History: icon is an ImageVector from the web's SVG; the top bar's buttons keep their size (title gives way). Debug-only "3D viewer / Editor / Benchmark" row folded into one "DBG" button at the left edge (release has none).
   Host 144/144 (ortho: no side face, GL matrices = picking, ±500·dist not clipped, pick + project back, zoom about fingers halves the frustum, size = perspective). Not tested here: History jump + Undo/Redo (needs native sketch in JVM tests), the owner's video/images were not in this session.
0b. **Change view (owner 2026-11-17, not in the web build) built: `dist/solidsketch-m8.4e-change-view-2026-11-17.apk`, waiting for the owner's phone test.**
   Round 52 dp "VIEW" button (cube icon, the 2D button's style) at the bottom right of the view, always there (64 dp above 2D when that shows); menu as the web ⋮ menu: Isometric (default), Top, Front, Right (Side), Back, Left, Bottom.
   Turns the camera only (420 ms ease, slerp) to look straight at the middle of the shown bodies, same distance; toast "Viewing from Front" / "Isometric view"; sketch, its plane, selection and tool unchanged; the view stays free. In a sketch the menu says "Turns the view only. Change plane picks the sketch plane."
   Host 143/143 (every view from a free start: looks from its side at the centre, centre mid-screen, picks the bolt shank and projects back, an orbit after it turns evenly).
0a. **Viewport fix (owner 2026-11-17, not web parity) built: `dist/solidsketch-m8.4d-viewport-2026-11-17.apk`, waiting for the owner's phone test.**
   Free orbit with a quaternion (`ss_camera.q`, camera array now 13 numbers): sideways drag about the screen's up axis, up/down about its right axis, no pitch stop, no jump or flip, any number of turns; View plane / 2D eases the turn (slerp).
   Lighting: headlight with the camera + soft ambient (0.38 + 0.62 |n·v|), no black underside. Near plane 1/1000 of the distance (was 1/500), far 1500 x.
   Host 142/142: 3 sideways + 2 up/down turns about the bolt's centre (every step 1/200 turn, same direction, pivot fixed, back to the start view), pick + project back after looking from below, near plane.
0. **Bolt / nut M12 task (2026-11-17) built: APK `dist/solidsketch-m8.4c-bolt-2026-11-17.apk`, waiting for the owner's phone test and approval; 8.5 (STEP export) only after that.**
   Done: comparison table (`docs/FEATURES.md`, last section); web Boolean panel (UbRules: red cut / blue kept, Keep Originals Off/On, Select all, Done, Cancel, "N bodies" status);
   Revolve about a sketch line / X / Y / Z / Vertical axis with Angle and Height (helix, note "Right-hand Thread · 34.3 turns · pitch 1.749 mm"; sscore `ss_revolve`);
   Section View ON/OFF (pill X Y Z ⇄ ✕, yellow cut faces; `ss_mesh_trim_plane`); Polygon (8 Sides default, sides and across-flats labels typed, Lock center chip, Done).
   Already there: Items eye/trash, typed line angle, Chamfer typed value, Offset plane from a face, Move/Rotate Copy/Translate/Delete/Zoom to, status "1 body · area · volume".
   Tests: host 139/139 (helix -12348°/-60: 13,178 triangles, 178 ms on the PC; bolt shank minus helix: closed, 31,002 triangles, subtract 105 ms, volume within 0.03 % of Pappus; scenario bolt 10,789.5 mm³ vs web 10,616.1, nut 1,464.6 vs web 1,481.3, 2 closed bodies);
   JVM UbRules 6, RevolveRules 5, PolygonRules 2.
   Not done (gaps for the scenario): sketch Symmetry, Mirror (sketch lines), Arc, Trim, Lock of points in Edit sketch (Lock center only marks the chip); phone timings not measured by me (no device here: the owner's run logs `SsRevolve` / `SsUB` in debug).
1. Open from M6, for the owner: step 6.8 (`docs/M6-PARITY.md` parity check + test session) was not built (milestone
   declared done after 6.7); sketch circles have 32 sides (sagitta 0.01 mm, step 5 rule) and the web build 96 (a lifted
   hole is re-made round, so the volume drops a little: 6.6e).
2. On the PC: `git pull` on `main`, then copy `docs/SolidSketch-roadmap.xlsx` to `G:\My Drive\SolidSketch\` (owner).
3. Before any web-build refresh: DEV marker 0 and the gate script must match `reference/solidsketch_v27.html`.
4. For M7: .ss files must carry each sketch plane's u / v (native face frame differs from the web build's, 5.8b).

## How to build on this machine (important)
- `bash scripts/gradlew.sh <task>` (Git Bash). Not `gradlew.bat`: `C:\Windows\System32\cmd.exe` is missing
  (only SysWOW64), and the wrapper's `-classpath ""` is rejected by JDK 17.0.2.
- The script also sets `COMSPEC=C:\Windows\SysWOW64\cmd.exe`: CMake/Ninja link through `%COMSPEC% /C`.
- JDK 17 (`java` on PATH). Android Studio's `jbr` is Java 25, too new for Gradle 8.10.2.
- Linux cloud session: `bash scripts/setup_cloud_sdk.sh` once, then `bash scripts/fetch_deps.sh`, then the same
  `scripts/gradlew.sh` commands. There is no G:\ drive there and the Drive connector cannot replace a file's content (only upload inline base64,
  too large and error-prone for the 31 KB workbook), so the roadmap copy to Drive is done on the PC after `git pull`.

## Known problems
- **Memory on big meshes:** guarded since 2026-10-19 by estimates (see What works); the estimates come from the M4
  benchmark and may need tuning with real models.
- **CGAL Nef fallback fails** when a subtraction leaves a body that touches itself along an edge or at a corner while
  staying connected (benchmark cases 30, 31: "boolean: result is not a closed solid (Nef fallback)"). Manifold passes
  both. The M3 fallback only handled two separate bodies touching. Not fixed in M4 (CGAL path unchanged on purpose).
- **CGAL's exact results are slow to use afterwards:** its boolean returns lazily-exact points, and the next use
  (closed-solid check, exact volume, next boolean) pays for the exact arithmetic. E.g. sphere − sphere 128x64 on the
  PC: boolean 0.27 s, checking the result 75 s. Chained booleans and high-resolution curved cases time out.
- CI (.github/workflows/build.yml) now runs fetch_deps.sh, but has not been checked with NDK 30 / CMake 4.1.2 on GitHub.
- System `cmd.exe` missing in System32. Worked around per build; repairing Windows (`sfc /scannow`) is the owner's call.
- Gradle warns "SDK XML versions up to 3 but version 4 encountered" (newer SDK tools than AGP 8.7.3). Harmless so far.
- AGP auto-installed build-tools 34.0.0 at milestone 0 (not reported then). Could pin `buildToolsVersion '36.0.0'` if wanted.
- GPL-3 questions: CGAL (planned) and LibreDWG (in the web build). See `docs/LICENSES.md`.

## Decisions
- **Owner, 2026-11-12 (Bend, step 6.6h, a deliberate addition beyond the web build v27 like the twist):** a Bend tool in
  milestone 6 as the agreed concept `docs/solidsketch-bend-concept.html`: a rotary-draw tube bend (the clamp before the
  start; an arc round the centre at R, the neutral axis's distance from it; the free leg at the angle; length along the
  neutral axis and every section kept), direct handles (free part / green knob = angle, orange centre = R and side,
  purple double arrow = start, empty space = camera), Bend up / down / left / right, typed start / R / angle, Apply one
  undo step "Bend", Cancel. R over half the thickness (red refusal); the angle stops where the free part is used up.
  Built from the concept; its "play the motion" button is not part of the owner's list and is left out. Merged into
  main only after the phone test.
- **Owner, 2026-11-10 (twist extras):** the 3ds Max Bias and Limits options and a separate Twist tool (X / Y / Z): yes,
  but later, in milestone 9 with the other tools (roadmap tab "المرحلة 9"); not built now.
- **Owner, 2026-11-10 (M7 plan approved with answers 1-14, full text in `docs/M7-PLAN.md`):** document in Kotlin
  (`org.json`, `java.util.zip`), mesh encoding and STL in sscore, `org.json:json` test-only; full doubles; circles as 96
  lines plus a native exact-circle field (1 circle in the Items list); the active face sketch saved as an extra kept
  sketch on its face plane; unknown parts kept and written back (toast on Open); `bodyId` + `loops`, no `faceId`;
  Android pickers, no "Open with"; autosave = the full gzipped .ss after the web build's changes, no size limit, "Clear
  all" in 7.3; export zip with binary `model.stl` + `model.obj`, hidden bodies included, header "SolidSketch Android
  binary STL"; `app` "SolidSketch Android"; lift memory not saved (as the web); Open one undo step; M7 debug-only.
- **Owner, 2026-11-10 (twist, replaces all earlier twist messages; differs from the web build v27 on purpose):** turning
  a face about its own normal makes a TWIST exactly like the 3ds Max Twist modifier about that axis. The axis is the face
  normal through the face centre; the total angle is spread over the body's whole length along the axis (a point at
  distance d from the opposite end turns by Angle x d / L and keeps its distance from the axis; every cross-section the
  same shape and size, only turned); 360 = one turn, angles above 360 never wrap, turning the same face again adds
  (360 + 360 = 720); if the length changes later (the twisted end face pulled) the same total angle is spread over the
  new length; smoothness from the ring count (at most 5 degrees per ring, at least 8) and the walls subdivided round
  enough to look smooth; a pure twist is never refused, only a real self-intersection; the label shows angle, turns
  and pitch ("785° · 2.18 turns · 1 turn / 810 mm"). Tilts and the slide fixes stay as in the two-video message.
  Open question to the owner: add the 3ds Max Bias and Limits options and a separate Twist tool (X / Y / Z) later?
- **Owner, 2026-11-06 (two m6.7 phone videos):** a bug in the approved step 6.6, fixed as step 6.6g before M7 (M7 waits
  until 6.6g passes the phone test). Copy the web build v27: a tilt is the plane move (walls flat, notches and holes
  kept, cos < 0.15 refused, far-end check); a slide or twist is deformWarp then warpIsValid; the face is found again
  exactly (flat, no R / Ø; a turn about the normal keeps the area, a tilt gives area / cos); the validity check runs on
  every move. Systematic debugging: reproduce both videos in host tests first.
- **Owner, 2026-11-06 (m6.7 phone test passed):** All Items (◫) lists "Sketch plane 01" and "Extrusion 1 · solid"; the
  eye hides / shows; trash deletes a sketch and a body ("Nothing yet — sketch something or add a body"); Undo brings the
  body back; tapping a name selects it ("Whole body selected", "1 body · 110.4 mm² · 78.4 mm³"). A circle shows as
  "96 lines": kept, because the web build does the same (a circle is 96 sides there, each a line of the kept sketch:
  `sketchLines.push([S.sketch[i], S.sketch[(i + 1) % n]])`). **Step 6.7 approved, milestone 6 done. Milestone 7 not
  to start until the owner says so; then `docs/M7-PLAN.md` first, and stop for the owner's answers.**
- **Owner, 2026-11-05 (m6.6f phone test passed):** the band inside the hole is gone, the hole wall one clean face, R / Ø
  kept after a lift (R 0.75, 31.993 -> 32.044 mm²), the shoulder clean up to 1.9 mm, edges clean; earlier 6.6 items
  passed too (push / pull, face slide, hole slide and slot, hole lift, Select face kept with title and highlight, Undo).
  Step 6.6 approved. Not clearly tested yet, on the 6.7 checklist: smooth bending of slanted neighbouring faces when a
  face is moved; Redo cleared after a new action; Translate with Copy; Zoom to. Next: 6.7 exactly as M6-PLAN, copying
  the web build v27; owner rule kept.
- **Owner, 2026-11-05 (m6.6e phone test):** fixed: one hole face with the right data (R 1.5, 52.778 mm²), the bottom
  edge sawtooth, the side wall smudge. Left: a dark band below the lifted rim inside the hole; render the owner's case
  at 45 degrees, find the cause, fix, before / after PNGs. (6.6f)
- **Owner, 2026-11-05 (m6.6d phone test):** fixed: selection kept from Select, the title, the cone shoulder, re-lifts,
  R / Ø while dragging. Still broken: the hole wall split in its shading, no R after release, teeth after Undo, the
  volume going down, streaks beside the shoulder. New approach: a host test of the owner's case with renders from 3
  angles looked at before and after, per-face reports, Undo identity; copy the web build's shoulderBuild structure.
- **Owner, 2026-11-04 (m6.6c phone test):** fixed: the Select face kept, orange highlight, "Moving: hole of …", the cone
  forms at once. Still broken after a lift (6.6d): teeth on the side walls, the hole wall two faces with a zigzag, wrong
  hole data, a smudge where the shoulder meets the side wall; systematic debugging with a host test as listed by the
  owner; copy the web build's shoulderBuild structure.
- **Owner, 2026-11-04 (m6.6b phone test):** the hole lift works like the web build. Decisions for 6.6c: a face selected
  in Select stays the Move/Rotate target; the target face highlighted strongly and a bold "Moving: …" title; taps on
  the hole wall win over the gizmo's centre / relocate dot (the web build does not offset the gizmo); fix the dark
  teeth after a lift with a host test.
- **Owner, 2026-11-03 (m6.6 phone test):** face push / pull and the relocate dot work; the in-plane face slide is a bug
  (fixed in 6.6b with a reproducing host test); the hole lift and smooth bending go into 6.6b exactly as the web build
  (nothing from M6 is postponed); the hole-into-wall slot as in the web build is accepted.
- **Owner, 2026-10-30: phone test of m6.5b passed; step 6.5b approved** (circle lifted 1.2 / 12.7 mm and tilted -60° /
  -65° / -79°, stays exact, tapped in Select and extruded 5.4 mm to a tilted cylinder; mirror plane X / Y / Z moved and
  typed, toast "… at +8.6 mm", Keep original off, Line, Next to it through all six sides). Still to test, with 6.6:
  Redo cleared after a new action, relocate dot, Translate with Copy, Zoom to.
- **Owner, 2026-10-30: phone test of m6.5 passed; step 6.5 approved** (sketch slide, lift, turn, tilt, keypad sign
  "-8°", Extrude from the moved sketch; Mirror panel X / Z / Face and hints). Not accepted: the sketch circle that only
  slides; it must lift and tilt like the web build (6.5b). New owner feature for 6.5b: the mirror plane can be moved
  along its normal (X / Y / Z / Face). Line, Next to it and Done are tested with 6.5b.
- **Owner, 2026-10-28: phone test of m6.4 passed; steps 6.2, 6.3 and 6.4 approved.** Seen on the phone: "1 face ·
  33.6 mm²", "Whole body selected" / "1 body · 141.6 mm² · 100.8 mm³", "Curved face selected" / "1 face · R 1.414 mm ·
  Ø 2.828 mm · 31.05 mm²", Delete and "Undo · Delete Extrusion 4", Reset view; arrows, arcs, DISTANCE 20, ROTATION, Copy
  ("Copy 6"); drag in Select, Duplicate ("Copy 5"), Translate ("Moved by 3.923 mm", "Moved by 16.783 mm"), Mirror ("Mirror 3").
- **Owner, 2026-10-28, fixes for 6.5:** (1) the ROTATION keypad shows the current value with its sign ("-34°"), so ±
  changes it (it showed 34° for -34°, and typing 20 gave -20°). (2) Mirror, the owner's own spec (a change from the web
  build, follow it exactly, choose the details and list them): a Mirror panel "Mirror <body>" with X / Y / Z / Face /
  Line / Next to it, Keep original (on), Done, Cancel; live preview (cyan see-through plane, see-through ghost); X / Y /
  Z planes through the origin (X selected first); Face = a tapped flat face's plane; Line = a sketch line (plane through
  it, perpendicular to its sketch plane) or a body edge (plane through it, perpendicular to the edge's face that faces
  the camera more), highlighted; Next to it = a side of the body's box facing the camera most, tap again for the next
  side; Keep original off replaces the body (same name); Done = one undo step "Mirror <body>", toast "Mirrored across
  <...>", the view zooms out to show both; Cancel changes nothing; host tests for every choice.
- **Owner, 2026-10-27: no feature of the original M6 is postponed.** Everything `docs/FEATURES.md` marks 6 or 6/9 is
  done in M6: Move / Rotate a face and a hole (E4, step 6.6), Mirror body with Duplicate (E6, step 6.4), the Items list
  (E7, step 6.7); the History sheet stays in M9 (M9 in the original plan). E1, E2, E3 (copy the web v27 code exactly),
  E5, E8 unchanged. From now on: follow the updated `docs/M6-PLAN.md` exactly, ask before adding, moving or dropping any
  feature and wait; one step at a time, stop after each APK for the phone test.
- **2026-10-27, owner:** step 6.1 approved (phone test passed). E3 confirmed: copy the web v27 code exactly (Select: tap
  = body with the touched face, double tap = whole body; Move/Rotate: tap = whole body, second tap = face). **Rule for M6:
  follow `docs/M6-PLAN.md` exactly; no feature added, moved or dropped without asking; one step at a time, stop after
  each APK.**
- **2026-10-27, owner:** step 5.8 approved after the m5.8b phone test; **milestone 5 done**. Milestone 6 waits for the
  owner's go-ahead. The roadmap is copied to Drive by the owner from the PC; cloud sessions must not upload it.
- **2026-10-26, owner (5.8 / 5.8b):** red extrude preview when letting go will cut; the web keypad replaces the number
  dialogs (x key for rectangles, R for circles); angle label in 5.8b; Horizontal / Vertical must agree with the screen
  in the 2D view on every plane (native face frame changed: u = the 2D view's right; the web build has the swap).
- **2026-10-26, owner (v27 review, `docs/V27-ADDITIONS.md`):**
  1. Step 5.7 = sketch on a body face + Offset plane (from a face or the current plane, typed distance, slider,
     Sketch / Cancel) + 2D camera button + Auto view turn switch. **This changes D3**: the face row moves from M9 to
     5.7. The old 5.7 (H/V constraints + web comparison + test part) becomes 5.8.
  2. Plan additions: M6 better face/edge picking (v27 sliver and box tests); M7 Save/Open in the same .ss format as
     web v27, both ways; M8 OCCT meshing numbers from v27 (angle 0.03, 150k triangles); M9 final test = the crankshaft
     in the 27 steps of the owner's video.
  3. Extrude mode keeps its behaviour (the chosen mode stays; v27 resets "New body" after each extrude, native does not).
  4. Web refresh to v27 from `Claude outputs/solidsketch_v27.html` (the normal file with the gate; never
     `solidsketch_v27_dev.html`). Done as its own commit (d057e72): DEV marker 0, gate script byte-identical to v25,
     12 `text/x-locked` lines as in v25; `reference/solidsketch_v27.html` + APK asset, v25 kept in `reference/`.
  5. The owner phone-tests 5.6 and 5.7 together on the 5.7 APK.
- **2026-10-20, owner (step 5.5): Extrude modes = the web build's automatic rule plus chips.** Auto (web: on a
  sketch plane an extrusion that goes through a body cuts it, otherwise it is a new body), and chips New body / Add /
  Cut to force a result. In the web build Add exists only when sketching on a body face (M9).
- **2026-10-20, owner: roadmap Excel after every step.** Update `docs/SolidSketch-roadmap.xlsx` in all tabs that
  the step touches ("المراحل" milestone status; the milestone's tab: item status, new items, a short note with APK
  name, tests and phone test result; "المرحلة 9" for M9 tools). Keep all 12 tabs, columns, colours and COUNTIF
  counters (edit the cells in place, nothing else). Copy it over `G:\My Drive\SolidSketch\SolidSketch-roadmap.xlsx`,
  commit it with the step, and list the changed tabs in the step report.
- **2026-10-19, owner (step 5.3): every sketch shape is kept** (a second rectangle/circle/polyline is added; the web
  build v25 keeps one current shape and a new drag replaces it). **Circles are exact:** snap to centre, quadrant
  points, nearest rim point and exact intersections (the web build snaps to its 96-gon's corners and midpoints).
- **2026-10-19, owner: `Claude outputs/solidsketch_v25_dev.html` is the DEV copy with the license gate skipped. Never
  commit, copy or use it; it must never reach the repo or an APK.** `reference/solidsketch_v25.html` is the only
  reference. `.anchor/` and `Claude outputs/` are git-ignored. Agent Archive plugin setup: skipped (owner).
- **2026-10-19, owner: picking a sketch plane turns the camera to look straight at it** (deliberate difference from
  the web build v25, which leaves the view where it is and turns it only on "View plane").
- **2026-10-19, owner (`docs/M5-GO.md`), milestone 5:** D1 Jetpack Compose now (debug-only for now, in LICENSES.md);
  D2 debug-only "Editor" button, release stays the web build with its gate, `verify_release_no_bypass.sh` every step;
  D3 face-of-a-body sketch plane is the first M9 item; D4 mm only, 0.1 mm extrude snap, web grid, snap radius ~24 dp;
  D5 direct modelling (not parametric); D6 facet error < 0.01 mm, 32-256 segments (web build: fixed 96 for sketch
  circles); D7 sketch lives in sscore, Kotlin keeps ids and selection; D8 own test cases. One step at a time, phone
  test after each step.
- M3: viewer is plain Kotlin + GLSurfaceView (no Compose yet: not needed for one GL view). Debug-only entry point.
  Exact (Epeck) meshes are kept between booleans; if chained booleans get slow or big, round to doubles between
  operations (decide with the M4 benchmark).
- **2026-10-12, owner: option D. Keep Boost.Multiprecision (`CGAL_DISABLE_GMP=1`) as the exact number type; no
  GMP/MPFR for now.** Reason: the exact union test takes 5 ms on the phone. Revisit with the milestone 4 benchmark
  (CGAL vs Manifold on real cases); if exact arithmetic is the bottleneck there, build GMP/MPFR (options then: MSYS2,
  WSL2, prebuilt). Nothing was installed for GMP/MPFR.
- **2026-10-19, owner: Manifold is the primary boolean engine, CGAL (Epeck) stays as a fallback.** Based on the
  phone benchmark: Manifold 32/32, CGAL 26/32 (4 timeouts, 2 fails), identical volumes, Manifold 3-30x faster.
  **Open item for the owner: the CGAL GPL-3 licensing question must be settled before any paid release.**
- Engines (before 2026-10-19): CGAL Epeck booleans; OpenCASCADE for fillet/chamfer/shell/STEP at milestone 8.
- `c++_shared` STL (one C++ runtime shared by sscore and the future GMP/MPFR/OCCT .so files).
- Kotlin added at M3 (viewer); Compose gets added when the first Compose screen is needed (native license screen).
- Debug-only features (native self-test dialog, 3D viewer button, license bypass) are gated by `BuildConfig.DEBUG`;
  the bypass is also only in the debug source set. Release behaviour is unchanged (checked by verify_release_no_bypass.sh).
- Repo: `main` on `origin` https://github.com/ssas1qasd-boop/solidsketch.git (private); autosave branch pushed by hooks.
- Fresh clone: run `bash scripts/fetch_deps.sh` before building (CMake stops with a clear message otherwise).

## Milestone 10 release checklist (collect items here as they come up)
- [ ] **Verify release has no license bypass:** run `bash scripts/verify_release_no_bypass.sh` on the exact commit
      being released; it must print "OK: release APK has no license bypass". Also install the signed release APK
      on a phone with no stored licence and confirm the lock screen appears.
- [ ] The native `LicenseManager` (when built) follows the same rule: any bypass only in the debug source set and
      only when `BuildConfig.DEBUG`; extend the check script to it.
- [ ] GPL decisions settled (CGAL commercial licence or other; LibreDWG in the web build), see docs/LICENSES.md.
- [ ] Google Play payment rules vs. the external Lemon Squeezy buy links: report the finding to the owner.
- [ ] Signing (owner), R8/ProGuard, crash handling, licenses screen.

- Phase 2 UI theme applied (SsTheme.kt + EditorActivity layout like web). APK dist/solidsketch-m8.2t-theme-2026-11-16-arm64.apk. Next: owner checks look; then 8.2b Fillet/Chamfer UI.

- 8.2b Fillet/Chamfer UI done (build OK, not tried on a phone): session (tap edge of selected body, or body panel Fillet chip), edge/face taps add/remove, blue arrow drag with live preview (live=1), size label + keypad, type pill (tap cycles Auto/Fillet/Chamfer), gear, panel with fold, Options (Circular/Conic + rho, chamfer modes), Apply (one undo step, toast Filleted/Chamfered, body stays selected), Cancel, hints, remembered prefs (in-process). Old OCCT fillet UI removed. APK dist/solidsketch-m8.2b-fillet-2026-11-16-arm64.apk.
  Known gaps vs web (for 8.2c): no draggable rho handle on a dashed arc (slider + value pill instead); second arrow for two distances not drawn (slider); no 20 s limit on Apply; prefs not saved across app restarts; Auto stroke rule is mine (curve deviation < 12 % = chamfer).
  Next: owner phone test, measure preview time; then 8.2c screenshots APK vs web.

- 8.2c batch (owner list): fold on all panels, edge->fillet direct, rho handle, chamfer 2nd arrow, face Push/Pull, body Union/Subtract/Intersect, Extrude slider, Fit all, cosmetics. APK dist/solidsketch-m8.2c-web-parity-2026-11-16-arm64.apk. Gaps in docs/UI-PARITY.md (Extrude face, Shell, Offset Face, Scale, Material, Revolve, taper, Exact result, Loft/Sweep). Not tried on a phone.

- 8.2d (owner 2026-11-16 b): Stretch body with tilt + Extrude face (sscore, 6 host tests, 117/117 pass), web phone CSS sizes in SsTheme (bar, chips, handle, pills, fonts), ◫ in the bar. APK dist/solidsketch-m8.2d-stretch-2026-11-16-arm64.apk, not tried on a phone. Table: docs/UI-PARITY.md.

- 8.2e (owner 2026-11-16 c): tilt handle from the selection, face panel rows as the web (+Project placeholder), chips 37 dp, leaving a drawing command on an empty tap (web onTap). APK dist/solidsketch-m8.2e-face-sketch-2026-11-16-arm64.apk, not tried on a phone.
- 8.2f: fix leaving a drawing command (ready shape test). APK dist/solidsketch-m8.2f-sketch-exit-2026-11-16-arm64.apk.
- 8.2g (owner 2026-11-16, test.ss): fillet waves fixed (ledge from the 5 % push next to curved faces; shading blend). docs/M8-FILLET-SMOOTH.md, 7 new host tests (124/124). APK dist/solidsketch-m8.2g-fillet-smooth-2026-11-16-arm64.apk. Next: 8.3 per M8-PLAN (Chamfer UI already shipped in 8.2b; owner to confirm going on to 8.4 Shell).
- 8.4 Shell done: sscore shell.cpp (web shell / shellAny on Manifold), 6 host tests (130/130), face panel chip + Shell panel. APK dist/solidsketch-m8.4-shell-2026-11-16-arm64.apk, not tried on a phone. Next: 8.5 STEP export (owner go).
- 8.4b (owner 2026-11-17): web look for every panel: drawn slider, web number format, hint line above panels, Less/More centred, outer-only panel shadow, top bar icons + History sheet, 2D camera button. APK dist/solidsketch-m8.4b-web-look-2026-11-17-arm64.apk, not tried on a phone.

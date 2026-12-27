# Progress

## Current milestone
**Clay (2026-12-27, branch `claude/clay-track2`, docs/CLAY.md):** shaping by a cage, a lattice on a part, drawings on Plan / Front / Side.
The same build filmed (plan `clay-film`, run 52131666986: 4037 lines, 0 failed, 106 captioned steps) with close pictures (`clay-close`, run 52156469055); `cut.py` makes the film, `steps_pdf.py` the steps with their commands.
The spacecraft shaped from balls, cylinders and discs (`tools/clay`, emulator plan `clay-ship`): run 52101720857, 2194 steps, 0 failed, 47 bodies, saved
and reopened. The app's own bodies against the drawing set v2: worst visible place 0.089 mm, openings and seams 0.050 mm. Not on a real phone.
Next: the owner looks at the measure, then the film (captions numbered, a clean last screen), then side by side with track 1.
**Spacecraft (2026-12-26, branch `claude/project-thread-5ahu5h`): done, waiting for the owner's look.** The app built the whole ship
on the emulator (run 51991143404: 911 steps, 0 failed, 128 bodies; results in branch `spacecraft-shots`). Beams, intake edge and far pods
now follow the picture. Not tried on a real phone. JVM test AiRecipeChoiceTest.eachFamilyLoadsItsRecipe fails (AI part, not touched here). Tools: docs/SCENE-TOOLS.md.
**NOW (2026-12-04, later): Phase 10 + Zero-to-CAD prep on `ai-agents-skills`.**
- Context: every map line and task runs in a fresh conversation, under 80 % of 4096 tokens (test everyMapLineAndTaskFitsThePhoneContext).
- Gates on this code: data gate 1607/1607; check gate 0 holes (211 accepted map_done, all caught by the final check).
- Training mix (`tools/train/mix.py`):
  - map lines 8,320; task calls 6,224; user-guide questions 234;
  - mistake→fix 25 %, balanced over 10 rules;
  - longest example about 3,186 tokens.
- The first Kaggle run started with `gh workflow run emulator.yml --ref ai-agents-skills -f plan=train-run`. It makes the data on the runner, passes the data gate, uploads a private dataset and pushes the private kernel `solidsketch-lora` (LoRA on google/gemma-4/transformers/gemma-4-e2b-it/1, T4).
  - Get the result with `-f plan=train-pull`. It has the exact score base → trained on 150 held-out turns in eval.json.
  - Kernel v1 = `solidsketch-lora` (CI 47315426212, dataset `solidsketch-ai-train`): its data had 6 how-to turns from the CS-4L60 exam answer. Owner: keep it running, report it; never for the CS-4L60 demo, never shipped (measure it later on the 3 new held-out crank drawings). v2 = `solidsketch-lora-v2` / `solidsketch-ai-train-v2` (clean; exam gate in run.sh). Both scored on v1's 150 held-out turns; `plan=train-pull` writes compare.txt (tools/train/compare.py).
  - 12:15: phone verified, sessions get a T4. Fixed train.py (as_ids: apply_chat_template's return type). 12:10 local phone time: the owner stopped v1 (all its versions cancelled). v2 version 3 ended ERROR (CUDA out of memory in the full-vocab loss; base 0/150 after 62 min). Fixed: answer_loss (logits_to_keep, tests/test_loss.py) + 3 eval samples per kind in the log. 13:32: v2 version 5 pushed (version 4 = old code, owner to cancel it in the browser). Owner 2026-12-04: base scored once -> eval_base.json (commit it as tools/train/eval_base.json at the first train-pull that has it; push.sh embeds it, later runs score only the trained model); compare.txt adds per kind valid / tool / ids / numbers ±0.01 (tools/train/metrics.py). Tests: python3 tools/train/tests/test_*.py (test_loss needs torch). Next: `-f plan=train-pull` until COMPLETE, then compare.txt (base -> v2).
  - **v2 version 5 COMPLETE (2026-12-04): base 0/150 → trained 124/150 exact** (map line 18/21, task call 13/13, fix 92/115, user guide 1/1). Base 0 is real (fenced JSON, missing op, several lines). It trained 8 h and saw only 1,816 of 19,764 rows (227 steps, about 1.8 min a step of 8 on the T4); loading + base score 69 min, trained score 18 min. Base saved: tools/train/eval_base.json (reused from now on). Next run fits about 6 h: TIME_H 6, TRAIN_N 1400 rows picked per kind (train.py pick(), tests/test_pick.py), checkpoint every 25 steps. train-pull now also fetches the live log of a running kernel (kaggle kernels logs).
- User guide: 150 sections (docs/ai/GUIDE-SECTIONS.md); the crankshaft project ones are exam answers (never loaded for a crankshaft request, never trained).
- TOOLS.md: 28 tools, one test each (AiToolsTest 32/32). New: revolve, loft, sweep, fillet, mirror, linearPattern, circularPattern.
- User guide: 104 skill sections (37 with their tool line). They load only for a question; a question gets the small prompt it was trained on (AiGuideTest).
- Zero-to-CAD: `scripts/fetch_zero2cad.sh` selects 15,000 + 1,000 exam (code columns only; CadQuery in a git-ignored venv).
  - `tools/z2c/convert.py` traces each program at the kernel level and is safe to stop and rerun (`<out>/done.jsonl`).
    - Train 300: 235 convert; 161 pass the factory gate (volume ± 0.5 %, box ± 1 %, both grammars). Failures: volume 40 (mostly one-gap spline outlines closed by a line), our chamfer/fillet refuses 20, box 7.
  - `AiZ2c.sample` (AiZ2cTest 3/3) → factory family `z2c`: safe to rerun (`ok` marker per sample), exam samples go to `z2c-exam/` (never made into training turns).
  - The grammar takes revolve, loft, sweep, fillet, chamferEdges, mirror, patterns (AiCommandsTest.theGrammarTakesEveryNewTool).
  - Converted (2026-12-04): all 16,000 on CI (run 47325645781; shards 4/5 hung on a sample inside the kernel -> convert.py stall watchdog, Z2C_STALL, tests/test_stall.py; last 8 done on the PC). 8,360 converted (7,761 train, 599 exam). By op: fillet/chamfer 7,498, holes/threads 5,636, patterns 4,492, revolve 1,981, shell 1,258, loft 65, sweep 0. Short of the owner's 500 each: loft and sweep (999 sweeps 'not converted yet'). Top drops: fillet of chosen edges 2,272, untraced Compound 1,248, sweep 999, shell with open faces 694, IndexError 598. Merged in build/z2c/conv-ci (git-ignored).
  - **App fix found by Zero-to-CAD (2026-12-04), sscore/src/sweep.cpp:** a clockwise section gave "Operation produced invalid geometry" (now turned to match the path), and Round capped each corner's tangent at 0.49 of a leg, so the radius came out smaller than asked (now the legs are shared in proportion, the radius kept whenever they allow it). Tests first (fail on 828326b, pass now): CW square, quarter bend r 20, the Z2C bent block (12 x 14 CW outline, 4 points, round 34) and an L 40 + 40 with r 30. Native 196/196, app JVM 315 tests 0 failed (--rerun); OCCT/STEP host suites need third_party/occt-host (not on this container; they do not use sweep).
  - **App fix found by Zero-to-CAD (2026-12-04), Shell crash:** a closed shell of a tall L block (z2c a9c4479f, 60 x 35 x 80, wall 1) killed the app (SIGSEGV in Manifold 3.5.4 `CreateLevelSet`: its table filled before any vertex moved and it read `vertPos[-1]`). Fix: `scripts/patches/manifold-3.5.4-levelset-empty.patch`, applied by fetch_deps.sh (noted in LICENSES). Test first (native case 42 crashed, now 18,221 vs 18,208). Native 197/197, app JVM 315 / 0 failed; the gate passes a9c4479f. host_tests.sh now relinks when a Manifold object changes. Gate script: a JVM crash is written as "crash" and the gate goes on (tools/z2c/tests/test_gate_crash.sh).
  - Owner 2026-12-04: loft + sweep taught (convert.py; tests/test_loft_sweep.py 11/11; AiZ2c steps; loft grammar takes outlines; sscore sweep fixed, see the app fix line below). On 400 loft/sweep samples: loft 49, sweep 48 pass the gate (sweep 7 before the sscore fix). Gate watchdog scripts/z2c_gate.sh (one boolean hung 90 min). Running: CI run 47384309133 (plan=z2c-convert): pick 24,000 + 2,000 exam (Z2C_QUOTA sweep 3200, loft 1400, revolve 1000, shell 1000), 16 shards convert + gate, artifact z2c-summary = per op after the gate. Next: read z2c-summary; if an op is under 500, raise its quota or report its number and why; then the data gate, mix, training run.
  - **Owner 2026-12-05 "add Zero-to-CAD" to the full run:** drawings now print each number exactly as the map writes it, a repeated call is refused (AiZ2cTest 6/6); on 12 samples 9 of 10 maps accepted. CI plan=z2c-turns (.github/workflows/z2c-turns.yml, run 47449342587): re-gate each z2c shard, make turns (AI_TURNS_NO_GUIDE=1, AI_TURNS_MAX_S=20), artifact z2c-turns-summary = samples with right turns per op (tools/z2c/turns_summary.py). Next: read it; then train-run with `-f z2c_run=47449342587` (run.sh merges them, tools/z2c/merge_turns.py, test 4/4). Smoke run: threads alternate the two T4s (57 s/step); DDP via torchrun asked of the owner.
  - **Owner 2026-12-05 DDP + resume:** train.py starts torchrun (one process per T4, LoRA grads summed by one all_reduce per step, same step on every rank), saves a resume point (adapter + optimizer + position) every 25 steps to /kaggle/working/resume; tools/train/resume.sh (plan=train-resume) turns a finished session's resume/ into dataset solidsketch-lora-v3-ckpt and pushes v3 again (tests: test_two_gpu 1/1, test_resume.sh 4/4). Smoke (v4 + resumed v5): torchrun works, GPU0 100% / GPU1 97-100%, 56-58 s/step of 8 (0.017 steps/s, ~1,700 tokens/example; not faster than the threads, 57), resume check OK, session 2 resumed at step 11; base 0/16 -> trained 4/16 (task 3/3, map line 1/3, fix 0/10). Fixed: the base is scored with the adapter off (session 2 had scored the trained model as base). z2c-turns first run failed: no pdftotext on the runner (fixed, rerun 47455220839). Next: if both GPUs busy and the samples look right, train-run with `-f z2c_run=47449342587` (v3 = factory + DeepCAD + Zero-to-CAD, 6 h sessions), then train-resume after each session.
  - **Owner 2026-12-05 two stages (current):** stage 1 = 2,800 factory rows (dataset v2, kernel solidsketch-lora-f, TRAIN_N_SET=2800, one 6.5 h session), pushed 2026-12-05 ~01:00Z (plan=train-factory). v1 failed (NameError: TRAIN_N_SET used before defined; fixed + names-before-use test); v2 pushed ~02:05Z and trains: base 0/150 reused, ~60 s/step, 350 steps, both GPUs 100%. z2c-turns rerun 47464607658 (turns only from a closed map, fix for IndexOutOfBounds 56/56; gate output reused from 47455220839). Done, 16/16 shards: maps accepted 8,645 of 9,711; samples with right turns per op: revolve 1,806, loft 189 (under 500), sweep 584, shell 751, fillet/chamfer 7,146, patterns 3,834, holes/threads 5,500, extrude 939; turns fix 342,240, right 149,568, task 130,108 (exam split never used). Stage 2 = 2,800 Zero-to-CAD rows from stage 1's adapter: plan=train-stage2 `-f z2c_run=<z2c-turns run>` (tools/train/stage2.sh: adapter -> dataset solidsketch-lora-f-final, z2c mix -> solidsketch-ai-train-z2c, kernel solidsketch-lora-z, INIT_DS). A session that hits its time limit: plan=train-resume (both stages). Results: plan=train-pull (compare-stages.txt). Tests: test_two_gpu, test_resume.sh 6/6, test_stage2.sh 5/5. The v3 all-in-one run is not used.
  - **Owner 2026-12-05, between the stages:** merge stage 1's adapter, export a CPU .litertlm, rerun the 240 chat test with it; keep only if better than the baseline (plate 23/30, bushing 19/30, stepped_shaft 2/30, others 0/30). Done: new chat samples never trained (ai_factory 230, DeepCAD 240; spot_pick seed 20261206 from 200, DeepCAD from 207: tests/ai/spot/chat.txt); export (tools/train/export.sh + export/export.py: LoRA merged into the base safetensors, litert-torch export_hf with vision, CPU check, -> private dataset solidsketch-model-<which>) runs on the GitHub runner with 64 GB swap (plan=train-export / train-export-base; a Kaggle CPU kernel OOM'd at the per-layer embedder); spot-chat takes `-f model=solidsketch-model-trained`. Owner 2026-12-05: if the runner runs out of disk again, the export moves to a Kaggle kernel (no more cleanup tries), same score_export check before upload (note: a 30 GB Kaggle CPU kernel was OOM-killed at the per-layer embedder earlier: RAM, not disk). Export held-out check (owner 2026-12-05): every export but base scores the .litertlm itself on the first 20 of the 150 held-out turns (score_export.py, greedy, 256 tokens) vs the stage eval.json: STOP when <= base+2 (training lost) or < trained-3; not uploaded then; tests 7/7 + export 9/9. NPU calibration gate (owner 2026-12-05): tools/train/npu/calib.py picks from training train.jsonl only, refuses held-out turns/samples, the 240 test samples (F-<FAM>-2xx, DC-<id>), CS-4L60 (marker + exam-answer skill lines), z2c-exam, NIST; test_calib 10/10; leak scan run 47499400386: v2 (stage 1 data) has no CS-4L60 guide text (12 generic crank-shaft calls equal recipe-crank-shaft lines, refused for calibration anyway), v1 has the known 2 check-text rows + 3 marker rows; 256-row calibration from v2 = OK. Trained export DONE (run 47503520593): 5.25 GB, CPU check OK, the file itself 16/20 held-out = training 16/20 (base 0); dataset solidsketch-model-trained + artifact litertlm-trained. 240 chat test dispatched 10:2xZ (runs 47507871886..47507994744). Stage 1 DONE (350/350 steps, 1 session, run 47495366627): held-out 0/150 -> 127/150 (85 %): map line 18/21, task 13/13, fix 95/115, guide 1/1. Trained export run 47495586947. Base-control export WORKS (run 47481545474): gemma-4-E2B-it-solidsketch-base.litertlm 5.25 GB, CPU check OK, private dataset solidsketch-model-base; pins needed with litert-torch 0.10.0: torchvision (CPU), jax 0.11.2 (0.12 emits stablehlo.fma), litert-lm-builder 0.18.1 (TfLiteModelType), no protobuf pin, no delete_in_memory_params. The .litertlm is also a run artifact (litertlm-base/-trained, 7 days); scripts/export_local.sh = the same on the owner's PC (WSL2). Next after stage 1: train-export, then 24 runs spot-chat-<family>-<k>of3 with the model, then compare per family; stage 2 only after that; then plan=train-export-final (stage 2's LoRA = both stages -> solidsketch-model-final + artifact litertlm-final): the model the owner downloads (owner 2026-12-05 "wait for stage 2").
**NOW (2026-12-03): SKILLS-LOOP on branch `ai-agents-skills` (docs/ai/SKILLS-LOOP.md).** Step 1 done: skills wired (read_skill,
⋮ > AI skills… screen, PDF attach with values found, composite tools createPrism/chamfer/thread/subtractKeep/hexBolt/hexNut),
JVM AI tests green. Step 2 done: ladder 30/30 with the real Gemma 4 E2B CPU build on the host, bolt 3/3 in a row
(docs/ai/LADDER-RESULTS.md, rules in docs/ai/rules/log.md). Step 3: skills zips in dist/skills, docs/ai/PC-BUILD.md; emulator
plan `bolt` on CI run 47180566594: bolt 3/3 in the app with real Gemma (docs/ai/bolt-compare.png).
Phone (NPU build, speed, real answers): NOT VERIFIED. Next: owner builds on the PC (docs/ai/PC-BUILD.md) and tests on the phone.
**NOW (2026-12-02): AI agents on branch `ai-agents` (from sky-ai1).** The assistant is a chat (⋮ > AI assistant); a request
with several tasks or "N agents: ..." is planned by Gemma into at most 4 agents (`ai/AiPlan`), each with its own conversation on
the one engine (`AiService` OPEN/SEND/CLOSE per session; LiteRT-LM 0.20 keeps a session list and restores each session's
context for its turn; swap fallback from `AiSessionBook`), run by `ai/AiAgents` (model one agent at a time, fair lock = round
robin; geometry on each agent's own thread; overlapping targets in order; cancel). Each agent may use only its target and the
bodies it makes; its changes are one undo step recorded when it finishes (`History.recordBodies`). UI `ai/AiChatUi.kt`.
JVM `AiAgentsTest` (14). Emulator plans `ag` (guide, scripted model) and `chat` (1080x2340, 3-button + gesture navigation).
2026-12-03 phone-test fixes done: opaque Claude-style chat above nav bar and keyboard, "+" (Camera/Photos/Files; .ss/.stl/.step/.dxf
loaded), model line (unpacking %, ready; Send waits), file access only when the model is not packed, reference robot drawable
everywhere, debug opens straight into the editor (tools in ⋮ > Developer), no banner, Arabic requests/answers. Release check OK.
Emulator `chat` uses a TEST model (`ai/AiScripted`, not Gemma) that follows each task (spheres x3 / plate + 2 pins / shell); a task
it cannot do answers {"cannot":..} = FAILED with a ✗ (marker, chip, summary). JVM AiScriptedTest 5, AiMarkTest 1.
Next: owner rebuilds on the PC (git pull, assembleDebug with the packed model) and tests the real Gemma plan, speed, memory, images.
**NOW (2026-11-29): M10 Sky mode. K0, K1, K2 delivered (docs/sky/K2-REPORT.md, APK 26-sky-k2). Next: four parallel agents (docs/sky/AGENTS.md: A K3+K5, B K4, C K6, D K7+K8) on branches sky-a..sky-d, then merge and K9.**
**NOW (2026-11-24): AI-0 on branch `ai-npu` (from `m9`, owner's order, before M10): Gemma 4 E2B on the S25 Ultra NPU.
AI-0 works on the phone (NPU, 32.5 tokens/s). AI-0d: model inside the debug APK (built on the PC). AI-1: all tools + AgentLoop. Details under Next step.**
**NOW (2026-11-24): M8 part 1 (owner's order 2026-11-24) built on `step-8.5-restart`: gap 3 STEP warning above 5,000 triangles
(Export / Cancel), gap 4 Cancel on the busy pill for Fillet / Shell Apply and STEP (native tokens, model unchanged), gap 2 SSTIME
timing logs, gap 6 web Auto rule written in FEATURES.md (not changed). Emulator run 11 passed 12/12. Then M9 on a new branch
`m9` from it: M9-A gap report first, then stop for the owner's per-item decision. Gap 5 → M10; gap 1 = owner's phone session.**
**NOW (2026-11-17): M8 steps 8.1 to 8.4 done; bolt / nut task built (see Next step 0), waiting for the owner.**

**NOW (2026-11-15): milestone 7 DONE (step 7.5 passed on the owner's phone: Save as .ss and autosave confirmed on video; 7.1 to 7.5 done). Milestone 8 (OpenCASCADE): plan written in `docs/M8-PLAN.md`, waiting for the owner's approval and answers (section 8); no M8 code yet.**

**Milestone 6 (2026-10-27 to 2026-11-06), `docs/M6-PLAN.md`:** (followed exactly; owner correction 2026-10-27: nothing of the original M6 is postponed). Steps 6.1, 6.2, 6.3 and 6.4 done (owner phone test of m6.4 passed 2026-10-28). Step 6.5 done (owner phone test of m6.5 passed 2026-10-30). Step 6.5b done (owner phone test of m6.5b passed 2026-10-30). Step 6.6 built 2026-10-30; owner phone test 2026-11-03 found the in-plane face slide bug; step 6.6b (that fix, the web hole lift, smooth bending) built 2026-11-03; owner phone test of m6.6b: the lift works, four owner items → step 6.6c built 2026-11-04; owner phone test of m6.6c: the Select face is kept and highlighted, the lift works, four lift bugs → step 6.6d built 2026-11-04; owner phone test of m6.6d: selection, title and re-lifts work, five rendering / data items → step 6.6e built 2026-11-05; owner phone test of m6.6e: hole data, bottom edge and side walls fixed, one item left (a dark band below the lifted rim) → step 6.6f built 2026-11-05; **owner phone test of m6.6f passed 2026-11-05: step 6.6 (6.6 to 6.6f) done.** Step 6.7 (Items list) built 2026-11-05; **owner phone test of m6.7 passed 2026-11-06: step 6.7 done, milestone 6 done.** Step 6.8 (parity check `docs/M6-PARITY.md` + test session) was not built: the owner declared milestone 6 done after 6.7.**

**Milestone 2 done (2026-10-12).** CGAL 6.2.1 exact booleans run on Android with Boost.Multiprecision (no GMP),
verified on the owner's phone: "CGAL exact union OK (2 cases), 5 ms". GMP/MPFR deferred to the milestone 4 benchmark.
**Milestone 3 done (2026-10-18, marked done by the owner).** m3 had a regression on the phone (self-test dialog never
appeared); fixed in m3b, see "M3 regression" below. m3c (2026-10-18) only refreshes the web build (scale fixes).
**Milestone 4 (engine benchmark) done 2026-10-18; owner ran it on the phone (Samsung SM-S938B) and decided on
2026-10-19: Manifold is the primary engine, CGAL stays as a fallback** (`docs/m4-phone-decision.md`,
`docs/BENCHMARK.md`). **M4b done 2026-10-19, owner verified on the phone:** Manifold-first booleans with a time-limited (10 s),
cancellable CGAL fallback. **Memory guard added 2026-10-19 (owner approved; m4c).** **Milestone 5 (sketch plane) started
2026-10-19 after the owner's go-ahead (`docs/M5-GO.md`, decisions D1-D8; plan `docs/M5-PLAN.md`). Step 5.1 (editor
screen, grid, plane picker, camera) done and approved by the owner after the m5.1b phone test (2026-10-19). Step 5.2
(Line + Polyline) done and approved by the owner after the m5.2 phone test (2026-10-19). Step 5.3 (Rectangle + Circle,
full snapping): owner phone test 2026-10-20 passed for rectangles, typed circle diameter and centre snap; one gap
fixed as m5.3b (rectangle width and height labels). **m5.3b phone test passed 2026-10-20 (typed height 12 and width 5
resized from the fixed corner); step 5.3 approved. Step 5.4 (Regions): m5.4 phone test passed
2026-10-20, step 5.4 approved. Step 5.5 (Extrude): m5.5 phone test passed 2026-10-20, step 5.5 approved. Step 5.6
(Edit sketch) built 2026-10-20 (`dist/solidsketch-m5.6-2026-10-20.apk`), waiting for the owner's phone test.**
**2026-10-26: web build refreshed to v27 (commit d057e72). Plan changed by the owner (`docs/V27-ADDITIONS.md`, see
Decisions): step 5.7 = sketch on a body face + offset plane + 2D camera button + Auto view turn; old 5.7 is now 5.8.
Step 5.7 built 2026-10-26 (`dist/solidsketch-m5.7-2026-10-26.apk`). **Owner phone test 2026-10-26 passed for 5.6
and 5.7 together; both approved.** Step 5.8 (Horizontal / Vertical, parity check, test part, plus the owner's
additions: red cut preview, web keypad) built 2026-10-26 in a Linux cloud session (`dist/solidsketch-m5.8-2026-10-26.apk`).
Owner phone test of m5.8 (part 3): curved-face message and 2D button OK; H/V swapped on an offset plane of a top face.
5.8b built 2026-10-26 (`dist/solidsketch-m5.8b-2026-10-26.apk`): H/V fix, angle label, live Offset labels, left-to-right
layout.**
**2026-10-27: owner phone test of m5.8b passed (3 videos); step 5.8 approved; MILESTONE 5 DONE (owner).** Checked on the
phone: Offset Distance and "Type offset (d)" follow the slider live (-6.1 … 16.3 … -10.5 … 4.4); keypad "7 8 9 ±" with ✓
on the right, "Constraints:" first; Horizontal on a face of Extrusion 1 in 2D is horizontal on screen (30.89 mm);
Horizontal on Top is horizontal and keeps the length (6.71 mm); angle label 128.05° → ANGLE 120 → "Angle set to 120°",
then 90; typed length 121 → "Length set to 121 mm"; lines closing a triangle make a region. Earlier on m5.8: red cut
preview, negative offset -5, curved-face message passed. **Milestone 6 is NOT started: wait for the owner's go-ahead.**

## What works (and how it was verified)
- M0, M1: owner verified on phone (M1 toast "Native core OK: sscore 0.1.0 | arm64-v8a | clang 21.0 | C++17").
- M2a: `scripts/fetch_deps.sh` fetches CGAL 6.2.1 headers (5.4 MB) and Boost 1.92.0 headers (52.6 MB archive, 187 MB
  unpacked) into `third_party/` (git-ignored), sha256-checked, `.done` markers. `sscore` compiles CGAL with
  `CGAL_DISABLE_GMP=1` (Epeck exact numbers = Boost `cpp_rational`), `-O2` even in debug.
  `sscore_boolean_selftest()`: Epeck + `PMP::corefine_and_compute_union` on (a) two overlapping 2-cubes, exact volume 15,
  (b) two 2-cubes with coplanar faces, exact volume 12; also checks closed + bounds a volume.
  On the phone (m2a) the toast was cut to 2 lines, so the CGAL result was not visible.
- M2b: debug builds now show the results in a dialog (AlertDialog, OK button, selectable text), one per line:
  "Native library: loaded", "Build: sscore 0.1.0 | arm64-v8a | clang 21.0 | C++17", "C++ runtime self-test: OK",
  "CGAL exact union OK (2 cases), N ms". Build OK (`logs/m2b-assembleDebug.log`),
  `dist/solidsketch-m2b-2026-10-12.apk` (23,241,623 bytes; same size as m2a by alignment padding, sha256 differs,
  dialog strings checked in classes3.dex).
  **Owner verified on phone (Android 12+):** "Native library: loaded", "C++ runtime self-test: OK",
  "CGAL exact union OK (2 cases), 5 ms" (arm64-v8a, debug APK, sscore at -O2).
  Build OK (`logs/m2a-assembleDebug.log`). APK `dist/solidsketch-m2a-2026-10-12.apk` 23,241,623 bytes (+3.8 MB);
  `libsscore_jni.so` 1.85 MB arm64 / 1.98 MB x86_64; 705 Boost `cpp_int` symbols, 0 GMP symbols; 16 KB aligned.
  **Not yet run on a phone** (no host compiler or emulator here).
- M1: `sscore/` is a separate C++17 static library with a C API (`sscore/include/sscore.h`: `sscore_version`,
  `sscore_build_info`, `sscore_selftest`). `app/src/main/cpp/` builds `libsscore_jni.so` (JNI glue + sscore),
  loaded by `SsCore.java`. Debug builds show a toast at start: "Native core OK: sscore 0.1.0 | arm64-v8a | clang 21.0 | C++17".
- Gradle: `ndkVersion '30.0.16248370'`, CMake `version '4.1.2'`, abiFilters arm64-v8a + x86_64, `ANDROID_STL=c++_shared`.
  AGP 8.7.3 accepted both versions with no error. Clang 21.0.0.
- `bash scripts/gradlew.sh assembleDebug` â BUILD SUCCESSFUL (log `logs/m1-assembleDebug.log`).
  APK `dist/solidsketch-m1-2026-10-12.apk`, 19,401,189 bytes (+2.9 MB vs M0, mostly `libc++_shared.so` x2).
- Checked on the host: APK holds `lib/{arm64-v8a,x86_64}/{libsscore_jni.so,libc++_shared.so}`; JNI symbols exported
  (llvm-nm); ELF LOAD segments 16 KB aligned (llvm-readelf, 0x4000); `zipalign -c -P 16` passes.
- M1 verified on the phone by the owner.

- M3: C API `ss_box/ss_cylinder/ss_sphere/ss_boolean/ss_mesh_*/ss_mesh_render_data/ss_last_error` (sscore/include/sscore.h),
  CGAL code in sscore/src/{primitives,boolean,render,api}.cpp; primitives are checked closed + outward. Render data:
  triangle soup, smooth normals across edges flatter than 30 deg. Kotlin: `SsNative` (JNI), `ViewerActivity` +
  `MeshRenderer` (GLES 3.0, back faces red, one-finger orbit, pinch zoom; box op cylinder/sphere, 3 op buttons).
  Debug dialog now lists 18 geometry tests (sscore/src/tests.cpp, table in tests/models/README.md) and has a
  "3D viewer" button. Kotlin 2.0.21 added (stdlib Apache-2.0). Build OK first try (`logs/m3-assembleDebug.log`),
  `dist/solidsketch-m3-2026-10-12.apk` 23,444,929 bytes; 12 JNI symbols checked; 16 KB alignment OK.
  **Tests not run yet** (phone only).

- M3b (2026-10-12, owner request): **debug-only license bypass.** `app/src/debug/.../LicenseBypass.java` injects a
  document-start script (androidx.webkit) so the web gate sees a placeholder record and its `validate` call is
  answered locally (no key, no secret, no network call, nothing written to storage; index.html unchanged). Red
  banner "DEBUG – license skipped" bottom-left. Debug dialog button "Test license gate" turns the bypass off and
  reloads, so the real gate runs until the app restarts. Gated by `BuildConfig.DEBUG` (buildConfig enabled) **and**
  by source set: release compiles `app/src/release/.../LicenseBypass.java`, a stub whose install() returns false.
  `scripts/verify_release_no_bypass.sh` builds both and checks the 3 bypass markers are in debug dex and absent from
  release dex: **OK** (`logs/verify_release_no_bypass.log`). APKs: `dist/solidsketch-m3b-debug-2026-10-12.apk`,
  `dist/solidsketch-m3b-release-testsigned-2026-10-12.apk` (release build signed with the local Android debug key
  for phone testing only; not a store build).

- **M3 regression (owner report on m3: no self-test dialog after 60 s, only the license screen):**
  - Confirmed cause of the missing dialog: m3 built the dialog only after `runTests()` returned all 18 results, on
    the background thread. Anything that delays or kills that thread means no dialog at all. m2b had one 5 ms test,
    so the flaw did not show.
  - Ruled out on the PC with host-side tests (new `scripts/host_tests.sh`, llvm-mingw clang): no test hangs
    (18/18 OK, ~2 s); not a stack overflow (passes with 256 KB thread stacks, flag proven with a deliberate
    overflow); same `-O2` flags as Android (compile_commands.json); CGAL rounding on aarch64 is supported (MSR FPCR);
    all JNI strings are ASCII (no CheckJNI abort).
  - Not yet known: why the tests did not finish on the phone (much slower phone vs. a phone-only native crash).
    m3b records it: the test in progress is saved before each test, and the next start shows it with Android's
    exit reason (ApplicationExitInfo, API 30+).
  - Found while testing on the PC: the viewer's default scene (box − cylinder) FAILED: the cylinder side touches the
    box faces x=1 and y=1, so the result is non-manifold and corefinement refuses it. Fixed: `boolean_op` falls back
    to Nef_polyhedron_3 (regularized, soup oriented with vertex splitting). New tests: edge-touching, corner-touching,
    viewer scenes. Host: **22/22 OK, ~1.9 s**. Cost: `libsscore_jni.so` 1.9 → 3.9 MB per ABI.
  - m3b changes: dialog opens at once, each test on its own thread, 20 s timeout -> TIMEOUT line, results appear as
    they finish, live "running: X (N s)"; per-test C API (`sscore_test_count/name/run_test`); debug-only "3D viewer"
    button on the main screen; viewer shows "computing… N s". Debug license bypass (from the previous step) included.
  - Build OK; `scripts/verify_release_no_bypass.sh` OK. APKs: `dist/solidsketch-m3b-debug-2026-10-12.apk`,
    `dist/solidsketch-m3b-release-testsigned-2026-10-12.apk` (26.1 MB; debug APK 31.5 MB incl. ~4 MB of
    incremental-packaging slack).

- M3c (2026-10-18): owner updated `reference/solidsketch_v25.html` (scale fixes, non-dev build, 15,290,128 bytes,
  `grep -c "DEV · license skipped"` = 0, `ss-license-gate` present) and it was copied over
  `app/src/main/assets/index.html`. Note: before this, both files had briefly held the dev copy
  (`Claude outputs/solidsketch_v25_dev.html`); never ship that. Build OK (`logs/m3c-assembleDebug.log`);
  `dist/solidsketch-m3c-2026-10-18.apk` 31,511,239 bytes; its `assets/index.html` was compared byte-for-byte with the clean
  reference (identical). No native or Kotlin changes.
- M3d (2026-10-18): owner updated the web build again (exact-engine speed fix, non-dev, 15,290,520 bytes, dev marker 0,
  gate present): OpenCASCADE mesh angle limit 0.03 -> 0.2, refine triangle budget 150k -> 60k (curved lofts/holes froze
  phones). Copied over `app/src/main/assets/index.html`. Build OK (`logs/m3d-assembleDebug.log`);
  `dist/solidsketch-m3d-2026-10-18.apk` 31,511,239 bytes, its `assets/index.html` identical to the reference.
  `scripts/verify_state.sh` OK (now checks gate present + no dev marker instead of a fixed size);
  `scripts/verify_release_no_bypass.sh` OK.
  **Owner verified on phone (2026-10-18):** exact-engine scale (hole lifted up, Scale face, Non-uniform about x1.3,
  then orbit and zoom) is smooth, no freezes.

- M4 (2026-10-18): **Manifold 3.5.4** (Apache-2.0, licenses of its bundled code in `docs/LICENSES.md`) fetched by
  `scripts/fetch_deps.sh` (sha256 = GitHub's published digest, `.done` marker, rerun-safe) and compiled into sscore
  as `manifold_core` (no TBB, no CrossSection/Clipper2, no OBJ I/O). New C API `ss_boolean_engine(engine, a, b, op)`
  (`SS_ENGINE_CGAL` = exactly the old `ss_boolean` path, unchanged; `SS_ENGINE_MANIFOLD` converts to doubles and back,
  `sscore/src/manifold_engine.cpp`). Benchmark (`sscore/src/bench.cpp`, only with `SSCORE_BENCH`, i.e. debug builds
  and host): the 22 self-tests + 10 heavier cases (list in `tests/models/README.md`), per case and engine: pass,
  closed, booleans, engine ms (inside the boolean kernels), check ms (closed-solid check + exact volume), total ms,
  peak native heap (mallinfo on Android, HeapSummary on the PC, sampled every 1 ms), triangles, volume, volume diff.
  - Debug-only "Benchmark" button next to "3D viewer" → `BenchmarkActivity` (app/src/debug): runs every case on CGAL
    then Manifold in a separate `:bench` process (`BenchService`), timeout 60/120/300 s (button), kills the process on
    timeout so later cases stay clean, results appear live, "Copy" puts a Markdown table on the clipboard.
    Release compiles an empty `BenchmarkLauncher` stub; `scripts/verify_release_no_bypass.sh` now also checks the
    benchmark classes, native functions and manifest entries are in debug and absent from release: **OK**.
  - Host: `bash scripts/host_tests.sh` (22/22 OK, unchanged) and `bash scripts/host_tests.sh --bench [timeout]`
    (one child process per case and engine, killed on timeout). Results: `docs/BENCHMARK.md`.
  - APK size cost of Manifold (release, m3d → m4): 26,062,628 → 28,501,564 bytes (**+2.33 MB**, both ABIs);
    `libsscore_jni.so` arm64 3,372,424 → 4,511,656 (+1.09 MB; gzip 873,665 → 1,304,966, ≈ +0.42 MB download for an
    arm64 phone), x86_64 3,531,056 → 4,823,112.
  - Host result (PC, 120 s timeout, `docs/BENCHMARK.md`): Manifold 32/32 OK; CGAL 27/32 (2 FAIL: cases 30, 31,
    Nef fallback; 3 TIMEOUT: 23, 24, 26). With 600 s CGAL finishes 24 (170 s) and 26 (138 s), not 23. Where both
    finish, the volumes are identical.
  - Debug APK `dist/solidsketch-m4-2026-10-18.apk` (34,260,239 bytes). Final checks (2026-10-18): host tests 22/22,
    `scripts/verify_release_no_bypass.sh` OK (`logs/m4-verify_release_no_bypass.log`, rebuilt debug + release),
    `scripts/verify_state.sh` OK.

- M4b (2026-10-19), the owner's decision implemented (`docs/m4-phone-decision.md`):
  - `ss_boolean` (the app's path, `sscore/src/auto_boolean.cpp`) runs Manifold first. Its result is used if it is
    closed, has positive volume (double-precision sum), and is not empty where it should not be (union of non-empty
    inputs; a subtraction whose first box is not inside the second's; an intersection of overlapping boxes); else
    CGAL runs. The full self-intersection test is not part of this check: it costs 0.5-1.7 s on the phone for the big
    cases, more than the boolean itself.
  - CGAL fallback: time limit `SS_FALLBACK_MS_DEFAULT` = 10 s, cancel token (`ss_cancel_*`, `ss_boolean_ex`),
    checked in corefinement's step hooks (a visitor that throws) and between the steps of the Nef path. Not
    interruptible: one Nef step and one Manifold boolean (max 2.4 s on the phone in the benchmark). Error codes:
    `ss_last_error_code()` SS_ERR_FAILED / TIMEOUT / CANCELLED; inputs are never changed. Its result is rounded to
    double coordinates (like Manifold's), so it is cheap to use afterwards (the lazy-exact cost behind the CGAL
    timeouts).
  - `ss_boolean_engine(CGAL|MANIFOLD)` unchanged for the benchmark (`SS_ENGINE_AUTO` = `ss_boolean`); benchmark case
    numbers unchanged (new self-tests are marked not-in-bench).
  - Kotlin: `BooleanJob` (run on the worker, `cancel()` from the UI), debug-only logcat line per boolean (tag
    `sscore`): engine, ms, fallback reason, running totals Manifold / CGAL fallback / failed. 3D viewer: Cancel button
    while computing, other buttons disabled; on failure / timeout / cancel the model and the selected buttons stay
    as they were, with a message ("... The model was not changed."); the status line names the engine.
  - Host tests 33/33 (`logs/m4b-host_tests.log`): the 22 old ones (now on the AUTO path), 2 checks that cases 30/31
    leave exactly the two expected unit cubes, 9 fallback tests (Manifold forced to throw / return empty / return
    an open mesh -> CGAL result; empty results accepted from Manifold; both engines fail -> NULL, SS_ERR_FAILED,
    inputs unchanged (forced, and a real CGAL failure: case 30 geometry); time limit 50 ms -> SS_ERR_TIMEOUT after
    ~80 ms; cancel from another thread after 30 ms -> SS_ERR_CANCELLED after ~52-73 ms; cancelled before start).
  - Host bench still builds, cases 0/21/29/30/31 give the same results as M4 (`logs/m4b-host_bench-check.log`).
  - Sizes: release APK 28,501,564 -> 28,928,748 bytes (+427 KB; second instantiation of CGAL corefinement with the
    stop visitor); arm64 `libsscore_jni.so` 4,511,656 -> 4,709,064. Debug APK `dist/solidsketch-m4b-2026-10-19.apk`
    (34,812,015 bytes). `verify_release_no_bypass.sh` OK (`logs/m4b-verify_release_no_bypass.log`), `verify_state.sh`
    OK.
  - **Owner verified on the phone (2026-10-19, `dist/solidsketch-m4b-2026-10-19.apk`):** 3D viewer, every op on both
    shapes: "Manifold", 4-31 ms, shapes look right. Native self-test: 33 passed, 0 failed, 0 timed out, 1.2 s. The
    50 ms time-limit test stopped after 356 ms and the cancel test after 335 ms (one CGAL step cannot be
    interrupted); fine for the real 10 s limit. Follow-up: self-test dialog heading now says "app path: Manifold
    first, CGAL fallback" instead of "CGAL exact" (`dist/solidsketch-m4b2-2026-10-19.apk`).

- Memory guard (owner approved 2026-10-19, with a separate, larger CGAL estimate): before each engine, need =
  input triangles x 0.7 KB (Manifold) / 4 KB (CGAL; phone M4 data: 2.2-2.9 KB, more with many intersections);
  refused above a quarter of the free memory (`ActivityManager.MemoryInfo.availMem`, read by `BooleanJob`) or above
  500,000 / 80,000 triangles. If only CGAL is too big, the fallback is skipped. `SS_ERR_MEMORY` with a message for
  the user ("This operation needs about N MB of memory, but only M MB can be used safely ... Use fewer segments or
  close other apps."); a real `std::bad_alloc` gives "Not enough memory for this operation. Use fewer segments or
  close other apps."; model unchanged. Viewer shows the message. Host tests 37/37 (`logs/guard-host_tests.log`;
  4 new: too little free memory, CGAL skipped by free memory, CGAL skipped by 80,000 triangles, forced bad_alloc).
  Release check OK, verify_state OK. Release APK 28,958,420 bytes (+30 KB). Debug APK
  `dist/solidsketch-m4c-2026-10-19.apk` (34,825,175 bytes). Not checked on the phone yet. Limit: on Android a real
  out-of-memory often kills the process before `bad_alloc` is thrown; the estimate is what protects.
- **M5 step 5.1 (2026-10-19): native Editor screen, debug only (D2).** "Editor" button next to "3D viewer"
  (`EditorLauncher`, empty release stub). `EditorActivity` (Jetpack Compose UI, debug-only dependency per D1, over a
  `GLSurfaceView`) and `EditorRenderer` (GLES 3): the web build's infinite grid shader (lines every 0.5/1/10/100 steps,
  fade with distance, step = power of 10 from the zoom), axes X red / Y green / Z blue, light/dark colours; plane picker
  (three translucent 6x6 cards Top/Front/Side at the origin, chips, tap a card, the web build's texts and toasts),
  "View plane" (looks straight at the plane, 420 ms ease-out like the web build), "Change plane". Picking a plane does
  not move the view (as in the web build). The grid lies on the sketch plane only while sketching. Gestures in dp
  (= web CSS px): one finger orbits after 9 dp; tap = did not orbit, or under 220 ms and 16 dp; two fingers pinch-zoom
  about the point under them (finger distance at least 60 dp) and pan with it. "Sketch" button is a stand-in until
  step 5.2 adds Line/Rectangle/... All camera and plane math is in sscore (`src/view.cpp`, `ss_camera_*`,
  `ss_plane_*`; D7), JNI glue `sscore_view_jni.cpp` compiled into debug only (`SSCORE_EDITOR`), Kotlin binding `SsView`.
  Host tests 42/42 (`logs/m5.1-host_tests.log`; 5 new view tests: principal planes, ray/projection, orbit pivot,
  zoom/pan hold the point, look-at-plane + grid step). `verify_release_no_bypass.sh` extended (editor classes, Compose
  classes, `SsView` JNI symbols, manifest entry, release stub) and OK. verify_state OK.
  Sizes: debug APK `dist/solidsketch-m5.1-2026-10-19.apk` 38,397,151 bytes (+3,571,976 vs m4c, mostly Compose);
  release APK 29,003,356 bytes (+44,936 vs m4c: the camera code is linked because the native self-test cases, already
  in the release library, now include the view tests; nothing in release calls it).
  **Owner phone test (2026-10-19, `docs/M5.1-FEEDBACK.md`):** install, self-test 42 passed, editor opens, plane
  picker, orbit/pan/zoom work. To fix: colours, look at the plane on pick, toast over the panel label.
- **M5 step 5.1b (2026-10-19): fixes from the owner's phone test.**
  1. Colours: always the web build's light theme (the web build follows the system dark mode, but in the app its
     WebView uses the app's light theme, so the owner sees light). Background #eef1f5; axes #d9605f / #67bd6b /
     #5c9eed; plane cards #7f92b3 at 22 % (edges 80 %); grid as three.js r160 actually shows it: its colour
     management turns 0xcfd4dc / 0xa3abb8 into linear values and the grid ShaderMaterial writes them unconverted, so on
     screen they are #9fa8b7 / #5d687a. Also drawn like the web build: at most 2 pixels per dp
     (`setPixelRatio(min(dpr, 2))`, via `SurfaceHolder.setFixedSize`) and 4x MSAA (`antialias: true`); before, lines
     were 1 physical pixel on a ~3x screen without antialiasing, hence almost invisible.
  2. Picking a plane (card or chip) now turns the camera to look straight at it (420 ms), as the owner asked. Note:
     the web build v25 does NOT do this (help text: "choosing Top, Front, Side or a face no longer turns the camera,
     and View plane looks straight at the plane when you want"; code `setPrincipalPlane`: "the view stays where it
     is"). Reported to the owner; owner confirmed 2026-10-19: keep it (see Decisions). "View plane" unchanged (same code as the web build's lookAtPlane).
  3. Toast: drawn in the editor near the top under the tool bar (like the web build's #toast, top + 72 px, #1a1d24,
     white), no longer an Android Toast at the bottom, so it never covers the "Sketch plane: ..." panel.
  Host tests 43/43 (`logs/m5.1b-host_tests.log`; new: "view: look at plane from any view, every time": from the start
  view, after many turns either way, from far away and from behind each plane, the camera ends facing the plane,
  turns the short way, and a second "View plane" gives the same view). Release check OK, verify_state OK.
  Debug APK `dist/solidsketch-m5.1b-2026-10-19.apk` 44,309,583 bytes (same contents as m5.1 plus the small code
  changes; the extra ~5.9 MB is unused space left by AGP's incremental debug packaging). Release APK 29,007,452 bytes
  (+4 KB). **Owner phone test passed (2026-10-19):** colours match the web build, picking Top/Front/Side turns the
  camera to the plane, no text overlap. Step 5.1 approved.
- **M5 step 5.2 (2026-10-19): Line and Polyline tools, debug Editor.** Behaviour read from the web build (lineTap,
  sketchTap, beginDraw/moveDraw/endDraw, snapPointWith, gridStep, dimSegment, setLastLineLength/setLastPolyLength,
  undoLine/undoPoint, renderUI, hint, SK colours):
  - sscore (D7): `ss_sketch_*` lines with stable ids and a shape id (0 = loose line, else a polyline), in
    `src/sketch.cpp`; `ss_sketch_snap` in the web order: origin and line endpoints within the snap distance, the line
    chain's start point, exactly horizontal/vertical from the stroke's anchor (under 6 % off), then the grid
    (`ss_snap_grid_step`: 0.5 mm, finer when zoomed in: first 1/2/5 x 10^k >= 12 dp; `ss_snap_grid_round` with the
    web's 6-decimal rounding); `ss_line_with_length` (keeps start and direction); `ss_parse_length` ("25", "25,5",
    ".5", optional "mm"; refuses 0, negatives, exponents). Midpoints, intersections and edges: step 5.3.
  - Editor: tools Select / Line / Polyline, chips "Grid snap" (on) and "Finger: draw" / "Finger: orbit". One finger
    drags a stroke (start at the touch-down point, snapped), or taps point by point; two fingers still zoom/pan and
    cancel a stroke. Line: drag = one line; tap-tap chains lines, tap the start again (or "Finish line") ends the
    chain; "Undo line", "Clear lines". Polyline: drag or tap adds points; closes when a stroke ends on the first
    point, or a tap within 0.6 mm of it, or "Close profile"; "Undo point", "Cancel". Live length label while
    dragging; the last line's label is tappable (48 dp) and opens a "Length" dialog (decimal keyboard, mm).
    Snap label ("Endpoint", "Origin", "Start point", "Horizontal", "Vertical") over the point, 1.4 s after placing.
    Dimension lines, start ring, orange live line, blue lines/points, light-blue midpoints as in the web build.
    Status line text (web hint) in the panel. "Change plane" keeps the drawn lines on screen in dark blue (web:
    kept sketches) and starts an empty sketch on the next plane.
  - Differences from the web build: snap distance 24 dp (owner decision D4; web 16 px); the typed length uses an
    Android dialog with the decimal keyboard instead of the web's own keypad; the status line has no region count
    yet (regions are step 5.4); no Arc/Trim chips (M9); no undo history (M6), only Undo line / Undo point.
  Host tests 47/47 (`logs/m5.2-host_tests.log`; 4 new: line ids, grid snap step and rounding, snap order like the
  web build, typed lengths). Release check extended (SsSketch, SketchTools, `SsSketch` JNI symbols) and OK;
  verify_state OK. Debug APK `dist/solidsketch-m5.2-2026-10-19.apk` 44,340,839 bytes. Release APK 29,061,964 bytes
  (+54 KB: the sketch code is linked through the native self-test cases, as with the camera code; nothing in
  release calls it). **Owner phone test passed (2026-10-19), typed length works too. Step 5.2 approved.**

- **M5 step 5.3 (2026-10-20): Rectangle and Circle tools, full snapping, debug Editor.** Read from the web build
  (sketchTap, endDraw, snapPointWith, notablePoints, segIntersect, closestOnSeg, planeSnapExtras, dimSegment,
  syncDrawing, setCircleRadius, undoPoint, clearSketch, hint, SNAP_LABEL). Two owner decisions (2026-10-19, see
  Decisions): every shape is kept; circles are exact.
  - sscore: `ss_sketch_add_rect` (4 lines of one shape, web corner order; no rectangle without width or height),
    exact circles `ss_sketch_add/set/remove_circle`, `ss_sketch_circle(s)` (same id space as lines),
    `ss_parse_diameter` ("20", "D 20", the diameter sign or O-slash, "R 10" = radius). `ss_sketch_snap` now in the
    web order: nearest notable point (origin, endpoints, midpoints, circle centres, circle quadrant points, exact
    line/line, line/circle and circle/circle intersections) → chain start → nearest edge ("Edge" where the stroke from
    the anchor meets it within 2x the snap distance, else "On edge", the nearest point on a line or rim) →
    horizontal/vertical → grid. Only lines and rims within the snap distance are paired, so it stays fast: ~6.5 us per
    snap on the PC with 400 lines and 60 circles.
  - Editor: tools Rectangle and Circle. Drag (corner to corner / centre to rim) or tap-tap (web). Live orange
    rectangle or circle while dragging, with the width (rectangle) or "R …" (circle) label. After placing a circle its
    label shows "⌀ …" (web) and is tappable (48 dp): "Diameter" dialog, "R 10" types a radius. "Undo point" (a shape
    goes back to its first corner / centre) and "Cancel". Snap labels Midpoint, Intersection, Centre, Quadrant,
    On edge, Edge. Circles drawn with 96 segments (web CIRCLE_SEG) but stored exact; centres shown as small points.
    "Change plane" keeps circles too. A closed polyline now also stays and the next tap starts a new one.
  - Differences from the web build: every shape kept (web: one current shape, a new drag replaced it); exact
    circles with Centre/Quadrant snaps (web: 96-gon corners as "Endpoint", no centre snap for sketch circles); the
    diameter dialog uses the full keyboard so "R" can be typed; hint "tap ⌀ to type the diameter" (web says "tap R
    to type the radius" although its label shows ⌀); no Extrude/Revolve chips yet (step 5.5).
  Host tests 51/51 (`logs/m5.3-host_tests.log`; 4 new: rectangle/circle ids, snap kinds incl. exact intersections and
  edges, snap speed, typed circle sizes). Release check OK (`logs/m5.3-verify_release_no_bypass.log`), verify_state
  OK. Debug APK `dist/solidsketch-m5.3-2026-10-20.apk` 44,368,983 bytes; its `assets/index.html` is identical to
  `reference/solidsketch_v25.html` (gate present, no DEV marker). Release APK 29,104,044 bytes (+42 KB, sketch code in
  the self-test cases; nothing in release calls it). **Not tested on the phone yet.**

- **M5 step 5.3b (2026-10-20): rectangle sizes (owner's phone test of m5.3: "only one number while drawing and no
  dimensions after it is placed").** Web build checked: while drawing it shows only the width (dimSegment), after
  placing nothing; side labels with typing exist only in Edit sketch (placeSkLengths / typeSkLength / setSkLength: a
  typed side moves the far side, the start corner stays). Now, in the Rectangle tool: width and height dimension
  lines and labels, both while drawing and on the rectangle placed last, placed outside the rectangle. Tap either
  (48 dp) to type: "Width" / "Height" dialog; one value sets that side, "40 x 25" (also "40x25 mm", "40*25", the
  multiplication sign) sets both. Corner a (where the drag or first tap started) stays, the far sides move, as in the
  web build's setSkLength; toast "Size set to 40 x 25 mm". Status line while dragging shows "40 x 25 mm" (the web
  build shows the diagonal there). Corner and side dragging stays in step 5.6.
  sscore: `ss_parse_size_pair`. Host tests 52/52 (`logs/m5.3b-host_tests.log`; new: typed rectangle sizes). Release
  check OK, verify_state OK. Debug APK `dist/solidsketch-m5.3b-2026-10-20.apk` 44,373,703 bytes, `assets/index.html`
  identical to the reference. Release APK 29,108,380 bytes (+4 KB). **Owner phone test passed (2026-10-20). Step 5.3
  approved.**

- **M5 step 5.4 (2026-10-20): closed regions, debug Editor.** Read from the web build (planarRegions,
  loopsToRegions, regionCache, syncRegions, the line hint "N lines · R closed regions", Select: tap a region).
  - sscore `src/regions.cpp` (own code, no new library; triangles from Manifold's polygon triangulator, already
    linked): `ss_sketch_regions` splits lines and circles where they cross, touch or end on each other (also
    T-junctions and lines lying on lines, which the web build does not split), merges points closer than 1e-6 mm,
    drops dangling ends, sorts neighbours by angle and walks the faces like the web build. Nesting like the web build
    (even depth = region, odd = hole), counted between separate pieces of the drawing, so faces that share edges are
    never holes of each other. Circles become polygons here only: `ss_circle_segments` sides (decision D6: facet error
    under 0.01 mm, 32-256) plus a corner exactly where a line ends on the circle or meets it and where circles meet,
    so a line from the centre to the rim closes a sector. Each region: outline (CCW) + holes (CW), area, an inside
    point, triangles, hit test `ss_regions_at`. `ss_sketch_version` counts changes, so regions are found again only
    after a change. Speed: 400 lines + 60 circles + 1 long line (220 regions) in ~15 ms on the PC.
  - Editor: regions shaded light blue (web 0x3d7bff at 0.16), hidden while a stroke is dragged (web). The only region
    is selected (orange 0.5, 2.6 dp orange outline) while a sketch tool is on (web). Select tool: tap a region to
    select it, tap it again or outside to deselect; the panel stays open in Select and its status line shows "Closed
    region selected · 1000 mm²". Line and Polyline status lines show "N closed regions" (web). Banner "M5.4".
  - Differences from the web build: T-junctions, lines on lines and lines ending on a circle split (the web build
    misses those); circles use D6 polygons (web: fixed 96); the area is shown in Select.
  Host tests 59/59 (`logs/m5.4-host_tests.log`; 7 new: circle sides, rectangle + open polyline, circle hole,
  overlapping/touching/T-junction rectangles, nesting + dangling lines + bridged inner rectangle, circles with lines
  and circles incl. a circle touching all 4 sides of a square, speed). Every region case also checks that the
  triangles add up to the area and that the inside point hits the region. Release check OK
  (`logs/m5.4-release-check.log`), verify_state OK. Debug APK `dist/solidsketch-m5.4-2026-10-20.apk` 44,495,711 bytes,
  `assets/index.html` identical to the reference. Release APK 29,312,356 bytes (+204 KB: region code and Manifold's
  triangulator linked through the self-test cases; nothing in release calls them). **Owner phone test passed
  (2026-10-20): shaded regions, circle hole and rectangle hole, two overlapping rectangles give 3 regions, each
  selects on its own with its area (52.38 mm², 12.5 mm²). Step 5.4 approved.**

- **M5 step 5.5 (2026-10-20): Extrude and bodies, debug Editor.** Read from the web build (gizmoTarget, syncGizmo,
  hitGizmo, axisParam, beginGizmo/moveGizmo, applySession, endSession, extrudeLineRegions, extrudeRegions, dirChip,
  the Extrude chip and height slider, PALETTE, edgeMaterial, #gizmo-label with its "EXTRUSION" keypad).
  - sscore: `ss_extrude_region` (a region with its holes on a plane, swept along the normal from one offset to
    another, by Manifold's Extrude as in the web build; closed solid), `ss_mesh_edge_data` (edge lines where faces
    meet at more than 40°, web crease). Add / cut / overlap tests use the existing `ss_boolean` (Manifold first, CGAL
    fallback; engines unchanged).
  - Editor: a blue double arrow (web GZ: 46 dp each way, 12 dp heads, white handle) on the selected region, in the
    sketch tools and in Select. Drag it: the prism follows in 0.1 mm steps (translucent, no boolean while dragging);
    let go: the result is built on a worker thread (status "Working…", Cancel). Drag again, or tap the height label
    (48 dp, "Extrusion" dialog) to type it; the side stays. Tap empty space or "Done": the result is kept, the sketch
    is used up, the tool goes to Select (web). "Cancel" goes back to the bodies from before. Panel: "Extrude"
    (selected region), "Extrude all" (every region, as the web build's Line panel), "Height 4 mm" (web S.height 4;
    tap to type), "Direction: front / back / both" (web dirChip), and the modes Auto / New body / Add / Cut.
  - Modes (owner decision 2026-10-20, see Decisions): Auto = the web build's rule on a sketch plane (cuts every body
    it goes through, else a new body); New body; Add (joins the bodies it overlaps, else a new body with a toast);
    Cut (cuts the bodies it overlaps; nothing happens if it reaches none; refuses to remove a whole body).
  - Bodies: web PALETTE colours, "Extrusion N", lit faces (hemisphere + key light, a plain diffuse version of the web
    lights), dark edge lines (web 0x262b34). A failed or cancelled boolean leaves the bodies as they were.
  - Differences from the web build: the web build runs the booleans live on every drag step; here only the prism is
    shown while dragging and the booleans run once on release (plan, so the drag stays smooth on a phone). No
    draft/taper handle (M9, decision D3). Direction: back applies to the Extrude buttons; the arrow's own drag
    direction picks front or back (web). Modes chips are new (owner). "Done" and "Cancel" chips added (the web build
    has a tap on empty space and Undo; undo comes in M6).
  Host tests 63/63 (`logs/m5.5-host_tests.log`; 4 new: rectangle / plate with hole / cylinder volumes, every plane
  front / back / both ways, add to and cut through a plate incl. a cut exactly as deep as the plate and a pocket, edge
  lines and speed). Release check extended with `Extruder` and OK (`logs/m5.5-release-check.log`), verify_state OK.
  Debug APK `dist/solidsketch-m5.5-2026-10-20.apk` 44,523,231 bytes, `assets/index.html` identical to the reference.
  Release APK 29,355,124 bytes (+43 KB, extrude code linked through the self-test cases). **Owner phone test
  2026-10-20 passed: extrude to a new body, slot hole, New body, Add, Cut (the hole goes through) all work. The chosen
  mode stays until the owner changes it (keep it so). Step 5.5 approved.**

- **M5 step 5.6 (2026-10-20): Edit sketch, debug Editor.** Read from the web build (sketchReshapeAt, vertexAt, lineAt,
  circleCentreAt, circleEdgeAt, rectAtCorner, rectCornerTo, beginLineDrag/moveLineDrag, beginVertexDrag,
  setSkLength, placeSkLengths, showSkGhost, deleteSelectedLine / Vertex / Shape / Circle, circlePanel, the Edit
  tool's tap, panel and hints).
  - sscore (`sketch_edit.cpp`): `ss_sketch_rect_at`, `ss_sketch_set_length`, `ss_sketch_delete_point`,
    `ss_sketch_delete_loop`, and drags (`ss_sketch_drag_point` / `_line` / `_circle`, `_to`, `_cancel`, `_free`)
    that work from a copy of the sketch taken at the start, so nothing drifts. A rectangle corner resizes it (the
    opposite corner stays, the sides keep their directions, flips over when dragged across); a rectangle side
    slides along its normal and stops 0.001 mm short of the opposite side; any other point or line moves with the
    joined lines following; moves go in whole 0.1 mm (web snapDist); a dragged point or circle centre snaps like
    drawing does, to the sketch without the moving lines. Typed length: a rectangle stays one, another line keeps
    its start. Delete shape keeps sides shared with another region and the holes inside.
  - Editor: tool "Edit sketch". In every sketch tool (as in the web build) a press and drag on a point, line,
    circle centre or circle rim reshapes it, except while a shape is being drawn; in Line and Polyline a free line
    end still starts a new line. While dragging, the shape before stays faint (web 0x8fa7c8 at 0.45) and every side
    of the shape shows its length. In Edit sketch a tap selects a circle centre, a point, a line (orange band), a
    hole or a region; the selected line's length is underlined: tap it to type a length. Buttons: Delete point /
    line / circle / shape, "X, Y, radius" for a circle (web circlePanel), Deselect, Clear sketch. A second finger
    puts the sketch back as it was before the drag.
  - Differences from the web build: an empty tap in Edit sketch keeps the sketch and switches to Select (the web
    build closes the sketch, which it can undo; Undo comes in M6). Circles are exact, so a circle moves or resizes
    as one piece and Delete shape removes a circle only when the whole circle is on that outline. A line dragged
    onto its own end moves both ends together. A point dragged onto its neighbour drops the line between them.
  Host tests 66/66 (`logs/m5.6-host_tests.log`; 3 new: corner / side / typed length keep a rectangle; points and
  lines move with joined lines following and snapping; circles, delete point, delete shape). Release check OK
  (`logs/m5.6-release-check.log`), verify_state OK. Debug APK `dist/solidsketch-m5.6-2026-10-20.apk` 44,557,591
  bytes, `assets/index.html` identical to the reference. Release APK 29,419,836 bytes. **Not tested on the phone
  yet.**
- **Step 5.7 (sketch on a body face + offset plane + 2D button + Auto view turn), built 2026-10-26, not tested on
  the phone yet** (owner tests it together with 5.6). Follows web v27 (faceFrame, lineRegions, planeSnapExtras,
  opStart/opSketch, the 2D button, 'ss.autoTurn').
  - sscore (`sscore/src/face.cpp`, `sketch.cpp`, `regions.cpp`): `ss_mesh_ray_hit` (nearest triangle under a ray),
    `ss_mesh_flat_face` (the flat face a triangle lies in: joined coplanar triangles incl. thin slivers, the web
    faceFrame, outline counter-clockwise and holes clockwise, straight-on corners dropped; a face that runs smoothly
    into its neighbours is a curved surface and is refused), `ss_sketch_set_face` (face edges snap: endpoints,
    midpoints, crossings, on edge, and the face centre "Face centre"; lines across the face split it into regions,
    the face alone is no region, as web lineRegions), `ss_sketch_set_origin` (the world origin snaps only where it
    lies on the plane).
  - Editor: planes are now `SketchPlane` (12 doubles + name; principal, face or offset). With no plane, a tap on a
    flat body face sketches on it ("Sketching on a face of Extrusion N — tap Change plane to go back"); faces are
    tried before the plane cards; a curved face says "That face is curved · pick a flat face". In Select a tap on a
    face selects it (orange outline) with a panel: Sketch / Offset plane / Cancel. In Edit sketch a tap on another
    face sketches there. Auto on a face: an extrusion that goes into a body cuts it, otherwise it joins the face's
    body ("Added to Extrusion N"); New body / Add / Cut unchanged.
  - Offset plane (from the selected face, or "Offset plane" next to View / Change plane for the current plane):
    see-through cyan square (web 0x22d3ee at 0.25; 1.4 x the face's size, 10 mm for a plane), Distance slider
    -50..50 mm in 0.1 mm steps that moves it live, "Type offset (d)" (negative allowed, e.g. -143), Sketch (panel
    "Sketch plane: Offset plane (-143 mm)", toast "Sketching on the offset plane") and Cancel. The sketch before
    stays on screen as kept lines.
  - Round "2D" button (52 dp, right, above the panel) whenever a plane is set: ends a finished extrusion, turns the
    view straight at the plane, toast "2D view · <plane>". ⋮ menu: "Auto view turn: on/off" (saved, default on;
    toasts as in web). Off: picking a plane, face or offset plane leaves the view where it is.
  - View plane / 2D: a principal or offset plane seen from behind is looked at from the camera's side (web);
    the view frames the sketch, else the face; an offset plane with nothing drawn keeps the distance.
  Host tests 69/69 (`logs/m5.7-host_tests.log`; 3 new face tests). Debug build OK (`logs/m5.7-assembleDebug.log`),
  release check OK (`logs/m5.7-release-check.log`), verify_state OK. Debug APK `dist/solidsketch-m5.7-2026-10-26.apk`
  45,209,503 bytes. Banner "DEBUG – native editor (M5.7)".

- **M5.8 (2026-10-26, Linux cloud session):** owner additions in `docs/M5-PARITY.md` (what matches, ranked gaps,
  differences).
  - sscore `ss_sketch_level` (web x24Level): Horizontal / Vertical turns a line about its first end, same length,
    keeps the side, joined lines follow; a rectangle side the other way is refused (the rectangle stays one).
    Chips in a "Constraints:" row of the sketch panel; they act on the line selected in Edit sketch, or the line just
    drawn with Line. Auto H/V while drawing (6 %) was already there.
  - Cut preview colour (owner): sscore `ss_overlap_reach` (Manifold only) tells how far a long prism of the regions
    goes before it enters each body; worked out once per arrow drag on a worker (both sides). While dragging, the
    prism is red (0xe5484d) and drawn through the bodies when letting go will cut (Cut, or Auto going into a body),
    else in the colour of the body it joins (Add, Auto on a face) or of the next new body. Web v27 has no preview
    colour (it runs the booleans live, the hole itself shows).
  - Web keypad (xtKeypad) replaces the Android keyboard dialogs: LENGTH, WIDTH, HEIGHT, DIAMETER (also in Edit
    sketch), EXTRUSION (height label), HEIGHT (Extrude height button), OFFSET (Type offset). Keys 7-9 ±, 4-6 ✓, 1-3,
    . 0 C, green ✓; fifth row "x" on WIDTH/HEIGHT ("40 x 25"), "R" on DIAMETER ("R 10"). Keys 56 x 52 dp. The
    circle's X, Y, radius dialog still uses text fields (as the web circle panel).
  - A stylus always draws (web), whatever the Finger chip says.
  - Host tests 72/72 (`logs/host_m5.8.log`; 3 new: H/V, reach, test part plate with 5 holes + boss). Debug build OK
    (`logs/m5.8-assembleDebug.log`), release check OK (`logs/m5.8-verify_release_no_bypass.log`), verify_state OK.
    Debug APK `dist/solidsketch-m5.8-2026-10-26.apk` 44,953,823 bytes. Banner "DEBUG – native editor (M5.8)".
  - Cloud sessions: `scripts/setup_cloud_sdk.sh` installs the same SDK pieces into ~/android-sdk (JDK 21 there);
    `host_tests.sh` uses the system clang++ on Linux; the release check finds aapt2 on Linux too.

- **M5.8b (2026-10-26, owner's phone test of m5.8):** details and the web comparison in `docs/M5-PARITY.md`.
  - H/V swapped on an offset plane of a top face: a face's frame followed the web faceFrame (u = -Y on a top face)
    while the 2D view shows +X to the right; the web build has the same swap. `ss_mesh_flat_face` now gives
    u = the 2D view's right (Z x n, or +X / -X for a face looking straight up / down), v = n x u (up). Offset planes
    copy it. New host test checks H, V and a 30° angle on screen in `ss_camera_look_at_plane`'s view for Top/Front/Side,
    the 6 box faces, a 20° slope and 3 offset planes; with the old frame it fails ("top face ... -90.19 deg").
    **M7 note:** .ss files must carry each plane's u/v (the native face frame differs from the web build's).
  - H/V turn about the line's end joined to other lines (they stay); the line's own length never changes.
  - Angle label of the last Line (web angOverlay): "32.5°" by its start, tap → ANGLE keypad (unit °), the line keeps
    its start and length, joined lines follow (sscore `ss_sketch_set_angle`).
  - Offset panel: "Distance …" and "Type offset (…)" follow the slider live (the composable was skipped on recompose).
  - The whole Editor is laid out left to right on any phone language (an Arabic phone mirrored rows and the keypad).
  - Host tests 73/73 (`logs/host_m5.8b.log`), debug build OK (`logs/m5.8b-assembleDebug.log`), release check OK
    (`logs/m5.8b-verify_release_no_bypass.log`). APK `dist/solidsketch-m5.8b-2026-10-26.apk` 45,371,991 bytes, banner
    "DEBUG – native editor (M5.8b)".

- **M6.1 Undo / Redo (2026-10-27, Linux cloud session):** plan `docs/M6-PLAN.md` (owner decisions E1-E8).
  - sscore: meshes are reference counted (`ss_mesh_retain`, `ss_mesh_free` drops a holder, `ss_mesh_holders`;
    `mesh_handle.hpp`); `ss_sketch_clone` / `ss_sketch_assign` (version above both, regions redone) / `ss_sketch_same`.
  - `History.kt` (debug): web record / settleHistory / undo / redo. A step keeps the bodies (holding their meshes), a
    copy of the sketch (face edges and origin inside it), the plane, the kept sketches, the line chain's start; camera,
    selection and tool are not part of it. A step that changed nothing is dropped again. Limit 200 steps or ~300 MB of
    meshes only the history holds (700 bytes per triangle), oldest first, toast once (E1). No undo after closing (E2).
  - Steps: every sketch tap and drag stroke, reshape drags, Finish line / Undo line / Clear lines / Close profile /
    Undo point / Cancel, Delete point / line / circle / shape, Clear sketch, typed sizes (keypad), angle, Horizontal /
    Vertical, circle X / Y / radius, the extrusion (one step from the first grab or Extrude to Done), plane changes.
  - Undo / Redo buttons at the top left of the tool row (E8), greyed when there is nothing; toast "Undo · Extrude";
    three-finger swipe (mean of the fingers over 50 dp left = Undo, right = Redo, within 900 ms; web). Undo during an
    extrusion keeps it first, then goes back to before it (web: SESSION = null); refused while a boolean runs.
  - Extruder holds one reference per body it shows (`setBodies` takes the restored list); undo steps hold their own.
  - Host tests 74/74 (`logs/host_m6.1.log`), debug build OK (`logs/m6.1-assembleDebug.log`), release check OK
    (`logs/m6.1-verify_release_no_bypass.log`). APK `dist/solidsketch-m6.1-2026-10-27.apk` 45380623 bytes. Banner "M6.1".
- **Step 6.2 (picking and selection), built 2026-10-27, waiting for the owner's phone test:**
  - sscore `surfaces.cpp`: a port of the web v27 code: meshTopology (welded vertices, sliver triangles), smoothSurfaces
    (a face is a whole smooth surface; a sliver along an edge is no face and no edge; crumbs and scraps join), featureEdges
    + tangent boundaries (the lines drawn; replaces the 40-degree crease lines), surfaceInfo, surfCylinder (R of a round
    face), edgeChains (the edges picked), rayMesh, edgeAt (15 px, body box skip, hidden edges skipped),
    chainScreenDist, and sliceSurface's triangle-box search (`ss_mesh_face_tris_near`; v27 uses it to section faces
    for fillets, M8). Worked out once per mesh (cached on the `ss_mesh`, `std::call_once`), on the worker for new bodies.
  - Editor (Select, E3 as the web code): a sketch region in front of the bodies first; then an edge (beside a body
    15 dp; on a face 8 dp and under 30 % of the way to the face's other edges, web filTap); a tap on a body selects it
    and the face touched, on the selected body the face touched (curved: the web toast); empty space clears; a double
    tap (320 ms, 30 dp) selects the whole body, toast "Whole body selected". Selected body cyan (0x38bdf0 + glow),
    selected face blue 0x1ea7d8 with x-ray; press highlight after 150 ms rest (web HOVER 0xffc53d: face fill 36 % +
    outline, edge thick line; region 0xff9a2e; in the sketch tools a circle centre within 22 dp, a sketch line within 14 dp
    (circles as their 96-gon's sides, as the web build), a region; in Select also a sketch line). Status line pill under the tool row (web xtStatusText): "1 face · R ·
    Ø · mm²", "1 body · mm² · mm³", and "1 edge · length" (no web text for edges). Panels: flat face Sketch / Offset plane /
    Cancel (keeps the body), curved face Whole body / Deselect, body Zoom to / Delete ("Deleted … · Undo brings it
    back", one undo step), edge Deselect (Chamfer / Fillet: M8). ⋮ menu: Reset view (web m-reset).
  - Host tests 79/79 (`logs/host_m6.2.log`; a pick takes 2.1 ms on a body of over 20,000 triangles), debug build OK
    (`logs/m6.2-assembleDebug.log`), release check OK and extended to `SsFaces` (`logs/m6.2-release-check.log`).
    APK `dist/solidsketch-m6.2-2026-10-27.apk` 45500223 bytes (rebuilt with the sketch press highlights). Banner "M6.2".

- **Step 6.3 (Move / Rotate body), built 2026-10-28, phone test of 6.2 + 6.3 together (owner):**
  - sscore `transform.cpp`: `ss_mesh_transform` (a move exact; a turn in double as Manifold, entries within 1e-12 of
    0 / ±1 exact so quarter turns stay exact; a mirror faces outward; refused if not a closed solid),
    `ss_mat_rotation` / `ss_mat_apply` (web rotMat, applyMat). JNI `SsMove` (debug only, release check extended).
  - Editor: tool "Move/Rotate" after Select (web TOOLS). `Mover.kt` ports the web gizmo: arrows (L 66), arcs (R 38,
    0.24-1.2 rad, tips), white centre, plane squares (PQ 24), X red / Y green / Z blue, sized by web mvFit (shrinks for
    small bodies to 56 of 172 dp); handles reach 24 dp (48 dp touch rule; web 12-17 px). Drag: 0.1 mm steps, 1° and 15°
    near (snapAngle), a moved centre clicks onto round-edge centres of other bodies and sketch circle centres within 18 dp
    (orange dot); dashed axis line or big dashed ring with the blue swept band; value label 26 dp right of its anchor,
    tap it after a drag for the DISTANCE / ROTATION keypad. The drawn body follows by a matrix; on release the move is
    made on a worker (one undo step "Move / Rotate Extrusion N (copy)"). Copy ⧉ under the gizmo and in the panel (the
    original stays, a ghost moves; the copy "Copy N" is selected). Relocate dot 54 dp under the centre: drag it (circle
    centres 26 dp, corners / edge middles / flat face centres 20 dp, else the body under the finger); turns then go about
    it and it is carried by the move. Panel: body · whole body, Copy, Delete, Zoom to; "Type a value · axis:" X Y Z
    (default Z), Value (default 1), Move mm, Rotate °; the web note and hint. Tap: a body selects it whole; empty space
    clears and goes back to Select; picking a body leaves the sketch ("Close sketch" step).
  - Not in 6.3 (plan): a tap on the selected body again picking a face, and its moves (6.6); Translate (6.4); moving a
    sketch circle or the sketch (6.5).
  - Host tests 80/80 (`logs/host_m6.3.log`), debug build OK (`logs/m6.3-assembleDebug.log`), release check OK
    (`logs/m6.3-release-check.log`). APK `dist/solidsketch-m6.3-2026-10-28.apk` 45515831 bytes. Banner "M6.3".

- **Step 6.4 (Move in Select, Translate, Duplicate, Mirror), built 2026-10-28, phone test of 6.2 + 6.3 + 6.4 together:**
  - sscore `ss_mesh_snap_points` (web scaleSnapPoints: every edge point and piece middle, flat face centres, the box
    middle; each once); Body.snapPoints now uses it (Translate and the relocate dot of 6.3).
  - Select: a one-finger drag that starts on the selected body moves it across the grid at the height touched (web
    startDrag / moveBodyDrag / endBodyDrag; 0.5 mm steps with Grid snap on); the drawn body follows, the move is made
    on release (one step "Move Extrusion N").
  - Translate (body panel and Move/Rotate panel; web TR): tap the start point on the body (its snap points within 24 dp,
    else the surface), then the end point (any body's snap points, sketch points, the origin; else a surface); green
    dots, the end candidate yellow under a resting finger, a dashed line and its length; Done moves it exactly (step
    "Translate …", toast "Moved by d mm"), Copy keeps the original (a body "… copy N"), Cancel.
  - Mirror (step "Mirror"): a new body "Mirror N" mirrored across the YZ plane through the origin, toast "Mirrored across
    the green axis"; Duplicate (step "Duplicate"): a new body "Copy N" moved along X by its width + 1 mm; the new body
    is selected (web addBody).
  - Body panel (web order): Move/Rotate, Mirror, Duplicate, Translate, Zoom to, Delete (Move/Rotate opens the 6.3 tool).
  - Host tests 81/81 (`logs/host_m6.4.log`), debug build OK (`logs/m6.4-assembleDebug.log`), release check OK
    (`logs/m6.4-release-check.log`). APK `dist/solidsketch-m6.4-2026-10-28.apk` 45528759 bytes. Banner "M6.4".

- **Step 6.5 (Move / Rotate a sketch, kept sketches, owner fixes), built 2026-10-30, owner phone test passed 2026-10-30:**
  - Owner fix 1: the DISTANCE / ROTATION keypad opens with the current value and its sign ("-34°"); ± changes it; the
    typed value is used as it is (it was the size only, and the sign flipped).
  - Owner fix 2, the Mirror panel (body panel → Mirror): "Mirror <body>", chips X / Y / Z / Face / Line / Next to it,
    Keep original (on), Done, Cancel; cyan see-through plane and a see-through ghost of the result (35 % of the body's
    colour), both follow the choice at once. X / Y / Z: the planes through the origin across that axis (X first). Face:
    hint "Tap a flat face"; any body's flat face (also its own); a curved one: "That face is curved · pick a flat face".
    Line: hint "Tap a sketch line or a body edge"; a sketch line: plane through it, perpendicular to its sketch plane;
    an edge: plane through it, perpendicular to whichever of its two faces faces the camera more; the line drawn thick
    blue. Next to it: the side of the body's box facing the camera most; tapping it again steps through the six sides
    (most facing first). Done: one step "Mirror <body>", Keep original on: a new body "Mirror N", selected; off: the body
    replaced (same name); toast "Mirrored across X plane / Y plane / Z plane / face of <body> / line / its side"; the
    view zooms out to the box around both. Cancel: nothing changes. sscore ss_mat_mirror, ss_mirror_plane_line /
    _edge / _side; mirrors are faced outward and checked closed (ss_mesh_transform).
  - Details chosen (owner said: choose and list them): the plane square is 1.4 x the body's diagonal wide, centred on
    the plane point nearest the body's centre; Face and Line show no plane until something is tapped (Done then repeats
    the hint); Done is shown blue once a plane is set; Mirror closes on a tool change or Undo; the DISTANCE keypad keeps the sign
    too (a negative distance moves the other way).
  - Kept sketches are records now (plane, a frozen sketch copy, the drawn lines): each one lights up as a whole (warm
    yellow) on press in Select and a tap on one of its lines (14 dp) or inside one of its shapes (in front of the
    bodies) opens it again (one step "Select sketch"; the active sketch is kept in its place; a shape tapped is
    selected), web keptAt / keptRegionAt / activateKept.
  - Move / Rotate a sketch (web moveTargetBase 'sketch', applySketchMove): in Select tap inside a shape, then
    Move/Rotate: the gizmo stands on the selected shape's centre (else on everything drawn) with the sketch plane's axes;
    the arrows slide it along the plane or lift it, the arcs turn or tilt it; the value label opens the keypad; one step
    "Move sketch" / "Rotate sketch". The sketch's plane is carried ("Moved sketch plane"); leaving Move/Rotate or
    starting a drawing tool leaves it there as a kept sketch (web setTool), so it moves with its plane; tap inside it
    in Select to extrude it. No relocate dot or Copy for a sketch (web xtGizmoUi shows them for bodies only).
  - Move a sketch circle (web 'scircle', applyCircleMove): with Move/Rotate tap a circle (centre within 26 dp or inside
    it; the smallest; also a circle of a kept sketch, which opens it): "Circle selected — the gizmo moves it"; the centre
    and the X / Y arrows slide it across its plane (snaps to the other circles and the bodies' round edges), one step
    "Move circle". Lifting or turning a circle makes it a profile in the web build; the native Editor has no profiles
    yet, so those handles show "A sketch circle slides across its plane · drag the centre or an arrow".
  - A tap on the gizmo of a sketch or circle (without a drag) keeps it (a tap off the bodies would close the sketch).
  - Host tests 83/83 (`logs/host_m6.5.log`; new: "mirror: X, Y, Z, face, sketch line, body edge, next to it, keep
    original off", "move sketch: slide, lift, turn, tilt"), debug build OK (`logs/m6.5-assembleDebug.log`), release
    check OK (`logs/m6.5-release-check.log`). APK `dist/solidsketch-m6.5-2026-10-30.apk` 45553623 bytes. Banner "M6.5".

- **Step 6.5b (owner items), built 2026-10-30, owner phone test passed 2026-10-30:**
  - Sketch circle lifts, turns and tilts (native form of the web build's liftCircleToProfile): in Move/Rotate with a
    circle picked, the blue arrow, the planes with blue and the rings take the circle off its sketch plane. The circle
    becomes a sketch of its own (an exact circle, same centre and radius; the rest of the sketch stays on the old plane
    as a kept sketch), and the move carries its plane ("Moved sketch plane"). One undo step per drag ("Move circle" /
    "Rotate circle", the split included); the value label opens the keypad. The gizmo stays on the circle; sliding it
    again moves it across its new plane. Leaving Move/Rotate keeps it there as a kept sketch: tap it in Select (it is a
    real circle, so centre and quadrant snaps work once it is open), extrude it. A circle alone in its sketch is not
    split. A circle on a body face leaves the face (its edges no longer belong to the circle's sketch).
  - Movable mirror plane (owner): with X, Y, Z or Face (once a face is picked) a darker cyan arrow stands on the plane's
    centre (where the body's centre meets it), perpendicular to it, 66 dp long like the gizmo's. Drag the arrow (24 dp
    reach, starts after 3 dp) or the plane's square (starts after the touch slop; a turn of the view then starts
    outside the square) to move the plane along its normal; 0.1 mm steps; the ghost moves with it live (twice the
    distance). The label at the arrow tip shows the offset ("+12.5 mm", "-5 mm", "0 mm" on the plane itself); tap it
    for the DISTANCE keypad (± for the other side). Done mirrors across the moved plane; toast and hint "Mirrored
    across the X plane at +12.5 mm" (face: "the face of Extrusion 1 at +2 mm"; no "at" when the offset is 0). A new
    chip or a newly picked face sets the offset back to 0. Line and Next to it have no arrow (as asked).
  - Host tests 85/85 (`logs/host_m6.5b.log`; new: "mirror: X, Y, Z and a face with the plane moved", "move sketch: a
    circle lifted, turned and tilted on a plane of its own"), debug build OK (`logs/m6.5b-assembleDebug.log`), release
    check OK (`logs/m6.5b-release-check.log`). APK `dist/solidsketch-m6.5b-2026-10-30.apk` 45563751 bytes. Banner
    "M6.5b".

- **Step 6.6 (Move / Rotate a face and a hole), built 2026-10-30, waiting for the phone test:**
  - sscore `ss_mesh_move_face` (new `facemove.cpp`), ported from the web build v27 applyMove for a face, in its order:
    a flat face whose walls run straight along its normal is a plane (web movePlanarFace: its points slide onto the
    moved plane, wall points the plane passes above drop onto it; exact, no boolean; refused when it turns over 80°,
    dips past the walls' far end or turns a triangle over); a round hole is filled (web fillBore: the wall and a blind
    hole's floor go, each flat rim gets a cap; else a plug inside the hull) and cut again along its moved axis with the
    same facets (web cutBore: open ends run on through the body, a blind hole keeps its depth; refused when the hole
    left the body or cut it in two; moved into the outside wall it opens into a slot, as the web build does); an outer
    wall (a cylinder, a flat face with slanted walls) is moved as one surface and the body rebuilt from its bounding
    planes (web transformSurface, hollows put back); anything else moves only the face's points (web warpChecked,
    refused when a triangle collapses, turns over, folds or pierces: web warpIsValid). The moved face is found again
    (web findCylSurf / resolveSurf). SS_ERR_INVALID for a refusal.
  - Editor (web moveTargetBase, the face branch): with Move/Rotate, tap the selected body again: that face ("Face
    selected — the gizmo now moves just this face"; the same face again: "Whole body selected"); the face blue. Gizmo:
    a flat face: two axes along it and its normal, on its centre (a round flat face: on its circle's centre); a hole:
    arrows across and along its axis, its rings tilt it, sized 1.2 x its radius; other curved faces: world axes. While
    dragging, the real result is worked out on a worker from the body as it was (latest value wins) and drawn; an
    invalid one: "Operation failed because the resulting body wouldn't be valid" (once per 1.6 s), the last valid result
    stays. One undo step per drag ("Move face of Extrusion 1" / "Rotate face of …"). The value label opens the keypad.
    Panel: "Face of <body>" ("(curved)"), Whole body, Zoom to; typed value with axes Along / Across / Normal; no Copy,
    Translate, Delete for a face (web). Relocate dot for a face (its centre is a snap point too); no Copy button.
  - (6.6b ported both, see below.) Not ported in 6.6: the web build's hole lift (moving a hole along its own axis turns the flat rings
    round it into cone shoulders that follow it, Plasticity style: shoulderSetup / shoulderBuild / liftBore, about 25 KB
    of web code; here a through hole moved along its axis stays as it is, a blind one keeps its depth) and its smooth
    bending of non-straight neighbours (deformMesh, about 28 KB: here those faces fold into flat facets, web warpChecked).
  - Plan vs web: the plan's test said "a hole moved into the outside wall is refused"; the web build opens it into a
    slot, which 6.6 copies (owner: copy v27). A hole moved out of the body altogether is refused.
  - Host tests 87/87 (`logs/host_m6.6.log`; new: "move face: push, pull, turn a flat face; move a cylinder wall", "move
    face: a hole slid, tilted, into the outside wall, out of the body"), debug build OK (`logs/m6.6-assembleDebug.log`),
    release check OK (`logs/m6.6-release-check.log`). APK `dist/solidsketch-m6.6-2026-10-30.apk` 45640447 bytes.
    Banner "M6.6".

- **Step 6.6b (owner, 2026-11-03), built 2026-11-03, waiting for the phone test:**
  - Bug (owner's m6.6 phone test: a face slid along / across changed nothing, the gizmo slid off the body; once a frame
    showed and went back). Root cause, found before the fix: a flat face kept in its own plane (a slide or a twist) is
    declined by movePlanarFace ("same plane"), and the next step, transformSurface, rebuilds the body from its bounding
    planes, none of which moved, so it returned the same body with no error (the web v27 mesh engine takes the same
    path); the gizmo follows the drag, not the body. Fix: such a move goes to the stretch path (web deformWarp:
    deformMesh, else warpChecked), so the walls tilt and the result stays on release. On release an invalid value goes
    back to the last valid one, or to none (web endMoveDrag), so the body and the gizmo come back to the face; each
    live result now remembers the value it was made for. Host test "the top slid in its own plane, the walls tilt" (box
    40 x 25 x 7.9, top slid 3.7 mm along X: closed, volume kept, the top corner at x 43.7, the bottom one stays) failed
    before the fix and passes after.
  - Smooth bending (web deformMesh / deformWarp, ported line for line): the faces round a moved face bend instead of
    folding: a convex four-sided face becomes a ruled patch gridded at 3° per cell (4.5° while dragging), other flat
    faces are resampled and placed by mean-value interpolation of the moved outline, a curved surface bent before blends
    between its rims, the free points relax to a harmonic field; the same validity checks as a plain move. Coarser while
    the finger drags (ss_mesh_move_face_ex live, 3500 / 9000 triangles), full quality on release.
  - Hole lift (web liftBore with shoulderSetup / shoulderBuild / meshCrossesItself, ported): a round hole moved along its
    own axis turns the flat ring round each rim into a cone from the ring's outer edge to the moved rim (512 angles, a
    Bezier sweep; one row from a round edge); a blind hole's floor travels with it; refused when the rim would run out
    past the ring's outer edge or the mesh would cross itself. The result remembers the rings (on the mesh, web
    shoulderOrigin), so moving the hole again rebuilds the cone instead of stacking a second one; a whole-body move
    carries that along (web carryRigid). Slid sideways or turned after a lift, the hole is cut again (the cone stays).
  - Host tests 89/89 (`logs/host_m6.6b.log`; new: the slide test, the twist bending into patches, the hole lift / lift
    again / lift after a body move / blind hole lift), debug build OK (`logs/m6.6b-assembleDebug.log`), release check
    OK (`logs/m6.6b-release-check.log`). APK `dist/solidsketch-m6.6b-2026-11-03.apk` 45812191 bytes. Banner "M6.6b".
  - GitHub push refused on 2026-11-03 (403: "Claude doesn't have GitHub access to ssas1qasd-boop/solidsketch for your
    organization"); the commits are local until the owner reconnects GitHub.

- **Step 6.6c (owner, m6.6b phone test), built 2026-11-04, waiting for the phone test:**
  - Owner decision 1: a face selected in Select (a hole wall too) stays the Move/Rotate target when Move/Rotate is
    picked (the tool bar or the panel); nothing or the whole body selected: the whole body, as before. (Before, it
    silently became "whole body" and the drag moved the plate.)
  - Owner decision 2: the target face is drawn strong orange (x-ray through the body too) for as long as it is the target;
    the panel title is bold: "Moving: hole of Extrusion 1" / "Moving: face of Extrusion 1" / "Moving: whole body
    Extrusion 1" (orange for a face or hole).
  - Owner item 3 (the web build does not offset the gizmo from a hole: it sits on the hole's middle): taps win over the
    gizmo. A touch that starts on the gizmo's centre over the body becomes a drag only after the tap slop (16 dp, was 3
    dp), so a tap there picks the face under it (the hole wall); a tap (no drag) on the relocate dot is a tap on what lies
    under it.
  - Owner bug 4 (dark teeth along the plate's bottom edges after a lift), root cause found first: the swept ring's first
    row was zipped to the outer loop's 4 corners only, so slivers (area / longest side squared 7.5e-5) ran from each
    corner to the row; a sliver's plane is set by the far corner, its normal is far off its neighbours', the 40° shading
    rule keeps it apart and it is lit dark. Measured: the lifted body was closed, outward, no folds, no zero-area
    triangles, creases only at real edges; only the slivers were wrong. Fix: the outer loop's edges are split at the
    ring's own samples (the walls' triangles on those edges fanned across the new points, flat) so each sample joins
    its own point of the first row. Host test "a lifted hole's body is clean" (closed, every edge two triangles, none
    zero-area, no folds, thinnest triangle over 5e-4): fails before the fix (7.5e-5), passes after (9.2e-4).
  - Host tests 90/90 (`logs/host_m6.6c.log`), debug build OK (`logs/m6.6c-assembleDebug.log`), release check OK
    (`logs/m6.6c-release-check.log`). APK `dist/solidsketch-m6.6c-2026-11-04.apk` 45831503 bytes. Banner "M6.6c".

- **Step 6.6d (owner, m6.6c phone test: four bugs after a lift), built 2026-11-04, waiting for the phone test:**
  - Evidence first (host diagnostics, a body made as the app makes it: rectangle on Top extruded 3 mm, a R 0.75 circle
    on the top face cut 3 mm down). A primitive cylinder hole did not show the bugs; the app-made one did: after a 1.4 mm
    lift the hole wall had 1152 triangles (1024 its own + 128 from the rings), area 14.265, no cylinder fit, the moved
    face was not found again (-1); one side wall was not flat (a 0.00013 mm² triangle at the corner, 0.001 mm from it).
  - Root causes: (1) the crumb rule (a group under 1e-5 x diag² joins the biggest group it touches) joined small groups
    of ring triangles next to the rim to the hole wall across a 100° edge, so the wall no longer fitted a cylinder; with
    the moved face not found the app kept the old face number, which then pointed at another face (the zigzag selection,
    "R 0.447", "1 face · 0.001 mm²"). Proven by switching the crumb rule off: the hole became one face, R 0.75, area
    14.137 = 2 pi r h, found again. (2) the 6.6c split put a ring point 0.001 mm from the plate's corner: a sliver that
    joined the side wall (the strokes at the corner and the shading on the wall); the 6.6c fans from one corner were long
    slivers across the walls too.
  - Fix, as the web build's shoulderBuild / finishMesh: the hole wall (and a blind hole's floor) are runs of their own
    (Manifold original ids, web runIndex / runOriginalID), carried into the mesh (ss_mesh run, kept through whole-body
    moves); faces never join across runs (web canJoin, and here the crumb, scrap and sliver rules too) and a whole run is
    one face per connected piece (web WHOLE_RUNS). Ring points within a quarter of their spacing of a corner snap to it.
    A wall split by the rings is triangulated again as a whole (ear clipping, the best-shaped ear first: even strips).
    In the app, a face move whose face is not found again makes the whole body the target (never a stale face number).
  - Host test "an app-made hole lifted 1.4 mm": closed and outward; every edge two triangles; no zero-area, duplicate or
    crossing triangles (CGAL self-intersection test, host build only); the hole face is exactly the triangles on the
    cylinder (no zigzag), reads R 0.75 and area 2 pi r h, found again; the four side walls flat (7.9 x 3) with every
    corner shaded with the wall's own normal. Fails on the 6.6c code ("new face -1"), passes now.
  - The debug APK of 6.6c was 45.8 MB because Gradle's incremental packaging had left a 5.5 MB unused gap inside the zip
    (the files are the same); the 6.6d APK was packaged from scratch: 40,202,031 bytes.
  - Host tests 91/91 (`logs/host_m6.6d.log`), debug build OK (`logs/m6.6d-assembleDebug.log`), release check OK
    (`logs/m6.6d-release-check.log`). APK `dist/solidsketch-m6.6d-2026-11-04.apk`. Banner "M6.6d".

- **Step 6.6e (owner, m6.6d phone test: five items after a lift near an edge), built 2026-11-05, waiting for the phone test:**
  - Owner's new approach followed: a host diagnostic builds the owner's case as the app makes it (6 x 5 x 5 box from a
    sketched rectangle, a R 1.118 circle 0.38 mm from one wall cut through), lifts the hole 1.5 mm, lifts it again
    0.6 mm, undoes; after each step a per-face report (faces, triangles, area, volume; the hole's R, axis, one face) and
    renders with the app's normals and shading from four angles (`tools/diag/run_lift_case.sh`, software rasterizer
    `tools/diag/shade.py`). The images were looked at before and after the fix.
  - Item 1 (hole wall darker in its upper part, sawtooth edge) and item 5 (streaks on the side wall beside the
    shoulder): the display normals blended faces meeting at under 40 degrees. Next to the wall the shoulder rises at
    about 75 degrees, so it meets the side wall at about 14 degrees and the hole wall's rim at about 14 degrees too; the
    side wall's top corners and the rim's corners took the cone's normals, and round the rim the blend switched on and
    off from corner to corner (the sawtooth). Fix as the web build's rebuildShading (finishMesh): a corner's normal is
    the angle-weighted mean of its own face's triangles only, never across faces (ss_mesh_render_data with a crease
    angle; 0 still gives flat triangles).
  - Teeth at the outline's corners (and part of item 3): a swept ring's triangle at the rectangle's corner bent unlike
    both neighbours (rows 0.03 mm apart along the loop, 0.25 mm across) and became a face of its own (0.0023 mm²) with
    its own edges drawn: a spike. Each swept ring is now a run of its own and one face (web WHOLE_RUNS). After a lift
    the body has 7 faces: 4 flat walls, 2 rings, the hole.
  - Item 2 ("1 face · 22.05 mm²", no R, after release): the core finds the moved hole (R 1.118, area 35.12 = 2 pi r h);
    the app's status line read selFace, the face number from before the move, on the new body (another face). The
    selection now follows the moved face like the Move target.
  - Item 3 (Undo): Undo restores the very same body objects and meshes (History keeps the handles); the host test checks
    that the body before the lifts is byte-for-byte unchanged after them, and the original body is clean (7 faces, 144
    triangles, every face flat with its own normal). So Undo does not restore a different mesh and the body before the
    lift was not damaged; the teeth seen were drawing (the corner tooth above and the blended normals), now fixed.
  - Item 4 (volume down): checked. A through hole's two ends both move, so the top cone adds exactly what the bottom
    cone removes (same volume after 1.5 and after 2.1 mm). The whole drop is the hole made round: the app's sketch
    circle of R 1.118 has 32 sides (0.01 mm sagitta, step 5 rule); the lift puts the hole on the true circle (512
    points, web shoulderSetup toCircle), which is 0.025 mm² wider, x 5 mm = 0.125 mm³. The web build does the same, but
    its sketch circles have 96 sides, so there the drop is 9 times smaller. A blind hole's lift adds material (volume
    up; its floor moves with it). Owner decision needed (not changed): keep 32-sided sketch circles, or use 96 like the
    web build.
  - Host test "the owner's hole near an edge lifted 1.5 then 0.6 and undone": 7 faces each time; the moved face is the
    hole, R 1.118 at its new height, area 2 pi r h; every corner of a flat face shaded with the face's normal and every
    corner of the hole pointing at the axis; the cones cancel; a blind hole's lift raises the volume; undo gives the
    same mesh. Fails on the 6.6d code (9 faces, a 0.0023 mm² tooth), passes now.
  - Host tests 92/92 (`logs/host_m6.6e.log`), debug build OK (`logs/m6.6e-assembleDebug.log`), release check OK
    (`logs/m6.6e-release-check.log`). APK `dist/solidsketch-m6.6e-2026-11-05.apk` 40,237,439 bytes (packaged from
    scratch). Banner "M6.6e".

- **Step 6.6f (owner, m6.6e phone test: a dark band with a sawtooth lower edge just below the lifted rim, inside the
  hole, with or without a selection, from every angle), built 2026-11-05, waiting for the phone test:**
  - The core's mesh is clean (owner's case: 6 x 5 x 5.6 box, R 1.5 through hole, lifted 1.2 mm; hole area 52.694 ->
    52.778 mm² as on the phone): the hole wall's every facet and display normal points at the axis, nothing of the
    shoulder is inside the bore, the only edges on the bore are the two rims. The exact host render showed no band.
  - Cause, found with a host stand-in for the phone's drawing (`tools/diag/glsim.py`: the app's 45 degree camera,
    near = dist x 0.002, a quantized depth buffer, polygon offset (1, 1), no culling): the app asked for a 16-bit depth
    buffer (about 0.12 mm per depth step at 16 mm from the camera). Just below the rim, looking into the hole, the
    shoulder's underside (a back face) lies a hair behind the hole wall and won the depth test in a band whose lower
    edge follows the shoulder's triangles (the sawtooth); worst when the hole is near a wall (steep shoulder).
    Reproduced at 16 bits, gone at 24 bits, gone with back faces culled.
  - Fix as the web build: a 24-bit depth buffer (WebGL's default; the web build also has a logarithmic depth buffer),
    16 bits only if the phone has no 24-bit configuration; bodies drawn with their front faces only (web bodyMaterial:
    three.js FrontSide); ghosts, previews and face highlights stay two-sided (web DoubleSide). Mirrored bodies are
    re-wound in sscore (transform), so no body is lost to culling.
  - Host test "the owner's R 1.5 hole lifted 1.2 mm" (near a wall and centred): every triangle wound outward as its
    shading faces (what culling relies on), nothing of the shoulder inside the bore, the wall shaded round, area 2 pi r h.
    The phone's depth test cannot run in a host test; the before / after evidence is the glsim renders (sent to the owner).
  - Host tests 93/93 (`logs/host_m6.6f.log`), debug build OK (`logs/m6.6f-assembleDebug.log`), release check OK
    (`logs/m6.6f-release-check.log`). APK `dist/solidsketch-m6.6f-2026-11-05.apk` 40,246,943 bytes. Banner "M6.6f".

- **Step 6.7 Items list (decision E7), built 2026-11-05, owner phone test passed 2026-11-06:** as the web build v27 (`xtItems`,
  `x24ItemDel`, `xtSync`, `pick`, `keptAt`, `syncKept`, `activateKept`):
  - The ◫ button before Undo opens "◈ All Items" (✕ closes it): left, 104 dp from the top, up to 300 dp wide and 60 %
    of the height, scrolls. Rows: ✎ "Sketch plane 01 · n lines" for each kept sketch, then the active sketch if it has
    lines (a circle counts its 96 drawn sides, as the web build); ⬢ each body with "solid" (no materials or imprints
    in the native Editor yet). Each row: the eye (👁 shown / ⊘ hidden; a hidden row's name faded), 🗑 delete; 48 dp.
  - Eye: a body or kept sketch is replaced by a hidden / shown copy (not a step of its own, as the web build; undo
    steps keep the visibility they had). The active sketch's eye puts it away as a hidden kept sketch (one step "Hide
    sketch"). Hiding the selected body drops the selection.
  - Hidden bodies are not drawn and never picked (faces, edges, the double tap, the press highlight, Translate points);
    hidden kept sketches are not drawn and cannot be tapped (lines, shapes, circles).
  - Tap: a shown body's row selects it (whole body; Select comes on unless Select or Move/Rotate is on, status line);
    a shown kept sketch's row opens it again (one step "Select sketch"). Delete: a body (one step "Delete", toast "Body
    deleted"), a sketch (one step "Delete sketch", toast "Sketch deleted"). An extrusion being set up is kept first.
  - Empty list: "Nothing yet — sketch something or add a body."
  - Tests: the rules are pure Kotlin (`ItemsRules.kt`) with JVM unit tests (`app/src/testDebug`, JUnit 4, test only,
    EPL-1.0 in `docs/LICENSES.md`): hidden bodies never picked, the eye replaces only its own record, visibility kept
    through undo / redo as the web build, row labels. 4/4 (`bash scripts/gradlew.sh testDebugUnitTest`). Full host suite
    93/93 (`logs/host_m6.7.log`).
  - Debug build OK (`logs/m6.7-assembleDebug.log`), release check OK (`logs/m6.7-release-check.log`). APK
    `dist/solidsketch-m6.7-2026-11-05.apk` 40,263,327 bytes. Banner "M6.7".

- **Step 6.6g (owner, two m6.7 phone videos: Move/Rotate a face on a box and on a notched body), built 2026-11-06,
  waiting for the phone test.** Reproduced in host tests first (both fail on the m6.7 code), then fixed:
  - Video 2 (box, end face turned 81, -78, 65 degrees with the arcs): (1) after 81 degrees the face met a wall at 9
    degrees and the face grouping merged it into that wall (5 faces, "curved", a cylinder, area 106 instead of 91.1);
    every later move then worked on the wrong face (area 32.607, 22.362, folds). The moved face is now a run of its own
    (Manifold original ids, as the lifted hole's wall since 6.6d) and is found again by that run, exactly its own
    triangles; the body's earlier runs go on. (2) A face turned once no longer had its walls along its normal, so the
    next turn left the plane move (twisted walls, the saddle). The plane move now runs along the walls' own direction
    (the prism's), so every turn keeps the walls flat; the edge-on limit is cos < 0.15 against the walls.
  - Video 1 (notched Extrusion 2): the plane move's "dip" probe (web movePlanarFace) stepped 1 % toward the outline's
    centre; on a notched face that can land in a notch, outside the face, and the probe met nothing below: every tilt
    was refused or fell to the wrong method (notches gone, seams, "R 754.984 mm"). It now starts inside one of the
    face's own triangles. A tilt of 30 degrees gives 101.825 / cos 30 = 117.58 mm², 14 flat faces, the notches kept.
  - Validity: the plane move now runs the same check as every other move (owner rule 4); a triangle pressed flat onto
    the new plane is left out of it, and a sharp convex wedge (a face at 81 degrees meeting a wall at 9) is no longer
    read as a fold: a fold is a surface doubled back (the other triangle's far corner in front of the first).
  - Not reproduced on the host: the 0.1 / 3.8 / 7.89 mm slides refused in video 1. Tried the profile on Top, Front and
    Side, both extrusion directions, an extra point on an edge, notches cut by booleans, boolean slivers, live and on
    release, before and after the 17.1 mm pull: all accepted (before and after the fix). The two checks that could
    refuse them wrongly (the probe, the wedge-as-fold) are fixed; the phone test decides.
  - Host tests "a box's end face turned 81, -78 and 65 degrees …" and "the owner's stepped body …": both fail on the
    m6.7 code, pass now. Host 95/95 (`logs/host_m6.6g.log`), JVM unit tests 4/4, debug build OK
    (`logs/m6.6g-assembleDebug.log`), release check OK (`logs/m6.6g-release-check.log`). APK
    `dist/solidsketch-m6.6g-2026-11-06.apk` 40,311,687 bytes. Banner "M6.6g".

- **Step 6.6g, part 2: the twist (owner decision 2026-11-10, differs from the web build on purpose), built 2026-11-10:**
  - A flat face turned about its own normal (the face gizmo's third arc, or a typed rotation on it) twists the body as
    the 3ds Max Twist modifier: the axis is the face normal through the face centre; a point at distance d from the far
    end turns by Angle x d / L and keeps its distance from the axis (every cross-section the same shape, only turned);
    angles above 360 do not wrap; the same face turned again adds to the angle (360 then 360 = 720); a pull of the
    twisted face spreads the same angle over the new length (the body keeps its untwisted self, `TwistState`, and is
    twisted again from it; carried through whole-body moves, dropped by any other edit).
  - Rings: at most 5 degrees of turn each, at least 8 (while dragging at most 10); round the axis the body is cut about
    every 10 degrees of arc at its widest (20 while dragging), so the walls look smooth. Cut as slabs (each triangle
    clipped once per family of parallel planes; a first version cutting plane by plane made 790,538 triangles for a
    785 degree twist, the slabs make 23,644 in 0.12 s on the PC). Each face of the untwisted body is a run of its own,
    so a twisted wall stays one face however steep (6 faces for a box).
  - Refused only for a real self-intersection (a grid test of crossing triangles; corners within 1e-5 of the size count
    as the same point). The label while dragging and after typing: "785° · 2.18 turns · 1 turn / 810 mm" (the total;
    the drag's own part in brackets when the face was twisted before).
  - API: `ss_mesh_twist_face`, `ss_mesh_face_twist` (sscore.h); JNI `SsMove.twistFace`, `SsMove.faceTwist`.
  - Host test "twist: …": box 21.293 x 19.683 x 47.511 at 134 degrees (every point turned by 134 x h / L about the axis,
    distance kept, every section the same rectangle, volume within 0.2 % (the chord of 5 degree rings), corner helix
    35.5 degrees, not refused); box 190.639 x 175.779 x 1766.132 at 785 (2.18 turns, 1 turn / 810 mm, helix 45.2
    degrees); box 1 at 785 (1 turn / 21.8 mm, helix 76.6, 157 rings); 360 + 360 = the very same body as 720; box 1
    twisted 134 then pulled to twice the length (134 over the new length); rings at most 5 degrees each. The 6.6b and
    6.6g tests' turns about the normal now expect the twist (volume kept, area kept, a 175 degree twist no longer
    refused). Host 96/96 (`logs/host_m6.6g.log`), JVM 4/4, debug build OK, release check OK. APK
    `dist/solidsketch-m6.6g-2026-11-10.apk` 40,408,263 bytes.
- **Step 6.6g done: owner phone test of m6.6g passed 2026-11-10 (approved).** Box 3 x 3.6 mm (face 10.8 mm²), end face
  turned about its normal: smooth twist with no hourglass at -146° (0.41 turns); -728°, -968°, -1506° and -2496° (6.93
  turns) all accepted, never refused; the label shows angle · turns · pitch ("-968° · 2.69 turns · 1 turn / 6.77 mm"),
  pitch x turns matches the body length every time; the face area stays 10.8 mm². A body twisted -2077° (5.77 turns,
  1 turn / 5.69 mm) kept its twist after release (volume 1,006.304 → 1,002.894 mm³). Pushing the twisted end face in
  spreads the twist over the shorter length (the ridges got closer). **Milestone 6 done.**
  - Open checks, not phone-tested yet (owner: record, do not block on them): Undo of a twist; tilt 45° with flat walls
    and tilt over 80° refused; the stepped body (slide 0.1 mm accepted, tilt 30° area about 117.6 mm² with the notches
    kept, no R / Ø); 360° then 360° = 720°.
  - The owner's two checks from this test are done with step 7.1 (see "Step 7.1" below).

- **Step 7.1 done: owner check of m7.1 passed 2026-11-10 (approved):** crankshaft.ss reads as 1 closed body, 1,112.579 cm³ (0.002 % off), 350 x 100 x 110 mm, 952 slivers cleaned, 1 kept sketch; the twisted-face case matches section x (L - d) (724.85 / 550.00 mm³), the total angle is kept, the label shows the applied distance. Built 2026-11-10:
  - The owner's m6.6g check 1 (the twist lost 0.3 %: is it only the chord error, within the host tests' tolerance?):
    **no, it was outside it.** The rings' chord alone loses (1 - cos 5°) / 3 = 0.127 %; the rest came from each wall
    cell (a warped quad one ring high) being split on a diagonal chosen before the turn: turned one way every cell
    bulged out, turned the other way every cell caved in. The owner's box 3 x 3.6 at -2077 lost 0.339 % (host test
    tolerance 0.2 %; the host tests only had positive angles, +0.04 to +0.08 %). Fixed (`flip_wall_diagonals`): each
    cell takes the diagonal whose middle is closer to the true twisted wall; now +0.06 to +0.10 % both ways, the
    owner's box +0.091 % (1006.304 → about 1007.22 mm³). Table in `tests/models/README.md`.
  - The owner's m6.6g check 2 (after pushing the twisted end face in, the volume did not follow the shown distance:
    "9.2 mm" with 796.547 mm³, "14.9 mm" with 569.395 mm³): **the core was right, the label was not.** Owner's
    correction 2026-11-10: the -2077 video's body was about 5.86 x 5.23 x 32.83 (not the 3 x 3.6 box). Rebuilt on the
    PC: twisted -2077, 1,007.06 mm³ (+0.089 %); pushed in 9.2: 724.85 mm³ (section x (L - d) 724.21); 14.9: 550.00
    mm³ (549.52); -2077 kept, the face at exactly L - d. The phone's 796.5 and 569.4 are pushes of 6.84 and 14.25 mm:
    the result on screen was behind the label. (The 3 x 3.6 box pushed 9.2, then 14.9 more, is right too.)
    But a result for the -2077 body takes 0.3 s live and 1.4 s on release on the PC (several seconds on a phone), and
    meanwhile the label followed the finger while the body and the status-line volume were still the last result,
    made for an earlier value. Now a face move's label (and the hint) shows the value of the result on screen
    (`MoveRules.applied`; the finger's value only for an "invalid" one). JVM tests `MoveRulesTest` 2/2. Host test:
    the twisted end pushed in by 9.2, then 14.9 more, and by 14.9: volume = section area x (L - d), every point turned
    by -2077 x h / (L - d), the angle kept, the face moved by exactly d.
  - Step 7.1 itself (owner's answers 1, 2, 9): `ss_mesh_encode` (a body as the .ss file's `vp` / `tv`: welded points,
    full doubles, render order), `ss_mesh_decode` (web `C.deserialize`: Manifold from the mesh, then the web clean,
    simplify at max(1e-9, 2e-6 x diagonal), kept if a volume stays; refused with SS_ERR_INVALID if not a closed solid),
    `ss_stl_binary` (web `stlBinary`; header "SolidSketch Android binary STL"; every body given, hidden ones too),
    `ss_obj_text` (web `objText`; "# SolidSketch Android"; shortest exact numbers). New file `sscore/src/encode.cpp`.
    No JNI and nothing on screen yet (7.2 / 7.4 use them).
  - Host test "files: …": box, the owner's holed box, that hole lifted 1.5 mm (the web clean takes 578 of 38,920 sliver
    triangles away: volume 7e-9 apart; faces 9 instead of 7 because a file keeps no face runs, as the web build; the
    hole still one round face R 1.118), the holed box mirrored, float32 points as a web file, a seam scrap cleaned (14 →
    12 triangles), an open mesh and a bad corner refused, STL and OBJ checked byte by byte. Golden file 3
    (`crankshaft.ss`, received 2026-11-10 as crankshaft-2.ss, now `tests/models/crankshaft.ss`, 3,052,236 bytes,
    gzipped, saved by "SolidSketch Web" 2026-10-23): 1 body (Extrusion 1, 129,785 points, 259,606 triangles), 1 kept
    sketch (6 lines), no profiles or paths; read back a **closed solid, 1,112.579 cm³** (the file's own mesh 1,112.579
    cm³; the clean took 952 sliver triangles away, volume 3e-10 apart; 0.002 % from the owner's 1112.6), **350 x 100
    x 110 mm** (99.9985), 144 faces. The test reads it with the host's zlib on Linux (test-only, `docs/LICENSES.md`).
  - Host test "twist: …" also rebuilds the owner's -2077 body (5.86 x 5.23 x 32.83, pushed in 9.2 and 14.9).
  - Host 98/98 (`logs/host_m7.1b.log`, with the crankshaft and the owner's -2077 body), JVM 6/6 (`logs/m7.1-unit.log`), debug build OK (`logs/m7.1-assembleDebug.log`),
    release check OK (`logs/m7.1-release-check.log`). APK `dist/solidsketch-m7.1-2026-11-10.apk` 40,512,439 bytes
    (+104 KB; the first build was 47.3 MB with 7 MB of dead space from incremental packaging, repackaged clean). Banner
    "M7.1".

- **Step 7.2 done: owner phone test of m7.2 passed 2026-11-12 (approved).** Save: the name dialog (default model,
  .ss) → Android's save picker → "Saved model (1).ss · 1 KB", "Saved model5.ss · 1 KB". Open: the picker → "Opened
  model (1).ss · 1 body", the view fits the body. Web → phone: crankshaft-2.ss (web v27) "Opening crankshaft-2.ss…"
  then "Opened crankshaft-2.ss · 1 body", the whole crankshaft shown. Round trip: a box with a cylinder sketched on its
  top face and extruded, saved, deleted in All Items ("Nothing yet"), opened: the same numbers, 235.812 mm² and 194.96
  mm³ before and after.
  - Open checks, not phone-tested yet (owner: record, do not block): a part with a hole and a kept sketch; Undo of
    Open; opening a non-.ss file ("This is not a SolidSketch file"); phone → web on the PC (answer 6: the web build
    opens and uses a kept face sketch written with bodyId + loops, no faceId).
  - Built 2026-11-10:
  - ⋮ menu, first two items as the web build: "Open model (.ss)…" and "Save model as .ss…". Save: an extrusion being
    set up is kept first; nothing there: "Nothing to save yet"; the "Save model" dialog (file name, default the last
    name or "model", ".ss" added, `\ / : * ? " < > |` become "-", web ssBase); then Android's save picker (answer 7);
    written on a worker; toast "Saved model.ss · 12 KB". Open: Android's open picker (any file; no "Open with", answer
    7c); read, unpacked and the bodies rebuilt on a worker (sscore: Manifold, then the web clean); the whole model
    replaced in one undo step "Open <file>" (bodies, the sketch and its plane, the kept sketches, the selection
    cleared), the view fitted to the bodies; toast "Opened model.ss · 3 bodies" (+ "(1 could not be rebuilt)", + "· 2
    profiles kept for the web build (not shown here)", answer 5); errors "Could not open <file>: This is not a
    SolidSketch file" / "… saved by a newer SolidSketch — update the app to open it".
  - The document (`SsDoc.kt`, Kotlin, Android's org.json + java.util.zip, answer 1): the web header (format
    'solidsketch', version 1, app "SolidSketch Android" (answer 10), unit mm, name, savedAt) and doc (v, nextId,
    colorIdx, sketchLines, sketchPlane only off a face, paths, nextPathId, profiles, nextProfileId, bodies { id, name,
    color, hidden, shape { vp, tv } }, kept { plane, hidden, lines }), gzipped; plain JSON opens too. Full doubles
    (answer 2). A circle is written as its 96 lines plus a native-only field (`android`: the line count, the lines'
    shapes, the exact circles), which the web build ignores; read back while the 96 lines are still there, the circle
    is exact again, otherwise (a web sketch, or a circle the web build changed) every line is a line of its own
    (answer 3). The active sketch on a face is written as one more kept sketch on that face plane (answer 4). A kept
    face plane carries bodyId and loops, no faceId (answer 6). Everything this app does not use is kept with the model
    as it was and written back: profiles, paths, any other doc field, a body's or kept sketch's other keys, a plane's
    other keys such as a web face plane's faceId (answer 5); it is part of the undo steps (undoing Open takes it back
    too). A face plane from the web build has no name: it is called "Face of <body>". Stored u / v are used as they
    are, never worked out again.
  - Items list: a sketch row counts lines and circles apart ("4 lines · 1 circle", answer 3).
  - JNI `SsFile` (points, triangles, body) over `ss_mesh_encode` / `ss_mesh_decode` (debug builds only;
    `scripts/verify_release_no_bypass.sh` checks its symbols too). `org.json:json` 20240303 test-only (Public Domain,
    `docs/LICENSES.md`).
  - JVM tests `SsDocTest` 8/8: a native model written and read back equal (bodies, ids, names, colours, hidden,
    nextId, colorIdx, the active sketch with its exact circle and its plane, kept sketches with face / offset planes,
    u / v exact, hidden flags); the file as the web build reads it (96 lines per circle, key "top", bodyId + loops
    without faceId, empty paths / profiles as the web writes them); the face sketch as a kept sketch; a circle changed
    by the web build comes back as lines; unknown parts written back untouched; plain JSON opens, the web errors; file
    names as ssBase; **the web build's crankshaft.ss: 1 body (129,785 points, 259,606 triangles), 1 kept sketch of 6
    lines, read in 0.8 s and written again in 1.3 s on the PC, the same body and kept sketch after a write and read**.
    ItemsRules 4/4 (circle count), MoveRules 2/2: 14/14 (`logs/m7.2-assembleDebug.log`).
  - Not checked here: that the web build opens a file this app wrote and uses a kept face sketch written with bodyId
    + loops and no faceId (answer 6). The web build cannot run in this session (license gate; the DEV copy is never
    used): that is the owner's PC check in the m7.2 phone test.
  - Host 98/98 (`logs/host_m7.2.log`), debug build OK, release check OK (`logs/m7.2-release-check.log`). APK
    `dist/solidsketch-m7.2-2026-11-10.apk` 40,534,415 bytes. Banner "M7.2".

- **Step 7.3 done: owner phone test of m7.3 passed 2026-11-12 (approved).** A box built, the app closed from Recents
  ("Close all") and opened again: "Restored 1 body from your last session", the box back, Undo empty after the
  restart. ⋮ Clear all emptied the model with "Cleared — Undo brings it back"; Undo brought the box back ("Undo ·
  Clear all") and Redo became active. Clear all (with an extrusion being set up), the app closed from Recents and
  opened again: the editor opened empty, no "Restored".
  - Open check, not phone-tested yet (owner: record, do not block): a face sketch and a kept sketch restored after a
    restart.
  - Built 2026-11-12:
  - Autosave (web save; `Autosave.kt`): the full .ss document, gzipped, kept sketches too (8a), in the app's own
    storage (`files/autosave.ss`), no size limit (8c). Written after the same changes as the web build (8b): a change
    of the bodies (extrude, booleans, delete, Open, Clear all, the end of a move or a face move, Mirror, Translate, a
    body hidden or shown in the Items list) or of what an opened file brought, and after every Undo / Redo; sketch
    lines alone go with the next of these; never while a drag, an extrusion or a worker is still going. On a worker;
    to `autosave.ss.part` first, then put in place, so a stopped write leaves the last good copy; a failed write is
    ignored. Leaving the Editor never saves (it empties the model).
  - Restore (web load, once at start): read and the bodies rebuilt on a worker, put in place without an undo step (the
    history starts empty, E2); toast "Restored 2 bodies from your last session" (" and 1 profile" with profiles); a copy
    that cannot be read is ignored; if a model was started meanwhile, it stays.
  - "Clear all" (8d), the ⋮ menu's last item as in the web build: the bodies and the sketch go in one step "Clear all",
    toast "Cleared — Undo brings it back"; nothing there: nothing happens (web). As the web build, the kept sketches
    (and profiles, paths) stay, and a plane on a face of a body that is gone is dropped.
  - JVM tests `AutosaveTest` 5/5: the stored copy back as it was (bodies, kept sketch with its exact circle, the active
    sketch, counters, profiles), gzipped, no part file left; a stopped write and a bad copy do no harm; no size limit (a
    body of 200,000 points); the restore message as the web build; when it saves (bodies changed, hidden, deleted, a
    file opened, Undo / Redo; not for sketch lines alone, not while busy, not before the restore). All JVM 19/19.
  - Host 98/98 (`logs/host_m7.3.log`), debug build OK (`logs/m7.3-assembleDebug.log`), release check OK
    (`logs/m7.3-release-check.log`). APK `dist/solidsketch-m7.3-2026-11-12.apk` 40,550,799 bytes. Banner "M7.3".

- **Step 7.4 built 2026-11-12 (Export STL + OBJ zip, `docs/M7-PLAN.md` with the owner's answers 7 and 9), waiting for
  the owner's phone test:**
  - ⋮ "Export STL + OBJ (zip)" after Save, as the web menu (its Import / Paste DXF are milestone 9). No bodies: "Nothing
    to export yet". Otherwise Android's save picker for "solidsketch-model.zip" (answer 7a); made and written on a
    worker; toast "Saved solidsketch-model.zip (STL + OBJ inside)" (the name the picker gave).
  - The zip (web zipStore, byte for byte; `ZipStore.kt`): files stored, not compressed, version 20, date 1980-01-01,
    CRC-32, central directory. Inside: `model.stl`, binary, every body in one file, hidden ones too, header
    "SolidSketch Android binary STL" (answer 9; sscore `ss_stl_binary`, step 7.1), and `model.obj` ("# SolidSketch
    Android", `o body_1` …, `v` / `f` lines; `ss_obj_text`). Units mm, as drawn. JNI `SsFile.stl` / `SsFile.obj`.
  - Tests: JVM `ZipStoreTest` 2/2 (read back by Java's own zip reader: names, stored, sizes, CRC, contents; the header
    bytes as the web build's), all JVM 21/21; host test "files: the exported STL of a box and of a two-body model holds
    the bodies' volume" (the volume worked out from the STL's float corners equals the bodies' to 1e-5; the triangle
    count), host 99/99 (`logs/host_m7.4.log`). Debug build OK (`logs/m7.4-assembleDebug.log`), release check OK
    (`logs/m7.4-release-check.log`). APK `dist/solidsketch-m7.4-2026-11-12.apk` 40,586,567 bytes. Banner "M7.4".

- **Step 6.6h Bend built 2026-11-12 (owner decision 2026-11-12, `docs/M6-PLAN.md`), waiting for the owner's phone test:**
  - sscore `ss_mesh_bend_frame` (the extrusion direction: every face across or along it, the longest such, else the
    box's longest axis; the neutral axis through the section's middle from the body's start; up = nearest world Z; the
    half thickness on four sides) and `ss_mesh_bend` (the map: before the start unchanged; in the arc a point turns by
    (t - start) / R round the centre at its own distance R - y; after it the free leg goes on straight at the angle;
    slab cut into rings of at most 3 degrees (6 live), each face of the body a run of its own so a bent wall stays one
    face; R not over the bent part's half thickness refused with "invalid · R < half thickness"; the angle stopped at
    (length - start) / R; only a real self-intersection refused). JNI `SsMove.bendFrame`, `SsMove.bend`.
  - The app copies the concept: the "Bend" chip after Duplicate; panel "Bending: <body>" (orange), fields Start / R /
    Angle (taken on the keyboard's Done), Bend up / down / left / right, Apply / Cancel, the concept's note and hint;
    handles on the body as the concept (grey see-through clamp, purple see-through start plane, orange centre dot and
    bend axis, dashed purple R, purple angle arc to the green knob, dashed grey straight body, purple double arrow under
    the body); tags "Bend centre", "R 3.0 mm", "start 7.0 mm", "90° · arc 4.71 mm" (red "invalid · R < half thickness");
    status line "Bend 90° · R 3.0 · arc 4.71 · length 16.0 mm" or "Operation refused · R must be over 1.0 mm"; the live
    result drawn in place of the body (red while refused), made on a worker; Apply: the final result (3 degree rings),
    one undo step "Bend", "Bend applied · Undo takes it back". The concept's starting values on any body: start at 7/16
    of the length, R three times the half thickness, 90 degrees (the owner's 2 x 2 x 16 bar: 7, 3, 90). The handles are
    a fixed size on screen (finger-sized), where the concept sizes them with its bar.
  - Host test "bend: …" (bar 2 x 2 x 16, start 7, R 3, 90: arc 4.71, leg 4.29, the free end face exactly 90 and at the
    end of the leg, volume 63.991 of 64 (the 3 degree chord), 6 faces, no crossing, the arc's middle section 2 x 2; R 0.6
    refused; 400 asked stops at 171.89 = (16 - 7) / 3 rad; down mirrors up; a 4 x 4 x 20 tube with a R 1 hole bent at 7
    round R 5: volume kept, the hole on its 64-sided polygon in the arc's middle section). JVM `BendRulesTest` 5/5 (the
    concept's start values and texts, the refusal with its 0.05 mm, the angle stop and 180, the drags, the sides' own
    thickness). Host 100/100 (`logs/host_m6.6h.log`), JVM 26/26 (`logs/m6.6h-unit.log`), release check OK
    (`logs/m6.6h-release-check.log`). APK `dist/solidsketch-m6.6h-2026-11-12.apk` 40,644,663 bytes. Banner "M6.6h".
  - Owner's check of m6.6h (2026-11-12): Bend works on Extrusion 4 (section 5.4 x 9, length 103 mm): angle, R and
    position follow the handles and the typed fields; the length stays 103.0; "Max angle here 133°: the free part is
    used up" at the limit. One UI fix: the panel was too tall (about half the screen; the body small, labels overlapping
    at the top). Now compact: the title with ? / Apply / Cancel on one row; the three fields (48 dp, label and unit
    inside) and the sides Up / Down / Left / Right in one scrolling row; the note on one line (tap it or ? for the full
    note and the handles' help). About 150 dp instead of about 330.
- **Steps 6.6h and 7.4 done: owner phone test of the combined m7.4 + Bend APK passed 2026-11-12 (approved).** Bend: a
  hook-shaped bend on Extrusion 3 applied (494.959 mm², 289.765 mm³); on Extrusion 4 (5.4 x 9, 103 mm) the handles,
  typed fields, length kept and the max-angle stop worked; the compact panel leaves the body most of the screen.
  Export: ⋮ Export STL + OBJ (zip) saved solidsketch-model with model.stl and model.obj; model.stl in Fast STL Viewer
  (892 faces): the same bent shape, smooth, box 2 x 16.18 x 27.1 mm (2 = the bar's thickness: units right).
  - Fix for 7.5 (owner): the Bend labels overlap ("Bend centre" hidden under "R 65.3 mm"); keep them apart.
  - Open checks, not phone-tested yet (owner: record, do not block): a hidden body included in the export; "Nothing
    to export yet" with no bodies.
- **One APK for 6.6h and 7.4 (owner, 2026-11-12):** the branch already had 6.6h on top of 7.4 (9f54b2f after ee7c849),
  so nothing to rebase; the panel fix added, banner "M7.4 + Bend". Host 100/100 (`logs/host_m7.4b.log`), JVM 26/26
  (`logs/m7.4b-assembleDebug.log`), release check OK (`logs/m7.4b-release-check.log`). APK
  `dist/solidsketch-m7.4-bend-2026-11-12.apk` 40,644,663 bytes.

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
- **Owner, 2026-12-04 (do only AFTER Phase 1 is finished, the spot check done and the Phase 1 report sent):** drop
  FllumaOne. Zero-to-CAD: take about 15,000 to end with 10,000 that convert and build, balanced by operation (at least
  500 each with revolve, loft, sweep, shell, fillet/chamfer, patterns, holes/threads; the rest extrude); hold out
  1,000 as an exam, never trained on. NIST: exam only. Everything else of the owner's earlier message on these sources
  stays. That earlier message is NOT in this session's history: ask the owner for it in the Phase 1 report. Before use:
  check each source's license (docs/LICENSES.md; ask if unclear).
- **Owner, 2026-12-04 (DeepCAD / factory):** no extrude limit (crowded drawings go over more sheets); no skip for
  size: a model over 10 m or tiny is scaled uniformly to about 200 mm (app keeps MAX_MM = 10000); skip only when the
  model's own data is inconsistent (box vs steps). Every skip and every scaled model (factor) is logged in
  `docs/ai/SPOT-CHECK.md`. Done: `AiDeepCad.TINY_MM` = 5 mm, also scaled when an extrude is under 0.1 mm.
- **Owner, 2026-12-04 (AI plan work, replaces CLAUDE.md's "stop after three attempts"):** never stop on a problem; keep
  going until it is solved. Each new attempt uses a different approach (log what was tried and why it failed; never repeat
  a fix). Anything that truly needs the owner (key, licence, payment) goes in the report while all other work continues.
  Phase 1 spot check: 10 random samples per family built in the app on the emulator from their PDFs through the chat,
  compared with the host build; a difference is fixed in the code and re-checked on a new sample. After every later
  phase: spot check 3 per family. Errors found and fixed: `docs/ai/SPOT-CHECK.md`.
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

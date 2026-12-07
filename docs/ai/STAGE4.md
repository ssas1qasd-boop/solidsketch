# Stage 4 preparation (branch `stage4-prep`, 2026-12-06)

What has to be ready before stage 4 trains. Stage 4's final shape is decided after stage 3's results (section 5).
Source: the review `docs/reports/training-pipeline-review.md` (findings #1-#26, recommendations R1-R15).
Nothing on this branch has run on Kaggle or the GPU. Only the unit tests in `tools/train/tests/` were run. CPU-only runs on this branch: `train-evalsets`, `train-stage4-data` (section 2 and 4b).
The live pipeline (`ai-agents-skills`, `docs/ai/PIPELINE.md`) is not touched.

## 1. Merge order (hand to the worker)

| Commit | What | When to merge into `ai-agents-skills` |
|---|---|---|
| **`3937fc6`** | **App prompt format for GRPO (owner decision 06:21)**: `app_format.py`. Old dataset rows are split back into [system, user] exactly. `grpo.py` prompts, held-out set and eval use the system turn as `AiService.kt` sends it. `test_app_format`: a converted row renders byte-identical to the app's prompt (Gemma 4 template pinned) | **Before stage 3 starts**, after `55333a5` and `1396e5a` (same `train-stage3-smoke` run) |
| `e17c26e`, `9946400` | App prompt format in `train.py`, `mix.py`, `build.py`, `stage2_mix`, `stage4_mix`, `calib.py`, `score_export.py`, `npu_vs_cpu.py`, `tables.py` | **Only after stage 2's export (PIPELINE step 4) is done**. `score_export.py` now asks with a system message, so a stage 2 export scored this way would be compared with a stage 2 eval made in the old format. `train.py`'s `train_sig` changes, so a stage 2 resume would stop |
| `55333a5` | GRPO rewards: `{}`, empty answers and `null` score 0. The format reward needs a non-empty object with the right answer's top-level keys. Refs score 0 when the right answer names parts and this one names none (#9) | **Before stage 3 starts** (step 6 smoke and step 7) |
| `1396e5a` | GRPO kernel: checkpoints every 20 steps, `plan=train-stage3-resume` (`stage3_resume.sh`, `stage3_ckpt.py`), `done` only when every step ran, `MAX_NEW` = the eval's 256, pinned packages + `versions.json` check on resume (#10, #11, #12, #15, #20) | **Before stage 3 starts**. Run `train-stage3-smoke` with it first: the pins (trl 1.19.0, transformers 5.26.0) have not run on Kaggle yet |
| `c7a243f` | Google's vision bundle from commit `2e12bfd8` with a sha256 check (#17) | Before the next NPU build (steps 5 and 8). Safe at any time |
| `b76d155` | Export gate on 100 held-out turns, with margins that grow with n (#7). Also: quiet `add_vision` output no longer stops `export.sh` under pipefail, and the NPU export test runs offline | Owner decides: it makes the step 4/5/8 gate stricter. The pipefail fix alone is safe at any time |
| `21445f4` | `export/npu_vs_cpu.py`: NPU vs CPU accuracy on the same turns (#2) | Any time (new file) |
| `3d620fc`, `a0701c8`, `39b01e1` | Frozen dev/test sets, freeze gates, `plan=train-evalsets`, CS-4L60 exam gate in stage2.sh (#5, #6, #21, #22) | Any time. With no `manifest.json` the gates refuse nothing |
| `e5830b1` | Per-stage per-kind tables (`score.py`, `score_sets.sh`, `score_pull.sh`, `tables.py`). `train.py`/`push.sh` can score on the whole dev set (`EVALSETS_DS`, empty by default = no change) | After stage 2 ends (it touches `train.py`) |
| `b8526b5` | Reserved eval samples (factory 230+, DeepCAD after the chat test, a quarter of Zero-to-CAD by sha256) are never trained, even before the manifest exists | Any time |
| `b8459ec`, `4817874` | `stage4_mix.py` + `stage4/config.json` + `plan=train-stage4-data` (private dataset `solidsketch-ai-train-s4`) | Any time (new files and a new mode) |
| `200f7c0` | Stage 4 how-to (owner decision (a)): `guide_questions.py`, about 150 NEW user-guide questions (English + Egyptian Arabic) with the factory's system and answer; never crankshaft exam / eval-split / held-out / frozen / already-trained prompts; `stage4_data.sh` adds them to the how-to quota. `test_guide_questions` 16/16 | Stage 4 only (data builder on this branch); no live-branch pick needed. Merge with `b8459ec`/`4817874` if stage 4 data is ever built from `ai-agents-skills` |
| **`1c5cdb8`** | **(owner decision (a): report all 150 AND the clean 132 side by side)** Clean held-out subset: `frozen.held_out_clean()` (the held-out turns never in a training file, 132 of 150 if try 1's 18 leaks hold), `evalsets/clean.py <manifest> <eval.json>...` scores base/trained on all 150 and on the clean ones. `test_clean_subset` 8/8 | **Now, before step 4's report** (new file + 2 small functions; needs `4902edf`'s manifest). Every stage report from now on: `python3 tools/train/evalsets/clean.py tools/train/evalsets/manifest.json <eval.json>...` beside the 150 (stage 1's 127/150 and stage 2's score again on the clean 132) |
| `262dc70`, `0358232` | `leak_gate.py --known-leaks` (only `evalsets.sh`, on the old training files: the documented held-out leaks pass, every other frozen row still stops it); manifest printed in the run log. `test_evalsets` 29/29 | With `3d620fc`/`a0701c8` (any time). Without it `plan=train-evalsets` fails at its last gate |
| `4902edf` | `tools/train/evalsets/manifest.json` (frozen dev/test, held_out_clean 132) | Any time after `3d620fc`, `a0701c8`, `262dc70`. From then on `run.sh`, `stage2.sh`, `mix.py`, `calib.py` refuse the frozen samples (a stage 2 resume is not affected: it does not rebuild data) |
| **`1aa9e3a`** | **Review item #5 (owner-approved): Zero-to-CAD scored on its own column.** 100 frozen Zero-to-CAD turns (dev rows 150-249, `z2c_eval` in the manifest, sig 9cbcd5d). `train.py` (base once + trained) and `grpo.py` (start + after) write `eval.json` → `z2c`; `push.sh` / `stage3.sh` attach `solidsketch-evalsets`; `compare.py` rows `factory 150` + `Zero-to-CAD 100`. `test_z2c_eval` 17/17 | **After step 4 (with/after `e17c26e` + `9946400`: the block sits after train.py's APP_FORMAT block) and before step 7 (stage 3 full).** Needs the evalsets commits first: `3d620fc`, `a0701c8`, `b8526b5`, `1c5cdb8`, `262dc70`, `0358232`, `4902edf`. Cost: about 100 extra greedy answers at the start and at the end of each run |
| `fd05c9b` | `stage4_mix.py`: the spill goes round again when the last spill source (howto) is short (run 47607568524 gave 2,650 rows, not 2,800). `test_stage4_mix` 23/23 | With `b8459ec` (any time) |
| `84fc3a8` | `train.py` pinned packages | **Only after stage 2 is done**. A `train-resume` session must not change libraries mid-run |

## 2. Eval items (owner's list), status

- [x] a) dev = the 150 held-out turns (exactly `train.py`'s pick, same order) + about 150 Zero-to-CAD turns from samples never trained. Code: `tools/train/evalsets/build.py`. Test: `test_evalsets.py`.
- [x] b) frozen test of about 200 turns: 80 factory turns (samples 230-259, built only for this set), 70 Zero-to-CAD turns (never trained, the other hash bucket than dev), and 10 fix turns of each new mistake kind. None of these samples are in training, the 150, the 240 chat test or calibration.
- [x] c) freeze: `manifest.json` (ids + sha256, no prompt text). The gate `evalsets/frozen.py` is used by `mix.py`, `stage2_mix.py`, `calib.py` (also `--scan`), `scripts/spot_pick.py` and `evalsets/leak_gate.py` (called in `run.sh` and `stage2.sh`).
- [x] d) the 240 chat test is drawn from samples disjoint from dev and test. `build.py` fails when they overlap, and `spot_pick.py` skips frozen samples.
- [x] e) export gate on 100 turns (`SS_EXPORT_N`, default 100).
- [x] f) per-kind tables for base and stages 1-4 on the same sets: `plan=train-score-sets` (`-test` for the final report) and then `plan=train-pull-scores` give `scores.md`.
- [x] **`plan=train-evalsets`** DONE: try 3 = run 47618196475 (commit 0358232) succeeded; dataset `solidsketch-evalsets` ready; manifest committed as `tools/train/evalsets/manifest.json` (`4902edf`). dev 300 (150 held-out + 150 Zero-to-CAD), test 200 (80 factory, 70 Zero-to-CAD, 10 per new kind), no problems. Every builder now refuses 406 samples / 499 prompts. (Try 1 47607261373 stopped on the 18 leaks; try 2 47616144323 cancelled, it would have failed at the last gate: fix `262dc70`.)
  - The 18 leaked held-out turns: 9 task turns whose exact prompt is in `solidsketch-ai-train` / `-v2` (stage 1) and some also in `-z2c`; 9 turns whose sample (other turns of the same drawing) is in `-z2c` only = stage 2's 25 % stage 1 replay. So stage 1's 127/150 is inflated only by identical task prompts; stage 2's score also by seen drawings. Report both on the clean 132.
- [x] Clean held-out subset (`1c5cdb8`): the held-out turns never in a training file (`held_out_clean` in the manifest; from `held_out_leak` for older manifests). Every stage reports its score on all 150 AND on the clean subset: `python3 tools/train/evalsets/clean.py tools/train/evalsets/manifest.json eval-*.json`. `tables.py` shows the same split on the dev set ("factory, never in training").
- [ ] Create dataset `solidsketch-lora-g-final` (stage 3 adapter + `stage2_adapter`) when stage 3 ends, so `score_sets.sh` includes stage 3.
- [ ] Run `plan=train-score-sets` when no GPU kernel of ours runs (the script waits by itself).

## 3. Review findings -> tasks

| # | Finding | Task | Status |
|---|---|---|---|
| 1 | System prompt inside the user turn in training, `systemInstruction` in the app | **DECIDED (owner 2026-12-06 06:21): the app's format.** `3937fc6` (GRPO), `e17c26e` (the rest). `test_app_format` 18/18 | [x]. Still open: one check on the emulator that the `.litertlm`'s transpiled template renders the same bytes (the test uses the Hugging Face template it came from) |
| 2 | NPU build: no accuracy measure | `export/npu_vs_cpu.py` done. Still needed: phone answers (debug screen or plan that dumps answers of the dev set on the S25) | [~] script done, phone dump open |
| 3 | Calibration 32 rows, user-only, 16 decode steps | R9: 128-256 rows, full conversations, longer decode. Measure with `npu_vs_cpu.py` | [ ] |
| 4 | QAIRT / `ai-edge-litert` unpinned vs app QAIRT 2.52 | R3: pin `ai-edge-litert[npu-sdk]` to the version matching the app, write it in `.npu.json` | [ ] (worker's area; PIPELINE step 3 is on it) |
| 5 | Eval has no Zero-to-CAD | dev set (item a) + `EVALSETS_DS` in train.py; own Zero-to-CAD 100 column in train.py / grpo.py / compare.py (`1aa9e3a`) | [x] sets built (run 47618196475), column ready |
| 6 | No clean test set | test set (item b) + freeze (item c) | [x] code, run pending |
| 7 | Export gate on 20 turns | 100 turns (item e) | [x] |
| 8 | Reward = text match, not geometry | R6: reward that replays the map in host JNI and checks volume/box | [ ] stage 4 candidate (section 5) |
| 9 | `{}` sure 1.0 | `55333a5` | [x] |
| 10 | MAX_NEW 192 < 256 | `1396e5a` | [x] |
| 11 | No GRPO checkpoints, `done = steps > 0` | `1396e5a` | [x] |
| 12 | GRPO step math / `seen` | `1396e5a` (`prompts_per_step`) | [x] |
| 13 | `beta=0`, no howto | Set beta 0.02-0.04 or watch howto on dev | [ ] decide after stage 3 |
| 14 | NUM_GEN 4 | 8 if memory allows | [ ] decide after stage 3 |
| 15 | warmup float vs version | pinned transformers 5.26 (float = ratio) | [x] |
| 16 | fp16 GradScaler unlogged | R11: log scale and skipped steps, stop after 3 NaN | [ ] |
| 17 | Vision bundle unpinned, no image test | `c7a243f` pin. Image smoke test still open | [~] |
| 18 | App sends images, training is text-only | Decide whether the agent should send a picture | [ ] owner |
| 19 | App sampler ≠ greedy eval | R12: greedy for map lines, or eval with the app sampler | [ ] owner |
| 20 | Unpinned training packages | `1396e5a`, `84fc3a8` | [x] |
| 21 | stage2.sh without CS-4L60 gate | `39b01e1` | [x] |
| 22 | Replay filtered against the wrong eval | Frozen gate in `stage2_mix.py` (`3d620fc`) | [x] |
| 23 | `full[:MAXLEN]` cuts answers | R15: drop rows longer than MAXLEN instead | [ ] |
| 24 | bf16 merge vs fp16 training merge | Measure: score the exported CPU file on dev (100-turn gate) | [~] gate done |
| 25 | Agents multi-turn vs single-turn training | Add multi-turn agent turns if agents matter in stage 4 | [ ] decide after stage 3 |
| 26 | Licence rows missing | R14: rows for litert-torch, ai-edge-quantizer, ai-edge-litert npu-sdk (QAIRT), litert-lm, Google's vision bundle, Zero-to-CAD in training | [ ] |

## 4. Stage 4 runbook (once the shape is decided)
1. `plan=train-evalsets` has run and `manifest.json` is committed. Every builder now refuses the frozen samples.
2. Stage 4 data: build it with `mix.py` / `stage2_mix.py`. `leak_gate.py` must print OK.
3. Kernel: `EVALSETS_DS=solidsketch-evalsets` in `push.sh`, so it is scored on the whole dev set per domain.
4. After training: CPU export with the 100-turn gate, then the NPU build and `npu_vs_cpu.py` (phone answers).
5. `plan=train-score-sets-test` once, for the final report table (base, stage 1-4, dev + test). Test numbers are never used to choose anything.

## 4b. Stage 4 notes (owner, 2026-12-06 06:13)
Candidate kinds of training examples for stage 4:
- (a) more rows of the kinds stage 3 scores weakest on. The per-kind tables decide (`tables.py`). At base, fix was 0/10.
- (b) rows in the app's real prompt format (system prompt separate). **Approved by the owner 2026-12-06 06:21 and done**: every builder writes [system, user, assistant], and the old rows of stages 1-3 are converted on load.
- (c) vision rows (a picture of a sketch or part -> CAD steps). The model has vision but was never trained on pictures.
- (d) multi-turn conversations (ask -> do -> the user edits -> go on from the built model).
- (e) user-guide questions about the app (only 1 in the eval today).
- (f) 20-25 % replay of stages 1-2 against forgetting.
- The frozen test set never enters training.
- Total stage 4 mix: at most 2,800 rows. Builder: `tools/train/stage4_mix.py`, quotas in `tools/train/stage4/config.json`. Data on the runner: `plan=train-stage4-data`, which writes the private dataset `solidsketch-ai-train-s4`.

### Stage 4 mix: what is ready and what waits for stage 3
- Ready: `tools/train/stage4_mix.py` (test 21/21). Quotas in `tools/train/stage4/config.json` add up to 2,800:
  - replay 616 (22 %)
  - weak kinds 300
  - reward-filtered 200
  - emulator successes 150
  - how-to 150
  - new mistake kinds 250
  - factory new 434
  - Zero-to-CAD new 700
  - multi-turn 0
  - vision 0
- "New" means the row and the prompt are not in stages 1-2's training rows (stage 3's GRPO prompts are a subset of those).
- Every source passes the gates: frozen sets, reserved samples, the 150 held-out turns, the chat test (only emulator successes may use it) and the exams.
- A source with too few rows gives the rest of its quota to Zero-to-CAD new, then factory new, then new mistake kinds, then how-to.
- `grpo_pool.jsonl` holds 600 new prompts that are not in the SFT rows, for an optional stage 4 GRPO pass.
- `plan=train-stage4-data` run `47607568524` (commit 4817874): **success**, dataset `solidsketch-ai-train-s4` uploaded, but it is NOT the build to train on:
  - 2,650 rows, not 2,800: no new how-to turns (pool 0) and the howto quota was lost in the spill (fixed `fd05c9b`).
  - Old prompt format (system prompt inside the user turn): it ran before `3937fc6`/`e17c26e`.
  - No frozen manifest yet, so the frozen gate refused nothing. Held-out 150 (9,938 rows), chat test (7,873) and reserved eval samples (186,442: factory 230+, DeepCAD after the chat test, the reserved quarter of Zero-to-CAD) were refused, so by construction no dev/test sample is in it; 0 exam rows were seen. `leak_gate`: OK.
  - Rows: replay 616, new_kinds 250, factory_new 434, z2c_new 1,350; GRPO pool 600.
  - Rebuild = run **47628518096** (commit 4902edf): **success**, `solidsketch-ai-train-s4` new version ready. 2,800 rows in the app format: replay 616, new_kinds 250, factory_new 434, z2c_new 1,500 (spill); GRPO pool 600. Gates refused: frozen eval sets 31,856, held-out 150 4,996, chat test 7,873, reserved 159,529; 0 exam rows seen; `leak_gate` with the manifest: 0 frozen in train.jsonl and grpo_pool.jsonl. This is the build to train on until stage 3's inputs exist; run again then.
  - How-to (e): the factory's wordings were all in stages 1-2 (0 new rows). Owner chose (a): `guide_questions.py` (`200f7c0`) writes new wordings. Rebuild with them = run **47640138479** (commit 200f7c0): **success**, `solidsketch-ai-train-s4` new version ready. 150 new questions for 108 sections (8 eval-split sections skipped, no crankshaft exam section). Mix 2,800: replay 616, howto 150 (+10 replayed), new_kinds 250, factory_new 434, z2c_new 1,350; frozen gate on, leak gate 0 frozen. This is the stage 4 build until stage 3's inputs exist.
- **Waits for stage 3** (then run `plan=train-stage4-data` again):
  - `tools/train/stage4/weak_kinds.json`: the weakest kinds from the dev table.
  - `S4_REWARD_FILTERED`: a jsonl of stage 3 answers (`messages` + `gold` + `got`). This needs a GPU pass that samples stage 3's answers; `stage4_mix.py` keeps only the ones that score 3.0 again.
  - `S4_EMULATOR_OK`: a jsonl of stage 3's correct emulator chat answers (`sample` + `messages` + `ok`).
  - Until then their quotas go to the other sources.
- **Needs code before its quota can be above 0:**
  - multi-turn (d): `train.py` loss on every assistant turn, and multi-turn rows.
  - vision (c): picture rows from `drawing.pdf` and image input in `train.py`.
  - system role (b): decided and done (`system_role: true`).
- Note: rows from the chat test samples (emulator successes) make those samples "trained". The next chat test must use new samples, and `spot_pick.py` skips frozen samples.


## 4c. Stage 4 after the stage 2 tests (owner 2026-12-07)
- Total 3,200 (owner ~02:15): new source `stage2_lessons` 400 (rest to new_kinds, then factory_new); every other quota unchanged.
- stage2_lessons split (owner ~05:00, option b): fix 200 / ask 60 / typo 20 / typed-request command rows 120 (`stage4/lessons.json`), all on NEW look-alike samples (factory 1000+, `frozen.LESSONS_FROM`; command rows `AiCommandRowsTest`, the app's agent prompt checked against a recording model, every gold call through `AiAgent.validate`).
- No leaks (owner, top priority): `evalsets/neardup.py` (sample id, drawing id, normalized text, 70 % specific-number 5-grams) against held-out, dev 300 (incl. z2c_eval 100), test 200, chat-test turns, the 6 guide-preview questions (`evalsets/seen_in_tests.jsonl`), exam skills; every build prints a leak report and fails unless the final check is 0 overlaps. Run 47721328671: 275 rows refused that older gates let through.
- emulator_ok (owner ~03:20, option c): NEW look-alike chat samples (factory 2000+, `emulator_ok_samples.py`, `emulator_ok_rows.py`); placeholder until stage 3.
- weak_kinds.json: families l_bracket, bushing, stepped_shaft (stage 2 chat test).
- Builds: 47705052957 (weak families), 47721328671 (near-dup gate, 3,200), 47746512361 (lessons + command rows).

## 5. Decide after stage 3 results
- System prompt placement (#1): **closed** (2026-12-06 06:21). The app's format is used from stage 3 (GRPO) on. Stage 2 was trained in the old format, so stage 3's first eval shows how much the format change costs.
- What stage 4 trains: more Zero-to-CAD rows, weak kinds from the dev table (plate, l_bracket, bolt_nut subtract order), or a second GRPO round with the geometry reward (#8).
- GRPO knobs if GRPO again: beta (#13), NUM_GEN (#14), share of fix prompts, howto in the eval.
- Sampler in the app (#19) and pictures to the model (#18).
- Calibration size and a QAT pass, if `npu_vs_cpu.py` shows a real loss.
- Which numbers decide: dev only, with Wilson intervals (`tables.py`). A difference inside the intervals is not a result.

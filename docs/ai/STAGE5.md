# Stage 5: team mode training (agent 4, owner 2026-12-07 ~02:10 and ~03:15 Cairo) — APPROVED by the owner 2026-12-07; trains only after stage 4 is complete

Branch `stage5` (from `chat-agents`). Nothing is built or trained before the owner approves this mix.

## 1. Conclusions from the real-model team runs (stage 2 CPU model `solidsketch-model-final` on the emulator)

Runs: 47704880997, 47719623858, 47723303681 (plan `spot-chat-team`, `docs/ai/IN-APP-AGENTS.md`).

| Turn type | Result | What the model did |
|---|---|---|
| Exact steps (dictionary: extrude, copy, box ...) with the model loaded | PASS 3 of 3 runs | no model turn needed; 2 checked undo steps, 3 bodies |
| Worker: typed part request, English ("make a flange 80 mm diameter 10 mm thick with 4 holes of 8 mm on a 60 mm circle") | FAIL 4 of 4 | first answer is a claim, "Made a 80 mm ... flange", with NO tool call (also after 2 "nothing is built yet" nudges in the same conversation); on a retry it builds, but adds a d60 h38 hub (80 x 80 x 48 instead of 80 x 80 x 10) |
| Same request in the NORMAL chat (no team, control) | FAIL | the same false claim, shown with a green tick and 0 bodies (honesty bug in the normal chat; reported) |
| Worker: Egyptian Arabic request | FAIL 2 of 2 | "cannot: no base body provided", "I need a base sketch", or a call written as answer text ("box 80 10 60", "createBox 80 10 1000000 0 0 0") |
| Retry after a reviewer reason ("changed nothing", "the part is 80 x 80 x 48; the step asks for 80 x 80 x 10") | weak | after "changed nothing" it built once (English); after the size reason it went back to the text claim |
| Liaison plan JSON (one-sentence request) | FAIL | run 2: invalid JSON (calls as strings, wrong keys); run 3: valid JSON but one vague step ("Sketch the profile ... circle and rectangle"), no tool call |
| Model reviewer ({"ok":...}) | unreliable | "missing parts" without a concrete reason; replaced by a code size check where the step names a size |
| Status / "فين وصلنا", controls, skill save / expand | PASS | templates in code (no model turn); the skill expanded holes=6 correctly, the worker then failed as above |
| Timing (runner CPU) | — | first turn of a conversation 29-40 s, later turns 3-10 s, plan 14 s |

So stage 2 fails on the team's model turns because of three habits, the same in the normal chat: (1) it claims a result without a tool call; (2) typed (non-drawing) part requests are not mapped to the right tools at the stated size; (3) Arabic tool turns and planner JSON are weak. The flange successes so far are on the drawing (PDF / map) path.

## 2. Architecture (owner ~03:15 Cairo)

- **Coordinator** = the big model (Gemma 4 E2B, NPU on the phone): all tools, talks to the user (Egyptian Arabic / English), splits and dispatches, judges the workers' results. The **code reviewer** (body count, closed solids, volume, size) stays beside it and has the last word on geometry.
- **Workers** = ONE small model, 4 workers, trained on the SAME tools and tool-call examples as the coordinator (converted to the small model's chat format, identical tool definitions). They get tool-language tasks from the coordinator ("createCylinder d 80 h 10, then holeCircle n 4 d 8 pcd 60 on it"), never the user's Arabic.
- Measured on the emulator, both ways: (a) one engine copy with 4 sessions, if LiteRT-LM serves them in parallel; (b) 4 engine copies. Report RAM (PSS), tokens/s, time to first token and true parallelism (4 sessions at once vs one after another) for each.
- Candidates, head to head: **FunctionGemma 270M** and **Gemma 3 1B**. The winner ships after the owner sees the table.

## 3. Proposed stage 5 mix for the coordinator (Gemma 4 E2B, on top of stage 4)

App prompt format (system turn, as AiService sends it), EN : Egyptian Arabic = 50 : 50 for every new source.

| Source | Rows | What |
|---|---|---|
| (i) `emulator_passed` | up to 300 | real-model successes on the emulator of stages 2, 3, 4: chat test successes OUTSIDE the chat test / dev / test ids, team runs that passed, agent 3's fixes runs (only turns whose geometry check passed) |
| (ii) `team_worker` | 450 | typed part requests to tool calls at the stated size, the call ALWAYS before the answer (flange, disc, plate, bracket, bushing, shaft, tube ...; NEW sizes and words, never eval drawings) |
| (ii) `team_retry` | 200 | a reviewer reason in the turn (size mismatch with numbers, nothing built, not closed, wrong count) followed by the corrected calls |
| (ii) `team_nudge` | 100 | an answer before any call, then "Tool error: nothing is built yet", then the first tool call (honesty: never claim a result without calls) |
| (ii) `team_plan` | 250 | liaison turns: request to `{"steps":[...]}` with real tool calls / copy, 2-6 steps, in the user's language |
| (ii) `team_dispatch` | 150 | coordinator to worker: a user step rewritten as a tool-language task (for the worker architecture) |
| (ii) `team_judge` | 150 | coordinator judging a worker result: bodies before / after + the task, then `{"ok":true}` or `{"ok":false,"why":"<concrete numbers>"}` |
| (ii) `team_skill` | 100 | a saved skill's expanded steps (parameters filled in) as worker turns |
| (iii) `stage4_weak` | 300 | stage 4's weakest kinds once its results exist (placeholder; spills to team_worker) |
| (iv) `replay` | 550 | 22 % replay of stages 1-4 training rows against forgetting |
| **Total** | **2,550** | hard cap; a short source spills to team_worker |

Status / "where are we" turns: 0 rows (they are code templates, no model turn).

Training: LoRA on top of the merged stage 4 weights, r 16, alpha 32, dropout 0.05, lr 1e-4 (half of stages 1-2), 2 epochs, max length 2,048, bf16, the same kernel family as stages 1-2 (T4 x2, model split if needed). Kaggle time: about 4.5-5.5 h (stage 2: ~6 h for 2,800 rows). Submitted only after stage 4 is complete and when `kaggle kernels list --mine` shows no running GPU kernel; noted in PIPELINE.md first.

## 4. Worker model study (FunctionGemma 270M vs Gemma 3 1B)

1. Baseline, untrained, on the frozen worker test set (below), through the same tool definitions.
2. Train both on Kaggle with the same data: the tool rows of stages 1-4 plus `team_dispatch` tasks, converted to each model's chat format (FunctionGemma: its function-declaration format; Gemma 3: its chat template), identical tool definitions. One GPU kernel at a time, coordinated with the operator.
3. Emulator with real models: pass rate per command (extrude / sketchExtrude, copy, loft, fillet, hole, holeCircle, pattern, revolve, sweep, boolean), tokens/s, RAM, and the coordinator's judging accuracy on their results.
4. Table to the owner before the winner is wired in. Open: LiteRT-LM (`.litertlm`) builds of both for CPU (emulator) and the NPU (phone); if one has no NPU path, that is in the table.

## 5. Eval plan (frozen, never trained, under the leak rule)

- **Team test set**: 120 requests (60 EN, 60 Egyptian Arabic): 40 typed parts with sizes, 30 multi-step with "then", 20 one-sentence planner cases, 15 retry-after-reason, 15 skill runs. Manifest committed (`tools/train/evalsets/` style, frozen.py); NEW drawings / sizes, none from the factory samples used in stages 1-4.
- **Worker test set**: 200 tool-language tasks, 20 per command, frozen the same way.
- Metrics on the emulator, real model: step pass rate (code check), whole-request pass rate, false-claim rate (answer without calls), turns per step, Arabic vs English, time per step; plus the 150 held-out / clean 132 / Zero-to-CAD 100 columns of earlier stages (no forgetting).
- Leak rule (owner ~02:20): exact gates + near-duplicate check (sample id, normalized prompt, n-gram overlap) against ALL eval sets (held-out 150, dev 300, test 200, chat test 240, z2c_eval 100, tested guide questions, crankshaft exam, and the two new frozen sets); the build prints the report and FAILS unless the overlap is 0. Reuses agent 3's `stage4_mix.py` / `evalsets/neardup.py` / `leak_gate.py` / frozen manifest (branch stage4-prep).

## 6. Licences (to add to docs/LICENSES.md when used)

| Model | Terms | Note |
|---|---|---|
| Gemma 4 E2B (coordinator, already used) | Apache-2.0 (as recorded) | unchanged |
| FunctionGemma 270M (`google/functiongemma-270m-it`) | Gemma Terms of Use + Gemma Prohibited Use Policy | not OSI open source: use restrictions passed on to users, notice required; meant to be fine-tuned; text only, 32K context |
| Gemma 3 1B (`google/gemma-3-1b-it`) | Gemma Terms of Use + Prohibited Use Policy | same terms as above |

Owner decision needed: shipping a model under the Gemma Terms of Use (not Apache-2.0) inside the paid app.

## 7. Decisions for the owner

1. Approve the mix (rows per source, 2,550 total) or change counts.
2. Approve the LoRA setup and about 5 h of Kaggle GPU after stage 4.
3. Approve the worker study (2 extra Kaggle trainings, small: about 1 h each on T4) and the Gemma Terms of Use question.

## 8. Prep status (no Kaggle GPU used)

| Item | Where | State |
|---|---|---|
| Frozen team test set (120: 40 parts, 30 then, 20 planner, 15 retry, 15 skill; 60 EN / 60 AR) and worker test set (200: 10 commands x 20) | `tools/train/stage5/specs.py test`, manifest `stage5_manifest.json` | done; train and test sizes from separate grids; tests `test_stage5_specs.py` |
| Team rows from the app's own AiTeam (worker, retry, nudge with the wrong turn at weight 0, plan, judge, skill) | `AiTeamRowsTest` (always-on sample + `fullBuild`) | done; Result texts are the app's; every learned worker line in the app grammar |
| Mix + leak gate (all eval sets, frozen team/worker sets, emulator team cases, stage 1-4 manifest; final overlap 0 or fail) | `tools/train/stage5/stage5_mix.py`, `config.json`, `tools/train/stage5_data.sh` | done; tests `test_stage5_mix.py`; full build waits for stage 4 (replay rows, weak kinds) |
| Multi-turn loss (learned assistant turns only) | `tools/train/stage5/multiturn.py` | done with tests; to be copied into the stage 5 kernel before training |
| team_dispatch rows (coordinator -> worker task) | — | placeholder: needs the dispatch prompt of the worker architecture; its quota spills to team_worker until then |
| emulator_passed rows (stages 2-4 real-model successes) | input file | collector to write from the emulator turn logs once stage 3/4 runs exist |
| Worker baseline (untrained, CPU) | `worker_bench.py`, emulator plan `spot-chat-worker`, run 47735561036 | FunctionGemma 270M done (below); Gemma 3 1B blocked: gated on HF, needs a token |

### Worker baseline, untrained (run 47735561036, runner CPU, LiteRT-LM 0.20.1, 4 vCPU shared with the emulator)

| Model | Export | Mode | Pass | ms / task | RSS 1 engine | (a) 1 engine, 4 conversations at once | (b) 4 engines |
|---|---|---|---|---|---|---|---|
| FunctionGemma 270M | soniqo int8 CPU, 283 MB, 1,024-token window | each tool's own definition + app grammar | 40 / 200 (fillet 20/20, revolve 12/20, hole 8/20, the other 7 commands 0) | 2,046 | 559 MB | x1.11 (one engine serves them one at a time), 1,097 MB | x1.26 (CPU-bound on 4 shared vCPU), 1,907 MB |
| FunctionGemma 270M | same | no grammar | 0 / 50 (its own `<start_function_call>` format, garbled keys) | 3,652 | 558 MB | x1.16 | x1.28 |
| FunctionGemma 270M | same | full tool list (2,817 tokens) | does not fit the 1,024-token window | — | — | — | — |
| Gemma 3 1B | litert-community int4 CPU / **sm8750 NPU** builds exist | — | not run: the repo is gated (HF token needed) | | | | |

Notes: the runner is not the phone; the phone's NPU and its LiteRT-LM Android engine need their own measurement. A
fine-tuned FunctionGemma needs our own export with a larger window (or per-tool definitions, as here).

## 9. LoRA per role (owner 2026-12-07 ~07:30 Cairo) — research

Question: (i) one small worker model trained on all roles, or (ii) one small base + a small LoRA adapter per role
(worker / retry / judge / plan), swapped at run time on the CPU.

| Runtime | Run-time LoRA on Android | Backend | Gemma 3 1B / FunctionGemma 270M | Licence | Verdict |
|---|---|---|---|---|---|
| LiteRT-LM 0.20 (what the app uses) | no LoRA option in the Kotlin API; the NPU build bakes the weights. A third-party FunctionGemma export (soniqo) ships rank-16 "LoRA graphs" + a separate adapter file for LiteRT-LM 0.14 CPU, so the C++ runtime has some support, not exposed to us | CPU (LoRA graphs need a special export) | special export only | Apache-2.0 | not usable now |
| MediaPipe LLM Inference | LoRA given at load time (one adapter per engine), GPU backend, Gemma family; being replaced by LiteRT-LM | GPU | Gemma 2/3 class models, LoRA via its converter | Apache-2.0 | no run-time swap: (ii) would need one engine per role (= 4 x the RAM) |
| **llama.cpp** (C/C++, JNI on Android; GGUF base + GGUF adapters) | yes: `llama_adapter_lora_init(model, path)` once per adapter, then per context `llama_set_adapter(s)_lora(ctx, ...)` with a scale; the server also takes per-request adapters. One model in memory, one context per worker, each with its own adapter | CPU (NEON / i8mm on the phone), optional OpenCL (Adreno) / Vulkan; no Qualcomm NPU | both architectures supported (gemma3) | **MIT** | the only option for (ii) |

Costs found in public reports (to be measured here, not trusted): adapters of rank 8-16 are 1.5-3 MB on a 7B model (a
few MB for 270M / 1B), a swap 50-90 ms on a Pixel 8, about 2 MB RSS per loaded adapter. Caveats: llama.cpp's server
refuses to change adapters in the middle of a batch (requests with different adapters are not batched together), so 4
parallel workers with 4 different adapters may run one after another; native memory must be freed by hand (JNI).

Trade-off for the app:
- (i) single model on LiteRT-LM: one runtime for coordinator and workers, the NPU build exists for Gemma 3 1B (sm8750);
  every role in one set of weights.
- (ii) LoRA per role on llama.cpp: a second runtime (JNI, ~2-4 MB of native libs), CPU only for the workers, the
  coordinator stays on the NPU; adapters swapped in tens of ms; roles cannot interfere with each other in training.

Measurement: `tools/train/stage5/lora_bench.sh` (plan `spot-chat-lora`): llama-server with the base alone and with 4
untrained rank-16 role adapters: RSS, load, a request with the same adapter vs a switched one, 4 parallel slots with 4
different adapters vs one. On the runner CPU (an x86 Android build of llama.cpp for the emulator is not done: same CPU,
more work, no new information).

## 10. Worker model comparison, untrained (runs 47735561036, 47749519029, 47759781376, LoRA 47764483667; runner CPU)

| | FunctionGemma 270M, single (LiteRT-LM) | Gemma 3 1B, single (LiteRT-LM) | FunctionGemma 270M + 4 role LoRAs (llama.cpp q8_0) | Gemma 3 1B + 4 role LoRAs (llama.cpp q8_0) |
|---|---|---|---|---|
| Score, grammar on, per-tool definitions | 37-40 / 200 (fillet, revolve, hole only) | not measured: under the grammar about 25 s/task, the 100-task run gave no result line before the job limit | quality not measured (untrained random adapters) | same |
| Score, grammar off | 0 / 50 | 0 / 50 (also 0 lenient: fenced {"tool","arguments"} with wrong values) | — | — |
| Score, full tool list | does not fit (1,024 window) | 0 / 30 | — | — |
| s / task (short answers) | 1.6-2.8 grammar, 2.8-4.0 free | 7.3 free, 24 grammar | 0.39 (32 tokens) | 1.39 (32 tokens) |
| RAM (RSS), one copy | 560 MB | 511 MB | 430 MB base, 442 MB with 4 adapters | 1,210 MB base, 1,233 MB with 4 adapters |
| Model / adapter size | 283 MB | 557 MB (int4) | 278 MB + 2.8 MB per adapter | 1,019 MB + 5.7 MB per adapter |
| Load | — | — | 1.0 s (with or without adapters) | 1.0 s |
| Adapter switch cost | — | — | none measurable (387 vs 391 ms) | +4 % (1,437 vs 1,386 ms) |
| 4 parallel workers | 1 engine x4 conv: x1.1 (serial), 1.1 GB; 4 engines: x1.3, 1.9 GB | x1.06, 2.4 GB; 4 engines: x1.1, 3.6 GB | 4 slots, same adapter 1.06 s (x1.5 vs 4 x 0.39), different adapters 1.6 s | same adapter 3.3 s (x1.7), different 5.7 s (x1.0: no batching across adapters) |
| NPU on the S25 Ultra | no public build | YES (sm8750 build) | no (llama.cpp CPU / GPU only) | no |
| Licence | Gemma Terms | Gemma Terms | + llama.cpp MIT | + llama.cpp MIT |

Recommendation:
1. Worker = **Gemma 3 1B**, single model, trained on all worker roles, on **LiteRT-LM with its sm8750 NPU build** (one
   runtime with the coordinator, NPU speed instead of 24 s/task on CPU, 1B has room for the tool list). FunctionGemma 270M
   stays the fallback (fast and small on CPU, but its 1,024 window and no NPU build).
2. LoRA per role is cheap in llama.cpp (adapters of 3-6 MB, switch cost nil, +12-23 MB for 4 adapters) but it is CPU
   only, and parallel workers with DIFFERENT adapters are not batched (no speed-up). Keep it as plan B: worth it only if
   one set of weights cannot learn all roles (measure after the stage 5 worker training on the frozen worker set).
3. Run the 4 workers one after another on one NPU engine (the measured "parallelism" of LiteRT-LM is ~x1.1 on CPU);
   measure on the phone after training.

## 11. Gemma 3 1B for the 4 workers on the S25 Ultra: 4 copies vs 1, and LoRA (owner 2026-12-07, research + runner numbers)

### LoRA support for Gemma 3 1B, by runtime (official docs, December 2026)

| Runtime | LoRA for Gemma 3 1B | NPU | Swap at run time | Licence | Source |
|---|---|---|---|---|---|
| LiteRT-LM 0.20 (in the app) | no: README, v0.20.0 notes and Kotlin API have no LoRA option | (base model only) | no | Apache-2.0 | github.com/google-ai-edge/LiteRT-LM |
| MediaPipe LLM Inference | the Android guide we could read did not document it any more; earlier versions: one LoRA given in the options at load, GPU only | no | no (one engine per adapter) | Apache-2.0 | developers.google.com/edge/mediapipe/solutions/genai/llm_inference/android |
| llama.cpp | yes (GGUF adapters, `llama_adapter_lora_init`, per-context `llama_set_adapter(s)_lora` with a scale); measured on the runner | no QNN NPU path in mainline; CPU, OpenCL (Adreno, Qualcomm's backend), Vulkan | yes (measured: no switch cost) | MIT | ggml-org/llama.cpp, Qualcomm blog "OpenCL GPU backend for Adreno" |
| Qualcomm QAIRT / QNN HTP + Genie | yes, "LoRA v2/v3": the base context binary is prepared with LoRA attach points; adapters applied with `QnnContext_applyBinarySection`, strength with `GenieDialog_setLoraStrength`; example Llama-3.2-3B; Gemma 3 1B not shown | **yes** | yes | QAIRT SDK (Qualcomm licence, not open source; redistributable runtime libs as we already ship) | qairt-2-44-docs .../lora_v3_overview |
| GenieX (Qualcomm, preview) | no LoRA in its docs | yes | — | BSD-3 | geniex.aihub.qualcomm.com |

### 4 copies vs 1 copy (measured on the runner CPU, untrained, LiteRT-LM 0.20.1 and llama.cpp)

| | 1 copy, 4 conversations in turn (LiteRT-LM) | 4 copies (LiteRT-LM) | 1 copy + 4 LoRAs (llama.cpp q8_0) | 4 copies + 4 LoRAs |
|---|---|---|---|---|
| RAM (1B) | 511 MB idle, 2.4-3.1 GB with 4 conversations (KV caches) | 3.6-4.3 GB | 1.21 GB base, 1.23 GB with 4 adapters, 1.27 GB after the run | about 4 x 1.25 = 5 GB (not run) |
| Real parallelism | none: x1.02-1.07 (served one at a time) | x1.06-1.11 on 4 shared vCPU | x1.7 with the same adapter; x1.0 with 4 different adapters (not batched together) | CPU-bound: about x1.1 (as 4 LiteRT-LM copies) |
| Speed of one request | 7.3 s free / 24 s under the grammar (1B, CPU) | same per request | 1.39 s (32 tokens, no grammar) | same |
| Load | one load | 4 loads | 1.0 s + adapters (MB each) | 4 x |
| Switch cost | — | — | +4 % (1.44 vs 1.39 s) | — |
| NPU on the phone | YES: the sm8750 1B build; the HTP runs one graph at a time per session (Qualcomm docs show sequential graph switching, a VLM's encoder shares the LLM's HTP session or needs a second one): copies on the NPU queue, they do not run at once | no gain on the NPU (they queue), 4 x the memory; with Gemma 4 E2B (~5 GB) already loaded, 4 x 1B NPU buffers is a risk on 12 GB | CPU / Adreno only | CPU only |

### Recommendation

1. **1 copy of Gemma 3 1B (single weights, all worker roles trained in), on LiteRT-LM with the sm8750 NPU build, the 4
   workers taking turns.** The NPU serves one graph at a time, so 4 copies give no real parallelism on the phone, only
   4 x the RAM next to the 5 GB coordinator. The worker steps are short; the code reviewer runs while the next worker
   thinks.
2. LoRA per role: the app's runtime (LiteRT-LM) has no LoRA. The only NPU path is QAIRT/Genie LoRA v3, which means
   leaving LiteRT-LM for the workers and preparing our own context binaries with attach points (large work; Gemma 3 1B
   not in Qualcomm's examples). llama.cpp has free run-time swaps but CPU / Adreno only (1.4 s per short request on the
   runner; phone speed not measured). Keep LoRA-per-role as plan B: only if one set of weights cannot learn all roles
   (decided on the frozen worker test after training).
3. If more speed is needed later: 1 NPU copy for worker turns + the coordinator on the NPU in turn is the limit; a second
   worker on the Adreno GPU via llama.cpp OpenCL is the only true parallel path (not measured).

NOT VERIFIED: anything on the phone (NPU speed of the 1B, RAM with the coordinator loaded, whether two LiteRT-LM NPU
engines can be created at once or fail); QAIRT LoRA v3 on Gemma 3 1B; llama.cpp OpenCL speed on the Adreno 830; the
untrained 1B score under the grammar (too slow on the runner CPU). Numbers above are the runner's x86 CPU.

## 12. Plan: LoRA per role on two tracks (owner decision 2026-12-07, PIPELINE)

Track 1 = Gemma 3 1B + one adapter per role. Track 2 = Gemma 4 E2B (the coordinator's own base; read as such, the owner
may correct) + one adapter per role.

| Role | Rows (from run 47771639534's mix, leak gate 0) | Source |
|---|---|---|
| worker | 828 + the replay "task" rows | team_worker + team_skill + earlier one-tool turns |
| retry | 300 | team_retry + team_nudge |
| judge | 150 (312 clean in the pool) | team_judge |
| plan | 250 (884 clean in the pool) | team_plan |

`tools/train/stage5/roles.py` writes `<role>_train/eval.jsonl` per track (5 % of each role's samples held out, no
sample in train and eval), Gemma 3 format (system folded in) or Gemma 4 / app format; `stage5_data.sh` makes both.
`kernel_worker.py` trains one adapter per run: `S5_BASE` (gemma3-1b / gemma4-e2b path), `S5_ROLE`, and for E2B
`S5_SPLIT_GPUS=1` (model over both T4s, as stage 3 option (a)). 4 roles x 2 tracks = 8 small kernels (1B ~20-40 min
each, E2B ~1-1.5 h each, one at a time, after stage 4 and the operator's go). If the owner wants more judge / plan rows,
the role files can take the whole clean pools (same leak gate) instead of the mix's quotas.

Runtime per track on the phone:
- Track 1 (1B + LoRAs): llama.cpp (MIT) via JNI, GGUF base + GGUF adapters, swap at run time (measured: no cost),
  CPU or Adreno OpenCL; no NPU.
- Track 2 (E2B + LoRAs): LiteRT-LM has no LoRA. llama.cpp has Gemma 4 E2B GGUF (ggml-org/gemma-4-E2B-it-GGUF), so the
  same llama.cpp path works on CPU / Adreno but then the coordinator would also need a second copy (the NPU one has the
  weights baked in) or move off the NPU. On the NPU, the only LoRA path is QAIRT/Genie LoRA v3 (our own context binary
  with attach points, `QnnContext_applyBinarySection`), which means leaving LiteRT-LM for that model.

Comparison on the frozen worker test (200 tasks) and team test (120), real models on the emulator (CPU builds):
single-weights 1B vs 1B + role LoRAs vs E2B + role LoRAs (llama.cpp GGUF on the runner, the same harness as
`worker_bench.py` with per-role adapters chosen by the task's role): pass per command / role, s per task, RAM, swap cost.

NOT VERIFIED: LoRA GGUF conversion for Gemma 4 E2B (per-layer embeddings) in llama.cpp; Gemma 4 E2B GGUF speed and RAM
on the phone next to the NPU coordinator; QAIRT LoRA v3 for Gemma 4 E2B or Gemma 3 1B (Qualcomm's example is
Llama-3.2-3B); the E2B adapter training fits on 2 x T4 with the split (stage 3 option (a) is being tried now for GRPO).

## 13. Gemma 3 1B worker training: ready to push (owner GPU order: stage 3 -> stage 4 -> 1B workers -> stage 5 main)

Dataset: private Kaggle `solidsketch-ai-train-s5w` (run 47775044526, leak gate 0, ready): `worker_train/eval.jsonl`
(single weights: 1,085 / 57 rows, 50 % Arabic) and `roles-gemma3-1b/` + `roles-gemma4-e2b/`:
worker 789 / 41, retry 297 / 15, judge 298 / 14, plan 437 / 23 (Gemma 3 format resp. the app format).

Kernels, in this order, one at a time (`bash tools/train/stage5_push_worker.sh <user> gemma3-1b <role>`; the script
refuses while another kernel runs or is queued). Estimates on one T4 (fp32 weights, fp16 autocast, LoRA r16, 2 epochs,
rows up to 4,608 tokens; worker / retry / single rows ~3.5k tokens, judge ~0.4k, plan ~1k), plus ~10 min load + eval each:

| # | Kernel | Rows x epochs | Estimate |
|---|---|---|---|
| 1 | solidsketch-s5w-gemma3-1b-worker | 789 x 2 | 1.3-1.8 h |
| 2 | solidsketch-s5w-gemma3-1b-retry | 297 x 2 | 0.5-0.7 h |
| 3 | solidsketch-s5w-gemma3-1b-judge | 298 x 2 | 0.2-0.3 h |
| 4 | solidsketch-s5w-gemma3-1b-plan | 437 x 2 | 0.3-0.5 h |
| 5 | solidsketch-s5w-gemma3-1b-single | 1,085 x 2 | 1.7-2.4 h |
| | total | | about 4-6 GPU hours |

(The Gemma 4 E2B role adapters come after, on 2 x T4 with the split: estimated 6-9 h for the 4 roles.)

Other paths to train 1B now without the GPU slot (research only): the runner CPU (4 vCPU, 16 GB) needs about 6e12
FLOPs per 1k-token row -> roughly 1-2 min per row, ~60-100 h for the worker set: not feasible in 6 h jobs. Kaggle TPU
v5e-8 has its own quota but the owner's rule keeps TPU for export / compression only (training on TPU = plan B for stage
3 only), and the kernel would need a PyTorch/XLA port. So: no rule-compatible path before the GPU slot is free.

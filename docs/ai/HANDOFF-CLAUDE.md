# Hand-off to another Claude account (checkpoint `ckpt-2026-12-07-0800`, ~08:00 Cairo)

You are a new Claude taking over the SolidSketch AI training work from the Claude on account 2 (session
`session_01WuKK1k9AEscGFP5J23es7e`). Read this, then `docs/ai/HANDOFF-STRATA.md` (same repo, same branch; its section 0 holds the dated updates): it holds
the full project summary, stage results, data plans and rules. **The repo files are the source of truth**, and the newest
dated "OWNER …" line in `docs/ai/PIPELINE.md` wins.

## 0. First, automatically (mandatory, do not ask)
1. Run the operating model in `docs/ai/OPERATING-MODEL.md` (skill `.claude/skills/three-agent-operating-model/SKILL.md`).
   You are **agent 1**, the only voice to the owner, in short Egyptian Arabic.
2. **Stop the old operator before you start yours.** The hourly scheduled task "SolidSketch training operator (hourly)"
   (trigger `trig_015inBy2C1CDKX6iLuUjMcs9`, minute 25) lives on account 2.
   - Ask the owner to disable it there.
   - Until he confirms, check `## Now` and `git log` before every action, so two operators never collide.
   - Never two Kaggle GPU kernels at once.
3. Create your own hourly operator scheduled task with the prompt in section 5. Then start agents 3 and 4 with the
   tasks in section 3.
4. Start the 20-minute status (format in section 4).

## 1. Repo and branches
Repo `ssas1qasd-boop/solidsketch` (private).

| Branch | Owner | Head at hand-off | Frozen copy |
|---|---|---|---|
| `ai-agents-skills` | live pipeline (operator) | see `git log` | `ckpt-2026-12-07-0800` |
| `stage4-prep` | agent 3: stage 4 data, eval sets, leak gates | f67b9a9 / 6a6a49a | `ckpt-2026-12-07-0800-stage4` |
| `stage2-fixes` | agent 3: app fixes found by tests (already picked into the live branch) | d9671dd | — |
| `chat-agents` | agent 4: in-app team mode + saved skills | 965bba87 | — |
| `stage5` | agent 4: stage 5 prep (data, frozen sets, worker-model bench) | 6d52f406 | `ckpt-2026-12-07-0800-stage5` |
| `npu-audio-fix` | agent 4: NPU encoder fix (picked as eda61bb6) | d26d13a4 | — |

Don't touch `ai-agents`, the default branch or PR #2.

## 2. State at hand-off (refreshed with each 20-min status; last UTC 03:44)
- **Stage 3:** step 6 smoke try 2 (model split over the 2 T4s, no DDP, fp32 addmm fallback) QUEUED on Kaggle T4 x2
  since ~02:31 UTC; the next operator pull was ~06:45 UTC.
  - Try 3 is the last of this budget; after it, ask the owner.
  - Plan B: Kaggle TPU v5e-8, only with the owner's OK.
  - If the smoke passes: pick 1aa9e3a (Zero-to-CAD 100 column + its deps/tests), then step 7 = stage 3 full.
- **Already picked into ai-agents-skills:**
  - stage2-fixes (bushing 15→26, stepped_shaft 19→27, plate 28→29, l_bracket 1→26 with the stage 2 model; no false ✓);
  - the NPU audio fix; jvm-tests 47756723770 OK.
- **Stage 4 data:** built (run 47746512361): 3,200 rows, 0 overlaps.
  - `reward_filtered` (200) and `emulator_ok` (150, option c: new look-alike chat samples) wait for stage 3; rebuild after it.
  - Operator picks the stage4-prep commits listed in PIPELINE.md ("AGENT 3 HAND-OFF ~08:00 Cairo") before stage 4.
- **Stage 5:** approved (STAGE5.md on `stage5`); prep done; trains only after stage 4.
  - Worker baseline done for both small models (runs 47735561036 / 47740296374 / 47749519029; 1B 100-task rerun 47759781376 done (success)): FunctionGemma 270M 37-40/200 with grammar; Gemma 3 1B slow with grammar but has an sm8750 NPU build. HF token = secret `solidg`, used only on `stage5`.
  - LoRA-per-role research: only llama.cpp (MIT) swaps adapters at run time (CPU/GPU, no NPU); bench rerun after commit 1fe7fd5d (llama-server built from the clone); stage5 head af9bb3cc (Genie runtime wired behind the debug switch, ai-genie command, AiGenieTest 6/6, waits for agent 3's binaries; owner: LoRA on the NPU via QAIRT/Genie, second NPU build APPROVED: agent 3 builds on branch qairt-npu (head 71197562; npu-smoke full chain PASSED (run 47921587541, base.bin 938 MB for SM8750), bundle qairt-npu-smoke run 47926529873 (adapters in rerun 47931729487); FULL stage 2 build rerun 47963374981 -> qairt-npu-stage2 (47932972271 died in export; 47949036422 exported the full graph, then disk full + 0 calibration rows, fixed); test APK with 4 adapters = run 47958249983 (replaces base-only 47940517069); stage 3 full try 2 RUNNING; PHONE: stage 2 APK v2 loads on the NPU, but all requests go to team mode and the worker prompt (4,166 tokens) overflows the 4,096 NPU context -> agent 4 fixed it in APK run 47977340423 (sent to the owner; auto-restart after native crash + light chat path requested next); trunk via qai-hub-models gemma4 template; owner: FULL E2B in Qualcomm's Genie layout + vision, no audio; smoke unblocking qairt-lora-model-creator; ETA smoke ~1 day, full E2B 3-5 more days; 4 CI steps, ~3-4 days), agent 4 runtime; step 2 started: CI inventory + ONNX/LoRA compile-only export; 16-case baseline 47820433504 = 1/16 (untrained adapters; only the exact-phrase case passes), llama.cpp work closed; host run 47814166066 ran 1/16 cases: stdin bug, fixed) + branch stage3-roles (96e956de, 297c8afe: role adapters trained inside the full stage 3 run, owner ~12:20 UTC; emulator CPU too slow for in-app llama prefill ~1 tok/s; quality runs move to llama-server on the runner host + app on the emulator via adb reverse, plan llama-host-e2b; setup B emulator 47795353384 failed: empty prompt from llama.cpp template, fixed with Kotlin chat formats; 1B llama emulator test 47781882499 failed: no worker turn in 2,600 s, slow prefill suspected, timing added; GPU order: stage 3 -> 4 -> stage 2 role adapters -> 1B adapters -> stage 5; stage 2 GGUF job 47787486203 failed on tower targets, fixed; 1B dataset s5w READY run 47775044526, push script tools/train/stage5_push_worker.sh, PIPELINE Now has the push order; emulator test 47781882499; 1B kernels ~4-6 GPU h, E2B role adapters ~6-9 h; GPU order stage 3 -> 4 -> 1B -> 5; 1B dataset upload + push script ready; in-app llama.cpp LoRA runtime added, debug only; worker comparison, stage 5 data dry run 47771639534 with 0 overlaps, Gemma 3 worker kernel, LoRA-per-role role split for two tracks: Gemma 3 1B and Gemma 4 E2B; owner FINAL comparison: (A) E2B coordinator + 4 Gemma 3 1B role workers vs (B) E2B alone + 4 swapped role LoRAs (see docs/ai/LORA-REPORT.md); role adapters sit on OUR stage 2 merged model, team test = 1 chat + 3 workers, seats chat=PLAN worker=WORKER retry=RETRY reviewer=JUDGE; stage 2 GGUF rerun 47791178234 PASSED (3.43 GB Q4_K_M, adapters 10.7 MB); setup B emulator run 47795353384 and 1B rerun 47795360246 running; stage 3 keeps waiting on T4; LoRA implemented in all cases incl. the in-app llama.cpp runtime, debug only); Build APK 47764183052 failed on an HTTP 429 download limit (retry), emulator check 47764483667 success; if the account hits its 5-hour limit, resume stopped agents with SendMessage after the reset; final table pending for the owner.
- **Owner's phone:** stage 2 split APKs v2 with the NPU audio fix = run 47748468756 (artifact `apk-model-final-npu`).
  - Install with SAI; needs ~11 GB free.
  - **NPU load on the phone is NOT verified yet.** v1 failed on "tf_lite_audio_encoder_hw not found" (now fixed).
  - If it fails again, ask for the AI diag log and fix the next missing piece.

## 3. Agents to start
| Agent | Role | First task |
|---|---|---|
| 2 | Operator (hourly scheduled task, section 5) | Stage 3 smoke → stage 3 full → export / NPU / split APKs → stage 4 rebuild + train |
| 3 | Reviewer-preparer (background agent) | Idle until stage 3. Then: emulator_ok option (c) run with the stage 3 model, reward_filtered rows, stage 4 rebuild (0 overlaps), stage 3 chat test with the real model |
| 4 | Team mode + stage 5 owner (background agent) | Finish the Gemma 3 1B baseline + LoRA-per-role research → table (270M vs 1B × single vs adapters) for the owner. Then stage 5 data/training after stage 4 |

**Runner budget:** 20 GitHub jobs at a time. Agent 3 ≤18, agent 4 ≤2, and 2 always free for the operator.

## 4. Owner rules for agent 1 (all still in force)
- **Status every 20 minutes** with send_later (a persistent reminder into your own session):
  1. a FULL report: a short section per worker (العامل التاني / العامل التالت / العامل الرابع) with numbers;
  2. the table: العامل | دوره | شغال على إيه دلوقتي | الخطوة الجاية (rows: الأول/أنا المنسّق، التاني المشغّل، التالت المراجع والمجهّز، الرابع وضع الفريق والمرحلة 5);
  3. a "مستني منك" line;
  4. a Strata update: prepend a dated English block to section 0 of `docs/ai/HANDOFF-STRATA.md`, commit, push, and send that .md
     file to the owner in the same turn.
- Never the table alone. The table also goes with any reply about the work.
- Never ask a blocking question inside a status turn: ask in plain text, so the next status still gets scheduled.
- **Every owner decision** becomes a dated "OWNER …" line in PIPELINE.md before anyone acts on it.
- **Real model on the emulator** for every AI test. Fake models only in unit tests.
- **3 tries per problem**, then report. Tests first for code fixes. No adb on the owner's phone.
- **Leak rule:** frozen/held-out/chat-test/exam data never in training. Near-duplicate gate; the build fails unless the overlap is 0.
- We stay on the **debug build** (opens straight into the editor). Team mode/skills stay in src/debug.
- **Phone APK = split APKs with the model inside** (owner chose this over a separate model file).
- When the owner says "stop": Strata continues from `docs/ai/HANDOFF-STRATA.md` (updates in its section 0).
- Owner wants proactive, original ideas, not only narrow answers.

## 5. Operator scheduled-task prompt (copy into create_trigger; hourly, a fresh session each run)
```
You are agent 2 (the OPERATOR) of the SolidSketch training pipeline. You never talk to the owner; agent 1 (the chat
liaison) reads what you write.
Repo: ssas1qasd-boop/solidsketch (private), live branch `ai-agents-skills`. If the repo is not in this session, attach it
(push access) and clone it. Work only on `ai-agents-skills`; never touch `stage4-prep`, `ai-agents`, the default branch or PR #2.
Each run:
1. Read, in this order and only these unless a step needs more: docs/ai/OPERATING-MODEL.md (your role: Operator),
   docs/ai/PIPELINE.md (steps, "## Now", owner rules with dates), the top of docs/PROGRESS.md, CLAUDE.md (token economy,
   tests first for code fixes).
2. Check the state of the step(s) in progress: GitHub runs (gh run list/view -R ssas1qasd-boop/solidsketch, artifact
   train-out) and Kaggle kernels via gh workflow run emulator.yml --ref ai-agents-skills -R ssas1qasd-boop/solidsketch
   -f plan=train-pull (or the plan's pull mode for that step).
3. If a step finished: mark it [x] with the run id, then start the next step exactly as PIPELINE.md says (including the
   cherry-picks it names before a step, with their tests). If a step failed: find the cause from its log, fix it with a
   test that fails first, re-dispatch. At most 3 honest tries per step; after the 3rd failure stop that step and write it
   in "## Now" as BLOCKED with what was tried.
4. Never start two Kaggle GPU kernels at once (weekly quota about 30 h). Never let held-out / test / exam data into
   training or calibration. Never change an owner decision written in PIPELINE.md or PROGRESS.md. Never print or commit
   secrets (Kaggle token is the GitHub secret MON2).
5. Update the "## Now" section of PIPELINE.md in place (one short paragraph: UTC time, what runs with run ids, what
   finished with its numbers, what is blocked, next action and ETA). Commit with a clear message and push.
6. When an NPU build (artifact litertlm-<which>-npu) or a stage's numbers are ready, write the run link and the numbers at
   the top of "## Now" marked "FOR THE OWNER:" so agent 1 relays them.
Keep the run short when nothing changed: check, update "## Now" only if something changed, stop.
```

## 6. Secrets and access (never print or commit them)
- Kaggle API token: GitHub secret `MON2`.
- HF read token: GitHub secret `solidg` (account fgr3). The owner was asked to replace it with a read-only token.
- The new account needs GitHub access to the repo (push), so the operator and agents can push.

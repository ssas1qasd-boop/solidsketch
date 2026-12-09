# Hand-off to another Claude account (checkpoint `ckpt-2026-12-07-0800`, state refreshed 2026-12-09 11:05 UTC)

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

## 2. State (refreshed with each hourly status; last UTC 01:50, takeover by the Claude of this session done at 06:40 UTC)
- **11:05 UTC update:** owner phone test of the full Genie APK: install + unpack OK, `GenieDialog_create -1` on both tries, all libs present, DSP init OK (log /home/claude/genie-log-phone-1249.txt); cause unproven (leading hypothesis: LoRA graph nodes in the ctx without adapter bins; QAIRT version mismatch NOT supported). Owner approved the LoRA-free build (PIPELINE f03acfb): agent 3 branches qairt-npu-nolora 205b30c and genie-diag ba71320; DLC builds 48286323688/48286328148 and APK build 48286424160 running; nothing verified on a phone. lora-s4 still QUEUED (train-pull 48286215182, 10:57 UTC); owner said it finished, asked him where he sees it.
- **10:04 UTC update:** stage 4 full lora-s4 QUEUED on Kaggle (operator 09:30); Genie APK handed over to the owner (run 48234748579, its run conclusion is failure at the emulator ABI check, libs likely arm64-only); owner tried QDC (no API Keys tab, PC download of the APK fails); waiting for the owner's phone result.
- **09:02 UTC update:** owner said yes: train-stage4 full dispatched (run 48266221117, 08:59 UTC); agent 4: signing fixed and proven (cert d5419f82...), LiteRT-LM 8192 compile passed (48228925763), full Genie APK built (48234748579) but NOT sent, Genie -1 unproven (ctx has LoRA nodes but no adapters; rebuild without LoRA recommended); owner asked whether to send that APK.
- **06:58 UTC update:** owner has not answered the train-stage4 approval, not dispatched; agent 4 resumed after a restart, found the DEBUG_KEYSTORE_B64 secret was empty in the emulator splits check (c374430 secrets: inherit) = likely cause of per-run APK certs; emulator checks green, base-only update test being fixed; no APK link.
- **05:58 UTC update:** stage 4 smoke PASSED (T4x2, MAXLEN 3584, no OOM, ~1 GB margin); full train-stage4 dispatch refused by the permission classifier for the operator, owner approval asked ~05:56; agent 4: missing libQnnHtpNetRunExtensions.so + SDK-verbatim backend extensions (8101591, 55337a1) = new candidate for Genie -1, emulator checks running, signing still unproven, no APK link.
- **04:58 UTC update:** stage 4 smoke pushed (run 48228493472, pending); owner OK: full NPU APK (5 GB re-download acceptable if verified) + LiteRT-LM 8192 compile test; new agent 4 a54816edf59f4388c (old one lost): Genie backend-extensions fix 4dd7cf5 (soc 69/v79), base-only update test, SS_NPU_CACHE=8192 mode; signing key still unproven; no APK link yet.
- **03:55 UTC update:** s4 data rebuilt green (0 overlaps, 0 rows over 3584, cf6b4dd), GO note for operator (smoke then full); fixed signing key NOT effective (APK certs differ per run, keystore cert D5:41:9F...), agent 4 stopped by owner, restart question open; Genie -1 fix 008f996 unproven on phone.
- **01:50 UTC update:** re-gate clean (0 overlaps); smoke refused by length gate (120/3200 rows over 3584), agent 3 shortening rows then re-gate; Genie -1: agent 4 pushed 008f996 (absolute paths, Genie log, single route), light builds running; fixed key cert 32e5094b...6f14 seen once, second run pending.
- **00:39 UTC update:** stage 3 CLOSED (option c), stage 4 starts from the stage 2 model, train-stage4 plan ready (waits for re-gate 0 overlaps ~01:10 UTC, then smoke, then full). Genie auto-load APK (run 48189533568, green on emulator, crash on open fixed) sent to the owner; fixed debug key via secret DEBUG_KEYSTORE_B64 pending the owner. Agent 3 = a45f77e03cb1fa644, agent 4 = a0ca8730a6833134e (resumable by id).
- **23:37 UTC update:** stage 3 ENDED WITH ERROR (GRPO 75/75, plan+judge adapters done, retry OOM, retry+worker missing); owner choice a/b/c pending, agent 1 recommends c. New OWNER lines: next stage = adapters + base + skill-calling, all 4 adapters train on load_skill, two modes only, Genie auto-load. Agents 3 and 4 were cut by a server restart: agent 3 resumed, agent 4 lost (last push 25563f9, full-model APK job still running, no link yet).
- **22:35 UTC update:** stage 3 session 2 RUNNING (ends ~00:45 UTC 12-09). Agents 3 and 4 DONE, idle, no new commits since 18:52. Owner asked why no role LoRA in the 8192 bundle (answer: stage 3 not finished; merge after it). Still waiting for the owner's phone result of APK run 48131665051. Next hourly status 23:36.
- **21:34 UTC update:** stage 3 session 2 RUNNING (ends ~00:45 UTC). Agents 3 and 4 DONE, idle, no new commits since 18:52. Still waiting for the owner's phone result of APK run 48131665051. Next hourly status 22:35.
- **20:32 UTC update:** stage 3 session 2 RUNNING (ends ~00:45 UTC). Agents 3 and 4 both DONE and idle. Agent 4: JVM run 48140512411 green incl. AiSkillsAllOffTest + AiModelRouteTest; buttons not seen on a screen. Waiting for the owner's phone result of APK run 48131665051 (/genie, skills buttons). Next hourly status 21:32.
- **19:31 UTC update:** stage 3 session 2 RUNNING (ends ~00:45 UTC). Agent 3 (a45f77e03cb1fa644) DONE: stage 4 rebuild with skill_calls OK (3,200 rows, skill_calls 300, overlaps 0, dataset s4 ready, run 48107644953). Agent 4 (a595184204a98d376) DONE: new APK run 48131665051 (Genie route fix, libGenie present in APK, CI checks); owner asked to test /genie on the phone; all-skills-off buttons test in progress (run 48140512411). Next hourly status 20:31.
- **18:29 UTC update:** stage 3 session 2 is RUNNING on Kaggle since ~18:30 UTC (ends ~00:45 UTC 12-09). Owner phone test of APK 48076297867 failed (genie.tar sent to the LiteRT-LM loader, no libGenie in the APK); agent 4 (a595184204a98d376, resumed) pushed the route fix + CI libs check + "Turn all skills off/on" buttons (69ae94c); full APK run 48124778954 in progress. Agent 3 (a45f77e03cb1fa644, resumed): stage 4 rebuild run 48107644953 still in progress (~2 h). Next hourly status 19:29.
- **17:28 UTC update:** stage 3 still NOT complete (lora-g v4 QUEUED ~10 h). Agent 3 (a45f77e03cb1fa644): skill_calls index text synced to agent 4 (b2792f7); stage 4 rebuild = CI run 48107644953 in progress (~55 min), no numbers yet. Agent 4 (a595184204a98d376) idle/done. Next hourly status 18:28.
- **16:27 UTC update:** stage 3 still NOT complete (lora-g v4 QUEUED ~8.9 h). Agent 4 (a595184204a98d376) DONE: APK run 48076297867 verified in CI only (emulator install, sha256, no crash; phone NPU not verified); grammar/index fix 0ba3904 not in that APK (LoRA APK will have it); real-model check on base Gemma: load_skill 0/7. Agent 3 (a45f77e03cb1fa644): skill_calls code done (1312e1b), stage 4 data REBUILD still to run (asked 16:30). Next hourly status 17:28.
- **15:26 UTC update:** stage 3 still NOT complete (lora-g v4 QUEUED ~7.8 h). 8192 APK with on-demand skills BUILT: run 48076297867 success, artifact apk-model-genie-47963374981-qairt-npu-stage2 (5.7 GB), sent to the owner 14:42; agent 4 (a595184204a98d376) verification pending. Owner decided 14:40: stage 4 gets a new source `skill_calls` (model must learn load_skill). Agent 3 (a45f77e03cb1fa644) pushed skill_calls code (1312e1b, mix 300, z2c_new 400, tests green) but has NOT rebuilt stage 4 data yet; agent 4 pushed the format (a7b0c5a), emulator plan spot-chat-skillcalls (2a941f5) and a grammar fix (0ba3904); run 48084598775 failed, rerun 48089231885 in progress. Next hourly status 16:26.
- **14:25 UTC update:** stage 3 still NOT complete (lora-g v4 QUEUED ~6.8 h). Owner ordered (13:40/14:05) the 8192 Genie APK with on-demand skills NOW, owned by agent 4 (new agent a595184204a98d376, stage5-genie8k head fd7ce0a): run 48076297867 in progress since 14:00 UTC, ETA ~15:00; skills switch = top-right menu > "AI skills..." in the debug app. Agent 3 (new a45f77e03cb1fa644) done for now: stage 4 data already built (run 47746512361, 0 overlaps), stage 3 chat test prepared in docs/ai/STAGE3-CHAT-TEST.md (7f39278 on stage4-prep), waits for stage 3. Older agent ids (a7da13140ba01c391, a8f4834b987550392, a50f81fab52fbe6ee) are dead. Next hourly status 15:26.
- **13:25 UTC update:** stage 3 still NOT complete: lora-g v4 QUEUED on Kaggle (train-pull 48069122753, ~5.8 h, no error). Operator alive (note 12:30). Agent 3 (a50f81fab52fbe6ee) still pushed nothing (probably stopped); agent 4 stopped (head 8b81a6d, CI green). Next hourly status 14:25.
- **12:16 UTC update:** stage 3 still NOT complete: lora-g v4 QUEUED on Kaggle (train-pull 48058020438, ~4.7 h in queue, no error). Operator silent since its 09:30 note (check trig_01D4zcS871x2MEUhpeQFPeRq fires); agent 3 (a50f81fab52fbe6ee) pushed nothing since restart (stage 4 rebuild result unknown, maybe stopped); agent 4 stopped (head 8b81a6d, CI green). Next hourly status 13:16.
- **09:20 UTC update:** stage 3 still NOT complete (lora-g v4 QUEUED on Kaggle, train-pull 48027272609). Agent 3 (`a50f81fab52fbe6ee`, restarted ~09:20 on owner approval) = clean stage 4 data rebuild + chat-test prep; agent 4 is STOPPED (owner), last push 8b81a6d on stage5-genie8k = on-demand skills (load_skill + names-only index), CI 48024828215 / 48024829077 were running. Owner: no new APK now; he turns skills OFF in the app to test the 8192 Genie APK; on-demand skills ships in the next APK (with the 4 role LoRAs). Restarting agent 4 needs the owner's explicit ask. Agent ids of the old stopped agents: a7da13140ba01c391 (3), a8f4834b987550392 (4) are dead.
- **Team now (owner 2026-12-08):** old account-2 operator DISABLED by the owner. New operator = scheduled task "SolidSketch training operator (hourly)" (trig_01D4zcS871x2MEUhpeQFPeRq, minute 25). Agent 1 (this Claude) sends the owner an hourly status (send_later) and TWO reports each time: this file (for Claude accounts) and `HANDOFF-STRATA.md` section 0 (for Strata). Agent 3 (a7da13140ba01c391): training review done (`docs/ai/REVIEW-TRAINING.md`), now clean stage 4 data rebuild. Agent 4 (a8f4834b987550392): 8192 Genie APK on branch `stage5-genie8k`, then merge the 4 trained role LoRAs.
- **Stage 3 (step 7):** session 1 (lora-g v3) COMPLETE, GRPO 48/75 steps; eval held-out 134/150 (start 133), Zero-to-CAD 62/100 (start 71, LOWER; judged at the end of stage 3; owner: continue). Session 2 = lora-g v4 (run 48011040006, pushed 07:35 UTC, T4 x2): GRPO steps 49-75 + 4 role adapters; next operator pull ~08:35 UTC. Then step 8 (train-export-grpo, train-npu-grpo). The log-only reward patch (stage4-prep 7bad6e3, patches/grpo-reward-log-on-ai-agents-skills-d2dc170.patch) was NOT applied before session 2.
- **Already picked into ai-agents-skills:** stage2-fixes (bushing 15->26, stepped_shaft 19->27, plate 28->29, l_bracket 1->26), the NPU audio fix, 1aa9e3a Zero-to-CAD column, 96e956de + 297c8afe (role adapters in the stage 3 run).
- **Stage 4 data:** built (run 47746512361): 3,200 rows, 0 overlaps. Agent 3 rebuilds the clean part now; `reward_filtered` (200) and `emulator_ok` (150, option c) wait for stage 3. Operator picks 1323628 (clean-132 row) before the stage 3 report and f8ef219 (NPU-vs-checkpoint harness) before the NPU stage 3 test.
- **Stage 5:** approved (STAGE5.md on `stage5`); prep done; trains only after stage 4.
  - Worker baseline done for both small models (runs 47735561036 / 47740296374 / 47749519029; 1B 100-task rerun 47759781376 done (success)): FunctionGemma 270M 37-40/200 with grammar; Gemma 3 1B slow with grammar but has an sm8750 NPU build. HF token = secret `solidg`, used only on `stage5`.
  - LoRA-per-role research: only llama.cpp (MIT) swaps adapters at run time (CPU/GPU, no NPU); bench rerun after commit 1fe7fd5d (llama-server built from the clone); stage5 head af9bb3cc (Genie runtime wired behind the debug switch, ai-genie command, AiGenieTest 6/6, waits for agent 3's binaries; owner: LoRA on the NPU via QAIRT/Genie, second NPU build APPROVED: agent 3 builds on branch qairt-npu (head 71197562; npu-smoke full chain PASSED (run 47921587541, base.bin 938 MB for SM8750), bundle qairt-npu-smoke run 47926529873 (adapters in rerun 47931729487); FULL stage 2 build rerun 47963374981 -> qairt-npu-stage2 (47932972271 died in export; 47949036422 exported the full graph, then disk full + 0 calibration rows, fixed); test APK with 4 adapters = run 47958249983 (replaces base-only 47940517069); stage 3 full try 2 RUNNING; PHONE: stage 2 APK v2 loads on the NPU, but all requests go to team mode and the worker prompt (4,166 tokens) overflows the 4,096 NPU context -> agent 4 fixed it in APK run 47977340423 (sent to the owner; auto-restart after native crash + light chat path requested next); trunk via qai-hub-models gemma4 template; owner: FULL E2B in Qualcomm's Genie layout + vision, no audio; smoke unblocking qairt-lora-model-creator; ETA smoke ~1 day, full E2B 3-5 more days; 4 CI steps, ~3-4 days), agent 4 runtime; step 2 started: CI inventory + ONNX/LoRA compile-only export; 16-case baseline 47820433504 = 1/16 (untrained adapters; only the exact-phrase case passes), llama.cpp work closed; host run 47814166066 ran 1/16 cases: stdin bug, fixed) + branch stage3-roles (96e956de, 297c8afe: role adapters trained inside the full stage 3 run, owner ~12:20 UTC; emulator CPU too slow for in-app llama prefill ~1 tok/s; quality runs move to llama-server on the runner host + app on the emulator via adb reverse, plan llama-host-e2b; setup B emulator 47795353384 failed: empty prompt from llama.cpp template, fixed with Kotlin chat formats; 1B llama emulator test 47781882499 failed: no worker turn in 2,600 s, slow prefill suspected, timing added; GPU order: stage 3 -> 4 -> stage 2 role adapters -> 1B adapters -> stage 5; stage 2 GGUF job 47787486203 failed on tower targets, fixed; 1B dataset s5w READY run 47775044526, push script tools/train/stage5_push_worker.sh, PIPELINE Now has the push order; emulator test 47781882499; 1B kernels ~4-6 GPU h, E2B role adapters ~6-9 h; GPU order stage 3 -> 4 -> 1B -> 5; 1B dataset upload + push script ready; in-app llama.cpp LoRA runtime added, debug only; worker comparison, stage 5 data dry run 47771639534 with 0 overlaps, Gemma 3 worker kernel, LoRA-per-role role split for two tracks: Gemma 3 1B and Gemma 4 E2B; owner FINAL comparison: (A) E2B coordinator + 4 Gemma 3 1B role workers vs (B) E2B alone + 4 swapped role LoRAs (see docs/ai/LORA-REPORT.md); role adapters sit on OUR stage 2 merged model, team test = 1 chat + 3 workers, seats chat=PLAN worker=WORKER retry=RETRY reviewer=JUDGE; stage 2 GGUF rerun 47791178234 PASSED (3.43 GB Q4_K_M, adapters 10.7 MB); setup B emulator run 47795353384 and 1B rerun 47795360246 running; stage 3 keeps waiting on T4; LoRA implemented in all cases incl. the in-app llama.cpp runtime, debug only); Build APK 47764183052 failed on an HTTP 429 download limit (retry), emulator check 47764483667 success; if the account hits its 5-hour limit, resume stopped agents with SendMessage after the reset; final table pending for the owner.
- **Owner's phone / NPU deliverables:** FULL stage 2 NPU build = run https://github.com/ssas1qasd-boop/solidsketch/actions/runs/47963374981 (artifact `qairt-npu-stage2`, 3.7 GB, context 8192, Genie layout; the stage 2 adapter sits in all 4 role slots). Fixed phone APK (4096 context, token-fit guard) = run https://github.com/ssas1qasd-boop/solidsketch/actions/runs/47984517573 (artifact `apk-model-final-npu`, 5.39 GB, SAI, ~11 GB free); NOT yet verified on the phone. The 8192 Genie APK is in progress (agent 4, `stage5-genie8k`); the owner tests it first, then the 4 trained role LoRAs are merged in.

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

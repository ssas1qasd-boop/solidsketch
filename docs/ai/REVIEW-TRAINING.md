# Training review (agent 3, read-only), 2026-12-08

Scope: stage 1 SFT, stage 2 SFT, stage 3 GRPO, stage 4 SFT mix, stage 5 team mode, NPU delivery.
Method: read repo docs and code only (PIPELINE, HANDOFF-STRATA, STAGE4, LADDER-RESULTS, `tools/train/**`). No GPU, no kernel, no data or training change.
Tags: [V] = verified in a repo doc or file, [U] = unverified, my reading or estimate.
Earlier Arabic review with R1-R15: `docs/reports/training-pipeline-review.md`. Statuses below update it.

## 1. Plan and stage results

| Stage | What | Result so far |
|---|---|---|
| 1 | LoRA SFT, Gemma 4 E2B, factory turns | Done. Exact numbers: HANDOFF-STRATA §3 [V, not copied here] |
| 2 | LoRA SFT, +4 new mistake kinds, 25 % replay | Done. Held-out 133/150, reward 2.613; Zero-to-CAD 71/100 [V, PIPELINE step 7 note] |
| 3 | GRPO on ~300 hard prompts (LoRA r=32, LR 5e-5, beta 0, 4 gens, temp 1.2, max 128 new tokens), T4 x2 | Try 3 (last) running since ~00:33 UTC 12-08 [V] |
| 4 | SFT mix of 3,200 rows, rebuilt after stage 3 | Prepared on `stage4-prep`; waits for stage 3 [V] |
| 5 | Team mode: Gemma 4 E2B + 4 role LoRAs vs 4x Gemma 3 1B | Baseline 1/16 on 16 team cases, and the one pass uses the exact-phrase path, no model [V] |
| NPU | litert 4,096 ctx build; Genie/QAIRT 8,192 ctx with 4 LoRA slots | Stage 2 full build done (artifact qairt-npu-stage2); first phone load OK on S25 Ultra; accuracy on NPU not measured [V/U] |

Config facts [V, `tools/train/kernel/grpo.py`, `rewards.py`]: reward = format 0.5 + refs 0.5 + match 2.0 (leaf partial credit 1.5), text match against gold, no geometry execution. Empty `{}` scores 0.

## 2. Problems log

| # | Problem | Status | How / what remains |
|---|---|---|---|
| P1 | T4 OOM, three times, in GRPO | SOLVED | Model split over both T4s (device_map), bf16, gradient checkpointing [V] |
| P2 | Step-0 OOM while generating 16 completions at once (try 2 v2) | SOLVED (try 3 pending) | GEN_BATCH 8 in full mode [V]; try 3 not yet confirmed past step 0 |
| P3 | addmm bf16 on cc 7.5 (T4) | SOLVED | fp32 fallback below cc 8.0 [V] |
| P4 | Smoke time guard killed runs | SOLVED | Per-mode margin (248b7479) [V] |
| P5 | `answer()`/`score()` shadowed between hard.py and grpo.py (try 1 died, TypeError) | SOLVED | hard.py inlined in its own namespace [V] |
| P6 | Reward hack: `{}` scored non-zero | SOLVED | 55333a5 [V] |
| P7 | Checkpoints and done flag lost on session end | SOLVED | 1396e5a; `train-stage3-resume` [V] |
| P8 | Prompt format drift between train and eval | SOLVED | 3937fc6, e17c26e, 9946400 [V] |
| P9 | All 4 samples of a prompt got the same reward (smoke: `frac_reward_zero_std` 1), so GRPO learned nothing | PARTLY SOLVED | Hard-prompt pick (stage 2 failure rate per kind, Arabic, multi-call, fix turns, long answers) [V]. Whether std > 0 now is [U] until try 3 logs show it |
| P10 | Leaks: 18 held-out and 8 frozen rows were in stage 2 training data | SOLVED for reporting, OPEN for the data | Frozen manifest, leak gate, clean-132 subset [V]. The stage 2 weights saw those rows; only the report is clean |
| P11 | GRPO speed 330 s/step on T4 x2; 1,200 prompts would be ~27.5 GPU h (about the whole weekly quota) | MITIGATED | Cut to 300 prompts (~75 steps, ~7 h, 2 sessions) [V]. 75 steps is a small run [U] |
| P12 | Kaggle queue delays (up to ~8 h) | OPEN | Outside our control; plan around it |
| P13 | NPU: Android refused Zip64 APK | SOLVED | Split APKs installed with SAI [V] |
| P14 | NPU: phone context overflow, audio encoder | SOLVED / WORKAROUND | Audio fix in APK v2; Genie build uses 8,192 ctx, no audio [V] |
| P15 | NPU builds: fp32 export died (memory), disk full at creator, calibration found 0 rows | SOLVED | Drop fp32 token/PLE tables, tokenization fix, split mode [V] |
| P16 | Team mode 1/16 baseline with untrained role adapters | OPEN | Role adapters not yet trained [V] |
| P17 | Reward is text match, not geometry | OPEN | See §3 |
| P18 | Eval n=150 (132 clean) is small | OPEN | See §3 |
| P19 | Typed-command gap (typed requests weaker than the factory turns) | OPEN [U] | Zero-to-CAD 71/100 vs held-out 133/150 points that way |
| P20 | NPU accuracy vs the fp checkpoint (a16w8) | OPEN | No measurement yet |
| P21 | MAXLEN 3072 truncation in SFT; MAX_NEW 128 in GRPO | OPEN [U] | Long answers cut = can never match; the pick drops answers over 120 tokens, so GRPO never sees long ones |
| P22 | Sampler mismatch: temp 1.2 in GRPO, greedy in eval | OPEN [U] | High temp raises reward variance (good for learning) but the policy is judged greedy |

## 3. Conclusions and honest opinion

**Data quality.** The factory data is the strength: large, structured, with mistake and fix turns. Its weakness is leakage: 26 known rows crossed into training. The leak gate fixes future builds; it cannot undo what stage 2 learned. Reports must never mix held-out 150 with clean 132 without saying which.

**Held-out vs clean reporting.** Report clean-132 as the headline and 150 as secondary, always side by side, as the owner asked. On 150, a 133/150 (88.7 %) has a 95 % interval of roughly ±5 points [U, my arithmetic]. A 1-2 turn gain between stages is noise. Only claim a gain if it is larger than ~6 points on 150, or confirmed on the 300 frozen dev and 200 test sets.

**Reward design.** Text match against gold is cheap and fast but has three limits: it punishes valid alternative commands, it gives partial credit for wrong geometry, and it is close to what SFT already optimises. I expect stage 3 to give a small gain at best [U]. The honest value of GRPO here is fixing the specific kinds stage 2 fails (fix turns, multi-step), not general quality.

**GRPO setup.** `beta=0` (no KL) with LR 5e-5 on LoRA r=32 and only ~75 steps is fine for a short run, and risky for a long one (drift, format loss). Four generations per prompt is the minimum for a useful group baseline; with a deterministic-looking task most groups will tie. Group ties were the smoke failure. Save and log `frac_reward_zero_std` every step so we can see if learning happens.

**Evaluation validity.** Strongest part: frozen sets, leak gate, zero-to-CAD column, emulator chat test with the real model. Weak spots: n is small; held-out is the same factory distribution as training; no geometry check (volume, body count) in the score. A turn can match text and still build the wrong part, or differ in text and build the right part.

**Compute budget.** Weekly ~30 h T4 quota against ~7 h for stage 3 plus queue delays leaves room for one more full run only. Do not plan a second GRPO run before stage 3 numbers are in. Stage 4 SFT and the role LoRAs also need GPU time; schedule them in the same week or they slip.

**NPU delivery path.** Real progress (phone loaded the stage 2 model on the NPU). Main risk is not build success but accuracy after a16w8 quantisation and the 8,192 ctx graph: nobody has compared NPU output to the GPU checkpoint on the same prompts. Also the Genie build ships stage 2 (or stage 3) weights with untrained role slots, so team mode on the NPU is not testable until the role adapters are trained.

## 4. Prioritised proposals

| Pri | Proposal | Expected effect | Cost |
|---|---|---|---|
| 1 | Log `frac_reward_zero_std`, mean reward and completion length per step in stage 3; stop early if std stays 0 | Avoids wasting the last try and weekly quota | Config only, no data change |
| 2 | Report stage 3 on clean-132 and 150 side by side, plus frozen dev 300 / test 200 and zero-to-CAD 100; call a gain real only above ~6 points on 150 or if the larger sets agree | Stops false wins | Eval time only |
| 3 | NPU vs checkpoint check: run the same 100 zero-to-CAD prompts on the NPU build and on the fp checkpoint, report exact-match gap | Shows if quantisation costs accuracy; decides if stage 3 NPU build is worth it | ~1 phone/emulator session |
| 4 | Add a geometry check to eval (execute commands, compare body count and volume within 0.1 %) as an extra column | Fixes the text-match blind spot; also usable as a future reward | Medium: needs the native core in the test harness |
| 5 | Stage 4: rebuild from the clean data only (leak gate must show overlap 0) and include typed-request rows to close P19 | Raises typed-command accuracy, removes leaked rows from weights | Data build + one SFT run |
| 6 | Train the 4 role adapters before more team-mode tests; keep the 16-case test as the gate | Moves team mode from 1/16 | One SFT run each, small |
| 7 | If stage 3 helps, a second GRPO run with a geometry-aware reward and longer completions (MAX_NEW over 128) | Possible real gain on multi-step and long answers | High: quota-limited, needs item 4 first |
| 8 | Settle the CGAL licence question and the Play payment-link rule before any paid release (already open items for the owner) | Release readiness | Owner decision |

Not done by this review: no run, no kernel, no data change, no edit to `ai-agents-skills`. Items marked [U] need a check before anyone acts on them.

# Updates for Strata (newest first)

Each 20-minute status adds one dated block here: what changed since the last block. Read
`docs/ai/HANDOFF-STRATA.md` first, then these blocks from the top. PIPELINE.md stays the source of truth.

## 2026-12-07 07:42 Cairo
- Operator (05:45 UTC) picked agent 3's stage2-fixes (2eb70e3 b7c641a 1fd0252 7e63acd 9ec0cce b0e9347 dbcdf90 066f3bb b0169e7) and agent 4's NPU audio fix d26d13a4 onto ai-agents-skills; jvm-tests 47756723770 OK (AiLoopNudgeTest 9/9, AiNoToolTest 4/4, AiBackendsTest 1/1, AiMapTest 23+3 skipped, AiDecodeTest 5/5). The lessons-plan block of dbcdf90 and optional e35e0af were left out (conflicts).
- Stage 3 smoke try 2 still QUEUED on Kaggle T4 x2 (since ~02:31 UTC); next pull ~06:45 UTC.
- Owner decision: stage 5 worker-model study also compares LoRA-per-role (one small base + an adapter per role) vs one small model for all roles; first check an Android runtime with run-time LoRA and its licence.
- Strata itself cannot swap LoRA adapters (its source: "LoRA adapters ... need separate support"); run roles by prompts.
- Stage 4 rebuild (agent 3) and Gemma 3 1B baseline 47749519029 (agent 4) still running.

## 2026-12-07 07:19 Cairo
- No change: stage 3 smoke try 2 still queued on Kaggle T4 x2; stage 4 rebuild (agent 3) and Gemma 3 1B baseline run 47749519029 (agent 4) still running; owner's phone test of APK v2 pending.

## 2026-12-07 06:58 Cairo
- Stage 3 smoke try 2 (model split over 2 T4s + fp32 addmm fallback): still QUEUED on Kaggle T4 x2 since 04:32 Cairo; no other GPU kernel.
- Stage 2 phone APK v2 with the NPU audio fix (d26d13a4): run 47748468756, artifact apk-model-final-npu; owner to install with SAI (uninstall old first). NPU load on the phone NOT verified yet.
- Gemma 3 1B: owner accepted the HF gate; worker baseline run 47749519029 in progress (agent 4).
- Stage 4 rebuild with stage2_lessons option (b) running (agent 3, stage4-prep 6a6a49a4).
- Agents 3 and 4 were stopped by a server restart and resumed.

## 2026-12-07 ~07:00 Cairo (baseline)
- Hand-off written: docs/ai/HANDOFF-STRATA.md (commit 3c712302).

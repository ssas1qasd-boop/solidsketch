# Checkpoint `ckpt-2026-12-06-0800` — training work handoff (owner, 2026-12-06 08:00 Cairo)
> **Newer checkpoint (2026-12-07 ~08:00 Cairo): read `docs/ai/HANDOFF-CLAUDE.md` (Claude account) or `docs/ai/HANDOFF-STRATA.md` (local Strata) first. This file is the 2026-12-06 checkpoint.**


Start here if you are a new Claude (or any system) continuing this work.

0. **First, automatically (mandatory, do not ask)**: set up `docs/ai/OPERATING-MODEL.md` — start agent 2 (operator) and agent 3 (reviewer-preparer), you are agent 1 (the only voice, Egyptian Arabic), start the 20-minute status.
1. Read `docs/ai/PIPELINE.md` (live steps, "## Now", owner decisions with dates) and `docs/ai/STAGE4.md` (on branch `stage4-prep`).

## Branches and tags
| Branch | Role | Checkpoint branch (frozen copy) |
|---|---|---|
| `ai-agents-skills` | live pipeline (operator / worker) | `ckpt-2026-12-06-0800` |
| `stage4-prep` | next stage prep (reviewer / preparer), head 301578d | `ckpt-2026-12-06-0800-stage4` |

## State at 06:00 UTC
- **Stage 1**: done (kernel `solidsketch-lora-f`, 2,800 factory rows).
- **Stage 2**: Kaggle kernel `solidsketch-lora-z` v2 RUNNING on T4 x2, step 310/348 at 355 min (05:52 UTC), ends ~06:40 UTC. If the session caps: `plan=train-resume`.
- **NPU build of stage 1 for the owner's S25 Ultra (step 3b, owner priority)**: 7 failures, each a new cause (disk, RAM cap, prefill 128, libc++, libunwind, QAIRT 2.42 -> sdk-qualcomm 2.3.0 / QAIRT 2.50, then disk again at quantize unpack, run 47605916687, 04:46 UTC). Fix in progress by the worker. Must include vision (add_vision.py, pinned bundle). Link goes to the results doc.
- **Stage 3 (GRPO)**: before starting, cherry-pick from `stage4-prep` 55333a5, 1396e5a, 3937fc6 (in order), run `train-stage3-smoke` first.
- **After stage 2's CPU export (step 4)**: cherry-pick e17c26e, 9946400 (app prompt format in train.py / builders).
- **Handover 08:11 Cairo (06:11 UTC)**: this session stopped; a new Claude on ANOTHER account takes over. The old hourly worker scheduled task (account 1) may still fire: check `## Now` and `git log` before acting so two operators do not collide.
- **train-evalsets try 1 found 18 of the 150 held-out turns inside an uploaded training file** (fix 7b5aa49 marks them, try 2 = run 47616144323 names the file: if it is v2 = stage 1's data, stage 1's 127/150 is partly inflated).
- **Agent 3 runs (CPU only, on stage4-prep)**: `train-evalsets` 47607261373 (try 1) / 47616144323 (try 2) (frozen dev/test sets; commit the manifest as tools/train/evalsets/manifest.json when done), `train-stage4-data` 47607568524 (stage 4 mix, ≤2,800 rows, dataset solidsketch-ai-train-s4).

## Owner decisions (see PIPELINE.md for exact wording)
- Prompt format = like the app (system prompt in its own system turn), from stage 3 on.
- Kaggle TPU only for export/compression, never training/evals; GitHub stays primary for NPU while it works.
- Stage 4 = ≤2,800 rows: fixes + review recommendations + reward learning + factory + new Zero-to-CAD + stage 3 emulator successes; frozen test never in training.
- Emulator tests the CPU build; NPU build is for the owner's phone only. Two builds per stage.
- Never two Kaggle GPU kernels at once (weekly quota ~30 h). Never commit secrets (Kaggle token = GitHub secret MON2).

## Where things are
- Results doc (owner): Claude Docs "تدريب Gemma — النتايج والأمثلة", id 3527436b-1050-43b2-aef0-1dd331233b26.
- Review report: docs/reports/training-pipeline-review.md (stage4-prep).
- Worker = scheduled task "SolidSketch training pipeline (hourly)", minute 10 every hour.
- Paused task: English user manual PDF for the Android Editor (wait for the owner's go).

# Stage 3 chat test: prepared, NOT run (agent 3, 2026-12-08)
Start only when agent 1 says stage 3 is COMPLETE (GRPO 75/75 + 4 role adapters) and `plan=train-export-grpo` made the dataset `solidsketch-model-grpo`.
Real model on the emulator is required (the CPU .litertlm of the stage 3 weights, served on the runner, `adb reverse`).

## Prompt set (fixed, same as stage 1-2 so numbers compare)
- Emulator chat: `tests/ai/spot/chat.txt`, 240 samples = 8 families x 30 (plate, flange, stepped_shaft, bushing, bolt_nut, l_bracket, crank_shaft, deepcad), PDF in the chat. These samples are gated out of stage 4 training (chat-test gate, near-dup 0), so they stay a fair test.
- Text-only turns: 150 held-out (report also `held_out_clean` 132 = never in any training file, `compare.py` / `evalsets/clean.py`, commit 1323628) and Zero-to-CAD 100 (`z2c_eval`, dev 300). Fixed prompt list for NPU vs checkpoint: `export/npu_prompts.py` (248 prompts, f8ef219).

## Commands (24 runs, one at a time per family is fine; max 18 jobs for agent 3)
for f in plate flange stepped_shaft bushing bolt_nut l_bracket crank_shaft deepcad; do for k in 1 2 3; do
  gh workflow run emulator.yml -R ssas1qasd-boop/solidsketch --ref <branch> -f plan=spot-chat-$f-${k}of3 -f model=solidsketch-model-grpo; done; done
Then `gh run download <id> -n emulator-out -D out/<id>` per run and `python3 scripts/spot_compare.py out/* > build/spot-stage3.md` (body count, box, z, volume per sample; per family pass count and main error).
Held-out / Zero-to-CAD: `plan=train-score-sets` (kernel scores the frozen sets) then `plan=train-pull-scores`; `python3 tools/train/evalsets/clean.py <manifest> eval.json` for the all-150 vs clean-132 row.

## Baseline to compare with
- Stage 1 chat (PIPELINE step 9): bushing 30, stepped_shaft 28, flange 27, bolt_nut 12, crank_shaft 8, plate 16, l_bracket 0/20, deepcad 2 (of 30 each). Watch: plate not below 16, repeat counts, bolt_nut subtract order, l_bracket/bushing/stepped_shaft (the stage 4 weak families).
- Stage 2 text: held-out 133/150 (134/150 after GRPO session 1); Zero-to-CAD 71/100 at stage 2 start, 62/100 after GRPO session 1. Stage 3 must not lose on clean 132 or Zero-to-CAD; a difference inside the Wilson intervals (`evalsets/tables.py`) is not a result.
- Stage 2 per-family chat numbers are not in the repo: take them from the stage 2 spot-chat run before filling the table.

## Not started (waits for COMPLETE): emulator_ok option (c), reward_filtered refill, this test, role-adapter ctx rerun (npu-stage2.sh S2_PHASE=ctx).

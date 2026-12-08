# Training pipeline (owner 2026-12-05): the order, and where it stands

A scheduled task (hourly, a fresh session each time) reads this file, checks the GitHub runs and the Kaggle kernels,
fixes and re-dispatches what failed, starts the next step when the one before is done, updates the "Now" line and the
step marks here, commits, pushes, and tells the owner in Egyptian Arabic only when something changed. Nothing here
depends on a chat session staying open.

Repo: ssas1qasd-boop/solidsketch, branch `ai-agents-skills`. Dispatch: `gh workflow run emulator.yml --ref ai-agents-skills
-R ssas1qasd-boop/solidsketch -f plan=<plan> [-f z2c_run=<id>] [-f model=<dataset>]`. Results: run page, artifact
`train-out` (*.txt, logs/*.log). Kaggle state: `plan=train-pull` (or the run log of the step that waits).

## Steps (mark [x] when done, with the run id)
1. [x] Stage 2 data + kernel (done: run 47546238377): `plan=train-stage2 -f z2c_run=47464607658` (4 new mistake kinds, 25 % stage 1 replay).
   Tries 1-3 failed (last: 0 turns for the two revolve kinds: the factory never revolves). Owner 18:35 "find a fix":
   the chat assistant made the revolve kinds from Zero-to-CAD revolve samples (tools/train/revolve_samples.py, 400 samples
   from z2c-turns shards 0 3 7 of run 47464607658). Try 4 = run 47543060020 failed (Gradle skipped the revolve test as up-to-date: fixed with --rerun). Try 5 = run 47546238377 (also: lr warmup + cosine in train.py, owner 19:09); watch it.
2. [ ] Stage 2 trains on Kaggle (kernel solidsketch-lora-z, about 6.5 h). Owner 22:07: T4 x2 queued 2 h, restarted on one P100 (run 47563625472); RUNNING since about 00:40 UTC (train-pull 47589115143), ends about 07:00 UTC. A session that ends mid-way: `plan=train-resume`.
3. [ ] NPU pipeline prototype on the base model: `plan=train-npu-base`; try 7 = run 47599885750 (+libunwind-18; try 6 47599006784 stopped by plugin_deps: libunwind.so.1 missing); try 5 = run 47574452927 failed in compile_litertlm exactly like 3b 47573542173 (so a tool problem, not the trained weights); held until 3b 47581095734 prints the plugin error, then re-dispatch with that fix. Candidate cause (not proven): ai-edge-litert 2.3.0 pins ai-edge-litert-sdk-qualcomm 0.2.0 = QAIRT 2.42; ai-edge-litert 2.4.1 pins sdk-qualcomm 2.4.1 (QAIRT 2.50 or newer): try that pair if the .error says unsupported op / QNN version (try 4 47567522185: same quantize KeyError prefill_128 as 3b, fixed; try 3 47563972311 cancelled: same disk problem as 3b; try 2 47541913574: calibration signature prefill_embedder_128, same fix as 3b; 47536842487 filled the disk in calibrate: fixed) gives
   gemma-4-E2B-it-solidsketch-base-npu-sm8750.litertlm; fix it until it does (it is a check of the tools only).
3b. [ ] OWNER PRIORITY (2026-12-05 18:29): the compressed NPU build of the STAGE 1 model for the owner's phone NOW:
   `plan=train-npu-trained`, run 47599877534 (tries: 47598998636 plugin_deps stopped it at 7 min: libunwind.so.1 still missing, now libunwind-18 too; 47592064373 compile: plugin not loaded, libc++.so.1 missing for the QAIRT libs: plugin_deps.sh installs libc++1 libc++abi1 and checks before the export, test_plugin_deps; 47581095734 runner lost communication at 1 h 58 min, no log: export capped at 13 GB RAM in a cgroup, memcap.sh, test_memcap; 47573542173 quantize OK, compile_litertlm (Qualcomm plugin) failed, .error text not logged: npu.py now prints it, test_plugin_errors.py; 47567510609 swap fix worked, quantize KeyError prefill_128_kv_cache_k_0 (calib rows all > 128 tokens): NPU export now prefill 1024 only, test_export_flags; 47561447013 calibration OK then quantize filled / (swap file on the same disk): swap cut to 24 GB after calibration, test_swap.py; 47542423100 calibration signature, 47560618786 cancelled; now text-only export + Google's vision parts added). Watch it like step 3,
   fix and re-dispatch on failure; when it gives gemma-4-E2B-it-solidsketch-trained-npu-sm8750.litertlm (artifact
   litertlm-trained-npu), tell the owner the run link at once. NOT verified on a phone.
4. [ ] When stage 2 is COMPLETE: `plan=train-export-final` (CPU .litertlm for the emulator, held-out check must pass).
5. [ ] OWNER WANTS THIS (2026-12-05 18:43): the stage 2 model compressed for the phone too: `plan=train-npu-final` (the compressed build for the owner's S25 Ultra; artifact litertlm-final-npu): send the
   owner the run link; it is NOT verified on a phone.
6. [ ] Stage 3 smoke: `plan=train-stage3-smoke` (GRPO kernel solidsketch-lora-g-smoke, about 45 min); read its log.
7. [ ] Stage 3 full (owner 19:12: stage 2 merged into the weights, fresh LoRA r=32 on top; export merges both): `plan=train-stage3` (kernel solidsketch-lora-g: GRPO on stage 2, cosine + 5 % warmup, curve.json).
8. [ ] When stage 3 is COMPLETE: `plan=train-export-grpo` and `plan=train-npu-grpo`.
9. [ ] Emulator chat test, 24 runs `spot-chat-<family>-<k>of3 -f model=solidsketch-model-<final|grpo>`, per family vs
   stage 1 (bushing 30, stepped_shaft 28, flange 27, bolt_nut 12, crank_shaft 8, plate 16, l_bracket 0/20, deepcad 2);
   watch plate (not below 16), repeat counts, bolt_nut subtract order.
10. [ ] Report docs/reports/stage2-3-model-report.html (Egyptian Arabic, like stage1-model-report.html), sent to the owner.

## Owner's results doc (2026-12-05 18:55)
The owner follows the stages in the doc "تدريب Gemma — النتايج والأمثلة": https://claude.ai/artifact/7Zgy79vpnZXc54AwochWNZ
(doc id 3527436b-1050-43b2-aef0-1dd331233b26, Claude_Docs connector). When a compressed NPU build is ready (steps 3b, 5,
8), put its download link (the run's artifact page: https://github.com/ssas1qasd-boop/solidsketch/actions/runs/<id>, artifact
litertlm-<which>-npu) and its size in the "نسخ الموبايل المضغوطة" table, row of that stage, status "جاهزة للتحميل". When a
stage's numbers come out, fill its column in the "النتايج" table. Edit only those cells (find targets, as the doc's guide says).

## Rules for the scheduled task
- Read CLAUDE.md (token economy, tests first for code fixes) and only the files a step needs.
- One fix try per failure per hour; after 3 failed tries of the same step, stop that step and tell the owner.
- OWNER 2026-12-06 04:38: if 3b fails again from memory on GitHub, move the NPU compression to a Kaggle TPU v5e-8 session (used only for its host RAM; separate TPU quota) while stage 2 trains on T4. Compression only: no training, weights unchanged. The TPU path must also run add_vision.py (pictures) like export.sh does.
- OWNER 2026-12-06 04:43: Kaggle TPU v5e-8 is used ONLY for export and compression (its host RAM/CPU), never for training or evals. Prepare a Kaggle TPU export kernel (same export.sh / npu.py / add_vision.py, check the host RAM first) so steps 4, 5 and 8 run there after stage 2; 3b stays on GitHub while it works.
- Never start two Kaggle GPU kernels at once (weekly quota about 30 h).
- Never change the owner's decisions written here or in docs/PROGRESS.md.

## Now
02:50 UTC: lora-z (stage 2) RUNNING on Kaggle (step 90/348 at 02:00), ends about 06:40. 3b = 47599877534 and step 3 = 47599885750 on the libc++ + libunwind fix (plugin_deps checks the plugin libs in the first 8 min; compile reached after about 1 h). Failures were missing libraries, not memory: 3b stays on GitHub (owner 04:38 TPU rule not triggered).

- AGENT 3 HAND-OFF 2026-12-08 (stage4-prep, tests first, no GPU, no training-math change; from REVIEW-TRAINING.md 76239f6). PICK ORDER: (1) GRPO reward log BEFORE `train-stage3-resume` (session 2): `4268c58` conflicts with ai-agents-skills d2dc170, so use `git apply tools/train/patches/grpo-reward-log-on-ai-agents-skills-d2dc170.patch` (commit `c33f85d` carries the file; clean on d2dc170, kernel test 68/68 there): per-step reward mean/std, frac_reward_zero_std, mean length to `reward_log.jsonl` + log, warning after 3 tied logs, logging_steps 5 -> 1; beta, LR, generations, temperature untouched. (2) `1323628` compare.py prints a "clean 132 (never in training)" row next to "factory 150" (+ Zero-to-CAD 100 already there); applies clean on d2dc170; test_compare_clean 6/6; any time, before the stage 3 report. (3) `f8ef219` export/npu_prompts.py: fixed prompt set (clean held-out + Zero-to-CAD 100 = 248 prompts) make/collect, feeds npu_vs_cpu.py exit 5 = NPU loses > tol; test 11/11; needs dev.jsonl + manifest from `train-evalsets` and the phone's answers; before the NPU stage 3 bundle. NOT DONE: stage 4 data rebuild (c): needs the stage 1-2 training files and turn dirs, which are not in the repo; the mix tool, leak gate (overlap 0) and typed-request rows (stage2_lessons 120) already exist (stage4_mix test 32/32), the rebuild is `stage4_data.sh` on the runner. Stage-3 placeholders stay. Dry run on live: 1323628 and f8ef219 apply clean, 4268c58 does not.
- AGENT 3 RESULT 2026-12-08 ~14:40 UTC (stage4-prep): (1) stage 4 data rebuild was ALREADY DONE by run 47746512361 (plan=train-stage4-data, commit f67b9a9, z2c_run 47464607658, success, dataset `mohammedelghobary/solidsketch-ai-train-s4`, status ready); no stage 4 code changed since (diff f67b9a9..HEAD touches only docs, compare, npu_prompts, grpo log), so no rerun. 3,200 train rows: replay 616, weak_kinds 300, howto 144, new_kinds 255, stage2_lessons 395 (fix 198 + ask/typo + 120 command rows), factory_new 434, z2c_new 1,056, reward_filtered 0 and emulator_ok 0 (placeholders until stage 3); GRPO pool 600. Leak report: refused by gate held-out 150 4,996, frozen 31,856, chat-test sample 7,873, reserved 159,529, near-dup chat test 153 / held-out 65 / test 40 / dev 21 / guide preview 6; final check 0 overlaps, `leak_gate.py` OK, 0 frozen in train and grpo_pool. held_out_clean 132 is a subset of the 150, so overlap 0. Tests re-run now: stage4_mix 32/32, clean_subset 8/8, neardup 9/9. (2) stage 3 chat test prepared, not run: docs/ai/STAGE3-CHAT-TEST.md. (3) waiting for agent 1 COMPLETE before option (c), reward_filtered, chat test, ctx rerun.
- AGENT 3 RESULT 2026-12-08 ~19:00 UTC (stage4-prep, commit b2792f7c): stage 4 rebuild WITH skill_calls = run 48107644953 (plan=train-stage4-data, z2c_run 47464607658) success; dataset mohammedelghobary/solidsketch-ai-train-s4 ready. 3,200 rows: replay 616, weak_kinds 300, howto 144, new_kinds 255, stage2_lessons 395, skill_calls 300 (call 100, continue 100 target=last, nocall 100), factory_new 434, z2c_new 756 (quota 400 + spill of the stage 3 placeholders reward_filtered 200 / emulator_ok 150 / howto 6 / lessons 5); GRPO pool 600. Index text = stage5-genie8k 0ba3904. Mix balance: z2c_new quota 700 -> 400 for skill_calls 300. Leak: final check 0 overlaps, leak_gate OK, 0 frozen; near-dup refused chat test 153, held-out 50, test 41, dev 16, guide preview 6. NOTE: train.py needs app_format.py's new target=last (kernels carry the same block, tests 8/8); Kaggle kernel not pushed. Stage 3 items not started.

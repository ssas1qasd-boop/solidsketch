> ⚠️ MANDATORY: before any step, automatically set up docs/ai/OPERATING-MODEL.md (3 agents, one voice, status every 20 min). Do not ask; it is the owner's fixed rule.
> Checkpoint for a new session: docs/ai/HANDOFF.md (frozen branch ckpt-2026-12-06-0800).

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
2. [x] DONE (train-pull 47623318766, 07:32 UTC): held-out 134/150 (89 %): map line 21/21, task 13/13, fix 99/115, guide 1/1 (stage 1 127/150). Stage 2 trains on Kaggle (kernel solidsketch-lora-z, about 6.5 h). Owner 22:07: T4 x2 queued 2 h, restarted on one P100 (run 47563625472); RUNNING since about 00:40 UTC (train-pull 47589115143), ends about 07:00 UTC. A session that ends mid-way: `plan=train-resume`. Session 1 stopped at step 316/348 (time budget); RESUMED 06:40 UTC (run 47618950659, kernel v3).
3. [x] DONE run 47615462195 (07:17 UTC): gemma-4-E2B-it-solidsketch-base-npu-sm8750.litertlm 4.91 GB with vision (artifact litertlm-base-npu). NPU pipeline prototype on the base model: `plan=train-npu-base`; try 9 = run 47615462195 (swap fix; try 8 47608419161 calibrate filled /, sdk-qualcomm 2.3.0 + vision pin c7a243f); try 7 47599885750 failed as expected: QNN System API 1.7.0 < 1.14.0 (old SDK; try 6 47599006784 stopped by plugin_deps: libunwind.so.1 missing); try 5 = run 47574452927 failed in compile_litertlm exactly like 3b 47573542173 (so a tool problem, not the trained weights); held until 3b 47581095734 prints the plugin error, then re-dispatch with that fix. Candidate cause (not proven): ai-edge-litert 2.3.0 pins ai-edge-litert-sdk-qualcomm 0.2.0 = QAIRT 2.42; ai-edge-litert 2.4.1 pins sdk-qualcomm 2.4.1 (QAIRT 2.50 or newer): try that pair if the .error says unsupported op / QNN version (try 4 47567522185: same quantize KeyError prefill_128 as 3b, fixed; try 3 47563972311 cancelled: same disk problem as 3b; try 2 47541913574: calibration signature prefill_embedder_128, same fix as 3b; 47536842487 filled the disk in calibrate: fixed) gives
   gemma-4-E2B-it-solidsketch-base-npu-sm8750.litertlm; fix it until it does (it is a check of the tools only).
3b. [x] DONE run 47615460217 (07:14 UTC): gemma-4-E2B-it-solidsketch-trained-npu-sm8750.litertlm 4.91 GB with vision, artifact litertlm-trained-npu, NOT verified on a phone. OWNER PRIORITY (2026-12-05 18:29): the compressed NPU build of the STAGE 1 model for the owner's phone NOW:
   `plan=train-npu-trained`, run 47615460217 (swap cut to 40 GB before calibrate; 47605916687 calibrate filled /, sdk-qualcomm 2.3.0 = QAIRT 2.50; plugin_deps checks the QNN System API >= 1.14.0 in the first minutes) (tries: 47599877534 plugin loaded at last, then "Qnn System library version 1.7.0 is mismatched, minimum 1.14.0": ai-edge-litert 2.3.0 [npu-sdk] pins sdk-qualcomm 0.2.0 = QAIRT 2.42; 2.4.1 is blocked by quantizer 0.10.1 / litert-torch 0.10.0 pins; 47598998636 plugin_deps stopped it at 7 min: libunwind.so.1 still missing, now libunwind-18 too; 47592064373 compile: plugin not loaded, libc++.so.1 missing for the QAIRT libs: plugin_deps.sh installs libc++1 libc++abi1 and checks before the export, test_plugin_deps; 47581095734 runner lost communication at 1 h 58 min, no log: export capped at 13 GB RAM in a cgroup, memcap.sh, test_memcap; 47573542173 quantize OK, compile_litertlm (Qualcomm plugin) failed, .error text not logged: npu.py now prints it, test_plugin_errors.py; 47567510609 swap fix worked, quantize KeyError prefill_128_kv_cache_k_0 (calib rows all > 128 tokens): NPU export now prefill 1024 only, test_export_flags; 47561447013 calibration OK then quantize filled / (swap file on the same disk): swap cut to 24 GB after calibration, test_swap.py; 47542423100 calibration signature, 47560618786 cancelled; now text-only export + Google's vision parts added). Watch it like step 3,
   fix and re-dispatch on failure; when it gives gemma-4-E2B-it-solidsketch-trained-npu-sm8750.litertlm (artifact
   litertlm-trained-npu), tell the owner the run link at once. NOT verified on a phone.
4. [ ] RUNNING run 47627954580 (08:27 UTC). When stage 2 is COMPLETE: `plan=train-export-final` (CPU .litertlm for the emulator, held-out check must pass).
5. [ ] RUNNING run 47627962025 (08:27 UTC). OWNER WANTS THIS (2026-12-05 18:43): the stage 2 model compressed for the phone too: `plan=train-npu-final` (the compressed build for the owner's S25 Ultra; artifact litertlm-final-npu): send the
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
- OWNER 2026-12-06 04:43: Kaggle TPU v5e-8 is used ONLY for export and compression (its host RAM/CPU), never for training or evals. Prepare a Kaggle TPU export kernel (same export.sh / npu.py / add_vision.py, check the host RAM first) so steps 4, 5 and 8 run there after stage 2; 3b stays on GitHub while it works. READY 04:35 UTC: `plan=train-tpu-<which>[-npu]` pushes kernel solidsketch-export-tpu-<which>[-npu] (tools/train/kernel/export_tpu.py: host RAM >= 60 GB checked first, then the same export.sh with SS_LOCAL=1), `plan=train-tpu-pull-<which>[-npu]` takes the result (artifact litertlm-<which>[-npu], dataset solidsketch-model-<which>[-npu]); test_export_tpu 11/11. Tools check train-tpu-base (push 47608680936, pull 47608979163): Kaggle gave 4 CPUs / 31.3 GB, not a TPU v5e-8 host; the RAM check stopped it in 1 s. Maybe because lora-z holds a GPU session: retry train-tpu-base once lora-z has ended; if it is still 31 GB, steps 4/5 stay on GitHub (train-export-final / train-npu-final) and the owner is told.
- OWNER 2026-12-06: BEFORE stage 3 (train-stage3-smoke / train-stage3) cherry-pick from branch stage4-prep the GRPO fixes 55333a5 (rewards: {} / empty = 0) and 1396e5a (checkpoints every 20 steps, plan=train-stage3-resume, honest done, MAX_NEW=256, pinned pkgs); and c7a243f (Google vision bundle pinned + sha256) before the next NPU build that grafts vision. Run their tests after the pick. DONE 06:20 UTC+2 (04:20 UTC): all three picked onto ai-agents-skills, test_rewards 21/21, test_grpo_kernel 18/18, test_vision_pin 5/5.
- OWNER 2026-12-06 06:21: prompt format LIKE THE APP (system prompt in its own system turn, as AiService.kt sends systemInstruction) from stage 3 on. Agent 3 implements it on stage4-prep; do NOT start stage 3 (smoke or full) until stage4-prep commits 55333a5, 1396e5a, 3937fc6 (app prompt format in GRPO) are cherry-picked in that order and their tests pass (DONE 04:35 UTC: 3937fc6 picked as 00bcb24-1 without kernel/score.py = stage 4 e5830b1; test_app_format 13/13, grpo_kernel 18/18, rewards 21/21); then train-stage3-smoke first. Stage 2 (running) is not changed.
- OWNER 2026-12-06 (prompt format): AFTER step 4 (stage 2's CPU export) cherry-pick stage4-prep e17c26e + 9946400 (train.py / builders / score_export in the app format). Not earlier: it would break a stage 2 resume. Open check: the .litertlm's own template vs the HF template byte for byte, on the emulator (add to the emulator chat test).
- OWNER 2026-12-06 08:25 Cairo: the work moved to a new Claude account from checkpoint ckpt-2026-12-06-0800. The owner stopped the old account's hourly worker. The operating model runs here: agent 2 = scheduled task "SolidSketch training operator (hourly)", agent 3 = background reviewer-preparer on stage4-prep, agent 1 = this chat (status every 20 min).
- OWNER 2026-12-06 10:15 Cairo: the owner will test on the phone only the stage 2 NPU build (step 5), not the stage 1 build (3b). Send him step 5's run link as soon as it is ready. The old account's hourly worker is out of usage for a week; the owner will disable it before it renews.
- Never start two Kaggle GPU kernels at once (weekly quota about 30 h).
- Never change the owner's decisions written here or in docs/PROGRESS.md.

## Now
FOR THE OWNER: stage 2 DONE (train-pull https://github.com/ssas1qasd-boop/solidsketch/actions/runs/47623318766): held-out 134/150 (89 %) vs stage 1 127/150 (85 %), base 0/150; map line 21/21, task call 13/13, fix 99/115, user guide 1/1. Fill the stage 2 column of the results doc.
08:28 UTC: lora-z COMPLETE (07:32). Dispatched step 4 train-export-final (47627954580, ~1.5-2 h, held-out check in the export), step 5 train-npu-final (47627962025, ~2 h like 3b; the owner's phone build, send its link when done) and the TPU host retry train-tpu-base (47627970405; pull with train-tpu-pull-base next run). No Kaggle GPU kernel running. After step 4: cherry-pick e17c26e + 9946400, then stage 3 smoke.

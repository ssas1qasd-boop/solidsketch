# Hand-off to the local model in Strata: SolidSketch AI training (base snapshot 2026-12-07 ~07:00 Cairo, updated with each 20-min status)

Read this first. It summarises everything so far and points to the files that hold the details.
**The repo files are the source of truth, not this summary.** If they disagree, the repo wins, and the newest dated
owner line in `docs/ai/PIPELINE.md` wins over older ones.

Until the owner says "Strata takes over", the Claude team (agent 1 + the agents below) keeps working and keeps
committing. When you take over: `git pull` first, read section 0 (latest updates) and then the files in section 2 again.

---

## 0. Latest updates (newest first; each hourly status adds one block here (was every 20 min until 2026-12-07 13:10 UTC))

### 2026-12-09 11:05 UTC (hourly status, agent 1; this machine's clock)
- **Owner phone result for the full Genie APK (run 48234748579, S25 Ultra):** split APK installs, unpack OK (113 s); `GenieDialog_create -1` on BOTH tries (try 1 no lora block, try 2 lora block as built). On the phone ALL libs are present (libGenie, libss_genie, NetRunExtensions, Htp, V79 Stub/Skel, System): the emulator MISSING was an ABI artifact. HTP/DSP init works (transport status 0, perf OK). Full log: /home/claude/genie-log-phone-1249.txt. Cause NOT proven. Leading hypothesis: ctx bin has LoRA graph nodes but the bundle has no adapter bins (try 2 creates the context with graphs 1 and 2 and its adapter buffer, then fails). Agent 3 checked: QAIRT version mismatch NOT supported (Htp/System/Stub = 2.52.0.261104 in Maven and SDK); claim "try 1 fails before the ctx bin" NOT supported (old app cut the log: last 60 lines of try 1, 200 of the buffer).
- **OWNER ~10:50 UTC: "build the model without LoRA and try it" = YES** (PIPELINE f03acfb, time fixed in the next commit). Agent 3 (interim report, nothing handed to the owner): branch qairt-npu-nolora 205b30c (S2_NOLORA=1: stage 2 adapter merged into the base convs, no LoRA creator, no adapter_weight_config; genie_lora.py: no adapters = no lora block, adapters carry bin-sections never "path"; plans qairt-npu-nolora-ar128/-ar1/-ctx; tests test_genie_lora, test_nolora.sh, test_trunk_lora, test_fix_adapters pass); branch genie-diag ba71320 off stage5-genie8k (full failure text to Download/SolidSketch/genie-log.txt, log buffer 2000 lines, QAIRT strings of ctx/libs, fetch_genie fails on a version mismatch, new JVM tests). RUNNING: LoRA-free DLC builds ar128 run 48286323688 and ar1 run 48286328148; Build APK 48286424160 (genie-diag). Next: ctx plan, then plan apk-model-genie-<ctx run>-qairt-npu-nolora. NOT verified: that the builds finish, that the ctx loads, that GenieDialog_create succeeds on the phone, accuracy of the merged model on the NPU (a16w8), that the Kotlin changes compile and the JVM tests pass, that the Downloads write works.
- **Smallest deliverable:** app-only change = base.apk alone (base-only update path); a new ctx changes the model parts, effectively the full set (a bit under 5.7 GB). Owner cannot download 5.7 GB reliably: size to be reported after the build.
- **Stage 4 full (lora-s4):** train-pull 48286215182 at 10:57 UTC: lora-s4 QUEUED (not started); smoke COMPLETE; lora-g ERROR (old). The owner said "stage 4 finished"; my read says QUEUED, I asked where he sees it. Nothing dispatched.
- Branches: stage4-prep cf6b4dd (no new commits), stage5-genie8k 9fb1f71 (agent 4 cannot be resumed; genie-diag needs a merge or cherry-pick there). Operator note newest: 10:30 UTC, lora-s4 still queued.

### 2026-12-09 10:04 UTC (hourly status, agent 1; this machine's clock)
- Stage 4 FULL: operator 09:30 UTC note, train-pull 48270678794: kernel solidsketch-lora-s4 QUEUED on Kaggle (only GPU kernel of ours; lora-g ERROR old, s4-smoke COMPLETE). Push run 48266221117 (stage4-prep cf6b4dd, TIME_H 6.3, MAXLEN 3584) = success = kernel pushed only. Nothing failed. Next: operator's hourly train-pull; MAXLEN_SET=3072 if OOM.
- Genie APK (run 48234748579): owner said yes ~09:10 UTC (OWNER line 4851ad0) and the link + steps + NOT-verified list were handed over. Agent 1 found that run's conclusion is FAILURE (step "Install + model unpack check", check 5 fail; the emulator is x86_64 so arm64-only jniLibs (libGenie, libQnn*) show MISSING there: likely an emulator ABI artifact, not proven; agent 4's earlier 'emulator OK' was too strong) and told the owner. Agent 4 cannot be resumed (transcript too large); a new agent is needed for new work.
- Owner tried Qualcomm Device Cloud (QDC, free, Snapdragon 8 Elite QRD8750, 1000 min): he has an account and 4 SSH keys; his Settings page has NO API Keys tab (SSH Keys only), so agent 1 cannot drive a session through the QDC API. The APK zip failed to download on his PC repeatedly (Edge 'Couldn't download'), so ADB install-multiple via QDC is blocked by the download. Open options: phone direct (SAI), or ADB via QDC run by the owner, or ask QDC to enable API access. No phone result yet.
- Agent 3: no new commit on stage4-prep since cf6b4dd.
- OPEN: owner's phone result (Genie -1?), download of the 5.7 GB artifact, QDC API access, stage 4 outcome (queued), LoRA-free ctx + genie_bundle.py path fix (agent 3).

### 2026-12-09 09:02 UTC (hourly status, agent 1; this machine's clock)
- Stage 4 FULL: owner answered "ابعت" to the approval question; recorded as an OWNER line in PIPELINE.md (3b0147e, time corrected to ~08:59 UTC) and dispatched: gh workflow run emulator.yml --ref stage4-prep -f plan=train-stage4 = run 48266221117 (started 08:59:56 UTC, in progress = pushing the kernel solidsketch-lora-s4; a green run only means the kernel was pushed). Operator note 08:30 UTC said no GPU kernel was running before that. Next: the operator's train-pull (lora-s4) hourly; MAXLEN_SET=3072 if OOM.
- Agent 4 final report (stage5-genie8k, head 9fb1f71): (1) SIGNING FIXED AND PROVEN: AGP 8.7 signs with ~/.config/.android/debug.keystore, not ~/.android; fix 987ee04 (SS_DEBUG_KEYSTORE); APK cert d5419f82...25c9 equals the keystore cert in runs 48225261241, 48227353602, 48234748579. (2) Genie -1 cause NOT proven; 4 defects fixed (JNI never compiled: logl ambiguous; libQnnHtpNetRunExtensions.so missing; extensions file SDK-verbatim; the ctx bin has LoRA nodes but no adapter bins: no-adapter config may fail at first query; genie_bundle.py writes "path" with lora-version 2 = schema mismatch). Recommendation: rebuild the Genie ctx WITHOUT lora ops, or with real in-binary adapters. (3) LiteRT-LM 8192 compile test PASSED: train-npu-final-c8192, run 48228925763, 5.29 GB artifact litertlm-final-npu-c8192, not loaded on any device. (4) Full Genie APK built once: run 48234748579 (commit 8101591), base 130.3 MB + split_model0 3.76 GB + split_model1 1.82 GB, emulator install OK, sha256 OK, JVM tests green; NOT sent to the owner. (5) Base-only update works on the emulator (run 48250264763, same versionCode and cert); a higher versionCode probably needs the full set. NOT VERIFIED: anything on the phone.
- Agent 3: no new commit on stage4-prep since cf6b4dd (next: ctx without LoRA + genie_bundle.py path fix, role adapters after stage 4).
- OPEN: owner decision on sending the full Genie APK (run 48234748579) vs waiting for a LoRA-free build; Genie -1 on the phone; LiteRT-LM 8192 on the phone; stage 4 full training outcome.

### 2026-12-09 06:58 UTC (hourly status, agent 1; this machine's clock)
- Stage 4: unchanged. Smoke PASSED; FULL train-stage4 (--ref stage4-prep) NOT dispatched: the owner has not answered the approval question asked at ~05:56 UTC (no real owner message since), so agent 1 does not dispatch. No Kaggle GPU kernel of ours running; operator's newest note still 05:45 UTC.
- Agent 4 (a54816edf59f4388c, stopped by a server restart ~06:00 UTC, resumed by agent 1; branch stage5-genie8k): since 8101591/55337a1 it pushed a8706ad (install_debug_key exports a copy of the key outside ~/.android: the emulator runner clears it, the base-only update test could not re-sign), 1993b6a (key copy in the workspace, never committed), c374430 (emulator.yml secrets: inherit: DEBUG_KEYSTORE_B64 was EMPTY in the splits check, so 'a random key will be used' = likely root cause of the per-run APK cert differences, run 48241819532), d3e08e5 (base-only test: pm clear first, emulator disk full). Emulator checks 48240421149, 48241819532, 48243261708 = success; 48245414092 in progress (06:39 UTC). Not yet read: cert equality across two builds, base-only update result, Genie -1, LiteRT-LM 8192 compile test. No full APK built, no link.
- Agent 3: no new commit on stage4-prep since cf6b4dd.
- OPEN: owner approval for train-stage4; signing proof (hypothesis: secrets not inherited in the emulator workflow); Genie -1 on the phone; LiteRT-LM 8192 compile; base-only update.

### 2026-12-09 05:58 UTC (hourly status, agent 1; this machine's clock)
- Stage 4: the operator's train-pull 48236983654 shows kernel solidsketch-lora-s4-smoke COMPLETE (pushed 04:27 UTC): at MAXLEN 3584 on T4 x2, 8 of 12 steps in a 15 min session, no OOM (GPU0 14.0/15.0 GB, GPU1 13.5/15.0 GB, about 1 GB margin), loss 0.298 at step 5, 75 s/step, checkpoint + resume OK. pull.sh now also checks lora-s4-smoke and lora-s4 (00e41c3). The FULL run (plan=train-stage4 --ref stage4-prep, TIME_H 6.3, from the stage 2 adapter) was NOT pushed: the dispatch was refused by the permission classifier in the operator's run and not worked around. Agent 1 asked the owner for approval at ~05:56 UTC (pending). MAXLEN_SET=3072 reverts if the full run OOMs. No GPU kernel of ours is running.
- Agent 4 (a54816edf59f4388c, stage5-genie8k): 8101591 backend extensions file = the SDK's own, verbatim; 55337a1 fetch_genie also takes libQnnHtpNetRunExtensions.so (libGenie loads it when backend.extensions is set; it is not in the Maven AAR, so it was missing from the APK: new strong candidate cause of GenieDialog_create -1) and htp_backend_ext_config.json; 44c48fc and 123c9b1 test fixes (JVM tests found a regression from 008f996). Emulator checks 48239282549 / 48239354781 running at 05:55 UTC. No signing proof yet (certs differed per run), no full APK, no link, nothing proven on a phone.
- Agent 3: stage 4 data finished; role adapters prep next.
- OPEN: owner approval for train-stage4; fixed signing key unproven; Genie -1 unproven on the phone; LiteRT-LM 8192 compile test (train-npu-stage2-c8192) result not read; base-only update test result not read.

### 2026-12-09 04:58 UTC (hourly status, agent 1; this machine's clock)
- Stage 4: operator pushed plan=train-stage4-smoke --ref stage4-prep (cf6b4dd), run 48228493472 (04:26 UTC), our only GPU kernel; data checked first (3200 rows, 0 frozen, 0 overlaps, 0 over maxlen, 8 tests pass). Result not read yet (Kaggle queue may take hours). If it passes the operator pushes train-stage4; if it fails nothing else is pushed and agent 1 tells the owner.
- Owner decisions this hour: (1) ~04:00 build the full NPU test APK, a 5 GB re-download is acceptable if agent 4 makes sure it works; (2) ~04:30 also try the LiteRT-LM route at cache 8192 (light compile test first). Owner confirmed the stage 2 model without adapters ran on his phone NPU 2 days ago (the 4096 LiteRT-LM build), so the weights and the NPU path are fine and the fault is in our Genie-layout 8192 bundle/route.
- Agent 4: old a0ca8730a6833134e cannot be resumed (settings lost); NEW agent a54816edf59f4388c on stage5-genie8k. Commits since 03:55: 4dd7cf5 (Genie runtime backend-extensions file now has soc_model 69 / v79 / weight_sharing_enabled, the old file had none of it: a new candidate cause for -1; try 2 with the lora block), 3f353ea (emulator test: base-only update over a split install, same key, does the model survive), 437a151 (train mode npu-<stage>-c<N> = SS_NPU_CACHE=N, compile test of the stage 2 model at 8192), 1df7903 (fetch_genie curl over HTTP/1.1 with retry/resume after run 48227362480 died with curl 92 after 25 min). Emulator checks 48230699646 and 48228925763 were still running at 04:58. No signing proof yet (APK certs differed per run: 32e5094b, 65c39b85, f79e95b7 vs keystore D5:41:9F...). No full APK built, no link sent.
- Agent 3: stage 4 data done; next prepare the 4 role adapters training on the stage 4 base (after stage 4).
- OPEN: fixed signing key not proven; Genie -1 not proven on a phone; LiteRT-LM 8192 untested; stage 4 smoke result pending; owner GPU details not asked.

### 2026-12-09 03:55 UTC (hourly status, agent 1; this machine's clock)
- Stage 4 data: agent 3's length fix (stage4-prep cf6b4dd) rebuilt the data in run 48207108241: green, final check 0 overlaps, rows over 3584 = 0, 120 long rows dropped while picking, skill pool 140 per kind (call/continue/nocall). Agent 1 wrote the GO note for the operator in PIPELINE.md (8 tests, then train-stage4-smoke --ref stage4-prep, then train-stage4). No GPU kernel was running at 03:55 UTC.
- Signing: PROBLEM OPEN. Light Build APK certs differ between runs: 48201996387 = 32e5094b...6f14, 48204629006 = 65c39b85...9a95, 48207216861 = f79e95b7...1ef0, while the CI step prints the secret keystore's own cert D5:41:9F:82...25:C9. So the APK is NOT signed with the fixed key (still random per run); an update from another run will still fail. Agent 4 (stopped by the owner at ~03:00 UTC, last commit d8765fe) had not found why. Owner was asked whether to restart agent 4.
- Genie -1: agent 4 commit 008f996 (absolute paths, Genie log, single route) is built (light Build/Emulator checks green) but NOT proven on a phone; no full 5.4 GB APK built. Bundle never ran on a real device (agent 3 facts: QAIRT 2.52.0, soc 69 / v79, one ctx bin cl8192).
- OPEN: fixed signing key, Genie -1 on phone, owner GPU details.

### 2026-12-09 01:50 UTC (hourly status, agent 1; this machine's clock)
- Stage 4 data: re-gate run 48183529564 finished clean (final check 0 overlaps, all-user-turn near-dup). The operator ran the 8 tests (all pass) and tried train-stage4-smoke (run 48205415424, --ref stage4-prep 3efd3b0): tools/train/stage4.sh refused, 120 of 3200 rows (3.75 %) may not fit 3584 tokens, limit 3 %. Agent 1 chose option (a): agent 3 shortens or drops the ~120 longest rows, keeps the skill_calls balance, re-runs leak check, near-dup and gate, pushes stage4-prep. No limit or MAXLEN change. No GPU kernel is running; the operator waits for agent 3's new head sha.
- NPU APK: owner phone test of the 8192 bundle failed at step 3 (GenieDialog_create -1). Agent 3 build facts: QAIRT 2.52.0 built the ctx bin, target soc_model 69 / v79, one ctx bin (cl8192), the bundle never ran on a real device. Agent 4 commit 008f996 on stage5-genie8k: absolute paths for the embedding LUTs and backend extensions (relative ./ names resolve from / inside an app, a candidate cause for -1), empty lora block dropped, bundle files checked and named before load, Genie verbose log captured in the in-app diagnostics, LiteRT-LM loader no longer started for a Genie bundle, stale /genie texts fixed, tests. Light Build APK 48204629006 and Emulator check 48204627911 on 008f996 were still running at 01:50 UTC. No full 5.4 GB build until the cause is understood.
- Fixed debug key: the owner added DEBUG_KEYSTORE_B64. Build APK 48201996387 (head 442ffe5) prints APK signing cert SHA-256 32e5094b8f35cda1360c4ae332a46be15414441c4d373428e6bcb3cb76566f14. A second run with the same value is still needed (48204629006 pending).
- OPEN: GenieDialog_create -1 not confirmed fixed (needs the owner's phone); stage 4 smoke waits for the shorter mix; owner GPU details (RTX 3060 12/8 GB, RAM) still not asked.

### 2026-12-09 00:39 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 CLOSED by the owner (option c, OWNER lines 00:00 and 00:05 UTC): GRPO 75/75 model + plan/judge adapters stay as baselines, no more stage 3 GPU, retry/worker retrained later with all adapters on the stage 4 base. Stage 4 starts from the STAGE 2 model; step 8 (GRPO export) NOT run. No GPU kernel running; no train-pull needed (nothing on Kaggle; operator's last note 23:35 UTC).
- Agent 3 (stage4-prep head 3efd3b0): plan train-stage4 (+ train-stage4-smoke) ready (62b4610, tests 9/9, stage 2 adapter + solidsketch-ai-train-s4, TIME_H 6.3, MAXLEN 3584 untested on GPU); load_skill eval set skill_eval.py (12/12); roles.on_demand skill rows for all 4 roles in the two modes only, mode-agnostic call format. Re-gate run 48183529564 (all-user-turn near-dup) still running, ends ~01:10 UTC; the GPU push waits for 0 overlaps. Operator note in PIPELINE.md "Now" (smoke first, then full, --ref stage4-prep, no cherry-pick).
- Agent 4 (new agent a0ca8730a6833134e after the restart): found that the first full-model APK crashed on open (aiStart used lateinit glView, fixed in 3712d44 + AiStartOrderTest); green run 48189533568 (emulator check, apk-model/apk): no crash/ANR, route Genie bundle, libGenie.so + libss_genie.so in APK, genie.tar 21 parts unpacked with sha256 checked, step 3 names itself on x86_64, JVM tests green. Artifact apk-model-genie-47963374981-qairt-npu-stage2 5444 MB (base.apk 129.8 MB + 2 model splits, versionCode 2616). LINK SENT TO THE OWNER. Blocker: CI signs with a random debug key each run, so a base-only update cannot install over an older build; owner asked for a fixed key: keystore generated outside the repo, base64 sent to the owner as a file, he adds secret DEBUG_KEYSTORE_B64; agent 4 pushed 615c95f (CI uses it when set, prints only the signing cert SHA-256).
- NOT VERIFIED: NPU load on a phone, Send enabled after ready on a real device, SAI installing the 3 APKs, base-only update over a split install, role LoRAs in the bundle (none yet), unpack counted done when genie_config.json exists (an interrupted extract could look complete).
- OPEN: owner phone result for run 48189533568; owner adds DEBUG_KEYSTORE_B64; re-gate 0 overlaps then train-stage4-smoke then train-stage4; load_skill on the TRAINED model; stage 2 per-family chat numbers; MAXLEN 3584 on GPU; owner GPU details unanswered. Process note: git reset --hard in the shared clone was refused by the auto-mode classifier once agent 4 worked in it; this report was made from a separate worktree.

### 2026-12-08 23:37 UTC (hourly status, agent 1; this machine's clock; a server restart cut the 23:36 turn, finished now)
- STAGE 3 ENDED WITH ERROR (operator train-pull 48186620086, 23:35 UTC): lora-g v4 finished GRPO 75/75 (held-out 133 -> 134/150, reward 2.613 -> 2.577; Zero-to-CAD 71 -> 62/100, reward 2.245 -> 2.243), trained role adapters plan (23/23) and judge (12/14), then role retry hit CUDA OOM (fp32 logits copy, one 4.5k-token row); retry and worker adapters are missing, roles.json not written. Fix committed with a test that failed first; NOT re-dispatched (4th try costs GPU quota). Owner decision pending: (a) roles-only resume from the GRPO checkpoint, (b) full 4th try, (c) go to step 8 / stage 4 with the GRPO model and retrain all adapters later. Agent 1 recommends (c): the owner's new plan retrains all 4 adapters on the stage 4 base with skill-calling anyway (an adapter fits only the exact base it was trained on). No GPU kernel running.
- Owner decisions today (OWNER lines in PIPELINE.md): next stage = 4 adapters + base model + adapters on skill-calling; base model AND all 4 adapters train on load_skill (plus general training for the adapters); two modes only (commands, team format), "second model" = the main big base model may define more modes later, so the call format must be mode-agnostic; Genie model must auto-load on app open (no /genie typing).
- Agent 3: stopped by the restart, resumed by agent 1 for a report. On stage4-prep: roles.on_demand (skill rows in every role, plan/judge 1 in 4, own JSON formats kept), neardup on every user turn, skill_leak --all, load_skill format mode-agnostic test (head e65c772, roles 12/12, neardup 13/13). Stage 4 re-gate result pending in its report.
- Agent 4: stopped by the restart, no report, cannot be resumed. Last push stage5-genie8k 25563f9: Genie model loads by itself (auto-start, progress line, per-step diagnostics naming the failing step, reuse of an already checked bundle copy so base.apk can be updated alone, /genie stays as fallback). Build APK 48182884659 green (81 MB, no model); full-model job apk-model / apk inside Emulator check run 48182883355 still running. No link goes to the owner until that job is green.
- Owner phone result: last installed APK (run 48131665051) shows the "Turn all skills off/on" buttons working, and the Genie load still fails ("Type /genie", Send greyed): known, fixed in 25563f9, not yet delivered.
- OPEN: owner choice a/b/c for stage 3; which base for stage 4 (GRPO model or stage 2, Zero-to-CAD fell 71 -> 62); full-model APK green + link; NPU load never verified on a phone; load_skill on the TRAINED model; stage 2 per-family chat numbers; reward-log patch for session 2; GPU details of the owner unanswered.

### 2026-12-08 22:35 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 session 2 (lora-g v4, run 48011040006) still RUNNING on Kaggle T4 x2, no error (operator train-pull 48176312221, 22:30 UTC); started ~18:30, ends ~00:45 UTC 12-09; next pull ~00:30 UTC. Step 8 waits for stage 3 COMPLETE.
- Agents 3 and 4 DONE and idle: no new commits on stage4-prep (last 7cba5b0) or stage5-genie8k (last bcbd3cd) since 18:52 UTC.
- Owner asked why role LoRAs are not in the 8192 bundle: answered, the bundle qairt-npu-stage2 was built from the stage 2 model; the 4 role adapters (worker/retry/judge/plan) come out of stage 3, so agent 3 reruns npu-stage2.sh S2_PHASE=ctx on the trained roles and agent 4 merges them into the APK after stage 3 is COMPLETE. Still no phone result for APK run 48131665051 (/genie, skills buttons).
- OPEN: stage 3 run (~2.2 h left); owner's /genie + buttons phone result; NPU load never verified on a phone; load_skill on the TRAINED model; stage 2 per-family chat numbers; reward-log patch missing for session 2; Zero-to-CAD drop (62 vs 71); no role adapter bins in the 8192 bundle until stage 3 ends.

### 2026-12-08 21:34 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 session 2 (lora-g v4, run 48011040006) still RUNNING on Kaggle T4 x2, no error (operator train-pull 48165152990, 21:30 UTC); started ~18:30, ends ~00:45 UTC 12-09; next pull ~23:30. Step 8 waits for stage 3 COMPLETE.
- Agents 3 and 4 DONE and idle: no new commits on stage4-prep (last 7cba5b0) or stage5-genie8k (last bcbd3cd) since 18:52 UTC.
- Owner: still no phone result for APK run 48131665051 (/genie in the AI chat, "Turn all skills off/on" in the skills screen).
- OPEN: stage 3 run (~3.2 h left); owner's /genie + buttons phone result; NPU load never verified on a phone; load_skill on the TRAINED model; stage 2 per-family chat numbers; reward-log patch missing for session 2; Zero-to-CAD drop (62 vs 71); no role adapter bins in the 8192 bundle.

### 2026-12-08 20:32 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 session 2 (lora-g v4, run 48011040006) still RUNNING on Kaggle T4 x2, no error (operator train-pull 48153688817, 20:30 UTC); started ~18:30, ends ~00:45 UTC 12-09; next pull ~22:30. Step 8 waits for stage 3 COMPLETE.
- Agent 4 DONE (no new commits since bcbd3cd, 18:52): full JVM test job run 48140512411 (plan cmd, branch stage5-genie8k) BUILD SUCCESSFUL, no failed tests; it includes AiSkillsAllOffTest (all-off lists every skill and the names-only index is empty; all-on restores it; per-skill switch still works) and AiModelRouteTest; the log has only the BUILD line, no per-test list. NOT done: emulator spot check of the AI skills screen (no emulator hook opens the dialog); the two buttons are JVM-tested for state only, layout/tap not seen on any screen. No new APK needed.
- Agent 3 DONE (no new commits since 7cba5b0, 18:52): stage 4 data with skill_calls ready, waits for stage 3 COMPLETE.
- Owner: no phone result yet for APK run 48131665051 (/genie in the AI chat, "Turn all skills off/on" in the skills screen).
- OPEN: stage 3 run (~4.2 h left); owner's /genie + buttons phone result; load_skill on the TRAINED model; stage 2 per-family chat numbers; reward-log patch missing for session 2; Zero-to-CAD drop (62 vs 71); NPU accuracy (NPU load never verified on a phone); no role adapter bins in the 8192 bundle.

### 2026-12-08 19:31 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 session 2 (lora-g v4, run 48011040006) still RUNNING on Kaggle T4 x2, no error (operator train-pull 48141989754, 19:30 UTC); started ~18:30, ends ~00:45 UTC 12-09; next pull ~20:30. Step 8 waits for stage 3 COMPLETE.
- Agent 3 DONE (report 18:52, PIPELINE.md 7cba5b0 on stage4-prep): stage 4 rebuild with skill_calls succeeded, run 48107644953 (plan train-stage4-data, z2c_run 47464607658), dataset mohammedelghobary/solidsketch-ai-train-s4 "ready". 3,200 rows: replay 616, weak_kinds 300, howto 144, new_kinds 255, stage2_lessons 395, skill_calls 300 (call 100 / continue 100 / nocall 100), factory_new 434, z2c_new 756 (quota 700 -> 400 but stage 3 placeholders reward_filtered/emulator_ok = 0 spill into it). GRPO pool 600. Overlaps 0, leak_gate OK, 0 frozen rows in train/grpo_pool. Near-dup refusals: chat test 153, held-out 50, test 41, dev 16, guide preview 6. train.py/grpo.py/score.py gained "target":"last" (continue rows train the answer after the skill text); tests skill_rows 28/28, mix 35/35, app_format_target 8/8, stage4_data 6/6; no Kaggle kernel pushed. Stage 3 items not started (wait for stage 3 COMPLETE).
- Agent 4 DONE: new full APK run 48131665051 (head df39ac4, green, ~18:33 UTC, link sent to the owner): artifact apk-model-genie-47963374981-qairt-npu-stage2 (base.apk 129.8 MB + split_model0 3.76 GB + split_model1 1.82 GB). ROOT CAUSE of the owner's phone failure (proved in code + CI): AiService.load required the LITERTLM magic; genie.tar (tar header "./" = 2e 2f) failed; the Genie route existed only behind the chat command /genie (libss_genie -> libGenie.so). Correction of my 17:55 note: libGenie.so and libss_genie.so ARE in base.apk (the diagnostics list hid them; it now lists them). Fix: AiModel.isGenieBundle (a .tar manifest name never goes to LiteRT-LM; panel says "Type /genie in the AI chat"), JVM test AiModelRouteTest, CI checks (route matches format, both Genie libs in the APK, /genie unpack + sha256 on the emulator) all passed. libGemmaModelConstraintProvider.so sha256 difference = GUESS (AGP re-aligns the prebuilt), not on the Genie path. Token formula: AiSkills.approxTokens = (ascii*55 + non_ascii*70 + 99)/100; OLD index line 163 (failed), NEW 146 (passes, run 48089231885); formula note in PIPELINE.md bcbd3cd. Owner steps: install base + 2 splits with SAI, open AI chat, type /genie (first run unpacks ~4 GB). NEW buttons "Turn all skills off/on" (top of AI skills screen) compile-proven only; agent 4 was asked to run the JVM job + emulator check (run 48140512411 in progress). NPU load on a phone NOT verified; the owner's /genie test is the first real check.
- OPEN: stage 3 run (~5.2 h left); owner's /genie result on the phone; all-skills buttons test result (run 48140512411); load_skill on the TRAINED model; stage 2 per-family chat numbers; reward-log patch missing for session 2; Zero-to-CAD drop (62 vs 71); NPU accuracy; no role adapter bins in the 8192 bundle.

### 2026-12-08 18:29 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 session 2 (lora-g v4, run 48011040006) LEFT THE QUEUE and is RUNNING on Kaggle T4 x2 (operator train-pull 48130142747, 18:30 UTC): GRPO steps 49-75 + 4 role adapters, ends in about 6.3 h (~00:45 UTC 12-09). No error. Next pull ~20:30 UTC. Step 8 starts when stage 3 is COMPLETE.
- Owner's phone test of APK run 48076297867 (screen recording + diagnostics log, ~19:53 phone time): FAILED to load the NPU model: AiService.load (AiService.kt:137) threw "genie.tar is not a LiteRT-LM model (header 2e 2f ..., expected LITERTLM)". The lib list had no libGenie.so (only LiteRT-LM + QAIRT 2.52 libs), libGemmaModelConstraintProvider.so sha256 differs from the manifest. The CI emulator check only installed the APK, it cannot run the NPU, so it did not catch this.
- Agent 4 (stage5-genie8k, resumed 17:55 UTC), pushed 17:56-17:59: 2111f73 Genie bundle never goes to the LiteRT-LM loader (route by bundle format, AiModel.isGenieBundle, JVM test, CI check of the route + /genie unpack in the apk-model plan); 6841ead CI check that libGenie.so + libss_genie.so must be in the APK, diagnostics list the Genie libs; 69ae94c AI skills screen: Turn all skills off / on buttons (AiSkills.allOff, JVM test; OWNER request recorded in PIPELINE.md df39ac4). Build APK run 48124779995 success (debug apk); apk-model run 48124778954 (full model APK, same artifact name apk-model-genie-47963374981-qairt-npu-stage2, was 5,708,613,119 B) in_progress since 17:59 UTC, ~42 min usual. No agent 4 report yet; owner gets the link as soon as it is green. Still NOT verified on a phone: NPU load, 8192 behaviour.
- Agent 3 (stage4-prep, resumed 17:55 UTC after a server restart): stage 4 rebuild with skill_calls = CI run 48107644953 (train job in_progress since 16:34 UTC, ~2 h, log not readable until it ends); no counts / overlaps / dataset id yet. Last commit b2792f7.
- OPEN: stage 3 run (6.3 h); skill_calls rebuild numbers (run 48107644953 long, check if hung); Genie fix APK (48124778954) and phone check; load_skill on the TRAINED model; stage 2 per-family chat numbers; reward-log patch missing for session 2; Zero-to-CAD drop (62 vs 71); NPU accuracy; no role adapter bins in the 8192 bundle.

### 2026-12-08 17:28 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 NOT complete: lora-g v4 (session 2, run 48011040006, pushed ~07:35 UTC) still QUEUED on Kaggle T4 x2, about 10 h, no error (operator train-pull 48118185405 at 17:30 UTC; next pull ~18:30). Step 8 waits for stage 3 COMPLETE (GRPO 75/75 + 4 role adapters).
- Agent 3 (stage4-prep): skill_rows.py now uses agent 4's final names-only index text (commit b2792f7, 16:34 UTC). Stage 4 data rebuild with skill_calls = CI run 48107644953 (emulator-check workflow, plan train, job "train / train" in_progress since 16:34 UTC, about 55 min; other jobs skipped). No counts / overlaps / dataset id yet (log not readable until the run ends). Report expected when it finishes.
- Agent 4 (stage5-genie8k): done, no new commits since 0ba3904 (15:05 UTC). APK run 48076297867 unchanged (CI-verified only; NPU on a phone not verified).
- OPEN: Kaggle queue (~10 h); skill_calls rebuild numbers; real-model check of the TRAINED model for load_skill (only base Gemma tested: 0/7); stage 2 per-family chat numbers; reward-log patch missing for session 2; Zero-to-CAD drop (62 vs 71); NPU accuracy; no role adapter bins in the 8192 bundle.

### 2026-12-08 16:27 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 NOT complete: lora-g v4 (session 2) still QUEUED on Kaggle T4 x2, about 8.9 h since the ~07:35 UTC push, no error (operator pull 48093472123 at 15:30 UTC; the 16:30 pull run 48105851418 had just started).
- Agent 4 final report (APK run 48076297867, head 8b81a6d): success; artifact apk-model-genie-47963374981-qairt-npu-stage2 = base.apk 129.8 MB + split_model0 3.76 GB (14 parts) + split_model1 1.82 GB (7 parts); read from the job log only (zip not downloaded): install-multiple OK on an Android 16 x86_64 emulator, model sha256 OK, no crash/ANR; skills-in-APK not unpacked. NOT verified: NPU load on a phone, 8192 behaviour, adapter switching. After that APK: 2 JVM failures fixed (tools/train/stage5/grammar.txt lacked the load_skill alternative; names-only index 163 -> 146 tokens, text `Skills (load one when needed): {"load_skill":"<name>"}. Names: <names>.`), commit 0ba3904, rerun 48089231885 all JVM green. The APK the owner has still has the older, longer index text; the LoRA APK will use the new head.
- Real-model check of the CURRENT model (run 48084598775, plan spot-chat-skillcalls, 7 requests; note: base Gemma CPU build, NOT the trained stage 2 model): load_skill emitted 0 of 7, the index was in the prompt. Bushing: bare cylinder; stepped shaft: 3 cylinders; L bracket: one box; plate with holes: pcd 0 rejected, retry pcd 1 (wrong); how-to chamfer: tool on a non-existent body, failed 3 times; "box 20x30x10" and "delete last" handled by the dictionary (not a model failure). Supports training load_skill (skill_calls source).
- Agent 3: skill_calls code pushed (1312e1b, mix quota 300, z2c_new 700 -> 400, tests 27/27 + 35/35); the stage 4 data REBUILD with it has no run yet; agent 3 was told at 16:30 UTC to run it and report counts / overlaps 0 / dataset + run id.
- OPEN: Kaggle queue (8.9 h); skill_calls rebuild result; real-model check of the TRAINED model for load_skill (only base Gemma tested); stage 2 per-family chat numbers not in the repo; reward-log patch missing for session 2; Zero-to-CAD drop; NPU accuracy unmeasured; no role adapter bins in the 8192 bundle.

### 2026-12-08 15:26 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 NOT complete: lora-g v4 (session 2) still QUEUED on Kaggle T4 x2, about 7.8 h since the ~07:35 UTC push, no error (operator pull 48081335726 at 14:30 UTC; a pull run 48093472123 started 15:25 UTC, result not read).
- 8192 Genie APK with on-demand skills: run 48076297867 SUCCESS (about 42 min), artifact apk-model-genie-47963374981-qairt-npu-stage2 (5.7 GB, not expired), link sent to the owner at 14:42 UTC. NO role LoRAs inside; phone NPU load / 8192 behaviour NOT verified on a phone; agent 4's own verification report (sha256, emulator, skills inside) not received yet.
- Owner (~14:40 UTC): new stage 4 data source `skill_calls` so the model learns to emit {"load_skill":"..."} (the current model was never trained to). Agent 3 pushed 1312e1b on stage4-prep: skill_rows.py, mix quota 300 (z2c_new 700 -> 400), tests 27/27 + mix 35/35, plus ff5ac1e (app_format: a row may train its last assistant message, 8/8). Stage 4 data rebuild with the new source NOT run yet (no run id). Agent 4 pushed a7b0c5a (exact load_skill format for agent 3), 2a941f5 (emulator plan spot-chat-skillcalls: 7 requests, real Gemma, does it emit load_skill) and 0ba3904 (grammar.txt gets the load_skill alternative, index under 150 tokens). The first spot-chat-skillcalls run 48084598775 FAILED (cause not read by agent 1); rerun 48089231885 in progress since 15:05 UTC.
- OPEN: Kaggle queue (7.8 h); skill_calls real-model check result pending; stage 2 per-family chat numbers not in the repo; reward-log patch missing for session 2; Zero-to-CAD drop; NPU accuracy unmeasured; no role adapter bins in the 8192 bundle.

### 2026-12-08 14:25 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 NOT complete: lora-g v4 (session 2) still QUEUED on Kaggle T4 x2, about 6.8 h since the ~07:35 UTC push, no error (last operator pull 48070044143 at 13:30 UTC; next ~14:30).
- Owner (~13:40 UTC) overrode the "no new APK now" line: build the 8192 Genie phone APK with on-demand skills now. Owner (~14:05) wants agent 4 to own it. Run 48076297867 (Emulator check, plan=apk-model-genie-47963374981-qairt-npu-stage2, stage5-genie8k head 8b81a6d) started 14:00 UTC, still in progress; the previous build of this kind took 62 min, so about 15:00 UTC. No role LoRAs inside; phone NPU load / 8192 behaviour / adapter switching NOT verified on a phone.
- Agent 4 (restarted ~14:05, owns the APK): pushed fd7ce0a on stage5-genie8k: skills on/off in the debug app = top-right menu (3 dots) > "AI skills..." (one switch per skill, also the "Skills" chip in the AI chat); no master switch; a skill switched off is not in the names-only index. A Build APK run 48080233156 (CI of that push) is in progress.
- Agent 3 (restarted ~14:15): stage 4 data was already done: run 47746512361, 3,200 rows (replay 616, weak_kinds 300, howto 144, new_kinds 255, stage2_lessons 395, factory_new 434, z2c_new 1,056), overlaps 0, leak_gate OK, dataset solidsketch-ai-train-s4 "ready" in that run's log (artifacts expired, not re-verified on Kaggle); reward_filtered 0 and emulator_ok 0 until stage 3. Stage 3 chat test prepared, NOT run: docs/ai/STAGE3-CHAT-TEST.md (240 chat samples + held-out 150 / clean 132 + Zero-to-CAD 100). Pushed 7f39278 on stage4-prep.
- OPEN: Kaggle queue (6.8 h); stage 2 per-family chat numbers are not in the repo (pull them from the stage 2 spot-chat run before the stage 3 table); reward-log patch missing for session 2; Zero-to-CAD drop; NPU accuracy unmeasured; no role adapter bins in the 8192 bundle.

### 2026-12-08 13:25 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 NOT complete: lora-g v4 (session 2, pushed ~07:35 UTC) is STILL QUEUED on Kaggle T4 x2 (train-pull run 48069122753 at ~13:22 UTC; operator pull 48059576950 at 12:30 UTC said the same). About 5.8 h in the queue, no error. Session 1 result unchanged: held-out 134/150 (start 133), Zero-to-CAD 62/100 (start 71).
- Operator: alive (note 12:30 UTC, commit 11975bf); the 10:25 and 11:25 runs left no note. Next operator pull ~13:30 UTC.
- Agent 3 (restarted ~09:20): still NO push and NO run on stage4-prep (head 7bad6e3 from 07:31); clean stage 4 rebuild result NOT available; probably stopped. Restart only on the owner's word.
- Agent 4: stopped (owner), head 8b81a6d on stage5-genie8k (on-demand skills), CI green. No new APK until the LoRA one.
- OPEN: Kaggle queue (5.8 h); agent 3 silent; reward-log patch missing for session 2; Zero-to-CAD drop; NPU accuracy unmeasured; no role adapter bins in the 8192 bundle.

### 2026-12-08 12:16 UTC (hourly status, agent 1; this machine's clock)
- Stage 3 NOT complete: lora-g v4 (session 2, GRPO 49-75 + 4 role adapters, pushed ~07:35 UTC) is STILL QUEUED on Kaggle T4 x2 (train-pull run 48058020438 at 12:16 UTC; about 4.7 h in the queue). No error. Session 1 result unchanged: held-out 134/150 (start 133), Zero-to-CAD 62/100 (start 71).
- Operator: last note 09:30 UTC (run 48029317243, still queued). No operator note or run since then (the 10:25 and 11:25 hourly runs left no trace on ai-agents-skills). Needs a check that the scheduled task trig_01D4zcS871x2MEUhpeQFPeRq is still firing.
- Agent 3 (restarted ~09:20, agentId a50f81fab52fbe6ee): NO push and NO run on stage4-prep since the restart; clean stage 4 rebuild result (counts, overlaps, dataset/run id) is NOT available. Probably stopped with the idle session; to be restarted if the owner wants.
- Agent 4: stopped (owner), head 8b81a6d on stage5-genie8k (on-demand skills), CI 48024828215 and 48024829077 both success. No new APK until the LoRA one.
- OPEN: Kaggle queue time (4.7 h and counting); operator task silent since 09:30; agent 3 silent; reward-log patch missing for session 2; Zero-to-CAD drop; NPU accuracy unmeasured; no role adapter bins in the 8192 bundle yet.

### 2026-12-08 09:20 UTC (hourly status, agent 1)
- Stage 3 NOT complete: session 1 = GRPO 48/75 steps (held-out 134/150, start 133; Zero-to-CAD 62/100, start 71, lower, judged at the end). Session 2 (lora-g v4, 49-75 + 4 role adapters) is still QUEUED on Kaggle (train-pull run 48027272609 at 09:16 UTC). Next operator pull ~09:25 UTC; step 8 only when stage 3 is COMPLETE.
- Owner (~08:55 UTC): NO new APK now. He switches skills activation OFF in the app to test the current 8192 Genie APK (run 48004744632, no role LoRAs inside, NPU load/seats/adapter switching not verified on a phone). On-demand skills ships in the NEXT APK, the one with the 4 trained role LoRAs.
- Agent 4 had been stopped by the owner; its last push before that: 8b81a6d on stage5-genie8k (08:59 UTC) "On-demand skills: load_skill tool + names-only index" (tests AiOnDemandSkillsTest); CI runs 48024828215 (Build APK) and 48024829077 (Emulator check) were still in progress. Not restarted (owner did not ask). Where the skills switch is in the app: unknown, unverified.
- Agent 3 had been stopped; owner approved restart at ~09:20 UTC (PIPELINE.md OWNER line f5cd467): finish the clean stage 4 data rebuild (counts, overlaps 0, dataset/run id) and prepare the stage 3 chat test; emulator_ok (c), reward_filtered refill and the chat test only after stage 3 COMPLETE. Stage 4 Emulator check 48014113296 on stage4-prep is in progress since 07:50 UTC.
- OPEN: reward-log patch was missed for session 2; Zero-to-CAD drop; Kaggle queue time unknown; NPU accuracy unmeasured; bundle has no role adapter bins yet.

### 2026-12-08 11:15 Cairo (08:12 UTC, hourly status, agent 1)
- Stage 3 full: session 1 (lora-g v3) COMPLETE but GRPO only 48/75 steps (~370 s/step). Eval after 48: held-out 134/150 (start 133), Zero-to-CAD 62/100 (start 71): lower, judged at the end of stage 3 (owner: continue). Session 2 = lora-g v4 (run 48011040006, pushed 07:35 UTC): GRPO steps 49-75 + 4 role adapters, queued/running on T4 x2; next operator pull ~08:35 UTC. The log-only reward patch from agent 3 (grpo-reward-log, stage4-prep 7bad6e3) is NOT in the live code yet (session 2 started without it).
- Agent 3: training review REVIEW-TRAINING.md (stage4-prep 76239f6, copy on ai-agents-skills d2dc170): 22 problems logged (15 solved/partly, rest OPEN). Safe items done on stage4-prep 7bad6e3 (reward log patch, clean-132 row 1323628, NPU-vs-checkpoint harness f8ef219). Now (owner ~08:10 UTC): clean stage 4 data rebuild (stage4_data.sh on the runner, 0 overlaps); stage 3 placeholders wait.
- Agent 4: 8192 Genie APK in progress on branch stage5-genie8k (head 7824032b; ai-genie fits the chat prompt to the bundle's 8192; bundle check/swap script + test); emulator check 48016817167 running; no APK link yet. Owner plan: test the 8192 APK first, then merge the 4 trained role LoRAs. Latest delivered: phone fix APK run 47984517573 (npu-audio-fix, 4096); NPU stage 2 bundle run 47963374981 (qairt-npu-stage2).

### 2026-12-08 09:40 Cairo (new Claude took over from account 2; agent 1 again)
- Takeover: repo cloned (ai-agents-skills ab5779c). The old hourly operator (trig_015inBy2C1CDKX6iLuUjMcs9, account 2) is NOT yet confirmed disabled; until then check `## Now` + git log before any action. No new operator/agents started yet (waiting for the owner).
- Stage 3 full try 3 (lora-g v3, T4 x2) last operator note 03:35 UTC: RUNNING, no error; session 1 ends ~07:00 UTC, then plan=train-stage3-resume. Step 7 has 0 tries left after v3.
- Agent 3: FULL stage 2 NPU build run 47963374981 = SUCCESS (05:17 UTC), artifact qairt-npu-stage2 (3.7 GB). Branch qairt-npu head cb718006 (split mode for the 6 h limit).
- Agent 4: phone fix branch npu-audio-fix 463d02ac (token estimate calibrated on phone, fitSystem full/no-skills/compact/light, crash restart, AiFitTest 5/5, 47 tests); Build APK 47984515097 + Emulator check 47984517573 SUCCESS (04:10 UTC). Previous phone APK run 47977340423.
- Agent 2 (operator): live branch emulator check 47986505112 success; no GPU kernel besides lora-g.

### 2026-12-08 05:44 Cairo
- PHONE FIX APK (agent 4, branch npu-audio-fix 06e45bb9 + 2): run 47977340423 SUCCESS (emulator check passed), artifact apk-model-final-npu (5.39 GB, split APKs, SAI; ~11 GB free needed), sent to the owner. Fixes: token estimate on the high side (ASCII/3.3, Arabic/1.7); system + skills within 55 % of the window (< 3k tokens); every turn checked before sending (clear chat message instead of the JNI error); only ONE conversation on the NPU at a time; retry with plain defaults if a turn fails before any text; "Agent 1" wording removed for single requests (it was the normal one-request path, not team mode); failed agent marker cleared from the model; "you 0" read as "y 0". Tests AiNpuRetryTest 7/7, AiAgentsTest + AiSkillsTest 26/26, AiCommandsTest 12/12. Requested next from agent 4: auto-restart the AI process + reload after a native crash (seen on the phone after repeated overflows), a LIGHT chat path for general questions, worst-case budget incl. skills (solidsketch-commands ~907 + 2 largest skills) and selection context (+~180 tokens).
- Phone recordings so far (old APK): direct commands work in EN and AR (createSphere, createBox, createCylinder); every model request overflowed (4166-4344 >= 4096) or failed with state 7; after repeated overflows the AI process crashed natively.
- Stage 3 full try 2 still running; FULL stage 2 NPU rerun 47963374981 still running.

### 2026-12-08 ~05:15 Cairo
- FIRST REAL PHONE NPU RESULT (owner's S25 Ultra, stage 2 APK v2 run 47748468756 with the audio fix): installed with SAI (after freeing space; an earlier try failed: needs 3.76 GB, only 2.79 GB free), unpacked the model, and loaded it: "Model ready · Gemma 4 E2B on the NPU · reads pictures" -> the audio fix WORKS.
- But every request (even a plain question) was routed to team mode (Agent 1) and failed: with grammar on "LiteRtLmJniException Status Code 13 ... Task failed with state 7"; with grammar off "Status Code 3: Input token ids are too long ... 4166 >= 4096". Root causes: (1) the agent/worker prompt (system + skills) is 4,166 tokens > the NPU build's 4,096 context; (2) routing sends every message to team mode, against the owner's rule (team mode only when he asks). Sent to agent 4 to fix (single requests on the main conversation; trim the worker prompt to fit with a token guard) and build a new phone APK.

### 2026-12-08 04:42 Cairo
- Stage 3 full try 2 still running on Kaggle (no operator change note). FULL stage 2 NPU rerun 47963374981 still running (~1 h 10 min in). A server restart stopped agent 3 at ~02:07 UTC; agent 1 resumed it at 02:42 UTC (watch 47963374981, split if near the 6 h limit). Agent 3 7ae9e0ef: the bundle now also ships the generator's *_default_adapter.bin.

### 2026-12-08 03:40 Cairo
- No change: stage 3 full try 2 running on Kaggle (no new operator note since 23:31 UTC = no change); FULL stage 2 NPU rerun 47963374981 running (agent 3 head d5d7d38d). Waiting for the owner's /genie screenshot from APK 47958249983.

### 2026-12-08 ~03:50 Cairo
- Agent 3: FULL stage 2 run 47949036422 got through the hard part: the full 35-layer E2B Genie graph (AR-128 / CL-8192, real weights) exported with stage 2's adapter on all 345 SHA modules. Then the disk filled at the creator and calibration found 0 rows (tokenization bug). Fixed (fail loudly on 0 rows, tar removed, swap 32 GB). Rerun 47963374981 -> artifact qairt-npu-stage2, ETA ~4-5 h; risk = 6 h job limit (then AR-128 and AR-1 split into two jobs). Smoke bundle with the 4 adapters = run 47955101758 (1.92 GB).

### 2026-12-08 ~03:15 Cairo
- NPU TEST APK WITH THE 4 ADAPTERS for the owner: run 47958249983, artifact apk-model-genie-47955101758-qairt-npu-smoke (base.apk 130 MB + split_model0 2.47 GB, SAI; ~5 GB free). Agent 3's smoke build (run 47955101758) + 4 adapters (worker/retry/judge/plan, 6.7 MB each). Replaces the base-only APK 47940517069. /genie in the AI chat prints load/unpack/RAM and per turn seat, adapter switch us, query ms, tok/s, errors. Emulator install + unpack OK; not verified on a phone. base_default_adapter.bin is not in the bundle; if Genie asks for it the error shows in the chat.

### 2026-12-08 02:37 Cairo
- No change since ~02:15: stage 3 full try 2 running on Kaggle; FULL stage 2 NPU rerun 47949036422 and smoke rerun 47955101758 running (agent 3 a761e69e: live key-line logs + memory ticks).

### 2026-12-08 ~02:15 Cairo
- STAGE 3 FULL try 2 (solidsketch-lora-g v2, T4 x2) is RUNNING (owner's Kaggle screenshot at ~23:41 UTC: "Running: 10m"); it passed the point where try 1 failed. Dataset solidsketch-lora-z-final Successful.
- CORRECTION: the first NPU test APK (run 47940517069) has the BASE model only (base.apk 130 MB + split_model0 2.45 GB, ~5 GB free needed): agent 3's rerun artifact 47931729487 had no lora-<role>.bin and no default adapter file. /genie still tests Genie load, speed and memory on the phone; no adapter switching yet.
- Agent 3: adapter fix (OIHW -> HWIO, e39821ad) went into smoke run 47945705468, whose runner was lost after 1 h with no log; rerun 47955101758 streams logs live. FULL stage 2 first run 47932972271 DIED in the fp32 export (runner shutdown, likely memory); fixed (drop the ~11 GB fp32 token/PLE tables, unused because host LUTs feed the graph; swap 48 GB; memory ticks) -> rerun 47949036422 (artifact qairt-npu-stage2), ETA 4-6 h; it started before the HWIO fix, so if its adapter step misses only the ctx-bin step is rerun. Genie config lora-version 2.

### 2026-12-08 01:36 Cairo
- STAGE 3 FULL: try 1 left the queue and FAILED after 1.3 min (stage 2 merged OK, then TypeError in stats(picked): grpo.py's answer()/score() shadowed the inlined hard.py's). Operator fixed it (hard.py in its own namespace; grpo 57/57, hard 18/18) and pushed try 2 = lora-g v2 on T4 x2 (run 47944893268) at ~23:31 UTC; it is queued again. Tries left for step 7: 1.
- FIRST NPU TEST APK FOR THE OWNER: run 47940517069 (stage5 13092a2d), artifact apk-model-genie-47931729487-qairt-npu-smoke (2.58 GB zip: base.apk + split_model0/1, SAI). It packs agent 3's smoke bundle WITH the 4 lora-<role>.bin (rerun 47931729487 success); the owner types /genie in the AI chat: first run unpacks ~4 GB, loads Genie, puts the 4 seats on the NPU, and prints in the chat load ms, unpack s, app PSS + free RAM, and per turn seat, applyLora us, query ms, tokens/s, errors (no adb needed). 10-layer random-weight smoke model: answers are garbage; it tests load, adapter switching and speed. Needs ~8 GB free. Emulator install/unpack check passed; not verified on a phone.
- Agent 3: FULL stage 2 build 47932972271 still running; adapter weight layout for the ctx-bin sections being fixed (OIHW -> HWIO, e39821ad).

### 2026-12-08 00:34 Cairo
- No change since 00:25: stage 3 full still QUEUED (~5 h; operator pull 47934094151 at 22:28 UTC); full stage 2 NPU build 47932972271 and smoke rerun 47931729487 running; agent 4 starting the APK path with the smoke bundle.

### 2026-12-08 00:25 Cairo
- Agent 3 (resumed after another server restart ~22:15 UTC): smoke bundle artifact qairt-npu-smoke (run 47926529873, 2.99 GB: genie_config.json with lora block, base.bin SM8750 938 MB 10-layer random-init, base_default_adapter.bin, tokenizer.json, embedding + PLE LUTs); the 4 lora-<role>.bin were missing (ctx-bin generator refused int64 index tensors) -> fixed rerun 47931729487. FULL stage 2 DISPATCHED: run 47932972271 -> artifact qairt-npu-stage2: 35 layers, real E2B weights, stage 2 adapter mapped onto the SHA convs in all 4 role slots, CL 8192, AR-128 + AR-1 weight-shared, a16w8 calibrated on z2c train rows only. ETA 4-6 h if first try passes; risks: 6 h runner limit (split if hit), memory/disk, multi-DLC weight-sharing arguments.
- Agent 4 told to start the arm64 APK path with the smoke bundle now.
- Stage 3 full still QUEUED on Kaggle (~5 h).

### 2026-12-07 23:50 Cairo
- AGENT 3 MILESTONE (run 47921587541): the whole QAIRT chain passes on the Genie-layout graph (qai-hub-models gemma4 template, tiny 10-layer, random init, AR-128 / CL-4096) with 4 Conv LoRA roles on q/k/v_proj_sha + o_proj_conv (100 attach points): creator, converter, quantizer (a16w8) all pass. Output = SM8750 / HTP v79 context binary base.bin, 938 MB; qnn-context-binary-utility lists graph "base" with 19 inputs (Genie names + lora_alpha). Gap: per-role encodings need AIMET encodings per use case (qairt-lora-importer KeyError quant_overrides); for now the adapters are weights-only use cases on shared encodings; per-role AIMET encodings come with the full stage 2 build. Running: 47926529873 = ctx bin with the 4 adapter sections + flat bundle artifact qairt-npu-smoke for agent 4. Next: full E2B (35 layers, real stage 2 weights, CL 8192, AR-128 + AR-1) -> qairt-npu-stage2, then vision.

### 2026-12-07 23:32 Cairo
- Stage 3 full (solidsketch-lora-g v1): still QUEUED on Kaggle T4 x2 (~4 h; operator pull 47923008811 at 21:30 UTC; nothing failed). Next pull ~22:30 UTC.
- Agent 3 (qairt-npu head 71197562): npu-smoke on the Genie-layout graph: creator + converter OK (run 47916571776); calibration now feeds the creator's LoRA alpha inputs 71197562; trunk_lora names attach points from the Conv weight initializers (the template graph has no module scopes) d0e55c88. Next: quantizer -> SM8750 ctx bin -> qairt-npu-smoke.
- Agent 4: waits for qairt-npu-smoke.

### 2026-12-07 22:30 Cairo
- Stage 3 full (solidsketch-lora-g v1): still QUEUED on Kaggle T4 x2 (~3 h; operator pull 47911316788; nothing failed). Next pull ~21:30 UTC.
- Agent 3 (qairt-npu head 180560a7): trunk probe runner died silently once (run 47901647490) -> 28 GB swap + streamed log + memory ticks 4b15eb3f; random init for the cut graph 58ed3af8; npu-smoke now = Genie-layout tiny E2B (qai-hub-models gemma4 template) + 4 Conv LoRA roles on the SHA projections -> creator 180560a7 (next: converter/quantizer/ctx bin -> qairt-npu-smoke for agent 4).
- Agent 4: waits for qairt-npu-smoke.

### 2026-12-07 21:28 Cairo
- Stage 3 full (solidsketch-lora-g v1, run 47878833239): QUEUED on Kaggle T4 x2 since ~17:28 UTC (operator pull 47890627318 at 18:29 UTC; nothing failed). Next pull ~19:30 UTC.
- A server restart stopped agent 3 at ~18:33 UTC; agent 1 resumed it at 19:27 UTC. Its last commit b5d204fa (trunk probe at 10 layers, 2 full-attention blocks, so KV-shared layers find their source layer).
- Agent 4: waits for qairt-npu-smoke.

### 2026-12-07 20:25 Cairo
- STAGE 3 FULL PUSHED (operator 17:30 UTC): picks 158ea815 81315950 3b2924b2 be91fe90 clean (hard 18/18, grpo 55/55); run 47878833239 (plan=train-stage3): stage 2 marked COMPLETE (348/348), dataset solidsketch-lora-z-final created, kernel solidsketch-lora-g v1 pushed on T4 x2 (300 hard prompts, ~75 steps, MAX_NEW 128, temp 1.2). Only GPU kernel. No later operator note (writes only on change).
- Agent 3 (qairt-npu head ad85ca69): smoke QMODE none first (adapter_only needs per-use-case AIMET encodings), base ctx bin for SM8750 76f1727f; trunk probe deps (opencv-python-headless, Apache-2.0) c3e42541 and a PreSplit constructor fix ad85ca69.
- Agent 4 (stage5 0de670dc): phone APK plan apk-model-genie-<run>-<artifact> committed; waits for qairt-npu-smoke.

### 2026-12-07 19:50 Cairo
- Agent 3: 2-layer smoke run 47885126349: qairt-lora-model-creator OK (4 role safetensors, 1.38 MB each, + lora_tensor_names) and qairt-converter OK. Learned: per-role encodings (adapter_only) need AIMET encodings per use case, and the LoRA branch must be Conv->Mul->Conv; shared encodings (mode none) for now. Quantizer fails on a GatherND in the naive export; the Genie layout has no in-graph embedding gathers, so the smoke moves onto the template graph. Trunk probe (qai-hub-models gemma4 template, 10 layers, local CPU) builds; run 47889274353 prints the Genie I/O spec + split ONNX. Next: template graph + Conv LoRA -> creator/converter/quantizer -> SM8750 ctx bin -> qairt-npu-smoke bundle for agent 4.

### 2026-12-07 19:24 Cairo
- Stage 3 FULL (300 hard prompts) pick line is in PIPELINE "## Now" since 17:05 UTC; the operator's 17:25 UTC run should pick and push it (one GPU kernel). Kaggle idle until then.
- Agent 3 (qairt-npu head 39500cce): PEFT scope mapping fixed for attach points af12e61f; LICENSES rows for qai-hub-models / aimet-onnx (BSD-3) and transformers (Apache-2.0) as build-time tools 56252c14; trunk probe: E2B through qai-hub-models 0.68.0 templates/gemma4, tiny 4-layer, local CPU, prints the Genie I/O spec 39500cce.
- Agent 4: idle until agent 3's first artifact (qairt-npu-smoke) for the arm64 APK path test.

### 2026-12-07 19:15 Cairo
- LEAK FINDING (agent 4, run 47873692589): the 8 frozen rows are held-out samples of the frozen dev set (l_bracket 121/025/199/050/056, plate-171, crank_shaft-035, bolt_nut-105; already among the manifest's 18 known held-out leaks). Stage 2: YES, each was once in the stage 2 training file (solidsketch-ai-train-z2c). Stage 1: no exact match (bolt_nut-105 has 2 near-template matches). Stage 3 smoke: no. Stage 3 full: no (left out, gate 0). Affected: stage 2's score on the 150 held-out turns and every stage scored on them (up to +8, or +18 with the other known leaks). Fair number = held_out_clean (132 turns); reported from now on (rule added to PIPELINE). Zero-to-CAD and test sets unaffected.

### 2026-12-07 19:05 Cairo
- Agent 4: stage 3 hard prompts ready on branch stage3-hard (158ea815 81315950 3b2924b2 be91fe90; check run 47871830064): 300 of 20,236 training rows = 180 fixes from the 4 fix kinds stage 2 fails most (fail rate 0.25-0.57 on its 150 eval turns) + 55 task + 65 right rows with the longest answers; leak gate 0 (8 frozen rows found in the pool and dropped; agent 1 asked whether they were used in earlier stages); kernel matches the 300 by id. MAX_NEW 128 fits (answers <= 120 tokens, median 68). Temperature 1.2 (full only). Estimate 330-410 s/step -> 6.9-8.5 h for 75 steps; session 2 = rest + eval + 4 roles ~4.6-6.8 h, under the 11.5 h guard. Tests hard 18/18, grpo 55/55. Pick line written in PIPELINE "## Now" for the operator.
- Phone APK: OpenCASCADE arm64 was not a blocker (cached in apk-model.yml); plan apk-model-genie-<run>-<artifact> on stage5 builds an arm64 debug APK with libGenie + agent 3's bundle in split APKs (SAI); waits for agent 3's artifact (smoke bundle asked for an early path test).

### 2026-12-07 18:50 Cairo
- OWNER (~16:30 UTC): stage 3 full = ~300 hard prompts + MAX_NEW 128 + higher temperature (~7 h over 2 sessions, roles in session 2); agent 4 prepares the prompt set/config, then agent 1 writes the operator pick line. Kaggle is idle meanwhile.
- OWNER (~16:40 UTC) DELIVERABLES: three links: (1) FULL stage 2 QAIRT NPU build (agent 3, artifact qairt-npu-stage2), (2) FULL stage 3 QAIRT NPU build (agent 3, qairt-npu-stage3), (3) agent 4's final arm64 debug APK running the stage 3 build via Genie. Told the owner: (1) ~Thu 10-Sat 12 Dec, (2) ~1 day after (1) if stage 3 has finished, (3) right after (2).
- Agent 3: the Genie tensor-name risk is SOLVED from 2 agreeing sources: the SDK ships Genie's engine source (examples/Genie/.../qnn-htp: nsp-model.hpp, nsp-graph.cpp) and qai-hub-models v0.68.0 templates/gemma4 (BSD-3). Names: inputs_embeds + per_layer_inputs (host LUTs) or input_ids; attention_mask, swa_attention_mask; position_ids_cos/sin, swa_position_ids_cos/sin; per-head KV past_key_{L}_h{h}_in/_out, past_value_{L}_h{h}_in/_out (swa_ prefix on sliding layers; non-shared layers only); logits. Qualcomm's HF E2B bundle is GGUF only; libGenie strings gave only the config schema. APPROVED plan change: build the trunk with the qai-hub-models gemma4 template (local CPU, no AI Hub cloud) + our QAIRT LoRA chain; needs aimet-onnx + transformers 5.10; trunk estimate cut from ~3-5 to ~2-3 days. Smoke: creator past the KeyError; attach-name mismatch (PEFT scope prefix) fixed, rerun 47871353868.

### 2026-12-07 18:22 Cairo
- STAGE 3 SMOKE FINISHED (operator 15:55 UTC, train-pull 47854609287): ran end to end on Kaggle T4 x2 with no error (stage 2 merged, eval, 1 GRPO step with backward, save, eval): stage 2 on 16 turns 15/16 exact, reward 2.628/3.0, same after 1 step. Smoke time guard fixed 248b7479 (grpo 50/50). Operator picked for step 7: 1aa9e3a (as 7fc5b452, Zero-to-CAD parts only), 96e956de, 297c8afe; tests OK (app_format 16/17, the same AiService check failed before). No GPU kernel running.
- OWNER DECISION NEEDED before stage 3 full: (1) speed 330 s/step on T4 x2 -> full 1,200 prompts = 300 steps = ~27.5 GPU h (~5 sessions, nearly the weekly ~30 h quota), and the 4 role adapters would be skipped by the time guard in session 1; options: fewer prompts (300 = 75 steps ~7 h, 2 sessions), shorter answers (MAX_NEW 256 -> 128), or full over ~5 sessions. (2) in the smoke step all 4 answers per prompt got the same reward (frac_reward_zero_std 1, loss 0): GRPO learns nothing from prompts stage 2 already solves -> use harder prompts (where stage 2 fails) or higher temperature. Agent 1 recommended to the owner: ~300 HARD prompts + MAX_NEW 128 + higher temperature; roles then run in session 2 (~7 h GRPO + ~2-3 h roles).
- Agent 3 (qairt-npu b7512e63): attach-point keys fixed (module name-scope segment); probe job for the Genie I/O names (creator parser source, libGenie strings, SDK gemma4 mentions, genie-t2t-run help, Qualcomm HF Gemma bundles).

### 2026-12-07 17:45 Cairo
- OWNER (~15:30 UTC): extra role adapters only after the 4 trained ones are measured on the 16 team cases. Agent 1 told the owner the NPU build link is likely Thu 10 - Sat 12 Dec if nothing big blocks (stage 2 base with untrained adapters; trained adapters come from the full stage 3 run).
- Agent 3: qairt-lora-model-creator now reads our files (base ONNX + 4 role ONNX + adapter JSONs + attach map + YAML); 2 schema errors fixed (absolute paths, the 'rank' key); try 3 on attach-point names = run 47860809788. Vision: the SDK gives a ready Genie layout (gemma4-lmm/gemma4-image-encoder.json: one ViT context binary, 48x48 patch grid, pooling 3, with a text-encoder LUT + text-generator config AR-128/AR-32, CL 4096, SWA 768); needs E2B's vision tower as fixed-size ONNX -> converter -> context binary, no LoRA; ~1 extra day after the text model works. Audio dropped. Biggest open risk: the exact tensor names Genie's Gemma 4 engine binds (embeddings, per-layer embeddings, RoPE, KV); configs only give prefixes past_/swa_ and the mask names; searching SDK docs/samples.

### 2026-12-07 17:20 Cairo
- OWNER (~15:00 UTC, PIPELINE 1c9c2e42): the QAIRT NPU build = text decoder + 4 LoRA slots + the VISION encoder (gemma4-lmm); NO audio (it broke the phone NPU load before).
- Stage 3 smoke try 2: still QUEUED (~12 h 50 min). Operator 14:29 UTC pull 47841867225: same.
- Agent 3 (qairt-npu head 6a87d1b3; resumed after the ~14:45 UTC server restart): documented LoRA v3 flow on the smoke (base ONNX + one ONNX per role, adapter JSONs, attach-point map, lora.yaml with absolute paths) 998b139b/73427e63; pulled the SDK's Gemma 4 image-encoder Genie config + docs on tensor names 6a87d1b3; CI 47852216124 running. Full E2B export not started yet (unblocking qairt-lora-model-creator first).
- Agent 4 (stage5 af9bb3cc): Genie runtime done (keeps the build's lora block); waiting for agent 3's binaries.

### 2026-12-07 16:45 Cairo
- OWNER: build the FULL stage 2 E2B for the NPU now, fitted to Qualcomm's full Gemma 4 E2B Genie layout, with the 4 role adapter slots; the 2-layer smoke only where it unblocks the full build. Sent to agent 3; recorded in PIPELINE.

### 2026-12-07 16:40 Cairo
- Agent 4 (stage5 af9bb3cc): Genie runtime wired behind the debug switch: AiGenie.kt (plugs into AiLlama: same 4 seats and Gemma 4 format; applies the role adapter only on a role change, resets the dialog each turn, "Tool error" if a swap fails; config from agent 3's genie_config.json + lora-<role>.bin); SsGenie + ss_genie_jni.cpp (libss_genie.so dlopens libGenie.so at run time, so the app starts without it); debug command `ai-genie <dir> <tries> [all]`; scripts/fetch_genie.sh (libGenie.so into debug jniLibs only, git-ignored; release has none); CI plan genie-check; LICENSES.md row (Qualcomm AI Stack License). Tests: AiGenieTest 6/6 (fake runtime); run 47839524451 builds libss_genie.so against the SDK's GenieDialog.h, loads on x86_64 and fails cleanly with "dlopen libGenie.so not found" (expected: no x86_64 libGenie). NOT VERIFIED: arm64 APK with libGenie (CI builds x86_64; arm64 needs OpenCASCADE arm64), engine name "primary" for applyLora, the lora block key names, anything on the NPU. Next: agent 3's context binary + 4 adapter files -> arm64 debug APK -> owner runs ai-genie on the S25 Ultra.

### 2026-12-07 16:25 Cairo
- Agent 3 2-hour report (qairt-npu): reached = QAIRT 2.52.0 SDK on CI (sdk.sh, test 6/6, tools run with libc++/libunwind/jsonschema); QAIRT licence row in docs/LICENSES.md; a 2-layer Gemma 4 text-decoder smoke with 4 PEFT role adapters exports to ONNX via the dynamo exporter (HTP-friendly ops); the SDK's examples/Genie/configs/gemma4/gemma4-e2b-htp.json = Genie supports Gemma 4 E2B on HTP (one weight-shared AR-128 + AR-1 binary, context 8192, SWA 512, embeddings as host LUTs) -> target layout. BLOCKED at qairt-converter --lora_weight_list (run 47841460871: "updatable tensors not tracked"): LoRA v3 needs qairt-lora-model-creator first (base ONNX + one ONNX per adapter + YAML + pytorch2onnx map -> max-rank graph); next try. Realistic ETA: smoke with LoRA end to end ~1 day; the real E2B trunk in Genie's layout (host embeddings, KV/SWA I/O, MHA->SHA, model split) + quantize + context binary: 3-5 more days. Nothing verified on the phone.

### 2026-12-07 16:18 Cairo
- Stage 3 smoke try 2: still QUEUED (~11 h 45 min). Operator 13:28 UTC: same; the stage3-roles picks wait for the smoke to pass.
- Agent 3 (qairt-npu head f9b84406): QAIRT job setup fixes (libunwind, safetensors, kaggle CLI) 743a8a33; AR-1 smoke export with an explicit attention mask f0f0280f; falls back to the dynamo ONNX exporter (TorchScript hit ComplexDouble) and dumps the SDK's Gemma 4 E2B Genie config f9b84406; CI 47839244982 running. The ONNX export of E2B is not through yet.
- Agent 4 (stage5 head 95db6e8f): NPU LoRA runtime: Genie behind the debug switch (AiGenie, role adapter applied on change); build 47839503319 + emulator check 47839524451 running (Genie cannot run on the emulator; this checks build/wiring only).

### 2026-12-07 15:50 Cairo
- Agent 4 licence result (run 47837171197): QAIRT SDK = Qualcomm "AI Stack License"; clause 1(iv) allows distributing the software in object code "as incorporated in Your software application" (not standalone); keep notices, no reverse engineering, no high-risk use, export terms. Agent 4's reading: bundling libGenie.so in the debug APK is allowed (not legal advice; OWNER must confirm before any public release). The SDK ships Genie configs gemma4/gemma4-e2b-htp.json and gemma3/gemma3-1b-htp.json (Genie supports E2B and the 1B on HTP); LoRA with these Gemma configs NOT VERIFIED.
- Agent 1: GO for the Genie JNI in parallel with agent 3's convert (debug build only, licence row in docs/LICENSES.md, fake-runtime tests).

### 2026-12-07 15:40 Cairo
- Agent 4 QAIRT 2.52 inventory (run 47834403829): libGenie.so (11.9 MB, aarch64-android) is in the SDK zip but NOT in the Maven qnn-runtime:2.52.0 AAR the app ships (we would bundle it ourselves). All LoRA tools present (qairt-converter, qairt-quantizer, qairt-lora-importer, qnn-context-binary-generator/-utility). The SDK ships Genie LoRA configs (llama3-3b loraV1/V3) AND Gemma 4 example configs (gemma4-lmm, gemma4-audio) -> passed to agent 3 (may de-risk the E2B export). Licence = LICENSE.pdf, POM names it "Qualcomm AI Hub Model License"; text extraction run 47837171197; Genie JNI on hold until read. Agent 4 cancelled its own run 47826561926 before any upload because its mode name ("train-npu...") also matched the operator's NPU export step; renamed.

### 2026-12-07 15:25 Cairo
- Agent 4, 16-case BASELINE (run 47820433504: host llama-server, stage 2 GGUF + 4 UNTRAINED role adapters, app team code on the emulator): 1/16 pass, and the only pass is case 6 "extrude 40x20 rect, copy twice", which takes the exact-phrase path with no model in it. Fails: 5 flange cases, bushing, L bracket, disc, plate and the 5 AR cases; in every fail the worker gives text or a wrong call, so the size check fails. Time 19-97 s per case (avg ~56 s: plan ~10 s, worker try 1 ~41 s for the 2.7k-token prompt prefill, retries ~2 s with the prompt cache). Server RSS 4.57-4.63 GB, app PSS 249-255 MB. This is the reference to beat once the role adapters are trained.
- In-app CPU run 47807001227 failed (emulator prefill ~2.5 s/token, case 1 timed out at 2,300 s). llama.cpp work is closed (baseline done). QAIRT inventory 47826561926 still running.

### 2026-12-07 15:16 Cairo
- OWNER: status every 60 min now (usage limit); agents save tokens. Owner wants agent 3's QAIRT build as fast as possible (ideally ~2 h; agent 1 told him the full path likely takes longer; agent 3 reports at ~13:15 UTC + 2 h what was reached).
- Agent 3 (branch qairt-npu): step 1 tools/npu_qairt/sdk.sh (QAIRT 2.52.0.261104 zip) 8740c390; first CI try failed on the version check (sdk.yaml says 2.52.0) -> fixed in 7598cfa2 (compare 3 parts, test 6/6) + step 2a toolchain started; CI 47828627904 running.
- Agent 4 (stage5 f86efb20): QAIRT 2.52 inventory job (licence text, redistribution lines, libGenie) committed; CI 47826561926 running. 16-case host run 47820433504 and in-app run 47807001227 still running.
- Stage 3 smoke try 2: still QUEUED (~10 h 45 min).

### 2026-12-07 15:05 Cairo
- OWNER (~13:00 UTC, PIPELINE c07f14ee): APPROVED a second NPU build path with Qualcomm tools (ONNX -> QAIRT 2.52) for LoRA on the NPU. Owners: agent 3 = build path (branch qairt-npu, tools/npu_qairt/, CI CPU only); agent 4 = runtime (Genie JNI, debug) + 16 team tests + Qualcomm licence check; operator = dispatch/monitor CI jobs.
- Agent 3 (resumed) plan: (1) qairt-sdk ~1 h: download QAIRT 2.52.0.261104 (same zip as sdk-qualcomm 2.4.1), size/sha, list tools + libGenie, licence text into docs/LICENSES.md (gate before any APK); (2) onnx-export ~1 day, highest risk: stage 2 merged E2B text decoder only, HF+PEFT with 4 placeholder rank-16 role adapters, Linear as 1x1 Conv (LoRA v3), static shapes AR-128 prefill + AR-1 decode, context 2048/4096, KV cache as graph I/O, swap + layer-by-layer export; (3) convert + quantize ~1 day: qairt-converter --lora_weight_list, qairt-quantizer a16w8 with training-only calibration, qairt-lora-importer; (4) context binary ~0.5 day for SM8750 / HTP v79 with --adapter_weight_config, sections listed + sizes. Total ~3-4 CI days if nothing blocks.

### 2026-12-07 14:54 Cairo
- No change: stage 3 smoke try 2 still QUEUED (~10 h 25 min). 16-case host run 47820433504 and in-app E2B run 47807001227 still running. Agent 4 is on the NPU LoRA step 2 (CI inventory + ONNX/LoRA compile-only export). No owner decisions.

### 2026-12-07 14:50 Cairo
- OWNER (~12:40 UTC, PIPELINE 7e3492f9): the role LoRAs must run on the NPU (QAIRT 2.52 / Genie); llama.cpp only as test/fallback. Owner also asked agent 4 to finish the 16 team tests.
- Agent 4 NPU LoRA feasibility (official QAIRT docs): QAIRT has LoRA v1/v2/v3 since 2.34 (HTP only); adapter switch without reloading the base (hot/cold switch); Genie APIs GenieDialog_applyLora / setLoraStrength + a `lora` config section; per-adapter AIMET encodings; base and adapters must use the same SDK (2.52). Our litert-torch .litertlm path has no LoRA hooks -> new path: HF+PEFT -> ONNX -> qairt-converter --lora_weight_list -> qairt-quantizer -> qairt-lora-importer -> qnn-context-binary-generator --adapter_weight_config (base context binary + one section per adapter; v3 needs Linear as 1x1 Conv); runtime = Genie (libGenie.so) via JNI. Risks: E2B (per-layer embeddings, shared KV) through the QAIRT LLM flow is unproven (Qualcomm's example is Llama 3.2 3B); the Genie licence/libraries are not yet read; a second NPU base build. Only the phone can show the real switch time, speed and quality.
- Agent 1 started step 2's low-risk parts: (1) CI inventory of the QAIRT 2.52 zip (licence, libGenie, tools); (2) ONNX + LoRA export of the stage 2 E2B with compile-only context binaries for SM8750. Genie JNI waits for (1) licence OK and (2) E2B converts.
- 16 team cases: host run 47820433504 running since 12:28 UTC; in-app E2B run 47807001227 still running.

### 2026-12-07 14:32 Cairo
- Stage 3 smoke try 2: still QUEUED (~10 h); operator pull due ~12:30 UTC.
- Agent 4: host-server run 47814166066 FAILED after only 1 of 16 cases (adb shell swallowed stdin); fixed in e02f153f (cases read on fd 3; llama answers added to the team report); rerun next. e72530cd (free the GRPO optimizer state) also on stage5. In-app E2B run 47807001227 still running.

### 2026-12-07 14:30 Cairo
- OWNER (~12:20 UTC, PIPELINE 8c20348e): the 4 role adapters (setup B) are trained WITH the full stage 3 run (same kernel, on the stage 3 model); the queued smoke stays.
- Agent 4: ready on branch stage3-roles (cut from ai-agents-skills 8c20348e): commits 96e956de (roles_phase.py, multiturn.py, test, grpo.py hook, stage3.sh) and 297c8afe (free the GRPO optimizer state before the roles); tests 5/5 roles + 46/46 grpo. After GRPO the kernel merges the stage 3 LoRA, then trains plan -> judge -> retry -> worker (LoRA r16, language model only, 2 epochs, multi-turn loss), data solidsketch-ai-train-s5w/roles-gemma4-e2b. Estimate ~8.3-9 h total on 2xT4 (GRPO <= 5.6 h + roles ~2.1-2.8 h + save), under the 12 h session; a time guard skips a role rather than cutting it (a skipped role goes in one follow-up kernel). PIPELINE "## Now" has the pick line for the operator.
- Stage 3 smoke try 2: still QUEUED (~10 h). Setup B emulator runs 47807001227 (in-app) and 47814166066 (host server) still running.

### 2026-12-07 14:10 Cairo
- Stage 3 smoke try 2: still QUEUED (~9 h 40 min); next operator pull ~12:30 UTC.
- Agent 4: build 47811986734 (AiLlamaRemote) = success; emulator run 47814166066 running (likely llama-host-e2b: llama-server on the runner host + app team code on the emulator, 16 team cases); in-app E2B run 47807001227 still running. No owner decisions.

### 2026-12-07 13:47 Cairo
- Stage 3 smoke try 2: still QUEUED (~9 h 15 min). Operator train-pull 47810033592 at 11:27 UTC: same, nothing failed; next ~12:30 UTC.
- Agent 4 (stage5 e823d87c): llama-server path for emulator runs committed (AiLlamaRemote: same seats/formats, per-request role adapter); build 47811986734 running, then plan llama-host-e2b. In-app E2B run 47807001227 still running (expected slow on the emulator CPU).

### 2026-12-07 13:35 Cairo
- Agent 4: 1B in-app llama run 47795360246 FAILED on time. Mechanics work: 1B GGUF + 4 adapters load in 1.3 s, each adapter 19-27 ms, swap 1-3 ms, PSS 1.49 GB. But the emulator's x86 CPU prefills ~1 token/s (256-token chunk ~225 s) and a worker turn is 2.7-4.6k tokens -> 40+ min per turn. Bug found and fixed: 2nd-turn prompt exceeded n_ctx 4,096 -> now 8,192. The E2B in-app run 47807001227 will hit the same CPU limit.
- New plan for quality: llama-host-e2b-<run>: llama-server on the runner host (native AVX2) with the same GGUF + 4 role adapters; the app's own team code on the emulator talks to it through adb reverse (AiLlamaRemote: same seats, chat format, per-request role adapter). Cases: 6 emulator team cases + 10 frozen team cases (5 EN / 5 AR), 1 try per step; per case pass/fail, s/case, server RSS, app PSS. The in-app path stays for RAM/swap numbers and the phone.

### 2026-12-07 13:25 Cairo
- Stage 3 smoke try 2: still QUEUED (~8 h 50 min).
- Agent 4: build 47804227859 with the Kotlin chat formats = success; setup B emulator rerun 47807001227 running; 1B rerun 47795360246 still running. No owner decisions.

### 2026-12-07 13:04 Cairo
- Stage 3 smoke try 2: still QUEUED (~8 h 30 min).
- Agent 4: setup B emulator run 47795353384 FAILED: llama.cpp's chat-template parser produced an EMPTY prompt for the stage 2 GGUF; fixed in df666dc0 (Gemma 3 / Gemma 4 chat formats written in Kotlin); rerun next. 1B rerun 47795360246 still running.
- A server restart stopped agent 4 at ~11:03 UTC; agent 1 resumed it with SendMessage.

### 2026-12-07 12:41 Cairo
- No change: stage 3 smoke try 2 still QUEUED (~8 h 10 min; operator note still 09:30 UTC, it writes only on change). Agent 4's emulator runs 47795353384 (setup B, stage 2 GGUF + 4 adapters, 6 team cases) and 47795360246 (1B rerun) still running. No owner decisions.

### 2026-12-07 12:25 Cairo
- Agent 4: stage 2 -> GGUF rerun 47791178234 PASSED: 205/205 stage 2 LoRA pairs merged, base = 3.43 GB Q4_K_M GGUF, 4 untrained role adapters as GGUF at 10.7 MB each (200 tensors, 100 layers) = the E2B adapter -> GGUF path works.
- Running on the emulator: 47795353384 = setup B (stage 2 GGUF + 4 adapters, all 4 seats, the 6 team cases); 47795360246 = Gemma 3 1B workers rerun. Both start with a llama speed bench and per-chunk prefill timing.
- 1B failure detail: model + adapters loaded in 1.2 s (adapters 19-26 ms each, PSS 1.49 GB), but the first worker turn did not finish in 43 min; the new timing will show why.

### 2026-12-07 12:19 Cairo
- Stage 3 smoke try 2: still QUEUED (~7 h 50 min); next operator pull ~10:30 UTC.
- Agent 4: build 47792431167 (llama runtime with prefill timing + ai-llama-bench) = success; two emulator checks running (47795360246, 47795353384). Agent 1 asked agent 4 for a progress line (stage 2 -> GGUF rerun result, 1B prefill timing).
- No owner decisions since 11:35.

### 2026-12-07 11:57 Cairo
- Stage 3 smoke try 2: still QUEUED (~7 h 25 min); next operator pull ~10:30 UTC.
- Agent 4: the Gemma 3 1B llama emulator test 47781882499 FAILED on the team case "flange then copy": after 2,600 s no llama turn came back (llama turns []); the likely cause is the slow prompt prefill of the ~3.3k-token worker system prompt on the emulator CPU. Agent 4 added prefill-chunk timing, a prompt-vs-context warning and the debug command ai-llama-bench (ebae3944); build 47792431167 running. Stage 2 -> GGUF: rerun after the tower fix; emulator check 47791178234 = success.

### 2026-12-07 11:35 Cairo
- OWNER (PIPELINE 6f26bf5e): GPU order = stage 3 -> stage 4 -> the 4 role adapters on our stage 2 model (setup B, 2xT4, ~6-9 h) -> the 4 Gemma 3 1B role adapters (setup A, ~3 h) -> stage 5.
- Stage 3 smoke try 2: still QUEUED (~7 h). Operator train-pull 47789980533 at 09:30 UTC: same; it asked agent 1 whether the long queue needs a decision -> the owner already chose (10:40 Cairo) to keep waiting on T4. Next pull ~10:30 UTC.
- Agent 4: stage 2 -> GGUF job 47787486203 FAILED (the untrained adapters targeted the vision/audio towers, Gemma4ClippableLinear); fixed in 5d972dcf + 57ec5dea (language model only, as train.py); rerun under way. The 1B llama emulator test 47781882499 is still running.

### 2026-12-07 11:13 Cairo
- Stage 3 smoke try 2: still QUEUED on Kaggle T4 x2 (~6 h 40 min). The operator ran at 08:25 UTC (2 min, nothing changed, so no new note); next run 09:25 UTC.
- Agent 4 (stage5 6b7d55d5): setup B prep committed; stage 2 -> GGUF job 47787486203 and the Gemma 3 1B llama emulator test 47781882499 are both still running.
- No owner decisions since 11:05.

### 2026-12-07 11:05 Cairo
- OWNER: the 4 role LoRAs go on OUR stage 2 model (Gemma 4 E2B + stage 2 LoRA, merged), tested on the team tasks the current way: 1 chat + 3 workers.
- Agent 4 seat mapping (one model, adapter swapped per seat): chat/liaison -> PLAN, worker try 1 -> WORKER, worker try 2+ -> RETRY, reviewer -> JUDGE. Setup B = stage 2 model as GGUF in the in-app llama.cpp with all 4 seats; setup A = stage 2 coordinator + 4 merged Gemma 3 1B copies (built after the 1B adapters are trained).
- Done on stage5: debug switch `ai-llama <dir> <tries> gemma3|gemma4 [all]`; CPU job train-stage2-gguf run 47787486203 (merge the stage 2 adapter from solidsketch-lora-z, convert to GGUF Q4_K_M, plus 4 untrained role adapters as GGUF = first proof of E2B adapter -> GGUF), artifact gguf-stage2; emulator plan llama-e2b-<run id> (6 GB emulator RAM, the 6 team cases, adapter per seat) dispatched after that run; push script `stage5_push_worker.sh <user> stage2-e2b <role>` (merges stage 2 then trains the role adapter on 2xT4), dry-run tested.
- Agent 4 suggests the E2B role adapters (setup B, ~6-9 GPU h) go BEFORE the 1B adapters (~3 h); asked the owner (non-blocking). Current owner order stays until he answers. The Gemma 3 1B llama emulator test 47781882499 is still running.

### 2026-12-07 10:50 Cairo
- OWNER decisions since 10:35: keep WAITING on T4 for the stage 3 smoke (no TPU now); the stage 5 worker comparison is FINAL = TWO setups: (A) main model Gemma 4 E2B (coordinator) + 4 Gemma 3 1B models as role workers (role adapter merged into each), (B) Gemma 4 E2B alone + 4 role LoRA adapters swapped per task (PIPELINE 72892ca8; the earlier 2x2 / 3-setup lines are replaced).
- Agent 1 wrote docs/ai/LORA-REPORT.md (10f06de9): the two setups compared + LoRA explained. Verdict: B is the most efficient only as B2 (QAIRT LoRA v3 on the NPU, unproven for Gemma 4 E2B); otherwise A is practical, run as 1 copy of 1B + 4 swapped adapters (same quality, about a quarter of the RAM of 4 copies). Final pick after training, on the frozen worker/team sets + phone numbers.
- Stage 3 smoke try 2: still QUEUED (~6 h 20 min); the operator's 08:30 UTC note is not in PIPELINE yet.
- Agent 4: real-model emulator run 47781882499 (Gemma 4 E2B coordinator + Gemma 3 1B GGUF with 4 untrained role adapters in the app) running; then the two-setup plan.

### 2026-12-07 10:35 Cairo
- Gemma 3 1B worker training READY to push (after stage 4, one kernel at a time): Kaggle dataset solidsketch-ai-train-s5w ready (run 47775044526, leak gate 0). Sets (train/eval): single 1,085/57, worker 789/41, retry 297/15, judge 298/14, plan 437/23; ~50 % Arabic. Push: `tools/train/stage5_push_worker.sh <user> gemma3-1b <worker|retry|judge|plan|single>`; estimates 1.3-1.8 / 0.5-0.7 / 0.2-0.3 / 0.3-0.5 / 1.7-2.4 h (4-6 h total). Line added to PIPELINE "## Now" for the operator. Owner must accept the Gemma 3 licence on the Kaggle account.
- In-app llama.cpp LoRA runtime: arm64 debug build OK (run 47778562743); real-model emulator test running (run 47781882499: coordinator Gemma 4 E2B on the runner + Gemma 3 1B GGUF with 4 untrained role adapters in the app).
- Stage 3 smoke try 2: still queued (asked the owner, non-blocking, whether to keep waiting on T4 or use TPU plan B).

### 2026-12-07 10:27 Cairo
- Stage 3 smoke try 2: still QUEUED on Kaggle T4 x2 (~6 h). Operator train-pull due ~08:30 UTC.
- Agent 4 (stage5 feaa3eac): the 1B worker kernels are ready to push after stage 4: about 4-6 GPU hours on one T4 for the 1B set (role adapters + single-weights); then the Gemma 4 E2B role adapters on 2 x T4, about 6-9 h. Training 1B now without the GPU slot is not feasible (runner CPU ~60-100 h); Kaggle TPU stays reserved by the owner's rule. Build APK 47778562743 (with the llama.cpp LoRA runtime) running; emulator run with a real 1B GGUF next.

### 2026-12-07 10:06 Cairo
- OWNER (PIPELINE 896efd98): GPU order = stage 3 -> stage 4 -> Gemma 3 1B worker training -> stage 5 (main model). Stage 5 waits for the 1B training.
- Stage 3 smoke try 2: still QUEUED on Kaggle T4 x2 (~5 h 35 min). Next operator train-pull ~08:30 UTC.
- Agent 4 (stage5 head 9fc293b7): debug switch ai-llama (team workers on llama.cpp GGUF base + role adapters, liaison on the coordinator) 651637e6; s5w dataset upload + Kaggle push script/metadata for the 1B worker kernel b4c00f9e; emulator plan spot-chat-llama + make_gguf.sh ed4331e6; worker kernel max length 4,608 (system + skills ~3.3k tokens), fp16 autocast + grad scaler on T4 9fc293b7. Build APK 47776903639 running.

### 2026-12-07 09:55 Cairo
- Agent 1 decision (owner left it to agent 1): per-role adapters use the full clean judge/plan pools; the single-weights mix keeps judge 150 / plan 250.
- Agent 4 spot check (stage5 113b8d84): judge 312 rows all valid, 156 ok / 156 refused, refusal reasons exact, 0 duplicates; only one error kind (wrong height). Plan 884: 624 were one-step "plans" repeating the request, titles were truncated requests, 20 exact duplicates -> fixed: real part titles, duplicates removed, at most 200 one-step plans (plan adapter ~460 rows).
- Same commit: in-app llama.cpp runtime (libss_llama.so, MIT, debug build only): one GGUF base + role adapters swapped per request; the liaison stays on the LiteRT-LM coordinator. Next: CI build + emulator run with a real Gemma 3 1B GGUF + untrained adapters.
- OWNER: train Gemma 3 1B as soon as possible (now if allowed, else right after the main model). The one-GPU-kernel rule stands, so agent 4 prepares everything now (example plan, dataset upload, push script) for the operator to queue next.

### 2026-12-07 09:45 Cairo
- OWNER CLARIFICATION (PIPELINE b723a63b): two setups, each = ONE base + 4 role LoRA adapters swapped per task: (1) Gemma 4 E2B + 4 adapters, (2) Gemma 3 1B + 4 adapters. No 4 copies. Agent 4 builds both (training 4 roles x 2 bases after stage 4; in-app llama.cpp runtime, debug build; emulator test with a real model), then compares them.
- Stage 3 smoke try 2: still queued (no change since 09:43).

### 2026-12-07 09:43 Cairo
- Stage 3 smoke try 2: still QUEUED on Kaggle T4 x2 (~5 h 10 min). Operator train-pull 47771780573 at 07:30 UTC: nothing failed; next ~08:30 UTC.
- OWNER DECISIONS (in PIPELINE): (1) stage 5 workers on two LoRA-per-role tracks: Gemma 3 1B + role adapters, and the main model Gemma 4 E2B (confirmed) + role adapters; (2) study E2B + role LoRAs vs 4 Gemma 3 1B copies (each with its role LoRA), and implement LoRA in ALL cases: training kernels + the app runtime (llama.cpp MIT via JNI, debug build), tested on the emulator with a real model.
- Agent 4 (stage5, head 8a96260c): worker comparison done (recommended 1 copy of Gemma 3 1B on the NPU; 4 NPU copies would queue, 4x RAM); stage 5 data dry run 47771639534: 2,078 of 2,550 rows, leak overlap 0 (dropped 3,354/30/23 replay near-duplicates of held-out/dev/test); Gemma 3 chat conversion + multi-turn loss + worker kernel (25 tests); role split worker/retry/judge/plan + kernel role mode S5_ROLE/S5_BASE (28 tests). LoRA support: LiteRT-LM no, MediaPipe no, llama.cpp yes (CPU/Adreno, free swap), QAIRT Genie LoRA v3 yes on NPU (big job). Now: the E2B-vs-4x1B study and the in-app llama.cpp LoRA runtime.
- Open owner questions: E2B track runtime ((a) second E2B copy on CPU/GPU via llama.cpp, or (b) QAIRT LoRA v3 on the NPU); use the full clean judge/plan pools (312/884 rows)?

### 2026-12-07 09:23 Cairo
- Stage 3 smoke try 2: still QUEUED on Kaggle T4 x2 (~4 h 50 min). No operator note since 05:45 UTC (the 06:45 train-pull is missing; the account hit its 5-hour usage limit, reset 07:20 UTC).
- Agent 4 was stopped by the same usage limit and was resumed at 07:22 UTC. Gemma 3 1B 100-task rerun 47759781376 = success (numbers pending from agent 4); stage5 emulator check 47764483667 = success; Build APK 47764183052 failed only on an HTTP 429 download limit.
- Agent 3: idle until stage 3. No owner decisions.

### 2026-12-07 08:47 Cairo
- Stage 3 smoke try 2: still QUEUED on Kaggle T4 x2 (~4 h 15 min); the operator's 06:45 UTC train-pull note is not in PIPELINE yet.
- Agent 4 (stage5): commit 1fe7fd5d "lora bench: build llama-server from the clone" (LoRA bench rerun). Build APK 47764183052 on stage5 failed only on a download rate limit (HTTP 429 fetching the Qualcomm NPU libraries), so it is not a code error; emulator check 47764483667 is running. Gemma 3 1B 100-task rerun 47759781376 is still running.
- Agent 3: idle until stage 3. No owner decisions.

### 2026-12-07 08:25 Cairo
- Worker-model baseline (untrained, runner CPU, frozen worker set): FunctionGemma 270M 37-40/200 with the app grammar (fillet/revolve ok, most commands 0), 0/50 without, does not fit the full tool list (1,024 window), 1.6-2.8 s/task, 560 MB, no public NPU build. Gemma 3 1B: 0/50 exact without grammar (right idea, wrong JSON shape), ~25 s/task with grammar (100-task rerun 47759781376 running), 511 MB, HAS an sm8750 NPU build. One engine x4 conversations = served one after another (no real parallelism); 4 engines cost RAM.
- LoRA-per-role research: LiteRT-LM 0.20 has no LoRA API, MediaPipe = one adapter at load (GPU), llama.cpp (MIT) supports one model + a run-time adapter per context (CPU/GPU, no Qualcomm NPU); bench 47760419526 done, numbers pending from agent 4.
- Stage 3 smoke try 2 still QUEUED on Kaggle T4 x2 (since ~02:31 UTC).

### 2026-12-07 08:05 Cairo
- Stage 4 data built with stage2_lessons (b): run 47746512361 (stage4-prep f67b9a9), 3,200 rows + GRPO pool 600, final leak check 0 overlaps (near-dup gate refused 285). Rows: replay 616, weak_kinds 300, new_kinds 255, stage2_lessons 395 (fix 200, ask 60, typo 20, typed commands 120), factory_new 434, z2c_new 1,056. reward_filtered + emulator_ok wait for stage 3.
- Claude-account hand-off written: docs/ai/HANDOFF-CLAUDE.md; frozen branches ckpt-2026-12-07-0800, ckpt-2026-12-07-0800-stage4, ckpt-2026-12-07-0800-stage5.
- Owner: the Strata updates now live here (section 0); STRATA-UPDATES.md is retired.

### 2026-12-07 07:42 Cairo
- Operator (05:45 UTC) picked agent 3's stage2-fixes (2eb70e3 b7c641a 1fd0252 7e63acd 9ec0cce b0e9347 dbcdf90 066f3bb b0169e7) and agent 4's NPU audio fix d26d13a4 onto ai-agents-skills; jvm-tests 47756723770 OK (AiLoopNudgeTest 9/9, AiNoToolTest 4/4, AiBackendsTest 1/1, AiMapTest 23+3 skipped, AiDecodeTest 5/5). The lessons-plan block of dbcdf90 and optional e35e0af were left out (conflicts).
- Stage 3 smoke try 2 still QUEUED on Kaggle T4 x2 (since ~02:31 UTC); next pull ~06:45 UTC.
- Owner decision: stage 5 worker-model study also compares LoRA-per-role (one small base + an adapter per role) vs one small model for all roles; first check an Android runtime with run-time LoRA and its licence.
- Strata itself cannot swap LoRA adapters (its source: "LoRA adapters ... need separate support"); run roles by prompts.
- Stage 4 rebuild (agent 3) and Gemma 3 1B baseline 47749519029 (agent 4) still running.

### 2026-12-07 07:19 Cairo
- No change: stage 3 smoke try 2 still queued on Kaggle T4 x2; stage 4 rebuild (agent 3) and Gemma 3 1B baseline run 47749519029 (agent 4) still running; owner's phone test of APK v2 pending.

### 2026-12-07 06:58 Cairo
- Stage 3 smoke try 2 (model split over 2 T4s + fp32 addmm fallback): still QUEUED on Kaggle T4 x2 since 04:32 Cairo; no other GPU kernel.
- Stage 2 phone APK v2 with the NPU audio fix (d26d13a4): run 47748468756, artifact apk-model-final-npu; owner to install with SAI (uninstall old first). NPU load on the phone NOT verified yet.
- Gemma 3 1B: owner accepted the HF gate; worker baseline run 47749519029 in progress (agent 4).
- Stage 4 rebuild with stage2_lessons option (b) running (agent 3, stage4-prep 6a6a49a4).
- Agents 3 and 4 were stopped by a server restart and resumed.

### 2026-12-07 ~07:00 Cairo (baseline)
- Hand-off written: docs/ai/HANDOFF-STRATA.md (commit 3c712302).

---

## 1. The project in 10 lines
- **SolidSketch:** a touch-first Android CAD app. Native Kotlin/Compose + OpenGL ES + a C++ core (`sscore`) over JNI.
- **Repo:** `ssas1qasd-boop/solidsketch` (private). Live branch for the AI work: **`ai-agents-skills`**.
- **The AI:** an on-device assistant in the app's chat (debug build only; the owner decided: **we stay on the debug
  build**, which opens straight into the native editor).
- **Model:** Google **Gemma 4 E2B** fine-tuned with LoRA on **Kaggle** (GPU T4 x2; the P100 is retired), in stages 1 → 5.
- **Phone:** owner's **Samsung S25 Ultra** (Snapdragon 8 Elite = sm8750, 12 GB RAM).
  - Phone model = NPU build, **QAIRT 2.52.0**, a16w8, about **4.91 GB**.
  - Emulator reference = CPU `.litertlm` of the same stage, pushed with adb.
- **Phone APK = split APKs** (Android refuses a Zip64 APK over 4 GB):
  - `base.apk` (~117 MB) + `split_model0.apk` (3.76 GB) + `split_model1.apk` (1.52 GB);
  - installed together with the **SAI** app; the app unpacks the model once (needs ~11 GB free);
  - owner decision: keep it like this (no "pick model file" path).
- **Owner:** Egyptian Arabic, short replies, result first. Cairo time (UTC+2).

## 2. Files to read (in this order)
| File (branch `ai-agents-skills` unless noted) | What it holds |
|---|---|
| `CLAUDE.md` | Project rules: licences, token economy, tests first, no adb on the phone |
| `docs/ai/PIPELINE.md` | **The live plan**: numbered steps with run ids, "## Now", and every OWNER decision with its date |
| `docs/ai/OPERATING-MODEL.md` | The agent operating model (roles, status, 3-try rule, real-model rule) |
| `docs/ai/STAGE4.md` (branch `stage4-prep`) | Stage 4 data plan, merge order, eval sets, leak gates |
| `docs/ai/STAGE5.md` (branch `stage5`) | Stage 5 plan (team mode + small worker model), approved by the owner |
| `docs/ai/IN-APP-AGENTS.md` (branch `chat-agents`) | Team mode inside the app's chat |
| `docs/reports/training-pipeline-review.md` | The 26-item review; status of each item in STAGE4.md §3 |
| `tools/train/evalsets/manifest.json` | Frozen eval/test sets: **never train on them** |

## 3. Where each stage stands
| Stage | What | Status |
|---|---|---|
| 1 | SFT LoRA on factory map/task/fix turns | Done. Held-out 127/150 (clean 132: 111). Phone NPU build exists (run 47615460217) |
| 2 | SFT, 4 new mistake kinds, 25 % stage 1 replay | Done. Held-out **134/150** (clean 132: **120**). CPU export 47627954580 (`solidsketch-model-final`), NPU QAIRT 2.52 build 47633368357 (`litertlm-final-npu`) |
| 2 phone APK | Split APKs of the stage 2 NPU model | v1 run 47654618608. **v2 with the NPU audio fix: run 47748468756** (artifact `apk-model-final-npu`). Owner installing; **NPU load on the phone NOT yet verified** |
| 3 | GRPO (reward learning) on merged stage 2 + fresh LoRA r=32 | **Smoke test not passed yet.** Step 6, try 2 of the current budget is QUEUED on Kaggle T4 x2. Then step 7 = stage 3 full |
| 4 | SFT mix of **3,200 rows** (owner), app prompt format | Data built with `stage2_lessons` (b): run 47746512361, 0 overlaps; reward_filtered + emulator_ok wait for stage 3, then rebuild. Trains after stage 3 |
| 5 | Team mode + small worker model | Plan **approved**, prep done on branch `stage5`. Trains **only after stage 4 is complete** |

### Stage 3 smoke history (why it is slow)
- OOM on T4 three times (logits; DDP broadcast of a 4.51 GiB frozen tensor; weights + attention on each GPU).
- Owner chose **(a): split the model over the 2 T4s** (device_map, one process, no DDP, bf16, gradient checkpointing).
- Try 1 of that budget loaded fine, then failed: TRL 1.19 `addmm(bf16 → fp32)` needs compute capability ≥ 8.0 (T4 = 7.5).
  Fixed: fp32 upcast below cc 8.0. Try 2 is queued.
- **Plan B if 3 tries fail: Kaggle TPU v5e-8** (separate ~20 h/week quota; needs porting the GRPO kernel to
  PyTorch/XLA or JAX). Ask the owner before starting it.

## 4. Key numbers (all on the real model)
**Stage 2 chat test** (emulator, CPU model, 30 never-trained samples per family; base / stage 1 / stage 2):

| Family | Base | Stage 1 | Stage 2 |
|---|---|---|---|
| plate | 23 | 16 | 28 |
| flange | 0 | 27 | 30 |
| stepped_shaft | 2 | 28 | 19 |
| bushing | 19 | 30 | 15 |
| bolt_nut | 0 | 12 | 30 |
| l_bracket | 0 | 0/20 | 1 |
| crank_shaft | 0 | 8 | 22 |
| deepcad | 0 | 2 | 11 |
| **Total** | **44/240** | **123/230** | **156/240** |

**After the app fixes** (branch `stage2-fixes`, same stage 2 model, no retraining):
- bushing 15 → 26, stepped_shaft 19 → 27, plate 28 → 29, **l_bracket 1 → 26**;
- 60-turn loops 34 → 0;
- what fixed it: a hint on a repeat, the mirror hole added by the code, "calc" named in refusals, a final check of
  orientation and holes, and no green ✓ when nothing was built.
- Commits for the live branch, in order: 2eb70e3, 1fd0252, 9ec0cce, b0e9347, 066f3bb, b0169e7 (+ d9671dd) and the NPU audio fix d26d13a4.

**The 7-item test of typed requests (no drawing)** found the biggest gap:
- commands extrude/copy/loft/fillet/hole/pattern/revolve/sweep pass only **3/17 EN, 0/17 Egyptian Arabic**;
- the model claims "Made …" without calling a tool.
- Stage 2 learned the drawing (map) path, not typed requests. Stage 4 (command rows) and stage 5 target this.

**Team mode with real Gemma:**
- dictionary steps pass;
- model steps fail for the same typed-request reason (the control case in the normal chat fails the same way).

**Small worker model baseline** (untrained, emulator CPU):
- FunctionGemma 270M: 40/200 with the app grammar, 0/50 without; 2 s/task; 559 MB.
- Gemma 3 1B: the owner accepted the HF gate; baseline run 47749519029 in progress.

## 5. Stage 4 data (approved)
- **Total 3,200:**
  - replay 616
  - weak_kinds 300 (bushing/l_bracket/stepped_shaft 100 each)
  - reward_filtered 200 (from stage 3)
  - emulator_ok 150 (option c: NEW look-alike chat samples, never chat-test ids)
  - howto 150 (new guide questions)
  - new_kinds 250
  - factory_new 434
  - z2c_new 700
  - **stage2_lessons 400**
  - multiturn 0
  - vision 0
- **stage2_lessons split (b):** fix 200, ask 60, typo 20, typed-command rows 120 (8 commands × EN/AR, from the app's agent prompt).
- **GRPO pool:** 600 prompts.
- **Leak rule (owner):**
  - exact gates plus a **near-duplicate gate** (sample/drawing id, normalized text, number 5-grams) against held-out 150,
    dev 300, test 200, chat test, z2c_eval 100, tested guide questions, crankshaft exam;
  - **the build fails unless the final overlap is 0**;
  - the first run of this gate caught 275 leaking rows.

## 6. Stage 5 (approved; trains after stage 4)
- **Architecture:**
  - Gemma 4 E2B on the NPU = coordinator: it talks to the user, splits and dispatches the work, judges results;
    a code reviewer sits beside it;
  - **one small worker model** trained on the SAME tools and examples (converted to its chat format), run as 4 workers
    (one engine with 4 sessions vs 4 engines, measured).
- **Candidates:** FunctionGemma 270M vs Gemma 3 1B. The winner ships; the comparison table goes to the owner first.
- **Mix (2,550 rows, 50:50 EN:AR for the new sources):**
  - emulator_passed ≤300
  - team_worker 450
  - team_retry 200
  - team_nudge 100
  - team_plan 250
  - team_dispatch 150
  - team_judge 150
  - team_skill 100
  - stage4_weak 300
  - replay 550
- **Training:** LoRA r16/a32, lr 1e-4, 2 epochs, length 2,048, ~5 h Kaggle; the worker-model study takes 2 × ~1 h.
- **Eval:** frozen team set 120 and worker set 200 (never trained), same leak rule.
- **Licences:** the small models are under the Gemma Terms of Use (accepted by the owner).

## 7. The 4-agent split (how the Claude team works now)
| Agent | Role | Owns |
|---|---|---|
| 1 | Liaison, the only voice to the owner | Status every 20 min: a full report per worker + the table (worker / role / doing now / next) + "waiting on you". Writes owner decisions into PIPELINE.md |
| 2 | Operator (hourly scheduled run) | Kaggle stages 3 and 4: dispatch, pull, fix with a failing test first, 3 tries per step; cherry-picks hand-offs |
| 3 | Reviewer-preparer | Data builders, eval sets, leak gates, app fixes found by tests (branches `stage4-prep`, `stage2-fixes`) |
| 4 | Team mode + stage 5 owner | In-app team mode and skills (`chat-agents`), stage 5 end to end (`stage5`), urgent phone fixes (`npu-audio-fix`) |

**How Strata should run it (one local model on the RTX 3060):**
- The 4 agents become **4 roles taken in turn** by the same model, not parallel processes.
- Keep one shared board: `docs/ai/PIPELINE.md` ("## Now" + dated owner lines) and a short `STATUS.md` updated after
  every task (who did what, numbers, next step, waiting on owner).
- The liaison writes the owner status in Egyptian Arabic after each task, or every 20 minutes if Strata can schedule.
- Keep each task under the 128K-token input rule: read only the files a task needs, never the 15 MB web HTML whole.

## 8. Rules that must not be broken
1. **Never run two Kaggle GPU kernels at once** (weekly quota ~30 h). Check `plan=train-pull` / the "## Now" line first.
2. **Held-out / dev / test / chat-test / exam data never go into training or calibration.** Leak gate at 0 overlaps.
3. **Every emulator test of an AI feature uses the REAL model** (latest stage CPU `.litertlm`, adb into the debug app).
   Fake/scripted models only in unit tests.
4. **3 honest tries per problem**, then stop and report to the owner.
5. **Tests first** for every code fix; a fix must not break other tests.
6. **No adb on the owner's phone.** He installs APKs himself (SAI for the split APKs).
7. **Never commit secrets, keystores, local.properties or models.**
   - Kaggle key = GitHub secret `MON2`.
   - HF read token = GitHub secret `solidg` (used only on branch `stage5` for Gemma 3 1B).
8. **No GPL/LGPL/AGPL in what ships.** List every dependency with its licence in `docs/LICENSES.md`.
9. **Never change an owner decision written in PIPELINE.md.** Don't merge PR #2; don't touch branch `ai-agents`.
10. Owner decisions are always written as a dated "OWNER …" line in PIPELINE.md before acting on them.

## 9. How work runs (no GPU on the PC is needed)
- All builds, emulator tests and Kaggle pushes run on **GitHub Actions**:
  `gh workflow run emulator.yml --ref <branch> -R ssas1qasd-boop/solidsketch -f plan=<plan> [-f model=<dataset>]`.
  Results: the run page and the artifact `train-out`.
- **Kaggle state:** `plan=train-pull`.
- **Main plans:**
  - `train-stage3-smoke-t4`, `train-stage3`, `train-pull`;
  - `train-export-<which>`, `train-npu-<which>`, `apk-model-<which>`;
  - `apk-splits-check-<run>`, `spot-chat-<family>-<k>of3`, `chat-summary`, `stage2-eval`, `lessons-*`, `spot-chat-team`, `spot-chat-worker`.
- **On the PC:** Git Bash + `gh` logged in with push access to the repo. CLAUDE.md "My machine" has the Windows details
  (JDK 17, `bash scripts/gradlew.sh`, COMSPEC).
- **GitHub runners:** 20 at a time. Keep 2 free for the operator's Kaggle pulls.

## 10. Next steps (in order) at hand-off time
1. Stage 3 smoke try 2 → if OK: cherry-pick 1aa9e3a (Zero-to-CAD 100 column, + its deps and tests) and the
   stage2-fixes + d26d13a4 commits, then **step 7 stage 3 full** on T4 x2 (model split over both GPUs).
   If try 3 fails → ask the owner (plan B TPU).
2. After stage 3:
   - CPU export + held-out check (`train-export-grpo`), NPU QAIRT 2.52 (`train-npu-grpo`), split APKs;
   - emulator chat test with the real model;
   - stage 4 `reward_filtered` + `emulator_ok` sources;
   - report: all 150 + clean 132 + Zero-to-CAD 100.
3. Stage 4 data rebuild (final) → stage 4 training → the same chain (export, NPU, split APKs, emulator test) → phone build link to the owner.
4. Stage 5 (agent 4's plan in STAGE5.md): data with the leak report → worker-model study (270M vs 1B) → stage 5 training → the same chain.
5. **Owner's phone:** stage 2 APK v2 (run 47748468756). If the NPU load fails again, read his log
   (the AI diag screen) and fix the next missing piece.

## 11. Open owner items
- Phone test of stage 2 APK v2 (NPU load).
- Replace the HF token in secret `solidg` with a **read-only** token (the current one has write scopes).
- Optional: Claude for Startups programme (claude.com/programs/startups), owner's own choice.

# Pipeline status (newest first, last 8)

- 2026-12-06 04:35 UTC: Kaggle TPU v5e-8 export kernel ready (plan=train-tpu-<which>[-npu] / train-tpu-pull-*, test_export_tpu 11/11); tools check train-tpu-base pushed (47608680936).
- 2026-12-06 04:30 UTC: step 3 47599885750 failed as expected (QNN 1.7.0, old SDK); step 3 = 47608419161 on sdk 2.3.0 + vision pin. TPU export kernel started: export.sh SS_LOCAL=1 (test_export 13/13).
- 2026-12-06 04:25 UTC: lora-z step 225/348 (train-pull 47606944206), ends about 06:40. Picked 55333a5 1396e5a c7a243f from stage4-prep (21/21, 18/18, 5/5). 3b 47605916687 and step 3 47599885750 in export.
- 2026-12-06 04:00 UTC: 3b 47599877534: the plugin loaded (libs fix worked), then compile failed: "Qnn System library version 1.7.0 is mismatched, minimum 1.14.0" (ai-edge-litert 2.3.0 [npu-sdk] pins sdk-qualcomm 0.2.0 = QAIRT 2.42). Fix: sdk-qualcomm 2.3.0 = QAIRT 2.50, plugin_deps checks the version first (13/13). 3b = 47605916687.
- 2026-12-06 02:50 UTC: the new plugin_deps check stopped 3b 47598998636 at 7 min (libunwind.so.1 still missing after libc++1); now also libunwind-18 (test 9/9). 3b = 47599877534, step 3 = 47599885750.
- 2026-12-06 02:35 UTC: 3b 47592064373 failed at compile after 1 h 05 (cap worked): Qualcomm plugin not loaded, QAIRT libs need libc++.so.1/libc++abi/libunwind (not on the runner). Fix: plugin_deps.sh installs libc++1 libc++abi1 and checks the plugin + libQnn* load before the export (test 8/8, proved on Ubuntu 24.04). 3b = 47598998636, step 3 = 47599006784.
- 2026-12-06 02:00 UTC: lora-z step 90/348 at 103 min (train-pull 47594002418), ends about 06:40. 3b 47592064373 in export 45 min (cap working so far).
- 2026-12-06 01:15 UTC: 3b 47581095734 died after 1 h 58 min ("hosted runner lost communication", RAM swapped away, no log, no plugin error). NPU export now capped at 13 GB RAM in its own cgroup (memcap.sh, test_memcap 5/5); 3b = 47592064373. lora-z running.

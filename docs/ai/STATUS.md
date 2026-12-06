# Pipeline status (newest first, last 8)

- 2026-12-06 04:00 UTC: 3b 47599877534: the plugin loaded (libs fix worked), then compile failed: "Qnn System library version 1.7.0 is mismatched, minimum 1.14.0" (ai-edge-litert 2.3.0 [npu-sdk] pins sdk-qualcomm 0.2.0 = QAIRT 2.42). Fix: sdk-qualcomm 2.3.0 = QAIRT 2.50, plugin_deps checks the version first (13/13). 3b = 47605916687.
- 2026-12-06 02:50 UTC: the new plugin_deps check stopped 3b 47598998636 at 7 min (libunwind.so.1 still missing after libc++1); now also libunwind-18 (test 9/9). 3b = 47599877534, step 3 = 47599885750.
- 2026-12-06 02:35 UTC: 3b 47592064373 failed at compile after 1 h 05 (cap worked): Qualcomm plugin not loaded, QAIRT libs need libc++.so.1/libc++abi/libunwind (not on the runner). Fix: plugin_deps.sh installs libc++1 libc++abi1 and checks the plugin + libQnn* load before the export (test 8/8, proved on Ubuntu 24.04). 3b = 47598998636, step 3 = 47599006784.
- 2026-12-06 02:00 UTC: lora-z step 90/348 at 103 min (train-pull 47594002418), ends about 06:40. 3b 47592064373 in export 45 min (cap working so far).
- 2026-12-06 01:15 UTC: 3b 47581095734 died after 1 h 58 min ("hosted runner lost communication", RAM swapped away, no log, no plugin error). NPU export now capped at 13 GB RAM in its own cgroup (memcap.sh, test_memcap 5/5); 3b = 47592064373. lora-z running.
- 2026-12-06 00:46 UTC: lora-z (stage 2) is RUNNING on Kaggle (train-pull 47589115143; queued about 4 h), ends about 07:00 UTC. 3b 47581095734 still in export after 1.5 h.
- 2026-12-05 23:24 UTC: step 3 47574452927 failed in compile_litertlm like 3b (tool problem, not the weights); held until 3b 47581095734 shows the plugin error.
- 2026-12-05 23:20 UTC: 3b 47573542173: quantize passed, then compile_litertlm (Qualcomm plugin) failed; the .error text was not logged: npu.py prints it now (test_plugin_errors 5/5); 3b = 47581095734. Step 3 still in export. train-pull 47581128436.

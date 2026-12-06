# Pipeline status (newest first, last 8)

- 2026-12-06 01:15 UTC: 3b 47581095734 died after 1 h 58 min ("hosted runner lost communication", RAM swapped away, no log, no plugin error). NPU export now capped at 13 GB RAM in its own cgroup (memcap.sh, test_memcap 5/5); 3b = 47592064373. lora-z running.
- 2026-12-06 00:46 UTC: lora-z (stage 2) is RUNNING on Kaggle (train-pull 47589115143; queued about 4 h), ends about 07:00 UTC. 3b 47581095734 still in export after 1.5 h.
- 2026-12-05 23:24 UTC: step 3 47574452927 failed in compile_litertlm like 3b (tool problem, not the weights); held until 3b 47581095734 shows the plugin error.
- 2026-12-05 23:20 UTC: 3b 47573542173: quantize passed, then compile_litertlm (Qualcomm plugin) failed; the .error text was not logged: npu.py prints it now (test_plugin_errors 5/5); 3b = 47581095734. Step 3 still in export. train-pull 47581128436.
- 2026-12-05 22:55 UTC: 3b 47573542173 and step 3 47574452927 still running after 1 h (past the old quantize failure). lora-z still QUEUED (train-pull 47575894305).
- 2026-12-05 22:01 UTC: step 3 47567522185 failed with the same KeyError prefill_128; step 3 = 47574452927 on the fix. 3b 47573542173 running.
- 2026-12-05 21:53 UTC: 3b 47567510609: swap fix worked, then quantize KeyError prefill_128_kv_cache_k_0 (no calib row <= 128 tokens): NPU export prefill 1024 only (test_export_flags 4/4); 3b = 47573542173. Step 3 47567522185 still on old code. lora-z queued.
- 2026-12-05 20:55 UTC: 3b 47561447013 failed after calibration (disk full in quantize, swap on the same disk): swap cut to 24 GB after calibration; 3b = 47567510609, step 3 = 47567522185. lora-z still queued.

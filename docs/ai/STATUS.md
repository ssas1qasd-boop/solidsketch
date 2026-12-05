# Pipeline status (newest first, last 8)

- 2026-12-05 23:24 UTC: step 3 47574452927 failed in compile_litertlm like 3b (tool problem, not the weights); held until 3b 47581095734 shows the plugin error.
- 2026-12-05 23:20 UTC: 3b 47573542173: quantize passed, then compile_litertlm (Qualcomm plugin) failed; the .error text was not logged: npu.py prints it now (test_plugin_errors 5/5); 3b = 47581095734. Step 3 still in export. train-pull 47581128436.
- 2026-12-05 22:55 UTC: 3b 47573542173 and step 3 47574452927 still running after 1 h (past the old quantize failure). lora-z still QUEUED (train-pull 47575894305).
- 2026-12-05 22:01 UTC: step 3 47567522185 failed with the same KeyError prefill_128; step 3 = 47574452927 on the fix. 3b 47573542173 running.
- 2026-12-05 21:53 UTC: 3b 47567510609: swap fix worked, then quantize KeyError prefill_128_kv_cache_k_0 (no calib row <= 128 tokens): NPU export prefill 1024 only (test_export_flags 4/4); 3b = 47573542173. Step 3 47567522185 still on old code. lora-z queued.
- 2026-12-05 20:55 UTC: 3b 47561447013 failed after calibration (disk full in quantize, swap on the same disk): swap cut to 24 GB after calibration; 3b = 47567510609, step 3 = 47567522185. lora-z still queued.
- 2026-12-05 20:12 UTC: step 1 done (47546238377); stage 2 kernel lora-z queued on P100 (47563625472); step 3 try 3 = 47563972311 (signature fix); 3b 47561447013 in Export.
- 2026-12-05 17:11 UTC: runs 47546238377 (step 1 try 5), 47541913574 (step 3), 47542423100 (step 3b) all in progress.

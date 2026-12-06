# Pipeline status (newest first, last 8)

- 2026-12-06 07:25 UTC: step 3 DONE 47615462195 (base NPU 4.91 GB with vision); 3b DONE 47615460217 (stage 1 NPU 4.91 GB). Both: Kaggle dataset upload 403 (artifacts fine). lora-z still running, ends about 07:30.
- 2026-12-06 07:20 UTC: 3b DONE, run 47615460217: the swap fix worked; stage 1 NPU build for SM8750, 4.91 GB, vision parts added (artifact litertlm-trained-npu). Not tested on a phone. Step 3 47615462195 still in export; lora-z resume ends about 07:30.
- 2026-12-06 06:42 UTC: lora-z session 1 ended at Kaggle's time budget, step 316/348 (loss ~0.03, checkpoint at 300+); resumed: train-resume 47618950659 (kernel v3), ends about 07:30. 3b 47615460217 and step 3 47615462195 still in export.
- 2026-12-06 05:58 UTC: 3b 47605916687 and step 3 47608419161 failed in calibrate: No space left on device (/mnt is on / here, the 63 GB swap left 31 GB; earlier runs had 36). Fix: npu.py cuts the swap to 40 GB before calibrate (SS_SWAP_BEFORE_CALIB_GB, test_swap 11/11). 3b = 47615460217, step 3 = 47615462195. lora-z still running.
- 2026-12-06 04:40 UTC: TPU tools check: Kaggle gave 4 CPUs / 31.3 GB (no TPU host); the RAM gate stopped it at once. Retry after lora-z ends. 3937fc6 picked (app_format 13/13, without stage 4's score.py).
- 2026-12-06 04:35 UTC: Kaggle TPU v5e-8 export kernel ready (plan=train-tpu-<which>[-npu] / train-tpu-pull-*, test_export_tpu 11/11); tools check train-tpu-base pushed (47608680936).
- 2026-12-06 04:30 UTC: step 3 47599885750 failed as expected (QNN 1.7.0, old SDK); step 3 = 47608419161 on sdk 2.3.0 + vision pin. TPU export kernel started: export.sh SS_LOCAL=1 (test_export 13/13).
- 2026-12-06 04:25 UTC: lora-z step 225/348 (train-pull 47606944206), ends about 06:40. Picked 55333a5 1396e5a c7a243f from stage4-prep (21/21, 18/18, 5/5). 3b 47605916687 and step 3 47599885750 in export.

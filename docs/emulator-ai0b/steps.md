| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 17.7 | open ok 17225 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | AI panel opens | ok | 3.1 | ui-ai ok 2506  · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 3 | AI service state without the model (no crash) | ok | 2.1 | ai-state ok 1567 state=failed access=false error=java.lang.IllegalStateException: Model not found: /sdcard/Download/gemma-4-E2B-it_qualcomm_sm8750.litertlm · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 4 | AI diagnostics shown (libraries, paths, log) | ok | 2.1 | ai-diag ok 1534 library set: Maven 2.4.0 + QNN 2.44 / ADSP_LIBRARY_PATH=/data/app/~~BJv_0OMCaNar9ob0rVQohA==/com.solidsketchapp.app-NR7FoNjqHOX3P_2C_0Xtnw==/lib/x86_64;/vendor/lib64/rfs/dsp/snap / LD_LIBRARY_PATH=/data/app/~~BJv_0OMCaNar9ob0rVQohA==/com.solidsketchapp.app-NR7FoNjqHOX3P_2C_0Xtnw==/lib/x86_64:/vendor/lib64/rfs/dsp/snap / [/data/app/~~BJv_0OMCaNar9ob0rVQohA==/com.solidsketchapp.app-N |
| 5 | AI library set PR #407 (the :ai process restarts) | ok | 3.1 | ai-set ok 2576 pr407 · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 6 |   state with PR #407 set (no crash) | ok | 3.2 | ai-state ok 1872 state=failed access=false error=java.lang.IllegalStateException: Model not found: /sdcard/Download/gemma-4-E2B-it_qualcomm_sm8750.litertlm · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 7 |   diagnostics with PR #407 set | ok | 2.0 | ai-diag ok 1826 library set: PR #407 (6 files) / ADSP_LIBRARY_PATH=/data/user/0/com.solidsketchapp.app/files/npu/pr407;/data/app/~~BJv_0OMCaNar9ob0rVQohA==/com.solidsketchapp.app-NR7FoNjqHOX3P_2C_0Xtnw==/lib/x86_64;/vendor/lib64/rfs/dsp/snap / LD_LIBRARY_PATH=/data/user/0/com.solidsketchapp.app/files/npu/pr407:/data/app/~~BJv_0OMCaNar9ob0rVQohA==/com.solidsketchapp.app-NR7FoNjqHOX3P_2C_0Xtnw==/lib |
| 8 | AI library set back to Maven | ok | 3.1 | ai-set ok 2542 maven · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 9 |   state with Maven set (no crash) | ok | 4.1 | ai-state ok 3695 state=failed access=false error=java.lang.IllegalStateException: Model not found: /sdcard/Download/gemma-4-E2B-it_qualcomm_sm8750.litertlm · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 10 | AI tool createBox 40x30x20 (one undo step) | ok | 3.1 | ai-box ok 2689 added Box 24 (one undo step) · status= · toast= · bodies=Extrusion 1=1112579.052;Box 24=24000.000 |
| 11 | Undo the AI box | ok | 3.1 | undo ok 2712  · status= · toast=Undo · AI: Box · bodies=Extrusion 1=1112579.052 |

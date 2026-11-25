| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 17.5 | open ok 16553 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | AI panel opens | ok | 4.2 | ui-ai ok 3515  · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 3 | AI service state without the model (no crash) | ok | 2.1 | ai-state ok 1886 state=failed access=false error=java.lang.IllegalStateException: Model not found: /sdcard/Download/gemma-4-E2B-it_qualcomm_sm8750.litertlm · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 4 | AI diagnostics shown (libraries, paths, log) | ok | 2.1 | ai-diag ok 1912 library set: Maven 2.4.0 + QAIRT 2.52 / ADSP_LIBRARY_PATH=/data/app/~~OyZ-C_-o2ZlQjzURWwwWqQ==/com.solidsketchapp.app-TYkrRGwaURB79l1vO-RjsA==/lib/x86_64;/vendor/lib64/rfs/dsp/snap / LD_LIBRARY_PATH=/data/app/~~OyZ-C_-o2ZlQjzURWwwWqQ==/com.solidsketchapp.app-TYkrRGwaURB79l1vO-RjsA==/lib/x86_64:/vendor/lib64/rfs/dsp/snap / [/data/app/~~OyZ-C_-o2ZlQjzURWwwWqQ==/com.solidsketchapp.app |
| 5 | AI library set PR #407 (the :ai process restarts) | ok | 4.2 | ai-set ok 3394 pr407 · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 6 |   state with PR #407 set (no crash) | ok | 3.5 | ai-state ok 2227 state=failed access=false error=java.lang.IllegalStateException: Model not found: /sdcard/Download/gemma-4-E2B-it_qualcomm_sm8750.litertlm · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 7 |   diagnostics with PR #407 set | ok | 2.1 | ai-diag ok 1824 library set: PR #407 (6 files) / ADSP_LIBRARY_PATH=/data/user/0/com.solidsketchapp.app/files/npu/pr407;/data/app/~~OyZ-C_-o2ZlQjzURWwwWqQ==/com.solidsketchapp.app-TYkrRGwaURB79l1vO-RjsA==/lib/x86_64;/vendor/lib64/rfs/dsp/snap / LD_LIBRARY_PATH=/data/user/0/com.solidsketchapp.app/files/npu/pr407:/data/app/~~OyZ-C_-o2ZlQjzURWwwWqQ==/com.solidsketchapp.app-TYkrRGwaURB79l1vO-RjsA==/lib |
| 8 | AI library set back to Maven | ok | 3.2 | ai-set ok 2868 maven · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 9 |   state with Maven set (no crash) | ok | 5.5 | ai-state ok 4345 state=failed access=false error=java.lang.IllegalStateException: Model not found: /sdcard/Download/gemma-4-E2B-it_qualcomm_sm8750.litertlm · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 10 | AI tool createBox 40x30x20 (one undo step) | ok | 4.2 | ai-box ok 3417 added Box 24 (one undo step) · status= · toast= · bodies=Extrusion 1=1112579.052;Box 24=24000.000 |
| 11 | Undo the AI box | ok | 4.2 | undo ok 3282  · status= · toast=Undo · AI: Box · bodies=Extrusion 1=1112579.052 |

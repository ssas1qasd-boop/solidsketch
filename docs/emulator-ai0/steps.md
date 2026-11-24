| # | Step | Result | Time (s) | Detail |
|---|---|---|---|---|
| 1 | Open crankshaft.ss | ok | 26.3 | open ok 25268 crankshaft.ss · status= · toast=Opened model.ss · 1 body · bodies=Extrusion 1=1112579.052 |
| 2 | AI panel opens | ok | 5.2 | ui-ai ok 4594  · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 3 | AI service state without the model (no crash) | ok | 3.1 | ai-state ok 2940 state=failed access=false error=java.lang.IllegalStateException: Model not found: /sdcard/Download/gemma-4-E2B-it_qualcomm_sm8750.litertlm · status= · toast= · bodies=Extrusion 1=1112579.052 |
| 4 | AI tool createBox 40x30x20 (one undo step) | ok | 5.4 | ai-box ok 4641 added Box 24 (one undo step) · status= · toast= · bodies=Extrusion 1=1112579.052;Box 24=24000.000 |
| 5 | Undo the AI box | ok | 5.2 | undo ok 4763  · status= · toast=Undo · AI: Box · bodies=Extrusion 1=1112579.052 |

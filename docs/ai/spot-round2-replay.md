# Phase 1 spot check: app on the emulator vs the host build

**Replay** = every factory sample's calls.jsonl on the editor's own AI host (no model). **Chat** = 30 random samples per family
(scripts/spot_pick.py, seed 20261205, never development or round-1 samples): the PDF in the chat, "Model the part in the attached drawing.",
real Gemma 4 E2B CPU build on the CI runners. Pass = same body count, each host body matched (box and z ± 0.05 mm, volume ± 0.5 %).

| Family | Replay pass | Chat pass | Main chat error |
|---|---|---|---|
| plate | 200/200 | not run | – |
| flange | 200/200 | not run | – |
| stepped_shaft | 200/200 | not run | – |
| bushing | 200/200 | not run | – |
| bolt_nut | 200/200 | not run | – |
| l_bracket | 200/200 | not run | – |
| crank_shaft | 200/200 | not run | – |
| deepcad | 207/207 | not run | – |

## Differences

| Sample | Mode | Difference |
|---|---|---|

# Phase 1 spot check and errors log

Owner rules: after the host factory, 10 random samples per family are built in the app on the emulator from their PDFs
through the chat and compared with the host build; any difference is fixed in the code, rebuilt on the host and
re-checked on a new sample (never by moving the build to the emulator). Repeat 3 per family after every later phase.
Phone results: NOT VERIFIED (emulator and host only).

## Round 1 (2026-12-04, CI runs 47259392952 replay, 47259396398 chat a, 47259399882 chat b)

10 random samples per family (scripts/spot_pick.py, seed 20261204). **Replay** = the sample's calls.jsonl on the editor's own AI host
(no model): the app's geometry against the host's. **Chat** = the sample's PDF in the chat, "Model the part in the attached drawing.",
real Gemma 4 E2B CPU build on the CI runner. Pass = same body count, each host body matched (box and z ± 0.05 mm, volume ± 0.5 %).

| Family | Replay pass | Chat pass |
|---|---|---|
| plate | 10/10 | 8/10 |
| flange | 10/10 | 0/10 |
| stepped_shaft | 10/10 | 0/10 |
| bushing | 10/10 | 0/10 |
| bolt_nut | 10/10 | 10/10 |
| l_bracket | 10/10 | 0/10 |
| crank_shaft | 10/10 | 0/10 |
| deepcad | 10/10 | – (sketchExtrude is not in the model's tool list) |

## Differences

| Sample | Mode | Difference |
|---|---|---|
| plate-093 | chat | bodies 4, host 1: Box 35 vol 76107.9, Box 38 vol 76107.9, Box 41 vol 76107.9, Box 44 vol 76107.9 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| plate-100 | chat | bodies 6, host 1: Box 49 vol 43400.0, Cylinder 50 vol 759.0, Cylinder 51 vol 759.0, Cylinder 52 vol 759.0, Cylinder 53 vol 759.0, Cylinder 54 vol 7.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| flange-024 | chat | bodies 3, host 1: Box 73 vol 253575.0, Cylinder 74 vol 81773.0, Box 76 vol 253575.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| flange-074 | chat | bodies 5, host 1: Box 77 vol 7979.0, Cylinder 78 vol 12690.5, Box 80 vol 7979.0, Cylinder 81 vol 12690.5, Box 83 vol 7979.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| flange-085 | chat | bodies 2, host 1: Box 92 vol 95304.0, Box 102 vol 275.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| flange-093 | chat | bodies 3, host 1: Box 103 vol 309868.0, Box 106 vol 380033.3, Box 107 vol 332800.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: The tool error indicates that 'Box 1 |
| flange-103 | chat | bodies 3, host 1: Box 108 vol 102900.0, Cylinder 109 vol 24474.5, Box 111 vol 102900.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| flange-115 | chat | bodies 5, host 1: Box 112 vol 405000.0, Box 114 vol 359142.1, Box 116 vol 405000.0, Box 117 vol 405000.0, Box 118 vol 405000.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| flange-123 | chat | bodies 5, host 1: Box 123 vol 539406.0, Cylinder 124 vol 131346.1, Box 126 vol 539406.0, Cylinder 127 vol 131346.1, Box 129 vol 539406.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| flange-151 | chat | bodies 5, host 1: Box 138 vol 570375.0, Box 140 vol 570375.0, Box 141 vol 570375.0, Box 143 vol 570375.0, Box 145 vol 570375.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| flange-188 | chat | Cylinder 1: host box [140, 140, 54] z [0, 54] vol 343324.2; app Box 152 box [54.0, 140.0, 140.0] z [0.0, 54.0] vol 131876.8 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✓ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: ⁨The part is finished.⁩ · bodies(1): |
| flange-196 | chat | bodies 3, host 1: Box 155 vol 72000.0, Cylinder 156 vol 14754.3, Box 157 vol 72000.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| stepped_shaft-067 | chat | Cylinder 1: host box [46, 46, 90] z [0, 90] vol 127640.2; app Box 158 box [46.0, 46.0, 90.0] z [0.0, 90.0] vol 129269.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| stepped_shaft-069 | chat | bodies 5, host 1: Box 161 vol 263673.0, Cylinder 162 vol 99365.9, Cylinder 163 vol 22771.3, Cylinder 164 vol 22645.9, Cylinder 165 vol 13251.9 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| stepped_shaft-070 | chat | bodies 5, host 1: Box 167 vol 390160.0, Cylinder 168 vol 106015.3, Cylinder 169 vol 18819.3, Cylinder 170 vol 27664.4, Cylinder 171 vol 15808.2 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| stepped_shaft-106 | chat | bodies 4, host 1: Box 173 vol 355734.0, Cylinder 174 vol 108399.1, Cylinder 175 vol 91085.4, Cylinder 176 vol 39630.3 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| stepped_shaft-115 | chat | Cylinder 1: host box [28, 28, 50] z [0, 50] vol 19438.6; app Box 178 box [28.0, 40.0, 50.0] z [0.0, 50.0] vol 32082.2 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| stepped_shaft-131 | chat | bodies 2, host 1: Box 181 vol 54880.0, Cylinder 182 vol 30738.2 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| stepped_shaft-134 | chat | Cylinder 1: host box [46, 46, 55] z [0, 55] vol 73039.3; app Cylinder 185 box [46.0, 46.0, 55.0] z [0.0, 55.0] vol 73944.1 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: target and with must be two differen |
| stepped_shaft-141 | chat | Cylinder 1: host box [24, 24, 75] z [0, 75] vol 23761.1; app Box 187 box [24.0, 24.0, 75.0] z [0.0, 75.0] vol 38589.3 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| stepped_shaft-151 | chat | Cylinder 1: host box [26, 26, 135] z [0, 135] vol 33137.5; app Box 190 box [26.0, 26.0, 135.0] z [0.0, 135.0] vol 1453.4 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✓ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: ⁨The stepped shaft model is complete |
| stepped_shaft-199 | chat | bodies 4, host 1: Box 195 vol 250532.0, Cylinder 196 vol 99554.0, Cylinder 197 vol 25092.4, Cylinder 198 vol 40649.7 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| bushing-040 | chat | bodies 2, host 1: Cylinder 200 vol 47043.5, Cylinder 201 vol 19760.3 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✓ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: ⁨The part is finished.⁩ · bodies(2): |
| bushing-047 | chat | bodies 0, host 1 · answer: (no answer in 660 s) |
| bushing-132 | chat | bodies 0, host 1 · answer: (skipped: the app is not running) |
| bushing-133 | chat | bodies 0, host 1 · answer: (skipped: the app is not running) |
| bushing-144 | chat | bodies 0, host 1 · answer: (skipped: the app is not running) |
| bushing-149 | chat | bodies 0, host 1 · answer: (skipped: the app is not running) |
| bushing-162 | chat | bodies 0, host 1 · answer: (skipped: the app is not running) |
| bushing-177 | chat | bodies 0, host 1 · answer: (skipped: the app is not running) |
| bushing-183 | chat | bodies 0, host 1 · answer: (skipped: the app is not running) |
| bushing-197 | chat | bodies 0, host 1 · answer: (skipped: the app is not running) |
| l_bracket-039 | chat | bodies 5, host 1: Box 44 vol 137999.1, Box 46 vol 174249.1, Box 48 vol 174249.1, Box 50 vol 174249.1, Box 52 vol 174249.1 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| l_bracket-048 | chat | bodies 5, host 1: Box 54 vol 403464.0, Box 56 vol 403464.0, Box 58 vol 403464.0, Box 60 vol 403464.0, Box 62 vol 403464.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| l_bracket-069 | chat | bodies 5, host 1: Box 64 vol 466452.0, Cylinder 65 vol 1855.3, Box 66 vol 466452.0, Cylinder 67 vol 1855.3, Box 68 vol 466452.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| l_bracket-094 | chat | bodies 2, host 1: Box 74 vol 290158.0, Box 76 vol 443625.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| l_bracket-096 | chat | bodies 6, host 1: Box 77 vol 54600.0, Box 79 vol 54600.0, Box 80 vol 54600.0, Box 82 vol 54600.0, Box 84 vol 54600.0, Box 86 vol 54600.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| l_bracket-134 | chat | bodies 6, host 1: Box 91 vol 135000.0, Box 92 vol 135000.0, Box 93 vol 135000.0, Box 94 vol 135000.0, Box 95 vol 135000.0, Box 96 vol 13.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| l_bracket-143 | chat | bodies 5, host 1: Box 111 vol 417646.0, Box 113 vol 418198.0, Box 115 vol 418198.0, Box 117 vol 418198.0, Box 119 vol 418198.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| l_bracket-155 | chat | bodies 5, host 1: Box 121 vol 251108.0, Cylinder 122 vol 422.6, Box 123 vol 318500.0, Cylinder 124 vol 422.6, Box 125 vol 318500.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| l_bracket-197 | chat | bodies 5, host 1: Box 134 vol 234467.7, Box 136 vol 234467.7, Box 138 vol 234467.7, Box 140 vol 234467.7, Box 142 vol 234467.7 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| l_bracket-198 | chat | bodies 5, host 1: Box 144 vol 154152.0, Cylinder 145 vol 451.7, Box 146 vol 204000.0, Box 147 vol 204000.0, Box 148 vol 204000.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: stopped after 20 tool calls · bodies |
| crank_shaft-029 | chat | bodies 3, host 1: Box 162 vol 131040.0, Cylinder 163 vol 18552.7, Sphere 164 vol 5535.6 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| crank_shaft-085 | chat | Cylinder 1: host box [50.5, 24, 140] z [0, 140] vol 52796.6; app Box 165 box [24.0, 71.75, 94.0] z [227.0, 321.0] vol 25212.1 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| crank_shaft-103 | chat | Cylinder 1: host box [75.5, 54, 122] z [0, 122] vol 225971.9; app Box 168 box [54.0, 109.25, 122.0] z [0.0, 122.0] vol 204578.2 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 failed answers in a row; last: no  |
| crank_shaft-119 | chat | Cylinder 1: host box [65.5, 36, 76] z [0, 76] vol 96050.6; app Box 171 box [36.0, 45.0, 94.25] z [0.0, 45.0] vol 39879.7 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| crank_shaft-120 | chat | Cylinder 1: host box [87.5, 52, 110] z [0, 110] vol 238541.7; app Box 174 box [52.0, 110.0, 142.25] z [0.0, 110.0] vol 139176.2 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: ta |
| crank_shaft-177 | chat | Cylinder 1: host box [47, 24, 90] z [0, 90] vol 55157; app Box 178 box [24.0, 50.0, 66.5] z [0.0, 50.0] vol 48320.0 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 failed answers in a row; last: no  |
| crank_shaft-178 | chat | Cylinder 1: host box [89.5, 48, 138] z [0, 138] vol 202547.4; app Box 183 box [48.0, 80.0, 130.25] z [276.0, 356.0] vol 95411.5 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✓ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: ⁨The model of the crank shaft is com |
| crank_shaft-183 | chat | Cylinder 1: host box [59, 36, 86] z [0, 86] vol 85503.1; app Box 186 box [34.0, 36.0, 84.5] z [20.0, 54.0] vol 35424.6 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| crank_shaft-189 | chat | Cylinder 1: host box [60, 38, 124] z [0, 124] vol 120775.7; app Box 189 box [38.0, 45.0, 64.0] z [0.0, 45.0] vol 51317.9 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 invalid answers in a row; last: gi |
| crank_shaft-192 | chat | Cylinder 1: host box [88, 58, 110] z [0, 110] vol 244621.9; app Box 194 box [58.0, 88.0, 128.0] z [0.0, 88.0] vol 176009.9 · answer: On it: [Agent 1 · ⁨Model the part in the attached drawing. / ⁩] · ✗ Agent 1 · ⁨Model the part in the attached drawing. / ⁩: 3 failed answers in a row; last: no  |


## Errors found and fixed

Each row: what was found, the attempts (each a different approach), the fix, the test that failed first.

| # | Found by | Problem | Attempts (why each failed) | Fix | Test |
|---|---|---|---|---|---|
| 1 | factory, DeepCAD 0071/00718514 | A body read back from its .ss had 78.54 mm³; built 82.81 (exact area 82.82 mm² × 1 mm). The app's Open uses the same path. | (a) checked Simplify in `ss_mesh_decode`: off, still 78.54, so not the cause. (b) split points by fans joined only through two-triangle edges: fixed 0071 but broke 0015 and 0028 (no longer closed solids), because the two ends of an edge could be split differently. (c) pair triangles by angle round the edge: 0071 failed again, because some "four-triangle" edges were welded slivers (a, b, a) and others were coplanar ties. | `ss_mesh_encode`: drop triangles with a repeated point; at an edge with more than two triangles sort them by angle (ties: closing before opening), pair across the solid, copy points per fan joined through those pairs (as the web build's Manifold mesh keeps a pinch). | `SsRoundTripTest` (0071, 0015, 0028): 78.54 before, 82.82 after |
| 2 | factory, DeepCAD 0096/00969646 | A 61 m model stopped the converter with an exception. | (a) skipped as "over 10 m": replaced by the owner's rule (no skip for size). | Scaled uniformly to about 200 mm (×0.00273), built and added; factor logged. | deepcad_log.md "Scaled" |
| 3 | owner rule check on 0096 after scaling | Two-sided extrude with a negative first side built as e1..−e2 (−67.06..−6.10 m); DeepCAD's stored box says −67.06..+6.10. DeepCAD's own Python (cadlib/visualize.py) would give −67.06..0, so it is wrong there too. | – | Side two always opposite side one: from = min(0, e1, b), to = max(0, e1, b), b = −e2 if e1 ≥ 0 else e2. 0096 and 2 more models now match their stored box (skips 22 → 20). | factory box check |
| 4 | owner rule (no extrude limit) | Models with more than 6 extrudes were skipped; a long step list would not fit on one sheet. | – | Limit removed; AiSheet puts text that does not fit on sheets 2, 3, … (views keep 120 mm on sheet 1). 10 models with 7–9 extrudes added. | DC-0095-00953096 drawing: 2 sheets, looked at |

| 5 | spot check round 1, bushing-047 (emulator) | The app crashed (EditorRenderer.drawMesh: position 3 > limit 0) after the model subtracted a box from an identical box: the empty result was kept as a body. The rest of the run was skipped. | – | AI combine / subtractKeep / sketchExtrude refuse an empty result (as the UI's boolean, "Result is empty"); the renderer skips an empty body. | AiEmptyResultTest |
| 6 | spot check round 1, l_bracket-039 / flange / crank runs | The model repeated the same create (box, shell, hole, subtract) until the step limit. | – | AiAgent refuses an exact repeat of an earlier create, naming the body it made. | AiAgentTest.repeatedCreateIsRefused |
| 7 | spot check round 1, chat 0/10 on flange, stepped shaft, bushing, L-bracket, crank shaft (plate 8/10; bolt_nut 10/10 has a recipe) | The model read the drawing but did not know how to compose the part. | (a) baseline on development samples (not in the spot list), no recipe: 4 of 4 fail (l_bracket 17 bodies; crank shapes wrong). (b) recipes v1 (formulas + example): 5 of 12 development samples pass; fails: flange disc made as a box and holes left out, keyway box w/d swapped, bore at z 0 and counterbore at z L, L-bracket one big box + shell, crank target written as the part title. (c) recipes v2: one copyable call line per turn with the drawing's numbers in <...>, FIRST = the exact name the first Result gave, explicit "never a box / never shell" lines, hole count before answering. 3 of 18 (worse): the model still did the sums wrong (counterbore at z = L, keyway w/d swapped even when the sample was the worked example) and added extra parts. (d) feature tools that do the sums in code: hole (through or deep, counterbore, along z/x/y, drilled from the top face), holeCircle (n holes on a PCD), keyway (shaft radius read from the body); recipes v3 call them (bushing 2 calls, flange 5). 9 of 18: plate, stepped shaft and bushing 3/3 each; flange still made the disc "Ø60" as a 60 × 60 box, L-bracket skipped the upright, crank put the webs at the wrong x (centre sums) and missed the second journal. (e) createBlock (box by the drawing's own "x = a to b" extents) and a tool-layer check: a square box whose side is a Ø of the drawing text is refused with the createCylinder line; L-bracket and crank recipes v4 use createBlock. (f) owner 2026-12-04: calc tool (the model copies numbers, calc for every sum), sketchExtrude for the model (DeepCAD chat), training calls written with the feature tools + calc (numbers as on the drawing). | A recipe skill per family (formulas from the drawing's numbers + one worked example from a development sample), loaded by the drawing's own words; MAX_BODIES 3. | AiRecipeChoiceTest; AiFeatureToolsTest (4 development samples with the tools = factory build); loop on development samples |

## DeepCAD: every skip and every scaled model (factory, owner rules 2026-12-04)

Owner rules 2026-12-04: no extrude limit; no skip for size (scaled uniformly to about 200 mm when over 10 m, under 5 mm, or with an extrude under 0.1 mm); skipped only when the model's own data is inconsistent. Test split in order until 200 built; most extrudes in one model: 9.

### Skipped (20)

| DeepCAD id | Why |
|---|---|
| 0044/00440420 | DeepCAD's stored box differs from its own sequence: box [-227.04, -400.0, -115.06, 226.96, 0.0, 115.02] vs DeepCAD [-613.04, -400.0, -310.5, 626.96, 20.0, 310.5] |
| 0020/00201600 | DeepCAD's stored box differs from its own sequence: box [-9.52, -9.52, 0.0, 9.53, 9.53, 25.4] vs DeepCAD [-9.52, -9.52, 6.35, 9.53, 9.53, 25.4] |
| 0062/00628109 | DeepCAD's stored box differs from its own sequence: box [-80.49, -59.95, 0.0, 65.54, 117.85, 101.6] vs DeepCAD [-112.26, -59.95, 0.0, -23.36, 117.85, 101.6] |
| 0032/00323599 | DeepCAD's stored box differs from its own sequence: box [0.0, 0.0, 0.0, 129.4, 101.79, 12.75] vs DeepCAD [-5.0, 0.0, 0.0, 129.4, 101.79, 12.75] |
| 0019/00195595 | DeepCAD's stored box differs from its own sequence: box [-33.34, -17.97, 0.0, 33.34, 26.48, 25.4] vs DeepCAD [-33.34, -17.97, 0.0, 33.34, 26.48, 63.5] |
| 0005/00054185 | DeepCAD's stored box differs from its own sequence: box [-8.99, -9.0, 0.0, 9.0, 9.0, 12.0] vs DeepCAD [-9.0, -9.0, 0.0, 9.0, 9.0, 14.0] |
| 0034/00349358 | DeepCAD's stored box differs from its own sequence: box [0.0, 0.0, 0.0, 69.85, 44.45, 3.18] vs DeepCAD [0.0, 0.0, 0.0, 69.85, 44.45, 53.98] |
| 0070/00700252 | DeepCAD's stored box differs from its own sequence: box [-5.55, -6.41, 0.0, 5.56, 6.41, 2.5] vs DeepCAD [-5.55, -6.41, 0.0, 5.56, 6.41, 3.5] |
| 0048/00486618 | DeepCAD's stored box differs from its own sequence: box [-107.98, -24.38, -47.7, 44.42, 0.0, 55.93] vs DeepCAD [-107.98, -17.02, -47.7, 44.42, 11.43, 55.93] |
| 0047/00479292 | DeepCAD's stored box differs from its own sequence: box [0.0, 0.0, 0.0, 100.0, 50.0, 30.0] vs DeepCAD [0.0, 0.0, 0.0, 100.0, 50.0, 80.0] |
| 0004/00042414 | DeepCAD's stored box differs from its own sequence: box [-90.0, -10.4, -10.0, 90.0, 10.4, 39.0] vs DeepCAD [-113.0, -10.4, -10.0, 90.0, 10.4, 80.0] |
| 0076/00767229 | DeepCAD's stored box differs from its own sequence: box [-8.49, -8.5, -9.0, 8.5, 8.5, 11.0] vs DeepCAD [-8.5, -8.5, 0.0, 8.5, 8.5, 11.0] |
| 0009/00091786 | DeepCAD's stored box differs from its own sequence: box [-5.75, -7.5, -7.5, 12.75, 7.5, 25.5] vs DeepCAD [-5.75, -17.5, -7.5, 12.75, 7.5, 25.5] |
| 0084/00844239 | DeepCAD's stored box differs from its own sequence: box [0.0, -24.42, 0.0, 28.15, 0.0, 38.0] vs DeepCAD [0.0, -38.0, 0.0, 38.0, 0.0, 38.0] |
| 0058/00586508 | DeepCAD's stored box differs from its own sequence: box [-37.63, -60.0, -26.72, 4.37, 0.0, 27.53] vs DeepCAD [-37.63, -64.0, -26.72, 4.37, 0.0, 27.53] |
| 0071/00711177 | DeepCAD's stored box differs from its own sequence: box [-603.01, -30.0, -592.65, 196.99, 0.0, 607.35] vs DeepCAD [-647.51, -99.72, -612.65, 241.49, 325.0, 627.35] |
| 0044/00446108 | DeepCAD's stored box differs from its own sequence: box [-29.37, -6.35, -52.49, 29.08, 12.7, 41.23] vs DeepCAD [-29.37, -6.35, -52.49, 29.08, 31.75, 41.23] |
| 0026/00269476 | DeepCAD's stored box differs from its own sequence: box [-716.51, -150.0, -709.14, 2198.49, 0.0, 540.86] vs DeepCAD [-866.51, -2650.0, -859.14, 2198.49, 0.0, 540.86] |
| 0032/00326432 | DeepCAD's stored box differs from its own sequence: box [0.0, -66.13, -63.22, 25.4, 75.73, 58.62] vs DeepCAD [0.0, -66.13, -63.22, 50.8, 75.73, 58.62] |
| 0031/00310401 | DeepCAD's stored box differs from its own sequence: box [-2.99, -3.0, 0.0, 3.0, 3.0, 20.0] vs DeepCAD [-3.0, -3.0, 0.0, 3.0, 3.0, 21.0] |

### Scaled (3)

| DeepCAD id | Sample | Factor | Extrudes |
|---|---|---|---|
| 0096/00969646 | 108 | ×0.00273 | 2 |
| 0091/00918795 | 158 | ×0.0186 | 1 |
| 0032/00327377 | 185 | ×0.0149 | 1 |

Evidence that each skip is DeepCAD's own inconsistency (checked one by one): 15 of the 20 have sketches or profiles that
no extrude uses (the sequence lost features the stored box still holds): 0062, 0032/00323599, 0019, 0034, 0048, 0047, 0004,
0076, 0009, 0058, 0071/00711177, 0044/00446108, 0026, 0032/00326432, 0031. The other 5 are single-step models whose box
cannot come from their one extrude: 0044/00440420 (one 400 mm extrude of a 454 × 230 profile, box 1240 × 420 × 621),
0020 (5 + 6.35 mm stack, box starts at 6.35), 0005 (5 + 7 mm, box 14), 0070 (2.5 mm extrude, box 3.5), 0084 (28.15 × 24.42
profile, box 38 × 38). DeepCAD's own rebuild (cadlib) agrees with ours where it was checked (0062: arc side).

## Map, then task by task (AiMap), host loop with real Gemma, development samples only

| Try | Approach | plate-001 | bushing-001 | flange-001 | Notes |
|---|---|---|---|---|---|
| map-1 | AiMap as built (map conversation, then one checked task per conversation) | PASS | FAIL | FAIL | bushing: map wrote combine T1 with "T2 T3" (holes) 3× → 3 bad answers. flange: disc Ø60 as a box, through bore depth 20, map ended with delete T3 (the part) |
| map-2 | 4 map checks, each refusal says why: joining a feature to its own body (→ map_done), square box of a drawing Ø (→ createCylinder), "Ø.. through" with depth > 0 (→ depth 0), deleting the part the map builds. Tests AiMapTest fail before, pass after | PASS | FAIL | FAIL | bushing: "with":"T2 T3" hit the generic id error first, same answer 3×. flange: box refusal worked (→ cylinder), then bore as a loose cylinder, invented chamfers, thread, hexBolt |
| map-3 | combine with several ids → feature message or "one combine per body"; a feature tool only when the drawing names it (chamfer, thread/M, bolt, nut, shell/wall, keyway, PCD, sphere, hex); map_done refused while the map leaves more/fewer bodies than the drawing, naming the loose ones | PASS | PASS | FAIL | flange: chamfer refused (map_done after), but the loose bore cylinder passed map_done: the flange drawing states no body count → 2 bodies |
| map-4 | body count from the parts list (one numbered row per body) when the drawing states none | PASS | PASS | FAIL | flange: the loose-body refusal fired at map_done, but it was the 3rd refusal in a row (2 chamfer, 1 map_done) → map ended |
| map-5 | only the SAME refused answer 3× ends the map (turn cap 60 stays); the loose-body refusal shows the combine line (main body target, loose body with) | PASS | PASS | FAIL | flange: the combine hint worked at once (T6 subtract T1 with T4); then the same refused chamfer (hub) 3× ended the map |
| map-6 | a feature the drawing does not name is dropped ("Not added …, next task"), not an error the model can repeat | PASS | PASS | PASS | 3 of 3; flange map: cylinder after the Ø refusal, subtract after the loose-body hint |

| map-7 | ids and frames in the map (docs/ai/ID-FRAMES.md) | FAIL | FAIL | FAIL | plate: 21 empty groups THROW1..21 copied from the prompt example; 140 laundered with calc "140" |
| map-8 | group/repeat lines only "when the drawing repeats a set of parts" (neutral example G1); a new group refused while the last has no part; empty group cannot end the map; calc of a bare number refused | FAIL | FAIL | FAIL | ids confused: the hole took the plate's id P1 as its own, then P2 as both id and body; T1 framed in itself; a join's target = its own id |
| map-9 | the app gives the id when the model's is taken or names the part it acts on (next free id by tool type: hole H, join U ...); a frame inside itself = world; target = own id refused with the reason; prompt example: T1 PL1 plate, T2 H1 hole on PL1 | PASS | PASS | FAIL | app-given ids worked ("id H1 given by the app"); flange: a group line with "axis":[0,0,0] 3× |
| map-10 | zero axis with no turn = default z (refused only with a turn); an empty group at map_done is dropped, not refused | PASS | PASS | FAIL: after its 4 right tasks the flange opened group G1 and wrote the whole flange again in nested groups G1..G4 until the turn limit | logs/loop-map10.txt |
| map-11 | a group (or repeat) is refused when the drawing repeats no set (no "throw 2", "identical", "repeat" words); the same part again (same tool, numbers, world place) is refused | PASS | PASS | FAIL: groups and the copied hub were refused, but it cycled group → hub → the same bore again (H1..H9, a new id each time) until the turn limit | logs/loop-map11.txt |
| map-12 | owner plan item 8: the model writes no id (grammar has no "task"/"ref"); the code gives task and part ids by type and lists the parts each turn; the same feature on the same part again is refused. Item 10: new samples 010 of each family (never used in a loop) | plate PASS | 1 of 8 | bushing, stepped shaft, crank, L-bracket: "body":"T1 BU1" copied whole from the parts list; bushing map_done after the cylinder (Ø8, Ø18 unused); flange disc Ø145 as a 145 x 16 box; bolt_nut nut hole Ø8 not Ø6.6, no subtractKeep; deepcad calc "13.5" x3 | logs/loop-map12.txt |
| map-13 | parts list id first ("BU1 bushing [T1]"); a copied entry with one id is that id; map_done needs every drawing Ø used and the named features (subtractKeep, keyway, holeCircle); a box side that is a round part's Ø is refused; calc of a drawing number says "write it as it is". New samples 011 | bushing, plate PASS | 2 of 8 | l_bracket calc "90/2" 57 times (each answered, never refused); deepcad calc of its own result 1980 x3; crank joined then looped to the turn limit; flange, stepped shaft, bolt_nut built the wrong sizes | logs/loop-map13.txt |
| map-14 (last round, plan item 12) | skeleton from the drawing (F1.. lines with Ø, sizes, named features) in the first turn and "Left from the drawing" in each reply (item 11); the same answer 3 times in a row, accepted or not, ends the map (told on the 2nd). New samples 012 | bushing, plate PASS | 2 of 8 | no map looped: the 6 failures ended in 5–12 map turns (the repeat guard, or wrong sizes caught by the final check): bolt_nut nut hole Ø8 not Ø6.6 repeated; crank calc "40 - 0" repeated; deepcad joined its own parts; stepped shaft a keyway name with no call repeated; flange and L-bracket wrong sizes | logs/loop-map14.txt |

**Rounds closed (plan item 12: at most 2 rounds of fixes on new samples).** Host-loop baseline on the final map code (map-14,
samples 012, never tuned on): plate PASS, bushing PASS; flange, stepped shaft, L-bracket, bolt + nut, crank shaft, DeepCAD FAIL
(2 of 8). Over the three new-sample runs (010/011/012): plate 3/3, bushing 2/3, all other families 0/3. No more refusal rules
before training; the 240-run chat on the final code gives the per-family baseline of the Phase 1 report.

## Round 2 replay (all samples, no model), 2026-12-04

CI runs 47274831998, 47274840818, 47274849661, 47274857719 (plans spot-replay-1of4..4of4): **1,607 of 1,607 pass**
(7 families × 200, DeepCAD 207). No crash, no ANR, no FATAL in logcat. Checked by eye: video end frames (plate with 4 holes,
DeepCAD ring, counterbored bushing). Table: docs/ai/spot-round2-replay.md.

Chat round 2 (24 runs 47279098970…47279186335) ran on the code before the id map: per plan item 10 their results are a
baseline only. Run 47279141501 failed on a Maven download (HTTP 4xx for error_prone_annotations 2.3.1, not the app);
rerun with --failed.

Chat round 3 (final map code c86efa5, 240 samples of tests/ai/spot/chat.txt, 24 runs 47292024414…47292219002): the
per-family pre-training baseline. Two of the 240 (plate-011, flange-012) were also host-loop test samples (tested once
each, not tuned on).

## Data gate (plan, owner 2026-12-04), commit 700054f

Every correct factory map through the real map check (AiMistakeFactoryTest, `AI_MISTAKES=tests/ai/factory`): **1607 of 1607 accepted**.
Fixed on the way: DeepCAD notes printed 3 decimals vs the calls' 2; a sketch circle's r covers its Ø (±0.0101); DeepCAD 060/191 had the
same join/cut twice in a row (one kept, geometry the same); the repeat guard ended the map on the 3rd map_done of a 3-part drawing (fixed in AiMap, test eachDrawingPartTakesItsOwnMapDone).
Synthetic mistake -> fix: 33,108 examples (1,465 injected lines not refused, dropped); per rule in build/map-rules/map-rules.md.
Replay on the final code: CI runs 47297611166, 47297623114, 47297634877, 47297646312 (spot-replay-1of4..4of4).

## Chat round 3 = Phase 1 baseline (code c86efa5, before the repeat-count rule), replay on 700054f

Table: docs/ai/spot-round3.md. Replay 1607/1607. Chat (30 new samples per family, real Gemma 4 E2B CPU on the runners):
plate 23/30, bushing 19/30, stepped_shaft 2/30, flange 0/30, bolt_nut 0/30, l_bracket 0/30, crank_shaft 0/30, deepcad 0/30.
Why the 154 failures stopped: map over the turn limit 26; the same answer 3 times 65+ (mostly a repeated calc or combine);
the model server failed 37 (21 RESOURCE_EXHAUSTED = context full, 16 FAILED_PRECONDITION); the rest wrong size or place.
Plate's 7 wrong parts said "done" with a hole missing: the hole the repeat-count rule (check gate) now refuses.
This is the pre-training baseline; it is not tuned further (plan item 12).

## Gates on the final map code (owner 2026-12-04), commit after "signed coordinate differences"

- Data gate: 1607 of 1607 correct factory maps accepted.
- Check gate (docs/ai/check-gate.md): 34,573 injected mistakes; 34,362 refused at their line (each a synthetic example),
  211 "map_done too early" passed the line (a new drawing part) and were all caught by the final check; 0 change the part.
  Fixed on the way (tests first): repeat counts per Ø (6× Ø8, n holes, n places, "and z ="), equal not just present (extra
  refused at its line, missing at map_done, final check); every feature-line number used (range ends and labels excepted,
  sizes as signed coordinate differences); one sketchExtrude per numbered sketch step; nut d is the thread size; arcs are no Ø.
- Clean refusal: a correct line right after a refused mistake was refused 0 times (test aRefusedLineLeavesNothingBehind).

## Context (owner 2026-12-04)
The 37 model-server failures of chat round 3 (21 RESOURCE_EXHAUSTED "8067 tokens in the context + 151 input >= 8192",
16 FAILED_PRECONDITION "Prefill input length exceeds available state entries") were all the map conversation after 18–33
turns (about 20,000 characters): old turns were never dropped, and its system prompt with all skills was 11,956 characters
(the task's, with every tool, 13,821). Fix (principle item 2): every map line and every task is a fresh conversation.
A map line gets the map grammar and tools, the skills that fit (learned rules, the part's recipe), the request, this part of
the drawing, the last calc results and the reply to the last line (parts with ids, what is left). A task gets only its own
tool and calc, the map summary and its call. Budget: 4096 tokens until the phone value is measured, at most 80 % of it
(AiMap.PROMPT_CHARS = 8,192 characters at 2.5 per token); the prompt size of every turn is in the log ("context map turn N",
"context T3 try 1"). Test everyMapLineAndTaskFitsThePhoneContext (old code: 17,153 characters in one conversation).

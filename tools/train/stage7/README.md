# Stage 7 data (owner 2026-12-19)

Owner: stage 7 gets NEW examples from sources other than Zero-to-CAD and other than the factory, and stage 7 learns from stage 6.

## 1. What is excluded
- **Zero-to-CAD** (the z2c data and the Zero-to-CAD 100 test set): not used.
- **The factory** (`tools/train/stage6/specs.py` and the earlier factory families: random sizes from a fixed grid): not used.
- **DeepCAD** (already in the v3 training data): not used.
- Test sets (lora-1000, dev 300, Zero-to-CAD 100) stay out; `leak_gate.py` runs on every row file.

## 2. Sources and licenses
| Source | What we take | License |
|---|---|---|
| cq_warehouse (github.com/gumyr/cq_warehouse, commit a57bb7a), CSVs copied to `sources/` | ISO 4014 / 4017 hex bolts (s, k, lengths), ISO 4032 / 4033 / 4035 nuts (s, m), ISO 7089 / 7091 / 7093 / 7094 washers (d1, d2, h), ISO 273 clearance holes (close / normal / loose), SKF single row bearings (deep groove, sealed, angular contact, cylindrical roller, tapered roller: d, D, B or T, designation) | Apache-2.0 (`sources/LICENSE-cq_warehouse-Apache-2.0`) |
| CadQuery documentation examples (github.com/CadQuery/cadquery, doc/examples.rst) | "Plate with Hole" (80 x 60 x 10, Ø22) and "A Parametric Bearing Pillow Block" (30 x 40 x 10, Ø22, 4 x Ø2.4 cbore Ø4.4 x 2.1), their exact numbers | Apache-2.0 |
| Published standard rules (facts, no text copied) | EN 10058 flat bar widths / thicknesses for plate sizes, EN 1993-1-8 edge distance (1.2 / 1.5 / 2.0 x d0), ISO 888 thread length for ISO 4014, tap drill = d - P | not copyrightable values |

All sizes in a request are catalogue values (e.g. M8 normal clearance = 9 mm, bearing 6204 = 47 x 20 x 14, ISO 4017 M10 s 16 k 6.69), not grid picks.

## 3. How rows are made
1. `specs_ext.py` writes gold specs in the stage 6 format (`id, kind, src, task, say, w0, scene, expect`), English and Arabic.
2. `rows.sh` (CI mode `train-s7-rows` on branch `stage7-data`) runs them through the app's real AiAgents on genie-diag with `Stage7RowsTest.kt` (the stage 6 recorder plus hexBolt / hexNut / subtractKeep with the app's own Result texts). Every conversation the app opens is a row; `unload_skill` gives a new conversation, as in stage 6.
3. `check.py`: counts, rejects (target 0), length (target <= 4096 tokens), Skill rule (every load has its unload right after the Skill's last step and before the answer). Then `leak_gate.py`.
4. The rows come back gzipped in `out/` on this branch. Nothing is uploaded to Kaggle and no training is started.

Skill use follows stage 6: rings (washers, bearing envelopes) load recipe-bushing, drilled plates load recipe-plate, both unloaded right after their last step; bolts, nuts and bolt + nut need no Skill (every value is in the request and the tools are in the tool list); plates given as drawing extents use createBlock + hole with no Skill.

## 4. Kinds and the device failures they target (qdc-vs-kaggle-comparison.md)
| kind | tools | targets |
|---|---|---|
| plate_points | createBox + hole at signed x / y | sign flips (x / y negative), 11 device errors |
| plate_corner | createBox + cornerHole (all or one corner) | corner-hole x / y, decimals like 6.6 / 5.5 |
| plate_block | createBlock x0..z1 + hole | "x0..z1 missing, w,d,h extra" (5) and missing y1 (1) |
| washer, bearing | createCylinder + hole | big value errors: copy odd catalogue numbers (0.55, 14.25, 6.69) |
| bolt, nut, bolt_nut | hexBolt, hexNut, subtractKeep | value copying with many keys; tools the factory never used |
| cq_example | box + hole + cornerHole with counterbore | real tutorial parts |

Not covered here (judge / plan role errors, 25 + 18 + 6): those are role rows, they come from stage 6's role evaluation (section 5).

## 5. Stage 7 learns from stage 6 (owner 2026-12-19)
- **Start from stage 6:** stage 7 trains on top of the best stage 6 adapter (the checkpoint that passes the stage 6 gate), not from the stage 4 / base adapter.
- **Stage 6 mistakes become stage 7 rows:** when the stage 6 evaluation (dev 300, Zero-to-CAD 100, the new test set, and the QDC 1000 on the device) is out, every confirmed failure type gets new training rows here. They go in `specs_s6fix.py` (not written yet: it waits for the stage 6 results) with NEW numbers and wording (no test question copied; leak gate 0).
- **Do not forget stage 6:** the stage 7 mix keeps a share of the stage 6 rows as replay (proposed 1 new : 1 replay, as stage 6 did with stage 4; the ratio is decided when the counts are known).
- **Gate:** stage 7 must not score below stage 6 on dev 300 and Zero-to-CAD; checkpoints as in stage 6, keep the best one.
- Stage 7 training waits until stage 6 full training is finished (GPU priority).

## 6. Result of the first recording (run 50477555584, genie-diag 5caec63c)
- 904 specs -> 1460 rows (a Skill unload opens a new conversation, so rows > specs), 0 rejects, 0 frozen (leak gate OK).
- Length: p50 about 2,140, max about 2,530 tokens (estimate chars / 3.2; stage 6 rows of the same shape measured about 2,200 real tokens). All under 4096.
- Dropped: `plate_block` (84 specs). The app refuses a createBlock from drawing extents as the first create of a one-request agent (notInRequest: the box centre, e.g. x 75, is not a number in the request). The owner keeps the app as it is (Dec 18), so the createBlock key failures are NOT covered by this data; they need an app change or another row shape.
- hexBolt / hexNut / subtractKeep Result texts in the rows are the strings of AiParts.make / EditorActivity.AiHost.exec, written out by Stage7RowsTest.kt (the recorder has no geometry); the other tools are the stage 6 recorder's.
- Files: `out/specs.jsonl`, `out/rows.jsonl.gz`, `out/summary.txt`; copy in /mnt/project-files/solidsketch-ai/stage7/.

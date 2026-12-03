# SKILLS-LOOP ladder: real Gemma 4 E2B CPU build, 3 runs per step (2026-12-03)

Host harness `bash scripts/ai_loop.sh 01,02,03,04,05,06,07,08,09,10 3` (AiLoopTest: the app's AiAgents, skills,
grammar and sscore geometry; model gemma-4-E2B-it.litertlm on the CPU through tools/ai_loop/gemma_server.py).
Rules kept = rows of docs/ai/rules/log.md that the step needed (0 = none).

| Ladder step | Pass | Calls (run 1/2/3) | Seconds | Tools used | Tools added | Rules kept |
|---|---|---|---|---|---|---|
| 01_box | 3/3 | 1/1/1 | 21/21/21 | createBox | — | 0 |
| 02_plate_hole | 3/3 | 3/3/3 | 26/25/25 | createBox, createCylinder, combine | — | 1, 2 |
| 03_cylinder | 3/3 | 1/1/1 | 22/22/21 | createCylinder | — | 0 |
| 04_tube | 3/3 | 3/3/3 | 26/24/27 | createCylinder, combine | — | 1, 2 |
| 05_hex_prism | 3/3 | 1/1/1 | 22/22/24 | createPrism | createPrism | 1 |
| 06_hex_shank | 3/3 | 3/3/3 | 25/28/28 | createPrism, createCylinder, combine, delete | — | 1, 2 |
| 07_shank_chamfer | 3/3 | 2/2/2 | 26/25/25 | createCylinder, chamfer | chamfer | 1, 2 |
| 08_head_chamfer | 3/3 | 4/4/4 | 30/30/31 | createPrism, chamfer, createCylinder, combine, delete | — | 1, 2 |
| 09_nut_blank | 3/3 | 5/5/5 | 34/34/30 | createPrism, createCylinder, chamfer, subtractKeep, delete | — | 1, 2, 3 |
| 10_bolt | 3/3 | 3/3/3 | 42/39/40 | hexBolt, hexNut, subtractKeep | hexBolt, hexNut, thread, subtractKeep | 1, 2, 3 |

Total: 30/30. The bolt (10): 2 bodies, bolt 10789.5 mm³ and nut 1464.6 mm³ within ±0.5 %, nut z 40..47, thread present, 3 runs in a row.

Phone (NPU build, speed, real answers): NOT VERIFIED.

## Emulator (CI run 47180566594, plan `bolt`)
The app on Android 15 x86_64, the same Gemma CPU build served on the runner (adb reverse), PDF attached in the chat,
"Model the part in the attached drawing." 3 runs: each 2 bodies, bolt 21.94 x 19 x 88 z −8..80 volume 10797.0 (+0.07 %),
nut z 40..47 volume 1464.9 (+0.02 %), threaded; about 69 s per run. No crash or ANR. The steps showed "fail" only because the
path label stayed empty for an attachment (test hook, fixed in EditorActivity.aiChatSend). Recording:
dist/bolt-emulator-gemma-2026-12-03.mp4. Side by side with bolt.mp4: docs/ai/bolt-compare.png.

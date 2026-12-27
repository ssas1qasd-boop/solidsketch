# Sky (M10): number ranges (owner 2026-11-30)

Each K owns one range, so branches never collide. Take the next free number inside your range; never reuse a number.

## SkyOp type codes (`sscore/include/sscore_sky.h` `SKY_OP_*`, Kotlin `sky/SkyOp.kt`)
| Codes | Group | In use |
| --- | --- | --- |
| 1-39 | Deformers (K2, K3) | 1 Twist, 2 Taper, 3 Neck, 4 Wave, 5 Push, 6 Bend, 7 Stretch, 8 Spin |
| 40-59 | Slicer effects (K4) | 40 Round, 41 Shell, 42 Hole, 43 Emboss |
| 60-89 | Reserved (K5, K6, K9 if a Sky op is ever needed) | none |
| 90-99 | Body flags (K7, K8) | 90 Lock, 91 Group |

## Host test case numbers (`bash scripts/host_tests.sh 300 <numbers>`)
`sscore/src/tests.cpp`: index = block start + position in the K's own case file. Base SolidSketch cases stay 0-999.
Numbers between blocks are empty; both runners (host, in-app) skip them. A block over 100 cases aborts: give it a new range here.

| Numbers | K | File |
| --- | --- | --- |
| 1000-1099 | K0-K2 (frame, Clipper2, Twist) | `sscore/src/sky_tests.inc` |
| 1100-1199 | K3 deformers | `sscore/src/sky_tests_k3.inc` |
| 1200-1299 | K4 slicer | `sscore/src/sky_tests_k4.inc` |
| 1300-1399 | K5 body commands | `sscore/src/sky_tests_k5.inc` |
| 1400-1499 | K6 sketch | `sscore/src/sky_tests_k6.inc` |
| 1500-1599 | K7 contact, Move, Delete, Lock, Group | `sscore/src/sky_tests_k7.inc` |
| 1600-1699 | K8 push to cut, hinge, bridge, path, section | `sscore/src/sky_tests_k8.inc` |
| 1700-1799 | Loft / faces step (owner 2026-12-01: sections, Loft, tilt, faces) | `sscore/src/sky_tests_lf.inc` |
| 1800-1899 | Scene tools (owner 2026-12-26: hovering spacecraft, docs/SCENE-TOOLS.md) | `sscore/src/scene_tests.inc` |
| 1900-1999 | Clay: control cage, lattice on a part (owner 2026-12-27, docs/CLAY.md) | `sscore/src/clay_tests.inc` |

## APK versions
Every Sky APK has a versionCode above all earlier ones (Android refuses to install a lower code over a higher one).
Normal case: `260K` for K (K3 = 2603, K5 = 2605, ...); a K delivered again or out of order takes the next free code
above the last one delivered. versionName `26-sky-k3` (again: `26-sky-k3.1`). Record each APK here:

| versionCode | versionName | What | Date |
| --- | --- | --- | --- |
| 26 | 26-sky-k2 | K0-K2 (before this rule) | 2026-11-29 |
| 2603 | 26-sky-k3 | K3 (branch holds K3-K8; K3 is what is checked) | 2026-11-30 |
| 2604 | 26-sky-k4 | K4 (Round, Shell, Hole, Emboss; Twist/Path by sweep angle) | 2026-11-30 |
| 2605 | 26-sky-k3-ai1 | K3 again on the merge with origin/ai-npu (AI-1) | 2026-11-30 |
| 2606 | 26-sky-k4-ai1 | K4 again, AI-1 merged | 2026-11-30 |
| 2607 | 26-sky-k5-ai1 | K5, AI-1 merged | 2026-11-30 |
| 2608 | 26-sky-k6-ai1 | K6, AI-1 merged | 2026-11-30 |
| 2609 | 26-sky-k7-ai1 | K7, AI-1 merged | 2026-11-30 |
| 2610 | 26-sky-k8-ai1 | K8, AI-1 merged | 2026-11-30 |
| 2611 | 26-sky-k6b-ai1 | K6: 28 / 29 drawn as the videos, clips cut from the recording start | 2026-11-30 |
| 2612 | 26-sky-lf1-ai1 | Loft / faces part 1: Move a sketch, sections, Y through all (Smooth / Straight), guide rail | 2026-12-01 |
| 2613 | 26-sky-ovl1-ai1 | Bug fixes 1 (giant bodies) + 2 (Clear all / N) and the Sky overlays (36 + A, B, C) | 2026-12-01 |
| 2614 | 26-sky-fin1-ai1 | Finish plan: label, Bug 3 / 3c, overlays 21 / 23 / 32, L4, L5, C, D, E, F, K9 | 2026-12-01 |
| 2615 | 26-sky-fin2-ai1 | 2614 + a letter ends a waiting tool (X read as Copy), N resets the view, B fits (K9 01) | 2026-12-01 |
| 2616 | 26-ai-agents1 | AI agents: the assistant as a chat that splits a request into up to 4 agents (branch ai-agents) | 2026-12-02 |

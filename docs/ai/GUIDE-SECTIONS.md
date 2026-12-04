# User guide as skill sections

From docs/guide/SolidSketch_User_Guide_small.pdf by `python3 tools/guide/split_guide.py` (safe to rerun) into app/src/debug/assets/ai/skills/guide-*: one section per tool, one per worked example (crankshaft project: one per step; chapter 4 bolt and nut: drawing, by hand, by the AI). A section loads only for a question (AiSkills.choose); where the guide's UI steps have a Gemma tool, the section ends with that tool line (docs/ai/TOOLS.md). Checked by AiGuideTest.

| Skill | Section | Page | Chars | Gemma tool line |
|---|---|---|---|---|
| guide-c1-how-it-works | How it works | 5 | 828 |  |
| guide-c1-the-screen | The screen | 6 | 757 |  |
| guide-c1-change-view | Change view | 6 | 418 |  |
| guide-c1-grid-plane | Grid plane | 7 | 1011 |  |
| guide-c1-gestures-help | Gestures & help | 8 | 373 |  |
| guide-c1-choose-a-sketch-plane | Choose a sketch plane | 9 | 597 |  |
| guide-c1-line | Line | 9 | 623 | yes |
| guide-c1-polyline | Polyline | 10 | 652 | yes |
| guide-c1-rectangle | Rectangle | 10 | 526 | yes |
| guide-c1-circle | Circle | 11 | 432 | yes |
| guide-c1-arc | Arc | 11 | 604 | yes |
| guide-c1-polygon | Polygon | 12 | 545 | yes |
| guide-c1-exact-values-keypad | Exact values (keypad) | 12 | 400 |  |
| guide-c1-constraints | Constraints | 13 | 388 |  |
| guide-c1-edit-sketch | Edit sketch | 13 | 472 |  |
| guide-c1-sketch-on-a-face | Sketch on a face | 14 | 390 |  |
| guide-c1-offset-plane | Offset plane | 14 | 448 |  |
| guide-c1-extrude | Extrude | 15 | 676 | yes |
| guide-c1-cut-a-hole | Cut a hole | 15 | 569 | yes |
| guide-c1-revolve | Revolve | 16 | 532 | yes |
| guide-c1-push-pull-a-face | Push / pull a face | 16 | 479 |  |
| guide-c1-loft | Loft | 17 | 529 | yes |
| guide-c1-union | Union | 18 | 428 | yes |
| guide-c1-subtract | Subtract | 18 | 495 | yes |
| guide-c1-intersect | Intersect | 19 | 428 | yes |
| guide-c1-select-a-body | Select a body | 20 | 515 |  |
| guide-c1-move-rotate | Move / Rotate | 20 | 544 | yes |
| guide-c1-mirror | Mirror | 21 | 435 | yes |
| guide-c1-pattern | Pattern | 21 | 466 | yes |
| guide-c1-material | Material | 22 | 352 |  |
| guide-c1-section-view | Section View | 22 | 369 |  |
| guide-c1-items-list | Items list | 23 | 350 |  |
| guide-c1-undo-redo-and-history | Undo, Redo and History | 23 | 538 |  |
| guide-c1-fillet | Fillet | 24 | 492 | yes |
| guide-c1-chamfer | Chamfer | 24 | 458 | yes |
| guide-c1-shell | Shell | 25 | 459 | yes |
| guide-c1-7-files | 7. Files | 26 | 379 |  |
| guide-c1-open-a-model | Open a model | 26 | 373 |  |
| guide-c1-export-step-and-stl | Export STEP and STL | 27 | 509 |  |
| guide-c1-import-dxf | Import DXF | 27 | 366 |  |
| guide-c1-open-the-ai-assistant | Open the AI assistant | 28 | 741 |  |
| guide-c1-what-it-can-do | What it can do | 28 | 770 |  |
| guide-c1-the-result-on-the-model | The result on the model | 29 | 517 |  |
| guide-c1-if-the-model-is-missing | If the model is missing | 29 | 646 |  |
| guide-c1-9-project-a-crankshaft-in-27-steps | 9. Project: a crankshaft in 27 steps | 30 | 1557 |  |
| guide-c1-the-drawing-cs-4l60 | The drawing CS-4L60 | 30 | 616 |  |
| guide-c1-crankshaft-step-01-main-journal-m1 | Crankshaft step 01: Main journal M1 | 39 | 524 |  |
| guide-c1-crankshaft-step-02-web-w1-2d-3d-and-back | Crankshaft step 02: Web W1: 2D, 3D and back | 39 | 560 |  |
| guide-c1-crankshaft-step-03-crankpin-p1-0 | Crankshaft step 03: Crankpin P1 · 0° | 40 | 413 |  |
| guide-c1-crankshaft-step-04-web-w2 | Crankshaft step 04: Web W2 | 40 | 360 |  |
| guide-c1-crankshaft-step-05-main-journal-m2 | Crankshaft step 05: Main journal M2 | 41 | 391 |  |
| guide-c1-crankshaft-step-06-web-w3-turned-180 | Crankshaft step 06: Web W3 · turned 180° | 41 | 441 |  |
| guide-c1-crankshaft-step-07-crankpin-p2-180 | Crankshaft step 07: Crankpin P2 · 180° | 42 | 416 |  |
| guide-c1-crankshaft-step-08-web-w4 | Crankshaft step 08: Web W4 | 42 | 355 |  |
| guide-c1-crankshaft-step-09-main-journal-m3-thrus | Crankshaft step 09: Main journal M3 · thrust | 43 | 443 |  |
| guide-c1-crankshaft-step-10-union-the-half-crank | Crankshaft step 10: Union the half crank | 43 | 378 |  |
| guide-c1-crankshaft-step-11-mirror | Crankshaft step 11: Mirror | 44 | 352 |  |
| guide-c1-crankshaft-step-12-union-both-halves | Crankshaft step 12: Union both halves | 44 | 375 |  |
| guide-c1-crankshaft-step-13-nose-and-seal-step | Crankshaft step 13: Nose and seal step | 45 | 453 |  |
| guide-c1-crankshaft-step-14-union-the-nose | Crankshaft step 14: Union the nose | 45 | 333 |  |
| guide-c1-crankshaft-step-15-flange | Crankshaft step 15: Flange | 46 | 354 |  |
| guide-c1-crankshaft-step-16-union-the-flange | Crankshaft step 16: Union the flange | 46 | 334 |  |
| guide-c1-crankshaft-step-17-fillets-r2-5 | Crankshaft step 17: Fillets R2.5 | 47 | 416 |  |
| guide-c1-crankshaft-step-18-chamfers-1-mm | Crankshaft step 18: Chamfers 1 mm | 47 | 384 |  |
| guide-c1-crankshaft-step-19-flywheel-bolt-holes-6 | Crankshaft step 19: Flywheel bolt holes · 6 × | 48 | 592 |  |
| guide-c1-crankshaft-step-20-pilot-bore | Crankshaft step 20: Pilot bore | 48 | 395 |  |
| guide-c1-crankshaft-step-21-keyway-8-4 | Crankshaft step 21: Keyway 8 × 4 | 49 | 431 |  |
| guide-c1-crankshaft-step-22-front-centre-hole-m10 | Crankshaft step 22: Front centre hole · M10 | 49 | 437 |  |
| guide-c1-crankshaft-step-23-oil-hole-p1-m1 | Crankshaft step 23: Oil hole · P1 → M1 | 50 | 461 |  |
| guide-c1-crankshaft-step-24-oil-holes-p2-p3-p4 | Crankshaft step 24: Oil holes · P2, P3, P4 | 50 | 407 |  |
| guide-c1-crankshaft-step-25-subtract | Crankshaft step 25: Subtract | 51 | 369 |  |
| guide-c1-crankshaft-step-26-save-as-crankshaft-ss | Crankshaft step 26: Save as crankshaft.ss | 51 | 373 |  |
| guide-c1-crankshaft-step-27-reopen-crankshaft-ss | Crankshaft step 27: Reopen crankshaft.ss | 52 | 386 |  |
| guide-c1-the-check | The check | 52 | 550 |  |
| guide-c1-unlock-solidsketch-pro | Unlock SolidSketch Pro | 53 | 725 |  |
| guide-c2-turn-sky-mode-on | Turn Sky mode on | 55 | 482 |  |
| guide-c2-how-sky-works | How Sky works | 56 | 822 |  |
| guide-c2-getting-started | Getting started | 57 | 1481 |  |
| guide-c2-letters-at-a-glance | Letters at a glance | 58 | 1048 |  |
| guide-c2-sketches-and-solids | Sketches and solids | 59 | 254 |  |
| guide-c2-box | Box | 59 | 421 | yes |
| guide-c2-rectangle | Rectangle | 59 | 537 | yes |
| guide-c2-circle | Circle | 60 | 477 | yes |
| guide-c2-square-and-hexagon | Square and hexagon | 60 | 552 | yes |
| guide-c2-polyline | Polyline | 60 | 687 | yes |
| guide-c2-extrude | Extrude | 61 | 576 | yes |
| guide-c2-revolve | Revolve | 61 | 588 | yes |
| guide-c2-helical-spring-thread | Helical (spring, thread) | 61 | 621 | yes |
| guide-c2-sweep | Sweep | 62 | 424 | yes |
| guide-c2-loft | Loft | 62 | 590 | yes |
| guide-c2-copy-a-profile | Copy a profile | 62 | 360 |  |
| guide-c2-mirror-a-profile | Mirror a profile | 63 | 337 |  |
| guide-c2-move-a-sketch | Move a sketch | 63 | 449 |  |
| guide-c2-tilt-a-profile | Tilt a profile | 63 | 490 |  |
| guide-c2-draw-on-a-face | Draw on a face | 64 | 416 |  |
| guide-c2-loft-from-a-face | Loft from a face | 64 | 453 |  |
| guide-c2-extrude-on-a-face | Extrude on a face | 64 | 430 |  |
| guide-c2-shaping-a-body | Shaping a body | 65 | 248 |  |
| guide-c2-twist | Twist | 65 | 452 |  |
| guide-c2-spin | Spin | 65 | 381 |  |
| guide-c2-bulge-and-bend | Bulge and Bend | 66 | 410 |  |
| guide-c2-neck | Neck | 66 | 301 |  |
| guide-c2-bend-from-a-point | Bend from a point | 66 | 441 |  |
| guide-c2-taper | Taper | 67 | 276 |  |
| guide-c2-stretch | Stretch | 67 | 311 |  |
| guide-c2-wave | Wave | 67 | 304 |  |
| guide-c2-round | Round | 68 | 444 | yes |
| guide-c2-shell | Shell | 68 | 365 | yes |
| guide-c2-hole | Hole | 68 | 453 | yes |
| guide-c2-emboss | Emboss | 69 | 317 |  |
| guide-c2-copy | Copy | 70 | 209 |  |
| guide-c2-array | Array | 70 | 426 | yes |
| guide-c2-mirror | Mirror | 71 | 392 | yes |
| guide-c2-polar-array | Polar array | 71 | 546 | yes |
| guide-c2-slice | Slice | 71 | 334 |  |
| guide-c2-move | Move | 72 | 521 | yes |
| guide-c2-contact | Contact | 72 | 392 |  |
| guide-c2-push-to-cut | Push to cut | 72 | 357 |  |
| guide-c2-hinge | Hinge | 73 | 327 |  |
| guide-c2-bridge | Bridge | 73 | 365 |  |
| guide-c2-follow-path | Follow path | 73 | 379 |  |
| guide-c2-group | Group | 74 | 362 |  |
| guide-c2-lock | Lock | 74 | 312 |  |
| guide-c2-delete | Delete | 74 | 435 | yes |
| guide-c2-faces | Faces | 75 | 188 |  |
| guide-c2-select-a-face | Select a face | 75 | 370 |  |
| guide-c2-push-a-face-ex | Push a face (Ex) | 75 | 373 |  |
| guide-c2-slide-a-face-move | Slide a face (Move) | 76 | 367 |  |
| guide-c2-measure | Measure | 77 | 226 |  |
| guide-c2-section-view | Section view | 77 | 424 |  |
| guide-c2-plan-2d-top-view | Plan 2D (top view) | 78 | 292 |  |
| guide-c2-undo-and-redo | Undo and Redo | 78 | 299 |  |
| guide-c2-save-open-stl-new | Save, Open, STL, New | 78 | 1497 |  |
| guide-c3-how-it-works | How it works | 80 | 1168 |  |
| guide-c3-open-the-assistant-and-ask | Open the assistant and ask | 81 | 876 |  |
| guide-c3-watch-the-agents-work | Watch the agents work | 83 | 1044 |  |
| guide-c3-the-result | The result | 86 | 428 |  |
| guide-c3-the-result-in-numbers | The result in numbers | 87 | 1502 |  |
| guide-c3-undo-and-cancel | Undo and cancel | 88 | 751 |  |
| guide-c3-behind-the-scenes-the-plan-and-the-split | Behind the scenes: the plan and the split | 90 | 1573 |  |
| guide-c3-behind-the-scenes-turns-undo-cancel | Behind the scenes: turns, Undo, cancel | 91 | 1570 |  |
| guide-c3-request-1-10-agents | Request 1: 10 agents | 93 | 1498 |  |
| guide-c3-request-2-20-agents-in-arabic | Request 2: 20 agents in Arabic | 97 | 1330 |  |
| guide-c3-request-3-50-agents | Request 3: 50 agents | 101 | 922 |  |
| guide-c3-behind-the-scenes-number-plan-results | Behind the scenes: number, plan, results | 104 | 1579 |  |
| guide-c3-the-old-way-and-the-new-way-compared | The old way and the new way compared | 105 | 1556 |  |
| guide-c3-what-is-different-on-your-phone | What is different on your phone | 106 | 1534 |  |
| guide-c4-a-the-drawing-6-sheets | A · The drawing (6 sheets) | 108 | 1526 |  |
| guide-c4-b-by-hand-the-10-steps | B · By hand: the 10 steps | 114 | 1615 | yes |
| guide-c4-c-the-ai-assistant-builds-it-from-the-pd | C · The AI assistant builds it from the PDF | 116 | 1744 | yes |
150 sections, 39 with a tool line

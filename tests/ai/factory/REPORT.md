# Factory check (AI plan Phase 1)

Each sample: built from its calls, written as part.ss + drawing.pdf, then the calls read back from calls.jsonl (AiAgent.validate) and replayed must give the .ss bodies (box ± 0.05, volume ± 0.5 %); the family formula volume ± 0.5 % where there is one; DeepCAD: the box of DeepCAD's own bounding box.

| Family | Samples | Rebuilt = .ss | Formula / extra check | ms each | Notes |
|---|---|---|---|---|---|
| plate | 200 | 200 | 200/200 | 377 |  |
| flange | 200 | 200 | 200/200 | 489 |  |
| stepped_shaft | 200 | 200 | 200/200 | 283 |  |
| bushing | 200 | 200 | 200/200 | 320 |  |
| bolt_nut | 200 | 200 | – (thread) | 2675 |  |
| l_bracket | 200 | 200 | 200/200 | 944 |  |
| crank_shaft | 200 | 200 | 200/200 | 479 |  |
| deepcad | 200 of 227 converted (test split, ≤ 6 extrudes) | 200 | box = DeepCAD ± 1 % | 152 | skipped: DeepCAD's stored box differs from its own sequence 25, over 6 extrudes 11, build/check: IllegalArgumentException 1, build/check: Extrude 1 volume 82.81 vs 78.54 1; 0044/00440420: box [-227.04, -400.0, -115.06, 226.96, 0.0, 115.02] vs DeepCAD [-613.04, -400.0, -310.5, 626.96, 20.0, 310.5] · 0020/00201600: box [-9.52, -9.52, 0.0, 9.53, 9.53, 25.4] vs DeepCAD [-9.52, -9.52, 6.35, 9.53, 9.53, 25.4] · 0062/00628109: box [-80.49, -59.95, 0.0, 65.54, 117.85, 101.6] vs DeepCAD [-112.26, -59.95, 0.0, -23.36, 117.85, 101.6] |

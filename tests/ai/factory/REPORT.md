# Factory check (AI plan Phase 1)

Each sample: built from its calls, written as part.ss + drawing.pdf, then the calls read back from calls.jsonl (AiAgent.validate) and replayed must give the .ss bodies (box ± 0.05, volume ± 0.5 %); the family formula volume ± 0.5 % where there is one; DeepCAD: the box of DeepCAD's own bounding box.

| Family | Samples | Rebuilt = .ss | Formula / extra check | ms each | Notes |
|---|---|---|---|---|---|
| plate | 200 | 200 | 200/200 | 377 |  |
| flange | 200 | 200 | 200/200 | 521 |  |
| stepped_shaft | 200 | 200 | 200/200 | 310 |  |
| bushing | 200 | 200 | 200/200 | 332 |  |
| bolt_nut | 200 | 200 | – (thread) | 2892 |  |
| l_bracket | 200 | 200 | 200/200 | 987 |  |
| crank_shaft | 200 | 200 | 200/200 | 530 |  |
| deepcad | 201 of 227 converted (test split, any number of extrudes) | 201 | box = DeepCAD ± 1 % | 163 | skipped: DeepCAD's stored box differs from its own sequence 26; 0044/00440420: box [-227.04, -400.0, -115.06, 226.96, 0.0, 115.02] vs DeepCAD [-613.04, -400.0, -310.5, 626.96, 20.0, 310.5] · 0023/00239323: box [-10.0, -3.0, -17.0, 10.0, 0.0, 25.0] vs DeepCAD [-10.0, -3.0, -25.0, 10.0, 0.0, 25.0] · 0020/00201600: box [-9.52, -9.52, 0.0, 9.53, 9.53, 25.4] vs DeepCAD [-9.52, -9.52, 6.35, 9.53, 9.53, 25.4] |

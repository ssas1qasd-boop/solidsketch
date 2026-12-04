# Factory check (AI plan Phase 1)

Each sample: built from its calls, written as part.ss + drawing.pdf, then the calls read back from calls.jsonl (AiAgent.validate) and replayed must give the .ss bodies (box ± 0.05, volume ± 0.5 %).

| Family | Samples | Rebuilt = .ss | Formula ± 0.5 % | ms each | First problems |
|---|---|---|---|---|---|
| plate | 3 | 3 | 3/3 | 712 |  |
| flange | 3 | 3 | 3/3 | 488 |  |
| stepped_shaft | 3 | 3 | 3/3 | 301 |  |
| bushing | 3 | 3 | 3/3 | 326 |  |
| bolt_nut | 3 | 3 | – (thread) | 2609 |  |
| l_bracket | 3 | 3 | 3/3 | 1106 |  |
| crank_shaft | 3 | 3 | 3/3 | 461 |  |

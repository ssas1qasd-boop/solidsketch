| Rule | Fired | Kept (mistake -> fix) | Dropped |
|---|---|---|---|
| old-id-taken | 71 | 0 | 71 |
| unknown-part | 53 | 2 | 51 |
| multi-join | 49 | 0 | 49 |
| same-part | 19 | 0 | 19 |
| body-count | 16 | 0 | 16 |
| join-own-feature | 14 | 4 | 10 |
| no-group-needed | 11 | 0 | 11 |
| round-as-box | 10 | 4 | 6 |
| invented-feature | 10 | 0 | 10 |
| old-with-needs-id | 4 | 0 | 4 |
| through-hole-depth | 3 | 2 | 1 |
| empty-group | 3 | 0 | 3 |
| unused-diameter | 3 | 0 | 3 |
| tool-value | 2 | 0 | 2 |
| not-on-drawing | 2 | 0 | 2 |
| frame-parent | 2 | 0 | 2 |
| frame-bad | 2 | 0 | 2 |
| calc-bare-number | 2 | 0 | 2 |
| missing-feature-tool | 2 | 0 | 2 |
| calc-drawing-number | 2 | 0 | 2 |

57 map runs, 280 refusals, 12 kept, 268 dropped.

## Synthetic mistake -> fix (factory maps, one injected mistake each)

| Rule (the code's refusal) | Examples |
|---|---|
| invented-feature | 5290 |
| not-on-drawing | 4883 |
| unknown-part | 3892 |
| task-id-as-part | 3892 |
| same-part | 3031 |
| unused-diameter | 2030 |
| body-count | 1798 |
| round-as-box | 1798 |
| multi-join | 1598 |
| map-empty | 1562 |
| tool-invalid | 1492 |
| through-hole-depth | 1485 |
| no-group-needed | 1407 |
| missing-feature-tool | 204 |

| Injected mistake | Examples |
|---|---|
| map_done too early | 7086 |
| invented feature | 5290 |
| number not on the drawing | 4883 |
| unknown part | 3892 |
| task id as part | 3892 |
| same part twice | 3031 |
| round part as a box | 1798 |
| several bodies in with | 1598 |
| depth on a through hole | 1485 |
| group with no repeated set | 1407 |

34362 synthetic examples.

# Learned rules and recipe changes: tried / kept / dropped (SKILLS-LOOP step 2.3)

Pass count = ladder steps passed (1 run each unless noted) with the real Gemma 4 E2B CPU build (gemma-4-E2B-it.litertlm)
through tools/ai_loop (AiLoopTest: the app's AiAgents, skills, grammar and sscore geometry).

| # | Layer | Change | Before | After | Kept |
|---|---|---|---|---|---|
| 0 | baseline | skills v1, composite tools in the tool list, values found | – | 3/10 | – |
| 1 | recipe + app | solidsketch-commands v2 part 4: exact call sequences per shape; learned-rules no longer takes one of the 2 skill places | 3/10 | 5/10 | yes |
| 2 | learned rule | learned-rules v2: 4 rules (stop when made; no overall box first; hole z = plate z; composite tool alone) | 5/10 | 7/10 | yes |
| 3 | tool | hexNut makes the blank only (it was threaded twice with subtractKeep: nut 1434 instead of 1464.6); delete of a used-up body or of the only part is refused with the reason (AiAgent.run) | 7/10 | 10/10 | yes |
| 4 | check | full ladder, 3 runs per step, no change | 10/10 | 30/30 (docs/ai/LADDER-RESULTS.md) | – |

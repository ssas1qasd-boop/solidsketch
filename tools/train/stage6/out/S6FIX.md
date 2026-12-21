# Stage 6 misses (step 412) -> stage 7 rows: failure types (owner 2026-12-21, for stage7 specs_s6fix)

The 49 misses (dev 28 of 300, Zero-to-CAD 21 of 100; the 21 Zero-to-CAD misses are the dev set's Zero-to-CAD half too) are
all drawing -> feature-map turns (AiMap), none from the chat agent. Test data: never a training row; only the TYPE is used.

| Type | Count (dev) | What the model did | Where new rows can come from |
|---|---|---|---|
| map_done too early | 14 | answered {"map_done":true} while features were left (holes, pins, small extrudes) | AiMistakeFactoryTest kind "map_done too early", on NEW drawings |
| union / subtract swapped | 3 | combine op subtract where the drawing joins (and the reverse) | not a factory kind yet: needs a new mistake kind (swap op) |
| wrong sketch plane or sign | 4 | sketchExtrude u/v plane or origin sign flipped; hole y sign flipped | not a factory kind yet (plane / sign flip) |
| invented feature | 4 | added chamferEdges / shell the drawing does not have | factory kind "invented feature" |
| wrong combine target | 1 | combine target X1 instead of the body the step names | factory kinds near it ("target world"); a "wrong target" kind is missing |
| task id / same part twice / number not on the drawing | 4 | the factory kinds of those names | factory kinds of the same names |

What blocks rows today: every factory kind above runs on the factory drawings already in training (tests/ai/factory), so its
rows would repeat stage 1-4 rows; NEW numbers need NEW drawings (a fresh Zero-to-CAD conversion through z2c.yml + z2c-turns.yml,
whose source artifacts from Dec 5 are gone), plus 3 new mistake kinds in AiMistakeFactoryTest (op swap, plane/sign flip, wrong
target) on genie-diag, which is not this thread's branch.

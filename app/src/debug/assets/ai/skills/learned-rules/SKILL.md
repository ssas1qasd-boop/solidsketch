---
name: learned-rules
description: Rules learned from failed attempts (one short lesson each, kept only when it raised the pass count). Loaded with any drawing or multi-step task.
version: 2
load: match
triggers: pdf, drawing, رسمة, bolt, مسمار, nut, صامولة, thread, سن
attach: application/pdf, image/*
---

# Learned rules

Each rule: one line, general words, no part-only numbers. Added by the self-rules loop (docs/ai/SKILLS-LOOP.md),
with its date and the test that proved it. Removed if it stops helping.

## Rules
- Stop when every feature is made: then answer at once; never delete, union or subtract a finished part afterwards. (ladder 06, 07, 10)
- Never start with a box of the overall size: build the features themselves (prism, cylinder, the tools named in the recipe). (ladder 10)
- A through hole has the same z and height as the plate it goes through (both start at the plate's bottom). (ladder 02)
- If a composite tool does the part (hexBolt, hexNut), use it alone; do not also build the pieces. (ladder 10)

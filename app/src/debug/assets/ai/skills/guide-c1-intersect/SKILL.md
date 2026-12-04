---
name: guide-c1-intersect
description: User guide, chapter 1 (the native app), page 19: Intersect
version: 1
load: match
triggers: intersect, combine
---

# Intersect
Keep only the part the bodies share.
1. Tap a body, then Intersect.
2. Tap the other body.
3. Tap Done.
Tip Cancel leaves the model unchanged.

Gemma's tool for this (docs/ai/TOOLS.md), one line:
{"tool":"combine","op":"intersect","target":"B1","with":"B2"}

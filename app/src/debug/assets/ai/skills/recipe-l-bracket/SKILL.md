---
name: recipe-l-bracket
description: Recipe for an L-bracket (base + upright, holes) (AI plan Phase 1 factory family "l_bracket").
version: 3
load: match
triggers: l-bracket, upright, bracket
---

# Recipe: L-bracket
One line per turn, in this order; put THIS drawing's numbers in place of <...>. FIRST = the exact name the first
Result gave (for example "Cylinder 1"); never invent a name.
Two plates of thickness t (never one big box, never shell). A = base length (X), W = width (Y), H = height (Z).
1. {"tool":"createBox","w":<A>,"d":<W>,"h":<t>,"x":<A / 2>,"y":0,"z":0}
2. {"tool":"createBox","w":<t>,"d":<W>,"h":<H - t>,"x":<t / 2>,"y":0,"z":<t>}
3. {"tool":"combine","op":"union","target":"FIRST","with":"<the second box>"}
4. Each hole in the base at (x, y): {"tool":"hole","body":"FIRST","d":<hole Ø>,"axis":"z","x":<x>,"y":<y>,"z":0,"depth":0,"cbore":0,"cdepth":0}
5. Each hole in the upright at (y, z): {"tool":"hole","body":"FIRST","d":<hole Ø>,"axis":"x","x":0,"y":<y>,"z":<z>,"depth":0,"cbore":0,"cdepth":0}
6. {"answer":"..."} after the last hole.
Example: t 8, W 50, A 50, H 120; base holes Ø4 at (29, ±12.5); upright holes Ø4 at y ±12.5, z 64 →
{"tool":"createBox","w":50,"d":50,"h":8,"x":25,"y":0,"z":0}
{"tool":"createBox","w":8,"d":50,"h":112,"x":4,"y":0,"z":8}
{"tool":"combine","op":"union","target":"Box 1","with":"Box 2"}
{"tool":"hole","body":"Box 1","d":4,"axis":"z","x":29,"y":-12.5,"z":0,"depth":0,"cbore":0,"cdepth":0}
{"tool":"hole","body":"Box 1","d":4,"axis":"x","x":0,"y":-12.5,"z":64,"depth":0,"cbore":0,"cdepth":0}

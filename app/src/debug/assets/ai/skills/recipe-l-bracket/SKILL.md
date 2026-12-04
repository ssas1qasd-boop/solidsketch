---
name: recipe-l-bracket
description: Recipe for an L-bracket (base + upright, holes) (AI plan Phase 1 factory family "l_bracket").
version: 2
load: match
triggers: l-bracket, upright, bracket
---

# Recipe: L-bracket
Copy each line below as your answer for that turn, with the numbers of THIS drawing in place of <...> (compute the
sums yourself; plain numbers). One line per turn, in this order. FIRST = the exact name the first Result gave
(for example "Cylinder 1" or "Box 44"); never invent a name.
Two plates of thickness t, never one big box, never shell.
1. Base:    {"tool":"createBox","w":<base length A>,"d":<width W>,"h":<t>,"x":<A / 2>,"y":0,"z":0}
2. Upright: {"tool":"createBox","w":<t>,"d":<W>,"h":<height H - t>,"x":<t / 2>,"y":0,"z":<t>}
3. {"tool":"combine","op":"union","target":"FIRST","with":"<the upright box>"}
4. Each base hole (x, y): {"tool":"createCylinder","d":<hole Ø>,"h":<t + 2>,"x":<x>,"y":<y>,"z":-1}
   then {"tool":"combine","op":"subtract","target":"FIRST","with":"<that cylinder>"}
5. Each upright hole (at z = zh, y): {"tool":"createCylinder","d":<hole Ø>,"h":<t + 2>,"x":<t / 2>,"y":<y>,"z":<zh - (t + 2) / 2>}
   then {"tool":"rotate","body":"<that cylinder>","axis":"y","deg":90}
   then {"tool":"combine","op":"subtract","target":"FIRST","with":"<that cylinder>"}
6. {"answer":"..."}. One body.
Example: t 8, W 50, A 50, H 120 →
{"tool":"createBox","w":50,"d":50,"h":8,"x":25,"y":0,"z":0}
{"tool":"createBox","w":8,"d":50,"h":112,"x":4,"y":0,"z":8}
upright hole at z 64, y -12.5: {"tool":"createCylinder","d":4,"h":10,"x":4,"y":-12.5,"z":59}

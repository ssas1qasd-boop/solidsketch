---
name: recipe-stepped-shaft
description: Recipe for a stepped shaft with a keyway (AI plan Phase 1 factory family "stepped_shaft").
version: 2
load: match
triggers: stepped shaft, keyway, step 1, din 6885
---

# Recipe: stepped shaft with keyway
Copy each line below as your answer for that turn, with the numbers of THIS drawing in place of <...> (compute the
sums yourself; plain numbers). One line per turn, in this order. FIRST = the exact name the first Result gave
(for example "Cylinder 1" or "Box 44"); never invent a name.
1. Step 1: {"tool":"createCylinder","d":<step 1 Ø>,"h":<step 1 length>,"x":0,"y":0,"z":0}
2. Each next step: {"tool":"createCylinder","d":<its Ø>,"h":<its length>,"x":0,"y":0,"z":<its z from>}
   then {"tool":"combine","op":"union","target":"FIRST","with":"<that cylinder>"}
3. Keyway on step k, r = (Ø of step k) / 2. The box is (t1 + 2) wide in X and b deep in Y:
   {"tool":"createBox","w":<t1 + 2>,"d":<b, the keyway width>,"h":<keyway length>,"x":<r - t1 + (t1 + 2) / 2>,"y":0,"z":<keyway z from>}
   then {"tool":"combine","op":"subtract","target":"FIRST","with":"<that box>"}
4. {"answer":"..."}. One body. Never move.
Example: keyway on a Ø46 step (r 23): width b 14, t1 5.5, length 44, z 20.5 → w 7.5, d 14, x 23 - 5.5 + 3.75 = 21.25:
{"tool":"createBox","w":7.5,"d":14,"h":44,"x":21.25,"y":0,"z":20.5}

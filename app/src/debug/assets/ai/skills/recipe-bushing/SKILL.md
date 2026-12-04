---
name: recipe-bushing
description: Recipe for a bushing with bore and counterbore (AI plan Phase 1 factory family "bushing").
version: 2
load: match
triggers: bushing, counterbore, bore
exclude: flange
---

# Recipe: bushing with counterbore
Copy each line below as your answer for that turn, with the numbers of THIS drawing in place of <...> (compute the
sums yourself; plain numbers). One line per turn, in this order. FIRST = the exact name the first Result gave
(for example "Cylinder 1" or "Box 44"); never invent a name.
1. {"tool":"createCylinder","d":<outer Ø>,"h":<length L>,"x":0,"y":0,"z":0}
2. {"tool":"createCylinder","d":<bore Ø>,"h":<L + 2>,"x":0,"y":0,"z":-1}
3. {"tool":"combine","op":"subtract","target":"FIRST","with":"<the bore cylinder>"}
4. Counterbore Ø c, depth e from the top: it starts INSIDE the part at z = L - e (not at L):
   {"tool":"createCylinder","d":<c>,"h":<e + 1>,"x":0,"y":0,"z":<L - e>}
5. {"tool":"combine","op":"subtract","target":"FIRST","with":"<the counterbore cylinder>"}
6. {"answer":"..."}. One body. Never shell.
Example: Ø26 × 54, bore Ø11, counterbore Ø21 depth 17 →
{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}
{"tool":"createCylinder","d":11,"h":56,"x":0,"y":0,"z":-1}
{"tool":"createCylinder","d":21,"h":18,"x":0,"y":0,"z":37}

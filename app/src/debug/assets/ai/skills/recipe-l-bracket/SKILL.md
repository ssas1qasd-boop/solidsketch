---
name: recipe-l-bracket
description: Recipe for an L-bracket (base + upright, holes) (AI plan Phase 1 factory family "l_bracket").
version: 8
load: match
triggers: l-bracket, upright, bracket
---

# Recipe: L-bracket
One line per turn, in this order; put THIS drawing's numbers in place of <...>. FIRST = in the task map, the first part's id from the app's Parts list (e.g. D1, PL1, BU1; never a task id like T1);
in a task conversation, the body name that task gives. Never invent a name.
Two blocks (never one big box, never shell). Copy the drawing's "x = .. to ..", "z = .. to .."; width W centred on y = 0.
Never compute in your head: any sum goes to {"tool":"calc","expr":"..."} first; copy its Result number.
0. {"tool":"calc","expr":"<W>/2"} → its Result is h; y0 = -h, y1 = h.
1. Base:    {"tool":"createBlock","x0":0,"x1":<base length>,"y0":<-h>,"y1":<h>,"z0":0,"z1":<t>}
2. Upright: {"tool":"createBlock","x0":0,"x1":<t>,"y0":<-h>,"y1":<h>,"z0":0,"z1":<height>}
3. {"tool":"combine","op":"union","target":"FIRST","with":"<the upright>"}
4. Each base hole (x, y), one line each (y = ±22.5 is two holes):
   {"tool":"hole","body":"FIRST","d":<hole Ø>,"axis":"z","x":<x>,"y":<y>,"z":0,"depth":0,"cbore":0,"cdepth":0}
5. Each upright hole (y, z), one line each:
   {"tool":"hole","body":"FIRST","d":<hole Ø>,"axis":"x","x":0,"y":<y>,"z":<z>,"depth":0,"cbore":0,"cdepth":0}
6. {"answer":"..."} after the last hole.
Example: width 90, base length 150, z = 0 to 14; upright x = 0 to 14, height 75; base holes Ø9 at x 82, y ±22.5;
upright holes Ø9 at z 44.5, y ±22.5 →
{"tool":"calc","expr":"90/2"}   (Result: 90/2 = 45)
{"tool":"createBlock","x0":0,"x1":150,"y0":-45,"y1":45,"z0":0,"z1":14}
{"tool":"createBlock","x0":0,"x1":14,"y0":-45,"y1":45,"z0":0,"z1":75}
{"tool":"combine","op":"union","target":"Box 1","with":"Box 2"}
{"tool":"hole","body":"Box 1","d":9,"axis":"z","x":82,"y":-22.5,"z":0,"depth":0,"cbore":0,"cdepth":0}
{"tool":"hole","body":"Box 1","d":9,"axis":"z","x":82,"y":22.5,"z":0,"depth":0,"cbore":0,"cdepth":0}
{"tool":"hole","body":"Box 1","d":9,"axis":"x","x":0,"y":-22.5,"z":44.5,"depth":0,"cbore":0,"cdepth":0}
{"tool":"hole","body":"Box 1","d":9,"axis":"x","x":0,"y":22.5,"z":44.5,"depth":0,"cbore":0,"cdepth":0}

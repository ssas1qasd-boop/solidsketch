# From an inferred shape to app commands (sketch → 3D operation)

Every shape read from a drawing is built in the app from a **sketch** (a closed 2D profile on a plane) and **one 3D
operation** (extrude, revolve, cut, pattern, mirror, fillet, chamfer). This file gives the fixed mapping (part 1) and
applies it to every part of the crankshaft CS-4L60 (part 2). Command names must be mapped to the exact names in
`docs/ai/COMMANDS.md`.

## Part 1. The mapping (shape → sketch → operation)

| Inferred shape (from the views) | Sketch: plane | Sketch: entities | 3D operation | Notes |
|---|---|---|---|---|
| Cylinder Ø d, length L, on axis A | plane ⟂ A, at the start face | Circle d at the axis point | Extrude L along A, new body / add | turned steps, journals, bosses |
| Off-axis cylinder (pin, eccentric) at radius r, angle φ | plane ⟂ A | Circle d at (r cos φ, r sin φ) | Extrude L, add | phase angle = φ |
| Turned body with several steps on one axis | plane containing A (Top or Front) | Closed half profile: polyline from the axis out and back, closed on the axis | Revolve 360° about A | or one circle + extrude per step |
| Prism (plate, web, rib, lug) with outline S, thickness t | plane of S, at its start face | Outline S: lines + arcs, closed | Extrude t, add | arcs: centre, radius, ends |
| Same prism turned by θ about A | the same sketch | the same outline turned θ | Extrude, or copy the body and rotate θ about A | |
| Box a × b × c | plane of a × b | Rectangle a × b | Extrude c | |
| Sphere / ball end | plane containing the axis | half circle closed on the axis | Revolve 360° | |
| Blind hole Ø d, depth h | the face it enters | Circle d | Cut h (tool starts a little outside) | or a tool cylinder + subtract |
| Through hole | the entry face | Circle d | Cut through all | |
| Tapped hole Mx | the entry face | Circle = tap drill | Cut depth | thread as a note |
| Counterbore / countersink | the entry face | 2 circles / circle + cone | Cut in two steps / revolve cut | |
| Pocket, slot, keyway | a plane at the face (or offset above it) | Rectangle / slot outline | Cut down to the depth | |
| Inclined hole (oil hole) | plane ⟂ the drill line | Circle d | Extrude L as a tool body, rotate onto the line, subtract | |
| n equal features on a PCD | (from the first feature) | one feature | Circular pattern n × 360°/n about the axis | |
| Features in a row with pitch p | (from the first feature) | one feature | Linear pattern n × p | |
| Symmetric halves | (built half) | none | Mirror about the symmetry plane, union | |
| Rounded edge R | none | none | Fillet R on the named edges | after all adds, before holes |
| Bevelled edge C | none | none | Chamfer C on the named edges | after fillets |
| Several bodies that form one part | none | none | Union | before cuts |

Rule: **shape type + dimensions decide the recipe, the recipe is fixed.** The model chooses the shape and reads the
numbers; the builder turns them into commands with this table, the same way every time.

## Part 2. The crankshaft, part by part

App coordinates: **x_app = x − 193** (x from the nose face; the middle of M3 is at 0). The crank axis is X. Side
plane = the plane ⟂ X, at the given x_app offset. Up (+z) is towards the pins at 0°. Extrudes go along +X unless noted.
Volume = the solid of that row alone (a check for each step).

### 2.1 Turned parts on the main axis

| Part | x from–to | Inferred shape | Sketch (plane, offset, entities) | Operation | Volume mm³ |
|---|---|---|---|---|---|
| Nose | 0–35 | Cylinder Ø30 × 35 | Top plane (contains X): half profile (−193,0)(−193,15)(−158,15)(−158,20)(−143,20)(−143,0), closed | Revolve 360° about X (makes nose + seal step together) | 24,740 |
| Seal step | 35–50 | Cylinder Ø40 × 15 | in the same profile | (same revolve) | 18,850 |
| M1 | 50–72 | Cylinder Ø50 × 22 | Side, offset −143: Circle Ø50 at (0,0) | Extrude 22 | 43,197 |
| M2 | 116–138 | Cylinder Ø50 × 22 | Side, offset −77: Circle Ø50 at (0,0) | Extrude 22 | 43,197 |
| M3 (datum) | 182–204 | Cylinder Ø50 × 22 | Side, offset −11: Circle Ø50 at (0,0) | Extrude 22 | 43,197 |
| M4 | 248–270 | Cylinder Ø50 × 22 | Side, offset +55: Circle Ø50 at (0,0) | Extrude 22 | 43,197 |
| M5 | 314–336 | Cylinder Ø50 × 22 | Side, offset +121: Circle Ø50 at (0,0) | Extrude 22 | 43,197 |
| Flange | 336–350 | Cylinder Ø100 × 14 | Side, offset +143: Circle Ø100 at (0,0) | Extrude 14 | 109,956 |

### 2.2 Crankpins (off-axis cylinders, radius 30)

| Part | x from–to | Phase | Sketch (Side, offset): Circle Ø42 at (y, z) | Operation | Volume mm³ |
|---|---|---|---|---|---|
| P1 | 84–104 | 0° | offset −109: (0, +30) | Extrude 20 | 27,709 |
| P2 | 150–170 | 180° | offset −43: (0, −30) | Extrude 20 | 27,709 |
| P3 | 216–236 | 180° | offset +23: (0, −30) | Extrude 20 | 27,709 |
| P4 | 282–302 | 0° | offset +89: (0, +30) | Extrude 20 | 27,709 |

### 2.3 Webs (prisms, outline from section A-A, thickness 12)

Outline at phase 0, in (y, z) on the Side plane: **Arc R25** centre (0,30) from (25,30) over the top to (−25,30);
**Line** (−25,30)→(−48,−14); **Arc R50** centre (0,0) from (−48,−14) under the axis to (48,−14); **Line**
(48,−14)→(25,30). Closed. Area 6,739.2 mm², so each web is **80,870 mm³**. Phase 180°: the same outline with z → −z
(turned 180° about X).

| Part | x from–to | Phase | Sketch: Side, offset | Operation |
|---|---|---|---|---|
| W1 | 72–84 | 0° | −121 | Extrude 12 |
| W2 | 104–116 | 0° | −89 | Extrude 12 |
| W3 | 138–150 | 180° | −55 | Extrude 12 |
| W4 | 170–182 | 180° | −23 | Extrude 12 |
| W5 | 204–216 | 180° | +11 | Extrude 12 |
| W6 | 236–248 | 180° | +43 | Extrude 12 |
| W7 | 270–282 | 0° | +77 | Extrude 12 |
| W8 | 302–314 | 0° | +109 | Extrude 12 |

Shorter way (the guide's 27 steps): build M1…M3 with W1–W4 and P1–P2 (the half to x_app = 0), union, **Mirror about
x_app = 0**, union. The mirror gives M4, M5, W5–W8, P3, P4 with the right phases, because the crank is symmetric about
the middle of M3.

### 2.4 Union

Union all 21 bodies (or the two halves + nose + flange) into **one body**. Sum of the rows: **1,127,327 mm³**.

### 2.5 Finishing edges

| Part | Inferred shape | Operation |
|---|---|---|
| Journal/pin to web edges | Fillet R2.5 | Fillet R2.5 on the 18 edges of sheet 10 (each journal and pin edge where it meets a web face) |
| Flange rim | Chamfer 1 | Chamfer 1 on the flange's outer edges |

### 2.6 Holes and cuts (tool bodies, one subtract at the end)

| Part | Inferred shape | Sketch (plane, offset, entities) | Operation (tool body) | Volume removed ≈ mm³ |
|---|---|---|---|---|
| 6 × M8 flywheel holes | Through hole Ø6.8 (tap drill), PCD 75, 60° apart | Side, offset +162 (5 outside the flange face at +157): Circle Ø6.8 at (0, +37.5) | Extrude 24 towards −X (through 14 + run-out); Circular pattern 6 × 60° about X | 6 × 508 |
| Pilot bore | Blind hole Ø22, depth 12 | Side, offset +162: Circle Ø22 at (0,0) | Extrude 17 towards −X (12 + 5 run-out) | 4,562 |
| Keyway | Slot 8 wide × 4 deep, x 5–30 on the nose | Top-parallel plane at z = +18 (3 above the nose top, z = 15): Rectangle x −188…−163, y −4…+4 | Extrude 7 down (to z = 11, i.e. depth 4) | ≈ 800 |
| Front centre hole M10 | Blind hole Ø8.5, depth 20 | Side, offset −198 (5 outside the nose face): Circle Ø8.5 at (0,0) | Extrude 25 along +X | 1,135 |
| Oil hole P1 → M1 | Inclined hole Ø5, length 96 | plane ⟂ the drill line: Circle Ø5 | Extrude 96 (tool), rotate −67.58° about Y, place on the drill line (sheet 10) | part of 1,885 |
| Oil holes P4, P3, P2 | the same hole repeated | none | P4 = mirror of P1's rod; P3 = copy rotated 180° about X, moved −66 X and −26 Z; P2 = mirror of P3's | |
| All tools | none | none | **Subtract** the 10 tool bodies from the crank in one step | |

### 2.7 Checks

1 body; bounding box 350 × 100 × 110; volume **1,112,579 mm³** (1113 cm³ ± 0.1 %). The rows above add to 1,127,327;
the holes and keyway remove about 17,100; the fillets add the rest. A large gap at any step points to that row.

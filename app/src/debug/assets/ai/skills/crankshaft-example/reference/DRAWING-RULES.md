# From a drawing to build steps: the inference rules (crankshaft CS-4L60)

How a reader goes from the drawing (Crankshaft_CS-4L60_drawing_complete.pdf, 10 sheets) to the 27 build steps of the
User Guide. The model only READS the drawing into a table (rules R1 to R6); the app's builder applies rules R7 to R16
WITHOUT the model. Every one of the 27 steps comes from one rule (table at the end).

## A. Reading the drawing (the model fills the table)

R1 Part type. One centre line through the front view with stacked rectangles of different heights = a turned part
   (shaft). Rectangles whose centre lies OFF the centre line = eccentric features (crankpins). Tall thin rectangles that
   reach past the others = webs / counterweights. => part type "crankshaft".
R2 Axis and datum. The shaft axis = the long centre line. Axial positions are measured from the nose face (x = 0)
   (sheet 8 says so). The datum journal is the one marked "thrust" / "datum" (M3).
R3 Axial table first. If a table of axial positions exists (sheet 8), it is the main source: one row = one segment
   (from, to, diameter or "12 · Ø42 · 12"). The front view's chain dimensions (35, 15, 22, 12, 20, …, 14; total 350) are a
   cross-check: their running sum must equal every "to" value of the table, and the last one the overall length.
R4 Counts and specs. "5 × Ø50 × 22" = 5 main journals Ø50 long 22; "4 × Ø42 × 20" = 4 pins; "8 × 12" = 8 webs 12 thick;
   "Stroke (2 × 30) 60" = pin offset 30 from the axis; "Flange Ø100 × 14"; "Fillets … R2.5". The table must agree with
   them (count the rows of each kind).
R5 Phasing. "Pins 1 & 4 up (0°), pins 2 & 3 down (180°)": pin offset +30 or -30 along Z; the webs on each side of a pin
   take the pin's phase (the boss over the pin, the counterweight opposite).
R6 Profiles from sections. Section A-A gives the web outline as geometry: an R25 arc centred on the pin centre (0, 30)
   from (25, 30) to (-25, 30), straight lines to (±48, -14), an R50 arc centred on the axis. Section B-B: keyway 8 × 4 on a
   Ø30 shaft (position x 5 to 30 from sheet 8). View C: Ø100 flange, 6 holes M8 on PCD 75 every 60°, pilot Ø22 depth 12.
   Sheet 10: the values the views do not dimension (centre hole M10 × 20, chamfer 1, oil holes Ø5 at 67.58°, length 96).
   A value found nowhere is "missing", never guessed.

## B. Turning the table into steps (the app's builder, no model)

R7  Coordinates. App x = drawing x - 193 (the middle of the datum journal M3 at 0), so the symmetry plane is x = 0.
R8  One row, one solid. A plain row (from, to, Ø) = a circle Ø on the Side plane at offset (from - 193), extruded
    (to - from) along +X. Chain the sketches: each next offset = the previous offset + the previous length.
R9  Composite rows "12 · Ø42 · 12" = web 12 + pin 20 + web 12 (44 = 72 → 116 etc.). The pin = a circle Ø42 whose centre is
    30 off the axis toward the phase (0° = +Z, 180° = -Z), extruded 20. A web = the A-A outline, turned to the phase
    (180° = the outline turned 180°), extruded 12.
R10 Symmetry. If the rows and phases mirror about the datum journal (72↔314, 116↔270, … and phases 0,180 | 180,0), build
    only the half from the first main journal to the datum, union it, mirror it about x = 0, union both halves.
    Rows outside the symmetric run (nose, seal step, flange) are built afterwards.
R11 Coaxial steps of different diameters at one end (Ø30 × 35 + Ø40 × 15) = one half profile revolved about the axis
    (fewer bodies than two extrudes). A short large disc (Ø100 × 14) = one extrude.
R12 Union every solid into one body before any finishing.
R13 Finishing order: fillets first (R2.5 on every journal/pin to web edge), then chamfers (1 on the flange rim), so the
    holes cut later do not break the fillet edges.
R14 Holes are tool bodies, made as New body and kept separate, then ONE Subtract at the end:
    - threaded holes use the tap drill diameter (M8 → 6.8, M10 → 8.5);
    - a bolt circle = one hole at radius PCD/2 at the first angle, then rotated copies every 360°/n;
    - blind holes get their depth plus a small run-out outside the face (start the tool body in front of the face);
    - a keyway = a rectangle (width × length) on the plane tangent to the shaft at its x range, cut down by the depth
      plus run-out;
    - oil holes = a Ø5 rod of the drill length on the drill line; the others by the part's symmetry (mirror) and
      phasing (turn 180° about the axis and shift by the pitch).
R15 Fits and finishes (f6, k6, h8, H7, P9, Ra, HRC, runout) do not change the nominal geometry: keep them as notes.
R16 Check before saving: one body; length = last "to" (350); swing Ø = 2 × max(counterweight radius, offset + boss
    radius) = 2 × max(50, 30 + 25) = 110; bounding box 350 × 100 × 110 (Y = 2 × 50, Z = ±55 because pins sit at 0° and
    180°); volume within 0.1 % of the reference (1,112,579 mm³). Then save as .ss and reopen.

## C. The 27 steps and the rule each one comes from

| Step | What | Rule |
|---|---|---|
| 01 | Main journal M1: circle Ø50 on Side at offset -143, extrude 22 | R7, R8 (50 - 193 = -143) |
| 02 | Web W1: A-A outline (R50, R25, two lines), extrude 12 | R6, R9 |
| 03 | Crankpin P1 at 0°: circle Ø42, 30 above the axis, offset +12, extrude 20 | R5, R9 |
| 04 | Web W2 at 0° | R9 |
| 05 | Main journal M2 Ø50 × 22 | R8 |
| 06 | Web W3 turned 180° | R5, R9 |
| 07 | Crankpin P2 at 180°: 30 below the axis | R5, R9 |
| 08 | Web W4 at 180° | R9 |
| 09 | Main journal M3 (datum) Ø50 × 22: half of the crank done | R2, R8, R10 |
| 10 | Union the half crank (9 bodies) | R10, R12 |
| 11 | Mirror about x = 0 (middle of M3) | R7, R10 |
| 12 | Union both halves: 5 mains, 4 pins | R10, R12 |
| 13 | Nose and seal step: half profile Ø30 × 35 + Ø40 × 15, revolve | R11 |
| 14 | Union the nose | R12 |
| 15 | Flange Ø100, extrude 14 at the M5 end | R8, R11 |
| 16 | Union the flange | R12 |
| 17 | Fillets R2.5, 18 edges | R4, R13 |
| 18 | Chamfers 1 on the flange rim | R13 (sheet 10) |
| 19 | 6 × M8: Ø6.8 at the top on PCD 75, through, copies every 60° | R6, R14 |
| 20 | Pilot bore Ø22, depth 12 (+5 run-out = 17) | R6, R14 |
| 21 | Keyway 8 × 4, x 5 to 30, cut down 7 (4 + run-out) | R6, R14 |
| 22 | Front centre hole M10: Ø8.5, depth 20 (+5 = 25) | R14 (sheet 10) |
| 23 | Oil hole P1 → M1: Ø5 × 96, turned -67.58° about Y | R14 (sheet 10) |
| 24 | Oil holes P4 (mirror), P3 (copy 180° about X, -66 X, -26 Z), P2 (mirror) | R10, R14 |
| 25 | Subtract the 10 tool bodies | R14 |
| 26 | Save as crankshaft.ss | R16 |
| 27 | Clear all, reopen crankshaft.ss: the same body | R16 |

## D. What makes this work for other drawings
The rules are about kinds of features, not this part: turned segments, eccentric segments with a phase, profiled plates
from a section, symmetry, end features, finishing, holes as tools, one subtract, checks. A new drawing of a shaft-like
part fills the same table; the builder makes it with the same rules. A part of another kind (a bracket, a housing)
needs its own table schema and rules in the same style.

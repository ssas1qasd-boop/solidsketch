---
name: crankshaft-example
description: A worked example - the crankshaft CS-4L60 drawing read into 27 build steps. Use as an example for shaft-like parts, never while the crankshaft itself is the task.
version: 1
load: match
triggers: shaft, عمود, crank example
exclude: crank, crankshaft, كرنك, CS-4L60
---

# Worked example: crankshaft CS-4L60

How a reader went from a 10-sheet drawing to 27 steps:
1. The axial table on the sheet is the main source; the chain dimensions are the check (sum = 350).
2. Counts: 5 journals Ø50 × 22, 4 pins Ø42 × 20 at 30 off the axis, 8 webs 12 thick from section A-A.
3. Phases: pins 1 and 4 at 0°, pins 2 and 3 at 180°; each web takes its pin's phase.
4. Symmetric about the datum journal M3: build half, union, mirror, union.
5. Nose and seal step: one half profile, revolve. Flange: one extrude.
6. Fillets, then chamfers, then the holes as tool bodies (tap drills), one subtract.
7. Check: 1 body, 350 × 100 × 110, volume 1,112,579 mm³.

Rules R1–R16 and the 27 steps: reference/DRAWING-RULES.md. Every part with its sketch and operation:
reference/SHAPE-TO-COMMANDS.md part 2.

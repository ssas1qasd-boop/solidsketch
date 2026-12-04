---
name: guide-c3-the-result-in-numbers
description: User guide, chapter 3 (AI assistant), page 87: The result in numbers
version: 1
load: match
triggers: result, numbers
---

# The result in numbers
Bodies before: 2 (the crankshaft "Extrusion 1" and the cube "Box 24"). After: 8. Measured on the bodies after
the run:
Body What it is Size x × y × z (mm) Volume (mm³)
Extrusion 1 the crankshaft, unchanged 350.0 × 100.0 × 110.0 1,112,579.1
Box 24 agent 2: hollowed, 3 mm walls 40.0 × 40.0 × 40.0 24,696.0 (was 64,000.0)
Box 26 agent 1: the base plate 100.0 × 80.0 × 8.0 64,000.0
Cylinder 28 agent 1: pin, on the plate 10.0 × 10.0 × 30.0 2,352.4
Cylinder 30 agent 1: pin, on the plate 10.0 × 10.0 × 30.0 2,352.4
Sphere 25 agent 3: sphere 1 30.0 × 30.0 × 30.0 14,036.5
Sphere 27 agent 3: sphere 2 30.0 × 30.0 × 30.0 14,036.5
Sphere 29 agent 3: sphere 3 30.0 × 30.0 × 30.0 14,036.5
The base plate Box 26 is 100 × 80 × 8 mm, centred at x −20, y 180, its top at z = 18 mm.
The pins Cylinders 28 and 30: Ø10 mm, 30 mm high, standing on the plate (z 18 to 48), at (−35, −25) and
(35, 25) mm from the plate centre.
The cube Box 24 keeps its outside 40 × 40 × 40 mm and is closed and empty inside: 40³ − 34³ = 24,696
mm³, exactly the measured volume.
The spheres Ø30 mm each, in a row along y with 50 mm between centres.
Undo steps
Each agent's changes become one undo step, named after the agent, in the order the agents finished: "AI
agent 2: Hollow the cube", "AI agent 3: Three spheres", "AI agent 1: Base plate + pins". So one Undo takes
back one agent's work, never half of it.
CHAPTER 3 · AI ASSISTANT 

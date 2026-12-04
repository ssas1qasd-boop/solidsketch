---
name: guide-c3-undo-and-cancel
description: User guide, chapter 3 (AI assistant), page 88: Undo and cancel
version: 1
load: match
triggers: undo, cancel
---

# Undo and cancel
16 One Undo 17 Run 2
Undo takes back the last finished The same request again. Agent 3 is
agent's whole work in one step, here still placing its spheres.
the plate and its pins. The other
bodies stay.
CHAPTER 3 · AI ASSISTANT · PART A · THE OLD WAY
Undo and cancel (continued)
18 Cancel an agent 19 Run 2 finished 20 Run 2 summary
Long-press agent 3's chip. It stops, Agents 1 and 2 finished. Agent 3 shows The chat lists the two finished agents,
and the spheres it made are removed. a red cross. and agent 3 as cancelled.
CHAPTER 3 · AI ASSISTANT · PART A · THE OLD WAY
Behind the scenes: the plan
The request names 3 agents, so the assistant first asks the model for a plan (one model turn, 1.1 s in the
recording). The model answers with JSON, one task per agent:
{"tasks": [
{"title": "Base plate + pins",
"task": "Make a base plate 100 x 80 x 8 mm with two pins d 10 h 30 on it",
"tools": ["createBox", "createCylinder"], "target": {"region": [-20, 180, 10, 140]}},
{"title": "Hollow the cube", "task": "Hollow Box 24 to 3 mm walls",
"tools": ["shell"], "target": {"body": "Box 24"}},
{"title": "Three spheres", "task": "Three spheres d 30 in a row, 50 mm apart",
"tools": ["createSphere"], "target": {"region": [-190, 180, 10, 150]}}
]}
The app checks the plan: as many tasks as asked (at most 4), only known tools, the named body exists, the
regions are numbers. A region is x, y, z of its cen

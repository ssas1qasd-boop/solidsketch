---
name: guide-c3-behind-the-scenes-the-plan-and-the-split
description: User guide, chapter 3 (AI assistant), page 90: Behind the scenes: the plan and the split
version: 1
load: match
triggers: behind, scenes, plan, split
---

# Behind the scenes: the plan and the split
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
regions are numbers. A region is x, y, z of its centre and its size in mm. If the plan fails a check, the chat says
so and the request runs as one agent. Then it makes one agent per task:
Agent Title Task Tools Target
1 Base plate + pins Make a base plate 100 x 80 x 8 mm with createBox, area at −20, 180, 10 (140
two pins d 10 h 30 on it createCylinder mm)
2 Hollow the cube Hollow Box 24 to 3 mm walls shell the body Box 24
3 Three spheres Three spheres d 30 in a row, 50 mm apart createSphere area at −190, 180, 10 (150
mm)
Each agent works alone


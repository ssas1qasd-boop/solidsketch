---
name: guide-c3-behind-the-scenes-number-plan-results
description: User guide, chapter 3 (AI assistant), page 104: Behind the scenes: number, plan, results
version: 1
load: match
triggers: behind, scenes, number, plan, results
---

# Behind the scenes: number, plan, results
The number of agents is read by the app from your text, before the model is asked anything:
You type Agents
10 agents, each: a base plate with two pins; three spheres in a row 10
The same in Arabic, with 20 written in Arabic digits 20
50 agents, each: three spheres in a row 50
a base plate with two pins (no number) 1
60 agents: … (over the limit) 50, and the chat says the limit
is 50
Then the planner (one model turn) is asked for exactly that many tasks. In request 1 it gave each agent its own
region of the grid beside the model, 160 mm wide and 180 mm apart, so no agent waits for another. For up to 8
agents the plan also carries each agent's full list of tool calls, so an agent goes back to the model only when a
call fails.
Request 1, the first two agents' tool calls
Agent Time Tool call Result
1 10.9 s Box(w=100, d=80, h=8, x=-288, y=170, z=5) Box 27 (100 × 80 × 8 mm)
1 13.5 s Cylinder(dia=10, h=30, x=-323, y=145, z=13) Cylinder 36 (Ø10, 30 mm)
1 16.1 s Cylinder(dia=10, h=30, x=-253, y=195, z=13) Cylinder 47 (Ø10, 30 mm)
2 10.8 s Sphere(dia=30, x=-158, y=170, z=20) Sphere 26 (Ø30)
2 13.5 s Sphere(dia=30, x=-108, y=170, z=20) Sphere 37 (Ø30)
2 16.1 s Sphere(dia=30, x=-58, y=170, z=20) Sphere 46 (Ø30)
All ten agents made their first shape between 10.7 and 11.4 s, their second bet

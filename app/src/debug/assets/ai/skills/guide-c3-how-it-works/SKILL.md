---
name: guide-c3-how-it-works
description: User guide, chapter 3 (AI assistant), page 80: How it works
version: 1
load: match
triggers: how it works
---

# How it works
There is one AI model on the phone. With several agents, it answers one agent at a time: the agents take
turns, first come, first served. While the model thinks for one agent, the shapes of the others are made on
the CPU, so thinking and geometry overlap. Each agent keeps its own conversation with the model.
The example
The crankshaft with a 40 mm cube beside it (2 bodies), and the request:
3 agents: a base plate with two pins; hollow the cube; three spheres in a row
Three agents start together: agent 1 makes a base plate with two pins, agent 2 hollows the cube, agent 3
places three spheres. About 12 seconds later the model has 8 bodies. Then one Undo, and a second run in
which agent 3 is cancelled.
The number of agents
The app reads the number from your text ("3 agents", or the number in Arabic); the plan must have exactly
that many tasks. The most is 4: asking for more makes the chat say the limit, and the request runs as one
agent.
CHAPTER 3 · AI ASSISTANT · PART A · THE OLD WAY

---
name: guide-c3-behind-the-scenes-turns-undo-cancel
description: User guide, chapter 3 (AI assistant), page 91: Behind the scenes: turns, Undo, cancel
version: 1
load: match
triggers: behind, scenes, turns, undo, cancel
---

# Behind the scenes: turns, Undo, cancel
Every step an agent takes is one tool call. Times are seconds in the recording. The model answers one agent
at a time, round robin:
Turn Agent Time The model answered
1 3 7.2–8.3 s {"tool":"createSphere","d":30,"x":-190,"y":130,"z":25}
2 2 8.3–9.4 s {"tool":"listBodies"}
3 1 9.4–10.5 s {"tool":"createBox","w":100,"d":80,"h":8,"x":-20,"y":180,"z":10}
4 3 10.5–11.6 s {"tool":"createSphere","d":30,"x":-190,"y":180,"z":25}
5 2 11.6–12.7 s {"tool":"shell","body":"Box 24","t":3}
6 1 12.7–13.8 s {"tool":"createCylinder","d":10,"h":30,"x":-55,"y":155,"z":18}
7 3 13.8–14.9 s {"tool":"createSphere","d":30,"x":-190,"y":230,"z":25}
8 2 14.9–16.0 s {"answer":"Box 24 hollowed to 3 mm"}
9 1 16.0–17.1 s {"tool":"createCylinder","d":10,"h":30,"x":15,"y":205,"z":18}
10 3 17.1–18.2 s {"answer":"three spheres"}
11 1 18.2–19.3 s {"answer":"base plate with two pins"}
Each answer that is a tool call runs at once on that agent's own thread (the shape is made on the CPU) while the
model already thinks for the next agent. Agent 2 finished at 16.0 s, agent 3 at 18.2 s, agent 1 at 19.3 s.
Overlapping targets
Here the three targets (the plate's area, the cube, the spheres' area) do not overlap, so all three agents
worked at the same time. When two agents' targets overlap, the second one waits until the first

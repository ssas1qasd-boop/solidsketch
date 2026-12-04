---
name: guide-c2-save-open-stl-new
description: User guide, chapter 2 (Sky mode), page 78: Save, Open, STL, New
version: 1
load: match
triggers: save, open, stl, new
---

# Save, Open, STL, New
Write S, G, P or N
1 S saves the model. G opens a saved one.
2 P exports STL for printing.
3 N starts a new empty model.
SolidSketch Sky · User guide 2478
CHAPTER 3
AI assistant
Several agents at once
Ask in plain words. The assistant splits the work into agents, and each one goes to its own part of the model.
What it does
The AI assistant is a chat inside SolidSketch. You type what you want, in English or Arabic, and the AI model
on your phone does it with the app's own tools: it makes boxes, cylinders and spheres and hollows bodies.
When you ask for several agents, the request is split into tasks and each task gets its own agent, working on
its own body or area of the model.
Two ways, two parts of this chapter
Part Name How the agents think Agents Engine
A The old way Agents take turns on the one model up to 4 LiteRT-LM, model compiled for the
NPU
B The new way All agents think together in the same steps up to 50 llama.cpp (GenieX libraries) on the
NPU
About the pictures
They were recorded on the Android emulator, which has no AI chip, so a test model answered there from a
fixed script, with a fixed thinking time. On your phone, Gemma 4 E2B on the NPU writes the plan and the
steps itself: names, sizes and positions can differ, and speed depends on the phone. The chat, the agents,
the geometry, Undo and cancel are the real app.
How to ask
Write the number of agents in your mes

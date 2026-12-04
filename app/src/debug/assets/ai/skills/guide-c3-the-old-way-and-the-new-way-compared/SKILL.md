---
name: guide-c3-the-old-way-and-the-new-way-compared
description: User guide, chapter 3 (AI assistant), page 105: The old way and the new way compared
version: 1
load: match
triggers: old, way, new, compared
---

# The old way and the new way compared
Same assistant, two engines. There are no speed or memory numbers here yet: they come from the Agents
benchmark on the phone (the three dots > Developer > Agents benchmark), with 1, 4, 8, 16, 32 and 50 agents.
A · The old way B · The new way
Engine LiteRT-LM, Gemma 4 E2B compiled for the llama.cpp (GenieX libraries), Gemma 4 E2B GGUF
Snapdragon 8 Elite NPU (QAT Q4_0)
How many agents At most 4 1 to 50, only from the number in your text
How they think Taking turns: one agent at a time, round robin Together: every step writes the next word of
every agent
The planner Writes the tasks; each agent asks the model for Writes the tasks and, for up to 8 agents, every
every step agent's steps
On the NPU The whole model graph The model's heavy matrix work; a few operations
on the CPU
On the CPU Words in and out, the geometry (a thread per Words in and out, the scheduler, the geometry (a
agent) thread per core)
Overlapping work Waits, in plan order The same
Undo / cancel One undo step per agent; long press cancels The same
Many agents on screen A robot and a chip for each of up to 4 Robots grouped with counts; the strip scrolls; the
camera frames the whole area
Pictures in the chat Read by the model Text only: the chat says the picture was not sent
Model in the APK .litertlm, 3.0 GB .gguf, 3.

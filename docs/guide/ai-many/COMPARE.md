# The old way and the new way

Two guides, same assistant, two engines. **No speed or memory numbers here** until the owner's phone benchmark
(⋮ > Developer > Agents benchmark); the emulator in both guides uses a scripted TEST model, not Gemma.

| | Old way (`docs/guide/ai/`, branch `ai-agents`) | New way (`docs/guide/ai-many/`, branch `ai-geniex`) |
| --- | --- | --- |
| Engine | LiteRT-LM 0.20, Gemma 4 E2B as a `.litertlm` file compiled for the Snapdragon 8 Elite (sm8750) | llama.cpp from Qualcomm AI Hub GenieX 0.12.0's libraries, Gemma 4 E2B as a GGUF (QAT Q4_0) |
| How many agents | At most 4; the model's plan decided the split | 1 to 50, **only from the number in the user's text** (no number = 1, over 50 = 50 and the chat says so); the model never adds or removes agents |
| How the agents think | Taking turns: the model answers one agent at a time (a fair lock, round robin); each agent's conversation is a LiteRT-LM session, restored when its turn comes | Together: one model copy, one sequence per agent, and every decode step carries the next token of every agent that is writing (one batch); each agent's conversation stays in its own part of the KV cache |
| The planner | Writes the tasks; each agent then asks the model for every tool call | Writes exactly N tasks (fewer only if the request has fewer parts, and the chat says why) and, for up to 8 agents, each agent's full list of tool calls, so an agent goes back to the model only when a call fails |
| What runs on the NPU | The whole model graph, through Qualcomm's QNN libraries (LiteRT dispatch) | The model's matrix work (Q4_0 weights) on the Hexagon NPU through the GGML Hexagon backend; operations the NPU does not have fall back to the CPU inside the same step. If the Hexagon backend does not start, the whole model runs on the CPU and the chat's model line says "on CPU" |
| What runs on the CPU | Tokens in and out, sampling, and the geometry, each agent on its own thread | Tokens in and out, sampling (greedy), the step scheduler, and the geometry on one pool with one thread per CPU core and a queue |
| Agents that touch the same thing | Wait for each other, in plan order | The same: overlapping targets still wait in plan order; the others work at the same time |
| Undo / cancel | One undo step per agent; long press cancels one agent and takes its work back | The same |
| The screen with many agents | A marker and a chip for each of up to 4 agents; the camera follows the agent the model works for | Markers only for agents on screen, grouped when they overlap (count badge, done / total); the strip scrolls and says "N of M agents working"; the camera follows only 1 to 4 working agents, otherwise it frames the whole work area |
| Pictures in the chat | Read by the model (vision) | Text only (the llama.cpp path loads no vision part); the chat says the picture was not sent |
| Model inside the APK | `.litertlm` parts (3.0 GB) | `.gguf` parts (3.35 GB), joined and sha256-checked on the first start |

What only the phone can show (NOT VERIFIED yet): that the Hexagon NPU is really used, the tokens per second per agent
and in total for 1, 4, 8, 16, 32 and 50 agents, the memory of the 50 sequences, and the quality of Gemma's plans.

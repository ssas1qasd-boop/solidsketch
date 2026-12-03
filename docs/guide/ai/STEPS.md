# AI assistant: several agents at once

This chapter follows one recorded run on the Android emulator (GitHub Actions run 47026775565, plan `ag`). Every picture is a single frame of `recording.mp4` (1080 × 2400). Times are seconds in that recording.

> **The emulator uses a scripted model, not Gemma.** The emulator has no Qualcomm NPU, so the app is given a test model that answers from a fixed script: the plan below and each agent's tool calls, each answer after 1100 ms of "thinking". Everything else is the real app: the chat, the plan check, the agents with their own conversations, the scheduler, the geometry (Manifold), the undo steps and the cancel.

On the phone, Gemma 4 E2B on the NPU writes the plan and the tool calls itself, so:
- the plan's titles, sizes and positions are Gemma's own and can differ from run to run; when its plan is not valid, the chat says so and the request runs as one agent;
- each model turn takes as long as Gemma needs (about 1 to 4 s for one JSON line at about 30 tokens/s), not a fixed 1100 ms;
- each agent keeps its own conversation on the one loaded model (LiteRT-LM sessions); the chat shows the memory each new conversation added.

## 1. Before: the model and the request

The request, typed in the chat exactly as:

```
3 agents: a base plate with two pins; hollow the cube; three spheres in a row
```

The model before the request (the crankshaft, and the cube the test puts beside it):

| Body | Size x × y × z (mm) | Centre x, y (mm) | z (mm) | Volume (mm³) |
| --- | --- | --- | --- | --- |
| Extrusion 1 | 350.0 × 100.0 × 110.0 | -18.0, 0.0 | 5.0 to 115.0 | 1112579.1 |
| Box 24 | 40.0 × 40.0 × 40.0 | 150.0, 180.0 | 10.0 to 50.0 | 64000.0 |

## 2. The plan and the split

The request names 3 agents, so the assistant first asks the model for a plan (one model turn, 1.1 s). The model returned:

```json
{
  "tasks": [
    {
      "title": "Base plate + pins",
      "task": "Make a base plate 100 x 80 x 8 mm with two pins d 10 h 30 on it",
      "tools": [
        "createBox",
        "createCylinder"
      ],
      "target": {
        "region": [
          -20,
          180,
          10,
          140
        ]
      }
    },
    {
      "title": "Hollow the cube",
      "task": "Hollow Box 24 to 3 mm walls",
      "tools": [
        "shell"
      ],
      "target": {
        "body": "Box 24"
      }
    },
    {
      "title": "Three spheres",
      "task": "Three spheres d 30 in a row, 50 mm apart",
      "tools": [
        "createSphere"
      ],
      "target": {
        "region": [
          -190,
          180,
          10,
          150
        ]
      }
    }
  ]
}
```

The app checked it (3 tasks as asked, at most 4, known tools, the named body exists, the regions are numbers) and made one agent per task:

| Agent | Title | Task | Tools | Target | Waits for |
| --- | --- | --- | --- | --- | --- |
| 1 | Base plate + pins | Make a base plate 100 x 80 x 8 mm with two pins d 10 h 30 on it | createBox, createCylinder | region at -20, 180, 10 (140 mm) | nobody |
| 2 | Hollow the cube | Hollow Box 24 to 3 mm walls | shell | Box 24 | nobody |
| 3 | Three spheres | Three spheres d 30 in a row, 50 mm apart | createSphere | region at -190, 180, 10 (150 mm) | nobody |

Each agent gets its own conversation: a system prompt with the tools and only its own task and target. No agent sees another agent's task or results (checked by the test: yes).

## 3. Each agent's work

### Agent 1 · Base plate + pins

| # | Tool call | Start | End | Result |
| --- | --- | --- | --- | --- |
| 1 | `Box(w=100.0, d=80.0, h=8.0, x=-20.0, y=180.0, z=10.0)` | 8.2 s | 8.2 s | created "Box 25" (100.0 x 80.0 x 8.0 mm) |
| 2 | `Cylinder(dia=10.0, h=30.0, x=-55.0, y=155.0, z=18.0)` | 11.6 s | 11.6 s | created "Cylinder 27" (d 10.0, h 30.0 mm) |
| 3 | `Cylinder(dia=10.0, h=30.0, x=15.0, y=205.0, z=18.0)` | 14.9 s | 14.9 s | created "Cylinder 29" (d 10.0, h 30.0 mm) |

Finished at 18.2 s: ✓ Agent 1 · ⁨Base plate + pins⁩: ⁨base plate with two pins⁩. New bodies: Box 25, Cylinder 27, Cylinder 29. Changed bodies: none.

### Agent 2 · Hollow the cube

| # | Tool call | Start | End | Result |
| --- | --- | --- | --- | --- |
| 1 | `ListBodies` | 10.4 s | 10.4 s | "Box 24": 40.0 x 40.0 x 40.0 mm at x 150.0, y 180.0, z 10.0..50.0, volume 64000.0 mm3 |
| 2 | `Shell(body=Box 24, t=3.0)` | 13.8 s | 14.1 s | shelled "Box 24" to 3.0 mm walls |

Finished at 17.1 s: ✓ Agent 2 · ⁨Hollow the cube⁩: ⁨Box 24 hollowed to 3 mm⁩. New bodies: none. Changed bodies: Box 24.

### Agent 3 · Three spheres

| # | Tool call | Start | End | Result |
| --- | --- | --- | --- | --- |
| 1 | `Sphere(dia=30.0, x=-190.0, y=130.0, z=25.0)` | 9.3 s | 9.4 s | created "Sphere 26" (d 30.0 mm) |
| 2 | `Sphere(dia=30.0, x=-190.0, y=180.0, z=25.0)` | 12.6 s | 12.7 s | created "Sphere 28" (d 30.0 mm) |
| 3 | `Sphere(dia=30.0, x=-190.0, y=230.0, z=25.0)` | 16.0 s | 16.0 s | created "Sphere 30" (d 30.0 mm) |

Finished at 19.3 s: ✓ Agent 3 · ⁨Three spheres⁩: ⁨three spheres⁩. New bodies: Sphere 26, Sphere 28, Sphere 30. Changed bodies: none.

What changed, measured on the bodies after the run:

| Body | Size x × y × z (mm) | Centre x, y (mm) | z (mm) | Volume (mm³) |
| --- | --- | --- | --- | --- |
| Box 24 | 40.0 × 40.0 × 40.0 | 150.0, 180.0 | 10.0 to 50.0 | 24696.0 |
| Box 25 | 100.0 × 80.0 × 8.0 | -20.0, 180.0 | 10.0 to 18.0 | 64000.0 |
| Sphere 26 | 30.0 × 30.0 × 30.0 | -190.0, 130.0 | 10.0 to 40.0 | 14036.5 |
| Cylinder 27 | 10.0 × 10.0 × 30.0 | -55.0, 155.0 | 18.0 to 48.0 | 2352.4 |
| Sphere 28 | 30.0 × 30.0 × 30.0 | -190.0, 180.0 | 10.0 to 40.0 | 14036.5 |
| Cylinder 29 | 10.0 × 10.0 × 30.0 | 15.0, 205.0 | 18.0 to 48.0 | 2352.4 |
| Sphere 30 | 30.0 × 30.0 × 30.0 | -190.0, 230.0 | 10.0 to 40.0 | 14036.5 |

In words: **the base plate** Box 25 is 100 × 80 × 8 mm (x × y × z), its top at z = 18 mm, centred at x -20, y 180. 
**Pin** Cylinder 27: diameter 10 mm, height 30 mm, standing on the plate (z 18 to 48) at -35, -25 mm from the plate centre. 
**Pin** Cylinder 29: diameter 10 mm, height 30 mm, standing on the plate (z 18 to 48) at 35, 25 mm from the plate centre. 


**The cube** Box 24 keeps its outside 40 × 40 × 40 mm; hollowed to 3 mm walls it is closed and empty inside: 40³ − 34³ = 24696 mm³, the measured volume is 24696 mm³ (it was 64000 mm³). 


**The spheres**: diameters 30.0, 30.0, 30.0 mm; centre spacing along y: 50.0, 50.0 mm.

## 4. How the agents shared the one model

There is one model (one NPU on the phone), so it answers one agent at a time. Waiting agents take turns (a fair lock: first come, first served). As soon as an agent has its next tool call, the call runs on that agent's own thread while the model already thinks for the next agent, so geometry and thinking overlap.

| Turn | Agent | Start | End | The model answered |
| --- | --- | --- | --- | --- |
| 1 | 1 | 7.1 s | 8.2 s | `{"tool":"createBox","w":100,"d":80,"h":8,"x":-20,"y":180,"z":10}` |
| 2 | 3 | 8.2 s | 9.3 s | `{"tool":"createSphere","d":30,"x":-190,"y":130,"z":25}` |
| 3 | 2 | 9.3 s | 10.4 s | `{"tool":"listBodies"}` |
| 4 | 1 | 10.4 s | 11.5 s | `{"tool":"createCylinder","d":10,"h":30,"x":-55,"y":155,"z":18}` |
| 5 | 3 | 11.5 s | 12.6 s | `{"tool":"createSphere","d":30,"x":-190,"y":180,"z":25}` |
| 6 | 2 | 12.6 s | 13.8 s | `{"tool":"shell","body":"Box 24","t":3}` |
| 7 | 1 | 13.8 s | 14.9 s | `{"tool":"createCylinder","d":10,"h":30,"x":15,"y":205,"z":18}` |
| 8 | 3 | 14.9 s | 16.0 s | `{"tool":"createSphere","d":30,"x":-190,"y":230,"z":25}` |
| 9 | 2 | 16.0 s | 17.1 s | `{"answer":"Box 24 hollowed to 3 mm"}` |
| 10 | 1 | 17.1 s | 18.2 s | `{"answer":"base plate with two pins"}` |
| 11 | 3 | 18.2 s | 19.3 s | `{"answer":"three spheres"}` |

Overlapping targets: none. The three targets (the plate's region, the cube, the spheres' region) do not overlap, so all three agents worked at the same time.

## 5. The result

Bodies before: 2. After: 8.

| Body | Size x × y × z (mm) | Centre x, y (mm) | z (mm) | Volume (mm³) |
| --- | --- | --- | --- | --- |
| Extrusion 1 | 350.0 × 100.0 × 110.0 | -18.0, 0.0 | 5.0 to 115.0 | 1112579.1 |
| Box 24 | 40.0 × 40.0 × 40.0 | 150.0, 180.0 | 10.0 to 50.0 | 24696.0 |
| Box 25 | 100.0 × 80.0 × 8.0 | -20.0, 180.0 | 10.0 to 18.0 | 64000.0 |
| Sphere 26 | 30.0 × 30.0 × 30.0 | -190.0, 130.0 | 10.0 to 40.0 | 14036.5 |
| Cylinder 27 | 10.0 × 10.0 × 30.0 | -55.0, 155.0 | 18.0 to 48.0 | 2352.4 |
| Sphere 28 | 30.0 × 30.0 × 30.0 | -190.0, 180.0 | 10.0 to 40.0 | 14036.5 |
| Cylinder 29 | 10.0 × 10.0 × 30.0 | 15.0, 205.0 | 18.0 to 48.0 | 2352.4 |
| Sphere 30 | 30.0 × 30.0 × 30.0 | -190.0, 230.0 | 10.0 to 40.0 | 14036.5 |

![The result from the front](shots/13_result_front.png)

![The result from the top](shots/14_result_top.png)

![The result from the 3D view](shots/15_result_3d.png)

Each agent's changes are one undo step, named after the agent, in the order the agents finished: "AI agent 2: Hollow the cube", "AI agent 1: Base plate + pins", "AI agent 3: Three spheres".

## 6. Undo

One Undo took back the step "AI agent 3: Three spheres": it removed Sphere 26, Sphere 28, Sphere 30 (8 bodies before, 5 after). It is one step: the undo list went from 5 to 4 done steps, and the other agents' bodies stayed.

## 7. Cancel

The same request again (the second cube and the targets further out). A long press on agent 3's chip at 81.2 s cancelled it. Before that it had made: `Sphere(dia=30.0, x=-180.0, y=560.0, z=25.0)` → created "Sphere 32" (d 30.0 mm); `Sphere(dia=30.0, x=-180.0, y=610.0, z=25.0)` → created "Sphere 34" (d 30.0 mm); `Sphere(dia=30.0, x=-180.0, y=660.0, z=25.0)` → created "Sphere 36" (d 30.0 mm). Taken back: Sphere 32, Sphere 34, Sphere 36, so no sphere of run 2 is left. Agents 1 and 2 finished as before: ✓ Agent 1 · ⁨Base plate + pins⁩: ⁨base plate with two pins⁩; ✓ Agent 2 · ⁨Hollow the cube⁩: ⁨Box 31 hollowed to 3 mm⁩.

## 8. Timeline

| Time in the video | Step | Still |
| --- | --- | --- |
| 2.0 s | The ⋮ menu with "AI assistant" | [01_menu.png](shots/01_menu.png) |
| 4.1 s | The empty chat | [02_empty_chat.png](shots/02_empty_chat.png) |
| 5.6 s | The request typed | [03_request_typed.png](shots/03_request_typed.png) |
| 6.7 s | Request sent, "Planning the agents…" | [04_request_sent_planning.png](shots/04_request_sent_planning.png) |
| 8.3 s | The reply: one chip per agent | [05_reply_three_chips.png](shots/05_reply_three_chips.png) |
| 9.9 s | The agents fly to their targets | [06_agents_flying.png](shots/06_agents_flying.png) |
| 12.5 s | "3 of 3 agents working at the same time", the camera on agent 3 | [07_three_working_camera_on_agent_3.png](shots/07_three_working_camera_on_agent_3.png) |
| 18.0 s | Agent 2 finished: ✓ Agent 2 · ⁨Hollow the cube⁩: ⁨Box 24 hollowed to 3 mm⁩ | [08_agent_2_done.png](shots/08_agent_2_done.png) |
| 19.1 s | Agent 1 finished: ✓ Agent 1 · ⁨Base plate + pins⁩: ⁨base plate with two pins⁩ | [09_agent_1_done.png](shots/09_agent_1_done.png) |
| 20.2 s | Agent 3 finished: ✓ Agent 3 · ⁨Three spheres⁩: ⁨three spheres⁩ | [10_agent_3_done.png](shots/10_agent_3_done.png) |
| 20.8 s | All done: every agent with a tick | [11_all_done_ticks.png](shots/11_all_done_ticks.png) |
| 23.5 s | The chat's summary, one line per agent | [12_chat_summary.png](shots/12_chat_summary.png) |
| 36.7 s | The result from the front | [13_result_front.png](shots/13_result_front.png) |
| 42.7 s | The result from the top | [14_result_top.png](shots/14_result_top.png) |
| 49.7 s | The result from the 3D view | [15_result_3d.png](shots/15_result_3d.png) |
| 56.1 s | After one Undo: Sphere 26, Sphere 28, Sphere 30 removed | [16_after_undo.png](shots/16_after_undo.png) |
| 80.9 s | Run 2: agent 3 working, just before the long press | [17_run2_before_cancel.png](shots/17_run2_before_cancel.png) |
| 82.4 s | Agent 3 cancelled (long press on its chip) | [18_run2_agent3_cancelled.png](shots/18_run2_agent3_cancelled.png) |
| 84.8 s | Run 2 finished: agents 1 and 2 done, agent 3 cancelled | [19_run2_done.png](shots/19_run2_done.png) |
| 87.5 s | Run 2: the chat's summary | [20_run2_chat_summary.png](shots/20_run2_chat_summary.png) |

## Files

- `recording.mp4`: the screen recording, real speed, 93 s, from the ⋮ menu to the end of run 2 (the emulator records in 170 s pieces; they are joined without cuts).
- `shots/`: the stills above, 1080 px wide, from the recording.
- `trace/`: the app's own logs of the run (every model turn and tool call with device times).

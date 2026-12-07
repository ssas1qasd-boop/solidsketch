# In-app AI team (liaison / worker / reviewer) — design (owner 2026-12-06)

Owner request: the same way of working we use for the training (`docs/ai/OPERATING-MODEL.md`), but inside the
SolidSketch AI chat, for modeling work (extrude, copy, loft, fillet, hole, pattern, boolean ...). One voice in the chat
follows the others, takes their reports and gives a status every 20 minutes (or the interval the user sets, or when asked).

This is a NEW mode next to the existing parallel agents (`AiAgents`, "3 agents: ..."); those stay as they are. The team
mode is for **one request made of dependent steps in order** ("make a flange with 6 holes, then loft to a tube and copy it
3 times"), where each step works on what the step before made.

## 1. Roles

| Role | Who | Does | Uses the model? |
|---|---|---|---|
| **Liaison** | the only voice in the chat | takes the request, splits it into steps (planner), shows the task list, answers "where are we", writes the status every N minutes, takes pause / resume / cancel / skip / retry / change step / interval from the user, reports a step that failed 3 times and waits for the user | only to plan a request (or a changed step) that the dictionary cannot split; status and replies are templates (never blocked by the model queue) |
| **Worker** | runs one step at a time | a step with exact calls runs them directly (no model); otherwise it asks the model in its own conversation with the agent system prompt (same tools and grammar as the chat agent), as one undo group | yes, for steps without exact calls |
| **Reviewer** | checks every step result | machine checks against the step's expectation (body count change, every body closed, volume / box within tolerance); on a failure it rolls the step back and sends the reason to the worker; at most 3 tries per step, then reports to the liaison | only for a step with no machine-checkable expectation: one yes/no turn in its own conversation |

The roles share ONE model on the phone (Gemma 4 E2B, 12 GB RAM). They are not model instances: each role has its own
system prompt and its own conversation id (`<run>-liaison`, `<run>-worker-<step>-<try>`, `<run>-review-<step>`), and the
**scheduler** gives the model to one role at a time.

## 2. Prompts (short; the on-device model has a small context)

- Liaison / planner (`AiTeamPlan.prompt`): "You split a CAD request into steps done one after the other; each step works
  on the result of the steps before. Answer with ONE line of JSON:
  `{"steps":[{"title":"<3-6 words>","do":"<full instruction>","call":<optional one tool line>,"expect":{"bodies":<+n/-n>}}]}`",
  the tool list, the current bodies, at most 8 steps, titles in the user's language.
- Worker: `AiAgent.SYSTEM_PROMPT` + "You are the worker of an AI team. Do only this step: <do>. The step before made:
  <last bodies>." (same grammar as every agent turn: constrained decoding stays on). A retry adds "The reviewer refused
  try k: <reason>. Fix it."
- Reviewer (model turn only when no expectation): "You check one CAD step. Step: <do>. Bodies before: ... after: ...
  Answer {"ok":true} or {"ok":false,"why":"..."}."

## 3. Scheduler (`AiTeamScheduler`)

- One model, one call at a time. Waiting calls are served by priority **liaison > reviewer > worker**, FIFO within a role
  (a user's question is never stuck behind a long worker step queue).
- A cancelled run's waiting calls are dropped (they throw `Cancelled`); the call in progress gets `model.cancel(id)`.
- Geometry runs on the run's own thread, outside the model lock.
- The status timer and the chat replies do not wait for the scheduler (templates).

## 4. Steps and the existing commands

A step is `title`, `do` (instruction), `ops` (exact operations, may be empty), `expect`.

- **Dictionary split first** (no model, exact): the request is cut at `then / and then / ; / ثم / بعدين / وبعدين / ،`
  and each piece goes through `AiCommands.parse` (the existing dictionary) or the team phrases below. If every piece
  parses, the plan is made without the model.
- Team phrases (`AiTeamPlan.phrase`), Arabic and English:
  - `extrude a 40x20 rectangle 10 mm` / `اعمل مستطيل 40x20 وطلعه 10` -> the app's sketch + extrude (`sketchExtrude`,
    a rectangle on XY, 0..h, new body "Extrude N").
  - `extrude a circle d 30 10 mm` -> `sketchExtrude` with one circle.
  - `copy it twice` / `copy it 3 times` / `انسخه مرتين` / `انسخه 3 مرات` [`along x|y` / `gap 10`] -> **Copy** (new team
    operation): n new separate bodies "Copy N", each moved by the body's width + gap (default 10 mm) along X. The model's
    grammar is NOT changed (the training data stays valid); Copy is a team operation the worker runs directly.
  - everything the dictionary knows (box, cylinder, sphere, move, rotate, union / subtract / intersect, shell, delete).
- Anything else (loft, fillet, hole circle, "a flange with 6 holes" ...) becomes a model step (or a planner step whose
  `call` is one valid tool line, run directly).
- "it" / "last" = the newest body, i.e. what the step before made.

## 5. Undo and failure rules

- **Each step is one undo group**: before the step the bodies are kept (meshes retained); the step's calls run; if the
  reviewer accepts, ONE history step "AI team <k>: <title>" is recorded with the kept bodies as "before"; if it refuses,
  the bodies go back to the kept ones (nothing of the try stays) and the worker tries again.
- **3 tries per step** (worker error or reviewer refusal both count). After the third, the step is FAILED, the run is
  PAUSED (waiting on the user) and the liaison says why, with the choices: retry, skip, change the step, cancel.
- **Cancel**: stops at the next model turn or tool call; the step in progress is rolled back; finished steps stay (each
  is its own undo step, so Undo takes them back one by one).
- **Pause**: the step in progress finishes (or its try ends); the next step does not start until resume.
- **Change**: `change step 3: copy it 4 times` / `غير الخطوة 3: ...` replaces a step that has not run; `add: ...` adds a
  step at the end; a free-text change while paused is planned again by the liaison for the steps that have not run.

## 6. Status and reports

- Default every **20 minutes**; the user sets it in the chat: `status every 5 minutes`, `report every 5 min`,
  `تقرير كل 5 دقايق`, `كل ربع ساعة`, `stop the reports` / `وقف التقارير`. Immediately on `where are we`, `status`,
  `فين وصلنا`, `وصلنا لفين`.
- Shape = our three parts, in the user's language:
  - **Worker / العامل**: the step it is on (k of n, try t of 3) or idle.
  - **Reviewer / المراجع**: the last check (passed / refused: why).
  - **Waiting on you / مستني منك**: nothing, or the decision needed (a failed step, a paused run).
  - plus one line: done k of n, elapsed time.
- A status is also written when a step fails 3 times and when the run ends (summary of all steps).

## 7. UI (Compose, touch-first, 48 dp)

- **Opt-in only (owner 2026-12-06)**: the team never starts by itself, and there is no switching based on the request's
  length or content. It starts only when the user asks for it: a message starting with `team:` / `فريق:` /
  `اشتغل بفريق` / `قسّم الشغل على عمال` / `work as a team`, the "Team" button in the chat header (on: the next requests go
  to the team until it is turned off), or running a saved skill. Every other request runs exactly as today (direct
  command, one agent, or the existing "N agents").
- A **task list card** in the chat (one row per step: state mark, title, try k/3, last check), updated live.
- **Status cards** (three parts) as chat messages.
- Buttons on the task card: Pause / Resume, Cancel (48 dp); the interval as a chip ("every 20 min"), tap to cycle
  5 / 10 / 20 / 30 / off. The same controls by typing.

## 7b. Saved skills (owner 2026-12-06)

The user can save the team way of working, or any steps agreed in the chat, as a **skill** in the app:
`احفظ الطريقة دي كـ skill`, `احفظ الخطوات دي باسم فلانشة 6 خروم`, `save this as skill <name>`.

- A skill (`AiTeamSkill`) has: name, trigger phrases, description, parameters with defaults (e.g. `holes = 6`,
  `d = 8`), steps (each a title and an instruction / command line with `{param}` placeholders), and the team settings
  (status interval in minutes, tries per step).
- Saving takes the steps of the last team run (or the plan in progress) as the recipe; numbers the user names as
  parameters (`with parameters holes=6 d=8` / `بمتغيرات holes=6`) become `{holes}` / `{d}` in the steps.
- Run by name or by a trigger: `run skill فلانشة`, `شغّل skill فلانشة holes=8`. Values given replace the defaults;
  a missing value without a default is asked for. Running a skill IS opting in to the team: the same checked pipeline
  (one undo group per step, reviewer, 3 tries).
- List / edit / delete / export / import: `skills` / `اعرض الskills`, `rename skill A to B`, `set skill A holes=8`,
  `delete skill A`; the Skills list in the chat panel has Run, Export, Delete per skill (48 dp) and Import.
- Stored as one JSON file per skill in the app's files (`files/team-skills/<id>.json`), kept across app updates (not
  in the cache). Export / import = the same small JSON file (`<name>.skill.json`, `format: "solidsketch-skill",
  version: 1`) through the system file picker, so it can be shared or moved to another device. The `.ss` format is not
  touched.
- These are NOT the model's prompt skills (`AiSkills`, `docs/ai/SKILLS-LOOP.md`): nothing is added to the model's
  prompt, grammar or training data; a saved skill only replays steps through the team.

## 8. Background

The steps change the editor's bodies, which live in the editor process, so the work runs on a thread of the editor
process (the model in the `:ai` process as before). While a team run is active a **foreground service**
(`AiTeamService`, type `specialUse`, notification "AI team: step k of n · <title>") plus a partial wake lock keep the
process and the CPU alive when the screen turns off; the notification also shows the latest status. Stopped when the run
ends. Why not WorkManager: the work needs the live editor state (bodies, undo history) in memory, must start now, and is
not deferrable or retryable after a process death; WorkManager would need the same foreground notification for a long
job anyway and adds a dependency. No new dependency (platform API only).

## 9. Cloud model

The team only needs `AiAgents.Model` (open / send / close / cancel). The on-device `AiClient`, the PC/runner `AiRemote`
and the emulator's scripted model all implement it, so the team works with any of them; the design needs no cloud.

## 10. Limits on the device

- One model call at a time; a 2B model plans badly, so the dictionary split is tried first and planner output is
  validated (unknown tool, too many steps, bad call -> rejected; the request then becomes one model step).
- At most 8 steps per run, 3 tries per step, the worker's steps as in `AiAgent.MAX_STEPS`.
- Contexts are kept short: each worker try is a fresh conversation with only its step and the bodies list.
- Machine checks only: "closed" = the body is a Manifold solid with volume > 0 (sscore keeps only closed manifolds);
  real model quality on the phone is NOT VERIFIED here.

## 11. Code

| File | What |
|---|---|
| `ai/AiTeam.kt` | the run (state machine), roles, steps, review, undo groups, pause / cancel / change (plain Kotlin) |
| `ai/AiTeamPlan.kt` | the planner split (dictionary + phrases, model JSON) and the chat controls parser |
| `ai/AiTeamScheduler.kt` | one model, priority turns |
| `ai/AiTeamStatus.kt` | status timer (clock injected) and the three-part status text |
| `ai/AiTeamService.kt` | the foreground service |
| `ai/AiTeamSkill.kt` | saved skills: model, store (JSON files), parameters, export / import, chat commands |
| `ai/AiChatUi.kt` | task list card, status card, team controls |
| `EditorActivity.kt` | the team host on the editor (undo groups, Copy), chat wiring, emulator command `ai-team` |
| `testDebug/.../AiTeam*Test.kt` | planner split, scheduler, status timer, 3-try rule, cancel, opt-in gating, skills save / load / run / parameters / export / import (fake model, fake host) |

Emulator check: plan `team` in `scripts/emulator_check.sh` (scripted model): "extrude a 40x20 rectangle 10 mm, then copy
it twice" -> task list, statuses, 3 bodies; then a step that fails 3 times; then cancel.

## 12. Results (2026-12-06)

- JVM tests: 27 AiTeam* tests (planner split, opt-in, mixed pieces, model plan, controls, scheduler priority + cancel,
  status timer, 3-try rule, cancel, pause / change / add, liaison plan, skills save / load / run / parameters / export /
  import / commands, grammar untouched). The whole `testDebugUnitTest` suite passes on CI.
- Emulator plan `team` (scripted TEST model, not Gemma), run 47685808287: 16 of 16 steps ok, the app is still running at
  the end. Shots: the live task list while the worker tries (try 2/3), "waiting for you" with Retry / Skip, the
  three-part status in Arabic, the Skills list, 3 bodies after "extrude a 40x20 rectangle 10 mm, then copy it twice",
  the skill re-run with w=60 (60x20x10 bodies), one Undo = one team step.
- NOT VERIFIED: real Gemma on the phone (planning and worker quality), how it feels on the phone, the screen-off run
  (foreground service + wake lock) and the timed status over minutes on a device (unit tests only), export / import
  through the system file picker (store round trip is tested), the cloud-model path.
- Real Gemma (stage 2 CPU build, plan `spot-chat-team`, run 47723303681): exact steps pass with the model loaded; the
  model steps (typed flange EN / AR, the planner case, the skill re-run) fail because the model answers without tool
  calls or builds the wrong size (the same false claim shows in the normal chat, control case). The team's code
  (size check, retries, cancel, skills, status) behaves as designed. Training targets: docs/ai/STAGE5.md (branch stage5).

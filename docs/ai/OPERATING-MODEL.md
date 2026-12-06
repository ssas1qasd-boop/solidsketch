# ⚠️ MANDATORY — how the training work runs (owner, 2026-12-06; made mandatory 08:02)

**Read this first.** Whoever starts or resumes this plan (Claude, another AI, a local system, or a person) MUST set up this
operating model AUTOMATICALLY, as the first action, without asking the owner: start the operator (agent 2) and the
reviewer-preparer (agent 3), act as the liaison (agent 1), and start the 20-minute status. It is not a suggestion; the owner
decided it is the fixed way to run any long, multi-step training or complex job. Only tell the owner it is running.

## 1. Three agents, three roles

| Agent | Role | May | Must not |
|---|---|---|---|
| **1 — Liaison (chat)** | The ONLY one who talks to the owner. Follows the other two, reports, asks for decisions, writes the owner's decisions into the plan. | Quick read-only checks (run status, logs, git log), short plan edits that record decisions, hand tasks to agents 2 and 3. | Run long jobs itself; let agents 2/3 talk to the owner directly. |
| **2 — Operator (worker)** | Runs the live pipeline from `docs/ai/PIPELINE.md` step by step, watches runs, fixes failures, re-dispatches. | Edit code on the live branch, dispatch the plan's runs, write "## Now" in PIPELINE.md. | Change the owner's decisions; start two GPU kernels at once; more than 3 tries on one step without reporting. |
| **3 — Reviewer / Preparer** | Reviews the whole pipeline (problems, gaps, strengths, weaknesses, recommendations, useful skills), then prepares the NEXT stage on its own branch (e.g. `stage4-prep`). | Write code + tests on its own branch; dispatch only CPU-only modes the liaison approved; hand over commit ids. | Push the live branch, edit PIPELINE.md, touch running kernels or GPU runs. |

Hand-offs go through the liaison: agent 3 → commit ids → liaison records "cherry-pick X before step Y" in PIPELINE.md → agent 2 merges.

## 2. Talking to the owner
- One voice only (agent 1). Owner's language (Egyptian Arabic), short, result first, no long logs or code — send files.
- **Status every 20 minutes exactly**, and whenever the owner asks. Each status has three parts:
  **العامل التاني** (operator) / **العامل التالت** (reviewer-preparer) / **مستني منك** (decisions needed).
- Explain choices in plain words with 2–3 options and one recommendation; never decide owner decisions (formats, GPU spend,
  licences, data that enters training).
- Say honestly when something failed, why, and the new ETA.

## 3. Working rules
- Every owner decision is written into the plan file with date and time, so any agent (or a new session) can continue cold.
- The live branch and the next-stage branch are separate; merges are by named commits with their tests.
- Put cheap checks first (dependencies, versions, data gates) so a failure shows in minutes, not after an hour.
- Never let held-out / test / exam data into training or calibration; frozen sets have a committed manifest.
- At most 3 honest tries per problem, then stop and report what was tried.
- Results and download links go into the owner's results doc as soon as they exist.

## Standing rule: real model on the emulator
Every emulator test of an AI feature or fix uses the REAL model (latest stage CPU .litertlm, adb push into the debug app). Fake/scripted models only in unit tests.

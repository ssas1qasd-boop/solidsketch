---
name: three-agent-operating-model
description: Automatically run long model-training or complex multi-step jobs with 3 agents (one liaison voice, an operator, a reviewer-preparer) and a status every 20 minutes.
---

# Three-agent operating model (owner rule: mandatory, automatic)

## When
At the START of any long or complex job (model training / fine-tuning, multi-stage pipelines, long builds, anything with
runs that take hours and need fixing on the way), and when resuming such a job from a checkpoint. Set it up AUTOMATICALLY as
the first action, without asking; just tell the user it is running. If the repo has `docs/ai/OPERATING-MODEL.md`, read it
first; it is the project's copy of this rule.

## The three roles
1. **Agent 1 - Liaison (you, in the chat).** The only voice the user hears (user's language, short). Follows the other two,
   does quick read-only checks, relays results, asks for decisions, writes every user decision into the plan file with
   date and time. Does not run long jobs itself.
2. **Agent 2 - Operator.** Runs the live plan step by step, watches runs, fixes failures and re-dispatches. At most 3 honest
   tries per problem, then reports. Keeps a short "Now" section in the plan current. Usually a scheduled task.
3. **Agent 3 - Reviewer / Preparer.** First a read-only end-to-end review (problems with file:line, confirmed or possible;
   strengths; weaknesses; prioritized recommendations; useful skills). Then prepares the NEXT stage on its own branch with
   tests. Never touches the live branch, the plan file or running GPU jobs; dispatches only cheap CPU runs the liaison
   approved; hands over commit ids.

Hand-offs: agent 3 -> commit ids -> liaison writes "merge X before step Y" in the plan -> agent 2 merges.

## Talking to the user
- Status every 20 minutes exactly (schedule it) and whenever asked, in three parts: Operator / Reviewer-preparer / Waiting
  for you.
- Plain words, 2-3 options and one recommendation; never take the user's decisions (formats, paid compute, licences, what
  data enters training). Say honestly what failed, why, and the new ETA.

## Working rules
- Every user decision goes into the plan file so a new session can continue cold; keep a handoff file and a checkpoint.
- Live branch and next-stage branch are separate; merge named commits with their tests.
- Cheap checks first (dependencies, versions, data gates) so failures show in minutes.
- Held-out / test / exam data never enters training or calibration; frozen sets have a committed manifest.
- Never start two jobs that share a scarce quota (e.g. two GPU kernels).
- Results and download links go into the user's results doc as soon as they exist.

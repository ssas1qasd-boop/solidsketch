# AI skills on the Gemma 4 E2B build: plan and loop (owner 2026-12-03)

Branch `ai-agents-skills`, made from `ai-agents` (ffb7243: 330352b + the command dictionary). `ai-agents` stays as it is.
Do not merge PR #2. Steel/BIM plans untouched.

## What is already in the branch (first commit, not compiled yet)
- `app/src/debug/assets/ai/skills/`: 5 built-in skills, packed into every debug APK automatically (plain assets):
  solidsketch-commands (load: always), drawing-reading, shape-to-commands, crankshaft-example (excluded when the
  crank is the task), learned-rules (empty; grows on the phone and in the loop).
- `AiSkills.kt`: parse the SKILL.md header, install built-ins to filesDir (keeps learned rules), user skills, choose
  per request (always + triggers + attachment type, max 2, token budget, exclude), prompt block, reference sections,
  addLearnedRule.
- `AiPdf.kt`: PDF attachment → page pictures + 2 × 2 crops (PdfRenderer, no new dependency) + the page text with
  positions on Android 15+ (API 35 `Page.getTextContents`).
- `AiSkillsTest.kt` (JVM), `scripts/ai_skills_check.py` (check + `--zip` to dist/skills/).
- Test data: `tests/ai/bolt/` (Bolt_M12_drawing.pdf, bolt.mp4 = the owner's video, bolt-m12.ss = the owner's result,
  bolt_M12_dims.json = ground truth for the checker only, never shown to the model, gen_bolt_pdf.py) and
  `tests/ai/crank/` (the 10-sheet drawing + dims JSON).

## Step 1 · Make it build and wire it (Claude Code)
1. Compile; fix AiSkills.kt / AiPdf.kt if needed (Kotlin, AGP 8.7.3, compileSdk 35). Run AiSkillsTest + AiCommandsTest.
2. On start: `AiSkills.install(ctx)` (log the line). Each request: `AiSkills.choose(...)` with the real context budget
   of the LiteRT-LM session (measure it, log it), append `promptBlock` to the system prompt, log `Choice.note`.
3. `{"read_skill":...,"section":...}` answered by the app with `AiSkills.section`; add it to the grammar.
4. Chat "+" accepts `application/pdf` (and images): `AiPdf.read` → the page pictures/crops to the model (as the
   current image path does) + `AiPdf.textBlock` as text.
5. "AI skills…" in the ⋮ menu under "AI assistant": list (on/off, name, description, version, tokens, built-in/user),
   Add (.md or .zip, header check, text files only), Open, Delete (user only), Export (.zip). Also fix the ⋮ text
   direction in Arabic system language (dots at the end, one line).
6. App side of solidsketch-commands part C: body list with [last]/[selected], repair "20"/`createBox(...)`/flat list
   once, 20 mm defaults, ask above 1000 mm (lower MAX_MM's effect accordingly), show the answer, never raw JSON.
   Raise MAX_STEPS for drawing tasks (a bolt needs ~10 calls).

## Step 2 · The loop on the emulator (Claude Code, repeats until the bolt is right)
Which Gemma file (owner 2026-12-03): the phone APK keeps `gemma-4-E2B-it_qualcomm_sm8750.litertlm` (NPU AOT for the
S25 Ultra's Hexagon v79; it cannot run on the emulator or the host). For the loop use the SAME model's CPU build from
the same repo: `litert-community/gemma-4-E2B-it-litert-lm` → `gemma-4-E2B-it.litertlm` (2.59 GB, Apache-2.0):
- on the host / CI with the LiteRT-LM CLI (`uv tool install litert-lm` or `pip install litert-lm`), fed the exact
  system prompt, skills block, grammar and tool results the app sends (a small harness in tools/ai_loop/), and
- on the x86_64 emulator with the app's CPU backend when it is fast enough (say which one each run used).
Download to .part, check the size, rename; cache it between CI runs; never commit it. The NPU build may answer a
little differently: the 3 passing runs are on the CPU build; the phone run by the owner confirms the NPU build.
Model: the real Gemma 4 E2B file if LiteRT-LM runs it on the emulator's CPU (or on the host); say which. The TEST
model never counts as a pass.
1. Ladder of drawings, each a small PDF made like `tests/ai/bolt/gen_bolt_pdf.py` with its ground-truth JSON in
   `tests/ai/ladder/`: box; plate with a hole; cylinder; tube; hex prism; hex prism + shank; shank with end chamfer;
   head chamfer 30°; nut with hole + chamfers; then the bolt (bolt + nut, thread M12 × 1.75, b 60).
2. For each: attach the PDF in the chat on the emulator, let Gemma work, then check the result against the JSON:
   body count, bounding boxes, volumes (bolt 10,789.5 mm³ and nut 1,464.6 mm³, ± 0.5 %), positions (nut z 40–47).
3. On a failure, find the cause and fix the right layer:
   - a missing tool (hexagon prism, chamfer, revolve, thread, subtract-keep-originals, select/frame/undo …) → add the
     tool to AiAgent.TOOLS + AiCommands (dictionary, grammar, direct parser, test) + the skill's COMMANDS.md;
   - a composed command the model cannot plan → add a recipe to solidsketch-commands part 4 / COMMANDS.md part B;
   - a reading mistake → one general rule in learned-rules (`AiSkills.addLearnedRule` and the asset file), kept only
     if the pass count over the ladder goes up; log every rule tried / kept / dropped in `docs/ai/rules/log.md`.
   Bump the skill's `version` when its text changes (so phones refresh it).
4. Stop when every ladder step passes and the bolt matches: 2 bodies, the same sizes and volumes as bolt-m12.ss, the
   thread visible, the nut on the bolt at z 40–47. Compare frames of the emulator recording with `tests/ai/bolt/bolt.mp4`
   (head, chamfers, thread, nut, final 3D) and put them side by side in `docs/ai/bolt-compare.png`.

## The bolt MUST pass (owner 2026-12-03): no stopping at "Gemma cannot"
"Gemma E2B could not" is never an end state. When it fails, make the job smaller for the model until it passes, in this
order, re-running the ladder after each change:
1. The numbers never come from pixels: AiPdf text + a code pass that pulls the parts-list / title-block values
   (`M12 × 1.75 × 80, b = 60, s = 19, k = 8`, `m = 7`, `Ø10.1`, `1.5 × 45°`, `30°`) into a short "values found" list
   given to the model with the request.
2. Composite tools (one call = one finished feature, built in code, exact): `hexPrism`, `chamfer`, `thread`,
   `subtractKeep`, and the macros `hexBolt(d, pitch, L, b, s, k, endChamfer, headChamfer)` and
   `hexNut(d, pitch, s, m, hole, chamfer, z)`. Each with the grammar, the dictionary, a JVM test and the volumes of
   bolt-m12.ss as the test's answer.
3. One feature per turn: the agent gets "now the head", "now the shank" … from the planner, not the whole drawing.
4. Few-shot: the solved ladder steps (drawing values → the calls) go into learned-rules as examples, short.
5. More turns: MAX_STEPS 20 for drawing tasks; TRIES 3 per step with the exact tool error sent back.
6. The planner splits the bolt and the nut into 2 agents.
Pass = the real Gemma 4 E2B file writes the calls (the TEST model and a code path without the model do not count),
3 runs in a row, each matching bolt-m12.ss (2 bodies, volumes ± 0.5 %, nut z 40–47, thread present). Report each
change made and the run that proved it.

## Step 3 · Deliver (Claude Code → owner)
- Commit small, push `ai-agents-skills`. Report a table: ladder step, pass, calls, tools added, rules kept.
- Send: the emulator recording of the bolt run, bolt-compare.png, the final skills as zips
  (`python3 scripts/ai_skills_check.py --zip`), and **the exact PC build steps** in `docs/ai/PC-BUILD.md`
  (git pull of this branch, the checks, the build command with `--max-workers=2 -Dorg.gradle.jvmargs=-Xmx10g`, where the
  APK lands; the model parts stay inside the APK as in 330352b).
- Mark the phone (NPU, speed, real answers) as NOT VERIFIED until the owner tests it.

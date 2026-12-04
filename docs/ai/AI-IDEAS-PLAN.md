# SolidSketch AI: the next plan (owner 2026-12-03)

Start this only after the bolt passes (docs/ai/SKILLS-LOOP.md). Work on the same branch line (ai-agents-skills, then a
new branch per phase). Everything runs on the phone.
- Gemma 4 E2B does everything itself (owner 2026-12-04): no second model for now (Bonsai is out of this plan), no PC,
  no cloud. Its help comes from the skills, recipes, macros and references of phases 1–4 and the training of Phase 10.
- Each phase ends with a check that passes on the emulator, real model files, and a table. Phone results are NOT VERIFIED
  until the owner tests them.

## Standing principle · Map, then task by task (owner 2026-12-04, for every part and every phase)
Gemma builds any part this way, simple or complex (bolt, flange, crankshaft, Zero-to-CAD parts, later phases):
1. Map first: Gemma reads the drawing (the dimension table from the PDF text layer; the picture only if there is no text)
   and writes a task map, plan.json, kept in a file and not in the context:
   - main tasks first (for a crankshaft: journals, crankpins, webs, counterweights, flange, nose, holes / fillets);
   - each main task split into small sub-tasks, each with its own numbers and position.
   The map is the model's memory.
2. One task at a time: each step gets only its own sub-task plus a one-line map summary (done / next). Earlier turns are
   dropped from the context, so every task fits the phone's current context. Do not assume a bigger context; a bigger
   NPU build is made only if a measured task still does not fit (log "model context: N" and the prompt size per turn).
3. Check in code before a task is marked done in the map (position, Ø, length, offset). A difference goes back to Gemma as
   a short exact message ("web 3 at x=85, model x=60"). A final check of the whole part against the drawing; Gemma never
   says done unless it passes.
4. Resume from the map after any stop or error; never redo done tasks.
5. No arithmetic in Gemma's head: feature tools (hole, holeCircle, keyway, createBlock, hexBolt, crank tools...) and the
   calc tool do every sum; Gemma copies the drawing's numbers into them.
6. Never guess: a missing or unclear value, Gemma asks the user.
7. Training data (Phase 10) is written the same way: map + tasks + tool calls with the drawing's numbers.
8. Ids: every task (T1, T1.1...) and every part (J1 journal, P1 pin, W1 web, H1 hole, B1 bore...) has a fixed id, linked
   to the real body name in the app and to the drawing's parts-list row or balloon number. Gemma never writes an id: the
   code gives the next free id by type and replies with it ("H1 created on PL1"); each turn lists the parts that exist
   (id + type), so Gemma only picks a target or parent from that list. Tools, check messages, resume and training data
   use the ids, never "the box" or "the newest body".
9. Frames: each id stores its origin, axis / rotation and parent; children are placed relative to their parent. Gemma
   writes local values only; code turns them into world positions. A repeated group is one task list + a list of
   frames; moving a parent moves its children. Checks report in the id's own frame ("P2 angle 90, drawing 180").
10. Testing: never tune on the same few samples over and over; after a fix passes, test new, never-seen samples per
    family before any big run. Results from runs on older code are a baseline only.
11. Skeleton from code: the code drafts the map skeleton from the drawing's parts list and dimension table (each Ø /
    named feature is a candidate task with its numbers); Gemma confirms, orders and picks the type from that list
    instead of inventing tasks. The map cannot close while a Ø or named feature of the drawing is unused.
    Coverage counts repeats, not just presence: the count is read from the drawing (6× Ø8, 4 holes, n on PCD,
    2 places...) and map_done is refused until the made count equals it; the final check also compares the count of
    holes / features per Ø.
12. Rules vs training: before training, Gemma's pass rate is a baseline, not a goal. Do not keep adding refusal rules
    round after round: at most 2 rounds of fixes on new samples per phase, then record the baseline per family and move
    on; training raises the rate. Log every refusal rule with how often it fires; each firing becomes a
    "mistake → fix" training example, kept only if the accepted line acts on the same part and feature (same F / id)
    as the refused one and that task then passed the code check; the rest are dropped (kept / dropped reported per
    rule, top 5 rules by firings in each phase report).
    Synthetic mistake → fix: from correct factory maps, inject the most frequent mistakes (by the rule log), add the real
    refusal message the code gives, then the correct line. Correct by construction, so thousands of examples for free.
    A refusal message must name the exact cause and the fix; a generic "tool error" is split into specific messages.
    Mix: mistake → fix examples (real + synthetic) are about 20–30 % of all training examples, balanced across rules;
    the rest are right the first time, so Gemma learns to get it right first and to fix only when refused.

## Gemma's tools and the user guide (owner 2026-12-04)
- Every operation the app has is in Gemma's tool list, with one test each, recorded in docs/ai/TOOLS.md: shapes, sketch
  + extrude, revolve, loft, sweep, shell, linear / circular pattern, mirror, fillet, chamfer, holes, threads, combine /
  subtract, the feature tools (hole, holeCircle, keyway, hexBolt, hexNut, createBlock) and calc. Done before converting
  Zero-to-CAD. The crank tools come in Phase 6.
- The user guide (docs/guide/SolidSketch_User_Guide_small.pdf, 117 pages) is split into small skill sections (one per
  tool, one per worked example), each with the UI steps mapped to Gemma's tool calls. Only the section a task needs is
  loaded (chosen by its words). The worked examples (e.g. the M12 bolt chapter) are map examples; the "how do I..."
  sections become training data, so Gemma can also answer the owner's questions about using the app.

## Phase 1 · Data factory (the app makes its own examples)
1. Families of parts with random parameters, in code:
   - box / plate with holes, flange, stepped shaft with keyway, bushing with counterbore;
   - hex bolt + nut (M5–M20, real ISO / DIN sizes), L-bracket, crank-like shafts.
2. For each sample the app builds the part, then writes:
   - the drawing (the app's own drawing export → PDF, same style as tests/ai/bolt/Bolt_M12_drawing.pdf);
   - the .ss;
   - the feature table;
   - the exact tool calls.
   Second source (owner approved 2026-12-03): the DeepCAD dataset of real human CAD designs (sketch + extrude
   sequences).
   - Before use, open its repository's LICENSE file and confirm it is MIT; write the license and link in
     docs/LICENSES.md. If it is not MIT, stop and tell the owner.
   - Convert each sequence to the app's sketch / extrude commands, build it, write the drawing PDF, and keep the
     sequence as the right answer.
   - Use it for tests and examples only; it never ships in the APK.
   Fusion 360 Gallery is NOT used (owner decision 2026-12-04). FllumaOne is NOT used.
   Third source, after the Phase 1 report (owner 2026-12-04): Zero-to-CAD (huggingface 0x3/Zero-To-CAD-1m).
   - Confirm its license (Apache-2.0) in docs/LICENSES.md first; download by script, never commit the data.
   - Take about 15,000 to end with 10,000 that convert and build, balanced by operation (at least 500 each with
     revolve, loft, sweep, shell, fillet / chamfer, patterns, holes / threads; the rest extrude). Hold out 1,000 as an
     exam, never trained on.
   - Convert each CadQuery program to the map format (plan.json with ids and frames + per-task calls with the
     drawing's numbers and calc), build it, render the drawing PDF; it must pass the data gate (100 %) and the check
     gate before any training use.
   - Before converting: TOOLS.md done (every app operation in Gemma's tool list) and the user-guide skill sections.
   NIST MBE PMI: exam only, never trained on.
   Context (owner 2026-12-04): any chat that fills the context is a bug (old turns not dropped); fix it with a test
   before the first training run, so every map task fits the phone's context. Do not wait for the limit: every new
   task starts a fresh context with only the request, the page / dimension-table lines it needs, the one-line map
   summary (done / next, part list with ids) and its own sub-task; all earlier turns are dropped at each task change.
   The prompt size is measured per turn and kept well under the phone NPU context (budget 4096 until the phone value
   is measured).
   No YouTube or other web videos (terms and copyright).
3. Store them in tests/ai/factory/<family>/<n>/ (DeepCAD samples in tests/ai/factory/deepcad/, with the data
   downloaded by a script and not committed). The checker (sizes, volumes ± 0.5 %) uses the .ss.
4. Uses: the ladder for every later test and few-shot examples for the skills.
Check: 200 samples per family, every one rebuilt from its own calls to the same volume.
Phase 1's goal is a sound system (map loop that never loops or crashes, a check that catches every mistake, clean
training data), not a high Gemma pass rate; the chat pass rate per family is recorded as the pre-training baseline.

## Phase 2 · Videos become skills
1. Read the step banners of the owner's recordings with OCR, e.g. "4/10 · Head chamfer: a 30° triangle, revolved and
   subtracted". The step number, the title and the values typed on screen (the keypad numbers) give the step list.
   Start with tests/ai/bolt/bolt.mp4 and the crankshaft video.
2. Turn the list into a recipe skill (skills/recipes/<part>.md).
3. Check it by replaying the recipe in the app and comparing with the saved .ss of that video.
Check: bolt.mp4 → a recipe that rebuilds bolt-m12.ss (2 bodies, volumes ± 0.5 %) without the model.

## Phase 3 · The app makes its own commands (tool synthesis)
1. Every solution that took several steps and passed becomes a parametric macro, e.g. hexNut(d, s, m, hole, chamfer):
   - from the solved calls, find which numbers came from the drawing; they become the parameters;
   - the rest are formulas of them, or constants.
2. Keep a macro only if it rebuilds 5 random parameter sets from Phase 1 to the right volumes.
3. Then add it to the tools, the grammar, the dictionary and the commands skill, and bump the skill version.
4. Log every macro made, kept or dropped, and why.
Check: hexBolt and hexNut made automatically from the bolt solution, equal to the hand-written ones.

## Phase 4 · Offline reference library (search without internet)
1. JSON tables in a "references" skill:
   - ISO 4014 / 4017 / DIN 931 bolts, ISO 4032 / DIN 934 nuts (s, k, m, e, chamfers);
   - metric coarse and fine pitches, tap drills, washers, keyways (DIN 6885), common fits, standard chamfers.
2. A lookup tool: {"tool":"lookup","table":"iso4032","key":"M12"} → the row.
3. When the drawing gives only "M12", the model fills the missing values from the table and marks them "from table".
4. Search the owner's own models too: .ss names + feature tables, "like the bolt from yesterday".
Check: a bolt drawing with only "M12 × 80" gives the full bolt from the tables.

## Phase 5 · Color overlay on the drawing
1. After building, the app draws the model as the same views (silhouettes, hidden lines) and lays them over the
   owner's PDF page: green where they match, red where they differ.
2. A tap on red shows the dimension and the feature id.
3. The same overlay is the checker's re-projection test.
Check: a bolt with a wrong shank length shows red exactly on the shank and names the dimension.

## Phase 6 · The crankshaft by Gemma alone
Gemma 4 E2B on its own builds the crankshaft from Crankshaft_CS-4L60_drawing_complete.pdf, with everything from
phases 1–5 and the trained model of Phase 10.
1. Map, then task by task (the standing principle above): Gemma writes the crankshaft map (journal, web, pin, mirror,
   nose, flange, fillets, holes), then builds one checked task at a time. The map keeps the body list and the done
   steps, so nothing is redone.
2. Each failure goes into the right layer:
   - a missing tool → a tool or macro (Phase 3);
   - a composed step → a recipe;
   - a reading mistake → a learned rule;
   - a pattern it keeps missing → training examples for the next Phase 10 run.
3. Every task fits the phone's current context (measured, see the standing principle).
Check: 1 body, 350 × 100 × 110, 1,112,579 mm³ ± 0.1 %, 10 runs in a row with the real Gemma, all passing the code check
(100 %); the emulator recording next to the crankshaft video.

## Phase 7 · Sketch by hand + words
In the spirit of the "second order drawings" rule:
- the owner draws a rough shape with a finger and says e.g. "flange 100, 6 holes on 75";
- Gemma turns it into exact features: the gesture gives the place and orientation, the words give the numbers.
Check: a rough circle + that sentence gives the exact flange at the circle's centre.

Hand drawings on paper (photo or scan, no PDF text layer), owner 2026-12-04:
1. Confirm table: Gemma reads the drawing and shows the dimension table it understood; the owner fixes any value with one
   tap before anything is built (the "never guess" rule). Values it is unsure of are shown in a different colour.
2. A drawing with no numbers: Gemma asks for them, it never guesses.
3. Training data for free: the factory renders its drawings again in a hand-drawn style (handwriting font, wobbly
   lines, not to scale, some dimensions left implicit), with the same correct calls; used in Phase 10.
Check: 20 factory parts in hand-drawn style; after the confirm table every one builds to the factory volume ± 0.5 %;
log how many values the owner had to fix.

## Phase 8 · Photo of a real part + a coin
A photo with a coin or a ruler in it:
- the model estimates the sizes from the known size of the coin and makes a first model marked "approximate";
- the owner corrects the numbers.
Check: a photographed 20 mm cube gives 20 ± 1 mm.

## Phase 9 · "Like yesterday's bolt, but M16"
Every passing part is saved with its parameters (Phase 3 macro + values). "Like X but Y" changes the value and rebuilds,
with no heavy model.
Check: "like the bolt but M16" gives the ISO M16 bolt from Phase 4 tables.

## Phase 10 · Automatic training on Kaggle (no owner action after the one-time key)
The owner added the Kaggle API token as the GitHub secret `MON2` (2026-12-04). The workflow passes it to the Kaggle CLI as
`KAGGLE_API_TOKEN: ${{ secrets.MON2 }}`. If the CLI refuses it (an older key that needs a username), stop and ask the
owner for a KAGGLE_USERNAME secret. Never print it, never commit it, never put it in the app.
1. Workflow .github/workflows/train.yml (manual run + after Phase 1 data changes). It:
   - builds train.jsonl / eval.jsonl from the factory and the logged runs (request + PDF text + skills block + body list
     → the correct calls); eval = samples never trained on;
   - pushes a private Kaggle kernel with `kaggle kernels push` (GPU T4 x2 or P100, internet on): LoRA on Gemma 4 E2B,
     the checkpoints saved to the kernel output so a stopped session continues;
   - waits (`kaggle kernels status`), then pulls the output (`kaggle kernels output`).
2. Then, on the CI runner:
   - merge the adapter;
   - export .litertlm with litert-torch export_hf;
   - build the NPU AOT for sm8750 with QAIRT (license: the owner decides before any paid release).
3. Gate:
   - run the factory eval with the new model (CPU build) against the current one;
   - keep it only if it passes more samples with fewer skill tokens;
   - otherwise drop it and log why.
4. A kept model goes to a release asset (never into git). Then:
   - send the owner one line: "new model ready, eval X → Y";
   - send the PC build steps that swap the model file.
5. Respect the weekly GPU quota (about 30 h); one run at a time; if the quota is out, wait for the reset and say so.
6. How Gemma learns better (owner 2026-12-04). The code check sorts every example, so no human labelling is needed:
   - Own successes: every run that passes the check (emulator, factory, later the phone logs) becomes a training example
     in Gemma's own style.
   - Mistake → fix: a failed step + the check message + the step that then passed becomes an example, so Gemma learns
     to fix from the first check message instead of looping.
   - Preference pairs (DPO): the same step done right and wrong (sorted by the check) teach it to avoid its usual mistakes.
   - Skills trained apart: drawing → dimension table, table → map, task → tool call; eval reported per skill.
   - Easy to hard: box → plate → bushing → flange → stepped shaft → L-bracket → crankshaft, then DeepCAD and Zero-to-CAD.
   - Weak spots first: the check logs failures by task type; the next run adds more examples of the worst types.
   - Same part, many drawing styles: other views, scales, inches, Arabic labels, hand-drawn style, so it learns to read,
     not to remember our sheets.
   - "Ask" examples: drawings with a missing dimension whose right answer is a question to the user.
   - From the owner: every correction on the phone becomes a learned rule at once and a training example in the next run.
   Each training run uses all of these on the data collected so far; the gate keeps it only if better. No recurring
   weekly loop: runs happen at the points named in the Order section.
Qwen3.5-9B the same way later, only if the owner asks.

## Order
Updated by the owner 2026-12-04:
1. Phase 1 to its report (at most 2 more map rounds on new samples, baseline per family, the 240 chat run on the final
   code, the 1,600 map replay, the report).
2. Right after the Phase 1 report, in parallel:
   - the first Phase 10 training run on Kaggle (MON2) with the factory + DeepCAD map data;
   - building the Zero-to-CAD data (15,000 → 10,000 that build, balanced by operation, 1,000 held out as exam).
   Do not wait for phases 2–5. Each later run adds new data (Zero-to-CAD, own successes, mistake → fix) and is kept only
   if the gate improves.
   Data gate (owner 2026-12-04), before every training run and for every new data source (Zero-to-CAD included): all
   correct maps must pass the map check (100 %). If any is refused, fix the data first; no training until it passes.
   The count is in each phase report.
   Check gate (owner 2026-12-04): every injected mistake the map check does not refuse is a hole in the guarantee.
   Group them by rule; build the part with each mistake and compare with the correct part (final check). Same geometry
   → harmless. Different geometry that the final check also misses → fix the check (a test that fails first) until no
   injected mistake that changes the part can pass. Groups and counts in each phase report.
   Clean refusal (owner 2026-12-04): a refused line changes nothing (map, bodies, ids, frames). A correct line right
   after a refused mistake must be accepted; any case where it is not is a bug, fixed with a test that fails first,
   until every correct fix after a mistake is accepted.
3. Then 2 → 3 → 4 → 5, one after another, with no recurring training loop (owner 2026-12-04).
   A second training run after Phase 5 with all the data so far (Zero-to-CAD, own successes, mistake → fix).
4. Then 6 (the crankshaft) → 7 → 8 → 9, one after another.

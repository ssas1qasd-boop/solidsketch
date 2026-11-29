# Sky (M10): brief for the parallel agents (K3 to K8)

Read first: `CLAUDE.md` (Token economy, Session discipline), `docs/sky/HANDOFF.md`, `plans/SolidSketch_Sky_mode_plan.md`,
`docs/sky/MAPPING.md`, `docs/sky/LIVE-FUNCTIONS.md`. Base branch: `claude/new-session-d5qosj` (K0-K2 done there).

## Agents and branches (owner's plan, days 3 to 6)
| Agent | Milestones | Branch (own git worktree) |
| --- | --- | --- |
| A | K3 then K5 | `sky-a` |
| B | K4 (slicer: Round, Shell, Hole, Emboss) | `sky-b` |
| C | K6 (sketch commands) | `sky-c` |
| D | K7 (contact, Move, Delete, Lock, Group) then K8 | `sky-d` |
Day 7: merge into `claude/new-session-d5qosj`, full suite, K9.

## Shared engines (K2 owns their interfaces; do not change them, ask the K2 owner = the main session)
- C API `sscore/include/sscore_sky.h`: `sscore_sky_frame`, `_refine` (slicing + kinks), `_frac`, `_kinks`, `_points`, `_apply`.
  New deformers = new `SKY_OP_*` codes inside `deform()` in `sscore/src/sky.cpp` (HTML order: scale, twist, wave, bend and
  offsets, spin) plus their case in `sscore_sky_frac` / `sscore_sky_kinks`. Adding an op code is not an interface change.
- Kotlin: `sky/SsSky.kt` (JNI), `sky/SkyState.kt` lives in `sky/SkyTwist.kt` (base body + parameters; add fields for new
  ops, keep `json` / `params` backward compatible), `sky/SkyInk.kt` (touch routing: add Host callbacks with default bodies),
  `sky/SkyCommands.kt` (letters: replace `notYet(k)` by the real command).
- Editor glue: `EditorActivity` `skyOf`, `skyState`, `skyHoldAt`, `skyTwist*`, `skyExtra`, `bodiesOf`/`putModel` (.ss).
  Each Sky change = one `step("Sky: <name>")` + `replaceBody`; `skyOf[result] = SkyState(...)` with both meshes retained.

## Rules
- Port from `reference/sky/solidsketch-sky.html` (search it, never read it whole); list the functions in LIVE-FUNCTIONS.md.
- Prototype y up = native Z up: proto (x, y, z) -> native (x, -z, y); 1 prototype unit = 10 mm in the golden tests.
- Golden: extend `tools/sky-golden` (Python Playwright; `CHROME=/opt/pw-browsers/chromium-1243/chrome-linux64/chrome`,
  `SKY_HTML=reference/sky/solidsketch-sky.html`), write `tests/sky/golden/*.json` and, for C++, a generated `sscore/src/sky_golden_*.inc`.
- Tests: C++ cases in `sscore/src/sky_tests.inc` (host: `bash scripts/host_tests.sh 300 <case numbers>`; self-intersection only
  under `#ifdef SS_HOST_TESTS`), JVM in `app/src/testDebug/java/com/solidsketchapp/app/sky/`. Columns: 0.1 mm vs the HTML;
  the four non-column bodies (revolved, through-hole, branched, filleted): zero parameter = unchanged, closed, volume
  bounds, no self-intersection at moderate values.
- Emulator: add a plan word in `scripts/emulator_check.sh` (pattern of `k2`), test commands under `"sky"` in
  `EditorActivity.testCommand`; multi-finger gestures through `skyReplay` (JSON traces) or generated like `sky twist`.
- Build: `bash scripts/gradlew.sh --max-workers=1 :app:compileDebugKotlin` (Maven answers 429 to many parallel
  requests: retry after a minute), APK `-Pabis=arm64-v8a assembleDebug` (needs `third_party/occt-android/arm64-v8a/.done`).
- Commit small and often on your branch; push it; never push another branch. Update `docs/sky/PROGRESS.md` for your K only.
- Not checked on a device = NOT VERIFIED.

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

## Frozen interfaces (K2, owner 2026-11-29; changes only through the main session, the others rebase)
1. **Frame**: `sscore_sky_frame(mesh, axis, out[13])`, `sscore_sky_frame_dir(mesh, dir, out[13])` (origin = bottom end,
   middle across; t, u, v; length).
2. **Refinement**: `sscore_sky_refine(mesh, frame, frac, kinks, n)` / internal `refine_core` (slicing across the axis,
   shared cut points, parent map); `sscore_sky_frac`, `sscore_sky_kinks` per op type.
3. **Deformer framework**: `deform(frame, code[], vertex)` in `sscore/src/sky.cpp`, HTML order (scale, twist, wave,
   bend and offsets, spin). A new deformer = a new `SKY_OP_*` code + its case in `deform`, `legacy()`, `sscore_sky_frac`,
   `sscore_sky_kinks`, `skycore_inverse_points`. Adding a type is NOT an interface change.
4. **SkyOp**: C `sky_op {type, axis[13], region[4], p[8]}`, `skycore_eval(base, ops, n, live, tol, &parent)`,
   `skycore_forward_points`, `skycore_inverse_points`; Kotlin `sky/SkyOp.kt` (`SkyOp`, `SkyCache`, `pack`, `json`, `of`).
   Document each new type's region / p layout in `sscore_sky.h` and `SkyOp.kt`.

## The Sky layer (MAPPING.md, approved): no bake
- `Extruder.Body.mesh` is the **base**; `Body.sky` = ops; the shown mesh comes from `SkyCache` (drawn and picked; picks
  map to the base through `SkyPick`). Normal edits change the base; `Extruder.setBodies` carries the ops (not for undo /
  open). A Sky step: `host.record("Sky: X")` then `host.show(body.withSky(ops))`; see `sky/SkyTwistTool.kt` as the pattern
  (live eval on a worker, latest frame wins; checked eval on release).
- Two-body actions (push to cut, hinge, bridge, group, move, delete) are normal edits on the base, NOT SkyOps; a tool
  into a Sky target goes through `SsSky.inverse` (MAPPING section 4, owner decisions 1-4).
- Slicer ops (K4) rebuild the slices: no inverse; faces only in their result are not pickable for normal edits (flash
  "Edit this with Sky (or remove the op)").
- `.ss`: `sky/SkySs.kt` (`sky {v, baseMesh, ops}`, `extrudeDir`); unknown op types are kept.
- Touch: `sky/SkyInk.kt` routes fingers (anchor letters, hold, twist); add Host callbacks with default bodies.
  Letters: `sky/SkyCommands.kt` (replace `notYet(k)`). Editor hook points stay minimal (Fix 4): add to `SkyHost` /
  `SkyTwistTool.Host` / `SkyTests.Host`, not new Editor code paths.
- Every Sky APK: its own versionName (`26-sky-k3`, ...).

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
  requests: retry after a minute), APK `-Pabis=arm64-v8a assembleDebug` (OpenCASCADE from the shared prefix `~/.cache/solidsketch/occt/V7_9_3-ndk30/arm64-v8a`, Fix 3).
- Commit small and often on your branch; push it; never push another branch. Update `docs/sky/PROGRESS.md` for your K only.
- Not checked on a device = NOT VERIFIED.

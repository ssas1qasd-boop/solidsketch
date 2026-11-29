# M10 K2 report: Twist end to end on the no-bake Sky layer (2026-11-29)

APK: `dist/solidsketch-m10-k2-26-sky-k2-2026-11-29.apk` (versionCode 26, versionName `26-sky-k2`, arm64). Branch
`claude/new-session-d5qosj`. Design: `MAPPING.md` (approved, owner decisions 1-4 in section 4).

## The four interfaces are frozen
| # | Interface | Where |
|---|---|---|
| 1 | Axis and frame: `sscore_sky_frame(mesh, axis, out[13])`, `sscore_sky_frame_dir(mesh, dir, out[13])` | `sscore/include/sscore_sky.h` |
| 2 | Refinement: `sscore_sky_refine(mesh, frame, frac, kinks, n)` (slicing, shared cut points, parent map in `refine_core`), `sscore_sky_frac`, `sscore_sky_kinks` | same |
| 3 | Deformer framework: `deform(frame, code[], vertex)`, HTML order; a new deformer = a new `SKY_OP_*` code (not an interface change) | `sscore/src/sky.cpp` |
| 4 | SkyOp: `sky_op {type, axis[13], region[4], p[8]}`, `skycore_eval(base, ops, n, live, tol, &parent)`, `skycore_forward_points`, `skycore_inverse_points`; Kotlin `SkyOp`, `SkyCache`, `pack` / `json` / `of` | `sscore_sky.h`, `sky/SkyOp.kt` |
Later changes go through the main session; the agents rebase (`AGENTS.md`).

## Results
| Check | Result | How |
|---|---|---|
| Twist golden vs the HTML (video 04 gesture: -720 deg from t0 = 0.300) | 964 ring corners on the shown surface, worst **0.010 mm** (limit 0.1) | host test 168 / 171 |
| Pick map (shown triangle -> base triangle, inverse of the corners) | worst **1.8e-15 mm** | host test 171 |
| Four non-column bodies (revolved, through-hole, branched, filleted): zero twist unchanged, closed, volume within 1 %, no self-intersection at 60 deg | all OK | host test 169 |
| Re-apply time on a 50,240-triangle body (sphere, twist 90 deg -> 90,560 shown triangles) | **163 ms** live (no check), **175 ms** checked, this PC; phone NOT VERIFIED | host test 172 |
| Early Sky op changed after a later fillet | shown = eval(base after the fillet, new op), bit for bit | host test 171 + emulator step 43 |
| 20 mixed Sky / normal steps (twists, notches, a fillet), undo 19 + redo 19 | every state back exactly (base and shown volume / triangles, ops) | emulator step 43 |
| Save and reload | same ops, base volume, shown volume | emulator step 43 |
| Twist with two real fingers on the emulator (the run-k2 failure fixed: the circle had started on the column, so it became a second hold) | -720 deg, one undo step, redo, a second twist continues to -540 deg, Z then A, no crash | emulator run 46292654909, steps 33-44 |
| Native suite | **174 / 174** | `scripts/host_tests.sh` |
| JVM | **78 / 78** | `testDebugUnitTest` |

## Known limits (for the owner)
- The live preview is the CPU eval on a worker (latest frame wins), about 160 ms per frame for 50k triangles on the PC: on
  big bodies the preview lags behind the finger (the finger itself never waits). A shader path is the K9 option.
- Previews of normal tools (fillet, shell, ...) on a Sky body are drawn on the base (untwisted); the result is twisted.
- Move / Rotate of a Sky body: the op axis is not rotated yet (K7, agent D).
- Booleans / push to cut into a Sky target: tool not yet mapped by the inverse (K7 / K8; the function exists).
- The emulator's hold landed at s = 0.399 (iso view: the projected point 0.3 hits the front face higher up); the HTML
  video's 0.30 is checked by the golden test, not by the emulator gesture.
- Fixed after the run: the triad did not follow the camera until the next Sky change (a new emulator run checks it).
- NOT VERIFIED on a device: touch feel, frame rate, letters in the owner's hand.

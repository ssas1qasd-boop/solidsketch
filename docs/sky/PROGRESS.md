# Sky mode (M10) progress

A milestone gets ✓ only after the owner's OK from his phone.

| K | What | State |
| --- | --- | --- |
| K0 | Groundwork: handoff in the repo, Sky switch, sscore sky + JNI | built, emulator run pending, waiting for the phone |
| K1 | Letters and touch | not started |
| K2 | Twist end to end | not started |
| K3-K9 | | not started |

Base: `21137a8` (ai0c APK). Mapping onto the real code: `MAPPING.md`.

## Open for the owner
- **CrossSection is not in SolidSketch's Manifold build** (`sscore/CMakeLists.txt`: no CrossSection / Clipper2). Turning it on
  needs Clipper2 (Boost Software License 1.0), a new library, against "no new library". Decide before K4: allow Clipper2,
  or do the slice offsets another way.
- The plan's "feature node" does not exist: undo is whole-model snapshots (`History.kt`). Sky keeps the body's Sky params
  on the body (and in `.ss`) so a Sky step stays editable (see MAPPING.md).

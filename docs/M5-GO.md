# Milestone 5: owner answers and go-ahead (2026-10-19)

The plan in `docs/M5-PLAN.md` is approved. Answers:

- **D1 UI toolkit:** Yes, add Jetpack Compose now (put the entry in `docs/LICENSES.md` first). Report the APK size change.
- **D2 Where the editor lives:** debug-only "Editor" button. The release APK stays the web build with its license gate exactly as now. Run `scripts/verify_release_no_bypass.sh` at every step.
- **D3 Scope:** keep the list for M9. "A face of a body as sketch plane" should be the first M9 item.
- **D4 Units and snapping:** OK. Use mm only, 0.1 mm extrude snap, the grid from the web build, and a snap radius of about 24 dp.
- **D5 Bodies after extrude:** direct modelling, as in the web build. Do not make it parametric.
- **D6 Circle resolution:** your recommendation is approved (facet error under 0.01 mm, capped 32-256). Also report what the web build uses.
- **D7 Where the sketch lives:** in sscore (C++). Kotlin keeps only the ids and the selection.
- **D8 Golden corpus:** I have no extra sketches now. Add your cases.

Rules for every step:

1. Start with step 5.1 only.
2. After each step:
   - Build the debug APK into `dist/`.
   - Run all host tests and all checks.
   - Update `docs/PROGRESS.md`, then commit and push.
   - Then **stop and wait for my phone test** before starting the next step.
3. Give me the phone checks for each step as a short numbered list in simple English.
4. Do not change the engines or the M4b behaviour (Manifold first, CGAL fallback, cancel, memory guard).
5. If something in the web build is unclear or conflicts with the plan, ask me. Do not guess.

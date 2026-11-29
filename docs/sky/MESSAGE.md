You are taking over Sky mode for SolidSketch native. Sky mode is milestone M10 of the main native plan (CLAUDE.md). It is not a separate app and not a separate plan.

What Sky is: a "Sky mode on" switch that hides all SolidSketch menus and turns on handwritten-letter and finger-gesture tools. The tools act on ordinary SolidSketch bodies, in SolidSketch's own 3D view, axes, camera and orbit. Every Sky change is a step in SolidSketch's own history with the same undo and redo, and stays editable after Sky mode is turned off. Every effect is ported from the HTML prototype and rebuilt in C++ (`native/skycore`, JNI) with a thin Kotlin layer (`:sky`). It does not call existing SolidSketch features such as fillet or shell. No new libraries: Manifold (including CrossSection for 2D offsets), OpenCASCADE and CGAL are already in SolidSketch.

The package has:
- `plans/SolidSketch_Sky_mode_plan.md`: what to build, milestones K0 to K9, feature map of the 45 videos, risks, delivery rules.
- `plans/SolidSketch_Developer_mode_AI_plan.md`: a separate later plan (on-phone model that writes new tools). Not part of your work now; read it only for context.
- `HANDOFF.md`: where each feature lives in the HTML, the letters and recogniser, the numbers tuned by hand, the bugs already fixed and how, and the hooks the test scripts use. Read it before writing any code.
- `reference/sky/solidsketch-sky.html`: the prototype, the oracle. Search it; do not read it whole.
- `docs/sky/videos/01_box.mp4` … `45_move.mp4`: the reference video for each feature.
- `tools/sky-golden/`: the scripts that recorded the videos and the letter test. They are the start of the golden harness (see its README). Test tools only, never in the APK.

Base version: build Sky on top of the latest SolidSketch native version, the one that produced the latest APK you have. Before K0, find the exact commit or branch that built that APK (match its versionName/versionCode), start from there, build it once and check that your build behaves like that APK. Every Sky APK you deliver must be that version plus Sky, with nothing else changed or lost. If you cannot find the source that matches that APK, stop and tell the owner; do not rebuild SolidSketch from the APK itself.

Fit Sky into the existing SolidSketch native code. You build on the native repo you already have. The plan and HANDOFF.md were written without seeing that code, so the names in them (`:sky`, `native/skycore`, `SsSky`, "feature node", a `sky` field in `.ss`) are suggestions. Before K0, read CLAUDE.md and the existing code, and use what is already there:
- the existing document model, feature history, undo/redo and `.ss` load/save (Sky steps go into them, in the same format and style as the other features);
- the existing 3D viewport, camera, orbit, picking and axes (Sky adds overlays only, no viewport of its own);
- the existing JNI layout, C++ core, Manifold build (check that CrossSection is enabled) and module conventions;
- the existing AI assistant (for the agents that drive Sky).
Where the existing code already has a way of doing something, follow it, and write down in `docs/sky/` how each part of the plan maps onto the real code.

How to work:
1. Put `reference/`, `docs/sky/videos/` and `tools/sky-golden/` into the repo as they are. Never ship the HTML or the videos in the APK.
2. Target: the whole plan in one week, with parallel agents (one agent each, its own git worktree and branch):
   - Days 1 to 2, one agent: K0, K1, K2 in order. K2 fixes the shared engines (axis and frame, refinement, deformer framework, history node, undo, `.ss`). Later agents add on top of these engines and do not change their interfaces; if one must change, the K2 owner changes it and the others rebase.
   - Days 3 to 6, four agents at once: A = K3 then K5; B = K4 (the hardest); C = K6; D = K7 (with Move) then K8.
   - Day 7: merge the four branches, full test suite, then K9 on all 45 videos.
   - The owner tests on his phone about every two days and sends notes in one batch; do not wait for him between milestones. If K2 slips, say so at once: everything else waits on it.
   The milestones in order: K0 groundwork, K1 letters and touch, K2 Twist end to end, K3 the other deformers, K4 slicer effects (Round, Shell, Hole, Emboss), K5 body commands, K6 sketch commands, K7 contact (with Move, Delete, Lock, Group), K8 interaction tools (push to cut, hinge, bridge, follow path, section view), K9 acceptance on all 45 videos. When a milestone is delivered, go straight on to the next one without waiting. K2 is the first effect through the whole chain (axis, refinement, deformer, preview, history, undo, `.ss`), so get it fully right before K3 builds on it. If the owner reports a problem from his phone, fix it before going further.
3. For each milestone: list the HTML functions you port in `docs/sky/LIVE-FUNCTIONS.md`; add golden tests against the HTML (0.1 mm on columns) and property tests on the four non-column bodies; run the full test suite.
4. Emulator notes (GitHub Actions emulator):
   - Most Sky gestures use two fingers at once (one finger held as the anchor, the other writes; pinches; two-finger Neck). `adb shell input` sends one finger only. Replay gestures from Android instrumentation tests that inject multi-pointer MotionEvents, with the same point sequences as `tools/sky-golden` uses on the HTML. Build this replay helper in K1.
   - Record the emulator screen while the instrumentation test replays each video's gesture sequence, so the recording can be set beside the HTML video.
   - The CI emulator has no real GPU, so its recordings prove the result, not the speed or the touch feel. Frame rate and feel are checked on the owner's phone (Snapdragon 8 Elite Gen 5) and listed under NOT VERIFIED until then.
5. Deliver each milestone in one message: the APK as a file, an emulator recording of each feature's gesture beside the matching frame of its HTML video, and a short note. List everything not checked on a real device under NOT VERIFIED.
6. A milestone gets a ✓ in `docs/sky/PROGRESS.md` only after the owner says OK from his phone.

Decisions already made by the owner (do not reopen them): one body type; effects rebuilt, not mapped; per-vertex deformers along the body axis; section effects (Round, Shell, Emboss) by slicing the body along its axis; axis = Extrude direction, else the longest extent, and Z then A moves it to the next direction; Move (M then V): a drag parallel to an axis moves along it, the up axis lifts in 0.01 steps, any other drag moves freely on the level plane; the on-phone assistant (Gemma 4B) can drive Sky's existing commands through one or several agents.

The prototype's up axis is y; in SolidSketch it is Z.

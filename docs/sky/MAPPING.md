# Sky (M10): how the plan maps onto the real SolidSketch native code

Base: commit `21137a8` on `ai-npu` (code of `63d1e52`, the build of `dist/solidsketch-ai0c-2026-11-25.apk`, the owner's
latest APK, confirmed 2026-11-29). versionName/versionCode are 25 on every branch, so the APK was matched by its name in
`docs/PROGRESS.md`, not by version. Sky branches start from this commit.

| Plan name | Real code | Decision |
| --- | --- | --- |
| `:sky` Kotlin module | The native editor lives in the **debug** source set of `:app` (`app/src/debug/java/com/solidsketchapp/app`, `EditorActivity.kt`, Compose + one `GLSurfaceView`). Release is still the WebView + licence gate. | Sky goes in `app/src/debug/java/.../sky/` (package `com.solidsketchapp.app.sky`), not a new Gradle module, the same way `ai/` was added. |
| `native/skycore`, JNI `SsSky` | C++ core is `sscore/` (static lib, C API in `sscore/include/sscore.h`), JNI glue in `app/src/main/cpp/sscore_*_jni.cpp`, Kotlin wrappers `SsNative`, `SsMove`, `SsFaces`, ... | `sscore/src/sky.cpp` (+ `sky_tests.inc`, flat: the host test build globs `sscore/src/*.cpp`) + `sscore/include/sscore_sky.h`, JNI `app/src/main/cpp/sscore_sky_jni.cpp`, Kotlin `SsSky.kt`. Host tests in `sscore/src/tests.cpp` style (`scripts/host_tests.sh`). |
| Feature node / feature history | There is **no feature tree**. Bodies are meshes (`Extruder.Body`: id, name, colour, mesh handle). `History.kt` is snapshot undo (web v27 `record` / `undo` / `redo`): before a command, the whole model is captured. | A Sky effect = one `History.record("Sky: Twist")` step that replaces the body mesh, exactly like Bend (6.6h) and the AI tools. To keep it **editable**, the body carries its Sky stack (base mesh + list of Sky params); the result is re-evaluated from the base mesh when a param changes. |
| `sky` field in `.ss` | `SsDoc.kt` reads/writes `.ss` (gzipped JSON, web v27 format); unknown fields are kept (`extraOf`). | Each body entry gets an optional `sky` object (params list); the web build ignores it and keeps it. |
| Viewport, camera, orbit, axes, picking | `EditorRenderer.kt` (grid, world axes X red / Y green / Z up), camera in `EditorActivity`, picking via `SsFaces`. | Sky adds overlays only (a Compose `Canvas` above the GL view) and routes touches while Sky is on. Up axis Z (prototype y → native Z). |
| Manifold CrossSection | `sscore/CMakeLists.txt` line 18: built **without** CrossSection / Clipper2. | Needs Clipper2 (Boost Software License 1.0) — a new library. Owner decides before K4 (see PROGRESS). |
| AI assistant (agents) | `ai/` (Gemma 4 E2B, `AiTool`, AgentLoop on branch head `e223cb4`; at the base only `createBox`). | Sky commands become `AiTool`s later; not in K0-K2. |
| Emulator replay | `EmulatorHooks.kt` + `scripts/emulator_check.sh` (SSTEST commands, GitHub Actions `emulator.yml`). | K1 adds multi-pointer `MotionEvent` replay as test commands / instrumentation. |

## K2 decisions (how the shared engines were built)

- **Axis and frame** (`sscore_sky_frame`): axis = the body's longest extent along X, Y or Z (Z first on a tie), or the
  given one (Extrude direction / Z then A, K6). Origin = the bottom end at the middle across; u / v as in the HTML's
  straight column (prototype y up -> native Z up: proto (x, y, z) = native (x, -z, y)).
- **Refinement = slicing**, not edge bisection: planes across the axis every 1/64 of the length (or finer: the slice
  spacing comes from the stack, so a straight edge stays within 0.01 mm of the deformed surface) and at the
  deformers' kinks (a twist's start). Bisection left slivers that crossed each other after a 60 degree twist on a
  filleted body; slicing has none and gives about 5x fewer triangles (vase: 163k -> 33k).
- **Deformer stack**: one op list per body ([code, args...]); K3 adds codes in the HTML order without changing the API.
- **History**: a Sky gesture = one `History.record("Sky: Twist")` step; the body is replaced (as Bend 6.6h).
- **Editable**: `skyOf` maps a body mesh to its `SkyState` (base body + parameters); a new twist on that body continues
  from its total (HTML twTotal), the body is always rebuilt from the base. In `.ss`: body field `sky` = {version, axis,
  ops, base {vp, tv}}; the web build keeps it as an unknown field.
- **Live preview**: on the CPU (the refined base deformed on each move, no closed-solid check), not in a vertex shader;
  the final body is computed once on release and checked by Manifold. Frame rate on big bodies: NOT VERIFIED (K9).

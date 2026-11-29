# Sky (M10): how the plan maps onto the real SolidSketch native code

Status: **for the owner's approval (2026-11-29). K2 waits for it.** K0 and K1 are built against it.
Base: commit `21137a8` on `ai-npu` (the code of `dist/solidsketch-ai0c-2026-11-25.apk`, the owner's latest APK; versionName
and versionCode are 25 on every branch, so the APK was matched by name). Sky is on `claude/new-session-d5qosj`.

## 1. Where things are

| Plan name | Real code | Sky part |
| --- | --- | --- |
| `:sky` | The native Editor is the **debug** source set of `:app` (`EditorActivity.kt`, Compose + one `GLSurfaceView`); release is still the WebView + licence gate. | Package `com.solidsketchapp.app.sky` (`app/src/debug/java/.../sky/`), new files only. |
| `native/skycore`, `SsSky` | `sscore/` (C++17 static lib, C API `sscore.h`), JNI `app/src/main/cpp/sscore_*_jni.cpp`. | CMake target **`skycore`** (`sscore/src/sky*.cpp`, C API `sscore/include/sscore_sky.h`), linked by `sscore`; JNI `sscore_sky_jni.cpp`; Kotlin `sky/SsSky.kt`. Host tests `sscore/src/sky_tests.inc`. |
| Manifold + CrossSection | Was built without CrossSection. | Fix 2 (done): CMake target **`clipper2`** (Boost Software License 1.0, the commit Manifold 3.5.4 pins), Manifold's CrossSection on it, `skycore` on both: one Clipper2 in the APK (+86 KB compressed, `CLIPPER2-SIZE.md`). |
| OpenCASCADE | Built per checkout. | Fix 3 (done): one prefix `$SS_OCC_PREFIX/V7_9_3-ndk30/<abi>` (default `~/.cache/solidsketch/occt`) with a lock; dev arm64 only, emulator CI x86_64 only, cached by version + ABI; no agent builds OCC. |
| History | `History.kt`: snapshot undo (web v27 record / undo / redo): each step keeps the list of `Extruder.Body` records; meshes are ref-counted handles (`SsNative.retain` / `free`). | Unchanged mechanism (section 3). |
| `.ss` | `SsDoc.kt` (gzipped JSON, web v27 format); unknown body fields are kept and written back. | Optional body field `sky` (section 5). |
| Viewport, camera, picking | `EditorRenderer.kt`, camera in `EditorActivity`, picking `pickAt` / `SsFaces`. | Overlays only (Compose canvas); pick mapping (section 4). |
| AI assistant | `ai/` (Gemma 4 E2B, `AiTool`). | Sky commands become `AiTool`s after K2 (each tool = one Sky step). |
| Emulator | `EmulatorHooks` + `scripts/emulator_check.sh` + `emulator.yml`. | Multi-finger replay (`sky replay`, JSON traces from `tools/sky-golden`), plan words `k0`, `k1`, ... |

**Hook points in existing code (Fix 4: minimal):** (a) the Editor switch (menu item, `Screen()` hides the UI, touch goes
to Sky first); (b) JNI registration (`CMakeLists.txt` lists `sscore_sky_jni.cpp`, `sscore` links `skycore`);
(c) history push (`step("Sky: …")` + `replaceBody`); (d) the body record (section 2) and its three uses below
(`replaceBody`, the command input, `.ss`). Everything else lives in `sky/` and `sscore/src/sky*.cpp`. In K0/K1 some Sky glue
still sits in `EditorActivity` (touch routing, test commands): it moves to `sky/SkyController.kt` behind one small
host interface before K2.

## 2. The Sky layer: no bake (owner, 2026-11-29)

A body = **base mesh + Sky layer**. `Extruder.Body` gets optional fields, shared (not copied) by every record of that body:

```
class Body(..., val mesh: Long /* what is shown: base + skyOps */, ...,
           val base: Long = mesh /* the body before Sky; == mesh when it has no Sky ops */,
           val sky: List<SkyOp> = emptyList(),
           val extrudeDir: DoubleArray? = null /* section 6 */)
```

- **skyOps** hold single-body effects only: the deformers (Twist, Spin, Bulge/Bend, Neck, Bend from a point, Taper,
  Stretch, Wave) and the slicer effects (Round, Shell, Emboss, Hole). Each op: `type`, `params`, `axis` (frame), `region`
  (the part of the axis or the face it acts on).
- **Two-body actions** (push to cut, hinge, bridge, group, move, delete) are normal edits on the base, not skyOps.
- **Evaluation:** shown mesh = `skycore_eval(base, ops)`: refine the base by slicing (once for the whole stack: the
  finest spacing and all kinks of the ops), then the ops in order; deformers move vertices, slicer ops rebuild the
  slices. **Sky is always evaluated last.**
- **Normal SolidSketch edits** (fillet, chamfer, shell, booleans, face move, bend, draft, …) take **the base** as their
  input and give a new base; the ops are then re-applied. One place does this: the command input becomes
  `inputMesh(b) = b.base`, and `replaceBody(old, nb)` re-applies `old.sky` to `nb` (and carries `extrudeDir`). Commands
  that already end in `replaceBody` need no other change; the ones that build bodies another way are listed while
  porting (K2) and each gets the same two lines.
- **Editable forever:** a Sky gesture on a body that already has that op edits it (Twist continues from its total, as
  the HTML's twTotal); any op's parameters can be changed later, also after normal edits that came after it, and the
  body is rebuilt from base + ops.
- **Rigid edits** (Move / Rotate / Mirror of a Sky body) move the base and transform each op's stored axis the same way.
- **Re-apply time:** measured in K2 on a 50,000-triangle body (refine + ops + closed-solid check), reported with K2. If it
  is too slow for the UI thread it runs on the existing worker with the busy pill, like Fillet.

### The four interfaces K2 freezes (Fix 4)
1. **Axis and frame** `sscore_sky_frame(mesh, axis, out[13])`: origin (bottom end, middle across), t, u, v, length.
2. **Refinement** `sscore_sky_refine(mesh, frame, frac, kinks[], n)`: slicing across the axis; shared cut points (the
   body stays closed); `sscore_sky_frac` / `_kinks` give the spacing and kinks a stack needs (sagitta 0.01 mm).
3. **Deformer framework** `deform(frame, op, vertex)` inside `skycore`: per vertex by its place s along the axis and
   (a, b) across, in the HTML order (scale, twist, wave, bend and offsets, spin); new deformers = new op codes.
4. **SkyOp** (C and Kotlin):
   ```
   struct sky_op { int type; double axis[13]; double region[4]; double p[8]; };   // params by type, documented per op
   ss_mesh *skycore_eval(const ss_mesh *base, const sky_op *ops, int n, int live, double tol);
   ```
   Kotlin `data class SkyOp(type, axis: DoubleArray, region: DoubleArray, p: DoubleArray)` with `json()` / `of(json)`.

## 3. History (undo / redo)

- One Sky step = **one snapshot** in the existing `History` (`step("Sky: Twist")` before, `replaceBody` after). Undo / redo
  stay exactly as they are.
- **Sharing:** a snapshot keeps `Body` records; a record holds handles to `mesh` and `base` (ref-counted). A Sky step makes
  one new `mesh`; the `base` handle is the same object in every snapshot until a normal edit changes it, and a normal
  edit makes a new base and a new mesh, nothing else. No snapshot copies a mesh. Memory per Sky step = one shown mesh.
- The history's existing memory cap (`maxBytes`) counts the shown meshes; a base held by several steps is counted once.
- Test (K2): 20 mixed Sky and normal steps undone and redone; an early Sky op changed after a later fillet; save, reload,
  compare meshes.

## 4. Picking on a body with Sky ops

The user taps the **shown** mesh; edits run on the **base**, so a pick is mapped:
- **Deformers (per vertex):** the shown mesh is the refined base with moved vertices: same triangles, same indices. A hit
  (triangle k, barycentric w) is the same (k, w) on the refined base; refinement keeps each piece's parent triangle, so
  the hit maps to the base triangle and point exactly. Faces (SsFaces surfaces) and edge chains are read on the base.
- **Slicer ops (Round, Shell, Emboss, Hole):** the slices are rebuilt, so no index carries over: the hit point is mapped
  through the deformers before the slicer op (if any) and then to the **nearest point on the base** (and its face).
- **Cases that cannot be mapped cleanly (owner to decide):**
  1. A face that exists only in the Sky result: Shell's inner walls, Emboss lettering, Hole walls. The nearest point gives
     an outer base face, which is not what was tapped. Proposal: such faces cannot be picked for normal edits; a tap there
     flashes "Edit this with Sky (or remove the op)".
  2. Sketch on a face of a deformed body: the shown face is not flat. Proposal: the sketch goes on the mapped base face
     (flat), and its Extrude / cut is then deformed with the body.
  3. Two-body actions where the target has Sky ops (push to cut into a twisted body, a boolean with a Sky body as the
     target): the tool is in shown space, the edit is on the base. Proposal: map the tool into base space by the inverse
     of the deformers (exists for Twist, Spin, Taper, Stretch, Wave, Neck; Bend numerically); slicer ops have no inverse,
     the tool is used as it is (a hole through a shelled body then gets its walls from Shell, which is usually wanted).
  4. Measure (D) and dimensions on a Sky body: measured on the shown mesh (what the user sees); not mapped.

## 5. `.ss`

Body entry, only for bodies with Sky ops: `"sky": { "v": 1, "baseMesh": { "vp": [...], "tv": [...] }, "ops": [ { "type":
"twist", "axis": [13 numbers], "region": [...], "p": [...] } ] }`. The body's own `vp` / `tv` stay the shown mesh, so the
web build and old app versions open the file as a plain body and keep the unknown field. Old files load unchanged. A
body without ops writes no `sky` (and drops one it had). Unknown op types (a newer app) are kept and skipped, with a flash.

## 6. Axis rule (owner item 2)

**Checked: a body does not keep its Extrude direction** (`Extruder.Body` holds id, name, colour, mesh only). Change: the
Extrude command sets `extrudeDir` (the sketch plane's normal, signed by the extrude direction) on the bodies it makes;
`replaceBody` and `withHidden` / `withColor` carry it; `.ss` writes it in the body entry (`"extrudeDir": [x, y, z]`,
unknown to the web build, kept). Axis = `extrudeDir` if present, else the longest extent (X, Y or Z; Z first on a tie).
Z then A moves it to the next direction (x -> y -> z -> x) and is stored on the op.

## 7. Prototype -> native conventions

Prototype y up = native Z up: proto (x, y, z) -> native (x, -z, y). Golden tests: 1 prototype unit = 10 mm, columns within
0.1 mm. The HTML is the oracle (`tools/sky-golden`, Playwright on the shipped Chromium).

## 8. What is built (K0, K1) and what waits (K2)

- K0: switch, triad, `skycore` + JNI, Fix 2 (Clipper2 + CrossSection; tests: square +-1 mm, holed shape, sharp corners,
  thin wall), Fix 3 (OCC prefix). Emulator run k0: 15/15 (the 11 ai0c checks as before + Sky on / orbit / off).
- K1: recogniser (native = HTML on 720 cases, 26 letters 20/20), touch layer, two-letter rules, keyboard; emulator: the
  prototype's own two-finger sequences read right (11 letters in a row incl. P then L, M then V; 14 single traces).
- K2 engine (frame, slicing refinement, Twist, golden: 964 HTML corners within 0.010 mm, four property bodies) is in the
  repo; its app glue was written for a bake design and is redone on this design after approval. The emulator Twist steps
  of run k2 failed (the gesture did not start): looked at in K2.

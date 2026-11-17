# Milestone 8 plan: OpenCASCADE (fillet, chamfer, shell, STEP export)

**Status 2026-11-15: PLAN ONLY. No code until the owner approves.** Sizes below are estimates; step 8.0 measures them and
reports before anything is added to the app (CLAUDE.md: "only after reporting the APK size cost").

## 1. Goal and scope
Add a B-rep kernel (OpenCASCADE, OCCT) to the native app for the four things Manifold and CGAL cannot do:
**fillet, chamfer, shell, STEP export.** Everything else stays as it is: Manifold first for booleans, CGAL fallback
(`docs/m4-phone-decision.md`). OCCT is a separate engine behind the same C API style as `sscore`; its results come back as
the same closed triangle meshes every body already is, so selection, undo, autosave, .ss save/open and STL export keep
working unchanged.
Out of scope for M8 (stay in M9): Offset Face, Pattern, Split, Rotate axis, DXF, STEP **import** (listed in FEATURES.md as
"new in native"; export only is what the owner asked for; import is a cheap add-on after 8.5 if wanted).
Reference numbers from web v27 (`docs/V27-ADDITIONS.md`): meshing `BRepMesh_IncrementalMesh` angular deflection 0.03,
phone budget 150,000 triangles. Web features to match (`docs/FEATURES.md`): Fillet / Chamfer (Auto, Conic, Round / Sharp /
Smooth), Shell (web: exact only on convex bodies; native should do better).

## 2. APK size: before and after (estimate)
| | Now (m7.5 debug APK, measured) | After M8 (estimate, to be measured in 8.0) |
|---|---|---|
| APK, both ABIs (arm64-v8a + x86_64) | 40.6 MB | about 50 to 58 MB (+10 to +18) |
| of which one ABI's native libs | `libsscore_jni.so` 6.4 MB (arm64) + `libc++_shared.so` 1.4 MB | + OCCT .so about 10 to 14 MB per ABI uncompressed, about 4 to 6 MB compressed in the APK; STEP adds about 3 to 5 MB uncompressed |
| rest (assets `index.html` 15.3 MB, dex 22.7 MB) | unchanged | unchanged |
| Play download for one phone (AAB splits by ABI, arm64 only) | not measured | about +5 to +8 MB over today's arm64 split |
How I keep it small: build only the toolkits needed (TKernel, TKMath, TKG2d, TKG3d, TKGeomBase, TKBRep, TKGeomAlgo,
TKTopAlgo, TKPrim, TKBO, TKBool, TKFillet, TKOffset, TKShHealing, TKMesh, TKXSBase, TKDESTEP); no visualization,
no draw, no OCAF, no FreeType, no TBB, no RapidJSON; `-Os`, `-ffunction-sections`, `--gc-sections`, `strip`, LTO if it
helps. The debug APK carries both ABIs (the owner's phone is arm64; x86_64 is only for the emulator): an arm64-only debug
APK for phone tests is an option if the size matters (decision Q3).
**Step 8.0 deliverable:** `docs/M8-SIZE.md` with the real numbers per toolkit and per ABI, before any app code uses OCCT.

## 3. License: LGPL and how we link (owner decides; this is not legal advice)
OCCT is LGPL-2.1 with the OCCT exception (`docs/LICENSES.md`, row "OpenCASCADE", already says "dynamic linking required").
What we do to comply, from the rules already in `docs/LICENSES.md`:
1. **Dynamic linking only.** OCCT is built as shared libraries (`libTK*.so`), shipped as separate files in
   `lib/<abi>/`, and `libsscore_jni.so` links to them (`DT_NEEDED`). Nothing from OCCT is compiled into our own library.
   `packaging { jniLibs { useLegacyPackaging = true } }` keeps them as real extractable files.
2. **No blocking of replacement:** R8 / ProGuard never touches `.so` files; the OCCT .so files keep their names; the build
   script is in the repo.
3. **Source offer:** `scripts/build_occt.sh` pins the OCCT version by git tag and sha256 and builds it with unchanged
   sources (we apply no patch; if one is ever needed it is kept as a `.patch` file in the repo and published).
4. **Licenses screen** (milestone 10): lists OCCT, the license text, the version and where the source is.
5. Add the exact version, URL, hash and these steps to `docs/LICENSES.md` at step 8.0.
Open item that stays open: the CGAL GPL-3 question (CGAL is now only the fallback). OCCT does not make it worse or better;
if the owner removes CGAL, the only GPL left in the web build is LibreDWG (milestone 9).

## 4. Biggest design question: our bodies are triangle meshes, OCCT needs B-rep
Fillet, chamfer and shell work on exact faces and edges (planes, cylinders, spheres, B-splines). Our bodies are Manifold
triangle meshes with face groups (`SsFaces`). Plan:
- **Primary route: recover a B-rep from the mesh.** Group triangles into faces by the same coplanar and curvature rules the
  face picker already uses; planes become planar faces; cylinders and spheres are recognised by fitting (axis, radius) when
  the facets share them; edges come from shared face boundaries; sew with `BRepBuilderAPI_Sewing`, make a solid, check with
  `BRepCheck_Analyzer`. Result of a fillet / chamfer / shell is meshed back and re-enters through the existing
  `ss_mesh_decode` + clean path (7.1).
- **Fallback if recovery is not good enough on curved bodies:** keep the exact `TopoDS_Shape` next to the mesh for bodies
  made by extrude / revolve (circles exact, not 32 or 96 sides) and drop it after any Manifold boolean or move, with a
  clear "this body is mesh only" message. This costs more (serialising the shape in .ss, undo) and would be a separate
  decision.
- **Go / no-go gate (step 8.1):** a spike on the golden corpus and the crankshaft parts. If recovery fails on cylinders,
  we stop and ask the owner before 8.2.

## 5. Steps, in order (each: build, host test, debug APK `dist/solidsketch-m8.<step>-<date>.apk`, owner's phone test, PROGRESS, commit, push)
| Step | Build | Host / unit tests (native, table of results to the owner) | Owner tests on the phone |
|---|---|---|---|
| **8.0 OCCT for Android + size report** | `scripts/build_occt.sh` (download to `.part`, sha256, build in a temp dir, `.done` last), cross-build for arm64-v8a and x86_64 with NDK 30; `libsscore_jni` links to them; JNI hello: `ss_occt_version()`; `docs/M8-SIZE.md`, `docs/LICENSES.md` updated | host build of the same toolkits; hello returns the version; `verify_release_no_bypass.sh` still OK | open the app, the self-test dialog shows "OCCT <version> OK"; **owner approves the APK size** before 8.1 |
| **8.1 Mesh to B-rep spike (gate)** | `ss_brep_from_mesh` (planar + cylinder + sphere recognition, sewing, solid check), `ss_brep_to_mesh` (angular 0.03, linear deflection by body size, 150,000-triangle budget, vertices welded so the mesh is closed) | corpus in `tests/models/`: box, box with a hole, cylinder, sphere, plate with 6 holes, the lifted-hole body (38,920 triangles), bent and twisted bodies, a crankshaft part. Pass: closed solid, volume within 0.1 % after the round trip, face count equal | none (no user-visible feature); report the table and the go / no-go |
| **8.2 Fillet** | body panel chip "Fillet": pick edges (tap, or Auto: all edges of the selected face, or all sharp edges), radius field + Round / Sharp / Smooth, preview on the body, Apply = one undo step "Fillet", Cancel; `BRepFilletAPI_MakeFillet`; on OCCT failure: "Fillet failed: radius too large for this edge" and the model unchanged; runs on a worker with a time limit | box edge R: volume = V - (1 - pi/4) R^2 L within 1e-6; all 12 edges; cylinder rim; variable shape check (Smooth); R too big refused; result closed, no flipped normals; crankshaft step "Fillet R2.5 on 18 edges" | fillet one edge, four edges, Auto on a face; R too large gives the message; Undo / Redo; save, close, open: the filleted body is there |
| **8.3 Chamfer** | same panel with a Chamfer chip: distance (and the web's Conic option if the video uses it); `BRepFilletAPI_MakeChamfer` | box edge d: volume = V - d^2 / 2 * L; asymmetric distances; chamfer on a curved edge; refusals as 8.2; crankshaft "Chamfer 1 mm" | chamfer one edge and all edges of a face; Undo |
| **8.4 Shell** | body panel chip "Shell": thickness, pick the faces to open (none = hollow closed), inward / outward; `BRepOffsetAPI_MakeThickSolid`; web only does convex bodies, native should also do the L-shaped and bodies with holes (tested), refusing with a message when OCCT cannot | box shelled with one open face: volume = outer - inner analytic; cylinder; L-shaped body; body with a hole; thickness too large refused (self-intersection); two open faces; closed-solid check | shell a box with the top open; shell the plate with holes; a too-thick value gives the message |
| **8.5 STEP export** | menu "Export STEP…": all visible bodies (hidden ones as in STL export: owner's choice, Q6), each body one solid, millimetres, `STEPControl_Writer` AP214 or AP242, saved through Android's picker like the STL zip (worker, toast like the web's "Saved … (STEP)"), "Nothing to export yet" when empty | write, read back with `STEPControl_Reader` in the host test: solid count, volume within 0.1 %, bounding box; a filleted and a shelled body; file starts with `ISO-10303-21` | export the plate and the filleted part; open the .step in FreeCAD / any viewer on the PC; dimensions in mm |
| **8.6 Parity check + test session** | `docs/M8-PARITY.md` against FEATURES.md rows (Fillet / Chamfer styles, Shell, STEP); gaps ranked | full host and JVM suites, release check, APK size re-measured | one session: the crankshaft's fillet and chamfer steps, a shelled housing, STEP export of both |

## 6. Cross-cutting rules
- **Threading and limits:** every OCCT call runs on a worker with a time limit (default 20 s, to tune on the phone) and can
  be cancelled (`Message_ProgressIndicator`); on timeout or failure: clear message, the model unchanged (same rule as the
  boolean fallback). Memory estimate before meshing (the 150,000-triangle budget).
- **Engine log:** the engine of each result logged in debug builds only (as for booleans).
- **Release builds:** the debug-only license bypass rule is untouched; `scripts/verify_release_no_bypass.sh` runs before
  every APK.
- **Tests:** one native test per feature with the golden corpus in `tests/models/` and a results table sent to the owner
  after each step (CLAUDE.md working rule).

## 7. Risks
| # | Risk | Effect | Mitigation |
|---|---|---|---|
| 1 | Mesh to B-rep recovery fails on curved or heavily faceted bodies (lifted holes, bent / twisted bodies: those are not true cylinders) | fillet / chamfer / shell unavailable on such bodies | the 8.1 gate; planar bodies and recognised cylinders first; "mesh-only body" message; the keep-the-shape fallback (section 4) |
| 2 | APK grows more than estimated | download size, owner's budget | measured in 8.0 before use; arm64-only builds for the phone; strip and `-Os`; owner decides |
| 3 | OCCT cross build for NDK 30 / CMake 4.1 needs patches or fails | schedule | pin a release known to build with Clang; try 3 honest attempts, then stop and report (CLAUDE.md); the host build proves the code first |
| 4 | Network: the OCCT source is a large download and the cloud proxy may block the host | cannot build in the cloud session | script is rerunnable and resumable; tell the owner which host is needed, or build on the PC |
| 5 | Fillet / shell fail on hard cases (radius near the face size, tangent faces, thin walls) | user sees failures | refuse early with specific messages, never change the model; tests include the failing cases |
| 6 | OCCT result meshed to 150,000 triangles is slow or heavy on a mid-range phone | lag, out of memory | budget, worker, time limit, progress; measure on the owner's phone with the debug overlay (M9) |
| 7 | Meshed OCCT result is not watertight (seams) and Manifold refuses it | operation fails after OCCT succeeded | weld by tolerance, reuse the 7.1 clean path, test closedness on every corpus case |
| 8 | LGPL compliance mistake (static link by accident, missing source offer) | legal | dynamic only, check `DT_NEEDED` in a test, section 3 checklist at the release check (M10); owner decides, not me |
| 9 | STEP export of bodies recovered from a mesh is a faceted solid, not true curves (cylinders as planar facets if recognition fails) | STEP opens but is heavy / not editable in CAD | recognition from 8.1 gives true cylinders where possible; say it plainly in the toast / docs |

## 8. Questions for the owner (my recommendation first)
1. Approve the plan and the order 8.0 to 8.6? (recommended: yes, with the 8.1 gate)
2. Mesh to B-rep recovery as the primary route, the keep-the-shape fallback only if 8.1 fails? (recommended: yes)
3. Phone test APKs arm64-only to save size (x86_64 only for the emulator)? (recommended: yes, the size report shows both)
4. Time limit per OCCT operation 20 s to start? (recommended: yes, tune after your phone tests)
5. STEP AP214 or AP242? (recommended: AP214, the widest support)
6. STEP export: include hidden bodies like the STL export, or visible only? (recommended: visible only, hidden are hidden for a reason; the STL zip stays as it is)
7. STEP import after 8.5 as a small extra step (it is in FEATURES.md "new in native")? (recommended: yes, later, after the owner's check of 8.5)
8. Web options Conic / Smooth / Sharp: all in 8.2 / 8.3, or Round only first? (recommended: Round first, the others in the same step only if OCCT makes them cheap)

No code is written until the owner answers these and says go.


---

# Step 8.2 (Fillet / Chamfer): the interface must be the web build's, as it is (owner, 2026-11-16)

**Status: a mockup is drawn and waits for the owner's approval. No interface code is written until then.**
The first 8.2 build (`dist/solidsketch-m8.2-2026-11-16-arm64.apk`: a radius field with "Round edge" / "All edges") was my own simplified design and was made
before this specification arrived. **It does not follow it and is superseded**: do not use it as the reference; its interface is replaced when the owner approves the
mockup. (Its native core, `ss_mesh_fillet` on OCCT with 6 host tests, stays as a starting point; see the engine decision below.)
Mockup: `docs/m8-fillet-mockup.html` (and the picture `docs/m8-fillet-mockup.png`). Source of truth: the owner's web-build video (69 s) and
`reference/solidsketch_v27.html` (panel 12083 to 12108; handles and labels 9516 to 9750; hint texts 11766 to 11768; Apply toast 12106; engine 5640 to 5750 and 6902).

## What the web build does (read from the video and the code)
1. **Selection.** Tapping an edge of the selected body starts the session (`startFil`); more edges, or a face (all its edges), are added by tapping; tapping an edge
   again takes it out; tapping empty space or Apply finishes. Colours: the body turns light blue (#3fc9ff) while a session runs, the selected edge is drawn as a
   light-blue ribbon (#36c9f2, hover #8fdcf5).
2. **Bottom panel** (the web `#panel`, light theme: white 92 %, radius 16, padding 12 / 14), top to bottom: the fold handle "Less ▴"; row 1: the status
   "1 edge · ~6.75 mm" (count and total length), chips **Deselect all** and **Options ⚙ / Options ⌃**; row 2: chips **Auto · Fillet · Chamfer** (+ the note "curved stroke =
   fillet · straight = chamfer" in Auto); the slider **Radius** (0 to max(2, the body's diagonal), step 0.05, its value at the right; for a chamfer "Distance" or "Distance 1");
   when Options is open: chips **Circular · Conic** + the note "or drag the small handle on the arc", and, for Conic, the slider **Shape (rho)** 0.05 to 0.95 step 0.01
   (a Chamfer shows **Equal distance · Two distances · Distance + angle** and the sliders Distance 2 / Angle ° 5 to 85); last row: **Apply** (blue) and **Cancel**.
   A warning line "Adjoining edge not blended: the fillet runs into a neighbouring edge that is not selected." appears when it applies.
3. **On the body** (`FLX`): the blue double arrow (#2f6fed) across the edge, dragged to set the size with a live preview; the label **R0.35 mm** (monospace pill with a blue border,
   dotted underline when it can be tapped; "R" only for a fillet) which opens the number pad; the type pill **Fillet ⌄** / **Auto · Fillet ⌄** / **Chamfer ⌄** (grey border) above
   the arrow, tapped to change the type; the gear button (28 px, round); for a Conic or while dragging it, the small white handle on a dashed arc with its value pill (e.g. **0.886**).
   A chamfer with two distances has a second arrow and label.
4. **Hints** (the pill above the panel): at rest "1 edge · drag the arrow · tap edges or faces to add · tap empty space to finish" (Auto: "... drag the arrow (curve it for a fillet,
   keep it straight for a chamfer) ..."); while dragging "R0.35 mm · release to set" (Auto adds " · Auto: curved stroke → fillet"); while dragging the shape handle "Shape 0.886 · lower is
   flatter, higher is sharper · tap the handle for a circular fillet".
5. **Number pad** (tap the value): the label RADIUS (DISTANCE for a chamfer) and the value in mm, keys 7 8 9 ± / 4 5 6 / 1 2 3 / . 0 C and the tall green ✓.
6. **Apply**: "Set a size first: drag the arrow or type a value" if nothing is set; otherwise one undo step, the toast **Filleted** (or **Chamfered**; "Applied · adjoining edge not blended."
   with the warning), and the body stays selected. **Cancel** drops the session and restores the body. **Fit all** (top, centre) is a separate web button, shown only when the model has
   become a speck or is out of view; it is not part of the fillet panel.
7. The preferences (type, chamfer mode, shape, distance 2, angle, rho, Options open) are remembered for the next session (`filPrefs`).

## Where the owner's description and the video differ (to confirm)
- The number next to the dashed arc (0.886, 0.757) is the **Shape (rho)** value, not "the maximum radius allowed": the hint says "Shape 0.886 · lower is flatter...", the slider
  "Shape (rho)" shows 0.76 and the label appears only in Conic. There is no maximum-radius figure on the edge. The panel keeps the web's limit for the slider (bounding-box diagonal).
- The toast after Apply is only "Filleted", and the body stays selected: as the owner says.
- "Fit all" is not in the video's fillet screens (the web shows it only when the view is lost).

## Engine decision needed (this is the one thing that cannot match the web with OCCT alone)
The web build does **not** use OpenCASCADE for Fillet / Chamfer. `filletTools` (JS, lines 5640 to 5750) builds a cutter / filler solid by sweeping a 2-D profile along the edge chain
(rolling ball: both faces offset by r, the first crossing is the centre; the circular arc between the feet, or for **Conic** a rational quadratic through the two feet with its shoulder where the
tangents meet and weight w = rho / (1 - rho)), and `filletEdges` (6902) adds / subtracts it with Manifold. Chamfers are the straight profile (equal, two distances, distance + angle).
- **OCCT cannot make the Conic shape (rho)**: `BRepFilletAPI_MakeFillet` has the shapes Rational (a true circle), QuasiAngular and Polynomial (`ChFi3d_FilletShape`) and a variable radius law, but
  no conic with a flatness parameter. `BRepFilletAPI_MakeChamfer` does have equal, two distances and distance + angle. So with OCCT the Circular fillet and the Chamfer match the web, the Conic
  does not, and the look of the results (cross sections, how an adjoining edge is handled, the "not blended" warning) is OCCT's, not the web's.
- Options:
  1. **Port the web's algorithm to C++ (mesh + Manifold, our sscore already has Manifold)** for Fillet and Chamfer, Circular and Conic: the result is the same shape as the web's, the live preview is
     the real operation (the web previews with the same code at a coarser step: 8 degrees live, 4 at Apply), no B-rep recovery is needed (works on every body, including ones with faceted faces), and
     it is fast. OCCT stays for Shell and STEP. **My recommendation**, because the owner's rule is the web's behaviour and files opening the same in both apps.
  2. Hybrid: OCCT for Circular and Chamfer, the port only for Conic: two different looks for one panel; not recommended.
  3. OCCT only, Conic left out (a deviation from the web the owner has to accept).
- The owner's rule "a rough mesh while dragging, OCCT only at Apply (20 s limit)" holds for options 2 and 3; with option 1 the preview and the Apply are the same code at different step sizes, and
  Apply keeps the 20 s limit.

## Build order once the mockup and the engine are approved
8.2a the native fillet / chamfer tools (the port or OCCT), host tests against analytic volumes and against the web's results on the crankshaft's R2.5 and chamfer 1 mm; 8.2b the session, selection,
handles, labels, the panel, the number pad and the hints exactly as above (Compose + the GL overlay, debug editor); 8.2c screenshots of the APK next to the web's, with the differences listed; then the owner's phone test.


## Owner's decision (2026-11-16): option 1 (the web's algorithm in C++ on Manifold); answers to the open questions
- **Engine:** Fillet and Chamfer are a C++ port of the web's `filletTools` / `filletEdges` (profile sweep along the edge chain, Circular rolling ball, Conic rational quadratic with weight
  rho / (1 - rho), chamfer equal / two distances / distance + angle) on Manifold. **OCCT is no longer used for Fillet or Chamfer.** The first 8.2 APK and its `ss_mesh_fillet` (OCCT) are superseded and are not built on.
- **Is the web's Shell mesh-based too? Yes.** `shell` (web line 6919) takes Manifold's convex hull of the body; if the body is convex (hull volume equals body volume) the cavity is the hull pulled in by t on every side,
  trimmed plane by plane; otherwise `shellAny` follows every face. Everything is Manifold / mesh, no B-rep. So **Shell can be ported the same way (step 8.4) and OCCT is not needed for it**, and the
  B-rep recovery of 8.1 / 8.1b / 8.1c / 8.1e is **not needed for Fillet, Chamfer or Shell**: it stays as is, only STEP export (8.5) needs true faces (without it a STEP file holds the triangles). The 8.1 work is kept, not extended.
- **Maximum radius (the owner's point a):** there is none per edge. The Radius slider runs 0 to max(2, the body's bounding-box diagonal) in steps of 0.05 (`maxV`, code 12097); a size that does not build is refused
  (`applyFil`: the toast is the error, then `filRevert` goes back to the last size that built, `FL.good`). The number beside the arc is the Shape (rho) value, shown in Conic (and while dragging the handle).
- **The Options / fold question (the owner's point b), as the video and the code show it:** two separate controls. **Options ⚙ / ⌃** (`FL.showOpts`, default open) only adds or removes the Circular / Conic row
  (and the Shape slider, or the chamfer-mode rows): with it closed the type row (Auto / Fillet / Chamfer) and the Radius slider stay. **Less ▴ / More ▾** is the web panel's fold handle (`#panel-more`, code 11824 to 11846, the choice is
  remembered, default folded): folded, the hint moves into the handle bar next to "More ▾" and only the panel's first row (status, Deselect all, Options) and its action row (Apply, Cancel) are shown;
  opened ("Less ▴") every row is shown. The mockup (v2) now has both: frame G (Options closed, panel open) and frame H (folded). The owner's description ("without Less and without the type and slider rows when Options is closed") matches the
  *folded* panel, not the Options toggle; the video has the panel open with Options closed in 0:09 to 0:30.
- **Live preview:** the same operation with a coarser step (the web: 8 degrees while dragging, 4 at Apply; `opts.live`), measured on the phone in 8.2b; Apply: full step, 20 s limit.
- **Order of work (the owner's):** 8.2a the native tools + host tests; then the UI theme (tokens from the web CSS, `docs/UI-TOKENS.md`, one Compose theme, shared components, `docs/UI-PARITY.md`, a mockup of two or three screens first);
  then 8.2b the Fillet / Chamfer interface over the new theme; then 8.2c screenshots of the APK next to the web's with the differences. Stop after each and report.

## 8.4 Shell: done (2026-11-16)
Port of the web's `shell` / `shellAny` (line 6919) to `sscore/src/shell.cpp` on Manifold (no OCCT): a convex body's cavity is the hull
pulled in plane by plane (exact); any other body uses the level set of the distance to the surface (voxel inside test, Euclidean distance
transform, exact distance to the nearest triangle near the wall depth). UI as the web: face panel chip "Shell" (after Move/Rotate face),
panel note, "Wall thickness" slider 0.1 to 3 (step 0.05, start 0.5, last value kept), live preview on a worker, Apply (one undo step,
toast "Shelled <name>"), Cancel. Messages: "Set a wall thickness first", "The wall is too thick for this body", "Pick a flat outer face to open".

| Host test | Expected | Result |
|---|---|---|
| box 20x30x10, top open, wall 1 | 1464 mm3 | 1464 (exact) |
| box 20x30x10, closed hollow, wall 1 | 1968 mm3 | 1968 (exact) |
| cylinder r5 h10 (64 sides), top open, wall 0.5 | 180.905 mm3 | 180.905 (exact) |
| L-shaped body (not convex), top open, wall 1 | 984 mm3, 2 % | 982.1 (0.2 %) |
| block with a r3 hole, top open, wall 1 | 1253.4 mm3, 3 % | 1256.5 (0.25 %) |
| wall too thick | refused, web message | refused |
Not in the web either: several faces open at once, outward walls (the plan's first idea); the web opens one face.

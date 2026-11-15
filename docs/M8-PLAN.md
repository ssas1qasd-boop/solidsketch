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

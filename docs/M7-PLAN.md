# Milestone 7 plan: projects (save / open .ss, autosave, binary STL export)

**Status 2026-11-10: approved by the owner with the answers below (section "Owner's answers"). Step 7.1 done (owner check of m7.1 passed 2026-11-10). Step 7.2 done (owner phone test of m7.2 passed 2026-11-12). Step 7.3 done (owner phone test of m7.3 passed 2026-11-12). Step 7.4 done (owner phone test passed 2026-11-12, with 6.6h Bend). Step 7.5 done (owner phone test passed 2026-11-15; Save as .ss and autosave confirmed on video). Milestone 7 done.**
**Owner rule (as M6): follow this plan exactly; do not add, move or drop any feature without asking; one step at a
time; stop after each step for the owner's check.**
**Owner rule (kept from M6): follow this plan exactly once approved; do not add, move or drop any feature without asking
first; one step at a time; stop after each APK for the owner's phone test.**

Milestone 7 in `CLAUDE.md`: "Projects: save/load, autosave, binary STL export (MediaStore or file picker)", with the
owner's note of 2026-10-26: "Save/Open in the same `.ss` format as web v27, both ways (gzipped JSON, header `format:
'solidsketch', version: 1`); files must open in both apps." (`docs/V27-ADDITIONS.md` item 1, `docs/FEATURES.md` rows
"Autosave", "Save / Open model (.ss)", "Export STL + OBJ (zip)"). Like M5 and M6, everything lives in the debug-only
native Editor (decision D2); the release APK stays the web build with its license gate (which already has its own
.ss Save / Open and localStorage autosave), and `scripts/verify_release_no_bypass.sh` runs every step.

## What the web build v27 does (the spec, read in `reference/solidsketch_v27.html`)

### The .ss file (`ssDocument`, `ssEncode`, `ssDecode`, `ssSave`, `ssSaveDialog`, `ssOpenData`)
- **Header** (`ssDocument`): `{ format: 'solidsketch', version: 1, app: 'SolidSketch Web', unit: S.unit || 'mm',
  name: <file name without .ss>, savedAt: <ISO time>, doc: <document> }`.
- **Encoding** (`ssEncode`): `JSON.stringify` of the header, then **gzip** (CompressionStream). Where the browser has no
  CompressionStream it writes the plain JSON.
- **Decoding** (`ssDecode`): gzip is recognised by its first two bytes (0x1f 0x8b) and unpacked; anything else is read
  as plain JSON. Errors (toasts "Could not open <file>: …"): not JSON or `format !== 'solidsketch'` or no `doc`: "This is
  not a SolidSketch file"; `version > 1`: "This file was saved by a newer SolidSketch — update the app to open it".
- **The document** (`docObject` + `kept`):
  - `v: 1`, `nextId`, `colorIdx` (the next body number and the next palette colour; the palette is the same in both
    apps: 0x5c9eed, 0xf28c4c, 0x73cc8c, 0xcc80d9, 0xe6bf59, 0x66c7cc).
  - `sketchLines`: the active sketch's segments, `[[ax, ay], [bx, by]]` in its plane's coordinates, the shape being
    drawn included (`sketchSegments`). **A circle is 96 segments** (the web build keeps no circle object once the
    shape is done: `S.sketch` holds 96 points, kept as 96 lines).
  - `sketchPlane`: the active sketch's plane **only when it is not on a body face**: `{ origin, u, v, n, name }`
    (3-number arrays). On a face (`S.plane.bodyId` set) it is `null`, and on open the active sketch's lines are then
    dropped (`applyDoc` keeps `sketchLines` only with a `sketchPlane`).
  - `kept`: every kept sketch, `{ plane, hidden, lines }`; `plane` is stored as it is, so a kept sketch on a face also
    carries `bodyId`, `faceId` and `loops` (the face's outline in plane coordinates).
  - `bodies`: `{ id, name, color, hidden, shape }` per body; `shape` = `C.serialize(man)` = `{ vp: [x, y, z, …], tv:
    [i, j, k, …] }`: the Manifold mesh's vertex positions (**float32**, from `getMesh()`) and triangle corners.
  - `profiles`, `nextProfileId`, `paths`, `nextPathId`: profiles and paths (Sweep / Loft, milestone 9 in the native app).
- **Reading a body** (`C.deserialize`): `Manifold.ofMesh({ numProp: 3, vertProperties: Float32Array(vp), triVerts })`,
  then `clean()` = `manifold.simplify(max(1e-9, 2e-6 × box diagonal))` ("saved bodies get their seam scraps removed on
  load"), kept only if its volume stays above 1e-12. A body that cannot be rebuilt is skipped and counted.
- **Save** (menu ⋮ "Save model as .ss…"; Ctrl+S): ends an extrusion being set up first; nothing to save: toast "Nothing
  to save yet". On phones a small dialog "Save model" asks for the file name (default `model`, `.ss` added; unsafe
  characters `\ / : * ? " < > |` become `-`); on desktop Chrome the system Save dialog. Then the file is written (a
  download on phones). Toast "Saved model.ss · 12 KB".
- **Open** (menu ⋮ "Open model (.ss)…"; Ctrl+O; or drop a .ss file on the page): the whole model is replaced in **one
  undo step "Open <file>"** (bodies, the sketch, kept sketches, profiles, paths; the selection cleared), the view fits
  all bodies, toast "Opened model.ss · 3 bodies" (plus "(1 could not be rebuilt)" when bodies were skipped).
- What a file does **not** keep: the undo history, the camera, the selection, the tool, the lift memory of a lifted
  hole (`shoulderOrigin`: after opening, the next lift of that hole starts afresh), and the Manifold run ids.

### Autosave (`save`, `load`, `commit`)
- `save()` writes `JSON.stringify(docObject())` (**not gzipped; without the kept sketches**, which only the .ss file
  adds) to `localStorage['solidsketch.doc']`; if the text is 4,000,000 characters or more, the stored copy is removed
  instead. Errors are ignored.
- It runs after every model change that goes through `commit()` (extrude, booleans, delete, Open …), at the end of a
  move or face move, a fillet, and when a body is hidden or shown in the Items list. Sketch lines alone are saved with
  the next of these.
- `load()` runs once at start: `applyDoc` of the stored copy; if it has bodies or profiles: toast "Restored 2 bodies
  from your last session". The undo history starts empty (decision E2: no undo after closing).
- The menu has "Clear all" (`m-clear`), the only way in the web build to start from an empty model.

### Export (`exportModel`, `stlBinary`, `objText`, `zipStore`)
- Menu ⋮ "Export STL + OBJ (zip)": nothing: toast "Nothing to export yet". Otherwise **one zip** `solidsketch-model.zip`
  with `model.stl` and `model.obj` (stored, not compressed), saved as a download; toast "Saved solidsketch-model.zip
  (STL + OBJ inside)".
- `model.stl` is **binary**: 80-byte header "SolidSketch Web binary STL", the triangle count, then per triangle its
  unit normal (from its corners), its three corners (float32, little-endian) and a 0 attribute word. **Every body,
  hidden ones too, in one file.** Units: mm, as drawn.
- `model.obj`: `o body_1 …`, `v` and `f` lines per body.

## The native app today (what M7 builds on)
- Bodies: `Extruder.Body(id, name, color, mesh)`, the mesh an exact sscore `ss_mesh` (CGAL, double precision, made by
  Manifold); `hidden` since 6.7. `nextId` / `colorIdx` in `Extruder`, the same palette as the web build.
- The active sketch: an `SsSketch` with **exact circles** (centre and radius, drawn as 96-gons) and lines, on a
  `SketchPlane` (origin, u, v, n, name; on a face also `bodyId` and the face's loops). Kept sketches: `KeptSketch`
  (plane, a sketch copy, `hidden`).
- **Face frames differ** (5.8b, `docs/M5-PARITY.md`): on a face that is not vertical the native u / v differ from the
  web build's. Both apps store a plane as origin, u, v, n, and both draw a plane's lines with the stored u / v, so a
  file must carry them and **neither app may recompute a stored face plane's frame** (owner, 2026-11-06).
- sscore has no "mesh from vertices and triangles" or "vertices and triangles of a mesh" call yet, and no STL writer.
- The WebView shell (release) saves its exports to `Downloads/SolidSketch` through MediaStore; the native Editor writes
  no files yet.

## Order: small steps, each a debug APK in `dist/` that you test

| Step | Build | Host / unit tests | You test on the phone |
|---|---|---|---|
| **7.1 Body encoding (sscore)** | C API: a body's vertices and triangles as the web `C.serialize` gives them (`vp`, `tv`); a body from `vp` / `tv` as `C.deserialize` does (Manifold from the mesh, then the web `clean`: simplify at 2e-6 × diagonal, kept if its volume stays positive; refused if not a closed solid); binary STL of several bodies as `stlBinary` (and OBJ if Q9 says so) | round trips: box, box with a hole, a lifted-hole body (38,920 triangles), mirrored body: closed, same volume (1e-9 relative with doubles, float32 tolerance if Q2 says float32), same face count; a mesh with a seam scrap cleaned on load; an open mesh refused; STL: header, count, 50 bytes per triangle, normals unit and outward, corners as the mesh; the web's own file read back (the golden files, Q12) | nothing new on screen (host only); APK only if you want one |
| **7.2 Save / Open .ss** | ⋮ menu "Save model as .ss…" (file-name dialog as the web: default `model`, `.ss` added, unsafe characters → `-`; then Android's save picker, Q7) and "Open model (.ss)…" (Android's open picker); the header and document exactly as above, gzipped; plain JSON also opens; errors and toasts as the web; Open replaces the model in one undo step "Open <file>", fits the view, toast with the body count and skipped bodies; an extrusion being set up is kept first | JSON + gzip codec (Q1): a native model written and read back equal (bodies, ids, names, colours, hidden, nextId, colorIdx, the active sketch and its plane, kept sketches with their planes and hidden flags, face planes with their u / v kept exactly); the web's golden files read (bodies, sketch lines in the right place on the right plane, kept sketches); "not a SolidSketch file" / "newer version" cases; unknown fields (Q5) | save a part with a hole, a sketch on a face and a kept sketch; open it again (same look, same status-line numbers); open it in the web build on the PC; save in the web build and open on the phone; undo the Open |
| **7.3 Autosave** | the document saved to the app's private storage after every change the web build saves after (Q8), restored at start with "Restored N bodies from your last session"; no undo history after a restart (E2); a failed write ignored, a bad stored copy ignored | the stored copy written and read back; restored model equal; size limit as decided (Q8) | build a part, close the app (swipe it away), open it: the part is back; undo is empty |
| **7.4 Binary STL export** | ⋮ menu "Export STL + OBJ (zip)" or "Export STL" (Q9); saved where Q7 says; toasts as the web | the STL file of a box and a two-body model: header, counts, volume from the STL equal to the bodies' volume | export, open the STL in a slicer or viewer on the phone or PC (dimensions in mm) |
| **7.5 Parity check + test session** | every M7 row of FEATURES.md against the web build (`docs/M7-PARITY.md`), gaps ranked | full host and unit suites | a session: a plate with holes and a boss, save, close, autosave restore, open the file in the web build, change it there, save, open it on the phone, export STL |

After each step: build, `dist/solidsketch-m7.<step>-<date>.apk` (sent as a file card in cloud sessions), the exact
phone checks, `docs/PROGRESS.md`, roadmap Excel (tab "المرحلة 7"), commit, push, merge into main. A step is done only
after your phone test.

## Questions for the owner (please answer each; my recommendation first)

1. **Where the .ss code lives.** (a) *Recommended:* the JSON + gzip document in Kotlin (Android's built-in `org.json`
   and `java.util.zip`, nothing new shipped), the mesh encoding and the STL writer in sscore (C++, host tests). The JVM
   unit tests of the document then need `org.json:json` as a **test-only** dependency (Public Domain since version
   20231013; listed in `docs/LICENSES.md` first). (b) Everything in sscore with a C++ JSON library (nlohmann/json, MIT,
   shipped in the APK) and the NDK's zlib: one code path for host tests, one more shipped dependency.
2. **Vertex precision when the native app writes a body.** The web build writes float32 positions (about 7 digits;
   0.1 becomes 0.100000001). (a) *Recommended:* the native app writes full double values (the web build reads them
   into float32 by itself, so its files are unchanged; native → native keeps exact positions). (b) Write float32 like
   the web build (files byte-for-byte alike in style, but a native round trip moves points by up to about 1e-7 of the
   coordinate).
3. **Circles in the active and kept sketches.** The web build stores a circle as 96 lines. (a) *Recommended:* write the
   96 lines (the web build reads them as it always does) **and** a native-only field with the exact circles (centre,
   radius, the 96 lines it stands for), which the web build ignores; the native app uses that field when the 96 lines
   are still there, so a native → native round trip keeps exact circles (centre snap, radius, "R" in the status line);
   a web file's circle stays 96 lines. (b) Write only the 96 lines: every circle becomes a 96-gon after Save + Open in
   the native app. (c) As (b), and on reading turn any 96 lines that lie on a circle back into an exact circle.
4. **The active sketch on a body face.** The web build drops it from the file (it saves the sketch plane only when it
   is not on a face, and the lines only with a plane). (a) Copy the web build exactly (the lines are lost on Save /
   autosave). (b) *Recommended:* the native app writes it as an extra kept sketch on that face plane (the web build
   then shows it as a kept sketch; nothing is lost). Please decide; (b) is a small change from the web build.
5. **Parts of a web file the native app cannot use yet** (profiles and paths, milestone 9; any field a newer v27 page
   adds). (a) *Recommended:* keep them untouched and write them back on Save, so a file that goes web → phone → web
   loses nothing; a toast on Open says "2 profiles kept for the web build (not shown here)". (b) Drop them on Open with
   a toast.
6. **Kept sketches on a face written by the native app.** The web build's kept face plane carries `bodyId`, `faceId`
   and `loops`. The native face numbers are not the web build's. (a) *Recommended:* write `bodyId` and `loops` (in the
   web layout, `[[x, y], …]` per loop) and leave `faceId` out; I will check in 7.2 that the web build opens and uses
   such a kept sketch (draw, tap, Sketch on it, extrude), and report. (b) Write the native face number as `faceId`.
7. **Where files go on the phone.** (a) *Recommended:* Android's own pickers: Save opens "Save to…" (you choose the
   folder; the name from the dialog, `.ss`), Open opens "Open from…" (any file; `.ss` has no registered type). (b) Save
   always to `Downloads/SolidSketch` (as the release shell's exports), Open with the picker. Also: (c) should a `.ss`
   file tapped in a file manager or a chat app open in SolidSketch ("Open with")? That is an addition to the web
   build; I will only add it if you say so.
8. **Autosave details.** (a) What it holds: *recommended* the full .ss document (kept sketches too, gzipped), or exactly
   the web build's copy (no kept sketches, no face sketch, plain JSON). (b) When: *recommended* after the same changes
   as the web build, or after every undo step (more writes, nothing lost between a sketch line and the next model
   change). (c) Size: no limit (*recommended*, the app's private storage) or the web build's 4,000,000 characters. (d)
   **"Clear all"**: the web menu has it and with autosave it is the only way to start empty. It is not in the M7 rows
   of FEATURES.md: add it in 7.3 (one undo step, as the web build), or leave it?
9. **Export.** (a) *Recommended:* copy the web build: one zip `solidsketch-model.zip` with `model.stl` (binary) and
   `model.obj`. (b) Binary STL only (`solidsketch-model.stl`), as CLAUDE.md words it. Also: hidden bodies are in the
   web build's export; keep that (*recommended*, parity), or export only the shown bodies? Header text: "SolidSketch
   Android binary STL" (*recommended*) or the web build's "SolidSketch Web binary STL"?
10. **The header's `app` field** when the native app saves: "SolidSketch Android" (*recommended*; the web build does
    not check it) or "SolidSketch Web".
11. **A lifted hole after Open.** Neither app keeps the lift memory or the face runs in the file, so after Open a
    lifted hole's next lift starts afresh (the web build does the same), and the native app finds the hole's faces
    again from the mesh (as for any body). Accept? (*Recommended:* yes, parity.)
12. **Golden files from the web build.** I cannot run the web build here (the license gate; the DEV copy is never
    used). Please save 3 files with the web build v27 on the PC and put them in `tests/models/` (or send them): (1) a
    box with a round hole and a sketch on the top plane (Top, not a face); (2) a part with a sketch on a slanted face
    kept (Sketch, then Change plane) and one body hidden; (3) the crankshaft from `docs/V27-ADDITIONS.md` if you have it.
    They become the host / unit tests of "web → native". "Native → web" I can only test as far as the format goes;
    the real check is your step-7.2 phone test with the web build on the PC.
13. **Undo.** Open is one undo step "Open <file>" (web). The autosave restore at start is not a step and the history
    starts empty (E2). Save and Export are not steps. Confirm.
14. **Release build.** M7 stays in the debug-only Editor (D2); the release APK keeps the web build (which has its own
    Save / Open / autosave in the WebView). Confirm.

## Owner's answers (2026-11-10, plan approved with them)

1. **(a)** Kotlin `org.json` + `java.util.zip` for the document; the mesh encoding and the STL in sscore. `org.json:json`
   test-only, listed in `docs/LICENSES.md` first (step 7.2).
2. **(a)** Write full double values.
3. **(a)** Write the 96 lines plus a native-only exact-circle field. Also: a circle shows as 1 circle in the Items list
   (not "96 lines").
4. **(b)** The active sketch on a face is saved as an extra kept sketch on that face plane.
5. **(a)** Unknown parts (profiles, paths and every field newer web builds add) kept untouched and written back; a toast
   on Open.
6. **(a)** Write `bodyId` and `loops`, no `faceId`; check in 7.2 that the web build opens and uses it, and report.
7. **(a)** Android's Save / Open pickers. **(c)** No "Open with" for now.
8. **(a)** The full .ss document, gzipped. **(b)** After the same changes as the web build. **(c)** No size limit.
   **(d)** "Clear all" added in 7.3, one undo step, as the web build.
9. **(a)** Zip with binary `model.stl` + `model.obj` as the web build; hidden bodies included; STL header
   "SolidSketch Android binary STL".
10. `app`: "SolidSketch Android".
11. Accepted (a lifted hole's next lift after Open starts afresh, as the web build).
12. Golden file 3: `crankshaft.ss` saved by web v27 (1 body, about 1112.6 cm³, 350 x 100 x 110 mm, 1 kept sketch,
    gzipped) to go in `tests/models/crankshaft.ss` and be used in 7.1 (a closed solid, volume within 0.1 %) and 7.2.
    Files 1 and 2 come later from the PC; 7.1 starts without them. Received 2026-11-10 (crankshaft-2.ss), in
    `tests/models/crankshaft.ss`; host test: 1 body, closed, 1,112.579 cm³, 350 x 100 x 110 mm.
13. Confirmed: Open is one undo step "Open <file>"; the autosave restore is not a step and starts with an empty
    history; Save and Export are not steps.
14. Confirmed: M7 stays in the debug-only Editor; the release APK keeps the web build.

# Milestone 7 parity check (step 7.5): the native app against the web build v27

Every M7 row of `docs/FEATURES.md` (Autosave; Save / Open model (.ss); Export STL + OBJ (zip)), item by item, against
the web build's own code (`reference/solidsketch_v27.html`: ssDocument, ssEncode, ssDecode, ssSave, ssSaveDialog,
ssOpenData, docObject, applyDoc, save, load, commit, clearAll, exportModel, stlBinary, objText, zipStore). Status:
**same** = as the web build; **owner** = different on purpose, by the owner's M7 answers (2026-11-10); **n/a** = a
desktop-browser feature with no phone counterpart; **gap** = missing or different, ranked at the end.
Checked 2026-11-12 on the m7.5 build (host 100/100, JVM 27/27).

## Save / Open model (.ss)
| Web build v27 | Native app | Status |
|---|---|---|
| ⋮ "Open model (.ss)…" and "Save model as .ss…", the menu's first two items | the same two items, first in ⋮ | same |
| Save: an extrusion being set up is kept first (endSession), a fillet committed | the extrusion kept first (finishExtrude); fillets are milestone 8 | same |
| Nothing there: "Nothing to save yet" (no bodies, sketch lines, profiles, kept sketches) | the same test and toast | same |
| Phones: the "Save model" dialog, file name (default the last name, "model"), `.ss` added, `\ / : * ? " < > \|` made "-" (ssBase) | the same dialog and rule (JVM tested); then Android's save picker | same / owner (answer 7a: Android's picker) |
| Desktop Chrome: the system Save dialog, and the next Save writes the same file | Android's picker every time | n/a |
| Saved: "Saved model.ss · 12 KB" (KB under 1 MB, else MB with one decimal) | the same text and units; the name the picker gave | same |
| Header { format 'solidsketch', version 1, app 'SolidSketch Web', unit, name, savedAt, doc }, gzipped | the same, app "SolidSketch Android" | owner (answer 10) |
| doc v, nextId, colorIdx, sketchLines, sketchPlane (not on a face), paths, nextPathId, profiles, nextProfileId, bodies { id, name, color, hidden, shape { vp, tv } }, kept { plane, hidden, lines } | the same fields (JVM tested both ways) | same |
| Body points float32 | full doubles (the web reads them into float32 itself) | owner (answer 2) |
| A circle = 96 lines | 96 lines + a native-only exact circle the web ignores | owner (answer 3) |
| The active sketch on a face is dropped | written as one more kept sketch on its face plane | owner (answer 4) |
| Kept face plane with bodyId, faceId, loops | bodyId and loops, no faceId (a web file's faceId kept and written back) | owner (answer 6) |
| Profiles and paths opened and used | kept untouched and written back, toast "… kept for the web build (not shown here)" (Sweep / Loft: milestone 9) | owner (answer 5) |
| Open: gzip by its first two bytes, plain JSON too; "This is not a SolidSketch file"; "This file was saved by a newer SolidSketch — update the app to open it"; "Could not open <file>: …" | the same (JVM tested) | same |
| Open: one undo step "Open <file>"; bodies, sketch, kept sketches, profiles, paths replaced; the selection cleared | the same, what the file brought for the web build part of the step | same |
| Bodies rebuilt (Manifold, clean at 2e-6 x diagonal); one that cannot be rebuilt skipped and counted | the same in sscore (host tested, the web's crankshaft.ss: 1 body, 1,112.579 cm³) | same |
| The view fits the bodies; "Opened model.ss · 3 bodies" + "(1 could not be rebuilt)" | the same | same |
| Ctrl+S / Ctrl+O | none (no keyboard on a phone) | n/a |
| Drop a .ss file on the page | none; "Open with" from a file manager declined for now | n/a / owner (answer 7c) |
| Lift memory and face runs not in the file | the same (a lifted hole's next lift starts afresh) | same (answer 11) |
| — | a twist's and a bend's memory not in the file either (native-only tools) | owner-native |

## Autosave
| Web build v27 | Native app | Status |
|---|---|---|
| `localStorage['solidsketch.doc']`, docObject as plain JSON, no kept sketches | the full .ss, gzipped, kept sketches too, in the app's own storage | owner (answer 8a) |
| Dropped at 4,000,000 characters or more | no limit | owner (answer 8c) |
| Saved after commit() (extrude, booleans, delete, Open, Clear all …), the end of a move or face move, a fillet, a hide / show in Items, every Undo / Redo | after the same changes (the bodies or an opened file's parts changed; every Undo / Redo); never mid-drag or while busy | same (answer 8b) |
| Saved when leaving the sketch tools with "Keep sketch when leaving" on | the native app has no "Keep sketch when leaving" option | gap 2 |
| A write that fails is ignored | the same; a write stopped half-way keeps the last good copy (.part file) | same (safer) |
| Load once at start: applyDoc; "Restored 2 bodies from your last session" (" and 1 profile"); no undo history | the same, on a worker; Undo empty (E2) | same |
| A bad stored copy ignored | the same | same |
| ⋮ "Clear all": bodies and the sketch in one step, "Cleared — Undo brings it back"; kept sketches, profiles, paths stay; nothing there: nothing happens | the same, the last item of ⋮ | same (answer 8d) |

## Export STL + OBJ (zip)
| Web build v27 | Native app | Status |
|---|---|---|
| ⋮ "Export STL + OBJ (zip)" | the same item, after Save (Import / Paste DXF and Export DXF are milestone 9) | same |
| No bodies: "Nothing to export yet" | the same | same |
| solidsketch-model.zip, files stored (zipStore: version 20, date 1980-01-01, CRC-32) | the same bytes (JVM tested against Java's zip reader) | same |
| model.stl binary: 80-byte header "SolidSketch Web binary STL", count, unit normal from the corners, float32 corners, 0 attribute; every body, hidden ones too | the same; header "SolidSketch Android binary STL" | same / owner (answer 9) |
| model.obj: "# SolidSketch Web", o body_k, v, f | "# SolidSketch Android", the same lines (points as the shortest exact numbers) | same / owner (answer 10) |
| Saved as a download; "Saved solidsketch-model.zip (STL + OBJ inside)" | Android's save picker; the same toast | owner (answer 7a) |

## Gaps, ranked
1. **Phone → web on the PC not checked yet** (answer 6, open check from 7.2): that the web build opens a file this app
   wrote and uses a kept face sketch written with bodyId + loops and no faceId. Only the owner's PC test can show it
   (the web build cannot run in a cloud session: the license gate; the DEV copy is never used). Part of the 7.5 test
   session.
2. **"Keep sketch when leaving"** (web ⋮ option, saves the sketch when leaving the sketch tools): not in the native app.
   It is not an M7 row in FEATURES.md (a sketch-tool option); listed for the milestone 9 parity pass, not built here.
3. Open checks recorded from the phone tests (not gaps in the code, still to be seen on the phone): a part with a hole
   and a kept sketch through Save / Open; Undo of Open; a non-.ss file refused; a face sketch and a kept sketch after
   a restart; a hidden body in the export; "Nothing to export yet".

Two claims checked in the code (2026-11-14): (1) the native app has no "Keep sketch when leaving" (no such option or
code anywhere in the app); (2) the web build's clearAll empties only S.bodies, the sketch (S.sketch, S.sketchLines,
S.lineStart) and S.imported; S.kept, S.profiles and S.paths stay, and the plane goes only when it sits on a face of a
body that is gone (commit) - the native Clear all does the same.

No other M7 behaviour differs except where the owner's answers say so.

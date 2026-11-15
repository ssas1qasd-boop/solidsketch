# M7 parity check (step 7.5, 2026-11-15)

Native app against web build v27 (`reference/solidsketch_v27.html`), every M7 row of `docs/FEATURES.md`.
Checked by reading the web code (toast texts, file formats) and the native code; the phone session is the owner's.

| Row | Web v27 | Native (m7.4 + Bend) | Result |
|---|---|---|---|
| Save model (.ss) | name dialog, `.ss` added, header `solidsketch` v1, gzip, toast `Saved <name> · <kb>` | same text and format (SsDoc, JVM 8/8 incl. the web crankshaft.ss) | same |
| Open model (.ss) | gzip or plain JSON, newer version refused, toast `Opened <name> · N bodies` | same; one undo step; view fitted | same |
| Autosave | `localStorage solidsketch.doc`, skipped above 4 MB | private file `autosave.ss`, no size limit (owner answer 8), `.part` write | same, one deliberate difference (no 4 MB skip) |
| Restore at start | `Restored N bodies [and M profiles] from your last session` | same text (`Autosave.restoredText`), no undo history | same |
| Clear all | one undo step, `Cleared — Undo brings it back` | same | same |
| Export STL + OBJ (zip) | `Nothing to export yet`; `Saved solidsketch-model.zip (STL + OBJ inside)` | same texts; `model.stl` binary, `model.obj`; hidden bodies included | same (header says "SolidSketch Android binary STL") |
| Export DXF / Import DXF, DWG / Paste DXF | web only | not in M7 | milestone 9 |
| STEP | not in web | not in M7 | milestone 8 |

## Gaps, ranked
1. **Sketch circles have 32 sides** (web 96): a lifted hole is re-made round so the volume drops a little. Known since 6.6e; belongs to the owner's call, not M7.
2. Autosave has no size limit (the web skips above 4 MB): deliberate, no action.
3. Ctrl+S / Ctrl+O and drag-and-drop: no equivalent on a phone, no action.

No M7 gap needs code. Bend label overlap (owner request for 7.5) fixed in `EditorActivity.BendTags`: "Bend centre" above its point, the R tag below, the start tag a row lower.

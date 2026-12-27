# Scene tools (2026-12-26): Smooth, Field line, Mountain, Groove, Glow, Studio view, Lens

Added so the hovering spacecraft picture (made in 3ds Max) can be modelled here. All are driven by the finger on the shape.
Core: `sscore/src/scene.cpp` (native tests 1800-1806). App: `SceneTool.kt` (session), `SceneRules.kt` (arithmetic, `SceneRulesTest`),
panels and hooks in `EditorActivity.kt`, drawing in `EditorRenderer.kt`. Emulator plan: `scene`. Drawings: `tools/spacecraft/`.

| Tool | Where | Gesture | Panel | 3ds Max |
|---|---|---|---|---|
| Smooth | body panel | drag right / left on the body = how round | Amount, Coarse / Fine / Finer, Apply, Cancel | TurboSmooth |
| Field line | body panel | each stroke starting on a body = one glowing line (its own body and undo step), in the upright plane facing the camera; it comes up softly over its first twelfth and runs out over its last third, and a thinner line shines fainter | Thickness, threads, Arrow, Straight, Spread, Done | Renderable spline |
| Mountain | flat face panel (a box as ground) | stroke 1 = foot of the ridge, stroke 2 = its skyline, or a pull straight up; again for more ridges | Roughness, Width, Undo line, Apply, Cancel | Noise / Displace |
| Opening | body panel | outline drawn on the body = sunk (window, vent, hatch) or raised (pad); its floor follows the surface | Sunk / Raised, Depth, Wall slope, Done | inset + extrude of picked polygons |
| Groove | body panel | stroke on the body = a groove along it; "Around the body" = a seam all round (snaps to a world axis within 3 degrees) | Width, Done | inset + inward extrude |
| Glow | Material | tap | | Self-illumination |
| Studio view | ⋮ | toggle: every mesh edge, dark graded background, no grid; on a screen without multisampling it is drawn at twice the size and shrunk, so thin lines stay whole | | Edged Faces |
| Lens | ⋮ | tap: normal 45, wide 85, very wide 105 degrees | | camera FOV |

Glow is a colour (0x35e6ff), so a .ss file keeps it and the web build shows it as a plain cyan body.

Also in Material: Graphite, Blue glass and Bright white (its shaded side stays light). In Studio view a Groove draws as one clean dark line.

## Replaying a build (debug builds)
`tools/spacecraft/build.py ship pods glass skin lines` builds the ship on the host with the app's own core and writes every step to
`recipe.txt`, one line each. The app runs that file with its own tools: test command `play <file in filesDir>`
(`EditorActivity.play`; each step is logged with the tag SSPLAY, a failed step is counted and the rest goes on).
Lines: `pdf` reference file · `tapplane` / `taps` / `tapprofiles` sections traced by finger over the PDF page · `chip` / `type` / `fold` panel taps ·
`frame` view for the next trace · `made` body from the last tool · `scene` / `scene-set` / `stroke` / `scene-end` · `mirror2` · `shift` · `drop` · `tidy` (hide the sketches and the PDF page) · `clean` ·
`bool union|subtract|intersect A B [keep]` · `cam` · `orbit <degrees> <seconds>` · `gone` · `name` · `paint2` · `studio` · `say` caption ·
`expect body volume` (within 3 % of the host's body). Emulator plan `craft` plays it on camera, saves `spacecraft.ss` and writes
`play.md`; pictures and video go to the branch `spacecraft-shots`.

## Checking the ship against the picture
`scan.py` compares both pictures cell by cell (tone, and lines found both ways) per area. `reference.py` writes `reference.pdf`, the dimensioned
drawing (every section 1:1 with its plane) the recorded build imports and traces. Mesh lines the picture shows are traced from it;
Order of the traced lines: wires.py, core.py, views.py, unseen.py, extend.py, rims.py, rear.py, belly.py (writes traced.npz). Dark engine rings use the material Deep glass (#1b5468).
`taps` zooms in by itself where two points are closer than 14 dp or a point lies under a button.
`unseen.py` designs the ones on the far side and the back, which the picture does not show.

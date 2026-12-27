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
| Studio view | ⋮ | toggle: every mesh edge, dark graded background, no grid | | Edged Faces |
| Lens | ⋮ | tap: normal 45, wide 85, very wide 105 degrees | | camera FOV |

Glow is a colour (0x35e6ff), so a .ss file keeps it and the web build shows it as a plain cyan body.

Also in Material: Graphite, Blue glass and Bright white (its shaded side stays light). In Studio view a Groove draws as one clean dark line.

## Replaying a build (debug builds)
`tools/spacecraft/build.py ship pods lines` builds the ship on the host with the app's own core and writes every step to
`recipe.txt`, one line each. The app runs that file with its own tools: test command `play <file in filesDir>`
(`EditorActivity.play`; each step is logged with the tag SSPLAY, a failed step is counted and the rest goes on).
Lines: `say` caption · `section` closed shape on a plane, then Profile · `loft2` · `section2` + `revolve2` · `mirror2` · `shift` ·
`bool union|subtract|intersect A B [keep]` · `scene` / `scene-set` / `stroke` / `scene-end` · `cam` · `name` · `paint2` · `studio` ·
`expect body volume` (within 3 % of the host's body). Emulator plan `craft` plays it on camera, saves `spacecraft.ss` and writes
`play.md`; pictures and video go to the branch `spacecraft-shots`.

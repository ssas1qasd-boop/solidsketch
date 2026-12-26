# Scene tools (2026-12-26): Smooth, Field line, Mountain, Groove, Glow, Studio view, Lens

Added so the hovering spacecraft picture (made in 3ds Max) can be modelled here. All are driven by the finger on the shape.
Core: `sscore/src/scene.cpp` (native tests 1800-1804). App: `SceneTool.kt` (session), `SceneRules.kt` (arithmetic, `SceneRulesTest`),
panels and hooks in `EditorActivity.kt`, drawing in `EditorRenderer.kt`. Emulator plan: `scene`. Drawings: `tools/spacecraft/`.

| Tool | Where | Gesture | Panel | 3ds Max |
|---|---|---|---|---|
| Smooth | body panel | drag right / left on the body = how round | Amount, Coarse / Fine / Finer, Apply, Cancel | TurboSmooth |
| Field line | body panel | each stroke starting on a body = one glowing line (its own body and undo step), in the upright plane facing the camera | Thickness, threads, Arrow, Straight, Spread, Done | Renderable spline |
| Mountain | flat face panel (a box as ground) | stroke 1 = foot of the ridge, stroke 2 = its skyline, or a pull straight up; again for more ridges | Roughness, Width, Undo line, Apply, Cancel | Noise / Displace |
| Opening | body panel | outline drawn on the body = sunk (window, vent, hatch) or raised (pad); its floor follows the surface | Sunk / Raised, Depth, Wall slope, Done | inset + extrude of picked polygons |
| Groove | body panel | stroke on the body = a groove along it; "Around the body" = a seam all round (snaps to a world axis within 3 degrees) | Width, Done | inset + inward extrude |
| Glow | Material | tap | | Self-illumination |
| Studio view | ⋮ | toggle: every mesh edge, dark graded background, no grid | | Edged Faces |
| Lens | ⋮ | tap: normal 45, wide 85, very wide 105 degrees | | camera FOV |

Glow is a colour (0x35e6ff), so a .ss file keeps it and the web build shows it as a plain cyan body.

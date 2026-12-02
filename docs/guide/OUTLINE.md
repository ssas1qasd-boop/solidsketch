# SolidSketch user guide: outline (main app, Sky mode out of scope)

Branch `documentation` (from `sky-ai1`, versionName `26-sky-fin2-ai1`). Labels below are copied from the app code
(`app/src/debug/java/com/solidsketchapp/app/EditorActivity.kt`: `ToolButton(...)`, `SsChip(...)`, `DropdownMenuItem`,
`Text(...)`, toasts) and checked against `docs/FEATURES.md`. Sky mode, its letters and gestures are left out (own guide).
The ⋮ menu item "Sky mode on" gets one line (Sky has its own guide). "Debug overlay" (a developer tool) is hidden in the
pictures and not described; model training is a developer feature and is left out.

Scene id = the picture file `docs/guide/shots/<id>-a|b|c.png` made by the emulator plan `gm`
(`scripts/emulator_check.sh`, debug command `gm`). Every scene starts from an empty model (`gm clean`) and builds its
own body. Camera variants: a = standard, b = closer, c = turned the other way; the build script uses the one listed in
`docs/guide/picks.txt`.

## 0. First pages
| Page | Content | Picture |
|---|---|---|
| Cover | "SolidSketch · User Guide", app version, one rendered part | `hw-result` (the finished part) |
| How it works | one real example in three screenshots: tap a top face edge → the Fillet panel (Radius slider) → Apply, rounded edge | `hw-command` (edge picked, panel opening), `hw-panel` (Fillet panel, live preview), `hw-result` (after Apply) |

## 1. Getting started
| Feature | Exact UI labels | Steps | Picture |
|---|---|---|---|
| The screen | top bar: "SolidSketch", "N bodies", ◫ (Items), ◧ (Section View), "Undo", "Redo", History (clock icon), 🗑, ⋮; hint "Tap a body to select · drag to orbit · pinch to zoom"; tools row "Select", "Move/Rotate", "Line", "Polyline", "Rectangle", "Circle", "Edit sketch"; round buttons grid plane ("TOP"), "VIEW" | open the app | `gs-screen` (one box, nothing selected) |
| Moving the view | one finger orbit, two fingers pan, pinch zoom; double tap a body = whole body; "⤢ Fit all" appears when the model is off screen | drag / pinch | none (gestures; text only) |
| Change view | "VIEW" → "Change view": "Isometric (default)", "Top", "Front", "Right (Side)", "Back", "Left", "Bottom"; toast "Viewing from …" / "Isometric view" | tap VIEW, pick a side | `gs-view` (menu open) |
| Grid plane | grid button ("TOP"/"FRONT"/"SIDE") → "Grid plane": "Top (horizontal)", "Front (elevation)", "Side (elevation)" | tap the grid button, pick | `gs-grid` (menu open) |
| ⋮ menu | "Open model (.ss)…", "Save model as .ss…", "Export STL + OBJ (zip)", "Import DXF…", "Paste DXF text…", "Export DXF drawing (zip)", "Export STEP…", "Reset view", "Gestures & help", "Keep sketch when leaving: on/off", "Auto view turn: on/off", "Grid snap: on/off", "Clear all" | tap ⋮ | `gs-menu` |
| Gestures & help | dialog "Gestures & help", button "Got it" | ⋮ → Gestures & help | `gs-help` |

## 2. Sketch
| Feature | Exact UI labels | Steps | Picture |
|---|---|---|---|
| Sketch plane | panel chips "Top (horizontal)", "Front (elevation)", "Side (elevation)"; hint "Choose a sketch plane: tap Top, Front or Side at the origin (or the chips below), or tap a body face"; after: "Sketch plane: Top", "View plane", "Change plane", "Offset plane", "Image" | tap a drawing tool, pick a plane | `sk-plane` |
| Line | "Line"; "Finish line", "Undo line", "Clear lines"; length label tap → keypad | Line, drag (or tap-tap) | `sk-line` |
| Polyline | "Polyline"; "Close profile", "Undo point", "Cancel" | Polyline, tap points, Close profile (or tap the first point) | `sk-polyline` |
| Rectangle | "Rectangle"; width and height labels | Rectangle, two corners | `sk-rect` |
| Circle | "Circle"; radius label "R …" | Circle, centre then rim | `sk-circle` |
| Arc | "Line Type ▾" → "Automatic", "Line", "Arc"; or "Arc" next to "Trim" with the Line tool | three taps: start, end, a point on the arc | `sk-arc` |
| Polygon | "⬡ Polygon", "N Sides", "Lock center", "Done"; toast "Polygon · tap the centre, then a corner" | tap the centre, then a corner | `sk-polygon` |
| Exact sizes (keypad) | tap any size label; keypad title e.g. "HEIGHT", "LENGTH"; ✓ to confirm | tap the number, type, ✓ | `sk-keypad` |
| Constraints | "Constraints:" "Horizontal", "Vertical", "Symmetry", "Lock" | select / draw a line, tap Horizontal | `sk-constraint` |
| Snapping | ends, middles, crossings, face edges; ⋮ "Grid snap: on/off" | draw near a point | none (shown in sk-rect / sk-line labels; text only) |
| Edit sketch | "Edit sketch"; "Delete point", "Delete line", "Make path", "X, Y, radius", "Delete circle", "Make profile", "Delete shape", "Deselect", "Clear sketch" | Edit sketch, tap a shape, drag or delete | `sk-edit` |
| Sketch on a face | tap a flat face → face panel "Sketch" | select a face, Sketch, draw | `sk-face` |
| Offset plane | "Offset plane"; panel "Distance" slider, "Sketch", "Cancel" | face or plane → Offset plane → set Distance → Sketch | `sk-offset` |

## 3. Solids
| Feature | Exact UI labels | Steps | Picture |
|---|---|---|---|
| Extrude | tap inside a closed shape; "Extrude height" slider, "Extrude", "Extrude all", "Height …", "Direction: front/back/both", mode chips "Auto", "New body", "Add", "Cut"; while dragging "Done", "Cancel"; hint "Drag the blue arrow to extrude · or Extrude with the height below" | close a shape, tap it, drag the blue arrow or Extrude | `so-extrude` |
| Cut a hole | mode "Cut" (or Auto pushing into the body) | sketch on the top face, Cut, drag down | `so-cut` |
| Revolve | "Revolve"; "Vertical axis", "Angle …°", "Height … mm", "Done", "Cancel" | sketch a shape, Revolve, tap the axis line (or Vertical axis) | `so-revolve` |
| Push / pull a face | face panel "Stretch body", "Extrude face", slider "Push/Pull distance" / "Extrude distance", "Apply" | tap a flat face, drag the blue double arrow or the slider, Apply | `so-pushpull` |
| Loft | Items/sketch "Make profile" (two profiles), chip "Loft", "Apply" | make two profiles, Loft | `so-loft` |
| Box / Cylinder / Sphere | NOT IN THE APP as buttons (web-only); a box = Rectangle + Extrude, a cylinder = Circle + Extrude | – | – |

## 4. Booleans
| Feature | Exact UI labels | Steps | Picture |
|---|---|---|---|
| Union | body panel "Union"; note "Union · tap the intersecting bodies to unite, then Done"; "Done", "Keep Originals: Off/On", "Select all", "Cancel" | select a body, Union, tap the other, Done | `bo-union` |
| Subtract | "Subtract"; "Blue: kept body · Red: 1 body to cut away" | select the body to keep, Subtract, tap the cutter, Done | `bo-subtract` |
| Intersect | "Intersect" | as Union | `bo-intersect` |

## 5. Edit
| Feature | Exact UI labels | Steps | Picture |
|---|---|---|---|
| Select a body | tap it; hint "<name> selected · tap a face to push/pull · drag to move"; panel "Move/Rotate", "Union", "Subtract", "Intersect", "Mirror", "Duplicate", "Material", "Pattern", "Rotate axis", "Split", "Scale", "Bend", "Lattice deform", "Translate", "Zoom to", "Delete", "Project" | tap a body | `ed-select` |
| Move / Rotate | "Move/Rotate"; "Whole body", "Copy", "Translate", "Delete", "Zoom to", "Type a value · axis:", "Along", "Across", "Normal", "Move mm", "Rotate °" | select, Move/Rotate, drag an arrow or arc | `ed-move` |
| Mirror | "Mirror"; "Face", "Line", "Next to it", "Keep original", "Done", "Cancel" | select, Mirror, pick, Done | `ed-mirror` |
| Pattern | "Pattern"; "Count", "Spacing", "Apply", "Cancel" | select, Pattern, set, Apply | `ed-pattern` |
| Material | "Material" (Chrome, Brushed steel, Gold, Matte black, Red plastic, White plastic), "Done" | select, Material, pick | `ed-material` |
| Section View | ◧; toast "Section View ON"; bar "XYZ", "⇄", "✕" | tap ◧ | `ed-section` |
| Items list | ◫; "◈ All Items", 👁, 🗑 | tap ◫ | `ed-items` |
| Undo / Redo / History | "Undo", "Redo"; History "History", "Edit a step (the model rebuilds)", "Start" | tap Undo / Redo; History, tap a step | `ed-history` |
| Delete | 🗑 or "Delete" | select, 🗑 | none (text only) |

## 6. Finishing
| Feature | Exact UI labels | Steps | Picture |
|---|---|---|---|
| Fillet | tap an edge; "Fillet", "Auto", "Chamfer", "Radius", "Circular", "Conic", "Deselect all", "Apply", "Cancel" | tap edge(s), Fillet, Radius, Apply | `fi-fillet` |
| Chamfer | "Chamfer"; "Equal distance", "Two distances", "Distance + angle", "Distance" | tap edge(s), Chamfer, Apply | `fi-chamfer` |
| Shell | face panel "Shell"; note "Shell · the tapped face is opened and the body is hollowed to the wall thickness"; "Wall thickness", "Apply", "Cancel" | tap the face to open, Shell, set, Apply | `fi-shell` |

## 7. Files
| Feature | Exact UI labels | Steps | Picture |
|---|---|---|---|
| Save (.ss) | ⋮ "Save model as .ss…"; dialog "Save model", "Save", "Cancel" | ⋮ → Save model as .ss…, name, Save | `fl-save` |
| Open (.ss) | ⋮ "Open model (.ss)…" (Android file picker) | ⋮ → Open model, pick the file | `fl-open` (a model just opened) |
| Autosave | automatic | – | none (text only) |
| Export STL + OBJ | ⋮ "Export STL + OBJ (zip)" (Android save picker) | ⋮ → Export STL + OBJ (zip) | none (system picker) |
| Export STEP | ⋮ "Export STEP…"; a warning above 5,000 triangles with "Export" / "Cancel" | ⋮ → Export STEP…, pick a place | `fl-step` (the warning dialog) |
| Import DXF | ⋮ "Import DXF…", "Paste DXF text…" | ⋮ → Import DXF…, pick the file | `fl-dxf` (Paste DXF text dialog) |
| Export DXF | ⋮ "Export DXF drawing (zip)" | ⋮ → Export DXF drawing | none (system picker) |

## 8. AI assistant (owner 2026-12-02)
| Feature | Exact UI labels | Steps | Picture |
|---|---|---|---|
| Open, first start | ⋮ "AI assistant"; title "AI assistant · Gemma 4 E2B · NPU"; "Unpacking the model from the APK (first start only)… N %", "Loading the model on the NPU…", "Model ready (NPU)"; field "Ask"; "Send", "Close", "Copy" | ⋮ → AI assistant, wait for Model ready, type, Send | `ai-panel` (staged ready state) |
| What it can do | AgentLoop tools (ai/AiAgent.kt): createBox, createCylinder, createSphere, move, rotate, combine (union/subtract/intersect), shell, delete, listBodies; ≤ 8 calls per request; "Working…"; ✓ / ✗ step lines; "Model: …" | Send a request | `ai-reply` |
| Result | one undo step "AI: <request>" | Close, Undo | `ai-result` |
| Model missing | "The model did not load:", "Model not found: …", "Allow file access (to read the model)", "Load again (new AI process)" | copy the model to Download, allow access, Load again | `ai-missing` (real, emulator without model) |

## 9. Settings and license
| Feature | Exact UI labels | Steps | Picture |
|---|---|---|---|
| Settings | ⋮ "Keep sketch when leaving", "Auto view turn", "Grid snap" | ⋮, tap to switch | `gs-menu` (reused text reference, no new picture) |
| License | lock screen of the web gate (key field, Monthly / Yearly links), "Checking your license…", 7-day offline grace | enter the key, Activate | `li-lock` (the gate rendered from the reference build) |

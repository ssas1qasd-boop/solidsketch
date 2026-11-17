# UI parity: native vs web v27 (phase 2, status before applying the theme)

| Part | Web v27 | Native now | Fix in the theme |
|---|---|---|---|
| Theme | CSS variables, light + dark | `MaterialTheme(lightColorScheme())`, light only, colors inline | `SsTheme` with the token table, light + dark (follows system) |
| Panel | translucent, radius 16, 1 px border, shadow 0 4 18 | `Surface` tonalElevation 3 dp, Material medium shape | `SsPanel` |
| Top bar | one floating bar: title + engine, count, Undo, Redo, 🗑, ⋮ | custom top row | `SsTopBar` |
| Buttons | text buttons (accent, 14/600) and chips (999 radius, 13.5/500) | Material `Button` / `OutlinedButton` | `SsChip`, `SsTextButton` |
| Tool strip | scrolling chips, selected = accent fill | `ToolButton` Material buttons | `SsChip` row |
| Hint | pill, 12.5, translucent | plain text / card | `SsHint` |
| Slider | label left, value button right, accent track | Material slider | `SsSlider` |
| Number entry | value button → inline field; keypad in fillet | `BendField` (text field) | `SsNumberPad` (needed by 8.2b) |
| Toast | dark pill, radius 12, slides from top | Android Toast / snackbar | `SsToast` |
| Menu ⋮ | popup radius 12, shadow, 10 items | Material dropdown | `SsMenu` |
| Dark mode | yes | no | included |

Differences that stay by decision: touch targets at least 48 dp (CLAUDE.md), native file pickers, no Ctrl shortcuts.
This table is updated after the mockup is approved and again at 8.2c (screenshots APK vs web).

## Applied (phase 2, APK `dist/solidsketch-m8.2t-theme-2026-11-16-arm64.apk`)
Done: `SsTheme.kt` (tokens, Material colors/shapes/typography from them, so dialogs, menu, slider inherit), `SsChip`, `SsTextButton`, `SsPanel`, `SsHint`, `SsTopBar`.
Layout now as web: top bar (title, count, Undo, Redo, delete, menu), panel above the tool strip at the bottom. Status readout and toast use the tokens.
Still different: dark theme (tokens listed, not wired; the GL canvas is light), keypad and fillet UI (8.2b), hint pill not yet used (native shows hints elsewhere), icons are text glyphs (same as web).

## Batch 8.2c (owner list of 2026-11-16): selection and panels vs web v27
Status: ✅ done (build OK, not yet tried on a phone) · 🟡 partly · ❌ not done (needs a feature the native app does not have yet).

| Selection / panel | Web v27 | APK now | Status |
|---|---|---|---|
| Fold (More ▾ / Less ▴) | one global setting `ss.panelOpen`, folded by default; folded = handle (hint on the left) + first chip row + action row (last chip row) | `SsFold` (same rule, one setting, remembered in prefs), handle on every foldable panel: fillet, body, face, move, sketch, extrude, offset-less. More ▾ at the right as the owner asked; web centres Less ▴ with a grip (grip kept, label at the right) | ✅ |
| Edge selected | edge tap selects it and Fillet is active at once (arrow, Auto · Fillet pill, gear) | same; the separate "Fillet" command is removed | ✅ |
| Fillet arrow + live preview | drag sets the size, live preview | same (live = coarser step) | ✅ |
| Fillet shape handle (rho) | small handle on a dashed 44 px arc (±70°), visible for every fillet (in Circular too, at the circular rho), drag makes it Conic, tap goes back to Circular; note "or drag the small handle on the arc" | same, handle shown in Circular and Conic (the web shows it in both; the owner's text said it hides in Circular, the web code does not) | ✅ |
| Grey number beside the arc | the rho value (3 decimals); shown in Conic or while the handle is dragged, not in Circular | same | ✅ |
| Chamfer | Equal / Two distances / Distance + angle; second arrow and label for Two distances; label "d · angle°" | same | ✅ |
| Fillet panel rows | status · Deselect all · Options; Auto/Fillet/Chamfer; size slider; Options rows; Apply · Cancel; warning | same, folded keeps row 1 and Apply · Cancel | ✅ |
| Drag hint / label / pad | "R0.35 mm · release to set", "Shape x · …", pad RADIUS/DISTANCE | same; "mm mm" fixed, labels clamped inside the screen | ✅ |
| Face selected (flat) | Stretch body / Extrude face; Push/Pull slider −8…8; Apply · Move/Rotate face · Shell · Offset Face · Scale face · Offset plane · Offset Edge · Sketch | Stretch body, Push/Pull slider with live preview and Apply, Move/Rotate face, Offset plane, Sketch, Cancel | 🟡 missing: Extrude face (straight block), Shell, Offset Face, Scale face, Offset Edge |
| Face selected (curved) | Move/Rotate face, Scale face, Offset Face, Whole body, Deselect | Move/Rotate face, Whole body, Deselect | 🟡 Scale / Offset Face missing |
| Body selected | one scroll row: Move/Rotate, Union, Subtract, Intersect, Mirror, Duplicate, Material, Pattern, Rotate axis, Split, Scale, Translate, Zoom to, Delete | row 1 (always): Move/Rotate, Union, Subtract, Intersect; row 2 (More): Mirror, Duplicate, Bend, Translate, Zoom to, Delete. Union / Subtract / Intersect: tap the other body, one undo step | 🟡 missing: Project, Material, Pattern, Rotate axis, Split, Scale (Project is not in the web body row either) |
| Several bodies / profiles / paths (Loft, Sweep) | panels for profiles, paths, Loft, Sweep | none (the native app has no profiles, paths, Loft, Sweep) | ❌ |
| Move/Rotate panel | first row (name, Copy, Translate, Delete, Zoom to), axis row, typed row (action), notes | same rows, folded keeps first and the typed row | ✅ |
| Sketch panel | plane row (View plane, Change plane, Image, Offset plane) first; tool row last; extrude rows when a region exists; Constraints are not in the web panel | plane row (without Image) first; the tool row is the action row; Constraints (native step 5.8) show under More | 🟡 Image missing; Polygon, Revolve, Line Type, Mirror (owner's text) are not in the web panel and not in the app |
| Extrude (sketch region) | slider "Extrude height" 0.5 to 20 step 0.5; Extrude · Direction · Revolve · Make profile; Add / Cut / New body on a face | slider added; Extrude · Extrude all · Height (typed) · Direction; mode chips Add/Cut/New | 🟡 Revolve, Make profile / Make path missing; the draft-angle (taper) handle with its label missing |
| Toast "Exact result" | after an extrusion when the exact engine (beta) keeps the exact shape | not shown (the native app has no exact engine in the editor) | ❌ |
| Fit all | button at the top, shown when the model is lost (nothing on screen, or under 2 % of the screen) | same rule, same place | ✅ |
| Top bar | title, count, Undo, Redo, delete, ⋮; Grid snap is a chip in the web tools row | no "Manifold", no debug banner; Grid snap moved into the ⋮ menu (owner's order) | ✅ |
| Remaining Material look | n/a | all chips, buttons, sliders, dialogs use SsTheme colours (accent #2F6FED) | ✅ (to confirm on the phone) |

## Batch 2026-11-16 b: look measured against the owner's two videos, and Stretch body
Pictures: `docs/ui-cmp-face-panel.png` (face selected: web left, APK before this batch right) and `docs/ui-cmp-stretch-drag.png`
(web tilting the wall, left; APK Move/Rotate face, right). Phone in both videos: 1080 px wide = 411 dp, 2.625 px per dp; the web build
runs in a WebView where 1 CSS px = 1 dp, so every web px below is a dp. Web values are read from its CSS (grep), checked on the frames.

| Element | Web v27 (CSS, phone width ≤ 420) | APK before (video) | APK now | Status |
|---|---|---|---|---|
| Top bar | padding 6 4 6 10, gap 0, 56 tall (148 px measured), radius 16 | 55 tall, padding 6 14 | padding 6 4 6 10, 40 dp content | ✅ |
| Title | 14px bold (phone rule) | 15sp bold | 14sp bold | ✅ |
| Body count | 11px muted, 6px left, wraps to two lines ("1 / body") | 12sp one line | 11sp, 40 dp wide (wraps like the web) | ✅ |
| Undo / Redo | 13px 600 accent, padding 8 x 5 | 14sp, padding 10 | 13sp 600, padding 8 x 5 | ✅ |
| Icons ◫ 🗑 ⋮ | 34 x 40, 18px glyph, colour fg | ◫ in the tool strip; 🗑 14sp; ⋮ accent | ◫ in the bar before Undo, all 34 x 40 / 18sp / fg | ✅ |
| Web-only bar icons ◧ (theme), History clock | present | absent | absent: the features do not exist in the app | ❌ (feature) |
| Status pill | 600 12px monospace, padding 4 x 12, shadow | 12.5sp | 12sp mono 600, padding 4 x 12, shadow | ✅ |
| Chips | 13.5px 500, padding 9 x 14, 37.5 tall (98 px) | 36 tall + 48 dp box (rows 10 dp further apart) | 38 dp layout (the touch area still widens to 48 dp: Compose minimum touch target) | ✅ |
| Fold handle | 12px 600, More ▾ accent, hint 500 at 75 %, min-height 22 | 48 dp tall | 22 dp | ✅ |
| Panel | padding 12 x 14, gap 8, radius 16, 10 from the sides, 8 above the tools | same, 4 dp gaps | same, 8 dp gap to the tools | ✅ |
| Tool strip | chips as above, gap 6, padding 2 2 4 | ◫ first | ◫ moved to the bar | ✅ |
| Idle hint | "Tap a body to select · drag to orbit · pinch to zoom" pill | none | same pill | ✅ |
| Text | font stack -apple-system, "Segoe UI", Roboto… = Roboto on Android; no letter spacing; labels ui-monospace 600 12.5 | Material typography (0.5 sp letter spacing on some text) | `SsText.base` (SansSerif = Roboto, 0 letter spacing, no font padding) and `SsText.mono` | ✅ (to confirm on the phone) |
| Value pills (mm, °) | 600 12.5px monospace, 1.5px #2f6fed border, radius 7, padding 2 x 8, left edge 34 px right of the axis middle (distance), 22 px right / 22 px up of the tilt handle (angle) | label text cut ("0.5") | `MonoPill` + `AtLeft` kept inside the screen | ✅ |
| Face panel | handle (hint) · [Stretch body][Extrude face] + note (wraps beside the chips) · slider · [Apply, Move/Rotate face, Shell, Offset Face, Scale face, Offset plane, Offset Edge, Sketch, Cancel] · [Project] | Stretch body only, no arrow | modes row with the wrapping note; slider; Apply, Move/Rotate face, Offset plane, Sketch, Cancel | 🟡 Shell, Offset Face, Scale face, Offset Edge, Project missing (features) |
| Stretch arrow | GZ: shaft 1.4 x 46 each way, heads 5 x 12, white handle 4.5, gzFit (0.8 of the face, at least 64 of 116 dp) | none | same sizes and fit | ✅ |
| Tilt handle | shaft 1.5 x 22, heads 4.5 x 10 at 15, white dot 3.2; dashed blue arc round the base rim, -60..60°, radius = distance | none | same | ✅ |
| Hints while stretching | "Face selected · drag the blue arrow to push or pull it (or set a distance and Apply) · …", "Drag the arrow to adjust the distance · drag the small arrow along the arc to tilt the wall · tap elsewhere to finish", "x mm · pulling out · release, then tap elsewhere to finish", "x° · rotate on the arc: shrink or grow the pulled face" | none | same texts | ✅ |
| Live face area in the status pill | "1 face · 5.118 mm²" while dragging | — | from the preview's moved face | ✅ |
| Toast after a stretch | none (checked on the video: the only toasts are after the sketch and after the extrusion, 6.5 s and 11.75–14 s) | — | none | ✅ (owner asked for "Exact result"; the web does not show it here) |
| Move/Rotate gizmo | MVX R 38, L 66, shaft r 2.1, head 6.2 x 14, arcs tube 2.6 over 0.24–1.2 rad, tip cones 5 x 10, centre 5.5; mvFit 0.8 of the object, at least 56 of 172 | same constants (Mover.kt); smaller on a small face because of mvFit, as in the web | unchanged | ✅ sizes equal; not seen in the web video, to compare on the phone |

## Batch 2026-11-16 c (owner's three videos: APK 8.2d face, web sketch, APK sketch)
Pictures (web left, APK 8.2d right, the APK before this batch): `docs/ui-cmp-face-select.png` (a face selected, no drag),
`docs/ui-cmp-sketch-exit.png` (web: "Out of the command" after a rectangle; APK: the command still on).
No phone or emulator here (no KVM), so the new APK is not pictured; the owner's next video is the check.

| Item | Web v27 (video / code) | APK 8.2d (video) | APK now | Status |
|---|---|---|---|---|
| Tilt handle on select | small blue double arrow with a white dot on the rim (centre + u x radius), shown as soon as the face is selected (video; the v27 code hides it at distance 0, the video wins) | shown only after a pull | shown from the selection on; draggable at distance 0 (tilt only) | ✅ |
| Angle label | while tilting | always after a pull | only while the handle is dragged (owner) | ✅ |
| Face panel rows | handle · [Stretch body][Extrude face] + wrapping note · (More) slider, Apply … Sketch, Cancel · [Project] last | modes, slider, [Apply, Move/Rotate face, Offset plane, Sk…] cut | modes (first) · (More) Push/Pull slider · (More) Apply, Move/Rotate face, Offset plane, Sketch, Cancel wrapping on two lines · [Project] last, so folded = handle + modes + Project like the web | ✅ layout; Project only says "Project is not in the app yet" (feature missing) |
| 4th cut chip | — | "Sk…" = **Sketch** (sketch on this face) | wraps, shown whole | ✅ |
| Chip size | 37 x (text + 30) dp: padding 9 x 14 inside a 1px border, line 17 | 35.8 tall, 14.7 side padding | padding 10 x 15 (border inside), line 17 → 37 dp | ✅ |
| Text size | Stretch body text 213 px wide | 208 px (2 % narrower, not bigger) | same 13.5 sp Roboto 500; the WebView draws Roboto about 2 % wider | 🟡 2 % (renderer) |
| Note beside the modes | 12px muted, 4 lines | 12 sp, 4 lines | unchanged | ✅ |
| Fold handle line | "Face selected · drag the blue arrow to push or pull it …  More ▾", 12px 600 | same text, 12 sp | unchanged | ✅ |
| Bottom tool strip | Select · Move/Rotate · Line · Polyline · Re… (scrolls, cut at the right) | same, chips 2 % smaller | chips as above (37 dp) | ✅ |
| Leaving a drawing command | a finished shape (Rectangle / Circle / Polyline ready, or Line with its region selected): a tap on empty space (no shape, no body, no arrow) → Select, toast "Out of the command · tap the shape again to extrude or revolve it", shapes stay blue on the plane, panel gone, hint "Tap a body to select · drag to orbit · pinch to zoom"; with Line a tap off the shape lets go of it and a new line starts | the command stayed on | same rule (v27 onTap line 10446); a tap inside a shape or during a shape (second corner) keeps drawing; the panel hides after leaving. 8.2e did not work (owner video): a ready rectangle counted as "shape started", so the rule never ran; fixed in 8.2f (ready = the shape just made and no new corner down; a new tool starts with nothing ready) | ✅ 8.2f (to check on the phone) |
| After an extrusion | tap on empty space: Select and "Done · the new body is kept" / "Done · the sketch was pushed through the body and cut it" | "Done · the result is kept" | web texts | ✅ |
| Polygon | in the web's sketch panel | not in the app | — | ❌ (feature) |

| Shell (8.4) | face panel chip Shell; note, Wall thickness slider 0.1–3, Apply / Cancel, toast "Shelled <name>" | same | ✅ (to check on the phone) |

## Batch 2026-11-17 (owner's Shell videos: web vs APK 8.4)
Pictures: `docs/ui-cmp-shell-panel.png` and `docs/ui-cmp-topbar.png` (web left, APK 8.4 right, the state before this batch).
No phone or emulator here, so the new APK is not pictured.

| Element | Web v27 | APK 8.4 | APK now | Status |
|---|---|---|---|---|
| Hint line above the panel | always above the panel unless the panel is folded (then it is in the handle); Shell: "Extrusion 1 selected · tap a face to push/pull · drag to move" | only for Fillet | every panel, the web's hint() text per state (body, face, curved face, Shell, Fillet, Move, sketch, plane choice, Offset plane) | ✅ |
| Slider label | "Wall thickness: " (name + ": ") | "Wall thickness" | name + ": " on every slider | ✅ |
| Slider value | web fmt: Math.round(v·100)/100 → 0.5, 1, 0.25; tap to type | "0.50" fixed decimals | `fmtWeb`; tap the value: number pad | ✅ |
| Slider | 4 dp track, blue part up to a 16 dp round thumb, grey rest, no end dot, no bar thumb | Material 3 slider | `SsSlider` (drawn): Shell, Push/Pull, Extrude height, Fillet radius / distances / angle / rho, Offset plane distance | ✅ |
| Less ▴ / More ▾ | centred with the grip (gap 8); folded: the hint on the left, More ▾ right after it | at the far right | centred group / hint + More | ✅ |
| Panel shadow | box-shadow 0 4 18 rgba(0,0,0,.12) outside, radius 16, translucent white, 1 px border | Compose elevation shadow showing through the translucent panel (the light halo) | outer-only blurred shadow (`ssShadow`), radius 16, same colours | ✅ |
| Panel spacing | padding 12 x 14, gap 8 | same values; the slider was 48 dp tall | slider 20 dp tall, so the rows sit as close as the web's | ✅ |
| Top bar icons | ◫ (Items), ◧ (Section View), Undo, Redo, History (clock with arrow), 🗑, ⋮ | ◫, Undo, Redo, 🗑, ⋮ | same order; History opens the web's History sheet (every step, tap one to go back or forward); ◧ shows "Section View is not in the app yet" | ✅ icons / ❌ Section View feature |
| "1 body" | 11px muted, wraps: "1" over "body" | one line | at most 34 dp wide: wraps like the web | ✅ |
| 2D button | 52 px round, camera icon (22 px) over "2D" (700 10px), accent, shadow 0 4 14 .18 | "2D" text only | camera + "2D", same sizes and colours | ✅ |
| Curved face panel | "Curved face selected", Move/Rotate face, Scale face, Offset Face, Whole body, Deselect; note "Push/pull works on flat faces. …"; Project | no note, no Project | note and Project row added | 🟡 Scale face, Offset Face missing (features) |
| Body panel | … ; Project row | no Project | Project row added | 🟡 Project is a placeholder (feature) |
| Sketch panel | Sketch plane label, View plane, Change plane, Image; Polygon, Mirror, Line Type; Constraints: Horizontal, Vertical, Symmetry | no Image, Polygon, Mirror, Line Type, Symmetry | unchanged | ❌ (features not in the app) |

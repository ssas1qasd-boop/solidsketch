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

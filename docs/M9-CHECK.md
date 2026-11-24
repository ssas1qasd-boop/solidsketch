# Emulator check (owner 2026-11-23)

Every M9 feature or fix is checked with `scripts/emulator_check.sh` before it is called done: the debug APK (x86_64) on an
Android 15 emulator (API 35, AOSP `default` image since run 10, Pixel 6 profile), driven by debug-only adb broadcasts (`EmulatorHooks.kt`: the same
functions the buttons call; no license key or secret), a screenshot after every step from Front, Side and the isometric view,
the screen recorded, logcat kept, crashes and ANRs reported. I look at the screenshots and the video myself before reporting.

Where it runs: this build machine has no KVM (`/dev/kvm` missing; the emulator refuses x86_64 without it), so on GitHub
Actions: `.github/workflows/emulator.yml` (manual: `gh workflow run emulator.yml --ref <branch>`, then `gh run watch`,
`gh run download`). With KVM: start an AVD headless (`-no-window -gpu swiftshader_indirect`) and run the script directly.

## Steps (M8-PARITY.md section 8)
| # | Step | Command | Expected |
|---|---|---|---|
| 1 | Open crankshaft.ss | `open crankshaft.ss` | 1 body, about 1,112,579 mm³ |
| 2 | Fillet 2.5 | `fillet 2.5` (longest straight edge) | body changes, closed, no crash |
| 3 | Chamfer 1 | `chamfer 1` | as above |
| 4 | Box 40 × 30 × 20 | `box 40 30 20` (Top plane, Rectangle, Extrude) | new body 24,000 mm³ |
| 5 | Shell 2, top open | `shell 2` | toast "Shelled …", 7,152 mm³ |
| 6 | Export STEP (box) | `step box-shell.step` | file starts with ISO-10303-21, toast "Saved … (STEP) · true surfaces" |
| 7 | Export STEP (crankshaft) | `step crankshaft.step` | as above |
Add a row here for every M9 feature, and a command in EmulatorHooks / the script.

## M9 on the phone: one short check per new item (APK `dist/solidsketch-m9-2026-11-24.apk`)
Open the Editor (DBG → Editor). The numbers are the ones the host tests prove; on the phone look that it works and that nothing
that was there before changed (STEP export, free orbit, Change view, grid button, History icon, Keep Originals, helical
Revolve, Section View, Items, Lattice deform, STEP warning and Cancel).

| # | Item | Try this | You should see |
|---|---|---|---|
| 1 | Arc | Line on Top, Arc chip, tap start, end, a point on the curve | "Arc added · tap the next start point, or Done", a smooth arc |
| 2 | Trim | draw a cross of two lines, Trim, tap one arm | "Trimmed back to the crossing", that arm gone |
| 3 | Line Type ▾ | Line Type ▾ | Automatic / Line / Arc row |
| 4 | Symmetry | two lines and a third as the axis; Symmetry, tap line to copy, line to move, the axis | "Symmetry constraint applied", the 2nd line mirrors the 1st |
| 5 | Lock | Edit sketch, tap a point, Lock; drag it | "Locked point", then "That end is locked" |
| 6 | Mirror (sketch) | Mirror chip in the sketch row, tap lines, Select mirror line, tap the axis, Done | "Mirrored N lines" (Keep Originals: On keeps them) |
| 7 | Offset Edge | rectangle, Offset Edge, slider -1 / +2, Apply | green outline follows; "Offset outline added · tap inside it to extrude" |
| 8 | Reference image | sketch row Image, pick a photo; Size / Move / Opacity | the photo on the plane, behind the bodies; Hide / Remove work |
| 9 | Sweep | Edit sketch: tap a rectangle region, Make profile; draw a line chain, tap it, Make path; Select: tap the profile and the path, Sweep; Round | green preview follows the path, round corners; Apply: "Swept" |
| 10 | Loft | two profiles on parallel planes (offset plane), tap both, Loft; Smooth / Straight | green skin between them; Apply: "Lofted" |
| 11 | Offset Face | tap a flat face, Offset Face, tap more faces, slider | faces move out / in; Apply |
| 12 | Scale face | tap a flat face, Scale face, 50 % | the face shrinks, walls lean; Apply: "Face scaled" |
| 13 | Scale | body panel Scale, Non-uniform X 200 %, Copy on | a wider copy next to the body |
| 14 | Pattern | body panel Pattern, Axis X, Count 4 | 3 green copies in a row; Apply: "4 bodies in a row" |
| 15 | Rotate axis | body panel Rotate axis, Axis Z, 45 | the body turns about its centre |
| 16 | Split | body panel Split, Across X, 30 % | orange halves; Apply: "Split into 2 bodies" |
| 17 | Material | body panel Material, Gold, then Default | colour changes and comes back |
| 18 | Project | keep a sketch with a closed shape (leave the sketch), tap a body face, Project, tap the shape, tap the face, Done; tap inside the yellow outline, Offset Face +2 | "Imprinted 1 region on …", then a raised boss |
| 19 | History edit | after a Pattern: History, ✎ Pattern, Count 5, Rebuild | "Step updated", 5 bodies; Undo goes back |
| 20 | Import / Paste DXF | ⋮ Import DXF… (a .dxf), or Paste DXF text… | the drawing in the sketch; 1 : 1 / Fit to 20 / mm → cm; Use as sketch |
| 21 | Export DXF | ⋮ Export DXF drawing (zip) | "Saved solidsketch-drawing.zip (drawing.dxf inside) …" |
| 22 | Gestures & help | ⋮ Gestures & help | the help text, Got it |
| 23 | Keep sketch | ⋮ Keep sketch when leaving: off, draw, leave the sketch | the lines go (on: they stay as a kept sketch) |
| D1 | Fillet Auto | Fillet on an edge in Auto, drag the arrow straight, then curved | Chamfer for a straight stroke, Fillet for a curved one (web rule) |
| C | Debug overlay | top left of the Editor (⋮ Debug overlay: on/off) | frame ms, fps, memory, last timing — please send these numbers from your phone |

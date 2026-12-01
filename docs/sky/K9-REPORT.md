# K9 report (owner 2026-12-01): videos 01-50 replayed on the final APK

Each video of `docs/sky/videos` was replayed with real fingers on the emulator (GitHub Actions, `scripts/emulator_check.sh`)
and cut beside its HTML video (`scripts/k9.sh`, `scripts/k9_clips.txt`, `scripts/k9_pack.sh`). The step result is the
plan's own check of that step (geometry, state or flash). Clips: `01_box.mp4` ... `50_face_select.mp4`; sheet `k9-sheet.jpg`.

APK_LINE

## Step results

STEPS_TABLE

## Differences, and what was done with each

| # | Difference | Kind | Done |
| --- | --- | --- | --- |
| 1 | Theme: the HTML is dark with grey bodies; the app keeps its light grid and gives each body its own colour. | App design (owner's SolidSketch look) | Kept: Sky draws in the app's theme. |
| 2 | Camera framing: the HTML recordings turn and fit the view by script; the emulator plans set the view by `zoomdist` / `fit`, so sizes on screen differ (e.g. 02, 16, 23 closer). | Test framing | Kept; the shapes and the checks are the same. 46-50: a fit after each step was added (the bodies ran off screen). |
| 3 | The HTML caption card (title + hint at the top) is not in the app. | Owner's instruction (overlays step: skip the caption card) | Kept. |
| 4 | 08 Stretch: the last second shows a front view. | The k3 plan's own screenshot after the step | Not an app difference. |
| 5 | 14 / 43 / 23 / 32: plan view and section colours as the app's (section cut orange in Sky, owner 2026-12-01). | Owner's decision | Done (overlay 32). |
| 6 | 30 Save / Open / STL: the app writes and reads the .ss / STL through the same writer the S / G / P letters use, without the system file pickers (the emulator cannot answer them). | Test harness | The letters reach the same code (JVM saveOpenStlNew). |
| 7 | 36 Under: the HTML slides B down and under A by hand; the app step does the same drag (k7 "under"). | - | Same result: B stuck under A's bottom face. |
| 8 | 49 E: Ex dragged down on a face makes a hole; the HTML stops at 0 mm. | Owner's request (inward = a hole) | Done, beyond the HTML. |
| 9 | L4 loft from a body face with a tangent end, L5 loft saved in .ss (`skySketch`): not in the HTML. | Owner's requests | Done; the web v27 keeps the field and opens the bodies as meshes. |
| 10 | M V on a section grabbed off its centre: the lift is measured from the centre (a small jump at the start). | HTML behaviour, kept for parity (video 48 golden needs it) | Kept; listed. |
| 12 | 01 Box: after N the app kept the old camera, so B made the box off screen; the HTML N resets the view and B frames the box. | App bug (found in K9) | Fixed: N resets the camera, B fits; k2 "box is on screen" failed first (run 46631328161), passes (46639052449). |
| 11 | X written beside a held body at close zoom read as C (Copy) instead of Delete. | App bug | XZOOM_LINE |

## Clips from which build

CLIPS_LINE

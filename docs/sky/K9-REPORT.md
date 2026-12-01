# K9 report (owner 2026-12-01): videos 01-50 replayed on the final APK

Each video of `docs/sky/videos` was replayed with real fingers on the emulator (GitHub Actions, `scripts/emulator_check.sh`)
and cut beside its HTML video (`scripts/k9.sh`, `scripts/k9_clips.txt`, `scripts/k9_pack.sh`). The step result is the
plan's own check of that step (geometry, state or flash). Clips: `01_box.mp4` ... `50_face_select.mp4`; sheet `k9-sheet.jpg`.

Final APK: versionCode 2615, versionName `26-sky-fin2-ai1` (commit fd9d220), `dist/solidsketch-m10-fin-26-sky-fin2-ai1-20261201.apk`.
All 50 steps pass; all 11 emulator plans pass on 2615: k1 46646316643, k2 46651189441, k3 46646342862, k4 46646356210, k5 46646370134, k6 46651203195, k7 46646395978, k8 46646409755, ai1 46646422578, lf 46651216788, ovl 46651230248. JVM 181/181, host 191/191 (+ crankshaft with 180 s).

## Step results

| video | plan | step | result |
| --- | --- | --- | --- |
| 01_box | k2 | K9 01 B written | ok |
| 02_spin | k3 | K3 02 Spin | ok |
| 03_bulge_bend | k3 | K3 03 Bulge | ok |
| 04_twist | k2 | K2 Twist: hold at 0.3 | ok |
| 05_neck | k3 | K3 05 Neck | ok |
| 06_bend_from_point | k3 | K3 06 Bend from a point | ok |
| 07_taper | k3 | K3 07 Taper | ok |
| 08_stretch | k3 | K3 08 Stretch | ok |
| 09_round | k4 | K4 Round: double-tap | ok |
| 10_shell | k4 | K4 Shell | ok |
| 11_array | k5 | K5 11 Array | ok |
| 12_slice | k5 | K5 12 Slice | ok |
| 13_copy | k5 | K5 13 Copy: touch | ok |
| 14_plan2d | k3 | K3 14 T = Top view | ok |
| 15_mirror | k5 | K5 15 Mirror: a line | ok |
| 16_polar_array | k5 | K5 16 Polar array: hold | ok |
| 17_hole | k4 | K4 Hole | ok |
| 18_emboss | k4 | K4 Emboss | ok |
| 19_wave | k3 | K3 19 Wave: the zigzag | ok |
| 20_measure | k5 | K5 20 Measure: tap | ok |
| 21_undo_redo | k5 | K5 21 Undo: two-finger | ok |
| 22_rectangle | k6 | 22 rectangle | ok |
| 23_extrude | k6 | 23 extrude | ok |
| 24_revolve | k6 | 24 revolve | ok |
| 25_helical | k6 | 25 helical | ok |
| 26_copy_rectangle | k6 | 26 copy | ok |
| 27_mirror_2d | k6 | 27 mirror line | ok |
| 28_sweep | k6 | 28 sweep path | ok |
| 29_loft | k6 | 29 loft: drag up | ok |
| 30_save_open_stl | k6 | 30 save the square | ok |
| 31_circle | k6 | 31 circle | ok |
| 32_polyline | k6 | 32 polyline | ok |
| 33_hexagon | k6 | 33 hexagon | ok |
| 34_square | k6 | 34 square | ok |
| 35_contact | k7 | K7 contact | ok |
| 36_under | k7 | K9 under | ok |
| 37_push_cut | k8 | K8 Push to cut | ok |
| 38_hinge | k8 | K8 Hinge | ok |
| 39_bridge | k8 |   bridge | ok |
| 40_delete | k7 | K7 Delete | ok |
| 41_follow_path | k8 | K8 Follow path | ok |
| 42_lock | k7 | K7 Lock | ok |
| 43_section | k8 | K8 Section view | ok |
| 44_group | k7 | K7 Group | ok |
| 45_move | k7 | K7 Move \(M then V\) | ok |
| 46_tilt_loft | lf | C hold the hinge | ok |
| 47_draw_on_face | lf | D Y: drag up, the neck | ok |
| 48_move_sketch_loft | lf | 48 M V: the circle lifted | ok |
| 49_extrude_on_face | lf | E Ex: drag up, a boss | ok |
| 50_face_select | lf | F Ex: drag up, the face moves out | ok |

## Differences, and what was done with each

| # | Difference | Kind | Done |
| --- | --- | --- | --- |
| 1 | Theme: the HTML is dark with grey bodies; the app keeps its light grid and gives each body its own colour. | App design (owner's SolidSketch look) | Kept: Sky draws in the app's theme. |
| 2 | Camera framing: the HTML recordings turn and fit the view by script; the emulator plans set the view by `zoomdist` / `fit`, so sizes on screen differ (e.g. 02, 16, 23 closer). | Test framing | Kept; the shapes and the checks are the same. 46-50: a fit after each step was added (the bodies ran off screen). |
| 3 | The HTML caption card (title + hint at the top) is not in the app. | Owner's instruction (overlays step: skip the caption card) | Kept. |
| 4 | 08 Stretch: in some runs the last second shows a front view. | The k3 plan's own screenshot after the step | Not an app difference. |
| 5 | 14 / 43 / 23 / 32: plan view and section colours as the app's (section cut orange in Sky, owner 2026-12-01). | Owner's decision | Done (overlay 32). |
| 6 | 30 Save / Open / STL: the app writes and reads the .ss / STL through the same writer the S / G / P letters use, without the system file pickers (the emulator cannot answer them). | Test harness | The letters reach the same code (JVM saveOpenStlNew). |
| 7 | 36 Under: the HTML slides B down and under A by hand; the app step does the same drag (k7 "under"). | - | Same result: B stuck under A's bottom face. |
| 8 | 49 E: Ex dragged down on a face makes a hole; the HTML stops at 0 mm. | Owner's request (inward = a hole) | Done, beyond the HTML. |
| 9 | L4 loft from a body face with a tangent end, L5 loft saved in .ss (`skySketch`): not in the HTML. | Owner's requests | Done; the web v27 keeps the field and opens the bodies as meshes. |
| 10 | M V on a section grabbed off its centre: the lift is measured from the centre (a small jump at the start). | HTML behaviour, kept for parity (video 48 golden needs it) | Kept; listed. |
| 12 | 01 Box: after N the app kept the old camera, so B made the box off screen; the HTML N resets the view and B frames the box. | App bug (found in K9) | Fixed: N resets the camera, B fits the view; k2 "box is on screen" failed first (run 46631328161), passes (46651189441). N keeps the current view: resetting it to the native default view changed the lift scale of the next gestures (k6 run 46646383255); the HTML N resets to its own view. |
| 11 | X written beside a held body at close zoom read as C (Copy) instead of Delete. | App bug | Fixed in 2615 (agent 2): not the zoom; an earlier C left the body Copy tool armed and the hold on B started a copy. A new letter now ends a tool still waiting for its gesture (HTML endTool), never a finished result or the first letter of M V / M R / M L / W L / P L / Z A. SkyXZoomTest + 28 sequence tests (3 failed first); ovl Delete passes at close zoom without an extra fit. |

## Clips from which build

All 50 clips are from 2615 (the runs above). The 2614 runs (all passed except the ovl Delete, now fixed) were superseded.

# tools/sky-golden

Scripts that drive the Sky HTML prototype in headless Chromium with simulated touches. They recorded the 45 reference videos, and they are the starting point of the golden harness in the Sky plan. They are test tools only and never go into the APK.

## Setup

- Python 3 with Playwright (`pip install playwright`, then `playwright install chromium`), and ffmpeg for the videos.
- Environment variables:
  - `SKY_HTML`: path to `solidsketch-sky.html` (default `reference/sky/solidsketch-sky.html`, relative to the folder you run from).
  - `SKY_OUT`: where videos go (default `out/`). Frames and screenshots go to `SKY_OUT/work` (or `SKY_WORK`).
  - `CHROME`: a Chrome or Chromium binary (default: Playwright's own Chromium). WebGL runs on SwiftShader.

Run a script from this folder: `SKY_HTML=/abs/path/solidsketch-sky.html python3 v_move.py rec`

## Files

| File | What it does |
| --- | --- |
| `lib.py` | The `Rec` class: loads the page, finger dots and captions (`EV`, `CAP`), pointer events (`down`, `move`, `up`, `drag`), handwriting (`write` / `W`: hold one finger still, write the letter with another), screencast recording to MP4. Glyphs for every letter are in `G`. |
| `v_box_helpers.py` | `lerp` and `circle` point helpers |
| `v01.py` | Video 01 (box, orbit, zoom) |
| `v_box.py` | Videos 02 to 21 (deformers, copies, mirror, polar, hole, emboss, wave, measure, undo/redo) |
| `v_rv.py` | Videos 22 to 30 (sketch: rectangle, extrude, revolve, helical, 2D copy and mirror, sweep, loft, save/open/STL) |
| `v_new.py`, `v_ngon.py` | Videos 31 to 34 (circle, polyline, hexagon, square) |
| `v_contact2.py`, `v_under.py` | Videos 35 and 36 (contact, sliding, corners, top, under the bottom) |
| `v_cut.py`, `v_hinge.py`, `v_bridge.py` | Videos 37 to 39 |
| `v_del.py`, `v_path.py`, `v_lock.py`, `v_section.py`, `v_group.py` | Videos 40 to 44 |
| `v_move.py` | Video 45 (Move). Without an argument it only runs and prints positions; with `rec` it also records. |
| `t_rec.py` | Letter test: 20 noisy tries per letter through `__ink.recognise`. Every letter must score 20/20. |
| `t_*.py` (others) | Regression checks used while building each feature (contact, cut, hinge, bridge, delete, group, lock, section, shapes, taps, twist). Some save screenshots to `SKY_WORK`. |
| `g_sketch.py` | M10 K6: videos 22-34 rebuilt as golden cases (the scripts v_rv.py, v_new.py, v_ngon.py were not in the handoff): letters written with two fingers, the sketch gestures, the camera after each step, `__rv.getState()` and the solid's volume and box at each mark -> `tests/sky/golden/k6/` (JVM `SkySketchTest`, emulator `sky k6 golden`) |
| `sheet.sh` | Contact sheet of four frames from a video, for a quick look |

## From videos to golden data

The scripts already reach the prototype's state through `window.__ss.getState()`, `__ss.contact()`, `__ss.faces()` and `window.__rv.getState()` (see HANDOFF.md section 7). To make golden files, run the same gesture sequence, then write those values as JSON to `tests/sky/golden/<feature>.json`. The native tests rebuild the same case and compare (0.1 mm on columns, exact counts).
- `g_dx.py`: screen geometry of videos 04 (Twist) and 41 (Follow path) for the Twist / Follow path rule -> `tests/sky/golden/dx_rule.json`

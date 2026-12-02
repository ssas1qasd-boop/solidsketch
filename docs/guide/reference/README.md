# Reference video: the crankshaft in 27 steps

`crankshaft_v27_web_720p.mp4` (7 min 15 s, 720 x 1560): the owner's recording of the web build v27 (DEV copy, "DEV · license skipped"
badge) building the crankshaft from the drawing CS-4L60 in 27 steps. The "01 / 27 ..." step banner is a video overlay, not part of the app.
Copy made for the guide on 2026-12-02 (scaled from 1080 x 2340, metadata removed).

Use it only as the reference for the "Project: crankshaft" chapter of the main user guide. The guide's pictures come from the native
app (plan gm), never from this video. Steps and targets: docs/V27-ADDITIONS.md section 3; the app's own result: tests/models/crankshaft-27steps.ss.

## Frames for the "Project: crankshaft" chapter (owner 2026-12-02)

The owner decided the project chapter takes its pictures from this video. Full-resolution frames (1080 x 2340) cut from the
original recording are in `crankshaft/`:
- `crankshaft/drawing/drawing_NNs.jpg`: the drawing CS-4L60 shown at the start of the video (11 sheets: front view, sections A-A and
  B-B, view C, throw phasing, 3D preview, key specifications, axial positions, parts list, build steps), one frame every few seconds
  as it scrolls.
- `crankshaft/steps/stepNN_a|b|c.jpg`: for each of the 27 steps, a frame at its start (a), its middle (b) and its end (c).
- `crankshaft/steps.json`: each step's number, title and its start/end second in the video.
Crop the phone status bar and the "DEV · license skipped" badge out of every picture.

## The full front view (owner 2026-12-02)

In the video the front view is wider than the phone and never slid to the right, so its right part is missing from every frame.
`crankshaft/drawing/front_view_full.png` (3504 x 2178) is the whole front view, rendered from the owner's own drawing file
(Crankshaft_CS-4L60.html, the same drawing, English labels). Use it in place of the cut front view.

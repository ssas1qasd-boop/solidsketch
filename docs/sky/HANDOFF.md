# Sky prototype: handoff notes for the native port

These notes go with the two plans (`SolidSketch_Sky_mode_plan.md`, `SolidSketch_Developer_mode_AI_plan.md`). The plans say what to build. These notes say where each behaviour lives in the HTML prototype, which numbers were tuned by hand, and what went wrong on the way, so the C++/Kotlin port matches the prototype the first time.

Reference: `solidsketch-sky.html` (artifact version 1795923616-838f, 2026-11-29), and the 45 videos `01_box.mp4` … `45_move.mp4`. Never read the HTML whole into a prompt; search it. It is about 166 KB.

## 1. Page layout

The page has four `<script>` blocks:

| Block | Starts at line | What it is |
| --- | --- | --- |
| 1 | 121 | Small helpers (`sh`, `dot`) |
| 2 | 154 | The box / Sky scene: body, deformers, copies, contact, CSG, hinge, bridge, lock, section, group, Move. Exposes `window.__ss` |
| 3 | 860 | The sketch scene: profiles (rectangle, circle, square, hexagon, polyline), Extrude / Revolve / Helical / Sweep / Loft, 2D copy and mirror. Exposes `window.__rv` |
| 4 | 1201 | The controller: handwriting layer, letter recogniser, command dispatcher `run()`, Delete (X), undo/redo, save/open/STL |

Rendering is WebGL with a depth buffer, plus a 2D overlay canvas `c` (box scene) and `rc` (sketch scene) for ink, labels, guides and the section fill.

## 2. Where each feature lives (block 2 unless noted)

| Feature (video) | Functions to port |
| --- | --- |
| Body and its axis frame | `rings()` builds the body as rings along the axis; `ctr`, `rotAbout`, `cam`, `proj` |
| Twist (04) | `startTwist`, `applyTwist` |
| Bulge / Bend (03), Bend from a point (06) | `startBend`, `applyBend`, `bendPts` |
| Neck, Taper, Stretch, Wave, Spin (02, 05, 07, 08, 19) | `applyShape` and the ring offsets inside `rings()` |
| Round, Shell (09, 10) | ring-shape logic inside `rings()` (the plan generalises this by slicing) |
| Copy, Array, Mirror, Polar (11, 13, 15, 16) | `makeCopy`, `pullCopy`; mirror and polar tools via `__ss.setMirror`, `__ss.polarTool` |
| Hole (17), Emboss (18) | `__ss.holeTool`, `__ss.embossTool` |
| Measure (20) | `__ss.measureTool` |
| Contact, slide, corners, top (35) | `bbox`, `mainBox`, `overlap`, `rayAt`, `rayBox`, `planeHit`, `FACE`, `settle`, `freeMove`, `stuckMove`, `sendTo` |
| Under the bottom end (36) | the bottom branch of `settle` |
| Push to cut (37) | `CSG` (a BSP port of csg.js, MIT), `boxFaces`, `growPocket`, `carve` |
| Hinge (38) | `rotV`, `rotP` (Rodrigues rotation), `patchQuad`, `startHinge`, `bakeHinge` |
| Bridge (39) | `bridgeBox`, `startBridge`, `bridgeMove` |
| Delete X (40) | block 4: `isCross`, `dxTwist`, `dxFinish`; block 2: `__ss.deleteAt` |
| Follow path (41) | `__ss.followPath` |
| Lock (42) | `lockMsg`, `mainLock`, `cp.lock`, timer types `lockhold` / `cplock` |
| Section view (43) | `secFaces`, `secPlane`, overlay fill of the cut loops (even-odd) |
| Group (44) | `quickTap`, `toggleGroup`, `groupBox`, `moveGroup`, `spinGroup` |
| Move (45) | `mvAxis`, `lineT`, `mvTarget`, `mvStart`, `mainStep`, `moveMain`; overlay guides in the draw loop |
| Sketch profiles and solids (22 to 34) | block 3: `setRect`, `setProf`, `ngon`, `circPts`, `earTris`, `convex`, `build`, `capF`, `side`, `startSpin`, `finishStroke` |

## 3. Letters and the recogniser (block 4)

- **How a command starts:** one finger held still for 250 ms (`performance.now()-a.t>=250`) is the anchor. The other finger writes the letter beside it.
- **When it is read:** 1 s after the last stroke (`setTimeout(finish,1000)`), or when the anchor lifts. While a letter is still being written, a pending command waits (see P and M below).
- **How it is read:** `$1`-style templates in `TPL` (`resample`, `norm2`, `recognise`) plus structural rules: `isEx` (a cross with a part to its left = Ex), `isCross` (X), and the H / T / F shapes.
- **Letters handled in `run()`:** 4, 6, A, B, C, D, Ex, F, G, H, I, L, M, N, O, P, PL, Q, R, S, T, U, V, W, X, Y, Z.
- **Names (`NAMES`):** L Line, R Rectangle, C Copy, Ex Extrude, B Box, N New, S Save, O Circle, 4 Square, 6 Hexagon, G Open, P STL, PL Polyline, H Help, Z Reset, F Fit, T Top view, U Undo, M Mirror, A Polar array, W Sweep, Y Loft, Q Hole, I Emboss, V Wave, D Measure.
- **Two-letter commands:**
  - P alone is STL after a short wait (`setTimeout(stl,…)`). The timer restarts while another letter is being written, so P then L gives Polyline instead.
  - M sets a pending state. M then R (or L) = Mirror; M then V = Move.
  - Z then A (Axis) is decided in the plan but not built in the prototype yet.
- **Delete X:** hold a finger on the thing, write X. The writing finger's events are kept away from the body. If the first stroke curves (more than 90 px of path, more than 0.5 rad of turning) on the main body, it is handed back to Twist (`dxTwist` replays the events with `window.__rp` set). The X must start on empty space.
- **Test:** every letter must pass 20 out of 20 noisy synthetic tries (`t_rec.py`).

## 4. Numbers tuned by hand (keep them, or retune on the phone and write down why)

| What | Value | Where |
| --- | --- | --- |
| Anchor hold before writing | 250 ms | block 4 |
| Read the letter after the last stroke | 1,000 ms | block 4 |
| Lock: hold on a body | 900 ms | `lockhold` / `cplock` |
| Tap vs drag | 8 px of movement | many pointer handlers |
| Double tap distance | 50 px | box scene |
| Quick tap for group | under 300 ms and under 10 px | `quickTap` |
| Move: axis snap angle | 12° between the drag and the axis on screen | `MV_SNAP` |
| Move: axis seen end-on is ignored | under 8 px of screen length per unit | `mvAxis` |
| Move: lift step | 0.01 | `mvTarget` |
| Move: copy position rounding on release | 0.01 | pointerup of `mvcopy` |
| Move: body step size while moving | 0.05 (so collisions are caught) | `moveMain` |
| Free copy collision substeps | a quarter of the copy's smaller side | `freeMove` |
| Grid step shown under a moving body | `dist/18` rounded to 1, 2, 5, 10 | `mvStep`, `grid` |
| Contact: side to top hysteresis | 3% drop | `settle` |

## 5. Things that went wrong, and the fix (do not repeat them)

- **Drag after a corner wrap amplified the motion.** Fix: a drag ends whenever the copy changes face (`stuckMove` sets the pointer type to none).
- **Side-to-top flicker at the top edge.** Fix: hysteresis (3% drop) before moving onto the top face.
- **The drag that makes contact kept pushing.** Fix: the contact drag ends at the moment of contact.
- **Second cut left paper-thin slivers.** Pocket faces were coplanar with the body faces. Fix: `growPocket` pushes coplanar faces slightly outside the body before the boolean.
- **A hollow copy cut like a solid.** Fix: a hollow copy cuts with its box (`boxFaces(copyBox)`), like a punch.
- **Hinge pin stuck on after release.** Fix: decrement the pin count on every release.
- **Undo did not restore copies.** Fix: undo state holds copies (with `src`, `rot`, `lock`, `grp`), pockets, bridges and the main lock.
- **Delete X triggered Twist or Bend.** Fix: stop the writer, and hand the stroke to Twist only by curvature (rule in section 3).
- **Copies and bridges counted as empty space** (so letters started on them). Fix: `emptyAt` = not on the body and not on any copy or bridge.
- **Section line read on the ground removed everything** (the line was behind the body). Fix: read the screen line at mid-height of the body.
- **Section caps filled the open tube.** Fix: clip the faces by the plane and fill the cut loops on the overlay, even-odd.
- **Group ran away.** The camera followed the body origin. Fix: when the group moves, move the camera pan by the opposite amount. Move does the same.
- **Identifier clash:** a variable named `section` clashed with an existing one; it is `secPlane`.

## 6. Known limits of the prototype (the plan fixes them in the port)

- Contact uses bounding boxes, not real geometry.
- Copies do not collide with each other.
- Pockets do not follow later deformations.
- Bridges are axis-aligned boxes.
- One group only.
- Section view is vertical only.
- The prototype's up axis is y (green in the triad). In SolidSketch native it is Z.
- Nothing has been tested on a real phone. Every feature was checked only with simulated touches.

## 7. Hooks used by the test scripts

`window.__ss` (box scene) includes: `faces`, `copy`, `busy`, `tool`, `lineTool`, `setMirror`, `polarTool`, `holeTool`, `moveTool`, `embossTool`, `waveTool`, `measureTool`, `endTool`, `onBody`, `faceVis`, `contact`, `copyScreen`, `boxScreen`, `projW`, `section`, `sectionOn`, `locked`, `targetAt`, `followPath`, `noPress`, `deleteAt`, `hingeU`, `grabAt`, `screenBox`, `spinBy`, `getState`, `setState`, `view`.

`window.__rv` (sketch scene) includes: `view`, `faces`, `canCopy`, `copyRect`, `hasBody`, `copy`, `getState`, `setState`, `hitAt`, `lineMode`, `mirrorTool`, `pathTool`, `loftTool`, `measureTool`, `extrude`, `rectMode`, `ngonMode`, `circleMode`, `polyMode`, `ptype`, `clearRect`, `hasRect`, `fit`, `cancelStroke`, `setEmpty`.

The golden harness should dump state through `getState()` and the face lists (`faces`) after each scripted gesture.

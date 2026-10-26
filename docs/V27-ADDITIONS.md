# Web build v27: what is new, and what goes into the plan

Owner review 2026-10-26. Sources:
- The owner's file `solidsketch_v27_dev.html`, compared line by line with `reference/solidsketch_v25.html`.
- The owner's phone video (7 min): the crankshaft CS-4L60 built in 27 steps with the v27 web build.

**Warning:** `solidsketch_v27_dev.html` is the owner's DEV copy. It shows the "DEV · license skipped" badge and has no license gate. Never put it in the repo, in `reference/`, or in an APK. To refresh the web build, the owner must give the normal v27 file (with the gate). Until then, `reference/` stays on v25.

**Done 2026-10-26:** the owner gave the normal v27 (`Claude outputs/solidsketch_v27.html`, with the gate). Checks passed (DEV marker 0, gate script byte-identical to v25, `grep -c text/x-locked` = 12 as in v25). It is now `reference/solidsketch_v27.html` and the APK asset; v25 stays in `reference/` for history.

## 1. New in v27 (not in v25)

| # | Feature | v27 behaviour | Where in the native plan |
|---|---|---|---|
| 1 | Save / Open model (.ss) | Menu (⋮) > "Save model as .ss…" / "Open model (.ss)…"; Ctrl+S, Ctrl+O; drop a .ss file on the page. A .ss file holds every body, the sketch, kept sketches, profiles and paths. Its form: header `{format:"solidsketch", version:1, app, unit, name, savedAt, doc}`, gzipped. Bodies are serialized meshes. Open also accepts plain JSON. A file saved by a newer version is refused. | **M7**. The native app should read and write the **same .ss format**, so files move between the web and native apps. Check the body encoding (`C.serialize` / `C.deserialize`) before designing. |
| 2 | 2D camera button | A round camera button marked "2D", at the right above the panel, shown while sketching. It turns the view back to look straight at the sketch plane. Toast "2D view · <plane>". | **M5, step 5.7** (with sketch on a face). |
| 3 | Auto view turn | Picking a sketch plane, a face or an offset plane turns the view face-on (2D). The user can orbit to 3D at any time. Menu (⋮) > "Auto view turn: on/off" (saved). | **M5, step 5.7.** Native already turns the view on a plane pick (owner decision 5.1b). Add the face and offset-plane cases, plus the menu switch. |
| 4 | "New body" chip in Extrude | "New body ✓": the drag makes a separate body even through the part (a tool body). In v27 it resets after each extrude. | **Already in native (5.5)** as Auto / New body / Add / Cut. **Owner decision 2026-10-20: the chosen mode stays.** Keep it so. |
| 5 | Exact-engine meshing | Finer curves (angle limit 0.03) and a larger phone budget (150k triangles). | **M8 (OCCT).** Use these numbers as the starting point. |
| 6 | Face and edge detection | Thin slivers along an edge are no longer split into their own faces. Edge picking also tests the triangle's box, so long triangles of a big flat face are found. | **M6** (face and edge picking) and **5.7** (tapping a face). |

## 2. Sketch on a body face (owner wants it now, like the web build and the video)

From the v27 help:
- **Sketch plane:** "Tapping a body face makes that face the plane instead."
- **Offset plane:** "From a flat face (Offset plane in the face panel) or from the current sketch plane (next to Change plane): a see-through plane appears parallel to it — set Distance (it moves live), then Sketch to draw on it. The previous sketch stays on screen."
- **Snapping:** "Every sketch tap snaps to endpoints, midpoints and intersections of your lines and of the face's edges; near an edge, the line lands exactly where it meets that edge."
- **Extrude:** "Drag outward on a face to add, inward to cut."
- **Splitting a face:** "Draw lines from edge to edge across a face and the face is divided into regions; pick a distance and Add, Cut or New body applies to those regions."

Seen in the video (every step of the crankshaft uses it):
- "Offset plane +22 › Sketch": a typed offset, entered on the keypad (OFFSET 14 mm, 8 mm, 162 mm, -77 …).
- The Offset panel has a Distance slider, "Type offset (…)", Sketch and Cancel.
- The panel shows "Sketch plane: Offset plane (-143 mm)".
- "Sketching on a face of Extrusion 2 — tap Change plane to go back".
- Steps 20 and 22 sketch on a flange face and on a face 5 mm before the nose, then use New body and drag back to make holes.

## 3. The crankshaft walkthrough as the end-to-end test

The video builds a full part in 27 steps:
- Offset planes, circles with typed diameters, Arc line type.
- Extrude and Revolve (nose and seal step).
- Mirror (X = 0 plane), Union (keep originals off).
- Fillet R2.5 on 18 edges (Auto fillet), Chamfer 1 mm.
- Move/Rotate with Copy, typed axis values and Rotate° (6 × M8 holes on PCD 75).
- Subtract of 10 tool bodies, Save, then Open crankshaft.ss.

Final result: one body, 350 long, Ø110 swing, 1113 cm³, about 8.7 kg in steel.

**Proposal:** at the end of M9, the native app must build this crankshaft with the same 27 steps. Same body count and volume within 0.1 %, and the .ss file opens in both apps. This becomes the parity acceptance test, together with FEATURES.md.

Note: the step banner seen in the video ("01 / 27 Main journal M1 …") is **not** in the v27 html. It was made for the video (screen overlay). Do not build it unless the owner asks.

## 4. Changes to the plan

- **M5:** 5.7 = sketch on a body face + offset plane (from a face or the current plane, typed distance) + 2D camera button + Auto view turn switch. 5.8 = H/V constraints + web comparison + test part (the old 5.7). The face row in M9 moves to 5.7 (changes decision D3).
- **M6:** better face and edge picking (v27 sliver and box tests).
- **M7:** Save / Open the .ss format, the same as web v27 (both directions).
- **M8:** OCCT meshing numbers from v27.
- **M9:** add the crankshaft 27-step test as the final parity check.
- **Web refresh:** when the owner gives the normal (non-DEV) v27, refresh `reference/` and the APK assets (gate check, no DEV marker), and update FEATURES.md with a v27 column.

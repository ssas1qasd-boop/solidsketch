# Loft step (L, before K9): plan

Owner 2026-11-30: Loft must behave like the Shapr3D Loft tutorial (behaviour, not UI); in Sky it stays a gesture.
Status: plan for the owner's OK. Nothing below is coded yet.

## First check (done): does ss_loft (Smooth) pass through 3+ profiles?
Yes. A standalone host check (not committed) on `ss_loft(..., smooth=1)`:

| Case | Result |
| --- | --- |
| vase: circles r 10 @0, r 20 @10, r 8 @25 | closed solid; the body passes exactly through r 10 / 20 / 8 at z 0 / 10 / 25 |
| 4 profiles: r 10 @0, 18 @8, 6 @20, 12 @30 | closed; exact at all four |
| circle r 10 -> square 20 -> circle r 10 | closed; the middle ring is the square (x -10..10, corner r 14.14) |
| the vase given top first | the same body (order reversed is fine) |
| offset centres (an S) | closed; passes through the shifted middle circle |
| hexagon -> circle (48) -> pentagon | closed; exact at all three |

So **the Sky bug is in what Sky passes**: `SkySketchTool.build` sends two profiles only (the rectangle and `extra[0]`), at
one height (`loft`), always **Straight** (`smooth = false`). Profiles have no level, so a vase cannot even be drawn.
What ss_loft lacks: guide rails (3) and tangent ends (4); with 2 profiles "Smooth" is straight.

## Steps (each: a host / JVM test that fails first, then passes; then emulator clips)
Host cases in a new block **1700-1799** (RANGES.md); JVM in `SkyLoftTest`; emulator plan word `loft`.

**L1: profiles at levels, Smooth by default (Sky)**
- A profile gets a level (mm above the ground). Gesture: hold a profile (or its copy) and drag up/down = its level,
  with the Extrude lift scale and snaps, live value "H 12 mm" as the HTML's.
- `Y` + drag up: Loft through all profiles in level order (2 or more), **Smooth**; `Y` written twice = **Straight**.
  Drag up still works for the two-profile case of video 29 (the copy's level = the drag), so video 29 is unchanged.
- Tests: JVM: three rectangles at 0 / 10 / 25 give `Solid.Loft` with 3 rings at those levels and smooth = true
  (fails: today one height, two profiles); host 1700: the vase passes through its 3 radii (pins the check above).

**L2: profiles of different shapes**
- Any closed profile at any level: rectangle, circle, polygon (Ex hexagon etc.), polyline, copies of them. Smooth change
  between them (ss_loft resamples by arc length and aligns the start; check the twist).
- Tests: host 1701 circle -> square -> circle (middle ring square, no twist: the seam turns < 5 deg); JVM: a circle at 0
  and a hexagon at 20 make one Loft (fails: Sky lofts only the rectangle + its copy).

**L3: guide rails**
- Native: `ss_loft_rails(profiles, rails...)`: each ring between profiles is scaled / moved in its plane so its extreme
  point toward each rail lies on the rail (1 rail: uniform scale about the ring centre; 2+: per side). New C API, the
  old `ss_loft` unchanged.
- Sky: with the profiles shown, a stroke beside them (after `Y`) becomes a rail: drawn on the vertical plane through the
  loft axis that faces the camera; it must span the profiles' levels (else flash "Draw the rail from the bottom profile to
  the top one").
- Tests: host 1702: two equal circles r 10 at 0 and 30, a rail bulging to r 20 at 15: the radius at z 15 is 20 (fails:
  no rails); JVM: a stroke beside the profiles becomes the Loft's rail.

**L4: from a face of a body, tangent end**
- Native: `ss_loft_ends(...)`: the first / last span is a Hermite span whose end tangent is the face normal times a weight
  (default 1, the profile spacing); the face's loop is the start profile. Result joined to the body (Manifold union).
- Sky: with `Y` on, tapping a flat face of a body takes it as a profile (its outline, its plane); a second tap on another
  body's face lofts face to face (the bottle neck). A drag on the tapped face changes the weight (live "Tangent 1.0").
- Tests: host 1703: loft from the top face of a cylinder r 10 to a circle r 5 15 mm above, tangent: the side leaves the
  cylinder at < 1 deg (fails: today the side meets the cylinder at a kink); host 1704: face to face between two cylinders: one closed body.

**L5: editable**
- The Loft keeps its inputs (profiles with levels, rails, face references, Smooth / Straight, weights) as the body's Sky
  sketch state, like Revolve / Sweep now: moving a profile or its level rebuilds the body live; undo / redo, and the .ss
  file keep them (opened again, still editable).
- .ss: the new fields go in the Sky part of the body, which the web v27 app ignores (it opens the body as a mesh). To
  check in both apps.
- Tests: JVM: move the middle profile 5 mm up -> the body's ring follows; .ss save / open keeps the levels (fails today).

**Emulator + clips (`loft` plan):** vase from 3 levels; circle -> square; with a rail; bottle neck face to face; edit a
level. Each clip beside the matching part of the reference video (its own seconds). APK as the next versionCode.

## Open for the owner
1. Straight option: `Y` twice. OK?
2. Rail plane: the vertical plane through the loft axis facing the camera. OK?
3. Tangent weight by a drag on the tapped face, default 1. OK?
4. The reference video also twists profiles and lofts between tilted (non-level) profiles; tilted profiles need
   sketching on a tilted plane (5.7 offset plane). Proposed: not in this step (later, with sketch on a face).

## After this step
The overlays step (owner 2026-11-30, `Sky_overlays_images.zip`: 36 overlays + markers A, B, C), then K9.

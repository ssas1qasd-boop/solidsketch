# Fillet waves (owner's test.ss, 2026-11-16): cause, fix, results

## Cause (measured)
- test.ss: one body, a R 0.5 fillet between a flat top and a curved wall made of small flat triangles (a turned face bends its walls).
- Not the normals alone and not the spacing: the **geometry** has a ledge. Every fillet triangle is at least 15 degrees from the top
  (none between 0 and 15); the triangles along both tangent lines are 0.0255 mm wide at about 19 degrees = exactly 5 % of R.
- Why: next to a face that is not flat, the web algorithm pushes the whole fillet profile off by `clear` = 3 x the gap between the line
  joining two sections' tangent points and the face (capped at 5 % of R). On the faceted wall the cap is reached, so the arc is shifted
  as a whole: R effectively 0.433 instead of 0.5, and a step at both tangent lines (the waves in the shading).
- Second, smaller cause (shading): once the fillet leaves the wall tangentially they are one face, and a large wall triangle touching the
  fillet's edge took the fillet's turned normals (bright triangles).

## Fix (sscore)
1. `fillet_tools.cpp`: the push fades to zero at both ends of the profile (sin), so the fillet leaves its faces tangentially.
2. `fillet_tools.cpp`: sections are made denser (up to 3 halvings, at Apply only) while that makes the gap clearly smaller; where it does
   not (a faceted cylinder: denser sections only see its facets) the best spacing is kept. Live preview: unchanged spacing.
3. `surfaces.cpp` (shading, web rebuildShading): a corner's normal averages only the same face's triangles within 30 degrees of its own.
Flat faces (box edges) are untouched (no push there before either); chamfers unchanged.

## Results
| Case | Measure | Before | After |
|---|---|---|---|
| test.ss as saved (old fillet) | creases 6-45 deg / largest | 127 / 21.5 deg | (file keeps the old fillet; the test checks the measure finds it) |
| warped faceted wall, R0.5 (native rebuild of test.ss) | smallest fillet-to-top angle | 16.3 deg (ledge) | 1.8 deg (tangent) |
| same | section radius (x = 0.5 .. 3.5) | 0.433 | 0.4986 .. 0.5009 |
| same | worst distance from the ideal arc | 0.006 mm | 0.0003 mm |
| same | creases 6-45 deg / largest bend | 72+ / 20.5 deg | 0 / 4.5 deg |
| same | worst corner normal vs its triangle (shading) | bright triangles | under 31 deg (test) |
| slanted edge (body turned 30 deg) | creases | — | 0 |
| short 4 mm edge, R0.3 | creases | — | 0 |
| Conic rho 0.5 | creases | — | 0 |
| corner, two edges | closed solid | yes | yes (the two fillets cross at a crease, as before) |
| chamfer 0.5 next to the wall | closed solid | yes | yes |
| cylinder rim r5 R1 (faceted 64-gon) | volume error vs analytic | 0.05 % | 0.04 % |
| all host tests | | 117 | 124 passed, 0 failed |

Picture: `docs/fillet-smooth-before-after.png` (test.ss as saved; the native rebuild with the old code; the same with the fix, same view).
test.ss itself cannot be filleted again: it holds only the result, not the body before the fillet.

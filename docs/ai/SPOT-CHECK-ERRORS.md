# Errors found and fixed (AI plan, Phase 1 on)

Each row: what was found, the attempts (each a different approach), the fix, the test that failed first.

| # | Found by | Problem | Attempts (why each failed) | Fix | Test |
|---|---|---|---|---|---|
| 1 | factory, DeepCAD 0071/00718514 | A body read back from its .ss had 78.54 mm³; built 82.81 (exact area 82.82 mm² × 1 mm). The app's Open uses the same path. | (a) checked Simplify in `ss_mesh_decode`: off, still 78.54, so not the cause. (b) split points by fans joined only through two-triangle edges: fixed 0071 but broke 0015 and 0028 (no longer closed solids), because the two ends of an edge could be split differently. (c) pair triangles by angle round the edge: 0071 failed again, because some "four-triangle" edges were welded slivers (a, b, a) and others were coplanar ties. | `ss_mesh_encode`: drop triangles with a repeated point; at an edge with more than two triangles sort them by angle (ties: closing before opening), pair across the solid, copy points per fan joined through those pairs (as the web build's Manifold mesh keeps a pinch). | `SsRoundTripTest` (0071, 0015, 0028): 78.54 before, 82.82 after |
| 2 | factory, DeepCAD 0096/00969646 | A 61 m model stopped the converter with an exception. | – | Skipped with the reason "over the app's 10 m size". | factory skip count |

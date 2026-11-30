// Sky mode (M10, docs/sky/MAPPING.md): the C API of the Sky engines in sscore. Shared engines (K2): axis and frame,
// refinement, per-vertex deformers along the axis. Later: the slicer (K4), contact (K7), the section plane (K8).
// The prototype (reference/sky/solidsketch-sky.html) has y up; SolidSketch has Z up. Lengths in mm.
#ifndef SSCORE_SKY_H
#define SSCORE_SKY_H
#include "sscore.h"
#ifdef __cplusplus
extern "C" {
#endif

/** "skycore <version> (<milestone>)". */
const char *sscore_sky_version(void);

/* The body's axis frame, SKY_FRAME doubles: origin[3] (the bottom end: the axis' lowest point, at the middle of the
   body across), t[3] (the axis, unit), u[3], v[3] (across, unit, v = t x u), length (bottom end to top end).
   axis: -1 = the body's longest extent along X, Y or Z (Z first on a tie, then Y), 0 / 1 / 2 = X / Y / Z (the
   Extrude direction, or Z then A). u: X axis -> Y, Y axis -> Z, Z axis -> X. Returns 1, or 0 for no body. */
#define SKY_FRAME 13
int sscore_sky_frame(const ss_mesh *m, int axis, double out[SKY_FRAME]);

/* Refinement by slicing (the prototype's rings): planes across the axis every frac x length (1/64 if frac <= 0), and at
   the n_extra places extra[] (s, 0..1: the deformers' own kinks, a twist's start), cut every triangle into the pieces
   between them; the body stays closed with the same volume. A box with 12 triangles cannot twist; a refined one can.
   NULL if the body is not a mesh. */
ss_mesh *sscore_sky_refine(const ss_mesh *m, const double frame[SKY_FRAME], double frac, const double *extra, int n_extra);
/* The places the stack needs cut at (a twist's start): up to max values of s into out; returns how many. */
int sscore_sky_kinks(const double *p, int np, double *out, int max);

/* The slice spacing (frac for sscore_sky_refine) the stack needs so that a straight edge between two slices stays
   within tol mm of the deformed surface (twist: the sagitta at the body's largest radius); at most 1/64, at least 1/4096. */
double sscore_sky_frac(const ss_mesh *m, const double frame[SKY_FRAME], const double *p, int np, double tol);

/* The deformer stack: ops one after the other in p (np doubles), each [code, args...], applied to every vertex by its
   place along the axis s = 0 (bottom end) .. 1 (top end) and across (a, b) on u, v, in the prototype's order (scale,
   twist, wave, bend and offsets, spin). K2:
     SKY_OP_TWIST t0 th : rings above s = t0 turn about the axis by th x clamp((s - t0) / (1 - t0), 0, 1) rad (HTML
                          applyTwist; t0 at most 0.95), right-handed about t. */
#define SKY_OP_TWIST 1
/* Every point (n x 3 doubles in pts) moved by the stack into out (may be pts). Returns 1, or 0 for a bad stack. */
int sscore_sky_points(const double frame[SKY_FRAME], const double *p, int np, const double *pts, int n, double *out);
/* The body moved by the stack (refine it first). live = 1: no closed-solid check (the preview while a finger moves);
   live = 0: checked by Manifold, NULL with SS_ERR_INVALID "The result is not a closed solid" if it fails. */
ss_mesh *sscore_sky_apply(const ss_mesh *m, const double frame[SKY_FRAME], const double *p, int np, int live);

/* ---- The Sky layer (K2, MAPPING.md section 2; frozen interface 4) ----
   A body = base mesh + skyOps. One op: its type, its axis (a frame as sscore_sky_frame gives; only the direction t is
   kept as data: origin, u, v and length are made again from the base at every evaluation, so edits that change the
   base keep the op relative), its region and its parameters:
     SKY_OP_TWIST : region[0] = t0 (the twist starts there, 0..0.95), region[1] = 1; p[0] = th (total angle, rad).
   K3 / K4 add their types here (documented the same way).
   ---- K4 (agent B): the slicer ops (section effects; no inverse; MAPPING section 4). They rebuild the body from slices
   across the axis, so the parent map gives -1 for faces that exist only in their result (Shell's inner walls and floor,
   Hole walls, Emboss ribbons: not pickable for normal edits, decision 1) and the nearest base triangle for Round's
   rebuilt outside (base faces that survive keep their triangle). Zero amount = the body unchanged.
     SKY_OP_ROUND  : region[1] = 1; p[0] = rr (0..1, HTML round): every region of every slice opened by rr x its half
                     width (convex corners become arcs; 1 = a square turns into a circle, HTML section(rr)).
     SKY_OP_SHELL  : p[0] = wall (mm): hollowed, the inner wall the slice shrunk by the wall (miter: square corners stay
                     square, HTML inner()), a floor of the same wall at the bottom end, open at the top end.
     SKY_OP_HOLE   : p[0] = radius (mm): a round hole along the axis at the middle across, through the whole length.
     SKY_OP_EMBOSS : one stroke piece of raised ribbons on the top end: region[0] = points (2..4), region[2] = width (mm),
                     region[3] = height (mm); p[0..7] = (a, b) per point, mm across the top end on the frame's u, v
                     (from the middle across). A long stroke = several ops in a row, each starting at the last point. */
#define SKY_OP_ROUND 40
#define SKY_OP_SHELL 41
#define SKY_OP_HOLE 42
#define SKY_OP_EMBOSS 43
typedef struct sky_op { int type; double axis[SKY_FRAME]; double region[4]; double p[8]; } sky_op;

/* The frame of a body along a given direction dir (unit not needed): origin = the bottom end (lowest point along dir),
   at the middle across; u = the world axis least parallel to dir made perpendicular (X, else Y), v = t x u. 1 / 0. */
int sscore_sky_frame_dir(const ss_mesh *m, const double dir[3], double out[SKY_FRAME]);

/* The shown mesh = base -> refined (sliced along every op's axis, at its spacing for tol mm and its kinks) -> ops in
   order, per vertex. live = 1: no closed-solid check (the preview while a finger moves); live = 0: checked by Manifold
   (NULL, SS_ERR_INVALID "The result is not a closed solid" if it fails). The triangles keep their order: *parent (may
   be NULL; malloc'ed, ss_free) gets, per shown triangle, the base triangle it lies on (ss_mesh_render_data order). */
ss_mesh *skycore_eval(const ss_mesh *base, const sky_op *ops, int n, int live, double tol, int **parent);
/* Points of the shown space taken back to the base space through the inverse of the deformers (MAPPING section 4:
   picks and tools). Twist is exact. Returns 1, or 0 when an op has no inverse (slicer ops: the points are kept). */
int skycore_inverse_points(const ss_mesh *base, const sky_op *ops, int n, const double *pts, int count, double *out);

/* Points of the base space moved into the shown space by the ops (the forward map: edge chains drawn and picked on
   the shown body). Returns 1, or 0 for an op type this build does not know (the points are kept). */
int skycore_forward_points(const ss_mesh *base, const sky_op *ops, int n, const double *pts, int count, double *out);

/* ---- 2D on slices (M10 Fix 2: Clipper2, the same copy as Manifold's CrossSection) ----
   Loops: nloops closed polygons, counts[i] points each, x y pairs in pts (mm); outer loops counter-clockwise, holes
   clockwise (any order: the result is by the non-zero rule). */
#define SKY_JOIN_ROUND 0
#define SKY_JOIN_MITER 1
/* The region offset by delta mm (> 0 grows the outer loops and shrinks the holes, < 0 the opposite) with round or miter
   joins (miter_limit as Clipper2: times delta, at least 2; arc_tol mm, 0 = 0.01). *out_pts gets x y pairs, *out_counts
   the points per loop, both malloc'ed (ss_free); returns the number of loops (0 = empty), or -1 on bad arguments. */
int sscore_sky_offset(const double *pts, const int *counts, int nloops, double delta, int join, double miter_limit, double arc_tol,
                      double **out_pts, int **out_counts);
/* Signed area of loops (counter-clockwise positive), mm2. */
double sscore_sky_area(const double *pts, const int *counts, int nloops);
/* The same offset through Manifold's CrossSection (round joins): its area, to check the one Clipper2 in both. */
double sscore_sky_cross_section_offset_area(const double *pts, const int *counts, int nloops, double delta);

#ifdef __cplusplus
}
#endif
#endif

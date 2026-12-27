/* Clay (docs/CLAY.md, owner 2026-12-27): a body shaped by a control cage (3ds Max Editable Poly + TurboSmooth), and the
   lattice on a part of a body. A cage is an array of doubles:
     points, faces, creases, then x y z of each point, then each face as its point count and its points (counter-clockwise
     from outside), then each crease as point a, point b, sharpness (0..10).
   Every function returns NULL (0) with a message for the person in err when it cannot do what was asked. Free cages with
   ss_free, bodies with ss_mesh_free. */
#ifndef SS_CLAY_H
#define SS_CLAY_H

#include "sscore.h"

#ifdef __cplusplus
extern "C" {
#endif

/* A starting cage. SS_CLAY_BOX: a = min corner, max corner, parts along x, y, z (9). SS_CLAY_BALL: a = min corner, max
   corner, parts a side (7). SS_CLAY_CYLINDER: a = base centre, axis (its length = height), radius vector, sides, rings (11). */
enum { SS_CLAY_BOX = 0, SS_CLAY_BALL = 1, SS_CLAY_CYLINDER = 2 };
double *ss_clay_make(int kind, const double *a, int na, int *count, char *err, int err_cap);
/* The body's own flat faces as a cage (triangles joined to four-sided faces where they fit). */
double *ss_clay_from_mesh(const ss_mesh *m, int *count, char *err, int err_cap);
/* An edit. SS_CLAY_EXTRUDE: ids = faces, moved along their normals by v (below 0: a hollow). SS_CLAY_INSET: ids = faces,
   their border moved inwards by v. SS_CLAY_RING: ids = an edge (2 points), a new ring across it at v (0..1).
   SS_CLAY_DIVIDE: ids = faces (none: all), each cut into four; all with v = 1: the
   new points smoothed too, so the body smoothed once less is exactly the one before. SS_CLAY_CREASE: ids = edges (2 points each), sharpness v.
   SS_CLAY_BRIDGE: ids = faces in two separate places with as many points round each: both taken off, their borders joined.
   SS_CLAY_OUTLINE: ids = faces, their border moved outwards by v (below 0: inwards), no new faces. */
enum { SS_CLAY_EXTRUDE = 0, SS_CLAY_INSET = 1, SS_CLAY_RING = 2, SS_CLAY_DIVIDE = 3, SS_CLAY_CREASE = 4, SS_CLAY_BRIDGE = 5, SS_CLAY_OUTLINE = 6 };
double *ss_clay_edit(const double *cage, int n, int op, const int *ids, int ni, double v, int *count, char *err, int err_cap);
/* Where the body smoothed level times passes for each point of the cage: x y z per point (count = 3 x points). */
double *ss_clay_on_surface(const double *cage, int n, int level, int *count, char *err, int err_cap);
/* The ni points ids moved until the body smoothed level times passes through to (x y z each; NaN: that one stays free). */
double *ss_clay_fit(const double *cage, int n, int level, const int *ids, const double *to, int ni, int *count, char *err, int err_cap);
/* The body a cage stands for, smoothed level times (0..5; 0 = the cage's own flat faces). */
ss_mesh *ss_clay_mesh(const double *cage, int n, int level, char *err, int err_cap);

/* m with the triangles that touch the box (min corner, max corner) cut until no edge there is longer than max_edge; the
   rest of the body keeps its triangles and the shape does not change. Over max_tris: a longer edge, *capped = 1. */
ss_mesh *ss_mesh_refine_part(const ss_mesh *m, const double box[6], double max_edge, int max_tris, int *capped);
/* How much p follows a lattice on the part inside box: 1 inside, falling smoothly to 0 at the box's sides over soft, 0
   outside. A side whose bit is set in open (-x, +x, -y, +y, -z, +z) has no border. */
double ss_part_weight(const double box[6], double soft, int open, const double p[3]);
/* ss_mesh_lattice_ex on the part inside box only: every point moves by the lattice's displacement times its weight. */
ss_mesh *ss_mesh_lattice_part(const ss_mesh *m, const int n[3], const double frame[12], const double *rest, const double *moved,
                              const double box[6], double soft, int open, double tension, double continuity, char *err, int err_cap);
/* The same for np points (x, y, z each), in place. Returns 1, or 0 for bad sizes. */
int ss_points_lattice_part(double *pts, int np, const int n[3], const double frame[12], const double *rest, const double *moved,
                           const double box[6], double soft, int open, double tension, double continuity);

#ifdef __cplusplus
}
#endif
#endif

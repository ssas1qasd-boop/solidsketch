// Step 8.5: STEP export (AP214, millimetres) on OpenCASCADE. C API; built only where OCCT is available.
// Each body becomes one solid: the mesh -> B-rep recovery of step 8.1 (ss_brep_from_mesh) gives true planes, cylinders,
// spheres, cones and tori where the mesh has them; every other face (fillets made on the mesh, shells, free-form,
// lattice-deformed bodies) stays faceted (one planar face per triangle). If the recovery fails, the body is written
// fully faceted (its triangles sewn into a closed shell).
#ifndef SS_STEP_H
#define SS_STEP_H
#include "sscore.h"
#ifdef __cplusplus
extern "C" {
#endif
typedef struct ss_step ss_step;
typedef struct ss_step_body {
    int exact;           /* 1: every face a true surface (plane, cylinder, sphere, cone, torus) */
    int true_faces;      /* faces written as true surfaces (filling surfaces included) */
    int filled_faces;    /* of those, free-form blends written as a filling surface through the face's edges (not triangles) */
    int faceted_faces;   /* mesh faces left faceted */
    int faceted_tris;    /* triangles written as planar faces */
    int fallback;        /* 1: the recovery failed, the whole body was written as its triangles */
    double volume;       /* volume of the solid written (exact surfaces: the true volume) */
    double volume_mesh;  /* volume of the body's mesh */
    char err[200];
} ss_step_body;
ss_step *ss_step_new(void);
void ss_step_free(ss_step *s);
/* M8 gap 4: a cancel token (may be NULL) that ss_step_add polls; once requested, ss_step_add stops and returns 0 with
   err "Cancelled". A cancelled writer must not be written: free it. */
void ss_step_set_cancel(ss_step *s, ss_cancel *c);
/* Adds one body as one solid. 1 on success (b filled; may be NULL), 0 if even the faceted fallback failed. */
int ss_step_add(ss_step *s, const ss_mesh *m, ss_step_body *b);
/* Writes the file: AP214 (AP214IS), unit mm. 1 on success; err (may be NULL) gets the reason otherwise. */
int ss_step_write(ss_step *s, const char *path, char *err, int err_cap);
/* AI agents (owner 2026-12-03, "+" > Files): the solids of a STEP file as meshes (each with ss_brep_to_mesh, 150 000
 * triangles at most); writes up to [max] handles into [out] and returns how many (0 and [err] if none). */
int ss_step_read_meshes(const char *path, ss_mesh **out, int max, char *err, int err_cap);
/* Reads a STEP file back (host tests): solids, total volume, bounding box (min x y z, max x y z). 1 on success. */
int ss_step_read_info(const char *path, int *solids, double *volume, double bbox[6]);
#ifdef __cplusplus
}
#endif
#endif

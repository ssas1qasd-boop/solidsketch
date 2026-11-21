// Step 8.5: STEP export on OpenCASCADE (AP242, millimetres). C API; built only where OCCT is available.
// Every body becomes one solid: its B-rep is recovered from the mesh (ss_brep_from_mesh: true planes, cylinders, cones,
// spheres, tori where recognised); a body that cannot be recovered (for example a Lattice body) is written as a faceted
// solid (one planar face per triangle), so nothing given is left out.
#ifndef SS_STEP_H
#define SS_STEP_H
#include "sscore.h"
#ifdef __cplusplus
extern "C" {
#endif
typedef struct ss_step_report {
    int bodies;      /* bodies given */
    int exact;       /* written from the recovered B-rep */
    int faceted;     /* written as faceted solids (recovery failed) */
    double ms;       /* total time */
} ss_step_report;
/* Writes the n bodies to path as one STEP file (ISO-10303-21, schema AP242, unit mm). names[i] (may be NULL, or a NULL
   entry) is the product name of body i ("Body <i+1>" when missing). time_limit_ms (<= 0: 60000) and cancel (may be
   NULL) are checked between bodies. Returns 0 on success; else err (may be NULL) says why, in words for the user, and no
   file is left at path. rep may be NULL. */
int ss_step_write(const ss_mesh *const *meshes, const char *const *names, int n, const char *path, int time_limit_ms,
                  ss_cancel *cancel, ss_step_report *rep, char *err, int err_cap);
/* Reads a STEP file back (host tests, a later STEP import): number of solids, their total volume (mm^3), the bounding
   box (xmin, ymin, zmin, xmax, ymax, zmax) and the length unit name found in the file (e.g. "MM"). Returns 0 on success. */
int ss_step_read_info(const char *path, int *solids, double *volume, double bbox[6], char *unit, int unit_cap,
                      char *err, int err_cap);
#ifdef __cplusplus
}
#endif
#endif

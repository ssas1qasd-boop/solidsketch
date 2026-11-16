// Mesh <-> B-rep bridge on OpenCASCADE (milestone 8, step 8.1). C API; built only where OCCT is available.
// The app's bodies are triangle meshes; fillet, chamfer and shell need exact faces. ss_brep_from_mesh recovers them:
// flat faces become planes, faces of revolution (cylinders, tori = fillets round a circle, spheres, cones) become true surfaces
// with true circle edges,
// everything else stays faceted (one planar face per triangle). The result is sewn into a solid and checked.
#ifndef SS_BREP_H
#define SS_BREP_H
#include "sscore.h"
#ifdef __cplusplus
extern "C" {
#endif
typedef struct ss_brep ss_brep;
typedef struct ss_brep_report {
    int mesh_faces;       /* faces of the mesh (ss_mesh_face_count) */
    int planar;           /* mesh faces made as one planar face each */
    int cylinders;        /* mesh faces made as true cylinders */
    int tori;             /* ... as true tori (fillets round a circular edge) */
    int spheres;          /* ... as true spheres */
    int cones;            /* ... as true cones */
    int filled;           /* ... free-form blends: a filling surface through the face's boundary */
    int faceted_faces;    /* mesh faces left faceted */
    int faceted_tris;     /* triangles in those faces (one B-rep face each) */
    int brep_faces;       /* faces of the B-rep solid */
    int needles_fixed;    /* needle triangles removed by splitting the triangle across their longest edge (step 8.1e) */
    int free_edges;       /* sewing: edges left free (0 for a closed solid) */
    int multiple_edges;   /* sewing: edges shared by more than two faces */
    int valid;            /* BRepCheck_Analyzer on the solid */
    double volume_brep;   /* exact volume of the B-rep (true cylinders: a little above the mesh's n-gons) */
    double volume_mesh;   /* ss_mesh_volume of the input */
    double ms_build, ms_sew;
    char err[200];        /* why it failed, "" if it did not */
} ss_brep_report;
/* NULL on failure (rep->err says why). rep may be NULL. */
ss_brep *ss_brep_from_mesh(const ss_mesh *m, ss_brep_report *rep);
void ss_brep_free(ss_brep *b);
double ss_brep_volume(const ss_brep *b);
/* Mesh the B-rep (BRepMesh_IncrementalMesh, angular deflection 0.03 as the web build's exact engine; linear deflection
   by body size) and make a body of it through ss_mesh_decode. The deflection is doubled until the triangles fit
   tri_budget (150000 on the phone). *tris gets the count. NULL on failure (err gets the reason, may be NULL). */
ss_mesh *ss_brep_to_mesh(const ss_brep *b, int tri_budget, int *tris, double *ms, char *err, int err_cap);
/* ---- Step 8.2: Fillet (OCCT BRepFilletAPI_MakeFillet on the recovered B-rep) ----
   The edges to round come as chains of points (as ss_mesh_chain gives them): n_chains chains, chain i has counts[i] points,
   all points one after the other (x, y, z). Every B-rep edge whose start, middle and end points all lie within 0.1 mm of
   some chain's segments is rounded (a fillet continues along tangent-continuous edges by itself, as in the web build).
   radius in mm; time_limit_ms (0: 20000) and cancel (may be NULL) stop it. Returns a new body, or NULL: err (may be NULL)
   says why, in words for the user ("The fillet does not fit: ..."); the model is unchanged. *rounded gets the number of
   B-rep edges rounded. */
ss_mesh *ss_mesh_fillet(const ss_mesh *m, const double *chain_pts, const int *counts, int n_chains, double radius,
                        int time_limit_ms, ss_cancel *cancel, int *rounded, char *err, int err_cap);
#ifdef __cplusplus
}
#endif
#endif

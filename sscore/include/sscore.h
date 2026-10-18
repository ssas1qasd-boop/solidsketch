/* sscore C API. Everything the app calls goes through these functions. */
#ifndef SSCORE_H
#define SSCORE_H

#ifdef __cplusplus
extern "C" {
#endif

/* ---- build / runtime checks ---- */

/* Version of the core, e.g. "0.1.0". Static string, do not free. */
const char *sscore_version(void);

/* Writes a one-line build description (version, ABI, compiler, C++ standard) into buf.
   Returns the length of the full text (like snprintf), so a result >= size means it was cut. */
int sscore_build_info(char *buf, int size);

/* Self-test that exercises the C++ runtime (containers, algorithms, exceptions).
   Returns 0 on success, or a nonzero code naming the check that failed. */
int sscore_selftest(void);

/* Geometry test suite (primitives and exact booleans), one case at a time so a caller can time out a slow case.
   sscore_run_test writes one line ("OK|FAIL name  V=... exp ...  N ms") into buf and returns 1 if the case passed,
   0 if not. Can take a while: do not call it on the UI thread. */
int sscore_test_count(void);
const char *sscore_test_name(int index);   /* static string */
int sscore_run_test(int index, char *buf, int size);

/* ---- solids ----
   An ss_mesh is a closed triangle mesh with exact coordinates. Functions that return an ss_mesh return NULL on
   failure; ss_last_error() then says why. Every ss_mesh must be released with ss_mesh_free. Units are free (mm). */

typedef struct ss_mesh ss_mesh;

enum { SS_UNION = 0, SS_SUBTRACT = 1, SS_INTERSECT = 2 };

ss_mesh *ss_box(double x, double y, double z, double dx, double dy, double dz);            /* min corner + size */
ss_mesh *ss_cylinder(double cx, double cy, double cz, double r, double h, int segments);   /* axis +Z from base centre */
ss_mesh *ss_sphere(double cx, double cy, double cz, double r, int segments, int rings);   /* UV sphere */

/* a op b (SS_UNION, SS_SUBTRACT = a minus b, SS_INTERSECT). a and b are not changed. The result can be empty.
   Uses CGAL (exact corefinement, Nef polyhedra as fallback). */
ss_mesh *ss_boolean(const ss_mesh *a, const ss_mesh *b, int op);

/* Same as ss_boolean, with the engine chosen by the caller (milestone 4 benchmark):
   SS_ENGINE_CGAL is exactly ss_boolean. SS_ENGINE_MANIFOLD converts a and b to double precision, runs Manifold's
   boolean and converts the result back (exact copies of its double coordinates). */
enum { SS_ENGINE_CGAL = 0, SS_ENGINE_MANIFOLD = 1 };
ss_mesh *ss_boolean_engine(int engine, const ss_mesh *a, const ss_mesh *b, int op);

void ss_mesh_free(ss_mesh *m);
int ss_mesh_triangle_count(const ss_mesh *m);
double ss_mesh_volume(const ss_mesh *m);   /* exact volume, rounded to double */
int ss_mesh_is_solid(const ss_mesh *m);    /* 1 if closed and bounds a volume (or empty), else 0 */

/* Triangle soup for rendering: 18 floats per triangle (per corner x,y,z,nx,ny,nz; outward normals, smooth across
   edges flatter than crease_deg). Returns a malloc'ed array (release with ss_free) and its length in *count,
   or NULL on failure. */
float *ss_mesh_render_data(const ss_mesh *m, double crease_deg, int *count);
void ss_free(void *p);

/* Why the last call on this thread failed. Valid until the next sscore call on the same thread. */
const char *ss_last_error(void);

/* ---- engine benchmark (milestone 4; compiled only with SSCORE_BENCH, i.e. debug builds and host runs) ----
   Every case runs on one engine at a time. sscore_bench_run fills out[SS_BENCH_FIELDS]:
     [0] passed (1/0)   [1] result closed and bounds a volume (1/0)   [2] triangles   [3] volume
     [4] expected volume (NaN if none)   [5] total ms (whole case: primitives, conversions, checks)
     [6] engine ms (time inside the boolean kernels only)   [7] peak native heap above the start, bytes (-1 unknown)
     [8] number of booleans   [9] check ms (verifying results: closed solid + exact volume, included in [5])
   and writes the error text (empty if none) into err. Returns out[0]. Slow: never on the UI thread. */
#define SS_BENCH_FIELDS 10
int sscore_bench_count(void);
const char *sscore_bench_name(int index);   /* static string */
int sscore_bench_run(int index, int engine, double *out, char *err, int err_size);
/* Heap meter: probe() returns the native heap bytes in use now; it is sampled every millisecond during a case.
   Android uses mallinfo() if no probe is set; the host runner sets its own. Without either, field [7] is -1. */
void sscore_bench_set_heap_probe(long long (*probe)(void));

#ifdef __cplusplus
}
#endif

#endif /* SSCORE_H */

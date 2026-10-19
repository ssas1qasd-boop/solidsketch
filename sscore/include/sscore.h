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

/* a op b (SS_UNION, SS_SUBTRACT = a minus b, SS_INTERSECT). a and b are never changed, also on failure.
   The result can be empty. Engines (owner's decision, 2026-10-19): Manifold first; CGAL (exact corefinement, Nef
   polyhedra as its own fallback) only if Manifold fails or its result fails the check (not closed, no positive
   volume, or empty where it should not be). ss_boolean gives the CGAL fallback SS_FALLBACK_MS_DEFAULT ms.
   Can be slow: call it off the UI thread. */
#define SS_FALLBACK_MS_DEFAULT 10000
ss_mesh *ss_boolean(const ss_mesh *a, const ss_mesh *b, int op);

/* Cancel token for ss_boolean_ex. ss_cancel_request may be called from any thread while the boolean runs; free the
   token only after the boolean has returned. A token stays cancelled: use a new one per boolean. */
typedef struct ss_cancel ss_cancel;
ss_cancel *ss_cancel_new(void);
void ss_cancel_request(ss_cancel *c);
void ss_cancel_free(ss_cancel *c);

/* ss_boolean with the CGAL fallback's time limit in ms (<= 0: none), an optional cancel token (NULL: none) and the
   device's free memory in bytes (<= 0: unknown) for the memory guard: each engine's need is estimated from the
   input triangles (Manifold 0.7 KB, CGAL 4 KB each) and refused above a quarter of the free memory or above
   500,000 (Manifold) / 80,000 (CGAL) triangles; if only CGAL is too big, the fallback is skipped.
   On NULL, ss_last_error_code() says why: SS_ERR_TIMEOUT (fallback hit the limit), SS_ERR_CANCELLED, SS_ERR_FAILED
   (both engines failed), SS_ERR_MEMORY (guard or out of memory; ss_last_error() is a message for the user),
   SS_ERR_ARGS. Checked often inside CGAL's corefinement; its Nef step and one Manifold boolean cannot be stopped
   midway, so a stop can take a moment. */
ss_mesh *ss_boolean_ex(const ss_mesh *a, const ss_mesh *b, int op, int fallback_ms, ss_cancel *cancel,
                       long long mem_available);

/* The same with one engine only (milestone 4 benchmark): SS_ENGINE_CGAL is the old M3 CGAL path, unchanged.
   SS_ENGINE_MANIFOLD converts a and b to double precision, runs Manifold's boolean and converts the result back
   (exact copies of its double coordinates). SS_ENGINE_AUTO is ss_boolean. */
enum { SS_ENGINE_CGAL = 0, SS_ENGINE_MANIFOLD = 1, SS_ENGINE_AUTO = 2 };
ss_mesh *ss_boolean_engine(int engine, const ss_mesh *a, const ss_mesh *b, int op);

/* After a boolean on this thread: the engine that produced its result (SS_ENGINE_CGAL or SS_ENGINE_MANIFOLD; -1 if
   it failed), and why Manifold's result was not used ("" if it was or was not tried). */
int ss_last_engine(void);
const char *ss_last_fallback_reason(void);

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
enum { SS_OK = 0, SS_ERR_ARGS = 1, SS_ERR_FAILED = 2, SS_ERR_TIMEOUT = 3, SS_ERR_CANCELLED = 4, SS_ERR_MEMORY = 5 };
int ss_last_error_code(void);

/* ---- sketch planes and the 3D view (milestone 5) ----
   World units are mm, Z is up (as in the web build). Screen coordinates: x right, y down, from the view's top-left
   corner, in the caller's unit (the app uses dp, which match the web build's CSS pixels). */

typedef struct {
    double origin[3], u[3], v[3], n[3];  /* n = u x v */
} ss_plane;
enum { SS_PLANE_TOP = 0, SS_PLANE_FRONT = 1, SS_PLANE_SIDE = 2 };
int ss_plane_principal(int which, ss_plane *out);  /* 1 on success */
void ss_plane_to_world(const ss_plane *p, double u, double v, double offset, double out[3]);
/* Where the ray o + t d (t > 0) meets the plane: plane coordinates uv and t. Returns 0 if it does not. */
int ss_plane_ray_hit(const ss_plane *p, const double o[3], const double d[3], double uv[2], double *t);

/* The camera circles target at dist; yaw and pitch in radians; fov_deg vertical; width x height of the view. */
typedef struct {
    double target[3];
    double dist, yaw, pitch, fov_deg;
    double width, height;
} ss_camera;
void ss_camera_default(ss_camera *c, double width, double height);  /* the web build's start view */
void ss_camera_position(const ss_camera *c, double out[3]);
/* OpenGL matrices, column-major. */
void ss_camera_matrices(const ss_camera *c, float view[16], float proj[16]);
void ss_camera_ray(const ss_camera *c, double x, double y, double o[3], double d[3]);
int ss_camera_project(const ss_camera *c, const double w[3], double xy[2]);  /* 0 if behind the camera */
/* World units per screen unit at the depth of `at` (NULL: at the target). */
double ss_camera_world_per_px(const ss_camera *c, const double *at);
/* One finger drag by (dx, dy): turns the view; with a pivot, the pivot stays where it is on screen. */
void ss_camera_orbit(ss_camera *c, double dx, double dy, const double *pivot);
/* The point a zoom or pan holds under (x, y). Without a model: on the plane through the target facing the camera. */
int ss_camera_point_under(const ss_camera *c, double x, double y, double out[3]);
/* Zoom by k (k < 1: closer) about `about` (NULL: the point under (x, y)), which stays under the fingers. Writes the
   point used into out (may be NULL) and returns 1, or returns 0 if there was none (then only the distance changes). */
int ss_camera_zoom_at(ss_camera *c, double x, double y, double k, const double *about, double out[3]);
/* Moves the view by (dx, dy) screen units; the point `at` (NULL: the target's depth) follows the fingers exactly. */
void ss_camera_pan(ss_camera *c, double dx, double dy, const double *at);
/* The camera looking straight at the plane: at the middle of extent (u0, v0, u1, v1; NULL: the plane origin, from 20). */
void ss_camera_look_at_plane(const ss_camera *c, const ss_plane *p, const double *extent, ss_camera *out);
/* Grid line spacing for this view: 1 at the start view, a power of 10 that follows the zoom. */
double ss_grid_step(const ss_camera *c);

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

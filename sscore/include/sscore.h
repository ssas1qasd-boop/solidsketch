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
int ss_cancel_requested(const ss_cancel *c);  /* 1 once ss_cancel_request was called (OCCT operations poll it) */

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
/* Undo (step 6.1): meshes are reference counted. ss_mesh_retain adds a holder (returns m); ss_mesh_free drops one and
   deletes the mesh when none is left. A new mesh has one holder. ss_mesh_holders: how many there are now (for tests). */
ss_mesh *ss_mesh_retain(ss_mesh *m);
int ss_mesh_holders(const ss_mesh *m);
int ss_mesh_triangle_count(const ss_mesh *m);
double ss_mesh_volume(const ss_mesh *m);   /* exact volume, rounded to double */
int ss_mesh_is_solid(const ss_mesh *m);    /* 1 if closed and bounds a volume (or empty), else 0 */

/* Triangle soup for rendering: 18 floats per triangle (per corner x,y,z,nx,ny,nz; outward normals). crease_deg > 0:
   smooth within each face and never across faces (web rebuildShading, step 6.6e); 0: flat per triangle. Returns a
   malloc'ed array (release with ss_free) and its length in *count, or NULL on failure. */
float *ss_mesh_render_data(const ss_mesh *m, double crease_deg, int *count);
void ss_free(void *p);
/* Edges for drawing: both ends x,y,z (6 floats per edge) where faces meet at more than crease_deg, and open edges.
   Release with ss_free. */
float *ss_mesh_edge_data(const ss_mesh *m, double crease_deg, int *count);
/* Studio view's wires, the same way: the mesh's four-sided cells without their diagonals, also after a cut. */
float *ss_mesh_wire_data(const ss_mesh *m, int *count);

/* Why the last call on this thread failed. Valid until the next sscore call on the same thread. */
const char *ss_last_error(void);
/* SS_ERR_INVALID: the result would not be a valid body (a face move the web build refuses, step 6.6). */
enum { SS_OK = 0, SS_ERR_ARGS = 1, SS_ERR_FAILED = 2, SS_ERR_TIMEOUT = 3, SS_ERR_CANCELLED = 4, SS_ERR_MEMORY = 5,
       SS_ERR_INVALID = 6 };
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

/* The camera circles target at dist; fov_deg vertical; width x height of the view. Its turn is q (w, x, y, z: the
   camera's right, up and back axes in world space, owner 2026-11-17: free orbit, no pitch limit, no gimbal lock); a q
   of all zeros means the turn given by yaw and pitch in radians (Z up). yaw / pitch follow q's view direction. */
typedef struct {
    double target[3];
    double dist, yaw, pitch, fov_deg;
    double width, height;
    double q[4];
    /* owner 2026-11-17: 1 = orthographic (Change view Top / Front / Right / Back / Left / Bottom): parallel rays, the
       frustum's half height is dist * tan(fov / 2) (the size at the target stays as in perspective), the eye sits
       SS_ORTHO_BACK x dist behind the target so nothing near is cut; an orbit goes back to perspective. 0 = perspective. */
    double ortho;
} ss_camera;
#define SS_ORTHO_BACK 1000.0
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
/* Standard views (owner 2026-11-17, "Change view"): the camera looking straight from one side at center, same
   distance, turn set in q (the view stays free afterwards). which: SS_VIEW_*. Returns 0 for an unknown which. */
enum { SS_VIEW_ISO = 0, SS_VIEW_TOP, SS_VIEW_FRONT, SS_VIEW_RIGHT, SS_VIEW_BACK, SS_VIEW_LEFT, SS_VIEW_BOTTOM };
int ss_camera_standard_view(const ss_camera *c, int which, const double center[3], ss_camera *out);
/* Grid line spacing for this view: 1 at the start view, a power of 10 that follows the zoom. */
double ss_grid_step(const ss_camera *c);

/* ---- sketch (milestone 5) ----
   A sketch holds straight lines and circles in plane coordinates (mm). Every line and circle has a stable id (> 0; one
   id space for both) and a shape id: 0 for a loose line (Line tool), or the id from ss_sketch_new_shape for lines drawn
   as one shape (a polyline, a rectangle) and for a circle. */
typedef struct ss_sketch ss_sketch;
ss_sketch *ss_sketch_new(void);
void ss_sketch_free(ss_sketch *s);
void ss_sketch_clear(ss_sketch *s);
int ss_sketch_new_shape(ss_sketch *s);
/* Undo / redo (step 6.1): a full copy (lines, circles, ids, the face's reference edges, the origin); NULL for NULL.
   ss_sketch_assign makes dst a copy of src, with a version above both, so whatever was cached for dst is redone.
   ss_sketch_same: the same lines, circles, face edges and origin (ids and coordinates exactly); 1 or 0. */
ss_sketch *ss_sketch_clone(const ss_sketch *s);
void ss_sketch_assign(ss_sketch *dst, const ss_sketch *src);
int ss_sketch_same(const ss_sketch *a, const ss_sketch *b);
/* Goes up on every change of the sketch's lines or circles: recompute regions only when it changed. */
unsigned ss_sketch_version(const ss_sketch *s);
/* Returns the new line's id, or 0 if a and b are the same point (or not finite). */
int ss_sketch_add_line(ss_sketch *s, double ax, double ay, double bx, double by, int shape);
int ss_sketch_set_line(ss_sketch *s, int id, double ax, double ay, double bx, double by);  /* 1 on success */
int ss_sketch_remove_line(ss_sketch *s, int id);                                          /* 1 on success */
/* Line id: out = ax, ay, bx, by and returns its shape id + 1 (so 0 means "no such line"). */
int ss_sketch_line(const ss_sketch *s, int id, double out[4]);
int ss_sketch_line_count(const ss_sketch *s);
/* All lines in the order they were added, 6 doubles each: id, shape, ax, ay, bx, by. Returns the count written. */
int ss_sketch_lines(const ss_sketch *s, double *out, int max_lines);

/* A rectangle with opposite corners a and b, sides along the plane axes, as 4 lines of a new shape in the web build's
   order: a, (bx, ay), b, (ax, by). Writes the 4 line ids into ids (may be NULL) and returns the shape id, or 0 if a and
   b share an x or a y (web: no rectangle then). */
int ss_sketch_add_rect(ss_sketch *s, double ax, double ay, double bx, double by, int ids[4]);

/* Circles are exact (centre + radius); they become polygons only for regions and extrude (step 5.4 on). */
int ss_sketch_add_circle(ss_sketch *s, double cx, double cy, double r, int shape);  /* id, or 0 if r is not > 0 */
int ss_sketch_set_circle(ss_sketch *s, int id, double cx, double cy, double r);     /* 1 on success */
int ss_sketch_remove_circle(ss_sketch *s, int id);                                  /* 1 on success */
/* Circle id: out = cx, cy, r and returns its shape id + 1 (0: no such circle). */
int ss_sketch_circle(const ss_sketch *s, int id, double out[3]);
int ss_sketch_circle_count(const ss_sketch *s);
/* All circles in the order they were added, 5 doubles each: id, shape, cx, cy, r. Returns the count written. */
int ss_sketch_circles(const ss_sketch *s, double *out, int max_circles);

/* Snapping a plane point (x, y), in the web build's order (snapPointWith), with exact circles (owner, 2026-10-19):
   1. within tol, the nearest notable point: the origin, line endpoints and midpoints, circle centres and quadrant
      points (centre +- r along u and v), and intersections (line/line where they cross inside both lines, line/circle,
      circle/circle). At equal distance the earlier kind in this list wins;
   2. within tol of `start` (the start of the line chain being drawn, may be NULL) unless step 1 found an endpoint;
   3. the nearest edge (a line, or a circle's rim) within tol: where the stroke from `anchor` (may be NULL) through
      (x, y) meets that edge, if that is within 2 tol (SS_SNAP_EDGE_X), else the nearest point on it (SS_SNAP_EDGE);
   4. with an anchor more than tol away: nearly horizontal or vertical (off by under 6 % of the length) becomes
      exactly so, its free coordinate on the grid if grid > 0;
   5. the grid (grid > 0: rounded to multiples of grid), else the point itself.
   Writes the point into out and returns its kind. */
enum {
    SS_SNAP_NONE = 0, SS_SNAP_GRID = 1, SS_SNAP_ORIGIN = 2, SS_SNAP_ENDPOINT = 3, SS_SNAP_START = 4,
    SS_SNAP_HORIZONTAL = 5, SS_SNAP_VERTICAL = 6, SS_SNAP_MIDPOINT = 7, SS_SNAP_INTERSECTION = 8,
    SS_SNAP_CENTRE = 9, SS_SNAP_QUADRANT = 10, SS_SNAP_EDGE = 11, SS_SNAP_EDGE_X = 12, SS_SNAP_FACE_CENTRE = 13
};
int ss_sketch_snap(const ss_sketch *s, double x, double y, double tol, double grid, const double *anchor,
                   const double *start, double out[2]);

/* ---- editing a sketch (milestone 5, step 5.6; web: Edit sketch, rectAtCorner, rectCornerTo, beginLineDrag,
   moveLineDrag, beginVertexDrag, setSkLength, deleteSelectedVertex, deleteSelectedShape, circle drags) ----
   Points are the same when they are within 1e-9 mm (web: skEq). Ids stay through every edit. */
/* The rectangle with a corner at (x, y): 4 lines in a closed loop, every corner joining exactly 2 lines at a right
   angle. Writes its corners in loop order starting at (x, y) into out (8 doubles; may be NULL) and returns 1, or 0. */
int ss_sketch_rect_at(const ss_sketch *s, double x, double y, double out[8]);
/* A new length for line id (web: setSkLength). A rectangle side keeps its end a; its end b and the corner next to b
   move by the change, so it stays a rectangle. Any other line keeps a and moves b along the line (the lines joined
   at b follow). Returns 1, or 0 (no such line, length not > 0). */
int ss_sketch_set_length(ss_sketch *s, int id, double length);
/* Removes every line with an end at (x, y) (web: Delete point). Returns how many were removed. */
int ss_sketch_delete_point(ss_sketch *s, double x, double y);
/* Horizontal or Vertical (step 5.8; web: the constraint chips, x24Level): line id turns about one end to lie exactly
   along x (vertical 0) or y (vertical 1) of the plane, keeping its length and the side the other end was on (web:
   sign(b - a), + if 0); every line end at the moving end follows. It turns about a, unless only b is joined to other
   lines (then about b, so they stay; step 5.8b). In the 2D view x is to the right and y up (ss_mesh_flat_face's frame).
   Returns SS_LEVEL_DONE, SS_LEVEL_ALREADY (it already lies so: nothing changes),
   SS_LEVEL_RECT (a rectangle side the other way: refused, the rectangle stays one; the web build would bend it), or
   SS_LEVEL_NONE (no such line). */
enum { SS_LEVEL_NONE = 0, SS_LEVEL_DONE = 1, SS_LEVEL_ALREADY = 2, SS_LEVEL_RECT = 3 };
int ss_sketch_level(ss_sketch *s, int id, int vertical);
/* The angle of line id (step 5.8b; web: the ANGLE label of the last line): it turns about its end a to point at
   `degrees` (counter-clockwise from the plane's x axis), keeping its length; every line end at b follows. Returns
   SS_LEVEL_DONE, SS_LEVEL_ALREADY, SS_LEVEL_RECT (a rectangle side: refused) or SS_LEVEL_NONE. */
int ss_sketch_set_angle(ss_sketch *s, int id, double degrees);

/* A drag works from a copy of the sketch taken when it starts: every ss_sketch_drag_to puts the sketch back to that
   copy and applies the whole move again, so nothing drifts. */
typedef struct ss_sketch_drag ss_sketch_drag;
enum {
    SS_DRAG_POINT = 1,   /* a point: every line end on it moves, joined lines follow */
    SS_DRAG_CORNER = 2,  /* a rectangle corner: resizes it, the opposite corner stays, the sides keep their directions */
    SS_DRAG_LINE = 3,    /* a line: both ends move, joined lines follow */
    SS_DRAG_SIDE = 4,    /* a rectangle side: slides along its normal, the sides next to it stretch */
    SS_DRAG_CENTRE = 5,  /* a circle's centre: the circle moves */
    SS_DRAG_RADIUS = 6   /* a circle's rim: its radius changes */
};
/* Starts a drag of the point (x, y) (a line end; a rectangle corner gives SS_DRAG_CORNER); NULL if no line ends there. */
ss_sketch_drag *ss_sketch_drag_point(ss_sketch *s, double x, double y);
/* Starts a drag of line id grabbed at (px, py) (a rectangle side gives SS_DRAG_SIDE); NULL if there is no such line. */
ss_sketch_drag *ss_sketch_drag_line(ss_sketch *s, int id, double px, double py);
/* Starts a drag of circle id: its centre (radius 0) or its rim (radius 1); NULL if there is no such circle. */
ss_sketch_drag *ss_sketch_drag_circle(ss_sketch *s, int id, int radius);
int ss_sketch_drag_kind(const ss_sketch_drag *d);
/* The finger is at (x, y). A point, corner or centre snaps as ss_sketch_snap does (tol, grid; no anchor), to the
   sketch as it was without the lines or circle that move; a corner's sides, a line's move and a side's slide then go
   in whole 0.1 mm (web: snapDist); a radius goes in 0.1 mm steps (at least 0.1) when grid > 0. A side never passes
   the opposite side, a corner never makes a side shorter than 0.001 mm. out: the dragged point (x, y), for a line or
   side its two ends (4 doubles), for a radius (r, 0). Returns the snap kind (SS_SNAP_NONE for lines and radii). */
int ss_sketch_drag_to(ss_sketch_drag *d, double x, double y, double tol, double grid, double out[4]);
/* Puts the sketch back as it was when the drag started; the drag stays open. */
void ss_sketch_drag_cancel(ss_sketch_drag *d);
/* Ends the drag and keeps the sketch as it is, dropping lines that shrank to a point (two points dragged together). */
void ss_sketch_drag_free(ss_sketch_drag *d);
/* ---- closed regions (milestone 5, step 5.4; web: planarRegions + loopsToRegions) ----
   The sketch's lines and circles are split where they cross or touch, dangling ends are dropped, and the bounded faces
   between them are found. Faces nested an even number of times are regions; the outline of anything inside a region
   (the next level) is a hole of it. Circles become polygons here only: ss_circle_segments sides (facet error under
   0.01 mm, 32-256, owner decision D6), plus a corner at every point where a line ends on, touches or crosses it, or
   another circle meets it, so a line ending on a circle closes a region. Region order: by position (stable while the
   sketch does not change). */
typedef struct ss_regions ss_regions;
int ss_circle_segments(double r);
ss_regions *ss_sketch_regions(const ss_sketch *s);  /* never NULL for a sketch; free with ss_regions_free */
void ss_regions_free(ss_regions *r);
int ss_regions_count(const ss_regions *r);
double ss_region_area(const ss_regions *r, int i);  /* outline minus holes, mm^2 */
int ss_region_loop_count(const ss_regions *r, int i);  /* 1 (the outline) + its holes */
/* Loop k of region i (0: the outline, counter-clockwise; 1..: holes, clockwise) as x, y pairs into out (may be NULL).
   Returns the number of points in the loop. */
int ss_region_loop(const ss_regions *r, int i, int k, double *out, int max_points);
/* Region i filled with triangles, 6 doubles each (x0 y0 x1 y1 x2 y2, counter-clockwise), into out (may be NULL).
   Returns the number of triangles (0 if it could not be triangulated). */
int ss_region_triangles(const ss_regions *r, int i, double *out, int max_triangles);
/* A point inside region i (inside the outline, outside every hole). Returns 1. */
int ss_region_point(const ss_regions *r, int i, double out[2]);
/* The region containing (x, y), or -1. */
int ss_regions_at(const ss_regions *r, double x, double y);
/* Edit sketch, step 5.6: removes loop k of region i of r (0: its outline, 1..: a hole; web: Delete shape): the lines
   lying on it, except lines that also lie on another region's outline (that region stays closed), and the circles
   lying wholly on it. r must come from this sketch, unchanged since. Returns how many lines and circles were removed. */
int ss_sketch_delete_loop(ss_sketch *s, const ss_regions *r, int i, int k);
/* Region i extruded (milestone 5.5): its outline and holes on plane p, swept along p's normal from offset `from` to
   offset `to` (from < to, mm; 0..h is the front side, -h..0 the back, -h/2..h/2 both). A closed solid, or NULL. */
ss_mesh *ss_extrude_region(const ss_regions *r, int i, const ss_plane *p, double from, double to);
/* Step 5.8, the extrude preview's colour (will the extrusion cut?): prism is a region extruded from the plane through
   origin along the unit normal n, long enough to pass the body. If they overlap (a volume above 1e-6 of the prism's),
   writes into *reach the smallest distance along n from origin of the overlap, i.e. how far the extrusion goes before
   it enters the body, and returns 1; returns 0 if they are apart or only touch, -1 on failure (ss_last_error). Manifold
   only (fast, double precision; no CGAL fallback). */
int ss_overlap_reach(const ss_mesh *body, const ss_mesh *prism, const double origin[3], const double n[3], double *reach);

/* ---- sketching on a body face (milestone 5, step 5.7; web: pick / C.rayMesh, faceFrame, S.plane.loops,
   snapCandidateSegments, planeSnapExtras, lineRegions) ---- */
/* The nearest triangle of m hit by the ray from o along d (either side, t > 0), or -1; *t (may be NULL) gets the hit's
   parameter along d. Triangle numbers are those of ss_mesh_render_data's order. */
int ss_mesh_ray_hit(const ss_mesh *m, const double o[3], const double d[3], double *t);
/* The flat face of m that triangle tri lies in: the triangles joined to it across edges whose corners lie in its plane
   (so slivers along an edge are part of it). Writes the face's frame into plane (may be NULL): origin at the
   triangle's first corner, n outward, u = what ss_camera_look_at_plane shows to the right (Z x n, or +X / -X for a
   face looking straight up / down), v = n x u (up on screen); step 5.8b, unlike the web build's faceFrame) and its loops in that frame into out: the loop count, then per loop its point count and x, y pairs; the
   outline counter-clockwise, holes clockwise, points where the outline goes straight on left out. Returns the number
   of doubles needed (out is written only if max is at least that), or 0 if tri is part of a curved surface (a neighbour
   meets the face at under 12 degrees) or not a triangle of m. */
int ss_mesh_flat_face(const ss_mesh *m, int tri, ss_plane *plane, double *out, int max);
/* The face being sketched on, from ss_mesh_flat_face's loops (NULL or size 0: none). Its edges are reference edges:
   never drawn, edited or removed by the sketch, but snapping catches their ends, middles, crossings and nearest
   points, and the face centre (the outline's area centroid, SS_SNAP_FACE_CENTRE); and if the sketch's own lines and
   circles close no region, the regions are the face's pieces split by those lines (not the whole face). */
void ss_sketch_set_face(ss_sketch *s, const double *loops, int size);
/* Where the world origin lies on the sketch plane, in plane coordinates, for SS_SNAP_ORIGIN; NULL if the origin is not
   on the plane (no origin snap). A new sketch has (0, 0). */
void ss_sketch_set_origin(ss_sketch *s, const double *uv);

/* The grid snap step for world_per_px (world units per screen unit at the view's target): 0.5 mm, finer when zoomed
   in (0.2, 0.1, 0.05, ...: the first 1, 2 or 5 x 10^k that is at least 12 screen units). Web: gridStep. */
double ss_snap_grid_step(double world_per_px);
/* v rounded to the grid (web: gRound, which also rounds to 6 decimals). */
double ss_snap_grid_round(double v, double step);

/* The end point that gives the line a -> b the length `length`, keeping a and the direction (web: setLastLineLength).
   Returns 0 if a == b or length is not > 0. */
int ss_line_with_length(const double a[2], const double b[2], double length, double out[2]);
/* A typed length: a number > 0 ("25", "25.5", "25,5", ".5"), optional spaces and "mm". Returns 1 and the value. */
int ss_parse_length(const char *text, double *out);
/* A typed circle size (web: the circle's label is its diameter, keypad "DIAMETER"). "20", "D 20", or 20 after the
   diameter sign (U+2300) or O-slash (U+00D8, U+00F8) are diameters; "R 10" or "r10" is a radius. UTF-8. Returns 1 and
   the diameter; otherwise as ss_parse_length. */
int ss_parse_diameter(const char *text, double *diameter);
/* A typed rectangle size: one length ("40"), or width and height ("40 x 25", "40x25 mm", "40*25", U+00D7 also
   accepted). Each part as ss_parse_length. Returns how many values it wrote (1 into w, or 2 into w and h), else 0. */
int ss_parse_size_pair(const char *text, double *w, double *h);

/* ---- faces and edges of a body (milestone 6, step 6.2; web v27: meshTopology, smoothSurfaces, featureEdges,
   surfaceInfo, surfCylinder, edgeChains, rayMesh, edgeAt, chainScreenDist, sliceSurface) ----
   A face is a whole smooth surface: a cylinder wall is one face, a box has six. A sliver triangle along an edge (what
   booleans leave on seams) is no face of its own and makes no edge. Faces are numbered 0..count-1; triangles in
   ss_mesh_render_data's order. Worked out once per mesh on first use (any thread) and kept with it. */
int ss_mesh_face_count(const ss_mesh *m);
/* The face of every triangle into out (written only if max >= the triangle count). Returns the triangle count. */
int ss_mesh_tri_faces(const ss_mesh *m, int *out, int max);
/* out: [0] area (web: xtFaceArea), [1..3] centre, [4..6] mean outward normal, [7] 1 if flat. 0 if no such face. */
int ss_mesh_face_info(const ss_mesh *m, int face, double out[8]);
/* A round face (a cylinder's wall or a hole): out [0] radius, [1..3] centre, [4..6] axis, [7] 1 for a hole. Returns 0
   if the face is flat or not round. */
int ss_mesh_face_cylinder(const ss_mesh *m, int face, double out[8]);
double ss_mesh_area(const ss_mesh *m);  /* surface area (web: xtBodyArea) */
/* The edges to draw: 6 floats per segment (where faces meet at over 12 degrees, and tangent boundaries between
   faces). Release with ss_free. */
float *ss_mesh_feature_edges(const ss_mesh *m, int *count);
/* The edges to pick: chains of points where two faces meet. info: face a, face b (a < b), closed (1/0); length: its
   length; pts: x, y, z per point (a closed chain does not repeat its first point), written only if max >= the point
   count. Returns the point count, or 0 if there is no chain i. */
int ss_mesh_chain_count(const ss_mesh *m);
int ss_mesh_chain(const ss_mesh *m, int i, int info[3], double *length, double *pts, int max);
/* The nearest triangle hit by the ray from o along unit d (t > 0, either side), or -1; *dist gets t (web: rayMesh). */
int ss_mesh_pick(const ss_mesh *m, const double o[3], const double d[3], double *dist);
/* web edgeAt for one body: the chain nearest to screen point (x, y) within tol_px, or -1 (the body is skipped when its
   box on screen is farther). hit_dist: the distance along the ray to the nearest surface under (x, y), of any body,
   or < 0 for none; a chain point farther than that by over max(2 %, 6 screen units) is hidden behind it. Writes the
   screen distance into *d_px and the point on the chain into q (both may be NULL). */
int ss_mesh_edge_at(const ss_mesh *m, const ss_camera *c, double x, double y, double tol_px, double hit_dist,
                    double *d_px, double q[3]);
/* Screen distance from (x, y) to chain i (web: chainScreenDist); infinity if none. */
double ss_mesh_chain_screen_dist(const ss_mesh *m, const ss_camera *c, int i, double x, double y);
/* Points a move snaps to (web scaleSnapPoints, steps 6.3 and 6.4): every point of every edge and the middle of each of
   its pieces (corners, edge middles), the centre of every flat face, the middle of the body's box; each once. Writes
   x, y, z per point into out if max >= the count; returns the count. */
int ss_mesh_snap_points(const ss_mesh *m, double *out, int max);
/* The triangles of face whose box comes within 2 x reach of p (web v27 sliceSurface: a corner test alone
   misses the long triangles of a big flat face that pass right by p). Writes up to max into out; returns how many. */
int ss_mesh_face_tris_near(const ss_mesh *m, int face, const double p[3], double reach, int *out, int max);

/* ---- moving and turning a body (milestone 6, step 6.3; web v27: rotMat, applyMat, transformSolid) ----
   Matrices are column-major 4x4 (OpenGL and three.js order): M[12..14] is the translation. */
/* Turn by deg degrees about the axis (any length > 0) through c (web: rotMat, Rodrigues). */
void ss_mat_rotation(const double axis[3], double deg, const double c[3], double M[16]);
/* out = M p (a point). */
void ss_mat_apply(const double M[16], const double p[3], double out[3]);
/* Mirror across the plane through p with normal n (any length > 0): M = I - 2 n n^T, moved so p stays (step 6.5,
   the owner's Mirror panel). Use it with ss_mesh_transform, which turns the triangles round. */
void ss_mat_mirror(const double p[3], const double n[3], double M[16]);
/* The owner's Mirror "Line": the plane through the line a-b, perpendicular to the plane whose normal is ref_n (a
   sketch line: its sketch plane; a body edge: one of its faces). Writes a point and the unit normal; 0 if the line is
   a point or lies along ref_n. */
int ss_mirror_plane_line(const double a[3], const double b[3], const double ref_n[3], double p[3], double n[3]);
/* The same for edge (chain) i of m: perpendicular to whichever of the edge's two faces faces `toward` (from the body to
   the camera) more. 0 if there is no such edge. */
int ss_mirror_plane_edge(const ss_mesh *m, int chain, const double toward[3], double p[3], double n[3]);
/* The owner's Mirror "Next to it": a side of m's box (x, y or z, max or min), the sides ordered by how much they face
   `toward` (most first); index 0 is the side facing it most, 1 the next, and so on (mod 6). Writes a point and the
   outward unit normal. */
int ss_mirror_plane_side(const ss_mesh *m, const double toward[3], int index, double p[3], double n[3]);
/* A new mesh: m moved and turned by M (m is not changed). A move (linear part the identity) is exact; otherwise the
   points are worked out in double precision, as Manifold does, with entries within 1e-12 of 0 or +-1 taken as exact (a
   quarter turn stays exact). A mirror (det < 0) turns the triangles round. NULL if M is not finite, flattens the body,
   or the result is not a closed solid. Release with ss_mesh_free. */
ss_mesh *ss_mesh_transform(const ss_mesh *m, const double M[16]);

/* ---- moving and turning one face (milestone 6, step 6.6; web v27 applyMove for a face: movePlanarFace,
   moveCylinderFace / fillBore / cutBore, transformSurface, warpChecked) ----
   A new body with face `face` (ss_mesh_face_count numbering) moved by M; the rest of the body follows as the web build
   does. A flat face whose walls run straight along its normal is a plane: the walls run on or are cut back to meet it
   (exact, no boolean). A round hole is filled and cut again along its moved axis (a through hole stays through, a
   blind one keeps its depth); moved along its own axis it is lifted: the flat ring round each rim becomes a cone from
   the ring's outer edge to the moved rim (a blind hole's floor goes with it), and the body remembers the rings, so the
   hole moved again rebuilds them (web liftBore). An outer wall (a cylinder, a flat face with slanted walls) is moved as
   one surface and the body rebuilt round it. Anything else, a flat face slid or turned in its own plane among them:
   the face's points move and the faces round it bend smoothly to follow (web deformMesh: ruled patches and resampled
   faces; a plain stretch when none has to bend). NULL with
   SS_ERR_INVALID when the result would not be a valid body ("Operation failed because the resulting body wouldn't be
   valid"; the hole left the body or cut it in two, a face turned over or pierced another). *new_face (may be NULL):
   the moved face's number in the new body, or -1. Release with ss_mesh_free. */
ss_mesh *ss_mesh_move_face(const ss_mesh *m, int face, const double M[16], int *new_face);
/* The same; live != 0 while the finger is still dragging: the smooth bending of the faces round it is made coarser and
   quicker (web: opts.live), on release (live 0) at full quality. */
ss_mesh *ss_mesh_move_face_ex(const ss_mesh *m, int face, const double M[16], int live, int *new_face);
/* Stretch body with a tilt (web v27 draftMatrix): the matrix for ss_mesh_move_face that moves flat face `face` out by distance
   along its normal and scales it about its outline's centre so the walls lean by draft_deg from their base (the nearest rim
   where the walls start, *base_h, may be NULL). 1 on success, 0 if the face is not flat. */
/* Extrude face (web extrudeFaceBody, no draft): a straight block grown from flat face `face` by v (> 0, joined) or cut into it
   (v < 0); NULL on failure (ss_last_error). */
ss_mesh *ss_mesh_extrude_face(const ss_mesh *m, int face, double v);
/* Shell (step 8.4, the web build v27's shell / shellAny on Manifold): the body hollowed to walls of thickness t. open_n / open_p (both NULL:
   a closed hollow): the normal and a point of a flat outer face left open. NULL on failure with err (may be NULL) holding the web's
   message: "Set a wall thickness first", "The wall is too thick for this body", "Pick a flat outer face to open". */
ss_mesh *ss_mesh_shell(const ss_mesh *m, double t, const double open_n[3], const double open_p[3], char *err, int err_cap);
/* M8 gap 4: the same with a cancel token (may be NULL), polled between stages; NULL and err "Cancelled" once requested. */
ss_mesh *ss_mesh_shell_ex(const ss_mesh *m, double t, const double open_n[3], const double open_p[3], ss_cancel *cancel,
                          char *err, int err_cap);
/* Revolve (web x24Rev / x24Helix): the closed loop [r0, z0, r1, z1, ...] (n points; r = distance from the axis, z = along
   it) turned angle_deg about the axis; height != 0 makes a helix rising height over the turn (any angle, a thread).
   Point = origin + r cos t U + r sin t V + z N. NULL with the web's message in err on failure. */
ss_mesh *ss_revolve(const double *loop, int n, double angle_deg, double height, const double origin[3], const double U[3],
                    const double V[3], const double N[3], char *err, int err_cap);
/* Section View (web trimByPlane): the part of m where n . x >= d (n unit). May be empty. NULL on failure. */
ss_mesh *ss_mesh_trim_plane(const ss_mesh *m, const double n[3], double d);
/* Lattice deform (owner 2026-11-18, 3ds Max FFD). frame: origin then three vectors X, Y, Z (12 numbers).
   SS_LATTICE_BOX: origin = the box's min corner, X / Y / Z its edges; n = points along X, Y, Z (2..64; degree n - 1
   Bernstein). SS_LATTICE_CYLINDER: origin = the base centre, Z = the axis (its height), X / Y = two radius vectors at
   right angles; n = rings across the radius (centre first, >= 2), points round (>= 3, periodic cubic B-spline),
   levels along Z (>= 2). Control point (i, j, k) is number i + n0 (j + n1 k); rest and moved hold x, y, z for each.
   x' = x + sum w_ijk(x) (moved - rest): an untouched lattice changes nothing. NULL with a message on failure. */
enum { SS_LATTICE_BOX = 0, SS_LATTICE_CYLINDER = 1 };
ss_mesh *ss_mesh_lattice(const ss_mesh *m, int kind, const int n[3], const double frame[12], const double *rest,
                         const double *moved, char *err, int err_cap);
/* Options (owner 2026-11-18, 3ds Max): flags SS_LATTICE_ALL_VERTICES moves points outside the lattice too (Bernstein
   carried on; default: Only In Volume, points outside stay); tension 0..1 pulls the deformation tight to straight
   lines between the control points, continuity 0..1 makes it more local (clamped cubic B-spline). 0, 0: Bernstein. */
#define SS_LATTICE_ALL_VERTICES 1
ss_mesh *ss_mesh_lattice_ex(const ss_mesh *m, int kind, const int n[3], const double frame[12], const double *rest,
                            const double *moved, int flags, double tension, double continuity, char *err, int err_cap);
/* Weights with the options; returns the count, minus the count for a point outside (Only In Volume: all 0), 0 for bad sizes. */
int ss_lattice_weights_ex(int kind, const int n[3], const double frame[12], const double p[3], int flags, double tension,
                          double continuity, double *w);
/* The weights of every control point at p (n0 n1 n2 values into w); returns their count, 0 for bad sizes. */
int ss_lattice_weights(int kind, const int n[3], const double frame[12], const double p[3], double *w);
/* m refined so no edge is longer than max_edge (Manifold RefineToLength, flat: the shape does not change), within
   max_tris triangles (a longer edge is used, *capped = 1, if it would be over; m itself if m is already over). */
ss_mesh *ss_mesh_refine_to(const ss_mesh *m, double max_edge, int max_tris, int *capped);
int ss_revolve_segments(double angle_deg, double height, double r_max);  /* steps along the turn */
int ss_mesh_draft_matrix(const ss_mesh *m, int face, double distance, double draft_deg, double out[16], double *base_h);
/* Owner 6.6g (differs from the web build on purpose): flat face `face` turned by deg degrees about its own normal
   through its centre makes a twist, as the 3ds Max Twist modifier: a point at distance d from the body's far end along
   the axis turns by Angle x d / L (L the body's length along it); every cross-section keeps its shape, only turned.
   Angles above 360 do not wrap. The same face of a twisted body turned again adds to the angle already there; pulled
   along the axis (ss_mesh_move_face), the same angle is spread over the new length. Rings across the axis: at most 5
   degrees each (10 while live), at least 8. Refused (SS_ERR_INVALID) only for a real self-intersection. new_face: the
   turned face in the result. */
ss_mesh *ss_mesh_twist_face(const ss_mesh *m, int face, double deg, int live, int *new_face);
/* For the twist label: out[0] the twist already on `face` (degrees, 0 if none), out[1] the body's length along the face's
   normal (from its far end; of the untwisted body for a twisted face). Returns 0 if face is not flat. */
int ss_mesh_face_twist(const ss_mesh *m, int face, double out[2]);

/* ---- Bend (owner 6.6h, 2026-11-12; beyond the web build v27, like the twist) ----
   A rotary-draw tube bend. ss_mesh_bend_frame: the body's bend frame; out[0..2] a point on the neutral axis (the middle
   of the section) at the body's start, out[3..5] the axis (the extrusion direction: every face across or along it, the
   longest such; else the box's longest axis), out[6] the body's length along it, out[7..9] "up" (across the axis, the
   nearest to world Z), out[10..13] the half thickness from the neutral axis towards up, down, w (= axis x up) and -w.
   Returns 0 on failure.
   ss_mesh_bend: the part before `start` (mm from the body's start along axis) stays; from there the body wraps round a
   centre at `radius` from the neutral axis towards `toward`, by `deg` degrees: an arc of length radius x angle, then
   the straight free leg at that angle. The neutral axis keeps its length, every section its shape and size. The angle
   stops at the most the free length allows ((length - start) / radius); *applied_deg gets the angle made. Rings at
   most 3 degrees (6 while live). NULL with SS_ERR_INVALID and "invalid · R < half thickness" if radius is not larger
   than the bent part's half thickness towards the centre, or SS_ERR_INVALID for a real self-intersection. */
int ss_mesh_bend_frame(const ss_mesh *m, double out[14]);
ss_mesh *ss_mesh_bend(const ss_mesh *m, const double origin[3], const double axis[3], const double toward[3], double start,
                      double radius, double deg, int live, double *applied_deg);

/* ---- Fillet and Chamfer (milestone 8, step 8.2a): the web build v27's algorithm on Manifold (filletTools / filletEdges) ----
   Rounds (chamfer = 0) or chamfers (chamfer = 1) the edge chains chain_ids[0..n) (numbers of ss_mesh_chain) of the body. r: the size in mm
   (the radius, or the first distance); r2: a chamfer's second distance (0: equal); angle_deg: a chamfer's distance + angle mode (0: off);
   rho: a conic fillet's shape 0.05 to 0.95 (0: circular); live: the coarser step the web uses while a handle is dragged (8 degrees, not 4).
   Returns a new body, or NULL with err (may be NULL) holding the web's message: "Could not follow the faces along this edge", "That size is too
   big for the faces next to this edge", "Operation failed because the resulting body wouldn't be valid". *warn is 1 when the web's
   "Adjoining edge not blended" applies (the result is still made). */
ss_mesh *ss_mesh_fillet_edges(const ss_mesh *m, const int *chain_ids, int n, int chamfer, double r, double r2, double angle_deg, double rho,
                              int live, int *warn, char *err, int err_cap);
/* M8 gap 4: the same with a cancel token (may be NULL), polled per section and between the booleans: NULL and err "Cancelled"
   once requested; the body is unchanged. */
ss_mesh *ss_mesh_fillet_edges_ex(const ss_mesh *m, const int *chain_ids, int n, int chamfer, double r, double r2, double angle_deg,
                                 double rho, int live, ss_cancel *cancel, int *warn, char *err, int err_cap);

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

/* ---- files (milestone 7, step 7.1): the web build v27's .ss bodies, STL and OBJ ---- */

/* A body as a .ss file stores it (web C.serialize: shape.vp, shape.tv): the welded vertex positions (x, y, z each; full
   doubles, owner's M7 answer 2) and three vertex numbers per triangle, wound outward, in ss_mesh_render_data's order.
   *vp gets 3 x *nv doubles, *tv 3 x *nt ints, both malloc'ed (release each with ss_free). 1 on success, 0 on failure. */
int ss_mesh_encode(const ss_mesh *m, double **vp, int *nv, int **tv, int *nt);
/* A body from a .ss file's vertices and triangles, as the web build reads one (C.deserialize): Manifold from the mesh,
   then the web clean (seam scraps removed: simplify at max(1e-9, 2e-6 x box diagonal), kept only if a volume above
   1e-12 stays). NULL with SS_ERR_INVALID if it is not a closed solid with a positive volume (the web build skips such a
   body and counts it). The new body has no face runs, lift or twist memory (as after the web build's Open). */
ss_mesh *ss_mesh_decode(const double *vp, int nv, const int *tv, int nt);
/* M9 items 9-10 (sweep.cpp). Sweep: the closed planar profile (n points x, y, z) carried along the path (m points) with
   mitred corners, or each corner first replaced by an arc of radius round_r (> 0: web "Round"). Loft: k closed profiles one
   after the other in pts (counts[i] points each), in the loft's order; smooth 1 = a Catmull-Rom skin through them, 0 = ruled; + 2 = Round ends (each
   end closes past its profile, along the skin's own slope, on an even net of cells instead of a flat cap).
   Both capped; NULL with err (the web's words) when refused. */
ss_mesh *ss_sweep(const double *profile, int n, const double *path, int m, double round_r, char *err, int err_cap);
ss_mesh *ss_loft(const double *pts, const int *counts, int k, int smooth, char *err, int err_cap);
/* M10 Loft L3 (owner 2026-12-01): ss_loft with a guide rail (m points x, y, z): between the profiles every ring is scaled
   about its centre, in its plane, so its far side toward the rail lies on the rail (the outline follows the rail). The
   rail runs from the first profile to the last (its ends on their edges). m < 2: as ss_loft. */
ss_mesh *ss_loft_rail(const double *pts, const int *counts, int k, int smooth, const double *rail, int m, char *err, int err_cap);
/* M10 Loft L4 (owner 2026-12-01): ss_loft_rail whose first / last span leaves its profile along a direction: t0 / t1
   (x, y, z, NULL = free) scaled by w0 / w1 (0..3, 1 = the span's own length): a loft from a body's face, tangent to the
   body (the face normal). The end profiles are kept exactly. */
ss_mesh *ss_loft_tangent(const double *pts, const int *counts, int k, int smooth, const double *rail, int m,
                         const double *t0, double w0, const double *t1, double w1, char *err, int err_cap);
/* Binary STL of n bodies in one file (web stlBinary): an 80-byte header (header, or "SolidSketch Android binary STL" for
   NULL; zero padded), the triangle count, then per triangle its unit normal from its corners, its three corners
   (float32, little-endian) and a 0 attribute word. Every body given, hidden ones too (owner's M7 answer 9). Returns
   malloc'ed bytes (ss_free) and their number in *size, or NULL. */
unsigned char *ss_stl_binary(const ss_mesh *const *m, int n, const char *header, int *size);
/* OBJ text of n bodies (web objText): "# <app>" (NULL: "SolidSketch Android"), then per body "o body_<k>", its
   "v x y z" lines (shortest exact numbers) and "f a b c" lines (1-based, numbered across the bodies). Returns a
   malloc'ed NUL-terminated text (ss_free) and its length in *size, or NULL. */
char *ss_obj_text(const ss_mesh *const *m, int n, const char *app, int *size);

/* Scene tools (docs/SCENE-TOOLS.md, owner 2026-12-26). All return a new closed body, or NULL with a message in err. */
/* The body rounded like a subdivision surface: every triangle split 2^level per side (level 1..4), then averaged with its
   neighbours; amount 0..1 mixes between the sharp and the smooth body. */
ss_mesh *ss_mesh_smooth(const ss_mesh *m, double amount, int level, char *err, int err_cap);
/* A field line drawn by one stroke (n points, 3 numbers each): a round line of radius r that thins out to its end, with
   `companions` finer threads fanning out up to `spread` at right angles to `side` (NULL: any), and an arrowhead at each
   of `arrows` (0..1 along the line). */
ss_mesh *ss_field_line(const double *pts, int n, double r, int companions, double spread, const double side[3],
                       const double *arrows, int arrow_count, char *err, int err_cap);
/* A ground patch (corner, two sides u and v, nu x nv cells, thick below) with a mountain under each of k ridge lines:
   counts[i] points at their crest height, falling to the ground over slope[i]. rough 0..1 adds creases (the same for the
   same seed); the crest lines themselves keep their height. */
ss_mesh *ss_terrain(const double corner[3], const double u[3], const double v[3], int nu, int nv, double thick,
                    const double *pts, const int *counts, const double *slope, int k, double rough, unsigned seed,
                    char *err, int err_cap);
/* A round groove (`width` across, half as deep) along a line laid on the body's surface; closed: 1 = a ring. */
ss_mesh *ss_mesh_groove(const ss_mesh *m, const double *path, int n, int closed, double width, char *err, int err_cap);
/* Surface lines: strokes laid on m as one body of thin lines, half sunk in its surface. counts[k]: the points of line k,
 * negative for a closed one; width[k]: how thick it is. */
ss_mesh *ss_surface_lines(const ss_mesh *m, const double *path, const int *counts, const double *width, int lines, char *err, int err_cap);
/* Clean lines: the mesh lines go wherever the surface bends less than angle degrees (up to 60); its edges stay. */
ss_mesh *ss_mesh_clean(const ss_mesh *m, double angle, char *err, int err_cap);
/* The same groove all the way round where the plane n . x = d (n of length 1) cuts the body. */
ss_mesh *ss_mesh_ring_groove(const ss_mesh *m, const double n[3], double d, double width, char *err, int err_cap);
/* An opening: the closed outline laid on the body's surface, sunk by depth (> 0) or raised by it (< 0) along the
   surface's mean normal; the floor follows the surface. slope: how far the wall leans in, 0..0.9 of the way to the
   outline's middle. */
ss_mesh *ss_mesh_opening(const ss_mesh *m, const double *path, int n, double depth, double slope, char *err, int err_cap);

#ifdef __cplusplus
}
#endif

#endif /* SSCORE_H */

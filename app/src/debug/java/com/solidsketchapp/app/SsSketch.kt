package com.solidsketchapp.app

/**
 * Debug-only Kotlin binding of sscore's sketch: lines, circles, snapping, closed regions (sscore.h, milestone 5; native glue in
 * app/src/main/cpp/sscore_sketch_jni.cpp, compiled into debug builds only). Plane coordinates are mm. A sketch is a
 * handle from [create]; release it with [free].
 */
object SsSketch {
    init {
        System.loadLibrary("sscore_jni")
    }

    // snap kinds (SS_SNAP_*)
    const val NONE = 0
    const val GRID = 1
    const val ORIGIN = 2
    const val ENDPOINT = 3
    const val START = 4
    const val HORIZONTAL = 5
    const val VERTICAL = 6
    const val MIDPOINT = 7
    const val INTERSECTION = 8
    const val CENTRE = 9
    const val QUADRANT = 10
    const val EDGE = 11
    const val EDGE_X = 12
    const val FACE_CENTRE = 13

    @JvmStatic external fun create(): Long
    @JvmStatic external fun free(h: Long)
    @JvmStatic external fun clear(h: Long)
    @JvmStatic external fun newShape(h: Long): Int
    /** Undo (step 6.1): a full copy (free it with [free]); [assign] makes dst a copy of src (cached regions are redone);
     *  [same]: the same lines, circles, face edges and origin. */
    @JvmStatic external fun clone(h: Long): Long
    @JvmStatic external fun assign(dst: Long, src: Long)
    @JvmStatic external fun same(a: Long, b: Long): Boolean
    /** The new line's id, or 0 if it has no length. Shape 0 = a loose line. */
    @JvmStatic external fun addLine(h: Long, ax: Double, ay: Double, bx: Double, by: Double, shape: Int): Int
    @JvmStatic external fun setLine(h: Long, id: Int, ax: Double, ay: Double, bx: Double, by: Double): Boolean
    @JvmStatic external fun removeLine(h: Long, id: Int): Boolean
    /** ax, ay, bx, by, or null if there is no such line. */
    @JvmStatic external fun line(h: Long, id: Int): DoubleArray?
    /** All lines, 6 doubles each: id, shape, ax, ay, bx, by. */
    @JvmStatic external fun lines(h: Long): DoubleArray
    /** A rectangle with opposite corners a and b: shape id and its 4 line ids, or null if it has no width or height. */
    @JvmStatic external fun addRect(h: Long, ax: Double, ay: Double, bx: Double, by: Double): IntArray?
    /** The new circle's id, or 0 if r is not > 0. */
    @JvmStatic external fun addCircle(h: Long, cx: Double, cy: Double, r: Double, shape: Int): Int
    @JvmStatic external fun setCircle(h: Long, id: Int, cx: Double, cy: Double, r: Double): Boolean
    @JvmStatic external fun removeCircle(h: Long, id: Int): Boolean
    /** cx, cy, r, or null if there is no such circle. */
    @JvmStatic external fun circle(h: Long, id: Int): DoubleArray?
    /** All circles, 5 doubles each: id, shape, cx, cy, r. */
    @JvmStatic external fun circles(h: Long): DoubleArray
    /** Snapped x, y and the snap kind (see sscore.h ss_sketch_snap). */
    @JvmStatic external fun snap(h: Long, x: Double, y: Double, tol: Double, grid: Double, anchor: DoubleArray?,
                                 start: DoubleArray?): DoubleArray
    @JvmStatic external fun gridStep(worldPerPx: Double): Double
    /** The end point giving a -> b the length, keeping a and the direction; null if impossible. */
    @JvmStatic external fun withLength(ax: Double, ay: Double, bx: Double, by: Double, length: Double): DoubleArray?
    /** A typed length in mm, or NaN if the text is not a length > 0. */
    @JvmStatic external fun parseLength(text: String): Double
    /** A typed circle size as a diameter ("20", "⌀ 20", "R 10" = radius), or NaN. */
    @JvmStatic external fun parseDiameter(text: String): Double
    /** A typed rectangle size: [w] for one value, [w, h] for "40 x 25", or null. */
    @JvmStatic external fun parseSizePair(text: String): DoubleArray?
    /** Goes up on every change of lines or circles. */
    @JvmStatic external fun version(h: Long): Int
    /** The sketch's closed regions as a handle (see sscore.h ss_sketch_regions); release it with [regionsFree]. */
    @JvmStatic external fun regions(h: Long): Long
    @JvmStatic external fun regionsFree(r: Long)
    /** count, then per region: area, inside x, y, loop count, loops (point count, x, y...), triangle count, triangles
     *  (6 doubles each). Loop 0 is the outline, the others are holes. */
    @JvmStatic external fun regionsData(r: Long): DoubleArray
    /** The region at (x, y), or -1. */
    @JvmStatic external fun regionAt(r: Long, x: Double, y: Double): Int
    /** Region i of [regions] handle r extruded on a plane (12 doubles: origin, u, v, n) from offset [from] to [to] mm
     *  along its normal: a mesh handle (release with SsNative.free), or 0 (SsNative.lastError says why). */
    @JvmStatic external fun extrude(r: Long, i: Int, plane: DoubleArray, from: Double, to: Double): Long
    /** How far [prism] (a region extruded a long way from the plane through [origin] along unit normal [n]) goes
     *  before it enters [body] (step 5.8, the cut preview): {1, reach}, {0} if they do not overlap, {-1} on failure.
     *  Manifold only; off the UI thread. */
    @JvmStatic external fun overlapReach(body: Long, prism: Long, origin: DoubleArray, n: DoubleArray): DoubleArray
    /** A mesh's edge lines for drawing, 6 floats per edge, where faces meet at more than [crease] degrees. */
    @JvmStatic external fun edgeData(mesh: Long, crease: Double): FloatArray?
    /** Studio view's wires: four-sided cells without their diagonals, clean also after a cut. */
    @JvmStatic external fun wireData(mesh: Long): FloatArray?

    // ---- body faces (step 5.7; sscore.h ss_mesh_ray_hit, ss_mesh_flat_face, ss_sketch_set_face, ss_sketch_set_origin) ----
    /** The nearest triangle of a mesh hit by a ray (6 doubles): triangle, distance; or null. */
    @JvmStatic external fun rayHit(mesh: Long, ray: DoubleArray): DoubleArray?
    /** The flat face triangle [tri] lies in: its plane (12 doubles), then its loops (count, then per loop n and n x, y
     *  pairs; the outline counter-clockwise, holes clockwise); null on a curved surface. */
    @JvmStatic external fun flatFace(mesh: Long, tri: Int): DoubleArray?
    /** The face being sketched on (loops as [flatFace] gives them), or null: its edges snap and split regions. */
    @JvmStatic external fun setFace(h: Long, loops: DoubleArray?)
    /** Where the world origin lies on the sketch plane (u, v), or null if it is not on it. */
    @JvmStatic external fun setOrigin(h: Long, uv: DoubleArray?)

    // ---- editing (step 5.6; sscore.h ss_sketch_rect_at ... ss_sketch_drag_free) ----
    const val DRAG_POINT = 1
    const val DRAG_CORNER = 2
    const val DRAG_LINE = 3
    const val DRAG_SIDE = 4
    const val DRAG_CENTRE = 5
    const val DRAG_RADIUS = 6

    /** The rectangle with a corner at (x, y): its 4 corners in loop order from there (8 doubles), or null. */
    @JvmStatic external fun rectAt(h: Long, x: Double, y: Double): DoubleArray?
    /** A typed length for line id: a rectangle stays one; another line keeps its start. */
    @JvmStatic external fun setLength(h: Long, id: Int, length: Double): Boolean
    // Horizontal / Vertical results (SS_LEVEL_*, step 5.8)
    const val LEVEL_NONE = 0
    const val LEVEL_DONE = 1
    const val LEVEL_ALREADY = 2
    const val LEVEL_RECT = 3
    /** Line id made exactly horizontal or [vertical] about its first end, same length (web: the constraint chips). */
    @JvmStatic external fun level(h: Long, id: Int, vertical: Boolean): Int
    /** Line id turned about its first end to [degrees] (from the plane's x axis), same length (web: the ANGLE label). */
    @JvmStatic external fun setAngle(h: Long, id: Int, degrees: Double): Int
    /** Removes every line with an end at (x, y); returns how many. */
    @JvmStatic external fun deletePoint(h: Long, x: Double, y: Double): Int
    /** Removes loop k (0 the outline, 1.. holes) of region i of regions handle r; returns how many lines and circles. */
    @JvmStatic external fun deleteLoop(h: Long, r: Long, i: Int, k: Int): Int
    /** Drags (handles, 0 if nothing there; release with [dragFree]). */
    @JvmStatic external fun dragPoint(h: Long, x: Double, y: Double): Long
    @JvmStatic external fun dragLine(h: Long, id: Int, px: Double, py: Double): Long
    @JvmStatic external fun dragCircle(h: Long, id: Int, radius: Boolean): Long
    @JvmStatic external fun dragKind(d: Long): Int
    /** The finger at (x, y): snap kind, then the dragged point (x, y), a line's two ends, or a radius (r, 0). */
    @JvmStatic external fun dragTo(d: Long, x: Double, y: Double, tol: Double, grid: Double): DoubleArray
    @JvmStatic external fun dragCancel(d: Long)
    @JvmStatic external fun dragFree(d: Long)
}

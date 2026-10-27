package com.solidsketchapp.app

/**
 * Kotlin binding of the sscore C API (sscore/include/sscore.h) for solids.
 * A handle is a native mesh pointer; 0 means the call failed (see [lastError]). Every non-zero handle must be
 * released with [free]. Calls can be slow (exact booleans): keep them off the UI thread.
 */
object SsNative {
    init {
        System.loadLibrary("sscore_jni")
    }

    const val UNION = 0
    const val SUBTRACT = 1
    const val INTERSECT = 2

    @JvmStatic external fun box(x: Double, y: Double, z: Double, dx: Double, dy: Double, dz: Double): Long
    @JvmStatic external fun cylinder(cx: Double, cy: Double, cz: Double, r: Double, h: Double, segments: Int): Long
    @JvmStatic external fun sphere(cx: Double, cy: Double, cz: Double, r: Double, segments: Int, rings: Int): Long

    const val ENGINE_CGAL = 0
    const val ENGINE_MANIFOLD = 1

    const val OK = 0
    const val ERR_ARGS = 1
    const val ERR_FAILED = 2
    const val ERR_TIMEOUT = 3
    const val ERR_CANCELLED = 4
    const val ERR_MEMORY = 5

    /** Time limit of the CGAL fallback (ss_boolean's SS_FALLBACK_MS_DEFAULT). */
    const val FALLBACK_MS_DEFAULT = 10_000

    /** a op b (Manifold first, CGAL fallback with the default time limit); a and b stay valid and unchanged. */
    @JvmStatic external fun booleanOp(a: Long, b: Long, op: Int): Long

    /** [booleanOp] with the fallback's time limit, a cancel token from [cancelNew] (0: none) and the free memory in
     *  bytes for the memory guard (0: unknown). Prefer [BooleanJob]. */
    @JvmStatic external fun booleanEx(a: Long, b: Long, op: Int, fallbackMs: Int, cancel: Long, memAvailable: Long): Long
    @JvmStatic external fun cancelNew(): Long
    @JvmStatic external fun cancelRequest(cancel: Long)
    @JvmStatic external fun cancelFree(cancel: Long)

    /** Drops one holder of the mesh; it is deleted when no holder is left (a new mesh has one). */
    @JvmStatic external fun free(handle: Long)
    /** Adds a holder (undo steps keep the meshes they show alive, step 6.1); returns the handle. */
    @JvmStatic external fun retain(handle: Long): Long
    @JvmStatic external fun holders(handle: Long): Int
    @JvmStatic external fun triangleCount(handle: Long): Int
    @JvmStatic external fun volume(handle: Long): Double

    /** 18 floats per triangle: per corner x,y,z,nx,ny,nz. Null on failure. */
    @JvmStatic external fun renderData(handle: Long, creaseDeg: Double): FloatArray?

    /** About the last call on this thread: error text and code ([OK], [ERR_FAILED], ...), and for a boolean the
     *  engine of its result ([ENGINE_MANIFOLD], [ENGINE_CGAL], -1 if none) and why Manifold's result was not used. */
    @JvmStatic external fun lastError(): String
    @JvmStatic external fun lastErrorCode(): Int
    @JvmStatic external fun lastEngine(): Int
    @JvmStatic external fun lastFallbackReason(): String
}

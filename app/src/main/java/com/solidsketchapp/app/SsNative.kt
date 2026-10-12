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

    /** a op b; a and b stay valid and unchanged. */
    @JvmStatic external fun booleanOp(a: Long, b: Long, op: Int): Long

    @JvmStatic external fun free(handle: Long)
    @JvmStatic external fun triangleCount(handle: Long): Int
    @JvmStatic external fun volume(handle: Long): Double

    /** 18 floats per triangle: per corner x,y,z,nx,ny,nz. Null on failure. */
    @JvmStatic external fun renderData(handle: Long, creaseDeg: Double): FloatArray?

    @JvmStatic external fun lastError(): String
}

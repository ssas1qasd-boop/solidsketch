package com.solidsketchapp.app

/**
 * Debug-only Kotlin binding for moving and turning a body (sscore.h, milestone 6, step 6.3; native glue in
 * app/src/main/cpp/sscore_faces_jni.cpp, debug builds only). Matrices are DoubleArray(16), column-major (web: rotMat,
 * transMat, applyMat).
 */
object SsMove {
    init {
        System.loadLibrary("sscore_jni")
    }

    /** [mesh] moved and turned by [m]: a new mesh handle (release with SsNative.free), or 0 if not a valid body. */
    @JvmStatic external fun transform(mesh: Long, m: DoubleArray): Long
    /** Turn by [deg] degrees about [axis] through [c] (web: rotMat). */
    @JvmStatic external fun rotation(axis: DoubleArray, deg: Double, c: DoubleArray): DoubleArray

    /** Points a move snaps to (web scaleSnapPoints): corners and edge middles (every edge point and the middle of each
     *  piece), flat face centres, the middle of the body's box; x, y, z each. */
    @JvmStatic external fun snapPoints(mesh: Long): DoubleArray

    /** A move by [t] (web: transMat). */
    fun translation(t: DoubleArray) = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, t[0], t[1], t[2], 1.0)

    /** M p (web: applyMat). */
    fun apply(m: DoubleArray, p: DoubleArray) = DoubleArray(3) { m[it] * p[0] + m[4 + it] * p[1] + m[8 + it] * p[2] + m[12 + it] }
}

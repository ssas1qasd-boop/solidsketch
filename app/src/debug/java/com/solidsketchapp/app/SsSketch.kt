package com.solidsketchapp.app

/**
 * Debug-only Kotlin binding of sscore's sketch (sscore.h, milestone 5; native glue in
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

    @JvmStatic external fun create(): Long
    @JvmStatic external fun free(h: Long)
    @JvmStatic external fun clear(h: Long)
    @JvmStatic external fun newShape(h: Long): Int
    /** The new line's id, or 0 if it has no length. Shape 0 = a loose line. */
    @JvmStatic external fun addLine(h: Long, ax: Double, ay: Double, bx: Double, by: Double, shape: Int): Int
    @JvmStatic external fun setLine(h: Long, id: Int, ax: Double, ay: Double, bx: Double, by: Double): Boolean
    @JvmStatic external fun removeLine(h: Long, id: Int): Boolean
    /** ax, ay, bx, by, or null if there is no such line. */
    @JvmStatic external fun line(h: Long, id: Int): DoubleArray?
    /** All lines, 6 doubles each: id, shape, ax, ay, bx, by. */
    @JvmStatic external fun lines(h: Long): DoubleArray
    /** Snapped x, y and the snap kind (see sscore.h ss_sketch_snap). */
    @JvmStatic external fun snap(h: Long, x: Double, y: Double, tol: Double, grid: Double, anchor: DoubleArray?,
                                 start: DoubleArray?): DoubleArray
    @JvmStatic external fun gridStep(worldPerPx: Double): Double
    /** The end point giving a -> b the length, keeping a and the direction; null if impossible. */
    @JvmStatic external fun withLength(ax: Double, ay: Double, bx: Double, by: Double, length: Double): DoubleArray?
    /** A typed length in mm, or NaN if the text is not a length > 0. */
    @JvmStatic external fun parseLength(text: String): Double
}

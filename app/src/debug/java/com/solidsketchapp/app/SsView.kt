package com.solidsketchapp.app

/**
 * Debug-only Kotlin binding of sscore's sketch planes and 3D view camera (sscore.h, milestone 5; native glue in
 * app/src/main/cpp/sscore_view_jni.cpp, compiled into debug builds only).
 * A camera is a DoubleArray(14): target x, y, z, dist, yaw, pitch, fov (degrees), width, height, then its turn q (w, x, y,
 * z; owner 2026-11-17: free orbit without limits), then ortho (1 orthographic, 0 perspective). Screen coordinates are
 * dp from the view's top-left corner. Functions that change a camera change the array in place.
 */
object SsView {
    init {
        System.loadLibrary("sscore_jni")
    }

    const val TOP = 0
    const val FRONT = 1
    const val SIDE = 2

    const val DIST = 3
    const val YAW = 4
    const val PITCH = 5
    const val WIDTH = 7
    const val HEIGHT = 8
    const val Q = 9
    /** 1: orthographic (Change view sides; owner 2026-11-17), 0: perspective. The eye then sits ORTHO_BACK x dist back. */
    const val ORTHO = 13
    const val ORTHO_BACK = 1000.0

    /** The turn q of camera [a] eased toward [b]'s by [k] (spherical, the short way round). */
    fun slerp(a: DoubleArray, b: DoubleArray, k: Double): DoubleArray {
        val p = DoubleArray(4) { a[Q + it] }; val q = DoubleArray(4) { b[Q + it] }
        var d = (0..3).sumOf { p[it] * q[it] }
        if (d < 0) { for (i in 0..3) q[i] = -q[i]; d = -d }
        val out = if (d > 0.9995) DoubleArray(4) { p[it] + (q[it] - p[it]) * k } else {
            val th = kotlin.math.acos(d.coerceIn(-1.0, 1.0)); val s = kotlin.math.sin(th)
            val wa = kotlin.math.sin((1 - k) * th) / s; val wb = kotlin.math.sin(k * th) / s
            DoubleArray(4) { p[it] * wa + q[it] * wb }
        }
        val l = kotlin.math.sqrt(out.sumOf { it * it })
        return if (l > 0) DoubleArray(4) { out[it] / l } else doubleArrayOf(1.0, 0.0, 0.0, 0.0)
    }

    @JvmStatic external fun cameraDefault(width: Double, height: Double): DoubleArray
    @JvmStatic external fun matrices(cam: DoubleArray, view: FloatArray, proj: FloatArray)
    @JvmStatic external fun position(cam: DoubleArray): DoubleArray
    /** Ray through a screen point: origin x, y, z, direction x, y, z. */
    @JvmStatic external fun ray(cam: DoubleArray, x: Double, y: Double): DoubleArray
    /** Screen point of a world point, or null if it is behind the camera. */
    @JvmStatic external fun project(cam: DoubleArray, world: DoubleArray): DoubleArray?
    @JvmStatic external fun worldPerPx(cam: DoubleArray, at: DoubleArray?): Double
    @JvmStatic external fun orbit(cam: DoubleArray, dx: Double, dy: Double, pivot: DoubleArray?)
    @JvmStatic external fun pointUnder(cam: DoubleArray, x: Double, y: Double): DoubleArray?
    /** Zoom by k about [about] (null: the point under x, y); returns the point used, or null. */
    @JvmStatic external fun zoomAt(cam: DoubleArray, x: Double, y: Double, k: Double, about: DoubleArray?): DoubleArray?
    @JvmStatic external fun pan(cam: DoubleArray, dx: Double, dy: Double, at: DoubleArray?)
    /** The camera looking straight at a plane (12 doubles: origin, u, v, n); extent u0, v0, u1, v1 of the drawing, or null. */
    @JvmStatic external fun lookAtPlane(cam: DoubleArray, basis: DoubleArray, extent: DoubleArray?): DoubleArray
    /** Owner 2026-11-17 "Change view": [cam] looking straight from one side ([VIEW_NAMES] index) at [center], same
     *  distance; the view stays free afterwards. */
    @JvmStatic external fun standardView(cam: DoubleArray, which: Int, center: DoubleArray): DoubleArray?
    /** In ss_camera_standard_view's order (SS_VIEW_ISO, TOP, FRONT, RIGHT, BACK, LEFT, BOTTOM). */
    val VIEW_NAMES = listOf("Isometric", "Top", "Front", "Right", "Back", "Left", "Bottom")
    @JvmStatic external fun gridStep(cam: DoubleArray): Double
    /** Principal plane: origin, u, v, n (12 doubles). */
    @JvmStatic external fun planeBasis(plane: Int): DoubleArray
    /** Where a ray (6 doubles from [ray]) meets a plane (12 doubles): u, v, t; null if it does not. */
    @JvmStatic external fun planeRayHit(basis: DoubleArray, ray: DoubleArray): DoubleArray?
}

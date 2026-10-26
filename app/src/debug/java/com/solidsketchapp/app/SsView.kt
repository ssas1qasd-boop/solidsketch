package com.solidsketchapp.app

/**
 * Debug-only Kotlin binding of sscore's sketch planes and 3D view camera (sscore.h, milestone 5; native glue in
 * app/src/main/cpp/sscore_view_jni.cpp, compiled into debug builds only).
 * A camera is a DoubleArray(9): target x, y, z, dist, yaw, pitch, fov (degrees), width, height. Screen coordinates are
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
    @JvmStatic external fun gridStep(cam: DoubleArray): Double
    /** Principal plane: origin, u, v, n (12 doubles). */
    @JvmStatic external fun planeBasis(plane: Int): DoubleArray
    /** Where a ray (6 doubles from [ray]) meets a plane (12 doubles): u, v, t; null if it does not. */
    @JvmStatic external fun planeRayHit(basis: DoubleArray, ray: DoubleArray): DoubleArray?
}

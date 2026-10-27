package com.solidsketchapp.app

/**
 * Debug-only Kotlin binding of a body's faces and edges (sscore.h, "faces and edges of a body", milestone 6, step 6.2;
 * native glue in app/src/main/cpp/sscore_faces_jni.cpp, compiled into debug builds only). As the web build v27 finds
 * them: a face is a whole smooth surface (a cylinder wall is one face), a sliver along an edge is no face and no edge.
 * Worked out once per mesh in sscore, on first use. A camera is SsView's DoubleArray(9); screen points are dp.
 */
object SsFaces {
    init {
        System.loadLibrary("sscore_jni")
    }

    /** The face of every triangle, in renderData's order. */
    @JvmStatic external fun triFaces(mesh: Long): IntArray
    /** area, centre x, y, z, normal x, y, z, flat (1/0); null if there is no such face. */
    @JvmStatic external fun faceInfo(mesh: Long, face: Int): DoubleArray?
    /** A round face (web: surfCylinder): radius, centre x, y, z, axis x, y, z, hole (1/0); null if flat or not round. */
    @JvmStatic external fun faceCylinder(mesh: Long, face: Int): DoubleArray?
    /** The body's surface area (web: xtBodyArea). */
    @JvmStatic external fun area(mesh: Long): Double
    /** The edges to draw (web: md.edges): 6 floats per segment. */
    @JvmStatic external fun featureEdges(mesh: Long): FloatArray
    @JvmStatic external fun chainCount(mesh: Long): Int
    /** Edge (chain) i: face a, face b, closed (1/0), length, then x, y, z per point; null if none. */
    @JvmStatic external fun chain(mesh: Long, i: Int): DoubleArray?
    /** The nearest triangle hit by a ray (SsView.ray): triangle, distance; null if none (web: rayMesh). */
    @JvmStatic external fun pick(mesh: Long, ray: DoubleArray): DoubleArray?
    /** web edgeAt for one body: chain, screen distance, point x, y, z; null if none within [tol] dp. [hit]: distance to
     *  the nearest surface under the point (any body), or -1: edges behind it are hidden. */
    @JvmStatic external fun edgeAt(mesh: Long, cam: DoubleArray, x: Double, y: Double, tol: Double, hit: Double): DoubleArray?
    /** Screen distance in dp from (x, y) to chain i (web: chainScreenDist). */
    @JvmStatic external fun chainScreenDist(mesh: Long, cam: DoubleArray, i: Int, x: Double, y: Double): Double
}

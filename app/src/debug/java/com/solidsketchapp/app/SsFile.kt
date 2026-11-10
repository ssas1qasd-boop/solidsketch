package com.solidsketchapp.app

/**
 * Debug-only Kotlin binding of a body in a .ss file (sscore.h "files", milestone 7; native glue in
 * app/src/main/cpp/sscore_file_jni.cpp, compiled into debug builds only): the web build's C.serialize (vp / tv) and
 * C.deserialize (+ clean).
 */
object SsFile {
    init {
        System.loadLibrary("sscore_jni")
    }

    /** The body's welded points, x, y, z each in full doubles (owner's M7 answer 2), or null. */
    @JvmStatic external fun points(mesh: Long): DoubleArray?
    /** Its triangles, three point numbers each, wound outward, or null. */
    @JvmStatic external fun triangles(mesh: Long): IntArray?
    /** A body from a file's points and triangles (Manifold, then the web clean); 0 if it is not a closed solid (the
     *  web build skips such a body and counts it). Release with SsNative.free. */
    @JvmStatic external fun body(vp: DoubleArray, tv: IntArray): Long
}

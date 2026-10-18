package com.solidsketchapp.app

/**
 * Debug builds only: Kotlin binding of the sscore engine benchmark (sscore_bench_* in sscore.h, compiled with
 * SSCORE_BENCH). Release builds have neither this class nor the native functions.
 */
object SsBench {
    init {
        System.loadLibrary("sscore_jni")
    }

    const val CGAL = 0
    const val MANIFOLD = 1

    // indices into the array returned by run() (SS_BENCH_FIELDS in sscore.h)
    const val PASSED = 0
    const val SOLID = 1
    const val TRIANGLES = 2
    const val VOLUME = 3
    const val EXPECTED = 4
    const val TOTAL_MS = 5
    const val ENGINE_MS = 6
    const val PEAK_HEAP = 7
    const val BOOLEANS = 8
    const val CHECK_MS = 9

    @JvmStatic external fun count(): Int
    @JvmStatic external fun name(index: Int): String

    /** Runs case [index] on [engine]; err[0] receives the error text. Slow: never on the UI thread. */
    @JvmStatic external fun run(index: Int, engine: Int, err: Array<String?>): DoubleArray
}

package com.solidsketchapp.app

/** Milestone 8: the OpenCASCADE steps (sscore ss_brep.h). Not in the release build; absent in a build without OCCT. */
object SsOcct {
    /** True when this build links OpenCASCADE (the arm64 debug APK). */
    @JvmStatic external fun available(): Boolean

    /** Step 8.2: the body with the edges of the chains rounded by [radius] mm: a new mesh handle, or 0 (then [lastError] says why,
     *  for the calling thread). [pts] x, y, z of every chain one after the other, [counts] the points of each chain. */
    @JvmStatic external fun fillet(mesh: Long, pts: DoubleArray, counts: IntArray, radius: Double, timeMs: Int): Long

    /** Step 8.5: a STEP writer (AP214, mm); 0 without OCCT. Add bodies one by one, write, free. */
    @JvmStatic external fun stepNew(): Long
    /** [ok, exact, true faces, faceted faces, faceted triangles, fallback, volume written, mesh volume]; [lastError] when ok is 0. */
    @JvmStatic external fun stepAdd(step: Long, mesh: Long): DoubleArray
    @JvmStatic external fun stepWrite(step: Long, path: String): Boolean
    @JvmStatic external fun stepFree(step: Long)
    /** M8 gap 4: a cancel token (SsNative.cancelNew; 0: none) that stepAdd polls (then it fails with "Cancelled"). */
    @JvmStatic external fun stepSetCancel(step: Long, cancel: Long)

    /** AI agents ("+" > Files): the solids of a STEP file as mesh handles (empty: lastError()). */
    @JvmStatic external fun stepRead(path: String): LongArray
    @JvmStatic external fun lastError(): String
}

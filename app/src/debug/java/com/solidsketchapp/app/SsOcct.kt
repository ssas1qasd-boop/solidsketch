package com.solidsketchapp.app

/** Milestone 8: the OpenCASCADE steps (sscore ss_brep.h). Not in the release build; absent in a build without OCCT. */
object SsOcct {
    /** True when this build links OpenCASCADE (the arm64 debug APK). */
    @JvmStatic external fun available(): Boolean

    /** Step 8.2: the body with the edges of the chains rounded by [radius] mm: a new mesh handle, or 0 (then [lastError] says why,
     *  for the calling thread). [pts] x, y, z of every chain one after the other, [counts] the points of each chain. */
    @JvmStatic external fun fillet(mesh: Long, pts: DoubleArray, counts: IntArray, radius: Double, timeMs: Int): Long

    @JvmStatic external fun lastError(): String
}

package com.solidsketchapp.app

/** Step 8.5: the STEP export's texts (no geometry). */
object StepRules {
    /** The toast's note after "Saved name (STEP)": which bodies went out as triangles instead of true surfaces. */
    fun facetNote(faceted: Int, total: Int, tris: Int): String = when {
        faceted == 0 -> " · true surfaces"
        total == 1 -> " · partly faceted: $tris triangles (free-form faces such as threads or lattice-deformed shapes are not true surfaces)"
        else -> " · $faceted of $total bodies partly faceted ($tris triangles: free-form faces such as threads or lattice-deformed shapes are not true surfaces)"
    }

    /** M8 gap 3 (owner, 2026-11-24): warn before the export when the visible bodies have more than this many triangles. */
    const val WARN_TRIS = 5000
    /** Bytes a triangle takes when it is written as a planar face (the M12 bolt: 37,943 triangles, 96 MB). */
    private const val BYTES_PER_TRI = 2600.0
    fun warns(tris: Int) = tris > WARN_TRIS
    /** The largest size the file can reach (every triangle a face), rounded: "about 13 MB", "about 600 KB". */
    fun sizeText(tris: Int): String {
        val b = tris * BYTES_PER_TRI
        return if (b >= 1e6) "about ${"%.0f".format(java.util.Locale.US, b / 1e6)} MB" else "about ${"%.0f".format(java.util.Locale.US, b / 1e3)} KB"
    }
    /** The warning's text. */
    fun warnText(tris: Int, bodies: Int): String =
        "The ${if (bodies == 1) "body has" else "$bodies visible bodies have"} ${"%,d".format(java.util.Locale.US, tris)} triangles. " +
            "Curved faces that are not true surfaces are written as triangles, so the file can reach ${sizeText(tris)} " +
            "and the export can take minutes on a phone. You can cancel it while it runs."
}

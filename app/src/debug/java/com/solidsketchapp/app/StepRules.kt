package com.solidsketchapp.app

/** Step 8.5: the STEP export's texts (no geometry). */
object StepRules {
    /** The toast's note after "Saved name (STEP)": which bodies went out as triangles instead of true surfaces. */
    fun facetNote(faceted: Int, total: Int, tris: Int): String = when {
        faceted == 0 -> " · true surfaces"
        total == 1 -> " · partly faceted: $tris triangles (free-form faces such as threads or lattice-deformed shapes are not true surfaces)"
        else -> " · $faceted of $total bodies partly faceted ($tris triangles: free-form faces such as threads or lattice-deformed shapes are not true surfaces)"
    }
}

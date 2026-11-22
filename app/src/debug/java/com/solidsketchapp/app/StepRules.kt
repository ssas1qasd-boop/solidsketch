package com.solidsketchapp.app

/** Step 8.5: the STEP export's texts (no geometry). */
object StepRules {
    /** The toast's note after "Saved name (STEP)": which bodies went out as triangles instead of true surfaces. */
    fun facetNote(faceted: Int, total: Int, tris: Int): String = when {
        faceted == 0 -> " · true surfaces"
        faceted == total && total == 1 -> " · faceted: $tris triangles (fillets, shells, free-form and deformed bodies are not true surfaces)"
        else -> " · $faceted of $total bodies partly faceted ($tris triangles; fillets, shells, free-form and deformed bodies are not true surfaces)"
    }
}

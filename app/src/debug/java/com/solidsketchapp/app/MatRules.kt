package com.solidsketchapp.app

/** M9 item 17: web MATS (reference/solidsketch_v27.html ~7813): the material names and colours. The APK shows the colour
 *  (its shader has no metal reflections); key -1 = Default (the body's own colour). */
object MatRules {
    /** Glow (docs/SCENE-TOOLS.md): drawn lit from inside with a halo; the .ss file keeps it as this colour. */
    const val GLOW = 0x35e6ff
    val NAMES = listOf("Chrome", "Brushed steel", "Gold", "Matte black", "Red plastic", "White plastic", "Glow", "Graphite", "Blue glass", "Bright white", "Ice glass", "Deep glass")
    const val BLUE = 0x1f6f92  // Blue glass: lit a little from inside
    const val ICE = 0x5f9fb6  // Ice glass: the lighter one, for what lies in front of a light
    const val DEEP = 0x1b5468  // Deep glass: the dark rings on a light
    const val BRIGHT = 0xeef0f3  // Bright white: lit a little from inside, so its shaded side stays light
    const val DARK = 0x1f2328  // no outline in Studio: it is a line itself
    private val COLORS = intArrayOf(0xe8ebef, 0xc9ced4, 0xe0b54a, DARK, 0xc8202a, 0xf2f2f0, GLOW, 0x5c6166, BLUE, BRIGHT, ICE, DEEP)
    /** Drawn without edge lines in Studio: light, lines and glass. */
    fun bare(color: Int) = color == GLOW || color == DARK || color == BLUE || color == ICE || color == DEEP
    fun name(key: Int) = NAMES.getOrNull(key) ?: "Default"
    /** The body's colour with material [key]; [base] is its own colour (Default). */
    fun color(key: Int, base: Int) = if (key in COLORS.indices) COLORS[key] else base
    /** The key of a colour, or -1 (Default). */
    fun keyOf(color: Int) = COLORS.indexOf(color)
}

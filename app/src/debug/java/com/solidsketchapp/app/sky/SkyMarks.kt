package com.solidsketchapp.app.sky

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * Owner 2026-12-01 (Sky_overlays_images.zip, SKY-OVERLAYS.md): what the HTML draw loop draws over the view while a
 * gesture runs, ported as plain screen-space marks (dp, the prototype's CSS px). Every value (colour, dash, width, radius,
 * font size, text, place) is copied from reference/sky/solidsketch-sky.html; the line of the draw loop is noted where a
 * tool fills its marks. A tool puts its marks under its own key while the finger moves and clears them on release
 * ([set] / [clear]); SkyOverlay draws them all every frame.
 */
class SkyMarks {
    sealed class Mark
    /** ctx.arc(x, y, r): [fill] / [stroke] ARGB or null, [w] lineWidth, [dash] setLineDash. */
    class Circle(val x: Double, val y: Double, val r: Double, val fill: Long? = null, val stroke: Long? = null,
                 val w: Double = 2.0, val dash: FloatArray? = null) : Mark()
    /** moveTo / lineTo through [pts] (x, y pairs), [closed] = closePath; [fill] / [stroke] or null. */
    class Poly(val pts: List<DoubleArray>, val stroke: Long? = null, val w: Double = 2.0, val dash: FloatArray? = null,
               val fill: Long? = null, val closed: Boolean = false, val round: Boolean = false) : Mark()
    /** fillText: bold [size] px system-ui; [align] 0 = start, 1 = centre; [keep]: kept inside the view's width (the
     *  HTML moves such labels to the finger's left at the right edge); [outline]: a dark stroke behind it (v3 labels). */
    class Text(val text: String, val x: Double, val y: Double, val color: Long, val size: Double = 16.0, val align: Int = 0,
               val keep: Boolean = true, val bold: Boolean = true, val outline: Boolean = false) : Mark()
    /** ctx.fillRect / strokeRect. */
    class Rect(val x: Double, val y: Double, val w: Double, val h: Double, val fill: Long? = null, val stroke: Long? = null,
               val lw: Double = 2.0, val dash: FloatArray? = null) : Mark()

    private val byKey = LinkedHashMap<String, List<Mark>>()
    /** Compose state: a change redraws the overlay. */
    var version by androidx.compose.runtime.mutableIntStateOf(0); private set

    @Synchronized fun set(key: String, marks: List<Mark>) { byKey[key] = marks; version++ }
    @Synchronized fun clear(key: String) { if (byKey.remove(key) != null) version++ }
    @Synchronized fun clearAll() { if (byKey.isNotEmpty()) { byKey.clear(); version++ } }
    @Synchronized fun all(): List<Mark> = byKey.values.flatten()

    companion object {
        /** The one overlay's marks (Sky has one view). */
        val main = SkyMarks()
        // the HTML's colours
        const val ORANGE = 0xFFFFB454L            // #ffb454
        const val ORANGE_35 = 0x59FFB454L         // rgba(255,180,84,.35)
        const val ORANGE_60 = 0x99FFB454L         // rgba(255,180,84,.6)
        const val ORANGE_80 = 0xCCFFB454L         // rgba(255,180,84,.8)
        const val BLUE = 0xFF3B82F6L              // #3b82f6
        const val RED = 0xFFE5484DL               // #e5484d
        const val WHITE = 0xFFFFFFFF
        const val WHITE_45 = 0x73FFFFFFL          // rgba(255,255,255,.45)
        val D4 = floatArrayOf(4f, 4f); val D46 = floatArrayOf(4f, 6f); val D55 = floatArrayOf(5f, 5f)
        val D65 = floatArrayOf(6f, 5f); val D75 = floatArrayOf(7f, 5f); val D86 = floatArrayOf(8f, 6f)
        /** HTML: the moving finger's dot (arc r 16, fill rgba(255,180,84,.35), stroke #ffb454 at the current lineWidth). */
        fun finger(x: Double, y: Double, w: Double = 2.0) = Circle(x, y, 16.0, ORANGE_35, ORANGE, w)
        /** HTML: a held finger on the body / axis (arc r 13, #3b82f6, white stroke at lineWidth 2.5). */
        fun hold(x: Double, y: Double, r: Double = 13.0) = Circle(x, y, r, BLUE, WHITE, 2.5)
    }
}

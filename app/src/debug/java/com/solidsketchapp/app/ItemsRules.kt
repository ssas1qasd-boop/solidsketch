package com.solidsketchapp.app

/**
 * The Items list's rules (step 6.7; web build v27: xtItems, xtSync, pick, keptAt), kept free of Android and the native
 * core so the JVM unit tests check them (`app/src/testDebug`). The Editor uses them for bodies and kept sketches.
 */
object ItemsRules {
    /** What is drawn and can be picked or tapped: the items that are not hidden (web: xtSync visible = !b.hidden,
     *  pick and keptAt skip hidden ones). */
    fun <T> shown(items: List<T>, hidden: (T) -> Boolean): List<T> = items.filter { !hidden(it) }

    /** The eye (web: S.bodies.map(q => q.id === b.id ? { ...q, hidden: !q.hidden } : q)): [target] is replaced by a
     *  new record with the other visibility, the rest stay the same records. An undo step taken earlier still holds
     *  the old record, so undo / redo bring back the visibility each step had (web: snapshots of S.bodies, S.kept). */
    fun <T> toggle(items: List<T>, target: T, hidden: (T) -> Boolean, with: (T, Boolean) -> T): List<T> =
        items.map { if (it === target) with(it, !hidden(it)) else it }

    /** The nearest of [items] that are shown, by [dist] (null: not under the point), as the web pick does. */
    fun <T> nearest(items: List<T>, hidden: (T) -> Boolean, dist: (T) -> Double?): T? {
        var best: T? = null
        var bd = Double.MAX_VALUE
        for (it in items) {
            if (hidden(it)) continue
            val d = dist(it) ?: continue
            if (d < bd) { bd = d; best = it }
        }
        return best
    }

    /** web: "Sketch plane 01" for the sketch row [j] (0-based, kept sketches first, then the active one). */
    fun sketchName(j: Int) = "Sketch plane ${(j + 1).toString().padStart(2, '0')}"

    /** web: "1 line", "4 lines"; owner's M7 answer 3: a circle shows as 1 circle, not its 96 drawn sides ("4 lines ·
     *  1 circle", "2 circles"). */
    fun lineCount(lines: Int, circles: Int = 0): String {
        val l = "$lines line${if (lines == 1) "" else "s"}"
        val c = "$circles circle${if (circles == 1) "" else "s"}"
        return when {
            circles == 0 -> l
            lines == 0 -> c
            else -> "$l · $c"
        }
    }
}

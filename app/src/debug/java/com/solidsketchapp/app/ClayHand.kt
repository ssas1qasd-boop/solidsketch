package com.solidsketchapp.app

/** A recorded Clay step done by the finger (docs/CLAY.md "Filming a build"): the buttons and number pads a person would touch for it.
 *  What can't be one touch, picking by number and moving many points at once, stays with [ClayTool.command]. */
object ClayHand {
    private fun mode(t: ClayTool, m: Int) = if (t.mode == m) emptyList() else listOf("chip " + listOf("Points", "Edges", "Faces")[m])

    /** The touches for [a] ("extrude -2"...); empty: nothing to touch. */
    fun touches(t: ClayTool, a: List<String>): List<String> = when (a[0]) {
        "points", "edges", "faces" -> mode(t, listOf("points", "edges", "faces").indexOf(a[0]))
        "all" -> listOf("chip All")
        "size" -> if (t.span("xyz".indexOf(a[1])) > 1e-6) listOf("chip Size ${a[1].uppercase()} *", "keys ${a[2]}") else emptyList()
        "at" -> listOf("chip ${a[1].uppercase()} *", "keys ${a[2]}")
        "turn" -> if (a[2].toDouble() == 0.0) emptyList() else listOf("chip Turn ${a[1].uppercase()}", "keys ${a[2]}")
        "extrude", "inset", "outline" -> listOf("chip " + a[0].replaceFirstChar { it.uppercase() }, "keys ${a[1]}")
        "bevel" -> listOf("chip Bevel", "type Height=${a[1]}", "type Outline=${a[2]}", "chip OK")
        "bridge" -> listOf("chip Bridge")
        "divide" -> listOf("chip Divide all")
        "crease" -> if (a[1].toDouble() == ClayRules.SHARP) listOf("chip Sharp") else emptyList()
        "smooth" -> if (t.level == a[1].toInt()) emptyList() else listOf("chip " + if (a[1] == "0") "Smooth 0" else a[1])
        "both" -> {
            val k = if (a[1] == "off") t.axis else "xyz".indexOf(a[1])
            if (t.both == (a[1] != "off") && t.axis == k) emptyList() else listOf("chip " + (if (k == t.axis) "Both sides " else "") + "XYZ"[k])
        }
        "apply" -> listOf("chip Apply")
        else -> emptyList()
    }

    /** Clay on a selected body, from a ball or a cylinder round it. */
    fun start(a: List<String>): List<String> = when (a[2]) {
        "ball" -> listOf("chip Clay", "chip Ball", "keys ${a[3]}")
        "round" -> listOf("chip Clay", "chip Cylinder", "keys ${a[3]}x${a[4]}")
        else -> emptyList()
    }

    /** Steps that change the cage: the touches must have changed it too. */
    val CHANGES = setOf("size", "at", "turn", "extrude", "inset", "outline", "bevel", "bridge", "divide", "crease")
    /** Steps typed one after another in the open panel: it folds only after the last. */
    val TYPED = setOf("size", "at", "turn")
}

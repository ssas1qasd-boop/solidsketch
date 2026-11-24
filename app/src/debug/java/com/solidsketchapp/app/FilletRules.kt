package com.solidsketchapp.app

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Owner's decision D1 (2026-11-24): Fillet Auto uses the web build v27's rule (classifyStroke, reference/solidsketch_v27.html
 *  line 9550): a stroke of 3 points or more and a chord of 12 dp or more is a fillet when it bends more than
 *  max(10 dp, 0.15 x chord) away from its chord, else a chamfer. Null: too short to tell (the last choice stays). */
object FilletRules {
    /** true = chamfer, false = fillet, null = keep the last choice. Points in dp. */
    fun classifyStroke(path: List<DoubleArray>): Boolean? {
        if (path.size < 3) return null
        val a = path.first(); val b = path.last()
        val dx = b[0] - a[0]; val dy = b[1] - a[1]
        val l = hypot(dx, dy)
        if (l < 12) return null
        var dev = 0.0
        for (q in path) dev = max(dev, abs((q[0] - a[0]) * dy - (q[1] - a[1]) * dx) / l)
        return !(dev > max(10.0, 0.15 * l))
    }
}

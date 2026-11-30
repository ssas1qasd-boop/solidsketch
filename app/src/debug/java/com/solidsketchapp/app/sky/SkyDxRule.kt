package com.solidsketchapp.app.sky

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Twist or Follow path (owner 2026-11-30, replaces the HTML's "0.5 rad within 90 px"): the first stroke beside a held
 * body is a Twist when it goes round the body's section, whatever the section's shape or size. Centre = the body's axis
 * point at the height where the stroke started (on screen). Measured: the angle the finger sweeps round that centre, and
 * how much the stroke itself turns.
 *  - Twist: the sweep grows in one direction to [NEED] and the stroke turns the same way by at least [RATIO] of it (a
 *    finger going round turns with the sweep; a path that only passes the body sweeps without turning).
 *  - Follow path: the sweep goes back more than [BACK]; or past [NEED] the stroke turns the other way by [OPP]; or the
 *    sweep reaches [MAX] without the stroke turning with it (a straight pass, a path along the body).
 *  - Else not decided yet. No fixed screen distance: big and small bodies behave the same. Checked on the HTML's own
 *    strokes of videos 04 (Twist) and 41 (Follow path): tests/sky/golden/dx_rule.json, SkyDxRuleTest.
 */
object SkyDxRule {
    const val TWIST = 1
    const val PATH = -1
    const val UNDECIDED = 0
    val NEED = Math.toRadians(30.0)
    val BACK = Math.toRadians(10.0)
    val OPP = Math.toRadians(15.0)
    val MAX = Math.toRadians(120.0)
    const val RATIO = 0.5
    /** Points closer than this (dp) to the last one are finger jitter, not a direction. */
    const val JITTER = 2.0

    /** The axis point nearest [p] on the screen segment [a0]..[a1] (the section's centre at that height). */
    fun centre(a0: DoubleArray, a1: DoubleArray, p: DoubleArray): DoubleArray {
        val dx = a1[0] - a0[0]; val dy = a1[1] - a0[1]; val l = dx * dx + dy * dy
        val s = if (l < 1e-12) 0.0 else (((p[0] - a0[0]) * dx + (p[1] - a0[1]) * dy) / l).coerceIn(0.0, 1.0)
        return doubleArrayOf(a0[0] + s * dx, a0[1] + s * dy)
    }

    private fun wrap(a: Double): Double { var d = a; while (d > PI) d -= 2 * PI; while (d < -PI) d += 2 * PI; return d }

    /** [stroke]: the finger's points so far (screen dp); [a0], [a1]: the body's axis bottom and top on screen. */
    fun decide(a0: DoubleArray, a1: DoubleArray, stroke: List<DoubleArray>): Int {
        if (stroke.size < 2) return UNDECIDED
        val c = centre(a0, a1, stroke[0])
        var sweep = 0.0; var peak = 0.0; var head = 0.0
        var q = stroke[0]; var ph = Double.NaN
        for (k in 1 until stroke.size) {
            val p = stroke[k]
            if (hypot(p[0] - q[0], p[1] - q[1]) < JITTER) continue
            sweep += wrap(atan2(p[1] - c[1], p[0] - c[0]) - atan2(q[1] - c[1], q[0] - c[0]))
            val h = atan2(p[1] - q[1], p[0] - q[0])
            if (!ph.isNaN()) head += wrap(h - ph)
            ph = h; q = p
            if (abs(sweep) > abs(peak)) peak = sweep
            if (abs(peak) - abs(sweep) > BACK || sweep * peak < 0) return PATH
            if (abs(sweep) >= NEED) {
                if (head * sweep > 0 && abs(head) >= RATIO * abs(sweep)) return TWIST
                if (head * sweep < 0 && abs(head) >= OPP) return PATH
                if (abs(sweep) >= MAX) return PATH
            }
        }
        return UNDECIDED
    }
}

package com.solidsketchapp.app

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Revolve without the geometry (web v27 revolveSolids / x24Axes / rvHand / the RV panel): the frame about a line of the
 * sketch plane, the profile in that frame, the axes the plane holds, and the texts.
 */
object RevolveRules {
    /** web xtNum(v, d): rounded to d decimals, no trailing zeros. */
    fun num(v: Double, d: Int = 2): String {
        var k = 1.0; repeat(d) { k *= 10 }
        val r = (v * k).roundToLong() / k
        val s = java.math.BigDecimal(r).setScale(d, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        return if (s == "-0") "0" else s
    }

    /** web rvHand: "" for a plain turn. */
    fun hand(angle: Double, height: Double) = if (height == 0.0) "" else if (angle * height > 0) "Right-hand Thread" else "Left-hand Thread"

    fun turns(angle: Double) = abs(angle) / 360

    fun pitch(angle: Double, height: Double) = abs(height) / max(turns(angle), 1e-9)

    /** web note under Angle / Height: "Right-hand Thread · 34.3 turns · pitch 1.749 mm", or null with no height. */
    fun note(angle: Double, height: Double): String? = if (height == 0.0) null
        else "${hand(angle, height)} · ${num(turns(angle), 2)} turns · pitch ${num(pitch(angle, height), 3)} mm"

    /** web rvSet: without a height the angle stays within ±360. */
    fun clampAngle(angle: Double, height: Double) = if (height == 0.0) max(-360.0, min(360.0, angle)) else angle

    /** web hint line. */
    fun hint(hasAxis: Boolean) = if (hasAxis) "Revolve · set angle of revolution and height (a height turns it into a helix — a thread)"
        else "Revolve · select an axis to revolve around: a sketch line, or the X / Y / Z axis"

    /** web x24Axes: the world X / Y / Z axes that lie in the plane (basis = origin, u, v, n), as a sketch line [a, b]. */
    fun axes(basis: DoubleArray): List<Pair<String, DoubleArray>> {
        val o = doubleArrayOf(basis[0], basis[1], basis[2]); val n = doubleArrayOf(basis[9], basis[10], basis[11])
        val sc = 1e-6 * max(1.0, hypot(hypot(o[0], o[1]), o[2]))
        val off = abs(n[0] * o[0] + n[1] * o[1] + n[2] * o[2])
        val to2 = { w: DoubleArray -> val d = DoubleArray(3) { w[it] - o[it] }
            doubleArrayOf(d[0] * basis[3] + d[1] * basis[4] + d[2] * basis[5], d[0] * basis[6] + d[1] * basis[7] + d[2] * basis[8]) }
        return listOf("X axis" to doubleArrayOf(1.0, 0.0, 0.0), "Y axis" to doubleArrayOf(0.0, 1.0, 0.0), "Z axis" to doubleArrayOf(0.0, 0.0, 1.0))
            .filter { (_, d) -> abs(d[0] * n[0] + d[1] * n[1] + d[2] * n[2]) < 1e-6 && off < sc + 1e-6 }
            .map { (name, d) -> val a = to2(doubleArrayOf(0.0, 0.0, 0.0)); val b = to2(d); name to doubleArrayOf(a[0], a[1], b[0], b[1]) }
    }

    /** A region's loops turned into the revolve frame about line [ax] = (ax, ay, bx, by). */
    class Plan(val frame: DoubleArray, val loops: List<List<DoubleArray>>)

    /**
     * web revolveSolids without the solids: for each region (loops: outline first, then holes, as [u0, v0, u1, v1…]),
     * the loops as [r, z…] and the frame (origin, U, V, N: 12 numbers) for ss_revolve; or the web's message.
     */
    fun plan(ax: DoubleArray, regions: List<List<DoubleArray>>, basis: DoubleArray): Any {
        val a = doubleArrayOf(ax[0], ax[1]); val b = doubleArrayOf(ax[2], ax[3])
        var d = doubleArrayOf(b[0] - a[0], b[1] - a[1]); val dl = hypot(d[0], d[1])
        if (dl < 1e-9) return "That line is too short"
        d = doubleArrayOf(d[0] / dl, d[1] / dl)
        var p = doubleArrayOf(-d[1], d[0])
        val all = regions.flatMap { r -> r.first().let { l -> (0 until l.size / 2).map { doubleArrayOf(l[2 * it], l[2 * it + 1]) } } }
        val side = all.sumOf { q -> (q[0] - a[0]) * p[0] + (q[1] - a[1]) * p[1] }
        if (side < 0) p = doubleArrayOf(-p[0], -p[1])
        val toLocal = { l: DoubleArray -> DoubleArray(l.size) { i ->
            val k = i / 2; val x = l[2 * k] - a[0]; val y = l[2 * k + 1] - a[1]
            if (i % 2 == 0) x * p[0] + y * p[1] else x * d[0] + y * d[1] } }
        val tol = 1e-6 * max(1.0, all.maxOfOrNull { abs(it[0]) + abs(it[1]) } ?: 1.0)
        val local = regions.map { r -> r.map(toLocal) }
        if (local.any { r -> val o = r.first(); (0 until o.size / 2).any { o[2 * it] < -tol } })
            return "The shape crosses the line — keep it on one side of the axis"
        val w = { x: Double, y: Double -> DoubleArray(3) { basis[3 + it] * x + basis[6 + it] * y } }
        val o = w(a[0], a[1]); val origin = DoubleArray(3) { basis[it] + o[it] }
        val u = w(p[0], p[1]); val n = w(d[0], d[1])
        val v = doubleArrayOf(n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0])
        return Plan(origin + u + v + n, local)
    }
}

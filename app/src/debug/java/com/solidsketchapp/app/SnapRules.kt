package com.solidsketchapp.app

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Snap to a drawing (docs/CLAY.md): the lines of an [Underlay] as something points can be pulled onto. */
class Ink(val w: Int, val h: Int, private val dark: ByteArray) {
    /** How dark the pixel is, 0 (paper) to 255. */
    fun at(x: Int, y: Int) = if (x < 0 || y < 0 || x >= w || y >= h) 0 else dark[y * w + x].toInt() and 255
    private fun on(x: Double, y: Double) = at(x.toInt(), y.toInt()) >= LINE

    /** The middle of the nearest line to the pixel place (x, y), at most [reach] pixels away; null: none. */
    fun nearest(x: Double, y: Double, reach: Double): DoubleArray? {
        val cx = x.toInt(); val cy = y.toInt()
        var best = Double.MAX_VALUE; var bx = 0.0; var by = 0.0
        var r = 0
        val top = ceil(reach).toInt()
        while (r <= top && r <= best + 1) {  // square rings outwards, until none can be nearer
            var y0 = cy - r
            while (y0 <= cy + r) {
                val edge = y0 == cy - r || y0 == cy + r
                var x0 = cx - r
                while (x0 <= cx + r) {
                    if (at(x0, y0) >= LINE) { val d = hypot(x0 + 0.5 - x, y0 + 0.5 - y); if (d < best) { best = d; bx = x0 + 0.5; by = y0 + 0.5 } }
                    x0 += if (edge || r == 0) 1 else 2 * r
                }
                y0++
            }
            r++
        }
        if (best > reach) return null
        // across the line there (the way its darkness spreads least), to its middle
        var sx = 0.0; var sy = 0.0; var xx = 0.0; var xy = 0.0; var yy = 0.0; var n = 0.0
        for (j in -WIN..WIN) for (i in -WIN..WIN) { val a = at(bx.toInt() + i, by.toInt() + j).toDouble(); n += a; sx += a * i; sy += a * j; xx += a * i * i; xy += a * i * j; yy += a * j * j }
        sx /= n; sy /= n; xx = xx / n - sx * sx; xy = xy / n - sx * sy; yy = yy / n - sy * sy
        val low = (xx + yy) / 2 - hypot((xx - yy) / 2, xy)
        var ux = xy; var uy = low - xx
        if (abs(ux) + abs(uy) < 1e-9) { if (xx < yy) { ux = 1.0; uy = 0.0 } else { ux = 0.0; uy = 1.0 } }
        val l = hypot(ux, uy); ux /= l; uy /= l
        fun out(s: Int): Double { var t = 0.0; while (t < 4 * WIN && on(bx + s * ux * (t + 0.25), by + s * uy * (t + 0.25))) t += 0.25; return t }
        val a = out(1); val b = out(-1)
        return doubleArrayOf(bx + ux * (a - b) / 2, by + uy * (a - b) / 2)
    }

    companion object {
        private const val LINE = 110
        private const val WIN = 6
        fun of(argb: IntArray, w: Int, h: Int) = Ink(w, h, ByteArray(w * h) { i ->
            val c = argb[i]; val light = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8
            ((255 - light) * (c ushr 24) / 255).toByte()
        })
    }
}

object SnapRules {
    /** Where the drawing [size] mm wide with its middle at ([du], [dv]) has its line nearest to (u, v), within [reach] mm; null: none. */
    fun target(ink: Ink, size: Double, du: Double, dv: Double, u: Double, v: Double, reach: Double): DoubleArray? {
        val k = ink.w / size  // pixels a mm
        val q = ink.nearest((u - du) * k + ink.w / 2.0, ink.h / 2.0 - (v - dv) * k, reach * k) ?: return null
        return doubleArrayOf((q[0] - ink.w / 2.0) / k + du, (ink.h / 2.0 - q[1]) / k + dv)
    }

    /** Relax: every point of [ids] half way to the middle of its neighbours, [times] times; along the surface only, so the
     *  lines even out and the shape stays. */
    fun relax(c: ClayRules.Cage, ids: Collection<Int>, times: Int): DoubleArray {
        val near = Array(c.nv) { ArrayList<Int>() }
        for (e in c.edges) { near[e[0]].add(e[1]); near[e[1]].add(e[0]) }
        var g = c
        repeat(times) {
            val p = g.points(); val n = g.pointNormals
            for (i in ids) if (near[i].isNotEmpty()) {
                val d = DoubleArray(3) { a -> near[i].sumOf { g.x(it, a) } / near[i].size - g.x(i, a) }
                val s = d[0] * n[i][0] + d[1] * n[i][1] + d[2] * n[i][2]
                for (a in 0..2) p[3 * i + a] += 0.5 * (d[a] - s * n[i][a])
            }
            g = g.withPoints(p)
        }
        return g.points()
    }
}

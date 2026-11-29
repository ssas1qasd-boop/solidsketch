package com.solidsketchapp.app.sky

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Sky mode (M10 K1): the letter recogniser of the Sky prototype (reference/sky/solidsketch-sky.html, block 4: TPL, M,
 * resample, norm2, isEx, strokeShape, recognise, isCross, NAMES), ported line by line. Pure Kotlin, no Android, so the
 * JVM test (SkyLettersTest) checks it against the HTML's own answers (tests/sky/golden/letters.json).
 * A stroke is a list of screen points (px, y down) as [x, y]; a letter is the list of its strokes in writing order.
 */
object SkyLetters {
    /** NAMES: what each letter does (the flash shows it). */
    val NAMES = linkedMapOf("L" to "Line", "R" to "Rectangle", "C" to "Copy", "Ex" to "Extrude", "B" to "Box", "N" to "New",
        "S" to "Save", "O" to "Circle", "4" to "Square", "6" to "Hexagon", "G" to "Open", "P" to "STL", "PL" to "Polyline",
        "H" to "Help", "Z" to "Reset", "F" to "Fit", "T" to "Top view", "U" to "Undo", "M" to "Mirror", "A" to "Polar array",
        "W" to "Sweep", "Y" to "Loft", "Q" to "Hole", "I" to "Emboss", "V" to "Wave", "D" to "Measure")

    private const val M = 48

    private fun p(vararg xy: Double): List<DoubleArray> = xy.toList().chunked(2) { doubleArrayOf(it[0], it[1]) }

    /** TPL, in the order JavaScript's Object.entries gives it (the index-like keys "4" and "6" first, Ex last). */
    private val TPL: LinkedHashMap<String, List<List<DoubleArray>>> = run {
        val t = LinkedHashMap<String, List<List<DoubleArray>>>()
        t["4"] = listOf(p(.5, 0.0, 0.0, .65, .7, .65, .5, .25, .5, 1.0), p(.5, 0.0, 0.0, .65, .7, .65, .5, .65, .5, 1.0))
        t["6"] = listOf(p(.6, 0.0, .3, .15, .1, .45, .05, .75, .25, 1.0, .5, .95, .6, .75, .5, .55, .25, .55, .08, .7))
        t["L"] = listOf(p(0.0, 0.0, 0.0, 1.0, .6, 1.0))
        t["C"] = listOf(p(.8, .12, .5, 0.0, .15, .15, 0.0, .5, .15, .85, .5, 1.0, .8, .88))
        t["R"] = listOf(p(0.0, 1.0, 0.0, 0.0, .45, 0.0, .6, .12, .6, .38, .45, .5, 0.0, .5, .6, 1.0),
            p(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, .45, 0.0, .6, .12, .6, .38, .45, .5, 0.0, .5, .6, 1.0))
        t["N"] = listOf(p(0.0, 1.0, 0.0, 0.0, .7, 1.0, .7, 0.0))
        t["S"] = listOf(p(.6, .08, .35, 0.0, .08, .1, .08, .35, .35, .5, .6, .65, .6, .9, .35, 1.0, .05, .92))
        t["O"] = listOf(p(.5, 0.0, .15, .15, 0.0, .5, .15, .85, .5, 1.0, .85, .85, 1.0, .5, .85, .15, .5, 0.0),
            p(.5, 0.0, .85, .15, 1.0, .5, .85, .85, .5, 1.0, .15, .85, 0.0, .5, .15, .15, .5, 0.0))
        t["P"] = listOf(p(0.0, 1.0, 0.0, 0.0, .45, 0.0, .6, .12, .6, .38, .45, .5, 0.0, .5),
            p(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, .45, 0.0, .6, .12, .6, .38, .45, .5, 0.0, .5))
        t["B"] = listOf(p(0.0, 1.0, 0.0, 0.0, .45, 0.0, .6, .12, .6, .36, .4, .5, 0.0, .5, .5, .5, .65, .64, .65, .86, .5, 1.0, 0.0, 1.0),
            p(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, .45, 0.0, .6, .12, .6, .36, .4, .5, 0.0, .5, .5, .5, .65, .64, .65, .86, .5, 1.0, 0.0, 1.0))
        t["H"] = listOf(p(0.0, 0.0, 0.0, 1.0, 0.0, .5, .6, .5, .6, 0.0, .6, 1.0), p(0.0, 0.0, 0.0, 1.0, .6, 0.0, .6, 1.0, 0.0, .5, .6, .5),
            p(0.0, 0.0, 0.0, 1.0, 0.0, .5, .6, .5, .6, 1.0, .6, 0.0))
        t["Z"] = listOf(p(0.0, 0.0, .7, 0.0, 0.0, 1.0, .7, 1.0))
        t["F"] = listOf(p(.6, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, .45, .45, .45), p(0.0, 1.0, 0.0, 0.0, .6, 0.0, 0.0, .45, .45, .45),
            p(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, .6, 0.0, 0.0, .45, .45, .45))
        t["T"] = listOf(p(0.0, 0.0, .8, 0.0, .4, 0.0, .4, 1.0), p(.4, 0.0, .4, 1.0, 0.0, 0.0, .8, 0.0), p(.8, 0.0, 0.0, 0.0, .4, 0.0, .4, 1.0))
        t["U"] = listOf(p(0.0, 0.0, 0.0, .7, .1, .92, .3, 1.0, .5, .92, .6, .7, .6, 0.0))
        t["M"] = listOf(p(0.0, 1.0, 0.0, 0.0, .35, .6, .7, 0.0, .7, 1.0), p(0.0, 1.0, .1, 0.0, .35, .6, .6, 0.0, .7, 1.0))
        t["A"] = listOf(p(0.0, 1.0, .35, 0.0, .7, 1.0, .15, .55, .55, .55), p(.15, .55, .55, .55, 0.0, 1.0, .35, 0.0, .7, 1.0),
            p(0.0, 1.0, .35, 0.0, .7, 1.0))
        t["W"] = listOf(p(0.0, 0.0, .2, 1.0, .4, .3, .6, 1.0, .8, 0.0))
        t["Y"] = listOf(p(0.0, 0.0, .35, .5, .7, 0.0, .35, .5, .35, 1.0), p(0.0, 0.0, .35, .5, .35, 1.0, .7, 0.0, .35, .5),
            p(0.0, 0.0, .35, .5, .7, 0.0, .35, .5, .35, 1.0))
        t["Q"] = listOf(p(.5, 0.0, .15, .15, 0.0, .5, .15, .85, .5, 1.0, .85, .85, 1.0, .5, .85, .15, .5, 0.0, .65, .7, 1.0, 1.0),
            p(.5, 0.0, .85, .15, 1.0, .5, .85, .85, .5, 1.0, .15, .85, 0.0, .5, .15, .15, .5, 0.0, .65, .7, 1.0, 1.0))
        t["I"] = listOf(p(0.0, 0.0, 0.0, 1.0))
        t["V"] = listOf(p(0.0, 0.0, .35, 1.0, .7, 0.0))
        t["D"] = listOf(p(0.0, 1.0, 0.0, 0.0, .4, .05, .65, .3, .65, .7, .4, .95, 0.0, 1.0),
            p(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, .4, .05, .65, .3, .65, .7, .4, .95, 0.0, 1.0))
        t["G"] = listOf(p(.8, .15, .5, 0.0, .15, .15, 0.0, .5, .15, .85, .5, 1.0, .85, .85, .85, .55, .5, .55),
            p(.8, .15, .5, 0.0, .15, .15, 0.0, .5, .15, .85, .5, 1.0, .85, .85, .85, .55, .5, .55, 1.0, .55))
        t["PL"] = listOf(p(0.0, 1.0, 0.0, 0.0, .45, 0.0, .6, .12, .6, .38, .45, .5, 0.0, .5, .85, 0.0, .85, 1.0, 1.3, 1.0),
            p(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, .45, 0.0, .6, .12, .6, .38, .45, .5, 0.0, .5, .85, 0.0, .85, 1.0, 1.3, 1.0))
        val es = listOf(p(.42, 0.0, 0.0, 0.0, 0.0, .5, .3, .5, 0.0, .5, 0.0, 1.0, .42, 1.0),
            p(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, .42, 0.0, 0.0, .5, .3, .5, 0.0, 1.0, .42, 1.0),
            p(.42, 0.0, 0.0, 0.0, 0.0, 1.0, .42, 1.0, 0.0, .5, .3, .5),
            p(0.0, 1.0, 0.0, 0.0, .42, 0.0, 0.0, .5, .3, .5, 0.0, 1.0, .42, 1.0),
            p(.42, 0.0, 0.0, 0.0, 0.0, .5, .3, .5, 0.0, .5, 0.0, 1.0, .42, 1.0))
        val xs = listOf(p(.62, .45, 1.0, 1.0, 1.0, .45, .62, 1.0), p(1.0, .45, .62, 1.0, .62, .45, 1.0, 1.0),
            p(.62, .45, 1.0, 1.0, .62, 1.0, 1.0, .45), p(1.0, .45, .62, 1.0, 1.0, 1.0, .62, .45))
        // near-misses: plain strokes and a lone E are not letters
        t["X"] = listOf(p(0.0, 0.0, 1.0, 1.0), p(0.0, 1.0, 1.0, 0.0), p(0.0, 0.0, 1.0, 0.0)) + es
        t["Ex"] = es.flatMap { e -> xs.map { x -> e + x } }
        t
    }
    private val NT: List<Pair<String, List<DoubleArray>>> = TPL.flatMap { (k, vs) -> vs.map { k to norm2(it) } }

    private fun or1(v: Double) = if (v == 0.0 || v.isNaN()) 1.0 else v  // JavaScript's `v || 1`

    private fun resample(p: List<DoubleArray>): List<DoubleArray> {
        var len = 0.0
        for (i in 1 until p.size) len += hypot(p[i][0] - p[i - 1][0], p[i][1] - p[i - 1][1])
        val step = or1(len / (M - 1))
        val o = mutableListOf(p[0])
        var d0 = 0.0
        val q = p.map { it.copyOf() }.toMutableList()
        var i = 1
        while (i < q.size) {
            val d = hypot(q[i][0] - q[i - 1][0], q[i][1] - q[i - 1][1])
            if (d0 + d >= step && d > 0) {
                val t = (step - d0) / d
                val n = doubleArrayOf(q[i - 1][0] + t * (q[i][0] - q[i - 1][0]), q[i - 1][1] + t * (q[i][1] - q[i - 1][1]))
                o.add(n); q.add(i, n); d0 = 0.0
            } else d0 += d
            i++
        }
        while (o.size < M) o.add(q[q.size - 1])
        return o.subList(0, M)
    }

    private fun norm2(p0: List<DoubleArray>): List<DoubleArray> {
        val p = resample(p0)
        var x0 = 1e9; var y0 = 1e9; var x1 = -1e9; var y1 = -1e9
        for (v in p) { x0 = min(x0, v[0]); x1 = max(x1, v[0]); y0 = min(y0, v[1]); y1 = max(y1, v[1]) }
        val sc = or1(max(x1 - x0, y1 - y0))
        var sx = 0.0; var sy = 0.0
        for (v in p) sx += v[0]
        for (v in p) sy += v[1]
        val cx = sx / M; val cy = sy / M
        return p.map { doubleArrayOf((it[0] - cx) / sc, (it[1] - cy) / sc) }
    }

    /** isEx: the last two strokes are straight diagonals that cross near their middles, to the right of the E. */
    fun isEx(strokes: List<List<DoubleArray>>): Boolean {
        if (strokes.size < 3) return false
        val n = strokes.size; val a = strokes[n - 2]; val b = strokes[n - 1]
        class Info(val p: DoubleArray, val q: DoubleArray, val d: Double, val ok: Boolean)
        fun info(st: List<DoubleArray>): Info {
            var len = 0.0
            val sm = st.filterIndexed { i, _ -> i % 3 == 0 || i == st.size - 1 }
            for (i in 1 until sm.size) len += hypot(sm[i][0] - sm[i - 1][0], sm[i][1] - sm[i - 1][1])
            val p = st[0]; val q = st[st.size - 1]; val d = hypot(q[0] - p[0], q[1] - p[1])
            return Info(p, q, d, d > 12 && d / or1(len) > 0.72)
        }
        val ia = info(a); val ib = info(b)
        if (!ia.ok || !ib.ok) return false
        val ux = doubleArrayOf((ia.q[0] - ia.p[0]) / ia.d, (ia.q[1] - ia.p[1]) / ia.d)
        val vx = doubleArrayOf((ib.q[0] - ib.p[0]) / ib.d, (ib.q[1] - ib.p[1]) / ib.d)
        val ang = acos(min(1.0, abs(ux[0] * vx[0] + ux[1] * vx[1])))
        if (ang < 0.52) return false
        val r = doubleArrayOf(ia.q[0] - ia.p[0], ia.q[1] - ia.p[1]); val s2 = doubleArrayOf(ib.q[0] - ib.p[0], ib.q[1] - ib.p[1])
        val den = r[0] * s2[1] - r[1] * s2[0]
        if (abs(den) < 1e-6) return false
        val qx = ib.p[0] - ia.p[0]; val qy = ib.p[1] - ia.p[1]
        val t = (qx * s2[1] - qy * s2[0]) / den; val u = (qx * r[1] - qy * r[0]) / den
        if (t < 0.12 || t > 0.88 || u < 0.12 || u > 0.88) return false
        fun box(pts: List<DoubleArray>): DoubleArray = doubleArrayOf(pts.minOf { it[0] }, pts.maxOf { it[0] })
        val ex = box(strokes.subList(0, n - 2).flatten()); val xb = box(listOf(ia.p, ia.q, ib.p, ib.q))
        return (ex[0] + ex[1]) / 2 < (xb[0] + xb[1]) / 2
    }

    private class Seg(val p: DoubleArray, val q: DoubleArray, val o: Char, val x0: Double, val x1: Double, val y0: Double, val y1: Double) {
        val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
    }

    /** strokeShape: H, F and T by the straight strokes' directions and places. */
    private fun strokeShape(strokes: List<List<DoubleArray>>): String? {
        val n = strokes.size
        if (n < 2 || n > 3) return null
        val I = strokes.map { st ->
            var len = 0.0
            val sm = st.filterIndexed { i, _ -> i % 3 == 0 || i == st.size - 1 }
            for (i in 1 until sm.size) len += hypot(sm[i][0] - sm[i - 1][0], sm[i][1] - sm[i - 1][1])
            val p = st[0]; val q = st[st.size - 1]; val dx = q[0] - p[0]; val dy = q[1] - p[1]; val d = hypot(dx, dy)
            val o = if (d > 12 && d / or1(len) > 0.88) (if (abs(dy) > 1.8 * abs(dx)) 'V' else if (abs(dx) > 1.8 * abs(dy)) 'H' else 'D') else '-'
            Seg(p, q, o, st.minOf { it[0] }, st.maxOf { it[0] }, st.minOf { it[1] }, st.maxOf { it[1] })
        }
        val ax0 = I.minOf { it.x0 }; val ax1 = I.maxOf { it.x1 }; val ay0 = I.minOf { it.y0 }; val ay1 = I.maxOf { it.y1 }
        val w = or1(ax1 - ax0); val h = or1(ay1 - ay0)
        val V = I.filter { it.o == 'V' }; val Hz = I.filter { it.o == 'H' }
        if (n == 3 && V.size == 2 && Hz.size == 1) {
            val (a, b) = if (V[0].cx < V[1].cx) V[0] to V[1] else V[1] to V[0]
            val m = Hz[0]
            if (b.cx - a.cx > 0.35 * w && m.cy > ay0 + 0.2 * h && m.cy < ay1 - 0.2 * h && m.x0 < a.cx + 0.25 * w && m.x1 > b.cx - 0.25 * w) return "H"
        }
        if (n == 3 && V.size == 1 && Hz.size == 2) {
            val v = V[0]
            val (t, m) = if (Hz[0].cy < Hz[1].cy) Hz[0] to Hz[1] else Hz[1] to Hz[0]
            if (t.cy < ay0 + 0.25 * h && m.cy > ay0 + 0.25 * h && m.cy < ay1 - 0.2 * h && abs(t.x0 - v.cx) < 0.3 * w && abs(m.x0 - v.cx) < 0.3 * w) return "F"
        }
        if (n == 2 && V.size == 1 && Hz.size == 1) {
            val v = V[0]; val t = Hz[0]
            if (t.cy < v.y0 + 0.2 * (v.y1 - v.y0) && v.cx > t.x0 + 0.2 * (t.x1 - t.x0) && v.cx < t.x1 - 0.2 * (t.x1 - t.x0)) return "T"
        }
        if (n == 2 && Hz.size == 1 && I.any { it.o == '-' }) {
            val g = I.first { it.o == '-' }; val m = Hz[0]; val ends = listOf(g.p, g.q)
            // a Γ stroke (top-right ... bottom-left) plus a middle bar = F
            val bl = ends.any { it[0] < g.x0 + 0.3 * (g.x1 - g.x0) && it[1] > g.y1 - 0.2 * (g.y1 - g.y0) }
            val tr = ends.any { it[0] > g.x1 - 0.3 * (g.x1 - g.x0) && it[1] < g.y0 + 0.2 * (g.y1 - g.y0) }
            if (bl && tr && m.cy > g.y0 + 0.25 * (g.y1 - g.y0) && m.cy < g.y1 - 0.2 * (g.y1 - g.y0) && m.x0 < g.x0 + 0.3 * (g.x1 - g.x0)) return "F"
        }
        return null
    }

    /** recognise: structure first (H, F, T, Ex), then the nearest template under 0.2; X is never a template answer. */
    fun recognise(strokes: List<List<DoubleArray>>): String? {
        strokeShape(strokes)?.let { return it }
        if (isEx(strokes)) return "Ex"
        val pts = strokes.flatten()
        if (pts.size < 4) return null
        val c = norm2(pts)
        var bestK: String? = null; var bestD = 0.0
        for ((k, v) in NT) {
            var d = 0.0
            for (i in 0 until M) d += hypot(c[i][0] - v[i][0], c[i][1] - v[i][1])
            d /= M
            if (bestK == null || d < bestD) { bestK = k; bestD = d }
        }
        return if (bestK != null && bestD < 0.2 && bestK != "X") bestK else null
    }

    /** isCross (Delete X): the last two strokes are straight, over 20 px, and cross near their middles at over 0.6 rad. */
    fun isCross(st: List<List<DoubleArray>>): Boolean {
        if (st.size < 2) return false
        val a = st[st.size - 2]; val b = st[st.size - 1]
        fun ok(s: List<DoubleArray>): Boolean {
            var len = 0.0
            for (i in 1 until s.size) len += hypot(s[i][0] - s[i - 1][0], s[i][1] - s[i - 1][1])
            val d = hypot(s[s.size - 1][0] - s[0][0], s[s.size - 1][1] - s[0][1])
            return d > 20 && d / or1(len) > 0.8
        }
        if (!ok(a) || !ok(b)) return false
        val p = a[0]; val r = doubleArrayOf(a[a.size - 1][0] - p[0], a[a.size - 1][1] - p[1])
        val q = b[0]; val u = doubleArrayOf(b[b.size - 1][0] - q[0], b[b.size - 1][1] - q[1])
        val den = r[0] * u[1] - r[1] * u[0]
        if (abs(den) < 1e-6) return false
        val t = ((q[0] - p[0]) * u[1] - (q[1] - p[1]) * u[0]) / den; val v = ((q[0] - p[0]) * r[1] - (q[1] - p[1]) * r[0]) / den
        val ang = acos(min(1.0, abs(r[0] * u[0] + r[1] * u[1]) / (hypot(r[0], r[1]) * hypot(u[0], u[1]))))
        return t > 0.15 && t < 0.85 && v > 0.15 && v < 0.85 && ang > 0.6
    }
}

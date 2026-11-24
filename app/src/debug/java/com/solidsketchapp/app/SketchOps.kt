package com.solidsketchapp.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** M9: sketch operations of the web build v27 as plain geometry (no Android, no sscore), so the JVM tests can check them.
 *  A segment is [ax, ay, bx, by] in plane millimetres. */
object SketchOps {
    /** web arcSegs (reference/solidsketch_v27.html, after trimAt): the circular arc from [a] to [b] through [m] as straight
     *  pieces, max(8, ceil(sweep / 2π · 72)) of them; null when the three points are in a line. */
    fun arcSegs(a: DoubleArray, b: DoubleArray, m: DoubleArray): List<DoubleArray>? {
        val (ax, ay) = a[0] to a[1]
        val (bx, by) = b[0] to b[1]
        val (cx, cy) = m[0] to m[1]
        val d = 2 * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by))
        if (abs(d) < 1e-12) return null
        val a2 = ax * ax + ay * ay
        val b2 = bx * bx + by * by
        val c2 = cx * cx + cy * cy
        val ux = (a2 * (by - cy) + b2 * (cy - ay) + c2 * (ay - by)) / d
        val uy = (a2 * (cx - bx) + b2 * (ax - cx) + c2 * (bx - ax)) / d
        val r = hypot(ax - ux, ay - uy)
        val t = 2 * PI
        fun norm(v: Double) = ((v % t) + t) % t
        val a0 = atan2(ay - uy, ax - ux)
        val a1 = atan2(by - uy, bx - ux)
        val am = atan2(cy - uy, cx - ux)
        var sweep = norm(a1 - a0)
        if (norm(am - a0) > sweep) sweep -= t  // go the way that passes through M
        val n = max(8, ceil(abs(sweep) / t * 72).toInt())
        val pts = ArrayList<DoubleArray>(n + 1)
        pts.add(doubleArrayOf(ax, ay))
        for (i in 1 until n) { val th = a0 + sweep * i / n; pts.add(doubleArrayOf(ux + r * cos(th), uy + r * sin(th))) }
        pts.add(doubleArrayOf(bx, by))
        return (1 until pts.size).map { doubleArrayOf(pts[it - 1][0], pts[it - 1][1], pts[it][0], pts[it][1]) }
    }

    /** Where segments ab and cd cross: [t on ab, u on cd], or null when parallel (web C.segIntersect). */
    fun segIntersect(a: DoubleArray, c: DoubleArray): DoubleArray? {
        val rx = a[2] - a[0]; val ry = a[3] - a[1]
        val sx = c[2] - c[0]; val sy = c[3] - c[1]
        val den = rx * sy - ry * sx
        if (abs(den) < 1e-15) return null
        val qx = c[0] - a[0]; val qy = c[1] - a[1]
        return doubleArrayOf((qx * sy - qy * sx) / den, (qx * ry - qy * rx) / den)
    }

    /** web trimAt: the pieces of [lines][idx] that stay when the piece under [q] is cut back to the nearest crossings with the
     *  other lines (or the line's own ends). Empty: the whole line goes ("Line removed"). */
    fun trimPieces(lines: List<DoubleArray>, idx: Int, q: DoubleArray): List<DoubleArray> {
        val l = lines[idx]
        val dx = l[2] - l[0]; val dy = l[3] - l[1]
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-18) return emptyList()
        val t = (((q[0] - l[0]) * dx + (q[1] - l[1]) * dy) / len2).coerceIn(0.0, 1.0)
        val cuts = mutableListOf(0.0, 1.0)
        for ((j, m) in lines.withIndex()) {
            if (j == idx) continue
            val x = segIntersect(l, m) ?: continue
            if (x[0] > 1e-6 && x[0] < 1 - 1e-6 && x[1] > -1e-6 && x[1] < 1 + 1e-6) cuts.add(x[0])
        }
        cuts.sort()
        var lo = 0.0; var hi = 1.0
        for (k in 0 until cuts.size - 1) if (t >= cuts[k] && t <= cuts[k + 1]) { lo = cuts[k]; hi = cuts[k + 1]; break }
        fun p(u: Double) = doubleArrayOf(l[0] + dx * u, l[1] + dy * u)
        val keep = mutableListOf<DoubleArray>()
        if (lo > 1e-6) keep.add(doubleArrayOf(l[0], l[1]) + p(lo))
        if (hi < 1 - 1e-6) keep.add(p(hi) + doubleArrayOf(l[2], l[3]))
        return keep
    }

    /** Distance from [q] to the segment [l]. */
    fun distToSeg(l: DoubleArray, q: DoubleArray): Double {
        val dx = l[2] - l[0]; val dy = l[3] - l[1]
        val len2 = dx * dx + dy * dy
        val t = if (len2 > 0) (((q[0] - l[0]) * dx + (q[1] - l[1]) * dy) / len2).coerceIn(0.0, 1.0) else 0.0
        return hypot(l[0] + dx * t - q[0], l[1] + dy * t - q[1])
    }

    /** The index of the segment nearest [q] within [tol], or -1. */
    fun nearest(lines: List<DoubleArray>, q: DoubleArray, tol: Double): Int {
        var best = -1
        var bd = tol
        for ((i, l) in lines.withIndex()) { val d = distToSeg(l, q); if (d < bd) { bd = d; best = i } }
        return best
    }


    /** web chainThrough: the run of lines joined end to end through segment [seed] (only through points where exactly two
     *  lines meet). Returns the points in order, the used segment indexes, and whether the run closes on itself. */
    class Chain(val pts: List<DoubleArray>, val used: Set<Int>, val closed: Boolean)
    fun chain(segs: List<DoubleArray>, seed: Int): Chain {
        fun key(x: Double, y: Double) = Math.round(x * 1e6) to Math.round(y * 1e6)
        val at = HashMap<Pair<Long, Long>, MutableList<Int>>()
        for ((i, l) in segs.withIndex()) { at.getOrPut(key(l[0], l[1])) { mutableListOf() }.add(i); at.getOrPut(key(l[2], l[3])) { mutableListOf() }.add(i) }
        val used = linkedSetOf(seed)
        // walk from the seed's end b forward, then from its end a backward
        fun walk(x0: Double, y0: Double): MutableList<DoubleArray> {
            val out = mutableListOf<DoubleArray>()
            var x = x0; var y = y0
            while (true) {
                val nb = at[key(x, y)] ?: break
                if (nb.size != 2) break
                val next = nb.firstOrNull { it !in used } ?: break
                used.add(next)
                val l = segs[next]
                val fwd = key(l[0], l[1]) == key(x, y)
                x = if (fwd) l[2] else l[0]; y = if (fwd) l[3] else l[1]
                out.add(doubleArrayOf(x, y))
            }
            return out
        }
        val s = segs[seed]
        val ahead = walk(s[2], s[3])
        val closed = ahead.isNotEmpty() && key(ahead.last()[0], ahead.last()[1]) == key(s[0], s[1])
        val behind = if (closed) mutableListOf() else walk(s[0], s[1])
        val pts = behind.reversed() + listOf(doubleArrayOf(s[0], s[1]), doubleArrayOf(s[2], s[3])) + (if (closed) ahead.dropLast(1) else ahead)
        return Chain(pts, used, closed)
    }

    /** web mirPt: [p] mirrored across the line [ax] (ax, ay, bx, by). */
    fun mirPt(px: Double, py: Double, ax: DoubleArray): DoubleArray {
        val dx = ax[2] - ax[0]; val dy = ax[3] - ax[1]
        val l2 = (dx * dx + dy * dy).takeIf { it > 0 } ?: 1.0
        val t = ((px - ax[0]) * dx + (py - ax[1]) * dy) / l2
        val fx = ax[0] + dx * t; val fy = ax[1] + dy * t
        return doubleArrayOf(2 * fx - px, 2 * fy - py)
    }
    fun mirror(l: DoubleArray, ax: DoubleArray) = mirPt(l[0], l[1], ax) + mirPt(l[2], l[3], ax)

    /** web syTap: where [tgt]'s ends go so it is [ref] mirrored across [ax]; each end goes to the nearer mirrored end. */
    fun symmetric(ref: DoubleArray, tgt: DoubleArray, ax: DoubleArray): DoubleArray {
        val m0 = mirPt(ref[0], ref[1], ax); val m1 = mirPt(ref[2], ref[3], ax)
        fun d(x: Double, y: Double, p: DoubleArray) = hypot(x - p[0], y - p[1])
        val swap = d(tgt[0], tgt[1], m1) + d(tgt[2], tgt[3], m0) < d(tgt[0], tgt[1], m0) + d(tgt[2], tgt[3], m1)
        return if (swap) m1 + m0 else m0 + m1
    }
}

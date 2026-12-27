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
import kotlin.math.sqrt

/** M9: sketch operations of the web build v27 as plain geometry (no Android, no sscore), so the JVM tests can check them.
 *  A segment is [ax, ay, bx, by] in plane millimetres. */
object SketchOps {
    const val CURVE_SEGS = 4  // straight pieces between two taps: the same for every curve, so profiles with as many taps loft

    /** A point well inside the closed line [c]: the middle of its largest corner triangle that lies wholly inside. */
    fun inside(c: List<DoubleArray>): DoubleArray? {
        fun area(a: DoubleArray, b: DoubleArray, d: DoubleArray) = (b[0] - a[0]) * (d[1] - a[1]) - (b[1] - a[1]) * (d[0] - a[0])
        val n = c.size
        if (n < 3) return null
        val way = if ((1 until n - 1).sumOf { area(c[0], c[it], c[it + 1]) } < 0) -1.0 else 1.0
        var best: DoubleArray? = null; var most = 0.0
        for (i in 0 until n) for (r in 1..n / 2) {
            val a = c[(i + n - r) % n]; val b = c[i]; val d = c[(i + r) % n]
            val s = area(a, b, d) * way
            if (s <= most) continue
            if (c.any { q -> q !== a && q !== b && q !== d && area(a, b, q) * way >= 0 && area(b, d, q) * way >= 0 && area(d, a, q) * way >= 0 }) continue
            most = s; best = doubleArrayOf((a[0] + b[0] + d[0]) / 3, (a[1] + b[1] + d[1]) / 3)
        }
        return best
    }

    /** The smooth curve through the tapped points [p] (Curve): a tap in [corner] stays sharp, [closed] goes back to the first.
     *  Centripetal Catmull-Rom tangents, cubic pieces, [CURVE_SEGS] lines each; two sharp taps in a row make one straight line.
     *  Returns the points of the line; a closed one does not repeat its first point. */
    fun curve(p: List<DoubleArray>, corner: Set<Int>, closed: Boolean): List<DoubleArray> {
        val n = p.size
        if (n < 2) return p.toList()
        val spans = if (closed) n else n - 1
        val h = DoubleArray(spans) { sqrt(hypot(p[(it + 1) % n][0] - p[it][0], p[(it + 1) % n][1] - p[it][1])).coerceAtLeast(1e-9) }
        fun sharp(i: Int) = i in corner || (!closed && (i == 0 || i == n - 1))
        fun slope(s: Int) = DoubleArray(2) { (p[(s + 1) % n][it] - p[s][it]) / h[s] }
        fun mid(i: Int): DoubleArray {  // the tangent at a smooth tap
            val a = (i - 1 + spans) % spans; val b = i % spans
            val sa = slope(a); val sb = slope(b)
            return DoubleArray(2) { sa[it] - (sa[it] * h[a] + sb[it] * h[b]) / (h[a] + h[b]) + sb[it] }
        }
        val out = ArrayList<DoubleArray>()
        for (s in 0 until spans) {
            val i = s; val j = (s + 1) % n
            val a = p[i]; val b = p[j]
            out.add(a.copyOf())
            if (sharp(i) && sharp(j)) continue
            val e = slope(s)
            val m1 = if (sharp(j)) null else mid(j)
            val m0 = if (sharp(i)) DoubleArray(2) { 1.5 * e[it] - m1!![it] / 2 } else mid(i)
            val m2 = m1 ?: DoubleArray(2) { 1.5 * e[it] - m0[it] / 2 }
            for (k in 1 until CURVE_SEGS) {
                val t = k / CURVE_SEGS.toDouble(); val t2 = t * t; val t3 = t2 * t
                out.add(DoubleArray(2) { (2 * t3 - 3 * t2 + 1) * a[it] + (t3 - 2 * t2 + t) * h[s] * m0[it] + (3 * t2 - 2 * t3) * b[it] + (t3 - t2) * h[s] * m2[it] })
            }
        }
        if (!closed) out.add(p[n - 1].copyOf())
        return out
    }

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

    /** Signed area of a loop (u, v pairs); positive = counter-clockwise. */
    fun area(loop: DoubleArray): Double {
        val n = loop.size / 2
        var a = 0.0
        for (i in 0 until n) { val j = (i + 1) % n; a += loop[2 * i] * loop[2 * j + 1] - loop[2 * j] * loop[2 * i + 1] }
        return a / 2
    }

    /** M9 item 7, web Offset Edge (own code, no Clipper2): the closed outline moved out by [d] (negative: inside). Each edge
     *  moves along its outward normal; neighbours meet at their crossing (a mitre; nearly straight runs such as arcs keep
     *  their shape). Null when nothing is left: the outline turned over, shrank to nothing, or crosses itself. */
    fun offsetLoop(loop: DoubleArray, d: Double): DoubleArray? {
        // drop repeated points, make it counter-clockwise
        val pts = ArrayList<DoubleArray>()
        for (i in 0 until loop.size / 2) {
            val p = doubleArrayOf(loop[2 * i], loop[2 * i + 1])
            if (pts.isEmpty() || hypot(p[0] - pts.last()[0], p[1] - pts.last()[1]) > 1e-9) pts.add(p)
        }
        while (pts.size > 1 && hypot(pts[0][0] - pts.last()[0], pts[0][1] - pts.last()[1]) < 1e-9) pts.removeAt(pts.size - 1)
        if (pts.size < 3) return null
        val flat0 = DoubleArray(pts.size * 2) { pts[it / 2][it % 2] }
        val a0 = area(flat0)
        if (a0 < 0) pts.reverse()
        // drop points on a straight run (their edges would not cross)
        var k = 0
        while (k < pts.size && pts.size > 3) {
            val a = pts[(k - 1 + pts.size) % pts.size]; val b = pts[k]; val c = pts[(k + 1) % pts.size]
            val cr = (b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0])
            if (abs(cr) < 1e-12 * (hypot(b[0] - a[0], b[1] - a[1]) * hypot(c[0] - b[0], c[1] - b[1]) + 1e-30)) pts.removeAt(k) else k++
        }
        val n = pts.size
        // each edge moved out: a point and the direction
        val ex = DoubleArray(n * 4)
        for (i in 0 until n) {
            val a = pts[i]; val b = pts[(i + 1) % n]
            val l = hypot(b[0] - a[0], b[1] - a[1])
            val nx = (b[1] - a[1]) / l; val ny = -(b[0] - a[0]) / l  // outward for a counter-clockwise loop
            ex[4 * i] = a[0] + nx * d; ex[4 * i + 1] = a[1] + ny * d; ex[4 * i + 2] = (b[0] - a[0]) / l; ex[4 * i + 3] = (b[1] - a[1]) / l
        }
        val out = DoubleArray(n * 2)
        for (i in 0 until n) {
            val p = (i - 1 + n) % n  // the edge before point i
            val den = ex[4 * p + 2] * ex[4 * i + 3] - ex[4 * p + 3] * ex[4 * i + 2]
            if (abs(den) < 1e-12) { out[2 * i] = ex[4 * i]; out[2 * i + 1] = ex[4 * i + 1]; continue }
            val qx = ex[4 * i] - ex[4 * p]; val qy = ex[4 * i + 1] - ex[4 * p + 1]
            val t = (qx * ex[4 * i + 3] - qy * ex[4 * i + 2]) / den
            out[2 * i] = ex[4 * p] + ex[4 * p + 2] * t; out[2 * i + 1] = ex[4 * p + 1] + ex[4 * p + 3] * t
        }
        val a1 = area(out)
        if (a1 <= 1e-9 * abs(a0) + 1e-12) return null
        // every edge must keep its direction (an edge that turned round means that part vanished) and no two edges may cross
        for (i in 0 until n) {
            val j = (i + 1) % n
            val dx = out[2 * j] - out[2 * i]; val dy = out[2 * j + 1] - out[2 * i + 1]
            if (dx * ex[4 * i + 2] + dy * ex[4 * i + 3] <= 0) return null
        }
        for (i in 0 until n) for (j in i + 2 until n) {
            if (i == 0 && j == n - 1) continue
            val s1 = doubleArrayOf(out[2 * i], out[2 * i + 1], out[2 * ((i + 1) % n)], out[2 * ((i + 1) % n) + 1])
            val s2 = doubleArrayOf(out[2 * j], out[2 * j + 1], out[2 * ((j + 1) % n)], out[2 * ((j + 1) % n) + 1])
            val x = segIntersect(s1, s2) ?: continue
            if (x[0] > 1e-9 && x[0] < 1 - 1e-9 && x[1] > 1e-9 && x[1] < 1 - 1e-9) return null
        }
        return out
    }
}

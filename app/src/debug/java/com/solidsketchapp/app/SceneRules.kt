package com.solidsketchapp.app

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** The scene tools' arithmetic (docs/SCENE-TOOLS.md): no Android, no native code, tested in SceneRulesTest. */
object SceneRules {
    fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    fun sub(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] - b[it] }
    fun cross(a: DoubleArray, b: DoubleArray) =
        doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    fun len(a: DoubleArray) = sqrt(dot(a, a))
    fun unit(a: DoubleArray): DoubleArray? = len(a).let { l -> if (l > 1e-12) DoubleArray(3) { a[it] / l } else null }

    /** [pts] (any dimension) as [n] points equally spaced along it. */
    fun resample(pts: List<DoubleArray>, n: Int): List<DoubleArray> {
        if (pts.size < 2 || n < 2) return pts
        fun d(a: DoubleArray, b: DoubleArray): Double { var s = 0.0; for (i in a.indices) s += (a[i] - b[i]) * (a[i] - b[i]); return sqrt(s) }
        val at = DoubleArray(pts.size)
        for (i in 1 until pts.size) at[i] = at[i - 1] + d(pts[i - 1], pts[i])
        val total = at.last()
        if (total <= 0) return pts.take(1)
        var k = 1
        return List(n) { i ->
            val s = total * i / (n - 1)
            while (k < pts.size - 1 && at[k] < s) k++
            val f = if (at[k] > at[k - 1]) ((s - at[k - 1]) / (at[k] - at[k - 1])).coerceIn(0.0, 1.0) else 0.0
            DoubleArray(pts[0].size) { c -> pts[k - 1][c] + (pts[k][c] - pts[k - 1][c]) * f }
        }
    }

    /** [n] turned to the side [toEye] is on. */
    fun facing(n: DoubleArray, toEye: DoubleArray) = if (dot(n, toEye) >= 0) n else DoubleArray(3) { -n[it] }

    /** The normal of a loop's own plane (Newell), or null when its points lie on one line. */
    fun loopNormal(p: List<DoubleArray>): DoubleArray? {
        val n = DoubleArray(3)
        for (i in p.indices) { val c = cross(sub(p[i], p[0]), sub(p[(i + 1) % p.size], p[0])); for (k in 0..2) n[k] += c[k] }
        val l = p.maxOf { len(sub(it, p[0])) }
        return if (len(n) > 1e-9 * l * l) unit(n) else null
    }

    /** Project: the outline [p] seen from the side [n] points to, as points on the surface at most [step] apart; [hit]
     *  gives the distance along a ray, or null. Null when a part of the outline is not over the body. */
    fun projected(p: List<DoubleArray>, closed: Boolean, n: DoubleArray, step: Double, hit: (DoubleArray) -> Double?): List<DoubleArray>? {
        val far = 1e4
        val out = ArrayList<DoubleArray>()
        fun put(q: DoubleArray): Boolean {
            val o = DoubleArray(6) { if (it < 3) q[it] + far * n[it] else -n[it - 3] }
            val d = hit(o) ?: return false
            out.add(DoubleArray(3) { o[it] + d * o[3 + it] })
            return true
        }
        val m = if (closed) p.size else p.size - 1
        for (i in 0 until m) {
            val a = p[i]; val b = p[(i + 1) % p.size]
            val k = max(1, kotlin.math.ceil(len(sub(b, a)) / step).toInt())
            for (j in 0 until k) if (!put(DoubleArray(3) { a[it] + (b[it] - a[it]) * j / k })) return null
        }
        if (!closed && !put(p.last())) return null
        return out
    }

    fun length2(s: List<DoubleArray>): Double { var l = 0.0; for (i in 1 until s.size) l += hypot(s[i][0] - s[i - 1][0], s[i][1] - s[i - 1][1]); return l }

    /** The normal of the plane a field line is drawn in: facing the camera and upright (it holds Z), or the view
     *  direction itself when looking nearly straight down or up. */
    fun drawNormal(view: DoubleArray): DoubleArray {
        val v = unit(view) ?: return doubleArrayOf(0.0, 1.0, 0.0)
        val h = hypot(v[0], v[1])
        return if (h < 0.26) v else doubleArrayOf(v[0] / h, v[1] / h, 0.0)
    }

    /** Where [ray] (origin, direction) meets the plane through [p] with normal [n], or null (parallel, or behind). */
    fun onPlane(ray: DoubleArray, p: DoubleArray, n: DoubleArray): DoubleArray? {
        val den = ray[3] * n[0] + ray[4] * n[1] + ray[5] * n[2]
        if (abs(den) < 1e-9) return null
        val t = ((p[0] - ray[0]) * n[0] + (p[1] - ray[1]) * n[1] + (p[2] - ray[2]) * n[2]) / den
        return if (t > 0) DoubleArray(3) { ray[it] + ray[3 + it] * t } else null
    }

    /** How far along [n] from [g] the upright through [g] passes nearest to [ray] (its height under the finger). */
    fun heightAt(g: DoubleArray, n: DoubleArray, ray: DoubleArray): Double? {
        val d = unit(doubleArrayOf(ray[3], ray[4], ray[5])) ?: return null
        val w = sub(g, doubleArrayOf(ray[0], ray[1], ray[2]))
        val b = dot(n, d)
        val den = 1 - b * b
        return if (den < 1e-6) null else (b * dot(d, w) - dot(n, w)) / den
    }

    /** Where the screen polyline [s] crosses the line from [a] through [b] (screen points), farthest from [a] on b's
     *  side; the nearest end of [s] when it does not reach that line. */
    fun crossing(s: List<DoubleArray>, a: DoubleArray, b: DoubleArray): DoubleArray {
        val dx = b[0] - a[0]; val dy = b[1] - a[1]
        fun side(p: DoubleArray) = dx * (p[1] - a[1]) - dy * (p[0] - a[0])
        var best: DoubleArray? = null
        var far = -1e300
        for (i in 1 until s.size) {
            val u = side(s[i - 1]); val v = side(s[i])
            if (u * v > 0 || u == v) continue
            val f = u / (u - v)
            val p = doubleArrayOf(s[i - 1][0] + (s[i][0] - s[i - 1][0]) * f, s[i - 1][1] + (s[i][1] - s[i - 1][1]) * f)
            val along = (p[0] - a[0]) * dx + (p[1] - a[1]) * dy
            if (along > far) { far = along; best = p }
        }
        return best ?: if (abs(side(s.first())) < abs(side(s.last()))) s.first() else s.last()
    }

    /** A pull (one height for the whole ridge) rather than a drawn skyline: narrow against the ridge on screen. */
    fun isPull(sky: List<DoubleArray>, ridgeWidth: Double) =
        (sky.maxOf { it[0] } - sky.minOf { it[0] }) < 0.25 * ridgeWidth

    /** The height share at [t] (0..1) along a pulled ridge: full in the middle, down to the ground at its ends. */
    fun taper(t: Double) = sqrt(max(0.0, sin(Math.PI * t)))

    /** The cut plane of a groove round the body: through the two view rays of a stroke's ends; [p1], [p2] on the body.
     *  A normal within 3 degrees of a world axis snaps to it, and then d goes to a tenth of a millimetre.
     *  normal x, y, z, d; null when the stroke is too short. */
    fun ringPlane(eyeDir: DoubleArray, p1: DoubleArray, p2: DoubleArray): DoubleArray? {
        val n = unit(cross(eyeDir, sub(p2, p1))) ?: return null
        val mid = DoubleArray(3) { (p1[it] + p2[it]) / 2 }
        for (k in 0..2) if (abs(n[k]) > 0.99863) {
            val out = DoubleArray(4); out[k] = 1.0; out[3] = Math.round(mid[k] * 10) / 10.0
            return out
        }
        return doubleArrayOf(n[0], n[1], n[2], dot(n, mid))
    }

    /** The four corners (u, v pairs) of a rectangle outline with any number of points along its sides, or null. */
    fun rectangle(loop: DoubleArray): Array<DoubleArray>? {
        val n = loop.size / 2
        val p = List(n) { doubleArrayOf(loop[2 * it], loop[2 * it + 1]) }.let { l ->
            l.filterIndexed { i, q -> val o = l[(i + n - 1) % n]; hypot(q[0] - o[0], q[1] - o[1]) > 1e-7 }
        }
        val c = p.filterIndexed { i, q ->
            val a = p[(i + p.size - 1) % p.size]; val b = p[(i + 1) % p.size]
            val ux = q[0] - a[0]; val uy = q[1] - a[1]; val vx = b[0] - q[0]; val vy = b[1] - q[1]
            abs(ux * vy - uy * vx) > 1e-3 * hypot(ux, uy) * hypot(vx, vy)
        }
        if (c.size != 4) return null
        for (i in 0..3) {
            val a = c[i]; val b = c[(i + 1) % 4]; val d = c[(i + 2) % 4]
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val vx = d[0] - b[0]; val vy = d[1] - b[1]
            if (abs(ux * vx + uy * vy) > 2e-3 * hypot(ux, uy) * hypot(vx, vy)) return null
        }
        return c.toTypedArray()
    }

    /** Where a light body starts, its highest corner: light hangs down from what it is fixed to. */
    fun lightTop(tris: FloatArray): DoubleArray {
        var k = 0
        for (i in tris.indices step 6) if (tris[i + 2] > tris[k + 2]) k = i
        return DoubleArray(3) { tris[k + it].toDouble() }
    }

    /** Studio: the light that glowing bodies throw on what is next to them. The starts of the lights ([tops]) are gathered into at
     *  most [LAMPS] lamps, the fullest first: x, y, z and reach of each. [size] is the diagonal of all the lights together. */
    fun lamps(tops: List<DoubleArray>, size: Double): FloatArray {
        val reach = LAMP_REACH * size
        fun near(a: DoubleArray, b: DoubleArray) = (0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) } < reach * reach
        val left = tops.toMutableList(); val out = ArrayList<Float>()
        while (left.isNotEmpty() && out.size < 4 * LAMPS) {
            val best = left.maxByOrNull { a -> left.count { near(a, it) } }!!
            val group = left.filter { near(best, it) }
            for (j in 0..2) out.add((group.sumOf { it[j] } / group.size - if (j == 2) LAMP_DROP * reach else 0.0).toFloat())
            out.add(reach.toFloat()); left.removeAll(group)
        }
        return out.toFloatArray()
    }
    const val LAMPS = 8
    const val LAMP_REACH = 0.07
    const val LAMP_DROP = 0.8  // the middle of the light is a little below its start

    /** The radius of the thickest part of a light body ([tris]: x, y, z, normal per corner; a normal is as long as the body's
     *  width there against its thickest part): the median over its triangles' tightest bends. A flat body: no limit. */
    fun lightRadius(tris: FloatArray): Double {
        val n = tris.size / 18
        val step = maxOf(1, n / 4000)
        val all = ArrayList<Double>()
        fun d(a: Int, b: Int) = kotlin.math.sqrt((0..2).sumOf { val x = (tris[a + it] - tris[b + it]).toDouble(); x * x })
        fun l(a: Int) = kotlin.math.sqrt((0..2).sumOf { val x = tris[a + it].toDouble(); x * x })
        for (t in 0 until n step step) {
            var m = Double.MAX_VALUE
            for (c in 0..2) {
                val a = 18 * t + 6 * c; val b = 18 * t + 6 * ((c + 1) % 3)
                if (l(a + 3) < 0.95 || l(b + 3) < 0.95) continue
                val turn = d(a + 3, b + 3)
                if (turn > 0.1) m = minOf(m, d(a, b) / turn)
            }
            if (m < Double.MAX_VALUE) all.add(m)
        }
        if (all.isEmpty()) return Double.MAX_VALUE
        all.sort()
        return all[all.size / 2]
    }

    /** Studio view: the edges of the drawn triangles ([tris]: x, y, z, normal per corner) as line ends, without the
     *  diagonals that split a four-sided cell (the longest side of both its triangles, on nearly one plane). */
    fun meshEdges(tris: FloatArray): FloatArray {
        val n = tris.size / 18
        class P(val x: Float, val y: Float, val z: Float) {
            override fun hashCode() = (x.toRawBits() * 31 + y.toRawBits()) * 31 + z.toRawBits()
            override fun equals(other: Any?) = other is P && other.x == x && other.y == y && other.z == z
        }
        val ids = HashMap<P, Int>(n)
        val idx = IntArray(n * 3) { i -> val o = i * 6; ids.getOrPut(P(tris[o] + 0f, tris[o + 1] + 0f, tris[o + 2] + 0f)) { ids.size } }
        val normals = Array(n) { t ->
            val a = DoubleArray(3) { tris[t * 18 + it].toDouble() }; val b = DoubleArray(3) { tris[t * 18 + 6 + it].toDouble() }
            val c = DoubleArray(3) { tris[t * 18 + 12 + it].toDouble() }
            unit(cross(sub(b, a), sub(c, a))) ?: DoubleArray(3)
        }
        fun l2(t: Int, k: Int): Double {
            var s = 0.0
            for (c in 0..2) { val q = (tris[t * 18 + 6 * k + c] - tris[t * 18 + 6 * ((k + 1) % 3) + c]).toDouble(); s += q * q }
            return s
        }
        fun longest(t: Int, k: Int) = l2(t, k) >= max(l2(t, 0), max(l2(t, 1), l2(t, 2))) * 0.9999
        val seen = HashMap<Long, Int>(n * 2)  // an edge's first corner; -1 - corner once both sides are known
        val out = ArrayList<Int>(n * 3)
        for (t in 0 until n) for (k in 0..2) {
            val a = idx[t * 3 + k]; val b = idx[t * 3 + (k + 1) % 3]
            if (a == b) continue
            val key = minOf(a, b).toLong() shl 32 or maxOf(a, b).toLong()
            val o = seen[key]
            if (o == null) { seen[key] = t * 3 + k; continue }
            if (o < 0) continue
            seen[key] = -1
            val t2 = o / 3; val k2 = o % 3
            if (longest(t, k) && longest(t2, k2) && dot(normals[t], normals[t2]) > 0.94) continue
            out.add(o)
        }
        for (v in seen.values) if (v >= 0) out.add(v)
        val r = FloatArray(out.size * 6)
        for ((i, o) in out.withIndex()) {
            val t = o / 3; val k = o % 3
            for (c in 0..2) { r[i * 6 + c] = tris[t * 18 + 6 * k + c]; r[i * 6 + 3 + c] = tris[t * 18 + 6 * ((k + 1) % 3) + c] }
        }
        return r
    }
}

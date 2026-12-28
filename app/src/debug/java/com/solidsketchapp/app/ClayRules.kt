package com.solidsketchapp.app

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Clay without the geometry core (docs/CLAY.md, owner 2026-12-27; 3ds Max Editable Poly): what is picked on the control
 * cage (points, edges, faces), loops, rings, growing, soft selection, both sides at once, moving and scaling the points.
 * A cage is one DoubleArray as sscore's ss_clay.h has it.
 */
object ClayRules {
    const val POINTS = 0; const val EDGES = 1; const val FACES = 2
    const val SHARP = 10.0

    /** A cylinder's cage as typed: "24" (three rings) or "24 x 16"; null when it is neither. */
    fun sidesRings(s: String): IntArray? {
        val v = s.split('x').map { it.trim().toIntOrNull() ?: return null }
        if (v.size > 2 || v[0] !in 3..200 || v.getOrElse(1) { 3 } !in 1..200) return null
        return intArrayOf(v[0], v.getOrElse(1) { 3 })
    }

    /** [like]: a cage of the same faces, whose points only moved: its edges and stars are taken over, not built again. */
    class Cage(val data: DoubleArray, like: Cage? = null) {
        val nv = data[0].toInt()
        val nf = data[1].toInt()
        fun x(p: Int, d: Int) = data[3 + 3 * p + d]
        fun at(p: Int) = DoubleArray(3) { x(p, it) }
        val faces: Array<IntArray>
        /** Every edge once: its two points, the smaller first. */
        val edges: List<IntArray>
        /** The two faces of each edge. */
        val edgeFaces: List<IntArray>
        private val edgeId: HashMap<Long, Int> = like?.edgeId ?: HashMap()
        val creases: HashMap<Int, Double> = like?.creases ?: HashMap()
        val pointEdges: Array<IntArray>

        init {
          if (like != null) { faces = like.faces; edges = like.edges; edgeFaces = like.edgeFaces; pointEdges = like.pointEdges } else {
            var k = 3 + 3 * nv
            faces = Array(nf) { val n = data[k++].toInt(); IntArray(n) { data[k++].toInt() } }
            val es = ArrayList<IntArray>(); val ef = ArrayList<IntArray>()
            for ((i, f) in faces.withIndex()) for (j in f.indices) {
                val a = f[j]; val b = f[(j + 1) % f.size]
                val id = edgeId.getOrPut(key(a, b)) { es.add(intArrayOf(min(a, b), max(a, b))); ef.add(intArrayOf(-1, -1)); es.size - 1 }
                if (ef[id][0] < 0) ef[id][0] = i else ef[id][1] = i
            }
            edges = es; edgeFaces = ef
            for (c in 0 until data[2].toInt()) { edge(data[k].toInt(), data[k + 1].toInt())?.let { creases[it] = data[k + 2] }; k += 3 }
            val pe = Array(nv) { ArrayList<Int>(4) }
            for ((i, e) in es.withIndex()) { pe[e[0]].add(i); pe[e[1]].add(i) }
            pointEdges = Array(nv) { pe[it].toIntArray() }
          }
        }

        private fun key(a: Int, b: Int) = min(a, b).toLong() shl 32 or max(a, b).toLong()
        fun edge(a: Int, b: Int): Int? = edgeId[key(a, b)]
        fun points() = data.copyOfRange(3, 3 + 3 * nv)
        fun withPoints(p: DoubleArray) = Cage(data.copyOf().also { p.copyInto(it, 3) }, this)
        val bounds: DoubleArray by lazy { boundsOf((0 until nv).toList()) }
        fun boundsOf(ps: Collection<Int>): DoubleArray {
            val b = doubleArrayOf(1e300, 1e300, 1e300, -1e300, -1e300, -1e300)
            for (p in ps) for (d in 0..2) { b[d] = min(b[d], x(p, d)); b[3 + d] = max(b[3 + d], x(p, d)) }
            return b
        }
        val size: Double by lazy { sqrt((0..2).sumOf { (bounds[3 + it] - bounds[it]).let { d -> d * d } }) }
        /** Unit normals outwards: of the faces, and of the points (their faces' mean). */
        val faceNormals: Array<DoubleArray> by lazy {
            Array(nf) { i ->
                val n = DoubleArray(3); val f = faces[i]
                for (j in f.indices) { val c = SceneRules.cross(at(f[j]), at(f[(j + 1) % f.size])); for (d in 0..2) n[d] += c[d] }
                SceneRules.unit(n) ?: DoubleArray(3)
            }
        }
        val pointNormals: Array<DoubleArray> by lazy {
            val n = Array(nv) { DoubleArray(3) }
            for ((i, f) in faces.withIndex()) for (p in f) for (d in 0..2) n[p][d] += faceNormals[i][d]
            Array(nv) { SceneRules.unit(n[it]) ?: DoubleArray(3) }
        }
    }

    /** The points a selection holds. */
    fun pointsOf(c: Cage, mode: Int, sel: Collection<Int>): Set<Int> = when (mode) {
        POINTS -> sel.toSet()
        EDGES -> sel.flatMapTo(LinkedHashSet()) { c.edges[it].asList() }
        else -> sel.flatMapTo(LinkedHashSet()) { c.faces[it].asList() }
    }

    /** The same place in another mode: only what the picked points hold whole (3ds Max: Ctrl + the sub-object button). */
    fun convert(c: Cage, from: Int, sel: Collection<Int>, to: Int): Set<Int> {
        if (from == to) return sel.toSet()
        val p = pointsOf(c, from, sel)
        return when (to) {
            POINTS -> p
            EDGES -> c.edges.indices.filterTo(LinkedHashSet()) { c.edges[it].all { q -> q in p } }
            else -> c.faces.indices.filterTo(LinkedHashSet()) { c.faces[it].all { q -> q in p } }
        }
    }

    /** The edges that carry on from edge [e] end to end through points with four edges (3ds Max Loop). */
    fun loop(c: Cage, e: Int): Set<Int> {
        val out = linkedSetOf(e)
        for (way in 0..1) {
            var cur = e; var p = c.edges[e][way]
            while (true) {
                val star = c.pointEdges[p]
                if (star.size != 4) break
                val mine = c.edgeFaces[cur]
                val next = star.firstOrNull { it != cur && c.edgeFaces[it].none { f -> f in mine } } ?: break
                if (!out.add(next)) break
                p = c.edges[next].let { if (it[0] == p) it[1] else it[0] }
                cur = next
            }
        }
        return out
    }

    /** The edges side by side with edge [e], across four-sided faces (3ds Max Ring). */
    fun ring(c: Cage, e: Int): Set<Int> {
        val out = linkedSetOf(e)
        for (way in 0..1) {
            var cur = e; var f = c.edgeFaces[e][way]
            while (f >= 0 && c.faces[f].size == 4) {
                val q = c.faces[f]
                val k = (0..3).first { c.edge(q[it], q[(it + 1) % 4]) == cur }
                val next = c.edge(q[(k + 2) % 4], q[(k + 3) % 4])!!
                if (!out.add(next)) break
                f = c.edgeFaces[next].let { if (it[0] == f) it[1] else it[0] }
                cur = next
            }
        }
        return out
    }

    /** Where [n] new rings cross an edge (0..1), evenly spaced; [pinch] % pushes them apart (100: to the ends) or together
     *  (-100: all in one place), then [slide] % moves them all along it (3ds Max Connect: Segments, Pinch, Slide). */
    fun rungs(n: Int, pinch: Double, slide: Double): DoubleArray {
        val half = (n - 1) / (2.0 * (n + 1))  // from the middle to the last one
        val p = pinch.coerceIn(-99.0, 99.0) / 100
        val k = if (n < 2) 0.0 else if (p >= 0) 1 + p * (0.5 / half - 1) else 1 + p
        val s = slide.coerceIn(-99.0, 99.0) / 100 * (0.5 - half * k)
        return DoubleArray(n) { 0.5 + ((it + 1.0) / (n + 1) - 0.5) * k + s }
    }

    /** One step wider (3ds Max Grow). */
    fun grow(c: Cage, mode: Int, sel: Collection<Int>): Set<Int> {
        val p = pointsOf(c, mode, sel)
        return when (mode) {
            POINTS -> p + p.flatMap { q -> c.pointEdges[q].flatMap { c.edges[it].asList() } }
            EDGES -> sel.toSet() + p.flatMap { c.pointEdges[it].asList() }
            else -> sel.toSet() + c.faces.indices.filter { f -> c.faces[f].any { it in p } }
        }
    }

    /** How much each point follows: 1 picked, falling to 0 at [radius] from the nearest picked point (3ds Max Soft
     *  Selection's curve), 0 further; [farSide] false: points that face away from the picked ones stay. */
    fun weights(c: Cage, picked: Collection<Int>, radius: Double, farSide: Boolean): DoubleArray {
        val w = DoubleArray(c.nv)
        for (p in picked) w[p] = 1.0
        if (radius <= 0 || picked.isEmpty()) return w
        val n = DoubleArray(3)
        for (p in picked) for (d in 0..2) n[d] += c.pointNormals[p][d]
        for (q in 0 until c.nv) if (w[q] == 0.0) {
            if (!farSide && SceneRules.dot(n, c.pointNormals[q]) < 0) continue
            var best = Double.MAX_VALUE
            for (p in picked) { val x = c.x(p, 0) - c.x(q, 0); val y = c.x(p, 1) - c.x(q, 1); val z = c.x(p, 2) - c.x(q, 2); best = min(best, x * x + y * y + z * z) }
            val t = 1 - sqrt(best) / radius
            if (t > 0) w[q] = t * t * (3 - 2 * t)
        }
        return w
    }

    /** Both sides: each point's twin across the plane [axis] = [mid] (itself on the plane, -1: none). */
    fun twins(c: Cage, axis: Int, mid: Double): IntArray {
        val tol = max(1e-9, c.size * 1e-5)
        val cell = HashMap<Triple<Long, Long, Long>, MutableList<Int>>()
        fun k(v: Double) = Math.floor(v / (4 * tol)).toLong()
        for (p in 0 until c.nv) cell.getOrPut(Triple(k(c.x(p, 0)), k(c.x(p, 1)), k(c.x(p, 2)))) { ArrayList() }.add(p)
        return IntArray(c.nv) { p ->
            val q = c.at(p); q[axis] = 2 * mid - q[axis]
            var best = -1; var bd = tol
            for (i in -1L..1L) for (j in -1L..1L) for (l in -1L..1L) for (r in cell[Triple(k(q[0]) + i, k(q[1]) + j, k(q[2]) + l)] ?: continue) {
                val d = SceneRules.len(SceneRules.sub(c.at(r), q))
                if (d <= bd) { bd = d; best = r }
            }
            best
        }
    }

    /** The faces or edges [sel] with their twins across the middle. */
    fun withTwins(c: Cage, mode: Int, sel: Collection<Int>, twin: IntArray): Set<Int> {
        val out = LinkedHashSet(sel)
        when (mode) {
            POINTS -> for (p in sel) if (twin[p] >= 0) out.add(twin[p])
            EDGES -> for (e in sel) { val a = twin[c.edges[e][0]]; val b = twin[c.edges[e][1]]; if (a >= 0 && b >= 0) c.edge(a, b)?.let { out.add(it) } }
            else -> {
                val by = HashMap<Set<Int>, Int>()
                for ((i, f) in c.faces.withIndex()) by[f.toSet()] = i
                for (f in sel) { val t = c.faces[f].map { twin[it] }; if (t.all { it >= 0 }) by[t.toSet()]?.let { out.add(it) } }
            }
        }
        return out
    }

    /** The points moved: each goes [w] of the way to where [move] takes it. With [twin], the twins across [axis] = [mid]
     *  mirror them (of two twins the one picked more leads; the same: the one on the + side) and points on it stay on it. */
    fun moved(c: Cage, w: DoubleArray, twin: IntArray?, axis: Int, mid: Double, move: (DoubleArray) -> DoubleArray): DoubleArray {
        val out = c.points()
        fun put(p: Int, q: DoubleArray) { for (d in 0..2) out[3 * p + d] = q[d] }
        for (p in 0 until c.nv) if (w[p] > 0) {
            val t = twin?.get(p) ?: -1
            if (t >= 0 && t != p && (w[t] > w[p] || w[t] == w[p] && c.x(p, axis) < mid)) continue
            val a = c.at(p); val b = move(a)
            val q = DoubleArray(3) { a[it] + w[p] * (b[it] - a[it]) }
            if (t == p) q[axis] = mid
            put(p, q)
            if (t >= 0 && t != p) { q[axis] = 2 * mid - q[axis]; put(t, q) }
        }
        return out
    }

    fun apply(m: DoubleArray, p: DoubleArray) = DoubleArray(3) { m[it] * p[0] + m[4 + it] * p[1] + m[8 + it] * p[2] + m[12 + it] }

    /** A move that scales by [k] per axis about [centre]. */
    fun scaling(centre: DoubleArray, k: DoubleArray): (DoubleArray) -> DoubleArray = { p -> DoubleArray(3) { centre[it] + (p[it] - centre[it]) * k[it] } }

    /** The middle of the picked points' box. */
    fun centre(c: Cage, picked: Collection<Int>): DoubleArray = c.boundsOf(picked).let { b -> DoubleArray(3) { (b[it] + b[3 + it]) / 2 } }

    /** The distance from (x, y) to the screen line a-b. */
    fun lineDistance(x: Double, y: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax; val dy = by - ay
        val l = dx * dx + dy * dy
        val t = if (l > 0) (((x - ax) * dx + (y - ay) * dy) / l).coerceIn(0.0, 1.0) else 0.0
        return hypot(x - ax - t * dx, y - ay - t * dy)
    }

    /** Is (x, y) inside the screen polygon (x, y pairs)? */
    fun inside(x: Double, y: Double, p: DoubleArray): Boolean {
        var c = false
        val n = p.size / 2
        for (i in 0 until n) {
            val j = (i + n - 1) % n
            if ((p[2 * i + 1] > y) != (p[2 * j + 1] > y) && x < (p[2 * j] - p[2 * i]) * (y - p[2 * i + 1]) / (p[2 * j + 1] - p[2 * i + 1]) + p[2 * i]) c = !c
        }
        return c
    }

    // ---- the lattice on a part ----

    /** The box round the points of [tris] (x, y, z, normal per corner) whose picture lies in the frame; with [within], cut
     *  to it (a second frame from another side); [front]: only points that face the eye. Null: nothing there. */
    fun partBox(tris: FloatArray, screen: (DoubleArray) -> DoubleArray?, toEye: (DoubleArray) -> DoubleArray, r: DoubleArray, front: Boolean, within: DoubleArray?): DoubleArray? {
        val lx = min(r[0], r[2]); val hx = max(r[0], r[2]); val ly = min(r[1], r[3]); val hy = max(r[1], r[3])
        val b = doubleArrayOf(1e300, 1e300, 1e300, -1e300, -1e300, -1e300)
        fun take(p: DoubleArray, n: DoubleArray) {
            if (within != null && (0..2).any { p[it] < within[it] || p[it] > within[3 + it] }) return
            if (front && SceneRules.dot(n, toEye(p)) <= 0) return
            val s = screen(p) ?: return
            if (s[0] < lx || s[0] > hx || s[1] < ly || s[1] > hy) return
            for (d in 0..2) { b[d] = min(b[d], p[d]); b[3 + d] = max(b[3 + d], p[d]) }
        }
        // a big triangle is looked at in many places, so a frame inside it finds it too
        for (t in 0 until tris.size / 18) {
            fun v(k: Int, o: Int) = DoubleArray(3) { tris[18 * t + 6 * k + o + it].toDouble() }
            val p = Array(3) { v(it, 0) }; val n = v(0, 3)
            val s = Array(3) { screen(p[it]) }
            if (s.any { it == null }) continue
            if (s.all { it!![0] < lx } || s.all { it!![0] > hx } || s.all { it!![1] < ly } || s.all { it!![1] > hy }) continue
            val e = (0..2).maxOf { hypot(s[it]!![0] - s[(it + 1) % 3]!![0], s[it]!![1] - s[(it + 1) % 3]!![1]) }
            val k = (e / 4).toInt().coerceIn(1, 60)
            for (i in 0..k) for (j in 0..k - i) take(DoubleArray(3) { (p[0][it] * i + p[1][it] * j + p[2][it] * (k - i - j)) / k }, n)
        }
        if (b[0] > b[3]) return null
        // a flat piece still gets a box with some depth
        val size = sqrt((0..2).sumOf { (b[3 + it] - b[it]).let { d -> d * d } })
        for (d in 0..2) if (b[3 + d] - b[d] < size * 0.05) { b[d] -= size * 0.05; b[3 + d] += size * 0.05 }
        return b
    }

    /** The sides of the part's box with no soft border: those where the body ends anyway (bits -x, +x, -y, +y, -z, +z). */
    fun openSides(part: DoubleArray, body: DoubleArray): Int {
        val tol = 1e-3 * (0..2).maxOf { body[3 + it] - body[it] }
        var o = 0
        for (d in 0..2) { if (part[d] <= body[d] + tol) o = o or (1 shl (2 * d)); if (part[3 + d] >= body[3 + d] - tol) o = o or (1 shl (2 * d + 1)) }
        return o
    }

    fun num(v: Double): String = String.format(java.util.Locale.US, "%.2f", if (abs(v) < 0.005) 0.0 else v)

    fun hint(mode: Int, picked: Int, frame: Boolean): String {
        val what = when (mode) { POINTS -> "point"; EDGES -> "edge"; else -> "face" }
        return when {
            frame -> "Clay · drag a frame round the ${what}s to pick them"
            picked == 0 -> "Clay · tap ${what}s to pick them, then drag the gizmo"
            else -> "Clay · $picked $what${if (picked == 1) "" else "s"} · drag the gizmo, or type a place or a size"
        }
    }
}

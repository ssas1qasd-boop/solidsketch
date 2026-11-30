package com.solidsketchapp.app.sky

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * M10 K7 (agent D): solid contact while a body is dragged (reference/sky/solidsketch-sky.html block 2: bbox, overlap,
 * FACE, settle, freeMove, stuckMove, sendTo; Move: MV_SNAP, mvAxis, lineT, mvTarget), without Android so the JVM test
 * replays the HTML's own steps (tests/sky/golden/contact_35.json). Native axes: Z up (the HTML's y), the other level axis
 * of X is Y (HTML: z); lengths in mm (HTML unit x 10). While the finger moves the bodies are their boxes, as in the
 * HTML; on release the tool closes the real gap with skycore_gap (SsSky.gap) and checks skycore_collide.
 *
 * A moving body sticks to the first body it hits (HANDOFF 5: the contact drag ends at that moment). Stuck, it slides on
 * that face (flush on the contact axis, still overlapping across), goes round a vertical corner onto the next side,
 * past the top end it rests on the top, past the bottom end it goes right under the body, and from the top or the
 * bottom past an edge back onto that side (3 % drop: no side-to-top flicker).
 */
class SkyContact {
    class Box(val a: DoubleArray, val b: DoubleArray) {
        fun c(k: Int) = (a[k] + b[k]) / 2
        fun size(k: Int) = b[k] - a[k]
        fun moved(o: DoubleArray) = Box(DoubleArray(3) { a[it] + o[it] }, DoubleArray(3) { b[it] + o[it] })
        fun union(o: Box) = Box(DoubleArray(3) { min(a[it], o.a[it]) }, DoubleArray(3) { max(b[it], o.b[it]) })
        override fun toString() = "[${a.joinToString { "%.3f".format(it) }}]..[${b.joinToString { "%.3f".format(it) }}]"
    }
    /** Stuck to target [t]'s face: axis [ax] (0 X side, 1 Y side, 2 top / bottom), side [sg] (+1 max, -1 min). */
    data class Att(val t: Int, val ax: Int, val sg: Int)
    /** The moving body: its box where it started ([box0]) and the move so far ([off]). [free]: it is clear of every
     *  target (a body that starts inside another passes out of it first, like the HTML's fresh copy). */
    class Mover(val box0: Box, var off: DoubleArray = DoubleArray(3), var att: Att? = null, var free: Boolean = true) {
        fun box() = box0.moved(off)
    }

    /** The bodies it can touch, as boxes (index = Att.t). */
    var targets: List<Box> = emptyList()
    /** The last contact message (HTML contactMsg). */
    var msg = ""

    fun overlap(a: Box, b: Box, m: Double = EPS) = (0..2).all { b.a[it] < a.b[it] - m && b.b[it] > a.a[it] + m }
    private fun hitTarget(b: Box): Int = targets.indices.firstOrNull { overlap(targets[it], b) } ?: -1

    /** HTML settle: keep a stuck body touching its face (rules in the class comment). */
    private val WRAPS = 4
    fun settle(cp: Mover, depth: Int = 0) {
        val at = cp.att ?: return
        val A = targets[at.t]
        val o = cp.off
        val B = cp.box()
        if (at.ax == UP) {
            o[UP] += if (at.sg > 0) A.b[UP] - B.a[UP] else A.a[UP] - B.b[UP]
            for (k in 0..1) {
                val B2 = cp.box()
                val c = B2.c(k)
                // pushed past an edge of the top (or bottom): over the edge onto that side, just inside the end
                if (depth < WRAPS && (c > A.b[k] || c < A.a[k])) {
                    val s = if (c > A.b[k]) 1 else -1
                    cp.att = Att(at.t, k, s)
                    o[UP] -= at.sg * DROP * B2.size(UP)
                    msg = "Stuck to " + face(k, s)
                    return settle(cp, depth + 1)
                }
            }
            return
        }
        val k = at.ax
        val j = 1 - k
        o[k] += if (at.sg > 0) A.b[k] - B.a[k] else A.a[k] - B.b[k]
        val B2 = cp.box()
        val cj = B2.c(j)
        // dragged past a vertical corner: round onto the next side, lined up with the corner
        // a body much wider than the one it is stuck to has its middle past a corner on every side: after WRAPS turns it
        // stays on this side, clamped below (run 46406309911: StackOverflowError when A was dragged against the smaller B)
        if (depth < WRAPS && (cj > A.b[j] || cj < A.a[j])) {
            val ns = if (cj > A.b[j]) 1 else -1
            o[k] += if (at.sg > 0) A.b[k] - B2.b[k] else A.a[k] - B2.a[k]
            cp.att = Att(at.t, j, ns)
            msg = "Stuck to " + face(j, ns)
            return settle(cp, depth + 1)
        }
        val mj = min(SIDE_KEEP * B2.size(j), A.size(j) * 0.5)
        if (B2.a[j] > A.b[j] - mj) o[j] -= B2.a[j] - (A.b[j] - mj)
        if (B2.b[j] < A.a[j] + mj) o[j] += A.a[j] + mj - B2.b[j]
        // slid up past the top end: it rests on the top; down past the bottom end: right under the body
        val B3 = cp.box()
        val up = B3.a[UP] >= A.b[UP] - EPS
        val down = B3.b[UP] <= A.a[UP] + EPS
        if (up || down) {
            o[k] += if (B3.size(k) >= A.size(k)) A.c(k) - B3.c(k) else if (at.sg > 0) A.b[k] - B3.b[k] else A.a[k] - B3.a[k]
            cp.att = Att(at.t, UP, if (up) 1 else -1)
            msg = if (up) "Resting on the top" else "Under the bottom"
            settle(cp, depth + 1)
        }
    }

    /** HTML freeMove: [dv] in sub-steps of a quarter of its smaller level side; stops at the first contact and sticks
     *  there (true = it stuck now). */
    fun freeMove(cp: Mover, dv: DoubleArray): Boolean {
        if (!cp.free && hitTarget(cp.box()) < 0) cp.free = true
        val b0 = cp.box()
        val sz = min(b0.size(0), b0.size(1))
        val n = max(1, ceil(len(dv) / (sz * 0.25)).toInt())
        for (i in 0 until n) {
            val prev = cp.box()
            for (k in 0..2) cp.off[k] += dv[k] / n
            if (!cp.free) { if (hitTarget(cp.box()) < 0) cp.free = true; continue }
            val B = cp.box()
            val t = hitTarget(B)
            if (t < 0) continue
            val A = targets[t]
            // which face did it come in through? the axis it was clear on before this step (smallest push-back if both)
            var best: Triple<Int, Int, Double>? = null
            for (k in 0..1) {
                if (prev.b[k] <= A.a[k] + EPS) { val d = B.b[k] - A.a[k]; if (best == null || d < best.third) best = Triple(k, -1, d) }
                if (prev.a[k] >= A.b[k] - EPS) { val d = A.b[k] - B.a[k]; if (best == null || d < best.third) best = Triple(k, 1, d) }
            }
            cp.att = when {
                prev.a[UP] >= A.b[UP] - EPS -> Att(t, UP, 1)
                prev.b[UP] <= A.a[UP] + EPS -> Att(t, UP, -1)
                best != null -> Att(t, best.first, best.second)
                else -> { for (k in 0..2) cp.off[k] -= dv[k] / n; null }
            }
            val at = cp.att ?: continue
            msg = "Stuck to " + face(at.ax, at.sg)
            settle(cp)
            return true
        }
        return false
    }

    /** HTML stuckMove without the ray: the finger's move [d] on the plane of the contact face (its part along the
     *  contact axis is dropped). True = it is on another face now (the drag ends: the same motion means something else). */
    fun slide(cp: Mover, d: DoubleArray): Boolean {
        val at = cp.att ?: return false
        val k = at.ax
        for (i in 0..2) if (i != k) cp.off[i] += d[i]
        settle(cp)
        return cp.att?.ax != k
    }

    /** HTML sendTo: a tap on face (ax, sg) of the target sends the stuck body there, centred on it. The end place (the
     *  caller animates to it). */
    fun sendTo(cp: Mover, ax: Int, sg: Int): DoubleArray {
        val at = cp.att ?: return cp.off
        val A = targets[at.t]
        val B = cp.box()
        val to = cp.off.copyOf()
        if (ax == UP) { to[0] += A.c(0) - B.c(0); to[1] += A.c(1) - B.c(1) }
        else { val j = 1 - ax; to[j] += A.c(j) - B.c(j); if (at.ax == UP) to[UP] -= B.a[UP] }
        val t = Mover(cp.box0, to, Att(at.t, ax, sg))
        msg = "Stuck to " + face(ax, sg)
        settle(t)
        cp.att = t.att
        return t.off
    }

    companion object {
        const val UP = 2
        const val EPS = 1e-3          // mm (HTML 1e-4 units)
        const val SIDE_KEEP = 0.08    // a stuck body keeps 8 % of its width over the face (HTML m)
        const val DROP = 0.03         // HANDOFF 4: side-to-top hysteresis, 3 % of its height
        const val SNAP = 12 * Math.PI / 180  // HANDOFF 4: MV_SNAP
        const val UNIT = 10.0         // mm per prototype unit (the screen-length test of mvAxis)
        const val END_ON_PX = 8.0     // an axis seen end-on (under 8 px per unit) is ignored
        const val LIFT = 0.1          // mm: the up axis lifts in steps of 0.01 units
        const val ROUND = 0.1         // mm: a free body's place is rounded on release (0.01 units)

        fun face(ax: Int, sg: Int) = if (ax == UP) (if (sg > 0) "top" else "bottom") else (if (sg > 0) "+" else "−") + "XY"[ax] + " side"
        fun len(v: DoubleArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])

        /** HTML mvAxis: the world axis whose screen direction is within 12° of the drag (dx, dy), or -1 (move freely on
         *  the level). [proj] = world -> screen dp. */
        fun mvAxis(o: DoubleArray, dx: Double, dy: Double, proj: (DoubleArray) -> DoubleArray?): Int {
            val p0 = proj(o) ?: return -1
            val l = hypot(dx, dy).let { if (it == 0.0) 1.0 else it }
            var best = -1
            var ba = 0.0
            for (k in 0..2) {
                val p1 = proj(DoubleArray(3) { o[it] + if (it == k) UNIT else 0.0 }) ?: continue
                val vx = p1[0] - p0[0]; val vy = p1[1] - p0[1]
                val lv = hypot(vx, vy)
                if (lv < END_ON_PX) continue
                val a = acos(min(1.0, abs(dx * vx + dy * vy) / (lv * l)))
                if (a < SNAP && (best < 0 || a < ba)) { best = k; ba = a }
            }
            return best
        }

        /** HTML lineT: the place along the line P + t e nearest the ray (e, d), or null if parallel. */
        fun lineT(re: DoubleArray, rd: DoubleArray, p: DoubleArray, e: DoubleArray): Double? {
            val w = DoubleArray(3) { p[it] - re[it] }
            fun dot(x: DoubleArray, y: DoubleArray) = x[0] * y[0] + x[1] * y[1] + x[2] * y[2]
            val b = dot(e, rd); val c = dot(rd, rd); val d = dot(e, w); val f = dot(rd, w)
            val den = c - b * b
            return if (abs(den) < 1e-9) null else (b * f - c * d) / den
        }

        /** HTML mvTarget: the move from the grab point [o] for the ray (re, rd): along axis [mode], or (mode -1) on the
         *  level plane through [o]; the up axis puts the body's bottom [z0] on whole steps of 0.1 mm. */
        fun mvTarget(mode: Int, o: DoubleArray, z0: Double, re: DoubleArray, rd: DoubleArray): DoubleArray? {
            if (mode < 0) {
                if (abs(rd[UP]) < 1e-9) return null
                val t = (o[UP] - re[UP]) / rd[UP]
                if (t <= 0) return null
                return doubleArrayOf(re[0] + rd[0] * t - o[0], re[1] + rd[1] * t - o[1], 0.0)
            }
            val e = DoubleArray(3).also { it[mode] = 1.0 }
            val t = lineT(re, rd, o, e) ?: return null
            val dv = DoubleArray(3).also { it[mode] = t }
            if (mode == UP) dv[UP] = ((z0 + t) / LIFT).roundToLong() * LIFT - z0
            return dv
        }

        /** The drag ends with a free body's place on whole 0.1 mm (HTML: pointerup of mvcopy). */
        fun rounded(off: DoubleArray) = DoubleArray(3) { (off[it] / ROUND).roundToLong() * ROUND }
    }
}

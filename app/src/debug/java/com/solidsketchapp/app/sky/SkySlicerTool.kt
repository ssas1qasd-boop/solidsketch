package com.solidsketchapp.app.sky

import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsNative
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * M10 K4 (agent B): the slicer effects on the Sky layer (HTML pointerdown / pointermove / up for 'round', 'shell',
 * 'hole', 'emb'; holeTool, embossTool):
 * - Round: double-tap the side of a body, keep the second tap down and drag right (left = sharper): round = start +
 *   dx / 140, 0..1 (1 = the section a circle).
 * - Shell: the same double tap on the top end, drag down: shell = start + dy / 160, 0..0.85; wall = shell x half width.
 * - Hole (Q): then one finger drags down: hole = start + dy / 160, 0..0.85; radius = hole x half width.
 * - Emboss (I): then draw on the top face: raised ribbons (width 0.07, height 0.06 x half width); one stroke = one step;
 *   the tool stays until another letter is written.
 * Released under 0.04 = none (HTML). Pattern of [SkyTwistTool]: live eval on a worker (the latest frame wins), the checked
 * eval on release, one history step, an existing op of the same type is edited (continues from its amount).
 */
class SkySlicerTool(private val host: SkyTwistTool.Host, private val twist: SkyTwistTool) {
    private class Run(val body: Extruder.Body, val type: Int, val op: SkyOp, val others: List<SkyOp>, val at: Int,
                      val sx: Double, val sy: Double, val b0: Double, val h: Double) {
        var amount = b0
        /** Emboss: the stroke so far (a, b mm across the top end). */
        val stroke = ArrayList<DoubleArray>()
        var plane: DoubleArray? = null  // emboss: screen -> top plane (a, b), 3 x 3
    }

    private var run: Run? = null
    /** Overlays: the running effect's label as the HTML writes it, its op type and body (null = none runs). */
    var htmlLabel: String? = null; private set
    var htmlKind = 0; private set
    var htmlBody: Extruder.Body? = null; private set
    private val worker = Executors.newSingleThreadExecutor()
    private val pending = AtomicReference<List<SkyOp>?>(null)
    @Volatile private var generation = 0
    /** The letter tool waiting for its finger: "hole" or "emboss" (HTML tool). */
    var tool: String? = null
        private set

    private fun frameOf(b: Extruder.Body) = SsSky.frameDir(b.mesh, twist.axisDir(b))

    /** Half extents across the axis (u, v) of what is shown: HTML hx, hz. */
    private fun halfExtents(b: Extruder.Body, f: DoubleArray): DoubleArray {
        val t = b.tris
        var hx = 0.0; var hz = 0.0
        var k = 0
        while (k + 2 < t.size) {
            val d0 = t[k] - f[0]; val d1 = t[k + 1] - f[1]; val d2 = t[k + 2] - f[2]
            hx = max(hx, abs(d0 * f[6] + d1 * f[7] + d2 * f[8])); hz = max(hz, abs(d0 * f[9] + d1 * f[10] + d2 * f[11]))
            k += 6
        }
        return doubleArrayOf(hx, hz)
    }

    private fun label(type: Int) = when (type) { SkyOp.ROUND -> "Round"; SkyOp.SHELL -> "Shell"; SkyOp.HOLE -> "Hole"; else -> "Emboss" }

    private fun target(x: Double, y: Double): Extruder.Body? =
        host.pickPoint(x, y)?.first ?: host.bodies().firstOrNull { it.id == twist.lastBody && !it.hidden } ?: host.bodies().singleOrNull { !it.hidden }

    private fun start(b: Extruder.Body, type: Int, x: Double, y: Double): Boolean {
        val f = frameOf(b) ?: return false
        val he = halfExtents(b, f)
        val h = min(he[0], he[1])
        if (h <= 0) return false
        val at = if (type == SkyOp.EMBOSS) -1 else b.sky.indexOfFirst { it.type == type }
        val old = if (at >= 0) b.sky[at] else null
        val b0 = when (type) { SkyOp.ROUND -> old?.p?.get(0) ?: 0.0; SkyOp.EMBOSS -> 0.0; else -> (old?.p?.get(0) ?: 0.0) / h }
        val op = (old ?: SkyOp(type, f)).withAxis(f).withRegion(1, 1.0)
        host.record("Sky: ${label(type)}")
        run = Run(b, type, op, b.sky.filterIndexed { i, _ -> i != at }, if (at >= 0) at else b.sky.size, x, y, b0, h)
        twist.touched(b.id)
        return true
    }

    /** HTML: a double tap then a drag on a body; on the top end = Shell, elsewhere = Round. */
    fun begin(x: Double, y: Double): Boolean {
        val (b, _) = host.pickPoint(x, y) ?: return false
        val f = frameOf(b) ?: return false
        val top = host.project(DoubleArray(3) { f[it] + f[12] * f[3 + it] }) ?: return false
        val h = min(halfExtents(b, f).let { it[0] }, halfExtents(b, f)[1])
        val side = host.project(DoubleArray(3) { f[it] + f[12] * f[3 + it] + h * f[6 + it] })
        val halfPx = side?.let { hypot(it[0] - top[0], it[1] - top[1]) } ?: 0.0
        val nearTop = hypot(x - top[0], y - top[1]) < max(50.0, halfPx * 1.6)
        return start(b, if (nearTop) SkyOp.SHELL else SkyOp.ROUND, x, y)
    }

    fun hole(): String { tool = "hole"; return "Hole · drag down" }
    fun emboss(): String { tool = "emboss"; return "Emboss · draw on the top face" }
    /** Any other letter ends the Emboss tool (HTML: write any letter to finish). */
    fun letter(k: String) { if (k != "I" && k != "Q") tool = null }

    /** A finger while a letter tool waits: true = it is the tool's (then [move] / [end]). */
    fun toolDown(x: Double, y: Double): Boolean {
        when (tool) {
            "hole" -> { val b = target(x, y) ?: return false; tool = null; return start(b, SkyOp.HOLE, x, y) }
            "emboss" -> {
                val b = target(x, y) ?: return false
                val f = frameOf(b) ?: return false
                val he = halfExtents(b, f)
                val pl = topPlane(f, he) ?: return false
                val q = onPlane(pl, x, y) ?: return false
                if (abs(q[0]) > he[0] * 1.08 || abs(q[1]) > he[1] * 1.08) return false  // not on the top face (HTML topHit)
                if (!start(b, SkyOp.EMBOSS, x, y)) return false
                run!!.plane = pl
                run!!.stroke.add(q)
                return true
            }
        }
        return false
    }

    fun move(x: Double, y: Double) {
        val r = run ?: return
        when (r.type) {
            SkyOp.ROUND -> r.amount = (r.b0 + (x - r.sx) / 140).coerceIn(0.0, 1.0)
            SkyOp.SHELL, SkyOp.HOLE -> r.amount = (r.b0 + (y - r.sy) / 160).coerceIn(0.0, 0.85)
            SkyOp.EMBOSS -> {
                val q = onPlane(r.plane!!, x, y) ?: return
                val l = r.stroke.last()
                if (hypot(q[0] - l[0], q[1] - l[1]) <= 0.03 * r.h) return  // HTML: a point every 0.03 of the half width
                r.stroke.add(q)
            }
        }
        host.live(liveText(r))
        htmlLabel = when (r.type) {  // overlays 8, 9, 12: the HTML's own words (draw loop 'round' / 'shell', 'Hole')
            SkyOp.ROUND -> "Round ${Math.round(r.amount * 100)}%"
            SkyOp.SHELL -> "Shell wall ${fmt(r.amount * r.h)}"
            SkyOp.HOLE -> "Hole ${Math.round(r.amount * 100)}%"
            else -> null }
        htmlKind = r.type; htmlBody = r.body
        if (pending.getAndSet(opsOf(r, false)) == null) {
            val gen = generation
            worker.execute { previewLoop(r, gen) }
        }
    }

    private fun liveText(r: Run) = when (r.type) {
        SkyOp.ROUND -> "Round ${Math.round(r.amount * 100)} %"
        SkyOp.SHELL -> "Shell · wall ${fmt(r.amount * r.h)} mm"
        SkyOp.HOLE -> "Hole Ø ${fmt(2 * r.amount * r.h)} mm"
        else -> "Emboss · ${r.stroke.size} points"
    }

    private fun fmt(x: Double) = String.format(java.util.Locale.US, "%.2f", x)

    /** The body's ops with this run's op at its place ([final]: under 0.04 = none, HTML up). */
    private fun opsOf(r: Run, final: Boolean): List<SkyOp> {
        if (r.type == SkyOp.EMBOSS) return r.others + embossOps(r)
        val a = if (final && r.amount < 0.04) 0.0 else r.amount
        if (a == 0.0) return r.others
        val v = if (r.type == SkyOp.ROUND) a else a * r.h
        return r.others.toMutableList().also { it.add(min(r.at, it.size), r.op.withP(0, v)) }
    }

    /** The stroke as Emboss ops: pieces of up to 4 points, each starting at the last point of the one before. */
    private fun embossOps(r: Run): List<SkyOp> {
        val s = r.stroke
        if (s.size < 2) return emptyList()
        val w = 0.07 * r.h; val hh = 0.06 * r.h
        val out = ArrayList<SkyOp>()
        var i = 0
        while (i < s.size - 1) {
            val n = min(4, s.size - i)
            val p = DoubleArray(8)
            for (j in 0 until n) { p[2 * j] = s[i + j][0]; p[2 * j + 1] = s[i + j][1] }
            out.add(SkyOp(SkyOp.EMBOSS, r.op.axis, doubleArrayOf(n.toDouble(), 1.0, w, hh), p))
            i += n - 1
        }
        return out
    }

    private fun previewLoop(r: Run, gen: Int) {
        while (true) {
            val ops = pending.getAndSet(null) ?: return
            if (gen != generation) continue
            val m = if (ops.isEmpty()) SsNative.retain(r.body.mesh) else SkyCache.live(r.body.mesh, ops)
            if (m == 0L) continue
            val pv = Extruder.Body(r.body.id, r.body.name, r.body.color, m)  // drawn only; never part of a step
            host.view.post {
                if (gen == generation && run === r) host.show(pv)
                SsNative.free(m)
            }
        }
    }

    /** The double tap became Lock (held still 0.9 s, HTML line 438): the body as it was, at once, no step. */
    fun cancel() {
        val r = run ?: return
        run = null; htmlLabel = null
        generation++
        pending.set(null)
        host.live(null); htmlLabel = null
        host.show(r.body)  // the same record: the step recorded at start drops itself
    }

    fun end() {
        val r = run ?: return
        run = null
        generation++
        pending.set(null)
        host.live(null); htmlLabel = null
        val ops = opsOf(r, true)
        val name = label(r.type)
        host.busy("$name…")
        worker.execute {
            val ok = ops.isEmpty() || SkyCache.get(r.body.mesh, ops) != null
            val err = if (ok) "" else SsNative.lastError()
            val same = ops.size == r.body.sky.size && ops.indices.all { ops[it].same(r.body.sky[it]) }
            val nb = if (!ok || same) r.body else r.body.withSky(ops)
            host.view.post {
                host.busy(null)
                host.show(nb)
                if (!ok) host.toast("$name refused · $err")
                else host.flash(name, when {
                    same -> "none · the body is as before"
                    r.type == SkyOp.EMBOSS -> "raised line · Undo takes it back"
                    else -> "${liveText(r).removePrefix("$name ").removePrefix("· ")} · Undo takes it back"
                })
            }
        }
    }

    // ---- the top face as a plane under the finger (HTML topHit): screen -> (a, b) mm on u, v ----

    private fun topPlane(f: DoubleArray, he: DoubleArray): DoubleArray? {
        val src = ArrayList<DoubleArray>(); val dst = ArrayList<DoubleArray>()
        for ((a, b) in listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)) {
            val pa = a * he[0]; val pb = b * he[1]
            val s = host.project(DoubleArray(3) { f[it] + f[12] * f[3 + it] + pa * f[6 + it] + pb * f[9 + it] }) ?: return null
            src.add(doubleArrayOf(s[0], s[1])); dst.add(doubleArrayOf(pa, pb))
        }
        return homography(src, dst)
    }

    private fun onPlane(h: DoubleArray, x: Double, y: Double): DoubleArray? {
        val w = h[6] * x + h[7] * y + h[8]
        if (abs(w) < 1e-12) return null
        return doubleArrayOf((h[0] * x + h[1] * y + h[2]) / w, (h[3] * x + h[4] * y + h[5]) / w)
    }

    companion object {
        /** The 3 x 3 projective map (h8 = 1) taking the four [src] points to [dst]; null if they are degenerate. */
        fun homography(src: List<DoubleArray>, dst: List<DoubleArray>): DoubleArray? {
            val m = Array(8) { DoubleArray(9) }
            for (i in 0 until 4) {
                val (x, y) = src[i][0] to src[i][1]; val (u, v) = dst[i][0] to dst[i][1]
                m[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
                m[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
            }
            for (c in 0 until 8) {
                val p = (c until 8).maxByOrNull { abs(m[it][c]) }!!
                if (abs(m[p][c]) < 1e-12) return null
                val t = m[p]; m[p] = m[c]; m[c] = t
                for (r in 0 until 8) if (r != c) {
                    val k = m[r][c] / m[c][c]
                    for (j in c until 9) m[r][j] -= k * m[c][j]
                }
            }
            return DoubleArray(9) { if (it == 8) 1.0 else m[it][8] / m[it][it] }
        }
    }
}

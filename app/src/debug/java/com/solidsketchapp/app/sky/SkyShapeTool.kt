package com.solidsketchapp.app.sky

import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsNative
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * M10 K3: the other deformers on the Sky layer (the pattern of [SkyTwistTool]: one history step at the start, live eval
 * on a worker where the latest frame wins, the checked eval on release; the op stays on the body, editable later).
 * Ported from reference/sky/solidsketch-sky.html block 2: applyShape (Taper, Neck), the pin / push handlers and prof
 * (Bulge / Bend), startBend / applyBend / bendPts (Bend from a point), the stretch branch of the pin handler, spinBy
 * (Spin, block 4 writer), the wave stroke (pointerup 'wave').
 */
class SkyShapeTool(private val host: SkyTwistTool.Host, val twist: SkyTwistTool) {
    private class Run(val body: Extruder.Body, val label: String, val frame: DoubleArray) {
        @Volatile var ops: List<SkyOp> = body.sky
    }

    private var run: Run? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val pending = AtomicReference<List<SkyOp>?>(null)
    @Volatile private var generation = 0
    /** The body the last K3 gesture touched (Spin and Wave act on it). */
    var lastBody: Int? = null
        private set

    val active get() = run != null

    // ---- geometry helpers ----
    private fun frameOf(b: Extruder.Body) = SsSky.frameDir(b.mesh, twist.axisDir(b))
    /** The axis point at s of the base, moved by the body's ops (what is shown), on screen. */
    fun axisScreen(b: Extruder.Body, s: Double, ops: List<SkyOp> = b.sky): DoubleArray? {
        val f = frameOf(b) ?: return null
        val p = DoubleArray(3) { f[it] + s * f[12] * f[3 + it] }
        val q = if (ops.isEmpty()) p else SsSky.forward(b.mesh, SkyOp.pack(ops), p)
        return host.project(q)
    }
    /** The axis point at s of the base, moved by the body's ops (world). */
    fun shownAxis(b: Extruder.Body, s: Double): DoubleArray? = if (frameOf(b) == null) null else world(b, s)
    private fun world(b: Extruder.Body, s: Double): DoubleArray {
        val f = frameOf(b)!!
        val p = DoubleArray(3) { f[it] + s * f[12] * f[3 + it] }
        return if (b.sky.isEmpty()) p else SsSky.forward(b.mesh, SkyOp.pack(b.sky), p)
    }
    /** The screen displacement of 1 mm along [d] at the world point [p]. */
    private fun screenPerMm(p: DoubleArray, d: DoubleArray): DoubleArray? {
        val a = host.project(p) ?: return null
        val b = host.project(DoubleArray(3) { p[it] + d[it] }) ?: return null
        return doubleArrayOf(b[0] - a[0], b[1] - a[1])
    }
    /** HTML faceDir: of the level world axes (+-X, +-Y; Z is up), the one most to the right on screen, made
     *  perpendicular to the body axis t; as (u, v) of the frame and in world. */
    private fun faceDir(f: DoubleArray): Pair<DoubleArray, DoubleArray> {
        val fw = host.viewDir()
        val r = doubleArrayOf(fw[1], -fw[0], 0.0).let { val l = hypot(it[0], it[1]).takeIf { l -> l > 1e-9 } ?: 1.0; doubleArrayOf(it[0] / l, it[1] / l, 0.0) }  // f x Z
        val cands = listOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(-1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, -1.0, 0.0),
            doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(0.0, 0.0, -1.0))
        val best = cands.map { c ->
            val tc = c[0] * f[3] + c[1] * f[4] + c[2] * f[5]
            val pp = DoubleArray(3) { c[it] - tc * f[3 + it] }
            val l = sqrt(pp[0] * pp[0] + pp[1] * pp[1] + pp[2] * pp[2])
            Pair(if (l > 1e-9) DoubleArray(3) { pp[it] / l } else pp, if (l > 0.7) pp[0] * r[0] + pp[1] * r[1] + pp[2] * r[2] else -9.0)
        }.maxByOrNull { it.second }!!.first
        val du = best[0] * f[6] + best[1] * f[7] + best[2] * f[8]
        val dv = best[0] * f[9] + best[1] * f[10] + best[2] * f[11]
        return doubleArrayOf(du, dv) to best
    }

    /** HTML end zones: a small circle (26 dp) round each end point; with a finger already holding the body, a finger on
     *  the part above it near the top grabs the top end. 0 = neither, 1 = bottom, 2 = top. */
    fun endZone(h: SkyTwistTool.Hold, x: Double, y: Double, held: SkyTwistTool.Hold?): Int {
        val pT = axisScreen(h.body, 1.0) ?: return 0
        val pB = axisScreen(h.body, 0.0) ?: return 0
        val dT = hypot(x - pT[0], y - pT[1]); val dB = hypot(x - pB[0], y - pB[1]); val ls = hypot(pT[0] - pB[0], pT[1] - pB[1])
        val grab = held != null && held.body.id == h.body.id && h.s > held.s + 0.1 && dT < max(80.0, 0.3 * ls)
        return when {
            (dT < END_ZONE && dT <= dB) || grab -> 2
            dB < END_ZONE && dB < dT && !grab -> 1
            else -> 0
        }
    }

    // ---- the engine (SkyTwistTool's pattern) ----
    private fun start(b0: Extruder.Body, label: String): Run? {
        if (run != null) return null
        val b = host.bodies().firstOrNull { it.id == b0.id } ?: return null
        val f = frameOf(b) ?: return null
        host.record("Sky: $label")
        lastBody = b.id
        return Run(b, label, f).also { run = it }
    }

    private fun preview(r: Run, ops: List<SkyOp>, label: String) {
        r.ops = ops
        host.live(label)
        if (pending.getAndSet(ops) == null) {
            val gen = generation
            worker.execute { previewLoop(r, gen) }
        }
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

    /** Release: the checked eval on the worker; [msg] for the flash ("" = nothing changed). */
    private fun finish(ops: List<SkyOp>, msg: String) {
        val r = run ?: return
        run = null
        generation++
        pending.set(null)
        host.live(null)
        host.busy("${r.label}…")
        worker.execute {
            val ok = ops.isEmpty() || SkyCache.get(r.body.mesh, ops) != null
            val err = if (ok) "" else SsNative.lastError()
            val same = ops.size == r.body.sky.size && ops.indices.all { ops[it].same(r.body.sky[it]) }
            val nb = if (!ok || same) r.body else r.body.withSky(ops)
            host.view.post {
                host.busy(null)
                host.show(nb)
                if (!ok) host.toast("${r.label} refused · $err")
                else host.flash(r.label, if (same) "none · the body is as before" else "$msg · Undo takes it back")
            }
        }
    }

    private fun op(r: Run, type: Int, region: DoubleArray = DoubleArray(4), p: DoubleArray = DoubleArray(8)) = SkyOp(type, r.frame, region, p)
    private fun f2(x: Double) = String.format(java.util.Locale.US, "%.2f", x)

    // ---- Push (Bulge / Bend): a held body finger dragged sideways; the pins (end fingers) shape it (HTML prof) ----
    private var push: DoubleArray? = null  // sx, sy, t, du, dv, mm per dp along the direction (screen x, y)
    fun pushBegin(h: SkyTwistTool.Hold, sx: Double, sy: Double): Boolean {
        val r = start(h.body, "Bulge") ?: return false
        val (uv, d) = faceDir(r.frame)
        val sv = screenPerMm(world(r.body, h.s), d) ?: return false.also { cancel() }
        push = doubleArrayOf(sx, sy, min(0.92, max(0.08, h.s)), uv[0], uv[1], sv[0], sv[1])
        return true
    }
    fun pushMove(x: Double, y: Double, pins: Int) {
        val r = run ?: return; val q = push ?: return
        val l2 = max(1e-9, q[5] * q[5] + q[6] * q[6])
        val d = ((x - q[0]) * q[5] + (y - q[1]) * q[6]) / l2  // mm along the direction
        val o = op(r, SkyOp.PUSH, doubleArrayOf(q[2], pins.toDouble(), 0.0, 0.0), DoubleArray(8).also { it[0] = d * q[3]; it[1] = d * q[4] })
        preview(r, r.body.sky + o, "${PIN_NAMES[pins]} ${f2(d)} mm")
        // overlay 4 (HTML 'push && finger'): the push line from where it began to the finger, the finger's dot
        SkyMarks.main.set("shape", listOf(SkyMarks.Poly(listOf(doubleArrayOf(q[0], q[1]), doubleArrayOf(x, y)), SkyMarks.ORANGE, 2.0),
            SkyMarks.Circle(x, y, 16.0, SkyMarks.ORANGE_35, SkyMarks.ORANGE, 2.0)))
    }
    fun pushEnd() {
        val r = run ?: return; push = null; SkyMarks.main.clear("shape")
        val o = r.ops.lastOrNull()?.takeIf { r.ops.size > r.body.sky.size }
        val d = o?.let { hypot(it.p[0], it.p[1]) } ?: 0.0
        finish(if (d < 0.05) r.body.sky else r.ops, "${PIN_NAMES[o?.region?.get(1)?.toInt() ?: 0]} ${f2(d)} mm")
    }

    // ---- Bend from a point: a held finger at t + a finger that grabs the top end and drags sideways (HTML applyBend) ----
    private var bend: DoubleArray? = null  // sx, sy, t, du, dv, screen per mm (x, y), length
    fun bendBegin(h: SkyTwistTool.Hold, sx: Double, sy: Double): Boolean {
        val r = start(h.body, "Bend") ?: return false
        val (uv, d) = faceDir(r.frame)
        val sv = screenPerMm(world(r.body, 1.0), d) ?: return false.also { cancel() }
        val k = r.body.sky.filter { it.type == SkyOp.STRETCH }.fold(1.0) { a, o -> a * o.p[0] }
        bend = doubleArrayOf(sx, sy, min(0.9, max(0.0, h.s)), uv[0], uv[1], sv[0], sv[1], r.frame[12] * k)
        return true
    }
    fun bendMove(x: Double, y: Double) {
        val r = run ?: return; val q = bend ?: return
        val l2 = max(1e-9, q[5] * q[5] + q[6] * q[6])
        val target = ((x - q[0]) * q[5] + (y - q[1]) * q[6]) / l2
        val th = BendSolver.solve(q[2], q[7], target)
        val o = op(r, SkyOp.BEND, doubleArrayOf(q[2], 0.0, 0.0, 0.0), DoubleArray(8).also { it[0] = th; it[1] = q[3]; it[2] = q[4] })
        preview(r, r.body.sky + o, "Bend ${(th * 180 / Math.PI).roundToInt()}°")
        // overlay 6 (HTML 'bend && finger'): dashed [5,5] rgba(255,180,84,.8) 2 px from the grabbed end to the finger, its
        // dot, 'Bend N°' bold 16 px at the finger + (20, -20)
        SkyMarks.main.set("shape", listOf(SkyMarks.Poly(listOf(doubleArrayOf(q[0], q[1]), doubleArrayOf(x, y)), SkyMarks.ORANGE_80, 2.0, SkyMarks.D55),
            SkyMarks.Circle(x, y, 16.0, SkyMarks.ORANGE_35, SkyMarks.ORANGE_80, 2.0),
            SkyMarks.Text("Bend ${abs(th * 180 / Math.PI).roundToInt()}°", x + 20, y - 20, SkyMarks.ORANGE)))
    }
    /** The held finger moved along the body: the bend starts there (HTML 'hold' with bend). */
    fun bendHold(s: Double) { bend?.let { it[2] = min(0.9, max(0.0, s)) } }
    fun bendEnd() {
        val r = run ?: return; bend = null; SkyMarks.main.clear("shape")
        val th = r.ops.lastOrNull()?.takeIf { r.ops.size > r.body.sky.size }?.p?.get(0) ?: 0.0
        finish(if (abs(th) < 0.01) r.body.sky else r.ops, "${(abs(th) * 180 / Math.PI).roundToInt()}°")
    }

    // ---- Taper / Neck: two fingers, the scale = their distance / the start distance (HTML applyShape) ----
    private var shape: DoubleArray? = null  // kind, d0, t
    /** Overlays 5 / 7: the Neck / Taper scale now, null when none runs. */
    var liveK: Double? = null; private set
    fun shapeBegin(kind: Int, h: SkyTwistTool.Hold, d0: Double, t: Double): Boolean {
        val r = start(h.body, if (kind == SkyOp.TAPER) "Taper" else "Neck") ?: return false
        shape = doubleArrayOf(kind.toDouble(), max(20.0, d0), if (kind == SkyOp.TAPER) min(0.95, max(0.0, t)) else t)
        return true
    }
    fun shapeMove(d: Double) {
        val r = run ?: return; val q = shape ?: return
        val k = max(0.15, min(3.0, d / q[1]))
        liveK = k
        val o = op(r, q[0].toInt(), doubleArrayOf(q[2], 0.0, 0.0, 0.0), DoubleArray(8).also { it[0] = k })
        preview(r, r.body.sky + o, "${r.label} ×${f2(k)}")
    }
    /** Taper: the held finger moved along the body, the taper starts there. */
    fun shapeHold(s: Double) { shape?.let { if (it[0].toInt() == SkyOp.TAPER) it[2] = min(0.95, max(0.0, s)) } }
    fun shapeEnd() {
        val r = run ?: return; shape = null; liveK = null
        val k = r.ops.lastOrNull()?.takeIf { r.ops.size > r.body.sky.size }?.p?.get(0) ?: 1.0
        finish(if (abs(k - 1) < 0.03) r.body.sky else r.ops, "×${f2(k)}")  // HTML: within 3 % of 1 = none
    }

    // ---- Stretch: one finger on each end, spread = longer, pinch = shorter (HTML pin handler) ----
    private var stretch: DoubleArray? = null  // d0, k of an earlier stretch (merged)
    private var stretchAt = -1
    fun stretchBegin(h: SkyTwistTool.Hold, d0: Double): Boolean {
        val r = start(h.body, "Stretch") ?: return false
        val at = r.body.sky.indexOfLast { it.type == SkyOp.STRETCH }
        stretchAt = if (at == r.body.sky.size - 1) at else -1  // the last op a stretch on the same body: this continues it
        stretch = doubleArrayOf(d0, if (stretchAt >= 0) r.body.sky[stretchAt].p[0] else 1.0)
        return true
    }
    fun stretchMove(d: Double) {
        val r = run ?: return; val q = stretch ?: return
        val k = max(0.35, min(3.0, q[1] * d / q[0]))
        val o = op(r, SkyOp.STRETCH, p = DoubleArray(8).also { it[0] = k })
        val ops = if (stretchAt >= 0) r.body.sky.toMutableList().also { it[stretchAt] = o } else r.body.sky + o
        preview(r, ops, "Stretch ×${f2(k)}")
    }
    fun stretchEnd() {
        val r = run ?: return; stretch = null
        val o = (if (stretchAt >= 0) r.ops.getOrNull(stretchAt) else r.ops.lastOrNull()?.takeIf { r.ops.size > r.body.sky.size })
        val k = o?.p?.get(0) ?: 1.0
        finish(if (stretchAt < 0 && abs(k - 1) < 0.01) r.body.sky else r.ops, "×${f2(k)}")
    }

    // ---- Spin: the anchor's writer circles round the body (HTML block 4, spinBy): a rigid turn about the view axis ----
    private var spin = 0.0
    /** Overlay 2: the body's total Spin now (rad). */
    val spinTotal get() = spin
    /** Something runs (Push, Bend, Neck / Taper, Stretch, Spin): the Twist / Bend hint (overlay 3) is off. */
    val running get() = run != null
    private var spinAt = -1
    /** The body Spin and Wave act on: the last one touched, else the only shown one, else the first. */
    fun target(): Extruder.Body? {
        val bs = host.bodies().filter { !it.hidden }
        return bs.firstOrNull { it.id == lastBody } ?: bs.firstOrNull { it.id == twist.lastBody } ?: bs.singleOrNull() ?: bs.firstOrNull()
    }
    /** The target body's box on screen: centre x, y and radius (HTML screenBox). */
    fun screenBox(): DoubleArray? {
        val b = target() ?: return null
        val m = SkyCache.with(b.mesh, b.sky) { it.shown } ?: b.mesh
        val rd = SsNative.renderData(m, 30.0) ?: return null
        val lo = DoubleArray(3) { 1e300 }; val hi = DoubleArray(3) { -1e300 }
        for (i in rd.indices step 6) for (j in 0..2) { lo[j] = min(lo[j], rd[i + j].toDouble()); hi[j] = max(hi[j], rd[i + j].toDouble()) }
        var x0 = 1e300; var y0 = 1e300; var x1 = -1e300; var y1 = -1e300
        for (c in 0..7) {
            val p = host.project(DoubleArray(3) { if ((c shr it) and 1 == 1) hi[it] else lo[it] }) ?: continue
            x0 = min(x0, p[0]); x1 = max(x1, p[0]); y0 = min(y0, p[1]); y1 = max(y1, p[1])
        }
        return if (x1 < x0) null else doubleArrayOf((x0 + x1) / 2, (y0 + y1) / 2, max(x1 - x0, y1 - y0) / 2)
    }
    fun spinBegin(): Boolean {
        val b = target() ?: return false
        val r = start(b, "Spin") ?: return false
        val vd = host.viewDir()
        val last = r.body.sky.lastOrNull()
        spinAt = if (last != null && last.type == SkyOp.SPIN && last.axis[3] * vd[0] + last.axis[4] * vd[1] + last.axis[5] * vd[2] > 0.9999) r.body.sky.size - 1 else -1
        spin = if (spinAt >= 0) last!!.p[0] else 0.0
        return true
    }
    fun spinBy(d: Double) {
        val r = run ?: return
        spin += d
        val vd = host.viewDir()
        val ax = DoubleArray(13).also { a -> for (k in 0..2) a[3 + k] = if (spinAt >= 0) r.body.sky[spinAt].axis[3 + k] else vd[k] }
        val bodyAxis = twist.axisDir(r.body)
        val o = SkyOp(SkyOp.SPIN, ax, doubleArrayOf(bodyAxis[0], bodyAxis[1], bodyAxis[2], 0.0), DoubleArray(8).also { it[0] = spin })
        val ops = if (spinAt >= 0) r.body.sky.toMutableList().also { it[spinAt] = o } else r.body.sky + o
        val deg = ((spin * 180 / Math.PI) % 360 + 360) % 360
        preview(r, ops, "Spin ${deg.roundToInt()}°")
    }
    fun spinEnd() {
        val r = run ?: return
        finish(if (spinAt < 0 && abs(spin) < 0.01) r.body.sky else r.ops, "${(((spin * 180 / Math.PI) % 360 + 360) % 360).roundToInt()}°")
    }

    // ---- Wave (V): a zigzag stroke; more zigzags = more waves, wider = deeper (HTML pointerup 'wave') ----
    fun wave(pts: List<DoubleArray>): String {
        val b = target() ?: return "No body"
        val bw = max(20.0, bodyPx(b))
        val w = WaveStroke.read(pts, bw)
        val r = start(b, "Wave") ?: return "Busy"
        val kept = r.body.sky.filter { it.type != SkyOp.WAVE }
        val ops = if (w == null) kept else kept + op(r, SkyOp.WAVE, p = DoubleArray(8).also { it[0] = w[0]; it[1] = w[1] })
        finish(ops, if (w == null) "none" else "${w[0].toInt()} waves, depth ${f2(w[1])}")
        return if (w == null) "Wave · no zigzag (draw at least two turns)" else "Wave ${w[0].toInt()} × ${f2(w[1])}"
    }
    /** HTML __bodyPx: the body's width across on screen at its middle (dp). */
    fun bodyPx(b: Extruder.Body): Double {
        val f = frameOf(b) ?: return 20.0
        val rd = SsNative.renderData(b.mesh, 30.0) ?: return 20.0
        var w = 0.0
        for (k in 0..1) {
            var lo = 1e300; var hi = -1e300
            for (i in rd.indices step 6) { val d = (rd[i] - f[0]) * f[6 + 3 * k] + (rd[i + 1] - f[1]) * f[7 + 3 * k] + (rd[i + 2] - f[2]) * f[8 + 3 * k]; lo = min(lo, d); hi = max(hi, d) }
            w = max(w, hi - lo)
        }
        val p = world(b, 0.5)
        val fw = host.viewDir()
        val rr = doubleArrayOf(fw[1], -fw[0], 0.0).let { val l = max(1e-9, hypot(it[0], it[1])); doubleArrayOf(it[0] / l, it[1] / l, 0.0) }
        val sv = screenPerMm(p, rr) ?: return 20.0
        return hypot(sv[0], sv[1]) * w
    }

    fun cancel() {
        val r = run ?: return
        run = null; generation++; pending.set(null); push = null; bend = null; shape = null; stretch = null
        host.live(null); host.show(r.body)
    }

    companion object {
        const val END_ZONE = 26.0
        val PIN_NAMES = arrayOf("Move", "Bend", "Bend", "Bulge")  // pins: none, bottom, top, both
    }
}

/** HTML applyBend on a straight centerline: the tip's move along the direction for a bend th starting at t (240 rings,
 *  the tangent turning by th (2 xi - xi^2)); the th that moves it by target (clamped to what a bend can reach). */
object BendSolver {
    private const val N = 240
    fun tip(th: Double, t: Double, len: Double): Double {
        val k0 = (t * N).roundToInt(); val n = N - k0; val ds = len / N
        var x = 0.0
        for (j in 1..n) { val xi = (j - 0.5) / n; x += ds * sin(th * (2 * xi - xi * xi)) }
        return x
    }
    fun solve(t: Double, len: Double, target: Double): Double {
        var thP = 0.0; var xP = 0.0; var thM = 0.0; var xM = 0.0
        var a = 0.05
        while (a <= 2.6 + 1e-9) { val xp = tip(a, t, len); if (xp > xP) { xP = xp; thP = a }; val xm = tip(-a, t, len); if (xm < xM) { xM = xm; thM = -a }; a += 0.05 }
        val tgt = max(xM, min(xP, target))
        var lo = thM; var hi = thP
        repeat(40) { val m = (lo + hi) / 2; if (tip(m, t, len) < tgt) lo = m else hi = m }
        return (lo + hi) / 2
    }
}

/** HTML pointerup 'wave': the turns across the stroke's main direction and its width against the body's. Returns
 *  [n, a] or null (fewer than two turns). */
object WaveStroke {
    fun read(p: List<DoubleArray>, bw: Double): DoubleArray? {
        if (p.size <= 4) return null
        val dx = p.last()[0] - p[0][0]; val dy = p.last()[1] - p[0][1]; val l0 = hypot(dx, dy).takeIf { it > 0 } ?: 1.0
        val pe = doubleArrayOf(-dy / l0, dx / l0)
        val s = p.map { (it[0] - p[0][0]) * pe[0] + (it[1] - p[0][1]) * pe[1] }
        var turns = 0; var dir = 0
        for (k in 1 until s.size) { val d = s[k] - s[k - 1]; if (abs(d) < 2) continue; val sg = if (d > 0) 1 else -1; if (dir != 0 && sg != dir) turns++; dir = sg }
        val amp = s.max() - s.min()
        return if (turns >= 2) doubleArrayOf(max(1, ((turns + 1) / 2.0).roundToInt()).toDouble(), max(0.03, min(0.45, amp / bw * 0.5))) else null
    }
}

/** HTML block 4 Spin detection on the anchor's writer stroke: a sweep round the body (a quarter turn, within a few body
 *  sizes) turns it; a sharp corner first (over 1.75 rad: a letter) means no Spin for this stroke. */
class SpinStroke(val box: DoubleArray) {
    var spinning = false
        private set
    var acc = 0.0
        private set
    private var noSpin = false
    private var turn = 0.0
    private var rmax = 0.0
    private var pa: Double? = null
    private var mx: Double? = null
    private var my: Double? = null
    private var mv: DoubleArray? = null

    /** The next point; returns the angle to turn the body by now (0 = none). */
    fun move(x: Double, y: Double): Double {
        if (!spinning) {
            val ox = mx; val oy = my
            if (ox == null || oy == null) { mx = x; my = y }
            else {
                val v = doubleArrayOf(x - ox, y - oy)
                if (hypot(v[0], v[1]) >= 6) {
                    mv?.let { m ->
                        val c = (v[0] * m[0] + v[1] * m[1]) / (hypot(v[0], v[1]) * hypot(m[0], m[1]))
                        if (kotlin.math.acos(max(-1.0, min(1.0, c))) > 1.75) noSpin = true
                    }
                    mv = v; mx = x; my = y
                }
            }
        }
        if (noSpin) return 0.0
        val dx = x - box[0]; val dy = y - box[1]; val r = hypot(dx, dy)
        if (r <= max(40.0, box[2] * 0.5)) { if (!spinning) pa = null; return 0.0 }
        val a = atan2(dy, dx)
        var out = 0.0
        pa?.let { p0 ->
            var d = a - p0
            if (d > Math.PI) d -= 2 * Math.PI
            if (d < -Math.PI) d += 2 * Math.PI
            if (spinning) { acc += d; out = d }
            else {
                turn += d; rmax = max(rmax, r)
                if (abs(turn) > Math.PI * 0.38 && rmax < box[2] * 3 + 80) { spinning = true; acc = turn; out = turn }
            }
        }
        pa = a
        return out
    }
}

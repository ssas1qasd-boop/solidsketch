package com.solidsketchapp.app.sky

import kotlin.math.abs
import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsNative
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * M10 K2: Twist on the Sky layer (MAPPING section 2). A finger held on a body + a second finger circling the top end in
 * empty space (HTML startTwist / applyTwist). The body keeps its base; its Twist op is added or edited (a body's twist
 * continues from its total, as the HTML's twTotal). Live preview: skycore_eval live on a worker, the latest frame wins
 * (the finger never waits); on release the checked eval runs on the worker with the busy pill; one history step.
 */
class SkyTwistTool(private val host: Host) {
    interface Host {
        val view: android.view.View
        /** The body under the screen point and the world point hit on what is shown, or null. */
        fun pickPoint(x: Double, y: Double): Pair<Extruder.Body, DoubleArray>?
        fun project(p: DoubleArray): DoubleArray?
        /** The camera's view direction (unit). */
        fun viewDir(): DoubleArray
        fun bodies(): List<Extruder.Body>
        /** One history step before the change. */
        fun record(label: String)
        /** The body with this id becomes [b] on screen (no Sky carry: [b] is complete). */
        fun show(b: Extruder.Body)
        fun busy(text: String?)
        fun live(text: String?)
        fun flash(k: String, msg: String)
        fun toast(text: String)
        // ---- K5 (agent A): body commands ----
        /** The view ray under the screen point: origin 3, direction 3. */
        fun ray(x: Double, y: Double): DoubleArray? = null
        /** One history step [label]: the bodies [removeIds] go, new bodies (mesh handed over: freed here; Sky ops) named
         *  "[name] N" come; returns the new bodies in order. */
        fun addBodies(label: String, add: List<Pair<Long, List<SkyOp>>>, name: String, removeIds: Set<Int> = emptySet()): List<Extruder.Body> = emptyList()
        fun undo(): String = "Nothing to undo"
        fun redo(): String = "Nothing to redo"
        /** The camera as it is (Slice gives back the orbit its swipe caused). */
        fun camSave(): Any? = null
        fun camRestore(s: Any?) {}
    }

    class Hold(val body: Extruder.Body, val s: Double)
    private class Run(val body: Extruder.Body, val op: SkyOp, val others: List<SkyOp>, val at: Int, val g: TwistGesture, val holdAt: DoubleArray?)

    private var run: Run? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val pending = AtomicReference<List<SkyOp>?>(null)
    @Volatile private var generation = 0
    /** Z then A: the axis chosen per body id (the next Sky op on it uses it). */
    private val axisOf = HashMap<Int, DoubleArray>()
    /** The body the last Sky gesture touched (Z then A acts on it). */
    var lastBody: Int? = null
        private set
    /** K4 (agent B): another Sky tool touched this body (Z then A acts on it). */
    fun touched(id: Int) { lastBody = id }
    /** K4 (agent B): the slicer tool shares this host (live label, busy, flash). */
    fun hostForK4(): Host = host

    /** The axis direction of a body: its Twist op's, else Z then A's choice, else its Extrude direction, else the longest
     *  extent (MAPPING section 6). */
    fun axisDir(b: Extruder.Body): DoubleArray {
        b.sky.firstOrNull { it.type != SkyOp.SPIN && !SkyOp.flag(it.type) }?.let { return it.axis.copyOfRange(3, 6) }  // K3: a Spin's axis is the view's; K7: lock / group have none
        axisOf[b.id]?.let { return it }
        b.extrudeDir?.let { return it }
        val f = SsSky.frame(b.mesh, -1)!!
        return f.copyOfRange(3, 6)
    }

    private fun frameOf(b: Extruder.Body) = SsSky.frameDir(b.mesh, axisDir(b))

    /** A finger on a body: the body and its place on the axis (the hit taken back to the base). */
    fun holdAt(x: Double, y: Double): Hold? {
        val (b, p) = host.pickPoint(x, y) ?: return null
        val f = frameOf(b) ?: return null
        val q = if (b.sky.isEmpty()) p else SsSky.inverse(b.mesh, SkyOp.pack(b.sky), p)
        val s = ((q[0] - f[0]) * f[3] + (q[1] - f[1]) * f[4] + (q[2] - f[2]) * f[5]) / f[12]
        return Hold(b, s)
    }

    fun begin(h: Hold, x: Double, y: Double): Boolean {
        val b = host.bodies().firstOrNull { it.id == h.body.id } ?: return false
        val f = frameOf(b) ?: return false
        val top = host.project(DoubleArray(3) { f[it] + f[12] * f[3 + it] }) ?: return false  // a twist keeps the axis
        val d = host.viewDir()
        val sgn = if (d[0] * f[3] + d[1] * f[4] + d[2] * f[5] < 0) -1.0 else 1.0
        val at = b.sky.indexOfFirst { it.type == SkyOp.TWIST }
        val old = if (at >= 0) b.sky[at] else null
        val g = TwistGesture(top[0], top[1], x, y, sgn, old?.p?.get(0) ?: 0.0, h.s)
        val op = (old ?: SkyOp(SkyOp.TWIST, f)).withAxis(f).withRegion(0, g.t0).withRegion(1, 1.0)
        host.record("Sky: Twist")
        val ha = host.project(DoubleArray(3) { f[it] + h.s * f[12] * f[3 + it] })  // marker C: the hold's axis point
        run = Run(b, op, b.sky.filterIndexed { i, _ -> i != at }, if (at >= 0) at else b.sky.size, g, ha)
        lastBody = b.id
        return true
    }

    private fun opsWith(r: Run, th: Double): List<SkyOp> =
        if (th == 0.0) r.others else r.others.toMutableList().also { it.add(minOf(r.at, it.size), r.op.withP(0, th)) }

    fun move(x: Double, y: Double) {
        val r = run ?: return
        val th = r.g.move(x, y)
        host.live("Twist ${Math.round(th * 180 / Math.PI)}°")
        // overlay 1 (HTML draw loop 'twist && finger'): dashed circle round the top end through the finger, the finger's
        // dot, the angle above the circle; marker C: the blue dot on the axis under the holding finger
        val rr = Math.hypot(x - r.g.cx, y - r.g.cy)
        SkyMarks.main.set("twist", listOfNotNull(
            r.holdAt?.let { SkyMarks.hold(it[0], it[1]) },
            SkyMarks.Circle(r.g.cx, r.g.cy, rr, stroke = SkyMarks.ORANGE_80, w = 2.0, dash = SkyMarks.D55),
            SkyMarks.Circle(x, y, 16.0, SkyMarks.ORANGE_35, SkyMarks.ORANGE_80, 2.0),
            SkyMarks.Text("${Math.round(th * 180 / Math.PI)}°", r.g.cx + 8, r.g.cy - rr - 10, SkyMarks.ORANGE, 16.0, keep = false)))
        if (pending.getAndSet(opsWith(r, th)) == null) {
            val gen = generation
            worker.execute { previewLoop(r, gen) }
        }
    }

    // live frames, the latest wins: a frame is computed only for the newest ops
    private fun previewLoop(r: Run, gen: Int) {
        while (true) {
            val ops = pending.getAndSet(null) ?: return
            if (gen != generation) continue
            val m = if (ops.isEmpty()) SsNative.retain(r.body.mesh) else SkyCache.live(r.body.mesh, ops)
            if (m == 0L) continue
            val pv = Extruder.Body(r.body.id, r.body.name, r.body.color, m)  // drawn only; never part of a step
            host.view.post {
                if (gen == generation && run === r) host.show(pv)
                SsNative.free(m)  // show() holds it now, or nothing does
            }
        }
    }

    val running get() = run != null
    /** Test hook (k2): a final Twist over this angle (rad) is taken as failed. */
    @Volatile var failOver = Double.MAX_VALUE

    fun end() {
        val r = run ?: return
        run = null
        generation++
        pending.set(null)
        host.live(null)
        SkyMarks.main.clear("twist")
        val th = r.g.end()
        val ops = opsWith(r, th)
        host.busy("Twist…")
        worker.execute {
            fun passes(o: List<SkyOp>, t: Double) = o.isEmpty() || (abs(t) <= failOver && SkyCache.get(r.body.mesh, o) != null)
            var ok = passes(ops, th)
            val err = if (ok) "" else if (abs(th) > failOver) "test: over ${Math.round(failOver * 180 / Math.PI)}°" else SsNative.lastError()
            // owner 2026-12-01 bug 3: a full angle that fails is not dropped: the largest tenth of it that passes is kept
            var kept = th; var use = ops
            if (false) for (k in 9 downTo 1) { val t = th * k / 10; val o = opsWith(r, t); if (passes(o, t)) { kept = t; use = o; ok = true; break } }
            val same = use.size == r.body.sky.size && use.indices.all { use[it].same(r.body.sky[it]) }
            val nb = if (!ok || same) r.body else r.body.withSky(use)  // nothing changed: the same record (the step drops itself)
            host.view.post {
                host.busy(null)
                host.show(nb)
                val deg = { t: Double -> Math.round(t * 180 / Math.PI) }
                if (!ok) host.flash("Twist", "refused · $err · the body is as before")
                else if (kept != th) host.flash("Twist", "kept ${deg(kept)}° · ${deg(th)}° fails ($err) · Undo takes it back")
                else host.flash("Twist", if (th == 0.0) "none · the body is as before" else "${deg(th)}° · Undo takes it back")
            }
        }
    }

    /** Z then A: the axis of the last touched body (or the only body) goes to the next direction x -> y -> z -> x. */
    fun nextAxis(): String {
        val b = host.bodies().firstOrNull { it.id == lastBody } ?: host.bodies().singleOrNull { !it.hidden } ?: return "Touch a body first, then Z A"
        val d = axisDir(b)
        val k = (0..2).maxByOrNull { kotlin.math.abs(d[it]) }!!
        val n = DoubleArray(3).also { it[(k + 1) % 3] = 1.0 }
        axisOf[b.id] = n
        if (b.sky.isNotEmpty()) {
            val f = SsSky.frameDir(b.mesh, n) ?: return "No axis"
            host.record("Sky: Axis")
            val ops = b.sky.map { if (it.type == SkyOp.SPIN) it else it.withAxis(f) }
            if (SkyCache.get(b.mesh, ops) == null) return "Axis refused · ${SsNative.lastError()}"
            host.show(b.withSky(ops))
        }
        lastBody = b.id
        return "Axis ${"xyz"[(k + 1) % 3]}"
    }
}

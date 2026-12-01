package com.solidsketchapp.app.sky

import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * M10 K5 (agent A): the body commands of the Sky prototype (reference/sky/solidsketch-sky.html block 2: makeCopy /
 * pullCopy + the 'mvcopy' drag, the three-finger 'arr' swipe, setMirror + the line tool, polarTool + 'pcenter' /
 * 'psweep', the quick swipe that slices ('cut'), measureTool; block 4: the two / three finger taps). They make normal
 * bodies (copies keep the source's Sky ops when they only move; a mirror or a turn bakes / turns them), one history step
 * each. Measure reads the shown mesh (owner decision 4).
 */
class SkyBodyTool(private val host: SkyTwistTool.Host, private val shape: SkyShapeTool) {
    private val worker = Executors.newSingleThreadExecutor()
    private fun f1(x: Double) = String.format(Locale.US, "%.1f", x)

    /** A point on the ground (the level plane z = [z0]) under the screen point. */
    fun ground(x: Double, y: Double, z0: Double = 0.0): DoubleArray? {
        val r = host.ray(x, y) ?: return null
        if (abs(r[5]) < 1e-9) return null
        val t = (z0 - r[2]) / r[5]
        return if (t <= 0) null else doubleArrayOf(r[0] + t * r[3], r[1] + t * r[4], z0)
    }
    private fun bounds(b: Extruder.Body): DoubleArray? = SsMove.bounds(SkyCache.with(b.mesh, b.sky) { it.shown } ?: b.mesh)
    private fun translate(dx: Double, dy: Double, dz: Double) = DoubleArray(16).also { it[0] = 1.0; it[5] = 1.0; it[10] = 1.0; it[15] = 1.0; it[12] = dx; it[13] = dy; it[14] = dz }
    /** Turn by [a] about the vertical line through (cx, cy). */
    private fun turnZ(a: Double, cx: Double, cy: Double): DoubleArray {
        val c = cos(a); val s = sin(a)
        return DoubleArray(16).also { it[0] = c; it[1] = s; it[4] = -s; it[5] = c; it[10] = 1.0; it[15] = 1.0; it[12] = cx - c * cx + s * cy; it[13] = cy - s * cx - c * cy }
    }
    /** The ops of a body turned by [a] about Z: their axes (and a Spin's body axis) turn the same way (MAPPING: rigid edits). */
    private fun turnOps(ops: List<SkyOp>, a: Double): List<SkyOp> {
        val c = cos(a); val s = sin(a)
        fun rz(v: DoubleArray, i: Int) { val x = v[i]; val y = v[i + 1]; v[i] = c * x - s * y; v[i + 1] = s * x + c * y }
        return ops.map { o ->
            val ax = o.axis.copyOf(); rz(ax, 3); rz(ax, 6); rz(ax, 9)
            val rg = o.region.copyOf(); if (o.type == SkyOp.SPIN) rz(rg, 0)
            SkyOp(o.type, ax, rg, o.p)
        }
    }

    // ---- Copy (C): touch the body and drag a copy out of it on the ground (HTML pullCopy + 'mvcopy') ----
    var copyArm = false
    private class CopyRun(val src: Extruder.Body, val copy: Extruder.Body, val g0: DoubleArray, val z0: Double, val shown: Long) { @Volatile var d = doubleArrayOf(0.0, 0.0) }
    private var copy: CopyRun? = null
    private val pending = AtomicReference<DoubleArray?>(null)
    @Volatile private var gen = 0

    fun copyBegin(x: Double, y: Double): Boolean {
        val (b, _) = host.pickPoint(x, y) ?: return false
        val bb = bounds(b) ?: return false
        val g = ground(x, y, bb[2]) ?: return false
        copyArm = false
        val made = host.addBodies("Sky: Copy", listOf(SsNative.retain(b.mesh) to b.sky), "Copy")
        val c = made.firstOrNull() ?: return false
        val shown = SsNative.retain(SkyCache.with(b.mesh, b.sky) { it.shown } ?: b.mesh)
        copy = CopyRun(b, c, g, bb[2], shown)
        return true
    }
    fun copyMove(x: Double, y: Double) {
        val r = copy ?: return
        val g = ground(x, y, r.z0) ?: return
        r.d = doubleArrayOf(g[0] - r.g0[0], g[1] - r.g0[1])
        host.live("Copy ${f1(hypot(r.d[0], r.d[1]))} mm")
        if (pending.getAndSet(r.d) == null) {
            val gg = gen
            worker.execute {
                while (true) {
                    val d = pending.getAndSet(null) ?: break
                    if (gg != gen) continue
                    val m = SsMove.transform(r.shown, translate(d[0], d[1], 0.0))
                    if (m == 0L) continue
                    val pv = Extruder.Body(r.copy.id, r.copy.name, r.copy.color, m)
                    host.view.post { if (gg == gen && copy === r) host.show(pv); SsNative.free(m) }
                }
            }
        }
    }
    fun copyEnd() {
        val r = copy ?: return
        copy = null; gen++; pending.set(null); host.live(null)
        // the copy's place rounded to 0.01 unit = 0.1 mm (HTML: 0.01 on release); the base moves, the Sky ops come along
        val dx = Math.round(r.d[0] * 10) / 10.0; val dy = Math.round(r.d[1] * 10) / 10.0
        worker.execute {
            val m = SsMove.transform(r.copy.mesh, translate(dx, dy, 0.0))
            val nb = if (m == 0L) r.copy else Extruder.Body(r.copy.id, r.copy.name, r.copy.color, m).withSky(r.src.sky)
            SkyCache.with(nb.mesh, nb.sky) { }
            host.view.post { host.show(nb); if (m != 0L) SsNative.free(m); SsNative.free(r.shown); host.flash("C", "${r.copy.name} · ${f1(hypot(dx, dy))} mm out · Undo takes it back") }
        }
    }

    // ---- Array: three fingers on empty space swipe together (HTML 'arr'): copies along the main world direction ----
    private var arr: DoubleArray? = null  // dir x, y, step mm, n
    fun arrayMove(dx: Double, dy: Double) {
        val b = shape.target() ?: return
        val bb = bounds(b) ?: return
        val fw = host.viewDir()
        val fl = max(1e-9, hypot(fw[0], fw[1])); val f = doubleArrayOf(fw[0] / fl, fw[1] / fl); val r = doubleArrayOf(f[1], -f[0])
        val w = doubleArrayOf(r[0] * dx - f[0] * dy, r[1] * dx - f[1] * dy)  // HTML: C.r dx + fw (-dy)
        val dir = if (abs(w[0]) > abs(w[1])) doubleArrayOf(if (w[0] > 0) 1.0 else -1.0, 0.0) else doubleArrayOf(0.0, if (w[1] > 0) 1.0 else -1.0)
        val ext = if (dir[0] != 0.0) bb[3] - bb[0] else bb[4] - bb[1]
        val step = 2 * ext  // HTML: step 2 A, A = the body's width
        val c = doubleArrayOf((bb[0] + bb[3]) / 2, (bb[1] + bb[4]) / 2, (bb[2] + bb[5]) / 2)
        val a = host.project(c) ?: return; val e = host.project(doubleArrayOf(c[0] + dir[0] * step, c[1] + dir[1] * step, c[2])) ?: return
        val px = max(1.0, hypot(e[0] - a[0], e[1] - a[1]))
        val n = max(1, min(6, 1 + (hypot(dx, dy) / px).roundToInt()))
        arr = doubleArrayOf(dir[0], dir[1], step, n.toDouble())
        host.live(if (n > 1) "Array ×$n" else "Array")
    }
    fun arrayClear() { arr = null; host.live(null) }
    fun arrayEnd(): String? {
        val q = arr ?: return null
        arr = null; host.live(null)
        val n = q[3].toInt()
        if (n < 2) return "Array · swipe further for copies"
        val b = shape.target() ?: return null
        val add = (1 until n).mapNotNull { k -> SsMove.transform(b.mesh, translate(q[0] * q[2] * k, q[1] * q[2] * k, 0.0)).takeIf { it != 0L }?.let { it to b.sky } }
        host.addBodies("Sky: Array", add, "Array")
        return "Array ×$n · ${f1(q[2])} mm apart"
    }

    // ---- Mirror (M then R): drag a line on the ground, the vertical plane on it makes the mirrored twin ----
    var mirrorArm = false
    private var line: DoubleArray? = null
    fun lineBegin(x: Double, y: Double): Boolean { val g = ground(x, y) ?: return false; line = doubleArrayOf(g[0], g[1], g[0], g[1]); return true }
    fun lineMove(x: Double, y: Double) { val l = line ?: return; ground(x, y)?.let { l[2] = it[0]; l[3] = it[1]; host.live("Mirror line ${f1(hypot(l[2] - l[0], l[3] - l[1]))} mm") } }
    fun mirrorEnd(): String {
        val l = line ?: return ""
        line = null; mirrorArm = false; host.live(null)
        val len = hypot(l[2] - l[0], l[3] - l[1])
        if (len < 2) return "Mirror · drag a longer line on the ground"
        val b = shape.target() ?: return "No body"
        val nx = (l[3] - l[1]) / len; val ny = -(l[2] - l[0]) / len  // the plane's normal (d x Z)
        val d = nx * l[0] + ny * l[1]
        val m = DoubleArray(16).also {  // reflection x - 2 (n.x - d) n
            it[0] = 1 - 2 * nx * nx; it[1] = -2 * nx * ny; it[4] = -2 * nx * ny; it[5] = 1 - 2 * ny * ny; it[10] = 1.0; it[15] = 1.0
            it[12] = 2 * d * nx; it[13] = 2 * d * ny
        }
        @Suppress("UNUSED_VARIABLE") val unused = m
        // owner 2026-12-01 (HTML mirror): a live twin, not a copy: a Mirror op on the original (its plane stays in the
        // world); every later edit of the original is mirrored; one at a time (a new line moves the plane)
        val op = SkyOp(SkyOp.MIRROR, DoubleArray(13).also {  // the op format: 13 axis numbers (point, normal, frame)
            it[0] = l[0]; it[1] = l[1]; it[3] = nx; it[4] = ny })
        val ops = b.sky.filter { it.type != SkyOp.MIRROR } + op
        host.record("Sky: Mirror")
        if (SkyCache.with(b.mesh, ops) { it.shown } == null) return "Mirror refused · ${SsNative.lastError()}"
        host.show(b.withSky(ops))
        return "Mirrored · a live twin: edit the original, the twin follows"
    }
    fun lineNow(): DoubleArray? = line
    /** Overlays (HTML polar / arr): the polar centre (ground), [n, step]; the array's count. */
    val polarCentreNow get() = polarC
    val polarNow get() = polar
    val arrayN get() = arr?.get(3)?.toInt()

    // ---- Polar array (A): a finger holds the centre on the ground, another sweeps round it (HTML polarTool) ----
    var polarArm = false
    private var polarC: DoubleArray? = null
    private var pa: Double? = null
    private var acc = 0.0
    private var polar: DoubleArray? = null  // n, step
    fun polarCentre(x: Double, y: Double): Boolean { val g = ground(x, y) ?: return false; polarC = g; acc = 0.0; pa = null; polar = null; return true }
    fun polarSweep(x: Double, y: Double) {
        val c = polarC ?: return
        val b = shape.target() ?: return
        val bb = bounds(b) ?: return
        val cp = host.project(c) ?: return
        val a = atan2(y - cp[1], x - cp[0])
        pa?.let { var d = a - it; if (d > PI) d -= 2 * PI; if (d < -PI) d += 2 * PI; acc += d }
        pa = a
        // copies spaced so they do not overlap: the body's width over its radius from the centre (HTML)
        val rad = max(3.0, hypot((bb[0] + bb[3]) / 2 - c[0], (bb[1] + bb[4]) / 2 - c[1]))
        val wdt = max(bb[3] - bb[0], bb[4] - bb[1]) * 1.25
        val step0 = max(wdt / rad, 2 * PI / 36)
        val n = max(1, min(36, 1 + floor(abs(acc) / step0 + 0.02).toInt()))
        val full = abs(acc) >= 2 * PI - 0.15
        val nf = max(2, floor(2 * PI / step0).toInt())
        val sg = if (acc >= 0) 1.0 else -1.0  // the screen's turn (clockwise = +, y down)
        polar = if (full) doubleArrayOf(nf.toDouble(), 2 * PI / nf * sg) else doubleArrayOf(n.toDouble(), step0 * sg)
        host.live("Polar ×${polar!![0].toInt()}")
    }
    fun polarEnd(): String? {
        val q = polar ?: return null
        polar = null; pa = null; host.live(null)
        val c = polarC ?: return null
        val n = q[0].toInt()
        if (n < 2) return "Polar array · sweep further round the centre"
        val b = shape.target() ?: return null
        // looking down, a clockwise turn on screen is a turn about -Z (from below, about +Z)
        val st = if (host.viewDir()[2] < 0) -q[1] else q[1]
        val add = (1 until n).mapNotNull { k -> SsMove.transform(b.mesh, turnZ(st * k, c[0], c[1])).takeIf { it != 0L }?.let { it to turnOps(b.sky, st * k) } }
        host.addBodies("Sky: Polar array", add, "Polar")
        return "Polar array ×$n · ${(abs(q[1]) * 180 / PI).roundToInt()}° apart"
    }
    fun polarStop() { polarArm = false; polarC = null; polar = null; pa = null; host.live(null) }
    fun polarHasCentre() = polarC != null

    // ---- Slice: a quick straight swipe from empty space across the body to empty space (HTML 'cut') ----
    private var lastSlice: IntArray? = null  // the two pieces of the last slice and its place along the axis (x 1000)
    /** The swipe from (sx, sy) to (x, y): where it crosses the target body's axis (0..1), or null. */
    fun sliceAt(sx: Double, sy: Double, x: Double, y: Double): Pair<Extruder.Body, Double>? {
        for (b in host.bodies().filter { !it.hidden }) {
            val pts = (0..64).mapNotNull { shape.axisScreen(b, it / 64.0) }
            if (pts.size < 65) continue
            for (i in 0 until 64) {
                val a = pts[i]; val c = pts[i + 1]
                val r0 = x - sx; val r1 = y - sy; val s0 = c[0] - a[0]; val s1 = c[1] - a[1]; val den = r0 * s1 - r1 * s0
                if (abs(den) < 1e-9) continue
                val qx = a[0] - sx; val qy = a[1] - sy
                val u = (qx * s1 - qy * s0) / den; val v = (qx * r1 - qy * r0) / den
                if (u in 0.0..1.0 && v in 0.0..1.0) return b to max(0.08, min(0.92, (i + v) / 64))
            }
        }
        return null
    }
    fun slice(b: Extruder.Body, t: Double): String {
        // the same swipe again on the two pieces takes the cut away (HTML: cut = null)
        val ls = lastSlice
        if (ls != null && (b.id == ls[0] || b.id == ls[1]) && abs(ls[2] / 1000.0 - t) < 0.07 && host.bodies().count { it.id == ls[0] || it.id == ls[1] } == 2) {
            lastSlice = null
            return host.undo().let { "Slice removed" }
        }
        val f = SsSky.frameDir(b.mesh, shape.twist.axisDir(b)) ?: return "No axis"
        val shown = SkyCache.with(b.mesh, b.sky) { it.shown } ?: b.mesh
        // the cut plane across the axis at t (in the shown body: what was seen is cut), the top piece lifted by 3 mm (HTML: 0.3 unit)
        val n = doubleArrayOf(f[3], f[4], f[5])
        val p = shape.shownAxis(b, t) ?: return "No axis"
        val d = n[0] * p[0] + n[1] * p[1] + n[2] * p[2]
        val top = SsMove.trimPlane(shown, n, d)
        val bot = SsMove.trimPlane(shown, doubleArrayOf(-n[0], -n[1], -n[2]), -d)
        if (top == 0L || bot == 0L) { if (top != 0L) SsNative.free(top); if (bot != 0L) SsNative.free(bot); return "Slice refused · ${SsNative.lastError()}" }
        val lifted = SsMove.transform(top, translate(GAP * n[0], GAP * n[1], GAP * n[2]))
        SsNative.free(top)
        if (lifted == 0L) { SsNative.free(bot); return "Slice refused" }
        val made = host.addBodies("Sky: Slice", listOf(bot to emptyList(), lifted to emptyList()), "Slice", setOf(b.id))
        if (made.size == 2) lastSlice = intArrayOf(made[0].id, made[1].id, (t * 1000).roundToInt())
        return "Sliced at ${f1(t * f[12])} mm · two bodies"
    }

    // ---- Measure (D): tap two points; on a body the shown surface, else the ground (owner decision 4) ----
    var measureArm = false
    val meas = ArrayList<DoubleArray>()
    fun measureTap(x: Double, y: Double): String? {
        val p = host.pickPoint(x, y)?.second ?: ground(x, y) ?: return null
        if (meas.size >= 2) meas.clear()
        meas.add(p)
        if (meas.size < 2) return "Measure · tap the second point"
        measureArm = false
        val a = meas[0]; val b = meas[1]
        val l = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))
        return "Distance ${f1(l)} mm"
    }

    /** Z: the target body's Sky ops all taken away (one step). */
    fun reset(): String {
        val b = shape.target() ?: return "No body"
        if (b.sky.isEmpty()) return "Nothing to reset"
        host.record("Sky: Reset")
        host.show(b.withSky(emptyList()))
        return "Reset · the body as it was before Sky · Undo takes it back"
    }

    companion object { const val GAP = 3.0 }
}

package com.solidsketchapp.app

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The scene tools (docs/SCENE-TOOLS.md, owner 2026-12-26): one session, opened from the body or face panel, driven by the
 * finger on the shape:
 *  - SMOOTH: a drag on the body = how round it gets (live), Apply / Cancel;
 *  - LINE (Field line): every stroke that starts on a body becomes a glowing line, its own body and undo step;
 *  - MOUNTAIN: on a flat rectangular ground, one stroke = the ridge's foot, the next = its skyline; Apply / Cancel;
 *  - GROOVE: every stroke on the body cuts a groove along it, or (Around) one all the way round;
 *  - OPENING: an outline drawn on the body sinks (or rises): a window, a vent, a hatch, a pad.
 *  - LINES (Surface lines): pen lines on the body: every stroke is one line; Apply makes them one thin dark body.
 * Groove, Opening and Surface lines also take the kept profiles and paths ([project]): each is projected onto the body along its plane's normal.
 * EditorActivity draws the panel and passes the touches on; two fingers, or a drag on empty space, stay the camera's.
 */
class SceneTool(val kind: Int, var body: Extruder.Body, private val host: Host) {
    interface Host {
        val cam: DoubleArray
        fun holds(b: Extruder.Body): Boolean
        /** The nearest body under the finger and the point on it. */
        fun hit(x: Double, y: Double): Pair<Extruder.Body, DoubleArray>?
        /** The same ray on [b] alone. */
        fun hitOn(b: Extruder.Body, x: Double, y: Double): DoubleArray?
        fun line(segs: FloatArray, color: Int, px: Double): EditorRenderer.Batch
        fun ui(f: () -> Unit)
        fun redraw()
        fun toast(text: String)
        fun isOpen(t: SceneTool): Boolean
        fun close()
        /** Makes a mesh on a worker; it becomes a new glowing body ([replace] null) or takes [replace]'s place, as one
         *  undo step called [label]. [then] gets the new body, or null when it was refused (the toast is shown). */
        fun commit(label: String, replace: Extruder.Body?, make: () -> Long, color: Int = MatRules.GLOW, then: (Extruder.Body?) -> Unit)
    }

    class Ink(val pts: List<DoubleArray>, val closed: Boolean, val width: Double)

    class Ridge(val foot: List<DoubleArray>, val height: DoubleArray, val width: Double)
    class Ground(val frame: DoubleArray, val n: DoubleArray, val thick: Double) {
        val u get() = SceneRules.len(frame.copyOfRange(3, 6))
        val v get() = SceneRules.len(frame.copyOfRange(6, 9))
        fun corner() = frame.copyOfRange(0, 3)
    }

    val size: Double = body.bounds.let { b -> SceneRules.len(doubleArrayOf(b[3] - b[0], b[4] - b[1], b[5] - b[2])) }

    // the panel's values
    var amount = if (kind == SMOOTH) 0.5 else 0.0
    var level = 2
    var both = false  // Project: also mirrored across the Front plane
    var radius = round2(size * 0.004)
    var threads = 2
    var spread = round2(size * 0.03)
    var arrow = false
    var arrowsAt: DoubleArray? = null  // a replayed build: where the arrows sit on the line (0..1), instead of one in the middle
    var straight = false
    var ground: Ground? = null
    var rough = 0.35
    var ridgeWidth: Double? = null  // null: from the ridge's height
    var grooveWidth = max(0.1, round2(size * 0.002))
    var around = false
    var penWidth = max(0.05, round2(size * 0.0007))
    val inks = ArrayList<Ink>()
    var depth = max(0.1, round2(size * 0.01))
    var raised = false
    var slope = 0.1  // how far the opening's wall leans in

    val ridges = ArrayList<Ridge>()
    var foot: List<DoubleArray>? = null   // the ridge's foot, waiting for its skyline
    var grab = false
    private val stroke = ArrayList<DoubleArray>()  // screen dp
    private val trace = ArrayList<DoubleArray>()   // world
    private var amount0 = 0.0
    private var downX = 0.0
    private var draw: Pair<DoubleArray, DoubleArray>? = null  // LINE: the plane drawn in: a point, its normal

    var preview: Extruder.Body? = null
        private set
    var working = false
        private set
    private var pending = false

    fun hint(): String = when (kind) {
        SMOOTH -> "Smooth ${(amount * 100).roundToInt()} % · drag right or left on the body · then Apply"
        LINE -> "Field line · draw from a body with one finger · each stroke is one line"
        GROOVE -> if (around) "Groove round the body · draw across it where the seam goes" else "Groove · draw on the body with one finger"
        LINES -> "Surface lines · draw on the body with one finger · ${inks.size} drawn · then Apply"
        OPENING -> "Opening · draw its outline on the body with one finger"
        else -> if (foot == null) "Mountain ${ridges.size + 1} · draw the foot of the ridge on the ground"
                else "Now draw its skyline above it · or pull straight up"
    }

    // ---- touches (dp) ----

    /** What the finger touches. Surface lines: the lines already on the body don't stand in the way of new ones. */
    private fun touch(x: Double, y: Double): Pair<Extruder.Body, DoubleArray>? {
        val h = host.hit(x, y)
        if (kind != LINES || h == null || h.first === body) return h
        val p = host.hitOn(body, x, y) ?: return h
        return if (Mover.len(DoubleArray(3) { p[it] - h.second[it] }) < max(8 * penWidth, 0.01 * host.cam[SsView.DIST])) body to p else h
    }

    fun touches(x: Double, y: Double) = touch(x, y)?.first === body

    /** True: the finger is this tool's; false: the camera's. */
    fun down(x: Double, y: Double): Boolean {
        grab = false
        stroke.clear(); trace.clear()
        val h = touch(x, y)
        when (kind) {
            SMOOTH -> { if (h?.first !== body) return false; amount0 = amount; downX = x }
            LINE -> {
                val p = h?.second ?: return false
                draw = p to SceneRules.drawNormal(SceneRules.sub(p, SsView.position(host.cam)))
                trace.add(p)
            }
            GROOVE, OPENING, LINES -> { if (h?.first !== body) return false; trace.add(h.second) }
            MOUNTAIN -> if (foot == null) { trace.add(groundAt(x, y) ?: return false) }
        }
        stroke.add(doubleArrayOf(x, y))
        grab = true
        return true
    }

    fun move(x: Double, y: Double) {
        if (!grab) return
        val l = stroke.last()
        if (hypot(x - l[0], y - l[1]) < 1.0) return
        when (kind) {
            SMOOTH -> { amount = (amount0 + (x - downX) / 200).coerceIn(0.0, 1.0); stroke.add(doubleArrayOf(x, y)); changed(); return }
            LINE -> { val (p, n) = draw ?: return; trace.add(SceneRules.onPlane(SsView.ray(host.cam, x, y), p, n) ?: return) }
            GROOVE, OPENING, LINES -> { val h = touch(x, y); if (h != null && h.first === body) trace.add(h.second) else if (!around) return }
            MOUNTAIN -> if (foot == null) trace.add(groundAt(x, y) ?: return)
        }
        stroke.add(doubleArrayOf(x, y))
        host.redraw()
    }

    /** A second finger: the stroke is dropped. */
    fun cancelStroke() { if (grab && kind == SMOOTH) { amount = amount0; changed() }; grab = false; stroke.clear(); trace.clear() }

    fun up() {
        if (!grab) return
        grab = false
        if (kind == SMOOTH) { stroke.clear(); host.redraw(); return }
        val s = stroke.toList(); val w = trace.toList()
        stroke.clear(); trace.clear()
        if (SceneRules.length2(s) < 12) { host.redraw(); return }  // a tap
        when (kind) {
            LINE -> lineUp(w)
            GROOVE -> grooveUp(s, w)
            LINES -> if (w.size > 1) inks.add(Ink(w, loops(s), penWidth))
            OPENING -> if (w.size > 2) {
                val b = body; val p = flat(w); val d = if (raised) -depth else depth; val k = slope
                host.commit("Opening", b, { SsMove.opening(b.mesh, p, d, k) }) { nb -> if (nb != null) body = nb }
            }
            MOUNTAIN -> if (foot == null) { foot = SceneRules.resample(w, 24) } else skyline(s)
        }
        host.redraw()
    }

    private fun lineUp(w: List<DoubleArray>) {
        if (w.size < 2) return
        val pts = if (straight) listOf(w.first(), w.last()) else w
        val flat = flat(pts); val r = radius; val k = threads; val sp = spread; val n = draw!!.second
        val arrows = arrowsAt ?: if (arrow) doubleArrayOf(0.5) else DoubleArray(0)
        host.commit("Field line", null, { SsMove.fieldLine(flat, r, k, sp, n, arrows) }) {}
    }

    private fun grooveUp(s: List<DoubleArray>, w: List<DoubleArray>) {
        val b = body; val width = grooveWidth
        val make: () -> Long
        if (around) {
            val eye = SsView.position(host.cam)
            val p1 = w.first(); val p2 = w.last()
            val pl = (if (w.size < 2) null else SceneRules.ringPlane(SceneRules.sub(p1, eye), p1, p2))
                ?: run { host.toast("Draw a longer line across the body"); return }
            make = { SsMove.ringGroove(b.mesh, pl.copyOfRange(0, 3), pl[3], width) }
        } else {
            if (w.size < 2) return
            val closed = loops(s)
            val flat = flat(w)
            make = { SsMove.groove(b.mesh, flat, closed, width) }
        }
        host.commit("Groove", b, make) { nb -> if (nb != null) body = nb }
    }

    private fun loops(s: List<DoubleArray>): Boolean {  // it comes back to where it began (a short line's ends are near each other too)
        val gap = hypot(s.last()[0] - s[0][0], s.last()[1] - s[0][1])
        return s.size > 8 && gap < 14 && SceneRules.length2(s) > max(40.0, 4 * gap)
    }

    /** Project: the drawn outlines (world points, closed or not, the direction they are projected along) onto the body. */
    fun project(lines: List<Triple<List<DoubleArray>, Boolean, DoubleArray>>, then: (Boolean) -> Unit) {
        val one = lines.map { (p, closed, n) -> SceneRules.projected(p, closed, n, size / 400) { r -> SsSketch.rayHit(body.mesh, r)?.get(1) } to closed }
        if (one.isEmpty() || one.any { it.first == null }) { host.toast("The outline does not lie over the body all the way"); then(false); return }
        val on = if (both) one.flatMap { (p, c) -> listOf(p to c, p!!.map { doubleArrayOf(it[0], -it[1], it[2]) } to c) } else one
        if (kind == LINES) { for ((p, c) in on) inks.add(Ink(p!!, c, penWidth)); host.redraw(); then(true); return }
        val b = body; val width = grooveWidth; val d = if (raised) -depth else depth; val k = slope; val cut = kind == OPENING
        if (cut && on.any { !it.second }) { host.toast("An opening needs a closed outline"); then(false); return }
        val make = {
            var h = SsNative.retain(b.mesh)
            for ((p, c) in on) if (h != 0L) {
                val f = flat(p!!); val was = h
                h = if (cut) SsMove.opening(was, f, d, k) else SsMove.groove(was, f, c, width)
                SsNative.free(was)
            }
            h
        }
        host.commit(NAMES[kind], b, make) { nb -> if (nb != null) body = nb; then(nb != null) }
    }

    // ---- Mountain ----

    /** The ground from the flat face it was opened on; null when the body is not a flat rectangular plate or block. */
    fun setGround(pl: SketchPlane): Boolean {
        val loops = pl.loopList()
        val c = (if (loops.size == 1) SceneRules.rectangle(loops[0]) else null) ?: return false
        val p = Array(4) { pl.toWorld(c[it][0], c[it][1]) }
        var u = SceneRules.sub(p[1], p[0]); var v = SceneRules.sub(p[3], p[0])
        val n = pl.normal
        if (SceneRules.dot(SceneRules.cross(u, v), n) < 0) { val t = u; u = v; v = t }
        val area = SceneRules.len(u) * SceneRules.len(v)
        val thick = kotlin.math.abs(SsNative.volume(body.mesh)) / area
        val b = body.bounds  // a plate: everything lies within its thickness under the face
        val deep = (0..2).sumOf { k -> n[k] * ((if (n[k] > 0) b[k] else b[3 + k]) - p[0][k]) }
        if (!(thick > 0) || kotlin.math.abs(-deep - thick) > 0.01 * thick + 1e-6) return false
        ground = Ground(p[0] + u + v, n, thick)
        return true
    }

    private fun groundAt(x: Double, y: Double): DoubleArray? {
        val g = ground ?: return null
        return SceneRules.onPlane(SsView.ray(host.cam, x, y), g.corner(), g.n)
    }

    private fun skyline(s: List<DoubleArray>) {
        val g = ground ?: return
        val f = foot ?: return
        val cam = host.cam
        val scr = f.map { SsView.project(cam, it) }
        val up = f.map { q -> SsView.project(cam, DoubleArray(3) { q[it] + g.n[it] * 0.05 * g.u }) }
        if (scr.any { it == null } || up.any { it == null }) { host.toast("Turn the view so the whole ridge shows"); return }
        val wide = scr.maxOf { it!![0] } - scr.minOf { it!![0] }
        val h = DoubleArray(f.size)
        if (SceneRules.isPull(s, wide)) {
            val m = f.size / 2
            val top = SceneRules.heightAt(f[m], g.n, SsView.ray(cam, s.last()[0], s.last()[1])) ?: 0.0
            for (i in h.indices) h[i] = max(0.0, top) * SceneRules.taper(i / (h.size - 1.0))
        } else for (i in h.indices) {
            val c = SceneRules.crossing(s, scr[i]!!, up[i]!!)
            h[i] = max(0.0, SceneRules.heightAt(f[i], g.n, SsView.ray(cam, c[0], c[1])) ?: 0.0)
        }
        if (h.max() < 1e-3 * g.u) { host.toast("Draw the skyline above the ridge"); return }
        ridges.add(Ridge(f, h, ridgeWidth ?: round2(h.max() * 1.6)))
        foot = null
        changed()
    }

    /** Width of the last ridge and of the next ones. */
    fun setWidth(w: Double) {
        ridgeWidth = w
        ridges.lastOrNull()?.let { r -> ridges[ridges.size - 1] = Ridge(r.foot, r.height, w) }
        changed()
    }
    fun dropRidge() { if (foot != null) { foot = null; host.redraw() } else if (ridges.isNotEmpty()) { ridges.removeAt(ridges.size - 1); changed() } }

    // ---- live result (SMOOTH, MOUNTAIN) ----

    private fun maker(): (() -> Long)? {
        val m = body.mesh
        if (kind == SMOOTH) { val a = amount; val l = level; return if (a <= 0) null else ({ SsMove.smooth(m, a, l) }) }
        val g = ground ?: return null
        if (ridges.isEmpty()) return null
        val pts = flat(ridges.flatMap { r -> r.foot.mapIndexed { i, q -> DoubleArray(3) { q[it] + g.n[it] * r.height[i] } } })
        val counts = IntArray(ridges.size) { ridges[it].foot.size }
        val slope = DoubleArray(ridges.size) { ridges[it].width }
        val cells = CELLS / max(g.u, g.v)
        val nu = (g.u * cells).roundToInt().coerceAtLeast(4); val nv = (g.v * cells).roundToInt().coerceAtLeast(4)
        val ro = rough
        return { SsMove.terrain(g.frame, nu, nv, g.thick, pts, counts, slope, ro, 7) }
    }

    /** After every change: the result made on a worker, the newest values taken up when it is done. */
    fun changed() {
        if (!host.holds(body)) { host.close(); return }
        val make = maker()
        if (make == null) { show(null); host.redraw(); return }
        if (working) { pending = true; host.redraw(); return }
        working = true
        val src = body
        val held = SsNative.retain(src.mesh)
        Thread {
            val h = make()
            val b = if (h != 0L) Extruder.Body(src.id, src.name, src.color, h) else null
            SsNative.free(held)
            host.ui {
                working = false
                if (!host.isOpen(this)) { b?.let { SsNative.free(it.mesh) }; return@ui }
                show(b)
                if (pending) { pending = false; changed() } else host.redraw()
            }
        }.start()
        host.redraw()
    }

    private fun show(p: Extruder.Body?) {
        val old = preview
        preview = p
        if (old != null && old !== p) SsNative.free(old.mesh)
    }

    /** The session is over: its preview goes. */
    fun drop() = show(null)

    fun apply() {
        if (kind == LINES) {
            if (inks.isEmpty()) { host.toast("Nothing applied · draw on the body"); return }
            val b = body; val f = flat(inks.flatMap { it.pts })
            val counts = IntArray(inks.size) { if (inks[it].closed) -inks[it].pts.size else inks[it].pts.size }
            val w = DoubleArray(inks.size) { inks[it].width }
            host.close()
            host.commit(NAMES[kind], null, { SsMove.surfaceLines(b.mesh, f, counts, w) }, INK) {}
            return
        }
        val make = maker() ?: run { host.toast(if (kind == SMOOTH) "Nothing applied · drag on the body" else "Nothing applied · draw a ridge and its skyline"); return }
        val b = body
        if (!host.holds(b)) { host.close(); return }
        host.close()
        host.commit(NAMES[kind], b, make) {}
    }

    /** The strokes and ridge lines over the scene. */
    fun batches(): List<EditorRenderer.Batch> {
        val out = ArrayList<EditorRenderer.Batch>()
        fun add(p: List<DoubleArray>, color: Int, px: Double) { if (p.size > 1) out.add(host.line(segs(p), color, px)) }
        foot?.let { add(it, ACCENT, 4.0) }
        for (i in inks) add(if (i.closed) i.pts + listOf(i.pts[0]) else i.pts, INK, 2.0)
        if (grab && kind != SMOOTH) {
            if (trace.isNotEmpty()) add(trace, if (kind == LINE) MatRules.GLOW else ACCENT, 4.0)
            else if (kind == MOUNTAIN) foot?.let { f ->  // the skyline, in the upright plane of the ridge's middle
                val p = f[f.size / 2]; val n = SceneRules.drawNormal(SceneRules.sub(p, SsView.position(host.cam)))
                add(stroke.mapNotNull { SceneRules.onPlane(SsView.ray(host.cam, it[0], it[1]), p, n) }, ACCENT, 4.0)
            }
        }
        return out
    }

    private fun segs(p: List<DoubleArray>) = FloatArray((p.size - 1) * 6) { i -> p[i / 6 + (i % 6) / 3][i % 3].toFloat() }
    private fun flat(p: List<DoubleArray>) = DoubleArray(p.size * 3) { p[it / 3][it % 3] }

    companion object {
        const val SMOOTH = 0
        const val LINE = 1
        const val MOUNTAIN = 2
        const val GROOVE = 3
        const val OPENING = 4
        const val LINES = 5
        const val INK = 0x1f2328
        val NAMES = listOf("Smooth", "Field line", "Mountain", "Groove", "Opening", "Surface lines")
        const val CELLS = 110.0  // the longer side of the ground in cells
        const val ACCENT = 0xe8590c
        fun round2(v: Double) = Math.round(v * 100) / 100.0
    }
}

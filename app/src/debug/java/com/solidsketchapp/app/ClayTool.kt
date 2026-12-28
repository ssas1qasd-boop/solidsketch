package com.solidsketchapp.app

import android.opengl.GLES30
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** The control cage a body was shaped with: kept with the body (Undo, Save, Open), so Clay carries on where it was. */
class Clay(val cage: DoubleArray, val level: Int) {
    /** The cage carried by a rigid move of its body. */
    fun moved(m: DoubleArray): Clay {
        val c = cage.copyOf()
        for (p in 0 until c[0].toInt()) ClayRules.apply(m, cage.copyOfRange(3 + 3 * p, 6 + 3 * p)).copyInto(c, 3 + 3 * p)
        return Clay(c, level)
    }

    companion object {
        /** In the .ss body entry: "clay": {"v": 1, "level": n, "cage": [...]}; other apps keep the field and open the mesh. */
        fun extra(extra: String?, b: Extruder.Body): String? {
            val c = b.clay
            if (c == null && extra?.contains("\"clay\"") != true) return extra
            val o = if (extra != null) JSONObject(extra) else JSONObject()
            if (c == null) o.remove("clay") else o.put("clay", JSONObject().put("v", 1).put("level", c.level).put("cage", JSONArray().apply { for (x in c.cage) put(x) }))
            return if (o.length() == 0) null else o.toString()
        }

        /** The cage of an opened body; dropped when the body is no longer the one it makes (changed by another app). */
        fun read(extra: String?, b: Extruder.Body): Extruder.Body {
            val o = extra?.takeIf { it.contains("\"clay\"") }?.let { runCatching { JSONObject(it).optJSONObject("clay") }.getOrNull() } ?: return b
            val a = o.optJSONArray("cage")
            if (o.optInt("v", 0) != 1 || a == null) return b
            val c = Clay(DoubleArray(a.length()) { a.optDouble(it) }, o.optInt("level", 0))
            val m = SsClay.mesh(c.cage, c.level)
            if (m == 0L) return b
            val v = SsNative.volume(m); val w = SsNative.volume(b.mesh)
            SsNative.free(m)
            return if (abs(v - w) <= 1e-6 * abs(w)) b.withClay(c) else b
        }
    }
}

/**
 * Clay (docs/CLAY.md, owner 2026-12-27): a body shaped by the points, edges and faces of a control cage, as 3ds Max's
 * Editable Poly with TurboSmooth. EditorActivity draws the panel and passes the touches on.
 */
class ClayTool(val body: Extruder.Body, start: Clay, val startShape: Int, private val host: Host) {
    interface Host {
        val cam: DoubleArray
        fun ui(f: () -> Unit)
        fun redraw()
        fun toast(text: String)
        fun isOpen(t: ClayTool): Boolean
        fun line(segs: FloatArray, color: Int, px: Double): EditorRenderer.Batch
        /** Can the point be seen (no body in front of it)? */
        fun seen(p: DoubleArray): Boolean
        /** One undo step: the preview takes the body's place, with its cage. */
        fun apply(t: ClayTool, made: Extruder.Body, clay: Clay)
    }
    private class State(cage: ClayRules.Cage, val level: Int, val mode: Int, val sel: Set<Int>) {
        private val data = cage.data; private var built: ClayRules.Cage? = cage
        val cage get() = built ?: ClayRules.Cage(data).also { built = it }
        /** Only the numbers are kept, not the built cage: 200 cages of 2000 points filled the memory (600 MB). */
        fun slim() = also { built = null }
    }

    var cage = ClayRules.Cage(start.cage)
        private set
    var level = start.level
        private set
    var shape = startShape          // which starting cage: KEPT, OWN, BOX, BALL
    var mode = ClayRules.POINTS
        private set
    val sel = LinkedHashSet<Int>()
    var soft = 0.0
    var farSide = false
    var frame = false
    var axis = 1                    // both sides: mirrored across Y
    var both: Boolean
    var mid = DoubleArray(3)
    var uniform = true
    var scalePct = 100.0
    val axisPct = doubleArrayOf(100.0, 100.0, 100.0)
    var rect: DoubleArray? = null
    val mover = Mover(host.cam)
    private var grabbed: Mover.Handle? = null
    private var from: ClayRules.Cage? = null    // the cage as it was when a drag began
    private val past = ArrayList<State>()
    private var lastKey = ""
    private var twin: IntArray? = null
    private var weight: DoubleArray? = null
    private var weightKey = ""
    /** Connect and Bevel while their numbers change (3ds Max's own little window): always worked out again from [base]. */
    private class Live(val connect: Boolean, val base: State, val v: DoubleArray)
    private var live: Live? = null
    val liveConnect get() = live?.connect == true
    val liveBevel get() = live?.connect == false
    val liveValues get() = live?.v ?: DoubleArray(3)
    var bare = false                // the smooth body alone, the cage hidden (3ds Max: Show end result)

    var preview: Extruder.Body? = null
        private set
    var working = false
        private set
    private var pending = false
    val changed get() = past.isNotEmpty()
    val canUndo get() = past.isNotEmpty()

    /** The middle the two sides are mirrored across: the cage's own middle now. */
    private fun middle() { val b = cage.bounds; mid = DoubleArray(3) { ((b[it] + b[3 + it]) / 2).let { m -> if (abs(m) < 1e-6 * cage.size) 0.0 else m } } }

    init {
        middle()
        both = ClayRules.twins(cage, axis, mid[axis]).all { it >= 0 }
    }

    /** Both sides on across axis [a]; the same axis again: off. */
    fun setBoth(a: Int) {
        if (both && axis == a) both = false
        else { axis = a; both = true; middle(); if (ClayRules.twins(cage, a, mid[a]).any { it < 0 }) host.toast("The cage is not the same on both sides · only the points that match move together") }
        twin = null
        host.redraw()
    }

    fun hint() = ClayRules.hint(mode, sel.size, frame)
    fun picked(): Set<Int> = ClayRules.pointsOf(cage, mode, sel)
    private fun twins() = if (!both) null else twin ?: ClayRules.twins(cage, axis, mid[axis]).also { twin = it }
    fun weights(): DoubleArray {
        val k = "$mode/$soft/$farSide/${sel.hashCode()}/${sel.size}"
        return weight?.takeIf { weightKey == k } ?: ClayRules.weights(cage, picked(), soft, farSide).also { weight = it; weightKey = k }
    }

    // ---- changes ----

    /** Undo inside the session: remembered before a change; a slider's many small ones ([key]) are one. */
    private fun remember(key: String = "") {
        if (live != null) endLive(true)
        if (key.isNotEmpty() && key == lastKey) return
        lastKey = key
        past.add(State(cage, level, mode, sel.toSet()).slim())
        if (past.size > 200) past.removeAt(0)
    }

    private fun set(c: ClayRules.Cage) { cage = c; twin = null; weight = null; make() }

    fun undo(): Boolean {
        if (live != null) { endLive(false); return true }
        val s = past.removeLastOrNull() ?: return false
        cage = s.cage; level = s.level; mode = s.mode; sel.clear(); sel.addAll(s.sel)
        lastKey = ""; twin = null; weight = null; resetScale()
        make()
        return true
    }

    private fun resetScale() { scalePct = 100.0; axisPct.fill(100.0) }

    /** The body the cage stands for, on a worker; changes meanwhile are taken up when it is done. */
    private fun make() {
        host.redraw()
        if (working) { pending = true; return }
        working = true
        val c = cage.data; val l = level
        Thread {
            val m = SsClay.mesh(c, l)
            val why = if (m == 0L) SsClay.error() else ""
            val nb = if (m == 0L) null else Extruder.Body(body.id, body.name, body.color, m)
            host.ui {
                working = false
                if (!host.isOpen(this)) { nb?.let { SsNative.free(it.mesh) }; return@ui }
                if (nb != null) { preview?.let { SsNative.free(it.mesh) }; preview = nb } else host.toast(why)
                if (pending) { pending = false; make() } else host.redraw()
            }
        }.start()
    }

    fun drop() { preview?.let { SsNative.free(it.mesh) }; preview = null }

    fun apply() {
        if (live != null) endLive(true)
        if (working || pending) { host.toast("Still working · wait a moment"); return }
        val p = preview
        if (p == null || !changed) { host.toast("Nothing changed yet · pick points and move them"); return }
        host.apply(this, p, Clay(cage.data, level))
    }

    /** Another cage to start from (before anything was shaped, or as one more undoable change). */
    fun restart(c: DoubleArray, l: Int, kind: Int) {
        remember(); sel.clear(); shape = kind; level = l
        both = false; set(ClayRules.Cage(c)); middle(); both = ClayRules.twins(cage, axis, mid[axis]).all { it >= 0 }
    }

    fun smooth(l: Int) { if (l == level) return; if (live == null) remember("level"); level = l; make() }

    fun mode(m: Int) { val s = ClayRules.convert(cage, mode, sel, m); mode = m; pick(s) }
    fun pick(s: Collection<Int>) { val t = s.toList(); glideFrom = null; sel.clear(); sel.addAll(t); lastKey = ""; resetScale(); host.redraw() }
    fun all() = pick((0 until count()).toList())
    fun count() = when (mode) { ClayRules.POINTS -> cage.nv; ClayRules.EDGES -> cage.edges.size; else -> cage.nf }
    fun loops() = pick(sel.flatMapTo(LinkedHashSet()) { ClayRules.loop(cage, it) })
    fun rings() = pick(sel.flatMapTo(LinkedHashSet()) { ClayRules.ring(cage, it) })
    fun grow() = pick(ClayRules.grow(cage, mode, sel))

    private fun move(base: ClayRules.Cage, w: DoubleArray, t: IntArray?, f: (DoubleArray) -> DoubleArray) =
        base.withPoints(ClayRules.moved(base, w, t, axis, mid[axis], f))

    fun moveBy(d: DoubleArray, key: String = "") { if (sel.isEmpty()) return; val w = weights(); val t = twins(); remember(key); set(move(cage, w, t) { p -> DoubleArray(3) { p[it] + d[it] } }) }
    fun turn(a: Int, deg: Double) {
        if (sel.isEmpty()) return
        val m = SsMove.rotation(DoubleArray(3).also { it[a] = 1.0 }, deg, ClayRules.centre(cage, picked()))
        val w = weights(); val t = twins(); remember(); set(move(cage, w, t) { ClayRules.apply(m, it) })
    }
    fun scaleBy(k: DoubleArray, key: String = "") { if (sel.isEmpty()) return; val c = ClayRules.centre(cage, picked()); val w = weights(); val t = twins(); remember(key); set(move(cage, w, t, ClayRules.scaling(c, k))) }
    /** The picked points' middle put at [v] on axis [a]. */
    fun placeAt(a: Int, v: Double) = moveBy(DoubleArray(3).also { it[a] = v - ClayRules.centre(cage, picked())[a] })
    fun span(a: Int): Double = cage.boundsOf(picked()).let { it[3 + a] - it[a] }
    /** The picked points stretched to [v] mm along axis [a]. */
    fun sizeTo(a: Int, v: Double): Boolean { val s = span(a); if (s < 1e-9 || v < 0) return false; scaleBy(DoubleArray(3) { if (it == a) v / s else 1.0 }); return true }

    /** The cage's own edits (sscore): extrude, inset, ring, divide, crease; both sides at once. False: refused (toast). */
    fun edit(op: Int, v: Double): Boolean {
        val t = twins()
        val s = (if (t != null) ClayRules.withTwins(cage, mode, sel, t) else sel).toList()
        fun run(c: DoubleArray, ids: IntArray) = SsClay.edit(c, op, ids, v) ?: run { host.toast(SsClay.error()); null }
        val out: DoubleArray
        when (op) {
            SsClay.RING -> {
                if (mode != ClayRules.EDGES || sel.size != 1) { host.toast("Pick one edge first"); return false }
                val e = cage.edges[sel.first()]
                val done = ClayRules.ring(cage, sel.first())
                var c = run(cage.data, intArrayOf(e[0], e[1])) ?: return false
                if (t != null) {  // the other side too, unless the ring went round it already
                    val a = t[e[0]]; val b = t[e[1]]
                    val i = if (a >= 0 && b >= 0) cage.edge(a, b) else null
                    if (i != null && i !in done) c = run(c, intArrayOf(a, b)) ?: return false
                }
                val was = cage.nv
                remember(); set(ClayRules.Cage(c))
                // the new ring is picked, ready to be moved
                pick(cage.edges.indices.filter { k -> cage.edges[k].all { it >= was } })
                return true
            }
            SsClay.CREASE -> {
                if (mode != ClayRules.EDGES || s.isEmpty()) { host.toast("Pick edges first"); return false }
                out = run(cage.data, s.flatMap { cage.edges[it].asList() }.toIntArray()) ?: return false
            }
            SsClay.DIVIDE -> {
                val some = (if (mode == ClayRules.FACES) s else emptyList()).toIntArray()
                val keep = some.isEmpty() && level > 0  // a smoothed body stays as it is and is smoothed once less
                out = SsClay.edit(cage.data, op, some, if (keep) 1.0 else 0.0) ?: run { host.toast(SsClay.error()); return false }
                remember(); if (keep) level--
                set(ClayRules.Cage(out)); pick(emptyList())
                return true
            }
            else -> {
                if (mode != ClayRules.FACES || s.isEmpty()) { host.toast("Pick faces first"); return false }
                out = run(cage.data, s.toIntArray()) ?: return false
            }
        }
        val keep = if (op == SsClay.BRIDGE) emptyList() else sel.toList()  // Extrude and Inset keep the picked faces' numbers
        remember(); set(ClayRules.Cage(out))
        if (op != SsClay.CREASE) pick(keep)
        return true
    }

    // ---- Connect and Bevel, seen while their numbers change ----

    /** Connect: v = rings, pinch %, slide % across the picked edges; Bevel: v = height, outline of the picked faces. */
    fun startLive(connect: Boolean, v: DoubleArray): Boolean {
        if (live != null) endLive(true)
        if (sel.isEmpty() || mode != (if (connect) ClayRules.EDGES else ClayRules.FACES)) { host.toast(if (connect) "Pick edges first" else "Pick faces first"); return false }
        live = Live(connect, State(cage, level, mode, sel.toSet()), DoubleArray(3))
        if (tune(v)) return true
        live = null
        return false
    }

    /** Other numbers for it; refused ones leave it as it was. */
    fun tune(v: DoubleArray): Boolean {
        val l = live ?: return false
        val r = (if (l.connect) connected(l.base, v[0].toInt().coerceIn(1, 12), v[1], v[2]) else beveled(l.base, v[0], v[1])) ?: return false
        v.copyInto(l.v)
        sel.clear(); set(r.first); pick(r.second)  // the old picks may not be there any more
        return true
    }

    /** OK (one step for Undo) or back to how it was. */
    fun endLive(keep: Boolean) {
        val l = live ?: return
        live = null
        if (keep) { past.add(l.base.slim()); if (past.size > 200) past.removeAt(0); lastKey = "" }
        else { sel.clear(); set(l.base.cage); pick(l.base.sel) }
        host.redraw()
    }

    private fun twinsOf(c: ClayRules.Cage) = if (both) ClayRules.twins(c, axis, mid[axis]) else null

    private fun connected(b: State, n: Int, pinch: Double, slide: Double): Pair<ClayRules.Cage, List<Int>>? {
        val c = b.cage; val t = twinsOf(c)
        val ends = ArrayList<IntArray>()
        val done = HashSet<Int>()
        for (e in b.sel) {
            val q = c.edges[e]
            for (r in listOfNotNull(q, t?.let { intArrayOf(it[q[0]], it[q[1]]) }?.takeIf { it[0] >= 0 && it[1] >= 0 })) {
                val i = c.edge(r[0], r[1]) ?: continue
                if (i !in done) { done.addAll(ClayRules.ring(c, i)); ends.add(r) }
            }
        }
        var d = c.data
        val made = ArrayList<IntRange>()  // the points of each new ring
        for (r in ends) {
            var from = r[0]; var was = 0.0
            for (x in ClayRules.rungs(n, pinch, slide)) {
                val nv = d[0].toInt()
                d = SsClay.edit(d, SsClay.RING, intArrayOf(from, r[1]), (x - was) / (1 - was)) ?: run { host.toast(SsClay.error()); return null }
                made.add(nv until d[0].toInt()); from = nv; was = x
            }
        }
        val o = ClayRules.Cage(d)
        return o to o.edges.indices.filter { k -> made.any { o.edges[k][0] in it && o.edges[k][1] in it } }
    }

    private fun beveled(b: State, height: Double, outline: Double): Pair<ClayRules.Cage, List<Int>>? {
        val t = twinsOf(b.cage)
        val s = (if (t != null) ClayRules.withTwins(b.cage, b.mode, b.sel, t) else b.sel).toIntArray()
        val up = SsClay.edit(b.cage.data, SsClay.EXTRUDE, s, height)
        val o = up?.let { if (outline == 0.0) it else SsClay.edit(it, SsClay.OUTLINE, s, outline) } ?: run { host.toast(SsClay.error()); return null }
        return ClayRules.Cage(o) to b.sel.toList()  // Extrude keeps the picked faces' numbers
    }

    /** Relax: the picked points' lines even out along the surface (all points when none is picked). */
    fun relax(times: Int = 4) {
        val t = twins()
        val s = picked().ifEmpty { (0 until cage.nv).toSet() }
        remember()
        set(cage.withPoints(SnapRules.relax(cage, if (t != null) ClayRules.withTwins(cage, ClayRules.POINTS, s, t) else s, times)))
    }

    /** Snap: the picked points moved in the drawing's plane until the smooth body passes through the drawing's nearest
     *  line, at most [reach] mm away; a point with no line near stays. On a worker; then says how it went. */
    fun snap(u: Underlay, reach: Double, then: (Boolean, String) -> Unit = { ok, s -> host.toast(s) }) {
        val ids = picked().toList()
        if (ids.isEmpty()) return then(false, "Pick the points to pull onto the drawing first")
        if (working) return then(false, "Still working · wait a moment")
        working = true
        val c = cage; val l = level; val t = twins(); val a = axis; val m = mid[axis]
        Thread {
            var why = ""
            var out: DoubleArray? = null
            var hit = 0; var far = 0.0
            try {
                val ink = u.pic.ink()
                val b = SsView.planeBasis(u.plane)
                val at = SsClay.onSurface(c.data, l) ?: error(SsClay.error())
                val to = LinkedHashMap<Int, DoubleArray>()
                for (i in ids) {
                    val p = DoubleArray(3) { at[3 * i + it] }
                    val x = DoubleArray(3) { p[it] - b[it] }
                    val q = SnapRules.target(ink, u.size, u.du, u.dv, SceneRules.dot(x, b.copyOfRange(3, 6)), SceneRules.dot(x, b.copyOfRange(6, 9)), reach) ?: continue
                    val w = SceneRules.dot(x, b.copyOfRange(9, 12))
                    // the way along the view stays free: a drawing says nothing about it
                    val g = DoubleArray(3) { d -> if (abs(b[9 + d]) > 0.5) Double.NaN else b[d] + b[3 + d] * q[0] + b[6 + d] * q[1] + b[9 + d] * w }
                    hit++
                    far = max(far, hypot(q[0] - SceneRules.dot(x, b.copyOfRange(3, 6)), q[1] - SceneRules.dot(x, b.copyOfRange(6, 9))))
                    to[i] = g
                    val k = t?.get(i) ?: -1
                    if (k == i) g[a] = m else if (k >= 0 && k !in ids) to[k] = DoubleArray(3) { d -> if (d == a) 2 * m - g[d] else g[d] }
                }
                if (to.isEmpty()) why = "No line of the drawing within ${ClayRules.num(reach)} mm of the picked points"
                else out = SsClay.fit(c.data, l, to.keys.toIntArray(), to.values.flatMap { it.asList() }.toDoubleArray()) ?: error(SsClay.error())
            } catch (e: Exception) { why = e.message ?: "$e" }
            host.ui {
                working = false
                if (!host.isOpen(this)) return@ui
                val o = out
                if (o == null) return@ui then(false, why)
                val s = sel.toList()
                remember(); set(ClayRules.Cage(o)); pick(s)
                then(true, "$hit of ${ids.size} points on the drawing · moved by up to ${ClayRules.num(far)} mm")
            }
        }.start()
    }

    // ---- touches (dp) ----

    fun target(): Mover.Target? {
        val p = picked()
        if (p.isEmpty()) return null
        val d = cage.size
        return Mover.Target(null, ClayRules.centre(cage, p), arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0)), d / 2, d, false)
    }

    /** True: the finger is on the gizmo, or draws a frame. */
    fun down(x: Double, y: Double): Boolean {
        grabbed = target()?.let { mover.hit(mover.live(it), x, y) }
        if (grabbed == null && frame) rect = doubleArrayOf(x, y, x, y)
        return grabbed != null || rect != null
    }
    val busy get() = grabbed != null || rect != null

    fun move(x: Double, y: Double, x0: Double, y0: Double) {
        rect?.let { it[2] = x; it[3] = y; host.redraw(); return }
        val h = grabbed ?: return
        if (mover.session == null) {
            if (hypot(x - x0, y - y0) <= 3.0) return
            val s = Mover.Session(target() ?: return, emptyList(), h.mode, h.k, h.pair, false)
            weights(); twins()
            remember()
            from = cage
            mover.session = s
            mover.perMm = arrowSteps(1 / SsView.worldPerPx(host.cam, s.target.center))
            mover.begin(s, x0, y0)
        }
        val s = mover.session ?: return
        mover.drag(s, x, y, emptyList())
        val m = mover.matrix(s)
        val w = weights(); val t = twins()
        cage = move(from!!, w, t) { ClayRules.apply(m, it) }
        make()
        twin = t; weight = w  // the same points are twins, and follow, for the whole drag
    }

    /** A second finger: the drag ends where it is; a frame is dropped. */
    fun cancel() { rect = null; endDrag() }
    private fun endDrag() { grabbed = null; if (mover.session != null) { mover.session = null; from = null; twin = null; weight = null } }

    fun up(x0: Double, y0: Double) {
        val r = rect
        if (r != null) {
            rect = null
            if (hypot(r[2] - r[0], r[3] - r[1]) > 6) pick(sel + inFrame(r)) else tap(r[0], r[1])
            host.redraw()
            return
        }
        val moved = mover.session != null
        endDrag()
        if (!moved) tap(x0, y0) else host.redraw()
    }

    /** The arrow's steps in a mm for a view of [dpPerMm]: 0.1 mm, 0.05 from 10 dp a mm on, 0.01 from 20 dp on (a step no finger could tell is never offered). */
    fun arrowSteps(dpPerMm: Double) = if (dpPerMm >= 20) 100.0 else if (dpPerMm >= 10) 20.0 else 10.0
    /** A filmed build by touch: where the point in hand has to go (a pink ring). */
    var goal: DoubleArray? = null

    private var glideFrom: DoubleArray? = null  // the points before the last glide, until something else is picked

    /** Seen from far the points would run into one white mass: they shrink with the cage's edges on the screen. */
    private fun dotFit(): Float {
        val n = cage.edges.size; if (n == 0) return 1f
        val l = (0 until n step max(1, n / 150)).mapNotNull { i ->
            val e = cage.edges[i]; val p = SsView.project(host.cam, cage.at(e[0])); val q = SsView.project(host.cam, cage.at(e[1]))
            if (p == null || q == null) null else hypot(p[0] - q[0], p[1] - q[1]) }.sorted()
        return if (l.isEmpty()) 1f else (l[l.size / 2] / 22).coerceIn(0.3, 1.0).toFloat()
    }

    internal fun screen(): DoubleArray {
        val s = DoubleArray(2 * cage.nv)
        for (p in 0 until cage.nv) { val q = SsView.project(host.cam, cage.at(p)); s[2 * p] = q?.get(0) ?: Double.NaN; s[2 * p + 1] = q?.get(1) ?: Double.NaN }
        return s
    }

    /** What lies whole inside the frame, near and far side alike (3ds Max: Window selection). */
    private fun inFrame(r: DoubleArray): List<Int> {
        val p = LatticeRules.inRect(screen(), r[0], r[1], r[2], r[3]).toSet()
        return when (mode) {
            ClayRules.POINTS -> p.toList()
            ClayRules.EDGES -> cage.edges.indices.filter { i -> cage.edges[i].all { it in p } }
            else -> cage.faces.indices.filter { i -> cage.faces[i].all { it in p } }
        }
    }

    private fun facing(n: DoubleArray, p: DoubleArray, eye: DoubleArray) = SceneRules.dot(n, SceneRules.sub(eye, p)) > 0

    /** A tap: the nearest point (24 dp), edge (16 dp) or face under the finger is picked or unpicked, one that can be
     *  seen before one behind; a tap on nothing unpicks all. */
    fun tap(x: Double, y: Double) { val best = under(x, y); if (best < 0) pick(emptyList()) else pick(if (best in sel) sel - best else sel + best) }

    internal fun canSee(p: Int) = host.seen(cage.at(p))

    /** What a tap at (x, y) dp would take; -1: nothing. */
    fun under(x: Double, y: Double, s: DoubleArray = screen()): Int {
        var best = -1; var bd = Double.MAX_VALUE
        fun offer(i: Int, d: Double, p: DoubleArray, tol: Double) {
            if (d.isNaN() || d > tol) return
            val k = d + if (host.seen(p)) 0.0 else tol
            if (k < bd) { bd = k; best = i }
        }
        when (mode) {
            ClayRules.POINTS -> for (p in 0 until cage.nv) offer(p, hypot(s[2 * p] - x, s[2 * p + 1] - y), cage.at(p), 24.0)
            ClayRules.EDGES -> for ((i, e) in cage.edges.withIndex())
                offer(i, ClayRules.lineDistance(x, y, s[2 * e[0]], s[2 * e[0] + 1], s[2 * e[1]], s[2 * e[1] + 1]), DoubleArray(3) { (cage.x(e[0], it) + cage.x(e[1], it)) / 2 }, 16.0)
            else -> {
                val ray = SsView.ray(host.cam, x, y); val eye = SsView.position(host.cam)
                for ((i, f) in cage.faces.withIndex()) {
                    val c = DoubleArray(3) { d -> f.sumOf { cage.x(it, d) } / f.size }
                    if (!facing(cage.faceNormals[i], c, eye)) continue
                    if (!ClayRules.inside(x, y, DoubleArray(2 * f.size) { s[2 * f[it / 2] + it % 2] })) continue
                    val d = SceneRules.dot(SceneRules.sub(c, ray.copyOf(3)), ray.copyOfRange(3, 6))
                    if (d < bd) { bd = d; best = i }
                }
            }
        }
        return best
    }

    // ---- drawing ----

    fun batches(): List<EditorRenderer.Batch> {
        val out = ArrayList<EditorRenderer.Batch>()
        val c = cage
        fun seg(ids: Collection<Int>) = FloatArray(6 * ids.size).also { v -> for ((n, i) in ids.withIndex()) for (e in 0..1) for (d in 0..2) v[6 * n + 3 * e + d] = c.x(c.edges[i][e], d).toFloat() }
        fun pts(ids: List<Int>) = FloatArray(3 * ids.size) { c.x(ids[it / 3], it % 3).toFloat() }
        val fit = dotFit()
        fun disc(ids: List<Int>, color: Int, size: Float) {  // with a dark rim: clear on the body and on the drawing's lines
            out.add(EditorRenderer.Batch(GLES30.GL_POINTS, RIM, pts(ids), size = (size + 3.5f) * fit, round = true))
            out.add(EditorRenderer.Batch(GLES30.GL_POINTS, color, pts(ids), size = size * fit, round = true))
        }
        val eye = SsView.position(host.cam)
        val near = BooleanArray(c.nv) { facing(c.pointNormals[it], c.at(it), eye) }
        val (front, back) = c.edges.indices.partition { near[c.edges[it][0]] || near[c.edges[it][1]] }
        out.add(EditorRenderer.Batch(GLES30.GL_LINES, CAGE, seg(back), alpha = 0.25f))
        out.add(host.line(seg(front), RIM, 1.6))  // dark: orange all but vanished on a coloured body
        val sharp = c.creases.keys
        if (sharp.isNotEmpty()) out.add(host.line(seg(sharp), CREASED, 2.0))
        val on = picked()
        if (mode == ClayRules.EDGES && sel.isNotEmpty()) out.add(host.line(seg(sel), PICKED, 4.0))
        if (mode == ClayRules.FACES && sel.isNotEmpty()) {
            val v = ArrayList<Float>()
            for (i in sel) { val f = c.faces[i]; for (k in 1 until f.size - 1) for (p in intArrayOf(f[0], f[k], f[k + 1])) for (d in 0..2) v.add(c.x(p, d).toFloat()) }
            out.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, PICKED, v.toFloatArray(), alpha = 0.35f))
        }
        if (mode == ClayRules.POINTS) {
            val rest = (0 until c.nv).filter { it !in on }
            out.add(EditorRenderer.Batch(GLES30.GL_POINTS, CAGE, pts(rest.filter { !near[it] }), alpha = 0.3f, size = 7f))
            disc(rest.filter { near[it] }, POINT, 9f)
        }
        if (soft > 0 && on.isNotEmpty()) {  // soft selection's own colours, as 3ds Max: orange close, yellow, green, blue far
            val w = weights()
            for ((k, col) in SOFT.withIndex()) {
                val ids = (0 until c.nv).filter { it !in on && w[it] > 0 && (w[it] * 4).toInt().coerceAtMost(3) == 3 - k }
                if (ids.isNotEmpty()) disc(ids, col, 10f)
            }
        }
        if (mode == ClayRules.POINTS && on.isNotEmpty()) disc(on.toList(), PICKED_POINT, 13f)
        goal?.let { g -> val v = FloatArray(3) { g[it].toFloat() }
            out.add(EditorRenderer.Batch(GLES30.GL_POINTS, RIM, v, size = 10.5f, round = true)); out.add(EditorRenderer.Batch(GLES30.GL_POINTS, GOAL, v, size = 8f, round = true)) }
        glideFrom?.let { a ->  // where the gliding points were: a red spot and a red line from it to the point
            val ids = on.filter { hypot(hypot(c.x(it, 0) - a[3 * it], c.x(it, 1) - a[3 * it + 1]), c.x(it, 2) - a[3 * it + 2]) > 1e-3 }
            if (ids.isNotEmpty()) {
                out.add(host.line(FloatArray(6 * ids.size) { q -> val i = ids[q / 6]; (if (q % 6 < 3) a[3 * i + q % 3] else c.x(i, q % 3)).toFloat() }, FROM, 2.5))
                out.add(EditorRenderer.Batch(GLES30.GL_POINTS, FROM, FloatArray(3 * ids.size) { q -> a[3 * ids[q / 3] + q % 3].toFloat() }, size = 6f * fit, round = true))
            }
        }
        if (bare) out.clear()
        target()?.let { out.addAll(mover.batches(mover.live(it))) }
        return out.filter { it.verts.isNotEmpty() }
    }

    // ---- a recorded build (docs/CLAY.md, "Replaying"): each word does what the panel's buttons do ----

    private fun placed(v: List<List<String>>): DoubleArray {  // the cage's points with those of [v] (point, x, y, z) and their twins at their places
        val p = cage.points(); val t = twins()
        for (q in v) { val i = q[0].toInt(); for (d in 0..2) p[3 * i + d] = q[1 + d].toDouble(); val m = t?.get(i) ?: -1; if (m >= 0 && m != i) for (d in 0..2) p[3 * m + d] = if (d == axis) 2 * mid[axis] - q[1 + d].toDouble() else q[1 + d].toDouble() }
        return p
    }

    /** "put" for a filmed build (docs/CLAY.md): the points are seen going to their places in [ms]; one undo step, the same numbers at the end. */
    fun glide(v: List<List<String>>, ms: Long, post: (() -> Unit) -> Unit, done: () -> Unit) {
        val a = cage.points(); val b = placed(v); val t0 = android.os.SystemClock.uptimeMillis()
        remember(); mode = ClayRules.POINTS; sel.clear(); sel.addAll(v.map { it[0].toInt() }); glideFrom = a
        fun step() {
            val s = ((android.os.SystemClock.uptimeMillis() - t0).toDouble() / ms).coerceIn(0.0, 1.0); val k = s * s * (3 - 2 * s)
            set(cage.withPoints(if (s < 1.0) DoubleArray(a.size) { a[it] + (b[it] - a[it]) * k } else b))
            if (s < 1.0) post { step() } else done()
        }
        step()
    }

    fun command(a: List<String>): Pair<Boolean, String> {
        fun n(i: Int) = a[i].toDouble()
        fun ok(b: Boolean) = b to "${cage.nv} points, ${sel.size} picked"
        when (a[0]) {
            "points", "edges", "faces" -> {  // the numbers to pick; edges as pairs of points; none: only the mode
                mode(listOf("points", "edges", "faces").indexOf(a[0]))
                val v = a.drop(1).map { it.toInt() }
                val s = if (mode == ClayRules.EDGES) v.chunked(2) { cage.edge(it[0], it[1]) ?: -1 } else v
                if (s.any { it < 0 || it >= count() }) return false to "no such ${a[0]}: ${s.indexOfFirst { it < 0 || it >= count() }.let { i -> if (mode == ClayRules.EDGES) v.drop(2 * i).take(2) else v.drop(i).take(1) }} of ${count()}, ${v.size} numbers"
                if (a.size > 1) pick(s)
                return ok(true)
            }
            "in" -> {  // x0 y0 z0 x1 y1 z1: what lies whole in that box
                val p = (0 until cage.nv).filter { q -> (0..2).all { cage.x(q, it) >= n(1 + it) - 1e-6 && cage.x(q, it) <= n(4 + it) + 1e-6 } }
                pick(ClayRules.convert(cage, ClayRules.POINTS, p, mode)); return ok(sel.isNotEmpty())
            }
            "none" -> pick(emptyList())
            "all" -> pick((0 until count()).toList())
            "loop" -> loops()
            "ring" -> rings()
            "grow" -> grow()
            "move" -> moveBy(doubleArrayOf(n(1), n(2), n(3)))
            "turn" -> turn("xyz".indexOf(a[1]), n(2))
            "scale" -> scaleBy(doubleArrayOf(n(1), n(2), n(3)))
            "at" -> placeAt("xyz".indexOf(a[1]), n(2))
            "size" -> return ok(sizeTo("xyz".indexOf(a[1]), n(2)))
            "put" -> {  // point x y z, again and again: every point typed to its place, as one step
                val v = a.drop(1).chunked(4)
                val p = placed(v); remember()
                mode = ClayRules.POINTS; sel.clear(); sel.addAll(v.map { it[0].toInt() })
                set(cage.withPoints(p))
            }
            "extrude" -> return ok(edit(SsClay.EXTRUDE, n(1)))
            "inset" -> return ok(edit(SsClay.INSET, n(1)))
            "cut" -> return ok(edit(SsClay.RING, n(1)))
            "divide" -> return ok(edit(SsClay.DIVIDE, 0.0))
            "crease" -> return ok(edit(SsClay.CREASE, n(1)))
            "connect" -> return ok(startLive(true, doubleArrayOf(n(1), a.getOrNull(2)?.toDouble() ?: 0.0, a.getOrNull(3)?.toDouble() ?: 0.0)).also { if (it) endLive(true) })
            "bevel" -> return ok(startLive(false, doubleArrayOf(n(1), n(2), 0.0)).also { if (it) endLive(true) })
            "live" -> return ok(if (a[1] == "connect" || a[1] == "bevel") startLive(a[1] == "connect", doubleArrayOf(n(2), n(3), a.getOrNull(4)?.toDouble() ?: 0.0))
                else if (a[1] == "ok" || a[1] == "back") { endLive(a[1] == "ok"); true } else tune(doubleArrayOf(n(1), n(2), a.getOrNull(3)?.toDouble() ?: 0.0)))
            "outline" -> return ok(edit(SsClay.OUTLINE, n(1)))
            "bare" -> { bare = a[1] == "on"; host.redraw() }
            "bridge" -> return ok(edit(SsClay.BRIDGE, 0.0))
            "relax" -> relax(a.getOrNull(1)?.toInt() ?: 4)
            "smooth" -> smooth(a[1].toInt())
            "soft" -> { soft = n(1); host.redraw() }
            "both" -> { both = a[1] != "off"; "xyz".indexOf(a[1]).let { if (it >= 0) axis = it }; if (both) middle(); twin = null; host.redraw() }
            "undo" -> return ok(undo())
            "apply" -> apply()
            else -> return false to "unknown"
        }
        return ok(true)
    }

    companion object {
        const val KEPT = 0; const val OWN = 1; const val BOX = 2; const val BALL = 3; const val ROUND = 4
        const val CAGE = 0xff9a00; const val PICKED = 0xe5484d; const val CREASED = 0x2f6fed
        const val POINT = 0xffffff; const val PICKED_POINT = 0xffd000; const val FROM = 0xd01818; const val GOAL = 0xff3fa4; const val RIM = 0x101820
        private val SOFT = intArrayOf(0xff7a1a, 0xffd21a, 0x4cc38a, 0x3b82f6)

        /** The cage Clay starts from: the body's kept one, its own faces, or a box / ball round it with [parts] a side.
         *  On a worker; null: refused ([SsClay.error]). */
        fun start(b: Extruder.Body, kind: Int, parts: IntArray): Clay? {
            val bb = b.bounds
            return when (kind) {
                KEPT -> b.clay
                OWN -> SsClay.fromMesh(b.mesh)?.let { Clay(it, 0) }
                BOX -> SsClay.make(SsClay.BOX, bb + DoubleArray(3) { parts[it].toDouble() })?.let { Clay(it, 0) }
                ROUND -> {  // a cylinder along the body's axis: parts round it, rings along it
                    val a = LatticeRules.cylinderAxis(bb); val e = (a + 1) % 3; val f = (a + 2) % 3
                    val v = DoubleArray(11)
                    for (d in 0..2) v[d] = if (d == a) bb[d] else (bb[d] + bb[3 + d]) / 2
                    v[3 + a] = bb[3 + a] - bb[a]
                    v[6 + e] = maxOf(bb[3 + e] - bb[e], bb[3 + f] - bb[f]) / 2
                    v[9] = max(3, parts[0]).toDouble(); v[10] = parts[1].toDouble()
                    SsClay.make(SsClay.CYLINDER, v)?.let { Clay(it, 0) }
                }
                else -> SsClay.make(SsClay.BALL, bb + doubleArrayOf(parts[0].toDouble()))?.let { Clay(it, 2) }
            }
        }

        /** What suits [b]: its kept cage; a box (its volume fills its box); a ball; else its own faces, or a box round it. */
        fun guess(b: Extruder.Body): Int {
            if (b.clay != null) return KEPT
            val bb = b.bounds
            val f = abs(SsNative.volume(b.mesh)) / max(1e-12, (bb[3] - bb[0]) * (bb[4] - bb[1]) * (bb[5] - bb[2]))
            return when { f > 0.9999 -> BOX; abs(f - Math.PI / 6) < 0.02 -> BALL; SsNative.triangleCount(b.mesh) <= 2000 -> OWN; else -> BOX }
        }
    }
}

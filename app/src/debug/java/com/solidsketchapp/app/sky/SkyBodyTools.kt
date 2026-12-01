package com.solidsketchapp.app.sky

import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * M10 K7 / K8 (agent D): the Sky tools that act on whole bodies (reference/sky/solidsketch-sky.html block 2 and the Dx part
 * of block 4). Two-body actions are normal edits on the base, not Sky ops (MAPPING section 2); a tool into a Sky target is
 * taken into its base space by the inverse of the deformers (SsSky.toBase, owner decision 3).
 *
 * K7: Move (M then V, then drag a body: along an axis within 12°, the up axis in 0.1 mm steps, else free on its level),
 * solid contact on any other body (boxes while the finger moves, the real gap closed with skycore_gap on release),
 * sliding on the face, corners, onto the top, under the bottom, a tap on a face sends the stuck body there; Delete
 * (hold the body, write X); Lock (double-tap a body and keep the finger still 0.9 s); Group (hold a body, quick-tap
 * another: it joins the held body's group; tap again to take it out; a group moves as one).
 * K8: Push to cut (hold a stuck body still 0.45 s, push it in, let go), Hinge (hold a body + drag a body stuck to it: it
 * swings about the contact edge nearest the held finger in 15° steps), Bridge (hold a body + a finger on a body not
 * touching it: a strut across the gap; fingers up / down place it, apart / together make it thicker / thinner), Follow
 * path (hold a body, draw one long stroke on empty space: copies along it), Section view (SkyController: a straight line
 * written beside the anchor, across a body).
 * Screen points are dp, lengths mm, Z up.
 */
class SkyBodyTools(private val host: Host) {
    interface Host : SkyTwistTool.Host {
        /** The camera ray through the screen point: eye x, y, z, unit direction x, y, z. */
        override fun ray(x: Double, y: Double): DoubleArray
        /** A new body (no history step: the caller records first) with [sky] ops, named like "[name] N". */
        fun add(mesh: Long, name: String, color: Int?, sky: List<SkyOp>, extrudeDir: DoubleArray?): Extruder.Body
        fun remove(id: Int)
        /** A normal edit: the body gets the new base [mesh] (its Sky ops carried); no step. */
        fun replaceBase(old: Extruder.Body, mesh: Long)
        /** The Editor's Section View on the plane n . x = d (the half n . x >= d is kept), or off (null). */
        fun section(n: DoubleArray?, d: Double)
        fun sectionOn(): Boolean
        fun later(ms: Long, r: () -> Unit): Any
        fun cancel(h: Any?)
        fun now(): Long
        /** The touch layer: finger [id] is now this tool's (its moves and lift come to [move] / [up]). */
        fun claimFinger(id: Int)
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val pending = AtomicReference<(() -> List<Extruder.Body>)?>(null)
    @Volatile private var generation = 0

    /** M then V armed the Move tool: the next drags on bodies move them until a touch lands on empty space. */
    var moveArmed = false
        private set

    /** Who is stuck to whom: body id -> (target id, face axis, side). Checked against the boxes when used. */
    private val stuck = HashMap<Int, Triple<Int, Int, Int>>()

    private fun bodies() = host.bodies().filter { !it.hidden }
    private fun body(id: Int) = host.bodies().firstOrNull { it.id == id && !it.hidden }
    private fun box(b: Extruder.Body) = b.bounds.let { SkyContact.Box(doubleArrayOf(it[0], it[1], it[2]), doubleArrayOf(it[3], it[4], it[5])) }
    fun locked(b: Extruder.Body) = b.sky.any { it.type == SkyOp.LOCK }
    private fun groupOf(b: Extruder.Body) = b.sky.firstOrNull { it.type == SkyOp.GROUP }?.p?.get(0)?.toInt()
    private fun members(b: Extruder.Body): List<Extruder.Body> { val g = groupOf(b) ?: return listOf(b); return bodies().filter { groupOf(it) == g } }
    private fun withFlag(b: Extruder.Body, type: Int, v: Double = 0.0) = b.withSky(b.sky.filter { it.type != type } + SkyOp(type, DoubleArray(13)).withP(0, v))
    private fun withoutFlag(b: Extruder.Body, type: Int) = b.withSky(b.sky.filter { it.type != type })

    /** What is shown of [b] (base + Sky ops), held for the caller (SsNative.free). */
    private fun shown(b: Extruder.Body): Long =
        if (b.sky.none { !SkyOp.flag(it.type) || it.type == SkyOp.MIRROR }) SsNative.retain(b.mesh) else SkyCache.with(b.mesh, b.sky) { SsNative.retain(it.shown) } ?: SsNative.retain(b.mesh)

    /** The stuck record of [b] if it still holds (flush on the face, overlapping across). */
    private fun contactOf(b: Extruder.Body): Triple<Int, Int, Int>? {
        stuck[b.id]?.let { s -> body(s.first)?.let { t -> if (touches(b, t, s.second, s.third)) return s } }
        stuck.remove(b.id)
        // no record (Undo, Open, placed by hand): a body whose box face it lies flush on, overlapping across
        for (t in bodies()) if (t.id != b.id) for (k in 0..2) for (sg in intArrayOf(1, -1))
            if (touches(b, t, k, sg) && facesOn(b, k, sg, if (sg > 0) t.bounds[3 + k] else t.bounds[k])) return Triple(t.id, k, sg).also { stuck[b.id] = it }
        return null
    }

    /** [b] has a flat face lying on the target's face plane [at] (axis [k], facing it): a body turned by a Hinge only
     *  touches it with an edge of its box, so it is not stuck (run 46388380365 step 18). */
    private fun facesOn(b: Extruder.Body, k: Int, sg: Int, at: Double): Boolean {
        val t = b.tris
        var i = 0
        while (i + 18 <= t.size) {
            if (t[i + 3 + k] * -sg > 0.999f && (0..2).all { c -> abs(t[i + c * 6 + k] - at) < 0.05 }) return true
            i += 18
        }
        return false
    }

    private fun touches(b: Extruder.Body, t: Extruder.Body, k: Int, sg: Int): Boolean {
        val A = box(t); val B = box(b)
        val flush = if (sg > 0) abs(B.a[k] - A.b[k]) < 0.05 else abs(B.b[k] - A.a[k]) < 0.05
        return flush && (0..2).filter { it != k }.all { B.a[it] < A.b[it] - 0.01 && B.b[it] > A.a[it] + 0.01 }
    }

    // ---- live previews: the latest frame wins (like SkyTwistTool) ----
    /** The bodies a live preview stands in for. Extruder.setBodies frees the mesh of a body it replaces, so once the first
     *  frame is shown the moved body's base would be gone while the worker's next frame, restore or the commit still read
     *  it (run 46386030563: Scudo "invalid chunk state" in SsNative.free under movedView). Held until the preview ends. */
    private val held = ArrayList<Long>()
    private fun hold(list: List<Extruder.Body>) { for (b in list) if (b.mesh !in held) held += SsNative.retain(b.mesh) }
    /** After the worker's queued frames and commit, and after the shows they posted (same order on the UI thread). */
    private fun release() {
        if (held.isEmpty()) return
        val l = held.toList(); held.clear()
        worker.execute { host.view.post { for (m in l) SsNative.free(m) } }
    }
    private fun preview(src: List<Extruder.Body>, make: () -> List<Extruder.Body>) {
        hold(src)
        if (pending.getAndSet(make) == null) {
            val gen = generation
            worker.execute {
                while (true) {
                    val f = pending.getAndSet(null) ?: return@execute
                    if (gen != generation) continue
                    val list = f()
                    host.view.post {
                        if (gen == generation) for (b in list) host.show(b)
                        for (b in list) SsNative.free(b.mesh)
                    }
                }
            }
        }
    }
    private fun endPreview() { generation++; pending.set(null) }
    /** [b]'s shown mesh moved by [m], drawn only (never part of a step). */
    private fun movedView(b: Extruder.Body, m: DoubleArray, color: Int = b.color): Extruder.Body? {
        val s = shown(b)
        val t = SsMove.transform(s, m)
        SsNative.free(s)
        return if (t == 0L) null else Extruder.Body(b.id, b.name, color, t)
    }
    private fun restore(list: List<Extruder.Body>) { endPreview(); host.view.post { for (b in list) host.show(b) }; release() }

    /** Moves bodies rigidly by [m] as one history step (their op axes turn with them). */
    private fun commitRigid(label: String, list: List<Extruder.Body>, m: DoubleArray, done: (Boolean) -> Unit = {}) {
        endPreview()
        host.busy("$label…")
        worker.execute {
            val out = list.map { b -> b to SsMove.transform(b.mesh, m) }
            host.view.post {
                host.busy(null)
                if (out.any { it.second == 0L }) {
                    out.forEach { if (it.second != 0L) SsNative.free(it.second) }
                    for (b in list) host.show(b)
                    host.toast("$label refused · the result is not a closed solid"); done(false); return@post
                }
                host.record("Sky: $label")
                for ((b, mesh) in out) { host.show(SkyRigid.moved(b, mesh, m)); SsNative.free(mesh) }
                done(true)
            }
        }
        release()
    }

    // =====================================================================================================================
    // K7: Move (HTML mvAxis / mvTarget / freeMove / stuckMove / moveGroup, pointerup of mvcopy)
    // =====================================================================================================================

    private inner class MoveRun(val fid: Int, val sx: Double, val sy: Double, val main: Extruder.Body, val group: List<Extruder.Body>,
                                val o: DoubleArray, val c: SkyContact, val m: SkyContact.Mover, val ids: List<Int>) {
        var x = sx; var y = sy
        var moved = false
        var mode: Int? = null
        val app = DoubleArray(3)
        val z0 = m.box0.a[2]
        var h: DoubleArray? = null
        var ended = false
        val t0 = host.now()
    }
    private var mv: MoveRun? = null

    fun armMove(): String { moveArmed = true; return "Move · drag a body (along an axis, up, or on its level); tap empty space to stop" }

    private fun startMove(fid: Int, x: Double, y: Double): Boolean {
        val (b, p) = host.pickPoint(x, y) ?: run { moveArmed = false; host.flash("Move", "Move off"); return false }
        if (locked(b)) { host.flash("Lock", "The body is locked"); mv = null; return true }
        val group = members(b)
        val gids = group.map { it.id }.toSet()
        val others = bodies().filter { it.id !in gids }
        val c = SkyContact().also { it.targets = others.map(::box) }
        val m = SkyContact.Mover(group.map(::box).reduce { a, q -> a.union(q) })
        if (group.size == 1) contactOf(b)?.let { s -> val i = others.indexOfFirst { it.id == s.first }; if (i >= 0) m.att = SkyContact.Att(i, s.second, s.third) }
        m.free = c.targets.none { c.overlap(it, m.box()) }
        mv = MoveRun(fid, x, y, b, group, p, c, m, others.map { it.id })
        return true
    }

    private fun moveTo(r: MoveRun, x: Double, y: Double) {
        r.x = x; r.y = y
        if (!r.moved) { if (hypot(x - r.sx, y - r.sy) < SkyInk.TAP_PX) return; r.moved = true }
        if (r.ended) return
        if (r.mode == null) r.mode = SkyContact.mvAxis(r.o, x - r.sx, y - r.sy, host::project)
        val ray = host.ray(x, y)
        val re = ray.copyOfRange(0, 3); val rd = ray.copyOfRange(3, 6)
        val m = r.m
        val at = m.att
        when {
            r.group.size > 1 -> SkyContact.mvTarget(r.mode!!, r.o, r.z0, re, rd)?.let { d -> m.off = d }  // HTML moveGroup: no contact
            at != null -> {  // stuck: slide on the plane of the contact face (HTML stuckMove)
                val k = at.ax
                val h = r.h ?: r.o.copyOf().also { r.h = it }
                if (abs(rd[k]) < 1e-9) return
                val t = (h[k] - re[k]) / rd[k]
                if (t <= 0) return
                val q = DoubleArray(3) { re[it] + rd[it] * t }
                val d = DoubleArray(3) { q[it] - h[it] }.also { it[k] = 0.0 }
                r.h = q
                if (r.c.slide(m, d)) r.ended = true  // a new face ends this drag
            }
            else -> SkyContact.mvTarget(r.mode!!, r.o, r.z0, re, rd)?.let { d ->
                val before = m.off.copyOf()
                r.c.freeMove(m, DoubleArray(3) { d[it] - r.app[it] })
                for (k in 0..2) r.app[k] += m.off[k] - before[k]
                if (m.att != null) r.ended = true  // HANDOFF 5: the contact drag ends at the moment of contact
            }
        }
        host.live(r.c.msg.ifEmpty { "Move ${"%.1f".format(m.off[0])}, ${"%.1f".format(m.off[1])}, ${"%.1f".format(m.off[2])} mm" })
        moveMarks(r)
        val t = SsMove.translation(m.off)
        val g = r.group
        preview(g) { g.mapNotNull { movedView(it, t) } }
    }

    /** Overlays 34 / 35 (HTML draw loop 'mvcopy / mvmain', lines 332-337): along an axis, a dashed [8,6] 2.5 px line in
     *  the axis colour (x #e5484d, up #46c26b, the HTML's z = our y #4f9cf0) 4 steps each way and 'Along x' / 'Lift · level
     *  z = L'; free, a 9 x 9 grid (#7F77DD at .55) on the level and 'Free on level z = L'; bold 16 px at the finger + (24,
     *  -34), or left of it at the right edge. Steps: the HTML's mvStep (a 1-2-5 step near dist / 18) in mm. */
    private fun moveMarks(r: MoveRun) {
        val mode = r.mode ?: return
        val m = r.m
        val o = DoubleArray(3) { r.o[it] + m.off[it] }
        val lvl = m.box0.a[2] + m.off[2]
        val p0 = host.project(o) ?: return; val p1 = host.project(DoubleArray(3) { o[it] + if (it == 0) SkyContact.UNIT else 0.0 }) ?: return
        val ppu = maxOf(1e-6, hypot(p1[0] - p0[0], p1[1] - p0[1]))  // px per prototype unit (10 mm)
        val raw = 2 * 400.0 / (18 * ppu)                             // HTML dist / 18, with fl = 2 min(W, H) (about 400 dp)
        val e = Math.pow(10.0, Math.floor(Math.log10(raw)))
        val st = (listOf(1.0, 2.0, 5.0, 10.0).map { it * e }.firstOrNull { it >= raw } ?: (10 * e)) * SkyContact.UNIT
        val cols = longArrayOf(0xFFE5484DL, 0xFF4F9CF0L, 0xFF46C26BL)
        val out = ArrayList<SkyMarks.Mark>()
        val lab: String; val col: Long
        fun seg(a: DoubleArray, b: DoubleArray, c: Long, dash: FloatArray?) { val q0 = host.project(a); val q1 = host.project(b); if (q0 != null && q1 != null) out.add(SkyMarks.Poly(listOf(q0, q1), c, 2.5, dash)) }
        if (mode >= 0) {
            col = cols[mode]
            seg(DoubleArray(3) { o[it] - if (it == mode) 4 * SkyContact.UNIT else 0.0 }, DoubleArray(3) { o[it] + if (it == mode) 4 * SkyContact.UNIT else 0.0 }, col, SkyMarks.D86)
            lab = if (mode == 2) "Lift · level z = ${SkySketch.num1(lvl)}" else "Along ${if (mode == 0) "x" else "y"}"
        } else {
            col = 0xFF7F77DDL
            val c0 = doubleArrayOf(Math.round(o[0] / st) * st, Math.round(o[1] / st) * st, lvl)
            for (i in -4..4) {
                seg(doubleArrayOf(c0[0] + i * st, c0[1] - 4 * st, lvl), doubleArrayOf(c0[0] + i * st, c0[1] + 4 * st, lvl), 0x8C7F77DDL, null)
                seg(doubleArrayOf(c0[0] - 4 * st, c0[1] + i * st, lvl), doubleArrayOf(c0[0] + 4 * st, c0[1] + i * st, lvl), 0x8C7F77DDL, null)
            }
            lab = "Free on level z = ${SkySketch.num1(lvl)}"
        }
        out.add(SkyMarks.Text(lab, r.x + 24, r.y - 34, col))
        SkyMarks.main.set("move", out)
    }

    private fun moveUp(r: MoveRun) {
        mv = null
        host.live(null)
        SkyMarks.main.clear("move")
        val m = r.m
        if (!r.moved) { restore(r.group); tapWhileMoving(r); return }
        var off = m.off
        val at = m.att
        var msg = r.c.msg
        if (at == null) { if (r.group.size == 1) off = SkyContact.rounded(off) }
        else {  // exact on release: close the real gap to the target along the contact normal (skycore_gap, BVH)
            val t = body(r.ids[at.t])
            if (t != null) {
                val dir = DoubleArray(3).also { it[at.ax] = -at.sg.toDouble() }
                val a = shown(t); val b = shown(r.main)
                val delta = DoubleArray(3) { off[it] }
                val mx = m.box0.size(at.ax)
                val g = SsSky.gap(a, b, delta, dir, mx)
                if (g > 1e-6 && g < mx) { off = off.copyOf().also { it[at.ax] += dir[at.ax] * g }; msg = "Touching · ${"%.1f".format(g)} mm closed" }
                if (SsSky.collide(a, b, off, 0.01) == 1) msg = "$msg · overlapping"
                SsNative.free(a); SsNative.free(b)
                stuck[r.main.id] = Triple(t.id, at.ax, at.sg)
            }
        }
        if (SkyContact.len(off) < 1e-9) { restore(r.group); return }
        val label = if (r.group.size > 1) "Move group" else "Move"
        commitRigid(label, r.group, SsMove.translation(off)) { ok -> if (ok) host.flash("Move", msg.ifEmpty { "Moved · Undo takes it back" }) }
    }

    /** HTML sendTo: with Move on, a tap on a face of a body that has a body stuck to it sends that one there. */
    private fun tapWhileMoving(r: MoveRun) {
        val target = r.main
        val s = bodies().lastOrNull { contactOf(it)?.first == target.id } ?: return
        val A = box(target)
        val ray = host.ray(r.sx, r.sy)
        val hit = rayBox(ray, A) ?: return
        if (hit.first == 2 && hit.second < 0) return
        if (locked(s)) { host.flash("Lock", "The body is locked"); return }
        val c = SkyContact().also { it.targets = listOf(A) }
        val cur = stuck[s.id]!!
        val m = SkyContact.Mover(box(s), DoubleArray(3), SkyContact.Att(0, cur.second, cur.third))
        val to = c.sendTo(m, hit.first, hit.second)
        val att = m.att ?: return
        commitRigid("Move", listOf(s), SsMove.translation(to)) { ok ->
            if (ok) { stuck[s.id] = Triple(target.id, att.ax, att.sg); host.flash("Move", c.msg) }
        }
    }

    /** The face (axis, side) of box [b] the ray enters (HTML rayBox). */
    private fun rayBox(r: DoubleArray, b: SkyContact.Box): Pair<Int, Int>? {
        var t0 = -1e300; var t1 = 1e300; var ax = -1; var sg = 0
        for (k in 0..2) {
            if (abs(r[3 + k]) < 1e-12) { if (r[k] < b.a[k] || r[k] > b.b[k]) return null; continue }
            var u = (b.a[k] - r[k]) / r[3 + k]; var v = (b.b[k] - r[k]) / r[3 + k]; var sv = -1
            if (u > v) { val w = u; u = v; v = w; sv = 1 }
            if (u > t0) { t0 = u; ax = k; sg = sv }
            if (v < t1) t1 = v
        }
        return if (t0 <= t1 && t0 > 0 && ax >= 0) ax to sg else null
    }

    // =====================================================================================================================
    // touch entry points (SkyInk Host, agent D block)
    // =====================================================================================================================

    private class Tap(val body: Int, val x: Double, val y: Double, val t: Long)
    private var lastTap: Tap? = null
    private class LockHold(val fid: Int, val body: Int, val sx: Double, val sy: Double) { var x = sx; var y = sy; var timer: Any? = null }
    private var lockHold: LockHold? = null

    /** A first finger: the Move tool takes it on a body; a double-tap on a body becomes the lock hold (HTML lockhold). */
    fun claim(id: Int, x: Double, y: Double): Boolean {
        if (moveArmed) return startMove(id, x, y)
        val lt = lastTap ?: return false
        lastTap = null
        if (host.now() - lt.t >= DOUBLE_MS || hypot(x - lt.x, y - lt.y) >= DOUBLE_PX) return false
        val b = host.pickPoint(x, y)?.first ?: return false
        if (b.id != lt.body) return false
        if (!locked(b)) return false  // an unlocked body: the double tap is Round / Shell, or Lock after 0.9 s (SkyInk, HTML 438)
        val q = LockHold(id, b.id, x, y)
        q.timer = host.later(LOCK_MS) {
            if (lockHold === q && hypot(q.x - q.sx, q.y - q.sy) < SkyInk.TAP_PX) { lockHold = null; toggleLock(q.body) }
        }
        lockHold = q
        return true
    }

    fun claimMove(id: Int, x: Double, y: Double) {
        mv?.takeIf { it.fid == id }?.let { moveTo(it, x, y); return }
        lockHold?.takeIf { it.fid == id }?.let { it.x = x; it.y = y; return }
        press?.takeIf { it.fid == id }?.let { pressTo(it, x, y); return }
        pair?.takeIf { it.fid == id }?.let { pairTo(it, x, y); return }
    }

    fun claimUp(id: Int) {
        mv?.takeIf { it.fid == id }?.let { moveUp(it); return }
        lockHold?.takeIf { it.fid == id }?.let { host.cancel(it.timer); lockHold = null; return }
        press?.takeIf { it.fid == id }?.let { pressUp(it); return }
        pair?.takeIf { it.fid == id }?.let { pairUp(it); return }
        if (mv != null && mv!!.fid == id) mv = null
    }

    /** A finger came down on a body as a hold: a still finger on a stuck body for 0.45 s becomes Push to cut. */
    private val pressT = HashMap<Int, Any>()
    fun holdStart(id: Int, hold: Any, x: Double, y: Double) {
        val b = (hold as? SkyTwistTool.Hold)?.body ?: return
        val s = contactOf(b) ?: return
        pressT[id] = host.later(PRESS_MS) { pressT.remove(id); startPress(id, b.id, s, x, y) }
    }
    /** The held finger [id] is part of a two-finger gesture now (or moved): no Push to cut. */
    fun holdBusy(id: Int) { pressT.remove(id)?.let { host.cancel(it) } }
    fun holdEnd(id: Int, hold: Any, x: Double, y: Double, quick: Boolean) {
        holdBusy(id)
        val b = (hold as? SkyTwistTool.Hold)?.body ?: return
        lastTap = if (quick) Tap(b.id, x, y, host.now()) else null
    }
    /** SkyInk.Host.releaseHold: a press not pushed in yet ends with no cut (HTML noPress), its finger writes beside it. */
    fun releaseHold(id: Int): Any? {
        val p = press?.takeIf { it.fid == id && it.d <= CUT_MIN } ?: return null
        press = null; SkyMarks.main.clear("press")
        host.live(null)
        restore(listOf(p.body))
        return SkyTwistTool.Hold(p.body, 0.0)
    }
    fun heldMove(id: Int, x: Double, y: Double) {
        pair?.takeIf { it.hid == id }?.let { it.px = x; it.py = y; pairTo(it, it.x, it.y) }
    }

    // =====================================================================================================================
    // K7: Lock, Group, Delete X; K8: Follow path
    // =====================================================================================================================

    /** SkyInk.Host.lockAt: the body under (x, y) toggles its Lock. */
    fun lockAt(x: Double, y: Double): Boolean { val b = host.pickPoint(x, y)?.first ?: return false; toggleLock(b.id); return true }

    private fun toggleLock(id: Int) {
        val b = body(id) ?: return
        host.record(if (locked(b)) "Sky: Unlock" else "Sky: Lock")
        val nb = if (locked(b)) withoutFlag(b, SkyOp.LOCK) else withFlag(b, SkyOp.LOCK)
        host.show(nb)
        host.flash("Lock", if (locked(nb)) "Locked" else "Unlocked")
    }

    /** HTML toggleGroup: [tapped] joins (or leaves) the group of [held]. */
    private fun toggleGroup(heldId: Int, tappedId: Int) {
        val held = body(heldId) ?: return
        val tapped = body(tappedId) ?: return
        val g = groupOf(held) ?: held.id
        host.record("Sky: Group")
        if (groupOf(tapped) == g) {
            host.show(withoutFlag(tapped, SkyOp.GROUP))
            val rest = bodies().filter { groupOf(it) == g }
            if (rest.size == 1) host.show(withoutFlag(rest[0], SkyOp.GROUP))
            host.flash("Group", if (rest.size > 1) "Taken out of the group" else "Group off")
        } else {
            if (groupOf(held) != g) host.show(withFlag(held, SkyOp.GROUP, g.toDouble()))
            host.show(withFlag(tapped, SkyOp.GROUP, g.toDouble()))
            stuck.remove(tapped.id)
            host.flash("Group", "Grouped (${bodies().count { groupOf(it) == g }} bodies)")
        }
    }

    /** Strokes written beside a held body (HTML dxFinish): one long stroke = Follow path; a cross = Delete. The flash
     *  (key, message), or null (nothing read). */
    fun bodyWrite(hold: Any, strokes: List<List<DoubleArray>>): Pair<String, String>? {
        val b = (hold as? SkyTwistTool.Hold)?.body?.let { body(it.id) } ?: return null
        if (strokes.size == 1 && slen(strokes[0]) >= PATH_PX) return "Path" to followPath(b, strokes[0])
        if (!isCross(strokes)) return null
        if (locked(b)) return "X" to "Locked · double-tap and hold to unlock"
        host.record("Sky: Delete")
        host.remove(b.id)
        stuck.remove(b.id)
        stuck.entries.removeAll { it.value.first == b.id }
        return "X" to "${b.name} deleted · Undo takes it back"
    }

    /** HTML followPath: copies of [b] along the stroke on its level, spaced so they do not overlap (1.15 x its larger
     *  level side), each turned to follow the path; any that would land in a body are skipped; at most 40. */
    private fun followPath(b: Extruder.Body, st: List<DoubleArray>): String {
        val B = box(b)
        val z = B.a[2]
        val g = st.mapNotNull { q -> val r = host.ray(q[0], q[1]); if (abs(r[5]) < 1e-9) null else ((z - r[2]) / r[5]).takeIf { it > 0 }?.let { t -> doubleArrayOf(r[0] + r[3] * t, r[1] + r[4] * t) } }
        if (g.size < 2) return "Draw the path over the ground"
        val c = doubleArrayOf(B.c(0), B.c(1), z)
        val step = max(B.size(0), B.size(1)) * 1.15
        val s = DoubleArray(g.size)
        for (k in 1 until g.size) s[k] = s[k - 1] + hypot(g[k][0] - g[k - 1][0], g[k][1] - g[k - 1][1])
        val boxes = bodies().map(::box).toMutableList()
        val made = ArrayList<DoubleArray>()
        var d = 0.0
        while (d <= s.last() + 1e-6 && made.size < 40) {
            var k = 1
            while (k < s.size - 1 && s[k] < d) k++
            val u = (d - s[k - 1]) / (s[k] - s[k - 1]).let { if (it == 0.0) 1.0 else it }
            val p = doubleArrayOf(g[k - 1][0] + (g[k][0] - g[k - 1][0]) * u, g[k - 1][1] + (g[k][1] - g[k - 1][1]) * u)
            val ang = atan2(g[k][1] - g[k - 1][1], g[k][0] - g[k - 1][0])
            val m = mul(SsMove.translation(doubleArrayOf(p[0] - c[0], p[1] - c[1], 0.0)), SsMove.rotation(doubleArrayOf(0.0, 0.0, 1.0), ang * 180 / PI, c))
            val nb = turnedBox(B, m)
            d += step
            if (boxes.any { SkyContact().overlap(it, nb, 0.1) }) continue
            boxes.add(nb); made.add(m)
        }
        if (made.isEmpty()) return "No room along the path"
        host.record("Sky: Follow path")
        for (m in made) {
            val mesh = SsMove.transform(b.mesh, m)
            if (mesh == 0L) continue
            host.add(mesh, "Path", b.color, SkyRigid.ops(b.sky.filter { it.type != SkyOp.LOCK && it.type != SkyOp.GROUP }, m), b.extrudeDir?.let { SsMove.apply(m, it).let { q -> val o = SsMove.apply(m, DoubleArray(3)); DoubleArray(3) { q[it] - o[it] } } })
            SsNative.free(mesh)
        }
        return "${made.size} copies along the path · Undo takes them back"
    }

    // =====================================================================================================================
    // K8: Push to cut (HTML press: pressT 450 ms, pointermove 'press', pointerup 'press'; growPocket is not needed: Manifold
    // has no slivers on coplanar faces)
    // =====================================================================================================================

    private inner class Press(val fid: Int, val body: Extruder.Body, val target: Extruder.Body, val ax: Int, val sg: Int, val sx: Double, val sy: Double) {
        var d = 0.0
        val dir = DoubleArray(3).also { it[ax] = -sg.toDouble() }
        val sv: DoubleArray
        val mx: Double
        init {
            val B = box(body); val A = box(target)
            val c = doubleArrayOf(B.c(0), B.c(1), B.c(2))
            val s0 = host.project(c) ?: doubleArrayOf(0.0, 0.0)
            val s1 = host.project(DoubleArray(3) { c[it] + dir[it] * SkyContact.UNIT }) ?: doubleArrayOf(0.0, 1.0)
            sv = doubleArrayOf(s1[0] - s0[0], s1[1] - s0[1])
            mx = min(B.size(ax), A.size(ax))
        }
    }
    private var press: Press? = null

    private fun startPress(fid: Int, id: Int, s: Triple<Int, Int, Int>, x: Double, y: Double) {
        val b = body(id) ?: return
        val t = body(s.first) ?: return
        if (locked(t) || groupOf(b) != null) return
        host.claimFinger(fid)
        press = Press(fid, b, t, s.second, s.third, x, y)
        host.flash("Cut", "Push to cut · push it in, let go")
        hold(listOf(b))
        movedView(b, SsMove.translation(DoubleArray(3)), Extruder.CUT_RED)?.let { host.show(it); SsNative.free(it.mesh) }
    }

    private fun pressTo(p: Press, x: Double, y: Double) {
        val sl = hypot(p.sv[0], p.sv[1]).let { if (it == 0.0) 1.0 else it }
        p.d = max(0.0, min(p.mx, ((x - p.sx) * p.sv[0] + (y - p.sy) * p.sv[1]) / sl / sl * SkyContact.UNIT))
        host.live("Cut ${"%.1f".format(p.d)} mm")
        SkyMarks.main.set("press", listOf(SkyMarks.Text("Cut ${"%.1f".format(p.d)} mm", x + 24, y - 24, 0xFFE24B4AL)))  // overlay 27 (HTML 'press')
        val m = SsMove.translation(DoubleArray(3) { p.dir[it] * p.d })
        preview(listOf(p.body)) { listOfNotNull(movedView(p.body, m, Extruder.CUT_RED)) }
    }

    private fun pressUp(p: Press) {
        press = null; SkyMarks.main.clear("press")
        host.live(null)
        restore(listOf(p.body))  // it springs back out to the face
        if (p.d <= CUT_MIN) { host.flash("Cut", "No cut"); return }
        cut(p.target, p.body, DoubleArray(3) { p.dir[it] * p.d }) { ok, msg -> host.flash("Cut", if (ok) "Cut ${"%.1f".format(p.d)} mm deep · Undo takes it back" else msg) }
    }

    /** The target's base minus the tool (what is shown of [tool], moved by [off]), the tool taken into the target's base
     *  space by the inverse of its deformers (owner decision 3). One step. */
    fun cut(target: Extruder.Body, tool: Extruder.Body, off: DoubleArray, done: (Boolean, String) -> Unit) {
        host.busy("Cut…")
        val tm = shown(tool)
        worker.execute {
            val moved = SsMove.transform(tm, SsMove.translation(off))
            SsNative.free(tm)
            val inBase = if (moved != 0L && target.sky.any { !SkyOp.flag(it.type) || it.type == SkyOp.MIRROR }) SsSky.toBase(target.mesh, SkyOp.pack(target.sky), moved).also { SsNative.free(moved) } else moved
            val r = if (inBase != 0L) SsNative.booleanOp(target.mesh, inBase, SsNative.SUBTRACT) else 0L
            val err = if (r == 0L) SsNative.lastError() else ""
            if (inBase != 0L) SsNative.free(inBase)
            host.view.post {
                host.busy(null)
                if (r == 0L) { done(false, "Cut refused · $err"); return@post }
                host.record("Sky: Push to cut")
                host.replaceBase(body(target.id) ?: target, r)
                done(true, "")
            }
        }
    }

    // =====================================================================================================================
    // K8: Hinge and Bridge (HTML startHinge / patchQuad / bakeHinge; bridgeBox / startBridge / bridgeMove); a quick tap
    // of the second finger instead toggles Group (HTML quickTap)
    // =====================================================================================================================

    private inner class Pair2(val hid: Int, var px: Double, var py: Double, val fid: Int, val sx: Double, val sy: Double,
                              val a: Extruder.Body, val b: Extruder.Body, val hinge: Boolean) {
        var x = sx; var y = sy
        val t0 = host.now()
        // hinge
        var hp = DoubleArray(3); var hax = DoubleArray(3); var u = DoubleArray(2); var k = 20.0; var ang = 0.0
        // bridge
        var y0 = 0.0; var th0 = 1.0; var th = 1.0; var d0 = 1.0; var my0 = 0.0; var ppu = 5.0; var zz = 0.0
        var strut: SkyContact.Box? = null
        var temp: Extruder.Body? = null
    }
    private var pair: Pair2? = null

    /** A second finger on another body while [hold] is held by finger [hid] at (hx, hy). */
    fun pairStart(hold: Any, hid: Int, hx: Double, hy: Double, id: Int, x: Double, y: Double): Boolean {
        val a = (hold as? SkyTwistTool.Hold)?.body?.let { body(it.id) } ?: return false
        val b = host.pickPoint(x, y)?.first ?: return false
        if (b.id == a.id) return false
        holdBusy(hid)
        val s = contactOf(b)
        val q = Pair2(hid, hx, hy, id, x, y, a, b, s?.first == a.id)
        if (q.hinge) {
            if (locked(b)) { host.flash("Lock", "The body is locked"); pair = q.also { it.ang = -1.0 }; return true }
            startHinge(q, s!!)
        } else startBridge(q)
        pair = q
        return true
    }

    private fun startHinge(q: Pair2, s: Triple<Int, Int, Int>) {
        val A = box(q.a); val B = box(q.b); val k = s.second; val sg = s.third
        fun lo(i: Int) = max(A.a[i], B.a[i])
        fun hi(i: Int) = min(A.b[i], B.b[i])
        val quad: List<DoubleArray> = if (k == 2) { val z = if (sg > 0) A.b[2] else A.a[2]
            listOf(doubleArrayOf(lo(0), lo(1), z), doubleArrayOf(hi(0), lo(1), z), doubleArrayOf(hi(0), hi(1), z), doubleArrayOf(lo(0), hi(1), z)) }
        else { val c = if (sg > 0) A.b[k] else A.a[k]; val j = 1 - k
            fun P(u: Double, v: Double) = DoubleArray(3).also { it[k] = c; it[j] = u; it[2] = v }
            listOf(P(lo(j), lo(2)), P(hi(j), lo(2)), P(hi(j), hi(2)), P(lo(j), hi(2))) }
        var best: Pair<DoubleArray, DoubleArray>? = null; var bd = 1e300
        for (e in 0..3) {
            val a = quad[e]; val b = quad[(e + 1) % 4]
            val sa = host.project(a) ?: continue; val sb = host.project(b) ?: continue
            val dx = sb[0] - sa[0]; val dy = sb[1] - sa[1]; val l2 = (dx * dx + dy * dy).let { if (it == 0.0) 1.0 else it }
            val t = max(0.0, min(1.0, ((q.px - sa[0]) * dx + (q.py - sa[1]) * dy) / l2))
            val d = hypot(q.px - sa[0] - dx * t, q.py - sa[1] - dy * t)
            if (d < bd) { bd = d; best = a to b }
        }
        val (ea, eb) = best ?: return
        val nrm = DoubleArray(3).also { it[k] = sg.toDouble() }
        val c = doubleArrayOf(B.c(0), B.c(1), B.c(2))
        val p = DoubleArray(3) { (ea[it] + eb[it]) / 2 }
        var ax = unit(DoubleArray(3) { eb[it] - ea[it] })
        val r = DoubleArray(3) { c[it] - p[it] }
        if (dot(cross(ax, r), nrm) < 0) ax = DoubleArray(3) { -ax[it] }
        val sw = unit(cross(ax, r))
        val ra = dot(r, ax)
        val rp = sqrt(dot(r, r) - ra * ra)
        val s0 = host.project(c) ?: return
        val s1 = host.project(DoubleArray(3) { c[it] + sw[it] * SkyContact.UNIT }) ?: return
        val uu = doubleArrayOf(s1[0] - s0[0], s1[1] - s0[1]); val lu = hypot(uu[0], uu[1]).let { if (it == 0.0) 1.0 else it }
        q.hp = p; q.hax = ax; q.u = doubleArrayOf(uu[0] / lu, uu[1] / lu); q.k = max(20.0, lu * rp / SkyContact.UNIT)
        host.flash("Hinge", "Hinge · drag to swing it")
    }

    private fun startBridge(q: Pair2) {
        val A = box(q.a); val B = box(q.b)
        q.th0 = max(0.8, minOf(A.size(0), A.size(1), B.size(0), B.size(1)) * 0.35); q.th = q.th0
        fun hz(x: Double, y: Double, bx: SkyContact.Box) = hitZ(host.ray(x, y), bx) ?: bx.c(2)
        q.y0 = (hz(q.px, q.py, A) + hz(q.sx, q.sy, B)) / 2; q.zz = q.y0
        q.d0 = hypot(q.sx - q.px, q.sy - q.py).let { if (it == 0.0) 1.0 else it }
        q.my0 = (q.sy + q.py) / 2
        q.strut = bridgeBox(A, B, q.y0, q.th)
        val m = q.strut?.let { doubleArrayOf(it.c(0), it.c(1), it.c(2)) } ?: doubleArrayOf(A.c(0), A.c(1), q.y0)
        val p0 = host.project(m); val p1 = host.project(doubleArrayOf(m[0], m[1], m[2] + 1))
        q.ppu = if (p0 != null && p1 != null) abs(p1[1] - p0[1]).let { if (it == 0.0) 5.0 else it } else 5.0
        host.flash("Bridge", if (q.strut == null) "Bridge: the bodies touch, no gap to span" else "Bridge · fingers up / down to place it, apart / together for its size")
        showStrut(q)
    }

    private fun hitZ(r: DoubleArray, b: SkyContact.Box): Double? {
        var t0 = -1e300; var t1 = 1e300
        for (k in 0..2) {
            if (abs(r[3 + k]) < 1e-12) { if (r[k] < b.a[k] || r[k] > b.b[k]) return null; continue }
            var u = (b.a[k] - r[k]) / r[3 + k]; var v = (b.b[k] - r[k]) / r[3 + k]
            if (u > v) { val w = u; u = v; v = w }
            t0 = max(t0, u); t1 = min(t1, v)
        }
        return if (t0 <= t1 && t0 > 0) r[2] + r[5] * t0 else null
    }

    /** HTML bridgeBox: a strut across the gap on the level axis where the bodies do not overlap, at height z, [t] thick,
     *  reaching 0.3 mm into both; null when they touch (gap under 0.5 mm). */
    fun bridgeBox(A: SkyContact.Box, B: SkyContact.Box, z: Double, t: Double): SkyContact.Box? {
        var k = -1; var gap = 0.0
        for (i in 0..1) { val g = max(B.a[i] - A.b[i], A.a[i] - B.b[i]); if (g > gap) { gap = g; k = i } }
        if (k < 0 || gap < 0.5) return null
        val j = 1 - k
        val lo = max(A.a[j], B.a[j]); val hi = min(A.b[j], B.b[j])
        val cj = if (lo < hi) (lo + hi) / 2 else (A.c(j) + B.c(j)) / 2
        val z0 = max(max(A.a[2], B.a[2]) + t / 2, min(min(A.b[2], B.b[2]) - t / 2, z))
        val ab = B.a[k] > A.b[k]
        val a = DoubleArray(3); val b = DoubleArray(3)
        a[k] = (if (ab) A.b[k] else B.b[k]) - 0.3; b[k] = (if (ab) B.a[k] else A.a[k]) + 0.3
        a[j] = cj - t / 2; b[j] = cj + t / 2; a[2] = z0 - t / 2; b[2] = z0 + t / 2
        return SkyContact.Box(a, b)
    }

    private fun showStrut(q: Pair2) {
        val s = q.strut
        q.temp?.let { host.remove(it.id) }
        q.temp = null
        if (s == null) return
        val m = SsNative.box(s.a[0], s.a[1], s.a[2], s.size(0), s.size(1), s.size(2))
        q.temp = host.add(m, "Bridge", Extruder.CUT_RED, emptyList(), null)
        SsNative.free(m)
    }

    private fun pairTo(q: Pair2, x: Double, y: Double) {
        q.x = x; q.y = y
        if (q.hinge) {
            if (q.ang < 0) return
            val st = PI / 12
            val a = max(0.0, min(PI, ((x - q.sx) * q.u[0] + (y - q.sy) * q.u[1]) / q.k))
            val ang = (a / st).roundToInt() * st
            if (ang == q.ang) return
            q.ang = ang
            host.live("Hinge ${(ang * 180 / PI).roundToInt()}°")
            // overlay 28 (HTML 'cp.hinge'): the hinge edge #D85A30 4 px, 'Hinge N°' at the finger + (24, -24)
            val bb = q.b.bounds; val hl = maxOf(bb[3] - bb[0], bb[4] - bb[1], bb[5] - bb[2]) / 2
            val e0 = host.project(DoubleArray(3) { q.hp[it] - q.hax[it] * hl }); val e1 = host.project(DoubleArray(3) { q.hp[it] + q.hax[it] * hl })
            SkyMarks.main.set("pair", listOfNotNull(if (e0 != null && e1 != null) SkyMarks.Poly(listOf(e0, e1), 0xFFD85A30L, 4.0) else null,
                SkyMarks.Text("Hinge ${(ang * 180 / PI).roundToInt()}°", x + 24, y - 24, 0xFFD85A30L)))
            val m = SsMove.rotation(q.hax, ang * 180 / PI, q.hp)
            preview(listOf(q.b)) { listOfNotNull(movedView(q.b, m)) }
        } else {
            val d = hypot(q.x - q.px, q.y - q.py).let { if (it == 0.0) 1.0 else it }
            q.th = max(0.4, min(q.th0 * 3, q.th0 * d / q.d0))
            q.zz = q.y0 - ((q.y + q.py) / 2 - q.my0) / q.ppu
            q.strut = bridgeBox(box(q.a), box(q.b), q.zz, q.th)
            host.live(q.strut?.let { "Bridge ${"%.1f".format(q.th)} mm" } ?: "No gap")
            // overlay 29 (HTML 'bridge'): centred over the two fingers, bold 16 px #D85A30
            SkyMarks.main.set("pair", listOf(SkyMarks.Text(q.strut?.let { "Bridge ${"%.1f".format(q.th)} mm" } ?: "No gap", (q.x + q.px) / 2, minOf(q.y, q.py) - 34, 0xFFD85A30L, align = 1)))
            showStrut(q)
        }
    }

    private fun pairUp(q: Pair2) {
        pair = null
        SkyMarks.main.clear("pair")
        host.live(null)
        val quick = host.now() - q.t0 < QUICK_MS && hypot(q.x - q.sx, q.y - q.sy) < QUICK_PX
        if (!q.hinge) { q.temp?.let { host.remove(it.id) }; q.temp = null }
        if (quick) { restore(listOf(q.b)); host.view.post { toggleGroup(q.a.id, q.b.id) }; return }  // after restore's show of the old B (run 46388380365: B lost its Group flag)
        if (q.hinge) {
            if (q.ang <= 0.01) { restore(listOf(q.b)); return }
            val deg = (q.ang * 180 / PI).roundToInt()
            commitRigid("Hinge", listOf(q.b), SsMove.rotation(q.hax, q.ang * 180 / PI, q.hp)) { ok ->
                if (ok) { stuck.remove(q.b.id); host.flash("Hinge", "Hinged $deg° · Undo takes it back") }
            }
        } else {
            val s = q.strut ?: run { host.flash("Bridge", "Bridge: the bodies touch, no gap to span"); return }
            host.record("Sky: Bridge")
            val m = SsNative.box(s.a[0], s.a[1], s.a[2], s.size(0), s.size(1), s.size(2))
            host.add(m, "Bridge", null, emptyList(), null)
            SsNative.free(m)
            host.flash("Bridge", "Bridge ${"%.1f".format(q.th)} mm · Undo takes it back")
        }
    }

    /** Sky turned off or the model changed under the tools: everything open ends. */
    fun reset() { moveArmed = false; mv = null; press = null; pair?.temp?.let { host.remove(it.id) }; pair = null; lockHold = null; endPreview(); release() }

    // ---- test hooks (SkyTests, emulator): the state the checks read ----
    fun stuckTo(id: Int) = body(id)?.let { contactOf(it) }

    /** Overlays drawn while they hold (HTML draw loop): 31 a padlock (#EF9F27: arc r 6 over a 18 x 14 box) 22 px over a
     *  locked body's top; 33 a group's screen box + 10 px, dashed [7,5] #7F77DD 2 px, 'Group' bold 13 px; 26 the face where
     *  a body is stuck to another (fill rgba(34,197,94,.28), #22c55e 2.5 px). */
    fun standingMarks(): List<SkyMarks.Mark> {
        val out = ArrayList<SkyMarks.Mark>()
        val bs = bodies()
        fun corners(bb: DoubleArray) = (0..7).mapNotNull { c -> host.project(DoubleArray(3) { k -> if ((c shr k) and 1 == 1) bb[3 + k] else bb[k] }) }
        for (b in bs) if (locked(b)) { val bb = b.bounds
            host.project(doubleArrayOf((bb[0] + bb[3]) / 2, (bb[1] + bb[4]) / 2, bb[5]))?.let { t -> val sx = t[0]; val sy = t[1] - 22
                out.add(SkyMarks.Poly((0..12).map { i -> val a = PI + PI * i / 12; doubleArrayOf(sx + 6 * kotlin.math.cos(a), sy - 9 + 6 * kotlin.math.sin(a)) }, 0xFFEF9F27L, 2.5))
                out.add(SkyMarks.Rect(sx - 9, sy - 9, 18.0, 14.0, fill = 0xFFEF9F27L)) } }
        for (g in bs.mapNotNull { groupOf(it) }.distinct()) {
            val P = bs.filter { groupOf(it) == g }.flatMap { corners(it.bounds) }
            if (P.isEmpty()) continue
            val x0 = P.minOf { it[0] }; val x1 = P.maxOf { it[0] }; val y0 = P.minOf { it[1] }; val y1 = P.maxOf { it[1] }
            out.add(SkyMarks.Rect(x0 - 10, y0 - 10, x1 - x0 + 20, y1 - y0 + 20, stroke = 0xFF7F77DDL, lw = 2.0, dash = SkyMarks.D75))
            out.add(SkyMarks.Text("Group", x0 - 10, y0 - 16, 0xFF7F77DDL, 13.0, keep = false))
        }
        for (b in bs) { val s = stuck[b.id] ?: continue; val t = body(s.first) ?: continue; val k = s.second; val sg = s.third
            val A = t.bounds; val B = b.bounds; val c = if (sg > 0) A[3 + k] else A[k]
            val j = (k + 1) % 3; val l = (k + 2) % 3
            val lo = { i: Int -> maxOf(A[i], B[i]) }; val hi = { i: Int -> minOf(A[3 + i], B[3 + i]) }
            if (lo(j) > hi(j) || lo(l) > hi(l)) continue
            fun P(u: Double, v: Double) = DoubleArray(3).also { it[k] = c; it[j] = u; it[l] = v }
            val Q = listOf(P(lo(j), lo(l)), P(hi(j), lo(l)), P(hi(j), hi(l)), P(lo(j), hi(l))).mapNotNull { host.project(it) }
            if (Q.size == 4) out.add(SkyMarks.Poly(Q, 0xFF22C55EL, 2.5, fill = 0x4722C55EL, closed = true))
        }
        return out
    }
    fun setStuck(id: Int, target: Int, ax: Int, sg: Int) { stuck[id] = Triple(target, ax, sg) }

    companion object {
        const val DOUBLE_MS = 350L   // double tap
        const val DOUBLE_PX = 50.0
        const val LOCK_MS = 900L     // HANDOFF 4: lock hold
        const val PRESS_MS = 450L    // still on a stuck body: Push to cut
        const val QUICK_MS = 300L    // HANDOFF 4: quick tap for group
        const val QUICK_PX = 10.0
        const val PATH_PX = 140.0    // one stroke this long from a held body = Follow path
        const val CUT_MIN = 0.2      // mm (HTML 0.02 units)

        fun slen(s: List<DoubleArray>): Double { var l = 0.0; for (i in 1 until s.size) l += hypot(s[i][0] - s[i - 1][0], s[i][1] - s[i - 1][1]); return l }

        /** HTML isCross: the last two strokes are straight (end to end over 20 px, over 0.8 of their length) and cross in
         *  their middle parts (0.15..0.85 of each) at more than 0.6 rad. */
        fun isCross(st: List<List<DoubleArray>>): Boolean {
            if (st.size < 2) return false
            val a = st[st.size - 2]; val b = st[st.size - 1]
            fun ok(s: List<DoubleArray>): Boolean { val d = hypot(s.last()[0] - s[0][0], s.last()[1] - s[0][1]); return d > 20 && d / slen(s).let { if (it == 0.0) 1.0 else it } > 0.8 }
            if (!ok(a) || !ok(b)) return false
            val p = a[0]; val r = doubleArrayOf(a.last()[0] - p[0], a.last()[1] - p[1])
            val q = b[0]; val u = doubleArrayOf(b.last()[0] - q[0], b.last()[1] - q[1])
            val den = r[0] * u[1] - r[1] * u[0]
            if (abs(den) < 1e-6) return false
            val t = ((q[0] - p[0]) * u[1] - (q[1] - p[1]) * u[0]) / den
            val v = ((q[0] - p[0]) * r[1] - (q[1] - p[1]) * r[0]) / den
            val ang = kotlin.math.acos(min(1.0, abs(r[0] * u[0] + r[1] * u[1]) / (hypot(r[0], r[1]) * hypot(u[0], u[1]))))
            return t > 0.15 && t < 0.85 && v > 0.15 && v < 0.85 && ang > 0.6
        }

        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun unit(a: DoubleArray): DoubleArray { val l = sqrt(dot(a, a)).let { if (it == 0.0) 1.0 else it }; return DoubleArray(3) { a[it] / l } }
        /** a x b, 4 x 4 column-major. */
        fun mul(a: DoubleArray, b: DoubleArray) = DoubleArray(16) { i -> val c = i / 4; val r = i % 4; (0..3).sumOf { a[it * 4 + r] * b[c * 4 + it] } }
        fun turnedBox(B: SkyContact.Box, m: DoubleArray): SkyContact.Box {
            val pts = (0..7).map { i -> SsMove.apply(m, doubleArrayOf(if (i and 1 != 0) B.b[0] else B.a[0], if (i and 2 != 0) B.b[1] else B.a[1], if (i and 4 != 0) B.b[2] else B.a[2])) }
            return SkyContact.Box(DoubleArray(3) { k -> pts.minOf { it[k] } }, DoubleArray(3) { k -> pts.maxOf { it[k] } })
        }
    }
}

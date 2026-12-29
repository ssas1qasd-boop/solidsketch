package com.solidsketchapp.app

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.geometry.Offset
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Points shaped by a finger, one after another, for a recorded build (docs/CLAY.md "By touch"): for a list of points and the
 * places they have to go to, the view turns square on to the drawing it can best be done on and close to the points, and for
 * each point the finger taps it, pulls its X, Y or Z arrow by the distance it lacks, and taps it again to let it go.
 * Every pick and every move is a touch on the window, as a hand's; this class only looks where to touch. Debug builds only.
 */
class HandShaper(private val hand: Hand, private val root: View, private val cam: DoubleArray, private val redraw: () -> Unit, private val clay: () -> ClayTool?) {
    private class Point(val id: Int, val n: Int, val to: DoubleArray) { var tries = 0; var touched = false; var scale = 0.0 }
    /** A view square on: its angles and the two axes that lie in it. */
    private class Look(val name: String, val yaw: Double, val pitch: Double, val across: Int, val up: Int) {
        val eye = doubleArrayOf(cos(pitch) * cos(yaw), cos(pitch) * sin(yaw), sin(pitch))
    }
    private val looks = listOf(Look("top", -PI / 2, PI / 2, 0, 1), Look("bottom", -PI / 2, -PI / 2, 0, 1), Look("front", -PI / 2, 0.0, 0, 2),
        Look("back", PI / 2, 0.0, 0, 2), Look("right", 0.0, 0.0, 1, 2), Look("left", PI, 0.0, 1, 2))
    /** Views from a corner, only to pick in: no two points of a round or mirrored part lie behind one another there. */
    private val slants = listOf(0.6, -0.6, 1.1, -1.1).flatMap { t -> (0..7).map { k -> Look("corner", (20 + 45 * k) * PI / 180, t, 0, 1) } }
    private val dn get() = hand.dn
    private val w get() = root.width / dn.toDouble()
    private val h get() = root.height / dn.toDouble()
    private val free get() = doubleArrayOf(88.0, 350.0, w - 88, h - 370)  // dp: where a point may lie so that its arrows are free of the caption and the buttons
    private var drags = 0; private var taps = 0; private var total = 0; private var tool: ClayTool? = null

    // picking faces or edges, one tap each: what has to be picked at the end; null: points are being moved
    private var want: Set<Int>? = null
    private fun parts(id: Int) = tool!!.let { c -> when (c.mode) { ClayRules.POINTS -> intArrayOf(id); ClayRules.EDGES -> c.cage.edges[id]; else -> c.cage.faces[id] } }
    private fun x(id: Int, k: Int) = parts(id).let { q -> q.sumOf { tool!!.cage.x(it, k) } / q.size }
    private fun spot(id: Int) = DoubleArray(3) { x(id, it) }
    private fun normal(id: Int) = if (tool!!.mode == ClayRules.FACES) tool!!.cage.faceNormals[id] else DoubleArray(3) { k -> parts(id).let { q -> q.sumOf { tool!!.cage.pointNormals[it][k] } / q.size } }

    /** loops|pick, then faces' numbers or edges as pairs of points: each tapped; loops: only one edge of every whole loop (the Loop button takes the rest). */
    fun pick(a: List<String>, done: (Boolean, String) -> Unit) {
        val c = clay() ?: return done(false, "no Clay session"); tool = c
        val v = a.drop(1).map { it.toInt() }
        val w = if (c.mode == ClayRules.EDGES) v.chunked(2).mapNotNullTo(LinkedHashSet<Int>()) { c.cage.edge(it[0], it[1]) } else v.toCollection(LinkedHashSet<Int>())
        hand.onlyDown = true; hand.dot2 = null
        val go = LinkedHashSet<Int>()
        if (a[0] == "loops") {
            val rest = w.toMutableSet()
            for (e in w) if (e in rest) { val l = ClayRules.loop(c.cage, e); if (l.size > 3 && w.containsAll(l)) { rest.removeAll(l); go.add(l.maxByOrNull { q -> looks.maxOf { SceneRules.dot(normal(q), it.eye) } }!!) } }
            want = go
        } else { go.addAll(w - c.sel); go.addAll(c.sel - w); want = w }
        fun end(by: String) {
            val off = (want!! - c.sel).size + (c.sel - want!!).size
            if (off > 0) c.pick(want!!)
            hand.tag = ""; redraw(); done(true, "${c.sel.size} picked, $taps taps$by" + if (off > 0) " UNTOUCHED $off" else "")
        }
        if (go.size > 120) return end(" TOO MANY ${go.size}")
        total = go.size
        pass(go.mapIndexed { k, id -> Point(id, k + 1, spot(id)) }, 0) { end("") }
    }

    /** first number, count of all, then id x y z… */
    fun run(a: List<String>, done: (Boolean, String) -> Unit) {
        if (a[0] == "loops" || a[0] == "pick") return pick(a, done)
        val c = clay() ?: return done(false, "no Clay session"); tool = c
        val first = a[0].toInt(); total = a[1].toInt()
        val all = a.drop(2).chunked(4).mapIndexed { k, v -> Point(v[0].toInt(), first + k, DoubleArray(3) { v[1 + it].toDouble() }) }
        val t0 = SystemClock.uptimeMillis()
        hand.onlyDown = true; hand.dot2 = null
        pass(all, 0) {
            c.goal = null; hand.tag = ""; redraw()
            val off = all.map { p -> (0..2).maxOf { abs(p.to[it] - c.cage.x(p.id, it)) } }
            val left = all.filter { lacks(it, 100.0).isNotEmpty() && !it.touched || (0..2).any { k -> abs(it.to[k] - c.cage.x(it.id, k)) > 0.0505 } }
            done(true, "%d points, %d taps, %d drags, %.0f s, worst axis %.4f mm, LEFT %s".format(Locale.US, all.size, taps, drags, (SystemClock.uptimeMillis() - t0) / 1000.0, off.maxOrNull() ?: 0.0, left.map { it.id }).replace(", LEFT []", ""))
        }
    }

    /** The axes [p] still lacks half a step or more on. */
    private fun lacks(p: Point, perMm: Double) = want?.let { if ((p.id in it) == (p.id in tool!!.sel)) emptyList() else listOf(0, 1, 2) } ?: (0..2).filter { abs(p.to[it] - tool!!.cage.x(p.id, it)) > 0.5 / perMm + 1e-6 }

    private fun scaleFor(p: Point, l: Look, base: Double): Double {
        val f = free
        val dx = abs(p.to[l.across] - x(p.id, l.across)); val dy = abs(p.to[l.up] - x(p.id, l.up))
        return min(base, min((f[2] - f[0] - 4) / max(dx, 1e-9), (f[3] - f[1] - 4) / max(dy, 1e-9)))
    }

    /** The view straight against [n]; null: the normals it stands for have no common side. */
    private fun facing(n: DoubleArray): Look? {
        val u = SceneRules.unit(n) ?: return null
        if (SceneRules.dot(n, n) < 0.25) return null
        val near = looks.maxByOrNull { SceneRules.dot(u, it.eye) }!!
        return Look("facing", if (hypot(u[0], u[1]) < 1e-3) -PI / 2 else atan2(u[1], u[0]), asin(u[2].coerceIn(-1.0, 1.0)), near.across, near.up)
    }

    /** One round over what is left: nearer each time for points that lie too close to others to be tapped. */
    private fun pass(all: List<Point>, round: Int, then: () -> Unit) {
        val c = tool!!
        val todo = all.filter { p -> lacks(p, if (p.touched) c.arrowSteps(p.scale) else 100.0).isNotEmpty() }
        if (todo.isEmpty() || round == ZOOM.size) return then()
        val base = if (want != null) ZOOM[round] / 2 else ZOOM[round]
        if (want == null && round >= TURN) { Log.i("SSHAND", "turning with ${todo.size} in hand"); return turned(todo, base) { pass(all, round + 1, then) } }
        // each point to the views that show it from outside and hold the arrows it needs; the fewest views
        val by = LinkedHashMap<Look, ArrayList<Point>>()
        val mean = if (want != null) facing(DoubleArray(3) { k -> todo.sumOf { normal(it.id)[k] } / todo.size }) else null  // along what is to be picked: into a pipe, to its end
        for (p in todo) {
            val need = lacks(p, 100.0); val n = normal(p.id)
            fun sight(l: Look) = SceneRules.dot(n, l.eye)
            val one = looks.filter { l -> need.all { it == l.across || it == l.up } }.maxByOrNull { sight(it) }
            val use = if (want != null) listOf(looks.sortedByDescending { sight(it) }.let { q -> when (round / 2) { 0 -> q[0]; 1 -> mean ?: q[1]; 2 -> facing(n) ?: q[1]; 3 -> q[1]; else -> q[2] } }) else if (one != null && (sight(one) > 0.12 || round % 2 == 1)) listOf(one) else {
                val a = looks.filter { l -> need.any { it == l.across || it == l.up } }.sortedByDescending { sight(it) }
                val f = a.first(); val rest = need.filter { it != f.across && it != f.up }
                if (rest.isEmpty()) listOf(f) else listOfNotNull(f, a.firstOrNull { l -> rest.all { it == l.across || it == l.up } })
            }
            for (l in use) by.getOrPut(l) { ArrayList() }.add(p)
        }
        val list = by.entries.sortedBy { looks.indexOf(it.key) }
        fun next(i: Int) { if (i == list.size) pass(all, round + 1, then) else view(list[i].key, list[i].value, base) { next(i + 1) } }
        next(0)
    }

    /** The view [l] with [mid] in the middle of the free part, [s] dp a mm. */
    private fun frame(l: Look, mid: DoubleArray, s: Double): DoubleArray? {
        val f = free; val to = cam.copyOf()
        for (k in 9..12) to[k] = 0.0
        to[4] = l.yaw; to[5] = l.pitch; to[SsView.ORTHO] = 1.0
        for (k in 0..2) to[k] = mid[k]
        to[SsView.DIST] = to[SsView.DIST] / (SsView.worldPerPx(to, null) * s)  // s dp a mm
        val a = SsView.project(to, mid) ?: return null
        val j = Array(3) { k -> SsView.project(to, mid.copyOf().also { it[k] += 1.0 })?.let { doubleArrayOf(it[0] - a[0], it[1] - a[1]) } ?: return null }  // dp for a mm along each axis
        val u = a[0] - (f[0] + f[2]) / 2; val v = a[1] - (f[1] + f[3]) / 2
        val xx = j.sumOf { it[0] * it[0] }; val yy = j.sumOf { it[1] * it[1] }; val xy = j.sumOf { it[0] * it[1] }; val det = xx * yy - xy * xy
        if (det < 1e-12) return null
        for (k in 0..2) to[k] += (j[k][0] * (yy * u - xy * v) + j[k][1] * (xx * v - xy * u)) / det
        return to
    }

    /** Points that lie one behind the other in every view their arrows need: each is picked in a view that shows it alone, then the view turns with it in hand. */
    private fun turned(pts: List<Point>, base: Double, then: () -> Unit) {
        val p = pts.firstOrNull() ?: return then()
        fun next() { root.post { turned(pts.drop(1), base, then) } }
        val c = tool!!; val n = normal(p.id); val was = cam.copyOf(); var from: DoubleArray? = null
        for (z in listOf(base, base * 3)) for (l in (looks + slants).sortedByDescending { SceneRules.dot(n, it.eye) }) if (from == null) {
            val t = frame(l, spot(p.id), z) ?: continue
            t.copyInto(cam); if (place(p) != null) from = t
        }
        was.copyInto(cam)
        val first = from ?: run { Log.w("SSHAND", "nowhere alone ${p.id}"); return next() }
        fly(first) {
            val at = place(p)
            if (at == null) next() else { c.goal = p.to; say(p, ""); taps++; tap(at) {
                if (c.sel != setOf(p.id)) { Log.w("SSHAND", "took ${c.sel} for ${p.id}"); return@tap letGo(p, 2) { next() } }
                p.touched = true
                fun turn(i: Int) {
                    val need = lacks(p, if (i == 0) 100.0 else c.arrowSteps(p.scale))
                    if (need.isEmpty() || i == 4) return letGo(p, 2) { next() }
                    val l = looks.filter { it.across in need || it.up in need }.maxByOrNull { q -> (if (need.all { it == q.across || it == q.up }) 10.0 else 0.0) + SceneRules.dot(n, q.eye) }!!
                    val s = scaleFor(p, l, base); val v = frame(l, DoubleArray(3) { (x(p.id, it) + p.to[it]) / 2 }, s) ?: return letGo(p, 2) { next() }
                    p.scale = s; fly(v) { c.goal = p.to; say(p, ""); pulls(p, l) { turn(i + 1) } }
                }
                turn(0)
            } }
        }
    }

    /** All of [pts] in the view [l], window after window. */
    private fun view(l: Look, pts: List<Point>, base: Double, then: () -> Unit) {
        val c = tool!!; val f = free
        val left = ArrayList(pts.filter { p -> lacks(p, 100.0).any { it == l.across || it == l.up } })
        fun step() {
            left.removeAll { p -> lacks(p, 100.0).none { it == l.across || it == l.up } }
            if (left.isEmpty()) return then()
            // the window: from the leftmost, lowest point on, as many as fit at the scale the first one needs
            fun u(p: Point, end: Boolean, k: Int) = if (end) p.to[k] else x(p.id, k)
            val x0 = left.minOf { min(u(it, false, l.across), u(it, true, l.across)) }
            val seed = left.minByOrNull { min(u(it, false, l.across), u(it, true, l.across)) - x0 + 0.35 * u(it, false, l.up) }!!
            val s = scaleFor(seed, l, base); val ww = (f[2] - f[0]) / s; val hh = (f[3] - f[1]) / s
            val a0 = min(u(seed, false, l.across), u(seed, true, l.across)) - 1 / s; val b = listOf(u(seed, false, l.up), u(seed, true, l.up)); val b0 = b.min() - 1 / s
            fun fits(p: Point, lo: Double) = scaleFor(p, l, base) >= s * 0.999 && scaleFor(p, l, base) <= s * 1.6 && listOf(false, true).all { e -> u(p, e, l.across).let { it >= a0 && it <= a0 + ww } && u(p, e, l.up).let { it >= lo && it <= lo + hh } }
            // of the windows that hold the seed the one with the most points
            val lo = (0..4).map { b0 - (hh - (b.max() - b.min()) - 2 / s) * it / 4 }.maxByOrNull { q -> left.count { fits(it, q) } }!!
            val inside = left.filter { it === seed || fits(it, lo) }
            left.removeAll(inside.toSet())
            // the middle of what is in it, in the middle of the free part
            val xs = inside.flatMap { p -> listOf(u(p, false, l.across), u(p, true, l.across)) }; val ys = inside.flatMap { p -> listOf(u(p, false, l.up), u(p, true, l.up)) }
            val mid = DoubleArray(3) { k -> inside.sumOf { x(it.id, k) } / inside.size }
            mid[l.across] = (xs.min() + xs.max()) / 2; mid[l.up] = (ys.min() + ys.max()) / 2
            val to = frame(l, mid, s) ?: run { Log.w("SSHAND", "no view ${l.name}"); return step() }
            // could a finger take any of them there?
            val was = cam.copyOf(); to.copyInto(cam); val now = c.screen(); val can = inside.filter { place(it, now) != null }; was.copyInto(cam)
            for (p in inside) if (p !in can) p.tries++
            if (can.isEmpty()) return step()
            fly(to) {
                Log.i("SSHAND", "view ${l.name} ${can.size} of ${inside.size} at %.1f dp/mm".format(Locale.US, s))
                val rest = ArrayList(can); var last = doubleArrayOf(f[0], f[3])
                fun one() {
                    val p = rest.minByOrNull { q -> SsView.project(cam, spot(q.id))?.let { hypot(it[0] - last[0], it[1] - last[1]) } ?: 1e9 } ?: return step()
                    rest.remove(p); SsView.project(cam, spot(p.id))?.let { last = it }
                    p.scale = s; carry(p, l) { one() }
                }
                one()
            }
        }
        step()
    }

    /** Where a tap takes [p] and no other point; null: nowhere. */
    private fun place(p: Point, s: DoubleArray = tool!!.screen()): DoubleArray? {
        val c = tool!!; val q = SsView.project(cam, spot(p.id)) ?: return null
        if (c.mode == ClayRules.POINTS) for (j in 0 until c.cage.nv) if (j != p.id && abs(s[2 * j] - q[0]) < 3 && abs(s[2 * j + 1] - q[1]) < 3 && c.canSee(j) == c.canSee(p.id)) return null  // right behind one another: not a finger's to choose
        if (c.under(q[0], q[1], s) == p.id) return q
        for (r in listOf(5.0, 10.0, 16.0)) for (k in 0..7) { val x = q[0] + r * cos(k * PI / 4); val y = q[1] + r * sin(k * PI / 4); if (c.under(x, y, s) == p.id) return doubleArrayOf(x, y) }
        return null
    }

    /** A place in the free part where a tap takes nothing and no arrow is near; null: there is none. */
    private fun empty(): DoubleArray? {
        val c = tool!!; val s = c.screen(); val t = c.target() ?: return null
        for (y in (free[1].toInt()..free[3].toInt() step 40)) for (x in (30..(w - 70).toInt() step 40)) if (c.under(x.toDouble(), y.toDouble(), s) < 0 && c.mover.hit(t, x.toDouble(), y.toDouble()) == null) return doubleArrayOf(x.toDouble(), y.toDouble())
        return null
    }

    private fun say(p: Point, text: String) {
        val q = SsView.project(cam, spot(p.id)) ?: return
        hand.tag = "${p.n} / $total" + (if (text.isEmpty()) "" else "   $text")
        hand.tagAt = Offset((q[0] - 60).coerceIn(8.0, w - 230).toFloat(), (q[1] + 34).coerceIn(262.0, h - 330).toFloat())
    }

    private fun carry(p: Point, l: Look, then: () -> Unit) {
        val c = tool!!; val at = place(p) ?: run { p.tries++; return then() }
        if (want != null) { say(p, ""); taps++; return tap(at) { p.tries++; then() } }
        c.goal = p.to; say(p, "")
        taps++
        tap(at) {
            if (c.sel != setOf(p.id)) { Log.w("SSHAND", "took ${c.sel} for ${p.id}"); return@tap letGo(p, 0, then) }
            p.touched = true
            pulls(p, l) { letGo(p, 0, then) }
        }
    }

    /** The picked point pulled by the arrows that lie in the view [l]. */
    private fun pulls(p: Point, l: Look, then: () -> Unit) {
        val c = tool!!
        val axes = listOf(l.across, l.up).sortedByDescending { abs(p.to[it] - c.cage.x(p.id, it)) }
        fun pull(i: Int, again: Int) {
            if (i == axes.size) return then()
            val k = axes[i]; val d = p.to[k] - c.cage.x(p.id, k); val t = c.target()!!
            if (abs(d) <= 0.5 / c.arrowSteps(1 / SsView.worldPerPx(cam, t.center)) + 1e-6 || again == 3) return pull(i + 1, 0)
            val g = GRIPS.firstNotNullOfOrNull { r ->
                val s0 = r * c.mover.gizmoWpp(t)
                val a = SsView.project(cam, t.center.copyOf().also { it[k] += s0 }); val b = SsView.project(cam, t.center.copyOf().also { it[k] += s0 + d })
                val m = a?.let { c.mover.hit(t, it[0], it[1]) }
                if (a != null && b != null && m != null && m.mode == Mover.AXIS && m.k == k && listOf(a, b).all { it[0] in 6.0..w - 6 && it[1] in 130.0..h - 120 }) Pair(a, b) else null
            } ?: run { Log.w("SSHAND", "no grip ${p.id} ${"XYZ"[k]}"); return pull(i + 1, 0) }
            val from = c.cage.x(p.id, k); drags++
            drag(g.first, g.second, { say(p, "%s %+.2f mm".format(Locale.US, "XYZ"[k], c.cage.x(p.id, k) - from)) }) { pull(i, again + 1) }
        }
        pull(0, 0)
    }

    /** The finger taps the picked point once more: it lets it go. */
    private fun letGo(p: Point, again: Int, then: () -> Unit) {
        val c = tool!!
        if (c.sel.isEmpty()) return then()
        if (again == 4) { Log.w("SSHAND", "still ${c.sel}"); c.pick(emptyList()); return then() }
        val i = c.sel.first(); taps++
        if (again >= 2) empty()?.let { q -> return tap(q) { letGo(p, again + 1, then) } }  // a tap on nothing lets go too
        tap(place(Point(i, 0, p.to)) ?: SsView.project(cam, spot(i)) ?: return then()) { letGo(p, again + 1, then) }
    }

    private fun send(action: Int, t: Long, o: Offset) {
        hand.dot = o; hand.down = action != MotionEvent.ACTION_UP
        val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, o.x, o.y, 0); e.source = InputDevice.SOURCE_TOUCHSCREEN
        try { root.dispatchTouchEvent(e) } finally { e.recycle() }
    }
    private fun px(p: DoubleArray) = Offset((p[0] * dn).toFloat(), (p[1] * dn).toFloat())
    private fun later(ms: Long, f: () -> Unit) { root.postDelayed(f, ms) }

    /** The finger goes to [p] as a hand does: longer for a longer way. */
    private fun reach(p: Offset, then: () -> Unit) { val a = hand.dot ?: p; later((90 + 0.35 * hypot(p.x - a.x, p.y - a.y) / dn).toLong().coerceAtMost(320), then) }

    private fun tap(at: DoubleArray, then: () -> Unit) { val p = px(at); reach(p) { hand.touched(p.x, p.y); val t = SystemClock.uptimeMillis(); send(MotionEvent.ACTION_DOWN, t, p); later(110) { send(MotionEvent.ACTION_UP, t, p); later(90, then) } } }

    /** Down on [a], to [b], a moment's rest, up. A short way goes a little too far first and back: an arrow only follows a finger that has moved. */
    private fun drag(a: DoubleArray, b: DoubleArray, moved: () -> Unit, then: () -> Unit) {
        val p = px(a); val q = px(b); val l = hypot(b[0] - a[0], b[1] - a[1])
        val short = l < 9
        val over = if (!short) q else Offset(p.x + ((b[0] - a[0]) / max(l, 1e-6) * 11 * dn).toFloat(), p.y + ((b[1] - a[1]) / max(l, 1e-6) * 11 * dn).toFloat())
        val ms = 230 + 2.2 * min(l, 330.0)
        reach(p) {
            val t = SystemClock.uptimeMillis(); send(MotionEvent.ACTION_DOWN, t, p)
            fun way(from: Offset, to: Offset, dur: Double, next: () -> Unit) {
                val t1 = SystemClock.uptimeMillis()
                fun step() {
                    val s = ((SystemClock.uptimeMillis() - t1) / dur).coerceIn(0.0, 1.0); val k = (s * s * (3 - 2 * s)).toFloat()
                    send(MotionEvent.ACTION_MOVE, t, Offset(from.x + (to.x - from.x) * k, from.y + (to.y - from.y) * k)); moved()
                    if (s < 1) later(16) { step() } else next()
                }
                step()
            }
            later(70) { way(p, over, ms) { if (!short) later(110) { send(MotionEvent.ACTION_UP, t, q); later(60, then) } else way(over, q, 160.0) { later(110) { send(MotionEvent.ACTION_UP, t, q); later(60, then) } } } }
        }
    }

    private fun fly(to: DoubleArray, then: () -> Unit) {
        val a = cam.copyOf(); hand.tag = ""; tool?.goal = null
        var turn = to[4] - a[4]; while (turn > PI) turn -= 2 * PI; while (turn < -PI) turn += 2 * PI
        cam[SsView.ORTHO] = 1.0; for (k in 9..12) cam[k] = 0.0
        val ms = if (abs(turn) + abs(to[5] - a[5]) > 0.1) 900.0 else 420.0; val t0 = SystemClock.uptimeMillis()
        fun step() {
            val s = ((SystemClock.uptimeMillis() - t0) / ms).coerceIn(0.0, 1.0); val k = s * s * (3 - 2 * s)
            for (i in 0..2) cam[i] = a[i] + (to[i] - a[i]) * k
            cam[4] = a[4] + turn * k; cam[5] = a[5] + (to[5] - a[5]) * k; cam[SsView.DIST] = a[SsView.DIST] * Math.pow(to[SsView.DIST] / a[SsView.DIST], k)
            redraw()
            if (s < 1) later(16) { step() } else { to.copyInto(cam); redraw(); later(150, then) }
        }
        step()
    }

    private companion object {
        val ZOOM = doubleArrayOf(21.0, 21.0, 45.0, 45.0, 95.0, 95.0, 220.0, 220.0, 95.0, 300.0)  // dp a mm, round by round
        const val TURN = 8  // from this round on a point is picked in one view and pulled in another
        val GRIPS = listOf(62.0, 54.0, 70.0, 46.0, 38.0)
    }
}

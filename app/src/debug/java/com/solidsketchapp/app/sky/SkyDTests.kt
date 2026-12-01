package com.solidsketchapp.app.sky

import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsNative
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * M10 K7 / K8 emulator checks (agent D; `sky d <case>` test commands, plan words k7 and k8): every gesture is played with
 * real multi-pointer MotionEvents (SkyController.replay), as in the HTML videos 35 to 45, on two boxes: A (20 x 16 x 30,
 * at the origin) and B (8 x 8 x 10, 30 mm to its +X side). [done] gets ok and what happened.
 */
class SkyDTests(private val c: SkyController, private val h: SkyBodyTools.Host, private val th: SkyTests.Host) {
    private fun f1(x: Double) = String.format(Locale.US, "%.2f", x)
    private fun named(n: String) = h.bodies().firstOrNull { it.name == n && !it.hidden }
    private fun bx(b: Extruder.Body?) = b?.bounds?.joinToString(",") { f1(it) } ?: "none"
    private fun tools() = c.bodies!!

    /** A finger trace in dp (SkyController.replay's format). */
    private inner class G {
        val ev = JSONArray()
        var t = 0L
        fun e(type: String, id: Int, p: DoubleArray) { ev.put(JSONObject().put("t", t).put("type", type).put("id", id).put("x", p[0]).put("y", p[1])) }
        fun down(id: Int, p: DoubleArray) = e("down", id, p)
        fun up(id: Int, p: DoubleArray) = e("up", id, p)
        fun pause(ms: Long) { t += ms }
        fun path(id: Int, pts: List<DoubleArray>, dt: Long = 16) { for (p in pts) { e("move", id, p); t += dt } }
        fun drag(id: Int, pts: List<DoubleArray>, hold: Long = 60, dt: Long = 16) { down(id, pts[0]); pause(hold); path(id, pts.drop(1), dt); pause(60); up(id, pts.last()) }
        fun play(files: File, then: (String) -> Unit) {
            val f = File(files, "sky-d.json")
            f.writeText(JSONObject().put("w", c.viewW()).put("h", c.viewH()).put("events", ev).toString())
            c.replay(f, then)
        }
    }

    private fun scr(p: DoubleArray) = h.project(p) ?: doubleArrayOf(0.0, 0.0)
    private fun centre(b: Extruder.Body) = b.bounds.let { doubleArrayOf((it[0] + it[3]) / 2, (it[1] + it[4]) / 2, (it[2] + it[5]) / 2) }
    /** A point of [b] a finger can grab: its centre if that picks it, else the middle of a face of its box that does (a
     *  body beside a taller one can be behind it at its centre: run 46388380365, slide step 3 grabbed A). */
    private fun grab(b: Extruder.Body): DoubleArray {
        val c = centre(b); val bb = b.bounds
        val cands = mutableListOf(c)
        for (k in 0..2) for (e in intArrayOf(k, 3 + k)) cands += c.copyOf().also { it[k] = bb[e] + (c[k] - bb[e]) * 0.02 }
        for (q in cands) { val s = scr(q); if (h.pickPoint(s[0], s[1])?.first?.id == b.id) return q }
        return c
    }
    /** Screen points of the world segment from [a] by [d], [n] steps. */
    private fun line(a: DoubleArray, d: DoubleArray, n: Int = 30) = (0..n).map { k -> scr(DoubleArray(3) { a[it] + d[it] * k / n }) }
    private fun lin(a: DoubleArray, b: DoubleArray, n: Int = 20) = (0..n).map { k -> doubleArrayOf(a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n) }
    /** A point on empty space near the top right of the view. */
    private fun emptyPt(): DoubleArray {
        for (y in listOf(150.0, 200.0, 260.0, 320.0)) for (x in listOf(c.viewW() - 90, c.viewW() - 150, 90.0)) if (h.pickPoint(x, y) == null) return doubleArrayOf(x, y)
        return doubleArrayOf(c.viewW() - 60, 120.0)
    }
    private fun key(k: Char) = c.ink.key(k, c.viewW() / 2, c.viewH() / 2)

    fun run(args: List<String>, files: File, done: (Boolean, String) -> Unit) {
        val A = named("Sky A"); val B = named("Sky B")
        when (args.getOrNull(0)) {
            // bug 3 (rec2): a column 20 x 20 x 40 and a thin body 2 x 20 x 12 touching its +X side at the base
            "touching" -> {
                for (b in h.bodies().filter { !it.hidden }) h.show(b.withHidden(true))
                th.add(SsNative.box(-10.0, -10.0, 0.0, 20.0, 20.0, 40.0), "Sky A")
                th.add(SsNative.box(10.0, -10.0, 0.0, 2.0, 20.0, 12.0), "Sky T")
                done(true, "A ${bx(named("Sky A"))} T ${bx(named("Sky T"))} stuck ${named("Sky T")?.let { tools().stuckTo(it.id) }}")
            }
            "setup" -> {
                for (b in h.bodies().filter { it.name.startsWith("Sky ") || it.name.startsWith("Path") || it.name.startsWith("Bridge") }) h.remove(b.id)
                // The plan opens crankshaft.ss first: its "Extrusion 1" (x -193..157, z 5..115) covers A and B, so every
                // touch on them picked the crankshaft (run 46362273375). The HTML scene holds only these bodies: hide the
                // rest (hidden = not drawn, not picked, no contact; like the K2 plan's only-last), so fit frames A and B.
                for (b in h.bodies().filter { !it.hidden }) h.show(b.withHidden(true))
                th.add(SsNative.box(-10.0, -8.0, 0.0, 20.0, 16.0, 30.0), "Sky A")
                th.add(SsNative.box(30.0, -4.0, 0.0, 8.0, 8.0, 10.0), "Sky B")
                done(true, "A ${bx(named("Sky A"))} B ${bx(named("Sky B"))}")
            }
            "state" -> done(true, "A ${bx(A)} ops ${A?.sky?.joinToString { it.name }} · B ${bx(B)} ops ${B?.sky?.joinToString { it.name }} stuck ${B?.let { tools().stuckTo(it.id) }} · bodies ${h.bodies().count { !it.hidden }}")
            // K7 video 45: M then V; lift B 5 mm (whole 0.1 mm steps), a free drag on its level, then along X into A: it stops at
            // A's +X side and sticks there (exact gap closed on release)
            "move" -> {
                if (A == null || B == null) return done(false, "no setup")
                key('M'); key('V')
                val g = G()
                val c0 = centre(B)
                g.drag(1, line(c0, doubleArrayOf(0.0, 0.0, 5.04)), 80)
                g.play(files) { f1s ->
                    val b1 = named("Sky B")!!
                    val lift = b1.bounds[2]
                    val g2 = G()
                    val c1 = centre(b1)
                    val s0 = scr(c1)
                    g2.drag(2, lin(s0, doubleArrayOf(s0[0] + 40, s0[1] + 55)), 80)  // not along an axis: free on its level
                    g2.play(files) { f2 ->
                        val b2 = named("Sky B")!!
                        val g3 = G()
                        g3.drag(3, line(centre(b2), doubleArrayOf(-40.0, 0.0, 0.0), 40), 80)
                        g3.play(files) { f3 ->
                            val b3 = named("Sky B")!!; val a = named("Sky A")!!
                            val st = tools().stuckTo(b3.id)
                            val ok = kotlin.math.abs(lift - Math.round(lift * 10) / 10.0) < 1e-6 && lift > 4 && kotlin.math.abs(b2.bounds[2] - lift) < 1e-6 &&
                                st?.first == a.id && st.second == 0 && st.third == 1 && kotlin.math.abs(b3.bounds[0] - a.bounds[3]) < 0.05
                            done(ok, "lift bottom ${f1(lift)} · free drag bottom ${f1(b2.bounds[2])} at ${bx(b2)} · stuck $st B ${bx(b3)} A ${bx(a)} · flashes $f1s | $f2 | $f3")
                        }
                    }
                }
            }
            // K7 video 35: stuck on A's side: up the face, along past the corner onto the next side, up past the top end
            "slide" -> {
                if (A == null || B == null) return done(false, "no setup")
                if (!tools().moveArmed) { key('M'); key('V') }
                val steps = listOf(doubleArrayOf(0.0, 0.0, 8.0), doubleArrayOf(0.0, 18.0, 0.0), doubleArrayOf(0.0, 0.0, 30.0))
                val log = StringBuilder()
                fun next(i: Int) {
                    if (i == steps.size) {
                        val b = named("Sky B")!!; val st = tools().stuckTo(b.id)
                        return done(st?.second == 2 && st.third == 1 && kotlin.math.abs(b.bounds[2] - named("Sky A")!!.bounds[5]) < 0.05, "$log -> on top: $st B ${bx(b)}")
                    }
                    val g = G()
                    g.drag(10 + i, line(grab(named("Sky B")!!), steps[i], 30), 80)
                    g.play(files) { f -> val b = named("Sky B")!!; log.append("drag ${steps[i].joinToString(",") { f1(it) }}: ${tools().stuckTo(b.id)} B ${bx(b)} [$f]; "); next(i + 1) }
                }
                next(0)
            }
            // K9 video 36: B stuck on A's side slides down past A's bottom end: it goes under A (stuck to A's bottom face)
            "under" -> {
                if (A == null || B == null) return done(false, "no setup")
                if (!tools().moveArmed) { key('M'); key('V') }
                val g = G()
                g.drag(20, line(grab(named("Sky B")!!), doubleArrayOf(0.0, 0.0, -45.0), 30), 80)
                g.play(files) { f ->
                    val b = named("Sky B")!!; val a = named("Sky A")!!; val st = tools().stuckTo(b.id)
                    done(st?.second == 2 && st.third == -1 && kotlin.math.abs(b.bounds[5] - a.bounds[2]) < 0.05, "under: $st B ${bx(b)} A bottom ${f1(a.bounds[2])} [$f]")
                }
            }
            // K7 video 40: hold B, write X with another finger on empty space: B is deleted; Undo brings it back
            "delete" -> {
                if (B == null) return done(false, "no B")
                tapEmpty(files) {
                    val g = G()
                    val p = scr(centre(B)); val e = emptyPt()
                    g.down(1, p); g.pause(600)
                    g.drag(2, lin(e, doubleArrayOf(e[0] + 60, e[1] + 60)), 30, 14); g.pause(150)
                    g.drag(3, lin(doubleArrayOf(e[0] + 60, e[1]), doubleArrayOf(e[0], e[1] + 60)), 30, 14); g.pause(1300)
                    g.up(1, p)
                    val a0 = A?.bounds?.copyOf()
                    g.play(files) { f ->
                        val gone = named("Sky B") == null
                        val aKept = a0 == null || named("Sky A")?.bounds?.contentEquals(a0) == true
                        val xB = c.ink.log.lastOrNull { it.k == "X" }?.msg?.startsWith("Sky B deleted") == true
                        val back = th.undo() && named("Sky B") != null
                        done(gone && aKept && xB && back, "deleted B $gone · A kept $aKept · X names B $xB · undo brings it back $back · flashes $f")
                    }
                }
            }
            // K7 video 42: double-tap A and keep the finger still 0.9 s: locked (a Move drag on it is refused); the same again unlocks
            "lock" -> {
                if (A == null) return done(false, "no A")
                tapEmpty(files) {
                    val g = G()
                    val p = scr(centre(A))
                    lockGesture(g, p)
                    g.play(files) { f ->
                        val locked = tools().locked(named("Sky A")!!) && named("Sky B")?.let { !tools().locked(it) } != false
                        key('M'); key('V')
                        val before = named("Sky A")!!.bounds.copyOf()
                        val g2 = G(); g2.drag(5, line(centre(named("Sky A")!!), doubleArrayOf(0.0, -15.0, 0.0)), 80)
                        g2.play(files) { f2 ->
                            val still = named("Sky A")!!.bounds.contentEquals(before)
                            tapEmpty(files) {
                                val g3 = G(); lockGesture(g3, scr(centre(named("Sky A")!!)))
                                g3.play(files) { f3 ->
                                    val unlocked = !tools().locked(named("Sky A")!!)
                                    done(locked && still && unlocked, "locked $locked · a move drag refused $still · unlocked $unlocked · $f | $f2 | $f3")
                                }
                            }
                        }
                    }
                }
            }
            // K7 video 44: hold A, quick-tap B: grouped; a Move drag on A moves both
            "group" -> {
                if (A == null || B == null) return done(false, "no setup")
                tapEmpty(files) {
                    val g = G()
                    val pa = scr(centre(A)); val pb = scr(centre(B))
                    g.down(1, pa); g.pause(400); g.down(2, pb); g.pause(120); g.up(2, pb); g.pause(300); g.up(1, pa)
                    g.play(files) { f ->
                        val ga = named("Sky A")!!.sky.firstOrNull { it.type == SkyOp.GROUP }; val gb = named("Sky B")!!.sky.firstOrNull { it.type == SkyOp.GROUP }
                        key('M'); key('V')
                        val a0 = named("Sky A")!!.bounds[1]; val b0 = named("Sky B")!!.bounds[1]
                        val g2 = G(); g2.drag(4, line(centre(named("Sky A")!!), doubleArrayOf(0.0, -20.0, 0.0)), 80)
                        g2.play(files) { f2 ->
                            val da = named("Sky A")!!.bounds[1] - a0; val db = named("Sky B")!!.bounds[1] - b0
                            done(ga != null && gb != null && ga.p[0] == gb.p[0] && da < -5 && kotlin.math.abs(da - db) < 1e-6,
                                "group ${ga?.p?.get(0)} / ${gb?.p?.get(0)} · moved together A ${f1(da)} B ${f1(db)} mm · $f | $f2")
                        }
                    }
                }
            }
            "ungroup" -> {
                if (A == null || B == null) return done(false, "no setup")
                tapEmpty(files) {
                    val g = G()
                    val pa = scr(centre(A)); val pb = scr(centre(B))
                    g.down(1, pa); g.pause(400); g.down(2, pb); g.pause(120); g.up(2, pb); g.pause(300); g.up(1, pa)
                    g.play(files) { f -> done(named("Sky A")!!.sky.none { it.type == SkyOp.GROUP } && named("Sky B")!!.sky.none { it.type == SkyOp.GROUP }, "group off · $f") }
                }
            }
            // K8 video 37: B stuck to A's side; hold B still 0.45 s, push it into A, let go: A has a pocket, B springs back
            "cut" -> {
                if (A == null || B == null) return done(false, "no setup")
                tapEmpty(files) {
                    val st = tools().stuckTo(B.id) ?: return@tapEmpty done(false, "B is not stuck to A")
                    val v0 = SsNative.volume(A.mesh)
                    val dir = DoubleArray(3).also { it[st.second] = -st.third * 4.0 }
                    val g = G()
                    val pts = line(centre(B), dir, 20)
                    g.down(1, pts[0]); g.pause(700); g.path(1, pts.drop(1), 20); g.pause(200); g.up(1, pts.last())
                    g.play(files) { f ->
                        val a = named("Sky A")!!; val v1 = SsNative.volume(a.mesh)
                        val b = named("Sky B")!!
                        val sec = (0..2).filter { it != st.second }.fold(1.0) { m, k -> m * (B.bounds[3 + k] - B.bounds[k]) }
                        val near = (v0 - v1) > sec * 4.0 * 0.8 && (v0 - v1) < sec * 4.0 * 1.25
                        done(near && b.bounds.contentEquals(B.bounds) && kotlin.math.abs(SsNative.volume(b.mesh) - SsNative.volume(B.mesh)) < 1e-6,
                            "pocket ≈ B section ${f1(sec)} mm2 x 4 mm: $near · A volume ${f1(v0)} -> ${f1(v1)} mm3 (removed ${f1(v0 - v1)}) · B back ${bx(b)} · $f")
                    }
                }
            }
            // K8 video 38: hold A, drag B (stuck to it) along its swing: it turns about the contact edge in 15° steps
            "hinge" -> {
                if (A == null || B == null) return done(false, "no setup")
                tapEmpty(files) {
                    val st = tools().stuckTo(B.id) ?: return@tapEmpty done(false, "B is not stuck to A")
                    val ca = centre(A).also { it[2] = A.bounds[5] - 2 }  // near the top edge of A
                    val g = G()
                    val pa = scr(ca)
                    val cb = centre(B)
                    val up = DoubleArray(3).also { it[2] = 10.0; it[st.second] = st.third * 6.0 }
                    g.down(1, pa); g.pause(400)
                    g.drag(2, line(cb, up, 30), 60, 20); g.pause(300); g.up(1, pa)
                    g.play(files) { f ->
                        val b = named("Sky B")!!
                        val same = kotlin.math.abs(SsNative.volume(b.mesh) - SsNative.volume(B.mesh)) < 1e-3
                        val aKept = named("Sky A")!!.bounds.contentEquals(A.bounds)
                        done(!b.bounds.contentEquals(B.bounds) && same && aKept && tools().stuckTo(b.id) == null, "B ${bx(B)} -> ${bx(b)} · volume kept $same · A kept $aKept · $f")
                    }
                }
            }
            // K8 video 39: B apart from A; hold A + a finger on B (held, not a quick tap): a strut across the gap
            "bridge" -> {
                if (A == null || B == null) return done(false, "no setup")
                tapEmpty(files) {
                    val n0 = h.bodies().count { !it.hidden }
                    val g = G()
                    val pa = scr(centre(A)); val pb = scr(centre(B))
                    g.down(1, pa); g.pause(400); g.down(2, pb); g.pause(300)
                    g.path(2, lin(pb, doubleArrayOf(pb[0], pb[1] + 15), 10), 30); g.pause(300)
                    g.up(2, doubleArrayOf(pb[0], pb[1] + 15)); g.pause(200); g.up(1, pa)
                    g.play(files) { f ->
                        val br = h.bodies().lastOrNull { it.name.startsWith("Bridge") && !it.hidden }
                        val spans = br != null && kotlin.math.abs(br.bounds[0] - A.bounds[3]) < 1.0 && kotlin.math.abs(br.bounds[3] - B.bounds[0]) < 1.0 && SsNative.volume(br.mesh) > 1
                        done(h.bodies().count { !it.hidden } == n0 + 1 && spans, "bridge ${bx(br)} spans A..B $spans · $f")
                    }
                }
            }
            // K8 video 41: hold B, draw one long stroke on empty space: copies of B along it
            "path" -> {
                if (B == null) return done(false, "no B")
                tapEmpty(files) {
                    val n0 = h.bodies().count { !it.hidden }
                    val g = G()
                    val pb = scr(centre(B))
                    val y = c.viewH() * 0.82
                    var a = doubleArrayOf(40.0, y); var b = doubleArrayOf(c.viewW() - 40, y)
                    g.down(1, pb); g.pause(500); g.drag(2, lin(a, b, 40), 30, 14); g.pause(1300); g.up(1, pb)
                    g.play(files) { f ->
                        val n = h.bodies().count { !it.hidden } - n0
                        val vb = SsNative.volume(B.mesh)
                        val copies = h.bodies().filter { !it.hidden && it.name.startsWith("Path") }
                        val ok = n > 0 && copies.size == n && copies.all { kotlin.math.abs(SsNative.volume(it.mesh) - vb) < 1e-3 } && named("Sky B")?.bounds?.contentEquals(B.bounds) == true
                        done(ok, "$n copies of B (volume ${f1(vb)}) along the path, B kept · $f")
                    }
                }
            }
            // K8 video 43: anchor on empty space, a straight line across the bodies: section view on; again: off
            "section" -> {
                if (A == null) return done(false, "no A")
                tapEmpty(files) {
                    val g = G()
                    val e = emptyPt()
                    val ca = scr(centre(A))
                    val a = doubleArrayOf(ca[0] - 120, ca[1] + 20); val b = doubleArrayOf(ca[0] + 120, ca[1] - 20)
                    g.down(1, e); g.pause(500); g.drag(2, lin(a, b, 30), 30, 14); g.pause(1300); g.up(1, e)
                    g.play(files) { f -> done(h.sectionOn() == (args.getOrNull(1) != "off"), "section ${h.sectionOn()} · $f") }
                }
            }
            else -> done(false, "sky d: setup | state | move | slide | delete | lock | group | ungroup | cut | hinge | bridge | path | section")
        }
    }

    private fun lockGesture(g: G, p: DoubleArray) { g.down(1, p); g.pause(90); g.up(1, p); g.pause(150); g.down(2, p); g.pause(1200); g.up(2, p) }

    /** A tap on empty space ends the Move tool (HTML: a touch off the body), then [then]. */
    private fun tapEmpty(files: File, then: () -> Unit) {
        if (!tools().moveArmed) return then()
        val g = G(); val e = emptyPt(); g.down(9, e); g.pause(60); g.up(9, e)
        g.play(files) { then() }
    }
}

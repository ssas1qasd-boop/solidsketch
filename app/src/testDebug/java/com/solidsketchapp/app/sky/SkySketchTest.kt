package com.solidsketchapp.app.sky

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * M10 K6: the prototype's own finger sequences of videos 22-34 (tests/sky/golden/k6, from tools/sky-golden/g_sketch.py)
 * replayed through SkyInk + SkyCommands + SkySketch, on the HTML's own camera (its cam / proj / ground ported here, the
 * view taken from the trace after each step), on a virtual clock. At each mark the native sketch must hold what the
 * HTML held (__rv.getState: profile, axis, angle, height, extrude, loft, sweep path, copies) within 0.1 mm / 0.01 deg.
 */
class SkySketchTest {
    internal class Clock {
        var now = 0L
        val jobs = sortedMapOf<Long, MutableList<Pair<Any, () -> Unit>>>()
        fun later(ms: Long, r: () -> Unit): Any { val h = Any(); jobs.getOrPut(now + ms) { mutableListOf() }.add(h to r); return h }
        fun cancel(h: Any?) { for (l in jobs.values) l.removeAll { it.first === h } }
        fun runTo(t: Long) {
            while (true) {
                val k = jobs.keys.firstOrNull { it <= t && jobs[it]!!.isNotEmpty() } ?: break
                now = k; val j = jobs[k]!!.removeAt(0); j.second()
            }
            now = t
        }
    }

    /** The HTML sketch camera (block 3 cam / proj / ground), proto y up; the Cam answers in native coordinates. */
    internal class HtmlCam(val clock: Clock) : SkySketch.Cam {
        var yaw = 0.7; var pitch = 0.55; var dist = 90.0; var target = doubleArrayOf(10.0, 0.0, -5.0)
        val w = 412.0; val h = 860.0
        private fun add(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] + b[it] }
        private fun sub(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] - b[it] }
        private fun mul(a: DoubleArray, s: Double) = DoubleArray(3) { a[it] * s }
        private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        private fun norm(a: DoubleArray): DoubleArray { val l = Math.sqrt(dot(a, a)).let { if (it == 0.0) 1.0 else it }; return mul(a, 1 / l) }
        private class C(val e: DoubleArray, val f: DoubleArray, val r: DoubleArray, val u: DoubleArray, val fl: Double)
        private fun cam(): C {
            val e = add(target, doubleArrayOf(dist * cos(pitch) * sin(yaw), dist * sin(pitch), dist * cos(pitch) * cos(yaw)))
            val f = norm(sub(target, e)); val r = norm(cross(f, doubleArrayOf(0.0, 1.0, 0.0))); val u = cross(r, f)
            return C(e, f, r, u, min(w, h) * 2)
        }
        override fun ground(x: Double, y: Double): DoubleArray? {
            val c = cam()
            val d = norm(add(mul(c.f, c.fl), add(mul(c.r, x - w / 2), mul(c.u, -(y - h / 2)))))
            if (abs(d[1]) < 1e-4) return null
            val t = -c.e[1] / d[1]
            if (t <= 0) return null
            val g = add(c.e, mul(d, t))
            return doubleArrayOf(g[0], -g[2])
        }
        override fun project(p: DoubleArray): DoubleArray? {
            val c = cam(); val d = sub(doubleArrayOf(p[0], p[2], -p[1]), c.e); val z = max(0.05, dot(d, c.f))
            return doubleArrayOf(w / 2 + dot(d, c.r) * c.fl / z, h / 2 - dot(d, c.u) * c.fl / z, z)
        }
        override fun viewDir(): DoubleArray { val f = cam().f; return doubleArrayOf(f[0], -f[2], f[1]) }
        /** L4 tests: a flat face under every point: the top of a 20 x 20 box at z 10 (normal +z), outline counter-clockwise. */
        var face: DoubleArray? = null
        override fun faceAt(x: Double, y: Double): DoubleArray? = face
        override fun ray(x: Double, y: Double): DoubleArray {  // HTML rayOf, in native axes
            val c = cam(); val d = norm(add(mul(c.f, c.fl), add(mul(c.r, x - w / 2), mul(c.u, -(y - h / 2)))))
            return doubleArrayOf(c.e[0], -c.e[2], c.e[1], d[0], -d[2], d[1])
        }
        override fun size() = doubleArrayOf(w, h)
        override fun now() = clock.now
    }

    internal class Run(val sketch: SkySketch, val ink: SkyInk, val steps: MutableList<String>, val fx: MutableList<String>)

    private fun setup(clock: Clock, cam: HtmlCam): Run {
        val sketch = SkySketch(cam)
        val steps = mutableListOf<String>(); val fx = mutableListOf<String>()
        sketch.listener = object : SkySketch.Listener {
            override fun begin(label: String) { steps.add("begin $label") }
            override fun end(label: String) { steps.add("end $label") }
        }
        val effects = object : SkySketch.Effects {
            override fun save(): String { fx.add("save"); return "Save…" }
            override fun open(): String { fx.add("open"); return "Open…" }
            override fun newModel(): String { fx.add("new"); return "New" }
            override fun box(): String { fx.add("box"); return "Box" }
            override fun detach() { fx.add("detach") }
        }
        lateinit var ink: SkyInk
        val cmd = SkyCommands(object : SkyCommands.Actions {
            override fun later(ms: Long, r: () -> Unit) = clock.later(ms, r)
            override fun cancel(handle: Any?) = clock.cancel(handle)
            override fun writing() = ink.wr != null || ink.fingers.isNotEmpty()
            override fun flash(k: String, msg: String) = ink.show(k, msg, 0.0, 0.0)
            override fun undo() = "Undo"
            override fun fit() = "Fit"
            override fun topView() = "Top view"
            override fun help() = "Help"
            override fun notYet(k: String) = "notYet:$k"
            override fun nextAxis() = "Axis"
            override fun reset() = "Reset"
            override fun stl(): String { fx.add("stl"); return "STL" }
            override fun k6(k: String) = sketch.command(k, effects)
        })
        ink = SkyInk(object : SkyInk.Host {
            override fun emptyAt(x: Double, y: Double) = !sketch.hitAt(x, y)
            override fun later(ms: Long, r: () -> Unit) = clock.later(ms, r)
            override fun cancel(handle: Any?) = clock.cancel(handle)
            override fun now() = clock.now
            override fun takeOver() {}
            override fun redraw() {}
            override fun command(k: String) = cmd.run(k)
            override fun sketchDown(id: Int, x: Double, y: Double) = sketch.down(id, x, y)
            override fun sketchHolds() = sketch.tiltHold()
            override fun sketchFaces() = sketch.active && sketch.loft != 0.0 && sketch.hasRect && sketch.extra.isNotEmpty()
            override fun faceSelect(x: Double, y: Double) = sketch.faceSelect(x, y)
            override fun sketchMove(id: Int, x: Double, y: Double) { sketch.move(id, x, y) }
            override fun sketchUp(id: Int, x: Double, y: Double) { sketch.up(id, x, y) }
            override fun sketchCancel(id: Int) = sketch.cancelStroke(id)
        })
        return Run(sketch, ink, steps, fx)
    }

    private fun dir(sub: String = "k6") = listOf(File("../tests/sky/golden/$sub"), File("tests/sky/golden/$sub")).first { it.exists() }

    // proto (x, y, z) -> native (x, -z, y)
    private fun nat(a: JSONArray) = doubleArrayOf(a.getDouble(0), -a.getDouble(2), a.getDouble(1))
    private fun nat2(a: JSONArray) = nat(a).copyOf(2)

    /** The largest difference (mm, or rad for the angle) between the HTML state and the native one; [bad] gets what differs. */
    private fun compare(h: JSONObject, s: SkySketch, bad: MutableList<String>, at: String): Double {
        var worst = 0.0
        fun d(what: String, a: Double, b: Double) { val e = abs(a - b); worst = max(worst, e); if (e > 1e-4) bad.add("$at $what: html $a native $b") }
        fun pts(what: String, a: JSONArray?, b: List<DoubleArray>?) {
            val n = a?.length() ?: -1; val m = b?.size ?: -1
            if (n != m) { bad.add("$at $what: html $n points, native $m"); return }
            for (i in 0 until n) { val p = nat2(a!!.getJSONArray(i)); d("$what[$i].x", p[0], b!![i][0]); d("$what[$i].y", p[1], b[i][1]) }
        }
        val prof = h.optJSONObject("prof")
        if ((prof != null) != s.hasRect) bad.add("$at profile: html ${prof != null} native ${s.hasRect}")
        if (prof != null && s.hasRect) {
            if (prof.getString("t") != s.ptype) bad.add("$at type: html ${prof.getString("t")} native ${s.ptype}")
            if (prof.getString("l") != s.plabel) bad.add("$at label: html '${prof.getString("l")}' native '${s.plabel}'")
            pts("profile", prof.getJSONArray("p"), s.prof)
            d("profile level", prof.getJSONArray("p").getJSONArray(0).getDouble(1), s.pz)
        }
        val ax = h.optJSONObject("axis")
        if ((ax != null) != (s.axis != null)) bad.add("$at axis: html ${ax != null} native ${s.axis != null}")
        if (ax != null && s.axis != null) {
            val a = nat2(ax.getJSONArray("a")); val dd = nat2(ax.getJSONArray("d"))
            d("axis.a.x", a[0], s.axis!!.a[0]); d("axis.a.y", a[1], s.axis!!.a[1]); d("axis.d.x", dd[0], s.axis!!.d[0]); d("axis.d.y", dd[1], s.axis!!.d[1])
            d("axis.len", ax.getDouble("len"), s.axis!!.len)
            if (ax.getBoolean("cross") != s.axis!!.cross) bad.add("$at axis.cross")
        }
        d("alpha", h.getDouble("alpha"), s.alpha); d("hgt", h.getDouble("hgt"), s.hgt); d("ext", h.getDouble("ext"), s.ext); d("loft", h.getDouble("loft"), s.loft)
        pts("sweep", h.optJSONArray("sweep"), s.sweep)
        val ex = h.getJSONArray("extra")
        if (ex.length() != s.extra.size) bad.add("$at copies: html ${ex.length()} native ${s.extra.size}")
        else for (i in 0 until ex.length()) {
            pts("copy $i", ex.getJSONObject(i).getJSONArray("p"), s.extra[i].p)
            d("copy $i level", ex.getJSONObject(i).getJSONArray("p").getJSONArray(0).getDouble(1), s.extra[i].z)
        }
        val op = h.getJSONArray("opens")
        if (op.length() != s.opens.size) bad.add("$at open polylines: html ${op.length()} native ${s.opens.size}")
        return worst
    }

    internal fun replay(name: String, sub: String = "k6", until: String? = null): Triple<Run, Double, List<String>> {
        val o = JSONObject(File(dir(sub), "$name.json").readText())
        val clock = Clock(); val cam = HtmlCam(clock); val run = setup(clock, cam)
        val ev = o.getJSONArray("events"); val views = o.getJSONArray("views"); val marks = o.getJSONArray("marks")
        var vi = 0; var mi = 0; var worst = 0.0; var done = false
        val bad = mutableListOf<String>()
        fun setView(t: Long) {
            while (vi < views.length() && views.getJSONObject(vi).getLong("t") <= t) {
                val v = views.getJSONObject(vi++)
                cam.yaw = v.getDouble("yaw"); cam.pitch = v.getDouble("pitch"); cam.dist = v.getDouble("dist")
                val tg = v.getJSONArray("target"); cam.target = doubleArrayOf(tg.getDouble(0), tg.getDouble(1), tg.getDouble(2))
            }
        }
        fun marksTo(t: Long) {
            while (mi < marks.length() && marks.getJSONObject(mi).getLong("t") <= t) {
                val m = marks.getJSONObject(mi++)
                if (until != null && done) continue
                if (m.getString("what") == until) done = true
                clock.runTo(m.getLong("t"))
                worst = max(worst, compare(m.getJSONObject("state"), run.sketch, bad, m.getString("what")))
            }
        }
        for (i in 0 until ev.length()) {
            val e = ev.getJSONObject(i); val t = e.getLong("t")
            marksTo(t); clock.runTo(t); setView(t)
            val id = e.getInt("id"); val x = e.getDouble("x"); val y = e.getDouble("y")
            when (e.getString("type")) { "down" -> run.ink.down(id, x, y); "move" -> run.ink.move(id, x, y); "up" -> run.ink.up(id, x, y) }
        }
        marksTo(Long.MAX_VALUE)
        println("SKY K6 $name: worst ${"%.2e".format(worst)} · letters ${run.ink.log.map { "${it.k}=${it.msg}" }} · steps ${run.steps}")
        return Triple(run, worst, bad)
    }

    private fun check(name: String): Run {
        val (run, worst, bad) = replay(name)
        assertTrue(bad.take(12).joinToString("\n"), bad.isEmpty())
        assertTrue("worst $worst", worst < 1e-4)
        return run
    }

    @Test fun v22Rectangle() { val r = check("v22_rectangle"); assertEquals("rect", r.sketch.ptype) }
    @Test fun v23Extrude() { val r = check("v23_extrude"); assertTrue(r.steps == listOf("begin Sky: Extrude", "end Sky: Extrude")) }
    @Test fun v24Revolve() { val r = check("v24_revolve"); assertEquals(listOf("begin Sky: Revolve", "end Sky: Revolve", "begin Sky: Revolve", "end Sky: Revolve"), r.steps) }
    @Test fun v25Helical() { check("v25_helical") }
    @Test fun v26CopyRectangle() { val r = check("v26_copy_rectangle"); assertEquals(1, r.sketch.extra.size) }
    @Test fun v27Mirror2d() { val r = check("v27_mirror_2d"); assertEquals(1, r.sketch.extra.size) }
    @Test fun v28Sweep() { val r = check("v28_sweep"); assertTrue(r.sketch.solid() is SkySketch.Solid.Sweep) }
    @Test fun v29Loft() { val r = check("v29_loft"); assertTrue(r.sketch.solid() is SkySketch.Solid.Loft) }
    @Test fun v31Circle() { val r = check("v31_circle"); assertEquals(48, r.sketch.prof.size) }
    @Test fun v32Polyline() { val r = check("v32_polyline"); assertEquals(5, r.sketch.prof.size) }
    @Test fun v33Hexagon() { val r = check("v33_hexagon"); assertEquals(6, r.sketch.prof.size) }
    /** Video 48 (v3 HTML): O beside a square adds a second section; M V on it: free on its level over the square, then
     *  along z up to 19 mm (0.1 mm steps). The levels are compared too. */
    @Test fun v48MoveSketch() {
        val (run, worst, bad) = replay("v48_move_sketch_loft", "v3", until = "lifted")
        assertTrue(bad.take(12).joinToString("\n"), bad.isEmpty())
        assertTrue("worst $worst", worst < 1e-4)
        assertEquals(19.0, run.sketch.extra[0].z, 1e-9)
    }
    /** Video 48 to the end: Y with sections at different levels lofts through all of them (B / L1), Smooth by default;
     *  Y again = Straight (owner 2026-12-01), shown in the status. */
    @Test fun v48LoftThroughSections() {
        val (run, _, bad) = replay("v48_move_sketch_loft", "v3")
        assertTrue(bad.take(12).joinToString("\n"), bad.isEmpty())
        val sol = run.sketch.solid()
        assertTrue("solid $sol", sol is SkySketch.Solid.LoftM)
        sol as SkySketch.Solid.LoftM
        assertEquals(listOf(0.0, 19.0), sol.secs.map { it.z })
        assertTrue(sol.smooth)
        assertTrue(run.sketch.status(), run.sketch.status().contains("Smooth"))
        assertEquals("Loft · Straight", run.sketch.command("Y", object : SkySketch.Effects {
            override fun save() = ""; override fun open() = ""; override fun newModel() = ""; override fun box() = "" }))
        assertTrue(!(run.sketch.solid() as SkySketch.Solid.LoftM).smooth)
        assertTrue(run.sketch.status(), run.sketch.status().contains("Straight"))
    }
    /** L5 on the emulator (lf run 46615847320): M V after Y grabbed near the section's edge made a guide rail instead of
     *  moving the section; with M V armed the drag moves it. */
    @Test fun moveSketchAfterLoftNearTheEdge() {
        val clock = Clock(); val cam = HtmlCam(clock); val run = setup(clock, cam); val sk = run.sketch
        val fx = object : SkySketch.Effects { override fun save() = ""; override fun open() = ""; override fun newModel() = ""; override fun box() = "" }
        fun sq(r: Double, z: Double) = """{"p":[[$r,0],[0,$r],[-$r,0],[0,-$r]],"c":[0,0],"z":$z}"""
        sk.restoreSnapshot("""{"active":true,"hasRect":false,"prof":[],"pc":[0,0],"pz":0,"rw":0,"rh":0,"ptype":"rect","plabel":"",
            "extra":[${sq(10.0, 0.0)},${sq(20.0, 10.0)},${sq(8.0, 25.0)}],"opens":[],"alpha":0,"hgt":0,"ext":0,"loft":0,"mloft":true,"straight":false}""")
        assertTrue(sk.command("MV", fx)!!.startsWith("Move"))
        val p0 = cam.project(doubleArrayOf(9.5, 0.0, 0.0))!!; val p1 = cam.project(doubleArrayOf(9.5, 0.0, 5.0))!!
        sk.down(7, p0[0], p0[1]); clock.runTo(clock.now + 120)
        for (k in 1..39) { sk.move(7, p0[0] + (p1[0] - p0[0]) * k / 39, p0[1] + (p1[1] - p0[1]) * k / 39); clock.runTo(clock.now + 40) }
        sk.up(7, p1[0], p1[1])
        assertTrue("no rail", sk.rail == null)
        // Move took the drag (the HTML measures the lift from the section's centre, so an off-centre grab does not land on 15)
        assertTrue(sk.status() + " " + sk.extra.map { it.z }, sk.extra[0].z != 0.0 && run.steps.contains("end Sky: Move sketch"))
    }
    /** Video 46 (v3 HTML, C "lift the lid"): C, Y drag up = a straight loft; one finger holds an edge of the top (the
     *  hinge), a second drags the far side up: the top tilts (snaps at 15 deg steps, +-75). The loft's box against the
     *  HTML solid after the tilt, one history step "Sky: Tilt". */
    @Test fun v46TiltLoft() {
        val (run, worst, bad) = replay("v46_tilt_loft", "v3")
        assertTrue(bad.take(12).joinToString("\n"), bad.isEmpty())
        assertTrue("worst $worst", worst < 1e-4)
        val sk = run.sketch
        assertTrue("tilt ${sk.tilt}", abs(sk.tilt) > 0.1)
        val m = JSONObject(File(dir("v3"), "v46_tilt_loft.json").readText()).getJSONArray("marks").let { it.getJSONObject(it.length() - 1) }.getJSONObject("solid")
        val pts = (sk.solid() as SkySketch.Solid.Loft).let { l -> l.bottom.p.map { doubleArrayOf(it[0], it[1], 0.0) } + sk.topPts() }
        for (k in 0..2) {
            assertEquals("min $k", m.getJSONArray("min").getDouble(k), pts.minOf { it[k] }, 0.05)
            assertEquals("max $k", m.getJSONArray("max").getDouble(k), pts.maxOf { it[k] }, 0.05)
        }
        assertTrue(run.steps.toString(), run.steps.contains("begin Sky: Tilt") && run.steps.contains("end Sky: Tilt"))
    }
    /** The HTML solid's box at mark [what] of golden [name] against [pts] (native), within 0.05 mm. */
    private fun boxLike(name: String, what: String, pts: List<DoubleArray>) {
        val ms = JSONObject(File(dir("v3"), "$name.json").readText()).getJSONArray("marks")
        val m = (0 until ms.length()).map { ms.getJSONObject(it) }.first { it.getString("what") == what }.getJSONObject("solid")
        for (k in 0..2) {
            assertEquals("$what min $k", m.getJSONArray("min").getDouble(k), pts.minOf { it[k] }, 0.05)
            assertEquals("$what max $k", m.getJSONArray("max").getDouble(k), pts.maxOf { it[k] }, 0.05)
        }
    }
    /** Video 47 (D): O on the tilted top face = a circle in that face's plane; Y drag up: a neck from the whole face to
     *  the circle along the face's normal (one body, box as the HTML's). */
    @Test fun v47DrawOnFace() {
        val (run, worst, bad) = replay("v47_draw_on_face", "v3")
        assertTrue(bad.take(12).joinToString("\n"), bad.isEmpty()); assertTrue("worst $worst", worst < 1e-4)
        val sk = run.sketch; val n = sk.neck
        assertTrue("neck $n", n != null && n.r > 0 && n.h > 0)
        val l = sk.solid() as SkySketch.Solid.Loft
        assertTrue(l.neck != null)
        boxLike("v47_draw_on_face", "neck", l.bottom.p.map { doubleArrayOf(it[0], it[1], 0.0) } + sk.topPts() + sk.neckRing(n!!.h))
        assertTrue(run.steps.toString(), run.steps.contains("begin Sky: Neck") && run.steps.contains("end Sky: Neck"))
    }
    /** Video 49 (E): the same circle; Ex drag up: a boss square to the tilted face (box as the HTML's). */
    @Test fun v49ExtrudeOnFace() {
        val (run, worst, bad) = replay("v49_extrude_on_face", "v3")
        assertTrue(bad.take(12).joinToString("\n"), bad.isEmpty()); assertTrue("worst $worst", worst < 1e-4)
        val sk = run.sketch; val n = sk.neck
        assertTrue("neck $n", n != null && n.r > 0 && n.e > 0 && n.h == 0.0)
        val l = sk.solid() as SkySketch.Solid.Loft
        boxLike("v49_extrude_on_face", "boss", l.bottom.p.map { doubleArrayOf(it[0], it[1], 0.0) } + sk.topPts() + sk.neckRing(n!!.e))
        assertTrue(run.steps.toString(), run.steps.contains("begin Sky: Extrude on face"))
    }
    /** Video 50 (F): anchor held + double tap on a side face selects it; Ex drag pushes it along its normal; the top
     *  selected the same way, M V slides it in its plane. The body's box after both against the HTML's. */
    @Test fun v50FaceSelect() {
        val (run, worst, bad) = replay("v50_face_select", "v3")
        assertTrue(bad.take(12).joinToString("\n"), bad.isEmpty()); assertTrue("worst $worst", worst < 1e-4)
        val sk = run.sketch
        assertEquals(sk.status(), "top", sk.fsel?.first)
        val f = sk.fb!!
        boxLike("v50_face_select", "moved", f.B + f.T)
        assertTrue(run.steps.toString(), run.steps.contains("end Sky: Push face") && run.steps.contains("end Sky: Move face"))
        assertTrue(run.ink.log.toString(), run.ink.log.count { it.k == "▣" } == 2)
    }
    /** Drags / taps on ground points (native mm), through the sketch's own pointer handlers on the HTML camera. */
    private fun drawG(sk: SkySketch, cam: HtmlCam, a: DoubleArray, b: DoubleArray) {
        val p = cam.project(doubleArrayOf(a[0], a[1], 0.0))!!; val q = cam.project(doubleArrayOf(b[0], b[1], 0.0))!!
        sk.down(9, p[0], p[1]); for (k in 1..24) sk.move(9, p[0] + (q[0] - p[0]) * k / 24, p[1] + (q[1] - p[1]) * k / 24); sk.up(9, q[0], q[1])
    }
    /** L2 (owner 2026-12-01): any closed profile drawn while one exists is another section (circle, square, hexagon,
     *  polyline), and Y lofts through sections of different shapes. */
    @Test fun sectionsOfDifferentShapes() {
        val clock = Clock(); val cam = HtmlCam(clock); val sk = setup(clock, cam).sketch
        val fx = object : SkySketch.Effects { override fun save() = ""; override fun open() = ""; override fun newModel() = ""; override fun box() = "" }
        sk.command("O", fx); drawG(sk, cam, doubleArrayOf(10.0, -5.0), doubleArrayOf(18.0, -5.0))       // circle r 8
        sk.command("6", fx); drawG(sk, cam, doubleArrayOf(30.0, -5.0), doubleArrayOf(36.0, -5.0))       // hexagon
        sk.command("4", fx); drawG(sk, cam, doubleArrayOf(50.0, -5.0), doubleArrayOf(55.0, 0.0))        // square
        assertEquals(3, sk.allProfs().size)
        assertEquals(listOf(48, 6, 4), sk.allProfs().map { it.p.size })
    }
    /** L3 (owner 2026-12-01): after Y, a stroke that starts at a section's edge is the guide rail: on the vertical plane
     *  through the loft axis facing the camera, its ends on the nearest section edges; the Loft takes it. */
    @Test fun aStrokeBesideTheSectionsIsTheRail() {
        val clock = Clock(); val cam = HtmlCam(clock); val sk = setup(clock, cam).sketch
        val fx = object : SkySketch.Effects { override fun save() = ""; override fun open() = ""; override fun newModel() = ""; override fun box() = "" }
        sk.command("O", fx); drawG(sk, cam, doubleArrayOf(0.0, 0.0), doubleArrayOf(10.0, 0.0))
        sk.command("O", fx); drawG(sk, cam, doubleArrayOf(0.0, 0.0), doubleArrayOf(10.0, 0.0))
        sk.extra[0].z = 30.0
        assertEquals("Loft · Smooth · through the sections", sk.command("Y", fx))
        // the plane through the axis (Z at 0, 0) facing the camera: its in-plane horizontal direction r = view x Z
        val f = cam.viewDir(); val l = Math.hypot(f[0], f[1]); val r = doubleArrayOf(f[1] / l, -f[0] / l)
        val pts = (0..30).map { k -> val z = k.toDouble(); val x = 10 + 10 * Math.sin(Math.PI * z / 30) + if (k == 0 || k == 30) 0.6 else 0.0
            cam.project(doubleArrayOf(r[0] * x, r[1] * x, z))!! }
        sk.down(7, pts[0][0], pts[0][1]); for (q in pts.drop(1)) sk.move(7, q[0], q[1]); sk.up(7, pts.last()[0], pts.last()[1])
        val rail = sk.rail
        assertTrue("no rail", rail != null && rail.size >= 10)
        rail!!
        assertEquals(10.0, Math.hypot(rail.first()[0], rail.first()[1]), 0.025)  // on the bottom circle's edge (a 48-gon: r 9.979..10)
        assertEquals(0.0, rail.first()[2], 1e-6)
        assertEquals(10.0, Math.hypot(rail.last()[0], rail.last()[1]), 0.025)   // and on the top one
        assertEquals(30.0, rail.last()[2], 1e-6)
        val mid = rail.minByOrNull { Math.abs(it[2] - 15) }!!
        assertEquals(20.0, Math.hypot(mid[0], mid[1]), 0.3)
        assertTrue((sk.solid() as SkySketch.Solid.LoftM).rail === rail)
        assertTrue(sk.status(), sk.status().contains("rail"))
    }
    /** L4 (owner 2026-12-01): Y with one section arms the face pick; a tap on a body's flat face adds its outline as a
     *  section in the face's plane; the Loft leaves it along the face normal (tangent ×1 by default, a drag on it 0..3). */
    @Test fun loftFromAFaceTangent() {
        val clock = Clock(); val cam = HtmlCam(clock); val sk = setup(clock, cam).sketch
        val fx = object : SkySketch.Effects { override fun save() = ""; override fun open() = ""; override fun newModel() = ""; override fun box() = "" }
        sk.restoreSnapshot("""{"active":true,"hasRect":false,"prof":[],"pc":[0,0],"pz":0,"rw":0,"rh":0,"ptype":"rect","plabel":"",
            "extra":[{"p":[[5,0],[0,5],[-5,0],[0,-5]],"c":[0,0],"z":25}],"opens":[],"alpha":0,"hgt":0,"ext":0,"loft":0,"mloft":false,"straight":false}""")
        assertTrue(sk.command("Y", fx)!!.contains("face"))
        cam.face = doubleArrayOf(0.0, 0.0, 1.0, 0.0, 0.0, 10.0, -10.0, -10.0, 10.0, 10.0, -10.0, 10.0, 10.0, 10.0, 10.0, -10.0, 10.0, 10.0)
        sk.down(5, 200.0, 400.0); sk.up(5, 200.0, 400.0)
        val sol = sk.solid()
        assertTrue("solid $sol", sol is SkySketch.Solid.LoftM)
        sol as SkySketch.Solid.LoftM
        assertEquals(2, sol.secs.size)
        assertTrue("the face first", sol.secs[0].face)
        assertEquals(10.0, sk.p3(sol.secs[0], sol.secs[0].p[0])[2], 1e-9)
        assertEquals(1.0, sol.tangent0!![2], 1e-9)
        assertEquals(1.0, sol.w0, 1e-9)
        // a drag up on the face: the tangent weight grows (0..3), "Tangent ×" shows
        sk.down(6, 200.0, 400.0); for (k in 1..10) sk.move(6, 200.0, 400.0 - 10 * k); assertTrue(sk.status(), sk.status().contains("Tangent ×")); sk.up(6, 200.0, 300.0)
        assertTrue((sk.solid() as SkySketch.Solid.LoftM).w0 > 1.5)
    }
    /** L5 (owner 2026-12-01): the Loft stays editable: M V on the middle section after Y lifts it 5 mm and the loft
     *  follows; the sections, levels, mode, face and tangent survive the saved state (.ss / history). */
    @Test fun loftStaysEditable() {
        val clock = Clock(); val cam = HtmlCam(clock); val sk = setup(clock, cam).sketch
        val fx = object : SkySketch.Effects { override fun save() = ""; override fun open() = ""; override fun newModel() = ""; override fun box() = "" }
        fun sq(r: Double, z: Double) = """{"p":[[$r,0],[0,$r],[-$r,0],[0,-$r]],"c":[0,0],"z":$z}"""
        sk.restoreSnapshot("""{"active":true,"hasRect":false,"prof":[],"pc":[0,0],"pz":0,"rw":0,"rh":0,"ptype":"rect","plabel":"",
            "extra":[${sq(10.0, 0.0)},${sq(20.0, 10.0)},${sq(8.0, 25.0)}],"opens":[],"alpha":0,"hgt":0,"ext":0,"loft":0,"mloft":true,"straight":false}""")
        fun levels() = (sk.solid() as SkySketch.Solid.LoftM).secs.map { Math.round(it.z * 1000) / 1000.0 }
        assertEquals(listOf(0.0, 10.0, 25.0), levels())
        assertTrue(sk.command("MV", fx)!!.startsWith("Move"))
        val p0 = cam.project(doubleArrayOf(0.0, 0.0, 10.0))!!; val p1 = cam.project(doubleArrayOf(0.0, 0.0, 15.0))!!
        sk.down(7, p0[0], p0[1]); clock.runTo(clock.now + 120)
        for (k in 1..39) { sk.move(7, p0[0] + (p1[0] - p0[0]) * k / 39, p0[1] + (p1[1] - p0[1]) * k / 39); clock.runTo(clock.now + 40) }
        sk.up(7, p1[0], p1[1])
        assertEquals(sk.status(), listOf(0.0, 15.0, 25.0), levels())
        // the state as saved (history / .ss): back the same, still a Smooth loft, still editable
        val t = sk.snapshot(); sk.restoreSnapshot(null); assertTrue(sk.solid() == null); sk.restoreSnapshot(t)
        assertEquals(listOf(0.0, 15.0, 25.0), levels())
        assertTrue((sk.solid() as SkySketch.Solid.LoftM).smooth)
        // a face section and its tangent weight are kept too
        sk.restoreSnapshot("""{"active":true,"hasRect":false,"prof":[],"pc":[0,0],"pz":0,"rw":0,"rh":0,"ptype":"rect","plabel":"",
            "extra":[{"p":[[1,1],[-1,1],[-1,-1],[1,-1]],"c":[0,0],"z":0,"frame":[0,0,10,1,0,0,0,1,0,0,0,1],"face":true},${sq(5.0, 25.0)}],
            "opens":[],"alpha":0,"hgt":0,"ext":0,"loft":0,"mloft":true,"straight":false,"tangentW":2.4}""")
        val f = sk.snapshot()!!; sk.restoreSnapshot(f)
        val sol = sk.solid() as SkySketch.Solid.LoftM
        assertTrue(sol.secs[0].face); assertEquals(2.4, sol.w0, 1e-9); assertEquals(10.0, sk.p3(sol.secs[0], sol.secs[0].p[0])[2], 1e-9)
    }
    @Test fun v34Square() { val r = check("v34_square"); assertEquals("rect", r.sketch.ptype) }

    /** Video 30: S, G, P and N reach their effects (the files themselves are the Editor's .ss and STL, emulator). */
    @Test fun saveOpenStlNew() {
        val clock = Clock(); val run = setup(clock, HtmlCam(clock))
        val k = SkyCommands(object : SkyCommands.Actions {
            override fun later(ms: Long, r: () -> Unit) = clock.later(ms, r)
            override fun cancel(handle: Any?) = clock.cancel(handle)
            override fun writing() = false
            override fun flash(k: String, msg: String) { run.fx.add("flash $k $msg") }
            override fun undo() = ""; override fun fit() = ""; override fun topView() = ""; override fun help() = ""
            override fun notYet(k: String) = "notYet:$k"; override fun nextAxis() = ""; override fun reset() = ""
            override fun stl(): String { run.fx.add("stl"); return "STL" }
            override fun k6(k: String) = run.sketch.command(k, object : SkySketch.Effects {
                override fun save(): String { run.fx.add("save"); return "Save…" }
                override fun open(): String { run.fx.add("open"); return "Open…" }
                override fun newModel(): String { run.fx.add("new"); return "New" }
                override fun box(): String { run.fx.add("box"); return "Box" }
            })
        })
        assertEquals("Save…", k.run("S")); assertEquals("Open…", k.run("G")); k.run("P"); clock.runTo(2500)
        assertEquals("New", k.run("N")); assertEquals("Box", k.run("B"))
        assertEquals(listOf("save", "open", "stl", "flash P STL", "new", "box"), run.fx)
        // P then L is Polyline (no STL), and the sketch scene comes up
        k.run("P"); assertTrue(k.run("L").startsWith("Polyline ✓")); clock.runTo(5000)
        assertTrue(run.sketch.active && run.sketch.mode == SkySketch.Mode.POLY)
    }

    /** The profile helpers keep the HTML's numbers: ngon / circPts corners, labels, winding. */
    @Test fun profileHelpers() {
        val c = doubleArrayOf(5.0, 5.0)
        val h = SkySketch.ngon(c, 8.0, 6, 0.0)
        assertEquals(13.0, h[0][0], 1e-12); assertEquals(5.0, h[0][1], 1e-12)
        assertEquals("side 8 · across flats 13.86 mm", SkySketch.nlabel(6, 8.0))
        assertEquals(48, SkySketch.circPts(c, 3.0).size)
        val sk = SkySketch(HtmlCam(Clock()))
        sk.setProf(listOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(0.0, 10.0), doubleArrayOf(10.0, 0.0)), "poly")
        var ar = 0.0
        for (i in sk.prof.indices) { val p = sk.prof[i]; val q = sk.prof[(i + 1) % sk.prof.size]; ar += p[0] * q[1] - q[0] * p[1] }
        assertTrue("counter-clockwise from +Z", ar > 0)
        assertEquals(10.0, hypot(sk.rw, 0.0), 1e-12)
    }
}

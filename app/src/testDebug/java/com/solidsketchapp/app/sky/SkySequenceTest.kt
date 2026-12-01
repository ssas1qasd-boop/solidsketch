package com.solidsketchapp.app.sky

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Owner 2026-12-01 (sky-xzoom): letters in a row through SkyInk + SkyCommands + SkySketch on the HTML camera. A new
 * command letter ends a tool still waiting for its gesture (HTML run -> endTool), never a finished result and never
 * the first letter of a two-letter command. Each case below must keep working with that rule:
 * two-letter commands (M V, M R, M L, W L, P L, Y Y); a tool then a letter that uses its result (C then Y, O on a face
 * then Ex / Y, R then Ex, a loft then M V on a section); tools with a line in them (L then revolve circles / helical,
 * W L then the path, M L then the mirror line, a loft then a rail); and C, then hold a body and write X = Delete.
 */
class SkySequenceTest {
    private val golden = SkySketchTest()

    /** A golden trace of the HTML (its own letters, written as strokes): same state as the HTML at every mark, and
     *  the letters read in this order. */
    private fun trace(name: String, sub: String, letters: List<String>): SkySketchTest.Run {
        val (run, worst, bad) = golden.replay(name, sub)
        assertTrue(bad.take(12).joinToString("\n"), bad.isEmpty())
        assertTrue("worst $worst", worst < 1e-4)
        assertEquals(letters, run.ink.log.map { it.k }.filter { it != "▣" })
        return run
    }

    // ---- a rig with the body tools of SkyController (C, M R, M V, A, D arm ink.tool / Move), a body on screen ----
    private class Rig(val body: DoubleArray? = null) {
        val clock = SkySketchTest.Clock()
        val cam = SkySketchTest.HtmlCam(clock)
        val sketch = SkySketch(cam)
        val calls = mutableListOf<String>()
        val steps = mutableListOf<String>()
        var moveArmed = false
        lateinit var ink: SkyInk
        val cmd: SkyCommands
        val fx =object : SkySketch.Effects { override fun save() = ""; override fun open() = ""; override fun newModel() = ""; override fun box() = "" }
        fun onBody(x: Double, y: Double) = body != null && x in body[0]..body[2] && y in body[1]..body[3]
        init {
            sketch.listener = object : SkySketch.Listener {
                override fun begin(label: String) { steps.add("begin $label") }
                override fun end(label: String) { steps.add("end $label") }
            }
            cmd = SkyCommands(object : SkyCommands.Actions {
                override fun later(ms: Long, r: () -> Unit) = clock.later(ms, r)
                override fun cancel(handle: Any?) = clock.cancel(handle)
                override fun writing() = ink.wr != null || ink.fingers.isNotEmpty()
                override fun flash(k: String, msg: String) = ink.show(k, msg, 0.0, 0.0)
                override fun undo(): String { calls.add("undo"); return "Undo" }; override fun fit() = "Fit"; override fun topView() = "Top view"; override fun help() = "Help"
                override fun notYet(k: String) = "notYet:$k"
                override fun nextAxis(): String { calls.add("axis"); return "Axis" }
                override fun reset(): String { calls.add("reset"); return "Reset" }
                override fun stl(): String { calls.add("stl"); return "STL" }
                override fun k6(k: String) = sketch.command(k, fx)
                // as SkyController
                override fun move(): String { moveArmed = true; return "Move" }
                override fun copy(): String { ink.tool = "copy"; return "Copy" }
                override fun mirror(): String { ink.tool = "mirror"; return "Mirror" }
                override fun polar(): String { ink.tool = "polar"; return "Polar" }
                override fun measure(): String { ink.tool = "measure"; return "Measure" }
            })
            ink = SkyInk(object : SkyInk.Host {
                override fun emptyAt(x: Double, y: Double) = !sketch.hitAt(x, y) && !onBody(x, y)
                override fun later(ms: Long, r: () -> Unit) = clock.later(ms, r)
                override fun cancel(handle: Any?) = clock.cancel(handle)
                override fun now() = clock.now
                override fun takeOver() {}
                override fun redraw() {}
                override fun command(k: String) = cmd.run(k)
                override fun sketchDown(id: Int, x: Double, y: Double) = sketch.down(id, x, y)
                override fun sketchHolds() = sketch.tiltHold()
                override fun sketchMove(id: Int, x: Double, y: Double) { sketch.move(id, x, y) }
                override fun sketchUp(id: Int, x: Double, y: Double) { sketch.up(id, x, y) }
                override fun sketchCancel(id: Int) = sketch.cancelStroke(id)
                override fun holdAt(x: Double, y: Double): Any? = if (onBody(x, y)) "B" else null
                override fun claim(id: Int, x: Double, y: Double): Boolean {  // SkyBodyTools.claim / startMove
                    if (!moveArmed) return false
                    if (!onBody(x, y)) { moveArmed = false; return false }
                    calls.add("move"); return true
                }
                override fun bodyWrite(hold: Any, strokes: List<List<DoubleArray>>): Pair<String, String>? {
                    calls.add("bodyWrite ${strokes.size}")
                    return if (SkyBodyTools.isCross(strokes)) "X" to "Sky B deleted" else null
                }
                override fun copyBegin(x: Double, y: Double): Boolean { calls.add("copy"); return onBody(x, y) }
                override fun copyEnd() { calls.add("copyEnd") }
                override fun lineBegin(x: Double, y: Double): Boolean { calls.add("line"); return true }
                override fun lineMove(x: Double, y: Double) { calls.add("lineMove") }
                override fun mirrorEnd(): String { calls.add("mirrored"); return "Mirrored" }
                override fun measureTap(x: Double, y: Double): String? { calls.add("tap"); return "t" }
            })
        }
        fun key(vararg k: String): List<String> = k.map { c -> c.forEach { ink.key(it, 200.0, 400.0) }; ink.log.last().msg }
        fun drag(id: Int, pts: List<DoubleArray>, dt: Long = 14) {
            ink.down(id, pts[0][0], pts[0][1])
            for (p in pts.drop(1)) { clock.runTo(clock.now + dt); ink.move(id, p[0], p[1]) }
            ink.up(id, pts.last()[0], pts.last()[1]); clock.runTo(clock.now + 50)
        }
        fun pause(ms: Long) = clock.runTo(clock.now + ms)
        fun sections(json: String) = sketch.restoreSnapshot("""{"active":true,"hasRect":false,"prof":[],"pc":[0,0],"pz":0,"rw":0,"rh":0,"ptype":"rect","plabel":"",
            "extra":[$json],"opens":[],"alpha":0,"hgt":0,"ext":0,"loft":0,"mloft":false,"straight":false}""")
    }
    private fun lin(a: DoubleArray, b: DoubleArray, n: Int = 30) = List(n + 1) { k -> doubleArrayOf(a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n) }
    private fun sq(r: Double, z: Double) = """{"p":[[$r,0],[0,$r],[-$r,0],[0,-$r]],"c":[0,0],"z":$z}"""

    // ---- two-letter commands ----
    /** M V on a body: Move takes the next finger on it; a tool C waiting before M is not ended by M, V ends it. */
    @Test fun mvMovesABody() {
        val r = Rig(doubleArrayOf(150.0, 300.0, 260.0, 500.0))
        r.key("C"); assertEquals("copy", r.ink.tool)
        r.key("M"); assertEquals("the first letter keeps the tool", "copy", r.ink.tool)
        r.key("V"); assertEquals(null, r.ink.tool)
        r.drag(1, lin(doubleArrayOf(200.0, 400.0), doubleArrayOf(220.0, 380.0), 10))
        assertEquals(listOf("move"), r.calls)
    }
    /** M R: the Mirror tool waits for its line; the line drag makes the mirror. */
    @Test fun mrMirrorsABody() {
        val r = Rig(doubleArrayOf(150.0, 300.0, 260.0, 500.0))
        assertEquals(listOf("M · write R to mirror (plane) or V to move", "Mirror"), r.key("M", "R"))
        assertEquals("mirror", r.ink.tool)
        r.drag(1, lin(doubleArrayOf(300.0, 650.0), doubleArrayOf(300.0, 560.0), 10))
        assertEquals("mirrored", r.calls.last()); assertTrue(r.calls.contains("line"))
    }
    @Test fun mvMovesASketch() { val r = trace("v48_move_sketch_loft", "v3", listOf("R", "O", "M", "V", "M", "V", "Y")); assertEquals(19.0, r.sketch.extra[0].z, 1e-9) }
    @Test fun mlThenTheMirrorLine() { val r = trace("v27_mirror_2d", "k6", listOf("R", "M", "L")); assertEquals(1, r.sketch.extra.size) }
    @Test fun wlThenThePath() { val r = trace("v28_sweep", "k6", listOf("R", "W", "L")); assertTrue(r.sketch.solid() is SkySketch.Solid.Sweep) }
    @Test fun plPolyline() { val r = trace("v32_polyline", "k6", listOf("P", "L", "Ex")); assertEquals(5, r.sketch.prof.size); assertEquals(0, r.sketch.extra.size) }
    /** Y Y: through the sections (Smooth), Y again = Straight, both written as letters. */
    @Test fun yyStraightLoft() {
        val r = Rig(); r.sections(sq(10.0, 0.0) + "," + sq(6.0, 20.0))
        assertEquals(listOf("Loft · Smooth · through the sections", "Loft · Straight"), r.key("Y", "Y"))
        assertTrue(!(r.sketch.solid() as SkySketch.Solid.LoftM).smooth)
    }

    // ---- a tool, then a letter that uses its result ----
    @Test fun copyThenY() { val r = trace("v29_loft", "k6", listOf("R", "C", "Y")); assertTrue(r.sketch.solid() is SkySketch.Solid.Loft) }
    @Test fun copyThenYThenTilt() { val r = trace("v46_tilt_loft", "v3", listOf("R", "C", "Y")); assertTrue(abs(r.sketch.tilt) > 0.1) }
    @Test fun circleOnFaceThenEx() { val r = trace("v49_extrude_on_face", "v3", listOf("R", "C", "Y", "O", "Ex")); assertTrue(r.sketch.neck!!.e > 0) }
    @Test fun circleOnFaceThenY() { val r = trace("v47_draw_on_face", "v3", listOf("R", "C", "Y", "O", "Y")); assertTrue(r.sketch.neck!!.h > 0) }
    @Test fun rectangleThenEx() { val r = trace("v23_extrude", "k6", listOf("R", "Ex")); assertTrue(r.sketch.solid() is SkySketch.Solid.Prism) }
    /** A loft through three sections, then M V (letters) and a drag lifts the middle one; the loft follows. */
    @Test fun loftThenMvOnASection() {
        val r = Rig(); r.sections(sq(10.0, 0.0) + "," + sq(20.0, 10.0) + "," + sq(8.0, 25.0))
        assertEquals("Loft · Smooth · through the sections", r.key("Y")[0])
        assertTrue(r.key("M", "V")[1].startsWith("Move"))
        val p0 = r.cam.project(doubleArrayOf(0.0, 0.0, 10.0))!!; val p1 = r.cam.project(doubleArrayOf(0.0, 0.0, 15.0))!!
        r.ink.down(7, p0[0], p0[1]); r.pause(120)
        for (k in 1..39) { r.ink.move(7, p0[0] + (p1[0] - p0[0]) * k / 39, p0[1] + (p1[1] - p0[1]) * k / 39); r.pause(40) }
        r.ink.up(7, p1[0], p1[1])
        assertEquals(r.sketch.status(), listOf(0.0, 15.0, 25.0), (r.sketch.solid() as SkySketch.Solid.LoftM).secs.map { Math.round(it.z * 1000) / 1000.0 })
    }

    // ---- tools with a line in them ----
    @Test fun axisThenRevolveCircles() { val r = trace("v24_revolve", "k6", listOf("R", "L")); assertTrue(r.sketch.solid() is SkySketch.Solid.Revolve) }
    @Test fun axisThenHelical() { val r = trace("v25_helical", "k6", listOf("R", "L")); assertTrue(abs(r.sketch.hgt) > 1) }
    /** A loft (Y written), then a stroke from a section's edge = the guide rail. */
    @Test fun loftThenRail() {
        fun ring(z: Double) = """{"p":[${SkySketch.circPts(doubleArrayOf(0.0, 0.0), 10.0).joinToString(",") { "[${it[0]},${it[1]}]" }}],"c":[0,0],"z":$z}"""
        val r = Rig(); r.sections(ring(0.0) + "," + ring(30.0))
        r.key("Y")
        val f = r.cam.viewDir(); val l = Math.hypot(f[0], f[1]); val v = doubleArrayOf(f[1] / l, -f[0] / l)
        val pts = (0..30).map { k -> val z = k.toDouble(); val x = 10 + 10 * sin(PI * z / 30) + if (k == 0 || k == 30) 0.6 else 0.0
            r.cam.project(doubleArrayOf(v[0] * x, v[1] * x, z))!!.copyOf(2) }
        r.drag(7, pts, 10)
        assertTrue("rail ${r.sketch.status()}", r.sketch.rail != null && r.sketch.rail!!.size >= 10)
    }

    // ---- every pending / two-letter / timed rule of SkyCommands.run, on the test clock ----
    /** P alone: STL 2 s later, once; a second P restarts the wait. */
    @Test fun pAloneIsStlAfter2s() {
        val r = Rig(); r.key("P"); r.pause(1999); assertTrue(r.calls.isEmpty())
        r.pause(1); assertEquals(listOf("stl"), r.calls); assertEquals("P", r.ink.log.last().k)
        r.calls.clear(); r.key("P"); r.pause(1500); r.key("P"); r.pause(1999); assertTrue(r.calls.isEmpty()); r.pause(1); assertEquals(listOf("stl"), r.calls)
    }
    /** P waits while a letter is being written (a finger down), then fires at the next 400 ms look. */
    @Test fun pWaitsWhileWriting() {
        val r = Rig(); r.key("P"); r.pause(1500); r.ink.down(1, 380.0, 120.0); r.pause(1200)
        assertTrue(r.calls.isEmpty()); r.ink.up(1, 380.0, 120.0); r.pause(399); assertEquals(listOf("stl"), r.calls)
    }
    /** P then L in time = Polyline, no STL; PL written as one letter too. */
    @Test fun plWinsInTime() {
        val r = Rig(); r.key("P"); r.pause(1900); assertTrue(r.key("L")[0].startsWith("Polyline ✓")); r.pause(5000)
        assertTrue(r.calls.isEmpty()); assertTrue(r.sketch.active && r.sketch.mode == SkySketch.Mode.POLY)
        val r2 = Rig(); assertTrue(r2.cmd.run("PL").startsWith("Polyline ✓")); r2.pause(5000); assertTrue(r2.calls.isEmpty())
    }
    /** P then another letter: that letter runs, no STL. */
    @Test fun pThenAnotherLetterCancelsStl() { val r = Rig(); r.key("P"); r.pause(500); assertEquals("Fit", r.key("F")[0]); r.pause(5000); assertTrue(r.calls.isEmpty()) }
    /** Z alone: Reset 1.5 s later. */
    @Test fun zAloneIsResetAfter1500ms() { val r = Rig(); r.key("Z"); r.pause(1499); assertTrue(r.calls.isEmpty()); r.pause(1); assertEquals(listOf("reset"), r.calls) }
    /** Z then A in time = the next axis, no Reset; A after the Reset is Polar array again. */
    @Test fun zaWinsInTime() {
        val r = Rig(); r.key("Z"); r.pause(1400); assertEquals("Axis", r.key("A")[0]); r.pause(3000); assertEquals(listOf("axis"), r.calls)
        val r2 = Rig(); r2.key("Z"); r2.pause(1600); assertEquals(listOf("reset"), r2.calls); assertEquals("Polar", r2.key("A")[0]); assertEquals("polar", r2.ink.tool)
    }
    @Test fun zThenAnotherLetterCancelsReset() { val r = Rig(); r.key("Z"); r.pause(500); r.key("F"); r.pause(5000); assertTrue(r.calls.isEmpty()) }
    /** U undoes and drops a waiting P or Z (no STL, no Reset), and a waiting M (R is then a Rectangle). */
    @Test fun uCancelsAWaitingLetter() {
        val r = Rig(); r.key("P"); r.pause(500); r.key("U"); r.pause(5000); assertEquals(listOf("undo"), r.calls)
        r.calls.clear(); r.key("Z"); r.pause(500); r.key("U"); r.pause(5000); assertEquals(listOf("undo"), r.calls)
        r.key("M", "U"); assertEquals("Rectangle ✓", r.key("R")[0]); assertEquals(null, r.ink.tool)
    }
    /** M then a letter that is not R / L / V: that letter alone (no mirror); W then not L: no sweep. */
    @Test fun mAndWOnlyPairWithTheirSecondLetter() {
        val r = Rig(); r.key("M"); assertEquals("Fit", r.key("F")[0]); assertEquals("Rectangle ✓", r.key("R")[0]); assertEquals(null, r.ink.tool)
        val q = Rig(); q.sketch.restoreSnapshot("""{"active":true,"hasRect":true,"prof":[[0,0],[20,0],[20,10],[0,10]],"pc":[10,5],"pz":0,"rw":20,"rh":10,"ptype":"rect","plabel":"",
            "extra":[],"opens":[],"alpha":0,"hgt":0,"ext":0,"loft":0,"mloft":false,"straight":false}""")
        q.key("W"); q.key("F"); assertEquals("Line ✓", q.key("L")[0]); assertTrue(q.sketch.mode != SkySketch.Mode.PATH)
        q.key("W"); assertEquals("Draw the sweep path", q.key("L")[0]); assertEquals(SkySketch.Mode.PATH, q.sketch.mode)
    }
    /** M L without a sketch: the hint (a solid mirrors about a plane); M V without a sketch = Move of a body. */
    @Test fun mlAndMvWithoutASketch() {
        val r = Rig(); assertEquals("A solid mirrors about a plane: write M, then R", r.key("M", "L")[1]); assertEquals(null, r.ink.tool)
        assertEquals("Move", r.key("M", "V")[1]); assertTrue(r.moveArmed)
    }

    // ---- the rule itself and the case it fixes ----
    /** A tool still waiting is ended by the next command letter (D arms Measure instead; F ends it), Polar is kept (HTML). */
    @Test fun aNewLetterEndsAWaitingTool() {
        val r = Rig(doubleArrayOf(150.0, 300.0, 260.0, 500.0))
        r.key("C", "D"); assertEquals("measure", r.ink.tool)
        r.key("F"); assertEquals(null, r.ink.tool)
        r.key("A", "F"); assertEquals("polar", r.ink.tool)
    }
    /** C (Copy waits), M V moves the body, a tap on empty space, then hold the body and write X beside it: Delete, no copy. */
    @Test fun copyThenHoldAndWriteXDeletes() {
        val r = Rig(doubleArrayOf(0.0, 100.0, 320.0, 760.0))  // zoomed close: the body fills most of the view
        r.key("C"); r.key("M", "V")
        r.drag(3, lin(doubleArrayOf(160.0, 430.0), doubleArrayOf(165.0, 410.0), 20)); r.pause(500)
        r.ink.down(9, 360.0, 150.0); r.pause(60); r.ink.up(9, 360.0, 150.0); r.pause(500)
        r.ink.down(1, 160.0, 430.0); r.pause(600)
        r.drag(2, lin(doubleArrayOf(330.0, 150.0), doubleArrayOf(390.0, 210.0))); r.pause(150)
        r.drag(4, lin(doubleArrayOf(390.0, 150.0), doubleArrayOf(330.0, 210.0))); r.pause(1300)
        r.ink.up(1, 160.0, 430.0); r.pause(500)
        assertTrue(r.calls.toString(), r.calls.none { it == "copy" } && r.calls.contains("bodyWrite 2"))
        assertEquals("X", r.ink.log.last().k); assertEquals("Sky B deleted", r.ink.log.last().msg)
    }
}

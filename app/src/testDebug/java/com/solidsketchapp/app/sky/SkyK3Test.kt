package com.solidsketchapp.app.sky

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * M10 K3 (agent A): the deformer gestures without Android. The HTML's own numbers: the video 19 zigzag reads as 4 waves
 * at the 0.45 depth limit (HTML wave {n: 4, a: 0.45}); the Bend solver gives back the bend of a tip move; one circle round
 * the body spins it by about a full turn (HTML: 352 deg); a letter's sharp corner does not spin. Then the finger routing
 * of SkyInk on a fake column (HTML pointerdown rules): Neck, Push with pins, Stretch, Taper, Bend from a point.
 */
class SkyK3Test {
    @Test fun waveOfVideo19() {
        val pts = mutableListOf<DoubleArray>()
        for (k in 0 until 7) {
            val ax = 320.0 + (if (k % 2 == 1) 22 else -22); val bx = 320.0 + (if (k % 2 == 1) -22 else 22)
            for (j in 0 until 6) pts.add(doubleArrayOf(ax + (bx - ax) * j / 6, 260.0 + k * 45 + 45.0 * j / 6))
        }
        val w = WaveStroke.read(pts, 40.0)!!
        assertEquals(4.0, w[0], 0.0)
        assertEquals(0.45, w[1], 1e-12)
        val w2 = WaveStroke.read(pts, 200.0)!!
        assertTrue(w2[1] > 0.03 && w2[1] < 0.45)  // a wider body: not at the limit
        assertEquals(null, WaveStroke.read(listOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(0.0, 10.0), doubleArrayOf(0.0, 20.0), doubleArrayOf(0.0, 30.0), doubleArrayOf(0.0, 40.0)), 40.0))
    }

    @Test fun bendSolverRoundTrip() {
        for (th in listOf(-1.2, -0.5, 0.1, 0.6, 1.2)) {
            val x = BendSolver.tip(th, 0.35, 60.0)
            assertEquals(th, BendSolver.solve(0.35, 60.0, x), 1e-6)
        }
        // past what a bend can reach: clamped at the largest tip move
        val far = BendSolver.solve(0.35, 60.0, 1000.0)
        assertTrue(far in 1.0..2.6)
    }

    @Test fun spinOneCircle() {
        val box = doubleArrayOf(200.0, 400.0, 120.0)
        val s = SpinStroke(box)
        var total = 0.0
        val n = 48
        for (k in 0..n) { val a = PI * 0.6 + 2 * PI * k / n; total += s.move(200 + 150 * cos(a), 400 + 150 * sin(a)) }
        assertTrue(s.spinning)
        assertTrue("spun $total", total in 5.9..6.3)
        // a Z: right, then back down-left (a sharp corner first) = a letter, no spin
        val l = SpinStroke(box)
        var t2 = 0.0
        for (k in 0..20) t2 += l.move(60.0 + 8 * k, 100.0)
        for (k in 0..20) t2 += l.move(220.0 - 8 * k, 100.0 + 8 * k)
        for (k in 0..40) t2 += l.move(60.0 + 8 * k, 260.0)
        assertFalse(l.spinning); assertEquals(0.0, t2, 0.0)
    }

    // ---- the routing on a fake column: x 180..230, y 200 (top, s = 1) .. 600 (bottom, s = 0) ----
    private class Hold(val s: Double)
    private val calls = mutableListOf<String>()
    private var now = 0L
    private var topFace = false  // the finger starts on the column's top face (seen from above)
    private val ink = SkyInk(object : SkyInk.Host {
        override fun emptyAt(x: Double, y: Double) = !(x in 180.0..230.0 && y in 195.0..605.0)
        override fun later(ms: Long, r: () -> Unit): Any = Any()
        override fun cancel(handle: Any?) {}
        override fun now() = now
        override fun takeOver() {}
        override fun redraw() {}
        override fun command(k: String) = k
        override fun holdAt(x: Double, y: Double): Any? = if (emptyAt(x, y)) null else Hold(((600 - y) / 400).coerceIn(0.0, 1.0))
        override fun twistBegin(hold: Any, x: Double, y: Double): Boolean { calls.add("twist"); return true }
        override fun holdS(hold: Any) = (hold as Hold).s
        override fun endZone(hold: Any, x: Double, y: Double, held: Any?): Int {
            val dT = kotlin.math.hypot(x - 205, y - 200); val dB = kotlin.math.hypot(x - 205, y - 600)
            val grab = held != null && (hold as Hold).s > (held as Hold).s + 0.1 && dT < 120
            return if (dT < 26 || grab) 2 else if (dB < 26) 1 else 0
        }
        override fun axisScreen(hold: Any, s: Double) = doubleArrayOf(205.0, 600 - 400 * s)
        override fun onTopFace(x: Double, y: Double) = topFace
        override fun bodyHalfPx(hold: Any) = 25.0
        override fun pushBegin(hold: Any, sx: Double, sy: Double): Boolean { calls.add("push ${"%.2f".format((hold as Hold).s)}"); return true }
        override fun pushMove(x: Double, y: Double, pins: Int) { calls.add("pushMove $pins") }
        override fun pushEnd() { calls.add("pushEnd") }
        override fun bendBegin(hold: Any, sx: Double, sy: Double): Boolean { calls.add("bend ${"%.2f".format((hold as Hold).s)}"); return true }
        override fun bendMove(x: Double, y: Double) { calls.add("bendMove") }
        override fun bendEnd() { calls.add("bendEnd") }
        override fun shapeBegin(kind: Int, hold: Any, d0: Double, t: Double): Boolean { calls.add("shape $kind ${"%.2f".format(t)}"); return true }
        override fun shapeMove(d: Double) { calls.add("shapeMove") }
        override fun shapeEnd() { calls.add("shapeEnd") }
        override fun stretchBegin(hold: Any, d0: Double): Boolean { calls.add("stretch"); return true }
        override fun stretchMove(d: Double) { calls.add("stretchMove") }
        override fun stretchEnd() { calls.add("stretchEnd") }
    })
    private fun fin(s: String) = calls.filter { it.startsWith(s) }

    @Test fun neckBothSides() {
        ink.down(1, 183.0, 400.0); ink.down(2, 227.0, 400.0)
        assertEquals(listOf("shape ${SkyOp.NECK} 0.50"), fin("shape "))
        ink.move(1, 186.0, 400.0); ink.move(2, 224.0, 400.0)
        ink.up(1); ink.up(2)
        assertEquals(1, fin("shapeEnd").size)
        assertTrue(fin("shapeMove").isNotEmpty())
    }

    @Test fun bulgeWithBothEndsPinned() {
        ink.down(1, 205.0, 594.0); ink.down(2, 205.0, 206.0)  // the two ends
        ink.down(3, 220.0, 400.0)
        for (k in 1..10) ink.move(3, 220.0 + 9 * k, 400.0)
        ink.up(3); ink.up(2); ink.up(1)
        assertEquals(listOf("push 0.50"), fin("push "))
        assertTrue(fin("pushMove").all { it == "pushMove 3" })
        assertEquals(1, fin("pushEnd").size)
        assertTrue(fin("stretch").isEmpty())
    }

    @Test fun stretchTheEnds() {
        ink.down(1, 205.0, 595.0); ink.down(2, 205.0, 205.0)
        for (k in 1..10) ink.move(2, 205.0, 205.0 - 5 * k)
        ink.up(2); ink.up(1)
        assertEquals(1, fin("stretch").count { it == "stretch" })
        assertTrue(fin("stretchMove").isNotEmpty())
        assertEquals(1, fin("stretchEnd").size)
    }

    @Test fun taperHoldAndTwoOnTop() {
        ink.down(1, 205.0, 480.0)  // hold at 0.3
        ink.down(2, 198.0, 200.0); ink.down(3, 212.0, 202.0)
        assertEquals(listOf("shape ${SkyOp.TAPER} 0.30"), fin("shape "))
        ink.move(2, 203.0, 200.0); ink.move(3, 207.0, 202.0)
        ink.up(2); ink.up(3); ink.up(1)
        assertEquals(1, fin("shapeEnd").size)
        assertTrue(fin("twist").isEmpty() && fin("bend").isEmpty())
    }

    @Test fun bendFromAPoint() {
        ink.down(1, 205.0, 460.0)  // hold at 0.35
        ink.down(2, 205.0, 205.0)  // the top end
        for (k in 1..10) ink.move(2, 205.0 + 12 * k, 205.0 + 4 * k)
        ink.up(2); ink.up(1)
        assertEquals(listOf("bend 0.35"), fin("bend "))
        assertTrue(fin("bendMove").isNotEmpty())
        assertEquals(1, fin("bendEnd").size)
        assertTrue(fin("push").isEmpty())
    }

    /** Run k3 46386602073: grabbing the top end from above (near the top's centre) and dragging sideways made a Twist.
     *  HTML 'topPend': near the centre (rl < fr / 2) or dragged out from it (radial > 0.75) = Bend. */
    @Test fun bendFromAPointOnTheTopFace() {
        topFace = true
        ink.down(1, 205.0, 460.0)  // hold at 0.35
        ink.down(2, 207.0, 203.0)  // on the top face, 3.6 px from its centre (fr / 2 = 12.5)
        for (k in 1..10) ink.move(2, 207.0 + 12 * k, 203.0 + 4 * k)
        ink.up(2); ink.up(1)
        assertEquals(listOf("bend 0.35"), fin("bend "))
        assertTrue(calls.none { it == "twist" })
    }

    /** The same finger near the top face's rim moving round it (not out from the centre) is still a Twist (HTML). */
    @Test fun circlesOnTheTopFaceRimTwist() {
        topFace = true
        ink.down(1, 205.0, 460.0)
        ink.down(2, 222.0, 200.0)  // 17 px from the centre
        for (k in 1..10) ink.move(2, 222.0, 200.0 + 3 * k)  // across the radius: radial 0
        assertEquals(listOf("twist"), calls.filter { it == "twist" })
        assertTrue(fin("bend ").isEmpty())
    }

    @Test fun twistStillWorks() {
        ink.down(1, 205.0, 480.0); ink.down(2, 300.0, 200.0)
        assertEquals(listOf("twist"), calls.filter { it == "twist" })
        assertTrue(abs(0.0) == 0.0)
    }
}

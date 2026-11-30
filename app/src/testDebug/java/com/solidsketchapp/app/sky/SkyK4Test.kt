package com.solidsketchapp.app.sky

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M10 K4 (agent B): the touch routing of the slicer effects (HTML: a quick tap on the body, then within 350 ms and 50 px
 * a second touch that drags = Round / Shell; a letter tool takes the next finger first), and the top-face map of Emboss.
 */
class SkyK4Test {
    private class Rec : SkyInk.Host {
        var now = 0L
        var tool = false
        val log = mutableListOf<String>()
        override fun emptyAt(x: Double, y: Double) = x > 500  // the body: x under 500
        override fun later(ms: Long, r: () -> Unit): Any = Any()
        override fun cancel(handle: Any?) {}
        override fun now() = now
        override fun takeOver() {}
        override fun redraw() {}
        override fun command(k: String) = k
        override fun holdAt(x: Double, y: Double): Any? = if (x < 500) "hold" else null
        override fun effectBegin(x: Double, y: Double): Boolean { log.add("begin"); return true }
        override fun toolDown(x: Double, y: Double): Boolean { if (!tool) return false; tool = false; log.add("tool"); return true }
        override fun effectMove(x: Double, y: Double) { log.add("move") }
        override fun effectEnd() { log.add("end") }
    }

    @Test fun doubleTapThenDragDrivesTheEffect() {
        val h = Rec(); val ink = SkyInk(h)
        ink.down(1, 100.0, 300.0); h.now = 70; ink.up(1)            // quick tap on the body
        h.now = 190; ink.down(1, 102.0, 301.0)                       // second touch within 350 ms, 50 px
        h.now = 215; ink.move(1, 130.0, 301.0); h.now = 240; ink.move(1, 160.0, 301.0)
        h.now = 600; ink.up(1)
        assertEquals(listOf("begin", "move", "move", "end"), h.log)
    }

    @Test fun slowTapOrFarSecondTouchIsNoEffect() {
        val h = Rec(); val ink = SkyInk(h)
        ink.down(1, 100.0, 300.0); h.now = 400; ink.up(1)            // not quick (HTML 260 ms)
        h.now = 450; ink.down(1, 100.0, 300.0); h.now = 500; ink.up(1)
        h.now = 600; ink.down(1, 200.0, 300.0); h.now = 650; ink.up(1)  // quick, but the next touch is 100 px away
        h.now = 700; ink.down(1, 100.0, 300.0); h.now = 750; ink.up(1)
        h.now = 1300; ink.down(1, 100.0, 300.0); h.now = 1350; ink.up(1)  // 550 ms later: too late
        assertTrue(h.log.isEmpty())
    }

    @Test fun letterToolTakesTheNextFinger() {
        val h = Rec(); val ink = SkyInk(h)
        h.tool = true
        ink.down(3, 700.0, 200.0)                                    // empty space: the Hole drag, not an anchor
        ink.move(3, 700.0, 260.0); h.now = 300; ink.up(3)
        assertEquals(listOf("tool", "move", "end"), h.log)
    }

    @Test fun topFaceMapIsExact() {
        // a perspective view of the plane: screen = (a, b) through a projective map; the four corners give it back
        fun scr(a: Double, b: Double): DoubleArray { val w = 0.002 * a - 0.001 * b + 1; return doubleArrayOf((40 * a + 7 * b + 300) / w, (-5 * a + 30 * b + 400) / w) }
        val dst = listOf(doubleArrayOf(-5.0, -5.0), doubleArrayOf(5.0, -5.0), doubleArrayOf(5.0, 5.0), doubleArrayOf(-5.0, 5.0))
        val h = SkySlicerTool.homography(dst.map { scr(it[0], it[1]) }, dst)!!
        for ((a, b) in listOf(0.0 to 0.0, 2.5 to -1.25, -4.9 to 3.3)) {
            val s = scr(a, b)
            val w = h[6] * s[0] + h[7] * s[1] + h[8]
            assertEquals(a, (h[0] * s[0] + h[1] * s[1] + h[2]) / w, 1e-9)
            assertEquals(b, (h[3] * s[0] + h[4] * s[1] + h[5]) / w, 1e-9)
        }
    }
}

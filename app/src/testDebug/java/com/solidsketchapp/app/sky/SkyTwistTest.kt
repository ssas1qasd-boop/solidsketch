package com.solidsketchapp.app.sky

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** M10 K2: the Twist gesture's angle (HTML pointermove 'twist') and the .ss "sky" parameters. */
class SkyTwistTest {
    private fun circle(g: TwistGesture, cx: Double, cy: Double, turns: Double): Double {
        val n = (48 * kotlin.math.abs(turns)).toInt()
        var th = g.th
        for (k in 1..n) { val a = 2 * PI * turns * k / n; th = g.move(cx + 75 * cos(a), cy + 75 * sin(a)) }
        return th
    }

    @Test fun twoTurnsAreFourPi() {
        // video 04 on the HTML: two circles (y down, so clockwise on screen) with the camera looking down: twTotal = -4 pi
        val g = TwistGesture(200.0, 100.0, 275.0, 100.0, -1.0, 0.0, 0.3)
        assertEquals(-4 * PI, circle(g, 200.0, 100.0, 2.0), 1e-9)
        assertEquals(-4 * PI, g.end(), 1e-9)
        assertEquals(0.3, g.t0, 0.0)
    }

    @Test fun continuesFromTheBodysTwistAndSmallIsNone() {
        val g = TwistGesture(0.0, 0.0, 75.0, 0.0, 1.0, -4 * PI, 0.99)
        assertEquals(-3 * PI, circle(g, 0.0, 0.0, 0.5), 1e-9)
        assertEquals(0.95, g.t0, 0.0)  // HTML: t at most 0.95
        val h = TwistGesture(0.0, 0.0, 75.0, 0.0, 1.0, 0.0, 0.5)
        h.move(75 * cos(0.05), 75 * sin(0.05))
        assertEquals(0.0, h.end(), 0.0)  // under 0.07 rad in total: none
    }

    @Test fun skyOpJsonRoundTrip() {
        val axis = DoubleArray(13).also { it[5] = 1.0; it[12] = 60.0 }
        val op = SkyOp(SkyOp.TWIST, axis).withRegion(0, 0.3).withRegion(1, 1.0).withP(0, -4 * PI)
        val back = SkyOp.of(org.json.JSONObject(op.json().toString()))!!
        assertEquals(true, back.same(op))
        assertEquals("twist", op.json().getString("type"))
        assertEquals(null, SkyOp.of(org.json.JSONObject().put("type", "future-op")))  // a type this build does not know (K4 made "round" known)
        assertEquals(26, SkyOp.pack(listOf(op)).size)
    }
}

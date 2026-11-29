package com.solidsketchapp.app.sky

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * The Twist gesture (HTML startTwist / pointermove 'twist' / pointerup): a finger holds the body at t on its axis, a
 * second finger in empty space draws circles around the top end's screen point (cx, cy). The angle it sweeps adds to
 * the body's twist so far (th0); sgn = -1 when the camera looks down the axis (HTML C.f[1] < 0). On release a twist
 * under 0.07 rad in total is none.
 */
class TwistGesture(private val cx: Double, private val cy: Double, x: Double, y: Double, private val sgn: Double, val th0: Double, t: Double) {
    val t0 = min(0.95, max(0.0, t))
    private var a = atan2(y - cy, x - cx)
    private var acc = 0.0
    var th = th0
        private set

    fun move(x: Double, y: Double): Double {
        val b = atan2(y - cy, x - cx)
        var d = b - a
        if (d > PI) d -= 2 * PI
        if (d < -PI) d += 2 * PI
        a = b; acc += d
        th = th0 + acc * sgn
        return th
    }

    /** The total twist kept on release (HTML: under 0.07 rad = none). */
    fun end(): Double = if (abs(th) < 0.07) 0.0 else th
}

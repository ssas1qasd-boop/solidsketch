package com.solidsketchapp.app.sky

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * Sky mode (M10 K2): what Sky keeps on a body, so a Sky step stays editable after Sky mode is off (docs/sky/MAPPING.md):
 * the body before Sky ([base], a mesh handle), the axis choice and the deformer parameters. The body shown is always
 * base -> refine -> deformers. In .ss it is the body entry's "sky" field (the web build keeps unknown fields).
 * K2 has Twist (t0 = where it starts on the axis, th = total angle, rad); K3 adds the other deformers here.
 */
class SkyState(val base: Long, val axis: Int = -1, val twistT0: Double = 0.0, val twistTh: Double = 0.0) {
    /** The deformer stack for SsSky (the prototype's order: scale, twist, wave, bend, spin). */
    fun ops(): DoubleArray = if (twistTh != 0.0) doubleArrayOf(SsSky.OP_TWIST, twistT0, twistTh) else DoubleArray(0)
    val empty get() = ops().isEmpty()

    fun withTwist(t0: Double, th: Double) = SkyState(base, axis, t0, th)

    /** The .ss "sky" field: the parameters and the base body's vertices and triangles (vp / tv as the body itself). */
    fun json(vp: DoubleArray, tv: IntArray): JSONObject = JSONObject().put("version", 1).put("axis", axis)
        .put("ops", JSONArray().apply { if (twistTh != 0.0) put(JSONObject().put("type", "twist").put("t0", twistT0).put("th", twistTh)) })
        .put("base", JSONObject().put("vp", JSONArray().apply { for (x in vp) put(x) }).put("tv", JSONArray().apply { for (x in tv) put(x) }))

    companion object {
        /** The parameters of a "sky" field (the base body is read by the caller): axis, twist t0, twist th. */
        fun params(o: JSONObject): DoubleArray {
            var t0 = 0.0; var th = 0.0
            val ops = o.optJSONArray("ops") ?: JSONArray()
            for (i in 0 until ops.length()) ops.optJSONObject(i)?.takeIf { it.optString("type") == "twist" }?.let { t0 = it.optDouble("t0", 0.0); th = it.optDouble("th", 0.0) }
            return doubleArrayOf(o.optInt("axis", -1).toDouble(), t0, th)
        }
    }
}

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

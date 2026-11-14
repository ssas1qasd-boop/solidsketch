package com.solidsketchapp.app

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Bend (owner 6.6h, 2026-11-12; beyond the web build v27, like the twist), its rules as the agreed concept
 * (solidsketch-bend-concept.html) has them, free of Android and the native core so the JVM unit tests check them.
 * Lengths in mm along the body's neutral axis from its start; y across it towards the side being bent to.
 */
object BendRules {
    const val UP = 0
    const val DOWN = 1
    const val LEFT = 2
    const val RIGHT = 3
    val SIDE_NAMES = arrayOf("Bend up", "Bend down", "Bend left", "Bend right")
    /** The compact panel's side chips (owner, m6.6h phone test), after the "Bending:" title. */
    val SIDE_SHORT = arrayOf("Up", "Down", "Left", "Right")

    /**
     * Owner (m7.4 + Bend phone test): tags kept apart on screen. [boxes]: x (middle), y (middle), width, height in dp,
     * in order of importance. Returns each tag's middle y: a tag overlapping one placed before it is moved down (or up,
     * whichever is nearer) by whole steps until it overlaps none, with 3 dp between tags.
     */
    fun unstack(boxes: List<DoubleArray>): List<Double> {
        val out = ArrayList<Double>()
        fun hits(x: Double, y: Double, w: Double, h: Double) = boxes.indices.take(out.size).any { j ->
            val o = boxes[j]
            abs(x - o[0]) < (w + o[2]) / 2 + 3 && abs(y - out[j]) < (h + o[3]) / 2 + 3
        }
        for (b in boxes) {
            var y = b[1]
            if (hits(b[0], y, b[2], b[3])) {
                val step = b[3] + 3
                var k = 1
                while (true) {
                    if (!hits(b[0], b[1] + k * step, b[2], b[3])) { y = b[1] + k * step; break }
                    if (!hits(b[0], b[1] - k * step, b[2], b[3])) { y = b[1] - k * step; break }
                    k++
                }
            }
            out.add(y)
        }
        return out
    }

    fun snap(v: Double) = (v * 10).roundToInt() / 10.0   // concept: Math.round(v * 10) / 10
    fun f1(v: Double) = String.format(Locale.US, "%.1f", v)
    fun f2(v: Double) = String.format(Locale.US, "%.2f", v)

    /**
     * One bend being set up: the body's [len] and its half thickness from the neutral axis towards up, down, left and
     * right ([halves]). Starts where the concept starts on its 16 mm bar: at 7/16 of the length, R three times the half
     * thickness, 90 degrees (then held to what the free part allows).
     */
    class State(val len: Double, val halves: DoubleArray) {
        var start = snap(len * 7 / 16).coerceIn(0.5, max(0.5, len - 1))
        var r = max(0.2, snap(3 * halves[UP]))
        var phi = 90.0
        var side = UP

        init { clamp() }

        /** Half the thickness towards the centre, the whole thickness that way, and the width across. */
        fun half() = halves[side]
        fun thick() = halves[side] + halves[side xor 1]
        fun width() = if (side < LEFT) halves[LEFT] + halves[RIGHT] else halves[UP] + halves[DOWN]

        /** concept valid(): the radius must be over half the thickness (0.05 mm to spare), else the inside folds. */
        val valid get() = r > half() + 0.05
        /** concept maxPhi(): what the free length allows, at most 180 degrees, in whole degrees. */
        fun maxPhi() = min(180.0, floor((len - start) / r * 180 / PI))
        fun clamp() { phi = max(0.0, min(phi, maxPhi())) }
        val arc get() = r * phi * PI / 180
        val leg get() = len - start - arc
        val atMax get() = phi >= maxPhi() && maxPhi() < 180

        /** concept angleAt: the finger at (x along, y across) round the centre (start, r), whole degrees, 0 to the most. */
        fun angleFrom(x: Double, y: Double) {
            var a = atan2(y - r, x - start) + PI / 2
            if (a < -PI / 2) a += 2 * PI
            phi = max(0.0, min(maxPhi(), Math.round(a * 180 / PI).toDouble()))
        }

        /** concept drag of the centre: R from the axis to the finger (0.1 mm steps); past the axis the bend flips side. */
        fun dragR(y: Double) {
            val v = snap(y)
            if (v < 0) side = side xor 1
            r = max(0.2, abs(v))
            clamp()
        }

        /** concept drag of the start arrows: 0.1 mm steps, 0.5 mm from the start to 1 mm before the end. */
        fun dragStart(x: Double) {
            start = snap(x).coerceIn(0.5, max(0.5, len - 1))
            clamp()
        }

        fun typeStart(v: Double) { start = v.coerceIn(0.5, max(0.5, len - 1)); clamp() }
        fun typeR(v: Double) { r = max(0.2, v); clamp() }
        fun typeAngle(v: Double) { phi = v.coerceIn(0.0, 180.0); clamp() }
        fun chooseSide(s: Int) { side = s; clamp() }

        fun status() = if (valid) "Bend ${phi.roundToInt()}° · R ${f1(r)} · arc ${f2(arc)} · length ${f1(len)} mm"
                       else "Operation refused · R must be over ${f1(half())} mm"
        fun angleTag() = if (valid) "${phi.roundToInt()}° · arc ${f2(arc)} mm" else "invalid · R < half thickness"
        fun rTag() = "R ${f1(r)} mm"
        fun startTag() = "start ${f1(start)} mm"
        fun note() = if (valid)
            (if (atMax) "Max angle here ${maxPhi().roundToInt()}°: the free part is used up. " else "") +
                "The length stays ${f1(len)} mm: held ${f1(start)} + arc ${f2(arc)} + free leg ${f2(max(0.0, leg))} mm. " +
                "Each degree you turn is a degree of bend, and the ${f1(thick())} × ${f1(width())} section does not change."
        else "The radius is smaller than half the body's thickness (${f1(half())} mm), so the inside would fold onto itself: " +
            "the bend is refused."
    }
}

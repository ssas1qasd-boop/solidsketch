package com.solidsketchapp.app

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The web Polygon tool's numbers (v27 pgPoints / pgAF / the SIDES and DISTANCE keypads). */
object PolygonRules {
    /** The n corners: centre c, first corner v. */
    fun points(c: DoubleArray, v: DoubleArray, n: Int): List<DoubleArray> {
        val r = hypot(v[0] - c[0], v[1] - c[1]); val a0 = atan2(v[1] - c[1], v[0] - c[0])
        return List(n) { i -> doubleArrayOf(c[0] + r * cos(a0 + 2 * PI * i / n), c[1] + r * sin(a0 + 2 * PI * i / n)) }
    }

    /** Across flats (odd: a corner to the opposite flat). */
    fun af(r: Double, n: Int) = if (n % 2 == 0) 2 * r * cos(PI / n) else r * (1 + cos(PI / n))

    /** The corner that gives across flats [af], keeping the direction of [v] from [c]. */
    fun cornerFor(c: DoubleArray, v: DoubleArray, n: Int, af: Double): DoubleArray {
        val k = af / af(1.0, n) / hypot(v[0] - c[0], v[1] - c[1])
        return doubleArrayOf(c[0] + (v[0] - c[0]) * k, c[1] + (v[1] - c[1]) * k)
    }

    /** web: the SIDES keypad keeps 3..64. */
    fun sides(v: Double) = Math.round(v).toInt().coerceIn(3, 64)

    fun hint(hasCentre: Boolean, placed: Boolean, n: Int) = when {
        !hasCentre -> "Polygon · $n sides · tap the centre"
        !placed -> "Polygon · tap a corner"
        else -> "Polygon · tap the sides or the size label to type them · Lock center keeps the centre"
    }
}

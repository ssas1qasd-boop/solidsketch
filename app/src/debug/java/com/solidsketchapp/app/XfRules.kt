package com.solidsketchapp.app

import kotlin.math.max
import kotlin.math.min

/** M9 items 14-16: web XF (Pattern, Rotate axis, Split) as plain numbers, for the JVM tests. Boxes are
 *  [min x, y, z, max x, y, z]; matrices column-major 4 x 4 (translation in 12..14), as sscore. */
object XfRules {
    const val PATTERN = 0
    const val ROTATE = 1
    const val SPLIT = 2
    val AXES = listOf("X", "Y", "Z")

    /** web xfSize: the box's size along [axis]. */
    fun size(box: DoubleArray, axis: Int) = box[3 + axis] - box[axis]
    /** web startXf: the spacing starts at 1.25 x the size along the axis, rounded to 0.01. */
    fun startGap(box: DoubleArray, axis: Int) = Math.round(size(box, axis) * 1.25 * 100) / 100.0
    /** web: Count 2..20 (whole), Spacing 0.1..50, Angle -180..180, Position 1..99 %. */
    fun count(v: Double) = max(2, min(20, Math.round(v).toInt()))
    fun at(percent: Double) = min(0.99, max(0.01, percent / 100))
    /** The copies' moves: k x gap along the axis, k = 1 .. count - 1 (the body itself stays). */
    fun patternMoves(axis: Int, count: Int, gap: Double): List<DoubleArray> = (1 until count).map { k ->
        DoubleArray(16).also { m -> m[0] = 1.0; m[5] = 1.0; m[10] = 1.0; m[15] = 1.0; m[12 + axis] = k * gap }
    }
    /** web xfCentre: the middle of the box. */
    fun centre(box: DoubleArray) = DoubleArray(3) { (box[it] + box[3 + it]) / 2 }
    /** web Split: the plane across [axis] at [at] of the box; the two sides as (normal, offset) for trimPlane (n . x >= d). */
    fun splitPlanes(box: DoubleArray, axis: Int, at: Double): List<Pair<DoubleArray, Double>> {
        val off = box[axis] + size(box, axis) * at
        val n = DoubleArray(3).also { it[axis] = 1.0 }
        return listOf(n to off, DoubleArray(3) { -n[it] } to -off)
    }
    fun note(kind: Int) = when (kind) {
        PATTERN -> "Linear pattern · copies in a row along an axis — set the count and spacing, then Apply"
        ROTATE -> "Rotate around axis · turns the body about an axis through its centre"
        else -> "Split body · cuts it in two with a plane across the chosen axis"
    }
}

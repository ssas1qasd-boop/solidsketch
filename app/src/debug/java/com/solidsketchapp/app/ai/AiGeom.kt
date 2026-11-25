package com.solidsketchapp.app.ai

/** AI-1: the matrices of the assistant's tools, column-major like SsMove.translation (translation in [12], [13], [14]). */
object AiGeom {
    /** A turn of [deg] about the [axis] (x, y or z) through the point [c]. Quarter turns are exact (sscore keeps them exact). */
    fun rotationAbout(c: DoubleArray, axis: Char, deg: Double): DoubleArray {
        val q = Math.round(deg / 90.0)
        val (co, si) = if (Math.abs(deg - q * 90.0) < 1e-9) when (Math.floorMod(q, 4L).toInt()) {
            0 -> 1.0 to 0.0; 1 -> 0.0 to 1.0; 2 -> -1.0 to 0.0; else -> 0.0 to -1.0
        } else Math.cos(Math.toRadians(deg)) to Math.sin(Math.toRadians(deg))
        // r[row][col]
        val r = when (axis) {
            'x' -> arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, co, -si), doubleArrayOf(0.0, si, co))
            'y' -> arrayOf(doubleArrayOf(co, 0.0, si), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(-si, 0.0, co))
            else -> arrayOf(doubleArrayOf(co, -si, 0.0), doubleArrayOf(si, co, 0.0), doubleArrayOf(0.0, 0.0, 1.0))
        }
        val m = DoubleArray(16)
        for (col in 0..2) for (row in 0..2) m[col * 4 + row] = r[row][col]
        for (row in 0..2) m[12 + row] = c[row] - (r[row][0] * c[0] + r[row][1] * c[1] + r[row][2] * c[2])
        m[15] = 1.0
        return m
    }

    /** [m] applied to the point [p] (column-major). */
    fun apply(m: DoubleArray, p: DoubleArray) = DoubleArray(3) { m[it] * p[0] + m[4 + it] * p[1] + m[8 + it] * p[2] + m[12 + it] }
}

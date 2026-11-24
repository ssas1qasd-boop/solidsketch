package com.solidsketchapp.app

import kotlin.math.abs
import kotlin.math.sqrt

/** M9 items 12-13: Scale face and Scale (body) as the web build v27 (Uniform / Non-uniform, %) as 4 x 4 column-major
 *  matrices for sscore (ss_mesh_move_face, ss_mesh_transform). */
object ScaleRules {
    /** The matrix scaling by [sx] along [u], [sy] along [v] and [sz] along [n] (unit, at right angles) about [c]. */
    fun about(c: DoubleArray, u: DoubleArray, v: DoubleArray, n: DoubleArray, sx: Double, sy: Double, sz: Double): DoubleArray {
        val m = DoubleArray(16)
        // linear part L = sx u u^T + sy v v^T + sz n n^T
        for (col in 0..2) for (row in 0..2) m[col * 4 + row] = sx * u[row] * u[col] + sy * v[row] * v[col] + sz * n[row] * n[col]
        for (row in 0..2) m[12 + row] = c[row] - (0..2).sumOf { k -> m[k * 4 + row] * c[k] }
        m[15] = 1.0
        return m
    }
    /** A face frame (u, v) at right angles to the unit normal [n] (the same rule as sscore's frameX). */
    fun frame(n: DoubleArray): Pair<DoubleArray, DoubleArray> {
        val ref = if (abs(n[2]) < 0.9) doubleArrayOf(0.0, 0.0, 1.0) else doubleArrayOf(1.0, 0.0, 0.0)
        val u = doubleArrayOf(n[1] * ref[2] - n[2] * ref[1], n[2] * ref[0] - n[0] * ref[2], n[0] * ref[1] - n[1] * ref[0])
        val l = sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2])
        for (k in 0..2) u[k] /= l
        val v = doubleArrayOf(n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0])
        return u to v
    }
    /** Scale face: in the face's plane only (the normal direction stays), about its centre; percents. */
    fun face(centre: DoubleArray, n: DoubleArray, px: Double, py: Double): DoubleArray {
        val (u, v) = frame(n)
        return about(centre, u, v, n, px / 100, py / 100, 1.0)
    }
    /** Scale body about [c] by world-axis percents. */
    fun body(c: DoubleArray, px: Double, py: Double, pz: Double) =
        about(c, doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0), px / 100, py / 100, pz / 100)
    /** Apply a matrix to a point. */
    fun apply(m: DoubleArray, p: DoubleArray) = DoubleArray(3) { r -> m[r] * p[0] + m[4 + r] * p[1] + m[8 + r] * p[2] + m[12 + r] }
    /** web: 1 % to 1000 %. */
    fun clampPct(v: Double) = v.coerceIn(1.0, 1000.0)
}

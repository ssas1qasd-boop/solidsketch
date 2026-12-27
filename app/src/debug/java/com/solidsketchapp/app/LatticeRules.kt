package com.solidsketchapp.app

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lattice deform (owner 2026-11-18, the 3ds Max FFD tutorial) without the geometry: the lattice round a body's box,
 * its control points (point (i, j, k) is number i + n0 (j + n1 k), as sscore ss_mesh_lattice reads them), picking them
 * on screen, moving the picked ones by a matrix or scaling them, and the panel's texts.
 */
object LatticeRules {
    const val BOX = 0
    const val CYLINDER = 1
    const val MAX_TRIS = 150_000

    class Lattice(val kind: Int, val n: IntArray, val frame: DoubleArray, val rest: DoubleArray) {
        val count get() = n[0] * n[1] * n[2]
        fun index(i: Int, j: Int, k: Int) = i + n[0] * (j + n[1] * k)
        /** Pairs of point numbers joined by a lattice line (box: neighbours along each axis; cylinder: rings and spokes). */
        fun lines(): List<IntArray> {
            val out = ArrayList<IntArray>()
            for (k in 0 until n[2]) for (j in 0 until n[1]) for (i in 0 until n[0]) {
                val c = index(i, j, k)
                if (i + 1 < n[0]) out.add(intArrayOf(c, index(i + 1, j, k)))
                if (kind == BOX && j + 1 < n[1]) out.add(intArrayOf(c, index(i, j + 1, k)))
                if (kind == CYLINDER && i > 0) out.add(intArrayOf(c, index(i, (j + 1) % n[1], k)))
                if (k + 1 < n[2]) out.add(intArrayOf(c, index(i, j, k + 1)))
            }
            return out
        }
    }

    /** A box lattice of nx x ny x nz points round [bounds] (min x, y, z, max x, y, z), 2 % of the diagonal ([m]) outside. */
    fun box(bounds: DoubleArray, nx: Int, ny: Int, nz: Int, m: Double = margin(bounds)): Lattice {
        val o = DoubleArray(3) { bounds[it] - m }
        val s = DoubleArray(3) { bounds[3 + it] - bounds[it] + 2 * m }
        val frame = doubleArrayOf(o[0], o[1], o[2], s[0], 0.0, 0.0, 0.0, s[1], 0.0, 0.0, 0.0, s[2])
        val n = intArrayOf(nx, ny, nz)
        val rest = DoubleArray(3 * nx * ny * nz)
        for (k in 0 until nz) for (j in 0 until ny) for (i in 0 until nx) {
            val c = i + nx * (j + ny * k)
            rest[3 * c] = o[0] + s[0] * i / (nx - 1); rest[3 * c + 1] = o[1] + s[1] * j / (ny - 1); rest[3 * c + 2] = o[2] + s[2] * k / (nz - 1)
        }
        return Lattice(BOX, n, frame, rest)
    }

    /** The world axis a round body stands on: the one whose cross-section is closest to square (ties: Z). */
    fun cylinderAxis(bounds: DoubleArray): Int {
        val e = DoubleArray(3) { bounds[3 + it] - bounds[it] }
        fun squareness(a: Int): Double { val p = e[(a + 1) % 3]; val q = e[(a + 2) % 3]; return abs(p - q) / max(max(p, q), 1e-12) }
        return listOf(2, 0, 1).minByOrNull { squareness(it) - if (it == 2) 1e-9 else 0.0 }!!
    }

    /** A cylinder lattice round [bounds]: 2 rings (the axis, the rim) x [round] points x [levels] levels along its axis. */
    fun cylinder(bounds: DoubleArray, round: Int = 8, levels: Int = 4): Lattice {
        val a = cylinderAxis(bounds)
        val e1i = (a + 1) % 3; val e2i = (a + 2) % 3
        val m = margin(bounds)
        val c = DoubleArray(3) { (bounds[it] + bounds[3 + it]) / 2 }
        // the rim holds the cross-section's corners too, so every point of the body is inside
        val r = hypot(bounds[3 + e1i] - bounds[e1i], bounds[3 + e2i] - bounds[e2i]) / 2 + m
        val o = c.copyOf(); o[a] = bounds[a] - m
        val z = DoubleArray(3); z[a] = bounds[3 + a] - bounds[a] + 2 * m
        val x = DoubleArray(3); x[e1i] = r
        val y = DoubleArray(3); y[e2i] = r
        val frame = doubleArrayOf(o[0], o[1], o[2], x[0], x[1], x[2], y[0], y[1], y[2], z[0], z[1], z[2])
        val n = intArrayOf(2, round, levels)
        val rest = DoubleArray(3 * 2 * round * levels)
        for (k in 0 until levels) for (j in 0 until round) for (i in 0 until 2) {
            val q = i + 2 * (j + round * k)
            val t = 2 * Math.PI * j / round
            for (d in 0..2) rest[3 * q + d] = o[d] + z[d] * k / (levels - 1) + i * (x[d] * cos(t) + y[d] * sin(t))
        }
        return Lattice(CYLINDER, n, frame, rest)
    }

    private fun margin(b: DoubleArray) = 0.02 * max(1e-6, sqrt((0..2).sumOf { (b[3 + it] - b[it]).let { d -> d * d } }))

    /** web-style custom size: "5", or "5 4 3" / "5x4x3" (2 to 8 each); null if not a size. */
    fun parseSize(text: String): IntArray? {
        val parts = text.trim().split(Regex("[\\sx×*,]+")).filter { it.isNotEmpty() }.map { it.toDoubleOrNull() ?: return null }
        val v = when (parts.size) { 1 -> listOf(parts[0], parts[0], parts[0]); 3 -> parts; else -> return null }
        if (v.any { it < 2 || it > 8 || it != Math.floor(it) }) return null
        return IntArray(3) { v[it].toInt() }
    }

    /** The point under the finger: within [tol] screen units, the nearest; -1 if none. [screen] holds x, y per point (NaN: off screen). */
    fun nearest(screen: DoubleArray, x: Double, y: Double, tol: Double): Int {
        var best = -1; var bd = tol
        for (c in 0 until screen.size / 2) {
            val d = hypot(screen[2 * c] - x, screen[2 * c + 1] - y)
            if (!d.isNaN() && d <= bd) { bd = d; best = c }
        }
        return best
    }

    /** The points inside the screen rectangle from (x0, y0) to (x1, y1). */
    fun inRect(screen: DoubleArray, x0: Double, y0: Double, x1: Double, y1: Double): List<Int> {
        val lx = minOf(x0, x1); val hx = maxOf(x0, x1); val ly = minOf(y0, y1); val hy = maxOf(y0, y1)
        return (0 until screen.size / 2).filter { c -> screen[2 * c] in lx..hx && screen[2 * c + 1] in ly..hy }
    }

    /** The centre of the picked points. */
    fun centre(pts: DoubleArray, sel: Collection<Int>): DoubleArray {
        val c = DoubleArray(3)
        for (i in sel) for (d in 0..2) c[d] += pts[3 * i + d]
        if (sel.isNotEmpty()) for (d in 0..2) c[d] /= sel.size
        return c
    }

    /** [from] with the picked points carried by the column-major 4x4 [m] (a Move/Rotate gizmo drag). */
    fun transform(from: DoubleArray, sel: Collection<Int>, m: DoubleArray): DoubleArray {
        val out = from.copyOf()
        for (i in sel) {
            val x = from[3 * i]; val y = from[3 * i + 1]; val z = from[3 * i + 2]
            for (r in 0..2) out[3 * i + r] = m[r] * x + m[4 + r] * y + m[8 + r] * z + m[12 + r]
        }
        return out
    }

    /** [from] with the picked points scaled by kx, ky, kz along X, Y, Z about their centre (owner 2026-11-18: per axis). */
    fun scaleAxes(from: DoubleArray, sel: Collection<Int>, kx: Double, ky: Double, kz: Double): DoubleArray {
        val c = centre(from, sel)
        val k = doubleArrayOf(kx, ky, kz)
        val out = from.copyOf()
        for (i in sel) for (d in 0..2) out[3 * i + d] = c[d] + (from[3 * i + d] - c[d]) * k[d]
        return out
    }

    /** [from] with the picked points scaled by [k] about their centre. */
    fun scale(from: DoubleArray, sel: Collection<Int>, k: Double): DoubleArray {
        val c = centre(from, sel)
        val out = from.copyOf()
        for (i in sel) for (d in 0..2) out[3 * i + d] = c[d] + (from[3 * i + d] - c[d]) * k
        return out
    }

    fun hint(picked: Int, total: Int, boxSelect: Boolean, whole: Boolean = false) = when {
        whole -> "Lattice · the gizmo moves or turns the whole lattice; the body inside follows"
        boxSelect -> "Lattice deform · drag a frame round the control points to pick them"
        picked == 0 -> "Lattice deform · tap control points to pick them (or Select all), then drag the gizmo"
        else -> "Lattice deform · $picked of $total points · drag the gizmo to move or turn them"
    }
}

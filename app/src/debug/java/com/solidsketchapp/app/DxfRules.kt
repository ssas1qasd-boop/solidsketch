package com.solidsketchapp.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** M9 item 20 (owner: DXF only, LINE, LWPOLYLINE, ARC, CIRCLE; no DWG): a DXF drawing as sketch lines and circles,
 *  as the web build's importer reads it (arcs and bulges as straight pieces: 72 per turn, at least 8). */
object DxfRules {
    class Drawing(val segs: List<DoubleArray>, val circles: List<DoubleArray>) {  // [ax, ay, bx, by], [cx, cy, r]
        val empty get() = segs.isEmpty() && circles.isEmpty()
        /** [min x, min y, max x, max y]. */
        fun box(): DoubleArray {
            val b = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
            fun add(x: Double, y: Double) { b[0] = minOf(b[0], x); b[1] = minOf(b[1], y); b[2] = maxOf(b[2], x); b[3] = maxOf(b[3], y) }
            for (s in segs) { add(s[0], s[1]); add(s[2], s[3]) }
            for (c in circles) { add(c[0] - c[2], c[1] - c[2]); add(c[0] + c[2], c[1] + c[2]) }
            return b
        }
        /** Scaled by [k] about the origin after moving the box centre there when [centred]. */
        fun placed(k: Double, centred: Boolean): Drawing {
            val b = box()
            val cx = if (centred) (b[0] + b[2]) / 2 else 0.0
            val cy = if (centred) (b[1] + b[3]) / 2 else 0.0
            return Drawing(segs.map { doubleArrayOf((it[0] - cx) * k, (it[1] - cy) * k, (it[2] - cx) * k, (it[3] - cy) * k) },
                circles.map { doubleArrayOf((it[0] - cx) * k, (it[1] - cy) * k, it[2] * k) })
        }
    }

    const val ONE_TO_ONE = 0
    const val FIT_20 = 1
    const val MM_TO_CM = 2
    val SCALE_NAMES = listOf("1 : 1", "Fit to 20", "mm → cm (0.1)")
    /** web: Fit to 20 makes the larger side 20 mm; mm → cm multiplies by 0.1. */
    fun scale(mode: Int, d: Drawing): Double = when (mode) {
        FIT_20 -> { val b = d.box(); val s = max(b[2] - b[0], b[3] - b[1]); if (s > 0) 20 / s else 1.0 }
        MM_TO_CM -> 0.1
        else -> 1.0
    }

    private fun pieces(sweep: Double) = max(8, ceil(abs(sweep) / (2 * PI) * 72).toInt())

    /** Arc about (cx, cy), radius r, from a0 to a1 radians counter-clockwise, as segments. */
    fun arc(cx: Double, cy: Double, r: Double, a0: Double, a1: Double): List<DoubleArray> {
        var sweep = a1 - a0
        while (sweep <= 1e-12) sweep += 2 * PI
        val n = pieces(sweep)
        return (0 until n).map { i ->
            val t0 = a0 + sweep * i / n; val t1 = a0 + sweep * (i + 1) / n
            doubleArrayOf(cx + r * cos(t0), cy + r * sin(t0), cx + r * cos(t1), cy + r * sin(t1))
        }
    }

    /** web bulgePoints: the arc from p to q with DXF bulge b (tan of a quarter of the included angle; + is counter-clockwise). */
    fun bulge(px: Double, py: Double, qx: Double, qy: Double, b: Double): List<DoubleArray> {
        if (abs(b) < 1e-12) return listOf(doubleArrayOf(px, py, qx, qy))
        val theta = 4 * atan(b)
        val c = hypot(qx - px, qy - py)
        val r = c / (2 * sin(abs(theta) / 2))
        val mx = (px + qx) / 2; val my = (py + qy) / 2
        val h = r * cos(abs(theta) / 2)  // centre's distance from the chord's middle
        val ux = -(qy - py) / c; val uy = (qx - px) / c  // left of p -> q
        val side = if ((b > 0) == (abs(theta) < PI)) 1.0 else -1.0
        val cx = mx + ux * h * side; val cy = my + uy * h * side
        val a0 = atan2(py - cy, px - cx)
        val n = pieces(theta)
        val out = ArrayList<DoubleArray>()
        var lx = px; var ly = py
        for (i in 1..n) {
            val (x, y) = if (i == n) qx to qy else (a0 + theta * i / n).let { cx + r * cos(it) to cy + r * sin(it) }
            out.add(doubleArrayOf(lx, ly, x, y)); lx = x; ly = y
        }
        return out
    }

    /** Reads the ENTITIES of a DXF text (ASCII). Other entities are skipped and counted. */
    fun parse(text: String): Pair<Drawing, Int> {
        val lines = text.replace("\r", "").split("\n")
        val pairs = ArrayList<Pair<Int, String>>()
        var i = 0
        while (i + 1 < lines.size) { lines[i].trim().toIntOrNull()?.let { pairs.add(it to lines[i + 1].trim()) }; i += 2 }
        val segs = ArrayList<DoubleArray>(); val circles = ArrayList<DoubleArray>()
        var skipped = 0
        var k = 0
        var inEntities = false
        while (k < pairs.size) {
            val (code, v) = pairs[k]
            if (code == 2 && v == "ENTITIES") inEntities = true
            if (code == 0 && v == "ENDSEC") inEntities = false
            if (code != 0 || !inEntities || v == "SECTION" || v == "ENDSEC") { k++; continue }
            // one entity: its group pairs up to the next code 0
            var e = k + 1
            while (e < pairs.size && pairs[e].first != 0) e++
            val g = pairs.subList(k + 1, e)
            fun num(c: Int) = g.firstOrNull { it.first == c }?.second?.toDoubleOrNull()
            when (v) {
                "LINE" -> { val a = num(10); val b = num(20); val c = num(11); val d = num(21); if (a != null && b != null && c != null && d != null) segs.add(doubleArrayOf(a, b, c, d)) }
                "CIRCLE" -> { val a = num(10); val b = num(20); val r = num(40); if (a != null && b != null && r != null && r > 0) circles.add(doubleArrayOf(a, b, r)) }
                "ARC" -> {
                    val a = num(10); val b = num(20); val r = num(40); val s0 = num(50); val s1 = num(51)
                    if (a != null && b != null && r != null && s0 != null && s1 != null && r > 0) segs.addAll(arc(a, b, r, Math.toRadians(s0), Math.toRadians(s1)))
                }
                "LWPOLYLINE" -> {
                    val closed = ((num(70) ?: 0.0).toInt() and 1) == 1
                    val pts = ArrayList<DoubleArray>()  // x, y, bulge
                    for (p in g) when (p.first) {
                        10 -> pts.add(doubleArrayOf(p.second.toDoubleOrNull() ?: 0.0, 0.0, 0.0))
                        20 -> pts.lastOrNull()?.set(1, p.second.toDoubleOrNull() ?: 0.0)
                        42 -> pts.lastOrNull()?.set(2, p.second.toDoubleOrNull() ?: 0.0)
                    }
                    val n = pts.size
                    for (j in 0 until (if (closed) n else n - 1)) {
                        val p = pts[j]; val q = pts[(j + 1) % n]
                        segs.addAll(bulge(p[0], p[1], q[0], q[1], p[2]))
                    }
                }
                else -> skipped++
            }
            k = e
        }
        return Drawing(segs, circles) to skipped
    }

    /** M9 item 21, web Export DXF drawing: a minimal DXF (R12 ENTITIES, LINE only) of the top view: [layers] name -> its
     *  segments [ax, ay, bx, by] (web: the body edges seen from the top, the current sketch). */
    fun write(layers: List<Pair<String, List<DoubleArray>>>): String {
        val sb = StringBuilder("0\nSECTION\n2\nENTITIES\n")
        fun n(v: Double) = "%.6f".format(java.util.Locale.US, v).trimEnd('0').trimEnd('.').ifEmpty { "0" }
        for ((layer, segs) in layers) for (g in segs)
            sb.append("0\nLINE\n8\n").append(layer).append("\n10\n").append(n(g[0])).append("\n20\n").append(n(g[1])).append("\n30\n0\n11\n")
                .append(n(g[2])).append("\n21\n").append(n(g[3])).append("\n31\n0\n")
        return sb.append("0\nENDSEC\n0\nEOF\n").toString()
    }
}

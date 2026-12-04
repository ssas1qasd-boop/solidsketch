package com.solidsketchapp.app.ai

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** AI plan Phase 1 (owner 2026-12-03): the app's own drawing of a built part. Plain Kotlin (the factory runs it on the
 *  JVM, the phone can run the same code): [edges] projects a mesh into a view (feature edges sharper than 25° and the
 *  silhouette; hidden parts dashed, found with a depth buffer), [pdf] writes an A4 sheet with the title, the notes (the
 *  numbers the model reads as text), the parts list and the Front / Top / Side views with their overall sizes. */
object AiSheet {
    /** A view: [r] right, [u] up, [b] towards the viewer (third-angle style names, Z up). */
    class View(val name: String, val r: DoubleArray, val u: DoubleArray, val b: DoubleArray)
    val FRONT = View("Front", doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(0.0, -1.0, 0.0))
    val TOP = View("Top", doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))
    val SIDE = View("Side (right)", doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(1.0, 0.0, 0.0))

    /** A 2D segment in model mm of the view; [hidden] = behind the part. */
    class Seg(val x1: Double, val y1: Double, val x2: Double, val y2: Double, val hidden: Boolean)

    /** One body: welded points (x, y, z each) and triangles (3 point numbers each), as SsFile.points / triangles. */
    class Mesh(val vp: DoubleArray, val tv: IntArray)

    private fun dot(a: DoubleArray, i: Int, v: DoubleArray) = a[3 * i] * v[0] + a[3 * i + 1] * v[1] + a[3 * i + 2] * v[2]

    /** The visible and hidden edges of [meshes] seen in [view]. */
    fun edges(meshes: List<Mesh>, view: View, px: Int = 1400): List<Seg> {
        // projected points
        val all = meshes.map { m -> val n = m.vp.size / 3; Triple(DoubleArray(n) { dot(m.vp, it, view.r) }, DoubleArray(n) { dot(m.vp, it, view.u) }, DoubleArray(n) { dot(m.vp, it, view.b) }) }
        var x0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
        for ((xs, ys, _) in all) { for (v in xs) { x0 = min(x0, v); x1 = max(x1, v) }; for (v in ys) { y0 = min(y0, v); y1 = max(y1, v) } }
        val span = max(x1 - x0, y1 - y0).coerceAtLeast(1e-6)
        val sc = (px - 4) / span
        val w = ceil((x1 - x0) * sc).toInt() + 4; val h = ceil((y1 - y0) * sc).toInt() + 4
        val zb = FloatArray(w * h) { Float.NEGATIVE_INFINITY }
        fun gx(x: Double) = (x - x0) * sc + 2
        fun gy(y: Double) = (y - y0) * sc + 2
        // depth buffer: the nearest depth at each pixel centre
        for ((mi, m) in meshes.withIndex()) {
            val (xs, ys, ds) = all[mi]
            for (t in 0 until m.tv.size / 3) {
                val a = m.tv[3 * t]; val b = m.tv[3 * t + 1]; val c = m.tv[3 * t + 2]
                val ax = gx(xs[a]); val ay = gy(ys[a]); val bx = gx(xs[b]); val by = gy(ys[b]); val cx = gx(xs[c]); val cy = gy(ys[c])
                val area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
                if (abs(area) < 1e-12) continue
                val ix0 = max(0, min(ax, min(bx, cx)).toInt()); val ix1 = min(w - 1, ceil(max(ax, max(bx, cx))).toInt())
                val iy0 = max(0, min(ay, min(by, cy)).toInt()); val iy1 = min(h - 1, ceil(max(ay, max(by, cy))).toInt())
                for (iy in iy0..iy1) for (ix in ix0..ix1) {
                    val px0 = ix + 0.5; val py0 = iy + 0.5
                    val l1 = ((bx - px0) * (cy - py0) - (by - py0) * (cx - px0)) / area
                    val l2 = ((cx - px0) * (ay - py0) - (cy - py0) * (ax - px0)) / area
                    val l3 = 1 - l1 - l2
                    if (l1 < -1e-9 || l2 < -1e-9 || l3 < -1e-9) continue
                    val d = (l1 * ds[a] + l2 * ds[b] + l3 * ds[c]).toFloat()
                    val k = iy * w + ix; if (d > zb[k]) zb[k] = d
                }
            }
        }
        fun depthAt(x: Double, y: Double): Float {
            // the farthest of the 3 x 3 pixels round the point: an edge is hidden only when the part covers it all round
            // (a silhouette has the background or the far side next to it; the nearest pixel hid every silhouette)
            var best = Float.POSITIVE_INFINITY
            val cx = gx(x).toInt(); val cy = gy(y).toInt()
            for (j in -1..1) for (i in -1..1) { val ix = cx + i; val iy = cy + j
                best = min(best, if (ix in 0 until w && iy in 0 until h) zb[iy * w + ix] else Float.NEGATIVE_INFINITY) }
            return best
        }
        val eps = 3.0 / sc + span * 1e-4
        val out = ArrayList<Seg>()
        for ((mi, m) in meshes.withIndex()) {
            val (xs, ys, ds) = all[mi]
            val nt = m.tv.size / 3
            val nrm = DoubleArray(nt * 3)
            for (t in 0 until nt) {
                val a = m.tv[3 * t]; val b = m.tv[3 * t + 1]; val c = m.tv[3 * t + 2]
                val ux = m.vp[3 * b] - m.vp[3 * a]; val uy = m.vp[3 * b + 1] - m.vp[3 * a + 1]; val uz = m.vp[3 * b + 2] - m.vp[3 * a + 2]
                val vx = m.vp[3 * c] - m.vp[3 * a]; val vy = m.vp[3 * c + 1] - m.vp[3 * a + 1]; val vz = m.vp[3 * c + 2] - m.vp[3 * a + 2]
                var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
                val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-30); nx /= l; ny /= l; nz /= l
                nrm[3 * t] = nx; nrm[3 * t + 1] = ny; nrm[3 * t + 2] = nz
            }
            val faces = HashMap<Long, IntArray>()  // edge (lo, hi) -> up to 2 triangles
            for (t in 0 until nt) for (e in 0..2) {
                val p = m.tv[3 * t + e]; val q = m.tv[3 * t + (e + 1) % 3]
                val key = min(p, q).toLong() shl 32 or max(p, q).toLong()
                val f = faces.getOrPut(key) { intArrayOf(-1, -1) }; if (f[0] < 0) f[0] = t else f[1] = t
            }
            val cos25 = 0.9063
            for ((key, f) in faces) {
                val p = (key shr 32).toInt(); val q = (key and 0xffffffffL).toInt()
                val sharp: Boolean; val sil: Boolean
                if (f[1] < 0) { sharp = true; sil = false } else {
                    val d = nrm[3 * f[0]] * nrm[3 * f[1]] + nrm[3 * f[0] + 1] * nrm[3 * f[1] + 1] + nrm[3 * f[0] + 2] * nrm[3 * f[1] + 2]
                    sharp = d < cos25
                    val s0 = nrm[3 * f[0]] * view.b[0] + nrm[3 * f[0] + 1] * view.b[1] + nrm[3 * f[0] + 2] * view.b[2]
                    val s1 = nrm[3 * f[1]] * view.b[0] + nrm[3 * f[1] + 1] * view.b[1] + nrm[3 * f[1] + 2] * view.b[2]
                    sil = (s0 > 1e-6) != (s1 > 1e-6)
                }
                if (!sharp && !sil) continue
                val len = sqrt((xs[q] - xs[p]).let { it * it } + (ys[q] - ys[p]).let { it * it })
                if (len * sc < 0.3) continue  // edge seen end-on
                val n = max(2, (len * sc / 1.5).toInt())
                var runStart = 0.0; var runHidden: Boolean? = null
                for (i in 0..n) {
                    val s = i.toDouble() / n
                    val x = xs[p] + (xs[q] - xs[p]) * s; val y = ys[p] + (ys[q] - ys[p]) * s; val d = ds[p] + (ds[q] - ds[p]) * s
                    val hid = d < depthAt(x, y) - eps
                    if (runHidden == null) { runHidden = hid; runStart = s }
                    else if (hid != runHidden || i == n) {
                        val sEnd = if (i == n && hid == runHidden) 1.0 else s
                        out += Seg(xs[p] + (xs[q] - xs[p]) * runStart, ys[p] + (ys[q] - ys[p]) * runStart,
                                xs[p] + (xs[q] - xs[p]) * sEnd, ys[p] + (ys[q] - ys[p]) * sEnd, runHidden)
                        runHidden = hid; runStart = s
                    }
                }
            }
        }
        return merge(out)
    }

    /** Pieces on one line joined (a circle seen edge-on is 64 pieces; a dash pattern restarts on every piece), and the
     *  hidden parts that a visible line covers dropped. */
    fun merge(segs: List<Seg>): List<Seg> {
        class Run(val ux: Double, val uy: Double, val off: Double, val hidden: Boolean) { val iv = ArrayList<DoubleArray>() }
        val runs = HashMap<String, Run>()
        for (s in segs) {
            var ux = s.x2 - s.x1; var uy = s.y2 - s.y1; val l = Math.hypot(ux, uy); if (l < 1e-9) continue
            ux /= l; uy /= l; if (ux < -1e-9 || (abs(ux) <= 1e-9 && uy < 0)) { ux = -ux; uy = -uy }
            val off = -uy * s.x1 + ux * s.y1
            val key = "${Math.round(Math.atan2(uy, ux) * 2000)}:${Math.round(off * 50)}:${s.hidden}"
            val r = runs.getOrPut(key) { Run(ux, uy, off, s.hidden) }
            val t1 = s.x1 * r.ux + s.y1 * r.uy; val t2 = s.x2 * r.ux + s.y2 * r.uy
            r.iv += doubleArrayOf(min(t1, t2), max(t1, t2))
        }
        fun joined(iv: List<DoubleArray>): List<DoubleArray> {
            val o = ArrayList<DoubleArray>()
            for (i in iv.sortedBy { it[0] }) { val last = o.lastOrNull(); if (last != null && i[0] <= last[1] + 0.02) last[1] = max(last[1], i[1]) else o += doubleArrayOf(i[0], i[1]) }
            return o
        }
        val out = ArrayList<Seg>()
        for ((key, r) in runs) {
            var iv = joined(r.iv)
            if (r.hidden) runs[key.removeSuffix("true") + "false"]?.let { v ->
                val vis = joined(v.iv); val cut = ArrayList<DoubleArray>()
                for (i in iv) { var a = i[0]
                    for (w in vis) { if (w[1] <= a || w[0] >= i[1]) continue; if (w[0] > a) cut += doubleArrayOf(a, w[0]); a = max(a, w[1]) }
                    if (a < i[1]) cut += doubleArrayOf(a, i[1]) }
                iv = cut
            }
            for (i in iv) if (i[1] - i[0] > 0.05) {
                val px = -r.uy * r.off; val py = r.ux * r.off
                out += Seg(px + r.ux * i[0], py + r.uy * i[0], px + r.ux * i[1], py + r.uy * i[1], r.hidden)
            }
        }
        return out
    }

    // ---- a minimal PDF (A4, Helvetica, WinAnsi: Ø × ° are in it) ----

    private class Page {
        val sb = StringBuilder()
        fun line(x1: Double, y1: Double, x2: Double, y2: Double, wPt: Double, dash: Boolean) {
            sb.append(f(wPt)).append(" w ").append(if (dash) "[2.5 1.8] 0 d " else "[] 0 d ")
                .append(f(x1)).append(' ').append(f(y1)).append(" m ").append(f(x2)).append(' ').append(f(y2)).append(" l S\n")
        }
        fun text(x: Double, y: Double, size: Double, t: String, bold: Boolean = false, center: Boolean = false) {
            val xx = if (center) x - width(t, size) / 2 else x
            sb.append("BT /").append(if (bold) "F2" else "F1").append(' ').append(f(size)).append(" Tf ").append(f(xx)).append(' ').append(f(y))
                .append(" Td (").append(esc(t)).append(") Tj ET\n")
        }
    }
    private fun f(v: Double) = String.format(java.util.Locale.US, "%.2f", v)
    private fun width(t: String, size: Double) = t.length * size * 0.52
    private fun esc(t: String) = t.replace("−", "-").replace("–", "-").replace("·", "-").replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
        .map { if (it.code < 256) it else '?' }.joinToString("")

    /** One sheet. [notes]: the lines of text (all numbers the model needs); [parts]: parts list rows; [views]: name to its
     *  segments; [sizes]: per view, the overall width and height to dimension (mm). Returns the PDF bytes. */
    fun pdf(title: String, drawingNo: String, notes: List<String>, parts: List<String>, meshes: List<Mesh>): ByteArray {
        val W = 595.28; val H = 841.89; val mm = 72 / 25.4
        // owner 2026-12-04: a crowded drawing goes over more sheets, never skipped. Sheet 1 keeps at least 120 mm for
        // the views; the text lines that do not fit continue on sheets 2, 3, ...
        val text = ArrayList<Pair<String, Boolean>>()  // (line, bold)
        notes.forEach { text += it to false }
        text += "" to false; text += "Parts list" to true; text += "N   Part / size" to false
        parts.forEachIndexed { i, p -> text += "${i + 1}   $p" to false }
        val step = 5.2 * mm
        val first = ((H - 42 * mm - 25 * mm - 120 * mm) / step).toInt().coerceAtLeast(1)
        val more = ((H - 42 * mm - 20 * mm) / step).toInt()
        val rest = (text.size - first).coerceAtLeast(0)
        val sheets = 1 + (rest + more - 1) / more
        fun frame(pg: Page, n: Int) {
            pg.line(10 * mm, 10 * mm, W - 10 * mm, 10 * mm, 0.8, false); pg.line(W - 10 * mm, 10 * mm, W - 10 * mm, H - 10 * mm, 0.8, false)
            pg.line(W - 10 * mm, H - 10 * mm, 10 * mm, H - 10 * mm, 0.8, false); pg.line(10 * mm, H - 10 * mm, 10 * mm, 10 * mm, 0.8, false)
            pg.text(18 * mm, H - 25 * mm, 15.0, title, bold = true)
            pg.text(18 * mm, H - 32 * mm, 9.0, "Drawing $drawingNo - Sheet $n of $sheets - All dimensions in mm - Z up - third-angle views")
        }
        val pg = Page(); frame(pg, 1)
        var y = H - 42 * mm
        for ((t, bold) in text.take(first)) { pg.text(18 * mm, y, if (bold) 10.0 else 9.0, t, bold = bold); y -= step }
        if (sheets > 1) { pg.text(18 * mm, y, 9.0, "(continued on sheet 2)"); y -= step }
        val extra = ArrayList<Page>()
        for (k in 1 until sheets) {
            val p2 = Page(); frame(p2, k + 1); var y2 = H - 42 * mm
            for ((t, bold) in text.drop(first + (k - 1) * more).take(more)) { p2.text(18 * mm, y2, if (bold) 10.0 else 9.0, t, bold = bold); y2 -= step }
            extra += p2
        }
        // views: Top above Front, Side right of Front (third angle), one scale for all
        val vs = listOf(FRONT, TOP, SIDE).associateWith { edges(meshes, it) }
        fun ext(v: View): DoubleArray {
            var a = Double.MAX_VALUE; var b = -a; var c = a; var d = -a
            for (m in meshes) for (i in 0 until m.vp.size / 3) { val x = dot(m.vp, i, v.r); val yy = dot(m.vp, i, v.u); a = min(a, x); b = max(b, x); c = min(c, yy); d = max(d, yy) }
            return doubleArrayOf(a, b, c, d)
        }
        val ef = ext(FRONT); val et = ext(TOP); val es = ext(SIDE)
        val areaW = W - 40 * mm - 30 * mm; val areaTop = y - 12 * mm; val areaH = areaTop - 25 * mm
        val needW = (ef[1] - ef[0]) + (es[1] - es[0]); val needH = (ef[3] - ef[2]) + (et[3] - et[2])
        val scale = min(areaW / needW.coerceAtLeast(1e-6), areaH / needH.coerceAtLeast(1e-6)) * 0.80
        val gap = 22 * mm
        val fx = 25 * mm + 12 * mm; val fy = 25 * mm + 12 * mm  // front view lower-left
        val place = mapOf(FRONT to doubleArrayOf(fx - ef[0] * scale, fy - ef[2] * scale),
            TOP to doubleArrayOf(fx - et[0] * scale, fy + (ef[3] - ef[2]) * scale + gap - et[2] * scale),
            SIDE to doubleArrayOf(fx + (ef[1] - ef[0]) * scale + gap - es[0] * scale, fy - es[2] * scale))
        pg.text(W - 18 * mm, 14 * mm, 8.0, "Scale 1 : ${f(1 / (scale / mm))}".replace(".00", ""), center = true)
        for ((v, segs) in vs) {
            val (ox, oy) = place[v]!!.let { it[0] to it[1] }
            for (s in segs) pg.line(ox + s.x1 * scale, oy + s.y1 * scale, ox + s.x2 * scale, oy + s.y2 * scale, if (s.hidden) 0.35 else 0.7, s.hidden)
            val e = ext(v)
            val l = ox + e[0] * scale; val r = ox + e[1] * scale; val b = oy + e[2] * scale; val t = oy + e[3] * scale
            pg.text((l + r) / 2, b - 12 * mm, 8.5, "${v.name} view", center = true)
            // overall width under the view, overall height left of it
            val dy = b - 6 * mm
            pg.line(l, dy, r, dy, 0.3, false); pg.line(l, b - 1.5 * mm, l, dy - 1.5 * mm, 0.3, false); pg.line(r, b - 1.5 * mm, r, dy - 1.5 * mm, 0.3, false)
            pg.text((l + r) / 2, dy + 1.2 * mm, 8.0, num(e[1] - e[0]), center = true)
            val dx = l - 6 * mm
            pg.line(dx, b, dx, t, 0.3, false); pg.line(l - 1.5 * mm, b, dx - 1.5 * mm, b, 0.3, false); pg.line(l - 1.5 * mm, t, dx - 1.5 * mm, t, 0.3, false)
            pg.text(dx - 1.2 * mm - width(num(e[3] - e[2]), 8.0), (b + t) / 2, 8.0, num(e[3] - e[2]))
        }
        return write(listOf(pg.sb.toString()) + extra.map { it.sb.toString() })
    }

    /** [v] to 3 significant figures, as plain text. */
    fun num3(v: Double): String = java.math.BigDecimal(v).round(java.math.MathContext(3)).stripTrailingZeros().toPlainString()

    fun num(v: Double): String { val r = Math.round(v * 100) / 100.0; return if (r == Math.rint(r)) r.toLong().toString() else r.toString() }

    private fun write(contents: List<String>): ByteArray {
        val n = contents.size  // objects: 1 catalog, 2 pages, 3 + 2 i page i, 4 + 2 i its content, then the two fonts
        val f1 = 3 + 2 * n; val f2 = f1 + 1
        val objs = ArrayList<Any>()
        objs += "<< /Type /Catalog /Pages 2 0 R >>"
        objs += "<< /Type /Pages /Kids [${(0 until n).joinToString(" ") { "${3 + 2 * it} 0 R" }}] /Count $n >>"
        for ((i, c) in contents.withIndex()) {
            objs += "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] /Resources << /Font << /F1 $f1 0 R /F2 $f2 0 R >> >> /Contents ${4 + 2 * i} 0 R >>"
            objs += java.io.ByteArrayOutputStream().also { o -> java.util.zip.DeflaterOutputStream(o).use { it.write(c.toByteArray(Charsets.ISO_8859_1)) } }.toByteArray()
        }
        objs += "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"
        objs += "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>"
        val out = java.io.ByteArrayOutputStream()
        fun put(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        put("%PDF-1.4\n%âãÏÓ\n")
        val offs = IntArray(objs.size)
        for ((i, o) in objs.withIndex()) {
            offs[i] = out.size()
            put("${i + 1} 0 obj\n")
            if (o is String) put(o) else { val body = o as ByteArray; put("<< /Length ${body.size} /Filter /FlateDecode >>\nstream\n"); out.write(body); put("\nendstream") }
            put("\nendobj\n")
        }
        val x = out.size()
        put("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n")
        for (o in offs) put(String.format(java.util.Locale.US, "%010d 00000 n \n", o))
        put("trailer\n<< /Size ${objs.size + 1} /Root 1 0 R >>\nstartxref\n$x\n%%EOF\n")
        return out.toByteArray()
    }
}

package com.solidsketchapp.app.sky

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * M10 K6 (agent C): the sketch scene's drawing over the Editor's 3D view (HTML block 3 draw(): the profile with its corner
 * dots and sizes, the copies, the rectangle / circle / polygon being dragged, the polylines, the purple axis and the
 * stroke being drawn, the blue pin and the Revolve circle with its angle) and its status line (HTML #rst).
 */
@Composable
fun SkySketchLayer(t: SkySketchTool, frame: Int, project: (DoubleArray) -> DoubleArray?) {
    val s = t.sketch
    @Suppress("UNUSED_VARIABLE") val k = t.tick + frame  // redrawn on every sketch change and camera move
    if (!s.active) return
    val orange = Color(0xFFFFB454); val purple = Color(0xFFA855F7)
    Canvas(Modifier.fillMaxSize()) {
        val dp = 1.dp.toPx()
        fun P(p: DoubleArray, z: Double = 0.0): Offset? = project(doubleArrayOf(p[0], p[1], z))?.let { Offset((it[0] * dp).toFloat(), (it[1] * dp).toFloat()) }
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true; color = 0xFFFFB454.toInt() }
        fun text(str: String, o: Offset, size: Float = 14f, center: Boolean = false) {
            paint.textSize = size * dp; paint.textAlign = if (center) android.graphics.Paint.Align.CENTER else android.graphics.Paint.Align.LEFT
            drawContext.canvas.nativeCanvas.drawText(str, o.x, o.y, paint)
        }
        fun poly(pts: List<DoubleArray>, fill: Color?, stroke: Color, w: Float, closed: Boolean = true, dashed: Boolean = false, dots: Boolean = false, z: Double = 0.0, pr: SkySketch.Prof? = null) {
            val q = pts.mapNotNull { if (pr?.frame != null) project(s.p3(pr, it))?.let { o -> Offset((o[0] * dp).toFloat(), (o[1] * dp).toFloat()) } else P(it, z) }
            if (q.size < 2) return
            val path = Path().apply { moveTo(q[0].x, q[0].y); for (o in q.drop(1)) lineTo(o.x, o.y); if (closed) close() }
            if (fill != null) drawPath(path, fill)
            drawPath(path, stroke, style = Stroke(w * dp, join = StrokeJoin.Round, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6 * dp, 5 * dp)) else null))
            if (dots) for (o in q) drawCircle(stroke, 4 * dp, o)
        }
        val body = s.hasBody()
        if (s.hasRect) {
            poly(s.prof, if (body) orange.copy(alpha = .12f) else orange.copy(alpha = .22f), orange, 2.5f, dots = s.ptype != "circle", z = s.pz)
            if (!body) {
                val lo = s.prof.mapNotNull { P(it) }.maxByOrNull { it.y }
                val cx = s.prof.mapNotNull { P(it) }.map { it.x }.average().toFloat()
                if (s.plabel.isNotEmpty() && lo != null) text(s.plabel, Offset(cx, lo.y + 22 * dp), 13f, true)
                if (s.ptype == "circle") P(doubleArrayOf(s.prof.minOf { it[0] } + max(1.5, s.rw * 0.12), s.pc[1]))?.let { text("Ø ${SkySketch.num(s.rw)} mm", it + Offset(4 * dp, 4 * dp), 13f) }
                if (s.ptype == "rect") {
                    val g = max(1.8, s.rh * 0.15)
                    P(doubleArrayOf(s.pc[0], s.prof.minOf { it[1] } - g))?.let { text("${SkySketch.num(s.rw)} mm", it, 13f, true) }
                    P(doubleArrayOf(s.prof.maxOf { it[0] } + g * 1.3, s.pc[1]))?.let { text("${SkySketch.num(s.rh)} mm", it, 13f, true) }
                }
            }
        }
        for ((i, pr) in s.extra.withIndex()) poly(pr.p, orange.copy(alpha = if (i == s.moveProf) .4f else .16f), orange, if (i == s.moveProf) 3f else 2f, z = pr.z, pr = pr)
        // F (HTML draw loop 'selF()'): the selected face blue, the push / move label beside the finger
        s.selF()?.let { f ->
            val q = f.pts.mapNotNull { project(it)?.let { o -> Offset((o[0] * dp).toFloat(), (o[1] * dp).toFloat()) } }
            if (q.size == f.pts.size) {
                val path = Path().apply { moveTo(q[0].x, q[0].y); for (o in q.drop(1)) lineTo(o.x, o.y); close() }
                drawPath(path, Color(0x594F9CF0)); drawPath(path, Color(0xFF4F9CF0), style = Stroke(2.5f * dp))
            }
            val op = s.fopNow(); val fp = s.fopFinger()
            if (op != null && fp != null) {
                val lab = (if (op.first == "push") "Push " else "Move in its plane · ") + (if (op.second > 0 && op.first == "push") "+" else "") + SkySketch.num1(op.second) + " mm"
                paint.color = 0xFF4F9CF0.toInt(); text(lab, Offset(((fp[0] + 22) * dp).toFloat(), ((fp[1] - 26) * dp).toFloat()), 16f); paint.color = 0xFFFFB454.toInt()
            }
        }
        // D / E (HTML draw loop 'neck && neck.r > 0'): the circle on the face (dashed while drawn), its centre, the label
        s.neck?.takeIf { it.r > 0 }?.let { nk ->
            fun Q(p: DoubleArray) = project(p)?.let { Offset((it[0] * dp).toFloat(), (it[1] * dp).toFloat()) }
            val f = s.neckFinger()
            if (f?.first == "fcirc" || (nk.h < 0.01 && abs(nk.e) <= 0.01)) {
                val q = s.neckRing(nk.h).mapNotNull(::Q)
                if (q.size > 2) drawPath(Path().apply { moveTo(q[0].x, q[0].y); for (o in q.drop(1)) lineTo(o.x, o.y); close() }, orange,
                    style = Stroke(2.5f * dp, pathEffect = if (f?.first == "fcirc") PathEffect.dashPathEffect(floatArrayOf(6 * dp, 5 * dp)) else null))
                Q(nk.c)?.let { drawCircle(orange, 4 * dp, it) }
            }
            val lab = when (f?.first) { "fcirc" -> "Ø ${SkySketch.num1(nk.r * 2)} mm · on the face"; "neckh" -> "H ${SkySketch.num1(nk.h)} mm"
                "neckx" -> "H ${SkySketch.num1(nk.e)} mm · along the face normal"; else -> null }
            if (lab != null && f != null) text(lab, Offset(((f.second[0] + 22) * dp).toFloat(), ((f.second[1] - 22) * dp).toFloat()), 16f)
        }
        // C (HTML draw loop 'th && loft && extra.length && tiltE >= 0'): the untilted top dashed, the hinge edge blue, the
        // angle beside the dragging finger
        if (s.tiltHold() && s.tiltE >= 0) {
            fun Q(p: DoubleArray) = project(p)?.let { Offset((it[0] * dp).toFloat(), (it[1] * dp).toFloat()) }
            val T = s.topPts(); val R0 = s.topRaw(); val K = T.size
            if (s.tilt != 0.0) {
                val q = R0.mapNotNull(::Q)
                if (q.size == K) drawPath(Path().apply { moveTo(q[0].x, q[0].y); for (o in q.drop(1)) lineTo(o.x, o.y); close() }, Color.White.copy(alpha = .45f),
                    style = Stroke(1.5f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * dp, 4 * dp))))
            }
            val a = Q(T[s.tiltE]); val b = Q(T[(s.tiltE + 1) % K])
            if (a != null && b != null) drawLine(Color(0xFF3B82F6), a, b, 5 * dp, cap = StrokeCap.Round)
            val td = s.tiltFinger()
            if (td != null) {
                text("Tilt ${Math.round(s.tilt * 180 / Math.PI)}°", Offset(((td[0] + 24) * dp).toFloat(), ((td[1] - 24) * dp).toFloat()), 16f)
                val o = Offset((td[0] * dp).toFloat(), (td[1] * dp).toFloat())
                drawCircle(orange.copy(alpha = .35f), 16 * dp, o); drawCircle(orange, 16 * dp, o, style = Stroke(2 * dp))
            } else if (a != null && b != null) text("Blue edge = hinge · drag the far side", Offset((a.x + b.x) / 2, (a.y + b.y) / 2 - 22 * dp), 14f, true)
            s.tiltHoldFinger()?.let { h -> val o = Offset((h[0] * dp).toFloat(), (h[1] * dp).toFloat())
                drawCircle(Color(0xFF3B82F6), 13 * dp, o); drawCircle(Color.White, 13 * dp, o, style = Stroke(2.5f * dp)) }
        }
        s.rdraw?.let { r ->
            val a = r.a; val b = r.b
            poly(listOf(a, doubleArrayOf(b[0], a[1]), b, doubleArrayOf(a[0], b[1])), orange.copy(alpha = .18f), orange, 2.5f, dashed = true)
            P(b)?.let { text("${SkySketch.num(abs(b[0] - a[0]))} × ${SkySketch.num(abs(b[1] - a[1]))} mm", it + Offset(14 * dp, -14 * dp), 15f) }
        }
        s.cdraw?.let { c ->
            val o = P(c.c) ?: return@let
            drawCircle(orange, 4 * dp, o)
            if (c.r > 0) {
                poly(if (c.n != 0) SkySketch.ngon(c.c, c.r, c.n, c.a) else SkySketch.circPts(c.c, c.r), orange.copy(alpha = .18f), orange, 2.5f, dashed = true)
                val e = P(if (c.n != 0) doubleArrayOf(c.c[0] + c.r * cos(c.a), c.c[1] - c.r * sin(c.a)) else doubleArrayOf(c.c[0] + c.r, c.c[1]))
                if (e != null) {
                    drawLine(orange, o, e, 2.5f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * dp, 5 * dp)))
                    text(if (c.n != 0) SkySketch.nlabel(c.n, c.r) else "Ø ${SkySketch.num(2 * c.r)} mm", e + Offset(12 * dp, -12 * dp), 15f)
                }
            }
        }
        for (o in s.opens) poly(o, null, orange, 2.5f, closed = false, dots = true)
        if (s.pdraw.isNotEmpty()) {
            poly(s.pdraw, null, orange, 2.5f, closed = false, dots = true)
            if (s.pdraw.size == 1) P(s.pdraw[0])?.let { drawCircle(orange, 4 * dp, it) }
            if (s.pdraw.size >= 3) P(s.pdraw[0])?.let { drawCircle(orange, 12 * dp, it, style = Stroke(2 * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * dp, 4 * dp)))) }
        }
        s.axis?.let { ax ->
            val e = max(ax.len, s.dist() * 20)
            val a = P(ax.a); val b = P(s.axisPt(ax.len))
            if (a != null && b != null) drawLine(purple, a, b, 3 * dp)
            val e1 = P(s.axisPt(-e)); val e2 = P(s.axisPt(ax.len + e))
            if (e1 != null && e2 != null) drawLine(purple, e1, e2, 1.5f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * dp, 6 * dp)))
        }
        s.stroke?.let { st ->
            if (st.pts.size > 1) drawPath(Path().apply { moveTo((st.pts[0][0] * dp).toFloat(), (st.pts[0][1] * dp).toFloat()); for (q in st.pts.drop(1)) lineTo((q[0] * dp).toFloat(), (q[1] * dp).toFloat()) },
                purple, style = Stroke(4 * dp, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val pin = s.pinS()
        if (s.axis != null && pin != null) {
            P(s.axisPt(pin))?.let { q -> drawCircle(Color(0xFF3B82F6), 13 * dp, q); drawCircle(Color.White, 13 * dp, q, style = Stroke(2.5f * dp)) }
            if (s.spin == null) s.centre()?.let { c0 ->
                val c = Offset((c0[0] * dp).toFloat(), (c0[1] * dp).toFloat())
                drawCircle(orange.copy(alpha = .6f), 90 * dp, c, style = Stroke(2 * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * dp, 6 * dp))))
                text("Circles on empty space = Revolve", c + Offset(0f, -102 * dp), 14f, true)
                text("Slide blue along the axis = Helical", c + Offset(0f, 116 * dp), 14f, true)
            }
        }
        val sp = s.spin; val f = s.finger
        if (sp != null && f != null) {
            val c = Offset((sp.cx * dp).toFloat(), (sp.cy * dp).toFloat())
            val r = hypot(f[0] - sp.cx, f[1] - sp.cy).toFloat() * dp
            drawCircle(orange.copy(alpha = .8f), r, c, style = Stroke(2 * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * dp, 5 * dp))))
            drawCircle(orange.copy(alpha = .35f), 16 * dp, Offset((f[0] * dp).toFloat(), (f[1] * dp).toFloat()))
            text("${Math.round(abs(s.eff()) * 180 / Math.PI)}°", c + Offset(0f, -r - 12 * dp), 16f, true)
        }
        // v3 Move a sketch (HTML draw loop, skmove): along an axis = its colour, dashed [8, 6], 2 px, 'Along z · +19 mm';
        // free = a purple grid (rgba 167,139,250,.55, 1 px, 2 snap steps) on its level, 'Free on level z = 0 mm';
        // bold 16 px at the finger + (22, -26), kept inside the right edge, dark outline 4 px
        // L3: the guide rail (no HTML for it: drawn as the Sweep path's stroke, purple 3 px, on its 3D points)
        s.rail?.let { r -> val q = r.mapNotNull { project(it)?.let { o -> Offset((o[0] * dp).toFloat(), (o[1] * dp).toFloat()) } }
            if (q.size > 1) drawPath(Path().apply { moveTo(q[0].x, q[0].y); for (o in q.drop(1)) lineTo(o.x, o.y) }, purple, style = Stroke(3 * dp, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        s.smv?.let { m ->
            val ax = m.ax ?: return@let
            val c = doubleArrayOf(m.c0[0] + m.d[0], m.c0[1] + m.d[1], m.c0[2] + m.d[2])
            fun W3(p: DoubleArray) = project(p)?.let { Offset((it[0] * dp).toFloat(), (it[1] * dp).toFloat()) }
            val lab: String; val col: Color
            if (ax >= 0) {
                val a = SkySketch.AXC[ax]; col = Color(SkySketch.AXCOL[ax])
                // the HTML draws c -/+ 400 mm; this camera refuses points far outside the view: halve until both ends project
                var L = 400.0; var p0: Offset? = null; var p1: Offset? = null
                while (L > 1 && (p0 == null || p1 == null)) { p0 = W3(DoubleArray(3) { c[it] - L * a[it] }); p1 = W3(DoubleArray(3) { c[it] + L * a[it] }); L /= 2 }
                if (p0 != null && p1 != null) drawLine(col, p0, p1, 2 * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8 * dp, 6 * dp)))
                val v = m.d[0] * a[0] + m.d[1] * a[1] + m.d[2] * a[2]
                lab = "Along ${SkySketch.AXN[ax]} · ${if (v >= 0) "+" else ""}${SkySketch.num1(v)} mm"
            } else {
                col = Color(0xFFA78BFA); val g = Color(167, 139, 250).copy(alpha = .55f); val s0 = s.snapStep() * 2
                for (k in -4..4) {
                    val a1 = W3(doubleArrayOf(c[0] + k * s0, c[1] - 4 * s0, c[2])); val b1 = W3(doubleArrayOf(c[0] + k * s0, c[1] + 4 * s0, c[2]))
                    val a2 = W3(doubleArrayOf(c[0] - 4 * s0, c[1] + k * s0, c[2])); val b2 = W3(doubleArrayOf(c[0] + 4 * s0, c[1] + k * s0, c[2]))
                    if (a1 != null && b1 != null) drawLine(g, a1, b1, 1 * dp); if (a2 != null && b2 != null) drawLine(g, a2, b2, 1 * dp)
                }
                lab = "Free on level z = ${SkySketch.num1(c[2])} mm"
            }
            paint.textSize = 16 * dp; paint.textAlign = android.graphics.Paint.Align.LEFT
            val lx = min((m.x * dp + 22 * dp).toFloat(), size.width - paint.measureText(lab) - 8 * dp); val ly = (m.y * dp - 26 * dp).toFloat()
            val nc = drawContext.canvas.nativeCanvas
            paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = 4 * dp; paint.color = android.graphics.Color.argb(217, 20, 22, 27)
            nc.drawText(lab, lx, ly, paint)
            paint.style = android.graphics.Paint.Style.FILL; paint.color = col.toArgb()
            nc.drawText(lab, lx, ly, paint)
            paint.color = 0xFFFFB454.toInt()
        }
        if (s.extDrag) {
            val h = if (s.loft != 0.0) s.loft else s.ext
            val at = if (s.loft != 0.0 && s.extra.isNotEmpty()) s.extra[0].c else s.pc
            P(at, h)?.let { text("H ${SkySketch.num(h)} mm", it + Offset(16 * dp, -10 * dp), 16f) }
        }
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Text(s.status(), Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 72.dp, end = 10.dp).widthIn(max = 380.dp)
            .background(Color(0xD10A0C10), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
            color = Color.White, fontSize = 14.sp)
    }
}

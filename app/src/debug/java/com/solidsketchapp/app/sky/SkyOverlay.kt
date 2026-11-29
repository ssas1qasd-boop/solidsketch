package com.solidsketchapp.app.sky

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Sky mode (M10 K0): what is drawn while Sky is on, over the Editor's own 3D view (which keeps its grid, world axes,
 * camera and orbit): the x / y / z triad at the bottom left and the switch that turns Sky off. No menu, no panel.
 * [axes] are the screen directions of world X, Y, Z (x right, y up; length 1 = seen side-on) from the camera.
 */
@Composable
fun SkyOverlay(axes: Array<DoubleArray>, version: String, ink: SkyInk, tick: Int, help: String?, live: String?, onOff: () -> Unit) {
    InkLayer(ink, tick)
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (help != null) Text(help, Modifier.align(Alignment.TopStart).padding(12.dp).widthIn(max = 260.dp)
            .background(Color(0xE6FFFFFF), RoundedCornerShape(10.dp)).padding(10.dp), color = Color(0xFF14161B), fontSize = 13.sp)
        // the switch (48 dp tall at least): Sky stays on until it is tapped
        Box(Modifier.align(Alignment.TopEnd).padding(10.dp).heightIn(min = 48.dp).widthIn(min = 96.dp)
            .background(Color(0xFF1E6BD6), RoundedCornerShape(24.dp)).clickable { onOff() }.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center) {
            Text("Sky ON", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        if (live != null) Text(live, Modifier.align(Alignment.TopCenter).padding(top = 70.dp).background(Color(0xCC14161B), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp), color = Color(0xFFFFB454), fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Text(version, Modifier.align(Alignment.BottomEnd).padding(10.dp), color = Color(0x88000000), fontSize = 11.sp)
        // the triad: X red, Y green, Z blue (Z up, as the Editor's world axes)
        val d = axes
        val len = 34.0
        Box(Modifier.align(Alignment.BottomStart).padding(18.dp).size(96.dp)) {
            val names = arrayOf("x", "y", "z")
            val colors = arrayOf(Color(0xFFE53935), Color(0xFF43A047), Color(0xFF1E88E5))
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2, size.height / 2)
                for (i in 0..2) {
                    val e = Offset((d[i][0] * len).dp.toPx(), (-d[i][1] * len).dp.toPx())
                    drawLine(colors[i], c, c + e, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            for (i in 0..2) Text(names[i], Modifier.align(Alignment.Center)
                .offset((d[i][0] * (len + 10)).dp, (-d[i][1] * (len + 10)).dp), color = colors[i], fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
}

/**
 * The ink layer (HTML idraw): the anchor ring and "Write a letter", the strokes being written (cyan), and the flash
 * (the letter, 64 sp, and its message, fading over 1.1 s). Coordinates are the view's dp, like the touches.
 */
@Composable
private fun InkLayer(ink: SkyInk, tick: Int) {
    var now by remember { mutableLongStateOf(0L) }
    val f = ink.flash
    LaunchedEffect(f) { while (f != null && ink.flash === f) withFrameMillis { now = it } }
    Canvas(Modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE") val t = now + tick  // redrawn on every ink change and every flash frame
        val dp = 1.dp.toPx()
        val a = ink.anchor()?.second ?: ink.wr?.let { w -> ink.fingers[w.anchor] }
        val w = ink.wr
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER; isFakeBoldText = true }
        if (a != null) {
            val c = Offset((a.x * dp).toFloat(), (a.y * dp).toFloat())
            drawCircle(Color(0x4D22C55E), 20 * dp, c)
            drawCircle(Color(0xFF22C55E), 20 * dp, c, style = Stroke(2.5f * dp))
            if (w == null || w.strokes.isEmpty() && w.cur == null) {
                paint.color = 0xFF22C55E.toInt(); paint.textSize = 15 * dp
                drawContext.canvas.nativeCanvas.drawText("Write a letter", c.x + if (a.x < 90) 50 * dp else 0f, c.y - 30 * dp, paint)
            }
        }
        if (w != null) for (st in w.strokes + listOfNotNull(w.cur)) {
            if (st.size < 2) continue
            val path = Path().apply { moveTo((st[0][0] * dp).toFloat(), (st[0][1] * dp).toFloat()); for (q in st.drop(1)) lineTo((q[0] * dp).toFloat(), (q[1] * dp).toFloat()) }
            drawPath(path, Color(0xFF22D3EE), style = Stroke(5 * dp, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (f != null) {
            val k = (1.0 - ink.age(f) / SkyInk.FLASH_MS.toDouble()).coerceIn(0.0, 1.0)
            paint.color = if (f.k == "?") 0xFFE5484D.toInt() else 0xFF22C55E.toInt()
            paint.alpha = (k * 255).toInt()
            paint.textSize = 64 * dp
            drawContext.canvas.nativeCanvas.drawText(f.k, (f.x * dp).toFloat(), ((f.y - 20) * dp).toFloat(), paint)
            paint.textSize = 16 * dp
            val mx = f.x.coerceIn(120.0, size.width / dp - 120.0)
            drawContext.canvas.nativeCanvas.drawText(f.msg, (mx * dp).toFloat(), ((f.y + 14) * dp).toFloat(), paint)
        }
    }
}

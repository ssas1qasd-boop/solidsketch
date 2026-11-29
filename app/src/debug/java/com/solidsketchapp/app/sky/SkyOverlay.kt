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
fun SkyOverlay(axes: Array<DoubleArray>, version: String, onOff: () -> Unit) {
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        // the switch (48 dp tall at least): Sky stays on until it is tapped
        Box(Modifier.align(Alignment.TopEnd).padding(10.dp).heightIn(min = 48.dp).widthIn(min = 96.dp)
            .background(Color(0xFF1E6BD6), RoundedCornerShape(24.dp)).clickable { onOff() }.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center) {
            Text("Sky ON", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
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

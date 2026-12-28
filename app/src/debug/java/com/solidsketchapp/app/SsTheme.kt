package com.solidsketchapp.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Web v27 design tokens (docs/UI-TOKENS.md). Light theme only for now; dark values are listed in the doc. */
object Ss {
    val bg = Color(0xFFEEF1F5)
    val panel = Color(0xEBFFFFFF)       // rgba(255,255,255,.92)
    val panel2 = Color(0xCCFFFFFF)      // .8
    val fg = Color(0xFF1A1D24)
    val muted = Color(0xFF5B6270)
    val chip = Color(0xFFE2E6EC)
    val accent = Color(0xFF2F6FED)
    val border = Color(0x14000000)      // rgba(0,0,0,.08)
    val toast = Color(0xFF1A1D24)
    val rPanel = RoundedCornerShape(16.dp)
    val rPill = RoundedCornerShape(999.dp)
    val rMenu = RoundedCornerShape(12.dp)
    val rSmall = RoundedCornerShape(8.dp)
    val rLabel = RoundedCornerShape(7.dp)
}

@Composable
fun SsTheme(content: @Composable () -> Unit) {
    val cs = lightColorScheme(
        primary = Ss.accent, onPrimary = Color.White, background = Ss.bg, onBackground = Ss.fg,
        surface = Color.White, onSurface = Ss.fg, surfaceVariant = Ss.chip, onSurfaceVariant = Ss.muted,
        outline = Ss.border, secondaryContainer = Ss.chip, onSecondaryContainer = Ss.fg)
    val base = SsText.base.copy(color = Ss.fg)
    val ty = Typography(
        bodyLarge = base.copy(fontSize = 14.sp), bodyMedium = base.copy(fontSize = 13.5.sp),
        labelLarge = base.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
        titleLarge = base.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
        titleMedium = base.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold))
    MaterialTheme(colorScheme = cs, shapes = Shapes(small = Ss.rSmall, medium = Ss.rMenu, large = Ss.rPanel),
        typography = ty, content = content)
}

/** web .chip: 999 radius, 13.5/500, padding 9 x 14 (38 dp tall), border, selected = accent fill. The layout is the web size;
 *  Compose widens the touch area of a small clickable to 48 dp (minimum touch target), so the owner rule still holds. */
@Composable
fun SsChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    // the web's 1px border sits outside its 9 x 14 padding and the line is CSS "normal" (about 17px for 13.5px Roboto):
    // 37 dp tall, as measured on the owner's video (97 px at 2.625 px per dp)
    Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = if (selected) Color.White else Ss.fg,
        maxLines = 1, softWrap = false, style = SsText.base.copy(lineHeight = 17.sp),
        modifier = modifier.alpha(if (enabled) 1f else 0.45f).clip(Ss.rPill).background(if (selected) Ss.accent else Ss.chip, Ss.rPill)
            .border(if (selected) BorderStroke(1.dp, Color.Transparent) else BorderStroke(1.dp, Ss.border), Ss.rPill)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 15.dp, vertical = 10.dp))
}

/** web .btn: transparent text button, accent 14/600 (disabled: muted at 50 %). */
@Composable
fun SsTextButton(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    // web .btn on a phone (max-width 420px): 13px / 600, padding 8 x 5
    Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) Ss.accent else Ss.muted.copy(alpha = 0.5f),
        maxLines = 1, softWrap = false, style = SsText.base,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 3.dp, vertical = 8.dp))
}

/** web #panel and .bar: translucent, radius 16, 1 px border, shadow 0 4 18. */
@Composable
fun SsPanel(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            content: @Composable () -> Unit) {
    Column(modifier.ssShadow(16.dp, 4.dp, 18.dp, 0x1F000000).background(Ss.panel, Ss.rPanel).border(1.dp, Ss.border, Ss.rPanel)
        .padding(padding)) { content() }
}

/** web #hint pill. */
@Composable
fun SsHint(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = 12.5.sp, color = Ss.fg, textAlign = TextAlign.Center, style = SsText.base,
        modifier = modifier.background(Ss.panel2, Ss.rPill).border(1.dp, Ss.border, Ss.rPill).padding(horizontal = 14.dp, vertical = 6.dp))
}

/** web top .bar: title and engine, body count, then the actions passed in. */
@Composable
fun SsTopBar(count: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit) {
    // web .bar on a phone (max-width 420px): padding 6 4 6 10, gap 0; title 14px bold; #count 11px muted, 6px left
    SsPanel(modifier, PaddingValues(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp)) {
        Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            // owner 2026-11-17: the buttons are measured first and keep their size (the History icon was squeezed and
            // cut on a 411 dp phone); the title and count give way instead
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text("SolidSketch", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ss.fg, style = SsText.base, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(count, fontSize = 11.sp, color = Ss.muted, maxLines = 2, style = SsText.base, modifier = Modifier.padding(start = 6.dp).widthIn(max = 34.dp))  // the web's #count shrinks and wraps: "1" over "body"
            }
            actions()
        }
    }
}

/** web foldPanel: folded is the default; folded, a panel keeps its handle (with the hint), its first row with buttons and its
 *  action row (the last row with buttons); More ▾ opens everything. One setting for all panels, remembered (ss.panelOpen). */
object SsFold {
    var open by androidx.compose.runtime.mutableStateOf(false)
    var away by androidx.compose.runtime.mutableStateOf(false)  // a filmed build only ("ui-panel 0"): no panel while nothing is touched
    @Volatile var onlyFacing = false  // a filmed build only ("ui-views 0"): a drawing shows only while it is seen square on
    var save: (Boolean) -> Unit = {}
    fun toggle() { open = !open; save(open) }
}

enum class PR { OTHER, FIRST, ACT }

/** One row of a foldable panel: FIRST and ACT rows always show, the others only when the panel is open. */
@Composable
fun PRow(role: PR = PR.OTHER, content: @Composable () -> Unit) {
    if (SsFold.open || role != PR.OTHER) content()
}

/** The handle row: folded, the hint on the left and "More ▾" on the right; open, a grip and "Less ▴" on the right. */
@Composable
fun SsFoldHandle(hint: String) {
    // web #panel-more: centred, gap 8, 12px / 600 muted, min-height 22, margin -6 0 -2. Open: a 36 x 4 grip and "Less ▴" side by side in
    // the middle; folded: the hint (500, fg at 75 %) takes the free width on the left and "More ▾" sits after it.
    Row(Modifier.fillMaxWidth().offset(y = (-2).dp).heightIn(min = 22.dp).clickable { SsFold.toggle() },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        if (SsFold.open) Box(Modifier.width(36.dp).height(4.dp).background(Ss.border, RoundedCornerShape(2.dp)))
        else Text(hint, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Ss.fg.copy(alpha = 0.75f), maxLines = 1, style = SsText.base,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(if (SsFold.open) "Less ▴" else "More ▾", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ss.accent, style = SsText.base)
    }
}

/** web input[type=range] (accent-color #2f6fed) as Chrome on Android draws it: a 4 dp track, the filled part in the accent colour
 *  up to a 16 dp round thumb, the rest light grey; no end dot, no bar thumb. 20 dp tall (Compose widens the touch area to 48 dp). */
@Composable
fun SsSlider(value: Double, lo: Double, hi: Double, onChange: (Double) -> Unit) {
    val frac = if (hi > lo) ((value - lo) / (hi - lo)).coerceIn(0.0, 1.0).toFloat() else 0f
    val thumb = 16.dp
    fun pick(x: Float, w: Float, th: Float) = lo + (hi - lo) * ((x - th / 2) / (w - th).coerceAtLeast(1f)).coerceIn(0f, 1f)
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(20.dp)
        .pointerInput(lo, hi) { detectTapGestures { o -> onChange(pick(o.x, size.width.toFloat(), thumb.toPx())) } }
        .pointerInput(lo, hi) { detectHorizontalDragGestures { ch, _ -> onChange(pick(ch.position.x, size.width.toFloat(), thumb.toPx())) } }) {
        val th = thumb.toPx()
        val tr = 4.dp.toPx()
        val cy = size.height / 2
        val x = th / 2 + (size.width - th) * frac
        drawRoundRect(Color(0xFFDDE0E5), topLeft = androidx.compose.ui.geometry.Offset(0f, cy - tr / 2),
            size = androidx.compose.ui.geometry.Size(size.width, tr), cornerRadius = androidx.compose.ui.geometry.CornerRadius(tr / 2))
        drawRoundRect(Ss.accent, topLeft = androidx.compose.ui.geometry.Offset(0f, cy - tr / 2),
            size = androidx.compose.ui.geometry.Size(x, tr), cornerRadius = androidx.compose.ui.geometry.CornerRadius(tr / 2))
        drawCircle(Ss.accent, th / 2, androidx.compose.ui.geometry.Offset(x, cy))
    }
}

/** A value as the web prints it in a slider (fmt: Math.round(v * 100) / 100, no trailing zeros): 0.5, 1, 0.25. */
fun fmtWeb(v: Double): String {
    val r = Math.round(v * 100) / 100.0
    return if (r == Math.floor(r) && kotlin.math.abs(r) < 1e15) r.toLong().toString() else r.toString()
}

/** A CSS box-shadow (0, dy, blur, colour) drawn only outside the shape (BlurMaskFilter OUTER), so a see-through panel shows no
 *  shadow through itself (the "halo" of Compose's elevation shadow under a translucent surface). */
fun Modifier.ssShadow(radius: androidx.compose.ui.unit.Dp, dy: androidx.compose.ui.unit.Dp, blur: androidx.compose.ui.unit.Dp, argb: Long): Modifier =
    this.drawBehind {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = argb.toInt()
            maskFilter = android.graphics.BlurMaskFilter(blur.toPx() / 2, android.graphics.BlurMaskFilter.Blur.OUTER)
        }
        drawIntoCanvas { c ->
            c.nativeCanvas.drawRoundRect(0f, dy.toPx(), size.width, size.height + dy.toPx(), radius.toPx(), radius.toPx(), paint)
        }
    }

object SsText {
    val base = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif, letterSpacing = 0.sp,
        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false))
    val mono = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp,
        letterSpacing = 0.sp, platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false))
}

/** web .btn.icon: a 34 x 40 glyph button on a phone (18px glyph, colour fg; disabled: 50 %). */
@Composable
fun SsIconButton(glyph: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.width(30.dp).height(40.dp).alpha(if (enabled) 1f else 0.5f).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(glyph, fontSize = 18.sp, color = Ss.fg, style = SsText.base)
    }
}


/** web #hist (.btn, accent): the history icon, a clock with a back arrow (its SVG: M3 12a9 9 0 1 0 3-6.7, M3 4v4h4, M12 7v5l3 2), 20 px, stroke 2. */
@Composable
fun SsHistoryIcon(onClick: () -> Unit) {
    // owner 2026-11-17: a vector (ImageVector) from the web's own SVG (#hist: viewBox 24, 20 px, stroke 2, round caps),
    // so it never gets cut; 48 dp to touch (the minimum touch target), 34 x 40 laid out like the other top bar buttons
    Box(Modifier.width(30.dp).height(40.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Image(androidx.compose.ui.graphics.vector.rememberVectorPainter(HistoryVector), contentDescription = "History",
            modifier = Modifier.size(20.dp))
    }
}

/** web #hist's SVG: M3 12a9 9 0 1 0 3-6.7 · M3 4v4h4 · M12 7v5l3 2, stroked in the accent colour. */
val HistoryVector: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    val b = androidx.compose.ui.graphics.vector.ImageVector.Builder("history", 20.dp, 20.dp, 24f, 24f)
    for (d in listOf("M3 12a9 9 0 1 0 3-6.7", "M3 4v4h4", "M12 7v5l3 2"))
        b.addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toNodes(), fill = null,
            stroke = androidx.compose.ui.graphics.SolidColor(Ss.accent), strokeLineWidth = 2f,
            strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round)
    b.build()
}

/** web #cam-2d: 52 px round, panel colour, 1 px border, shadow 0 4 14 rgba(0,0,0,.18), accent: a camera (its SVG, 22 px, stroke 1.7) over "2D" (700 10px). */
@Composable
fun SsCam2D(modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.size(52.dp).ssShadow(26.dp, 4.dp, 14.dp, 0x2E000000).background(Ss.panel, androidx.compose.foundation.shape.CircleShape)
        .border(1.dp, Ss.border, androidx.compose.foundation.shape.CircleShape).clip(androidx.compose.foundation.shape.CircleShape).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        androidx.compose.foundation.Canvas(Modifier.width(22.dp).height(22.dp)) {
            val k = size.width / 24f
            val st = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.7f * k, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            val body = androidx.compose.ui.graphics.Path().apply {
                moveTo(4 * k, 8.5f * k); lineTo(7 * k, 8.5f * k); lineTo(8.6f * k, 6.3f * k); lineTo(15.4f * k, 6.3f * k); lineTo(17 * k, 8.5f * k)
                lineTo(20 * k, 8.5f * k); lineTo(20 * k, 18.5f * k); lineTo(4 * k, 18.5f * k); close()
            }
            drawPath(body, Ss.accent, style = st)
            drawCircle(Ss.accent, 3.2f * k, androidx.compose.ui.geometry.Offset(12 * k, 13.3f * k), style = st)
        }
        Text("2D", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Ss.accent, letterSpacing = 0.4.sp, style = SsText.base,
            modifier = Modifier.offset(y = (-2).dp))
    }
}

/** Owner 2026-11-17 "Change view": the same round 52 dp button as the web's 2D button (#cam-2d: panel, border, shadow
 *  0 4 14 .18, accent), with a cube and "VIEW" (700 10 px). */
@Composable
fun SsViewsButton(onClick: () -> Unit) {
    Column(Modifier.size(52.dp).ssShadow(26.dp, 4.dp, 14.dp, 0x2E000000).background(Ss.panel, androidx.compose.foundation.shape.CircleShape)
        .border(1.dp, Ss.border, androidx.compose.foundation.shape.CircleShape).clip(androidx.compose.foundation.shape.CircleShape).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        androidx.compose.foundation.Canvas(Modifier.width(22.dp).height(22.dp)) {
            val k = size.width / 24f
            val st = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.7f * k, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            fun p(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * k, y * k)
            val cube = androidx.compose.ui.graphics.Path().apply {
                moveTo(12 * k, 3 * k); lineTo(20 * k, 7.5f * k); lineTo(20 * k, 16.5f * k); lineTo(12 * k, 21 * k)
                lineTo(4 * k, 16.5f * k); lineTo(4 * k, 7.5f * k); close()
            }
            drawPath(cube, Ss.accent, style = st)
            drawLine(Ss.accent, p(4f, 7.5f), p(12f, 12f), 1.7f * k)
            drawLine(Ss.accent, p(20f, 7.5f), p(12f, 12f), 1.7f * k)
            drawLine(Ss.accent, p(12f, 12f), p(12f, 21f), 1.7f * k)
        }
        Text("VIEW", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Ss.accent, letterSpacing = 0.4.sp, style = SsText.base,
            modifier = Modifier.offset(y = (-2).dp))
    }
}

/** Owner 2026-11-17 grid plane button: the same round 52 dp button as VIEW / 2D, a grid glyph over the plane's name. */
@Composable
fun SsGridButton(label: String, onClick: () -> Unit) {
    Column(Modifier.size(52.dp).ssShadow(26.dp, 4.dp, 14.dp, 0x2E000000).background(Ss.panel, androidx.compose.foundation.shape.CircleShape)
        .border(1.dp, Ss.border, androidx.compose.foundation.shape.CircleShape).clip(androidx.compose.foundation.shape.CircleShape).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        androidx.compose.foundation.Canvas(Modifier.width(22.dp).height(22.dp)) {
            val k = size.width / 24f
            fun p(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * k, y * k)
            val w = 1.5f * k
            // a grid in perspective (a floor) with an upright axis
            drawLine(Ss.accent, p(2f, 20f), p(22f, 20f), w); drawLine(Ss.accent, p(5f, 14f), p(19f, 14f), w)
            drawLine(Ss.accent, p(2f, 20f), p(5f, 14f), w); drawLine(Ss.accent, p(22f, 20f), p(19f, 14f), w)
            drawLine(Ss.accent, p(12f, 20f), p(12f, 14f), w); drawLine(Ss.accent, p(3.5f, 17f), p(20.5f, 17f), w)
            drawLine(Ss.accent, p(12f, 12f), p(12f, 3f), 1.7f * k)
            drawLine(Ss.accent, p(12f, 3f), p(10f, 5.5f), 1.7f * k); drawLine(Ss.accent, p(12f, 3f), p(14f, 5.5f), 1.7f * k)
        }
        Text(label, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Ss.accent, letterSpacing = 0.2.sp, style = SsText.base, maxLines = 1,
            modifier = Modifier.offset(y = (-1).dp))
    }
}

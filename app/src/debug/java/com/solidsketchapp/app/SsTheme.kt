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
        modifier = modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 5.dp, vertical = 8.dp))
}

/** web #panel and .bar: translucent, radius 16, 1 px border, shadow 0 4 18. */
@Composable
fun SsPanel(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            content: @Composable () -> Unit) {
    Column(modifier.shadow(6.dp, Ss.rPanel, clip = false).background(Ss.panel, Ss.rPanel).border(1.dp, Ss.border, Ss.rPanel)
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
            Text("SolidSketch", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ss.fg, style = SsText.base)
            Text(count, fontSize = 11.sp, color = Ss.muted, maxLines = 2, style = SsText.base, modifier = Modifier.padding(start = 6.dp).width(40.dp))
            Box(Modifier.weight(1f)) {}
            actions()
        }
    }
}

/** web foldPanel: folded is the default; folded, a panel keeps its handle (with the hint), its first row with buttons and its
 *  action row (the last row with buttons); More ▾ opens everything. One setting for all panels, remembered (ss.panelOpen). */
object SsFold {
    var open by androidx.compose.runtime.mutableStateOf(false)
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
    // web #panel-more: 12px / 600, min-height 22, margin -6 0 -2; folded: the hint (500, 75 %) on the left
    Row(Modifier.fillMaxWidth().heightIn(min = 22.dp).clickable { SsFold.toggle() }, verticalAlignment = Alignment.CenterVertically) {
        if (SsFold.open) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(Modifier.width(36.dp).height(4.dp).background(Ss.border, RoundedCornerShape(2.dp)))
            }
        } else {
            Text(hint, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Ss.fg.copy(alpha = 0.75f), maxLines = 1, style = SsText.base,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Text(if (SsFold.open) "Less ▴" else "More ▾", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ss.accent, style = SsText.base,
            modifier = Modifier.padding(start = 8.dp))
    }
}

/** web range input: accent track, 48 dp tall touch area. */
@Composable
fun SsSlider(value: Double, lo: Double, hi: Double, onChange: (Double) -> Unit) {
    androidx.compose.material3.Slider(value = value.coerceIn(lo, hi).toFloat(), valueRange = lo.toFloat()..hi.toFloat(),
        modifier = Modifier.heightIn(min = 48.dp), onValueChange = { onChange(it.toDouble()) },
        colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Ss.accent, activeTrackColor = Ss.accent,
            inactiveTrackColor = Color(0x33000000)))
}


/** Text without Material's typography: the web's font stack (-apple-system, "Segoe UI", Roboto, …) is Roboto on Android;
 *  no extra line height or letter spacing (CSS normal). Labels on the model: ui-monospace, Menlo, Consolas, monospace. */
object SsText {
    val base = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif, letterSpacing = 0.sp,
        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false))
    val mono = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp,
        letterSpacing = 0.sp, platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false))
}

/** web .btn.icon: a 34 x 40 glyph button on a phone (18px glyph, colour fg; disabled: 50 %). */
@Composable
fun SsIconButton(glyph: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.width(34.dp).height(40.dp).alpha(if (enabled) 1f else 0.5f).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(glyph, fontSize = 18.sp, color = Ss.fg, style = SsText.base)
    }
}

package com.solidsketchapp.app

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * A recorded build done by hand (docs/SCENE-TOOLS.md "Replaying a build"): one finger, shown as a red dot, that moves over
 * the real screen and really touches it: buttons, the number pad, points on the sketch plane. Debug builds only.
 */
class Hand(private val root: View) {
    internal var dot by mutableStateOf<Offset?>(null)
    internal var dot2 by mutableStateOf<Offset?>(null)  // a second finger (TouchReel.pinch)
    internal var down by mutableStateOf(false)
    /** The dot shows only while the finger is on the glass (the replay word "touch on"). */
    var onlyDown = false
    internal val dn get() = root.resources.displayMetrics.density
    /** How much quicker than a person: 1 as a person, 2 twice as quick. */
    var pace = 1f
    private fun ms(t: Int) = (t / pace).toLong()
    /** For pictures of a tool in use (the replay word "still 1"): the finger rests on each button before it touches, and after; the log gets its name and place (SSTAP). */
    var still = false
    private var typing = false
    /** A quick touch on the model, for the log. */
    fun touched(x: Float, y: Float) { if (still) note("pick", x, y, null) }
    private fun note(what: String, x: Float, y: Float, b: Rect?) = android.util.Log.i("SSTAP", "${x.toInt()} ${y.toInt()} ${b?.let { "${it.left.toInt()} ${it.top.toInt()} ${it.right.toInt()} ${it.bottom.toInt()}" } ?: "- - - -"} | $what")

    /** The red dot, over everything. */
    @Composable
    fun Dot() {
        if (onlyDown && !down) return
        for (p in listOfNotNull(dot, dot2)) Canvas(Modifier.fillMaxSize()) {
            val r = (if (down) 11f else 15f) * density
            drawCircle(Color(0xFFE5322D).copy(alpha = if (down) 0.85f else 0.55f), r, p)
            drawCircle(Color.White.copy(alpha = 0.9f), r, p, style = Stroke(1.6f * density))
            if (down) drawCircle(Color(0xFFE5322D).copy(alpha = 0.45f), 24f * density, p, style = Stroke(2.5f * density))
        }
    }

    fun hide() { dot = null }

    /** A box round a part of the model with a few words, in a filmed build: x0 y0 z0 x1 y1 z1 as the view shows it. */
    var zone by mutableStateOf<DoubleArray?>(null)
    var zoneText by mutableStateOf("")
    /** The view moved: the box follows. */
    var seen by mutableStateOf(0)
    @Composable
    fun Zone(cam: DoubleArray) {
        val z = zone ?: return
        if (seen < 0) return
        val p = (0..7).map { k -> SsView.project(cam, DoubleArray(3) { d -> z[d + if (k shr d and 1 == 1) 3 else 0] }) ?: return }
        val w = root.width / dn.toDouble(); val x0 = (p.minOf { it[0] } - 8).coerceIn(4.0, w - 24); val x1 = (p.maxOf { it[0] } + 8).coerceIn(x0 + 20, w - 4)
        val y0 = p.minOf { it[1] } - 8; val y1 = p.maxOf { it[1] } + 8
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color(0xFF1446D7), Offset(x0.toFloat() * density, y0.toFloat() * density), androidx.compose.ui.geometry.Size(((x1 - x0) * density).toFloat(), ((y1 - y0) * density).toFloat()), style = Stroke(3.2f * density))
        }
        if (zoneText.isNotEmpty()) androidx.compose.foundation.layout.Box(Modifier.offset(x0.dp, (y0 - 30).dp).width((x1 - x0).dp), androidx.compose.ui.Alignment.Center) {
            androidx.compose.material3.Text(zoneText, Modifier.wrapContentWidth(unbounded = true).background(Color(0xFF1446D7)).padding(horizontal = 9.dp, vertical = 3.dp), color = Color.White, fontSize = 15.sp, maxLines = 1, softWrap = false)
        }
    }

    /** A small label beside the finger (HandShaper): the point's number and how far it has gone; at (x, y) dp. */
    var tag by mutableStateOf("")
    var tagAt by mutableStateOf(Offset.Zero)
    @Composable
    fun Tag() {
        val away = tag.isEmpty()  // out of the window: a node taken out left its picture over the 3D view
        androidx.compose.material3.Text(if (away) " " else tag, Modifier.offset(if (away) (-2000).dp else tagAt.x.dp, tagAt.y.dp).background(Color(0xF0181E2A), androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).padding(horizontal = 9.dp, vertical = 4.dp), color = Color.White, fontSize = 17.sp, maxLines = 1, softWrap = false)
    }

    private fun nodes(v: View = root): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        if (v is RootForTest) out.addAll(v.semanticsOwner.getAllSemanticsNodes(true))
        if (v is ViewGroup) for (i in 0 until v.childCount) out.addAll(nodes(v.getChildAt(i)))
        return out
    }
    private fun text(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: ""
    private fun canTap(n: SemanticsNode) = n.config.getOrNull(SemanticsActions.OnClick) != null
    private fun full(n: SemanticsNode) = Rect(n.positionInRoot, Offset(n.positionInRoot.x + n.size.width, n.positionInRoot.y + n.size.height))

    /** The button named [label] (a name ending in * = that beginning), the one on top. */
    fun button(label: String): SemanticsNode? = nodes().lastOrNull { n ->
        canTap(n) && text(n).let { if (label.endsWith("*")) it.startsWith(label.dropLast(1)) else it == label }
    }

    /** What there is to tap, for the log. */
    fun names() = nodes().filter { canTap(it) }.map { text(it) }.filter { it.isNotEmpty() }.joinToString(" · ").take(300)

    /** Is there a panel that folds? */
    fun folds() = nodes().any { canTap(it) && text(it).let { t -> t.endsWith("More ▾") || t.endsWith("Less ▴") } }

    /** The value button at the right of the slider named [label]. */
    private fun valueOf(label: String): SemanticsNode? {
        val all = nodes()
        val name = all.lastOrNull { text(it).trim() == "$label:" } ?: return null
        val y = full(name).center.y
        return all.filter { canTap(it) && it !== name && full(it).left > full(name).left && abs(full(it).center.y - y) < 12 * dn && it.size.width < root.width / 2 }
            .maxByOrNull { full(it).left }
    }

    /** The buttons' rectangles in px: a point on the model must not lie under one. */
    fun covers(x: Double, y: Double): Boolean = nodes().any { canTap(it) && it.size.width * 1L * it.size.height < root.width * 1L * root.height / 3 && it.boundsInRoot.contains(Offset((x * dn).toFloat(), (y * dn).toFloat())) }

    /** The part of the screen (dp: left, top, right, bottom) between the bars and the panel. */
    fun free(): DoubleArray {
        val h = root.height
        val bs = nodes().filter { canTap(it) && it.size.height < h / 3 && it.size.width > 0 }.map { it.boundsInRoot }.filter { it.height > 0 }
        val low = bs.filter { it.center.y > 0.45f * h && it.left < 0.6f * root.width }.minOfOrNull { it.top } ?: (0.8f * h)
        val top = bs.filter { it.center.y < 0.2f * h }.maxOfOrNull { it.bottom } ?: 0f
        return doubleArrayOf(14.0, (top / dn).toDouble() + 92, (root.width / dn).toDouble() - 14, (low / dn).toDouble() - 26)
    }

    /** The finger moves to (x, y) px as a person's does: quicker over a longer way, slowing at the end. */
    internal fun go(x: Float, y: Float, then: () -> Unit) {
        val a = dot ?: Offset(root.width * 0.8f, root.height * 0.75f)
        val ms = ((170 + 260 * hypot(x - a.x, y - a.y) / root.height) / pace).toLong()
        val t0 = SystemClock.uptimeMillis()
        fun step() {
            val s = ((SystemClock.uptimeMillis() - t0).toFloat() / ms).coerceIn(0f, 1f)
            val k = s * s * (3 - 2 * s)
            dot = Offset(a.x + (x - a.x) * k, a.y + (y - a.y) * k)
            if (s < 1f) root.postDelayed({ step() }, 16) else then()
        }
        step()
    }

    private fun send(action: Int, t: Long, x: Float, y: Float) {
        val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, x, y, 0)
        try { root.dispatchTouchEvent(e) } finally { e.recycle() }
    }

    /** Moves to (x, y) px and taps [n] times there. [what]: the button's words and [at] its place, for the log. */
    private fun tapPx(x: Float, y: Float, n: Int, what: String = "model", at: Rect? = null, then: () -> Unit) = go(x, y) {
        val rest = still && !typing  // a number is typed on, only its ✓ waits
        fun once(k: Int) {
            down = true
            val t = SystemClock.uptimeMillis()
            send(MotionEvent.ACTION_DOWN, t, x, y)
            root.postDelayed({
                send(MotionEvent.ACTION_UP, t, x, y)
                down = false
                root.postDelayed({ if (k + 1 < n) once(k + 1) else then() }, if (k + 1 < n) 120 else if (rest) 600 else ms(150))
            }, if (onlyDown) 160 else 70)
        }
        if (rest) { down = true; root.postDelayed({ note(what, x, y, at); root.postDelayed({ once(0) }, 350) }, 150) } else once(0)
    }

    /** Taps the point (x, y) dp. */
    fun tap(x: Double, y: Double, n: Int = 1, then: () -> Unit) = tapPx((x * dn).toFloat(), (y * dn).toFloat(), n, then = then)

    /** The dot goes with a finger that is drawing a line at (x, y) dp; null when it lifts. */
    fun draw(x: Double, y: Double, on: Boolean) { dot = Offset((x * dn).toFloat(), (y * dn).toFloat()); down = on }

    /** Brings the button into view (its row scrolls under the finger), then taps it. */
    private fun press(find: () -> SemanticsNode?, tries: Int, then: (Boolean) -> Unit) = press(find, tries, false, then)
    /** [opened]: the panel was just opened by More ▾, its chips may still be coming. */
    private fun press(find: () -> SemanticsNode?, tries: Int, opened: Boolean, then: (Boolean) -> Unit) {
        val n = find() ?: run {
            // folded away: More ▾ opens the panel
            val more = if (tries > 0 && !opened) nodes().lastOrNull { canTap(it) && text(it).endsWith("More ▾") } else null
            if (more != null) { val b = more.boundsInRoot; tapPx(b.right - 24 * dn, b.center.y, 1, "More", b) { root.postDelayed({ press(find, 8, true, then) }, 250) } }
            else if (tries > 0) root.postDelayed({ press(find, tries - 1, opened, then) }, 200)
            else then(false)
            return
        }
        val f = full(n); val s = n.boundsInRoot
        if (s.width < f.width - 2 || s.height < f.height - 2) {
            val box = generateSequence(n.parent) { it.parent }.firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
            if (box != null && tries > 0) {
                val c = box.boundsInRoot.center
                val dx = if (s.width < f.width - 2) f.center.x - c.x else 0f
                val dy = if (s.height < f.height - 2) f.center.y - c.y else 0f
                val w = box.boundsInRoot.width / 3
                go(c.x + dx.coerceIn(-w, w), c.y) {
                    down = true
                    box.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(dx, dy)
                    go(c.x - dx.coerceIn(-w, w), c.y) { down = false; root.postDelayed({ press(find, tries - 1, then) }, 260) }
                }
                return
            }
        }
        val b = n.boundsInRoot
        if (b.width <= 0 || b.height <= 0) { then(false); return }
        tapPx(b.center.x, b.center.y, 1, text(n), b) { then(true) }
    }

    /** The finger rests on the button and slides off: nothing is pressed (the button opens a window of the system, as the file picker). */
    fun hover(label: String, then: (Boolean) -> Unit) {
        val b = button(label)?.boundsInRoot ?: return then(false)
        go(b.center.x, b.center.y) { down = true; root.postDelayed({ if (still) note(label, b.center.x, b.center.y, b); root.postDelayed({ down = false; then(true) }, 600) }, 150) }
    }

    fun chip(label: String, then: (Boolean) -> Unit) = press({ button(label) }, 12, then)

    /** Folds the panel to its short form, or opens it. */
    fun fold(open: Boolean, then: () -> Unit) {
        if (SsFold.open == open) { then(); return }
        val n = nodes().lastOrNull { canTap(it) && text(it).endsWith(if (open) "More ▾" else "Less ▴") } ?: run { then(); return }
        val b = n.boundsInRoot
        tapPx(if (open) b.right - 24 * dn else b.center.x, b.center.y, 1, if (open) "More" else "Less", b) { root.postDelayed(then, 200) }
    }

    /** Types [value] on the number pad that is open, then ✓. */
    fun keys(value: String, then: (Boolean) -> Unit) {
        val ks = ArrayList<String>()
        if (value.startsWith("-")) ks.add("±")
        for (c in value.removePrefix("-")) ks.add(c.toString())
        ks.add("✓")
        fun next(i: Int) {
            if (i == ks.size) { then(true); return }
            typing = i < ks.size - 1
            press({ button(ks[i]) }, 2) { ok -> if (ok) next(i + 1) else then(false) }
        }
        root.postDelayed({ next(0) }, ms(180))
    }

    /** Taps the number of the slider [label], types [value], ✓. */
    fun type(label: String, value: String, then: (Boolean) -> Unit) = press({ valueOf(label) }, 10) { ok -> if (ok) keys(value, then) else then(false) }

    companion object {
        /** "3" → "٣". */
        fun arabic(s: String) = s.map { if (it in '0'..'9') '٠' + (it - '0') else it }.joinToString("")

        /** A caption "3/10|عربي|English" as its two lines (the site's videos: "٠٣/١٠ · …" and "3/10 · …"); else as it is. */
        fun caption(s: String): List<String> {
            val p = s.split('|')
            if (p.size < 3) return listOf(s)
            val n = p[0].split('/')
            val w = n.getOrElse(1) { "" }.length
            return listOf(arabic(max(1, w).let { n[0].padStart(it, '0') } + (if (n.size > 1) "/" + n[1] else "")) + " · " + p[1], p[0] + " · " + p[2])
        }
    }
}

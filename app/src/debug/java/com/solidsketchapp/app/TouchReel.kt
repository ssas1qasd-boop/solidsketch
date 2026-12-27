package com.solidsketchapp.app

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.geometry.Offset
import java.util.Locale
import kotlin.math.max

/**
 * Shaping by real touch, for a recorded clip (docs/CLAY.md "By touch"): a finger on the glass draws a frame round points,
 * pulls the gizmo's arrow, taps a point; two fingers zoom and slide the view. Everything goes in as MotionEvents at the
 * window's root, as a hand's touches do; no word here picks or moves a point itself. Debug builds only.
 */
class TouchReel(private val hand: Hand, private val root: View, private val cam: DoubleArray, private val clay: () -> ClayTool?) {
    private val dn get() = hand.dn

    /** on|off · frame x0 y0 z0 x1 y1 z1 ms · pull x|y|z mm ms · tap x y z · point id (a tap where that point shows) · pinch x y z times toX toY (dp) · where id… */
    fun run(a: List<String>, done: (Boolean, String) -> Unit) {
        fun n(i: Int) = a[i].toDouble()
        fun at(i: Int) = SsView.project(cam, doubleArrayOf(n(i), n(i + 1), n(i + 2)))
        when (a[0]) {
            "on", "off" -> { hand.onlyDown = a[0] == "on"; hand.dot2 = null; done(true, "") }
            "frame" -> {
                val p = at(1) ?: return done(false, "behind the camera"); val q = at(4) ?: return done(false, "behind the camera")
                drag(p, q, a[7].toLong()) { done((clay()?.sel?.size ?: 0) > 0, "${clay()?.sel?.size} picked") }
            }
            "pull" -> {
                val c = clay() ?: return done(false, "no Clay session")
                val t = c.target() ?: return done(false, "nothing is picked")
                val k = "xyz".indexOf(a[1])
                val grip = 62 * c.mover.gizmoWpp(t)  // on the arrow's shaft, clear of the turning arcs
                fun on(d: Double) = SsView.project(cam, DoubleArray(3) { t.center[it] + if (it == k) grip + d else 0.0 })
                val p = on(0.0) ?: return done(false, "behind the camera"); val q = on(n(2)) ?: return done(false, "behind the camera")
                val was = c.cage
                drag(p, q, a[3].toLong()) {
                    val by = c.target()?.let { it.center[k] - t.center[k] } ?: 0.0
                    done(c.cage !== was, "${c.sel.size} picked, moved %.2f mm".format(Locale.US, by))
                }
            }
            "tap" -> { val p = at(1) ?: return done(false, "behind the camera"); hand.tap(p[0], p[1]) { done((clay()?.sel?.size ?: 0) > 0, "${clay()?.sel} picked") } }
            "point" -> {
                val c = clay() ?: return done(false, "no Clay session"); val i = a[1].toInt()
                val p = SsView.project(cam, c.cage.at(i)) ?: return done(false, "behind the camera")
                hand.tap(p[0], p[1]) { done(c.sel.toList() == listOf(i), "${c.sel} picked") }
            }
            "pinch" -> { val p = at(1) ?: return done(false, "behind the camera"); pinch(p, n(4), doubleArrayOf(n(5), n(6))) { done(true, "%.3f mm per dp".format(Locale.US, SsView.worldPerPx(cam, null))) } }
            "where" -> {  // read only, for the measuring: the cage's points and where the smooth body passes for them
                val c = clay() ?: return done(false, "no Clay session")
                val s = SsClay.onSurface(c.cage.data, c.level) ?: return done(false, SsClay.error())
                done(true, a.drop(1).map { it.toInt() }.joinToString(" ; ") { i -> "$i " + (0..5).joinToString(" ") { d -> "%.3f".format(Locale.US, if (d < 3) c.cage.x(i, d) else s[3 * i + d - 3]) } })
            }
            else -> done(false, "unknown")
        }
    }

    private fun px(p: DoubleArray) = Offset((p[0] * dn).toFloat(), (p[1] * dn).toFloat())
    private fun ease(s: Float) = s * s * (3 - 2 * s)

    /** One finger down at [a], slowly to [b] (dp), a moment's rest, and up. */
    private fun drag(a: DoubleArray, b: DoubleArray, ms: Long, then: () -> Unit) {
        val p = px(a); val q = px(b)
        hand.go(p.x, p.y) {
            val t = SystemClock.uptimeMillis()
            fun send(action: Int, o: Offset) {
                hand.dot = o; hand.down = action != MotionEvent.ACTION_UP
                val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, o.x, o.y, 0)
                e.source = InputDevice.SOURCE_TOUCHSCREEN
                try { root.dispatchTouchEvent(e) } finally { e.recycle() }
            }
            send(MotionEvent.ACTION_DOWN, p)
            fun step() {
                val s = ((SystemClock.uptimeMillis() - t - 250).toFloat() / ms).coerceIn(0f, 1f)
                val k = ease(s)
                send(MotionEvent.ACTION_MOVE, Offset(p.x + (q.x - p.x) * k, p.y + (q.y - p.y) * k))
                if (s < 1f) root.postDelayed({ step() }, 16) else root.postDelayed({ send(MotionEvent.ACTION_UP, q); root.postDelayed(then, 250) }, 350)
            }
            root.postDelayed({ step() }, 250)
        }
    }

    /** Two fingers either side of [from] go [times] as far apart while their middle slides to [to] (dp). */
    private fun pinch(from: DoubleArray, times: Double, to: DoubleArray, then: () -> Unit) {
        val m0 = px(from); val m1 = px(to)
        val half = (if (times >= 1) 45.0 else max(45.0, 32 / times)) * dn  // never closer than the 60 dp the view counts from
        val t = SystemClock.uptimeMillis()
        val props = Array(2) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        fun send(action: Int, n: Int, s: Float) {
            val k = ease(s)
            val m = Offset(m0.x + (m1.x - m0.x) * k, m0.y + (m1.y - m0.y) * k)
            val r = (half * (1 + (times - 1) * k) * 0.7071).toFloat()
            val at = listOf(Offset(m.x - r, m.y + r), Offset(m.x + r, m.y - r))
            hand.dot = at[0]; hand.dot2 = if (n == 2 && action != MotionEvent.ACTION_UP) at[1] else null
            hand.down = action != MotionEvent.ACTION_UP
            val c = Array(n) { i -> MotionEvent.PointerCoords().apply { x = at[i].x; y = at[i].y; pressure = 1f; size = 1f } }
            val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, n, props, c, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try { root.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(MotionEvent.ACTION_DOWN, 1, 0f)
        root.postDelayed({
            send(MotionEvent.ACTION_POINTER_DOWN or second, 2, 0f)
            val t1 = SystemClock.uptimeMillis()
            fun step() {
                val s = ((SystemClock.uptimeMillis() - t1).toFloat() / 700).coerceIn(0f, 1f)
                send(MotionEvent.ACTION_MOVE, 2, s)
                if (s < 1f) root.postDelayed({ step() }, 16) else root.postDelayed({
                    send(MotionEvent.ACTION_POINTER_UP or second, 2, 1f)
                    send(MotionEvent.ACTION_UP, 1, 1f)
                    hand.dot2 = null
                    root.postDelayed(then, 300)
                }, 120)
            }
            root.postDelayed({ step() }, 60)
        }, 40)
    }
}

package com.solidsketchapp.app.sky

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File

/**
 * Sky mode (M10, docs/sky/MAPPING.md, Fix 4): everything Sky does in the Editor, behind one small interface ([SkyHost]).
 * The Editor's hook points: the switch (menu item, [Overlay] instead of its UI), touches first to [touch], typed keys to
 * [key], the emulator's "sky" test commands to [test]. K0: switch + triad. K1: letters and touch.
 */
class SkyController(private val host: SkyHost) {
    /** What Sky needs from the Editor. Coordinates are the 3D view's dp. */
    interface SkyHost {
        val view: android.view.View
        fun density(): Double
        /** Nothing (no body) under the point. */
        fun emptyAt(x: Double, y: Double): Boolean
        /** The Editor forgets the touch it saw so far (its gesture handler gets ACTION_CANCEL). */
        fun cancelEditorTouch()
        /** Sky turns on: the open tool, move and extrude sessions end, nothing stays selected. */
        fun enter()
        fun toast(text: String)
        /** The screen directions (x right, y up) of world X, Y, Z. */
        fun axes(): Array<DoubleArray>
        fun orbit(dx: Double, dy: Double)
        fun undo(): String
        fun fit(): String
        fun topView(): String
        /** K2: what the Sky tools on bodies need (pick, project, history, show, busy pill). */
        val twistHost: SkyTwistTool.Host
        /** The emulator's K2 checks (SkyTests). */
        val testsHost: SkyTests.Host
        /** K7 / K8 (agent D): what the body tools need (Move, contact, Delete, Lock, Group, cut, hinge, bridge, path, section). */
        val bodyHost: SkyBodyTools.Host? get() = null
    }

    var on by mutableStateOf(false)
        private set
    private var tick by mutableStateOf(0)
    private var help by mutableStateOf<String?>(null)
    private var live by mutableStateOf<String?>(null)
    private val version by lazy { SsSky.version() }
    /** True while Sky hands a synthetic event to the Editor (it must not come back to Sky). */
    var passing = false
        private set

    fun view() = host.view
    fun viewW() = host.view.width / host.density()
    fun viewH() = host.view.height / host.density()
    private val tests by lazy { SkyTests(this, host.testsHost) }

    private fun cx() = host.view.width / 2.0 / host.density()
    private fun cy() = host.view.height / 2.0 / host.density()

    private val cmd: SkyCommands = SkyCommands(object : SkyCommands.Actions {
        override fun later(ms: Long, r: () -> Unit): Any = Runnable(r).also { host.view.postDelayed(it, ms) }
        override fun cancel(handle: Any?) { (handle as? Runnable)?.let { host.view.removeCallbacks(it) } }
        override fun writing() = ink.wr != null || ink.fingers.isNotEmpty()
        override fun flash(k: String, msg: String) = ink.show(k, msg, cx(), cy())
        override fun undo() = host.undo()
        override fun fit() = host.fit()
        override fun topView() = host.topView()
        override fun help(): String { help = if (help == null) helpText() else null; return "Help" }
        override fun notYet(k: String) = "${EXTRA_NAMES[k] ?: SkyLetters.NAMES[k] ?: k} comes in ${SkyCommands.MILESTONE[k] ?: "a later step"}"
        override fun nextAxis() = twist.nextAxis()
        override fun reset() = "Reset comes in K5"
        override fun stl() = "STL comes in K6"
        override fun move() = bodies?.armMove() ?: "Move comes in K7"  // K7 (agent D)
    })

    val ink: SkyInk = SkyInk(object : SkyInk.Host {
        override fun emptyAt(x: Double, y: Double) = host.emptyAt(x, y)
        override fun later(ms: Long, r: () -> Unit): Any = Runnable(r).also { host.view.postDelayed(it, ms) }
        override fun cancel(handle: Any?) { (handle as? Runnable)?.let { host.view.removeCallbacks(it) } }
        override fun now() = SystemClock.uptimeMillis()
        override fun takeOver() { passing = true; try { host.cancelEditorTouch() } finally { passing = false } }
        override fun redraw() { tick++ }
        override fun command(k: String) = cmd.run(k)
        override fun holdAt(x: Double, y: Double): Any? = twist.holdAt(x, y)
        override fun twistBegin(hold: Any, x: Double, y: Double): Boolean {
            val b = (hold as SkyTwistTool.Hold).body
            if (bodies?.locked(b) == true) { ink.show("Lock", "The body is locked", x, y); return false }  // K7 (agent D)
            return twist.begin(hold, x, y)
        }
        override fun twistMove(x: Double, y: Double) = twist.move(x, y)
        override fun twistEnd() = twist.end()
        // ---- K7 / K8 (agent D): the body tools ----
        override fun claim(id: Int, x: Double, y: Double) = bodies?.claim(id, x, y) ?: false
        override fun claimMove(id: Int, x: Double, y: Double) { bodies?.claimMove(id, x, y) }
        override fun claimUp(id: Int) { bodies?.claimUp(id) }
        override fun pair(hold: Any, hid: Int, hx: Double, hy: Double, id: Int, x: Double, y: Double) = bodies?.pairStart(hold, hid, hx, hy, id, x, y) ?: false
        override fun holdStart(id: Int, hold: Any, x: Double, y: Double) { bodies?.holdStart(id, hold, x, y) }
        override fun holdBusy(id: Int) { bodies?.holdBusy(id) }
        override fun holdEnd(id: Int, hold: Any, x: Double, y: Double, quick: Boolean) { bodies?.holdEnd(id, hold, x, y, quick) }
        override fun heldMove(id: Int, x: Double, y: Double) { bodies?.heldMove(id, x, y) }
        override fun releaseHold(id: Int): Any? = bodies?.releaseHold(id)
        override fun bodyWrite(hold: Any, strokes: List<List<DoubleArray>>) = bodies?.bodyWrite(hold, strokes)
        override fun strokes(s: List<List<DoubleArray>>) = sectionLine(s)
    })

    // ---- K7 / K8 (agent D): the body tools and Section view ----
    val bodies: SkyBodyTools? by lazy { host.bodyHost?.let { bh -> SkyBodyTools(object : SkyBodyTools.Host by bh {
        override fun live(text: String?) { live = text }
        override fun busy(text: String?) { live = text }
        override fun flash(k: String, msg: String) = ink.show(k, msg, cx(), host.view.height * 0.62 / host.density())
        override fun claimFinger(id: Int) = ink.claim(id)
    }) } }

    /** HTML finish (Section): one straight stroke (over 80 px, straighter than 0.9) that crosses a body = a vertical
     *  section plane through it at the bodies' mid height; the same gesture again clears it. */
    private fun sectionLine(st: List<List<DoubleArray>>): Pair<String, String>? {
        val bh = host.bodyHost ?: return null
        if (st.size != 1) return null
        val s = st[0]
        val d = kotlin.math.hypot(s.last()[0] - s[0][0], s.last()[1] - s[0][1])
        if (!(d > 80 && d / SkyBodyTools.slen(s).let { if (it == 0.0) 1.0 else it } > 0.9)) return null
        if ((s.indices step 3).none { !host.emptyAt(s[it][0], s[it][1]) }) return null
        if (bh.sectionOn()) { bh.section(null, 0.0); return "Section" to "Section view off" }
        val bs = bh.bodies().filter { !it.hidden }
        if (bs.isEmpty()) return null
        val zh = (bs.minOf { it.bounds[2] } + bs.maxOf { it.bounds[5] }) / 2
        fun at(q: DoubleArray): DoubleArray? { val r = bh.ray(q[0], q[1]); if (kotlin.math.abs(r[5]) < 1e-9) return null
            val t = (zh - r[2]) / r[5]; return if (t > 0) doubleArrayOf(r[0] + r[3] * t, r[1] + r[4] * t, zh) else null }
        val a = at(s[0]) ?: return "Section" to "Draw the line over the ground"
        val b = at(s.last()) ?: return "Section" to "Draw the line over the ground"
        val dx = b[0] - a[0]; val dy = b[1] - a[1]; val l = kotlin.math.hypot(dx, dy)
        if (l < 1e-6) return null
        var n = doubleArrayOf(-dy / l, dx / l, 0.0)
        val e = bh.ray(s[0][0], s[0][1])
        if (n[0] * (e[0] - a[0]) + n[1] * (e[1] - a[1]) > 0) n = doubleArrayOf(-n[0], -n[1], 0.0)  // keep the half away from the eye
        bh.section(n, n[0] * a[0] + n[1] * a[1])
        return "Section" to "Section view · the same line again clears it"
    }

    /** K2: Twist on the Sky layer. */
    val twist: SkyTwistTool by lazy { SkyTwistTool(object : SkyTwistTool.Host by host.twistHost {
        override fun live(text: String?) { live = text }
        override fun busy(text: String?) { live = text }  // the Editor's busy pill is hidden with its UI: the Sky label shows it
        override fun flash(k: String, msg: String) = ink.show(k, msg, cx(), host.view.height * 0.62 / host.density())
    }) }

    private fun helpText() = "Sky letters: hold one finger on empty space, write the letter with another finger.\n" +
        SkyLetters.NAMES.entries.joinToString(" · ") { "${it.key} ${it.value}" } + "\nWrite H again to close."

    fun turn(v: Boolean) {
        if (v == on) return
        if (!v) bodies?.reset()  // K7 (agent D)
        if (v) host.enter()
        on = v
        host.toast(if (v) "Sky mode on" else "Sky mode off")
    }

    /** One MotionEvent, pointer by pointer (dp); true = Sky keeps it (the Editor must not see it). */
    fun touch(e: MotionEvent): Boolean {
        if (!on || passing) return false
        val d = host.density()
        val i = e.actionIndex
        return when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> ink.down(e.getPointerId(i), e.getX(i) / d, e.getY(i) / d)
            MotionEvent.ACTION_MOVE -> { var k = false; for (j in 0 until e.pointerCount) k = ink.move(e.getPointerId(j), e.getX(j) / d, e.getY(j) / d) || k; k }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> ink.up(e.getPointerId(i))
            MotionEvent.ACTION_CANCEL -> { var k = false; for (j in 0 until e.pointerCount) k = ink.up(e.getPointerId(j)) || k; k }
            else -> false
        }
    }

    /** A typed letter while Sky is on (HTML keydown); true = used. */
    fun key(event: KeyEvent): Boolean {
        val c = event.unicodeChar.toChar()
        return on && !event.isCtrlPressed && !event.isAltPressed && c.isLetterOrDigit() && ink.key(c, cx(), cy())
    }

    /** What is drawn while Sky is on, over the Editor's own 3D view. */
    @Composable
    fun Overlay(frame: Int) {  // [frame]: the Editor's change counter, so the triad follows every camera move
        @Suppress("UNUSED_VARIABLE") val f = frame
        SkyOverlay(host.axes(), version, ink, tick, help, live) { turn(false) }
    }

    /**
     * The emulator's "sky" commands (debug builds): on | off, orbit dx dy, key <c>, replay <file in filesDir>.
     * [done] gets ok and a detail line.
     */
    fun test(args: List<String>, filesDir: File, done: (Boolean, String) -> Unit) {
        when (args.getOrNull(0)) {
            "orbit" -> { host.orbit(args[1].toDouble(), args[2].toDouble()); host.view.postDelayed({ done(true, "sky=$on") }, 300) }
            "key" -> { val ok = ink.key(args[1][0], cx(), cy()); val f = ink.flash; done(ok, "flash=${f?.k} · ${f?.msg}") }
            "replay" -> replay(File(filesDir, args[1])) { flashes -> done(true, "flashes=$flashes") }
            // K2: the video 04 Twist gesture on the last body; the last body's state; the 20-step model test
            "twist" -> host.twistHost.bodies().lastOrNull { !it.hidden }?.let { b -> tests.twistGesture(b, args[1].toDouble(), filesDir, done) } ?: done(false, "no body")
            "state" -> host.twistHost.bodies().lastOrNull()?.let { b -> done(true, "${b.name}: ${tests.signature(b)}") } ?: done(false, "no body")
            "axis" -> done(true, twist.nextAxis())
            "redo" -> done(host.testsHost.redo(), "redo")
            "stress" -> tests.stress(filesDir, done)
            // K7 / K8 (agent D): the body tools played with real fingers (SkyDTests)
            "d" -> host.bodyHost?.let { SkyDTests(this, it, host.testsHost).run(args.drop(1), filesDir, done) } ?: done(false, "no body tools")
            else -> { val want = args.getOrNull(0) == "on"; turn(want); host.view.postDelayed({ done(on == want, "sky=$on $version") }, 500) }
        }
    }

    /**
     * Replay (K1): real multi-pointer MotionEvents into the 3D view, from a trace written by tools/sky-golden (lib.py with
     * SKY_TRACE): {"w":412,"h":860,"events":[{"t":ms,"type":"down|move|up","id":n,"x":px,"y":px}]}. The prototype's CSS px
     * are scaled to this view's dp (same layout). [done] gets the flashes shown ("k:msg;...").
     */
    fun replay(f: File, done: (String) -> Unit) {
        val o = JSONObject(f.readText())
        val ev = o.getJSONArray("events")
        val view = host.view
        val d = host.density()
        val sx = view.width / d / o.optDouble("w", 412.0); val sy = view.height / d / o.optDouble("h", 860.0)
        val active = LinkedHashMap<Int, FloatArray>()  // trace id -> x, y (px)
        val ids = HashMap<Int, Int>()
        val t0 = SystemClock.uptimeMillis(); val start = ink.log.size
        fun send(action: Int, index: Int) {
            val keys = active.keys.toList()
            val props = Array(keys.size) { MotionEvent.PointerProperties().apply { id = ids[keys[it]]!!; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(keys.size) { MotionEvent.PointerCoords().apply { x = active[keys[it]]!![0]; y = active[keys[it]]!![1]; pressure = 1f; size = 1f } }
            val a = if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT) else action
            val m = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), a, keys.size, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            view.dispatchTouchEvent(m); m.recycle()
        }
        var last = 0L
        for (i in 0 until ev.length()) {
            val e = ev.getJSONObject(i)
            val t = e.getLong("t"); last = t
            view.postDelayed({
                val id = e.getInt("id")
                val p = floatArrayOf((e.getDouble("x") * sx * d).toFloat(), (e.getDouble("y") * sy * d).toFloat())
                when (e.getString("type")) {
                    "down" -> { ids[id] = (0..9).first { it !in ids.values }; active[id] = p
                        send(if (active.size == 1) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN, active.keys.indexOf(id)) }
                    "move" -> if (id in active) { active[id] = p; send(MotionEvent.ACTION_MOVE, 0) }
                    "up" -> if (id in active) { active[id] = p
                        send(if (active.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP, active.keys.indexOf(id))
                        active.remove(id); ids.remove(id) }
                }
            }, t)
        }
        view.postDelayed({ done(ink.log.drop(start).joinToString(";") { "${it.k}:${it.msg}" }) }, last + 2600)
    }

    companion object {
        private val EXTRA_NAMES = mapOf("MV" to "Move", "MR" to "Mirror", "WL" to "Sweep path", "ZA" to "Axis")
    }
}

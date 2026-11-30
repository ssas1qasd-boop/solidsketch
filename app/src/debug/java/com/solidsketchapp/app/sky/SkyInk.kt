package com.solidsketchapp.app.sky

import kotlin.math.hypot

/**
 * Sky mode (M10 K1): the touch layer and letter commands of the Sky prototype (reference/sky/solidsketch-sky.html,
 * block 4: T, anchor, the pointerdown / pointermove / up handlers, finish, run's two-letter logic, the keyboard),
 * without Android, so the JVM test can replay the prototype's own pointer sequences.
 *
 * A finger held still for 250 ms on empty space is the anchor; another finger writes beside it. The letter is read
 * 1 s after the last stroke, or when the anchor lifts. Coordinates are dp (= the prototype's CSS px), time in ms.
 * Spin (K3), Delete X (K7) and the section line (K8) hook in here later.
 */
class SkyInk(private val host: Host) {
    interface Host {
        /** Nothing (no body) under the point: a finger there can become the anchor (HTML emptyAt). */
        fun emptyAt(x: Double, y: Double): Boolean
        /** Run [r] after [ms]; returns a handle for [cancel]. */
        fun later(ms: Long, r: () -> Unit): Any
        fun cancel(handle: Any?)
        fun now(): Long
        /** The editor must forget the touch it saw so far (Sky took the gesture). */
        fun takeOver()
        /** The ink, anchor ring or flash changed. */
        fun redraw()
        /** A letter's command (run); returns the message the flash shows. */
        fun command(k: String): String
        /** K2: what a finger on a body holds (the body and its place on the axis), or null (empty space, an end zone). */
        fun holdAt(x: Double, y: Double): Any? = null
        /** K2: a second finger in empty space while [hold] is held: Twist begins (false: refused). */
        fun twistBegin(hold: Any, x: Double, y: Double): Boolean = false
        fun twistMove(x: Double, y: Double) {}
        fun twistEnd() {}
        // ---- K4 (agent B): slicer effects ----
        /** A double tap then a drag on a body (HTML: the side = Round, the top end = Shell): true = it began. */
        fun effectBegin(x: Double, y: Double): Boolean = false
        /** A letter tool (Q Hole, I Emboss) waits for a finger: true = this finger is the tool's. */
        fun toolDown(x: Double, y: Double): Boolean = false
        fun effectMove(x: Double, y: Double) {}
        fun effectEnd() {}
        // ---- end K4 ----
    }

    class Finger(var x: Double, var y: Double, val sx: Double, val sy: Double, val t: Long, var moved: Boolean, val empty: Boolean,
                 /** K2: the body place this finger holds (HTML ptr type 'mid'); [twist]: this finger draws the Twist circles. */
                 val hold: Any? = null, val twist: Boolean = false,
                 /** K4: this finger drives a slicer effect (Round, Shell, Hole, Emboss). */
                 val effect: Boolean = false)
    class Writer(val anchor: Int, val ax: Double, val ay: Double) {
        val writer = mutableSetOf<Int>()
        val strokes = mutableListOf<List<DoubleArray>>()
        var cur: MutableList<DoubleArray>? = null
        var idle: Any? = null
    }
    class Flash(val k: String, val msg: String, val x: Double, val y: Double, val t: Long)

    val fingers = LinkedHashMap<Int, Finger>()  // HTML T
    var wr: Writer? = null                     // HTML Wr
        private set
    var flash: Flash? = null
        private set
    /** Every flash so far (for the tests and the emulator log). */
    val log = mutableListOf<Flash>()
    private var ready: Any? = null
    private var owns = false  // Sky took this gesture: every event until the last finger lifts is Sky's
    /** K4: the last quick tap on a body (HTML lastTap: a double tap then a drag = Round / Shell). */
    private var lastTap: DoubleArray? = null  // t, x, y

    /** HTML anchor(): one finger, still, on empty space, held 250 ms. */
    fun anchor(): Pair<Int, Finger>? {
        if (fingers.size != 1) return null
        val (id, a) = fingers.entries.first()
        return if (!a.moved && a.empty && host.now() - a.t >= ANCHOR_MS) id to a else null
    }

    /** Returns true when Sky keeps the event (the editor must not see it). */
    fun down(id: Int, x: Double, y: Double): Boolean {
        val now = host.now()
        val w = wr
        if (w != null && fingers.containsKey(w.anchor)) {
            host.cancel(w.idle); w.writer.add(id); w.cur = mutableListOf(doubleArrayOf(x, y)); host.redraw(); return true
        }
        val a = anchor()
        if (a != null) {
            wr = Writer(a.first, a.second.x, a.second.y).also { it.writer.add(id); it.cur = mutableListOf(doubleArrayOf(x, y)) }
            if (!owns) { owns = true; host.takeOver() }
            host.redraw(); return true
        }
        // ---- K4 (agent B): a letter tool's finger (HTML tool first), then a double tap then a drag on a body ----
        if (fingers.isEmpty() && w == null) {
            val lt = lastTap
            lastTap = null
            val eff = host.toolDown(x, y) ||
                (lt != null && now - lt[0] < DOUBLE_TAP_MS && hypot(x - lt[1], y - lt[2]) < DOUBLE_TAP_PX && host.effectBegin(x, y))
            if (eff) {
                fingers[id] = Finger(x, y, x, y, now, false, false, effect = true)
                if (!owns) { owns = true; host.takeOver() }
                return true
            }
        }
        // ---- end K4 ----
        // K2 (HTML box pointerdown): a finger held on the body + a second finger in empty space = Twist
        val held = fingers.values.firstOrNull { it.hold != null && !it.moved }
        val empty = host.emptyAt(x, y)
        if (held != null && empty && fingers.values.none { it.twist } && host.twistBegin(held.hold!!, x, y)) {
            fingers[id] = Finger(x, y, x, y, now, false, true, twist = true)
            if (!owns) { owns = true; host.takeOver() }
            return true
        }
        val hold = if (empty) null else host.holdAt(x, y)
        fingers[id] = Finger(x, y, x, y, now, false, empty, hold)
        if (hold != null) { if (!owns) { owns = true; host.takeOver() }; return true }  // a body under the finger is Sky's
        host.cancel(ready); ready = host.later(READY_MS) { host.redraw() }  // the anchor ring shows up
        return owns
    }

    fun move(id: Int, x: Double, y: Double): Boolean {
        val w = wr
        if (w != null && id in w.writer) { w.cur?.let { it.add(doubleArrayOf(x, y)); host.redraw() }; return true }
        fingers[id]?.let { a ->
            a.x = x; a.y = y
            if (a.twist) { host.twistMove(x, y); return true }
            if (a.effect) { host.effectMove(x, y); return true }  // K4
            // a held body finger counts as moved past 24 px (HTML 'mid' -> 'push': Bulge / Bend, K3)
            if (!a.moved && hypot(x - a.sx, y - a.sy) > (if (a.hold != null) HOLD_MOVE_PX else MOVE_PX)) { a.moved = true; host.redraw() }
        }
        return owns
    }

    fun up(id: Int): Boolean {
        val w = wr
        if (w != null && id in w.writer) {
            w.writer.remove(id)
            w.cur?.let { if (it.size > 1) w.strokes.add(it) }
            w.cur = null
            host.cancel(w.idle); w.idle = host.later(READ_MS) { finish() }
            host.redraw(); return true
        }
        val kept = owns
        if (fingers[id]?.twist == true) host.twistEnd()
        fingers[id]?.let { f ->  // K4: the effect ends; a quick tap on a body alone may start a double tap (HTML quick)
            if (f.effect) host.effectEnd()
            else if (f.hold != null && fingers.size == 1 && host.now() - f.t < QUICK_MS && hypot(f.x - f.sx, f.y - f.sy) < QUICK_PX)
                lastTap = doubleArrayOf(host.now().toDouble(), f.x, f.y)
        }
        if (fingers.remove(id) != null) {
            if (w != null && w.anchor == id) { host.cancel(w.idle); if (w.strokes.isNotEmpty()) finish(); wr = null }
            host.redraw()
        }
        if (fingers.isEmpty() && (wr?.writer?.isEmpty() != false)) owns = false
        return kept
    }

    /** HTML finish(): read the strokes, run the letter, flash it. */
    private fun finish() {
        val w = wr ?: return
        if (w.strokes.isEmpty()) return
        val k = SkyLetters.recognise(w.strokes)
        val last = w.strokes.last().last()
        show(k ?: "?", if (k != null) host.command(k) else "Not recognised · write H for help", last[0], last[1])
        w.strokes.clear()
        host.redraw()
    }

    /** How long ago [f] was shown, ms. */
    fun age(f: Flash) = host.now() - f.t

    fun show(k: String, msg: String, x: Double, y: Double) {
        flash = Flash(k, msg, x, y, host.now()).also { log.add(it) }
        host.redraw()
        host.later(FLASH_MS + 20) { if (flash != null && host.now() - flash!!.t >= FLASH_MS) { flash = null; host.redraw() } }
    }

    // ---- the keyboard (HTML keydown): the same letters typed; E then X within 1.5 s = Ex ----
    private var lastKey = ""
    private var lastKT = 0L
    /** A typed letter; returns false for keys that are not letters of Sky. */
    fun key(c: Char, x: Double, y: Double): Boolean {
        var k = c.uppercaseChar().toString()
        val now = host.now()
        if (k == "X" && lastKey == "E" && now - lastKT < 1500) k = "Ex"
        lastKey = k; lastKT = now
        if (k !in SkyLetters.NAMES) return false
        show(k, host.command(k), x, y)
        return true
    }

    companion object {
        const val ANCHOR_MS = 250L   // HANDOFF 4: anchor hold before writing
        const val READ_MS = 1000L    // read the letter 1 s after the last stroke
        const val READY_MS = 270L
        const val MOVE_PX = 12.0     // the anchor finger counts as moved past 12 px (HTML pointermove)
        const val HOLD_MOVE_PX = 24.0  // a finger on the body: past 24 px it pushes (HTML 'mid' -> 'push')
        const val FLASH_MS = 1100L
        // K4 (HTML): a quick tap = under 260 ms and 14 px; the second tap within 350 ms and 50 px
        const val QUICK_MS = 260L
        const val QUICK_PX = 14.0
        const val DOUBLE_TAP_MS = 350L
        const val DOUBLE_TAP_PX = 50.0
    }
}

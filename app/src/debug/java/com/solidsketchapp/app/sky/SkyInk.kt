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

        // ---- K7 / K8 (agent D): body tools (SkyBodyTools) ----
        /** A first finger: a body tool may take it (the Move tool on a body, the lock hold after a double-tap). */
        fun claim(id: Int, x: Double, y: Double): Boolean = false
        fun claimMove(id: Int, x: Double, y: Double) {}
        fun claimUp(id: Int) {}
        /** A second finger on another body while [hold] is held by finger [hid] (Hinge, Bridge, a Group tap). */
        fun pair(hold: Any, hid: Int, hx: Double, hy: Double, id: Int, x: Double, y: Double): Boolean = false
        /** A finger came down on a body as a hold (Push to cut waits for it); [holdBusy]: it is in a two-finger gesture. */
        fun holdStart(id: Int, hold: Any, x: Double, y: Double) {}
        fun holdBusy(id: Int) {}
        fun holdEnd(id: Int, hold: Any, x: Double, y: Double, quick: Boolean) {}
        fun heldMove(id: Int, x: Double, y: Double) {}
        /** The claimed finger [id] holds a body still (Push to cut started, not pushed in): it gives the press up for
         *  writing beside the body (HTML Dx start calls noPress). The hold, or null (the finger stays claimed). */
        fun releaseHold(id: Int): Any? = null
        /** Strokes written beside a held body (Delete X, Follow path): the flash, or null. */
        fun bodyWrite(hold: Any, strokes: List<List<DoubleArray>>): Pair<String, String>? = null
        /** Strokes written beside the anchor, read before the letters (Section view's straight line): the flash, or null. */
        fun strokes(s: List<List<DoubleArray>>): Pair<String, String>? = null
    }

    class Finger(var x: Double, var y: Double, val sx: Double, val sy: Double, val t: Long, var moved: Boolean, val empty: Boolean,
                 /** K2: the body place this finger holds (HTML ptr type 'mid'); [twist]: this finger draws the Twist circles. */
                 val hold: Any? = null, val twist: Boolean = false)
    class Writer(val anchor: Int, val ax: Double, val ay: Double,
                 /** K7 (agent D): the body the anchor finger holds (HTML Dx: X = Delete, a long stroke = Follow path). */
                 val hold: Any? = null) {
        var decided = false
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
        // K7 (agent D): a finger held still on a body has become a Push to cut press (450 ms) before the X: a finger on
        // empty space now gives the press up and writes beside the body (HTML Dx: noPress; run 46388380365 step 11)
        if (fingers.isEmpty() && w == null && claimed.size == 1 && host.emptyAt(x, y)) {
            val (cid, cp) = claimed.entries.first()
            val h = host.releaseHold(cid)
            if (h != null) {
                claimed.remove(cid)
                fingers[cid] = Finger(cp[0], cp[1], cp[0], cp[1], now - ANCHOR_MS, false, false, h)
                wr = Writer(cid, cp[0], cp[1], h).also { it.writer.add(id); it.cur = mutableListOf(doubleArrayOf(x, y)) }
                if (!owns) { owns = true; host.takeOver() }
                host.redraw(); return true
            }
        }
        // K7 / K8 (agent D): the first finger may go to a body tool
        if (fingers.isEmpty() && claimed.isEmpty() && w == null && host.claim(id, x, y)) {
            claimed[id] = doubleArrayOf(x, y); if (!owns) { owns = true; host.takeOver() }; return true
        }
        val a = anchor()
        if (a != null) {
            wr = Writer(a.first, a.second.x, a.second.y).also { it.writer.add(id); it.cur = mutableListOf(doubleArrayOf(x, y)) }
            if (!owns) { owns = true; host.takeOver() }
            host.redraw(); return true
        }
        // K2 (HTML box pointerdown): a finger held on the body + a second finger in empty space = Twist
        val held = fingers.values.firstOrNull { it.hold != null && !it.moved }
        val empty = host.emptyAt(x, y)
        // K7 / K8 (agent D): held 250 ms on a body + a finger on empty space = writing beside it (HTML Dx), unless the
        // first stroke circles (then it is a Twist, HANDOFF 3); + a finger on another body = Hinge / Bridge / Group
        val hid = fingers.entries.firstOrNull { it.value === held }?.key
        if (held != null && hid != null && fingers.size == 1 && fingers.values.none { it.twist }) {
            if (empty && now - held.t >= ANCHOR_MS) {
                host.holdBusy(hid)
                wr = Writer(hid, held.x, held.y, held.hold).also { it.writer.add(id); it.cur = mutableListOf(doubleArrayOf(x, y)) }
                if (!owns) { owns = true; host.takeOver() }
                host.redraw(); return true
            }
            if (!empty && host.pair(held.hold!!, hid, held.x, held.y, id, x, y)) {
                claimed[id] = doubleArrayOf(x, y); if (!owns) { owns = true; host.takeOver() }; return true
            }
        }
        if (held != null && empty && fingers.values.none { it.twist } && host.twistBegin(held.hold!!, x, y)) {
            hid?.let { host.holdBusy(it) }
            fingers[id] = Finger(x, y, x, y, now, false, true, twist = true)
            if (!owns) { owns = true; host.takeOver() }
            return true
        }
        val hold = if (empty) null else host.holdAt(x, y)
        fingers[id] = Finger(x, y, x, y, now, false, empty, hold)
        if (hold != null) { if (!owns) { owns = true; host.takeOver() }; host.holdStart(id, hold, x, y); return true }  // a body under the finger is Sky's
        host.cancel(ready); ready = host.later(READY_MS) { host.redraw() }  // the anchor ring shows up
        return owns
    }

    fun move(id: Int, x: Double, y: Double): Boolean {
        claimed[id]?.let { it[0] = x; it[1] = y; host.claimMove(id, x, y); return true }  // K7 / K8 (agent D)
        val w = wr
        if (w != null && id in w.writer) {
            w.cur?.let { it.add(doubleArrayOf(x, y)); host.redraw() }
            if (w.hold != null) dxDecide(w, id)  // K7 (agent D)
            return true
        }
        fingers[id]?.let { a ->
            a.x = x; a.y = y
            if (a.twist) { host.twistMove(x, y); return true }
            // a held body finger counts as moved past 24 px (HTML 'mid' -> 'push': Bulge / Bend, K3)
            if (!a.moved && hypot(x - a.sx, y - a.sy) > (if (a.hold != null) HOLD_MOVE_PX else MOVE_PX)) { a.moved = true; host.redraw() }
            if (a.hold != null) { if (hypot(x - a.sx, y - a.sy) > TAP_PX) host.holdBusy(id); host.heldMove(id, x, y) }  // K7 / K8 (agent D)
        }
        return owns
    }

    fun up(id: Int): Boolean {
        claimed.remove(id)?.let {  // K7 / K8 (agent D)
            host.claimUp(id)
            if (fingers.isEmpty() && claimed.isEmpty() && (wr?.writer?.isEmpty() != false)) owns = false
            return true
        }
        val w = wr
        if (w != null && id in w.writer) {
            w.writer.remove(id)
            w.cur?.let { if (it.size > 1) w.strokes.add(it) }
            w.cur = null
            host.cancel(w.idle); w.idle = host.later(if (w.hold != null) DX_READ_MS else READ_MS) { finish() }
            host.redraw(); return true
        }
        val kept = owns
        if (fingers[id]?.twist == true) host.twistEnd()
        fingers[id]?.let { f -> if (f.hold != null && (w == null || w.anchor != id))  // K7 / K8 (agent D): a tap on a body
            host.holdEnd(id, f.hold, f.x, f.y, !f.moved && host.now() - f.t < QUICK_TAP_MS && hypot(f.x - f.sx, f.y - f.sy) < 14) }
        if (fingers.remove(id) != null) {
            if (w != null && w.anchor == id) { host.cancel(w.idle); if (w.strokes.isNotEmpty()) finish(); wr = null }
            host.redraw()
        }
        if (fingers.isEmpty() && claimed.isEmpty() && (wr?.writer?.isEmpty() != false)) owns = false
        return kept
    }

    /** HTML finish(): read the strokes, run the letter, flash it. */
    private fun finish() {
        val w = wr ?: return
        if (w.strokes.isEmpty()) return
        // K7 / K8 (agent D): beside a held body (Delete X, Follow path); the anchor's straight line (Section view)
        val special = if (w.hold != null) host.bodyWrite(w.hold, w.strokes) ?: ("X" to "Nothing read · write X to delete")
            else host.strokes(w.strokes)
        if (special != null) {
            val l = w.strokes.last().last()
            show(special.first, special.second, if (w.hold != null) w.ax else l[0], if (w.hold != null) w.ay else l[1])
            w.strokes.clear(); host.redraw()
            return
        }
        val k = SkyLetters.recognise(w.strokes)
        val last = w.strokes.last().last()
        show(k ?: "?", if (k != null) host.command(k) else "Not recognised · write H for help", last[0], last[1])
        w.strokes.clear()
        host.redraw()
    }

    // ---- K7 / K8 (agent D) ----
    /** Fingers a body tool took (their last place). */
    val claimed = LinkedHashMap<Int, DoubleArray>()

    /** The touch layer gives finger [id] (a hold) to the body tools now (Push to cut after 0.45 s still). */
    fun claim(id: Int) { val f = fingers.remove(id) ?: return; claimed[id] = doubleArrayOf(f.x, f.y) }

    /** HTML Dx: the first stroke beside a held body decides past 90 px: turning more than 0.5 rad = a Twist (the stroke
     *  is handed to it), else writing. */
    private fun dxDecide(w: Writer, id: Int) {
        if (w.decided || w.strokes.isNotEmpty()) return
        val c = w.cur ?: return
        var l = 0.0; var tn = 0.0; var pv: DoubleArray? = null; var lp = c[0]
        for (q in c) {
            val d = doubleArrayOf(q[0] - lp[0], q[1] - lp[1])
            if (hypot(d[0], d[1]) < 6) continue
            l += hypot(d[0], d[1])
            pv?.let { p -> var da = kotlin.math.atan2(d[1], d[0]) - kotlin.math.atan2(p[1], p[0])
                while (da > Math.PI) da -= 2 * Math.PI; while (da < -Math.PI) da += 2 * Math.PI; tn += da }
            pv = d; lp = q
        }
        if (l <= 90) return
        w.decided = true
        if (kotlin.math.abs(tn) <= 0.5) return
        val hold = w.hold ?: return
        wr = null
        if (!host.twistBegin(hold, c[0][0], c[0][1])) { host.redraw(); return }
        fingers[id] = Finger(c.last()[0], c.last()[1], c[0][0], c[0][1], host.now(), true, true, twist = true)
        for (q in c.drop(1)) host.twistMove(q[0], q[1])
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
        const val TAP_PX = 8.0         // K7 (agent D), HANDOFF 4: tap vs drag
        const val QUICK_TAP_MS = 260L  // a quick tap (HTML pointerup: under 260 ms, under 14 px)
        const val DX_READ_MS = 900L    // HTML Dx: read 0.9 s after the last stroke
    }
}

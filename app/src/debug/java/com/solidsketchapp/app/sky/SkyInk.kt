package com.solidsketchapp.app.sky

import kotlin.math.hypot
import kotlin.math.max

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
        // ---- K3 (agent A): the other deformers (SkyShapeTool); a hold is what holdAt gave ----
        /** The hold's place on the axis (0 bottom .. 1 top). */
        fun holdS(hold: Any): Double = 0.0
        /** 0 = the middle, 1 = the bottom end zone, 2 = the top end zone (HTML isTop / isBot, with the grab rule). */
        fun endZone(hold: Any, x: Double, y: Double, held: Any?): Int = 0
        /** The body's axis point at s on screen (the neck's two fingers must be on both sides of it). */
        fun axisScreen(hold: Any, s: Double): DoubleArray? = null
        /** The point is on the body's top face (a finger moving there with a finger held = Twist; else Bend). */
        fun onTopFace(x: Double, y: Double): Boolean = false
        /** The body's half width on screen (HTML fr = A / 2 * fl / depth), for the top-end Bend / Twist rule. */
        fun bodyHalfPx(hold: Any): Double = 0.0
        fun pushBegin(hold: Any, sx: Double, sy: Double): Boolean = false
        fun pushMove(x: Double, y: Double, pins: Int) {}
        fun pushEnd() {}
        fun bendBegin(hold: Any, sx: Double, sy: Double): Boolean = false
        fun bendMove(x: Double, y: Double) {}
        fun bendHold(s: Double) {}
        fun bendEnd() {}
        /** kind: SkyOp.TAPER or SkyOp.NECK. */
        fun shapeBegin(kind: Int, hold: Any, d0: Double, t: Double): Boolean = false
        fun shapeMove(d: Double) {}
        fun shapeHold(s: Double) {}
        fun shapeEnd() {}
        fun stretchBegin(hold: Any, d0: Double): Boolean = false
        fun stretchMove(d: Double) {}
        fun stretchEnd() {}
        /** The Spin target's box on screen (centre x, y, radius), or null (no body). */
        fun spinBox(): DoubleArray? = null
        fun spinBegin(): Boolean = false
        fun spinBy(d: Double) {}
        fun spinEnd() {}
        /** The Wave tool's stroke (after V); returns the flash message. */
        fun waveStroke(pts: List<DoubleArray>): String = ""
        // ---- K5 (agent A): body commands (SkyBodyTool) ----
        fun copyBegin(x: Double, y: Double): Boolean = false
        fun copyMove(x: Double, y: Double) {}
        fun copyEnd() {}
        fun lineBegin(x: Double, y: Double): Boolean = false
        fun lineMove(x: Double, y: Double) {}
        /** The mirror line released: the flash message. */
        fun mirrorEnd(): String = ""
        fun polarCentre(x: Double, y: Double): Boolean = false
        fun polarSweep(x: Double, y: Double) {}
        fun polarEnd(): String? = null
        fun polarStop() {}
        /** A Measure tap: the flash message (null: nothing there). */
        fun measureTap(x: Double, y: Double): String? = null
        /** Two points measured: the tool ends. */
        fun measureDone(): Boolean = true
        fun arrayMove(dx: Double, dy: Double) {}
        /** The Array swipe released ([moved] = the fingers swiped; else it was a tap): the flash message or null. */
        fun arrayEnd(moved: Boolean): String? = null
        fun undoTap(): String = "Undo"
        fun redoTap(): String = "Redo"
        fun camSave(): Any? = null
        fun camRestore(s: Any?) {}
        /** The quick swipe from (sx, sy) to (x, y) crossed a body: it is sliced (the message), else null. */
        fun slice(sx: Double, sy: Double, x: Double, y: Double): String? = null
        // ---- K6 (agent C): the sketch scene (SkySketch) sees a finger before the body tools (HTML cv pointerdown) ----
        /** The sketch takes this finger (a drawing tool is on, or it is on the axis): true. */
        fun sketchDown(id: Int, x: Double, y: Double): Boolean = false
        /** C (video 46): a sketch finger holds a hinge; the next finger is the sketch's (it tilts), not a letter. */
        fun sketchHolds(): Boolean = false
        /** F (video 50): the sketch has faces to select (a straight loft); [faceSelect] picks the one under (x, y). */
        fun sketchFaces(): Boolean = false
        /** The sketch wants this finger before the body tools (SkySketch.wantsFirst). */
        fun sketchFirst(x: Double, y: Double): Boolean = false
        fun faceSelect(x: Double, y: Double): Boolean = false
        fun sketchMove(id: Int, x: Double, y: Double) {}
        fun sketchUp(id: Int, x: Double, y: Double) {}
        /** The writer's anchor starts on finger [id]: the drawing under it is dropped (HTML __rv.cancelStroke). */
        fun sketchCancel(id: Int) {}
        // ---- end K6 ----
        // ---- K4 (agent B): slicer effects ----
        /** A double tap then a drag on a body (HTML: the side = Round, the top end = Shell): true = it began. */
        fun effectBegin(x: Double, y: Double): Boolean = false
        /** A letter tool (Q Hole, I Emboss) waits for a finger: true = this finger is the tool's. */
        fun toolDown(x: Double, y: Double): Boolean = false
        fun effectMove(x: Double, y: Double) {}
        fun effectEnd() {}
        /** The effect is dropped (the double tap became Lock): the body as before, no step. */
        fun effectCancel() {}
        /** HTML lockT: a double-tap held still 0.9 s on a body toggles its Lock (instead of Round / Shell). */
        fun lockAt(x: Double, y: Double): Boolean = false
        // ---- end K4 ----
    }

    class Finger(var x: Double, var y: Double, val sx: Double, val sy: Double, val t: Long, var moved: Boolean, val empty: Boolean,
                 /** K2: the body place this finger holds (HTML ptr type 'mid'); [twist]: this finger draws the Twist circles. */
                 val hold: Any? = null, val twist: Boolean = false,
                 /** K6: a finger the sketch scene took (SkySketch). */
                 val sketch: Boolean = false,
                 /** K4: this finger drives a slicer effect (Round, Shell, Hole, Emboss). */
                 val effect: Boolean = false) {
        /** K3: what this finger does: "" (holds the body, HTML 'mid'), "pin1" / "pin2" (bottom / top end), "topPend",
         *  "push", "bend", "shape", "twist3" (a Twist begun on the top face), "hold" (the held finger of a Bend / Taper),
         *  "wave", "none". */
        var role = ""
        val pts = mutableListOf<DoubleArray>()
    }
    class Writer(val anchor: Int, val ax: Double, val ay: Double,
                 /** K7 (agent D): the body the anchor finger holds (HTML Dx: X = Delete, a long stroke = Follow path). */
                 val hold: Any? = null) {
        var decided = false
        /** F: the writer's last tap (x, y, ms) for the double tap that selects a face (HTML Wr.tap). */
        var tap: DoubleArray? = null
        val writer = mutableSetOf<Int>()
        /** K3: the current stroke's Spin detection, and whether this writer turned the body. */
        var spin: SpinStroke? = null
        var spun = false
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
        return if (!a.moved && a.empty && a.role == "" && host.now() - a.t >= ANCHOR_MS)  // K3/K5: a tool finger is no anchor
            id to a else null
    }

    /** Returns true when Sky keeps the event (the editor must not see it). */
    fun down(id: Int, x: Double, y: Double): Boolean {
        val now = host.now()
        k5TapDown(id, x, y)  // K5
        val w = wr
        if (w != null && fingers.containsKey(w.anchor)) {
            host.cancel(w.idle); w.writer.add(id); w.cur = mutableListOf(doubleArrayOf(x, y)); w.spin = host.spinBox()?.let { SpinStroke(it) }; host.redraw(); return true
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
        // L4 / C / D / E / F: a sketch gesture on a body (its face, the loft's hinge) comes before the body tools
        if (fingers.isEmpty() && claimed.isEmpty() && w == null && host.sketchFirst(x, y) && host.sketchDown(id, x, y)) {
            fingers[id] = Finger(x, y, x, y, now, false, false, sketch = true)
            if (!owns) { owns = true; host.takeOver() }
            host.redraw(); return true
        }
        // K7 / K8 (agent D): the first finger may go to a body tool
        if (fingers.isEmpty() && claimed.isEmpty() && w == null && host.claim(id, x, y)) {
            claimed[id] = doubleArrayOf(x, y); if (!owns) { owns = true; host.takeOver() }; return true
        }
        if (w == null && fingers.values.any { it.sketch } && host.sketchHolds() && host.sketchDown(id, x, y)) {  // C: HTML 'tiltdrag' first
            fingers[id] = Finger(x, y, x, y, now, false, false, sketch = true); host.redraw(); return true
        }
        val a = anchor()
        if (a != null) {
            wr = Writer(a.first, a.second.x, a.second.y).also { it.writer.add(id); it.cur = mutableListOf(doubleArrayOf(x, y)); it.spin = host.spinBox()?.let { b -> SpinStroke(b) } }
            if (a.second.sketch) host.sketchCancel(a.first)  // K6
            if (!owns) { owns = true; host.takeOver() }
            host.redraw(); return true
        }
        // ---- K6 (agent C): the sketch scene first (a drawing tool, the axis pin, the Revolve circles) ----
        if (host.sketchDown(id, x, y)) {
            fingers[id] = Finger(x, y, x, y, now, false, host.emptyAt(x, y), sketch = true)
            if (!owns) { owns = true; host.takeOver() }
            host.cancel(ready); ready = host.later(READY_MS) { host.redraw() }
            return true
        }
        // ---- end K6 ----
        // ---- K4 (agent B): a letter tool's finger (HTML tool first), then a double tap then a drag on a body ----
        if (fingers.isEmpty() && w == null) {
            val lt = lastTap
            lastTap = null
            val tool = host.toolDown(x, y)
            val dbl = !tool && lt != null && now - lt[0] < DOUBLE_TAP_MS && hypot(x - lt[1], y - lt[2]) < DOUBLE_TAP_PX && !host.emptyAt(x, y)
            val eff = tool || dbl && host.effectBegin(x, y)
            if (eff || dbl) {
                val f = Finger(x, y, x, y, now, false, false, effect = eff).also { it.role = if (eff) "effect" else "lockwait" }
                fingers[id] = f
                if (!owns) { owns = true; host.takeOver() }
                // HTML pointerdown double tap (line 438): held still 0.9 s it is Lock, not Round / Shell (the merge of K4 and
                // K7 had given every double tap to Lock: emulator run 46403123130)
                if (dbl) host.later(LOCK_MS) {
                    if (fingers[id] === f && hypot(f.x - f.sx, f.y - f.sy) < TAP_PX) {
                        if (f.role == "effect") { host.effectCancel(); f.role = "none" }
                        host.lockAt(f.sx, f.sy)
                    }
                }
                return true
            }
        }
        // ---- end K4 ----
        // K2 (HTML box pointerdown): a finger held on the body + a second finger in empty space = Twist
        val held = fingers.values.firstOrNull { it.hold != null && !it.moved && it.role == "" }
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
        // K3: the Wave tool (after V): one finger draws the zigzag
        if (tool == "wave" && fingers.isEmpty()) {
            fingers[id] = Finger(x, y, x, y, now, false, empty).also { it.role = "wave"; it.pts.add(doubleArrayOf(x, y)) }
            if (!owns) { owns = true; host.takeOver() }
            return true
        }
        if (held != null && empty && fingers.values.none { it.twist } && host.twistBegin(held.hold!!, x, y)) {
            hid?.let { host.holdBusy(it) }
            fingers[id] = Finger(x, y, x, y, now, false, true, twist = true)
            if (!owns) { owns = true; host.takeOver() }
            return true
        }
        if (k5Down(id, x, y, empty, now)) return true  // K5
        val hold = if (empty) null else host.holdAt(x, y)
        // owner 2026-12-01 bug 3 (rec2): a second finger makes every held finger part of a gesture: no Push to cut. The
        // K3 path (a finger on the body's top) did not say so; 0.45 s later a press saved the body as it was and its
        // release put that copy back over the finished Twist
        for ((fid, f) in fingers) if (f.hold != null) host.holdBusy(fid)
        fingers[id] = Finger(x, y, x, y, now, false, empty, hold)
        if (hold != null) k3Down(id, x, y, hold)
        if (hold != null) { if (!owns) { owns = true; host.takeOver() }; host.holdStart(id, hold, x, y); host.redraw(); return true }  // a body under the finger is Sky's (redraw: markers B / C, the hint)
        host.cancel(ready); ready = host.later(READY_MS) { host.redraw() }  // the anchor ring shows up
        return owns
    }

    fun move(id: Int, x: Double, y: Double): Boolean {
        claimed[id]?.let { it[0] = x; it[1] = y; host.claimMove(id, x, y); return true }  // K7 / K8 (agent D)
        k5TapMove(id, x, y)  // K5
        val w = wr
        if (w != null && id in w.writer) {
            w.cur?.let { it.add(doubleArrayOf(x, y)); host.redraw() }
            if (w.hold != null) dxDecide(w, id)  // K7 (agent D)
            else w.spin?.move(x, y)?.takeIf { it != 0.0 }?.let { d -> if (!w.spun) w.spun = host.spinBegin(); if (w.spun) host.spinBy(d) }  // K3: Spin
            return true
        }
        fingers[id]?.let { a ->
            a.x = x; a.y = y
            if (a.twist) { host.twistMove(x, y); return true }
            if (a.effect) { if (a.role == "effect") host.effectMove(x, y); return true }  // K4 (role "none" after a Lock)
            if (a.sketch) { host.sketchMove(id, x, y); if (!a.moved && hypot(x - a.sx, y - a.sy) > MOVE_PX) { a.moved = true; host.redraw() }; return true }  // K6
            // K7 / K8 (agent D): a held body finger that moves gives up Push to cut; with a second finger on another body
            // (Hinge, Bridge: claimed) the move is theirs, not a K3 deformer's
            if (a.hold != null) { if (hypot(x - a.sx, y - a.sy) > TAP_PX) host.holdBusy(id); host.heldMove(id, x, y); if (claimed.isNotEmpty()) return true }
            if (k3Move(a, x, y)) return true
            if (k5Move(a, x, y)) return true
            // a held body finger counts as moved past 24 px (HTML 'mid' -> 'push': Bulge / Bend, K3)
            if (!a.moved && hypot(x - a.sx, y - a.sy) > (if (a.hold != null) HOLD_MOVE_PX else MOVE_PX)) { a.moved = true; host.redraw() }
        }
        return owns
    }

    fun up(id: Int, x: Double = Double.NaN, y: Double = Double.NaN): Boolean = upInner(id, x, y).also { host.redraw() }  // overlays: markers go with the finger

    private fun upInner(id: Int, x: Double, y: Double): Boolean {
        claimed.remove(id)?.let {  // K7 / K8 (agent D)
            host.claimUp(id)
            if (fingers.isEmpty() && claimed.isEmpty() && (wr?.writer?.isEmpty() != false)) owns = false
            return true
        }
        (fingers[id]?.let { doubleArrayOf(it.x, it.y) } ?: wr?.cur?.lastOrNull())?.let { k5TapUp(id, it[0], it[1]) } ?: taps.remove(id)  // K5
        val w = wr
        if (w != null && id in w.writer) {
            w.writer.remove(id)
            // F (HTML upH, sketch scene): a tap (under 10 dp) before any stroke; two within 450 ms and 30 dp on a face of
            // the straight loft select it
            val c = w.cur
            if (c != null && c.isNotEmpty() && w.strokes.isEmpty() && w.hold == null && host.sketchFaces()) {
                val x0 = c[0][0]; val y0 = c[0][1]; val ext = c.maxOf { Math.hypot(it[0] - x0, it[1] - y0) }; val now = host.now().toDouble()
                if (ext < 10) {
                    val lt = w.tap; w.tap = doubleArrayOf(x0, y0, now)
                    w.cur = null; host.cancel(w.idle)
                    if (lt != null && now - lt[2] < 450 && Math.hypot(x0 - lt[0], y0 - lt[1]) < 30 && host.faceSelect(x0, y0)) {
                        w.tap = null; show("▣", "Face selected", x0, y0 - 40)
                    }
                    host.redraw(); return true
                }
            }
            w.cur?.let { if (it.size > 1) w.strokes.add(it) }
            w.cur = null
            host.cancel(w.idle); w.idle = host.later(if (w.hold != null) DX_READ_MS else READ_MS) { finish() }
            host.redraw(); return true
        }
        val kept = owns
        if (fingers[id]?.twist == true) host.twistEnd()
        fingers[id]?.let { f -> if (f.hold != null && (w == null || w.anchor != id))  // K7 / K8 (agent D): a tap on a body
            host.holdEnd(id, f.hold, f.x, f.y, !f.moved && host.now() - f.t < QUICK_TAP_MS && hypot(f.x - f.sx, f.y - f.sy) < 14) }
        fingers[id]?.let { f ->
            when {
                f.effect || f.role == "lockwait" -> if (f.role == "effect") host.effectEnd()  // K4: the effect ends (not after a Lock)
                f.sketch -> host.sketchUp(id, if (x.isNaN()) f.x else x, if (y.isNaN()) f.y else y)  // K6 sketch finger
                else -> {
                    k3Up(f); k5Up(f)  // K3 / K5
                    // K4: a quick tap on a body alone may start a double tap (HTML quick)
                    if (f.hold != null && fingers.size == 1 && host.now() - f.t < QUICK_MS && hypot(f.x - f.sx, f.y - f.sy) < QUICK_PX)
                        lastTap = doubleArrayOf(host.now().toDouble(), f.x, f.y)
                }
            }
        }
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
        if (w.spun) { w.spun = false; host.spinEnd(); w.strokes.clear(); host.redraw(); return }  // K3: the strokes turned the body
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
        if (k != null) endTool(k)
        show(k ?: "?", if (k != null) host.command(k) else "Not recognised · write H for help", last[0], last[1])
        w.strokes.clear()
        host.redraw()
    }

    // ---- K7 / K8 (agent D) ----
    /** Fingers a body tool took (their last place). */
    val claimed = LinkedHashMap<Int, DoubleArray>()

    /** The touch layer gives finger [id] (a hold) to the body tools now (Push to cut after 0.45 s still). */
    fun claim(id: Int) { val f = fingers.remove(id) ?: return; claimed[id] = doubleArrayOf(f.x, f.y) }

    /** The first stroke beside a held body: Twist when it goes round the body's section, else writing / Follow path
     *  (owner 2026-11-30, SkyDxRule; replaces the HTML's 0.5 rad within 90 px). Twist: the stroke is handed to it. */
    private fun dxDecide(w: Writer, id: Int) {
        if (w.decided || w.strokes.isNotEmpty()) return
        val c = w.cur ?: return
        val hold0 = w.hold ?: return
        val a0 = host.axisScreen(hold0, 0.0) ?: return
        val a1 = host.axisScreen(hold0, 1.0) ?: return
        val r = SkyDxRule.decide(a0, a1, c)
        if (r == SkyDxRule.UNDECIDED) return
        w.decided = true
        if (r != SkyDxRule.TWIST) return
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

    // ---- K3 (agent A): the deformer gestures of the HTML box scene (pointerdown / pointermove / up) ----
    /** The next touch's tool (HTML tool): "wave" after V. */
    var tool: String? = null
    private var k3 = ""            // the K3 gesture running: push, bend, shape, stretch, twist3
    private var stretchD0 = -1.0   // the two end fingers' distance when they first moved (HTML x0)

    private fun pins() = (if (fingers.values.any { it.role == "pin1" }) 1 else 0) or (if (fingers.values.any { it.role == "pin2" }) 2 else 0)
    private fun dist(a: Finger, b: Finger) = hypot(a.x - b.x, a.y - b.y)

    private fun k3Down(id: Int, x: Double, y: Double, hold: Any) {
        val f = fingers[id]!!
        val held = fingers.entries.firstOrNull { it.key != id && it.value.hold != null && !it.value.moved && it.value.role == "" }
        val zone = host.endZone(hold, x, y, held?.value?.hold)
        val s = host.holdS(hold)
        when (zone) {
            2 -> {
                val pend = fingers.entries.firstOrNull { it.value.role == "topPend" }
                if (pend != null && k3 == "") {  // HTML: a second finger on the top end while one is pending = Taper between them
                    if (host.shapeBegin(SkyOp.TAPER, pend.value.hold!!, dist(pend.value, f), host.holdS(fingers.values.first { it.role == "hold" }.hold!!))) {
                        k3 = "shape"; pend.value.role = "shape"; f.role = "shape"
                    } else f.role = "none"
                } else if (held != null && k3 == "") { held.value.role = "hold"; f.role = "topPend" }
                else f.role = "pin2"
            }
            1 -> f.role = "pin1"
            else -> if (k3 == "") {
                val o = fingers.entries.firstOrNull { it.key != id && it.value.role == "" && it.value.hold != null && !it.value.moved &&
                    kotlin.math.abs(host.holdS(it.value.hold!!) - s) < 0.2 }
                val a = host.axisScreen(hold, s)
                if (o != null && a != null && (x - a[0]) * (o.value.sx - a[0]) < 0) {  // HTML: both sides at one height = Neck
                    val tc = (s + host.holdS(o.value.hold!!)) / 2
                    if (host.shapeBegin(SkyOp.NECK, hold, hypot(x - o.value.sx, y - o.value.sy), tc)) { k3 = "shape"; o.value.role = "shape"; f.role = "shape" }
                }
            }
        }
    }

    /** True when the move was a K3 gesture's. */
    private fun k3Move(a: Finger, x: Double, y: Double): Boolean {
        when (a.role) {
            "wave" -> { a.pts.add(doubleArrayOf(x, y)); return true }
            "shape" -> { val o = fingers.values.firstOrNull { it !== a && it.role == "shape" } ?: return true; host.shapeMove(dist(a, o)); return true }
            "push" -> { host.pushMove(x, y, pins()); return true }
            "bend" -> { host.bendMove(x, y); return true }
            "twist3" -> { host.twistMove(x, y); return true }
            "none" -> return true
            "hold" -> {
                if (hypot(x - a.sx, y - a.sy) > MOVE_PX && (k3 == "bend" || k3 == "shape"))
                    host.holdAt(x, y)?.let { h -> if (k3 == "bend") host.bendHold(host.holdS(h)) else host.shapeHold(host.holdS(h)) }
                return true
            }
            "topPend" -> {
                if (hypot(x - a.sx, y - a.sy) > 12 && k3 == "") {
                    val held = fingers.values.firstOrNull { it.role == "hold" }?.hold
                    if (held != null) {
                        // HTML pointermove 'topPend': on the side, near the top's centre, or dragged out from it = Bend; else Twist
                        val c = host.axisScreen(held, 1.0)
                        val rx = if (c == null) 0.0 else a.sx - c[0]; val ry = if (c == null) 0.0 else a.sy - c[1]
                        val rl = hypot(rx, ry); val dl = max(1e-9, hypot(x - a.sx, y - a.sy))
                        val radial = if (rl > 1) kotlin.math.abs((x - a.sx) * rx + (y - a.sy) * ry) / (rl * dl) else 1.0
                        val bend = !host.onTopFace(a.sx, a.sy) || rl < host.bodyHalfPx(held) * 0.5 || radial > 0.75
                        if (!bend && host.twistBegin(held, a.sx, a.sy)) { k3 = "twist3"; a.role = "twist3"; host.twistMove(x, y) }
                        else if (host.bendBegin(held, a.sx, a.sy)) { k3 = "bend"; a.role = "bend"; host.bendMove(x, y) }
                        else a.role = "none"
                    }
                }
                return true
            }
            "pin1", "pin2" -> {
                val p1 = fingers.values.firstOrNull { it.role == "pin1" }; val p2 = fingers.values.firstOrNull { it.role == "pin2" }
                if (p1 != null && p2 != null && (k3 == "" || k3 == "stretch")) {
                    val d = dist(p1, p2)
                    if (stretchD0 < 0) stretchD0 = hypot(p1.sx - p2.sx, p1.sy - p2.sy)
                    if (k3 == "" && kotlin.math.abs(d - stretchD0) > 14 && host.stretchBegin(p2.hold!!, stretchD0)) k3 = "stretch"
                    if (k3 == "stretch") host.stretchMove(d)
                }
                return true
            }
            "" -> if (a.hold != null && !a.moved && k3 == "" && hypot(x - a.sx, y - a.sy) > HOLD_MOVE_PX) {  // HTML 'mid' -> 'push'
                a.moved = true
                if (host.pushBegin(a.hold, a.sx, a.sy)) { k3 = "push"; a.role = "push"; host.pushMove(x, y, pins()) }
                host.redraw()
                return true
            }
        }
        return false
    }

    private fun k3Up(a: Finger) {
        when (a.role) {
            "wave" -> { tool = null; val msg = host.waveStroke(a.pts); if (msg.isNotEmpty()) show("V", msg, a.x, a.y) }
            "push" -> { host.pushEnd(); k3 = "" }
            "bend" -> { host.bendEnd(); k3 = "" }
            "twist3" -> { host.twistEnd(); k3 = "" }
            "shape" -> { host.shapeEnd(); k3 = ""; fingers.values.forEach { if (it !== a && it.role == "shape") it.role = "none" } }
            "pin1", "pin2" -> { if (k3 == "stretch") { host.stretchEnd(); k3 = "" }; stretchD0 = -1.0 }
        }
    }

    // ---- K5 (agent A): body commands (HTML tool modes copy / line / polar / measure, the 'arr' swipe, the cut swipe,
    // block 4's two / three finger taps). tool: "copy" (C), "mirror" (M then R), "polar" (A), "measure" (D) ----
    private class Tap(val x: Double, val y: Double) { var m = 0.0; var done = false }
    private val taps = LinkedHashMap<Int, Tap>()
    private var tapT0 = 0L
    private var tapMax = 0
    private var arrC0: DoubleArray? = null
    private var gestureMax = 0      // most fingers down at once in this gesture (Slice needs a single one)
    private var cam0: Any? = null   // the camera when the gesture began (Slice gives the orbit back)

    private fun k5TapDown(id: Int, x: Double, y: Double) {
        if (taps.isEmpty()) { tapT0 = host.now(); tapMax = 0 }
        taps[id] = Tap(x, y); tapMax = maxOf(tapMax, taps.size)
        if (fingers.isEmpty() && wr == null) { gestureMax = 0; cam0 = host.camSave() }
        gestureMax = maxOf(gestureMax, fingers.size + 1)
    }
    private fun k5TapMove(id: Int, x: Double, y: Double) { taps[id]?.let { it.m = maxOf(it.m, hypot(x - it.x, y - it.y)) } }
    /** All fingers of a quick still tap up: 2 = Undo, 3 = Redo (HTML: under 320 ms, each moved under 14 px, no letter). */
    private fun k5TapUp(id: Int, x: Double, y: Double) {
        val q = taps[id] ?: return
        q.done = true
        if (taps.values.all { it.done }) {
            val ok = host.now() - tapT0 < 320 && taps.values.all { it.m < 14 } && wr == null && k3 == ""
            val n = tapMax
            taps.clear()
            if (ok && (n == 2 || n == 3)) host.later(60) { show(if (n == 2) "↶" else "↷", if (n == 2) host.undoTap() else host.redoTap(), x, y) }
        }
    }

    /** A finger down for a K5 tool or the three-finger Array; true = taken. */
    private fun k5Down(id: Int, x: Double, y: Double, empty: Boolean, now: Long): Boolean {
        fun take(role: String): Boolean {
            fingers[id] = Finger(x, y, x, y, now, false, empty).also { it.role = role }
            if (!owns) { owns = true; host.takeOver() }
            return true
        }
        when (tool) {
            "copy" -> if (fingers.isEmpty() && !empty) { tool = null; return if (host.copyBegin(x, y)) take("copy") else false }
            "mirror" -> if (fingers.isEmpty()) { return if (host.lineBegin(x, y)) take("line") else false }
            "polar" -> {
                if (fingers.isEmpty() && host.polarCentre(x, y)) return take("pcenter")
                if (fingers.values.any { it.role == "pcenter" } && fingers.values.none { it.role == "psweep" }) return take("psweep")
            }
            "measure" -> if (fingers.isEmpty()) return take("mtap")
        }
        // HTML: a third finger in empty space while two are on empty space = Array (the three swipe together)
        if (empty && fingers.size == 2 && wr == null && k3 == "" && fingers.values.all { it.empty && it.role == "" && it.hold == null }) {
            take("arr")
            fingers.values.forEach { it.role = "arr" }
            arrC0 = doubleArrayOf(fingers.values.sumOf { it.x } / 3, fingers.values.sumOf { it.y } / 3)
            return true
        }
        return false
    }

    private fun k5Move(a: Finger, x: Double, y: Double): Boolean {
        when (a.role) {
            "copy" -> { host.copyMove(x, y); return true }
            "line" -> { host.lineMove(x, y); return true }
            "pcenter" -> return true
            "psweep" -> { host.polarSweep(x, y); return true }
            "mtap" -> { if (hypot(x - a.sx, y - a.sy) > 8) a.moved = true; return true }
            "arr" -> {
                val c0 = arrC0 ?: return true
                val all = fingers.values.filter { it.role == "arr" }
                host.arrayMove(all.sumOf { it.x } / all.size - c0[0], all.sumOf { it.y } / all.size - c0[1])
                return true
            }
        }
        return false
    }

    private fun k5Up(a: Finger) {
        when (a.role) {
            "copy" -> host.copyEnd()
            "line" -> { tool = null; val m = host.mirrorEnd(); if (m.isNotEmpty()) show("M", m, a.x, a.y) }
            "psweep" -> host.polarEnd()?.let { show("A", it, a.x, a.y) }
            "pcenter" -> { tool = null; host.polarStop(); fingers.values.forEach { if (it.role == "psweep") it.role = "none" } }
            "mtap" -> if (!a.moved) host.measureTap(a.x, a.y)?.let { m -> show("D", m, a.x, a.y); if (host.measureDone()) tool = null }
            "arr" -> {
                val moved = fingers.values.filter { it.role == "arr" }.any { hypot(it.x - it.sx, it.y - it.sy) >= 14 }
                fingers.values.forEach { if (it.role == "arr") it.role = "none" }
                arrC0 = null
                host.arrayEnd(moved)?.let { show("Array", it, a.x, a.y) }
            }
            "" -> if (a.empty && a.hold == null && gestureMax == 1 && wr == null && host.now() - a.t < 380 && hypot(a.x - a.sx, a.y - a.sy) > 90 && host.emptyAt(a.x, a.y)) {
                // HTML: a quick straight swipe from empty space across the body to empty space = Slice (the orbit it caused undone)
                val c = cam0
                host.slice(a.sx, a.sy, a.x, a.y)?.let { m -> host.camRestore(c); show("Slice", m, a.x, a.y) }
            }
        }
    }

    // ---- the keyboard (HTML keydown): the same letters typed; E then X within 1.5 s = Ex ----
    private var lastKey = ""
    private var lastKT = 0L
    /** A typed letter; returns false for keys that are not letters of Sky. */
    /** HTML run(k): every letter but I ends the armed tool (__ss.endTool: not Polar). Without it the Copy tool of an
     *  earlier C stayed armed through M V Move and took the next finger on a body: holding B to write X beside it made
     *  "Copy 46 · 0.0 mm out" (emulator ovl 46621235461, 46625573938), at any zoom. Only a tool still waiting for its
     *  gesture is ended (a used tool is null already; the sketch's results are not tools); the first letter of a
     *  two-letter command (M, W, P, Z) leaves it to the second (owner 2026-12-01, SkySequenceTest). */
    private fun endTool(k: String) { if (k !in KEEP_TOOL && tool != "polar") tool = null }

    fun key(c: Char, x: Double, y: Double): Boolean {
        var k = c.uppercaseChar().toString()
        val now = host.now()
        if (k == "X" && lastKey == "E" && now - lastKT < 1500) k = "Ex"
        lastKey = k; lastKT = now
        if (k !in SkyLetters.NAMES) return false
        endTool(k)
        show(k, host.command(k), x, y)
        return true
    }

    companion object {
        /** Letters that do not end the armed tool: I (HTML), the first letters of two-letter commands. */
        private val KEEP_TOOL = setOf("I", "M", "W", "P", "Z")
        const val ANCHOR_MS = 250L   // HANDOFF 4: anchor hold before writing
        const val READ_MS = 1000L    // read the letter 1 s after the last stroke
        const val READY_MS = 270L
        const val MOVE_PX = 12.0     // the anchor finger counts as moved past 12 px (HTML pointermove)
        const val HOLD_MOVE_PX = 24.0  // a finger on the body: past 24 px it pushes (HTML 'mid' -> 'push')
        const val FLASH_MS = 1100L
        const val TAP_PX = 8.0         // K7 (agent D), HANDOFF 4: tap vs drag
        const val QUICK_TAP_MS = 260L  // a quick tap (HTML pointerup: under 260 ms, under 14 px)
        const val DX_READ_MS = 900L    // HTML Dx: read 0.9 s after the last stroke
        // K4 (HTML): a quick tap = under 260 ms and 14 px; the second tap within 350 ms and 50 px
        const val LOCK_MS = 900L  // HANDOFF 4: lock hold
        const val QUICK_MS = 260L
        const val QUICK_PX = 14.0
        const val DOUBLE_TAP_MS = 350L
        const val DOUBLE_TAP_PX = 50.0
    }
}

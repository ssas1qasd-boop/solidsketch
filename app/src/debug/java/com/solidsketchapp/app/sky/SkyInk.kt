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
        // ---- K3 (agent A): the other deformers (SkyShapeTool); a hold is what holdAt gave ----
        /** The hold's place on the axis (0 bottom .. 1 top). */
        fun holdS(hold: Any): Double = 0.0
        /** 0 = the middle, 1 = the bottom end zone, 2 = the top end zone (HTML isTop / isBot, with the grab rule). */
        fun endZone(hold: Any, x: Double, y: Double, held: Any?): Int = 0
        /** The body's axis point at s on screen (the neck's two fingers must be on both sides of it). */
        fun axisScreen(hold: Any, s: Double): DoubleArray? = null
        /** The point is on the body's top face (a finger moving there with a finger held = Twist; else Bend). */
        fun onTopFace(x: Double, y: Double): Boolean = false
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
    }

    class Finger(var x: Double, var y: Double, val sx: Double, val sy: Double, val t: Long, var moved: Boolean, val empty: Boolean,
                 /** K2: the body place this finger holds (HTML ptr type 'mid'); [twist]: this finger draws the Twist circles. */
                 val hold: Any? = null, val twist: Boolean = false) {
        /** K3: what this finger does: "" (holds the body, HTML 'mid'), "pin1" / "pin2" (bottom / top end), "topPend",
         *  "push", "bend", "shape", "twist3" (a Twist begun on the top face), "hold" (the held finger of a Bend / Taper),
         *  "wave", "none". */
        var role = ""
        val pts = mutableListOf<DoubleArray>()
    }
    class Writer(val anchor: Int, val ax: Double, val ay: Double) {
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
            host.cancel(w.idle); w.writer.add(id); w.cur = mutableListOf(doubleArrayOf(x, y)); w.spin = host.spinBox()?.let { SpinStroke(it) }; host.redraw(); return true
        }
        val a = anchor()
        if (a != null) {
            wr = Writer(a.first, a.second.x, a.second.y).also { it.writer.add(id); it.cur = mutableListOf(doubleArrayOf(x, y)); it.spin = host.spinBox()?.let { b -> SpinStroke(b) } }
            if (!owns) { owns = true; host.takeOver() }
            host.redraw(); return true
        }
        // K2 (HTML box pointerdown): a finger held on the body + a second finger in empty space = Twist
        val held = fingers.values.firstOrNull { it.hold != null && !it.moved && it.role == "" }
        val empty = host.emptyAt(x, y)
        // K3: the Wave tool (after V): one finger draws the zigzag
        if (tool == "wave" && fingers.isEmpty()) {
            fingers[id] = Finger(x, y, x, y, now, false, empty).also { it.role = "wave"; it.pts.add(doubleArrayOf(x, y)) }
            if (!owns) { owns = true; host.takeOver() }
            return true
        }
        if (held != null && empty && fingers.values.none { it.twist } && host.twistBegin(held.hold!!, x, y)) {
            fingers[id] = Finger(x, y, x, y, now, false, true, twist = true)
            if (!owns) { owns = true; host.takeOver() }
            return true
        }
        val hold = if (empty) null else host.holdAt(x, y)
        fingers[id] = Finger(x, y, x, y, now, false, empty, hold)
        if (hold != null) k3Down(id, x, y, hold)
        if (hold != null) { if (!owns) { owns = true; host.takeOver() }; return true }  // a body under the finger is Sky's
        host.cancel(ready); ready = host.later(READY_MS) { host.redraw() }  // the anchor ring shows up
        return owns
    }

    fun move(id: Int, x: Double, y: Double): Boolean {
        val w = wr
        if (w != null && id in w.writer) {
            w.cur?.let { it.add(doubleArrayOf(x, y)); host.redraw() }
            w.spin?.move(x, y)?.takeIf { it != 0.0 }?.let { d -> if (!w.spun) w.spun = host.spinBegin(); if (w.spun) host.spinBy(d) }  // K3: Spin
            return true
        }
        fingers[id]?.let { a ->
            a.x = x; a.y = y
            if (a.twist) { host.twistMove(x, y); return true }
            if (k3Move(a, x, y)) return true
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
        fingers[id]?.let { k3Up(it) }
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
        if (w.spun) { w.spun = false; host.spinEnd(); w.strokes.clear(); host.redraw(); return }  // K3: the strokes turned the body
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
                        if (host.onTopFace(a.sx, a.sy) && host.twistBegin(held, a.sx, a.sy)) { k3 = "twist3"; a.role = "twist3"; host.twistMove(x, y) }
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
    }
}

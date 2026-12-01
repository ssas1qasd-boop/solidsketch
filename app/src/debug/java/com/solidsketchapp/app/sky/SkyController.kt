package com.solidsketchapp.app.sky

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
        /** The pinch zoom about the screen centre: the camera distance times [k] (tests). */
        fun zoom(k: Double) {}
        /** The pinch pan: the view moved [dx], [dy] dp, held at the world point [at] (tests). */
        fun pan(dx: Double, dy: Double, at: DoubleArray) {}
        fun undo(): String
        fun fit(): String
        fun topView(): String
        /** K2: what the Sky tools on bodies need (pick, project, history, show, busy pill). */
        val twistHost: SkyTwistTool.Host
        /** The emulator's K2 checks (SkyTests). */
        val testsHost: SkyTests.Host
        /** K7 / K8 (agent D): what the body tools need (Move, contact, Delete, Lock, Group, cut, hinge, bridge, path, section). */
        val bodyHost: SkyBodyTools.Host? get() = null
        // ---- K6 (agent C): the sketch commands' bodies, files and history (null: no sketch) ----
        val sketchHost: SkySketchTool.Host? get() = null
    }

    var on by mutableStateOf(false)
        private set
    private var tick by mutableStateOf(0)
    private var help by mutableStateOf<String?>(null)
    private var live by mutableStateOf<String?>(null)
    /** Owner 2026-12-01: the real build (versionName) and the core, not a fixed K3. */
    private val version by lazy { "${com.solidsketchapp.app.BuildConfig.VERSION_NAME} · ${SsSky.version()}" }
    /** True while Sky hands a synthetic event to the Editor (it must not come back to Sky). */
    var passing = false
        private set

    fun view() = host.view
    fun zoomBy(k: Double) = host.zoom(k)
    /** The pinch pan by [dx], [dy] dp, held at the world point [at] (tests). */
    fun panBy(dx: Double, dy: Double, at: DoubleArray) = host.pan(dx, dy, at)
    fun viewW() = host.view.width / host.density()
    fun viewH() = host.view.height / host.density()
    private val tests by lazy { SkyTests(this, host.testsHost) }
    private val k3tests by lazy { SkyK3Tests(this, host.testsHost) }  // K3 (agent A)
    private val k4Tests by lazy { SkyK4Tests(this, host.testsHost) }  // K4 (agent B)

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
        override fun reset() = body.reset()  // K5
        override fun stl() = sketch?.stl() ?: "STL comes in K6"
        override fun wave(): String { ink.tool = "wave"; return "Wave · draw a zigzag" }  // K3
        // K5 (agent A)
        override fun copy(): String { ink.tool = "copy"; body.copyArm = true; return "Copy · touch the body and drag a copy out of it" }
        override fun mirror(): String { ink.tool = "mirror"; body.mirrorArm = true; return "Mirror · drag a line on the ground" }
        override fun polar(): String { ink.tool = "polar"; body.polarArm = true; return "Polar array · hold the centre on the ground, sweep round it" }
        override fun measure(): String { ink.tool = "measure"; body.measureArm = true; body.meas.clear(); return "Measure · tap two points" }
        override fun k6(k: String) = sketch?.command(k)  // K6
        override fun move() = bodies?.armMove() ?: "Move comes in K7"  // K7 (agent D)
        override fun hole() = slicer.hole()      // K4
        override fun emboss() = slicer.emboss()  // K4
    })

    /** K6 (agent C): the Sky sketch (R, O, 4, 6, PL, L, Ex, Revolve, Helical, C, M-L, W-L, Y; S, G, P, N, B). */
    val sketch: SkySketchTool? by lazy { host.sketchHost?.let { sh -> SkySketchTool(object : SkySketchTool.Host by sh {
        override fun live(text: String?) { live = text }
        override fun busy(text: String?) { live = text }
        override fun flash(k: String, msg: String) = ink.show(k, msg, cx(), host.view.height * 0.62 / host.density())
    }) } }

    val ink: SkyInk = SkyInk(object : SkyInk.Host {
        override fun emptyAt(x: Double, y: Double) = host.emptyAt(x, y) && sketch?.onAxis(x, y) != true  // K6: the axis is not empty space
        override fun later(ms: Long, r: () -> Unit): Any = Runnable(r).also { host.view.postDelayed(it, ms) }
        override fun cancel(handle: Any?) { (handle as? Runnable)?.let { host.view.removeCallbacks(it) } }
        override fun now() = SystemClock.uptimeMillis()
        override fun takeOver() { passing = true; try { host.cancelEditorTouch() } finally { passing = false } }
        override fun redraw() { tick++ }
        override fun command(k: String) = slicer.letter(k).let { cmd.run(k) }  // K4: a letter ends the Emboss tool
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
        // ---- K3 (agent A): the other deformers ----
        private fun h(o: Any) = o as SkyTwistTool.Hold
        override fun holdS(hold: Any) = h(hold).s
        override fun endZone(hold: Any, x: Double, y: Double, held: Any?) = shape.endZone(h(hold), x, y, held as SkyTwistTool.Hold?)
        override fun axisScreen(hold: Any, s: Double) = shape.axisScreen(h(hold).body, s)
        override fun onTopFace(x: Double, y: Double) = (twist.holdAt(x, y)?.s ?: 0.0) > 0.99
        override fun bodyHalfPx(hold: Any) = shape.bodyPx(h(hold).body) / 2
        override fun pushBegin(hold: Any, sx: Double, sy: Double) = shape.pushBegin(h(hold), sx, sy)
        override fun pushMove(x: Double, y: Double, pins: Int) = shape.pushMove(x, y, pins)
        override fun pushEnd() = shape.pushEnd()
        override fun bendBegin(hold: Any, sx: Double, sy: Double) = shape.bendBegin(h(hold), sx, sy)
        override fun bendMove(x: Double, y: Double) = shape.bendMove(x, y)
        override fun bendHold(s: Double) = shape.bendHold(s)
        override fun bendEnd() = shape.bendEnd()
        override fun shapeBegin(kind: Int, hold: Any, d0: Double, t: Double) = shape.shapeBegin(kind, h(hold), d0, t)
        override fun shapeMove(d: Double) = shape.shapeMove(d)
        override fun shapeHold(s: Double) = shape.shapeHold(s)
        override fun shapeEnd() = shape.shapeEnd()
        override fun stretchBegin(hold: Any, d0: Double) = shape.stretchBegin(h(hold), d0)
        override fun stretchMove(d: Double) = shape.stretchMove(d)
        override fun stretchEnd() = shape.stretchEnd()
        override fun spinBox() = shape.screenBox()
        override fun spinBegin() = shape.spinBegin()
        override fun spinBy(d: Double) = shape.spinBy(d)
        override fun spinEnd() = shape.spinEnd()
        override fun waveStroke(pts: List<DoubleArray>) = shape.wave(pts)
        // ---- K5 (agent A): body commands ----
        override fun copyBegin(x: Double, y: Double) = body.copyBegin(x, y)
        override fun copyMove(x: Double, y: Double) = body.copyMove(x, y)
        override fun copyEnd() = body.copyEnd()
        override fun lineBegin(x: Double, y: Double) = body.lineBegin(x, y)
        override fun lineMove(x: Double, y: Double) = body.lineMove(x, y)
        override fun mirrorEnd() = body.mirrorEnd()
        override fun polarCentre(x: Double, y: Double) = body.polarCentre(x, y)
        override fun polarSweep(x: Double, y: Double) = body.polarSweep(x, y)
        override fun polarEnd() = body.polarEnd()
        override fun polarStop() = body.polarStop()
        override fun measureTap(x: Double, y: Double) = body.measureTap(x, y)
        override fun measureDone() = !body.measureArm
        override fun arrayMove(dx: Double, dy: Double) = body.arrayMove(dx, dy)
        override fun arrayEnd(moved: Boolean) = if (moved) body.arrayEnd() else { body.arrayClear(); null }
        override fun undoTap() = host.twistHost.undo()
        override fun redoTap() = host.twistHost.redo()
        override fun camSave() = host.twistHost.camSave()
        override fun camRestore(s: Any?) = host.twistHost.camRestore(s)
        override fun slice(sx: Double, sy: Double, x: Double, y: Double): String? = body.sliceAt(sx, sy, x, y)?.let { (b, t) -> body.slice(b, t) }
        // ---- K6 (agent C) ----
        override fun sketchDown(id: Int, x: Double, y: Double) = sketch?.down(id, x, y) == true
        override fun sketchHolds() = sketch?.sketch?.tiltHold() == true
        override fun sketchFaces() = sketch?.sketch?.let { it.active && it.loft != 0.0 && it.hasRect && it.extra.isNotEmpty() } == true
        override fun faceSelect(x: Double, y: Double) = sketch?.sketch?.faceSelect(x, y) == true
        override fun sketchFirst(x: Double, y: Double) = sketch?.sketch?.wantsFirst(x, y) == true
        override fun sketchMove(id: Int, x: Double, y: Double) { sketch?.move(id, x, y) }
        override fun sketchUp(id: Int, x: Double, y: Double) { sketch?.up(id, x, y) }
        override fun sketchCancel(id: Int) { sketch?.cancel(id) }
        // K4 (agent B): Round / Shell (double tap then drag), Hole (Q) and Emboss (I) fingers
        override fun effectBegin(x: Double, y: Double) = slicer.begin(x, y)
        override fun toolDown(x: Double, y: Double) = slicer.toolDown(x, y)
        override fun effectMove(x: Double, y: Double) = slicer.move(x, y)
        override fun effectEnd() = slicer.end()
        override fun effectCancel() = slicer.cancel()
        override fun lockAt(x: Double, y: Double) = bodies?.lockAt(x, y) ?: false
    })

    /** K5 (agent A): the body commands. */
    val body: SkyBodyTool by lazy { SkyBodyTool(object : SkyTwistTool.Host by host.twistHost {
        override fun live(text: String?) { live = text }
        override fun busy(text: String?) { live = text }
        override fun flash(k: String, msg: String) = ink.show(k, msg, cx(), host.view.height * 0.62 / host.density())
    }, shape) }

    /** K3 (agent A): the other deformers on the Sky layer (same Host as Twist). */
    val shape: SkyShapeTool by lazy { SkyShapeTool(object : SkyTwistTool.Host by host.twistHost {
        override fun live(text: String?) { live = text }
        override fun busy(text: String?) { live = text }
        override fun flash(k: String, msg: String) = ink.show(k, msg, cx(), host.view.height * 0.62 / host.density())
    }, twist) }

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

    /** K4 (agent B): Round, Shell, Hole, Emboss on the Sky layer (the same host as Twist). */
    val slicer: SkySlicerTool by lazy {
        SkyPick.onRefused = { msg -> host.view.post { ink.show("!", msg, cx(), host.view.height * 0.62 / host.density()) } }
        SkySlicerTool(twist.hostForK4(), twist)
    }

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
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> ink.up(e.getPointerId(i), e.getX(i) / d, e.getY(i) / d)
            MotionEvent.ACTION_CANCEL -> { var k = false; for (j in 0 until e.pointerCount) k = ink.up(e.getPointerId(j)) || k; k }
            else -> false
        }
    }

    /** A typed letter while Sky is on (HTML keydown); true = used. */
    fun key(event: KeyEvent): Boolean {
        val c = event.unicodeChar.toChar()
        return on && !event.isCtrlPressed && !event.isAltPressed && c.isLetterOrDigit() && ink.key(c, cx(), cy())
    }

    /** Overlay markers (owner 2026-12-01, SKY-OVERLAYS.md A, B, C; HTML draw loop 'if(sky&&!showPlan)' and 'holds'):
     *  A dashed rings at both ends of a body (arc r 13, dash [4,4], 1.5 px, rgba(255,255,255,.45)); B an end a finger pins
     *  (#e5484d, r 13, white 2.5 px); C a held finger's body point on the axis (#3b82f6, r 13, white 2.5 px). Not while the
     *  sketch is on (its own scene). */
    private fun endMarks(): List<SkyMarks.Mark> {
        if (sketch?.sketch?.active == true) return emptyList()
        val out = ArrayList<SkyMarks.Mark>()
        val held = ink.fingers.values.filter { it.hold != null && !it.moved && it.role in setOf("", "hold", "pin1", "pin2", "none") }
        val bodies = host.twistHost.bodies().filter { !it.hidden }.takeLast(12)
        for (b in bodies) {
            val e = arrayOf(shape.axisScreen(b, 0.0) ?: continue, shape.axisScreen(b, 1.0) ?: continue)
            if (Math.hypot(e[1][0] - e[0][0], e[1][1] - e[0][1]) < 30) continue  // too small on screen to grab an end
            for (k in 0..1) {
                val pinned = held.any { f -> (f.hold as? SkyTwistTool.Hold)?.let { it.body.id == b.id && kotlin.math.abs(it.s - k) < 0.2 } == true }
                out.add(if (pinned) SkyMarks.Circle(e[k][0], e[k][1], 13.0, SkyMarks.RED, SkyMarks.WHITE, 2.5)
                        else SkyMarks.Circle(e[k][0], e[k][1], 13.0, stroke = SkyMarks.WHITE_45, w = 1.5, dash = SkyMarks.D4))
            }
        }
        for (f in held) { val h = f.hold as? SkyTwistTool.Hold ?: continue
            if (kotlin.math.abs(h.s) < 0.2 || kotlin.math.abs(h.s - 1) < 0.2) continue  // an end: drawn as B
            shape.axisScreen(h.body, h.s)?.let { out.add(SkyMarks.hold(it[0], it[1])) } }
        toolMarks(out, held)
        this.bodies?.let { out.addAll(it.standingMarks()) }
        return out
    }

    /** The box scene's live overlays the tools do not draw themselves (HTML draw loop, line numbers of
     *  reference/sky/solidsketch-sky.html in brackets). */
    private fun toolMarks(out: ArrayList<SkyMarks.Mark>, held: List<SkyInk.Finger>) {
        val O = SkyMarks.ORANGE
        // 3 [295] a held body and nothing running: dashed r 70 ring [4,6] .6 round the top end, the two hints bold 14 px
        val h0 = held.firstOrNull { (it.hold as? SkyTwistTool.Hold) != null && it.role in setOf("", "hold") }?.hold as? SkyTwistTool.Hold
        if (h0 != null && !twist.running && !shape.running && ink.wr == null && ink.fingers.size == 1)
            shape.axisScreen(h0.body, 1.0)?.let { c ->
                out.add(SkyMarks.Circle(c[0], c[1], 70.0, stroke = SkyMarks.ORANGE_60, w = 2.0, dash = SkyMarks.D46))
                out.add(SkyMarks.Text("Circles on empty space = Twist", c[0], c[1] - 82, O, 14.0, align = 1))
                out.add(SkyMarks.Text("Grab the end and drag = Bend", c[0], c[1] - 62, O, 14.0, align = 1))
            }
        // 2 [1363-1369] Spin: dashed [6,8] rgba(255,180,84,.85) round the body's box centre through the finger, the
        // finger's dot r 14, this turn's angle bold 22 px and 'Total N°' bold 13 px (#e8eaed), both outlined
        ink.wr?.takeIf { it.spun }?.let { w -> val sp = w.spin ?: return@let; val f = w.cur?.lastOrNull() ?: return@let
            val B = sp.box; val r = Math.hypot(f[0] - B[0], f[1] - B[1]); val ty = maxOf(24.0, B[1] - r - 14)
            val deg = Math.round(sp.acc * 180 / Math.PI); val tot = Math.round(((shape.spinTotal * 180 / Math.PI) % 360 + 360) % 360)
            out.add(SkyMarks.Circle(B[0], B[1], r, stroke = 0xD9FFB454L, w = 2.0, dash = floatArrayOf(6f, 8f)))
            out.add(SkyMarks.Circle(f[0], f[1], 14.0, SkyMarks.ORANGE_35, O, 2.0))
            out.add(SkyMarks.Text((if (deg > 0) "+" else "") + "$deg°", B[0], ty, O, 22.0, align = 1, outline = true))
            out.add(SkyMarks.Text("Total $tot°", B[0], ty + 18, 0xFFE8EAEDL, 13.0, align = 1, outline = true))
        }
        // 5 / 7 [305-308] Neck / Taper: the line between the two fingers, their dots, '×k' bold 16 px
        val sf = ink.fingers.values.filter { it.role == "shape" }
        if (sf.size == 2) shape.liveK?.let { k -> val a = sf[0]; val b = sf[1]
            out.add(SkyMarks.Poly(listOf(doubleArrayOf(a.x, a.y), doubleArrayOf(b.x, b.y)), O, 2.0))
            for (q in sf) out.add(SkyMarks.Circle(q.x, q.y, 16.0, SkyMarks.ORANGE_35, O, 2.0))
            out.add(SkyMarks.Text("×${"%.2f".format(java.util.Locale.US, k)}", (a.x + b.x) / 2 + 10, minOf(a.y, b.y) - 22, O))
        }
        // 8 / 9 [314-315] Round / Shell: the finger's dot, the label at the finger + (22, -22); 12 [352] Hole: the label
        // at the top end + (16, -16)
        slicer.htmlLabel?.let { lab ->
            if (slicer.htmlKind == SkyOp.HOLE) slicer.htmlBody?.let { b -> shape.axisScreen(b, 1.0)?.let { p -> out.add(SkyMarks.Text(lab, p[0] + 16, p[1] - 16, O)) } }
            else ink.fingers.values.firstOrNull { it.effect }?.let { q ->
                out.add(SkyMarks.Circle(q.x, q.y, 16.0, SkyMarks.ORANGE_35, O, 2.0)); out.add(SkyMarks.Text(lab, q.x + 22, q.y - 22, O)) }
        }
        // 10 [316-317] Array: the fingers' dots (no stroke), 'Array ×n' at the first + (22, -24)
        val af = ink.fingers.values.filter { it.role == "arr" }
        if (af.isNotEmpty()) { for (q in af) out.add(SkyMarks.Circle(q.x, q.y, 16.0, SkyMarks.ORANGE_35))
            out.add(SkyMarks.Text("Array ×${body.arrayN ?: 1}", af[0].x + 22, af[0].y - 24, O)) }
        // 11 [347-348] Polar: the centre's blue dot r 9 (white 2 px); '×n  deg°' at + (14, -14) while sweeping
        body.polarCentreNow?.let { c -> host.twistHost.project(doubleArrayOf(c[0], c[1], 0.0))?.let { p ->
            out.add(SkyMarks.Circle(p[0], p[1], 9.0, SkyMarks.BLUE, SkyMarks.WHITE, 2.0))
            body.polarNow?.let { q -> out.add(SkyMarks.Text("×${q[0].toInt()}  ${Math.round(kotlin.math.abs(q[1] * (q[0] - 1)) * 180 / Math.PI)}°", p[0] + 14, p[1] - 14, O)) } } }
        // 13 [349-351] Measure: cyan dots r 6, dashed [6,5] 2.5 px line, 'X.X mm' outlined at the middle + (10, -10)
        val mp = body.meas.mapNotNull { host.twistHost.project(it) }
        for (p in mp) out.add(SkyMarks.Circle(p[0], p[1], 6.0, 0xFF22D3EEL))
        if (mp.size == 2) { val m = body.meas
            out.add(SkyMarks.Poly(mp, 0xFF22D3EEL, 2.5, SkyMarks.D65))
            val d = Math.sqrt((0..2).sumOf { (m[1][it] - m[0][it]) * (m[1][it] - m[0][it]) })
            out.add(SkyMarks.Text("${"%.1f".format(java.util.Locale.US, d)} mm", (mp[0][0] + mp[1][0]) / 2 + 10, (mp[0][1] + mp[1][1]) / 2 - 10, 0xFF22D3EEL, outline = true)) }
        // 23 [277] Plan 2D (T, looking straight down): 'Plan 2D · top view · W × L' bold 14 px #e8eaed at (12, H - 16)
        if (host.twistHost.viewDir()[2] < -0.98) shape.target()?.let { b -> val bb = b.bounds
            out.add(SkyMarks.Text("Plan 2D · top view · ${"%.2f".format(java.util.Locale.US, bb[3] - bb[0])} × ${"%.2f".format(java.util.Locale.US, bb[4] - bb[1])}", 12.0, -16.0, 0xFFE8EAEDL, 14.0)) }
        // 21 [346] a live Mirror: its plane stays, dashed [8,6] (fill rgba(168,85,247,.12)), half-length 0.9 x the body's size
        for (b in host.twistHost.bodies()) { if (b.hidden) continue; val o = b.sky.firstOrNull { it.type == SkyOp.MIRROR } ?: continue
            val bb = b.bounds; val sz = maxOf(bb[3] - bb[0], bb[4] - bb[1], bb[5] - bb[2])
            val e = sz * 0.9; val hh = maxOf((bb[5] - bb[2]) * 1.15, 1.0); val dx = -o.axis[4]; val dy = o.axis[3]
            val c = doubleArrayOf(o.axis[0], o.axis[1])
            val Q = listOf(doubleArrayOf(c[0] - dx * e, c[1] - dy * e, 0.0), doubleArrayOf(c[0] + dx * e, c[1] + dy * e, 0.0),
                doubleArrayOf(c[0] + dx * e, c[1] + dy * e, hh), doubleArrayOf(c[0] - dx * e, c[1] - dy * e, hh)).mapNotNull { host.twistHost.project(it) }
            if (Q.size == 4) out.add(SkyMarks.Poly(Q, 0xE6A855F7L, 2.0, SkyMarks.D86, fill = 0x1FA855F7L, closed = true)) }
        // 21 [321-323] Mirror: the plane standing on the line being drawn (fill rgba(168,85,247,.22), 2 px rgba(...,.9))
        body.lineNow()?.let { l -> val hh = shape.target()?.let { b -> b.bounds[5] - b.bounds[2] }?.let { maxOf(it * 1.15, 1.0) } ?: 10.0
            val Q = listOf(doubleArrayOf(l[0], l[1], 0.0), doubleArrayOf(l[2], l[3], 0.0), doubleArrayOf(l[2], l[3], hh), doubleArrayOf(l[0], l[1], hh)).mapNotNull { host.twistHost.project(it) }
            if (Q.size == 4) out.add(SkyMarks.Poly(Q, 0xE6A855F7L, 2.0, fill = 0x38A855F7L, closed = true)) }
    }

    /** What is drawn while Sky is on, over the Editor's own 3D view. */
    @Composable
    fun Overlay(frame: Int) {  // [frame]: the Editor's change counter, so the triad follows every camera move
        @Suppress("UNUSED_VARIABLE") val f = frame
        sketch?.let { SkySketchLayer(it, frame) { p -> host.twistHost.project(p) } }  // K6
        SkyOverlay(host.axes(), version, ink, tick, help, live, { turn(false) }, SkyMarks.main, endMarks())
    }

    /** K5 (agent A): the Measure points and line, and the Mirror line while it is dragged (on the ground). */
    @Composable
    private fun K5Marks(t: Int, l: String?) {
        @Suppress("UNUSED_VARIABLE") val k = t to l
        val d = host.density().toFloat()
        val pts = body.meas.mapNotNull { host.twistHost.project(it) }
        val line = body.lineNow()?.let { q -> listOfNotNull(host.twistHost.project(doubleArrayOf(q[0], q[1], 0.0)), host.twistHost.project(doubleArrayOf(q[2], q[3], 0.0))) }
        if (pts.isEmpty() && line.isNullOrEmpty()) return
        Canvas(Modifier.fillMaxSize()) {
            val c = Color(0xFFFFB454)
            for (p in pts) drawCircle(c, 6 * d, Offset(p[0].toFloat() * d, p[1].toFloat() * d))
            if (pts.size == 2) drawLine(c, Offset(pts[0][0].toFloat() * d, pts[0][1].toFloat() * d), Offset(pts[1][0].toFloat() * d, pts[1][1].toFloat() * d), 3 * d)
            if (line != null && line.size == 2) drawLine(Color(0xFF5C9EED), Offset(line[0][0].toFloat() * d, line[0][1].toFloat() * d), Offset(line[1][0].toFloat() * d, line[1][1].toFloat() * d), 3 * d)
        }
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
            "twist" -> (args.getOrNull(3)?.replace('_', ' ')?.let { n -> host.twistHost.bodies().firstOrNull { it.name == n && !it.hidden } } ?: host.twistHost.bodies().lastOrNull { !it.hidden })?.let { b -> tests.twistGesture(b, args[1].toDouble(), filesDir, done, args.getOrNull(2)?.toLongOrNull() ?: 300, args.getOrNull(4) == "top") } ?: done(false, "no body")  // bug 3: [3] = a body name (_ = space)
            "twistfail" -> { twist.failOver = args.getOrNull(1)?.toDoubleOrNull()?.let { it * Math.PI / 180 } ?: Double.MAX_VALUE; done(true, "a final Twist over ${args.getOrNull(1) ?: "any"}° fails") }  // bug 3: the failure path
            "label" -> done(version.contains(com.solidsketchapp.app.BuildConfig.VERSION_NAME), "label \"$version\" · versionName ${com.solidsketchapp.app.BuildConfig.VERSION_NAME}")  // owner 2026-12-01: the real build on screen
            "hold" -> host.twistHost.bodies().lastOrNull { !it.hidden }?.let { b -> tests.holdGesture(b, args[1].toDouble(), args[2].toLong(), filesDir, done) } ?: done(false, "no body")  // overlays: a held finger
            "state" -> (args.getOrNull(1)?.replace('_', ' ')?.let { n -> host.twistHost.bodies().firstOrNull { it.name == n } } ?: host.twistHost.bodies().lastOrNull())?.let { b -> done(tests.drawsShown(b) && (args.getOrNull(2) != "twisted" || b.sky.isNotEmpty()), "${b.name}: ${tests.signature(b)}") } ?: done(false, "no body")
            "axis" -> done(true, twist.nextAxis())
            "redo" -> done(host.testsHost.redo(), "redo")
            "stress" -> tests.stress(filesDir, done)
            // K7 / K8 (agent D): the body tools played with real fingers (SkyDTests)
            "d" -> host.bodyHost?.let { SkyDTests(this, it, host.testsHost).run(args.drop(1), filesDir, done) } ?: done(false, "no body tools")
            "k3" -> k3tests.run(args[1], filesDir, done)  // K3 (agent A): a video's deformer gesture with real fingers
            "k6" -> sketch?.let { SkyK6Tests(this, it, host.testsHost).run(args.drop(1), filesDir, done) } ?: done(false, "no sketch host")  // K6
            "k4" -> k4Tests.run(args.drop(1), filesDir, done)  // K4 (agent B): sky k4 round|shell|hole|emboss|pick|...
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

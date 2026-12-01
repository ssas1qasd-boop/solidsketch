package com.solidsketchapp.app.sky

import kotlin.math.PI

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * M10 K6 (agent C): the Sky sketch scene of the prototype (reference/sky/solidsketch-sky.html block 3: setRect, setProf,
 * ngon, circPts, crossAx, eff, centre, hitAxis, startSpin, finishStroke and the pointer handlers rdraw / cdraw / ptap /
 * stroke / pin / spin / ext / loft / mvprof), ported without Android so the JVM test replays the prototype's own pointer
 * sequences. The prototype's ground plane (y = 0, y up) is native Z = 0: proto (x, y, z) -> native (x, -z, y); the
 * sketch scene's unit is 1 mm (its labels and its STL export say mm). A point on the ground is [x, y] (native mm).
 *
 * What it makes ([solid]) becomes a normal SolidSketch body in [SkySketchTool] (sscore extrude / revolve / sweep / loft);
 * this class only holds the profiles, the axis and the gesture numbers.
 */
class SkySketch(private val cam: Cam) {
    /** The view as the sketch needs it. Screen points are the view's dp (= the prototype's CSS px). */
    interface Cam {
        /** The ground point (native x, y on Z = 0) under the screen point, or null (HTML ground). */
        fun ground(x: Double, y: Double): DoubleArray?
        /** A world point (native, 3) on the screen [x, y, depth], or null behind the camera (HTML proj). */
        fun project(p: DoubleArray): DoubleArray?
        /** The camera's view direction (unit, native). */
        fun viewDir(): DoubleArray
        /** The view's size in dp. */
        fun size(): DoubleArray
        fun now(): Long
        /** The ray under the screen point: origin, direction (native, 6 numbers), or null (HTML rayOf). */
        fun ray(x: Double, y: Double): DoubleArray? = null
        /** L4: the flat face of a body under the point: outward normal (3), centre (3), its outline (x, y, z each,
         *  counter-clockwise seen from outside); null if none. */
        fun faceAt(x: Double, y: Double): DoubleArray? = null
    }

    /** A closed profile: points and centre on its level [z] (mm above the ground; v3 Move a sketch lifts it). */
    class Prof(var p: List<DoubleArray>, var c: DoubleArray, var z: Double = 0.0,
               /** L4 / C / D: a profile in its own plane (origin, u, v, n: 12 numbers; p in u, v); null = level at [z]. */
               var frame: DoubleArray? = null,
               /** L4: the outline of a body's face (the loft leaves it along [frame]'s normal). */
               var face: Boolean = false) {
        fun copy() = Prof(p.map { it.copyOf() }, c.copyOf(), z, frame?.copyOf(), face)
    }
    /** A profile point in the world (native). */
    fun p3(pr: Prof, q: DoubleArray): DoubleArray = pr.frame?.let { f -> DoubleArray(3) { f[it] + f[3 + it] * q[0] + f[6 + it] * q[1] } } ?: doubleArrayOf(q[0], q[1], pr.z)
    class Axis(val a: DoubleArray, val d: DoubleArray, val len: Double, var cross: Boolean, var pinS: Double = 0.0)
    enum class Mode { NONE, RECT, CIRCLE, POLY, LINE, MIRROR, PATH, EXT, LOFT, COPY }
    /** What the sketch makes now (HTML build's order: sweep, loft, extrude, revolve). */
    /** D / E as built: [face] the top resampled (48), [base] the circle on the face, [end] at the neck's height (Y,
     *  [isNeck]) or the extrusion's end (Ex, [e] below 0 = a hole). */
    class NeckSolid(val face: List<DoubleArray>, val base: List<DoubleArray>, val end: List<DoubleArray>, val isNeck: Boolean, val e: Double,
                    /** the bottom resampled like [face] (the neck is one straight loft bottom -> face -> circle) */ val bottom: List<DoubleArray> = emptyList())

    sealed class Solid {
        class Prism(val profs: List<Prof>, val h: Double) : Solid()
        class Revolve(val profs: List<Prof>, val axis: Axis, val angle: Double, val hgt: Double) : Solid()
        class Sweep(val prof: Prof, val path: List<DoubleArray>, val rw: Double, val rh: Double) : Solid()
        /** [topPts]: C, the top tilted round its hinge (native points), or null (flat at [h]). */
        class Loft(val bottom: Prof, val top: Prof, val h: Double, val topPts: List<DoubleArray>? = null, val neck: NeckSolid? = null,
                   /** F: the bottom's corners when its face moved (native), or null (the profile at 0). */ val bottomPts: List<DoubleArray>? = null) : Solid()
        /** v3 Y with sections at different levels: through all of them, in level order (owner: Smooth by default). */
        class LoftM(val secs: List<Prof>, val smooth: Boolean, val rail: List<DoubleArray>? = null,
                    /** L4: the end directions (a face's normal, outward from the loft's start), and their weights. */
                    val tangent0: DoubleArray? = null, val w0: Double = 1.0, val tangent1: DoubleArray? = null, val w1: Double = 1.0) : Solid()
    }

    // ---- state (HTML: PROF, PC, RW, RH, ptype, plabel, hasRect, extra, opens, axis, alpha, hgt, ext, loft, sweep) ----
    var prof: List<DoubleArray> = emptyList(); private set
    var pc = doubleArrayOf(0.0, 0.0); private set
    /** The main profile's level (mm). */
    var pz = 0.0; private set
    /** v3 Move a sketch (M then V): the next drag on a profile moves it. */
    var skMove = false; private set
    /** The sketch being moved: [k] -1 = the main profile, else the copy; [ax] null = not decided, -1 = free on its level,
     *  0..2 = along AXC[ax]; [d] the move so far (native). */
    class SkMv(val k: Int, val x0: Double, val y0: Double, val c0: DoubleArray, val orig: List<DoubleArray>, val z0: Double) {
        var ax: Int? = null; var d = DoubleArray(3); var x = x0; var y = y0
    }
    var smv: SkMv? = null; private set
    /** v3 mloft: Y with sections at different levels lofts through all of them; [straight] = Y written again. */
    var mloft = false; private set
    var straight = false; private set
    /** L3: the guide rail (native points, 3 each), or null. */
    var rail: List<DoubleArray>? = null; private set
    /** L4: Y with a single section waits for a tap on a body's face; [tangentW] the face end's weight (0..3); [tw] the
     *  weight while a drag sets it (the label shows). */
    var faceArm = false; private set
    var tangentW = 1.0; private set
    var tw: DoubleArray? = null; private set
    var rw = 0.0; private set
    var rh = 0.0; private set
    var ptype = "rect"; private set
    var plabel = ""; private set
    var hasRect = false; private set
    val extra = mutableListOf<Prof>()
    val opens = mutableListOf<List<DoubleArray>>()
    var axis: Axis? = null; private set
    var alpha = 0.0; private set
    var hgt = 0.0; private set
    var ext = 0.0; private set
    var loft = 0.0; private set
    var sweep: List<DoubleArray>? = null; private set
    var mode = Mode.NONE; private set
    var circN = 0; private set
    /** Goes up on every change of what is drawn or made. */
    var ver = 0; private set

    // drawing in progress (HTML rdraw, cdraw, pdraw, stroke, spin, finger, moveProf)
    class RDraw(val id: Int, val a: DoubleArray, var b: DoubleArray)
    class CDraw(val id: Int, val c: DoubleArray, var r: Double, val n: Int, var a: Double)
    class Stroke(val id: Int, val pts: MutableList<DoubleArray>)
    class Spin(val id: Int, val cx: Double, val cy: Double, var a: Double, val sgn: Double)
    var rdraw: RDraw? = null; private set
    var cdraw: CDraw? = null; private set
    var pdraw = mutableListOf<DoubleArray>(); private set
    var stroke: Stroke? = null; private set
    var spin: Spin? = null; private set
    var finger: DoubleArray? = null; private set
    var moveProf = -1; private set
    var extDrag = false; private set
    private var pLast = -100000L

    private class Ptr(val type: String) {
        var x = 0.0; var y = 0.0; var sx = 0.0; var sy = 0.0
        var s = 0.0; var s0 = 0.0; var h0 = 0.0; var y0 = 0.0
        var g: DoubleArray? = null
        var started = false
    }
    private val ptrs = LinkedHashMap<Int, Ptr>()

    /** A gesture that makes or changes a solid begins ([label], one history step), moves (live) or ends. */
    interface Listener {
        fun begin(label: String) {}
        fun live() {}
        fun end(label: String) {}
        fun changed() {}
    }
    var listener: Listener = object : Listener {}

    // ---- helpers ----
    private fun g3(p: DoubleArray, z: Double = 0.0) = doubleArrayOf(p[0], p[1], z)
    fun allProfs(): List<Prof> = if (hasRect) listOf(Prof(prof, pc, pz)) + extra else extra.toList()
    private fun changed() { ver++; listener.changed() }

    /** Screen px per mm at [p] across the view (HTML C.fl / depth). */
    fun pxPerMm(p: DoubleArray): Double {
        val f = cam.viewDir()
        var r = doubleArrayOf(f[1], -f[0], 0.0)  // f x Z (HTML r = f x up)
        val l = hypot(r[0], r[1])
        r = if (l < 1e-9) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(r[0] / l, r[1] / l, 0.0)
        val a = cam.project(p) ?: return 1.0
        val b = cam.project(doubleArrayOf(p[0] + r[0], p[1] + r[1], p[2])) ?: return 1.0
        return max(1e-9, hypot(b[0] - a[0], b[1] - a[1]))
    }
    /** HTML dist (the camera distance) as the view shows it: fl / (px per mm at the screen centre's ground point). */
    fun dist(): Double {
        val s = cam.size()
        val g = cam.ground(s[0] / 2, s[1] / 2) ?: pc
        return 2 * min(s[0], s[1]) / pxPerMm(g3(g))
    }
    fun snapStep(): Double {
        val raw = dist() / 18 * (1 - 1e-9)  // the HTML dist is exact (90 / 18 = 5 -> step 1); ours carries rounding
        val e = 10.0.pow(floor(log10(raw)))
        return (listOf(1.0, 2.0, 5.0, 10.0).map { it * e }.firstOrNull { it >= raw } ?: (10 * e)) / 5
    }
    fun snapP(p: DoubleArray): DoubleArray { val s = snapStep(); return doubleArrayOf(jsRound(p[0] / s) * s, jsRound(p[1] / s) * s) }
    private fun snapH() = max(0.6, dist() * 0.004)
    private fun cosPitch(): Double { val f = cam.viewDir(); return hypot(f[0], f[1]) }
    /** mm of Extrude / Loft lift per dp of finger travel up, for a lift of about [mm] (the scale of 'loft' / 'ext' in move). */
    fun liftMmPerDp(mm: Double): Double = 1 / pxPerMm(doubleArrayOf(pc[0], pc[1], max(0.0, mm) / 2)) / max(0.35, cosPitch())

    // HTML crossAx: the axis line has profile points on both sides
    private fun crossAx(d: DoubleArray, a: DoubleArray) = allProfs().any { pr ->
        val sd = pr.p.map { sign(d[0] * (it[1] - a[1]) - d[1] * (it[0] - a[0])) }
        sd.any { it > 0 } && sd.any { it < 0 }
    }

    // ---- profiles (HTML setRect, setProf) ----
    fun setRect(a: DoubleArray, b: DoubleArray) {
        val x0 = min(a[0], b[0]); val x1 = max(a[0], b[0]); val y0 = min(a[1], b[1]); val y1 = max(a[1], b[1])
        rw = fix3(x1 - x0); rh = fix3(y1 - y0)
        // HTML [[x0,0,z1],[x1,0,z1],[x1,0,z0],[x0,0,z0]] with native y = -z
        prof = listOf(doubleArrayOf(x0, y0), doubleArrayOf(x1, y0), doubleArrayOf(x1, y1), doubleArrayOf(x0, y1))
        pc = doubleArrayOf((x0 + x1) / 2, (y0 + y1) / 2); ptype = "rect"; plabel = ""
        hasRect = true; alpha = 0.0; hgt = 0.0
        axis?.let { it.cross = crossAx(it.d, it.a) }
        changed()
    }

    /** Any closed profile, wound counter-clockwise seen from +Z (the HTML makes it wind as its rectangle). */
    /** v3 / L2: a closed profile drawn while one exists is another section on the ground (wound as setProf). */
    fun addSection(pts0: List<DoubleArray>) {
        var ar = 0.0
        for (i in pts0.indices) { val p = pts0[i]; val q = pts0[(i + 1) % pts0.size]; ar += p[0] * q[1] - q[0] * p[1] }
        val pts = (if (ar < 0) pts0.reversed() else pts0).map { it.copyOf() }
        extra.add(Prof(pts, pcen(pts))); changed()
    }
    fun setProf(pts0: List<DoubleArray>, type: String, label: String = "") {
        plabel = label
        var ar = 0.0
        for (i in pts0.indices) { val p = pts0[i]; val q = pts0[(i + 1) % pts0.size]; ar += p[0] * q[1] - q[0] * p[1] }
        val pts = if (ar < 0) pts0.reversed() else pts0
        val x0 = pts.minOf { it[0] }; val x1 = pts.maxOf { it[0] }; val y0 = pts.minOf { it[1] }; val y1 = pts.maxOf { it[1] }
        rw = fix3(x1 - x0); rh = fix3(y1 - y0)
        prof = pts.map { it.copyOf() }; pc = doubleArrayOf((x0 + x1) / 2, (y0 + y1) / 2); ptype = type
        hasRect = true; alpha = 0.0; hgt = 0.0
        axis?.let { it.cross = crossAx(it.d, it.a) }
        changed()
    }

    /** HTML clearRect (a new sketch: R / O / PL on an empty scene). */
    fun clearRect() { hasRect = false; alpha = 0.0; hgt = 0.0; changed() }

    /** Everything back to an empty sketch (HTML rreset + clearRect). */
    fun reset() {
        offM(); prof = emptyList(); hasRect = false; extra.clear(); opens.clear(); axis = null; alpha = 0.0; hgt = 0.0
        ext = 0.0; loft = 0.0; sweep = null; mode = Mode.NONE; rdraw = null; stroke = null; spin = null; finger = null
        moveProf = -1; extDrag = false; ptrs.clear(); mloft = false; straight = false; rail = null; faceArm = false; tangentW = 1.0; tw = null; tilt = 0.0; tiltE = -1; neck = null; fb = null; fsel = null; fop = null; skMove = false; smv = null; changed()
    }

    // ---- modes (HTML __rv.rectMode, circleMode, ngonMode, polyMode, lineMode, mirrorTool, pathTool, loftTool, extrude, copyRect) ----
    private fun offM() { if (mode == Mode.CIRCLE || mode == Mode.POLY) mode = Mode.NONE; cdraw = null; pdraw = mutableListOf() }
    fun rectMode() { offM(); mode = Mode.RECT; changed() }
    fun circleMode() { offM(); circN = 0; mode = Mode.CIRCLE; changed() }
    fun ngonMode(n: Int) { offM(); circN = n; mode = Mode.CIRCLE; changed() }
    fun polyMode() { offM(); mode = Mode.POLY; pdraw = mutableListOf(); changed() }
    fun lineMode() { offM(); mode = Mode.LINE; changed() }
    fun mirrorTool(): Boolean { offM(); if (allProfs().isEmpty()) return false; mode = Mode.MIRROR; changed(); return true }
    fun pathTool(): Boolean { offM(); if (!hasRect) return false; mode = Mode.PATH; changed(); return true }
    fun loftTool(): Boolean { offM(); if (!hasRect || extra.isEmpty()) return false; mode = Mode.LOFT; changed(); return true }
    /** v3 loftTool 'multi': two or more sections whose levels differ: one Loft through all of them now (one step). */
    fun sectionsLoft(): Boolean {
        val L = allProfs()
        if (L.size < 2 || L.maxOf { it.z } - L.minOf { it.z } <= 0.05) return false
        offM(); mode = Mode.NONE; skMove = false
        listener.begin("Sky: Loft"); mloft = true; straight = false; loft = 0.0; ext = 0.0; sweep = null; alpha = 0.0; hgt = 0.0
        changed(); listener.end("Sky: Loft"); return true
    }
    fun extrude(): Boolean { offM(); if (allProfs().isEmpty()) return false; mode = Mode.EXT; changed(); return true }
    fun moveTool() { offM(); mode = Mode.NONE; skMove = true; changed() }
    fun copyRect(): Boolean { if (!hasRect) return false; mode = Mode.COPY; changed(); return true }
    fun hasBody() = solid() != null

    /** HTML cancelStroke: the writer's anchor starts, the drawing under it is dropped. */
    fun cancelStroke(id: Int? = null) {
        cdraw?.let { ptrs.remove(it.id) }; cdraw = null
        stroke?.let { ptrs.remove(it.id) }; stroke = null
        rdraw?.let { ptrs.remove(it.id) }; rdraw = null
        if (id != null) ptrs.remove(id)
        changed()
    }

    /** HTML hitAt: a finger here is on the axis (so not empty space). */
    fun hitAt(x: Double, y: Double): Boolean { val a = axis; return a != null && !a.cross && mode != Mode.LINE && mode != Mode.MIRROR && mode != Mode.PATH && hitAxis(x, y, false) != null }

    // HTML hitAxis: the nearest point of the axis line (from -0.25 to 1.25 of its length) within 34 px
    private fun hitAxis(x: Double, y: Double, any: Boolean): DoubleArray? {
        val ax = axis ?: return null
        var best: DoubleArray? = null
        val s0 = -ax.len * 0.25; val s1 = ax.len * 1.25; val n = 40
        for (i in 0 until n) {
            val a = s0 + (s1 - s0) * i / n; val b = s0 + (s1 - s0) * (i + 1) / n
            val p = cam.project(axisPt(a)) ?: continue; val q = cam.project(axisPt(b)) ?: continue
            val dx = q[0] - p[0]; val dy = q[1] - p[1]; val l2 = (dx * dx + dy * dy).let { if (it == 0.0) 1.0 else it }
            val t = max(0.0, min(1.0, ((x - p[0]) * dx + (y - p[1]) * dy) / l2))
            val d = hypot(x - (p[0] + dx * t), y - (p[1] + dy * t))
            if ((any || d < 34) && (best == null || d < best[0])) best = doubleArrayOf(d, a + (b - a) * t)
        }
        return best
    }
    fun axisPt(s: Double): DoubleArray { val a = axis!!; return doubleArrayOf(a.a[0] + a.d[0] * s, a.a[1] + a.d[1] * s, 0.0) }

    /** HTML eff: the angle with its snaps; one full turn at most when there is no axial travel. */
    fun eff(): Double {
        var a = alpha
        val deg = abs(a) * 180 / PI
        for (s in listOf(45, 90, 180, 270, 360, 720, 1080)) if (abs(deg - s) < 4) { a = sign(a) * s * PI / 180; break }
        if (abs(hgt) < 0.05 && abs(a) > 2 * PI) a = sign(a) * 2 * PI
        return a
    }

    /** HTML centre: the screen point of the axis nearest the profile (the circles go round it). */
    fun centre(): DoubleArray? {
        val ax = axis ?: return null
        val s = (pc[0] - ax.a[0]) * ax.d[0] + (pc[1] - ax.a[1]) * ax.d[1]
        return cam.project(axisPt(s + hgt / 2))
    }

    /** HTML extent: the profile's size along the axis (the helix pitch must be at least this). */
    fun extent(): Double {
        val ax = axis ?: return 0.0
        val s = allProfs().flatMap { it.p }.map { (it[0] - ax.a[0]) * ax.d[0] + (it[1] - ax.a[1]) * ax.d[1] }
        return if (s.isEmpty()) 0.0 else s.max() - s.min()
    }

    private fun startSpin(id: Int, x: Double, y: Double) {
        ext = 0.0; sweep = null; loft = 0.0
        val c = centre() ?: return
        val f = cam.viewDir(); val ax = axis!!
        val fd = f[0] * ax.d[0] + f[1] * ax.d[1]
        spin = Spin(id, c[0], c[1], atan2(y - c[1], x - c[0]), if (abs(fd) > 0.15) sign(fd) else 1.0)
        finger = doubleArrayOf(x, y)
        ptrs[id] = Ptr("spin")
    }

    private fun pinPtr(): Ptr? = ptrs.values.firstOrNull { it.type == "pin" }
    fun pinS(): Double? = pinPtr()?.s

    // ---- pointers (HTML cv pointerdown / pointermove / up). true = the sketch took this finger ----
    fun down(id: Int, x: Double, y: Double): Boolean {
        // C (video 46, HTML 'tilthold' / 'tiltdrag'): a finger on an edge of a straight loft's top holds it as the hinge;
        // a second finger dragging up / down tilts the top round it
        // F (video 50, HTML 'fop'): a selected face: Ex pushes it along its normal, M V slides it in its plane
        val sf = selF()
        if ((skMove || mode == Mode.EXT) && sf != null && ptrs.isEmpty()) {
            val h0 = planeHit(x, y, sf.c, sf.n) ?: sf.c
            fop = Fop(if (skMove) "move" else "push", sf, fb!!.copy(), y, h0)
            listener.begin(if (skMove) "Sky: Move face" else "Sky: Push face")
            ptrs[id] = Ptr("fop").also { it.x = x; it.y = y }; changed(); return true
        }
        if (ptrs.values.any { it.type == "tilthold" }) {
            ptrs[id] = Ptr("tiltdrag").also { it.x = x; it.y = y; it.y0 = y; it.h0 = tilt }; listener.begin("Sky: Tilt"); changed(); return true
        }
        if (!skMove && loft != 0.0 && hasRect && !mloft && mode != Mode.LOFT && mode != Mode.EXT && mode != Mode.CIRCLE && extra.isNotEmpty() && ptrs.isEmpty()) {
            val be = tiltEdgeAt(x, y)
            if (be >= 0) { if (be != tiltE) tilt = 0.0; tiltE = be; ptrs[id] = Ptr("tilthold").also { it.x = x; it.y = y }; changed(); return true }
        }
        // D / E (videos 47, 49; HTML 'fcirc', 'neckh', 'neckx'): a circle on the straight loft's top face, then Y lofts the
        // face to it (a neck) or Ex extrudes it square to the face (owner 2026-12-01: inward = a hole)
        if (mode == Mode.CIRCLE && straightLoft() && ptrs.isEmpty()) {
            val fh = faceHit(x, y)
            if (fh != null && fh.second) {
                listener.begin("Sky: Draw on face"); neck = Neck(fh.first, topN(), 0.0)
                ptrs[id] = Ptr("fcirc").also { it.x = x; it.y = y }; changed(); return true
            }
        }
        val nk = neck
        if (mode == Mode.LOFT && nk != null && nk.r > 0 && ptrs.isEmpty()) {
            listener.begin("Sky: Neck"); ptrs[id] = Ptr("neckh").also { it.y0 = y; it.h0 = nk.h; it.x = x; it.y = y }; extDrag = true; changed(); return true
        }
        if (mode == Mode.EXT && nk != null && nk.r > 0 && !(nk.h > 0) && ptrs.isEmpty()) {
            listener.begin("Sky: Extrude on face"); ptrs[id] = Ptr("neckx").also { it.y0 = y; it.h0 = nk.e; it.x = x; it.y = y }; extDrag = true; changed(); return true
        }
        if (mloft && !skMove && ptrs.isEmpty() && faceProfAt(x, y) != null) {  // L4: a drag inside the face section's outline: the tangent
            ptrs[id] = Ptr("tangent").also { it.x = x; it.y = y; it.sx = x; it.sy = y; it.h0 = tangentW }; changed(); return true
        }
        if ((faceArm || mloft) && !skMove && ptrs.isEmpty()) {  // L4: a body's flat face: a tap takes it, a drag on a taken face sets the tangent
            cam.faceAt(x, y)?.let { f ->
                val taken = allProfs().any { it.face && it.frame?.let { fr -> (0..2).all { k -> abs(fr[k] - f[3 + k]) < 1e-6 } } == true }
                ptrs[id] = Ptr(if (taken) "tangent" else "facetap").also { it.x = x; it.y = y; it.sx = x; it.sy = y; it.h0 = tangentW; it.g = f }
                changed(); return true
            }
        }
        if (mloft && !skMove && ptrs.isEmpty() && nearEndSection(x, y)) {  // M V armed: the drag moves a section  // L3: a stroke from a section's edge = the guide rail
            stroke = Stroke(id, mutableListOf(doubleArrayOf(x, y))); ptrs[id] = Ptr("rail"); changed(); return true
        }
        if (skMove && ptrs.isEmpty()) {  // v3 skmove: the top-most profile under the finger
            val L = allProfs()
            for (k in L.indices.reversed()) {
                val P = L[k].p.mapNotNull { cam.project(doubleArrayOf(it[0], it[1], L[k].z)) }
                if (P.size == L[k].p.size && inPoly(P, x, y)) {
                    val pr = L[k]; val c = pcen(pr.p)
                    smv = SkMv(if (hasRect) k - 1 else k, x, y, doubleArrayOf(c[0], c[1], pr.z), pr.p.map { it.copyOf() }, pr.z)
                    ptrs[id] = Ptr("skmove").also { it.x = x; it.y = y }
                    listener.begin("Sky: Move sketch"); changed(); return true
                }
            }
        }
        if (mode == Mode.LOFT && ptrs.isEmpty()) {
            ptrs[id] = Ptr("loft").also { it.y0 = y; it.h0 = loft }; extDrag = true; alpha = 0.0; hgt = 0.0; ext = 0.0; sweep = null
            listener.begin("Sky: Loft"); changed(); return true
        }
        if (mode == Mode.EXT && ptrs.isEmpty()) {
            sweep = null; loft = 0.0
            ptrs[id] = Ptr("ext").also { it.y0 = y; it.h0 = ext }; extDrag = true; alpha = 0.0; hgt = 0.0
            listener.begin("Sky: Extrude"); changed(); return true
        }
        if (mode == Mode.COPY && ptrs.isEmpty()) {
            val g = cam.ground(x, y)
            if (g != null) {
                val t = snapStep() * 2
                val src = allProfs().firstOrNull { pr ->
                    g[0] >= pr.p.minOf { it[0] } - t && g[0] <= pr.p.maxOf { it[0] } + t && g[1] >= pr.p.minOf { it[1] } - t && g[1] <= pr.p.maxOf { it[1] } + t
                }
                if (src != null) {
                    extra.add(src.copy()); moveProf = extra.size - 1; mode = Mode.NONE
                    ptrs[id] = Ptr("mvprof").also { it.g = g }; changed(); return true
                }
            }
        }
        if (mode == Mode.CIRCLE && cdraw == null) {
            cam.ground(x, y)?.let { cdraw = CDraw(id, snapP(it), 0.0, circN, -PI / 2); ptrs[id] = Ptr("cdraw") }
            changed(); return true
        }
        if (mode == Mode.POLY && ptrs.isEmpty()) {
            ptrs[id] = Ptr("ptap").also { it.sx = x; it.sy = y; it.x = x; it.y = y }; changed(); return true
        }
        if (mode == Mode.RECT && rdraw == null) {
            cam.ground(x, y)?.let { val q = snapP(it); rdraw = RDraw(id, q, q); ptrs[id] = Ptr("rdraw") }
            changed(); return true
        }
        if ((mode == Mode.LINE || mode == Mode.MIRROR || mode == Mode.PATH) && stroke == null) {
            stroke = Stroke(id, mutableListOf(doubleArrayOf(x, y))); ptrs[id] = Ptr("stroke"); changed(); return true
        }
        val ax = axis
        val usable = ax != null && !ax.cross && mode != Mode.LINE && mode != Mode.MIRROR && mode != Mode.PATH
        val h = if (usable) hitAxis(x, y, false) else null
        if (usable && pinPtr() != null && spin == null) {
            startSpin(id, x, y); listener.begin("Sky: Revolve"); changed(); return true
        }
        if (usable && h != null) {
            ptrs[id] = Ptr("pin").also { it.s = h[1]; it.s0 = h[1]; it.h0 = hgt; it.x = x; it.y = y }
            changed(); return true
        }
        return false  // empty space: the Editor orbits (HTML 'orbit')
    }

    fun move(id: Int, x: Double, y: Double): Boolean {
        val p = ptrs[id] ?: return false
        when (p.type) {
            "loft" -> {
                val z = pxPerMm(doubleArrayOf(pc[0], pc[1], max(0.0, loft) / 2))
                val k = 1 / z / max(0.35, cosPitch()); val s0 = snapStep()
                loft = max(0.0, jsRound((p.h0 + (p.y0 - y) * k) / s0) * s0); listener.live(); changed()
            }
            "ext" -> {
                val z = pxPerMm(doubleArrayOf(pc[0], pc[1], max(0.0, ext) / 2))
                val k = 1 / z / max(0.35, cosPitch()); val s0 = snapStep()
                ext = jsRound((p.h0 + (p.y0 - y) * k) / s0) * s0; p.x = x; p.y = y; listener.live(); changed()
            }
            "mvprof" -> {
                val g = cam.ground(x, y); val pr = extra.getOrNull(moveProf)
                if (g != null && pr != null) {
                    val dv = doubleArrayOf(g[0] - p.g!![0], g[1] - p.g!![1])
                    pr.p = pr.p.map { doubleArrayOf(it[0] + dv[0], it[1] + dv[1]) }; pr.c = doubleArrayOf(pr.c[0] + dv[0], pr.c[1] + dv[1])
                    p.g = g; changed()
                }
            }
            "stroke" -> { stroke?.pts?.add(doubleArrayOf(x, y)); changed() }
            "skmove" -> skMoveTo(x, y)
            "rail" -> { stroke?.pts?.add(doubleArrayOf(x, y)); changed() }
            "tiltdrag" -> {
                var d = p.h0 * 180 / PI + (p.y0 - y) * 0.32
                for (s0 in doubleArrayOf(0.0, 15.0, 30.0, 45.0, 60.0, -15.0, -30.0, -45.0, -60.0)) if (abs(d - s0) < 3) d = s0
                tilt = max(-75.0, min(75.0, d)) * PI / 180; p.x = x; p.y = y; listener.live(); changed()
            }
            "tilthold" -> { p.x = x; p.y = y }
            "fop" -> {
                val o = fop ?: return true; val f = o.f; p.x = x; p.y = y
                val dv = if (o.mode == "push") {
                    val k = 1 / pxPerMm(f.c) / max(0.35, cosPitch()); o.v = jsRound((o.y0 - y) * k * 2) / 2; DoubleArray(3) { f.n[it] * o.v }
                } else {
                    val h = planeHit(x, y, f.c, f.n) ?: return true
                    var w = DoubleArray(3) { h[it] - o.h0[it] }; val wn = (0..2).sumOf { w[it] * f.n[it] }; w = DoubleArray(3) { w[it] - f.n[it] * wn }
                    val L = sqrt(w.sumOf { it * it }); val Lr = jsRound(L * 2) / 2; o.v = Lr
                    if (L > 1e-6) DoubleArray(3) { w[it] * Lr / L } else DoubleArray(3)
                }
                val nb = o.orig.copy(); for ((a, i) in f.idx) (if (a == 'T') nb.T else nb.B)[i] = DoubleArray(3) { (if (a == 'T') o.orig.T else o.orig.B)[i][it] + dv[it] }
                fb = nb; listener.live(); changed()
            }
            "fcirc" -> { val n = neck; val fh = faceHit(x, y); if (n != null && fh != null) n.r = jsRound(dist3(fh.first, n.c) * 2) / 2; p.x = x; p.y = y; listener.live(); changed() }
            "neckh", "neckx" -> {
                val n = neck ?: return true
                val k = 1 / pxPerMm(n.c) / max(0.35, cosPitch()); val v = jsRound((p.h0 + (p.y0 - y) * k) * 2) / 2
                if (p.type == "neckh") n.h = max(0.0, v) else n.e = v  // E: below 0 = into the body (a hole)
                p.x = x; p.y = y; listener.live(); changed()
            }
            "tangent" -> {
                p.x = x; p.y = y
                tangentW = max(0.0, min(3.0, jsRound((p.h0 + (p.sy - y) / 100) * 10) / 10))
                tw = doubleArrayOf(x, y, tangentW); listener.live(); changed()
            }
            "facetap" -> { p.x = x; p.y = y }
            "cdraw" -> {
                val c = cdraw ?: return true
                cam.ground(x, y)?.let { g ->
                    val s = snapStep(); val dd = hypot(g[0] - c.c[0], g[1] - c.c[1])
                    c.r = if (c.n == 4) jsRound(dd * SQRT2 / s) * s / SQRT2 else jsRound(dd / s) * s
                    if (c.n != 0) {
                        // the HTML angle is on its (x, z) ground: z = -y
                        val an = atan2(-(g[1] - c.c[1]), g[0] - c.c[0])
                        c.a = if (c.n == 4) PI / 4 + jsRound((an - PI / 4) / (PI / 2)) * PI / 2 else jsRound(an / (PI / 12)) * (PI / 12)
                    }
                }
                changed()
            }
            "ptap" -> { if (hypot(x - p.sx, y - p.sy) > 10) { ptrs.remove(id); return false }; return true }  // HTML: becomes 'orbit'
            "rdraw" -> { val r = rdraw ?: return true; cam.ground(x, y)?.let { r.b = snapP(it) }; changed() }
            "pin" -> {
                // slide along the axis with the local screen scale at the finger (HTML 'pin')
                val ax = axis ?: return true
                val q = axisPt(p.s)
                val a = cam.project(q) ?: return true
                val b = cam.project(doubleArrayOf(q[0] + ax.d[0], q[1] + ax.d[1], 0.0)) ?: return true
                val vx = b[0] - a[0]; val vy = b[1] - a[1]
                val fl = pxPerMm(q)
                val l2 = max(vx * vx + vy * vy, (0.35 * fl) * (0.35 * fl))
                if (!p.started) { p.started = true; listener.begin("Sky: Helical") }
                p.s += ((x - p.x) * vx + (y - p.y) * vy) / l2; p.x = x; p.y = y
                hgt = p.h0 + (p.s - p.s0); if (abs(hgt) < snapH()) hgt = 0.0
                listener.live(); changed()
            }
            "spin" -> {
                val sp = spin ?: return true
                finger = doubleArrayOf(x, y)
                val a = atan2(y - sp.cy, x - sp.cx); var d = a - sp.a
                if (d > PI) d -= 2 * PI; if (d < -PI) d += 2 * PI
                sp.a = a; alpha += d * sp.sgn
                if (abs(hgt) < 0.05) alpha = max(-2 * PI - 0.3, min(2 * PI + 0.3, alpha))
                listener.live(); changed()
            }
        }
        return true
    }

    fun up(id: Int, x: Double, y: Double): Boolean {
        val p = ptrs[id] ?: return false
        when (p.type) {
            "loft" -> { mode = Mode.NONE; extDrag = false; ptrs.remove(id); listener.end("Sky: Loft"); changed(); return true }
            "skmove" -> { ptrs.remove(id); skMove = false; smv = null; listener.end("Sky: Move sketch"); changed(); return true }
            "rail" -> { ptrs.remove(id); val st = stroke; stroke = null; if (st != null) finishRail(st.pts); changed(); return true }
            "tiltdrag" -> { ptrs.remove(id); listener.end("Sky: Tilt"); changed(); return true }
            "tilthold" -> { ptrs.remove(id); changed(); return true }
            "fop" -> { ptrs.remove(id); val o = fop; skMove = false; mode = Mode.NONE; fop = null; listener.end(if (o?.mode == "move") "Sky: Move face" else "Sky: Push face"); changed(); return true }
            "fcirc" -> { ptrs.remove(id); mode = Mode.NONE; if ((neck?.r ?: 0.0) < 0.5) neck = null; listener.end("Sky: Draw on face"); changed(); return true }
            "neckh" -> { ptrs.remove(id); mode = Mode.NONE; extDrag = false; listener.end("Sky: Neck"); changed(); return true }
            "neckx" -> { ptrs.remove(id); mode = Mode.NONE; extDrag = false; listener.end("Sky: Extrude on face"); changed(); return true }
            "tangent" -> { ptrs.remove(id); tw = null; if (abs(tangentW - p.h0) > 1e-9) { listener.begin("Sky: Loft tangent"); changed(); listener.end("Sky: Loft tangent") }; changed(); return true }
            "facetap" -> { ptrs.remove(id); val f = p.g; if (f != null && hypot(x - p.sx, y - p.sy) < 12) addFace(f); changed(); return true }
            "ext" -> { mode = Mode.NONE; extDrag = false; ptrs.remove(id); listener.end("Sky: Extrude"); changed(); return true }
            "mvprof" -> {
                extra.getOrNull(moveProf)?.let { pr ->
                    val s = snapStep(); val q = pr.p[0]
                    val dv = doubleArrayOf(jsRound(q[0] / s) * s - q[0], jsRound(q[1] / s) * s - q[1])
                    pr.p = pr.p.map { doubleArrayOf(it[0] + dv[0], it[1] + dv[1]) }; pr.c = doubleArrayOf(pr.c[0] + dv[0], pr.c[1] + dv[1])
                }
                moveProf = -1; axis?.let { it.cross = crossAx(it.d, it.a) }; ptrs.remove(id); changed(); return true
            }
            "stroke" -> if (stroke != null) finishStroke()
            "cdraw" -> cdraw?.let { c ->
                cdraw = null
                if (c.r >= 0.5) {
                    mode = Mode.NONE
                    if (hasRect) addSection(if (c.n != 0) ngon(c.c, c.r, c.n, c.a) else circPts(c.c, c.r))  // v3 + L2: another section
                    else if (c.n == 4 && abs(sin(2 * c.a)) > 0.999) { val h = c.r / SQRT2; setRect(doubleArrayOf(c.c[0] - h, c.c[1] - h), doubleArrayOf(c.c[0] + h, c.c[1] + h)) }
                    else if (c.n != 0) setProf(ngon(c.c, c.r, c.n, c.a), "poly", nlabel(c.n, c.r))
                    else setProf(circPts(c.c, c.r), "circle")
                }
            }
            "ptap" -> {
                cam.ground(x, y)?.let { g ->
                    val now = cam.now(); val q = snapP(g)
                    fun near(v: DoubleArray): Boolean { val s = cam.project(g3(v)) ?: return false; return hypot(s[0] - x, s[1] - y) < 22 }
                    val last = pdraw.lastOrNull()
                    if (pdraw.size >= 3 && near(pdraw[0])) { if (hasRect) addSection(pdraw) else setProf(pdraw, "poly"); pdraw = mutableListOf(); mode = Mode.NONE }
                    else if (pdraw.size >= 2 && now - pLast < 350 && near(last!!)) { opens.add(pdraw); pdraw = mutableListOf(); mode = Mode.NONE }
                    else if (last == null || hypot(q[0] - last[0], q[1] - last[1]) > 1e-6) pdraw.add(q)
                    pLast = now
                }
            }
            "rdraw" -> rdraw?.let { r ->
                rdraw = null
                if (abs(r.b[0] - r.a[0]) >= 0.5 && abs(r.b[1] - r.a[1]) >= 0.5) { setRect(r.a, r.b); mode = Mode.NONE }
            }
            "spin" -> {
                alpha = eff(); if (abs(alpha) < 0.05) alpha = 0.0; spin = null; finger = null
                ptrs.remove(id); listener.end("Sky: Revolve"); changed(); return true
            }
            "pin" -> { ptrs.remove(id); if (p.started) listener.end("Sky: Helical"); changed(); return true }
        }
        ptrs.remove(id); changed()
        return true
    }

    /** The sketch has a gesture for a finger at (x, y) on a body (L4 face, C hinge, D circle on the face, D / E neck
     *  drag, F selected face): it gets the finger before the body tools (in the HTML these are sketch-scene gestures). */
    fun wantsFirst(x: Double, y: Double): Boolean {
        if (!active || ptrs.isNotEmpty()) return false
        if (selF() != null && (skMove || mode == Mode.EXT)) return true
        val nk = neck
        if (nk != null && nk.r > 0 && (mode == Mode.LOFT || (mode == Mode.EXT && !(nk.h > 0)))) return true
        if (mode == Mode.CIRCLE && straightLoft()) return faceHit(x, y)?.second == true
        if (!skMove && straightLoft() && mode != Mode.LOFT && mode != Mode.EXT && mode != Mode.CIRCLE && tiltEdgeAt(x, y) >= 0) return true
        if (skMove) return allProfs().any { pr -> val P = pr.p.mapNotNull { cam.project(p3(pr, it)) }; P.size == pr.p.size && inPoly(P, x, y) }
        if (mloft && faceProfAt(x, y) != null) return true
        if (faceArm || mloft) return cam.faceAt(x, y) != null
        if (false) return allProfs().any { pr -> val P = pr.p.mapNotNull { cam.project(p3(pr, it)) }; P.size == pr.p.size && inPoly(P, x, y) }  // M V on a section inside a body
        return false
    }
    /** L4: the face section whose outline (on screen) holds (x, y): a drag there sets the tangent (the loft covers the face). */
    private fun faceProfAt(x: Double, y: Double): Prof? = allProfs().firstOrNull { pr -> pr.face && pr.p.mapNotNull { cam.project(p3(pr, it)) }.let { P -> P.size == pr.p.size && inPoly(P, x, y) } }

    /** C: the straight loft's top as it was copied (native, at the loft height). */
    fun topRaw(): List<DoubleArray> = extra.firstOrNull()?.p?.map { doubleArrayOf(it[0], it[1], loft) } ?: emptyList()
    /** C (HTML topPts): the top turned round its hinge edge [tiltE] by [tilt] (plus lifts the far side). */
    fun topPts(): List<DoubleArray> {
        val t = topRaw(); if (tilt == 0.0 || tiltE < 0 || tiltE >= t.size) return t
        val K = t.size; val p0 = t[tiltE]; val p1 = t[(tiltE + 1) % K]
        var u = DoubleArray(3) { p1[it] - p0[it] }.let { v -> val l = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / l } }
        val cc = DoubleArray(3) { k -> t.sumOf { it[k] } / K }
        if (rodr(cc, p0, u, 0.1)[2] < cc[2]) u = DoubleArray(3) { -u[it] }
        return t.map { rodr(it, p0, u, tilt) }
    }
    private fun rodr(p: DoubleArray, o: DoubleArray, u: DoubleArray, a: Double): DoubleArray {
        val v = DoubleArray(3) { p[it] - o[it] }; val c = cos(a); val s_ = sin(a); val k = (0..2).sumOf { u[it] * v[it] }
        val cx = doubleArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
        return DoubleArray(3) { o[it] + v[it] * c + cx[it] * s_ + u[it] * k * (1 - c) }
    }
    /** C: the top edge within 26 dp of (x, y), or -1 (HTML tiltHit). */
    private fun tiltEdgeAt(x: Double, y: Double): Int {
        val T = topRaw().map { cam.project(it) ?: return -1 }; val K = T.size
        var be = -1; var bd = 26.0
        for (k in 0 until K) {
            val a = T[k]; val b = T[(k + 1) % K]; val dx = b[0] - a[0]; val dy = b[1] - a[1]; val L2 = (dx * dx + dy * dy).takeIf { it > 0 } ?: 1.0
            val t = max(0.0, min(1.0, ((x - a[0]) * dx + (y - a[1]) * dy) / L2)); val d = hypot(a[0] + dx * t - x, a[1] + dy * t - y)
            if (d < bd) { bd = d; be = k }
        }
        return be
    }
    /** F: the loft as a free body once a face is selected: bottom [B] and top [T] corners (native), moved face by face. */
    class Fb(val B: MutableList<DoubleArray>, val T: MutableList<DoubleArray>) {
        fun copy() = Fb(B.map { it.copyOf() }.toMutableList(), T.map { it.copyOf() }.toMutableList())
    }
    /** F: one face of [Fb]: kind top / bot / side ([k] its edge), corners as ('B' or 'T', index), centre, outward normal. */
    class FbFace(val kind: String, val k: Int, val idx: List<Pair<Char, Int>>, val pts: List<DoubleArray>, val c: DoubleArray, val n: DoubleArray)
    private class Fop(val mode: String, val f: FbFace, val orig: Fb, val y0: Double, val h0: DoubleArray, var v: Double = 0.0)
    var fb: Fb? = null; private set
    /** F: the selected face (kind, edge) or null. */
    var fsel: Pair<String, Int>? = null; private set
    private var fop: Fop? = null
    fun fopNow(): Pair<String, Double>? = fop?.let { it.mode to it.v }
    fun fopFinger(): DoubleArray? = ptrs.values.firstOrNull { it.type == "fop" }?.let { doubleArrayOf(it.x, it.y) }
    private fun bakeFB() { if (fb == null) fb = Fb(prof.map { doubleArrayOf(it[0], it[1], 0.0) }.toMutableList(), topPts().map { it.copyOf() }.toMutableList()) }
    /** F: the faces the straight loft would have as a free body (for picking before one is selected). */
    fun previewFb(): Fb = Fb(prof.map { doubleArrayOf(it[0], it[1], 0.0) }.toMutableList(), topPts().map { it.copyOf() }.toMutableList())
    fun fbFaces(f0: Fb? = null): List<FbFace> {
        val f = f0 ?: fb ?: return emptyList(); val K = f.B.size
        val L = mutableListOf("top" to (-1 to List(K) { 'T' to it }), "bot" to (-1 to List(K) { 'B' to it }))
        for (k in 0 until K) L.add("side" to (k to listOf('B' to k, 'B' to (k + 1) % K, 'T' to (k + 1) % K, 'T' to k)))
        val g = DoubleArray(3) { k -> (f.B.sumOf { it[k] } + f.T.sumOf { it[k] }) / (2 * K) }
        return L.map { (kind, e) ->
            val pts = e.second.map { (a, i) -> if (a == 'T') f.T[i] else f.B[i] }
            val c = DoubleArray(3) { k -> pts.sumOf { it[k] } / pts.size }
            val a = DoubleArray(3) { pts[1][it] - pts[0][it] }; val b = DoubleArray(3) { pts[2][it] - pts[0][it] }
            var n = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
            val l = sqrt(n.sumOf { it * it }).takeIf { it > 0 } ?: 1.0; n = DoubleArray(3) { n[it] / l }
            if ((0..2).sumOf { n[it] * (c[it] - g[it]) } < 0) n = DoubleArray(3) { -n[it] }
            FbFace(kind, e.first, e.second, pts, c, n)
        }
    }
    fun selF(): FbFace? { val s0 = fsel ?: return null; return fbFaces().firstOrNull { it.kind == s0.first && (it.kind != "side" || it.k == s0.second) } }
    /** F (HTML faceSelect, a double tap with the anchor held): the front face of the straight loft under (x, y). */
    fun faceSelect(x: Double, y: Double): Boolean {
        if (!(loft != 0.0 && hasRect && extra.isNotEmpty())) return false
        bakeFB(); val r = cam.ray(x, y) ?: return false; val e = doubleArrayOf(r[0], r[1], r[2]); val fwd = cam.viewDir()
        var best: FbFace? = null; var bz = 1e18
        for (f in fbFaces()) {
            if ((0..2).sumOf { f.n[it] * (e[it] - f.c[it]) } <= 0) continue
            val P = f.pts.map { cam.project(it) ?: return false }; if (!inPoly(P, x, y)) continue
            val z = (0..2).sumOf { (f.c[it] - e[it]) * fwd[it] }; if (z < bz) { bz = z; best = f }
        }
        fsel = best?.let { it.kind to it.k }; changed(); return best != null
    }
    private fun planeHit(x: Double, y: Double, c: DoubleArray, n: DoubleArray): DoubleArray? {
        val r = cam.ray(x, y) ?: return null; val dn = (0..2).sumOf { r[3 + it] * n[it] }; if (abs(dn) < 1e-5) return null
        val k = (0..2).sumOf { (c[it] - r[it]) * n[it] } / dn; return DoubleArray(3) { r[it] + r[3 + it] * k }
    }

    /** D / E: a circle drawn on the straight loft's top face: its centre [c] on the face, the face normal [n], radius
     *  [r]; [h] the neck's height (Y), [e] the extrusion along [n] (Ex; below 0 = a hole into the body). */
    class Neck(val c: DoubleArray, val n: DoubleArray, var r: Double, var h: Double = 0.0, var e: Double = 0.0) {
        fun copy() = Neck(c.copyOf(), n.copyOf(), r, h, e)
        override fun toString() = "Neck(r=$r h=$h e=$e)"
    }
    var neck: Neck? = null; private set
    /** A straight two-profile loft (C, Y): its top can tilt (C) and take a circle (D, E). */
    fun straightLoft() = loft != 0.0 && hasRect && extra.isNotEmpty() && !mloft
    private fun dist3(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
    /** HTML topN: the top's normal, pointing up. */
    fun topN(): DoubleArray {
        val t = topPts(); val a = DoubleArray(3) { t[1][it] - t[0][it] }; val b = DoubleArray(3) { t[2][it] - t[0][it] }
        var n = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        val l = sqrt(n.sumOf { it * it }); n = DoubleArray(3) { n[it] / l }
        return if (n[2] < 0) DoubleArray(3) { -n[it] } else n
    }
    /** HTML faceHit: the top face's plane under (x, y): the point, and whether it is inside the face. */
    private fun faceHit(x: Double, y: Double): Pair<DoubleArray, Boolean>? {
        if (!straightLoft()) return null
        val r = cam.ray(x, y) ?: return null; val t = topPts(); val n = topN()
        val dn = (0..2).sumOf { r[3 + it] * n[it] }; if (abs(dn) < 1e-5) return null
        val k = (0..2).sumOf { (t[0][it] - r[it]) * n[it] } / dn; if (k <= 0) return null
        val h = DoubleArray(3) { r[it] + r[3 + it] * k }
        val P = t.map { cam.project(it) ?: return null }
        return h to inPoly(P, x, y)
    }
    /** HTML neckRing: the circle at height [hh] over the face (48 points, starting under the face ring's first point). */
    fun neckRing(hh: Double, N: Int = 48): List<DoubleArray> {
        val nk = neck ?: return emptyList(); val n = nk.n
        val top = DoubleArray(3) { nk.c[it] + n[it] * hh }
        var u = doubleArrayOf(n[2], 0.0, -n[0])  // HTML cross(n, [0,0,1]): native (0, -1, 0)
        if (sqrt(u.sumOf { it * it }) < 0.5) u = doubleArrayOf(0.0, n[2], -n[1])  // cross(n, x)
        u = u.let { w -> val l = sqrt(w.sumOf { it * it }); DoubleArray(3) { w[it] / l } }
        val v = doubleArrayOf(n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0])
        val b0 = ringOf(topPts(), N)[0]; val d0 = DoubleArray(3) { b0[it] - nk.c[it] }
        val a0 = atan2((0..2).sumOf { d0[it] * v[it] }, (0..2).sumOf { d0[it] * u[it] })
        return List(N) { j -> val a = a0 + 2 * PI * j / N; DoubleArray(3) { top[it] + u[it] * nk.r * cos(a) + v[it] * nk.r * sin(a) } }
    }
    /** HTML ringOf: [N] points evenly along the closed polygon. */
    fun ringOf(pts: List<DoubleArray>, N: Int): List<DoubleArray> {
        val K = pts.size; val L = DoubleArray(K + 1)
        for (i in 0 until K) L[i + 1] = L[i] + dist3(pts[(i + 1) % K], pts[i])
        val T = L[K]
        return List(N) { j -> val s0 = T * j / N; var i = 0; while (i < K - 1 && L[i + 1] < s0) i++
            val f = (s0 - L[i]) / ((L[i + 1] - L[i]).takeIf { it != 0.0 } ?: 1.0); DoubleArray(3) { pts[i][it] + (pts[(i + 1) % K][it] - pts[i][it]) * f } }
    }

    /** C: the hinge is held (the overlay draws it blue), and the dragging finger (x, y) while the top turns. */
    /** D / E overlay: the finger of the circle / neck / extrusion drag, and its kind, or null. */
    fun neckFinger(): Pair<String, DoubleArray>? = ptrs.values.firstOrNull { it.type == "fcirc" || it.type == "neckh" || it.type == "neckx" }?.let { it.type to doubleArrayOf(it.x, it.y) }
    fun tiltHold(): Boolean = ptrs.values.any { it.type == "tilthold" }
    fun tiltHoldFinger(): DoubleArray? = ptrs.values.firstOrNull { it.type == "tilthold" }?.let { doubleArrayOf(it.x, it.y) }
    fun tiltFinger(): DoubleArray? = ptrs.values.firstOrNull { it.type == "tiltdrag" }?.let { doubleArrayOf(it.x, it.y) }
    /** C: the top's tilt (rad, -75..75 deg) round its hinge edge [tiltE]. */
    var tilt = 0.0; private set
    var tiltE = -1; private set

    /** L4: a body's face outline as a section in the face's plane; with a second section there, the Loft (Smooth). */
    private fun addFace(f: DoubleArray) {
        val n = doubleArrayOf(f[0], f[1], f[2]); val o = doubleArrayOf(f[3], f[4], f[5])
        val a = if (abs(n[2]) < 0.9) doubleArrayOf(0.0, 0.0, 1.0) else doubleArrayOf(1.0, 0.0, 0.0)
        var u = doubleArrayOf(a[1] * n[2] - a[2] * n[1], a[2] * n[0] - a[0] * n[2], a[0] * n[1] - a[1] * n[0])
        val ul = sqrt(u.sumOf { it * it }); u = DoubleArray(3) { u[it] / ul }
        val v = doubleArrayOf(n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0])
        val pts = (6 until f.size step 3).map { i -> val d = DoubleArray(3) { f[i + it] - o[it] }; doubleArrayOf((0..2).sumOf { d[it] * u[it] }, (0..2).sumOf { d[it] * v[it] }) }
        listener.begin("Sky: Loft from a face")
        extra.add(Prof(pts, doubleArrayOf(0.0, 0.0), 0.0, o + u + v + n, face = true))
        faceArm = false; offM(); mode = Mode.NONE
        if (allProfs().size >= 2) { mloft = true; straight = false; loft = 0.0; ext = 0.0; sweep = null }
        changed(); listener.end("Sky: Loft from a face")
    }

    /** The sections in level order as 3D loops (native). */
    private fun loops3(): List<List<DoubleArray>> = loftOrder().map { pr -> pr.p.map { p3(pr, it) } }
    /** The sections in the loft's order: by level; with a face, the face first and the rest by their distance from it. */
    fun loftOrder(): List<Prof> {
        val L = allProfs()
        val f = L.firstOrNull { it.face } ?: return L.sortedBy { pr -> if (pr.frame == null) pr.z else pr.frame!![2] }
        val fr = f.frame!!
        fun dist(pr: Prof): Double { val c = pr.p.map { p3(pr, it) }.let { l -> DoubleArray(3) { k -> l.sumOf { it[k] } / l.size } }; return (0..2).sumOf { (c[it] - fr[it]) * fr[9 + it] } }
        return listOf(f) + L.filter { it !== f }.sortedBy { dist(it) }
    }
    private fun near3(loop: List<DoubleArray>, q: DoubleArray): DoubleArray {  // the nearest point of the closed loop's edges
        var best = loop[0]; var bd = Double.MAX_VALUE
        for (i in loop.indices) {
            val a = loop[i]; val b = loop[(i + 1) % loop.size]
            val ab = DoubleArray(3) { b[it] - a[it] }; val l2 = ab.sumOf { it * it }
            val t = if (l2 < 1e-12) 0.0 else ((0..2).sumOf { (q[it] - a[it]) * ab[it] } / l2).coerceIn(0.0, 1.0)
            val p = DoubleArray(3) { a[it] + ab[it] * t }; val d = (0..2).sumOf { (p[it] - q[it]) * (p[it] - q[it]) }
            if (d < bd) { bd = d; best = p }
        }
        return best
    }
    /** The finger is within 24 dp of the bottom or the top section's outline on screen. */
    private fun nearEndSection(x: Double, y: Double): Boolean {
        val L = loops3(); if (L.size < 2) return false
        for (loop in listOf(L.first(), L.last())) {
            val P = loop.mapNotNull { cam.project(it) }
            for (i in P.indices) {
                val a = P[i]; val b = P[(i + 1) % P.size]; val dx = b[0] - a[0]; val dy = b[1] - a[1]; val l2 = dx * dx + dy * dy
                val t = if (l2 < 1e-9) 0.0 else (((x - a[0]) * dx + (y - a[1]) * dy) / l2).coerceIn(0.0, 1.0)
                if (hypot(a[0] + dx * t - x, a[1] + dy * t - y) < 24) return true
            }
        }
        return false
    }
    /** L3: the stroke on the vertical plane through the loft axis facing the camera; its ends snapped onto the nearest
     *  section edges (owner 2026-12-01). One history step. */
    private fun finishRail(pts: List<DoubleArray>) {
        val L = loops3(); if (L.size < 2 || pts.size < 3) return
        fun cen(l: List<DoubleArray>) = DoubleArray(3) { k -> l.sumOf { it[k] } / l.size }
        val A = cen(L.first()); val B = cen(L.last())
        val ax = DoubleArray(3) { B[it] - A[it] }.let { v -> val l = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / l } }
        val f = cam.viewDir(); val fa = (0..2).sumOf { f[it] * ax[it] }
        val n = DoubleArray(3) { f[it] - fa * ax[it] }.let { v -> val l = sqrt(v.sumOf { it * it }); if (l < 1e-9) return; DoubleArray(3) { v[it] / l } }
        val out = mutableListOf<DoubleArray>()
        for (q in pts) {
            val r = cam.ray(q[0], q[1]) ?: continue
            val dn = r[3] * n[0] + r[4] * n[1] + r[5] * n[2]; if (abs(dn) < 1e-9) continue
            val t = ((A[0] - r[0]) * n[0] + (A[1] - r[1]) * n[1] + (A[2] - r[2]) * n[2]) / dn; if (t <= 0) continue
            out.add(doubleArrayOf(r[0] + r[3] * t, r[1] + r[4] * t, r[2] + r[5] * t))
        }
        if (out.size < 3) return
        // which end of the stroke is at the bottom: by its place along the axis
        fun s(p: DoubleArray) = (0..2).sumOf { (p[it] - A[it]) * ax[it] }
        if (s(out.first()) > s(out.last())) out.reverse()
        out[0] = near3(L.first(), out[0]); out[out.size - 1] = near3(L.last(), out[out.size - 1])
        listener.begin("Sky: Loft rail"); rail = out; changed(); listener.end("Sky: Loft rail")
    }

    /** v3 skmove move: past 10 px the drag picks an axis (within 12 deg of one on screen) or free on the level; along z in
     *  0.1 mm steps, along x / y and free in the grid snap. */
    private fun skMoveTo(x: Double, y: Double) {
        val m = smv ?: return
        m.x = x; m.y = y
        val dx = x - m.x0; val dy = y - m.y0
        if (m.ax == null && hypot(dx, dy) > 10) {
            m.ax = -1
            val c = cam.project(m.c0) ?: return
            for (k in 0..2) {
                val a = AXC[k]
                val q = cam.project(doubleArrayOf(m.c0[0] + a[0], m.c0[1] + a[1], m.c0[2] + a[2])) ?: continue
                val sx = q[0] - c[0]; val sy = q[1] - c[1]; val l = hypot(sx, sy)
                if (l < 1e-6) continue
                if (abs(sx * dx + sy * dy) / l / hypot(dx, dy) > cos(12 * PI / 180)) { m.ax = k; break }
            }
        }
        val ax = m.ax ?: return
        val r = cam.ray(x, y) ?: return
        val e0 = doubleArrayOf(r[0], r[1], r[2]); val d = doubleArrayOf(r[3], r[4], r[5])
        var dv = DoubleArray(3)
        if (ax >= 0) {
            val a = AXC[ax]; val w = DoubleArray(3) { m.c0[it] - e0[it] }
            val b = a[0] * d[0] + a[1] * d[1] + a[2] * d[2]; val dd = d[0] * d[0] + d[1] * d[1] + d[2] * d[2]; val den = dd - b * b
            if (abs(den) > 1e-6) {
                var t = (b * (d[0] * w[0] + d[1] * w[1] + d[2] * w[2]) - dd * (a[0] * w[0] + a[1] * w[1] + a[2] * w[2])) / den
                val st = if (ax == 1) 0.1 else snapStep()
                t = jsRound(t / st) * st
                dv = DoubleArray(3) { a[it] * t }
            }
        } else {
            val r1 = cam.ray(m.x0, m.y0) ?: return
            val h = m.c0[2]
            if (abs(d[2]) > 1e-4 && abs(r1[5]) > 1e-4) {
                val t0 = (h - e0[2]) / d[2]; val t1 = (h - r1[2]) / r1[5]
                val gx = e0[0] + d[0] * t0 - (r1[0] + r1[3] * t1); val gy = e0[1] + d[1] * t0 - (r1[1] + r1[4] * t1)
                val st = snapStep()
                // the HTML rounds its (x, z) ground offsets: native (x, -y)
                dv = doubleArrayOf(jsRound(gx / st) * st, -jsRound(-gy / st) * st, 0.0)
            }
        }
        m.d = dv
        val np = m.orig.map { doubleArrayOf(it[0] + dv[0], it[1] + dv[1]) }
        if (m.k < 0) { prof = np; pc = pcen(np).copyOf(2); pz = m.z0 + dv[2] }
        else { extra[m.k].p = np; extra[m.k].c = pcen(np).copyOf(2); extra[m.k].z = m.z0 + dv[2] }
        listener.live(); changed()
    }

    // HTML finishStroke: the mirror line, the sweep path, or the axis
    private fun finishStroke() {
        val st = stroke ?: return
        stroke = null
        val pts = st.pts
        if (pts.size < 2) return
        if (mode == Mode.MIRROR) {
            mode = Mode.NONE
            val a = cam.ground(pts[0][0], pts[0][1]) ?: return; val b = cam.ground(pts.last()[0], pts.last()[1]) ?: return
            val l = hypot(b[0] - a[0], b[1] - a[1]); if (l < 1) return
            val nn = doubleArrayOf(-(b[1] - a[1]) / l, (b[0] - a[0]) / l)
            fun rf(p: DoubleArray): DoubleArray { val k = 2 * ((p[0] - a[0]) * nn[0] + (p[1] - a[1]) * nn[1]); return doubleArrayOf(p[0] - nn[0] * k, p[1] - nn[1] * k) }
            for (pr in allProfs()) extra.add(Prof(pr.p.map(::rf).reversed(), rf(pr.c)))
            axis?.let { it.cross = crossAx(it.d, it.a) }
            changed(); return
        }
        if (mode == Mode.PATH) {
            mode = Mode.NONE
            val g = pts.mapNotNull { cam.ground(it[0], it[1]) }
            val out = mutableListOf<DoubleArray>(); val step = max(0.5, min(rw, rh) * 0.25)
            for (q in g) if (out.isEmpty() || hypot(q[0] - out.last()[0], q[1] - out.last()[1]) >= step) out.add(q)
            if (out.size >= 2) { listener.begin("Sky: Sweep"); sweep = out; ext = 0.0; loft = 0.0; alpha = 0.0; hgt = 0.0; changed(); listener.end("Sky: Sweep") }
            changed(); return
        }
        val a = cam.ground(pts[0][0], pts[0][1]) ?: return; val b = cam.ground(pts.last()[0], pts.last()[1]) ?: return
        var d = doubleArrayOf(b[0] - a[0], b[1] - a[1]); val len = hypot(d[0], d[1]); if (len < 2) return
        d = doubleArrayOf(d[0] / len, d[1] / len)
        // snap to X or Y within 6 degrees (the HTML's angle on its (x, z) ground: z = -y)
        val ang = atan2(-d[1], d[0]) * 180 / PI
        for (s in listOf(0, 90, 180, -90, -180)) if (abs(ang - s) < 6) { val r = s * PI / 180; d = doubleArrayOf(jsRound(cos(r)), -jsRound(sin(r))); break }
        axis = Axis(a, fixZero(d), len, crossAx(d, a)); alpha = 0.0; hgt = 0.0; mode = Mode.NONE
        changed()
    }

    // ---- the letters (HTML run(k), block 4, the sketch's part) ----
    /** What a sketch command does outside the sketch (files, the model). */
    interface Effects {
        fun save(): String
        fun open(): String
        fun newModel(): String
        fun box(): String
        /** The bodies the sketch made so far stay as they are; the sketch starts again (a new profile after a solid). */
        fun detach() {}
    }
    /** The sketch scene is up (HTML scene 'rect'): from R / O / 4 / 6 / PL until Extrude makes its body, N, or Sky off. */
    var active = false

    private fun profTool(what: String, fx: Effects, f: () -> Unit): String {
        if (!active || hasBody()) { if (hasBody()) fx.detach(); reset(); active = true }
        f(); return "$what ✓"
    }

    /** The message for letter [k], or null when it is not a sketch command now (the caller goes on). */
    fun command(k: String, fx: Effects): String? = when (k) {
        "R" -> profTool("Rectangle", fx) { rectMode() }
        "O" -> if (active && straightLoft()) { circleMode(); "Circle ✓ · drag on the top face: a circle in its plane" }  // D (video 47)
            else profTool("Circle", fx) { circleMode() } + " · centre, then drag the radius"
        "4", "6" -> profTool(if (k == "6") "Hexagon" else "Square", fx) { ngonMode(k.toInt()) } + " · centre, then drag to a corner"
        "PL" -> profTool("Polyline", fx) { polyMode() } + " · tap points, tap the first to close"
        "L" -> if (!active || !hasRect) "Draw a rectangle first: write R" else { lineMode(); "Line ✓" }
        "Ex" -> if (active && extrude()) "Extrude ✓ · drag up" + (bigWarn()?.let { " · $it" } ?: "") else "Draw a rectangle first: write R"
        "WL" -> if (active && pathTool()) "Draw the sweep path" else "Draw a rectangle first: write R"
        "Y" -> if (!active) "Y works in the sketch" else if (mloft) {
            listener.begin("Sky: Loft"); straight = !straight; changed(); listener.end("Sky: Loft")
            if (straight) "Loft · Straight" else "Loft · Smooth"
        } else if (sectionsLoft()) "Loft · Smooth · through the sections" else if (allProfs().size == 1 && !hasBody()) { faceArm = true; changed(); "Loft · tap a body's face to loft from it" } else if (loftTool()) "Loft · drag up" else "Copy the rectangle first (C), then Y"
        "C" -> if (!active || hasBody()) null else if (copyRect()) "Copy ✓ · drag it out of the rectangle" else "Draw a rectangle first: write R"
        "MV" -> if (!active || allProfs().isEmpty()) null else { moveTool(); "Move · drag a sketch: along an axis, or free on its level" }
        "ML" -> if (!active) null else if (mirrorTool()) "Draw the mirror line" else "Draw a rectangle first: write R"
        "S" -> fx.save()
        "G" -> fx.open()
        "N" -> { val r = fx.newModel(); reset(); active = false; r }  // bug 2: the step is taken first (Undo brings the sketch back)
        "B" -> { if (active) { if (hasBody()) fx.detach(); reset(); active = false }; fx.box() }
        else -> null
    }

    /** What the sketch makes now (HTML build), or null. */
    fun solid(): Solid? {
        if (mloft && allProfs().size >= 2) {
            val o = loftOrder()
            val t0 = o.first().takeIf { it.face }?.frame?.copyOfRange(9, 12)
            val t1 = o.last().takeIf { it.face && o.size > 1 && it !== o.first() }?.frame?.let { f -> DoubleArray(3) { -f[9 + it] } }
            return Solid.LoftM(o, !straight, rail, t0, tangentW, t1, tangentW)
        }
        val sw = sweep
        if (sw != null && hasRect && sw.size >= 2) return Solid.Sweep(Prof(prof, pc), sw, rw, rh)
        fb?.let { f -> if (loft != 0.0 && hasRect && extra.isNotEmpty()) return Solid.Loft(Prof(prof, pc), extra[0], loft, f.T.map { it.copyOf() }, null, f.B.map { it.copyOf() }) }  // F
        if (loft != 0.0 && hasRect && extra.isNotEmpty()) return Solid.Loft(Prof(prof, pc), extra[0], loft, if (tilt != 0.0 && tiltE >= 0) topPts() else null,
            neck?.takeIf { it.r > 0 && (it.h > 0.01 || abs(it.e) > 0.01) }?.let { n -> NeckSolid(ringOf(topPts(), 48), neckRing(0.0), neckRing(if (n.h > 0.01) n.h else n.e), n.h > 0.01, n.e, ringOf(prof.map { doubleArrayOf(it[0], it[1], 0.0) }, 48)) })
        if (ext != 0.0 && allProfs().isNotEmpty()) return Solid.Prism(allProfs(), ext)
        val ax = axis ?: return null
        val a = eff()
        if (allProfs().isEmpty() || abs(a) < 1e-3 || ax.cross) return null
        return Solid.Revolve(allProfs(), ax, a, hgt)
    }

    /** The status line (HTML st.innerHTML, wording for the app). */
    /** Owner 2026-12-01 bug 1 (d): a sketch over 10 m (the view zoomed far out) is said before a body is made of it. */
    fun bigWarn(): String? {
        val L = allProfs(); if (L.isEmpty()) return null
        val w = L.maxOf { pr -> pr.p.maxOf { it[0] } } - L.minOf { pr -> pr.p.minOf { it[0] } }
        val h = L.maxOf { pr -> pr.p.maxOf { it[1] } } - L.minOf { pr -> pr.p.minOf { it[1] } }
        val e = abs(if (loft != 0.0) loft else ext)
        if (max(max(w, h), e) <= BIG_MM) return null
        return "Very large: ${num1(w / 1000)} × ${num1(h / 1000)} m${if (e > BIG_MM) " × ${num1(e / 1000)} m" else ""} · zoom in for normal sizes (Undo takes it back)"
    }
    fun status(): String {
        bigWarn()?.let { return "⚠ $it" }
        val a = eff(); val deg = abs(a) * 180 / PI; val t = abs(a) / (2 * PI)
        return when {
            skMove -> "Move · drag a sketch: along an axis (z lifts it), or free on its level"  // v3 st
            fsel != null && skMove -> "Move face · drag: the face slides in its own plane"
            fsel != null && mode == Mode.EXT -> "Ex face · drag: the face moves along its normal"
            fsel != null && ptrs.isEmpty() -> "Face selected · write Ex to push it, or M then V to slide it"
            ptrs.values.any { it.type == "fcirc" } -> "Circle on a face · drawn in the plane of the face you touched"
            tiltHold() -> "Tilt · the blue edge is the hinge · ${Math.round(tilt * 180 / PI)}°"
            tw != null -> "Loft · Tangent ×${num1(tangentW)} (drag 0..3)"
            faceArm -> "Loft · tap a body's face to loft from it"
            mloft -> "Loft · ${if (straight) "Straight" else "Smooth"} · through ${allProfs().size} sections${if (rail != null) " · with a rail" else ""} · Y again: ${if (straight) "Smooth" else "Straight"} · a stroke from a section's edge = rail"
            mode == Mode.COPY -> "Copy · touch the rectangle and drag the copy out"
            moveProf >= 0 -> "Copy · place the copy"
            mode == Mode.RECT -> "Rectangle · drag on the ground from corner to corner"
            mode == Mode.CIRCLE -> when (circN) { 6 -> "Hexagon · touch the centre and drag to a corner (turns in 15° steps)"; 4 -> "Square · touch the centre and drag to a corner"; else -> "Circle · touch the centre and drag out the radius" }
            mode == Mode.POLY -> "Polyline · tap points on the ground" + (if (pdraw.size >= 3) " · tap the first point to close" else "") + (if (pdraw.size >= 2) " · double-tap the last point to leave it open" else "")
            mode == Mode.PATH -> "Sweep · draw the path on the ground"
            mode == Mode.MIRROR -> "Mirror · draw the mirror line on the ground"
            mode == Mode.LOFT || loft != 0.0 && extDrag -> "Loft · touch the screen and drag up · Height ${num(loft)} mm"
            mode == Mode.EXT || extDrag -> "Extrude · touch the screen and drag up or down" + (if (ext != 0.0) " · Height ${num(ext)} mm" else "")
            loft != 0.0 && hasBody() -> "Loft · Height ${num(loft)} mm"
            sweep != null && hasBody() -> "Sweep · ${sweep!!.size} points"
            !hasRect -> "Hold a finger on empty space and write R (rectangle), O (circle) or PL (polyline)"
            mode == Mode.LINE -> "Line · draw the axis on the ground beside the profile"
            axis == null -> "Hold a finger on empty space and write L to draw the axis · or Ex to extrude"
            axis!!.cross -> "The axis crosses the profile: draw it outside"
            !hasBody() -> "Revolve · hold the purple axis and draw circles on empty space"
            else -> {
                val helical = abs(hgt) >= 0.05; val pitch = if (t > 0) abs(hgt) / t else 0.0; val e = extent()
                (if (helical) "Helical revolve" else "Revolve") + " · Angle ${Math.round(deg)}°" + (if (t > 1) " (${"%.2f".format(java.util.Locale.US, t)} turns)" else "") +
                    (if (helical) " · Height ${"%.1f".format(java.util.Locale.US, hgt)} · Pitch ${"%.2f".format(java.util.Locale.US, pitch)}" +
                        (if (t >= 1 && pitch < e) " < profile ${Math.round(e)} → overlaps" else "") + " · " + (if (a * hgt > 0) "Right-hand" else "Left-hand") else "") +
                    (if (!helical && abs(abs(a) - 2 * PI) < 1e-6) " · full ✓" else "")
            }
        }
    }

    /** The state as the HTML's __rv.getState() gives it, in native mm (for the tests and the emulator log). */
    fun state(): org.json.JSONObject {
        fun arr(p: DoubleArray) = org.json.JSONArray().apply { for (v in p) put(v) }
        fun pts(l: List<DoubleArray>) = org.json.JSONArray().apply { for (p in l) put(arr(p)) }
        return org.json.JSONObject().apply {
            put("prof", if (hasRect) org.json.JSONObject().put("t", ptype).put("p", pts(prof)).put("l", plabel) else org.json.JSONObject.NULL)
            put("axis", axis?.let { org.json.JSONObject().put("a", arr(it.a)).put("d", arr(it.d)).put("len", it.len).put("cross", it.cross) } ?: org.json.JSONObject.NULL)
            put("alpha", alpha); put("hgt", hgt); put("ext", ext); put("loft", loft)
            put("sweep", sweep?.let { pts(it) } ?: org.json.JSONObject.NULL)
            put("extra", org.json.JSONArray().apply { for (e in extra) put(org.json.JSONObject().put("p", pts(e.p)).put("c", arr(e.c))) })
            put("opens", org.json.JSONArray().apply { for (o in opens) put(pts(o)) })
        }
    }

    /** Owner 2026-12-01 bug 2: the whole sketch (profiles with their levels, sections, axis, Revolve / Extrude / Loft /
     *  Sweep values, the rail, on / off) as text, kept in every history step so Undo brings it back; null = empty and off. */
    fun snapshot(): String? {
        if (!active && !hasRect && extra.isEmpty() && opens.isEmpty() && axis == null) return null
        fun arr(p: DoubleArray) = org.json.JSONArray().apply { for (v in p) put(v) }
        fun pts(l: List<DoubleArray>) = org.json.JSONArray().apply { for (p in l) put(arr(p)) }
        return org.json.JSONObject().apply {
            put("active", active); put("hasRect", hasRect); put("prof", pts(prof)); put("pc", arr(pc)); put("pz", pz)
            put("rw", rw); put("rh", rh); put("ptype", ptype); put("plabel", plabel)
            put("extra", org.json.JSONArray().apply { for (e in extra) put(org.json.JSONObject().put("p", pts(e.p)).put("c", arr(e.c)).put("z", e.z).apply { e.frame?.let { put("frame", arr(it)) }; if (e.face) put("face", true) }) })
            put("opens", org.json.JSONArray().apply { for (o in opens) put(pts(o)) })
            axis?.let { put("axis", org.json.JSONObject().put("a", arr(it.a)).put("d", arr(it.d)).put("len", it.len).put("cross", it.cross)) }
            put("alpha", alpha); put("hgt", hgt); put("ext", ext); put("loft", loft)
            sweep?.let { put("sweep", pts(it)) }
            put("mloft", mloft); put("straight", straight); put("tangentW", tangentW); put("tilt", tilt); put("tiltE", tiltE)
            fb?.let { f -> put("fb", org.json.JSONObject().put("B", pts(f.B)).put("T", pts(f.T))) }
            fsel?.let { put("fsel", org.json.JSONArray().put(it.first).put(it.second)) }
            neck?.let { n -> put("neck", org.json.JSONObject().put("c", arr(n.c)).put("n", arr(n.n)).put("r", n.r).put("h", n.h).put("e", n.e)) }
            rail?.let { put("rail", pts(it)) }
        }.toString()
    }
    /** [snapshot] back (null: empty and off); a gesture or tool in progress ends. */
    fun restoreSnapshot(t: String?) {
        reset(); active = false
        if (t == null) { changed(); return }
        val o = org.json.JSONObject(t)
        fun arr(a: org.json.JSONArray) = DoubleArray(a.length()) { a.getDouble(it) }
        fun pts(a: org.json.JSONArray) = List(a.length()) { arr(a.getJSONArray(it)) }
        active = o.getBoolean("active"); hasRect = o.getBoolean("hasRect"); prof = pts(o.getJSONArray("prof")); pc = arr(o.getJSONArray("pc"))
        pz = o.getDouble("pz"); rw = o.getDouble("rw"); rh = o.getDouble("rh"); ptype = o.getString("ptype"); plabel = o.getString("plabel")
        val ex = o.getJSONArray("extra")
        for (i in 0 until ex.length()) ex.getJSONObject(i).let { e -> extra.add(Prof(pts(e.getJSONArray("p")), arr(e.getJSONArray("c")), e.getDouble("z"), e.optJSONArray("frame")?.let(::arr), e.optBoolean("face"))) }
        val op = o.getJSONArray("opens"); for (i in 0 until op.length()) opens.add(pts(op.getJSONArray(i)))
        o.optJSONObject("axis")?.let { a -> axis = Axis(arr(a.getJSONArray("a")), arr(a.getJSONArray("d")), a.getDouble("len"), a.getBoolean("cross")) }
        alpha = o.getDouble("alpha"); hgt = o.getDouble("hgt"); ext = o.getDouble("ext"); loft = o.getDouble("loft")
        sweep = o.optJSONArray("sweep")?.let { pts(it) }
        mloft = o.getBoolean("mloft"); straight = o.getBoolean("straight"); rail = o.optJSONArray("rail")?.let { pts(it) }; tangentW = o.optDouble("tangentW", 1.0); tilt = o.optDouble("tilt", 0.0); tiltE = o.optInt("tiltE", -1)
        fb = o.optJSONObject("fb")?.let { f -> Fb(pts(f.getJSONArray("B")).toMutableList(), pts(f.getJSONArray("T")).toMutableList()) }
        fsel = o.optJSONArray("fsel")?.let { it.getString(0) to it.getInt(1) }
        neck = o.optJSONObject("neck")?.let { n -> Neck(arr(n.getJSONArray("c")), arr(n.getJSONArray("n")), n.getDouble("r"), n.optDouble("h"), n.optDouble("e")) }
        changed()
    }

    /** HTML __rv.setState with the HTML's getState() (proto units): the golden check rebuilds the HTML's solids natively. */
    fun setHtmlState(o: org.json.JSONObject) {
        fun n2(a: org.json.JSONArray) = doubleArrayOf(a.getDouble(0), -a.getDouble(2))
        fun pts(a: org.json.JSONArray) = List(a.length()) { n2(a.getJSONArray(it)) }
        reset(); active = true
        val pr = o.optJSONObject("prof")
        if (pr != null) {
            if (pr.getString("t") == "rect") { val p = pts(pr.getJSONArray("p")); setRect(p[0], p[2]) } else setProf(pts(pr.getJSONArray("p")), pr.getString("t"), pr.optString("l"))
        }
        o.optJSONArray("extra")?.let { ex -> for (i in 0 until ex.length()) { val e = ex.getJSONObject(i); extra.add(Prof(pts(e.getJSONArray("p")), n2(e.getJSONArray("c")))) } }
        o.optJSONObject("axis")?.let { ax -> val d = n2(ax.getJSONArray("d")); axis = Axis(n2(ax.getJSONArray("a")), fixZero(d), ax.getDouble("len"), false).also { it.cross = crossAx(it.d, it.a) } }
        alpha = o.optDouble("alpha", 0.0); hgt = o.optDouble("hgt", 0.0); ext = o.optDouble("ext", 0.0); loft = o.optDouble("loft", 0.0)
        sweep = o.optJSONArray("sweep")?.let { pts(it) }
        changed()
    }

    companion object {
        /** v3 AXC in native axes: x (red), z (green, up), y (blue; the HTML's +z is native -y). */
        val AXC = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(0.0, -1.0, 0.0))
        val AXN = arrayOf("x", "z", "y")
        const val BIG_MM = 10000.0
        val AXCOL = longArrayOf(0xFFE5484D, 0xFF46C26B, 0xFF4F9CF0)
        /** HTML inPoly on screen points. */
        fun inPoly(P: List<DoubleArray>, x: Double, y: Double): Boolean {
            var ins = false; var j = P.size - 1
            for (i in P.indices) { val a = P[i]; val b = P[j]; if ((a[1] > y) != (b[1] > y) && x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) ins = !ins; j = i }
            return ins
        }
        /** HTML pcen: the average of the points. */
        fun pcen(p: List<DoubleArray>) = DoubleArray(2) { k -> p.sumOf { it[k] } / p.size }
        /** JS +v.toFixed(1): one decimal, no trailing .0. */
        fun num1(v: Double): String { val r = Math.round(v * 10) / 10.0; return if (r == Math.floor(r)) "%d".format(r.toLong()) else "%.1f".format(java.util.Locale.US, r) }

        /** JavaScript's Math.round (halves go up). */
        fun jsRound(v: Double) = floor(v + 0.5)
        private val SQRT2 = Math.sqrt(2.0)
        private fun fix3(v: Double) = round(v * 1000) / 1000
        private fun fixZero(d: DoubleArray) = DoubleArray(d.size) { if (d[it] == 0.0) 0.0 else d[it] }
        fun num(v: Double): String { val r = round(v * 100) / 100; return if (r == floor(r)) r.toLong().toString() else r.toString() }

        /** HTML ngon on the native ground (its angle t is on the HTML's (x, z): z = -y). */
        fun ngon(c: DoubleArray, r: Double, n: Int, a0: Double) = List(n) { i -> val t = a0 + i.toDouble() / n * 2 * PI; doubleArrayOf(c[0] + r * cos(t), c[1] - r * sin(t)) }
        /** HTML circPts: 48 points. */
        fun circPts(c: DoubleArray, r: Double) = List(48) { i -> val t = -i / 48.0 * 2 * PI; doubleArrayOf(c[0] + r * cos(t), c[1] - r * sin(t)) }
        fun nlabel(n: Int, r: Double): String {
            val a = round(2 * r * sin(PI / n) * 100) / 100
            return if (n == 6) "side ${num(a)} · across flats ${num(2 * r * cos(PI / 6))} mm" else "${num(a)} × ${num(a)} mm"
        }
        /** HTML revolve segments (the live build): 64 per turn, 6 at least. */
        fun segs(a: Double) = max(6, min(1600, ceil(abs(a) / (2 * PI) * 64).toInt()))
    }
}

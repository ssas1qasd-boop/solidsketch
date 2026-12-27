package com.solidsketchapp.app

import android.opengl.GLES30
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * The Line, Polyline, Rectangle and Circle tools of the native Editor and the sketch's closed regions (milestone 5,
 * steps 5.2 to 5.4), as in the web build (reference/solidsketch_v25.html: lineTap, sketchTap, beginDraw/moveDraw/endDraw,
 * undoLine, undoPoint, clearSketch, dimSegment, setLastLineLength, setLastPolyLength, setCircleRadius,
 * syncLines/syncDrawing, syncRegions). The lines, circles and regions live in sscore ([SsSketch]); this class keeps
 * only ids, the state of the stroke being drawn and the selected region. Points are plane coordinates (u, v) in mm.
 *
 * Difference from the web build (owner, 2026-10-19): every shape is kept. The web build has one current shape, so a
 * second rectangle or circle replaced the first; here a new one is added and the earlier ones stay.
 */
class SketchTools(private val toast: (String) -> Unit) {
    val sketch = SsSketch.create()
    var tool = SELECT
        set(value) {
            if (field != value) {
                drawing = null
                lineStart = null
                pending = null
                current = null
                clearEditSelection()
                if (value == EDIT) release()
            }
            field = value
        }
    var gridSnap = true

    /** Set before every touch from the view: snap distance and grid step in mm. */
    var tol = 1.0
    var grid = 0.5

    // Line tool: the open chain's start (web: S.lineStart) and the last placed line (web: S.lastLine)
    var lineStart: DoubleArray? = null
        private set
    private var lastLine = 0

    // Polyline (web: S.sketch, S.sketchClosed): its shape, its lines in order, a first point placed before any line
    private var polyShape = 0
    private val polyLines = mutableListOf<Int>()
    private var polyFirst: DoubleArray? = null
    private var polyClosing = 0  // the line back to the first point, once closed

    // Rectangle and Circle: the first corner or the centre tapped so far (web: S.sketch = [p]), and the shape just
    // placed, which Undo point, Cancel and the diameter label work on
    private var pending: DoubleArray? = null
    /** The rectangle (its corner a and 4 line ids) or circle (its id) placed last with the current tool. */
    private class Placed(val first: DoubleArray, val lines: IntArray, val circle: Int)
    private var current: Placed? = null

    /** The stroke being dragged (web: S.drawing). */
    class Drawing(val start: DoubleArray, var end: DoubleArray)
    var drawing: Drawing? = null
        private set

    /** The last snap: its point, kind and when its label disappears (null: while drawing). */
    class SnapTip(val p: DoubleArray, val kind: Int, val untilMs: Long?)
    var snapTip: SnapTip? = null
    private var lastSnap = SsSketch.NONE

    /** A drawing tool is on (Line, Polyline, Rectangle, Circle). */
    val sketchTool get() = tool == LINE || tool == POLYLINE || tool == RECT || tool == CIRCLE
    /** A drawing tool or Edit sketch is on (web: isSketchTool): the grid lies on the sketch plane. */
    val onSketch get() = sketchTool || tool == EDIT

    /** A closed region (sscore ss_sketch_regions): loops[0] the outline, then holes (x, y pairs); triangles 6 per. */
    class Region(val area: Double, val point: DoubleArray, val loops: List<DoubleArray>, val tris: DoubleArray)

    // the regions, found again only when the sketch changed (its version), and the selected one by its inside point
    private var regionsHandle = 0L
    private var regionsVersion = -1
    private var regionList = emptyList<Region>()
    private var selectedAt: DoubleArray? = null

    /** The sketch's closed regions (web: regionCache), up to date. */
    fun regions(): List<Region> {
        val v = SsSketch.version(sketch)
        if (v == regionsVersion && regionsHandle != 0L) return regionList
        if (regionsHandle != 0L) SsSketch.regionsFree(regionsHandle)
        regionsHandle = SsSketch.regions(sketch)
        regionsVersion = v
        val d = SsSketch.regionsData(regionsHandle)
        val out = ArrayList<Region>()
        var k = 1
        repeat(d[0].toInt()) {
            val area = d[k]
            val point = doubleArrayOf(d[k + 1], d[k + 2])
            val nLoops = d[k + 3].toInt()
            k += 4
            val loops = ArrayList<DoubleArray>()
            repeat(nLoops) {
                val n = d[k].toInt()
                loops.add(d.copyOfRange(k + 1, k + 1 + 2 * n))
                k += 1 + 2 * n
            }
            val nt = d[k].toInt()
            out.add(Region(area, point, loops, d.copyOfRange(k + 1, k + 1 + 6 * nt)))
            k += 1 + 6 * nt
        }
        regionList = out
        return out
    }

    /** The selected region's index, or -1. The only region is selected while a sketch tool is on (web: syncRegions). */
    fun selectedRegion(): Int {
        val regs = regions()
        if (sketchTool && regs.size == 1) return 0
        val at = selectedAt ?: return -1
        val i = SsSketch.regionAt(regionsHandle, at[0], at[1])
        if (i < 0) selectedAt = null  // the region changed under it: nothing selected
        return i
    }

    /** Region i extruded on [plane] (origin, u, v, n) from offset [from] to [to]: a mesh handle, or 0 (SsNative.lastError
     *  says why). */
    fun extrudeRegion(i: Int, plane: DoubleArray, from: Double, to: Double): Long {
        regions()
        return SsSketch.extrude(regionsHandle, i, plane, from, to)
    }

    /** The sketch plane's face (step 5.7): its loops, whose edges snap and split regions, or null; and where the world
     *  origin lies on the plane, or null if it is not on it. */
    fun setFace(loops: DoubleArray?, origin: DoubleArray?) {
        SsSketch.setFace(sketch, loops)
        SsSketch.setOrigin(sketch, origin)
    }

    /** The region under plane point [p], or -1 (step 6.2: a tap or press in Select). */
    fun regionIndexAt(p: DoubleArray): Int {
        regions()
        return SsSketch.regionAt(regionsHandle, p[0], p[1])
    }

    /** Region [i]'s triangles in world coordinates (step 6.2: the press highlight). */
    fun regionFill(i: Int, toWorld: (Double, Double) -> FloatArray): FloatArray {
        val r = regions().getOrNull(i) ?: return FloatArray(0)
        val out = ArrayList<Float>()
        for (k in 0 until r.tris.size / 2) out.addAll(toWorld(r.tris[2 * k], r.tris[2 * k + 1]).toList())
        return out.toFloatArray()
    }

    /** No region selected (web: S.selRegion = -1, when a body or nothing is selected instead). */
    fun clearRegion() {
        selectedAt = null
    }

    /** Select tool: a tap inside a region selects it, a second tap deselects it, a tap outside clears (web). Returns
     *  whether the tap was inside a region. */
    fun selectTap(p: DoubleArray): Boolean {
        regions()
        val i = SsSketch.regionAt(regionsHandle, p[0], p[1])
        selectedAt = if (i < 0 || i == selectedRegion()) null else regionList[i].point
        return i >= 0
    }
    val polyClosed get() = polyClosing != 0

    /** The polyline's points (without the closing line). */
    fun polyPoints(): List<DoubleArray> {
        val first = polyFirst ?: return emptyList()
        val out = mutableListOf(first)
        for (id in polyLines) SsSketch.line(sketch, id)?.let { out.add(doubleArrayOf(it[2], it[3])) }
        return out
    }

    fun lineCount() = loose().size

    /** Undo point and Cancel apply (web: the Rectangle and Circle panel shows them while S.sketch has points). */
    val shapeStarted get() = pending != null || current != null
    /** A first corner (or a circle's centre) is down and the shape is not made yet (web: !S.sketchClosed while drawing a shape). */
    val shapePending get() = pending != null
    /** A rectangle or circle just made and nothing new started (web: S.sketchClosed with its points). */
    val shapeReady get() = pending == null && current != null

    /** The Line tool's lines (shape 0), in order: id, ax, ay, bx, by. */
    private fun loose(): List<DoubleArray> {
        val all = SsSketch.lines(sketch)
        return (0 until all.size / 6).filter { all[it * 6 + 1] == 0.0 }
            .map { doubleArrayOf(all[it * 6], all[it * 6 + 2], all[it * 6 + 3], all[it * 6 + 4], all[it * 6 + 5]) }
    }

    /** The point the current stroke continues from (web: strokeAnchor). */
    private fun strokeAnchor(): DoubleArray? =
        lineStart ?: if (tool == POLYLINE && !polyClosed) polyPoints().lastOrNull() else null

    /** Snaps a plane point (web: snapPoint). */
    fun snap(p: DoubleArray, anchor: DoubleArray? = null): DoubleArray {
        val r = SsSketch.snap(sketch, p[0], p[1], tol, if (gridSnap) grid else 0.0, anchor ?: strokeAnchor(), lineStart)
        lastSnap = r[2].toInt()
        return doubleArrayOf(r[0], r[1])
    }

    private fun showTip(p: DoubleArray, ms: Long?) {
        snapTip = if (lastSnap == SsSketch.NONE || lastSnap == SsSketch.GRID) null
                  else SnapTip(p, lastSnap, ms?.let { android.os.SystemClock.uptimeMillis() + it })
    }

    // ---- M9 items 1-3: Arc and Trim (web startArc / arcTap / startTrim / trimAt); Line Type ▾ switches Line and Arc ----
    var mode = 0  // 0 none, MODE_ARC, MODE_TRIM
    val arcPts = mutableListOf<DoubleArray>()
    fun startArc() { mode = MODE_ARC; arcPts.clear(); lineStart = null; toast("Tap the arc start point") }

    // Curve (scene tools): every tap is a point of one smooth curve; a second tap on the last point makes it a corner, a tap
    // on the first point closes the curve. The curve is redrawn as straight pieces after every tap.
    val curPts = mutableListOf<DoubleArray>()
    private val curCorner = HashSet<Int>()
    private val curIds = mutableListOf<Int>()
    fun startCurve() { endModes(); mode = MODE_CURVE; lineStart = null; toast("Curve · tap its first point") }
    /** Is the next tap the first of a new curve (its undo step)? Also after an Undo took the curve away. */
    fun curveFresh() = curPts.isEmpty() || curIds.any { SsSketch.line(sketch, it) == null }
    /** Points tapped so far of the curve that is open. */
    fun curvePoints() = if (curveFresh()) 0 else curPts.size

    /** A tap of Curve: [near] = how close (plane mm) counts as the same point, [grid] = the points' step. */
    fun curveTap(p: DoubleArray, near: Double, grid: Double): String {
        if (curveFresh()) { curPts.clear(); curCorner.clear(); curIds.clear() }
        val q = DoubleArray(2) { Math.round(p[it] / grid) * grid }
        fun at(i: Int) = hypot(p[0] - curPts[i][0], p[1] - curPts[i][1]) <= near
        val close = curPts.size > 2 && at(0)
        val last = curPts.size - 1
        val sharp = !close && last >= 0 && at(last)
        if (sharp) curCorner.add(last) else if (!close) curPts.add(q)
        for (i in curIds) SsSketch.removeLine(sketch, i)
        curIds.clear()
        val c = SketchOps.curve(curPts, curCorner, close)
        for (i in 0 until if (close) c.size else c.size - 1) { val a = c[i]; val b = c[(i + 1) % c.size]; curIds.add(SsSketch.addLine(sketch, a[0], a[1], b[0], b[1], 0)) }
        lastLine = 0
        if (close) { SketchOps.inside(c)?.let { selectedAt = it }; curPts.clear(); curCorner.clear(); curIds.clear(); return "Curve closed · tap the next one, or Done" }
        return if (sharp) "Corner" else "${curPts.size} · tap the next point · the same point again = a corner · the first point = close"
    }
    fun startTrim() { mode = MODE_TRIM; arcPts.clear(); lineStart = null; toast("Tap the piece of a line to cut away") }
    fun endModes() { mode = 0; arcPts.clear(); curPts.clear(); curCorner.clear(); curIds.clear(); symPicks.clear(); mirLines.clear(); mirAxis = null }

    // ---- M9 items 4-6: Symmetry, Lock (web SY, x24Lock), Mirror sketch lines (web: Mirror ① lines ② mirroring line) ----
    private val locked = HashSet<Pair<Long, Long>>()
    private fun pk(x: Double, y: Double) = Math.round(x * 1e6) to Math.round(y * 1e6)
    fun isLocked(x: Double, y: Double) = pk(x, y) in locked
    fun lockedPoints(): List<DoubleArray> = locked.map { doubleArrayOf(it.first / 1e6, it.second / 1e6) }
    val symPicks = mutableListOf<DoubleArray>()
    val mirLines = mutableListOf<Int>()
    var mirAxis: DoubleArray? = null
    var mirPickAxis = false
    var mirKeep = true
    fun startSymmetry() { endModes(); mode = MODE_SYM; lineStart = null }
    fun startMirror() { endModes(); mode = MODE_MIRROR; mirPickAxis = false; lineStart = null }

    /** Moves the point [a] (and every line end on it) to [b], without snapping. */
    private fun movePoint(a: DoubleArray, b: DoubleArray) {
        val d = SsSketch.dragPoint(sketch, a[0], a[1])
        if (d == 0L) return
        SsSketch.dragTo(d, b[0], b[1], 0.0, 0.0)
        SsSketch.dragFree(d)
    }

    /** web syTap: the line to copy, the line to make symmetric, then the symmetry line. Null: no line there. */
    fun symTap(q: DoubleArray, tol: Double): String? {
        val segs = lineList().map { doubleArrayOf(it[1], it[2], it[3], it[4]) }
        val i = SketchOps.nearest(segs, q, tol)
        if (i < 0) return null
        symPicks.add(segs[i])
        if (symPicks.size < 3) return listOf("Symmetry · tap the line to make symmetric", "Symmetry · tap the symmetry line")[symPicks.size - 1]
        val (ref, tgt, ax) = symPicks.toList()
        symPicks.clear()
        val to = SketchOps.symmetric(ref, tgt, ax)
        if ((isLocked(tgt[0], tgt[1]) && hypot(tgt[0] - to[0], tgt[1] - to[1]) > 1e-9) ||
            (isLocked(tgt[2], tgt[3]) && hypot(tgt[2] - to[2], tgt[3] - to[3]) > 1e-9)) { mode = 0; return "A locked point would have to move" }
        val far = doubleArrayOf(1e9, 1e9)
        movePoint(doubleArrayOf(tgt[0], tgt[1]), far)
        movePoint(doubleArrayOf(tgt[2], tgt[3]), doubleArrayOf(to[2], to[3]))
        movePoint(far, doubleArrayOf(to[0], to[1]))
        mode = 0
        return "Symmetry constraint applied"
    }

    /** web x24Lock: the selected point or line is locked (or unlocked again). */
    fun lockSelected(): String {
        selPoint?.let { p -> val k = pk(p[0], p[1]); return if (locked.remove(k)) "Unlocked point" else { locked.add(k); "Locked point" } }
        if (selLine != 0) {
            val l = SsSketch.line(sketch, selLine) ?: return "Lock · tap a point or a line first"
            val a = pk(l[0], l[1]); val b = pk(l[2], l[3])
            return if (a in locked && b in locked) { locked.remove(a); locked.remove(b); "Unlocked line" } else { locked.add(a); locked.add(b); "Locked line" }
        }
        return "Lock · tap a point or a line first"
    }

    /** Mirror: taps pick lines (or the axis once "Select mirror line" is on). */
    fun mirTap(q: DoubleArray, tol: Double): String? {
        val ls = lineList()
        val i = SketchOps.nearest(ls.map { doubleArrayOf(it[1], it[2], it[3], it[4]) }, q, tol)
        if (i < 0) return null
        val id = ls[i][0].toInt()
        if (mirPickAxis) { mirAxis = doubleArrayOf(ls[i][1], ls[i][2], ls[i][3], ls[i][4]); mirLines.remove(id); mirPickAxis = false; return "Mirroring line set · Done mirrors the lines" }
        if (!mirLines.remove(id)) mirLines.add(id)
        return null
    }

    /** web: Done: the picked lines mirrored across the axis (the originals kept or not). */
    fun mirDone(): String {
        val ax = mirAxis ?: return "Select mirroring line"
        if (mirLines.isEmpty()) return "Mirror · draw some lines first"
        var n = 0
        for (id in mirLines.toList()) {
            val l = SsSketch.line(sketch, id) ?: continue
            val m = SketchOps.mirror(l, ax)
            if (!mirKeep) SsSketch.removeLine(sketch, id)
            SsSketch.addLine(sketch, m[0], m[1], m[2], m[3], 0)
            n++
        }
        endModes()
        return "Mirrored $n line${if (n == 1) "" else "s"}"
    }

    /** Edit sketch refuses to drag a locked point (web: "That end is locked", "Both ends are locked"). */
    private fun lockRefusal(h: Hit): String? {
        if (locked.isEmpty()) return null
        if (h.kind == SsSketch.DRAG_POINT) return if (isLocked(h.p[0], h.p[1])) "That end is locked" else null
        if (h.kind == SsSketch.DRAG_LINE) {
            val l = SsSketch.line(sketch, h.id) ?: return null
            val a = isLocked(l[0], l[1]); val b = isLocked(l[2], l[3])
            return if (a && b) "Both ends are locked" else if (a || b) "That end is locked" else null
        }
        return null
    }

    /** web arcTap: start, end, then a point the arc passes through; the arc is added as straight lines (one undo step). */
    fun arcTap(p: DoubleArray): String {
        val q = snap(p)
        arcPts.add(q)
        if (arcPts.size < 3) return if (arcPts.size == 1) "Tap the arc end point" else "Tap a point the arc passes through"
        val segs = SketchOps.arcSegs(arcPts[0], arcPts[1], arcPts[2])
        arcPts.clear()
        if (segs == null) return "Those points are in a line — tap a point off the line for the curve"
        for (g in segs) SsSketch.addLine(sketch, g[0], g[1], g[2], g[3], 0)
        lastLine = 0
        return "Arc added · tap the next start point, or Done"
    }

    /** web trimAt: the tapped piece of a line is cut back to the nearest crossings; [tol] in plane mm. Null: no line there. */
    fun trimAt(q: DoubleArray, tol: Double): String? {
        val ls = lineList()
        val segs = ls.map { doubleArrayOf(it[1], it[2], it[3], it[4]) }
        val i = SketchOps.nearest(segs, q, tol)
        if (i < 0) return null
        val keep = SketchOps.trimPieces(segs, i, q)
        SsSketch.removeLine(sketch, ls[i][0].toInt())
        for (g in keep) SsSketch.addLine(sketch, g[0], g[1], g[2], g[3], 0)
        lastLine = 0
        return if (keep.isNotEmpty()) "Trimmed back to the crossing" else "Line removed"
    }

    /** M9 item 9: web makePathFromSketch: the chain of lines through the selected line (or the longest chain) as a path,
     *  in plane mm; those lines leave the sketch. Null: no line. */
    fun takePath(): SketchOps.Chain? {
        val ls = lineList()
        if (ls.isEmpty()) return null
        val segs = ls.map { doubleArrayOf(it[1], it[2], it[3], it[4]) }
        val seed = ls.indexOfFirst { it[0].toInt() == selLine }
        val ch = if (seed >= 0) SketchOps.chain(segs, seed) else segs.indices.map { SketchOps.chain(segs, it) }.maxByOrNull { it.pts.size }!!
        for (i in ch.used) SsSketch.removeLine(sketch, ls[i][0].toInt())
        selLine = 0
        lastLine = 0
        return ch
    }

    /** A tap on the plane at p (unsnapped). */
    fun tap(p: DoubleArray) {
        val sp = snap(p)
        showTip(sp, TIP_MS)
        when (tool) {
            LINE -> lineTap(sp)
            POLYLINE -> polylineTap(sp)
            RECT, CIRCLE -> shapeTap(sp)
        }
    }

    private fun lineTap(p: DoubleArray) {
        val s = lineStart
        when {
            s == null -> lineStart = p
            same(p, s) -> { lineStart = null; snapTip = null }  // tap the start again = finish
            else -> {
                val id = SsSketch.addLine(sketch, s[0], s[1], p[0], p[1], 0)
                if (id != 0) lastLine = id
                lineStart = p
            }
        }
    }

    private fun polylineTap(p: DoubleArray) {
        newPolylineIfClosed()
        val pts = polyPoints()
        if (pts.size >= 3 && hypot(p[0] - pts[0][0], p[1] - pts[0][1]) < CLOSE_MM) close()
        else if (pts.isEmpty() || !same(pts.last(), p)) addPolyPoint(p)
    }

    /** A closed polyline stays in the sketch; the next point starts a new one (every shape is kept). */
    private fun newPolylineIfClosed() {
        if (!polyClosed) return
        polyLines.clear()
        polyClosing = 0
        polyFirst = null
    }

    private fun addPolyPoint(p: DoubleArray) {
        val last = polyPoints().lastOrNull()
        if (last == null) {
            polyShape = SsSketch.newShape(sketch)
            polyFirst = p
        } else {
            val id = SsSketch.addLine(sketch, last[0], last[1], p[0], p[1], polyShape)
            if (id != 0) polyLines.add(id)
        }
    }

    private fun close() {
        val pts = polyPoints()
        if (pts.size < 3 || polyClosed) return
        val last = pts.last()
        polyClosing = SsSketch.addLine(sketch, last[0], last[1], pts[0][0], pts[0][1], polyShape)
    }

    /** Close profile (web: chip, with 3 points or more). */
    fun closeProfile() = close()

    /** Rectangle: first corner, then the opposite corner. Circle: centre, then a point on the circle (web: sketchTap). */
    private fun shapeTap(p: DoubleArray) {
        val a = pending
        if (a == null) {
            pending = p
            return
        }
        if (place(a, p, CIRCLE_TAP_MIN)) pending = null
    }

    /** Adds the rectangle a-b or the circle centred on a through b; false if it would have no size (web: nothing). */
    private fun place(a: DoubleArray, b: DoubleArray, minRadius: Double): Boolean {
        if (tool == RECT) {
            val ids = SsSketch.addRect(sketch, a[0], a[1], b[0], b[1]) ?: return false
            current = Placed(a, ids.copyOfRange(1, 5), 0)
            return true
        }
        val r = hypot(b[0] - a[0], b[1] - a[1])
        if (!(r > minRadius)) return false
        val id = SsSketch.addCircle(sketch, a[0], a[1], r, SsSketch.newShape(sketch))
        if (id == 0) return false
        current = Placed(a, IntArray(0), id)
        return true
    }

    fun beginDraw(p: DoubleArray) {
        val start = snap(p)
        drawing = Drawing(start, start)
        showTip(start, null)
    }

    fun moveDraw(p: DoubleArray) {
        val d = drawing ?: return
        d.end = snap(p, d.start)
        showTip(d.end, null)
    }

    fun cancelDraw() {
        drawing = null
        snapTip = null
    }

    fun endDraw() {
        val d = drawing ?: return
        drawing = null
        val a = d.start
        val b = d.end
        if (hypot(b[0] - a[0], b[1] - a[1]) < 1e-9) { snapTip = null; return }
        showTip(b, TIP_MS)
        when (tool) {
            LINE -> {
                val id = SsSketch.addLine(sketch, a[0], a[1], b[0], b[1], 0)
                if (id != 0) lastLine = id
                lineStart = null
            }
            POLYLINE -> {
                newPolylineIfClosed()
                val last = polyPoints().lastOrNull()
                if (last == null || !same(last, a)) addPolyPoint(a)
                val pts = polyPoints()
                if (pts.size >= 3 && same(b, pts[0])) close() else addPolyPoint(b)
            }
            RECT, CIRCLE -> {
                pending = null  // a drag makes a whole shape; a corner or centre tapped before is dropped (web)
                place(a, b, 0.0)
            }
        }
    }

    // ---- Line tool panel (web: Finish line, Undo line, Clear lines) ----
    fun finishLine() {
        lineStart = null
    }

    fun undoLine() {
        val last = loose().lastOrNull()
        val s = lineStart
        if (s != null && last != null && same(doubleArrayOf(last[3], last[4]), s)) {
            SsSketch.removeLine(sketch, last[0].toInt())
            lineStart = doubleArrayOf(last[1], last[2])
        } else if (s != null) lineStart = null
        else if (last != null) SsSketch.removeLine(sketch, last[0].toInt())
        lastLine = 0
    }

    fun clearLines() {
        for (l in loose()) SsSketch.removeLine(sketch, l[0].toInt())
        lineStart = null
        lastLine = 0
    }

    // ---- Polyline panel (web: Close profile, Undo point, Cancel) ----
    fun undoPoint() {
        if (tool == RECT || tool == CIRCLE) return undoShapePoint()
        if (polyClosed) {
            SsSketch.removeLine(sketch, polyClosing)
            polyClosing = 0
        } else if (polyLines.isNotEmpty()) SsSketch.removeLine(sketch, polyLines.removeAt(polyLines.size - 1))
        else polyFirst = null
    }

    fun cancelPolyline() {
        for (id in polyLines) SsSketch.removeLine(sketch, id)
        if (polyClosing != 0) SsSketch.removeLine(sketch, polyClosing)
        polyLines.clear()
        polyClosing = 0
        polyFirst = null
    }

    // ---- Rectangle and Circle panel (web: Undo point, Cancel) ----
    /** A placed shape goes back to its first corner or centre; a tapped corner or centre is removed (web: undoPoint). */
    private fun undoShapePoint() {
        val c = current
        if (c != null) {
            removeCurrent(c)
            pending = c.first
        } else pending = null
    }

    /** Removes the shape just placed, or the corner or centre tapped so far (web: clearSketch). */
    fun cancelShape() {
        current?.let { removeCurrent(it) }
        pending = null
    }

    private fun removeCurrent(c: Placed) {
        for (id in c.lines) SsSketch.removeLine(sketch, id)
        if (c.circle != 0) SsSketch.removeCircle(sketch, c.circle)
        current = null
    }

    /** Everything, when the plane changes. */
    fun clearAll() {
        cancelReshape()
        clearEditSelection()
        SsSketch.clear(sketch)
        polyLines.clear()
        polyClosing = 0
        polyFirst = null
        lineStart = null
        lastLine = 0
        pending = null
        current = null
        drawing = null
        snapTip = null
        selectedAt = null
    }

    /**
     * Undo / Redo (step 6.1; web: restore): the sketch becomes a copy of [src] and the line chain starts at [start]; the
     * stroke, the polyline or shape in progress, the reshape and the selection start over (web: S.drawing = null,
     * S.lastLine = -1, S.selRegion = -1 …). The regions are found again (the sketch's version moved on).
     */
    fun restore(src: Long, start: DoubleArray?) {
        cancelReshape()
        clearEditSelection()
        SsSketch.assign(sketch, src)
        release()
        lineStart = start?.copyOf()
        pending = null
        drawing = null
        snapTip = null
        selectedAt = null
    }

    /** Every line and circle as straight segments (ax, ay, bx, by), circles as [CIRCLE_SEG]-gons, for a kept sketch. */
    fun segments(): List<DoubleArray> = segmentsOf(sketch)

    /**
     * A size shown on the sketch (web: dimSegment); [edit] is set when tapping it can type a new size, [title] names
     * that dialog. [radius]: a is a circle's centre and b a point on it; the label shows R while dragging and the
     * diameter afterwards (web). [away]: the dimension line goes on the side of a-b away from this point (a
     * rectangle's centre), so a rectangle's labels sit outside it. [pair]: the field also takes "width x height".
     */
    class Dim(val a: DoubleArray, val b: DoubleArray, val live: Boolean, val edit: ((Double) -> Unit)?,
              val radius: Boolean = false, val title: String = "Length", val away: DoubleArray? = null,
              val pair: ((Double, Double) -> Unit)? = null, val plain: Boolean = false)

    /** Every size shown now: the line, side, radius or diameter being drawn or placed last; width and height of a
     *  rectangle; the side lengths of the shape being edited ([plain]: a label by the side, no dimension line). */
    fun dimensions(): List<Dim> {
        editDims()?.let { return it }
        drawing?.let {
            if (tool == CIRCLE) return listOf(Dim(it.start, it.end, true, null, radius = true))
            if (tool == RECT) return rectDims(it.start, it.end, true)
            return listOf(Dim(it.start, it.end, true, null))
        }
        if (tool == LINE && lastLine != 0) {
            val l = SsSketch.line(sketch, lastLine) ?: return emptyList()
            return listOf(Dim(doubleArrayOf(l[0], l[1]), doubleArrayOf(l[2], l[3]), false, ::setLastLineLength))
        }
        if (tool == POLYLINE) {
            val pts = polyPoints()
            if (pts.size < 2) return emptyList()
            if (polyClosed) return listOf(Dim(pts.last(), pts[0], false, null))
            return listOf(Dim(pts[pts.size - 2], pts.last(), false, ::setLastPolyLength))
        }
        if (tool == RECT) {
            val (a, b) = rectCorners() ?: return emptyList()
            return rectDims(a, b, false)
        }
        if (tool == CIRCLE) {
            val id = current?.circle ?: return emptyList()
            val c = SsSketch.circle(sketch, id) ?: return emptyList()
            val k = c[2] * Math.sqrt(0.5)  // web: the radius drawn at 45 degrees
            return listOf(Dim(doubleArrayOf(c[0], c[1]), doubleArrayOf(c[0] + k, c[1] + k), false,
                { d -> setCircleRadius(d / 2) }, radius = true, title = "Diameter"))
        }
        return emptyList()
    }

    /**
     * Width on the side from corner a and height on the side from (bx, ay), both placed outside the rectangle. The web
     * build shows only the width while drawing and nothing afterwards; the owner asked for both, tappable (m5.3b).
     */
    private fun rectDims(a: DoubleArray, b: DoubleArray, live: Boolean): List<Dim> {
        val corner = doubleArrayOf(b[0], a[1])
        val centre = doubleArrayOf((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
        val both: ((Double, Double) -> Unit)? = if (live) null else { w, h -> setRectSize(w, h) }
        return listOf(
            Dim(a, corner, live, if (live) null else { w -> setRectSize(w, null) }, title = "Width", away = centre, pair = both),
            Dim(corner, b, live, if (live) null else { h -> setRectSize(null, h) }, title = "Height", away = centre, pair = both))
    }

    /** The rectangle placed last: its first corner a and the opposite corner b. */
    private fun rectCorners(): Pair<DoubleArray, DoubleArray>? {
        val c = current ?: return null
        if (c.lines.size != 4) return null
        val side = SsSketch.line(sketch, c.lines[1]) ?: return null  // (bx, ay) -> b
        return Pair(c.first, doubleArrayOf(side[2], side[3]))
    }

    /**
     * New width and/or height for the rectangle placed last. Corner a stays and the sides keep their directions, so
     * the far sides move (web: setSkLength on a rectangle, Edit sketch).
     */
    private fun setRectSize(w: Double?, h: Double?) {
        val c = current ?: return
        val (a, b) = rectCorners() ?: return
        val bx = if (w != null) a[0] + (if (b[0] < a[0]) -w else w) else b[0]
        val by = if (h != null) a[1] + (if (b[1] < a[1]) -h else h) else b[1]
        val p = listOf(a, doubleArrayOf(bx, a[1]), doubleArrayOf(bx, by), doubleArrayOf(a[0], by), a)
        for (k in 0 until 4) SsSketch.setLine(sketch, c.lines[k], p[k][0], p[k][1], p[k + 1][0], p[k + 1][1])
        toast("Size set to ${fmtNum(kotlin.math.abs(bx - a[0]))} x ${fmtDim(kotlin.math.abs(by - a[1]))}")
    }

    private fun setLastLineLength(length: Double) {
        val l = SsSketch.line(sketch, lastLine) ?: return
        val end = SsSketch.withLength(l[0], l[1], l[2], l[3], length) ?: return
        val s = lineStart
        if (s != null && same(s, doubleArrayOf(l[2], l[3]))) lineStart = end  // the chain goes on from the new end
        SsSketch.setLine(sketch, lastLine, l[0], l[1], end[0], end[1])
        toast("Length set to ${fmtDim(length)}")
    }

    private fun setLastPolyLength(length: Double) {
        val id = polyLines.lastOrNull() ?: return
        val l = SsSketch.line(sketch, id) ?: return
        val end = SsSketch.withLength(l[0], l[1], l[2], l[3], length) ?: return
        SsSketch.setLine(sketch, id, l[0], l[1], end[0], end[1])
        toast("Length set to ${fmtDim(length)}")
    }

    private fun setCircleRadius(r: Double) {
        val id = current?.circle ?: return
        val c = SsSketch.circle(sketch, id) ?: return
        if (SsSketch.setCircle(sketch, id, c[0], c[1], r)) toast("Radius set to ${fmtDim(r)}")
    }

    // ---- Edit sketch (step 5.6; web: the Edit tool, sketchReshapeAt, vertexAt, lineAt, circleCentreAt, circleEdgeAt,
    // holeAt, the line / vertex / circle drags, placeSkLengths, Delete line / point / shape / circle) ----

    /** What a press would reshape: a drag kind (SsSketch.DRAG_POINT, DRAG_LINE, DRAG_CENTRE, DRAG_RADIUS), the line
     *  or circle id, and the point pressed (the sketch point itself for DRAG_POINT). */
    class Hit(val kind: Int, val id: Int, val p: DoubleArray)

    /** Plane (u, v) to screen dp, or null behind the camera. */
    fun interface Project {
        fun at(u: Double, v: Double): DoubleArray?
    }

    // the selection in Edit sketch (one at a time, web: S.selSeg, S.selVertex, S.selCentre, S.selHole)
    var selLine = 0
        private set
    var selPoint: DoubleArray? = null
        private set
    var selCircle = 0
        private set
    private var selHole: IntArray? = null  // region, loop; only while the sketch is unchanged (holeVersion)
    private var holeVersion = -1

    // the drag in progress (sscore ss_sketch_drag), the shape before it, and what the side lengths follow
    private var drag = 0L
    private var dragKind = 0
    private var dragId = 0
    private var dragSeed: DoubleArray? = null  // the dragged point (x, y) or the dragged line's ends (4)
    private var ghost: List<DoubleArray>? = null
    val reshaping get() = drag != 0L

    /** Ends the "just drawn" state of the tools before an edit, so their sizes and Undo point no longer apply. */
    private fun release() {
        current = null
        lastLine = 0
        polyLines.clear()
        polyClosing = 0
        polyFirst = null
    }

    fun clearEditSelection() {
        selLine = 0
        selPoint = null
        selCircle = 0
        selHole = null
    }

    /** The hole selected in Edit sketch (region, loop), or null. */
    private fun selectedHole(): IntArray? {
        if (selHole != null && holeVersion != SsSketch.version(sketch)) selHole = null
        return selHole
    }

    val hasEditSelection get() = selLine != 0 || selPoint != null || selCircle != 0 || selectedHole() != null

    private fun lineList(): List<DoubleArray> {  // id, ax, ay, bx, by
        val all = SsSketch.lines(sketch)
        return (0 until all.size / 6).map { doubleArrayOf(all[it * 6], all[it * 6 + 2], all[it * 6 + 3], all[it * 6 + 4], all[it * 6 + 5]) }
    }

    private fun circleList(): List<DoubleArray> {  // id, cx, cy, r
        val all = SsSketch.circles(sketch)
        return (0 until all.size / 5).map { doubleArrayOf(all[it * 5], all[it * 5 + 2], all[it * 5 + 3], all[it * 5 + 4]) }
    }

    private fun screenDist(project: Project, u: Double, v: Double, x: Double, y: Double): Double {
        val s = project.at(u, v) ?: return Double.MAX_VALUE
        return hypot(s[0] - x, s[1] - y)
    }

    /** The sketch point (a line end) within HIT_POINT dp of (x, y), the nearest (web: vertexAt). */
    private fun pointAt(x: Double, y: Double, project: Project): DoubleArray? {
        var best: DoubleArray? = null
        var bestD = HIT_POINT
        for (l in lineList()) for (k in 0..1) {
            val d = screenDist(project, l[1 + 2 * k], l[2 + 2 * k], x, y)
            if (d < bestD) { bestD = d; best = doubleArrayOf(l[1 + 2 * k], l[2 + 2 * k]) }
        }
        return best
    }

    /** The line within HIT_LINE dp of (x, y), the nearest (web: lineAt). */
    private fun lineAt(x: Double, y: Double, project: Project): Int {
        var best = 0
        var bestD = HIT_LINE
        for (l in lineList()) {
            val a = project.at(l[1], l[2]) ?: continue
            val b = project.at(l[3], l[4]) ?: continue
            val dx = b[0] - a[0]
            val dy = b[1] - a[1]
            val l2 = (dx * dx + dy * dy).takeIf { it > 0 } ?: 1.0
            val t = (((x - a[0]) * dx + (y - a[1]) * dy) / l2).coerceIn(0.0, 1.0)
            val d = hypot(a[0] + dx * t - x, a[1] + dy * t - y)
            if (d < bestD) { bestD = d; best = l[0].toInt() }
        }
        return best
    }

    /** The circle whose centre is within HIT_CENTRE dp of (x, y) (web: circleCentreAt). */
    private fun centreAt(x: Double, y: Double, project: Project): Int {
        var best = 0
        var bestD = HIT_CENTRE
        for (c in circleList()) {
            val d = screenDist(project, c[1], c[2], x, y)
            if (d < bestD) { bestD = d; best = c[0].toInt() }
        }
        return best
    }

    /** The circle whose rim passes within HIT_RIM dp of plane point q (web: circleEdgeAt). */
    private fun rimAt(q: DoubleArray, wpp: Double): Int {
        var best = 0
        var bestD = HIT_RIM * wpp
        for (c in circleList()) {
            val d = kotlin.math.abs(hypot(q[0] - c[1], q[1] - c[2]) - c[3])
            if (d < bestD) { bestD = d; best = c[0].toInt() }
        }
        return best
    }

    /** The hole of a region that contains plane point q, as (region, loop) (web: holeAt). */
    private fun holeAt(q: DoubleArray): IntArray? {
        for ((i, r) in regions().withIndex())
            for (k in 1 until r.loops.size) if (inside(q, r.loops[k])) return intArrayOf(i, k)
        return null
    }

    /** How many line ends are at p. */
    private fun degree(p: DoubleArray): Int =
        lineList().sumOf { l -> listOf(0, 2).count { k -> same(doubleArrayOf(l[1 + k], l[2 + k]), p) } }

    /**
     * What a press at (x, y) dp (plane point q) would reshape, or null (web: sketchReshapeAt). Works in every sketch
     * tool, not only in Edit sketch, but not while a shape is being drawn; in Line and Polyline a free line end (one
     * line) still starts a new line, so it is not a reshape there.
     */
    fun reshapeAt(x: Double, y: Double, q: DoubleArray?, project: Project, wpp: Double): Hit? {
        if (!onSketch || drag != 0L) return null
        val drawingTool = tool != EDIT
        if (drawingTool && (drawing != null || lineStart != null || pending != null ||
                (polyPoints().isNotEmpty() && !polyClosed))) return null
        val at = q ?: doubleArrayOf(0.0, 0.0)
        centreAt(x, y, project).takeIf { it != 0 }?.let { return Hit(SsSketch.DRAG_CENTRE, it, at) }
        if (q != null) rimAt(q, wpp).takeIf { it != 0 }?.let { return Hit(SsSketch.DRAG_RADIUS, it, q) }
        pointAt(x, y, project)?.let { v ->
            return if (!drawingTool || tool == RECT || tool == CIRCLE || degree(v) >= 2) Hit(SsSketch.DRAG_POINT, 0, v) else null
        }
        if (q == null) return null
        return lineAt(x, y, project).takeIf { it != 0 }?.let { Hit(SsSketch.DRAG_LINE, it, q) }
    }

    /** Starts reshaping [h] (the finger has moved): the shape before stays faintly visible. */
    fun beginReshape(h: Hit): Boolean {
        lockRefusal(h)?.let { toast(it); return false }  // M9 item 5
        val d = when (h.kind) {
            SsSketch.DRAG_CENTRE -> SsSketch.dragCircle(sketch, h.id, false)
            SsSketch.DRAG_RADIUS -> SsSketch.dragCircle(sketch, h.id, true)
            SsSketch.DRAG_POINT -> SsSketch.dragPoint(sketch, h.p[0], h.p[1])
            else -> SsSketch.dragLine(sketch, h.id, h.p[0], h.p[1])
        }
        if (d == 0L) return false
        release()
        val circleDrag = h.kind == SsSketch.DRAG_CENTRE || h.kind == SsSketch.DRAG_RADIUS
        ghost = if (circleDrag) SsSketch.circle(sketch, h.id)?.let { c ->
            val ring = ring(c[0], c[1], c[2], CIRCLE_SEG)
            (0 until CIRCLE_SEG).map { doubleArrayOf(ring[it][0], ring[it][1], ring[it + 1][0], ring[it + 1][1]) }
        } else segments()
        drag = d
        dragKind = SsSketch.dragKind(d)
        dragId = h.id
        dragSeed = if (h.kind == SsSketch.DRAG_POINT) h.p else if (circleDrag) null else SsSketch.line(sketch, h.id)
        clearEditSelection()  // old highlights go at once; the dragged item is marked again where it lands
        if (dragKind == SsSketch.DRAG_LINE || dragKind == SsSketch.DRAG_SIDE) selLine = h.id
        snapTip = null
        return true
    }

    /** The finger at plane point q. */
    fun moveReshape(q: DoubleArray) {
        if (drag == 0L) return
        val r = SsSketch.dragTo(drag, q[0], q[1], tol, if (gridSnap) grid else 0.0)
        lastSnap = r[0].toInt()
        when (dragKind) {
            SsSketch.DRAG_LINE, SsSketch.DRAG_SIDE -> dragSeed = doubleArrayOf(r[1], r[2], r[3], r[4])
            SsSketch.DRAG_POINT, SsSketch.DRAG_CORNER -> dragSeed = doubleArrayOf(r[1], r[2])
        }
        if (dragKind == SsSketch.DRAG_POINT || dragKind == SsSketch.DRAG_CORNER || dragKind == SsSketch.DRAG_CENTRE)
            showTip(doubleArrayOf(r[1], r[2]), null)
    }

    /** The finger is lifted: the new shape stays (web: endVertexDrag, endLineDrag, endCircleDrag). In Edit sketch the
     *  dragged item stays selected; in a drawing tool the reshaped shape's region is selected (keepShapeSelected). */
    fun endReshape() {
        if (drag == 0L) return
        SsSketch.dragFree(drag)
        drag = 0L
        ghost = null
        val seed = dragSeed
        dragSeed = null
        val pointDrag = dragKind == SsSketch.DRAG_POINT || dragKind == SsSketch.DRAG_CORNER
        if (pointDrag && seed != null) showTip(seed, TIP_MS) else snapTip = null
        if (tool == EDIT) {
            when (dragKind) {
                SsSketch.DRAG_CENTRE, SsSketch.DRAG_RADIUS -> selCircle = dragId
                SsSketch.DRAG_POINT, SsSketch.DRAG_CORNER -> selPoint = seed
            }
            if (selLine != 0 && SsSketch.line(sketch, selLine) == null) selLine = 0
        } else {
            selLine = 0
            if (seed != null) selectRegionThrough(doubleArrayOf(seed[0], seed[1]))
        }
    }

    /** A second finger or a cancelled touch: the sketch goes back to how it was before the drag. */
    fun cancelReshape() {
        if (drag == 0L) return
        SsSketch.dragCancel(drag)
        SsSketch.dragFree(drag)
        drag = 0L
        ghost = null
        dragSeed = null
        snapTip = null
    }

    /** Selects the region whose outline or holes pass through p (a corner of it). */
    private fun selectRegionThrough(p: DoubleArray) {
        for (r in regions())
            if (r.loops.any { l -> (0 until l.size / 2).any { hypot(l[2 * it] - p[0], l[2 * it + 1] - p[1]) < 1e-6 } }) {
                selectedAt = r.point
                return
            }
    }

    /**
     * A tap in Edit sketch (web: the Edit tool's tap): a circle's centre, a point, a line, a hole or a region under it
     * becomes the selection. Returns false for a tap on empty space with nothing selected (the caller then leaves
     * Edit sketch); with something selected, an empty tap deselects it.
     */
    fun editTap(x: Double, y: Double, q: DoubleArray?, project: Project): Boolean {
        val had = hasEditSelection || selectedAt != null
        clearEditSelection()
        centreAt(x, y, project).takeIf { it != 0 }?.let { selCircle = it; selectedAt = null; return true }
        pointAt(x, y, project)?.let { selPoint = it; selectedAt = null; return true }
        lineAt(x, y, project).takeIf { it != 0 }?.let { selLine = it; selectedAt = null; return true }
        if (q != null) {
            holeAt(q)?.let { selHole = it; holeVersion = SsSketch.version(sketch); selectedAt = null; return true }
            regions()
            val i = SsSketch.regionAt(regionsHandle, q[0], q[1])
            if (i >= 0) { selectedAt = regionList[i].point; return true }
        }
        selectedAt = null
        return had
    }

    fun deleteLine(): String? {
        val id = selLine.takeIf { it != 0 } ?: return null
        SsSketch.removeLine(sketch, id)
        selLine = 0
        return "Line deleted"
    }

    fun deletePoint(): String? {
        val p = selPoint ?: return null
        val n = SsSketch.deletePoint(sketch, p[0], p[1])
        selPoint = null
        return "Point deleted with its ${if (n == 1) "line" else "$n lines"}"
    }

    fun deleteCircle(): String? {
        val id = selCircle.takeIf { it != 0 } ?: return null
        SsSketch.removeCircle(sketch, id)
        selCircle = 0
        return "Circle deleted"
    }

    /** Deletes the selected hole, or the selected region's outline (its holes stay; a side it shares with another
     *  region stays, so that region stays closed). */
    fun deleteShape(): String? {
        val hole = selectedHole()
        val i = hole?.get(0) ?: selectedRegion().takeIf { it >= 0 } ?: return null
        regions()
        val n = SsSketch.deleteLoop(sketch, regionsHandle, i, hole?.get(1) ?: 0)
        selHole = null
        selectedAt = null
        return if (n > 0) "Shape deleted"
               else "Nothing deleted: its edge is part of a circle that bounds another shape too · tap the circle's centre to delete the circle"
    }

    /**
     * Horizontal or Vertical (step 5.8; web: the constraint chips, x24Level): the line selected in Edit sketch, else the
     * line just drawn with the Line tool, turns about its first end to lie exactly so, keeping its length; joined lines
     * follow. Returns the message to show.
     */
    fun level(vertical: Boolean): String {
        val kind = if (vertical) "Vertical" else "Horizontal"
        val id = selLine.takeIf { it != 0 && tool == EDIT } ?: lastLine.takeIf { it != 0 && tool == LINE }
            ?: return "$kind · select a line first (Edit sketch, then tap the line)"
        val wasStart = SsSketch.line(sketch, id)?.let { l -> lineStart?.let { same(it, doubleArrayOf(l[2], l[3])) } } == true
        return when (SsSketch.level(sketch, id, vertical)) {
            SsSketch.LEVEL_DONE -> {
                if (wasStart) SsSketch.line(sketch, id)?.let { lineStart = doubleArrayOf(it[2], it[3]) }  // the chain goes on from there
                "$kind constraint applied"
            }
            SsSketch.LEVEL_ALREADY -> "The line is already ${kind.lowercase()}"
            SsSketch.LEVEL_RECT -> "A rectangle's side keeps its direction · the rectangle stays a rectangle"
            else -> "$kind · select a line first (Edit sketch, then tap the line)"
        }
    }

    /**
     * The angle label of the line just drawn with the Line tool (step 5.8b; web: angOverlay): where it goes on the plane
     * (18 screen units along x from the start, 12 above or below it) and the angle in degrees, -180..180 from the
     * plane's x axis (to the right in the 2D view). Null when there is none.
     */
    fun angleLabel(wpp: Double): Pair<DoubleArray, Double>? {
        if (tool != LINE || drawing != null || lastLine == 0) return null
        val l = SsSketch.line(sketch, lastLine) ?: return null
        val a = Math.toDegrees(kotlin.math.atan2(l[3] - l[1], l[2] - l[0]))
        return doubleArrayOf(l[0] + 18 * wpp, l[1] + (if (a >= 0) 12 else -12) * wpp) to a
    }

    /** The typed angle for the line just drawn (web: keypad ANGLE): [deg] on the side it was (above or below the x
     *  axis); it keeps its start and length, joined lines follow. Returns the message to show. */
    fun setLastAngle(deg: Double): String {
        val l = SsSketch.line(sketch, lastLine) ?: return "Draw a line first"
        val a0 = kotlin.math.atan2(l[3] - l[1], l[2] - l[0])
        val wasStart = lineStart?.let { same(it, doubleArrayOf(l[2], l[3])) } == true
        return when (SsSketch.setAngle(sketch, lastLine, if (a0 < 0) -deg else deg)) {
            SsSketch.LEVEL_DONE, SsSketch.LEVEL_ALREADY -> {
                if (wasStart) SsSketch.line(sketch, lastLine)?.let { lineStart = doubleArrayOf(it[2], it[3]) }
                "Angle set to ${fmtNum(deg)}°"
            }
            SsSketch.LEVEL_RECT -> "A rectangle's side keeps its direction · the rectangle stays a rectangle"
            else -> "Draw a line first"
        }
    }

    /** The selected circle: centre x, y and radius, or null. */
    fun selectedCircle(): DoubleArray? = selCircle.takeIf { it != 0 }?.let { SsSketch.circle(sketch, it) }

    fun setSelectedCircle(cx: Double, cy: Double, r: Double): Boolean =
        selCircle != 0 && SsSketch.setCircle(sketch, selCircle, cx, cy, r)

    /** The lines joined to the seed (a point, or a line's ends), up to MAX_SHAPE (web: skShapeSegs): id, ax, ay, bx, by. */
    private fun shapeLines(seed: DoubleArray): List<DoubleArray>? {
        val all = lineList()
        fun touches(l: DoubleArray, x: Double, y: Double) =
            hypot(l[1] - x, l[2] - y) < 1e-9 || hypot(l[3] - x, l[4] - y) < 1e-9
        val start = if (seed.size == 4) all.filter {
            (same(doubleArrayOf(it[1], it[2]), doubleArrayOf(seed[0], seed[1])) && same(doubleArrayOf(it[3], it[4]), doubleArrayOf(seed[2], seed[3]))) ||
            (same(doubleArrayOf(it[1], it[2]), doubleArrayOf(seed[2], seed[3])) && same(doubleArrayOf(it[3], it[4]), doubleArrayOf(seed[0], seed[1])))
        } else all.filter { touches(it, seed[0], seed[1]) }
        if (start.isEmpty()) return null
        val seen = LinkedHashSet(start)
        val stack = ArrayDeque(start)
        while (stack.isNotEmpty()) {
            val l = stack.removeLast()
            for (m in all) if (m !in seen && (touches(m, l[1], l[2]) || touches(m, l[3], l[4]))) {
                seen.add(m)
                stack.addLast(m)
            }
            if (seen.size > MAX_SHAPE) return null
        }
        return seen.toList()
    }

    /** The sizes shown while editing (web: placeSkLengths, the ⌀ label of a circle drag), or null when not editing. */
    private fun editDims(): List<Dim>? {
        val dragging = drag != 0L
        val circleId = if (dragging && (dragKind == SsSketch.DRAG_CENTRE || dragKind == SsSketch.DRAG_RADIUS)) dragId
                       else if (!dragging && tool == EDIT) selCircle else 0
        if (circleId != 0) {
            val c = SsSketch.circle(sketch, circleId) ?: return null
            val k = c[2] * Math.sqrt(0.5)
            return listOf(Dim(doubleArrayOf(c[0], c[1]), doubleArrayOf(c[0] + k, c[1] + k), false,
                if (dragging) null else { d -> if (setSelectedCircle(c[0], c[1], d / 2)) toast("Radius set to ${fmtDim(d / 2)}") },
                radius = true, title = "Diameter"))
        }
        val seed = when {
            dragging -> dragSeed
            tool == EDIT && selLine != 0 -> SsSketch.line(sketch, selLine)
            tool == EDIT -> selPoint
            else -> null
        } ?: return null
        val lines = shapeLines(seed) ?: return emptyList()
        val n = lines.size
        val centre = doubleArrayOf(lines.sumOf { (it[1] + it[3]) / 2 } / n, lines.sumOf { (it[2] + it[4]) / 2 } / n)
        return lines.map { l ->
            val id = l[0].toInt()
            Dim(doubleArrayOf(l[1], l[2]), doubleArrayOf(l[3], l[4]), dragging,
                if (!dragging && tool == EDIT && id == selLine) { v ->
                    if (SsSketch.setLength(sketch, id, v)) toast("Length set to ${fmtDim(v)}")
                } else null,
                away = centre, plain = true)
        }
    }

    /** Edit sketch's marks: the faint shape before a drag, the selected line as an orange band, the selected point,
     *  circle centre or hole (web: skGhost, selSegLine, selVertexPt, selCentreMark). */
    private fun editBatches(toWorld: (Double, Double) -> FloatArray, wpp: Double): List<EditorRenderer.Batch> {
        val out = mutableListOf<EditorRenderer.Batch>()
        ghost?.let { g ->
            val v = ArrayList<Float>()
            for (l in g) { v.addAll(toWorld(l[0], l[1]).toList()); v.addAll(toWorld(l[2], l[3]).toList()) }
            out.add(EditorRenderer.Batch(GLES30.GL_LINES, GHOST, v.toFloatArray(), alpha = 0.45f))
        }
        val band = ArrayList<Float>()
        if (selLine != 0 && (tool == EDIT || drag != 0L)) SsSketch.line(sketch, selLine)?.let { l ->
            quad(l[0], l[1], l[2], l[3], 3 * wpp, toWorld, band)
        }
        selectedHole()?.let { h ->
            val loop = regions().getOrNull(h[0])?.loops?.getOrNull(h[1])
            if (loop != null) {
                val n = loop.size / 2
                for (k in 0 until n) {
                    val k1 = (k + 1) % n
                    quad(loop[2 * k], loop[2 * k + 1], loop[2 * k1], loop[2 * k1 + 1], SEL_EDGE_DP / 2 * wpp, toWorld, band)
                }
            }
        }
        out.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, SK_LIVE, band.toFloatArray(), alpha = 0.95f))
        val marks = ArrayList<Float>()
        if (tool == EDIT) {
            selPoint?.let { marks.addAll(toWorld(it[0], it[1]).toList()) }
            selectedCircle()?.let { marks.addAll(toWorld(it[0], it[1]).toList()) }
        }
        out.add(EditorRenderer.Batch(GLES30.GL_POINTS, SK_LIVE, marks.toFloatArray(), size = 14f))
        return out
    }

    /** A band of half-width h along a-b, as two triangles. */
    private fun quad(ax: Double, ay: Double, bx: Double, by: Double, h: Double,
                     toWorld: (Double, Double) -> FloatArray, out: ArrayList<Float>) {
        val len = hypot(bx - ax, by - ay)
        if (len <= 0) return
        val nx = -(by - ay) / len * h
        val ny = (bx - ax) / len * h
        for ((u, v) in listOf(ax + nx to ay + ny, ax - nx to ay - ny, bx + nx to by + ny,
                              bx + nx to by + ny, ax - nx to ay - ny, bx - nx to by - ny))
            out.addAll(toWorld(u, v).toList())
    }

    /** The status line in Edit sketch (web: the Edit tool's hint). */
    private fun editHint(): String {
        if (drag != 0L) return when (dragKind) {
            SsSketch.DRAG_RADIUS -> "Changing the radius · release to keep it"
            SsSketch.DRAG_CENTRE -> "Moving the circle · it snaps to points · release to keep it"
            SsSketch.DRAG_SIDE -> "The side slides straight out or in · the rectangle stays a rectangle"
            SsSketch.DRAG_CORNER -> "Resizing the rectangle · the opposite corner stays"
            else -> "The joined lines follow · the faint lines show the shape before"
        }
        return when {
            selLine != 0 -> "Line selected · drag it to move it · tap its length to type it · Horizontal or Vertical levels it · Delete line removes it"
            selPoint != null -> "Point selected · drag it to move it (connected lines follow) · Delete point removes its lines"
            selCircle != 0 -> "Circle selected · drag the centre to move it, the rim to change the radius · tap ⌀ to type it"
            selectedHole() != null -> "Inner shape selected · Delete shape removes it"
            selectedRegion() >= 0 -> "Region selected · drag the blue arrow to extrude · Delete shape removes its outline"
            regions().isNotEmpty() -> "Tap a line, point, circle centre or region to select it · drag any point or line to move it"
            else -> "Drag any sketch point or line to move it · tap one to select it"
        }
    }

    /** "2 closed regions" (web: the line hint), or "" with none. */
    private fun regionCount(): String {
        val n = regions().size
        return if (n == 0) "" else "$n closed region${if (n == 1) "" else "s"}"
    }

    /** The web build's status line for these tools (hint). */
    fun hint(fingerDraws: Boolean): String {
        if (mode == MODE_CURVE) return "Curve · tap its points (${curPts.size}) · the same point again = a corner · the first point closes it"
        if (mode == MODE_ARC) return "Arc · tap the start, the end, then a point on the curve (${arcPts.size} of 3)"
        if (mode == MODE_TRIM) return "Trim · tap the piece of a line to cut away"
        if (mode == MODE_SYM) return listOf("Symmetry · tap the line to copy", "Symmetry · tap the line to make symmetric", "Symmetry · tap the symmetry line")[symPicks.size.coerceAtMost(2)]
        if (mode == MODE_MIRROR) return if (mirPickAxis) "Mirror · tap the mirroring line" else "Mirror   ① Select lines to mirror (${mirLines.size})   ② Select mirroring line"
        val snapNote = if (lastSnap != SsSketch.NONE && lastSnap != SsSketch.GRID) " · snapped to ${KIND_NAME[lastSnap]}" else ""
        if (tool == EDIT || drag != 0L) return editHint()
        drawing?.let {
            // a rectangle shows width x height (the web build shows its diagonal here)
            if (tool == RECT) return "${fmtNum(kotlin.math.abs(it.end[0] - it.start[0]))} x " +
                "${fmtDim(kotlin.math.abs(it.end[1] - it.start[1]))}$snapNote · release to place"
            val r = if (tool == CIRCLE) "R " else ""
            return "$r${fmtDim(hypot(it.end[0] - it.start[0], it.end[1] - it.start[1]))}$snapNote · release to place"
        }
        when (tool) {
            LINE -> {
                val how = if (fingerDraws) "Drag" else "Tap-tap"
                val n = lineCount()
                val regs = regionCount().let { if (it.isEmpty()) "" else " · $it" }
                if (lineStart == null) return if (n > 0) "$n line${if (n == 1) "" else "s"}$regs · $how to draw the next line · tap the length to type it"
                                              else "$how on the plane to draw a line · snaps to endpoints, midpoints, intersections"
                return "Tap the next point$snapNote · tap the start point to finish"
            }
            POLYLINE -> {
                val n = polyPoints().size
                return when {
                    polyClosed -> "Profile closed${regionCount().let { if (it.isEmpty()) "" else " · $it" }} · tap or drag to start another · extrude comes in step 5.5"
                    n == 0 -> "${if (fingerDraws) "Drag or tap" else "Tap"} on the plane to start a polyline"
                    n < 3 -> "$n point(s)$snapNote · keep going · tap the length to type it"
                    else -> "$n points$snapNote · tap the first point to close · tap the length to type it"
                }
            }
            RECT -> return when {
                pending != null -> "Tap the opposite corner"
                current != null -> "Rectangle ready · tap a size to type it (or 40 x 25) · draw another · extrude comes in step 5.5"
                else -> "${if (fingerDraws) "Drag from corner to corner, or tap the first corner" else "Tap the first corner"} on the plane"
            }
            CIRCLE -> return when {
                pending != null -> "Tap a point on the circle"
                current != null -> "Circle ready · tap ⌀ to type the diameter · draw another · extrude comes in step 5.5"
                else -> "${if (fingerDraws) "Drag from the centre" else "Tap the centre"} on the plane"
            }
            SELECT -> {
                val sel = selectedRegion()
                return when {
                    regions().isEmpty() -> "No closed regions yet · draw a closed shape with a sketch tool"
                    sel >= 0 -> "Closed region selected · ${fmtArea(regionList[sel].area)} · " +
                        "tap it again or outside to deselect · extrude comes in step 5.5"
                    else -> "${regionCount()} — tap one to select it"
                }
            }
        }
        return ""
    }

    /**
     * The sketch as GL batches (web: looseLines, loosePts, midPts, sketchLine, sketchPts, startPt, liveLine, startRing,
     * dimLines, in their colours and sizes), over the shaded regions (web: regionMesh, hidden while drawing). [toWorld]
     * maps plane (u, v) to world xyz; [wpp] is mm per dp at the target.
     */
    fun overlay(toWorld: (Double, Double) -> FloatArray, wpp: Double): List<EditorRenderer.Batch> {
        val out = mutableListOf<EditorRenderer.Batch>()
        if (drawing == null) out.addAll(regionBatches(toWorld, wpp))
        out.addAll(editBatches(toWorld, wpp))
        val all = SsSketch.lines(sketch)
        val looseLines = ArrayList<Float>()
        val loosePts = ArrayList<Float>()
        val mids = ArrayList<Float>()
        val polyIds = (polyLines + polyClosing).toSet()
        for (i in 0 until all.size / 6) {
            val o = i * 6
            if (all[o + 1] != 0.0 && all[o].toInt() in polyIds) continue
            val (ax, ay, bx, by) = listOf(all[o + 2], all[o + 3], all[o + 4], all[o + 5])
            looseLines.addAll(toWorld(ax, ay).toList()); looseLines.addAll(toWorld(bx, by).toList())
            loosePts.addAll(toWorld(ax, ay).toList()); loosePts.addAll(toWorld(bx, by).toList())
            mids.addAll(toWorld((ax + bx) / 2, (ay + by) / 2).toList())
        }
        // circles: smooth rims (the web build draws its 96-gon) and a small point at each centre
        val cs = SsSketch.circles(sketch)
        val centres = ArrayList<Float>()
        for (i in 0 until cs.size / 5) {
            val ring = ring(cs[i * 5 + 2], cs[i * 5 + 3], cs[i * 5 + 4], CIRCLE_SEG)
            for (k in 0 until CIRCLE_SEG) {
                looseLines.addAll(toWorld(ring[k][0], ring[k][1]).toList())
                looseLines.addAll(toWorld(ring[k + 1][0], ring[k + 1][1]).toList())
            }
            centres.addAll(toWorld(cs[i * 5 + 2], cs[i * 5 + 3]).toList())
        }
        val pts = polyPoints()
        val polyLine = ArrayList<Float>()
        val polyPts = ArrayList<Float>()
        val ring = if (polyClosed) pts + listOf(pts[0]) else pts
        for (k in 0 until ring.size - 1) {
            polyLine.addAll(toWorld(ring[k][0], ring[k][1]).toList()); polyLine.addAll(toWorld(ring[k + 1][0], ring[k + 1][1]).toList())
            if (pts.size < 20) mids.addAll(toWorld((ring[k][0] + ring[k + 1][0]) / 2, (ring[k][1] + ring[k + 1][1]) / 2).toList())
        }
        for (p in pts) polyPts.addAll(toWorld(p[0], p[1]).toList())
        pending?.let { polyPts.addAll(toWorld(it[0], it[1]).toList()) }  // web: the first corner / centre as a sketch point
        out.addAll(listOf(
            EditorRenderer.Batch(GLES30.GL_LINES, SK_LINE, looseLines.toFloatArray()),
            EditorRenderer.Batch(GLES30.GL_LINES, SK_LINE, polyLine.toFloatArray()),
            EditorRenderer.Batch(GLES30.GL_POINTS, SK_PT, loosePts.toFloatArray(), size = 8f),
            EditorRenderer.Batch(GLES30.GL_POINTS, SK_PT, polyPts.toFloatArray(), size = 9f),
            EditorRenderer.Batch(GLES30.GL_POINTS, SK_PT, centres.toFloatArray(), size = 7f),
            EditorRenderer.Batch(GLES30.GL_POINTS, SK_MID, mids.toFloatArray(), size = 5f),
        ))
        val d = drawing
        lineStart?.let { if (d == null) out.add(EditorRenderer.Batch(GLES30.GL_POINTS, SK_LIVE, toWorld(it[0], it[1]), size = 14f)) }
        if (d != null) {
            val live = ArrayList<Float>()
            val loop: List<DoubleArray> = when (tool) {
                RECT -> listOf(d.start, doubleArrayOf(d.end[0], d.start[1]), d.end, doubleArrayOf(d.start[0], d.end[1]), d.start)
                CIRCLE -> ring(d.start[0], d.start[1], hypot(d.end[0] - d.start[0], d.end[1] - d.start[1]), 64)
                else -> listOf(d.start, d.end)
            }
            for (k in 0 until loop.size - 1) {
                live.addAll(toWorld(loop[k][0], loop[k][1]).toList())
                live.addAll(toWorld(loop[k + 1][0], loop[k + 1][1]).toList())
            }
            out.add(EditorRenderer.Batch(GLES30.GL_LINES, SK_LIVE, live.toFloatArray()))
            // a ring at the stroke's start, 7 dp across the outside (web: RingGeometry(0.72, 1) scaled by 7 wpp)
            val strip = ArrayList<Float>()
            val r1 = 7 * wpp
            for (k in 0..32) {
                val t = 2 * Math.PI * k / 32
                strip.addAll(toWorld(d.start[0] + r1 * cos(t), d.start[1] + r1 * sin(t)).toList())
                strip.addAll(toWorld(d.start[0] + 0.72 * r1 * cos(t), d.start[1] + 0.72 * r1 * sin(t)).toList())
            }
            out.add(EditorRenderer.Batch(GLES30.GL_TRIANGLE_STRIP, SK_LIVE, strip.toFloatArray()))
        }
        for (dim in dimensions()) out.add(EditorRenderer.Batch(GLES30.GL_LINES, SK_DIM, dimLines(dim, toWorld, wpp)))
        return out
    }

    /**
     * Regions filled blue (web: 0x3d7bff at 0.16), the selected one orange (0xff9a2e at 0.5) with a 2.6 dp orange
     * outline (web: selection outline 0xff8a1f), joins rounded off with points.
     */
    private fun regionBatches(toWorld: (Double, Double) -> FloatArray, wpp: Double): List<EditorRenderer.Batch> {
        val regs = regions()
        val sel = selectedRegion()
        val fill = ArrayList<Float>()
        val selFill = ArrayList<Float>()
        val edge = ArrayList<Float>()
        val joins = ArrayList<Float>()
        for ((i, r) in regs.withIndex()) {
            val dst = if (i == sel) selFill else fill
            for (k in 0 until r.tris.size / 2) dst.addAll(toWorld(r.tris[2 * k], r.tris[2 * k + 1]).toList())
            if (i != sel) continue
            val h = SEL_EDGE_DP / 2 * wpp
            for (l in r.loops) {
                val n = l.size / 2
                for (k in 0 until n) {
                    val k1 = (k + 1) % n
                    val ax = l[2 * k]
                    val ay = l[2 * k + 1]
                    val bx = l[2 * k1]
                    val by = l[2 * k1 + 1]
                    val len = hypot(bx - ax, by - ay)
                    if (len <= 0) continue
                    val nx = -(by - ay) / len * h
                    val ny = (bx - ax) / len * h
                    for ((u, v) in listOf(ax + nx to ay + ny, ax - nx to ay - ny, bx + nx to by + ny,
                                          bx + nx to by + ny, ax - nx to ay - ny, bx - nx to by - ny))
                        edge.addAll(toWorld(u, v).toList())
                    joins.addAll(toWorld(ax, ay).toList())
                }
            }
        }
        return listOf(
            EditorRenderer.Batch(GLES30.GL_TRIANGLES, SK_LINE, fill.toFloatArray(), alpha = 0.16f),
            EditorRenderer.Batch(GLES30.GL_TRIANGLES, SK_LIVE, selFill.toFloatArray(), alpha = 0.5f),
            EditorRenderer.Batch(GLES30.GL_TRIANGLES, SK_SEL, edge.toFloatArray()),
            EditorRenderer.Batch(GLES30.GL_POINTS, SK_SEL, joins.toFloatArray(), size = SEL_EDGE_DP.toFloat()),
        )
    }

    /**
     * Extension lines, dimension line and arrows, 26 dp off the segment; for a radius: the radius line with an arrow at
     * the rim and a small cross at the centre (web: syncDrawing).
     */
    private fun dimLines(dim: Dim, toWorld: (Double, Double) -> FloatArray, wpp: Double): FloatArray {
        val a = dim.a
        val b = dim.b
        val len = hypot(b[0] - a[0], b[1] - a[1])
        if (len < 1e-9 || dim.plain) return FloatArray(0)
        val dir = doubleArrayOf((b[0] - a[0]) / len, (b[1] - a[1]) / len)
        val nrm = outward(dim, -dir[1], dir[0])
        val ah = 7 * wpp
        val segs = if (dim.radius) {
            val m = 5 * wpp
            listOf(
                a, b,
                doubleArrayOf(a[0] - m, a[1]), doubleArrayOf(a[0] + m, a[1]),
                doubleArrayOf(a[0], a[1] - m), doubleArrayOf(a[0], a[1] + m),
                b, doubleArrayOf(b[0] - dir[0] * ah + nrm[0] * ah * 0.4, b[1] - dir[1] * ah + nrm[1] * ah * 0.4),
                b, doubleArrayOf(b[0] - dir[0] * ah - nrm[0] * ah * 0.4, b[1] - dir[1] * ah - nrm[1] * ah * 0.4))
        } else {
            val off = 26 * wpp
            val ext = 6 * wpp
            val pa = doubleArrayOf(a[0] + nrm[0] * off, a[1] + nrm[1] * off)
            val pb = doubleArrayOf(b[0] + nrm[0] * off, b[1] + nrm[1] * off)
            listOf(
                a, doubleArrayOf(a[0] + nrm[0] * (off + ext), a[1] + nrm[1] * (off + ext)),
                b, doubleArrayOf(b[0] + nrm[0] * (off + ext), b[1] + nrm[1] * (off + ext)),
                pa, pb,
                pa, doubleArrayOf(pa[0] + dir[0] * ah + nrm[0] * ah * 0.4, pa[1] + dir[1] * ah + nrm[1] * ah * 0.4),
                pa, doubleArrayOf(pa[0] + dir[0] * ah - nrm[0] * ah * 0.4, pa[1] + dir[1] * ah - nrm[1] * ah * 0.4),
                pb, doubleArrayOf(pb[0] - dir[0] * ah + nrm[0] * ah * 0.4, pb[1] - dir[1] * ah + nrm[1] * ah * 0.4),
                pb, doubleArrayOf(pb[0] - dir[0] * ah - nrm[0] * ah * 0.4, pb[1] - dir[1] * ah - nrm[1] * ah * 0.4))
        }
        return segs.flatMap { toWorld(it[0], it[1]).toList() }.toFloatArray()
    }

    /**
     * Where the size label goes (web: dimAnchor), in plane coordinates: 11 dp beyond the dimension line's middle, or
     * for a radius 12 dp beside the radius line's middle. Also returns the two ends that give the label its angle.
     */
    fun dimLabelAt(dim: Dim, wpp: Double): Triple<DoubleArray, DoubleArray, DoubleArray>? {
        val a = dim.a
        val b = dim.b
        val len = hypot(b[0] - a[0], b[1] - a[1])
        if (len < 1e-9) return null
        val (nx, ny) = outward(dim, -(b[1] - a[1]) / len, (b[0] - a[0]) / len)
        if (dim.plain) {  // web: placeSkLengths, 14 px out from the side's middle, away from the shape's centre
            val c = doubleArrayOf((a[0] + b[0]) / 2 + nx * 14 * wpp, (a[1] + b[1]) / 2 + ny * 14 * wpp)
            return Triple(c, a, b)
        }
        if (dim.radius) {
            val c = doubleArrayOf((a[0] + b[0]) / 2 + nx * 12 * wpp, (a[1] + b[1]) / 2 + ny * 12 * wpp)
            return Triple(c, a, b)
        }
        val off = 26 * wpp
        val pa = doubleArrayOf(a[0] + nx * off, a[1] + ny * off)
        val pb = doubleArrayOf(b[0] + nx * off, b[1] + ny * off)
        val c = doubleArrayOf((pa[0] + pb[0]) / 2 + nx * 11 * wpp, (pa[1] + pb[1]) / 2 + ny * 11 * wpp)
        return Triple(c, pa, pb)
    }

    /** The label's text (web: dimAnchor.text): a length, "R r" while a circle is dragged, else "⌀ d". */
    fun dimText(dim: Dim): String {
        val len = hypot(dim.b[0] - dim.a[0], dim.b[1] - dim.a[1])
        return if (!dim.radius) fmtDim(len) else if (dim.live) "R ${fmtDim(len)}" else "⌀ ${fmtDim(2 * len)}"
    }

    fun free() {
        cancelReshape()
        if (regionsHandle != 0L) SsSketch.regionsFree(regionsHandle)
        regionsHandle = 0L
        SsSketch.free(sketch)
    }

    companion object {
        const val SELECT = 0
        const val LINE = 1
        const val MODE_ARC = 1
        const val MODE_TRIM = 2
        const val MODE_SYM = 3
        const val MODE_MIRROR = 4
        const val MODE_CURVE = 5
        const val POLYLINE = 2
        const val RECT = 3
        const val CIRCLE = 4
        const val EDIT = 5
        const val MOVE = 6     // Move/Rotate (step 6.3): a body tool, never a sketch tool

        // press distances in dp (web: vertexAt 18 px, lineAt 14 px, circleCentreAt 22 px, circleEdgeAt 16 px)
        const val HIT_POINT = 18.0
        const val HIT_LINE = 14.0
        const val HIT_CENTRE = 22.0
        const val HIT_RIM = 16.0
        const val GHOST = 0x8fa7c8     // web: skGhost, the shape before the drag, at 0.45
        const val MAX_SHAPE = 16       // side lengths are shown for shapes of up to 16 lines (web: skShapeSegs)

        const val TIP_MS = 1400L       // the snap label stays this long after a point is placed (web: showSnapTip)
        const val CLOSE_MM = 0.6       // a polyline tap this close to the first point closes it (web: sketchTap)
        const val CIRCLE_TAP_MIN = 1e-3  // a tapped circle needs a radius over this, mm (web: sketchTap)
        const val CIRCLE_SEG = 96      // segments drawn per circle (web: CIRCLE_SEG); the circle itself stays exact

        // web: SK = { line: 0x3d7bff, pt: 0x2f6fed, mid: 0x9ec1ff, live: 0xff9a2e, dim: 0x3a3f4a }
        const val SK_LINE = 0x3d7bff
        const val SK_PT = 0x2f6fed
        const val SK_MID = 0x9ec1ff
        const val SK_LIVE = 0xff9a2e
        const val SK_DIM = 0x3a3f4a
        const val SK_SEL = 0xff8a1f    // web: the selected region's outline
        const val SEL_EDGE_DP = 2.6    // its width (web: about 1.3 wpp each side)

        /** web: SNAP_LABEL ("Quadrant" is new: the web build has no exact circles) */
        val KIND_LABEL = mapOf(SsSketch.ORIGIN to "Origin", SsSketch.ENDPOINT to "Endpoint",
            SsSketch.START to "Start point", SsSketch.HORIZONTAL to "Horizontal", SsSketch.VERTICAL to "Vertical",
            SsSketch.MIDPOINT to "Midpoint", SsSketch.INTERSECTION to "Intersection", SsSketch.CENTRE to "Centre",
            SsSketch.QUADRANT to "Quadrant", SsSketch.EDGE to "On edge", SsSketch.EDGE_X to "Edge",
            SsSketch.FACE_CENTRE to "Face centre")
        /** web: the snap kind names in the status line */
        val KIND_NAME = mapOf(SsSketch.ORIGIN to "origin", SsSketch.ENDPOINT to "endpoint",
            SsSketch.START to "start point", SsSketch.HORIZONTAL to "horizontal", SsSketch.VERTICAL to "vertical",
            SsSketch.MIDPOINT to "midpoint", SsSketch.INTERSECTION to "intersection", SsSketch.CENTRE to "centre",
            SsSketch.QUADRANT to "quadrant", SsSketch.EDGE to "edge", SsSketch.EDGE_X to "edge intersection",
            SsSketch.FACE_CENTRE to "face centre")

        fun same(p: DoubleArray, q: DoubleArray) = hypot(p[0] - q[0], p[1] - q[1]) < 1e-9

        /** p inside the polygon (x, y pairs), even-odd (web: pointInPoly). */
        fun inside(p: DoubleArray, loop: DoubleArray): Boolean {
            val n = loop.size / 2
            var c = false
            var j = n - 1
            for (i in 0 until n) {
                val ax = loop[2 * i]
                val ay = loop[2 * i + 1]
                val bx = loop[2 * j]
                val by = loop[2 * j + 1]
                if ((ay > p[1]) != (by > p[1]) && p[0] < (bx - ax) * (p[1] - ay) / (by - ay) + ax) c = !c
                j = i
            }
            return c
        }

        /** n + 1 points round a circle, the last equal to the first. */
        /** [segments] of any sketch [h] (a kept sketch's copy). */
        fun segmentsOf(h: Long): List<DoubleArray> {
            val out = mutableListOf<DoubleArray>()
            val all = SsSketch.lines(h)
            for (i in 0 until all.size / 6) out.add(all.copyOfRange(i * 6 + 2, i * 6 + 6))
            val cs = SsSketch.circles(h)
            for (i in 0 until cs.size / 5) {
                val ring = ring(cs[i * 5 + 2], cs[i * 5 + 3], cs[i * 5 + 4], CIRCLE_SEG)
                for (k in 0 until CIRCLE_SEG) out.add(doubleArrayOf(ring[k][0], ring[k][1], ring[k + 1][0], ring[k + 1][1]))
            }
            return out
        }

        fun ring(cx: Double, cy: Double, r: Double, n: Int): List<DoubleArray> =
            (0..n).map { val t = 2 * Math.PI * (it % n) / n; doubleArrayOf(cx + r * cos(t), cy + r * sin(t)) }

        /** web: fmtDim, rounded to 0.01 mm */
        /** The normal (nx, ny) of the dimension's side, turned to point away from [Dim.away] if it has one. */
        fun outward(dim: Dim, nx: Double, ny: Double): DoubleArray {
            val c = dim.away ?: return doubleArrayOf(nx, ny)
            val mx = (dim.a[0] + dim.b[0]) / 2 - c[0]
            val my = (dim.a[1] + dim.b[1]) / 2 - c[1]
            return if (nx * mx + ny * my < 0) doubleArrayOf(-nx, -ny) else doubleArrayOf(nx, ny)
        }

        /** fmtDim without the unit */
        fun fmtNum(v: Double) = fmtDim(v).removeSuffix(" mm")

        /** An area: "1000 mm²", or "78.5 mm²" (one decimal under 100). */
        fun fmtArea(v: Double): String =
            if (v >= 100) "${v.roundToLong()} mm²" else "${fmtNum(v)} mm²"

        fun fmtDim(v: Double): String {
            val r = (v * 100).roundToLong() / 100.0
            return (if (r == Math.floor(r)) r.toLong().toString() else r.toString()) + " mm"
        }
    }
}

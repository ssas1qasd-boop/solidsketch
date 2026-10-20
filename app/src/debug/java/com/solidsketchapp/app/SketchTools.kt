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

    val sketchTool get() = tool == LINE || tool == POLYLINE || tool == RECT || tool == CIRCLE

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

    /** Region i extruded on [plane] from offset [from] to [to]: a mesh handle, or 0 (SsNative.lastError says why). */
    fun extrudeRegion(i: Int, plane: Int, from: Double, to: Double): Long {
        regions()
        return SsSketch.extrude(regionsHandle, i, plane, from, to)
    }

    /** Select tool: a tap inside a region selects it, a second tap deselects it, a tap outside clears (web). */
    fun selectTap(p: DoubleArray) {
        regions()
        val i = SsSketch.regionAt(regionsHandle, p[0], p[1])
        selectedAt = if (i < 0 || i == selectedRegion()) null else regionList[i].point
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

    /** Every line and circle as straight segments (ax, ay, bx, by), circles as [CIRCLE_SEG]-gons, for a kept sketch. */
    fun segments(): List<DoubleArray> {
        val out = mutableListOf<DoubleArray>()
        val all = SsSketch.lines(sketch)
        for (i in 0 until all.size / 6) out.add(all.copyOfRange(i * 6 + 2, i * 6 + 6))
        val cs = SsSketch.circles(sketch)
        for (i in 0 until cs.size / 5) {
            val ring = ring(cs[i * 5 + 2], cs[i * 5 + 3], cs[i * 5 + 4], CIRCLE_SEG)
            for (k in 0 until CIRCLE_SEG) out.add(doubleArrayOf(ring[k][0], ring[k][1], ring[k + 1][0], ring[k + 1][1]))
        }
        return out
    }

    /**
     * A size shown on the sketch (web: dimSegment); [edit] is set when tapping it can type a new size, [title] names
     * that dialog. [radius]: a is a circle's centre and b a point on it; the label shows R while dragging and the
     * diameter afterwards (web). [away]: the dimension line goes on the side of a-b away from this point (a
     * rectangle's centre), so a rectangle's labels sit outside it. [pair]: the field also takes "width x height".
     */
    class Dim(val a: DoubleArray, val b: DoubleArray, val live: Boolean, val edit: ((Double) -> Unit)?,
              val radius: Boolean = false, val title: String = "Length", val away: DoubleArray? = null,
              val pair: ((Double, Double) -> Unit)? = null)

    /** Every size shown now: the line, side, radius or diameter being drawn or placed last; width and height of a rectangle. */
    fun dimensions(): List<Dim> {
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

    /** "2 closed regions" (web: the line hint), or "" with none. */
    private fun regionCount(): String {
        val n = regions().size
        return if (n == 0) "" else "$n closed region${if (n == 1) "" else "s"}"
    }

    /** The web build's status line for these tools (hint). */
    fun hint(fingerDraws: Boolean): String {
        val snapNote = if (lastSnap != SsSketch.NONE && lastSnap != SsSketch.GRID) " · snapped to ${KIND_NAME[lastSnap]}" else ""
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
        if (len < 1e-9) return FloatArray(0)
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
        if (regionsHandle != 0L) SsSketch.regionsFree(regionsHandle)
        regionsHandle = 0L
        SsSketch.free(sketch)
    }

    companion object {
        const val SELECT = 0
        const val LINE = 1
        const val POLYLINE = 2
        const val RECT = 3
        const val CIRCLE = 4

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
            SsSketch.QUADRANT to "Quadrant", SsSketch.EDGE to "On edge", SsSketch.EDGE_X to "Edge")
        /** web: the snap kind names in the status line */
        val KIND_NAME = mapOf(SsSketch.ORIGIN to "origin", SsSketch.ENDPOINT to "endpoint",
            SsSketch.START to "start point", SsSketch.HORIZONTAL to "horizontal", SsSketch.VERTICAL to "vertical",
            SsSketch.MIDPOINT to "midpoint", SsSketch.INTERSECTION to "intersection", SsSketch.CENTRE to "centre",
            SsSketch.QUADRANT to "quadrant", SsSketch.EDGE to "edge", SsSketch.EDGE_X to "edge intersection")

        fun same(p: DoubleArray, q: DoubleArray) = hypot(p[0] - q[0], p[1] - q[1]) < 1e-9

        /** n + 1 points round a circle, the last equal to the first. */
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

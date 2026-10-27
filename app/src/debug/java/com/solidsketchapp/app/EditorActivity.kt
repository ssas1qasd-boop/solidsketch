package com.solidsketchapp.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.animation.LinearInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Debug-only native Editor (milestone 5): the 3D view with the web build's grid, axes and camera, the sketch plane
 * picker (step 5.1), the sketch tools and regions (steps 5.2-5.4, [SketchTools]) and Extrude with bodies (step 5.5,
 * [Extruder]), and sketching on a body face or an offset plane with the 2D button and Auto view turn (step 5.7,
 * [SketchPlane]). Gestures as in the web build: in a
 * sketch tool one finger draws (drag, or tap point by point), otherwise it turns the view; two fingers pinch to zoom
 * and move it. Camera and sketch geometry are in sscore (SsView, SsSketch); this class keeps only the UI state.
 */
class EditorActivity : ComponentActivity() {
    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: EditorRenderer

    // the camera in dp (the web build's CSS pixels); changed in place by SsView
    private val cam = SsView.cameraDefault(1.0, 1.0)
    private val tools = SketchTools(::toast)
    private val extruder by lazy { Extruder(this, ::toast) { redraw() } }
    // undo / redo (step 6.1): what a step keeps and how it is put back (web: snapshot, restore)
    private val history by lazy { History(object : History.Model {
        override val bodies get() = extruder.bodies
        override val sketch get() = tools.sketch
        override val plane get() = this@EditorActivity.plane
        override val kept get() = this@EditorActivity.kept
        override val lineStart get() = tools.lineStart
        override fun restore(s: History.Snap) {
            extruder.setBodies(s.bodies)
            tools.restore(s.sketch, s.lineStart)  // the face's edges and the origin come back with the sketch
            this@EditorActivity.plane = s.plane
            face = null
            offset = null
            this@EditorActivity.kept = s.kept.copyOf()
            // the selection is not part of a step (web); it stays while its body is there (checked in redraw)
            selBody?.let { b -> if (selFace >= 0 && s.bodies.any { it === b }) face = facePlane(b, selFace) }
        }
    }) }
    private var trimToastShown = false
    private var keypad by mutableStateOf<Keypad?>(null)          // the number pad open now (web: xtKeypad)
    private var heightAt: DoubleArray? = null                    // where the Height and Type offset buttons are, dp
    private var offsetAt: DoubleArray? = null
    private var plane by mutableStateOf<SketchPlane?>(null)
    private var face by mutableStateOf<SketchPlane?>(null)       // the selected face when it is flat (Sketch, Offset plane)
    // the selection (step 6.2; web: S.selectedId, S.selectedFace): a body with one face of it, or the whole body (face
    // -1); or an edge (Chamfer / Fillet on it come in milestone 8). Not part of an undo step (web).
    private var selBody: Extruder.Body? = null
    private var selFace = -1
    private var selEdge: Pick? = null
    private var press: Pick? = null      // what a tap here would pick, lit while the finger rests (web: HOV)
    private var status: String? = null  // the status line (web: xtStatusText), worked out when the selection changes
    private var statusKey: List<Any?> = emptyList()
    private var lastTapT = 0L            // the last tap, for a double tap (web: lastTapTime, lastTapPos)
    private var lastTapX = 0.0
    private var lastTapY = 0.0
    private var offset by mutableStateOf<Offset?>(null)          // the offset plane being set (web: OP)
    private var menu by mutableStateOf(false)
    private val prefs by lazy { getSharedPreferences("editor", MODE_PRIVATE) }
    private var autoTurn by mutableStateOf(true)                 // web: localStorage 'ss.autoTurn', default on
    private var fingerDraws by mutableStateOf(true)  // web: S.fingerDraws (chip "Finger: draw" / "Finger: orbit")
    private var version by mutableStateOf(0)         // bumped on every change, so the panel and labels follow
    private var circleEdit by mutableStateOf(false)  // the selected circle's X, Y and radius (Edit sketch)
    private var kept = FloatArray(0)                 // lines of sketches left behind by "Change plane" (web: S.kept)
    private var toastText by mutableStateOf<String?>(null)
    private var toastId by mutableStateOf(0)
    private var anim: ValueAnimator? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderer = EditorRenderer()
        autoTurn = prefs.getBoolean(AUTO_TURN, true)
        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setEGLConfigChooser(Antialiased())
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
                val density = resources.displayMetrics.density
                val w = max(1, r - l) / density.toDouble()
                val h = max(1, b - t) / density.toDouble()
                cam[SsView.WIDTH] = w
                cam[SsView.HEIGHT] = h
                // draw at the web build's pixel ratio (at most 2 pixels per dp) so lines are as thick as there
                val ratio = min(density.toDouble(), MAX_PIXEL_RATIO)
                holder.setFixedSize((w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1))
                redraw()
            }
            setOnTouchListener(Gestures())
        }
        setContent {
            // left to right on every phone language, like the web build (an Arabic phone would mirror rows and the keypad)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                MaterialTheme(colorScheme = lightColorScheme()) {  // light, like the web build in the app
                    Screen()
                }
            }
        }
        redraw()
    }

    override fun onResume() {
        super.onResume()
        glView.onResume()
    }

    override fun onPause() {
        anim?.cancel()
        glView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        history.clear()
        extruder.clear()
        tools.free()
        super.onDestroy()
    }

    private val sketching get() = tools.onSketch  // a drawing tool or Edit sketch: the grid lies on the plane

    private fun redraw() {
        val p = plane
        // the grid lies on the sketch plane only while sketching
        val grid = if (sketching && p != null) p.basis else SsView.planeBasis(SsView.TOP)
        val overlay = mutableListOf<EditorRenderer.Batch>()
        offset?.let { overlay.addAll(it.batches()) }
        face?.let { overlay.add(faceOutline(it)) }
        if (kept.isNotEmpty()) overlay.add(EditorRenderer.Batch(GLES30.GL_LINES, KEPT_LINE, kept))
        if (p != null) overlay.addAll(tools.overlay(toWorld(p), SsView.worldPerPx(cam, null)))
        val s = arrowTarget()
        if (s != null && !extruder.busy) overlay.addAll(extruder.arrowBatches(s, cam))
        val preview = if (s != null && s.dragging) extruder.preview(s) else FloatArray(0)
        // red while letting go would cut, else the colour of the body it joins or makes (owner, step 5.8)
        val color = if (s != null && s.dragging) extruder.previewColor(s) else Extruder.PALETTE[0]
        val ratio = min(resources.displayMetrics.density.toDouble(), MAX_PIXEL_RATIO).toFloat()
        // the selection and the press highlight (step 6.2), drawn in Select only (web: syncFaceHighlight, setHover)
        if (selBody?.let { it !in extruder.bodies } == true) clearSelection()  // gone: undo, delete
        if (selEdge?.body?.let { it !in extruder.bodies } == true) selEdge = null
        if (press?.body?.let { it !in extruder.bodies } == true) press = null
        val shaded = mutableListOf<EditorRenderer.Batch>()
        val showSel = !sketching && offset == null
        val sb = selBody
        if (showSel && sb != null && selFace >= 0) {
            // web: the selected face turns blue, and its parts hidden behind the body show through (x-ray)
            val t = sb.faceTris(selFace)
            shaded.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, FACE_BLUE, t))
            overlay.add(0, EditorRenderer.Batch(GLES30.GL_TRIANGLES, FACE_XRAY, positions(t), alpha = 0.38f))
        }
        selEdge?.let { if (showSel) overlay.add(thick(chainSegs(it.body!!, it.index), SEL_EDGE)) }
        press?.let { overlay.addAll(pressBatches(it)) }
        updateStatus()
        renderer.setState(EditorRenderer.State(cam.copyOf(), grid, sketching && p == null, overlay, ratio,
            extruder.bodies, preview, color, previewThrough = color == Extruder.CUT_RED,
            selected = if (showSel && selFace < 0) sb else null, shaded = shaded))
        glView.requestRender()
        version++
    }

    /** Before a command changes the model (web: record / step): one undo step named [label]. */
    private fun step(label: String) {
        if (extruder.busy) return
        history.record(label)
        if (history.trimmed && !trimToastShown) {
            trimToastShown = true
            toast("Undo keeps the last ${history.size} steps (memory limit)")
        }
    }

    /** The name of the drawing tool's step. */
    private fun toolStep() = when (tools.tool) {
        SketchTools.LINE -> "Line"
        SketchTools.POLYLINE -> "Polyline"
        SketchTools.RECT -> "Rectangle"
        SketchTools.CIRCLE -> "Circle"
        else -> "Edit sketch"
    }

    /** Undo ([back]) or Redo (web: undo / redo): an extrusion being set up is kept first, as one step (web: SESSION = null). */
    private fun historyMove(back: Boolean) {
        if (extruder.busy) { toast("Still working · wait or tap Cancel"); return }
        if (extruder.session != null) extruder.end()
        anim?.cancel()
        val name = if (back) history.undo() else history.redo()
        toast(when {
            name != null -> "${if (back) "Undo" else "Redo"} · $name"
            back -> "Nothing to undo"
            else -> "Nothing to redo"
        })
        redraw()
    }

    /** Plane (u, v) to world xyz, raised 0.02 mm off the plane like the web build's sketch (to3(p, 0.02)). */
    private fun toWorld(p: SketchPlane): (Double, Double) -> FloatArray =
        { u, v -> p.toWorld(u, v, 0.02).let { w -> FloatArray(3) { w[it].toFloat() } } }

    private fun worldOf(p: SketchPlane, u: Double, v: Double) = p.toWorld(u, v, 0.02)

    /** The selected face's outline and holes, drawn like a selected region (web: the face highlight). */
    private fun faceOutline(f: SketchPlane): EditorRenderer.Batch {
        val out = ArrayList<Float>()
        for (l in f.loopList()) {
            val n = l.size / 2
            for (i in 0 until n) for (j in intArrayOf(i, (i + 1) % n))
                f.toWorld(l[2 * j], l[2 * j + 1], 0.02).forEach { out.add(it.toFloat()) }
        }
        return EditorRenderer.Batch(GLES30.GL_LINES, FACE_SEL, out.toFloatArray())
    }

    /**
     * The offset plane being set (web: OP {base, d, size}): parallel to [base] (origin, u, v, n), [d] mm along its
     * normal, shown as a see-through cyan square of [size] mm round (cu, cv) of the base.
     */
    private class Offset(val base: DoubleArray, val cu: Double, val cv: Double, val size: Double) {
        var d = 1.0
        fun batches(): List<EditorRenderer.Batch> {
            val p = SketchPlane.offset(base, d)
            val h = size / 2
            fun at(u: Double, v: Double) = p.toWorld(cu + u, cv + v).map { it.toFloat() }
            val fill = listOf(-h to -h, h to -h, h to h, -h to -h, h to h, -h to h).flatMap { (u, v) -> at(u, v) }
            val edge = listOf(-h to -h, h to -h, h to -h, h to h, h to h, -h to h, -h to h, -h to -h)
                .flatMap { (u, v) -> at(u, v) }
            return listOf(EditorRenderer.Batch(GLES30.GL_TRIANGLES, OFFSET_COLOR, fill.toFloatArray(), alpha = 0.25f),
                EditorRenderer.Batch(GLES30.GL_LINES, OFFSET_COLOR, edge.toFloatArray(), alpha = 0.9f))
        }
    }

    private fun setTool(t: Int) {
        if (extruder.session != null && t != tools.tool) finishExtrude()
        tools.tool = t
        redraw()
    }

    /** What the extrude arrow stands on (web: gizmoTarget): the live session, or the selected region while a sketch
     *  tool or Select is on and nothing is being drawn. */
    private fun arrowTarget(): Extruder.Session? {
        extruder.session?.let { return it }
        val p = plane ?: return null
        if (tools.drawing != null || !(sketching || tools.tool == SketchTools.SELECT)) return null
        val i = tools.selectedRegion()
        return if (i < 0) null else extruder.target(tools, listOf(i), p)
    }

    /** Keeps the extrusion and leaves the command (web: tap on empty space after an extrusion, endSession). */
    private fun finishExtrude() {
        if (extruder.busy) { toast("Still working · wait or tap Cancel"); return }
        val s = extruder.end() ?: return
        if (abs(s.built) > 1e-9) {
            tools.clearAll()  // web: the sketch that made the body is used up
            tools.tool = SketchTools.SELECT
            toast(if (s.didCut) "Done · the sketch went through the body and cut it" else "Done · the result is kept")
        }
        redraw()
    }

    /** Extrude / Extrude all (web: the Extrude chip with the height and Direction): no arrow, straight to the result. */
    private fun extrudeNow(indices: List<Int>) {
        val p = plane ?: return
        if (extruder.busy || indices.isEmpty()) return
        val s = extruder.target(tools, indices, p) ?: return
        step("Extrude")
        extruder.start(s)
        s.value = if (extruder.direction == Extruder.BACK) -extruder.height else extruder.height
        extruder.apply(tools, s) { ok -> if (ok) finishExtrude() else { extruder.cancel(); redraw() } }
        redraw()
    }

    /** Plane (u, v) to screen dp on the current sketch plane. */
    private fun projector(): SketchTools.Project {
        val p = plane ?: SketchPlane.principal(SsView.TOP)
        return SketchTools.Project { u, v -> SsView.project(cam, worldOf(p, u, v)) }
    }

    /** Where the screen point (x, y) dp meets the sketch plane, in plane coordinates; null if it does not. */
    private fun planeHit(x: Double, y: Double): DoubleArray? {
        val p = plane ?: return null
        val hit = SsView.planeRayHit(p.basis, SsView.ray(cam, x, y)) ?: return null
        return doubleArrayOf(hit[0], hit[1])
    }

    /** The snap distance (about 24 dp, owner decision D4) and the grid step for the current view, in mm. */
    private fun updateSnap() {
        val wpp = SsView.worldPerPx(cam, null)
        tools.tol = SNAP_DP * wpp
        tools.grid = SsSketch.gridStep(wpp)
    }

    /** Picks a principal plane (web: the plane cards). */
    private fun pickPlane(which: Int) {
        setSketchPlane(SketchPlane.principal(which),
            "Sketching on the ${SketchPlane.PRINCIPAL_NAMES[which]} plane — the grid now lies on it")
    }

    /**
     * Sketches on [p] (web: setSketchPlane): the sketch so far stays on screen as a kept sketch, a face's edges become
     * snap and region references, a drawing tool comes on, and with Auto view turn on the view turns to look straight
     * at it (owner's decision 2026-10-19; web v27: the Auto view turn switch).
     */
    private fun setSketchPlane(p: SketchPlane, message: String) {
        if (extruder.session != null) finishExtrude()
        if (extruder.busy) return
        step("Sketch plane")
        archiveSketch()
        plane = p
        clearSelection()
        offset = null
        tools.setFace(p.loops, p.originUv())
        if (!tools.onSketch) tools.tool = SketchTools.LINE
        toast(message)
        redraw()
        if (autoTurn) viewPlane()
    }

    /** The sketch on the current plane stays on screen as lines (web: archiveSketch, S.kept) and is cleared. */
    private fun archiveSketch() {
        val p = plane ?: return
        val w = toWorld(p)
        val add = ArrayList<Float>()
        for (l in tools.segments()) {
            add.addAll(w(l[0], l[1]).toList())
            add.addAll(w(l[2], l[3]).toList())
        }
        kept += add.toFloatArray()
        tools.clearAll()
    }

    /** Back to the plane picker; the sketch stays on screen as a kept sketch (web: useGroundPlane, archiveSketch). */
    private fun changePlane() {
        if (extruder.session != null) finishExtrude()
        if (extruder.busy) return
        step("Change plane")
        archiveSketch()
        tools.setFace(null, doubleArrayOf(0.0, 0.0))
        plane = null
        offset = null
        redraw()
    }

    /** Sketch on the selected face (web: the face panel's Sketch chip, or a tap on a face with no plane set). */
    private fun sketchOnFace(f: SketchPlane) {
        setSketchPlane(f, "Sketching on a ${f.name.replaceFirstChar { it.lowercase() }} — tap Change plane to go back")
    }

    /** Starts an offset plane from the selected face, else from the sketch plane (web: opStart). */
    private fun startOffset() {
        val f = face
        val p = plane
        offset = when {
            f != null -> {
                val e = f.faceExtent() ?: return
                Offset(f.basis, (e[0] + e[2]) / 2, (e[1] + e[3]) / 2, 1.4 * max(e[2] - e[0], e[3] - e[1]))
            }
            p != null -> Offset(p.basis, 0.0, 0.0, 10.0)
            else -> return
        }
        redraw()
    }

    /** Sketch on the offset plane being set (web: opSketch). */
    private fun sketchOnOffset() {
        val o = offset ?: return
        setSketchPlane(SketchPlane.offset(o.base, o.d), "Sketching on the offset plane")
    }

    /** The body face under the screen point (x, y) dp: the body and its triangle, or null (web: pick, C.rayMesh). */
    private fun faceAt(x: Double, y: Double): Pair<Extruder.Body, Int>? {
        val ray = SsView.ray(cam, x, y)
        var best: Pair<Extruder.Body, Int>? = null
        var bestT = Double.MAX_VALUE
        for (b in extruder.bodies) {
            val hit = SsSketch.rayHit(b.mesh, ray) ?: continue
            if (hit[1] < bestT) { bestT = hit[1]; best = b to hit[0].toInt() }
        }
        return best
    }

    /** The flat face under (x, y) dp as a sketch plane; a toast if it is curved. Null if there is none. */
    private fun flatFaceAt(x: Double, y: Double): SketchPlane? {
        val (b, tri) = faceAt(x, y) ?: return null
        return SketchPlane.face(b, tri) ?: run { toast("That face is curved · pick a flat face"); null }
    }

    /** A body under the screen point: its triangle and the distance along the ray (step 6.2). */
    private class Hit(val body: Extruder.Body, val tri: Int, val dist: Double) {
        val face get() = body.faces[tri]
    }

    /** What a tap picks (step 6.2): a body's face or edge (index: face number, or edge chain), or a sketch region
     *  (body null); [dist] is an edge's distance on screen, dp. A sketch line or circle centre (press highlight only)
     *  carries its plane points in [uv]: ax, ay, bx, by, or cx, cy. */
    private class Pick(val kind: Int, val body: Extruder.Body?, val index: Int, val dist: Double = 0.0,
                       val uv: DoubleArray? = null)

    /** The nearest body under (x, y) dp (web: pick, C.rayMesh). */
    private fun pickAt(x: Double, y: Double): Hit? {
        val ray = SsView.ray(cam, x, y)
        var best: Hit? = null
        for (b in extruder.bodies) {
            val h = SsFaces.pick(b.mesh, ray) ?: continue
            if (best == null || h[1] < best.dist) best = Hit(b, h[0].toInt(), h[1])
        }
        return best
    }

    /** web edgeAt: the edge nearest to (x, y) on screen within [tol] dp, of [only] or of every body; an edge behind the
     *  surface [hit] (the nearest under the point) does not count. */
    private fun edgeAt(x: Double, y: Double, tol: Double, only: Extruder.Body?, hit: Hit?): Pick? {
        var best: Pick? = null
        for (b in only?.let { listOf(it) } ?: extruder.bodies) {
            val e = SsFaces.edgeAt(b.mesh, cam, x, y, tol, hit?.dist ?: -1.0) ?: continue
            if (best == null || e[1] < best.dist) best = Pick(PICK_EDGE, b, e[0].toInt(), e[1])
        }
        return best
    }

    /** The edge a tap picks (web: filTap): next to a body, an edge within 15 dp; on a face only within 8 dp and nearer
     *  to it than to the rest of the face's outline (under 30 % of the way across), so the middle of any face, however
     *  small or far away, still picks the face. */
    private fun tapEdge(x: Double, y: Double, hit: Hit?): Pick? {
        val e = edgeAt(x, y, if (hit != null) 8.0 else 15.0, null, hit) ?: return null
        if (hit != null) {
            val f = hit.face.toDouble()
            val ds = hit.body.chains.withIndex().filter { (_, c) -> c[0] == f || c[1] == f }
                .map { (i, _) -> SsFaces.chainScreenDist(hit.body.mesh, cam, i, x, y) }.sorted()
            if (ds.size >= 2 && !(e.dist < 0.3 * (ds[0] + ds[1]))) return null
        }
        return e
    }

    /** The sketch region under (x, y) dp when it is in front of the bodies (web: a region nearer than the body hit
     *  wins): its index and plane point, or null. */
    private fun regionAt(x: Double, y: Double, hit: Hit?): Pair<Int, DoubleArray>? {
        val p = plane ?: return null
        if (tools.drawing != null) return null
        val h = SsView.planeRayHit(p.basis, SsView.ray(cam, x, y)) ?: return null
        val uv = doubleArrayOf(h[0], h[1])
        val i = tools.regionIndexAt(uv)
        return if (i >= 0 && h[2] < (hit?.dist ?: Double.MAX_VALUE)) i to uv else null
    }

    /** The sketch line under (x, y) within 14 dp (web: lineAt; circles count as their 96-gon's sides), or null. */
    private fun lineAt(x: Double, y: Double): Pick? {
        val proj = projector()
        var best: Pick? = null
        for (l in tools.segments()) {
            val a = proj.at(l[0], l[1]) ?: continue
            val b = proj.at(l[2], l[3]) ?: continue
            val dx = b[0] - a[0]
            val dy = b[1] - a[1]
            val l2 = (dx * dx + dy * dy).takeIf { it > 0 } ?: 1.0
            val u = (((x - a[0]) * dx + (y - a[1]) * dy) / l2).coerceIn(0.0, 1.0)
            val d = hypot(a[0] + dx * u - x, a[1] + dy * u - y)
            if (d < 14 && (best == null || d < best.dist)) best = Pick(PICK_LINE, null, -1, d, l.copyOf())
        }
        return best
    }

    /** The circle centre under (x, y) within 22 dp (web: circleCentreAt), or null. */
    private fun centreAt(x: Double, y: Double): Pick? {
        val proj = projector()
        val cs = SsSketch.circles(tools.sketch)
        var best: Pick? = null
        for (i in 0 until cs.size / 5) {
            val q = proj.at(cs[i * 5 + 2], cs[i * 5 + 3]) ?: continue
            val d = hypot(q[0] - x, q[1] - y)
            if (d < 22 && (best == null || d < best.dist)) best = Pick(PICK_CENTRE, null, -1, d, doubleArrayOf(cs[i * 5 + 2], cs[i * 5 + 3]))
        }
        return best
    }

    /**
     * What a tap at (x, y) would pick, lit while the finger rests there (web: hoverTargetAt). In a sketch tool: a circle
     * centre, a sketch line, a region. In Select: a sketch line, a region in front of the bodies, an edge (on a face only
     * within 8 dp, else 12), or the face.
     */
    private fun pressTarget(x: Double, y: Double): Pick? {
        if (offset != null || extruder.session != null || tools.drawing != null) return null
        if (sketching) {
            if (plane == null) return null
            centreAt(x, y)?.let { return it }
            lineAt(x, y)?.let { return it }
            return regionAt(x, y, null)?.let { Pick(PICK_REGION, null, it.first) }
        }
        if (tools.tool != SketchTools.SELECT) return null
        val h = pickAt(x, y)
        if (plane != null) lineAt(x, y)?.let { return it }
        regionAt(x, y, h)?.let { return Pick(PICK_REGION, null, it.first) }
        edgeAt(x, y, if (h != null) 8.0 else 12.0, h?.body, h)?.let { return it }
        return h?.let { Pick(PICK_FACE, it.body, it.face) }
    }

    /**
     * A tap in Select (web: onTap, the select branch; owner decision E3, copied from the web code): a sketch region in
     * front of the bodies selects it (a second tap deselects it); an edge is picked as [tapEdge] says; a tap on a body
     * that is not selected selects it and the face touched; on the selected body it selects the face touched there; a
     * tap on empty space clears the selection. A double tap selects the whole body (see Gestures).
     */
    private fun selectTap(x: Double, y: Double) {
        val hit = pickAt(x, y)
        regionAt(x, y, hit)?.let { (_, uv) ->
            clearSelection()
            tools.selectTap(uv)
            redraw()
            return
        }
        tools.clearRegion()
        val e = tapEdge(x, y, hit)
        if (e != null || hit == null) {
            clearSelection()
            selEdge = e
            redraw()
            return
        }
        selEdge = null
        val flat = SsFaces.faceInfo(hit.body.mesh, hit.face)?.get(7) == 1.0
        if (hit.body === selBody) {
            if (!flat) toast("Curved face — push/pull works on flat faces. Move/Rotate can move or turn it.")
        } else selBody = hit.body
        selFace = hit.face
        face = if (flat) SketchPlane.face(hit.body, hit.tri) else null
        redraw()
    }

    /** A double tap on a body (web: Shapr3D's double tap): the whole body is selected. */
    private fun selectWholeBody(b: Extruder.Body) {
        tools.clearRegion()
        selEdge = null
        selBody = b
        selFace = -1
        face = null
        toast("Whole body selected")
        redraw()
    }

    private fun clearSelection() {
        selBody = null
        selFace = -1
        selEdge = null
        face = null
    }

    /** Face [f] of [b] as a sketch plane, or null if it is not flat. */
    private fun facePlane(b: Extruder.Body, f: Int): SketchPlane? {
        val tri = b.faces.indexOfFirst { it == f }
        return if (tri < 0 || SsFaces.faceInfo(b.mesh, f)?.get(7) != 1.0) null else SketchPlane.face(b, tri)
    }

    /** Delete in the body panel (web: deleteSelected): one undo step. */
    private fun deleteSelected() {
        val b = selBody ?: return
        if (extruder.busy) return
        if (extruder.session != null) finishExtrude()
        step("Delete ${b.name}")
        clearSelection()
        extruder.setBodies(extruder.bodies.filter { it !== b })
        toast("Deleted ${b.name} · Undo brings it back")
        redraw()
    }

    /** web zoomTo: the view centres on the body's box, 1.8 times its diagonal away; null: the start view (Reset view). */
    private fun zoomTo(b: Extruder.Body?) {
        anim?.cancel()
        if (b == null) SsView.cameraDefault(cam[SsView.WIDTH], cam[SsView.HEIGHT]).copyInto(cam)
        else {
            val bb = b.bounds
            for (k in 0..2) cam[k] = (bb[k] + bb[3 + k]) / 2
            cam[SsView.DIST] = max(0.01, hypot(hypot(bb[3] - bb[0], bb[4] - bb[1]), bb[5] - bb[2]) * 1.8)
        }
        redraw()
    }

    /** The status line (web: xtStatusText): "1 face · R · Ø · area", "1 body · area · volume"; for an edge its length. */
    private fun updateStatus() {
        val b = selBody
        val key = listOf(b, selFace, selEdge?.body, selEdge?.index, sketching, offset == null)
        if (key == statusKey) return
        statusKey = key
        val e = selEdge
        status = when {
            sketching || offset != null -> null
            e != null -> "1 edge · ${xtNum(e.body!!.chains[e.index][3])} mm"
            b == null -> null
            selFace >= 0 -> {
                val a = SsFaces.faceInfo(b.mesh, selFace)?.get(0) ?: 0.0
                val cy = SsFaces.faceCylinder(b.mesh, selFace)
                if (cy != null) "1 face · R ${xtNum(cy[0])} mm · Ø ${xtNum(2 * cy[0])} mm · ${xtNum(a)} mm²"
                else "1 face · ${xtNum(a)} mm²"
            }
            else -> "1 body · ${xtNum(SsFaces.area(b.mesh))} mm² · ${xtNum(abs(SsNative.volume(b.mesh)))} mm³"
        }
    }

    /** Edge chain [i] of [b] as segments (6 floats each). */
    private fun chainSegs(b: Extruder.Body, i: Int): FloatArray {
        val c = b.chains[i]
        val n = (c.size - 4) / 3
        val closed = c[2] == 1.0
        val m = if (closed) n else n - 1
        val out = FloatArray(max(0, m) * 6)
        for (k in 0 until m) for (j in 0..2) {
            out[k * 6 + j] = c[4 + 3 * k + j].toFloat()
            out[k * 6 + 3 + j] = c[4 + 3 * ((k + 1) % n) + j].toFloat()
        }
        return out
    }

    /** Segments as bands about [px] dp wide that face the eye, so they show thick (web: segsObj; GL lines are thin). */
    private fun thick(segs: FloatArray, color: Int, px: Double = 3.2): EditorRenderer.Batch {
        val eye = SsView.position(cam)
        val out = FloatArray(segs.size * 3)
        var k = 0
        for (i in 0 until segs.size / 6) {
            val a = DoubleArray(3) { segs[i * 6 + it].toDouble() }
            val b = DoubleArray(3) { segs[i * 6 + 3 + it].toDouble() }
            val m = DoubleArray(3) { (a[it] + b[it]) / 2 }
            val d = DoubleArray(3) { b[it] - a[it] }
            val v = DoubleArray(3) { m[it] - eye[it] }
            val sx = d[1] * v[2] - d[2] * v[1]
            val sy = d[2] * v[0] - d[0] * v[2]
            val sz = d[0] * v[1] - d[1] * v[0]
            val l = sqrt(sx * sx + sy * sy + sz * sz)
            if (!(l > 0)) continue
            val w = SsView.worldPerPx(cam, m) * px / 2 / l
            val s = doubleArrayOf(sx * w, sy * w, sz * w)
            for ((p, sign) in listOf(a to -1, a to 1, b to 1, a to -1, b to 1, b to -1))
                for (j in 0..2) out[k++] = (p[j] + sign * s[j]).toFloat()
        }
        return EditorRenderer.Batch(GLES30.GL_TRIANGLES, color, out.copyOf(k), alpha = 0.98f)
    }

    /** The press highlight (web: setHover): a face lit warm yellow with its outline, an edge or a sketch line as a thick
     *  line, a circle centre as a big dot, a region orange. */
    private fun pressBatches(h: Pick): List<EditorRenderer.Batch> {
        val b = h.body
        return when {
            h.kind == PICK_REGION -> plane?.let { p ->
                listOf(EditorRenderer.Batch(GLES30.GL_TRIANGLES, HOVER_REGION, tools.regionFill(h.index, toWorld(p)), alpha = 0.35f))
            } ?: emptyList()
            h.kind == PICK_LINE -> plane?.let { p ->
                val l = h.uv!!
                listOf(thick(toWorld(p)(l[0], l[1]) + toWorld(p)(l[2], l[3]), HOVER))
            } ?: emptyList()
            h.kind == PICK_CENTRE -> plane?.let { p ->
                val c = h.uv!!
                listOf(EditorRenderer.Batch(GLES30.GL_POINTS, HOVER, p.toWorld(c[0], c[1], 0.03).map { it.toFloat() }.toFloatArray(), size = 16f))
            } ?: emptyList()
            b == null -> emptyList()
            h.kind == PICK_EDGE -> listOf(thick(chainSegs(b, h.index), HOVER))
            else -> {
                val f = h.index.toDouble()
                val outline = b.chains.indices.filter { b.chains[it][0] == f || b.chains[it][1] == f }
                    .map { chainSegs(b, it) }.fold(FloatArray(0)) { acc, x -> acc + x }
                listOf(EditorRenderer.Batch(GLES30.GL_TRIANGLES, HOVER, positions(b.faceTris(h.index)), alpha = 0.36f, depth = true),
                    thick(outline, HOVER))
            }
        }
    }

    /** The view straight at the sketch plane (web: lookAtPlane): seen from the camera's side unless it is a body face,
     *  framing the sketch, else the face. */
    private fun viewPlane() {
        val p = plane ?: return
        val from = cam.copyOf()
        val eye = SsView.position(cam)
        val n = p.normal
        val front = (0..2).sumOf { (eye[it] - p.basis[it]) * n[it] } >= 0
        val look = if (p.onFace || front) p else p.flipped()
        val segs = tools.segments()
        val extent = if (segs.isNotEmpty()) doubleArrayOf(segs.minOf { min(it[0], it[2]) }, segs.minOf { min(it[1], it[3]) },
                                                          segs.maxOf { max(it[0], it[2]) }, segs.maxOf { max(it[1], it[3]) })
                     else p.faceExtent()
        val to = SsView.lookAtPlane(cam, look.basis, extent?.let { e ->
            if (look === p) e else doubleArrayOf(e[0], -e[3], e[2], -e[1])  // flipped: v turned
        })
        if (extent == null && p.principal == null) {  // nothing drawn: keep the distance, aim at the target on the plane
            val q = p.toPlane(doubleArrayOf(cam[0], cam[1], cam[2]))
            val t = p.toWorld(q[0], q[1])
            for (k in 0..2) to[k] = t[k]
            to[SsView.DIST] = cam[SsView.DIST]
        }
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            interpolator = LinearInterpolator()
            addUpdateListener {
                val k = 1 - (1 - it.animatedFraction.toDouble()).pow(3)
                for (i in 0..SsView.PITCH) cam[i] = from[i] + (to[i] - from[i]) * k
                redraw()
            }
            start()
        }
    }

    /** A short message near the top of the screen, as in the web build (#toast), clear of the bottom panel. */
    private fun toast(text: String) {
        toastText = text
        toastId++
    }

    /**
     * Tap at (x, y) dp: places a sketch point, or picks the plane card under it while the picker is shown; with the
     * Select tool it selects the closed region under it (web: tap a closed region in Select).
     */
    private fun tap(x: Double, y: Double) {
        if (extruder.session != null) {  // web: a tap away from the arrow keeps the result and leaves the command
            finishExtrude()
            return
        }
        if (offset != null) return  // the offset plane's panel is open: Sketch or Cancel there
        if (!sketching) {
            selectTap(x, y)
            return
        }
        if (tools.tool == SketchTools.EDIT && plane != null) {
            if (!tools.editTap(x, y, planeHit(x, y), projector())) {
                // web: in Edit sketch a tap on another body face sketches there
                val f = faceAt(x, y)?.let { (b, tri) -> SketchPlane.face(b, tri) }
                if (f != null && !samePlane(f, plane)) { sketchOnFace(f); return }
                // web: an empty tap leaves the sketch; here the sketch stays (no Undo before M6) and Select comes on
                setTool(SketchTools.SELECT)
                toast("Out of Edit sketch · the sketch stays")
            }
            redraw()
            return
        }
        if (plane != null) {
            val p = planeHit(x, y) ?: return
            updateSnap()
            step(toolStep())
            tools.tap(p)
            redraw()
            return
        }
        // no plane yet: a body face first, then the plane cards (web: faces are tried before the picker)
        if (faceAt(x, y) != null) {
            flatFaceAt(x, y)?.let { sketchOnFace(it) }
            return
        }
        val ray = SsView.ray(cam, x, y)
        var best: Int? = null
        var bestT = Double.MAX_VALUE
        for (k in SsView.TOP..SsView.SIDE) {
            val hit = SsView.planeRayHit(SsView.planeBasis(k), ray) ?: continue
            val (u, v, t) = Triple(hit[0], hit[1], hit[2])
            if (u in 0.0..CARD && v in 0.0..CARD && t < bestT) {
                best = k
                bestT = t
            }
        }
        if (best != null) pickPlane(best)
        else toast("Choose a sketch plane first: tap Top, Front or Side at the origin, or a body face")
    }

    /** Two planes that are the same (a face picked again). */
    private fun samePlane(a: SketchPlane, b: SketchPlane?): Boolean {
        if (b == null) return false
        val q = b.toPlane(a.basis.copyOfRange(0, 3))
        val dot = (0..2).sumOf { a.basis[9 + it] * b.basis[9 + it] }
        return abs(q[2]) < 1e-6 && dot > 1 - 1e-9
    }

    /**
     * The web build's gestures, in dp: one finger turns the view once it has moved 9 dp; a touch that did not turn the
     * view, or a quick one (under 220 ms, under 16 dp), is a tap; two fingers zoom about the point under them and move
     * the view with them.
     */
    private inner class Gestures : android.view.View.OnTouchListener {
        private var mode = 0  // 0 none, 1 one finger, 2 two fingers, 3 done (until every finger is up), 4 three fingers
        private var threeX = 0.0   // three fingers (web: threeStart): their mean x and when the third came down
        private var threeT = 0L
        private var downX = 0.0
        private var downY = 0.0
        private var downTime = 0L
        private var lastX = 0.0
        private var lastY = 0.0
        private var orbiting = false
        private var drawCandidate = false  // one finger in a sketch tool: a drag draws (web: gesture 'draw')
        private var onArrow: Extruder.Session? = null  // the finger holds the extrude arrow (web: gesture 'gizmo')
        private var reshape: SketchTools.Hit? = null    // the press is on a sketch point, line or circle (web: 'vertex')
        private var lastDist = 0.0
        private var pinchAt: DoubleArray? = null
        // the press highlight (step 6.2): shown once the finger has rested a moment, so a quick tap or the start of a
        // gesture does no picking work (web: pressTimer)
        private val showPress = Runnable {
            if (mode == 1 && !orbiting && hypot(lastX - downX, lastY - downY) <= PRESS_SLOP) {
                press = pressTarget(downX, downY)
                redraw()
            }
        }

        private fun endPress() {
            glView.removeCallbacks(showPress)
            if (press != null) { press = null; redraw() }
        }

        override fun onTouch(v: android.view.View, e: MotionEvent): Boolean {
            val d = resources.displayMetrics.density.toDouble()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    anim?.cancel()
                    mode = 1
                    downX = e.x / d; downY = e.y / d; lastX = downX; lastY = downY
                    downTime = SystemClock.uptimeMillis()
                    orbiting = false
                    onArrow = arrowTarget()?.takeIf { !extruder.busy && extruder.hitArrow(it, cam, downX, downY) }
                    onArrow?.let { s ->
                        if (extruder.session == null) { step("Extrude"); extruder.start(s) }
                        extruder.grab(s, SsView.ray(cam, downX, downY))
                        extruder.startReach(tools, s)
                        redraw()
                    }
                    reshape = null
                    if (onArrow == null && extruder.session == null && !extruder.busy && plane != null) {
                        updateSnap()
                        reshape = tools.reshapeAt(downX, downY, planeHit(downX, downY), projector(), SsView.worldPerPx(cam, null))
                    }
                    // web: a stylus always draws; a finger draws when "Finger: draw" is on
                    val pen = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
                    drawCandidate = tools.sketchTool && plane != null && (fingerDraws || pen) && onArrow == null && reshape == null
                    endPress()
                    if (onArrow == null && e.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER)
                        glView.postDelayed(showPress, PRESS_MS)
                }
                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2 && mode != 3) {
                    endPress()
                    if (tools.drawing != null) { tools.cancelDraw(); redraw() }  // a second finger cancels the stroke
                    if (tools.reshaping) { tools.cancelReshape(); redraw() }    // and a reshape (back to before)
                    reshape = null
                    releaseArrow()  // and ends an arrow drag (web: endGizmoDrag)
                    mode = 2
                    val (mx, my) = mid(e, d)
                    lastX = mx; lastY = my
                    lastDist = max(PINCH_MIN, spread(e, d))
                    pinchAt = SsView.pointUnder(cam, mx, my)
                } else if (e.pointerCount == 3 && mode == 2) {
                    mode = 4  // web: a three-finger swipe left is Undo, right is Redo
                    threeX = (0 until 3).sumOf { e.getX(it).toDouble() } / 3 / d
                    threeT = SystemClock.uptimeMillis()
                } else mode = 3
                MotionEvent.ACTION_MOVE -> when (mode) {
                    1 -> {
                        val x = e.x / d
                        val y = e.y / d
                        if (hypot(x - downX, y - downY) > PRESS_SLOP) endPress()
                        onArrow?.let { s ->
                            extruder.drag(s, SsView.ray(cam, x, y))
                            redraw()
                            return true
                        }
                        reshape?.let { h ->
                            if (!tools.reshaping && hypot(x - downX, y - downY) > SLOP && !run { step("Edit sketch"); tools.beginReshape(h) }) reshape = null
                            if (tools.reshaping) {
                                planeHit(x, y)?.let { tools.moveReshape(it) }
                                redraw()
                                lastX = x; lastY = y
                                return true
                            }
                        }
                        if (drawCandidate) {
                            if (tools.drawing == null && hypot(x - downX, y - downY) > SLOP) {
                                val start = planeHit(downX, downY)
                                if (start != null) { updateSnap(); tools.beginDraw(start) }
                                else drawCandidate = false  // off the plane: turn the view instead
                            }
                            if (tools.drawing != null) {
                                planeHit(x, y)?.let { tools.moveDraw(it) }
                                redraw()
                                lastX = x; lastY = y
                                return true
                            }
                        }
                        if (!orbiting && hypot(x - downX, y - downY) > SLOP) orbiting = true
                        if (orbiting) {
                            SsView.orbit(cam, x - lastX, y - lastY, null)  // empty scene: no pivot (web: pickPivot)
                            redraw()
                        }
                        lastX = x; lastY = y
                    }
                    2 -> if (e.pointerCount >= 2) {
                        val (mx, my) = mid(e, d)
                        val dist = max(PINCH_MIN, spread(e, d))
                        SsView.zoomAt(cam, mx, my, lastDist / dist, pinchAt)
                        SsView.pan(cam, mx - lastX, my - lastY, pinchAt)
                        lastDist = dist; lastX = mx; lastY = my
                        redraw()
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {  // lifting one of two fingers ends the gesture
                    if (mode == 4 && e.pointerCount == 3 && SystemClock.uptimeMillis() - threeT < SWIPE_MS) {
                        val dx = (0 until 3).sumOf { e.getX(it).toDouble() } / 3 / d - threeX
                        if (dx < -SWIPE_DP) historyMove(back = true) else if (dx > SWIPE_DP) historyMove(back = false)
                    }
                    mode = 3
                }
                MotionEvent.ACTION_UP -> {
                    endPress()
                    if (onArrow != null) releaseArrow()
                    else if (tools.reshaping) {
                        tools.endReshape()
                        redraw()
                    } else if (mode == 1 && tools.drawing != null) {
                        step(toolStep())
                        tools.endDraw()
                        redraw()
                    } else if (mode == 1) {
                        val x = e.x / d
                        val y = e.y / d
                        val quick = hypot(x - downX, y - downY) < TAP_SLOP && SystemClock.uptimeMillis() - downTime < TAP_MS
                        if (!orbiting || quick) {
                            // web: a second tap within 320 ms and 30 px on a body in Select selects the whole body; a
                            // double tap on empty space is just a tap
                            val now = SystemClock.uptimeMillis()
                            val dbl = now - lastTapT < DOUBLE_TAP_MS && hypot(x - lastTapX, y - lastTapY) < DOUBLE_TAP_DP
                            val hit = if (dbl && !sketching && tools.tool == SketchTools.SELECT && offset == null &&
                                          extruder.session == null) pickAt(x, y) else null
                            if (hit != null) {
                                selectWholeBody(hit.body)
                                lastTapT = 0
                            } else {
                                tap(x, y)
                                lastTapT = now; lastTapX = x; lastTapY = y
                            }
                        }
                    }
                    mode = 0
                }
                MotionEvent.ACTION_CANCEL -> {
                    endPress()
                    if (tools.drawing != null) { tools.cancelDraw(); redraw() }
                    if (tools.reshaping) { tools.cancelReshape(); redraw() }
                    releaseArrow()
                    mode = 0
                }
            }
            return true
        }

        /** Let go of the arrow: the result is built for the value reached (web: endGizmoDrag, applySession). */
        private fun releaseArrow() {
            val s = onArrow ?: return
            onArrow = null
            s.dragging = false
            if (abs(s.value) < 1e-9 && abs(s.built) < 1e-9) extruder.end()  // a tap on the arrow: nothing to keep
            else extruder.apply(tools, s)
            redraw()
        }

        private fun mid(e: MotionEvent, d: Double) = Pair((e.getX(0) + e.getX(1)) / 2 / d, (e.getY(0) + e.getY(1)) / 2 / d)
        private fun spread(e: MotionEvent, d: Double) = hypot((e.getX(0) - e.getX(1)).toDouble(), (e.getY(0) - e.getY(1)).toDouble()) / d
    }

    @Composable
    private fun Screen() {
        version  // read, so every change recomposes the panel and the labels
        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { glView }, modifier = Modifier.fillMaxSize())
            Labels()
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Text("DEBUG – native editor (M6.2)", color = Color.White, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.End).padding(end = 8.dp, top = 4.dp)
                        .background(Color(0xFFC81E1E)).padding(horizontal = 8.dp, vertical = 2.dp))
                // tools (web: TOOLS), then the sketch chips
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // web: Undo and Redo at the top left (owner decision E8), with the three-finger swipe
                    HistoryButton("Undo", history.canUndo) { historyMove(back = true) }
                    HistoryButton("Redo", history.canRedo) { historyMove(back = false) }
                    ToolButton("Select", tools.tool == SketchTools.SELECT) { setTool(SketchTools.SELECT) }
                    ToolButton("Line", tools.tool == SketchTools.LINE) { setTool(SketchTools.LINE) }
                    ToolButton("Polyline", tools.tool == SketchTools.POLYLINE) { setTool(SketchTools.POLYLINE) }
                    ToolButton("Rectangle", tools.tool == SketchTools.RECT) { setTool(SketchTools.RECT) }
                    ToolButton("Circle", tools.tool == SketchTools.CIRCLE) { setTool(SketchTools.CIRCLE) }
                    ToolButton("Edit sketch", tools.tool == SketchTools.EDIT) { setTool(SketchTools.EDIT) }
                    ToolButton("Grid snap", tools.gridSnap) { tools.gridSnap = !tools.gridSnap; redraw() }
                    if (tools.sketchTool) ToolButton(if (fingerDraws) "Finger: draw" else "Finger: orbit", fingerDraws) {
                        fingerDraws = !fingerDraws
                        toast(if (fingerDraws) "One finger draws · two fingers pan and zoom" else "One finger orbits · tap to place points")
                        redraw()
                    }
                    Menu()
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        StatusLine()
                        Toast()
                    }
                    if (plane != null && offset == null) TwoD(Modifier.align(Alignment.BottomEnd))
                }
                if (sketching || plane != null || face != null || offset != null || selBody != null || selEdge != null) Panel()
            }
            keypad?.let { KeypadView(it) }
            if (circleEdit) CircleDialog()
        }
    }

    /** The menu (web: the app menu): Auto view turn on or off, remembered. */
    @Composable
    private fun Menu() {
        Box {
            ToolButton("⋮", false) { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Reset view") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    zoomTo(null)  // web: m-reset
                })
                DropdownMenuItem(text = { Text("Auto view turn: ${if (autoTurn) "on" else "off"}") },
                    modifier = Modifier.heightIn(min = 48.dp), onClick = {
                        autoTurn = !autoTurn
                        prefs.edit().putBoolean(AUTO_TURN, autoTurn).apply()
                        menu = false
                        toast(if (autoTurn) "Picking a sketch plane turns the view to 2D" else "The view stays where you put it")
                    })
            }
        }
    }

    /** The round 2D button (web: 52 px, right, above the panel, while a plane is set): look straight at the plane. */
    @Composable
    private fun TwoD(modifier: Modifier) {
        Box(modifier.padding(end = 12.dp, bottom = 12.dp).size(52.dp)
            .background(Color.White, CircleShape).border(1.dp, Color(0x22000000), CircleShape)
            .clickable {
                val s = extruder.session
                if (s != null && !s.dragging) finishExtrude()
                viewPlane()
                plane?.let { toast("2D view · ${it.name}") }
            }, contentAlignment = Alignment.Center) {
            Text("2D", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color(0xFF1A1D24))
        }
    }

    /** One size label (web: #dim), turned along its dimension line; tappable (48 dp) when it can be typed. */
    @Composable
    private fun DimLabel(p: SketchPlane, wpp: Double, dim: SketchTools.Dim) {
        val (c, pa, pb) = tools.dimLabelAt(dim, wpp) ?: return
        val sc = SsView.project(cam, worldOf(p, c[0], c[1])) ?: return
        val sa = SsView.project(cam, worldOf(p, pa[0], pa[1]))
        val sb = SsView.project(cam, worldOf(p, pb[0], pb[1]))
        var ang = if (sa != null && sb != null) Math.toDegrees(atan2(sb[1] - sa[1], sb[0] - sa[0])) else 0.0
        if (ang > 90) ang -= 180
        if (ang < -90) ang += 180
        val text = tools.dimText(dim)
        val blue = Color(0xFF2F6FED)
        val edit = dim.edit
        val marked = dim.live || edit != null
        At(sc[0], sc[1], ang.toFloat(), 0.5f) {
            Box(Modifier.then(if (edit != null) Modifier.clickable { keypad = sizeKeypad(dim, doubleArrayOf(sc[0] + 30, sc[1])) }
                              else Modifier)
                .heightIn(min = if (edit != null) 48.dp else 0.dp), contentAlignment = Alignment.Center) {
                Text(text, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp,
                    color = Color(0xFF1A1D24), textDecoration = if (edit != null) TextDecoration.Underline else null,
                    modifier = Modifier.background(Color(0xEBFFFFFF), RoundedCornerShape(6.dp))
                        .border(if (marked) 1.5.dp else 1.dp, if (marked) blue else Color(0x14000000), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp))
            }
        }
    }

    /** The size labels by the lines (web: #dim) and the snap label over the snapped point (web: #snaptip). */
    @Composable
    private fun Labels() {
        version  // the sketch is not Compose state: read the change counter so this part follows every change
        val p = plane ?: return
        val wpp = SsView.worldPerPx(cam, null)
        for (dim in tools.dimensions()) DimLabel(p, wpp, dim)
        AngleLabel(p, wpp)
        HeightLabel()
        tools.snapTip?.let { tip ->
            tip.untilMs?.let { until ->
                LaunchedEffect(tip) {
                    delay(max(0L, until - SystemClock.uptimeMillis()))
                    if (tools.snapTip === tip) { tools.snapTip = null; redraw() }
                }
            }
            val label = SketchTools.KIND_LABEL[tip.kind] ?: return@let
            val sp = SsView.project(cam, worldOf(p, tip.p[0], tip.p[1])) ?: return@let
            At(sp[0], sp[1] - 14, 0f, 1f) {
                Text(label, color = Color.White, fontSize = 11.5.sp,
                    modifier = Modifier.background(Color(0xFF2B3140), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }
    }

    /** The angle of the line just drawn, by its start (web: #ang, angOverlay); tap it (48 dp) for the ANGLE keypad: the
     *  line keeps its start and length (step 5.8b). */
    @Composable
    private fun AngleLabel(p: SketchPlane, wpp: Double) {
        val (q, a) = tools.angleLabel(wpp) ?: return
        val sp = SsView.project(cam, worldOf(p, q[0], q[1])) ?: return
        At(sp[0], sp[1], 0f, 0.5f) {
            Box(Modifier.clickable {
                keypad = Keypad("ANGLE", abs(a), doubleArrayOf(sp[0] + 30, sp[1]), unit = "°") { t ->
                    val v = t.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
                    if (v == null) "Type an angle in degrees, for example 30"
                    else { step("Angle"); toast(tools.setLastAngle(v)); null }
                }
            }.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Text("${SketchTools.fmtNum(abs(a))}°", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp, color = Color(0xFF1A1D24), textDecoration = TextDecoration.Underline,
                    modifier = Modifier.background(Color(0xEBFFFFFF), RoundedCornerShape(6.dp))
                        .border(1.dp, Color(0x14000000), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
            }
        }
    }

    /**
     * The extrusion's height beside the arrow's axis (web: #gizmo-label, 34 px right of the axis's middle). Tap it
     * (48 dp) to type the height (web: keypad "EXTRUSION"); the side it goes to stays.
     */
    @Composable
    private fun HeightLabel() {
        version  // not Compose state: read the change counter, or this is skipped when Labels recomposes
        val s = extruder.session ?: return
        if (abs(s.value) < 1e-9) return
        val mid = DoubleArray(3) { s.center[it] + s.n[it] * s.value / 2 }
        val sp = SsView.project(cam, mid) ?: return
        val tappable = !s.dragging && !extruder.busy
        At(sp[0] + 34, sp[1], 0f, 0.5f) {
            Box(Modifier.then(if (tappable) Modifier.clickable {
                // web: keypad EXTRUSION; the side it goes to stays (the sign typed is not used)
                keypad = Keypad("EXTRUSION", abs(s.value), doubleArrayOf(sp[0] + 64, sp[1])) { t ->
                    val v = SsSketch.parseLength(t.removePrefix("-"))
                    if (v.isNaN()) "Type a height in mm, for example 10"
                    else {
                        if (extruder.session === s) {
                            s.value = if (s.value < 0) -v else v
                            extruder.apply(tools, s)
                        }
                        null
                    }
                }
            } else Modifier).heightIn(min = if (tappable) 48.dp else 0.dp), contentAlignment = Alignment.Center) {
                Text(SketchTools.fmtDim(abs(s.value)), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp, color = Color(0xFF1A1D24),
                    textDecoration = if (tappable) TextDecoration.Underline else null,
                    modifier = Modifier.background(Color(0xEBFFFFFF), RoundedCornerShape(7.dp))
                        .border(1.5.dp, Color(0xFF2F6FED), RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }
    }

    /**
     * The web build's number pad (xtKeypad): [title], the value as typed with [unit], keys 7 8 9 ± / 4 5 6 / 1 2 3 / . 0 C
     * and a green ✓; [extra] adds a fifth row with "x" (a rectangle's "40 x 25") or "R" (a circle's radius, "R 10").
     * The first key typed replaces the value shown, C clears, ± flips the sign; a tap outside closes it unchanged. It
     * sits right of [at] (dp; null: right of the middle of the screen). [ok] gets the text and returns null when it
     * took it (the pad closes), or a message to show (the pad stays open).
     */
    private class Keypad(val title: String, start: Double, val at: DoubleArray?, val extra: String? = null,
                         val unit: String = " mm", val ok: (String) -> String?) {
        var text by mutableStateOf(keyNum(start))
        private var fresh = true

        fun key(k: String) {
            val wasFresh = fresh
            fresh = false
            val part = text.substringAfterLast(" x ")  // the number being typed
            text = when (k) {
                "C" -> ""
                "±" -> if (wasFresh) "-" else if (text.startsWith("-")) text.drop(1) else "-$text"
                "R" -> if (wasFresh) "R " else if (text.startsWith("R ")) text.drop(2) else "R $text"
                "x" -> if (text.isEmpty() || text.contains(" x ")) text else "$text x "
                else -> {
                    val t = if (wasFresh) "" else text
                    if (k == "." && !wasFresh && part.contains('.')) t else t + k
                }
            }
        }

        val shown get() = text.ifEmpty { "0" } + unit
    }

    /** The pad for a size label: LENGTH, WIDTH, HEIGHT (rectangle: "x" key) or DIAMETER ("R" key) (web: tap #dim). */
    private fun sizeKeypad(dim: SketchTools.Dim, at: DoubleArray): Keypad {
        val l0 = hypot(dim.b[0] - dim.a[0], dim.b[1] - dim.a[1]) * if (dim.radius) 2 else 1
        val extra = if (dim.radius) "R" else if (dim.pair != null) "x" else null
        return Keypad(dim.title.uppercase(), l0, at, extra) { t ->
            val pair = dim.pair
            val two = if (pair != null) SsSketch.parseSizePair(t) else null
            val v = when {
                pair != null -> two?.get(0) ?: Double.NaN
                dim.radius -> SsSketch.parseDiameter(t)
                else -> SsSketch.parseLength(t)
            }
            when {
                v.isNaN() -> when {
                    dim.radius -> "Type a diameter in mm, for example 20, or R 10 for a radius"
                    pair != null -> "Type a length in mm, for example 40, or 40 x 25 for width and height"
                    else -> "Type a length in mm, for example 25"
                }
                else -> {
                    step(dim.title)
                    if (pair != null && two != null && two.size == 2) pair(two[0], two[1])
                    else if (abs(v - l0) > 1e-9) dim.edit?.invoke(v)
                    null
                }
            }
        }
    }

    @Composable
    private fun KeypadView(k: Keypad) {
        val close = { keypad = null; redraw() }
        BoxWithConstraints(Modifier.fillMaxSize()
            .clickable(remember { MutableInteractionSource() }, indication = null) { close() }) {
            val rows = if (k.extra != null) 5 else 4
            val w = KEY_W * 4
            val h = 64 + KEY_H * rows
            val at = k.at ?: doubleArrayOf(maxWidth.value / 2.0, maxHeight.value / 2.0)
            val x = (at[0] + 12).coerceAtMost(maxWidth.value - w - 8.0).coerceAtLeast(8.0)
            val y = (at[1] - h / 2).coerceAtMost(maxHeight.value - h - 8.0).coerceAtLeast(70.0)
            val line = Color(0xFFEADFCA)
            Column(Modifier.offset(x.dp, y.dp).width(w.dp).shadow(14.dp, RoundedCornerShape(10.dp))
                .background(Color(0xFFFFFAF0), RoundedCornerShape(10.dp))
                .clickable(remember { MutableInteractionSource() }, indication = null) { }) {  // taps on the pad stay on it
                Text(k.title, fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 0.66.sp,
                    color = Color(0xFF5B6270), modifier = Modifier.padding(start = 10.dp, top = 8.dp, end = 10.dp))
                Text(k.shown, fontFamily = FontFamily.Monospace, fontSize = 22.sp, color = Color(0xFF1A1D24),
                    maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp).padding(bottom = 6.dp).heightIn(min = 30.dp))
                @Composable
                fun Key(label: String, modifier: Modifier, bg: Color = Color.Transparent, fg: Color = Color(0xFF1A1D24),
                        size: Int = 16, onClick: () -> Unit = { k.key(label) }) {
                    Box(modifier.background(bg).border(0.5.dp, line).clickable(onClick = onClick),
                        contentAlignment = Alignment.Center) {
                        Text(label, fontFamily = FontFamily.Monospace, fontSize = size.sp, color = fg)
                    }
                }
                Row {
                    Column(Modifier.width((KEY_W * 3).dp)) {
                        for (r in listOf(listOf("7", "8", "9"), listOf("4", "5", "6"), listOf("1", "2", "3"), listOf(".", "0", "C")))
                            Row { for (c in r) Key(c, Modifier.size(KEY_W.dp, KEY_H.dp), fg = if (c == "C") Color(0xFFD0342C) else Color(0xFF1A1D24)) }
                        k.extra?.let { Key(it, Modifier.size((KEY_W * 3).dp, KEY_H.dp)) }
                    }
                    Column {
                        Key("±", Modifier.size(KEY_W.dp, KEY_H.dp))
                        Key("✓", Modifier.size(KEY_W.dp, (KEY_H * (rows - 1)).dp), bg = Color(0xFF2FE07A), fg = Color(0xFF0E3D22),
                            size = 20) {
                            val msg = k.ok(k.text)
                            if (msg == null) close() else toast(msg)
                        }
                    }
                }
            }
        }
    }

    /** Places content centred on x dp, with [fy] of its height above y dp, turned by [deg] degrees. */
    @Composable
    private fun At(x: Double, y: Double, deg: Float, fy: Float, content: @Composable () -> Unit) {
        Box(Modifier.layout { measurable, constraints ->
            val pl = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(constraints.maxWidth, constraints.maxHeight) {  // spans the overlay, so taps reach the label
                pl.place((x.dp.toPx() - pl.width / 2f).roundToInt(), (y.dp.toPx() - pl.height * fy).roundToInt())
            }
        }) { Box(Modifier.graphicsLayer(rotationZ = deg)) { content() } }
    }

    /** The status line under the top bar (web: #xt-status): what is selected and how big it is. */
    @Composable
    private fun StatusLine() {
        version
        val text = status ?: return
        Text(text, color = Color(0xFF1A1D24), fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
            maxLines = 1, modifier = Modifier.padding(top = 4.dp).shadow(2.dp, RoundedCornerShape(50))
                .background(Color.White, RoundedCornerShape(50)).border(1.dp, Color(0x22000000), RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 4.dp))
    }

    @Composable
    private fun Toast() {
        val text = toastText ?: return
        LaunchedEffect(toastId) {
            delay(TOAST_MS)
            toastText = null
        }
        Text(text, color = Color.White, fontSize = 13.5.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                .background(Color(0xFF1A1D24), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 10.dp))
    }

    @Composable
    private fun Panel() {
        version
        Surface(Modifier.fillMaxWidth().padding(8.dp), shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp,
            shadowElevation = 3.dp) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val p = plane
                val o = offset
                val f = face
                if (o != null) OffsetRows(o)
                else if (f != null && !sketching) {
                    Text(f.name)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("Sketch", true) { sketchOnFace(f) }
                        ToolButton("Offset plane", false) { startOffset() }
                        // web: Cancel drops the face; the body stays selected
                        ToolButton("Cancel", false) { selFace = -1; face = null; redraw() }
                    }
                } else if (!sketching && selBody != null && selFace >= 0) {
                    // web: the curved face's panel (Move/Rotate face comes later in milestone 6)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Curved face selected", color = Color(0xFF5B6270), fontSize = 13.sp)
                        ToolButton("Whole body", false) { selFace = -1; face = null; redraw() }
                        ToolButton("Deselect", false) { clearSelection(); redraw() }
                    }
                } else if (!sketching && selBody != null) {
                    val b = selBody!!
                    Text(b.name)
                    // web: the body panel's Zoom to and Delete (its other chips come in later steps)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("Zoom to", false) { zoomTo(b) }
                        ToolButton("Delete", false) { deleteSelected() }
                    }
                } else if (!sketching && selEdge != null) {
                    Text("Edge selected · Chamfer and Fillet on edges come in milestone 8", color = Color(0xFF5B6270), fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("Deselect", false) { clearSelection(); redraw() }
                    }
                } else if (p == null) {
                    Text("Choose the sketch plane: tap Top, Front or Side, or a flat face of a body. The grid moves onto it; " +
                        "extrusions go perpendicular to it.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((k, label) in listOf("Top", "Front", "Side").withIndex())
                            ToolButton(label, false) { pickPlane(k) }
                    }
                } else {
                    Text("Sketch plane: ${p.name}")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("View plane", false) { viewPlane() }
                        ToolButton("Change plane", false) { changePlane() }
                        ToolButton("Offset plane", false) { startOffset() }
                    }
                    ToolRow()
                    if (sketching && tools.drawing == null && extruder.session == null) ConstraintRow()
                    ExtrudeRows()
                    Text(extrudeHint() ?: tools.hint(fingerDraws), color = Color(0xFF5B6270), fontSize = 13.sp)
                }
            }
        }
    }

    /**
     * The offset plane's panel (web: opPanel): the distance slider (-50 to 50 mm in 0.1 mm steps, the plane moves
     * live), Type offset, Sketch and Cancel.
     */
    @Composable
    private fun OffsetRows(o: Offset) {
        version  // o.d is not Compose state: without this the Distance label and Type offset (d) did not follow the slider
        Text("Offset plane · a new sketch plane parallel to the face or plane — set the distance, then Sketch",
            color = Color(0xFF5B6270), fontSize = 13.sp)
        Text("Distance ${if (o.d < 0) "-" else ""}${SketchTools.fmtDim(abs(o.d))}")
        Slider(value = o.d.coerceIn(-50.0, 50.0).toFloat(), valueRange = -50f..50f, modifier = Modifier.heightIn(min = 48.dp),
            onValueChange = { o.d = (it * 10.0).roundToInt() / 10.0; redraw() })
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.onGloballyPositioned { offsetAt = anchorOf(it) }) {
                ToolButton("Type offset (${keyNum(o.d)})", false) {
                    keypad = Keypad("OFFSET", o.d, offsetAt) { t ->
                        val v = t.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
                        if (v == null) "Type a distance in mm, for example 22 or -143"
                        else { if (offset === o) o.d = v; null }
                    }
                }
            }
            ToolButton("Sketch", true) { sketchOnOffset() }
            ToolButton("Cancel", false) { offset = null; redraw() }
        }
    }

    /** The status line while extruding, or null (the tool's own hint then). */
    private fun extrudeHint(): String? {
        val s = extruder.session
        return when {
            extruder.busy -> "Working… (Manifold first, CGAL as the fallback)"
            s != null && s.dragging -> "${SketchTools.fmtDim(abs(s.value))} · let go to build it"
            s != null -> "Drag the arrow again · tap the height to type it · tap empty space when done"
            arrowTarget() != null -> "Drag the blue arrow to extrude · or Extrude with the height below"
            else -> null
        }
    }

    /**
     * Extrude buttons (web: the Extrude chip with the height slider and Direction; "Extrude all" extrudes every region,
     * as the web build's Line panel does) and the modes (owner decision 2026-10-20: Auto / New body / Add / Cut).
     */
    @Composable
    private fun ExtrudeRows() {
        version
        val s = extruder.session
        val regs = if (plane != null && tools.drawing == null) tools.regions() else emptyList()
        if (extruder.busy) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolButton("Cancel", false) { extruder.job?.cancel() }
            }
            return
        }
        if (s == null && regs.isEmpty()) return
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s != null) {
                ToolButton("Done", true) { finishExtrude() }
                ToolButton("Cancel", false) { extruder.cancel(); redraw() }
            } else {
                val sel = tools.selectedRegion()
                if (sel >= 0) ToolButton("Extrude", true) { extrudeNow(listOf(sel)) }
                if (regs.size > 1 || sel < 0) ToolButton("Extrude all", sel < 0) { extrudeNow(regs.indices.toList()) }
                Box(Modifier.onGloballyPositioned { heightAt = anchorOf(it) }) {
                    ToolButton("Height ${SketchTools.fmtDim(extruder.height)}", false) {
                        keypad = Keypad("HEIGHT", extruder.height, heightAt) { t ->
                            val v = SsSketch.parseLength(t)
                            if (v.isNaN()) "Type a height in mm, for example 10" else { extruder.height = v; null }
                        }
                    }
                }
                ToolButton(Extruder.DIRECTION_NAMES[extruder.direction], false) {
                    extruder.direction = (extruder.direction + 1) % 3
                    redraw()
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((m, name) in Extruder.MODE_NAMES.withIndex()) ToolButton(name, extruder.mode == m) {
                extruder.mode = m
                if (s != null && abs(s.built) > 1e-9) extruder.apply(tools, s)  // rebuild in the new mode
                redraw()
            }
        }
    }

    /** Constraints (web: the sketch panel's "Constraints:" row; Symmetry and Lock come later): Horizontal and Vertical
     *  level the selected line, or the line just drawn with the Line tool. */
    @Composable
    private fun ConstraintRow() {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Constraints:", color = Color(0xFF5B6270), fontSize = 13.sp)
            ToolButton("Horizontal", false) { step("Horizontal"); toast(tools.level(vertical = false)); redraw() }
            ToolButton("Vertical", false) { step("Vertical"); toast(tools.level(vertical = true)); redraw() }
        }
    }

    /** The tool's own buttons (web: renderUI for line, polyline, rectangle and circle). */
    @Composable
    private fun ToolRow() {
        version
        // each button is one undo step named like it (a step that changes nothing is dropped again)
        fun act(label: String, f: () -> Unit): () -> Unit = { step(label); f(); redraw() }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tools.tool == SketchTools.LINE) {
                if (tools.lineStart != null) ToolButton("Finish line", true, act("Finish line", tools::finishLine))
                if (tools.lineCount() > 0 || tools.lineStart != null) {
                    ToolButton("Undo line", false, act("Undo line", tools::undoLine))
                    ToolButton("Clear lines", false, act("Clear lines", tools::clearLines))
                }
            } else if (tools.tool == SketchTools.POLYLINE) {
                val n = tools.polyPoints().size
                if (!tools.polyClosed && n >= 3) ToolButton("Close profile", true, act("Close profile", tools::closeProfile))
                if (n > 0) {
                    ToolButton("Undo point", false, act("Undo point", tools::undoPoint))
                    ToolButton("Cancel", false, act("Cancel polyline", tools::cancelPolyline))
                }
            } else if (tools.tool == SketchTools.RECT || tools.tool == SketchTools.CIRCLE) {
                if (tools.shapeStarted) {
                    ToolButton("Undo point", false, act("Undo point", tools::undoPoint))
                    ToolButton("Cancel", false, act("Cancel shape", tools::cancelShape))
                }
            } else if (tools.tool == SketchTools.EDIT) EditButtons()
        }
    }

    /**
     * Edit sketch's buttons for the selection (web: the Edit tool's panel): Delete point / line / circle / shape, the
     * circle's X, Y and radius, Deselect, and Clear sketch. No Undo before milestone 6.
     */
    @Composable
    private fun EditButtons() {
        fun del(f: () -> String?): () -> Unit = { step("Delete"); f()?.let { toast(it) }; redraw() }
        when {
            tools.selPoint != null -> ToolButton("Delete point", false, del(tools::deletePoint))
            tools.selLine != 0 -> ToolButton("Delete line", false, del(tools::deleteLine))
            tools.selCircle != 0 -> {
                ToolButton("X, Y, radius", true) { circleEdit = true }
                ToolButton("Delete circle", false, del(tools::deleteCircle))
            }
            tools.hasEditSelection || tools.selectedRegion() >= 0 -> ToolButton("Delete shape", false, del(tools::deleteShape))
        }
        if (tools.hasEditSelection) ToolButton("Deselect", false) { tools.clearEditSelection(); redraw() }
        if (tools.segments().isNotEmpty()) ToolButton("Clear sketch", false) { step("Clear sketch"); tools.clearAll(); redraw() }
    }

    /** The selected circle's centre and radius to type (web: circlePanel: X, Y, Radius, Apply). */
    @Composable
    private fun CircleDialog() {
        val c = tools.selectedCircle()
        if (c == null) { circleEdit = false; return }
        val fields = remember { List(3) { k -> mutableStateOf(SketchTools.fmtNum(c[k])) } }
        val names = listOf("X", "Y", "Radius")
        AlertDialog(onDismissRequest = { circleEdit = false },
            title = { Text("Circle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in 0..2) OutlinedTextField(fields[k].value, { fields[k].value = it }, singleLine = true,
                        label = { Text(names[k]) }, suffix = { Text("mm") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))  // X and Y may be negative
                }
            },
            confirmButton = { TextButton(onClick = {
                val v = fields.map { it.value.trim().replace(',', '.').toDoubleOrNull() ?: Double.NaN }
                if (v.any { !it.isFinite() } || !(v[2] > 0)) toast("Type X and Y in mm (they may be negative) and a radius over 0")
                else {
                    circleEdit = false
                    step("Circle")
                    if (tools.setSelectedCircle(v[0], v[1], v[2])) toast("Circle set to centre ${SketchTools.fmtNum(v[0])}, " +
                        "${SketchTools.fmtNum(v[1])} · radius ${SketchTools.fmtDim(v[2])}")
                    redraw()
                }
            }, Modifier.heightIn(min = 48.dp)) { Text("Apply") } },
            dismissButton = { TextButton(onClick = { circleEdit = false }, Modifier.heightIn(min = 48.dp)) { Text("Cancel") } })
    }

    /** A button's right edge and middle in dp, where a keypad opened from it goes. */
    private fun anchorOf(c: LayoutCoordinates): DoubleArray {
        val b = c.boundsInRoot()
        val d = resources.displayMetrics.density.toDouble()
        return doubleArrayOf(b.right / d, (b.top + b.bottom) / 2 / d)
    }

    @Composable
    private fun HistoryButton(label: String, enabled: Boolean, onClick: () -> Unit) {
        OutlinedButton(onClick, Modifier.heightIn(min = 48.dp), enabled = enabled, contentPadding = ButtonDefaults.ContentPadding) {
            Text(label)
        }
    }

    @Composable
    private fun ToolButton(label: String, selected: Boolean, onClick: () -> Unit) {
        val m = Modifier.heightIn(min = 48.dp)
        val pad = ButtonDefaults.ContentPadding
        if (selected) Button(onClick, m, contentPadding = pad) { Text(label) }
        else OutlinedButton(onClick, m, contentPadding = pad) { Text(label) }
    }

    private companion object {
        const val CARD = 6.0          // plane card size (web: sz)
        const val SLOP = 9.0          // dp a finger moves before the view turns
        const val TAP_SLOP = 16.0     // a touch shorter than TAP_MS that moved less than this is a tap
        const val TAP_MS = 220L
        const val PINCH_MIN = 60.0    // finger distances below this count as this (web: pinch)
        const val MAX_PIXEL_RATIO = 2.0  // web: renderer.setPixelRatio(min(devicePixelRatio, 2))
        const val TOAST_MS = 2500L
        const val SNAP_DP = 24.0      // snap distance under the finger (owner decision D4; the web build uses 16 px)
        const val KEPT_LINE = 0x0f2f7a  // web: keptLines
        const val FACE_SEL = 0xff8a1f   // the selected face's outline (web: the selection colour)
        // step 6.2 (web): the selected face (faceMesh 0x1ea7d8, x-ray 0x5cc8ee at 38 %), the press highlight (HOVER_COL,
        // HOVER_REGION)
        const val FACE_BLUE = 0x1ea7d8
        const val SEL_EDGE = 0x38bdf0   // web: the selection colour
        const val FACE_XRAY = 0x5cc8ee
        const val HOVER = 0xffc53d
        const val HOVER_REGION = 0xff9a2e
        const val PICK_FACE = 0
        const val PICK_EDGE = 1
        const val PICK_REGION = 2
        const val PICK_LINE = 3
        const val PICK_CENTRE = 4
        const val PRESS_MS = 150L     // web: the press highlight shows once the finger has rested 150 ms
        const val PRESS_SLOP = 8.0    // and moved under 8 px
        const val DOUBLE_TAP_MS = 320L  // web: a second tap within 320 ms and 30 px is a double tap
        const val DOUBLE_TAP_DP = 30.0
        const val OFFSET_COLOR = 0x22d3ee  // web: the offset plane preview, opacity 0.25
        const val AUTO_TURN = "autoTurn"
        const val SWIPE_DP = 50.0     // web: a three-finger swipe of 50 px within 900 ms is Undo / Redo
        const val SWIPE_MS = 900L
        const val KEY_W = 56   // keypad keys, dp (web: 47 x 40 px; here at least 48 dp for a thumb)
        const val KEY_H = 52

        /** Triangles with normals (6 floats per corner) to positions only. */
        fun positions(t: FloatArray): FloatArray = FloatArray(t.size / 2) { t[it / 3 * 6 + it % 3] }

        /** web xtNum: rounded to 3 decimals, trailing zeros dropped, thousands split by commas. */
        fun xtNum(v: Double): String {
            val s = String.format(java.util.Locale.US, "%.3f", Math.round(v * 1000) / 1000.0).replace(Regex("\\.?0+$"), "")
            val parts = s.split('.')
            return parts[0].replace(Regex("\\B(?=(\\d{3})+(?!\\d))"), ",") + if (parts.size > 1) "." + parts[1] else ""
        }

        /** A value as the keypad starts with it (web: Math.round(value * 1000) / 1000). */
        fun keyNum(v: Double): String =
            java.math.BigDecimal(v).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    /** 4x multisampling, like the web build's antialias: true; plain 8-bit colour if the device has none. */
    private class Antialiased : GLSurfaceView.EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            for (samples in intArrayOf(4, 0)) {
                val attrs = intArrayOf(EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_ALPHA_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                    EGL10.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL10.EGL_SAMPLES, samples, EGL10.EGL_NONE)
                val out = arrayOfNulls<EGLConfig>(1)
                val count = IntArray(1)
                if (egl.eglChooseConfig(display, attrs, out, 1, count) && count[0] > 0) return out[0]!!
            }
            throw IllegalStateException("no OpenGL ES 3 configuration")
        }

        private companion object {
            const val EGL_OPENGL_ES3_BIT = 0x40
        }
    }
}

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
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

/**
 * Debug-only native Editor (milestone 5): the 3D view with the web build's grid, axes and camera, the sketch plane
 * picker (step 5.1), the sketch tools and regions (steps 5.2-5.4, [SketchTools]) and Extrude with bodies (step 5.5,
 * [Extruder]). Gestures as in the web build: in a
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
    private var valueEdit by mutableStateOf<ValueEdit?>(null)  // the number dialog open now (extrusion height)
    private var plane by mutableStateOf<Int?>(null)
    private var fingerDraws by mutableStateOf(true)  // web: S.fingerDraws (chip "Finger: draw" / "Finger: orbit")
    private var version by mutableStateOf(0)         // bumped on every change, so the panel and labels follow
    private var lengthEdit by mutableStateOf<SketchTools.Dim?>(null)
    private var circleEdit by mutableStateOf(false)  // the selected circle's X, Y and radius (Edit sketch)
    private var kept = FloatArray(0)                 // lines of sketches left behind by "Change plane" (web: S.kept)
    private var toastText by mutableStateOf<String?>(null)
    private var toastId by mutableStateOf(0)
    private var anim: ValueAnimator? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderer = EditorRenderer()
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
            MaterialTheme(colorScheme = lightColorScheme()) {  // light, like the web build in the app
                Screen()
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
        extruder.clear()
        tools.free()
        super.onDestroy()
    }

    private val sketching get() = tools.onSketch  // a drawing tool or Edit sketch: the grid lies on the plane

    private fun redraw() {
        val p = plane
        val grid = if (sketching && p != null) p else SsView.TOP  // the grid lies on the sketch plane only while sketching
        val overlay = mutableListOf<EditorRenderer.Batch>()
        if (kept.isNotEmpty()) overlay.add(EditorRenderer.Batch(GLES30.GL_LINES, KEPT_LINE, kept))
        if (p != null) overlay.addAll(tools.overlay(toWorld(p), SsView.worldPerPx(cam, null)))
        val s = arrowTarget()
        if (s != null && !extruder.busy) overlay.addAll(extruder.arrowBatches(s, cam))
        val preview = if (s != null && s.dragging) extruder.preview(s) else FloatArray(0)
        val ratio = min(resources.displayMetrics.density.toDouble(), MAX_PIXEL_RATIO).toFloat()
        renderer.setState(EditorRenderer.State(cam.copyOf(), grid, sketching && p == null, overlay, ratio,
            extruder.bodies, preview, Extruder.PALETTE[0]))
        glView.requestRender()
        version++
    }

    /** Plane (u, v) to world xyz, raised 0.02 mm off the plane like the web build's sketch (to3(p, 0.02)). */
    private fun toWorld(which: Int): (Double, Double) -> FloatArray {
        val b = SsView.planeBasis(which)
        return { u, v -> FloatArray(3) { k -> (b[k] + b[3 + k] * u + b[6 + k] * v + b[9 + k] * 0.02).toFloat() } }
    }

    private fun worldOf(which: Int, u: Double, v: Double) =
        toWorld(which)(u, v).map { it.toDouble() }.toDoubleArray()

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
        extruder.start(s)
        s.value = if (extruder.direction == Extruder.BACK) -extruder.height else extruder.height
        extruder.apply(tools, s) { ok -> if (ok) finishExtrude() else { extruder.cancel(); redraw() } }
        redraw()
    }

    /** Plane (u, v) to screen dp on the current sketch plane. */
    private fun projector(): SketchTools.Project {
        val p = plane ?: SsView.TOP
        return SketchTools.Project { u, v -> SsView.project(cam, worldOf(p, u, v)) }
    }

    /** Where the screen point (x, y) dp meets the sketch plane, in plane coordinates; null if it does not. */
    private fun planeHit(x: Double, y: Double): DoubleArray? {
        val p = plane ?: return null
        val hit = SsView.planeRayHit(p, SsView.ray(cam, x, y)) ?: return null
        return doubleArrayOf(hit[0], hit[1])
    }

    /** The snap distance (about 24 dp, owner decision D4) and the grid step for the current view, in mm. */
    private fun updateSnap() {
        val wpp = SsView.worldPerPx(cam, null)
        tools.tol = SNAP_DP * wpp
        tools.grid = SsSketch.gridStep(wpp)
    }

    /**
     * Picks a plane and turns the view to look straight at it (owner's decision 2026-10-19; the web build v25 leaves
     * the view where it is and turns it only on "View plane").
     */
    private fun pickPlane(which: Int) {
        plane = which
        toast("Sketching on the ${NAMES[which]} plane — the grid now lies on it")
        redraw()
        viewPlane()
    }

    /** Back to the plane picker; the sketch stays on screen as a kept sketch (web: useGroundPlane, archiveSketch). */
    private fun changePlane() {
        if (extruder.session != null) finishExtrude()
        if (extruder.busy) return
        val p = plane ?: return
        val w = toWorld(p)
        val add = ArrayList<Float>()
        for (l in tools.segments()) {
            add.addAll(w(l[0], l[1]).toList())
            add.addAll(w(l[2], l[3]).toList())
        }
        kept += add.toFloatArray()
        tools.clearAll()
        plane = null
        redraw()
    }

    /** Turns the view to look straight at the sketch plane, animated over 420 ms like the web build. */
    private fun viewPlane() {
        val p = plane ?: return
        val from = cam.copyOf()
        val to = SsView.lookAtPlane(cam, p, null)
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
        if (!sketching) {
            val p = planeHit(x, y) ?: return
            tools.selectTap(p)
            redraw()
            return
        }
        if (tools.tool == SketchTools.EDIT && plane != null) {
            if (!tools.editTap(x, y, planeHit(x, y), projector())) {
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
            tools.tap(p)
            redraw()
            return
        }
        val ray = SsView.ray(cam, x, y)
        var best: Int? = null
        var bestT = Double.MAX_VALUE
        for (k in SsView.TOP..SsView.SIDE) {
            val hit = SsView.planeRayHit(k, ray) ?: continue
            val (u, v, t) = Triple(hit[0], hit[1], hit[2])
            if (u in 0.0..CARD && v in 0.0..CARD && t < bestT) {
                best = k
                bestT = t
            }
        }
        if (best != null) pickPlane(best)
        else toast("Choose a sketch plane first: tap Top, Front or Side at the origin, or a body face")
    }

    /**
     * The web build's gestures, in dp: one finger turns the view once it has moved 9 dp; a touch that did not turn the
     * view, or a quick one (under 220 ms, under 16 dp), is a tap; two fingers zoom about the point under them and move
     * the view with them.
     */
    private inner class Gestures : android.view.View.OnTouchListener {
        private var mode = 0  // 0 none, 1 one finger, 2 two fingers, 3 done (until every finger is up)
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
                        if (extruder.session == null) extruder.start(s)
                        extruder.grab(s, SsView.ray(cam, downX, downY))
                        redraw()
                    }
                    reshape = null
                    if (onArrow == null && extruder.session == null && !extruder.busy && plane != null) {
                        updateSnap()
                        reshape = tools.reshapeAt(downX, downY, planeHit(downX, downY), projector(), SsView.worldPerPx(cam, null))
                    }
                    drawCandidate = tools.sketchTool && plane != null && fingerDraws && onArrow == null && reshape == null
                }
                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2 && mode != 3) {
                    if (tools.drawing != null) { tools.cancelDraw(); redraw() }  // a second finger cancels the stroke
                    if (tools.reshaping) { tools.cancelReshape(); redraw() }    // and a reshape (back to before)
                    reshape = null
                    releaseArrow()  // and ends an arrow drag (web: endGizmoDrag)
                    mode = 2
                    val (mx, my) = mid(e, d)
                    lastX = mx; lastY = my
                    lastDist = max(PINCH_MIN, spread(e, d))
                    pinchAt = SsView.pointUnder(cam, mx, my)
                } else mode = 3
                MotionEvent.ACTION_MOVE -> when (mode) {
                    1 -> {
                        val x = e.x / d
                        val y = e.y / d
                        onArrow?.let { s ->
                            extruder.drag(s, SsView.ray(cam, x, y))
                            redraw()
                            return true
                        }
                        reshape?.let { h ->
                            if (!tools.reshaping && hypot(x - downX, y - downY) > SLOP && !tools.beginReshape(h)) reshape = null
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
                MotionEvent.ACTION_POINTER_UP -> mode = 3  // lifting one of two fingers ends the gesture
                MotionEvent.ACTION_UP -> {
                    if (onArrow != null) releaseArrow()
                    else if (tools.reshaping) {
                        tools.endReshape()
                        redraw()
                    } else if (mode == 1 && tools.drawing != null) {
                        tools.endDraw()
                        redraw()
                    } else if (mode == 1) {
                        val x = e.x / d
                        val y = e.y / d
                        val quick = hypot(x - downX, y - downY) < TAP_SLOP && SystemClock.uptimeMillis() - downTime < TAP_MS
                        if (!orbiting || quick) tap(x, y)
                    }
                    mode = 0
                }
                MotionEvent.ACTION_CANCEL -> {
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
                Text("DEBUG – native editor (M5.6)", color = Color.White, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.End).padding(end = 8.dp, top = 4.dp)
                        .background(Color(0xFFC81E1E)).padding(horizontal = 8.dp, vertical = 2.dp))
                // tools (web: TOOLS), then the sketch chips
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) { Toast() }
                if (sketching || plane != null) Panel()
            }
            lengthEdit?.let { LengthDialog(it) }
            valueEdit?.let { ValueDialog(it) }
            if (circleEdit) CircleDialog()
        }
    }

    /** One size label (web: #dim), turned along its dimension line; tappable (48 dp) when it can be typed. */
    @Composable
    private fun DimLabel(p: Int, wpp: Double, dim: SketchTools.Dim) {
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
            Box(Modifier.then(if (edit != null) Modifier.clickable { lengthEdit = dim } else Modifier)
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

    /**
     * The extrusion's height beside the arrow's axis (web: #gizmo-label, 34 px right of the axis's middle). Tap it
     * (48 dp) to type the height (web: keypad "EXTRUSION"); the side it goes to stays.
     */
    @Composable
    private fun HeightLabel() {
        val s = extruder.session ?: return
        if (abs(s.value) < 1e-9) return
        val mid = DoubleArray(3) { s.center[it] + s.n[it] * s.value / 2 }
        val sp = SsView.project(cam, mid) ?: return
        val tappable = !s.dragging && !extruder.busy
        At(sp[0] + 34, sp[1], 0f, 0.5f) {
            Box(Modifier.then(if (tappable) Modifier.clickable {
                valueEdit = ValueEdit("Extrusion", abs(s.value)) { v ->
                    if (extruder.session === s) {
                        s.value = if (s.value < 0) -v else v
                        extruder.apply(tools, s)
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

    /** A number to type: [title] for the dialog, [start] shown selected, [set] gets the value in mm. */
    private class ValueEdit(val title: String, val start: Double, val set: (Double) -> Unit)

    @Composable
    private fun ValueDialog(edit: ValueEdit) {
        val start = SketchTools.fmtNum(edit.start)
        var field by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
        val focus = remember { FocusRequester() }
        val apply = {
            val v = SsSketch.parseLength(field.text)
            if (v.isNaN()) toast("Type a height in mm, for example 10")
            else {
                valueEdit = null
                edit.set(v)
                redraw()
            }
        }
        AlertDialog(onDismissRequest = { valueEdit = null },
            title = { Text(edit.title) },
            text = {
                OutlinedTextField(field, { field = it }, singleLine = true, suffix = { Text("mm") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    keyboardActions = KeyboardActions(onDone = { apply() }),
                    modifier = Modifier.focusRequester(focus))
                LaunchedEffect(Unit) { focus.requestFocus() }
            },
            confirmButton = { TextButton(onClick = { apply() }, Modifier.heightIn(min = 48.dp)) { Text("OK") } },
            dismissButton = { TextButton(onClick = { valueEdit = null }, Modifier.heightIn(min = 48.dp)) { Text("Cancel") } })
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

    /**
     * Type the exact length of the last line, the diameter of the circle just drawn, or the width or height of the
     * rectangle just drawn (web: tap the dimension label, keypad "LENGTH" or "DIAMETER"; "R 10" types a radius,
     * "40 x 25" both sides of a rectangle).
     */
    @Composable
    private fun LengthDialog(dim: SketchTools.Dim) {
        val l0 = hypot(dim.b[0] - dim.a[0], dim.b[1] - dim.a[1]) * if (dim.radius) 2 else 1
        val start = SketchTools.fmtNum(l0)
        var field by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
        val focus = remember { FocusRequester() }
        val apply = {
            val pair = dim.pair
            val two = if (pair != null) SsSketch.parseSizePair(field.text) else null
            val v = when {
                pair != null -> two?.get(0) ?: Double.NaN
                dim.radius -> SsSketch.parseDiameter(field.text)
                else -> SsSketch.parseLength(field.text)
            }
            if (v.isNaN()) toast(when {
                dim.radius -> "Type a diameter in mm, for example 20, or R 10 for a radius"
                pair != null -> "Type a length in mm, for example 40, or 40 x 25 for width and height"
                else -> "Type a length in mm, for example 25"
            })
            else {
                lengthEdit = null
                if (pair != null && two != null && two.size == 2) pair(two[0], two[1])
                else if (abs(v - l0) > 1e-9) dim.edit?.invoke(v)
                redraw()
            }
        }
        AlertDialog(onDismissRequest = { lengthEdit = null },
            title = { Text(dim.title) },
            text = {
                OutlinedTextField(field, { field = it }, singleLine = true, suffix = { Text("mm") },
                    // "R 10" and "40 x 25" need letters, so those fields open the full keyboard
                    keyboardOptions = KeyboardOptions(keyboardType =
                        if (dim.radius || dim.pair != null) KeyboardType.Text else KeyboardType.Decimal),
                    keyboardActions = KeyboardActions(onDone = { apply() }),
                    modifier = Modifier.focusRequester(focus))
                LaunchedEffect(Unit) { focus.requestFocus() }
            },
            confirmButton = { TextButton(onClick = { apply() }, Modifier.heightIn(min = 48.dp)) { Text("OK") } },
            dismissButton = { TextButton(onClick = { lengthEdit = null }, Modifier.heightIn(min = 48.dp)) { Text("Cancel") } })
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
                if (p == null) {
                    Text("Choose the sketch plane. The grid moves onto it; extrusions go perpendicular to it.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((k, label) in listOf("Top", "Front", "Side").withIndex())
                            ToolButton(label, false) { pickPlane(k) }
                    }
                } else {
                    Text("Sketch plane: ${NAMES[p]}")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("View plane", false) { viewPlane() }
                        ToolButton("Change plane", false) { changePlane() }
                    }
                    ToolRow()
                    ExtrudeRows()
                    Text(extrudeHint() ?: tools.hint(fingerDraws), color = Color(0xFF5B6270), fontSize = 13.sp)
                }
            }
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
                ToolButton("Height ${SketchTools.fmtDim(extruder.height)}", false) {
                    valueEdit = ValueEdit("Extrude height", extruder.height) { extruder.height = it }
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

    /** The tool's own buttons (web: renderUI for line, polyline, rectangle and circle). */
    @Composable
    private fun ToolRow() {
        version
        fun act(f: () -> Unit): () -> Unit = { f(); redraw() }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tools.tool == SketchTools.LINE) {
                if (tools.lineStart != null) ToolButton("Finish line", true, act(tools::finishLine))
                if (tools.lineCount() > 0 || tools.lineStart != null) {
                    ToolButton("Undo line", false, act(tools::undoLine))
                    ToolButton("Clear lines", false, act(tools::clearLines))
                }
            } else if (tools.tool == SketchTools.POLYLINE) {
                val n = tools.polyPoints().size
                if (!tools.polyClosed && n >= 3) ToolButton("Close profile", true, act(tools::closeProfile))
                if (n > 0) {
                    ToolButton("Undo point", false, act(tools::undoPoint))
                    ToolButton("Cancel", false, act(tools::cancelPolyline))
                }
            } else if (tools.tool == SketchTools.RECT || tools.tool == SketchTools.CIRCLE) {
                if (tools.shapeStarted) {
                    ToolButton("Undo point", false, act(tools::undoPoint))
                    ToolButton("Cancel", false, act(tools::cancelShape))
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
        fun del(f: () -> String?): () -> Unit = { f()?.let { toast(it) }; redraw() }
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
        if (tools.segments().isNotEmpty()) ToolButton("Clear sketch", false) { tools.clearAll(); redraw() }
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
                    if (tools.setSelectedCircle(v[0], v[1], v[2])) toast("Circle set to centre ${SketchTools.fmtNum(v[0])}, " +
                        "${SketchTools.fmtNum(v[1])} · radius ${SketchTools.fmtDim(v[2])}")
                    redraw()
                }
            }, Modifier.heightIn(min = 48.dp)) { Text("Apply") } },
            dismissButton = { TextButton(onClick = { circleEdit = false }, Modifier.heightIn(min = 48.dp)) { Text("Cancel") } })
    }

    @Composable
    private fun ToolButton(label: String, selected: Boolean, onClick: () -> Unit) {
        val m = Modifier.heightIn(min = 48.dp)
        val pad = ButtonDefaults.ContentPadding
        if (selected) Button(onClick, m, contentPadding = pad) { Text(label) }
        else OutlinedButton(onClick, m, contentPadding = pad) { Text(label) }
    }

    private companion object {
        val NAMES = arrayOf("Top (horizontal)", "Front (elevation)", "Side (elevation)")
        const val CARD = 6.0          // plane card size (web: sz)
        const val SLOP = 9.0          // dp a finger moves before the view turns
        const val TAP_SLOP = 16.0     // a touch shorter than TAP_MS that moved less than this is a tap
        const val TAP_MS = 220L
        const val PINCH_MIN = 60.0    // finger distances below this count as this (web: pinch)
        const val MAX_PIXEL_RATIO = 2.0  // web: renderer.setPixelRatio(min(devicePixelRatio, 2))
        const val TOAST_MS = 2500L
        const val SNAP_DP = 24.0      // snap distance under the finger (owner decision D4; the web build uses 16 px)
        const val KEPT_LINE = 0x0f2f7a  // web: keptLines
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

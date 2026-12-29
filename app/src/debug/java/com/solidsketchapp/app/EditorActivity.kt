@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.solidsketchapp.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.os.SystemClock
import android.view.MotionEvent
import android.view.animation.LinearInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import com.solidsketchapp.app.ai.AiClient
import com.solidsketchapp.app.ai.AiTool
import com.solidsketchapp.app.ai.AiAgent
import com.solidsketchapp.app.ai.AiPlan
import com.solidsketchapp.app.ai.AiGeom
import com.solidsketchapp.app.ai.AiCommands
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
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
        override val doc get() = docState
        override val sky: String? get() = if (skyMade) this@EditorActivity.sky.sketch?.sketch?.snapshot() else null
        override fun restore(s: History.Snap) {
            extruder.setBodies(s.bodies, carry = false)  // M10 K2: an undo step is restored as it was
            tools.restore(s.sketch, s.lineStart)  // the face's edges and the origin come back with the sketch
            this@EditorActivity.plane = s.plane
            face = null
            offset = null
            this@EditorActivity.kept = s.kept
            docState = s.doc as DocState?
            if (skyMade) this@EditorActivity.sky.sketch?.sketch?.restoreSnapshot(s.sky)  // bug 2: the Sky sketch comes back with the step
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
    private var moveCircle: Int? = null  // the sketch circle Move/Rotate moves (web: S.moveCircle), by its id (step 6.5)
    private var moveSurf: Int? = null    // the face of the selected body Move/Rotate moves (web: S.moveSurf), step 6.6
    private var faceWorking = false      // a face move being worked out on a worker (the drawn body is the last result)
    private var facePending = false      // the value changed meanwhile: work it out again when it is done
    private var lastInvalidToast = 0L
    private var press: Pick? = null      // what a tap here would pick, lit while the finger rests (web: HOV)
    private var status: String? = null  // the status line (web: xtStatusText), worked out when the selection changes
    private var statusKey: List<Any?> = emptyList()
    private var lastTapT = 0L            // the last tap, for a double tap (web: lastTapTime, lastTapPos)
    private var lastTapX = 0.0
    private var lastTapY = 0.0
    // Move/Rotate (step 6.3; web: MV, MVX, S.moveAxis, S.moveTyped): the gizmo and its session
    private val mover by lazy { Mover(cam) }
    private var moveBusy = false          // the moved body is being built on a worker
    private var moveAxis = 2              // web: S.moveAxis, default Z
    private var moveTyped = 1.0           // web: S.moveTyped, default 1
    private var typedAt: DoubleArray? = null
    private var relocFinger: DoubleArray? = null  // the finger on the relocate dot, dp
    private var relocBox: DoubleArray? = null     // where the dot's touch area stays while it is dragged, dp
    // step 6.4: Translate point to point (web: TR) and dragging the selected body in Select (web: dragBody)
    private class Tr(val body: Extruder.Body) {
        var start: DoubleArray? = null
        var end: DoubleArray? = null
        var cand: DoubleArray? = null
        var copy = false
    }
    private var tr: Tr? = null
    private class BodyDrag(val body: Extruder.Body, val z: Double, val from: DoubleArray) {
        var dx = 0.0
        var dy = 0.0
    }
    private var bodyDrag: BodyDrag? = null
    // step 6.5, the owner's Mirror panel (a change from the web build, which mirrors across X at once)
    private class Mir(val body: Extruder.Body) {
        var kind = MIR_X
        var keep = true              // "Keep original": a new body "Mirror N"; off: the body is replaced
        var base: DoubleArray? = null   // the chosen plane: point x, y, z, unit normal x, y, z
        var offset = 0.0             // owner, 6.5b: X / Y / Z / Face move along the normal by this much (mm)
        val movable get() = base != null && (kind == MIR_X || kind == MIR_Y || kind == MIR_Z || kind == MIR_FACE)
        /** The mirror plane: [base] moved [offset] along its normal. */
        val plane: DoubleArray? get() = base?.let { b -> DoubleArray(6) { if (it < 3) b[it] + b[3 + it] * offset else b[it] } }
        var label = "X plane"        // for "Mirrored across …"
        var side = 0                 // "Next to it": which side of the box, 0 = the one facing the camera most
        var line: FloatArray? = null // the picked sketch line or body edge, for its highlight
    }
    private var mir: Mir? = null
    /** The mirror plane being dragged (owner, 6.5b): from [q] along [n], its offset [off0] when the finger came down at
     *  [p0] along the normal; [arrow]: by its arrow, else by the plane. Active once the finger really moves. */
    private class MirGrab(val q: DoubleArray, val n: DoubleArray, val off0: Double, val p0: Double, val arrow: Boolean) {
        var active = false
    }
    private var mirGrab: MirGrab? = null
    // owner 6.6h, Bend (beyond the web build v27; the agreed concept solidsketch-bend-concept.html): a rotary-draw tube
    // bend of the selected body with direct handles; the live result is drawn in place of the body until Apply
    private class Bend(val body: Extruder.Body, f: DoubleArray) {
        val o = f.copyOfRange(0, 3)
        val a = f.copyOfRange(3, 6)
        val up = f.copyOfRange(7, 10)
        val w = Mover.cross(a, up)
        // half thickness towards up, down, left (-w) and right (+w)
        val st = BendRules.State(f[6], doubleArrayOf(f[10], f[11], f[13], f[12]))
        var preview: Extruder.Body? = null   // drawn in place of the body (red while refused); owned unless it shares the mesh
        var working = false
        var pending = false
        var grab = 0                         // the handle held: 1 the angle, 2 the centre (R), 3 the start
        var grabActive = false
        fun dir(): DoubleArray = when (st.side) {
            BendRules.UP -> up
            BendRules.DOWN -> DoubleArray(3) { -up[it] }
            BendRules.LEFT -> DoubleArray(3) { -w[it] }
            else -> w
        }
        fun at(t: Double, y: Double = 0.0): DoubleArray { val b = dir(); return DoubleArray(3) { o[it] + a[it] * t + b[it] * y } }
        /** The handles' plane: the bend plane moved towards the eye, in front of the body (concept: z = W / 2 + 0.6). */
        fun front(eye: DoubleArray): DoubleArray {
            val n = Mover.norm(Mover.cross(a, dir()))
            val c = at(st.start, st.r)
            val s = if ((0..2).sumOf { (eye[it] - c[it]) * n[it] } >= 0) 1.0 else -1.0
            val d = st.width() / 2 + 0.3 * st.thick()
            return DoubleArray(3) { n[it] * s * d }
        }
    }
    private var scene: SceneTool? = null  // docs/SCENE-TOOLS.md: Smooth, Field line, Mountain, Groove
    private var bend: Bend? = null
    private var bendHelp by mutableStateOf(false)  // the Bend panel's full note and handle help (owner: collapsible)
    private var offset by mutableStateOf<Offset?>(null)          // the offset plane being set (web: OP)
    private var menu by mutableStateOf(false)
    // M10 (Sky mode, docs/sky/MAPPING.md, Fix 4): everything Sky in sky/SkyController.kt; these are the hook points
    private var skyMade = false  // bug 2: the history reads the Sky sketch only once Sky exists
    private val sky: com.solidsketchapp.app.sky.SkyController by lazy { skyMade = true; com.solidsketchapp.app.sky.SkyController(object : com.solidsketchapp.app.sky.SkyController.SkyHost {
        override val view: android.view.View get() = glView
        override fun density() = resources.displayMetrics.density.toDouble()
        override fun emptyAt(x: Double, y: Double) = pickAt(x, y) == null
        override fun cancelEditorTouch() {
            val e = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            try { gestures.onTouch(glView, e) } finally { e.recycle() }
        }
        override fun enter() {
            menu = false; itemsOpen = false; histOpen = false; helpOpen = false; aiOpen = false
            endMove()
            if (extruder.session != null) finishExtrude()
            setTool(SketchTools.SELECT)
            selBody = null
            redraw()
        }
        override fun toast(text: String) = this@EditorActivity.toast(text)
        override fun axes(): Array<DoubleArray> {
            val v = FloatArray(16); val pr = FloatArray(16)
            SsView.matrices(cam, v, pr)
            return Array(3) { i -> doubleArrayOf(v[4 * i].toDouble(), v[4 * i + 1].toDouble()) }
        }
        override fun orbit(dx: Double, dy: Double) { SsView.orbit(cam, dx, dy, null); redraw() }
        override fun pan(dx: Double, dy: Double, at: DoubleArray) { SsView.pan(cam, dx, dy, at); redraw() }  // dp, as the pinch
        override fun zoom(k: Double) { val v = glView; val d = resources.displayMetrics.density.toDouble(); SsView.zoomAt(cam, v.width / 2.0 / d, v.height / 2.0 / d, k, null); redraw() }  // dp, as the pinch
        override fun undo(): String { if (!history.canUndo) return "Nothing to undo"; historyMove(true); return "Undo" }
        override fun fit(): String { fitAll(); return "Fit" }
        override fun topView(): String { changeView(1); return "Top view" }
        override val twistHost = object : com.solidsketchapp.app.sky.SkyTwistTool.Host {
            override val view: android.view.View get() = glView
            override fun pickPoint(x: Double, y: Double): Pair<Extruder.Body, DoubleArray>? {
                val h = pickAt(x, y) ?: return null
                val r = SsView.ray(cam, x, y)
                return h.body to DoubleArray(3) { r[it] + h.dist * r[3 + it] }
            }
            override fun project(p: DoubleArray) = SsView.project(cam, p)
            override fun viewDir(): DoubleArray = SsView.ray(cam, glView.width / 2.0 / density(), glView.height / 2.0 / density()).copyOfRange(3, 6)
            override fun bodies() = extruder.bodies
            override fun record(label: String) = step(label)
            override fun show(b: Extruder.Body) {
                extruder.setBodies(extruder.bodies.map { if (it.id == b.id) b else it }, carry = false)
                if (selBody?.id == b.id) selBody = b
                redraw()
            }
            override fun busy(text: String?) { busyText = text }
            override fun live(text: String?) {}
            override fun flash(k: String, msg: String) {}
            override fun toast(text: String) = this@EditorActivity.toast(text)
            // ---- M10 K5 (agent A): body commands ----
            override fun ray(x: Double, y: Double): DoubleArray? = SsView.ray(cam, x, y)
            override fun addBodies(label: String, add: List<Pair<Long, List<com.solidsketchapp.app.sky.SkyOp>>>, name: String, removeIds: Set<Int>): List<Extruder.Body> {
                step(label)
                val made = add.map { (m, ops) -> extruder.namedBody(m, name).let { Extruder.Body(it.id, it.name, it.color, it.mesh) }.let { if (ops.isEmpty()) it else it.withSky(ops) } }
                extruder.setBodies(extruder.bodies.filter { it.id !in removeIds } + made)
                for ((m, _) in add) SsNative.free(m)  // after setBodies took its hold (freed before it, Array / Mirror bodies were dead: k5 crash)
                redraw()
                return made
            }
            override fun undo(): String { if (!history.canUndo) return "Nothing to undo"; historyMove(true); return "Undo" }
            override fun redo(): String { if (!history.canRedo) return "Nothing to redo"; historyMove(false); return "Redo" }
            override fun camSave(): Any? = cam.copyOf()
            override fun camRestore(s: Any?) { (s as? DoubleArray)?.copyInto(cam); redraw() }
        }
        // M10 K7 / K8 (agent D): the Sky body tools (Move, contact, Delete, Lock, Group, cut, hinge, bridge, path, section)
        override val bodyHost: com.solidsketchapp.app.sky.SkyBodyTools.Host = object : com.solidsketchapp.app.sky.SkyBodyTools.Host,
            com.solidsketchapp.app.sky.SkyTwistTool.Host by twistHost {
            override fun ray(x: Double, y: Double) = SsView.ray(cam, x, y)
            override fun add(mesh: Long, name: String, color: Int?, sky: List<com.solidsketchapp.app.sky.SkyOp>, extrudeDir: DoubleArray?): Extruder.Body {
                val n = extruder.namedBody(mesh, name)
                val b = Extruder.Body(n.id, n.name, color ?: n.color, mesh, sky, extrudeDir)
                extruder.setBodies(extruder.bodies + b, carry = false); redraw()
                return b
            }
            override fun remove(id: Int) {
                extruder.setBodies(extruder.bodies.filter { it.id != id }, carry = false)
                if (selBody?.id == id) selBody = null
                redraw()
            }
            override fun replaceBase(old: Extruder.Body, mesh: Long) { replaceBody(old, Extruder.Body(old.id, old.name, old.color, mesh)); redraw() }
            override fun section(n: DoubleArray?, d: Double) { sec = n?.let { Sec(-1, it, d) }; secSync() }
            override fun sectionOn() = sec != null
            override fun later(ms: Long, r: () -> Unit): Any = Runnable(r).also { glView.postDelayed(it, ms) }
            override fun cancel(h: Any?) { (h as? Runnable)?.let { glView.removeCallbacks(it) } }
            override fun now() = SystemClock.uptimeMillis()
            override fun claimFinger(id: Int) {}
        }
        override val testsHost = object : com.solidsketchapp.app.sky.SkyTests.Host {
            override val twist get() = twistHost
            override fun undo(): Boolean { if (!history.canUndo) return false; historyMove(true); return true }
            override fun redo(): Boolean { if (!history.canRedo) return false; historyMove(false); return true }
            override fun normalEdit(old: Extruder.Body, nb: Extruder.Body) { step("Edit"); replaceBody(old, nb) }
            override fun add(mesh: Long, name: String): Extruder.Body {
                val b = extruder.namedBody(mesh, name).let { Extruder.Body(it.id, name, it.color, it.mesh) }
                step("Add"); extruder.setBodies(extruder.bodies + b); SsNative.free(mesh); redraw()
                return b
            }
            override fun save(name: String, done: () -> Unit) { saveTo(Uri.fromFile(java.io.File(filesDir, name))); testWaitIdle { done() } }
            override fun open(name: String, done: () -> Unit) { openFrom(Uri.fromFile(java.io.File(filesDir, name))); testWaitIdle { done() } }
            override fun emptyAt(x: Double, y: Double) = pickAt(x, y) == null
            override fun density() = resources.displayMetrics.density.toDouble()
        }
        // ---- M10 K6 (agent C): the Sky sketch's bodies (normal bodies, normal history) and the file commands ----
        override val sketchHost = object : com.solidsketchapp.app.sky.SkySketchTool.Host {
            override val view: android.view.View get() = glView
            override fun ray(x: Double, y: Double): DoubleArray? = SsView.ray(cam, x, y)
            override fun project(p: DoubleArray) = SsView.project(cam, p)
            override fun viewDir() = twistHost.viewDir()
            override fun bodies() = extruder.bodies
            override fun record(label: String) = step(label)
            override fun put(b: Extruder.Body) {
                val l = extruder.bodies
                extruder.setBodies(if (l.any { it.id == b.id }) l.map { if (it.id == b.id) b else it } else l + b, carry = false)
                redraw()
            }
            override fun remove(id: Int) { extruder.setBodies(extruder.bodies.filter { it.id != id }, carry = false); if (selBody?.id == id) selBody = null; redraw() }
            override fun namedBody(mesh: Long, name: String) = extruder.namedBody(mesh, name)
            override fun save(): String {
                if (extruder.bodies.isEmpty()) return "Nothing to save"
                if (!fileReady()) return "Still working · wait a moment"
                savePicker.launch(ssFileName); return "Save…"
            }
            override fun open(): String { openStart(); return "Open…" }
            override fun stl(): String {
                if (extruder.bodies.isEmpty()) return "Nothing to export yet"
                exportStart(); return "STL…"
            }
            override fun newModel(): String {  // bug 2: N = Clear all (one step, Undo brings it back)
                clearModel()
                // the HTML N also resets its view; here the view stays (the native default view is not the HTML sketch view and
                // would change the lift scale of the next gestures, k6 run 46646383255); B fits the view instead (K9 video 01)
                return "New"
            }
            override fun busy(text: String?) { busyText = text }
            override fun live(text: String?) {}
            override fun flash(k: String, msg: String) {}
            override fun toast(text: String) = this@EditorActivity.toast(text)
            override fun fit() = fitAll()
        }
        // ---- end M10 K6 ----
    }) }

    // step 7.2, Save / Open .ss (web ssSave, ssSaveDialog, ssOpenData; owner's M7 answers)
    /** What an opened .ss file had that this app does not use (owner's M7 answer 5): the document's other parts
     *  (profiles, paths, newer fields) as JSON text and each body's other keys; written back on Save. Part of a step. */
    class DocState(val rest: String, val bodyExtra: Map<Int, String>, val views: List<Underlay> = emptyList())
    /** docs/CLAY.md: the drawings laid on Plan, Front and Side; part of the document, so Undo and the file keep them. */
    private var views: List<Underlay>
        get() = docState?.views ?: emptyList()
        set(v) { docState = DocState(docState?.rest ?: "{}", docState?.bodyExtra ?: emptyMap(), v); if (vw >= v.size) vw = v.size - 1 }
    private var docState: DocState? = null
    private var ssFileName = "model" + SsDoc.EXT              // web ssFileName: the last name saved or opened
    private var saveName by mutableStateOf<String?>(null)     // the Save dialog's field while it is open (web #ss-save)
    private var fileBusy = false                              // a file being written or read on a worker
    private val savePicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) saveTo(it)
    }
    private val openPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) openFrom(it) }
    // M9 items 20-21: DXF in (DXF only, no DWG: owner 2026-11-24) and the top-view drawing out
    private val dxfPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) try {
            val t = contentResolver.openInputStream(u)?.use { it.readBytes().toString(Charsets.ISO_8859_1) } ?: ""
            if (displayName(u)?.lowercase()?.endsWith(".dwg") == true) toast("DWG files are not read in the app — save the drawing as DXF and import that")
            else importDxf(t)
        } catch (e: Exception) { toast("Import failed: ${e.message ?: e}") }
    }
    // M9 item 8: a reference image on the sketch plane (web: Image, then size, move, opacity, Hide image, Remove image)
    private val imagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) try {
            if (contentResolver.getType(u) == "application/pdf") { contentResolver.openInputStream(u)?.use { openRefPdf(it) }; return@registerForActivityResult }
            val bm = contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it) } ?: error("not an image")
            val max = 2048
            val k = minOf(1.0, max.toDouble() / maxOf(bm.width, bm.height))
            val b2 = if (k < 1) android.graphics.Bitmap.createScaledBitmap(bm, (bm.width * k).toInt(), (bm.height * k).toInt(), true) else bm
            placeImage(b2)
        } catch (e: Exception) { toast("Import failed: ${e.message ?: e}") }
    }
    private val dxfOutPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { if (it != null) exportDxfTo(it) }
    // step 7.4, Export STL + OBJ (web exportModel; owner's M7 answers 7 and 9): saved where Android's picker says
    private val exportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) exportTo(it)
    }
    // step 8.5, Export STEP… (AP214, mm; visible bodies only, owner's decision): saved where Android's picker says
    private val stepPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/step")) {
        if (it != null) exportStepTo(it)
    }
    /** What a long job on a worker is doing (a STEP export), shown in a small pill without blocking the view; null: nothing. */
    private var busyText by mutableStateOf<String?>(null)
    // M8 gap 4: the long job's cancel token (Fillet / Shell Apply, STEP export; 0: none). The pill shows Cancel while it is set;
    // the worker's native call then stops with "Cancelled" and the model is left as it was.
    private var jobToken by mutableStateOf(0L)
    @Volatile private var jobCancelled = false
    private var testCancelMs = 0L  // emulator check: cancel the next job this long after it starts
    private var testVolumes = ""
    private fun jobStart(text: String): Long {
        val c = SsNative.cancelNew()
        jobToken = c
        jobCancelled = false
        busyText = text
        if (testCancelMs > 0) { val ms = testCancelMs; testCancelMs = 0; glView.postDelayed({ if (jobToken == c) jobCancel() }, ms) }
        return c
    }
    private fun jobEnd(c: Long) {
        if (jobToken == c) { jobToken = 0L; busyText = null }
        if (c != 0L) SsNative.cancelFree(c)
    }
    private fun jobCancel() {
        val c = jobToken
        if (c == 0L || jobCancelled) return
        jobCancelled = true
        SsNative.cancelRequest(c)
        busyText = "Cancelling…"
    }
    /** M8 gap 2 / M9: how long a heavy step took, in the log (tag SSTIME) and on the debug overlay. */
    private fun timeLog(what: String, t0: Long) {
        val ms = SystemClock.uptimeMillis() - t0
        android.util.Log.i("SSTIME", "$what $ms ms")
        lastTiming = "$what $ms ms"
    }
    private var lastTiming by mutableStateOf("")
    private var stepWarn by mutableStateOf<IntArray?>(null)  // M8 gap 3: [triangles, bodies] while the warning is open
    // step 7.3, autosave (web save / load; owner's M7 answer 8): the full .ss in the app's own storage
    private val autosave by lazy { Autosave(filesDir) }
    private var restoring = true                       // the start's restore is being read: nothing is saved before it
    private var autosaveBusy = false                   // a copy being written on a worker
    private var autosaveForce = false                  // an Undo / Redo asked for a save that is still waiting
    private var savedBodies: List<Extruder.Body>? = null  // the bodies and file parts of the last copy saved (or restored)
    private var savedDoc: Any? = null
    private val prefs by lazy { getSharedPreferences("editor", MODE_PRIVATE) }
    private var studioOn by mutableStateOf(false)               // docs/SCENE-TOOLS.md: Studio view
    private var autoTurn by mutableStateOf(true)                 // web: localStorage 'ss.autoTurn', default on
    private var fingerDraws by mutableStateOf(true)  // web: S.fingerDraws (chip "Finger: draw" / "Finger: orbit")
    private var itemsOpen by mutableStateOf(false)   // the Items list (web: ITEMS), step 6.7
    private var version by mutableStateOf(0)         // bumped on every change, so the panel and labels follow
    private var circleEdit by mutableStateOf(false)  // the selected circle's X, Y and radius (Edit sketch)
    private var kept: List<KeptSketch> = emptyList() // sketches left behind on their planes (web: S.kept), step 6.5 records
    private val keptPool = ArrayList<Long>()          // their sketch copies, released when the Editor closes
    private var toastText by mutableStateOf<String?>(null)
    private var lastToast = ""  // emulator check: the last toast, kept after it fades
    private var toastId by mutableStateOf(0)
    private var anim: ValueAnimator? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderer = EditorRenderer()
        aiStart()  // AI-0: the model loads in the background (process :ai)
        aiSkillsRefresh()  // AI team: the saved skills (files/team-skills) for the chat's Skills list
        studioOn = prefs.getBoolean(STUDIO, false)
        autoTurn = prefs.getBoolean(AUTO_TURN, true)
        debugOverlay = prefs.getBoolean(DEBUG_OVERLAY, false)  // M9-C; off by default (owner 2026-12-03)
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
            setOnTouchListener(gestures)
        }
        SsFold.open = prefs.getBoolean("panelOpen", false)  // web ss.panelOpen: folded is the default
        SsFold.save = { prefs.edit().putBoolean("panelOpen", it).apply() }
        restoreAutosave()  // step 7.3 (web load at start)
        enableEdgeToEdge()  // owner 2026-12-03: the chat sits above the navigation bar and the keyboard (insets)
        setContent {
            // left to right on every phone language, like the web build (an Arabic phone would mirror rows and the keypad)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                SsTheme {  // web v27 tokens (docs/UI-TOKENS.md), light like the web build in the app
                    Screen()
                    hand.Zone(cam); hand.Tag()
                    hand.Dot()
                }
            }
        }
        redraw()
    }

    override fun onResume() {
        aiAccess = aiFileAccess()
        if (aiAccess && aiState == "failed") aiClient?.load()  // after "All files access" was allowed (the service retries file problems only)
        super.onResume()
        glView.onResume()
        EmulatorHooks.register(this, ::testCommand)
    }

    override fun onPause() {
        anim?.cancel()
        glView.onPause()
        EmulatorHooks.unregister(this)
        super.onPause()
    }

    private var n0 = 0         // the bodies when a scene tool was opened by a command
    private var testDot: DoubleArray? = null  // the emulator check's finger, shown in its video (dp)
    private fun sceneBody(which: String?) = when (which) {
        null, "last" -> extruder.bodies.lastOrNull { !it.hidden }
        "first" -> extruder.bodies.firstOrNull { !it.hidden }
        else -> extruder.bodies.firstOrNull { it.id == which.toIntOrNull() } ?: extruder.bodies.lastOrNull { it.name == which }
    }

    // ---- a recorded build (tools/spacecraft, docs/SCENE-TOOLS.md "Replaying a build"): a file of the commands below, one
    // step per line, run one after another with the app's own tools; a failed line is logged (tag SSPLAY) and the rest goes on ----
    private var playing = false
    private val hand by lazy { Hand(window.decorView) }  // the finger of a build recorded by hand
    private var playPdf: java.io.File? = null  // the drawing the check's Image button opens (the phone's file list is not ours to tap)
    private var playSay by mutableStateOf("")  // the step's caption, shown in the check's video
    private var playNote by mutableStateOf("")  // what the finger does right now, under the caption
    private var clayByHand = false              // recorded Clay steps are touched on the panel (ClayHand)

    private fun play(lines: List<String>, done: (Int) -> Unit) {
        val turn = autoTurn
        autoTurn = false
        playing = true
        var bad = 0
        var lost = false  // a step failed: the next part starts from a clean screen, so one failure is one failure
        fun next(i: Int) {
            if (lost && i < lines.size && lines[i].startsWith("say ")) { lost = false; testCommand("ui-close", emptyList()) { _, _ -> testWaitIdle { next(i) } }; return }
            if (i == lines.size) { playing = false; autoTurn = turn; done(bad); return }
            val a = lines[i].split(' ').filter { it.isNotEmpty() }
            if (a.isEmpty()) { next(i + 1); return }
            val t0 = SystemClock.uptimeMillis()
            var answered = false
            glView.postDelayed({ if (!answered) { answered = true; bad++; lost = true; android.util.Log.i("SSPLAY", "${i + 1}/${lines.size} ${lines[i].take(60)} FAIL no answer in time | toast=${toastText ?: ""}"); next(i + 1) } }, if (lines[i].startsWith("touch ")) 3_600_000L else 120_000L)  // hundreds of points by hand take their time
            testCommand(a[0], a.drop(1)) { ok, detail ->
                if (answered) return@testCommand
                answered = true
                if (!ok) { bad++; lost = true }
                if (bad > 400) { playing = false; autoTurn = turn; done(bad); return@testCommand }  // something is broken: the rest would only fail too
                android.util.Log.i("SSPLAY", "${i + 1}/${lines.size} ${lines[i].take(60)} ${if (ok) "ok" else "FAIL"} ${SystemClock.uptimeMillis() - t0} $detail | toast=${toastText ?: ""}")
                next(i + 1)
            }
        }
        next(0)
    }

    /** A recorded Clay step touched on the panel; what is no single touch is done by [ClayTool.command] with the panel folded, in sight. */
    private fun clayTouch(args: List<String>, done: (Boolean, String) -> Unit) {
        val before = clay; val cage0 = clay?.cage
        fun plain(then: (Boolean, String) -> Unit) { clayByHand = false; testCommand("clay", args) { ok, why -> clayByHand = true; then(ok, why) } }
        fun run(l: List<String>, i: Int, then: () -> Unit) {
            if (i == l.size) return then()
            testCommand(l[i].substringBefore(' '), l[i].split(' ').drop(1)) { ok, why ->
                if (ok) testWaitIdle { run(l, i + 1, then) }
                else if (clay === before && clay?.cage === cage0) { keypad = null; plain { ok2, why2 -> done(ok2, "$why2 UNTOUCHED ${l[i]}: $why") } }  // nothing happened yet: the step itself, the log says so
                else done(false, "${l[i]}: $why")
            }
        }
        fun seen(ok: Boolean, why: String) = run(if (SsFold.open && args[0] !in ClayHand.TYPED) listOf("fold 1") else emptyList(), 0) { glView.postDelayed({ done(ok, why) }, (260 / hand.pace).toLong()) }
        if (args[0] == "start") {
            val l = ClayHand.start(args)
            if (l.isEmpty()) return plain(done)
            val b = sceneBody(args[1]) ?: return done(false, "no body")
            clearSelection(); selBody = b; redraw()
            fun made(tries: Int) {  // the cage of that size may come a moment after the last key
                val c = clay; val ok = c != null && c.shape == (if (args[2] == "ball") ClayTool.BALL else ClayTool.ROUND)
                if (ok || tries == 0) seen(ok, "${c?.cage?.nv} points") else glView.postDelayed({ made(tries - 1) }, 200)
            }
            return testWaitIdle { run(l, 0) { made(40) } }
        }
        val t = clay ?: return done(false, "no Clay session")
        val l = ClayHand.touches(t, args)
        val was = t.cage; val had = extruder.bodies
        run(l, 0) {
            when {
                l.isEmpty() || args[0] in setOf("points", "edges", "faces") -> run(if (SsFold.open && args[0] !in ClayHand.TYPED) listOf("fold 1") else emptyList(), 0) { plain(::seen) }
                args[0] == "apply" -> seen(clay == null && extruder.bodies !== had, "")
                else -> seen(args[0] !in ClayHand.CHANGES || t.cage !== was, "${t.cage.nv} points, ${t.sel.size} picked")
            }
        }
    }

    /** The view glides to the eye and the looked-at place in [v] (as the cam line), in the last number's ms. */
    private fun playFly(v: List<Double>, then: () -> Unit) {
        val a = cam.copyOf()
        val d = DoubleArray(3) { v[it] - v[3 + it] }
        val l = Mover.len(d)
        val b = cam.copyOf()
        for (k in 0..2) b[k] = v[3 + k]
        b[SsView.DIST] = l; b[4] = kotlin.math.atan2(d[1], d[0]); b[5] = kotlin.math.asin(d[2] / l); b[6] = v[6]
        while (b[4] - a[4] > Math.PI) b[4] -= 2 * Math.PI
        while (b[4] - a[4] < -Math.PI) b[4] += 2 * Math.PI
        for (k in 9..12) cam[k] = 0.0
        cam[SsView.ORTHO] = 0.0
        val t0 = SystemClock.uptimeMillis()
        fun step() {
            val s = ((SystemClock.uptimeMillis() - t0) / v[7]).coerceIn(0.0, 1.0)
            val k = if (v.size > 8) s else s * s * (3 - 2 * s)  // one more number: an even speed, for a turn made of several
            for (i in listOf(0, 1, 2, 4, 5, 6)) cam[i] = a[i] + (b[i] - a[i]) * k
            cam[SsView.DIST] = a[SsView.DIST] * Math.pow(b[SsView.DIST] / a[SsView.DIST], k)
            hand.seen++
            redraw()
            if (s < 1.0) glView.postDelayed({ step() }, 16) else testWaitIdle(then)
        }
        step()
    }

    private val SKETCH_CHIPS = setOf("Top (horizontal)", "Front (elevation)", "Side (elevation)", "Change plane", "Image*", "Curve", "Revolve")

    private fun dropProfiles() { profs.clear(); paths.clear(); swDeselect(); redraw() }

    /** The newest body gets the name a recorded build calls it by. */
    private fun nameBody(b: Extruder.Body, name: String) {
        val cur = extruder.bodies.firstOrNull { it.id == b.id } ?: return
        replaceBody(cur, Extruder.Body(cur.id, name, cur.color, SsNative.retain(cur.mesh)).withClay(cur.clay))
    }

    /** The lines of a closed shape on the plane [v] (origin, u, v, normal, then its points) appear as if drawn. */
    private fun playShape(v: DoubleArray, then: () -> Unit) {
        setTool(SketchTools.SELECT)
        setSketchPlane(SketchPlane(v.copyOf(12), "Section"), "Section")
        setTool(SketchTools.LINE)
        step("Line")
        val n = (v.size - 12) / 2
        val per = max(1, (n + 9) / 10)
        fun go(i: Int) {
            for (k in i until min(n, i + per)) {
                val a = 12 + 2 * k; val b = 12 + 2 * ((k + 1) % n)
                SsSketch.addLine(tools.sketch, v[a], v[a + 1], v[b], v[b + 1], 0)
            }
            redraw()
            if (i + per < n) glView.postDelayed({ go(i + per) }, 25) else glView.postDelayed(then, 60)
        }
        go(0)
    }

    private class CancelledJob : Exception("Cancelled")

    // ---- owner 2026-11-23: emulator check (scripts/emulator_check.sh, debug builds only). Each command calls what the
    // buttons call, waits until the workers are idle, then logs "SSTEST <cmd> ok|fail <ms> <detail>" (tag SSTEST). ----

    private fun testCommand(cmd: String, args: List<String>) = testCommand(cmd, args, null)

    private fun testCommand(cmd: String, args: List<String>, after: ((Boolean, String) -> Unit)?) {
        val t0 = SystemClock.uptimeMillis()
        fun done(ok: Boolean, detail: String) = testWaitIdle {
            if (after != null) { after(ok, detail); return@testWaitIdle }
            val vols = extruder.bodies.joinToString(";") { b -> "${b.name}${if (b.hidden) "(hidden)" else ""}=${"%.3f".format(java.util.Locale.US, abs(SsNative.volume(b.mesh)))}" }
            android.util.Log.i("SSTEST", "$cmd ${if (ok) "ok" else "fail"} ${SystemClock.uptimeMillis() - t0} $detail | status=${status ?: ""} | toast=${toastText ?: ""} | bodies=$vols")
        }
        try {
            when (cmd) {
                "open" -> { openFrom(Uri.fromFile(java.io.File(filesDir, args[0]))); done(true, args[0]) }
                "view" -> { changeView(listOf("iso", "top", "front", "side", "back", "left", "bottom").indexOf(args[0]).coerceAtLeast(0)); glView.postDelayed({ done(true, args[0]) }, 700) }
                "fillet", "chamfer" -> {
                    val b = selBody ?: extruder.bodies.lastOrNull { !it.hidden } ?: return done(false, "no body")
                    val all = (0 until SsFaces.chainCount(b.mesh)).toList()
                    val open = all.filter { SsFaces.chain(b.mesh, it)!![2] == 0.0 }  // a straight / open edge when there is one
                    val k = args.getOrNull(1)?.toInt() ?: (open.ifEmpty { all }).maxByOrNull { SsFaces.chain(b.mesh, it)!![3] } ?: return done(false, "no edge")
                    filStart(b, listOf(k))
                    val f = fil ?: return done(false, "no fillet session")
                    f.type = if (cmd == "fillet") 1 else 2
                    f.chMode = 0
                    f.size = args[0].toDouble()
                    redraw()
                    glView.postDelayed({ filApply(); done(true, "edge $k length ${"%.2f".format(java.util.Locale.US, SsFaces.chain(b.mesh, k)!![3])} size ${args[0]}") }, 800)
                }
                "box" -> {  // Top plane, a w x d rectangle at the origin, extruded h (the Rectangle tool + Extrude)
                    val (w, d, h) = args.map { it.toDouble() }
                    pickPlane(SsView.TOP)
                    step("Rectangle")
                    SsSketch.addRect(tools.sketch, 0.0, 200.0, w, 200.0 + d)  // clear of the crankshaft (about 110 wide)
                    extruder.height = h
                    val keepMode = extruder.mode
                    extruder.mode = Extruder.NEW  // the box is its own body, never a cut
                    val regs = tools.regions()
                    val i = regs.indices.minByOrNull { abs(regs[it].area - w * d) } ?: return done(false, "no region")
                    extrudeNow(listOf(i))
                    testWaitIdle { extruder.mode = keepMode; setTool(SketchTools.SELECT); done(true, "${w}x${d}x$h") }
                }
                "shell" -> {
                    val b = extruder.bodies.lastOrNull { !it.hidden } ?: return done(false, "no body")
                    var top = -1; var topZ = -1e300
                    for (fi in 0 until (b.faces.maxOrNull() ?: -1) + 1) {
                        val info = SsFaces.faceInfo(b.mesh, fi) ?: continue
                        if (info[7] == 1.0 && info[6] > 0.99 && info[3] > topZ) { topZ = info[3]; top = fi }
                    }
                    if (top < 0) return done(false, "no top face")
                    shLastT = args[0].toDouble()
                    startShell(b, top)
                    glView.postDelayed({ testWaitIdle { shApply(); done(true, "top face $top wall ${args[0]}") } }, 800)
                }
                "only-last" -> { val last = extruder.bodies.lastOrNull(); extruder.setBodies(extruder.bodies.map { it.withHidden(it !== last) }); redraw(); done(true, "") }
                "only-first" -> { val first = extruder.bodies.firstOrNull(); extruder.setBodies(extruder.bodies.map { it.withHidden(it !== first) }); redraw(); done(true, "") }
                "show-all" -> { extruder.setBodies(extruder.bodies.map { it.withHidden(false) }); redraw(); done(true, "") }
                "step" -> { exportStepRun(args[0]) { java.io.FileOutputStream(java.io.File(filesDir, args[0])) }; done(true, args[0]) }
                "fit" -> { fitAll(); done(true, "") }
                // M9-A: open the panels the web comparison shows (docs/M9-GAPS.md), one screenshot each
                "ui-menu" -> { menu = true; done(true, "") }
                "ui-history" -> { histOpen = true; done(true, "") }
                "ui-views" -> { SsFold.onlyFacing = args[0] == "0"; redraw(); done(true, "") }  // 0: a drawing only while it is seen square on
                "flat" -> {  // top · front · side: exactly square on, without perspective, at the same place and size
                    val k = listOf("top", "front", "side").indexOf(args[0]); if (k < 0) return done(false, "unknown")
                    for (q in 9..12) cam[q] = 0.0
                    cam[4] = if (k == 2) 0.0 else -Math.PI / 2; cam[5] = if (k == 0) Math.PI / 2 else 0.0; cam[SsView.ORTHO] = 1.0
                    redraw(); testWaitIdle { done(true, "") } }
                "ui-panel" -> { SsFold.away = args[0] == "0"; done(true, "") }
                "zone" -> {  // x0 y0 z0 x1 y1 z1 words… · off: a box round the part to work on
                    hand.zone = if (args[0] == "off") null else DoubleArray(6) { args[it].toDouble() }
                    hand.zoneText = args.drop(6).joinToString(" "); done(true, "") }
                "ui-fold" -> { SsFold.open = args.getOrNull(0) != "0"; done(true, "") }
                // AI-0: the assistant panel, the service's state (waits while loading, 60 s), the createBox tool's undo step
                "ui-ai" -> { aiOpen = true; aiAccess = aiFileAccess(); aiGenieAuto(); done(true, "") }
                "ai-state" -> {
                    val until = SystemClock.uptimeMillis() + 60_000
                    fun poll() {
                        // a Genie bundle runs only the Genie route: its own state (unpacking / extracting / loading -> "loading")
                        val st = if (aiGenieBundle) when (aiGenieState) { "unpacking", "extracting", "loading" -> "loading"; else -> aiGenieState } else aiState
                        val er = if (aiGenieBundle) aiGenieError else aiError
                        if ((st == "loading" || st == "copying" || st == "idle") && SystemClock.uptimeMillis() < until) glView.postDelayed({ poll() }, 500)
                        else done(st != "loading", "state=$st access=$aiAccess error=${er.replace('\n', ' ')}")
                    }
                    poll()
                }
                "undo" -> { historyMove(true); done(true, "") }
                "redo" -> { historyMove(false); done(true, "") }
                "native" -> {  // the native test cases of one tool, by the first word of their names
                    val ids = (0 until SsCore.testCount()).filter { SsCore.testName(it).let { n -> n.startsWith(args[0]) || n.contains(args.getOrNull(1) ?: "on a part") } }
                    val bad = ArrayList<String>()
                    Thread { for (i in ids) { val r = SsCore.runTest(i); android.util.Log.i("SSNATIVE", r); if (!r.startsWith("OK")) bad.add(r) }
                        runOnUiThread { done(ids.isNotEmpty() && bad.isEmpty(), "${ids.size} cases ${bad.joinToString(" / ")}") } }.start()
                }
                "clear-all" -> { clearModel(); done(true, "") }  // owner 2026-12-01 bug 2: the menu's Clear all
                // owner 2026-12-01 bug 1: the last frame's depth range against the scene: far / near at most 1e5 (24-bit
                // depth), every shown body between near and far, a body around the eye drawn from inside
                // K9 video 01: the last shown body's box corners are all on screen (dp)
                "onscreen" -> glView.postDelayed({
                    val b = extruder.shown.lastOrNull() ?: return@postDelayed done(false, "no body")
                    val bb = b.bounds; val dn = resources.displayMetrics.density.toDouble(); val w = glView.width / dn; val h = glView.height / dn
                    val q = (0 until 8).map { k -> SsView.project(cam, doubleArrayOf(bb[if (k and 1 == 0) 0 else 3], bb[if (k and 2 == 0) 1 else 4], bb[if (k and 4 == 0) 2 else 5])) }
                    val ok = q.all { it != null && it[0] in 0.0..w && it[1] in 0.0..h }
                    done(ok, "${b.name} corners ${q.joinToString(" ") { p -> p?.let { "%.0f,%.0f".format(it[0], it[1]) } ?: "behind" }} in ${w.toInt()} x ${h.toInt()} dp")
                }, 300)
                "render-check" -> glView.postDelayed({
                    val p = renderer.lastProj; val n = p[14] / (p[10] - 1); val f = p[14] / (p[10] + 1)
                    val e = SsView.position(cam)
                    var lo = Double.MAX_VALUE; var hi = 0.0; var inside = 0
                    for (b in extruder.shown) { val bb = b.bounds
                        var o = 0.0; var fr = 0.0
                        for (k in 0..2) { val d = if (e[k] < bb[k]) bb[k] - e[k] else if (e[k] > bb[3 + k]) e[k] - bb[3 + k] else 0.0; o += d * d
                            val q = max(abs(e[k] - bb[k]), abs(e[k] - bb[3 + k])); fr += q * q }
                        if (o == 0.0) inside++ else lo = min(lo, Math.sqrt(o)); hi = max(hi, Math.sqrt(fr)) }
                    val ratio = f / n
                    val ok = ratio <= 1.01e5 && hi <= f * 1.0001 && (lo == Double.MAX_VALUE || lo >= n * 0.9999 || ratio >= 0.99e5) && (inside == 0 || renderer.drawsInsideBacks)  // a body nearer than near only where far / near is at its 1e5 limit (the eye inside a huge body)
                    done(ok, "near ${"%.4g".format(n)} far ${"%.4g".format(f)} (far / near ${"%.3g".format(ratio)}) · bodies from ${"%.4g".format(lo)} to ${"%.4g".format(hi)} mm · eye inside $inside body(ies), back faces drawn ${renderer.drawsInsideBacks} · dist ${"%.4g".format(cam[SsView.DIST])}")
                }, 400)
                // bug 1: the eye put inside the last shown body (its centre, a tenth of its size away)
                "cam-inside" -> { extruder.shown.lastOrNull()?.let { b -> val bb = b.bounds
                    for (k in 0..2) cam[k] = (bb[k] + bb[3 + k]) / 2
                    cam[SsView.DIST] = 0.1 * min(bb[3] - bb[0], min(bb[4] - bb[1], bb[5] - bb[2])); redraw(); done(true, "dist ${cam[SsView.DIST]}") } ?: done(false, "no body") }
                // bug 1: the camera distance set (the view zoomed far out, as rec1)
                "cam-dist" -> { cam[SsView.DIST] = args[0].toDouble(); redraw(); done(true, "") }
                "sky" -> sky.test(args, filesDir) { ok, d -> done(ok, d) }  // M10: Sky on | off, orbit, key, replay
                "ai-set" -> { aiSet = args[0]; aiDiag = ""; aiState = "loading"; aiClient?.restartWith(args[0]); done(true, args[0]) }
                "ai-diag" -> done(aiDiag.isNotEmpty() || aiGenieBundle, (if (aiGenieBundle) aiGenieSummary() + " / " + aiGenieLog.lines().joinToString(" / ") + " / " else "") + aiDiag.lines().take(14).joinToString(" / "))
                // AI-1: the AgentLoop on the real geometry with a scripted LLM (the emulator has no model): plate, hole, turn,
                // move, shell, list; one undo step for the whole request
                "ai-script" -> {
                    val answers = ArrayDeque(listOf(
                        """{"tool":"createBox","w":60,"d":40,"h":10}""",
                        """{"tool":"createCylinder","d":12,"h":10}""",
                        """{"tool":"combine","op":"subtract","target":"last","with":"Box 7"}""",
                        """{"tool":"listBodies"}"""))
                    Thread {
                        val host = AiHost("scripted test")
                        var seen = ""
                        val out = AiAgent.run("test", { msg ->
                            seen += msg.take(160) + " | "
                            // after the first two results the names are known: use them
                            val nxt = answers.removeFirstOrNull() ?: """{"answer":"done"}"""
                            val box = Regex("created \\\"(Box \\d+)\\\"").find(seen)?.groupValues?.get(1) ?: "Box"
                            val cyl = Regex("created \\\"(Cylinder \\d+)\\\"").find(seen)?.groupValues?.get(1) ?: "Cylinder"
                            when {
                                nxt.contains("combine") -> """{"tool":"combine","op":"subtract","target":"$box","with":"$cyl"}"""
                                nxt.contains("listBodies") -> answers.isEmpty().let {
                                    answers.addAll(listOf(
                                        """{"tool":"rotate","body":"$box","axis":"z","deg":90}""",
                                        """{"tool":"move","body":"$box","dz":5}""",
                                        """{"tool":"shell","body":"$box","t":2}""",
                                        """{"tool":"listBodies"}""", """{"answer":"done"}"""))
                                    nxt }
                                else -> nxt
                            }
                        }, host)
                        runOnUiThread {
                            redraw()
                            val calls = out.steps.joinToString(" / ") { (if (it.ok) "ok " else "FAIL ") + it.call.toString().take(40) + ": " + it.result.take(120) }
                            done(out is AiAgent.Outcome.Done && out.steps.all { it.ok }, calls)
                        }
                    }.start()
                }
                // AI agents (owner 2026-12-02): the chat with a scripted model (no NPU here): "3 agents: ..." is planned into
                // three agents on real geometry (a base plate with pins, the existing cube hollowed, three spheres); each
                // agent's model turns take [think] ms. Checks: 3 agents done, separate conversations, 3 undo steps.
                "ai-agents" -> {
                    // args: think ms, "run1" | "cancel3", trace file. The crankshaft stays; the three targets are set beside it.
                    val think = args.getOrNull(0)?.toLongOrNull() ?: 1100L
                    val cancel3 = args.getOrNull(1) == "cancel3"  // agent 3 cancelled 9 s after the split (a long press on its chip)
                    val file = args.getOrNull(2) ?: "ai-run.json"
                    val req = "3 agents: a base plate with two pins; hollow the cube; three spheres in a row"
                    debugOverlay = false  // test runs only: the frame / memory box is hidden for the guide pictures
                    val vis0 = extruder.bodies.filter { !it.hidden }
                    val cb = vis0.map { it.bounds }.reduceOrNull { x, y -> DoubleArray(6) { if (it < 3) min(x[it], y[it]) else max(x[it], y[it]) } }
                        ?: doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
                    fun r(v: Double) = Math.round(v / 10.0) * 10.0
                    val xc = r((cb[0] + cb[3]) / 2); val z0 = r(cb[2])
                    val y0 = r(cb[4]) + 130 + (if (cancel3) 260 else 0)  // beside the crankshaft (+Y); the second run further out
                    fun n(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)
                    val trace = org.json.JSONObject()
                    val events = org.json.JSONArray()
                    fun ev(kind: String, o: org.json.JSONObject = org.json.JSONObject()) = synchronized(events) { events.put(o.put("t", System.currentTimeMillis()).put("kind", kind)) }
                    fun bodiesJson() = org.json.JSONArray().apply { for (b in extruder.bodies.filter { !it.hidden }) put(org.json.JSONObject()
                        .put("name", b.name).put("bounds", org.json.JSONArray(b.bounds.map { Math.round(it * 100) / 100.0 })).put("volume", Math.round(abs(SsNative.volume(b.mesh)) * 10) / 10.0)) }
                    val cube = extruder.namedBody(SsNative.box(xc + 150, y0 - 20, z0, 40.0, 40.0, 40.0), "Box")
                    step("Box"); extruder.setBodies(extruder.bodies + cube); SsNative.free(cube.mesh)
                    val cubeName = cube.name
                    trace.put("request", req).put("thinkMs", think).put("mode", if (cancel3) "cancel3" else "run1").put("before", bodiesJson())
                    val seen = java.util.Collections.synchronizedMap(LinkedHashMap<String, MutableList<String>>())
                    val plan = """{"tasks":[""" +
                        """{"title":"Base plate + pins","task":"Make a base plate 100 x 80 x 8 mm with two pins d 10 h 30 on it","tools":["createBox","createCylinder"],"target":{"region":[${n(xc)},${n(y0)},${n(z0)},140]}},""" +
                        """{"title":"Hollow the cube","task":"Hollow $cubeName to 3 mm walls","tools":["shell"],"target":{"body":"$cubeName"}},""" +
                        """{"title":"Three spheres","task":"Three spheres d 30 in a row, 50 mm apart","tools":["createSphere"],"target":{"region":[${n(xc - 170)},${n(y0)},${n(z0)},150]}}]}"""
                    trace.put("plan", plan)
                    aiFakeModel = object : com.solidsketchapp.app.ai.AiAgents.Model {
                        override fun open(id: String, system: String) { seen[id] = java.util.Collections.synchronizedList(mutableListOf(system)); ev("open", org.json.JSONObject().put("session", id)) }
                        override fun send(id: String, text: String): String {
                            val turns = seen[id]!!; turns.add(text); Thread.sleep(think)
                            val k = turns.size - 1  // this session's turn
                            if (id.endsWith("-plan")) return plan
                            return when (id.substringAfterLast('-').toInt()) {
                                1 -> listOf("""{"tool":"createBox","w":100,"d":80,"h":8,"x":${n(xc)},"y":${n(y0)},"z":${n(z0)}}""",
                                    """{"tool":"createCylinder","d":10,"h":30,"x":${n(xc - 35)},"y":${n(y0 - 25)},"z":${n(z0 + 8)}}""",
                                    """{"tool":"createCylinder","d":10,"h":30,"x":${n(xc + 35)},"y":${n(y0 + 25)},"z":${n(z0 + 8)}}""", """{"answer":"base plate with two pins"}""")
                                2 -> listOf("""{"tool":"listBodies"}""", """{"tool":"shell","body":"$cubeName","t":3}""", """{"answer":"$cubeName hollowed to 3 mm"}""")
                                else -> listOf("""{"tool":"createSphere","d":30,"x":${n(xc - 170)},"y":${n(y0 - 50)},"z":${n(z0 + 15)}}""",
                                    """{"tool":"createSphere","d":30,"x":${n(xc - 170)},"y":${n(y0)},"z":${n(z0 + 15)}}""",
                                    """{"tool":"createSphere","d":30,"x":${n(xc - 170)},"y":${n(y0 + 50)},"z":${n(z0 + 15)}}""", """{"answer":"three spheres"}""")
                            }.getOrElse(k - 1) { """{"answer":"done"}""" }
                        }
                        override fun close(id: String) { ev("close", org.json.JSONObject().put("session", id)) }
                    }
                    aiTrace = { kind, o -> ev(kind, o) }
                    // the camera: the crankshaft and the three targets
                    val all = doubleArrayOf(min(cb[0], xc - 250), min(cb[1], y0 - 80), min(cb[2], z0), max(cb[3], xc + 200), max(cb[4], y0 + 80), max(cb[5], z0 + 50))
                    anim?.cancel(); for (k in 0..2) cam[k] = (all[k] + all[3 + k]) / 2
                    cam[SsView.DIST] = hypot(hypot(all[3] - all[0], all[4] - all[1]), all[5] - all[2]) * 1.5; redraw()
                    // as a user: ⋮, AI assistant, the empty chat, the request typed, Send
                    aiChat.open = false; menu = true; ev("menu")
                    glView.postDelayed({ menu = false; aiChat.open = true; ev("chat-open") }, 1800)
                    glView.postDelayed({ aiChat.input = req; ev("typed") }, 3600)
                    glView.postDelayed({ ev("send"); aiChatSend() }, 5000)
                    if (cancel3) glView.postDelayed({ aiChat.agents.getOrNull(2)?.let { ev("cancel", org.json.JSONObject().put("agent", 3)); aiCancel(it) } }, 5000 + think + 9000)
                    val t0 = System.currentTimeMillis()
                    fun check() {
                        if (System.currentTimeMillis() - t0 < 6000 || aiChat.busy || aiChat.agents.isEmpty()) {
                            if (System.currentTimeMillis() - t0 < 240000) glView.postDelayed({ check() }, 500) else done(false, "timeout"); return }
                        val ag = aiChat.agents
                        val apart = ag.all { a -> val mine = seen[a.session] ?: emptyList<String>()
                            ag.filter { it !== a }.none { o -> mine.any { it.contains(o.task.task) } } }
                        val steps = history.steps().takeLast(3)
                        val st = com.solidsketchapp.app.ai.AiAgents.State.DONE
                        val ok = if (cancel3) ag.size == 3 && ag[0].state == st && ag[1].state == st &&
                                ag[2].state == com.solidsketchapp.app.ai.AiAgents.State.CANCELLED && apart &&
                                extruder.bodies.none { b -> !b.hidden && b.name.startsWith("Sphere") && b.id > cube.id }
                            else ag.size == 3 && ag.all { it.state == st } && apart && steps.count { it.startsWith("AI agent") } == 3
                        trace.put("after", bodiesJson()).put("events", events).put("historySteps", org.json.JSONArray(history.steps()))
                            .put("agents", org.json.JSONArray().apply { for (a in ag) put(org.json.JSONObject().put("n", a.n).put("title", a.task.title)
                                .put("task", a.task.task).put("tools", org.json.JSONArray(a.task.tools)).put("target", a.task.target.toString())
                                .put("state", a.state.name).put("line", a.line()).put("waitsFor", org.json.JSONArray(a.after.map { it.n }))
                                .put("session", a.session).put("conversation", org.json.JSONArray(seen[a.session] ?: emptyList<String>()))) })
                            .put("contextsApart", apart)
                        java.io.File(filesDir, file).writeText(trace.toString(1))
                        aiTrace = null
                        done(ok, "agents ${ag.map { "${it.n} ${it.state} ${it.steps} calls" }} · contexts apart $apart · steps $steps · " +
                            "bodies ${extruder.bodies.filter { !it.hidden }.map { it.name }} · trace $file")
                    }
                    glView.postDelayed({ check() }, 3000)
                }
                // AI agents: one Undo takes back exactly the last finished agent's changes
                "ai-undo1" -> {
                    val before = extruder.bodies.filter { !it.hidden }.map { it.name }
                    val stepsBefore = history.doneCount
                    val name = history.undo(); redraw()
                    val after = extruder.bodies.filter { !it.hidden }.map { it.name }
                    java.io.File(filesDir, "ai-undo.json").writeText(org.json.JSONObject().put("t", System.currentTimeMillis()).put("undone", name)
                        .put("before", org.json.JSONArray(before)).put("after", org.json.JSONArray(after)).put("removed", org.json.JSONArray(before - after.toSet()))
                        .put("stepsBefore", stepsBefore).put("stepsAfter", history.doneCount).toString(1))
                    done(name?.startsWith("AI agent") == true && after.size < before.size || name?.startsWith("AI agent 2") == true,
                        "undo $name: ${before.size} -> ${after.size} bodies $after")
                }
                // AI agents: cancel agent [n] of the running request (long press on its chip)
                // AI chat checks (owner 2026-12-03): a scripted model for any request (titles in the request's language),
                // the cursor in the text box (the real keyboard opens), text set (adb cannot type Arabic), the + menu,
                // a file attached as from Files, Send (as the button) and wait until the agents are done
                "ai-fake" -> { aiFakeModel = aiScripted(args.getOrNull(0)?.toLongOrNull() ?: 900L); done(true, "scripted model") }
                // SKILLS-LOOP recording: the REAL Gemma 4 E2B CPU build on the PC (tools/ai_loop/gemma_server.py, adb reverse)
                "ai-remote" -> Thread {
                    val r = com.solidsketchapp.app.ai.AiRemote(args.getOrNull(0) ?: "http://127.0.0.1:8765")
                    val info = try { r.info() } catch (t: Throwable) { null }
                    runOnUiThread {
                        if (info == null) done(false, "no model server") else {
                            aiRemote = r; aiFakeModel = r; aiVision = true; aiCtx = info.optInt("ctx", -1)
                            aiRemoteName = info.optString("model"); done(true, "remote ${info}")
                        }
                    }
                }.start()
                "ai-focus" -> { aiChat.open = true; aiChat.focusTick++; glView.postDelayed({ done(true, "focus") }, 1200) }
                "ai-type" -> { aiChat.input = String(android.util.Base64.decode(args[0], android.util.Base64.DEFAULT), Charsets.UTF_8); done(true, aiChat.input) }
                "ai-plus" -> { aiChat.plusOpen = args.getOrNull(0) != "close"; done(true, "plus ${aiChat.plusOpen}") }
                "ai-attach" -> { val f = java.io.File(filesDir, args[0]); if (!f.exists()) done(false, "no ${f.name}") else {
                    aiChat.attachments.add(com.solidsketchapp.app.ai.AiChat.Attachment(if (f.name.endsWith(".pdf")) com.solidsketchapp.app.ai.AiChat.Attachment.Kind.PDF
                        else com.solidsketchapp.app.ai.AiChat.Attachment.Kind.FILE, f.name, Uri.fromFile(f)))
                    done(true, "attached ${f.name}") } }
                "ai-send-wait" -> {
                    val before = aiChat.msgs.size
                    aiChatSend()
                    val t0 = System.currentTimeMillis()
                    fun check() {
                        if (aiChat.busy || System.currentTimeMillis() - t0 < 2500) { if (System.currentTimeMillis() - t0 < 240000) glView.postDelayed({ check() }, 400) else done(false, "timeout"); return }
                        glView.postDelayed({
                            val lines = aiChat.msgs.drop(before).joinToString(" | ") { m -> when (m) {
                                is com.solidsketchapp.app.ai.AiChat.Msg.User -> "you: ${m.text}"; is com.solidsketchapp.app.ai.AiChat.Msg.Bot -> "bot: ${m.text}"
                                is com.solidsketchapp.app.ai.AiChat.Msg.Agents -> "bot: ${m.head} ${m.agents.map { it.label }}"; is com.solidsketchapp.app.ai.AiChat.Msg.Lines -> m.lines.joinToString(" / ")
                                is com.solidsketchapp.app.ai.AiChat.Msg.Picture -> "picture ${m.name}"
                                is com.solidsketchapp.app.ai.AiChat.Msg.Team -> "team ${m.team.state} ${m.team.steps.map { "${it.n} ${it.state}" }}"
                                is com.solidsketchapp.app.ai.AiChat.Msg.Status -> "status: ${m.text}" } }
                            val want = args.getOrNull(0)?.split(',')?.map { com.solidsketchapp.app.ai.AiAgents.State.valueOf(it) }
                            val states = aiChat.agents.map { it.state }
                            val ok = aiChat.agents.isNotEmpty() && if (want != null) states == want else states.all { it == com.solidsketchapp.app.ai.AiAgents.State.DONE }
                            // the geometry: each body with its kind and size, so the run says how many spheres and pins were made
                            val geo = extruder.bodies.filter { !it.hidden }.joinToString("; ") { b -> val bb = b.bounds
                                "${b.name} ${"%.0f".format(java.util.Locale.US, bb[3] - bb[0])}x${"%.0f".format(java.util.Locale.US, bb[4] - bb[1])}x${"%.0f".format(java.util.Locale.US, bb[5] - bb[2])}" }
                            done(ok, "states $states · $lines · bodies: $geo")
                        }, 3000)
                    }
                    check()
                }
                "ai-say" -> {  // point 10: types [base64 text], sends it, waits; ok when the path is [expected]
                    aiChat.input = String(android.util.Base64.decode(args[0], android.util.Base64.DEFAULT), Charsets.UTF_8)
                    val before = aiChat.msgs.size
                    aiLastPath = ""
                    aiChatSend()
                    val t0 = System.currentTimeMillis()
                    fun check() {
                        if ((aiChat.busy || System.currentTimeMillis() - t0 < 1500) && System.currentTimeMillis() - t0 < (args.getOrNull(2)?.toLongOrNull() ?: 240) * 1000) { glView.postDelayed({ check() }, 300); return }
                        val lines = aiChat.msgs.drop(before).joinToString(" | ") { m -> when (m) {
                            is com.solidsketchapp.app.ai.AiChat.Msg.User -> "you: ${m.text}"; is com.solidsketchapp.app.ai.AiChat.Msg.Bot -> "bot: ${m.text}"
                            is com.solidsketchapp.app.ai.AiChat.Msg.Agents -> "bot: ${m.head} ${m.agents.map { it.label }}"; is com.solidsketchapp.app.ai.AiChat.Msg.Lines -> m.lines.joinToString(" / ")
                            is com.solidsketchapp.app.ai.AiChat.Msg.Picture -> "picture ${m.name}"
                            is com.solidsketchapp.app.ai.AiChat.Msg.Team -> "team ${m.team.state} ${m.team.steps.map { "${it.n} ${it.state}" }}"
                            is com.solidsketchapp.app.ai.AiChat.Msg.Status -> "status: ${m.text}" } }.replace("\n", " / ")
                        val geo = extruder.bodies.filter { !it.hidden }.joinToString("; ") { b -> val bb = b.bounds
                            "${b.name} ${"%.0f".format(java.util.Locale.US, bb[3] - bb[0])}x${"%.0f".format(java.util.Locale.US, bb[4] - bb[1])}x${"%.0f".format(java.util.Locale.US, bb[5] - bb[2])}" }
                        done(aiLastPath == args.getOrNull(1) && !aiChat.busy, "path $aiLastPath · $lines · bodies(${extruder.bodies.count { !it.hidden }}): $geo")
                    }
                    check()
                }
                // AI plan Phase 1 spot check: a factory sample's calls.jsonl run on this editor's own AI host, without the model
                // (the file's names "Box 1" ... mapped to the names this editor gives)
                "ai-replay" -> { val f = java.io.File(filesDir, args[0]); if (!f.exists()) done(false, "no ${f.name}") else Thread {
                    val host = AiHost("replay ${f.name}"); val names = HashMap<String, String>(); var made = 0; var err = ""
                    try {
                        host.beginChange()
                        for (l in f.readLines().filter { it.isNotBlank() }) {
                            val j = org.json.JSONObject(l)
                            for (k in listOf("body", "target", "with")) if (j.has(k)) j.put(k, names[j.getString(k)] ?: j.getString(k))
                            val p = AiAgent.validate(j.toString()) as? AiAgent.Parsed.Tool ?: error("not a tool line: $l")
                            val c = p.call
                            val kind = when (c) { is AiAgent.Call.Box, is AiAgent.Call.Block -> "Box"; is AiAgent.Call.Cylinder -> "Cylinder"; is AiAgent.Call.Sphere -> "Sphere"
                                is AiAgent.Call.Prism -> "Prism"; is AiAgent.Call.HexBolt -> "Bolt"; is AiAgent.Call.HexNut -> "Nut"
                                is AiAgent.Call.SketchExtrude -> if (c.op == "new") "Extrude" else null; else -> null }
                            val r = host.exec(c)
                            if (kind != null) { made++; Regex("created \"([^\"]+)\"").find(r)?.let { names["$kind $made"] = it.groupValues[1] } }
                        }
                    } catch (t: Throwable) { err = t.message ?: t.javaClass.simpleName }
                    runOnUiThread { redraw(); done(err.isEmpty(), if (err.isEmpty()) "replayed ${f.name}: $made bodies made" else "replay ${f.name} failed: $err") }
                }.start() }
                // SKILLS-LOOP: each visible body's box, z range and volume (the plan checks them against bolt-m12.ss)
                "ai-measure" -> done(true, extruder.bodies.filter { !it.hidden }.joinToString("; ") { b -> val bb = b.bounds
                    fun f(v: Double) = "%.2f".format(java.util.Locale.US, v)
                    "${b.name} bbox ${f(bb[3] - bb[0])} x ${f(bb[4] - bb[1])} x ${f(bb[5] - bb[2])} z ${f(bb[2])}..${f(bb[5])} volume ${"%.1f".format(java.util.Locale.US, abs(SsNative.volume(b.mesh)))}" })
                "ai-chat" -> { aiChat.open = args.getOrNull(0) != "close"; done(true, "chat ${aiChat.open}") }  // the views of the result without the chat
                // AI team (owner 2026-12-06): types [base64 text], sends it, waits until the team is in state [want]
                // (DONE / WAITING_USER / CANCELLED / PAUSED; "none": 1.5 s, for controls); the line: path, team, steps, bodies
                "ai-team-say" -> {
                    // "-" = send nothing, only wait (a run started by an earlier ai-team-say)
                    val text = if (args[0] == "-") "" else String(android.util.Base64.decode(args[0], android.util.Base64.DEFAULT), Charsets.UTF_8)
                    val want = args.getOrNull(1) ?: "DONE"; val limit = (args.getOrNull(2)?.toLongOrNull() ?: 240) * 1000
                    val before = aiChat.msgs.size
                    aiLastPath = ""
                    if (text.isNotEmpty()) { aiChat.input = text; aiChatSend() }
                    val t0 = System.currentTimeMillis()
                    fun report(ok: Boolean) {
                        val t = aiChat.team
                        val geo = extruder.bodies.filter { !it.hidden }.joinToString("; ") { b -> val bb = b.bounds
                            "${b.name} ${"%.0f".format(java.util.Locale.US, bb[3] - bb[0])}x${"%.0f".format(java.util.Locale.US, bb[4] - bb[1])}x${"%.0f".format(java.util.Locale.US, bb[5] - bb[2])}" }
                        val statuses = aiChat.msgs.drop(before).count { it is com.solidsketchapp.app.ai.AiChat.Msg.Status }
                        val said = aiChat.msgs.drop(before).filterIsInstance<com.solidsketchapp.app.ai.AiChat.Msg.Bot>().joinToString(" / ") { it.text.replace("\n", " ") }.take(1500)
                        val lt = aiLlama?.log?.toList()?.takeLast(12)?.joinToString(" ") { "${it.role}/a${it.adapter}/${it.ms}ms" }
                        val la = aiLlama?.log?.toList()?.takeLast(6)?.joinToString(" | ") { "${it.role}: ${it.answer.replace('\n', ' ')}" }
                        done(ok, (if (lt != null) "llama turns [$lt] answers [$la] · " else "") + "path $aiLastPath · team ${t?.state} · steps ${t?.steps?.map { "${it.n} ${it.state} t${it.tries} ${it.ms / 1000}s ${if (it.step.ops.isEmpty()) "model" else "exact"} ${it.step.title}" }} · " +
                            "statuses $statuses · undo ${history.steps().takeLast(4)} · said: $said · bodies(${extruder.bodies.count { !it.hidden }}): $geo")
                    }
                    fun check() {
                        val t = aiChat.team
                        val now = System.currentTimeMillis() - t0
                        if (want == "none") { if (now < 1500) glView.postDelayed({ check() }, 300) else report(aiLastPath.isNotEmpty()); return }
                        if (t != null && t.state.name == want && now > 800) { glView.postDelayed({ report(true) }, 1200); return }
                        // waiting for DONE but the run is stuck on the user or ended otherwise: say so now (run 47704880997)
                        if (want == "DONE" && t != null && now > 800 && (t.state == com.solidsketchapp.app.ai.AiTeam.RunState.WAITING_USER ||
                                t.state == com.solidsketchapp.app.ai.AiTeam.RunState.CANCELLED)) { glView.postDelayed({ report(false) }, 1200); return }
                        if (now > limit) { report(false); return }
                        glView.postDelayed({ check() }, 300)
                    }
                    check()
                }
                // Stage 5 LoRA per role (debug switch): the team's workers on llama.cpp (one GGUF base + role adapters in
                // files/<dir>: base.gguf, lora-worker/retry/judge/plan.gguf), the liaison stays on the coordinator.
                // args: dir, tries per step (optional), "gemma4" (the base has a system turn) or "gemma3" (default)
                "ai-llama" -> Thread {
                    val d = java.io.File(filesDir, args.getOrNull(0) ?: "llama")
                    val roles = listOf("worker", "retry", "judge", "plan")
                    val loras = roles.map { java.io.File(d, "lora-$it.gguf") }.filter { it.exists() }
                    val t0 = System.currentTimeMillis()
                    val ok = SsLlamaGate.available && com.solidsketchapp.app.ai.SsLlama.load(java.io.File(d, "base.gguf").path, loras.map { it.path }.toTypedArray(), 8192, 2)
                    val ms = System.currentTimeMillis() - t0
                    runOnUiThread {
                        if (!ok) done(false, "llama not loaded: lib ${SsLlamaGate.available} ${if (SsLlamaGate.available) com.solidsketchapp.app.ai.SsLlama.lastError() else ""}") else {
                            val main = aiFakeModel ?: aiModel()
                            val lm = com.solidsketchapp.app.ai.AiLlama(com.solidsketchapp.app.ai.SsLlama,
                                loras.map { com.solidsketchapp.app.ai.AiLlama.Role.valueOf(it.name.removePrefix("lora-").removeSuffix(".gguf").uppercase()) },
                                systemTurn = args.getOrNull(2) == "gemma4")
                            aiLlama = lm
                            // args[3] "all": the chat seat (liaison) on the same model with the plan adapter (one model, 4 seats)
                            aiFakeModel = if (main != null) com.solidsketchapp.app.ai.AiLlama.Route(main, lm, liaisonToo = args.getOrNull(3) == "all") else lm
                            aiTeamTries = args.getOrNull(1)?.toIntOrNull()
                            done(true, "llama loaded in $ms ms: ${d.name}/base.gguf ${java.io.File(d, "base.gguf").length()} bytes, adapters ${loras.map { "${it.name} ${it.length()}" }}")
                        }
                    }
                }.start()
                // NPU LoRA per role (owner 2026-12-07, debug switch): the team's seats on Qualcomm Genie (libGenie.so) with the
                // role adapters as LoRA binary sections. files/<dir>: genie_config.json (agent 3's build, Genie's gemma4-e2b
                // layout), its context binaries, lora-worker/retry/judge/plan.bin. args: dir, tries per step, "all" (chat seat too)
                "ai-genie" -> aiGenieRun(args) { ok, detail -> done(ok, detail) }
                // Stage 5 (emulator): the same team seats on llama-server on the runner (adb reverse). args: url, tries, gemma4|gemma3, all
                "ai-llama-remote" -> {
                    val r = com.solidsketchapp.app.ai.AiLlamaRemote(args.getOrNull(0) ?: "http://127.0.0.1:8766")
                    val lm = com.solidsketchapp.app.ai.AiLlama(r, listOf(com.solidsketchapp.app.ai.AiLlama.Role.WORKER, com.solidsketchapp.app.ai.AiLlama.Role.RETRY,
                        com.solidsketchapp.app.ai.AiLlama.Role.JUDGE, com.solidsketchapp.app.ai.AiLlama.Role.PLAN), systemTurn = args.getOrNull(2) == "gemma4")
                    val main = aiFakeModel ?: aiModel()
                    aiLlama = lm; aiTeamTries = args.getOrNull(1)?.toIntOrNull()
                    aiFakeModel = if (main != null) com.solidsketchapp.app.ai.AiLlama.Route(main, lm, liaisonToo = args.getOrNull(3) == "all") else lm
                    done(true, "llama-server ${args.getOrNull(0)}: seats chat=${if (args.getOrNull(3) == "all") "plan adapter" else "coordinator"}, worker / retry / judge adapters")
                }
                // Stage 5: the loaded llama.cpp model's speed: a short prompt, then the worker's own system prompt (args: tokens)
                "ai-llama-bench" -> Thread {
                    val n = args.getOrNull(0)?.toIntOrNull() ?: 32
                    fun one(sys: String, user: String): String {
                        val g4 = args.getOrNull(1) == "gemma4"
                        val p = com.solidsketchapp.app.ai.AiLlama.chat(if (g4) "gemma4" else "gemma3",
                            if (g4 && sys.isNotEmpty()) listOf("system" to sys, "user" to user) else listOf("user" to (if (sys.isEmpty()) user else "$sys\n\n$user")))
                        val t0 = System.currentTimeMillis(); val a = com.solidsketchapp.app.ai.SsLlama.nGenerate(p, 0, n)
                        return "${p.length} chars -> ${System.currentTimeMillis() - t0} ms, swap ${com.solidsketchapp.app.ai.SsLlama.lastSwapUs()} us: ${a.take(80).replace('\n', ' ')}"
                    }
                    val short = one("", "Bodies: none\nTask: make a box 10 x 10 x 10")
                    val long = one(com.solidsketchapp.app.ai.AiAgent.SYSTEM_PROMPT, "Bodies: none\nTask: make a box 10 x 10 x 10")
                    runOnUiThread { done(true, "short: $short · long (worker system): $long") }
                }.start()
                // AI team: cancel a run that is still going or waiting (so one failed case cannot block the next)
                "ai-team-cancel" -> { val t = aiChat.team
                    if (t != null && t.running) t.control(com.solidsketchapp.app.ai.AiTeamPlan.Control.Cancel)
                    val t0 = System.currentTimeMillis()
                    fun check() { if (t != null && t.running && System.currentTimeMillis() - t0 < 60_000) glView.postDelayed({ check() }, 300) else done(t?.running != true, "team ${t?.state}") }
                    check() }
                "ai-cancel" -> { aiChat.agents.getOrNull(args[0].toInt() - 1)?.let { aiCancel(it); done(true, it.label) } ?: done(false, "no agent") }
                "ai-box" -> { val r = aiCreateBox(args[0].toDouble(), args[1].toDouble(), args[2].toDouble()); done(r.startsWith("added"), r) }
                "ui-close" -> { pj = null; scene = null; aiOpen = false; menu = false; histOpen = false; clearSelection(); tools.clearRegion(); setTool(SketchTools.SELECT); redraw(); done(true, "") }
                "ui-body" -> { val b = extruder.bodies.firstOrNull { !it.hidden } ?: return done(false, "no body"); selectWholeBody(b); done(true, b.name) }
                "ui-face" -> { selectTap(cam[SsView.WIDTH] / 2, cam[SsView.HEIGHT] / 2); done(selFace >= 0, "face $selFace") }
                "ui-line" -> {  // Top plane, two lines of the Line tool: the sketch panel as while drawing
                    pickPlane(SsView.TOP); step("Line")
                    SsSketch.addLine(tools.sketch, 0.0, 0.0, 60.0, 0.0, -1); SsSketch.addLine(tools.sketch, 60.0, 0.0, 60.0, 40.0, -1)
                    setTool(SketchTools.LINE); redraw(); done(true, "")
                }
                // scene tools (docs/SCENE-TOOLS.md, emulator plan scene): each calls what its chips call; "stroke" sends the
                // finger's own touch events through the view, along points given in world coordinates
                "scene" -> {
                    val b = sceneBody(args.getOrNull(1)) ?: return done(false, "no body")
                    val kind = SceneTool.NAMES.indexOfFirst { it.replace(" ", "").equals(args[0], true) }
                    var on: SketchPlane? = null
                    if (kind == SceneTool.MOUNTAIN) for (fi in 0..(b.faces.maxOrNull() ?: -1)) {
                        val f = SsFaces.faceInfo(b.mesh, fi) ?: continue
                        if (f[7] == 1.0 && f[6] > 0.99) on = facePlane(b, fi)
                    }
                    startScene(kind, b, on)
                    n0 = extruder.bodies.size
                    done(scene?.kind == kind, "${args[0]} on ${b.name}")
                }
                "scene-set" -> {
                    val t = scene ?: return done(false, "no tool")
                    for (kv in args) {
                        val (key, v) = kv.split('=')
                        when (key) {
                            "level" -> t.level = v.toInt()
                            "amount" -> t.amount = v.toDouble()
                            "thickness" -> t.radius = v.toDouble() / 2
                            "threads" -> t.threads = v.toInt()
                            "spread" -> t.spread = v.toDouble()
                            "arrow" -> t.arrow = v == "1"
                            "arrows" -> t.arrowsAt = if (v == "-") DoubleArray(0) else v.split(',').map { it.toDouble() }.toDoubleArray()
                            "straight" -> t.straight = v == "1"
                            "rough" -> t.rough = v.toDouble()
                            "ridge" -> t.setWidth(v.toDouble())
                            "around" -> t.around = v == "1"
                            "width" -> { t.grooveWidth = v.toDouble(); t.penWidth = v.toDouble() }
                            "depth" -> { t.raised = v.toDouble() < 0; t.depth = kotlin.math.abs(v.toDouble()) }
                            "slope" -> t.slope = v.toDouble()
                            else -> return done(false, "no value $key")
                        }
                    }
                    if (t.kind == SceneTool.SMOOTH || t.kind == SceneTool.MOUNTAIN) t.changed()
                    redraw(); done(true, args.joinToString(" "))
                }
                "clay" -> {  // clay start body [own|box|ball|round [parts...]] · clay apply | cancel | (ClayTool.command)
                    if (args[0] == "glide") {  // ms, then as put: the points are seen going there (a filmed build)
                        val t = clay ?: return done(false, "no Clay session")
                        return t.glide(args.drop(2).chunked(4), args[1].toLong(), { glView.postDelayed(it, 16) }) { testWaitIdle { done(true, "${t.sel.size} moved") } }
                    }
                    if (clayByHand) { clayTouch(args) { a, b -> done(a, b) }; return }
                    if (args[0] == "start") {
                        val b = sceneBody(args[1]) ?: return done(false, "no body")
                        clearSelection(); selBody = b
                        val kind = listOf("kept", "own", "box", "ball", "round").indexOf(args.getOrNull(2) ?: "").takeIf { it >= 0 } ?: ClayTool.guess(b)
                        val p = args.drop(3).map { it.toInt() }
                        startClay(b, kind, IntArray(3) { p.getOrNull(it) ?: p.firstOrNull() ?: 2 }) { testWaitIdle { done(clay != null, "${clay?.cage?.nv} points") } }
                        return
                    }
                    if (args[0] == "cancel") { closeClay(); return done(true, "") }
                    val t = clay ?: return done(false, "no Clay session")
                    if (args[0] == "snap") {  // the view's number, mm
                        t.snap(views.getOrNull(args[1].toInt()) ?: return done(false, "no view"), args[2].toDouble()) { ok, why -> testWaitIdle { done(ok, why) } }
                        return
                    }
                    val was = extruder.bodies
                    val (ok, why) = t.command(args)
                    testWaitIdle { done(ok && (args[0] != "apply" || extruder.bodies !== was), why) }
                }
                "views" -> {  // add plan|front|side file [page] · set i size du dv [off] · scale i n · origin i u v · real i u0 v0 u1 v1 mm · opacity i v · lines i on|off · hide i · show i · plane i p · remove i · count n · open · close
                    fun n(k: Int) = args[k].toDouble()
                    val plane = { t: String -> when (t) { "front" -> SsView.FRONT; "side" -> SsView.SIDE; else -> SsView.TOP } }
                    if (args[0] == "add") {
                        val f = java.io.File(filesDir, args[2]); vwPlane = plane(args[1])
                        vwAdd({ if (args[2].endsWith(".pdf")) Underlay.page(f, (args.getOrNull(3)?.toInt() ?: 1) - 1, args[2]) else Underlay.picture(f.readBytes(), args[2]) }) { why -> val u = views.lastOrNull(); done(why == null, why ?: "${views.size} views, ${u?.pic?.w} x ${u?.pic?.h}, ${u?.size} mm") }
                        return
                    }
                    if (args[0] == "open") { openViews(); return testWaitIdle { done(true, "") } }
                    if (args[0] == "close") { closeViews(); return testWaitIdle { done(true, "") } }
                    if (args[0] == "count") return done(views.size == args[1].toInt(), views.joinToString { "${Underlay.NAMES[it.plane]} ${ClayRules.num(it.size)} at ${ClayRules.num(it.du)},${ClayRules.num(it.dv)}" })
                    vw = args[1].toInt()
                    val u = views.getOrNull(vw) ?: return done(false, "no view")
                    when (args[0]) {
                        "set" -> vwSet("Move view", u.with(size = n(2), du = n(3), dv = n(4), off = args.getOrNull(5)?.toDouble() ?: 0.0))
                        "scale" -> vwSet("View scale", u.sized(u.pic.paperMm * n(2)))
                        "origin" -> vwSet("View origin", u.originAt(n(2), n(3)))
                        "real" -> vwSet("View scale", u.realSize(n(2), n(3), n(4), n(5), n(6)) ?: return done(false, "one point"))
                        "opacity" -> vwSet("", u.with(opacity = n(2)), record = false)
                        "lines" -> vwSet("View lines", u.with(lines = args[2] == "on"))
                        "hide", "show" -> vwSet("Hide view", u.with(hidden = args[0] == "hide"))
                        "plane" -> vwSet("View plane", u.with(plane = plane(args[2])))
                        "remove" -> vwSet("Remove view", null)
                        else -> return done(false, "unknown")
                    }
                    testWaitIdle { done(true, views.getOrNull(vw)?.let { "${it.size} mm at ${it.du}, ${it.dv}" } ?: "") }
                }
                "bounds" -> {  // body x0 y0 z0 x1 y1 z1: its box, to 0.05 mm
                    val b = sceneBody(args[0]) ?: return done(false, "no body")
                    done((0..5).all { abs(b.bounds[it] - args[1 + it].toDouble()) < 0.05 }, b.bounds.joinToString { ClayRules.num(it) })
                }
                "volume" -> { val b = sceneBody(args[0]) ?: return done(false, "no body"); val v = abs(SsNative.volume(b.mesh)); done(abs(v - args[1].toDouble()) < 1e-3 * v, "$v") }
                "part" -> {  // part start body · part box x0 y0 z0 x1 y1 z1 n soft · part move i j k dx dy dz ... · part scale k · part apply | cancel
                    fun n(i: Int) = args[i].toDouble()
                    val l = lat
                    when (args[0]) {
                        "start" -> { val b = sceneBody(args[1]) ?: return done(false, "no body"); clearSelection(); selBody = b; startLattice(b); return testWaitIdle { done(lat != null, "") } }
                        "cancel" -> { latDrop(); redraw(); return done(true, "") }
                    }
                    if (l == null) return done(false, "no lattice")
                    when (args[0]) {
                        "box" -> { latPartSet(l, DoubleArray(6) { n(1 + it) }, args[7].toInt(), args.getOrNull(8)?.toDouble()); return testWaitIdle { done(l.part != null, "${SsNative.triangleCount(l.base)} triangles") } }
                        "pick" -> { l.sel.clear(); l.sel.addAll(args.drop(1).map { it.toInt() }); l.rev++; redraw() }
                        "all" -> { l.sel.clear(); l.sel.addAll(0 until l.lat.count); l.rev++; redraw() }
                        "move" -> { l.moved = LatticeRules.transform(l.moved, l.eff(), SsMove.translation(doubleArrayOf(n(1), n(2), n(3)))); latChanged(l) }
                        "scale" -> { l.moved = LatticeRules.scaleAxes(l.moved, l.eff(), n(1), n(2), n(3)); latChanged(l) }
                        "apply" -> return testWaitIdle { latApply(); testWaitIdle { done(lat == null, "") } }
                        else -> return done(false, "unknown")
                    }
                    testWaitIdle { done(true, "") }
                }
                "scene-end" -> { val n = extruder.bodies.size; if (args.getOrNull(0) == "apply") scene?.apply() else closeScene()
                    args.getOrNull(1)?.let { if (extruder.bodies.size <= n0) return done(false, "nothing drawn"); nameBody(extruder.bodies.last(), it) }
                    n0 = extruder.bodies.size
                    done(scene == null, "$n bodies before") }
                "play" -> play(java.io.File(filesDir, args[0]).readLines()) { bad -> done(bad == 0, "$bad steps failed, ${extruder.bodies.size} bodies") }
                "say" -> { playSay = args.joinToString(" "); playNote = ""; done(true, "") }
                "note" -> { playNote = args.joinToString(" "); done(true, "") }
                "still" -> { hand.still = args[0] == "1"; done(true, "") }  // 1: the finger rests at each button, for pictures
                "byhand" -> { clayByHand = args[0] != "0"; hand.pace = args.getOrNull(1)?.toFloat() ?: 1f; done(true, "") }  // on|off as 1|0, how much quicker
                "fly" -> playFly(args.map { it.toDouble() }) { done(true, "") }  // as cam, over ms (the last number)
                // ---- the build done by hand: the finger really touches the screen's buttons and the sketch plane ----
                "pdf" -> { playPdf = java.io.File(filesDir, args[0]); done(playPdf!!.length() > 0, args[0]) }
                "wait" -> glView.postDelayed({ done(true, "") }, args[0].toLong())
                "hide" -> { hand.hide(); done(true, "") }
                "mark" -> done(true, args[0])  // only a line in the log: where a part of the clip begins
                "touch" -> if (args[0] in setOf("shape", "loops", "pick")) HandShaper(hand, window.decorView, cam, { hand.seen++; redraw() }) { clay }.run(if (args[0] == "shape") args.drop(1) else args) { ok, why -> testWaitIdle { done(ok, why) } }
                    else TouchReel(hand, window.decorView, cam) { clay }.run(args) { ok, why -> testWaitIdle { done(ok, why) } }
                "chip" -> {
                    val l = args.joinToString(" ")
                    fun tap() = hand.chip(l) { ok -> testWaitIdle { done(ok, if (ok) l else "$l is not among ${hand.names()}") } }
                    testWaitIdle {  // the sketch's chips come with the Line tool
                        if (l in SKETCH_CHIPS && tools.tool == SketchTools.SELECT && hand.button(l) == null) hand.chip("Line") { testWaitIdle { tap() } } else tap()
                    }
                }
                "made" -> testWaitIdle {  // the body just made gets its name; the profiles it came from go
                    val b = extruder.bodies.lastOrNull()
                    if (b == null || !(b.name.startsWith("Loft") || b.name.startsWith("Revolve"))) done(false, "nothing was made") else { nameBody(b, args[0]); dropProfiles(); n0 = extruder.bodies.size; done(true, args[0]) }
                }
                "drop" -> { dropProfiles(); done(true, "") }
                "gone" -> {
                    val b = extruder.bodies.firstOrNull { it.name == args[0] } ?: return done(false, "no body")
                    step("Delete"); extruder.setBodies(extruder.bodies.filter { it.id != b.id }); n0 = extruder.bodies.size; redraw(); done(true, args[0])
                }
                "type" -> { val l = args.joinToString(" "); hand.type(l.substringBeforeLast('='), l.substringAfterLast('=')) { ok -> done(ok, l) } }
                "maybe" -> { val l = args.joinToString(" "); testWaitIdle { if (hand.button(l) == null) done(true, "$l is not there") else hand.chip(l) { ok -> testWaitIdle { done(ok, l) } } } }  // a chip only some states have
                "hover" -> hand.hover(args.joinToString(" ")) { ok -> done(ok, "") }  // the finger rests on the button, which is not pressed: it opens another app's window
                "keys" -> hand.keys(args[0]) { ok -> done(ok, args[0]) }
                "fold" -> hand.fold(args[0] == "0") { done(SsFold.open == (args[0] == "0") || !hand.folds(), "") }
                "frame" -> {  // u0 v0 u1 v1: straight at the sketch plane, that part of it between the bars and the panel
                    val p = plane ?: return done(false, "no plane")
                    playBox = DoubleArray(4) { args[it].toDouble() }
                    playFrame(p, playBox!!) { ok -> done(ok, "%.3f mm per dp".format(java.util.Locale.US, SsView.worldPerPx(cam, null))) }
                }
                "taps" -> {  // u,v[,c] ...: the curve's points; c = tapped again (a corner); the first again closes it
                    val p = plane ?: return done(false, "no plane")
                    val v = args.map { it.split(',') }
                    val q = v.map { doubleArrayOf(it[0].toDouble(), it[1].toDouble()) }
                    fun apart(a: Int, b: Int) = kotlin.math.hypot(q[a][0] - q[b][0], q[a][1] - q[b][1])
                    fun next(i: Int, tries: Int) {
                        val k = i % v.size
                        // closer than 14 dp to the last or the first point it would be a corner or close the curve: zoom in there first, like a finger does
                        val d = if (i == 0 || i == v.size) 1e9 else min(apart(i, i - 1), if (i > 2) apart(i, 0) else 1e9)
                        val need = d / 18
                        val s = SsView.project(cam, p.toWorld(q[k][0], q[k][1]))
                        val f = hand.free()
                        val open = s != null && s[0] in f[0]..f[2] && s[1] in f[1]..f[3] + 20 && !hand.covers(s[0], s[1])
                        if (!open || SsView.worldPerPx(cam, null) > need) {
                            if (tries == 2) { done(false, "point ${k + 1} is not in the open: ${s?.joinToString()}"); return }
                            val mm = min(need * 0.9, playMm)
                            val e = playBox
                            if (tries == 0 && e != null && playMm <= need && SsView.worldPerPx(cam, null) < playMm * 0.8) playFrame(p, e) { next(i, 1) }
                            else { val w = mm * (f[2] - f[0]) / 2.2; val h = mm * (f[3] - f[1]) / 2.2; playFrame(p, doubleArrayOf(q[k][0] - w, q[k][1] - h, q[k][0] + w, q[k][1] + h), true) { next(i, tries + 1) } }
                            return
                        }
                        if (i == v.size && tools.curvePoints() != v.size) { done(false, "${tools.curvePoints()} points of ${v.size}"); return }
                        hand.tap(s!![0], s[1], if (i < v.size && v[k].size > 2) 2 else 1) { if (i < v.size) next(i + 1, 0) else done(tools.curveFresh() && tools.selectedRegion() >= 0, "${v.size} points, ${tools.regions().size} shapes") }
                    }
                    next(0, 0)
                }
                "tapplane" -> {  // u,v: one tap on the sketch plane
                    val p = plane ?: return done(false, "no plane")
                    val v = args[0].split(',')
                    val s = SsView.project(cam, p.toWorld(v[0].toDouble(), v[1].toDouble())) ?: return done(false, "behind the camera")
                    hand.tap(s[0], s[1]) { done(true, "") }
                }
                "tapprofiles" -> {  // every profile there is, in order
                    val f = hand.free()
                    val to = cam.copyOf()  // all of them between the bars and the panel first
                    repeat(4) {
                        val c = profs.flatMap { w -> (0 until w.size / 3).mapNotNull { k -> SsView.project(to, DoubleArray(3) { w[3 * k + it] }) } }
                        if (c.isEmpty()) return@repeat
                        val x0 = c.minOf { it[0] }; val x1 = c.maxOf { it[0] }; val y0 = c.minOf { it[1] }; val y1 = c.maxOf { it[1] }
                        to[SsView.DIST] *= max((x1 - x0) / (f[2] - 66 - f[0]), (y1 - y0) / (f[3] - f[1])) * 1.04
                        SsView.pan(to, (f[0] + f[2] - 66 - x0 - x1) / 2, (f[1] + f[3] - y0 - y1) / 2, null)
                    }
                    animateCam(cam.copyOf(), to)
                    fun next(i: Int) {
                        if (i == profs.size) { done(selProfs == profs.indices.toList(), "${selProfs.size} of ${profs.size}"); return }
                        val w = profs[i]
                        val s = (0 until w.size / 3).mapNotNull { k -> SsView.project(cam, DoubleArray(3) { w[3 * k + it] }) }
                            .filter { it[0] in f[0]..f[2] && it[1] in f[1]..f[3] && !hand.covers(it[0], it[1]) }
                            .mapNotNull { q -> swAt(q[0], q[1])?.takeIf { it[0] == 1.0 && it[1].toInt() == i }?.let { q to it[2] } }.maxByOrNull { it.second }?.first
                        if (s == null) { done(false, "profile ${i + 1} can't be reached"); return }
                        hand.tap(s[0], s[1]) { if (i in selProfs) next(i + 1) else done(false, "profile ${i + 1} was not picked") }
                    }
                    glView.postDelayed({ anim?.cancel(); to.copyInto(cam); redraw(); next(0) }, 520)
                }
                "tapbody" -> {  // name [2] [else]: a tap (or double tap) on a part of the body that can be seen; else: one that no tap reaches is picked all the same, the log says so
                    val b = sceneBody(args[0]) ?: return done(false, "no body")
                    fun pick(why: String) { val u = ub; if (u != null) u.tap(b.id) else { clearSelection(); selBody = b }; redraw(); glView.postDelayed({ done(true, "UNTOUCHED $why") }, 200) }
                    val f = hand.free()
                    val bb = b.bounds
                    val seen = ArrayList<DoubleArray>()
                    val pr = (0..7).mapNotNull { k -> SsView.project(cam, DoubleArray(3) { bb[if (k shr it and 1 == 1) 3 + it else it] }) }
                    if (pr.isNotEmpty()) for (a in 1..15) for (c in 1..15) {
                        fun at(i: Int, k: Int): Double { val lo = maxOf(pr.minOf { it[i] }, f[i].toDouble()); return lo + (minOf(pr.maxOf { it[i] }, f[2 + i].toDouble()) - lo) * k / 16 }  // only where the screen is free: a big body seen close has few places on it
                        val x = at(0, a); val y = at(1, c)
                        if (x < f[0] || x > f[2] || y < f[1] || y > f[3]) continue
                        val h = pickAt(x, y) ?: continue
                        if (h.body.id == b.id && !hand.covers(x, y) && (ub != null || (tapEdge(x, y, h) == null && swAt(x, y) == null))) seen.add(doubleArrayOf(x, y))
                    }
                    if (seen.isEmpty()) return if ("else" in args) pick("${b.name} can't be seen") else done(false, "${b.name} can't be seen")
                    val mx = seen.sumOf { it[0] } / seen.size; val my = seen.sumOf { it[1] } / seen.size
                    val q = seen.minByOrNull { hypot(it[0] - mx, it[1] - my) }!!
                    val n = args.getOrNull(1)?.toIntOrNull() ?: 1
                    hand.tap(q[0], q[1], n) {
                        fun whole() = selBody?.id == b.id && selFace < 0
                        // a slow phone reads the double tap as two taps: a face is picked, and Whole body takes the rest
                        if (n < 2) done(true, "")
                        else glView.postDelayed({ if (whole()) done(true, "") else hand.chip("Whole body") { glView.postDelayed({ if (!whole() && "else" in args) pick("${b.name} was not picked") else done(whole(), if (whole()) "Whole body" else "${b.name} was not picked") }, 200) } }, 200)
                    }
                }
                "clean" -> {
                    val b = sceneBody(args[0]) ?: return done(false, "no body")
                    cleanLines(b)
                    testWaitIdle { done(sceneBody(args[0]) != null, "") }
                }
                "section" -> {  // a closed shape drawn on its own plane, then Profile
                    val v = DoubleArray(args.size) { args[it].toDouble() }
                    val n = profs.size
                    playShape(v) {
                        makeProfile()
                        done(profs.size == n + 1 && profs.last().size == (v.size - 12) / 2 * 3, "${profs.lastOrNull()?.size?.div(3)} points")
                    }
                }
                "loft2" -> {  // name, smooth | straight [ends]: Loft through every profile there is; the profiles then go
                    val n = extruder.bodies.size
                    selProfs.clear(); selProfs.addAll(profs.indices); selPath = -1
                    startSw(true)
                    sw?.let { if (args[1] == "straight" || "ends" in args) { it.smooth = args[1] != "straight"; it.ends = "ends" in args; swBuild(it) } }
                    testWaitIdle {
                        val why = sw?.err ?: ""
                        sw?.let { swApply(it) }
                        val ok = extruder.bodies.size == n + 1
                        swDrop()
                        selProfs.clear(); selProfs.addAll(profs.indices); selPath = -1
                        swDelete()
                        if (ok) nameBody(extruder.bodies.last(), args[0])
                        done(ok, why)
                    }
                }
                "section2" -> { val v = DoubleArray(args.size) { args[it].toDouble() }; playShape(v) { done(tools.regions().size == 1, "${tools.regions().size} shapes") } }
                "revolve2" -> {  // name: the drawn shape round its plane's vertical axis; the sketch then goes
                    val n = extruder.bodies.size
                    startRevolve()
                    rv?.let { rvAxis(it, doubleArrayOf(0.0, 0.0, 0.0, 1.0)) }
                    testWaitIdle {
                        rv?.let { rvDone(it) }
                        val ok = extruder.bodies.size == n + 1
                        rvDrop(); tools.clearAll(); setTool(SketchTools.SELECT)
                        if (ok) nameBody(extruder.bodies.last(), args[0])
                        done(ok, "")
                    }
                }
                "mirror2" -> {  // new name, body: Mirror across Y, the original kept; the view stays
                    val b = sceneBody(args[1]) ?: return done(false, "no body")
                    val n = extruder.bodies.size
                    val view = cam.copyOf()
                    startMirror(b)
                    mir?.let { setMirKind(it, MIR_Y); mirDone() }
                    testWaitIdle {
                        view.copyInto(cam); redraw()
                        val ok = extruder.bodies.size == n + 1
                        if (ok) nameBody(extruder.bodies.last(), args[0])
                        done(ok, "")
                    }
                }
                "shift" -> {
                    val b = sceneBody(args[0]) ?: return done(false, "no body")
                    step("Move ${b.name}")
                    transformBody(b, SsMove.translation(DoubleArray(3) { args[1 + it].toDouble() }), null) { nb -> if (nb != null) replaceBody(b, nb) }
                    done(true, "")
                }
                "bool" -> {  // union | subtract | intersect, A, B, [keep]: the result is A; B goes unless keep
                    val a = sceneBody(args[1]) ?: return done(false, "no body ${args[1]}")
                    val b = sceneBody(args[2]) ?: return done(false, "no body ${args[2]}")
                    val op = UbRules.NAMES.indexOfFirst { it.equals(args[0], true) }
                    startUB(op, a)
                    val u = ub ?: return done(false, "not started")
                    u.tap(b.id)
                    u.keep = args.getOrNull(3) == "keep"
                    redraw()
                    glView.postDelayed({
                        ubDone(u)
                        testWaitIdle {
                            val ok = ub == null
                            ub = null
                            if (ok && u.keep && op != UbRules.SUBTRACT) {  // the result is a new body: it takes A's place
                                val made = extruder.bodies.last()
                                extruder.bodies.firstOrNull { it.id == a.id }?.let { selBody = it; deleteSelected() }
                                nameBody(made, args[1])
                            }
                            done(ok, toastText ?: "")
                        }
                    }, 250)
                }
                "name" -> { val b = sceneBody(args[0]) ?: return done(false, "no body"); nameBody(b, args[1]); done(true, "") }
                "paint2" -> { val b = sceneBody(args[1]) ?: return done(false, "no body"); setMaterial(b, args[0].toInt()); done(true, "") }
                "expect" -> {  // body, volume, [percent allowed]: how far the body is from the drawing's own
                    val b = sceneBody(args[0]) ?: return done(false, "no body")
                    val v = abs(SsNative.volume(b.mesh)); val w = args[1].toDouble()
                    done(abs(v / w - 1) * 100 < (args.getOrNull(2)?.toDouble() ?: 3.0), "%.2f %% off".format(java.util.Locale.US, (v / w - 1) * 100))
                }
                "save" -> { val f = java.io.File(filesDir, args[0]); saveTo(Uri.fromFile(f)); testWaitIdle { done(f.length() > 0, "${f.length()} bytes") } }
                "studio" -> { studioOn = args[0] == "1"; redraw(); done(true, args[0]) }
                "lens" -> { setLens(args[0].toDouble()); done(true, args[0]) }
                "paint" -> { val b = sceneBody(args.getOrNull(1)) ?: return done(false, "no body"); setMaterial(b, args[0].toInt()); done(true, b.name) }
                "cam" -> {  // eye x y z, looked-at x y z, [vertical field of view]
                    val v = args.map { it.toDouble() }
                    val d = DoubleArray(3) { v[it] - v[3 + it] }
                    val l = Mover.len(d)
                    val was = cam.copyOf()
                    for (k in 0..2) cam[k] = v[3 + k]
                    cam[SsView.DIST] = l; cam[4] = kotlin.math.atan2(d[1], d[0]); cam[5] = kotlin.math.asin(d[2] / l)
                    v.getOrNull(6)?.let { cam[6] = it }
                    for (k in 9..12) cam[k] = 0.0
                    cam[SsView.ORTHO] = 0.0
                    if (playing) {  // the view glides there
                        val to = cam.copyOf()
                        was.copyInto(cam); cam[6] = to[6]
                        animateCam(was, to)
                        glView.postDelayed({ anim?.cancel(); to.copyInto(cam); redraw(); done(true, "") }, 480)
                    } else { redraw(); done(true, "") }
                }
                "stroke" -> {  // ms, then x y z per point
                    val ms = args[0].toLong()
                    val w = args.drop(1).map { it.toDouble() }.chunked(3) { it.toDoubleArray() }
                    val dn = resources.displayMetrics.density
                    val s = w.map { SsView.project(cam, it) ?: return done(false, "behind the camera") }
                    val p = SceneRules.resample(s, max(2, (ms / 16).toInt()))
                    val t = SystemClock.uptimeMillis()
                    fun send(i: Int, action: Int) {
                        if (playing) hand.draw(p[i][0], p[i][1], action != MotionEvent.ACTION_UP) else testDot = p[i]
                        val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, (p[i][0] * dn).toFloat(), (p[i][1] * dn).toFloat(), 0)
                        try { gestures.onTouch(glView, e) } finally { e.recycle() }
                        redraw()
                    }
                    fun go(i: Int) {
                        send(i, if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE)
                        if (i + 1 < p.size) glView.postDelayed({ go(i + 1) }, 16)
                        else glView.postDelayed({ send(i, MotionEvent.ACTION_UP); testDot = null; redraw(); done(true, "${p.size} points") }, 60)
                    }
                    go(0)
                }
                // M9 features (emulator plan m9mid / m9): each runs what its buttons run
                "arc" -> {  // Top plane: Line Type Arc, three taps (a half circle r 20 at y 300)
                    pickPlane(SsView.TOP); setTool(SketchTools.LINE); tools.startArc()
                    val before = tools.segments().size
                    step("Arc")
                    for (q in listOf(doubleArrayOf(-20.0, 300.0), doubleArrayOf(20.0, 300.0), doubleArrayOf(0.0, 320.0))) tools.arcTap(q)
                    tools.endModes(); redraw()
                    done(tools.segments().size - before == 36, "${tools.segments().size - before} arc pieces")
                }
                "trim" -> {  // a cross of two lines, the right arm of the first trimmed away
                    step("Line")
                    SsSketch.addLine(tools.sketch, -60.0, 260.0, -20.0, 260.0, 0); SsSketch.addLine(tools.sketch, -40.0, 240.0, -40.0, 280.0, 0)
                    step("Trim")
                    val msg = tools.trimAt(doubleArrayOf(-25.0, 260.0), 1.0)
                    redraw()
                    done(msg == "Trimmed back to the crossing", msg ?: "no line")
                }
                "sweep", "loft" -> {  // a 10 mm square on Top at y 400 swept 30 up and 20 along X (Round 4), or lofted to a 20 mm square 30 up
                    fun sq(cx: Double, cy: Double, z: Double, a: Double) = doubleArrayOf(cx - a / 2, cy - a / 2, z, cx + a / 2, cy - a / 2, z, cx + a / 2, cy + a / 2, z, cx - a / 2, cy + a / 2, z)
                    setTool(SketchTools.SELECT)
                    profs.add(sq(0.0, 400.0, 0.0, 10.0)); selProfs.clear(); selProfs.add(profs.size - 1)
                    if (cmd == "sweep") { paths.add(doubleArrayOf(0.0, 400.0, 0.0, 0.0, 400.0, 30.0, 20.0, 400.0, 30.0)); selPath = paths.size - 1 }
                    else { profs.add(sq(0.0, 400.0, 30.0, 20.0)); selProfs.add(profs.size - 1); selPath = -1 }
                    startSw(cmd == "loft")
                    sw?.let { if (cmd == "sweep") { it.rounded = true; it.round = 4.0; swBuild(it) } }
                    glView.postDelayed({ testWaitIdle { val n = extruder.bodies.size; sw?.let { swApply(it) }; done(extruder.bodies.size == n + 1, "${extruder.bodies.lastOrNull()?.name}") } }, 1500)
                }
                "pattern", "split" -> {
                    val b = extruder.bodies.lastOrNull { !it.hidden } ?: return done(false, "no body")
                    startXf(if (cmd == "pattern") XfRules.PATTERN else XfRules.SPLIT, b)
                    glView.postDelayed({ testWaitIdle { val n = extruder.bodies.size; xf?.let { xfApply(it) }; done(extruder.bodies.size > n, "${extruder.bodies.size - n} more bodies") } }, 1500)
                }
                "material" -> { val b = extruder.bodies.lastOrNull { !it.hidden } ?: return done(false, "no body"); setMaterial(b, 2); done(feats.lastOrNull()?.name == "Material", "Gold") }
                "edit-step" -> {  // History: the first editable step that is a Pattern gets 5 copies; else the last step is rebuilt as it is
                    val i = feats.indexOfFirst { (it.p as? FeatP.Xf)?.kind == XfRules.PATTERN }.takeIf { it >= 0 } ?: (feats.size - 1)
                    if (i < 0) return done(false, "no step")
                    openFeat(i)
                    val e = fe ?: return done(false, "not editable: ${lastToast}")
                    (e.p as? FeatP.Xf)?.let { e.p = it.copy(count = 5) }
                    val n = extruder.bodies.size
                    feRebuild(e)
                    testWaitIdle { done(lastToast.startsWith("Rebuilt") || lastToast == "Step updated", "${feats[i].name}: bodies $n -> ${extruder.bodies.size}") }
                }
                // M8 gaps 3 and 4
                "step-warn" -> { exportStepStart(); val w = stepWarn; done(w != null, if (w != null) "warning: ${w[0]} triangles, ${w[1]} bodies" else "no warning") }
                "step-warn-cancel" -> { val open = stepWarn != null; stepWarn = null; done(open, "warning closed with Cancel") }
                "cancel-next" -> {
                    testCancelMs = args[0].toLong()
                    testVolumes = extruder.bodies.joinToString(";") { "%.3f".format(java.util.Locale.US, abs(SsNative.volume(it.mesh))) }
                    done(true, "the next job is cancelled ${args[0]} ms after it starts")
                }
                "cancel-check" -> {
                    val now = extruder.bodies.joinToString(";") { "%.3f".format(java.util.Locale.US, abs(SsNative.volume(it.mesh))) }
                    val f = args.getOrNull(0)?.let { java.io.File(filesDir, it) }
                    val ok = lastToast == "Cancelled" && now == testVolumes && (f == null || !f.exists() || f.length() == 0L)
                    if (sh != null) shDrop()  // the session stays open after a Cancel (as for the user); the check closes it
                    if (fil != null) filClose()
                    redraw()
                    done(ok, "toast $lastToast; model ${if (now == testVolumes) "unchanged" else "CHANGED $testVolumes -> $now"}" +
                        (f?.let { "; ${it.name} ${if (it.exists()) "${it.length()} bytes" else "not written"}" } ?: ""))
                }
                "status" -> done(true, "")
                else -> done(false, "unknown command")
            }
        } catch (e: Throwable) { done(false, e.toString()) }
    }

    /** Runs [then] once no worker is busy (extrude, move / fillet / shell, file), checking every 200 ms. */
    private fun testWaitIdle(then: () -> Unit) {
        if (extruder.busy || moveBusy || fileBusy || faceWorking || extruder.session != null || (sh?.let { it.working } == true) || scene?.working == true || clay?.working == true || lat?.working == true || sw?.working == true || rv?.working == true) glView.postDelayed({ testWaitIdle(then) }, if (playing) 40 else 200)
        else glView.postDelayed(then, if (playing) 50 else 300)
    }

    override fun onDestroy() {
        aiClient?.stop()
        endMove()
        for (k in keptPool) SsSketch.free(k)
        history.clear()
        extruder.clear()
        tools.free()
        super.onDestroy()
    }

    private val sketching get() = tools.onSketch  // a drawing tool or Edit sketch: the grid lies on the plane

    private fun redraw() {
        syncSt()  // the face tool's session follows the selection (web gizmoTarget 'face')
        val p = plane
        // the grid lies on the sketch plane only while sketching
        val grid = if (sketching && p != null) p.basis else SsView.planeBasis(gridPick)  // owner 2026-11-17: the grid plane button
        val overlay = mutableListOf<EditorRenderer.Batch>()
        offset?.let { overlay.addAll(it.batches()) }
        lat?.let { overlay.addAll(latBatches(it)) }
        clay?.let { overlay.addAll(it.batches()) }
        if (profs.isNotEmpty() || paths.isNotEmpty()) overlay.addAll(swBatches())  // M9 items 9-10
        oe?.let { o -> oeBatch(o)?.let { overlay.add(it) } }  // M9 item 7
        if (pj != null || imps.isNotEmpty()) overlay.addAll(pjBatches())  // M9 item 18
        face?.let { overlay.add(faceOutline(it)) }
        val shownKept = kept.filter { !it.hidden }  // step 6.7: a sketch hidden in the Items list is not drawn (web syncKept)
        if (shownKept.isNotEmpty()) {  // web keptLines and keptPts
            val all = FloatArray(shownKept.sumOf { it.world.size })
            var at = 0
            for (k in shownKept) { k.world.copyInto(all, at); at += k.world.size }
            overlay.add(EditorRenderer.Batch(GLES30.GL_LINES, KEPT_LINE, all))
            overlay.add(EditorRenderer.Batch(GLES30.GL_POINTS, KEPT_POINT, all, size = 7f))
        }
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
        val moveFace = tools.tool == SketchTools.MOVE
        val hf = if (moveFace) moveSurf ?: -1 else selFace  // step 6.6: the face Move/Rotate moves
        if (showSel && sb != null && hf >= 0 && bodyDrag?.body !== sb) {
            // web: the selected face turns blue, and its parts hidden behind the body show through (x-ray); owner 6.6c:
            // the face Move/Rotate moves is a strong orange for as long as it is the target
            val t = sb.faceTris(hf)
            shaded.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, if (moveFace) MOVE_FACE else FACE_BLUE, t))
            overlay.add(0, EditorRenderer.Batch(GLES30.GL_TRIANGLES, if (moveFace) MOVE_FACE_XRAY else FACE_XRAY, positions(t),
                alpha = if (moveFace) 0.5f else 0.38f))
        }
        selEdge?.let { if (showSel) overlay.add(thick(chainSegs(it.body!!, it.index), SEL_EDGE)) }
        press?.let { overlay.addAll(pressBatches(it)) }
        // the Move/Rotate gizmo (step 6.3) and the body following it while it is dragged
        if (showSel) moveTarget()?.let { overlay.addAll(mover.batches(mover.live(it))) }
        val ms = mover.session
        val mh = ms?.target?.body
        var moving = if (ms != null && mh != null && ms.target.kind == Mover.BODY && (ms.drag || moveBusy) && !mover.identity(ms) &&
                         mh in extruder.bodies) mh else null
        var movingMatrix = if (moving != null) mover.matrix(ms!!).let { m -> FloatArray(16) { m[it].toFloat() } } else null
        var ghost = ms?.copy == true
        var ghostColor: Int? = null
        var ghostAlpha = 1f
        bodyDrag?.let { g ->  // web moveBodyDrag: the drawn body follows the finger
            moving = g.body
            movingMatrix = SsMove.translation(doubleArrayOf(g.dx, g.dy, 0.0)).let { m -> FloatArray(16) { m[it].toFloat() } }
            ghost = false
        }
        bend?.let { overlay.addAll(bendBatches(it)) }
        scene?.let { overlay.addAll(it.batches()) }
        testDot?.let { q ->
            val r = SsView.ray(cam, q[0], q[1])
            overlay.add(EditorRenderer.Batch(GLES30.GL_POINTS, 0xffffff, FloatArray(3) { (r[it] + r[3 + it] * cam[SsView.DIST]).toFloat() }, 0.55f, 26f))
        }
        fil?.let { overlay.addAll(filBatches(it)) }
        st?.let { overlay.addAll(stBatches(it)) }
        mir?.let { m ->
            val pl = m.plane
            if (pl != null && m.body in extruder.bodies) {
                overlay.addAll(mirPlaneBatches(m, pl))
                moving = m.body  // the mirrored body, see-through (owner)
                movingMatrix = SsMove.mirror(pl.copyOfRange(0, 3), pl.copyOfRange(3, 6)).let { x -> FloatArray(16) { x[it].toFloat() } }
                ghost = true
                ghostColor = m.body.color
                ghostAlpha = 0.35f
            }
            m.line?.let { overlay.add(thick(it, SEL_EDGE)) }
        }
        tr?.let { t ->
            overlay.addAll(trBatches(t))
            val a = t.start
            val e = t.end
            if (a != null && e != null && t.body in extruder.bodies) {  // web trDraw: the body where Done puts it, see-through
                moving = t.body
                movingMatrix = SsMove.translation(DoubleArray(3) { e[it] - a[it] }).let { m -> FloatArray(16) { m[it].toFloat() } }
                ghost = true
                ghostColor = EditorRenderer.SELECTED_TINT
                ghostAlpha = 0.25f
            }
        }
        updateStatus()
        val drawn =
            clay?.let { t -> extruder.shown.map { if (it === t.body) t.preview ?: it else it } }
                ?: scene?.let { t -> extruder.shown.map { if (it === t.body) t.preview ?: it else it } }
                ?: bend?.let { bd -> extruder.shown.map { if (it === bd.body) bd.preview ?: it else it } }
                ?: lat?.let { l -> extruder.shown.map { if (it === l.body) l.preview ?: it else it } }
                ?: fil?.let { f -> extruder.shown.map { if (it === f.body) f.preview ?: f.tinted else it } }
                ?: st?.let { q -> q.preview?.let { pv -> extruder.shown.map { if (it === q.cur) pv else it } } }
                ?: sh?.let { q -> q.preview?.let { pv -> extruder.shown.map { if (it === q.body) pv else it } } }
                ?: of?.let { q -> q.preview?.let { pv -> extruder.shown.map { if (it === q.body) pv else it } } }
                ?: sc?.let { q -> q.preview?.let { pv -> if (q.copy) extruder.shown + pv else extruder.shown.map { if (it === q.body) pv else it } } }
                ?: impOp?.let { q -> q.preview?.let { pv -> extruder.shown.map { if (it.id == q.imp.bodyId) pv else it } } } ?: (ubTint(secShown(extruder.shown)) + (rv?.preview ?: emptyList()) + listOfNotNull(sw?.preview) + (xf?.preview ?: emptyList()))
        // the wires read the body's mesh: here, while a live preview still holds it (on the drawing thread it may be freed already)
        if (studioOn) drawn.forEach { it.wires }
        renderer.setState(EditorRenderer.State(cam.copyOf(), grid, sketching && p == null, overlay, ratio, drawn,
            preview, color, previewThrough = color == Extruder.CUT_RED,
            selected = if (showSel && selFace < 0 && bend == null && fil == null && scene == null && clay == null && lat == null) sb else null, shaded = shaded,
            moving = moving, movingMatrix = movingMatrix, ghost = ghost, ghostColor = ghostColor, ghostAlpha = ghostAlpha,
            refImage = refImg?.takeIf { !it.hidden }?.let { ri -> EditorRenderer.RefImage(ri.bitmap, imgCorners(ri), ri.opacity.toFloat(), sketching) },
            studio = studioOn, underlays = views))
        glView.requestRender()
        version++
        autosaveCheck()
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
        if (aiChat.running) { toast("The AI agents are working · wait, or long-press an agent to cancel it"); return }
        if (moveBusy || faceWorking) { toast("Still working · wait a moment"); return }
        endMove()
        tr = null
        mir = null
        moveCircle = null
        if (extruder.session != null) extruder.end()
        anim?.cancel()
        closeBend()
        closeScene()
        clay?.let { if (back && it.undo()) { toast("Undo · Clay"); return }; closeClay() }  // the session's own steps first
        latDrop()
        val name = if (back) history.undo() else history.redo()
        autosaveForce = true  // step 7.3: web restore() saves after every Undo / Redo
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
        var tilt = 0.0  // degrees, about u, then turn about the leaning v
        var turn = 0.0
        fun plane() = SketchPlane.tilted(base, d, tilt, turn)
        fun batches(): List<EditorRenderer.Batch> {
            val p = plane()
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
        if (moveBusy || faceWorking) { toast("Still working · wait a moment"); return }
        filClose()
        shDrop()  // web setTool: shellCancel
        rvDrop()
        pg = null
        latDrop()
        closeClay()
        if (vwOpen) closeViews()
        tools.endModes()  // M9: a tool change ends Arc / Trim (web setTool: endModes)
        swDrop()
        xfDrop()
        ofDrop()
        scDrop()
        matFor = null
        if (t != tools.tool) oe = null
        if (extruder.session != null && t != tools.tool) finishExtrude()
        tr = null  // web: a tool change ends Translate
        mir = null
        if (t != tools.tool && tools.tool == SketchTools.MOVE) {  // web: leaving Move/Rotate drops the session and the gizmo
            endMove()
            mover.gizmo = null
            moveCircle = null
            moveSurf = null
        }
        // web setTool (step 6.5): a moved sketch stays where it went when Move/Rotate is left, or a drawing tool starts,
        // as a kept sketch; the next sketch starts on Top / Front / Side
        val leaving = t != tools.tool && tools.tool == SketchTools.MOVE
        val drawing = t == SketchTools.LINE || t == SketchTools.POLYLINE || t == SketchTools.RECT || t == SketchTools.CIRCLE
        if (plane?.moved == true && (leaving || drawing)) {  // not a step of its own (web)
            archiveSketch()
            tools.setFace(null, doubleArrayOf(0.0, 0.0))
            plane = null
            offset = null
        }
        // owner, 6.6c: a face selected in Select stays the target when Move/Rotate is picked (a hole wall too); nothing
        // or the whole body selected: the whole body, as before
        if (t == SketchTools.MOVE && tools.tool != SketchTools.MOVE) {
            val sb = selBody
            moveSurf = if (sb != null && selFace >= 0 && sb in extruder.bodies) selFace else null
        }
        tools.tool = t
        // owner 2026-11-17: a grid plane picked with the grid button is where a drawing tool starts when no plane is set
        if (drawing && plane == null && gridChosen) pickPlane(gridPick)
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
            toast(if (s.didCut) "Done · the sketch was pushed through the body and cut it" else "Done · the new body is kept")  // web endSession toasts
        }
        redraw()
    }

    /** Extrude / Extrude all (web: the Extrude chip with the height and Direction): no arrow, straight to the result. */
    private fun extrudeNow(indices: List<Int>) {
        val p = plane ?: return
        if (extruder.busy || indices.isEmpty()) return
        val s = extruder.target(tools, indices, p) ?: return
        // owner 2026-12-01 bug 1 (d): a body over 10 m is said before it is made
        if (abs(extruder.height) > 10000.0) toast("Very large: ${"%.1f".format(java.util.Locale.US, abs(extruder.height) / 1000)} m tall · Undo takes it back")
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
        if (extruder.busy || moveBusy) return
        endMove()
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
        val segs = tools.segments()
        if (segs.isNotEmpty() && keepSketch) kept = kept + keptOf(p)  // M9 item 23: off = the web's old behaviour (cleared)
        tools.clearAll()
    }

    /** The active sketch as a kept record on [p] (web: archiveSketch's entry). */
    private fun keptOf(p: SketchPlane): KeptSketch = keptFrom(p, SsSketch.clone(tools.sketch))

    /** Sketch copy [copy] (owned by the Editor from now on) kept on [p]. */
    private fun keptFrom(p: SketchPlane, copy: Long): KeptSketch {
        val w = toWorld(p)
        val add = ArrayList<Float>()
        for (l in SketchTools.segmentsOf(copy)) {
            add.addAll(w(l[0], l[1]).toList())
            add.addAll(w(l[2], l[3]).toList())
        }
        keptPool.add(copy)
        return KeptSketch(p, copy, add.toFloatArray())
    }

    /** web activateKept: kept sketch [i] becomes the active one again (one step "Select sketch"); the active one, if it
     *  has lines, is kept in its place. */
    private fun activateKept(i: Int) {
        val k = kept.getOrNull(i) ?: return
        if (extruder.session != null) finishExtrude()
        if (bodyBusy()) return
        endMove()
        step("Select sketch")
        val p = plane
        val cur = if (p != null && tools.segments().isNotEmpty()) listOf(keptOf(p)) else emptyList()
        kept = kept.filterIndexed { j, _ -> j != i } + cur
        plane = k.plane
        tools.restore(k.sketch, null)  // its face edges and the origin come back with the sketch
        clearSelection()
        toast("Sketch selected · tap inside a shape, or Sketch to edit it")
        redraw()
    }

    /** web keptAt: the kept sketch with a line within 14 dp of (x, y), or -1. */
    private fun keptAt(x: Double, y: Double): Int {
        var best = -1
        var bd = 14.0
        for ((i, k) in kept.withIndex()) {
            if (k.hidden) continue  // step 6.7 (web keptAt)
            val w = k.world
            for (j in 0 until w.size / 6) {
                val a = SsView.project(cam, DoubleArray(3) { w[j * 6 + it].toDouble() }) ?: continue
                val b = SsView.project(cam, DoubleArray(3) { w[j * 6 + 3 + it].toDouble() }) ?: continue
                val dx = b[0] - a[0]
                val dy = b[1] - a[1]
                val l2 = (dx * dx + dy * dy).takeIf { it > 0 } ?: 1.0
                val t = (((x - a[0]) * dx + (y - a[1]) * dy) / l2).coerceIn(0.0, 1.0)
                val d = hypot(a[0] + dx * t - x, a[1] + dy * t - y)
                if (d < bd) { bd = d; best = i }
            }
        }
        return best
    }

    /** web keptRegionAt: the kept sketch whose closed shape is under (x, y): its index, the plane point, the distance. */
    private fun keptRegionAt(x: Double, y: Double): Triple<Int, DoubleArray, Double>? {
        val ray = SsView.ray(cam, x, y)
        var best: Triple<Int, DoubleArray, Double>? = null
        for ((i, k) in kept.withIndex()) {
            if (k.hidden) continue  // step 6.7 (web keptRegionAt)
            val h = SsView.planeRayHit(k.plane.basis, ray) ?: continue
            val r = SsSketch.regions(k.sketch)
            val inside = r != 0L && SsSketch.regionAt(r, h[0], h[1]) >= 0
            if (r != 0L) SsSketch.regionsFree(r)
            if (inside && (best == null || h[2] < best.third)) best = Triple(i, doubleArrayOf(h[0], h[1]), h[2])
        }
        return best
    }

    /** Distance along the ray to the active sketch's plane (if it has lines) or the nearest kept plane (web bodyFirst). */
    private fun sketchPlaneDist(x: Double, y: Double): Double {
        val ray = SsView.ray(cam, x, y)
        var d = Double.MAX_VALUE
        plane?.let { p -> if (tools.segments().isNotEmpty()) SsView.planeRayHit(p.basis, ray)?.let { d = min(d, it[2]) } }
        for (k in kept) if (!k.hidden) SsView.planeRayHit(k.plane.basis, ray)?.let { d = min(d, it[2]) }
        return d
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
        setSketchPlane(o.plane(), "Sketching on the offset plane")
    }

    /** The body face under the screen point (x, y) dp: the body and its triangle, or null (web: pick, C.rayMesh). */
    private fun faceAt(x: Double, y: Double): Pair<Extruder.Body, Int>? {
        val ray = SsView.ray(cam, x, y)
        // step 6.7: hidden bodies are never picked (web pick)
        val hits = HashMap<Extruder.Body, DoubleArray>()
        val b = ItemsRules.nearest(extruder.bodies, { it.hidden }) { c -> com.solidsketchapp.app.sky.SkyPick.hit(c, ray) { m, r -> SsSketch.rayHit(m, r) }?.also { hits[c] = it }?.get(1) }  // M10 K2
        return b?.let { it to hits[it]!![0].toInt() }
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
        // step 6.7: hidden bodies are never picked (web pick)
        val hits = HashMap<Extruder.Body, DoubleArray>()
        val b = ItemsRules.nearest(extruder.bodies, { it.hidden }) { c -> com.solidsketchapp.app.sky.SkyPick.hit(c, ray) { m, r -> SsFaces.pick(m, r) }?.also { hits[c] = it }?.get(1) }  // M10 K2: Sky bodies picked as shown
        return b?.let { c -> hits[c]!!.let { Hit(c, it[0].toInt(), it[1]) } }
    }

    /** web edgeAt: the edge nearest to (x, y) on screen within [tol] dp, of [only] or of every body; an edge behind the
     *  surface [hit] (the nearest under the point) does not count. */
    private fun edgeAt(x: Double, y: Double, tol: Double, only: Extruder.Body?, hit: Hit?): Pick? {
        var best: Pick? = null
        for (b in only?.let { listOf(it) } ?: extruder.shown) {  // step 6.7: nor their edges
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
        if (offset != null || extruder.session != null || tools.drawing != null || tr != null || mir != null) return null
        if (sketching) {
            if (plane == null) return null
            centreAt(x, y)?.let { return it }
            lineAt(x, y)?.let { return it }
            return regionAt(x, y, null)?.let { Pick(PICK_REGION, null, it.first) }
        }
        val select = tools.tool == SketchTools.SELECT
        if (!select && tools.tool != SketchTools.MOVE) return null
        val h = pickAt(x, y)
        if (select && kept.isNotEmpty()) {  // step 6.5 (web hoverTargetAt): a kept sketch lights up as a whole
            val ki = keptAt(x, y)
            if (ki >= 0) return Pick(PICK_KEPT, null, ki)
            val inActive = plane != null && (regionAt(x, y, null) != null || lineAt(x, y) != null)
            val kr = if (inActive) null else keptRegionAt(x, y)
            if (kr != null && (h == null || kr.third < h.dist)) return Pick(PICK_KEPT, null, kr.first)
        }
        if (select && plane != null) lineAt(x, y)?.let { return it }
        if (select) regionAt(x, y, h)?.let { return Pick(PICK_REGION, null, it.first) }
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
        pj?.let { pjTap(it, x, y); return }  // M9 item 18: items and the face
        if (xi == null || impOp == null) liveImps().firstOrNull { im -> pickAt(x, y)?.let { h -> h.body.id == im.bodyId && impInside(im, h, x, y) } == true }?.let { xi = it; impOp = null; clearSelection(); redraw(); return }
        of?.let { if (ofTap(it, x, y)) return }  // M9 item 11: faces join or leave the offset
        if (swPick(x, y)) return  // M9: a profile or path
        val hit = pickAt(x, y)
        // step 6.5 (web): a kept sketch's line, or a tap inside one of its shapes (in front of the bodies, not on the
        // active sketch), opens that sketch again; the shape is then selected
        val bodyFirst = hit != null && hit.dist < sketchPlaneDist(x, y) - 1e-3
        if (!bodyFirst && kept.isNotEmpty() && !(plane != null && lineAt(x, y) != null)) {
            val ki = keptAt(x, y)
            if (ki >= 0) { activateKept(ki); return }
            val kr = if (regionAt(x, y, null) == null) keptRegionAt(x, y) else null
            if (kr != null && (hit == null || kr.third < hit.dist)) {
                activateKept(kr.first)
                tools.selectTap(kr.second)
                redraw()
                return
            }
        }
        regionAt(x, y, hit)?.let { (_, uv) ->
            clearSelection()
            tools.selectTap(uv)
            redraw()
            return
        }
        tools.clearRegion()
        val e = tapEdge(x, y, hit)
        if (e != null && e.body != null) { filStart(e.body, listOf(e.index)); return }  // web: an edge selects and Fillet is active at once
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
        swDeselect()  // the first of the two taps may have picked a profile that floats before the body: its panel would hide the body's
        selEdge = null
        selBody = b
        selFace = -1
        face = null
        toast("Whole body selected")
        redraw()
    }

    private fun clearSelection() {
        stDrop()
        ub = null
        selBody = null
        moveSurf = null
        selFace = -1
        selEdge = null
        face = null
    }

    /** Face [f] of [b] as a sketch plane, or null if it is not flat. */
    private fun facePlane(b: Extruder.Body, f: Int): SketchPlane? {
        val tri = b.faces.indexOfFirst { it == f }
        return if (tri < 0 || SsFaces.faceInfo(b.mesh, f)?.get(7) != 1.0) null else SketchPlane.face(b, tri)
    }

    /** A tap with Move/Rotate (web: onTap, the move branch): a body is selected as a whole; a tap on empty space clears
     *  the selection and goes back to Select; picking a body leaves the sketch (it stays on screen). A tap on the
     *  selected body again picks one face in the web build (its moves come in step 6.6). */
    private fun moveTap(x: Double, y: Double) {
        endMove()
        moveCircle = null
        // step 6.5 (web): a circle of the sketch, or of a kept sketch (that sketch is opened again), is picked first
        val p0 = plane
        var cid = if (p0 != null) circleAt(tools.sketch, p0, x, y) else null
        if (cid == null) for ((i, k) in kept.withIndex()) {
            if (k.hidden) continue  // step 6.7: a hidden sketch cannot be tapped
            val c = circleAt(k.sketch, k.plane, x, y) ?: continue
            activateKept(i)
            cid = c
            break
        }
        if (cid != null && plane != null) {
            moveCircle = cid
            tools.clearRegion()
            clearSelection()
            toast("Circle selected — the gizmo moves it")
            redraw()
            return
        }
        val hit = pickAt(x, y)
        if (plane != null) {
            step("Close sketch")
            archiveSketch()
            tools.setFace(null, doubleArrayOf(0.0, 0.0))
            plane = null
            offset = null
            if (hit == null) toast("Out of the sketch · tap a shape to extrude or revolve it")
        }
        if (hit == null) {
            clearSelection()
            setTool(SketchTools.SELECT)
            return
        }
        if (hit.body !== selBody) {
            tools.clearRegion()
            clearSelection()
            selBody = hit.body
        } else {  // web (E3): the selected body tapped again picks one face; the same face again, the whole body
            moveSurf = if (moveSurf == hit.face) null else hit.face
            toast(if (moveSurf == null) "Whole body selected" else "Face selected — the gizmo now moves just this face")
        }
        redraw()
    }

    /**
     * What the Move/Rotate gizmo stands on (web: moveTargetBase): the picked sketch circle (it slides across its plane),
     * the selected body, or (nothing selected) the active sketch when it has lines and is not on a body face (its
     * plane's axes: arrows slide it along the plane or lift it, arcs turn or tilt it; centred on the selected shape,
     * else on everything drawn, web sketchCentreWorld). Step 6.5.
     */
    private fun moveTarget(): Mover.Target? {
        if (tools.tool != SketchTools.MOVE) return null
        val p = plane
        val b = p?.basis
        moveCircle?.let { id ->
            val c = if (p != null) SsSketch.circle(tools.sketch, id) else null
            if (c == null || b == null) moveCircle = null
            else return Mover.Target(null, p.toWorld(c[0], c[1]), planeAxes(b), max(0.05, c[2]), max(0.1, 2 * c[2]),
                                     false, Mover.CIRCLE, id)
        }
        selBody?.let { sb ->
            moveSurf?.let { f -> faceTarget(sb, f)?.let { return it } ?: run { moveSurf = null } }
            return mover.target(sb)
        }
        if (p == null || b == null || p.onFace) return null
        val segs = tools.segments()
        if (segs.isEmpty()) return null
        val ri = tools.selectedRegion()
        val pts = tools.regions().getOrNull(ri)?.loops?.firstOrNull()
            ?: DoubleArray(segs.size * 4) { segs[it / 4][it % 4] }
        var u0 = Double.MAX_VALUE; var v0 = Double.MAX_VALUE; var u1 = -Double.MAX_VALUE; var v1 = -Double.MAX_VALUE
        for (i in 0 until pts.size / 2) {
            u0 = min(u0, pts[2 * i]); u1 = max(u1, pts[2 * i])
            v0 = min(v0, pts[2 * i + 1]); v1 = max(v1, pts[2 * i + 1])
        }
        val c = p.toWorld((u0 + u1) / 2, (v0 + v1) / 2)
        var r = 0.0
        for (l in segs) for (e in 0..1) {
            val w = p.toWorld(l[2 * e], l[2 * e + 1])
            r = max(r, hypot(hypot(w[0] - c[0], w[1] - c[1]), w[2] - c[2]))
        }
        mover.gizmo = null  // a relocated gizmo belongs to a body (web: withGizmo, another key)
        return Mover.Target(null, c, planeAxes(b), max(0.05, r), max(0.1, 2 * r), false, Mover.SKETCH)
    }

    /**
     * Owner, 6.5b (the native form of the web build's liftCircleToProfile): the circle becomes the active sketch on its
     * own (an exact circle, same centre and radius on the same plane; the rest of the sketch stays on that plane as a
     * kept sketch), and the move then carries that sketch's plane like a sketch move. Afterwards it is a sketch of its
     * own on its new plane: kept when Move/Rotate is left, tapped to open it again (centre and quadrant snaps), extruded.
     * Part of the move's undo step. The target of the move, or null.
     */
    private fun liftCircle(t: Mover.Target): Mover.Target? {
        val p = plane ?: return null
        val c = SsSketch.circle(tools.sketch, t.circle) ?: return null
        val alone = SsSketch.lines(tools.sketch).isEmpty() && SsSketch.circles(tools.sketch).size == 5
        if (!alone) {
            val rest = SsSketch.clone(tools.sketch)
            SsSketch.removeCircle(rest, t.circle)
            kept = kept + keptFrom(p, rest)
            tools.clearAll()
            moveCircle = SsSketch.addCircle(tools.sketch, c[0], c[1], c[2], SsSketch.newShape(tools.sketch))
        }
        tools.clearRegion()
        tools.setFace(null, p.originUv())  // off a face: its edges no longer belong to this sketch
        return Mover.Target(null, t.center, t.axes, t.radius, t.diag, false, Mover.SKETCH)
    }

    /**
     * One face of [b] as the gizmo's target (web: moveTargetBase, the face branch): a flat face has its own axes (two
     * along it, its normal) and the gizmo on its centre (a round flat face: on its circle's centre); a round hole has
     * arrows across and along its axis, its rings tilt it; any other curved face the world axes. Step 6.6.
     */
    private fun faceTarget(b: Extruder.Body, f: Int): Mover.Target? {
        val info = SsFaces.faceInfo(b.mesh, f) ?: return null
        val bb = b.bounds
        val diag = hypot(hypot(bb[3] - bb[0], bb[4] - bb[1]), bb[5] - bb[2]).takeIf { it > 0 } ?: 1.0
        val c = doubleArrayOf(info[1], info[2], info[3])
        val n = doubleArrayOf(info[4], info[5], info[6])
        val ft = b.faceTris(f)
        var r = 0.0
        for (i in 0 until ft.size / 6) r = max(r, hypot(hypot(ft[i * 6] - c[0], ft[i * 6 + 1] - c[1]), ft[i * 6 + 2] - c[2]))
        if (info[7] != 1.0) {
            val cy = SsFaces.faceCylinder(b.mesh, f)
            if (cy != null && cy[7] == 1.0) {
                val d = doubleArrayOf(cy[4], cy[5], cy[6])
                val p1 = Mover.norm(if (abs(d[2]) < 0.9) doubleArrayOf(-d[1], d[0], 0.0) else doubleArrayOf(0.0, -d[2], d[1]))
                val p2 = Mover.norm(Mover.cross(d, p1))
                return mover.withGizmo(Mover.Target(b, doubleArrayOf(cy[1], cy[2], cy[3]), arrayOf(p1, p2, d), max(0.05, cy[0] * 1.2),
                                                    diag, false, Mover.FACE, face = f, planar = false))
            }
            val world = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))
            return mover.withGizmo(Mover.Target(b, c, world, max(0.05, r), diag, false, Mover.FACE, face = f, planar = false))
        }
        val u = Mover.norm(Mover.cross(if (abs(n[2]) < 0.9) doubleArrayOf(0.0, 0.0, 1.0) else doubleArrayOf(1.0, 0.0, 0.0), n))
        val v = Mover.cross(n, u)
        var gc = c
        var best = -1.0
        for (e in b.roundEdges) {  // a round flat face (a cylinder's top): the gizmo sits on its circle's centre
            val on = abs((e[0] - c[0]) * n[0] + (e[1] - c[1]) * n[1] + (e[2] - c[2]) * n[2]) <= 1e-5 * diag &&
                     abs(e[3] * n[0] + e[4] * n[1] + e[5] * n[2]) > 0.999
            if (on && e[6] >= 0.5 * r && e[6] > best) { best = e[6]; gc = e.copyOfRange(0, 3) }
        }
        return mover.withGizmo(Mover.Target(b, gc, arrayOf(u, v, n), max(0.05, r), diag, false, Mover.FACE, face = f))
    }

    private fun planeAxes(b: DoubleArray) = Array(3) { k -> b.copyOfRange(3 + 3 * k, 6 + 3 * k) }

    /**
     * A sketch or circle session made for its current value (web: applySketchMove, applyCircleMove): the sketch's plane
     * is carried by the move (its lines, in plane coordinates, go with it; "Moved sketch plane"); a circle slides to
     * where its centre went, across its plane. Nothing moved: back as before.
     */
    private fun applySketchMove(s: Mover.Session) {
        val src = s.planeBefore ?: return
        val t = s.target
        if (t.kind == Mover.CIRCLE) {
            val c0 = s.circleBefore ?: return
            val q = if (mover.identity(s) || s.mode == Mover.ROT) doubleArrayOf(c0[0], c0[1])
                    else src.toPlane(SsMove.apply(mover.matrix(s), t.center))
            SsSketch.setCircle(tools.sketch, t.circle, q[0], q[1], c0[2])
            return
        }
        if (t.kind != Mover.SKETCH) return
        val p = if (mover.identity(s)) src else SketchPlane.moved(src, mover.matrix(s))
        if (p === plane) return
        plane = p
        tools.setFace(null, p.originUv())  // where the world origin lies on the moved plane, if it does
    }

    /** A sketch circle under a Move/Rotate tap (web: the move tap's circle pick): its centre within 26 dp or the tap
     *  inside it, the smallest; [sk] the sketch and [p] its plane. Its id, or null. */
    private fun circleAt(sk: Long, p: SketchPlane, x: Double, y: Double): Int? {
        val cs = SsSketch.circles(sk)
        val q = SsView.planeRayHit(p.basis, SsView.ray(cam, x, y))
        var best: Int? = null
        var br = Double.MAX_VALUE
        for (i in 0 until cs.size / 5) {
            val cu = cs[i * 5 + 2]
            val cv = cs[i * 5 + 3]
            val r = cs[i * 5 + 4]
            val sp = SsView.project(cam, p.toWorld(cu, cv))
            val dc = if (sp != null) hypot(sp[0] - x, sp[1] - y) else Double.MAX_VALUE
            val inside = q != null && hypot(q[0] - cu, q[1] - cv) <= r
            if ((dc < 26 || inside) && r < br) { br = r; best = cs[i * 5].toInt() }
        }
        return best
    }

    /** web startMoveSession: one undo step ("Move Extrusion 1", "Rotate …", "(copy)"), from the bodies as they are. */
    private fun startMove(mode: Int, k: Int, pair: IntArray?): Mover.Session? {
        endMove()
        if (extruder.busy || moveBusy || faceWorking || extruder.session != null) return null
        var t = moveTarget() ?: return null
        val b = t.body
        val verb = if (mode == Mover.ROT) "Rotate" else "Move"
        step(when {
            t.kind == Mover.CIRCLE -> "$verb circle"
            b == null -> "$verb sketch"
            t.kind == Mover.FACE -> "$verb face of ${b.name}"
            else -> "$verb ${b.name}${if (mover.copy) " (copy)" else ""}"
        })
        // owner, 6.5b: lifting, turning or tilting a circle takes it off its sketch plane, onto a plane of its own
        if (t.kind == Mover.CIRCLE && (mode == Mover.ROT || mode == Mover.AXIS && k == 2 || pair?.contains(2) == true))
            t = liftCircle(t) ?: return null
        val before = if (b != null) extruder.bodies else emptyList()
        for (x in before) SsNative.retain(x.mesh)  // the session builds from them until it ends
        return Mover.Session(t, before, mode, k, pair, b != null && t.kind == Mover.BODY && mover.copy).also {
            it.planeBefore = plane
            if (t.kind == Mover.CIRCLE) it.circleBefore = SsSketch.circle(tools.sketch, t.circle)
            // owner 6.6g: a flat face turned about its own normal (the gizmo's third arc) is a twist, as 3ds Max
            if (t.kind == Mover.FACE && t.planar && mode == Mover.ROT && k == 2 && b != null)
                it.twist = SsMove.faceTwist(b.mesh, t.face) ?: doubleArrayOf(0.0, 0.0)
            mover.session = it
        }
    }

    /** web beginMoveDrag: a handle is dragged (the session starts on the first real movement). */
    private fun beginMoveDrag(h: Mover.Handle, x: Double, y: Double): Boolean {
        val s = startMove(h.mode, h.k, h.pair) ?: return false
        mover.begin(s, x, y)
        redraw()
        return true
    }

    /** Centres a moved body may click onto (web: centreTargets): round edges of the other bodies, sketch circles. */
    private fun moveCentres(s: Mover.Session): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        val t = s.target
        for (b in if (t.body != null) s.before else extruder.bodies) if (b !== t.body) out.addAll(b.circleCentres)
        // a moved sketch carries its own circles along (none of them); a moved circle: the others, never itself
        if (t.kind != Mover.SKETCH) (s.planeBefore ?: plane)?.let { p ->
            val cs = SsSketch.circles(tools.sketch)
            for (i in 0 until cs.size / 5)
                if (!(t.kind == Mover.CIRCLE && cs[i * 5].toInt() == t.circle)) out.add(p.toWorld(cs[i * 5 + 2], cs[i * 5 + 3]))
        }
        return out
    }

    /** web endMoveDrag: the move is made for the value reached; nothing moved, nothing kept. */
    private fun endMoveDrag() {
        mover.snapAt = null
        val s = mover.session ?: return
        s.drag = false
        if (s.target.kind == Mover.FACE) {
            if (s.invalid) backToValid(s)  // web endMoveDrag: the last valid value (or none), the gizmo back on the face
            faceMove(s, final = true)
            return
        }
        if (mover.identity(s)) { applySketchMove(s); endMove(); redraw(); return }
        applyMove(s)
    }

    /**
     * A face session made for its current value (web: applyMove for a face, live while dragging and again on release):
     * worked out on a worker from the body as it was before the session (ss_mesh_move_face); the drawn body is the last
     * valid result, and an invalid one says "Operation failed because the resulting body wouldn't be valid" (the last
     * valid result stays). Values that come while one is being worked out are taken up when it is done.
     */
    private fun faceMove(s: Mover.Session, final: Boolean = false) {
        val host = s.host
        if (mover.identity(s) && !faceWorking) {
            if (extruder.bodies.any { it.id == host.id && it !== host }) extruder.setBodies(s.before)
            selBody = host
            moveSurf = s.target.face
            if (final) endMove()
            redraw()
            return
        }
        if (faceWorking) { facePending = true; return }
        faceWorking = true
        val m = mover.matrix(s)
        val vals = doubleArrayOf(s.value, s.du, s.dv, s.raw)  // what this result is for (the finger may go on meanwhile)
        val mesh = SsNative.retain(host.mesh)  // the worker's own hold: the session may end meanwhile
        val f = s.target.face
        val twistDeg = if (s.twist != null) s.value else null  // owner 6.6g: a twist by the angle itself (no wrap at 360)
        val live = s.drag
        Thread {
            val r = if (twistDeg != null) SsMove.twistFace(mesh, f, twistDeg, live) else SsMove.moveFace(mesh, f, m, live)
            val body = if (r[0] != 0L) Extruder.Body(host.id, host.name, host.color, r[0]) else null
            SsNative.free(mesh)
            runOnUiThread { faceDone(s, body, r[1].toInt(), vals) }
        }.start()
    }

    /** web endMoveDrag: an invalid value is let go of; the session goes back to its last valid value, or to none. */
    private fun backToValid(s: Mover.Session) {
        val g = s.good
        s.value = g?.get(0) ?: 0.0
        s.du = g?.get(1) ?: 0.0
        s.dv = g?.get(2) ?: 0.0
        s.raw = g?.get(3) ?: 0.0
        s.invalid = false
    }

    private fun faceDone(s: Mover.Session, body: Extruder.Body?, nf: Int, vals: DoubleArray) {
        faceWorking = false
        val pending = facePending
        facePending = false
        if (mover.session !== s) body?.let { SsNative.free(it.mesh) }
        else if (body == null) {
            s.invalid = true
            val now = SystemClock.uptimeMillis()
            if (now - lastInvalidToast > 1600) {  // web warnInvalid
                lastInvalidToast = now
                toast("Operation failed because the resulting body wouldn't be valid")
            }
        } else {
            extruder.setBodies(s.before.map { if (it === s.host) body else it })
            SsNative.free(body.mesh)  // the bodies hold it now
            selBody = body
            // owner 6.6d: a face number from before the move points at another face of the new body; when the moved
            // face is not found again the target is the whole body (never a stale face: wrong radius, a tiny face)
            moveSurf = if (nf >= 0) nf else null
            // owner 6.6e: the selection follows the moved face too (the status line read the old face number on the new
            // body: "1 face · 22.05 mm²" with no radius after a hole lift)
            if (selFace >= 0) {
                selFace = nf
                face = if (nf >= 0) facePlane(body, nf) else null
            }
            s.invalid = false
            s.good = vals
            if (!s.drag && !pending) mover.carryGizmo(s, body.id, nf)  // web: the relocated gizmo goes with the face
        }
        if (pending && mover.session === s) faceMove(s, final = !s.drag)
        else if (mover.session === s && !s.drag && s.invalid) {  // let go on an invalid value: back to the last valid one
            backToValid(s)
            faceMove(s, final = true)
        }
        redraw()
    }

    /** web applyMove(finalize): the moved body (or the copy) built from the bodies before the session, on a worker;
     *  the drawn body keeps following the gizmo until it is ready. */
    private fun applyMove(s: Mover.Session) {
        if (s.target.body == null) { applySketchMove(s); redraw(); return }
        if (s.target.kind == Mover.FACE) { faceMove(s); return }
        if (mover.identity(s)) {
            extruder.setBodies(s.before)
            selBody = s.host
            redraw()
            return
        }
        val m = mover.matrix(s)
        moveBusy = true
        redraw()
        val host = s.host
        val like = s.copyBody
        Thread {
            val mesh = SsMove.transform(host.mesh, m)
            val body = when {
                mesh == 0L -> null
                s.copy -> extruder.copyBody(mesh, like)
                // M10 K7 (agent D): a Sky body's op axes and Extrude direction turn with it (MAPPING section 2)
                host.sky.isNotEmpty() || host.extrudeDir != null -> com.solidsketchapp.app.sky.SkyRigid.moved(host, mesh, m)
                else -> Extruder.Body(host.id, host.name, host.color, mesh).withClay(host.clay?.moved(m))
            }
            runOnUiThread { moveDone(s, body) }
        }.start()
    }

    private fun moveDone(s: Mover.Session, body: Extruder.Body?) {
        moveBusy = false
        if (mover.session !== s) {  // cannot happen while busy blocks the tools; kept safe
            body?.let { SsNative.free(it.mesh) }
            redraw()
            return
        }
        if (body == null) {  // web: the last valid result stays
            toast("Operation failed because the resulting body wouldn't be valid")
            val g = s.good
            s.value = g?.get(0) ?: 0.0
            s.du = g?.get(1) ?: 0.0
            s.dv = g?.get(2) ?: 0.0
            s.raw = g?.get(3) ?: 0.0
            redraw()
            return
        }
        extruder.setBodies(if (s.copy) s.before + body else s.before.map { if (it === s.host) body else it })
        SsNative.free(body.mesh)  // the bodies hold it now
        if (s.copy) s.copyBody = body
        selBody = body  // web: a copy is selected once it is made
        selFace = -1
        face = null
        mover.carryGizmo(s, body.id)
        s.good = doubleArrayOf(s.value, s.du, s.dv, s.raw)
        redraw()
    }

    /** web endMove: the session ends (its result is already the bodies); the label goes. */
    private fun endMove() {
        val s = mover.session ?: return
        mover.session = null
        mover.snapAt = null
        s.drag = false
        for (x in s.before) SsNative.free(x.mesh)
    }

    /** web typedMove: move [moveTyped] mm along, or turn it degrees about, the chosen axis. */
    private fun typedMove(mode: Int) {
        if (!(abs(moveTyped) > 0)) { toast("Enter a value first"); return }
        val s = startMove(mode, moveAxis, null) ?: return
        s.value = moveTyped
        s.raw = moveTyped
        applyMove(s)
    }

    /** The Move/Rotate hint (web: hint for the move tool, and xtGizmoUi while dragging). */
    private fun moveHint(b: Extruder.Body): String {
        val s = mover.session
        return when {
            moveBusy || faceWorking && s?.drag != true -> "Working…"
            s != null && s.drag -> {
                val a = mover.shown(s)  // owner 6.6g: a face move shows the value of the result on screen
                val v = if (s.mode == Mover.ROT) mover.twistText(s, a[0]) ?: "${Mover.num(a[0])}°" else SketchTools.fmtDim(if (s.mode == Mover.PLANE) hypot(a[1], a[2]) else abs(a[0]))
                "$v${if (s.copy) " · Copy" else ""} · lift your finger or pen to set it"
            }
            mover.relocating -> "Move gizmo · drag it (snaps to circle centres, corners, edge middles, face centres) · the body does not change"
            else -> "${b.name} · arrows move, arcs rotate, centre slides"
        }
    }

    /** [host] moved by [m] on a worker (web: man.translate, man.mirror): [make] makes a new body (a copy) from the mesh,
     *  else the moved body keeps its id, name and colour; [done] gets it on the UI thread, or null if it is not valid. */
    private fun transformBody(host: Extruder.Body, m: DoubleArray, make: ((Long) -> Extruder.Body)?, done: (Extruder.Body?) -> Unit) {
        moveBusy = true
        redraw()
        Thread {
            val mesh = SsMove.transform(host.mesh, m)
            val body = if (mesh == 0L) null else make?.invoke(mesh) ?: Extruder.Body(host.id, host.name, host.color, mesh).withClay(host.clay?.moved(m))
            runOnUiThread {
                moveBusy = false
                done(body)
                redraw()
            }
        }.start()
    }

    /** web addBody: [b] joins the bodies and is selected as a whole. */
    private fun addBody(b: Extruder.Body) {
        extruder.setBodies(extruder.bodies + b)
        SsNative.free(b.mesh)  // the bodies hold it now
        clearSelection()
        tools.clearRegion()
        selBody = b
    }

    /** web replaceBody: [old] becomes [b] (same id); the selected face stays (its numbers do not change with a move). */
    private fun replaceBody(old: Extruder.Body, b: Extruder.Body) {
        extruder.setBodies(extruder.bodies.map { if (it === old) b else it })
        SsNative.free(b.mesh)
        if (selBody === old) {
            selBody = b
            face = if (selFace >= 0) facePlane(b, selFace) else null
        }
    }

    private fun bodyBusy() = extruder.busy || moveBusy || extruder.session != null

    /** Mirror in the body panel (owner, 6.5): opens the Mirror panel, X chosen. */
    private fun startMirror(b: Extruder.Body) {
        if (bodyBusy()) return
        endMove()
        tr = null
        press = null
        mir = Mir(b).also { setMirKind(it, MIR_X) }
        redraw()
    }

    /** From the body towards the camera (which side of it faces the camera, which face of an edge). */
    private fun toward(b: Extruder.Body): DoubleArray {
        val eye = SsView.position(cam)
        val bb = b.bounds
        return Mover.norm(DoubleArray(3) { eye[it] - (bb[it] + bb[3 + it]) / 2 })
    }

    /** A Mirror chip (owner, 6.5): X / Y / Z = the plane through the origin across that axis; Face and Line wait for a
     *  tap; Next to it = the side of the body's box facing the camera most, again = the next side. */
    private fun setMirKind(m: Mir, k: Int) {
        val again = m.kind == k
        m.kind = k
        m.line = null
        m.offset = 0.0  // owner, 6.5b: a new choice starts on the plane itself
        when (k) {
            MIR_X, MIR_Y, MIR_Z -> {
                val n = DoubleArray(3) { if (it == k) 1.0 else 0.0 }
                m.base = doubleArrayOf(0.0, 0.0, 0.0) + n
                m.label = "${"XYZ"[k]} plane"
            }
            MIR_NEXT -> {
                m.side = if (again && m.plane != null) m.side + 1 else 0
                m.base = SsMove.planeSide(m.body.mesh, toward(m.body), m.side)
                m.label = "its side"
            }
            else -> {
                m.base = null
                toast(if (k == MIR_FACE) "Tap a flat face" else "Tap a sketch line or a body edge")
            }
        }
        redraw()
    }

    /** A tap while the Mirror panel is open: with Face, a flat face of any body; with Line, a sketch line or a body edge. */
    private fun mirTap(m: Mir, x: Double, y: Double) {
        when (m.kind) {
            MIR_FACE -> {
                val h = pickAt(x, y) ?: run { toast("Tap a flat face"); return }
                val info = SsFaces.faceInfo(h.body.mesh, h.face)
                if (info == null || info[7] != 1.0) { toast("That face is curved · pick a flat face"); return }
                m.base = info.copyOfRange(1, 7)
                m.offset = 0.0
                m.label = "face of ${h.body.name}"
            }
            MIR_LINE -> {
                val p = plane
                val sl = if (p != null) lineAt(x, y) else null
                if (sl != null && p != null) {
                    val l = sl.uv!!
                    val a = p.toWorld(l[0], l[1])
                    val b = p.toWorld(l[2], l[3])
                    m.base = SsMove.planeLine(a, b, p.normal) ?: run { toast("Tap a sketch line or a body edge"); return }
                    m.line = FloatArray(6) { (if (it < 3) a[it] else b[it - 3]).toFloat() }
                    m.label = "line"
                } else {
                    val h = pickAt(x, y)
                    val e = edgeAt(x, y, if (h != null) 8.0 else 15.0, null, h) ?: run { toast("Tap a sketch line or a body edge"); return }
                    val eb = e.body!!
                    m.base = SsMove.planeEdge(eb.mesh, e.index, toward(eb)) ?: run { toast("Tap a sketch line or a body edge"); return }
                    m.line = chainSegs(eb, e.index)
                    m.label = "line"
                }
            }
            else -> return
        }
        redraw()
    }

    /** The mirror plane as a see-through cyan square round the body (the Offset plane's look), owner 6.5. */
    private fun mirPlaneBatches(m: Mir, pl: DoubleArray): List<EditorRenderer.Batch> {
        val f = mirFrame(m.body, pl)
        val q = f.q
        fun at(su: Double, sv: Double) = (0..2).map { (q[it] + (f.u[it] * su + f.v[it] * sv) * f.h).toFloat() }
        val fill = listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0).flatMap { (a, e) -> at(a, e) }
        val edge = listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, 1.0 to 1.0, -1.0 to 1.0, -1.0 to 1.0, -1.0 to -1.0)
            .flatMap { (a, e) -> at(a, e) }
        val out = mutableListOf(EditorRenderer.Batch(GLES30.GL_TRIANGLES, OFFSET_COLOR, fill.toFloatArray(), alpha = 0.25f),
            EditorRenderer.Batch(GLES30.GL_LINES, OFFSET_COLOR, edge.toFloatArray(), alpha = 0.9f))
        // owner, 6.5b: the arrow that moves the plane along its normal
        if (m.movable) out.add(mover.arrow(q, f.n, MIR_ARROW, if (mirGrab?.active == true) 1f else 0.96f))
        return out
    }

    /** The mirror plane's square: centred where the body's centre meets the plane, [h] its half size (0.7 x the body's
     *  diagonal), u and v along it, n its normal. */
    private class MirFrame(val q: DoubleArray, val u: DoubleArray, val v: DoubleArray, val n: DoubleArray, val h: Double)

    private fun mirFrame(b: Extruder.Body, pl: DoubleArray): MirFrame {
        val bb = b.bounds
        val c = DoubleArray(3) { (bb[it] + bb[3 + it]) / 2 }
        val n = pl.copyOfRange(3, 6)
        val d = (0..2).sumOf { (c[it] - pl[it]) * n[it] }
        val q = DoubleArray(3) { c[it] - n[it] * d }
        val u = Mover.norm(Mover.cross(n, if (abs(n[2]) < 0.9) doubleArrayOf(0.0, 0.0, 1.0) else doubleArrayOf(1.0, 0.0, 0.0)))
        val v = Mover.cross(n, u)
        return MirFrame(q, u, v, n, 0.7 * max(1.0, hypot(hypot(bb[3] - bb[0], bb[4] - bb[1]), bb[5] - bb[2])))
    }

    /** A finger on the mirror plane's arrow (24 dp) or on the plane's square (owner, 6.5b): the grab, or null. */
    private fun mirHit(m: Mir, x: Double, y: Double): MirGrab? {
        if (!m.movable) return null
        val pl = m.plane ?: return null
        val f = mirFrame(m.body, pl)
        val ray = SsView.ray(cam, x, y)
        val p0 = mover.along(ray, f.q, f.n)
        val wpp = SsView.worldPerPx(cam, f.q)
        val a = SsView.project(cam, f.q)
        val b = SsView.project(cam, DoubleArray(3) { f.q[it] + f.n[it] * (Mover.L + 14) * wpp })
        if (a != null && b != null) {
            val dx = b[0] - a[0]
            val dy = b[1] - a[1]
            val l2 = (dx * dx + dy * dy).takeIf { it > 0 } ?: 1.0
            val t = (((x - a[0]) * dx + (y - a[1]) * dy) / l2).coerceIn(0.0, 1.0)
            if (hypot(a[0] + dx * t - x, a[1] + dy * t - y) < 24) return MirGrab(f.q, f.n, m.offset, p0, true)
        }
        val h = SsView.planeRayHit(doubleArrayOf(*f.q, *f.u, *f.v, *f.n), ray) ?: return null
        return if (abs(h[0]) <= f.h && abs(h[1]) <= f.h) MirGrab(f.q, f.n, m.offset, p0, false) else null
    }

    /** "+12.5 mm" (owner, 6.5b), "0 mm" on the plane itself. */
    private fun signedMm(v: Double): String = (if (v > 0) "+" else if (v < 0) "-" else "") + SketchTools.fmtDim(abs(v))

    /** What a Mirror goes across, for its toast and hint: "the X plane at +12.5 mm", "its side". */
    private fun mirWhat(m: Mir): String =
        (if (m.label == "its side") m.label else "the ${m.label}") + if (m.movable && abs(m.offset) > 1e-9) " at ${signedMm(m.offset)}" else ""

    /** Done in the Mirror panel: one undo step "Mirror <body>"; Keep original on: a new body "Mirror N" (selected), off:
     *  the body is replaced by its mirror image (same name); then the view shows both. */
    private fun mirDone() {
        val m = mir ?: return
        val pl = m.plane ?: run { toast(if (m.kind == MIR_FACE) "Tap a flat face" else "Tap a sketch line or a body edge"); return }
        val b = m.body
        if (b !in extruder.bodies) { mir = null; redraw(); return }
        if (bodyBusy()) return
        step("Mirror ${b.name}")
        mir = null
        val keep = m.keep
        val what = mirWhat(m)
        transformBody(b, SsMove.mirror(pl.copyOfRange(0, 3), pl.copyOfRange(3, 6)),
            if (keep) { x -> extruder.namedBody(x, "Mirror") } else null) { nb ->
            if (nb == null) { toast("Operation failed because the resulting body wouldn't be valid"); return@transformBody }
            val before = b.bounds
            if (keep) addBody(nb) else replaceBody(b, nb)
            toast("Mirrored across $what")
            val after = nb.bounds
            zoomToBox(DoubleArray(6) { if (it < 3) min(before[it], after[it]) else max(before[it], after[it]) })
        }
    }

    /** web zoomTo for a box: the view centres on it, 1.8 times its diagonal away (both bodies after a Mirror). */
    private fun zoomToBox(bb: DoubleArray) {
        anim?.cancel()
        for (k in 0..2) cam[k] = (bb[k] + bb[3 + k]) / 2
        cam[SsView.DIST] = max(0.01, hypot(hypot(bb[3] - bb[0], bb[4] - bb[1]), bb[5] - bb[2]) * 1.8)
        redraw()
    }

    /** The Mirror panel (owner, 6.5). */
    @Composable
    private fun MirRows(m: Mir) {
        version
        Text("Mirror ${m.body.name}", fontWeight = FontWeight.SemiBold)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((k, name) in listOf("X", "Y", "Z", "Face", "Line", "Next to it").withIndex())
                ToolButton(name, m.kind == k) { setMirKind(m, k) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton("Keep original", m.keep) { m.keep = !m.keep; redraw() }
            ToolButton("Done", m.plane != null) { mirDone() }
            ToolButton("Cancel", false) { mir = null; redraw() }
        }
        Text(when {
            m.kind == MIR_FACE && m.plane == null -> "Tap a flat face"
            m.kind == MIR_LINE && m.plane == null -> "Tap a sketch line or a body edge"
            m.kind == MIR_NEXT -> "Mirrored next to it · tap Next to it again for the next side"
            else -> "Mirrored across ${mirWhat(m)}" + (if (m.movable) " · drag the arrow or the plane to move it" else "") + if (m.keep) " · the original stays" else " · the original is replaced"
        }, color = Color(0xFF5B6270), fontSize = 13.sp)
    }

    // ---- milestone 8, step 8.2b: Fillet / Chamfer, the web build v27's interface (sscore ss_mesh_fillet_edges = the web's algorithm on Manifold) ----

    private class Fil(val body: Extruder.Body, p: FilPrefs) {
        val chains = LinkedHashSet<Int>()
        var type = p.type            // 0 Auto, 1 Fillet, 2 Chamfer
        var size = 0.0               // radius, or the first distance (mm)
        var r2 = p.r2                // chamfer: the second distance
        var angle = p.angle          // chamfer: distance + angle
        var conic = p.conic
        var rho = p.rho
        var chMode = p.chMode        // chamfer: 0 equal, 1 two distances, 2 distance + angle
        var options = p.options
        var folded = false
        var autoChamfer = false      // Auto: a straight drag stroke makes a chamfer, a curved one a fillet
        val tinted = body.withColor(FIL_BLUE)
        var preview: Extruder.Body? = null
        var working = false
        var pending = false
        var warn = false
        var err = ""
        var grabKind = 0             // 1 the size arrow, 2 the second distance, 3 the shape handle
        var grabActive = false
        val trace = ArrayList<DoubleArray>()
        val chamfer get() = type == 2 || (type == 0 && autoChamfer)
        fun typeName() = when (type) { 0 -> "Auto · " + (if (autoChamfer) "Chamfer" else "Fillet"); 1 -> "Fillet"; else -> "Chamfer" }
        fun length() = chains.sumOf { body.chains[it][3] }
        fun maxSize(): Double {  // the slider's end: the body's box diagonal, at least 2
            var lo = DoubleArray(3) { Double.MAX_VALUE }
            var hi = DoubleArray(3) { -Double.MAX_VALUE }
            for (c in body.chains) for (k in 0 until (c.size - 4) / 3) for (q in 0..2) {
                lo[q] = min(lo[q], c[4 + 3 * k + q]); hi[q] = max(hi[q], c[4 + 3 * k + q])
            }
            return if (lo[0] > hi[0]) 2.0 else max(2.0, sqrt((0..2).sumOf { (hi[it] - lo[it]) * (hi[it] - lo[it]) }))
        }
    }

    /** What the web remembers for the next session (filPrefs). */
    private class FilPrefs { var type = 0; var r2 = 0.0; var angle = 45.0; var conic = false; var rho = 0.5; var chMode = 0; var options = false }
    private val filPrefs = FilPrefs()
    private var fil by mutableStateOf<Fil?>(null)

    private fun filSavePrefs(f: Fil) {
        filPrefs.type = f.type; filPrefs.r2 = f.r2; filPrefs.angle = f.angle; filPrefs.conic = f.conic
        filPrefs.rho = f.rho; filPrefs.chMode = f.chMode; filPrefs.options = f.options
    }

    /** Start the session on [b] with the edge chains [ids] (web startFil). */
    private fun filStart(b: Extruder.Body, ids: List<Int>) {
        if (bodyBusy()) return
        endMove()
        tr = null
        mir = null
        press = null
        selEdge = null
        selBody = b
        selFace = -1
        face = null
        fil = Fil(b, filPrefs).also { it.chains.addAll(ids) }
        redraw()
    }

    private fun filClose() {
        val f = fil ?: return
        fil = null
        filSavePrefs(f)
        setFilPreview(f, null)
        redraw()
    }

    private fun setFilPreview(f: Fil, p: Extruder.Body?) {
        val old = f.preview
        f.preview = p
        if (old != null && old !== p && old.mesh != f.body.mesh) SsNative.free(old.mesh)
    }

    /** After every change: the live result (the web's coarser step) made on a worker; changes that come meanwhile are taken up when it is done. */
    private fun filChanged() {
        val f = fil ?: return
        if (f.body !in extruder.bodies) { filClose(); return }
        filSavePrefs(f)
        if (f.chains.isEmpty() || f.size <= 0.0) { setFilPreview(f, null); f.err = ""; f.warn = false; redraw(); return }
        if (f.working) { f.pending = true; redraw(); return }
        f.working = true
        val mesh = SsNative.retain(f.body.mesh)
        val ids = f.chains.toIntArray()
        val (ch, r, r2, ang, rho) = filArgs(f)
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val res = SsMove.filletEdges(mesh, ids, ch, r, r2, ang, rho, true)
            timeLog("${if (ch) "Chamfer" else "Fillet"} preview", t0)
            val why = if (res[0] == 0L) SsMove.filletError() else ""
            SsNative.free(mesh)
            runOnUiThread {
                f.working = false
                if (fil !== f) { if (res[0] != 0L) SsNative.free(res[0]); return@runOnUiThread }
                setFilPreview(f, if (res[0] != 0L) Extruder.Body(f.body.id, f.body.name, FIL_BLUE, res[0]) else null)
                f.err = why
                f.warn = res[0] != 0L && res[1] == 1L
                if (f.pending) { f.pending = false; filChanged() } else redraw()
            }
        }.start()
    }

    private data class FilArgs(val chamfer: Boolean, val r: Double, val r2: Double, val angle: Double, val rho: Double)
    private fun filArgs(f: Fil): FilArgs {
        val ch = f.chamfer
        return FilArgs(ch, f.size, if (ch && f.chMode == 1) f.r2 else 0.0, if (ch && f.chMode == 2) f.angle else 0.0,
            if (!ch && f.conic) f.rho else 0.0)
    }

    /** Apply: the full-detail operation on a worker, then one undo step; the body stays selected (web applyFil). */
    private fun filApply() {
        val f = fil ?: return
        if (f.chains.isEmpty()) { toast("Tap an edge or a face first"); return }
        if (f.size <= 0.0) { toast("Set a size first: drag the arrow or type a value"); return }
        if (bodyBusy()) return
        val b = f.body
        if (b !in extruder.bodies) { filClose(); return }
        moveBusy = true
        val mesh = SsNative.retain(b.mesh)
        val ids = f.chains.toIntArray()
        val (ch, r, r2, ang, rho) = filArgs(f)
        redraw()
        val tok = jobStart(if (ch) "Chamfering…" else "Filleting…")
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val res = SsMove.filletEdges(mesh, ids, ch, r, r2, ang, rho, false, tok)
            val refs = edgeRefs(mesh, ids)
            val why = if (res[0] == 0L) SsMove.filletError() else ""
            timeLog("${if (ch) "Chamfer" else "Fillet"} apply${if (why == "Cancelled") " (cancelled)" else ""}", t0)
            SsNative.free(mesh)
            runOnUiThread {
                jobEnd(tok)
                moveBusy = false
                if (res[0] == 0L || b !in extruder.bodies || fil !== f) {
                    if (res[0] != 0L) SsNative.free(res[0])
                    toast(why.ifEmpty { "Operation failed because the resulting body wouldn't be valid" })
                } else {
                    val warn = res[1] == 1L
                    filClose()
                    val pre = extruder.bodies.toList()
                    step(if (ch) "Chamfer" else "Fillet")
                    replaceBody(b, Extruder.Body(b.id, b.name, b.color, res[0]))
                    pushFeat(if (ch) "Chamfer" else "Fillet", b.id, FeatP.Fil(ch, r, r2, ang, rho, refs), pre)  // M9 item 19
                    toast(if (warn) "Applied · adjoining edge not blended." else if (ch) "Chamfered" else "Filleted")
                }
                redraw()
            }
        }.start()
    }

    /** The edge's frame (web FL.frame): the middle point, the outward bisector, the edge direction, the two faces' normals and the
     *  directions along them away from the edge, and the opening angle of the edge. */
    private class FilFrame(val p: DoubleArray, val d: DoubleArray, val t: DoubleArray, val nA: DoubleArray, val nB: DoubleArray,
                           val dA: DoubleArray, val dB: DoubleArray, val opening: Double)

    private fun filFrame(f: Fil): FilFrame? {
        val i = f.chains.firstOrNull() ?: return null
        val c = f.body.chains[i]
        val n = (c.size - 4) / 3
        if (n < 2) return null
        val k = min(n / 2, n - 2)
        fun pt(j: Int) = DoubleArray(3) { c[4 + 3 * j + it] }
        val a = pt(k)
        val b = pt(k + 1)
        val p = DoubleArray(3) { (a[it] + b[it]) / 2 }
        fun unit(v: DoubleArray): DoubleArray? { val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); return if (l < 1e-9) null else DoubleArray(3) { v[it] / l } }
        val t = unit(DoubleArray(3) { b[it] - a[it] }) ?: return null
        val ia = SsFaces.faceInfo(f.body.mesh, c[0].toInt()) ?: return null
        val ib = SsFaces.faceInfo(f.body.mesh, c[1].toInt()) ?: return null
        val nA = DoubleArray(3) { ia[4 + it] }
        val nB = DoubleArray(3) { ib[4 + it] }
        val d = unit(DoubleArray(3) { nA[it] + nB[it] }) ?: nA
        fun cross(u: DoubleArray, v: DoubleArray) = doubleArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
        fun dot(u: DoubleArray, v: DoubleArray) = u[0] * v[0] + u[1] * v[1] + u[2] * v[2]
        var dA = unit(cross(t, nA)) ?: d
        if (dot(dA, nB) > 0) dA = DoubleArray(3) { -dA[it] }
        var dB = unit(cross(t, nB)) ?: d
        if (dot(dB, nA) > 0) dB = DoubleArray(3) { -dB[it] }
        val opening = PI - acos(dot(nA, nB).coerceIn(-1.0, 1.0))
        return FilFrame(p, d, t, nA, nB, dA, dB, opening)
    }

    /** Screen geometry of a size arrow (kind 1: the size, 2: the second distance): root, unit direction (dp), dp per mm, the tip. */
    private class FilArrow(val kind: Int, val axis: DoubleArray, val lift: DoubleArray, val x0: Double, val y0: Double, val ux: Double,
                           val uy: Double, val pxMm: Double, val tx: Double, val ty: Double)

    private fun filArrow(f: Fil, fr: FilFrame, kind: Int): FilArrow? {
        val two = f.chamfer && f.chMode != 0
        if (kind == 2 && !(f.chamfer && f.chMode == 1)) return null
        val wpp = SsView.worldPerPx(cam, fr.p)
        val axis = if (kind == 2) fr.dB else if (two) fr.dA else fr.d
        val nn = if (kind == 2) fr.nB else if (two) fr.nA else null
        val lift = DoubleArray(3) { if (nn != null) nn[it] * 10 * wpp else 0.0 }
        val root = DoubleArray(3) { fr.p[it] + lift[it] }
        val s0 = SsView.project(cam, root) ?: return null
        val s1 = SsView.project(cam, DoubleArray(3) { root[it] + axis[it] * 10.0 }) ?: return null
        val len = hypot(s1[0] - s0[0], s1[1] - s0[1])
        if (len < 1e-3) return null
        val ux = (s1[0] - s0[0]) / len
        val uy = (s1[1] - s0[1]) / len
        val pxMm = len / 10.0
        val tip = max((if (kind == 2) f.r2 else f.size) * pxMm, 30.0)
        return FilArrow(kind, axis, lift, s0[0], s0[1], ux, uy, pxMm, s0[0] + ux * tip, s0[1] + uy * tip)
    }

    /** The shape track and its handle (a fillet only): 44 dp arc, +-70 degrees, round the size handle (web filHandles). */
    private class FilRho(val centre: DoubleArray, val rw: Double, val fr: FilFrame, val axis: DoubleArray, val circ: Double, val value: Double) {
        val a0 = -70 * PI / 180
        val a1 = 70 * PI / 180
        fun on(a: Double) = DoubleArray(3) { centre[it] + rw * (cos(a) * fr.t[it] + sin(a) * axis[it]) }
        val angle get() = a0 + (a1 - a0) * (value - 0.05) / 0.9
    }

    private fun filRho(f: Fil, fr: FilFrame): FilRho? {
        if (f.chamfer) return null
        val wpp = SsView.worldPerPx(cam, fr.p)
        val v = max(f.size, 30 * wpp)
        val centre = DoubleArray(3) { fr.p[it] + fr.d[it] * v }
        val w = cos((PI - fr.opening) / 2)
        val circ = w / (1 + w)
        return FilRho(centre, 44 * wpp, fr, fr.d, circ, if (f.conic) f.rho else circ)
    }

    /** What a press on the Fillet handles grabs: 3 the shape handle, 2 the second distance, 1 the size, 0 nothing (web hitFil). */
    private fun filHit(f: Fil, x: Double, y: Double): Int {
        val fr = filFrame(f) ?: return 0
        filRho(f, fr)?.let { r ->
            val s = SsView.project(cam, r.on(r.angle))
            if (s != null && hypot(s[0] - x, s[1] - y) < 24) return 3
        }
        filArrow(f, fr, 2)?.let { if (hypot(it.tx - x, it.ty - y) < 32) return 2 }
        filArrow(f, fr, 1)?.let { a ->
            val vx = x - a.x0
            val vy = y - a.y0
            val t = (vx * a.ux + vy * a.uy).coerceIn(0.0, hypot(a.tx - a.x0, a.ty - a.y0))
            if (hypot(vx - a.ux * t, vy - a.uy * t) <= 30.0) return 1
        }
        return 0
    }

    private fun filDrag(f: Fil, x: Double, y: Double) {
        val fr = filFrame(f) ?: return
        if (f.grabKind == 3) {
            val r = filRho(f, fr) ?: return
            val c = SsView.project(cam, r.centre) ?: return
            val e1 = SsView.project(cam, DoubleArray(3) { r.centre[it] + r.rw * fr.t[it] }) ?: return
            val e2 = SsView.project(cam, DoubleArray(3) { r.centre[it] + r.rw * fr.d[it] }) ?: return
            val ax = e1[0] - c[0]; val ay = e1[1] - c[1]; val bx = e2[0] - c[0]; val by = e2[1] - c[1]
            val det = ax * by - bx * ay
            if (abs(det) < 1e-6) return
            val dx = x - c[0]; val dy = y - c[1]
            val a = atan2((ax * dy - dx * ay) / det, (dx * by - bx * dy) / det).coerceIn(r.a0, r.a1)
            f.conic = true
            f.rho = (((0.05 + 0.9 * (a - r.a0) / (r.a1 - r.a0)) * 1000).roundToInt() / 1000.0).coerceIn(0.05, 0.95)
            filChanged()
            return
        }
        val a = filArrow(f, fr, f.grabKind) ?: return
        val s = ((x - a.x0) * a.ux + (y - a.y0) * a.uy) / a.pxMm
        val v = min((max(0.0, s) / 0.05).roundToInt() * 0.05, f.maxSize())
        if (f.grabKind == 2) f.r2 = v else f.size = v
        f.trace.add(doubleArrayOf(x, y))
        filChanged()
    }

    /** Release: a tap on the shape handle goes back to a circular fillet; in Auto a curved stroke is a fillet, a straight one a chamfer. */
    private fun filRelease(f: Fil, moved: Boolean) {
        if (f.grabKind == 3 && !moved) f.conic = false
        if (f.type == 0 && f.grabKind == 1) FilletRules.classifyStroke(f.trace)?.let { f.autoChamfer = it }  // owner D1: the web's rule
        f.trace.clear()
        f.grabKind = 0
        filChanged()
    }

    /** A tap in the session: an edge or a face adds / takes out its edges; empty space finishes (Apply, or leave if no size yet). */
    private fun filTap(f: Fil, x: Double, y: Double) {
        val hit = pickAt(x, y)
        val e = tapEdge(x, y, hit)
        if (e != null && e.body === f.body) {
            if (!f.chains.remove(e.index)) f.chains.add(e.index)
            filChanged()
            return
        }
        if (hit != null && hit.body === f.body) {
            val ids = f.body.chains.indices.filter { f.body.chains[it][0].toInt() == hit.face || f.body.chains[it][1].toInt() == hit.face }
            if (ids.isNotEmpty()) {
                if (f.chains.containsAll(ids)) f.chains.removeAll(ids.toSet()) else f.chains.addAll(ids)
                filChanged()
            }
            return
        }
        if (f.size > 0.0 && f.chains.isNotEmpty()) filApply() else filClose()
    }

    private fun filHint(f: Fil): String {
        val n = f.chains.size
        if (n == 0) return "Tap edges or faces of the body to select them"
        val what = "$n edge${if (n == 1) "" else "s"}"
        if (f.grabActive) {
            if (f.grabKind == 3) return "Shape ${SketchTools.fmtNum(f.rho)} · lower is flatter, higher is sharper · tap the handle for a circular fillet"
            val v = (if (f.chamfer) "" else "R") + SketchTools.fmtDim(if (f.grabKind == 2) f.r2 else f.size)
            return "$v · release to set" + if (f.type == 0) " · Auto: ${if (f.chamfer) "straight stroke → chamfer" else "curved stroke → fillet"}" else ""
        }
        val drag = if (f.type == 0) "drag the arrow (curve it for a fillet, keep it straight for a chamfer)" else "drag the arrow"
        return "$what · $drag · tap edges or faces to add · tap empty space to finish"
    }

    private fun filBatches(f: Fil): List<EditorRenderer.Batch> {
        val out = ArrayList<EditorRenderer.Batch>()
        for (c in f.chains) out.add(thick(chainSegs(f.body, c), SEL_EDGE, 4.0))
        val fr = filFrame(f) ?: return out
        val eye = SsView.position(cam)
        val wpp = SsView.worldPerPx(cam, fr.p)
        val segs = ArrayList<Float>()
        fun seg(a: DoubleArray, b: DoubleArray) { for (q in 0..2) segs.add(a[q].toFloat()); for (q in 0..2) segs.add(b[q].toFloat()) }
        for (kind in 1..2) {
            val a = filArrow(f, fr, kind) ?: continue
            val root = DoubleArray(3) { fr.p[it] + a.lift[it] }
            val tipLen = max(if (kind == 2) f.r2 else f.size, 30 * wpp)
            val tip = DoubleArray(3) { root[it] + a.axis[it] * tipLen }
            val v = DoubleArray(3) { eye[it] - root[it] }
            val d = a.axis
            var px = d[1] * v[2] - d[2] * v[1]; var py = d[2] * v[0] - d[0] * v[2]; var pz = d[0] * v[1] - d[1] * v[0]
            val pl = sqrt(px * px + py * py + pz * pz)
            seg(root, tip)
            if (pl > 1e-9) {
                px /= pl; py /= pl; pz /= pl
                val h = 9.0 * wpp
                val back = DoubleArray(3) { tip[it] - d[it] * h }
                seg(tip, doubleArrayOf(back[0] + px * h * 0.6, back[1] + py * h * 0.6, back[2] + pz * h * 0.6))
                seg(tip, doubleArrayOf(back[0] - px * h * 0.6, back[1] - py * h * 0.6, back[2] - pz * h * 0.6))
                val fwd = DoubleArray(3) { root[it] + d[it] * h }
                seg(root, doubleArrayOf(fwd[0] + px * h * 0.6, fwd[1] + py * h * 0.6, fwd[2] + pz * h * 0.6))
                seg(root, doubleArrayOf(fwd[0] - px * h * 0.6, fwd[1] - py * h * 0.6, fwd[2] - pz * h * 0.6))
            }
        }
        out.add(thick(segs.toFloatArray(), 0x2f6fed, 4.0))
        filRho(f, fr)?.let { r ->  // the dashed arc and its small white handle
            val dash = ArrayList<Float>()
            for (i in 0 until 28 step 2) {
                val p0 = r.on(r.a0 + (r.a1 - r.a0) * i / 28)
                val p1 = r.on(r.a0 + (r.a1 - r.a0) * (i + 1) / 28)
                for (q in 0..2) dash.add(p0[q].toFloat()); for (q in 0..2) dash.add(p1[q].toFloat())
            }
            out.add(thick(dash.toFloatArray(), 0x8a93a3, 2.0))
            val h = r.on(r.angle)
            val hs = ArrayList<Float>()
            for (q in 0..2) hs.add((h[q] - fr.t[q] * 6 * wpp).toFloat()); for (q in 0..2) hs.add((h[q] + fr.t[q] * 6 * wpp).toFloat())
            out.add(thick(hs.toFloatArray(), 0xFFFFFF, 9.0))
        }
        return out
    }

    /** The labels on the body: the size pill (tap: number pad), the second distance, the type pill, the gear, the shape value. */
    @Composable
    private fun FilLabels() {
        version
        val f = fil ?: return
        val fr = filFrame(f) ?: return
        val a = filArrow(f, fr, 1) ?: return
        val blue = Ss.accent
        var txt = (if (f.chamfer) "" else "R") + SketchTools.fmtDim(f.size)
        if (f.chamfer && f.chMode == 2) txt += " · ${SketchTools.fmtNum(f.angle)}°"
        @Composable fun pill(text: String, x: Double, y: Double, live: Boolean, onTap: (() -> Unit)?) {
            val xx = x.coerceIn(36.0, (resources.displayMetrics.widthPixels / resources.displayMetrics.density - 36).toDouble())
            At(xx, y.coerceAtLeast(110.0), 0f, 0.5f) {
                Box(Modifier.heightIn(min = 48.dp).let { if (onTap != null) it.clickable { onTap() } else it }, contentAlignment = Alignment.Center) {
                    Text(text, style = SsText.mono, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, color = Ss.fg,
                        maxLines = 1, softWrap = false, textDecoration = if (onTap != null) TextDecoration.Underline else null,
                        modifier = Modifier.background(Ss.panel, Ss.rLabel).border(1.5.dp, blue, Ss.rLabel).padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
        }
        pill(txt, a.tx + a.ux * 34, a.ty + a.uy * 34 - 4, f.grabKind == 1) {
            keypad = Keypad(if (f.chamfer) "DISTANCE" else "RADIUS", f.size, doubleArrayOf(a.tx, a.ty)) { t ->
                val v = t.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
                if (v == null) "Type a size in mm, for example 2.5" else { f.size = min(v, f.maxSize()); filChanged(); null }
            }
        }
        filArrow(f, fr, 2)?.let { b ->
            pill(SketchTools.fmtDim(f.r2), b.tx + b.ux * 34, b.ty + b.uy * 34 - 4, f.grabKind == 2) {
                keypad = Keypad("DISTANCE", f.r2, doubleArrayOf(b.tx, b.ty)) { t ->
                    val v = t.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
                    if (v == null) "Type a size in mm, for example 2.5" else { f.r2 = min(v, f.maxSize()); filChanged(); null }
                }
            }
        }
        At((a.tx + a.x0) / 2, (a.ty + a.y0) / 2 - 44, 0f, 0.5f) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(Modifier.heightIn(min = 48.dp).clickable { f.type = (f.type + 1) % 3; if (f.type != 0) f.autoChamfer = false; filChanged() },
                    contentAlignment = Alignment.Center) {
                    Text(f.typeName() + " ⌄", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = Ss.fg, maxLines = 1, softWrap = false,
                        modifier = Modifier.background(Ss.panel, Ss.rPill).border(1.dp, Color(0x40000000), Ss.rPill).padding(horizontal = 10.dp, vertical = 4.dp))
                }
                Box(Modifier.size(48.dp).clickable { f.options = !f.options; filChanged() }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(28.dp).background(Ss.panel, CircleShape).border(1.dp, Color(0x40000000), CircleShape), contentAlignment = Alignment.Center) {
                        Text("⚙", fontSize = 14.sp, color = Ss.fg)
                    }
                }
            }
        }
        filRho(f, fr)?.let { r ->
            if (f.conic || (f.grabKind == 3 && f.grabActive)) SsView.project(cam, r.on(r.angle))?.let { s ->
                At((s[0] - 58).coerceAtLeast(30.0), s[1] - 16, 0f, 0.5f) {
                    Text(((r.value * 1000).roundToInt() / 1000.0).toString(), style = SsText.mono, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp, color = Ss.fg, maxLines = 1, softWrap = false,
                        modifier = Modifier.background(Ss.panel, Ss.rLabel).border(1.5.dp, Color(0xFF8A93A3), Ss.rLabel).padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }

    @Composable
    private fun FilSlider(label: String, value: Double, lo: Double, hi: Double, step: Double, fmt: String, onChange: (Double) -> Unit) {
        // web slider(): .lab (13px, space-between) "Name: " and the value button (.val: chip, 600, padding 2 x 10, radius 8, the web's fmt);
        // tap the value to type it (web: val.onclick); then the range input
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("$label: ", fontSize = 13.sp, color = Ss.fg, style = SsText.base)
                Text(fmtWeb(value), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ss.fg, style = SsText.base,
                    modifier = Modifier.clip(Ss.rSmall).background(Ss.chip, Ss.rSmall).clickable {
                        keypad = Keypad(label.uppercase(), value, null, unit = "") { t ->
                            val v = t.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
                            if (v == null) "Type a number" else { onChange(v); filChanged(); redraw(); null }
                        }
                    }.padding(horizontal = 10.dp, vertical = 2.dp))
            }
            SsSlider(value, lo, hi) { onChange((it / step).roundToInt() * step); filChanged() }
        }
    }

    /** The panel (web #panel for a fillet session). Folded: the handle with the hint, the first row (status, Deselect all, Options) and Apply / Cancel. */
    @Composable
    private fun FilRows(f: Fil) {
        version
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SsFoldHandle(panelHint())
            PRow(PR.FIRST) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val n = f.chains.size
                    Text("$n edge${if (n == 1) "" else "s"} · ~${SketchTools.fmtDim(f.length())}", fontSize = 13.sp, color = Ss.fg, maxLines = 1, softWrap = false)
                    SsChip("Deselect all", false, { f.chains.clear(); filChanged() })
                    SsChip(if (f.options) "Options ⌃" else "Options ⚙", f.options, { f.options = !f.options; filChanged() })
                }
            }
            PRow {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SsChip("Auto", f.type == 0, { f.type = 0; filChanged() })
                    SsChip("Fillet", f.type == 1, { f.type = 1; f.autoChamfer = false; filChanged() })
                    SsChip("Chamfer", f.type == 2, { f.type = 2; f.autoChamfer = false; filChanged() })
                    if (f.type == 0) Text("curved stroke = fillet · straight = chamfer", fontSize = 12.sp, color = Ss.muted, maxLines = 1, softWrap = false)
                }
            }
            val ch = f.chamfer
            PRow { FilSlider(if (!ch) "Radius" else if (f.chMode == 0) "Distance" else "Distance 1", f.size, 0.0, f.maxSize(), 0.05, "%.2f") { f.size = it } }
            if (f.options) {
                if (!ch) {
                    PRow {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            SsChip("Circular", !f.conic, { f.conic = false; filChanged() })
                            SsChip("Conic", f.conic, { f.conic = true; filChanged() })
                            Text("or drag the small handle on the arc", fontSize = 12.sp, color = Ss.muted, maxLines = 1, softWrap = false)
                        }
                    }
                    if (f.conic) PRow { FilSlider("Shape (rho)", f.rho, 0.05, 0.95, 0.01, "%.2f") { f.rho = it } }
                } else {
                    PRow {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SsChip("Equal distance", f.chMode == 0, { f.chMode = 0; filChanged() })
                            SsChip("Two distances", f.chMode == 1, { f.chMode = 1; if (f.r2 <= 0) f.r2 = f.size; filChanged() })
                            SsChip("Distance + angle", f.chMode == 2, { f.chMode = 2; filChanged() })
                        }
                    }
                    if (f.chMode == 1) PRow { FilSlider("Distance 2", f.r2, 0.05, f.maxSize(), 0.05, "%.2f") { f.r2 = it } }
                    if (f.chMode == 2) PRow { FilSlider("Angle °", f.angle, 5.0, 85.0, 1.0, "%.0f") { f.angle = it } }
                }
            }
            if (f.err.isNotEmpty()) Text(f.err, fontSize = 12.sp, color = Color(0xFFD9534F))
            PRow(PR.ACT) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SsChip("Apply", true, { filApply() })
                    SsChip("Cancel", false, { filClose() })
                }
            }
            if (f.warn) PRow { Text("Adjoining edge not blended: the fillet runs into a neighbouring edge that is not selected.", fontSize = 12.sp, color = Color(0xFFB45309)) }
        }
    }

    // ---- web face tool (owner 2026-11-16): Stretch body / Extrude face on a flat face, the session of kind 'face' ----
    // web: a flat face selected shows the blue double arrow on it; dragging it pushes or pulls the face (Stretch: the face
    // moves and the walls bend with it; Extrude face: a straight block grows from it or cuts into it); once pulled, the small
    // tilted arrow on the rim tilts the walls (draftMatrix). The result is kept on release, the face stays selected, a tap
    // elsewhere finishes. One undo step per session (web record at beginGizmo).

    private var faceOp = 0  // web S.faceOp: 0 Stretch body (default), 1 Extrude face

    private class St(val base: Extruder.Body, val face: Int, val c: DoubleArray, val u: DoubleArray, val n: DoubleArray, val radius: Double) {
        var cur: Extruder.Body = base
        var curFace = face
        var value = 0.0
        var draft = 0
        var drag = 0        // 1 the arrow, 2 the tilt handle
        var active = false  // the finger moved past the slop
        var t0 = 0.0
        var preview: Extruder.Body? = null
        var previewFace = -1
        var working = false
        var pending = false
        var recorded = false
        var slider = 0.0    // web S.value: the panel's Push/Pull distance
    }
    private var st: St? = null

    /** Keeps the face session in step with the selection (called on every redraw). */
    private fun syncSt() {
        val b = selBody
        val f = face
        if (b == null || selFace < 0 || f == null || f.bodyId != b.id || tools.tool != SketchTools.SELECT || sketching || fil != null ||
            bend != null || scene != null || clay != null || mir != null || tr != null || ub != null || offset != null || sh != null) { stDrop(); return }
        val s = st
        if (s != null && s.cur === b && s.curFace == selFace) return
        stDrop()
        // web gizmoTarget 'face': the centre of the largest loop, the frame's normal, radius = how far the loop reaches along u
        val bs = f.basis
        val loops = f.loopList()
        var best: DoubleArray? = null
        var bestA = -1.0
        for (l in loops) {
            var a = 0.0
            for (i in 0 until l.size / 2) { val j = (i + 1) % (l.size / 2); a += l[2 * i] * l[2 * j + 1] - l[2 * j] * l[2 * i + 1] }
            if (abs(a) > bestA) { bestA = abs(a); best = l }
        }
        val l = best ?: return
        var a = 0.0; var cx = 0.0; var cy = 0.0
        for (i in 0 until l.size / 2) {
            val j = (i + 1) % (l.size / 2)
            val cr = l[2 * i] * l[2 * j + 1] - l[2 * j] * l[2 * i + 1]
            a += cr; cx += (l[2 * i] + l[2 * j]) * cr; cy += (l[2 * i + 1] + l[2 * j + 1]) * cr
        }
        a /= 2
        if (abs(a) > 1e-12) { cx /= 6 * a; cy /= 6 * a } else { cx = l[0]; cy = l[1] }
        var r = 0.05
        for (i in 0 until l.size / 2) r = max(r, l[2 * i] - cx)
        val u = bs.copyOfRange(3, 6)
        val v = bs.copyOfRange(6, 9)
        val n = bs.copyOfRange(9, 12)
        val c = DoubleArray(3) { bs[it] + cx * u[it] + cy * v[it] }
        st = St(b, selFace, c, u, n, r)
    }

    private fun stDrop() {
        val s = st ?: return
        st = null
        s.preview?.let { SsNative.free(it.mesh) }
        s.preview = null
    }

    /** Where the arrow sits: the face's centre moved by the value along its normal. */
    private fun stPos(s: St) = DoubleArray(3) { s.c[it] + s.n[it] * s.value }

    /** web draftHandleWorld: on the arc of radius |v| round the base rim, at the wall angle. */
    private fun stDraftWorld(s: St): DoubleArray {
        val h = abs(s.value)
        val dir = if (s.value < 0) -1.0 else 1.0
        val th = s.draft * PI / 180
        val x = s.radius - sin(th) * h
        val z = cos(th) * h * dir
        return DoubleArray(3) { s.c[it] + s.u[it] * x + s.n[it] * z }
    }

    /** web gzFit: the arrow shrinks with a small face (down to 64 of its 116 dp). */
    private fun stWpp(s: St): Double {
        val wpp = SsView.worldPerPx(cam, s.c)
        val reach = 2.0 * (Extruder.GZ_L + 12)
        val objPx = max(2 * s.radius, 1e-6) / wpp
        return wpp * max(min(1.0, 64.0 / reach), min(1.0, 0.8 * objPx / reach))
    }

    /** web hitGizmo: 2 the tilt handle (30 dp), 1 the arrow (an arrow seen end-on cannot be grabbed), 0 nothing. */
    private fun stHit(s: St, x: Double, y: Double): Int {
        SsView.project(cam, stDraftWorld(s))?.let { if (hypot(it[0] - x, it[1] - y) < 30) return 2 }  // shown from the selection on (owner's web video)
        val p = stPos(s)
        val w = stWpp(s)
        val a = SsView.project(cam, DoubleArray(3) { p[it] + s.n[it] * (Extruder.GZ_L + 12) * w }) ?: return 0
        val b = SsView.project(cam, DoubleArray(3) { p[it] - s.n[it] * (Extruder.GZ_L + 12) * w }) ?: return 0
        val len = hypot(b[0] - a[0], b[1] - a[1])
        if (len < 12 || len > 2.5 * (Extruder.GZ_L + 12)) return 0
        val t = (((x - a[0]) * (b[0] - a[0]) + (y - a[1]) * (b[1] - a[1])) / (len * len)).coerceIn(0.0, 1.0)
        return if (hypot(a[0] + (b[0] - a[0]) * t - x, a[1] + (b[1] - a[1]) * t - y) < 22) 1 else 0
    }

    /** web axisParam: the parameter along the axis (c, n) of its point nearest the finger's ray. */
    private fun axisParam(ray: DoubleArray, c: DoubleArray, n: DoubleArray): Double {
        val w0 = DoubleArray(3) { ray[it] - c[it] }
        val b = ray[3] * n[0] + ray[4] * n[1] + ray[5] * n[2]
        val d = w0[0] * ray[3] + w0[1] * ray[4] + w0[2] * ray[5]
        val e = w0[0] * n[0] + w0[1] * n[1] + w0[2] * n[2]
        val den = 1 - b * b
        return if (abs(den) < 1e-9) e else (e - b * d) / den
    }

    private fun stBegin(s: St, kind: Int, x: Double, y: Double) {
        s.drag = kind
        s.active = false
        s.t0 = axisParam(SsView.ray(cam, x, y), s.c, s.n) - s.value
    }

    /** web moveGizmo: the arrow sets the distance (0.1 mm steps); the tilt handle the wall angle (whole degrees, -60 to 60). */
    private fun stMove(s: St, x: Double, y: Double) {
        val ray = SsView.ray(cam, x, y)
        if (s.drag == 1) s.value = Math.round((axisParam(ray, s.c, s.n) - s.t0) * 10) / 10.0
        else if (s.drag == 2) {
            // the plane through the centre spanned by u and n: the finger in (radial, height) coordinates
            val pn = Mover.norm(Mover.cross(s.u, s.n))
            val den = ray[3] * pn[0] + ray[4] * pn[1] + ray[5] * pn[2]
            if (abs(den) < 1e-9) return
            val t = ((s.c[0] - ray[0]) * pn[0] + (s.c[1] - ray[1]) * pn[1] + (s.c[2] - ray[2]) * pn[2]) / den
            val q = DoubleArray(3) { ray[it] + ray[3 + it] * t - s.c[it] }
            val px = q[0] * s.u[0] + q[1] * s.u[1] + q[2] * s.u[2]
            val pz = (q[0] * s.n[0] + q[1] * s.n[1] + q[2] * s.n[2]) * (if (s.value < 0) -1 else 1)
            s.draft = Math.round(atan2(s.radius - px, max(pz, 0.02)) * 180 / PI).toInt().coerceIn(-60, 60)
        }
        stPreview(s, true)
    }

    /** The body for the session's value and tilt, made from the body as it was when the session started. */
    private fun stMake(s: St, v: Double, draft: Int, live: Boolean): LongArray {
        if (faceOp == 1) {
            val m = SsMove.extrudeFace(s.base.mesh, s.face, v)
            return longArrayOf(m, -1)
        }
        val mm = SsMove.draftMatrix(s.base.mesh, s.face, v, draft.toDouble()) ?: return longArrayOf(0, -1)
        val r = SsMove.moveFace(s.base.mesh, s.face, mm, live)
        return longArrayOf(r[0], r[1])
    }

    /** The live result while dragging (the coarser bending), on a worker; values that come meanwhile are taken up after. */
    private fun stPreview(s: St, live: Boolean) {
        if (abs(s.value) < 1e-9 && s.draft == 0) {
            s.preview?.let { SsNative.free(it.mesh) }
            s.preview = null
            redraw()
            return
        }
        if (s.working) { s.pending = true; redraw(); return }
        s.working = true
        SsNative.retain(s.base.mesh)
        val v = s.value
        val dr = s.draft
        Thread {
            val res = stMake(s, v, dr, live)
            SsNative.free(s.base.mesh)
            runOnUiThread {
                s.working = false
                if (st !== s || res[0] == 0L) { if (res[0] != 0L) SsNative.free(res[0]) }
                else {
                    s.preview?.let { SsNative.free(it.mesh) }
                    s.preview = Extruder.Body(s.base.id, s.base.name, s.base.color, res[0])
                    s.previewFace = res[1].toInt()
                }
                if (s.pending) { s.pending = false; stPreview(s, s.drag != 0) } else redraw()
            }
        }.start()
    }

    /** Release (web endGizmoDrag): the result at full quality is kept; the face stays selected for the next drag. */
    private fun stRelease(s: St) {
        s.drag = 0
        if (abs(s.value) < 1e-9 && s.draft == 0) { redraw(); return }
        stCommit(s, s.value, s.draft) {}
    }

    private fun stCommit(s: St, v: Double, dr: Int, after: () -> Unit) {
        if (bodyBusy()) return
        moveBusy = true
        SsNative.retain(s.base.mesh)
        Thread {
            val res = stMake(s, v, dr, false)
            val why = if (res[0] == 0L) SsNative.lastError() else ""
            SsNative.free(s.base.mesh)
            runOnUiThread {
                moveBusy = false
                if (res[0] == 0L || s.cur !in extruder.bodies) {
                    if (res[0] != 0L) SsNative.free(res[0])
                    toast(if (why.contains("valid") || why.isEmpty()) "Operation failed because the resulting body wouldn't be valid" else why)
                } else {
                    if (!s.recorded) { step("${if (faceOp == 1) "Extrude face" else "Push/Pull face"} of ${s.base.name}"); s.recorded = true }
                    val nb = Extruder.Body(s.cur.id, s.cur.name, s.cur.color, res[0])
                    val nf = if (res[1] >= 0) res[1].toInt() else -1
                    val old = s.cur
                    s.cur = nb
                    s.curFace = nf
                    selFace = nf
                    replaceBody(old, nb)
                    s.preview?.let { SsNative.free(it.mesh) }
                    s.preview = null
                    if (nf < 0) { selFace = -1; face = null }
                    after()
                }
                redraw()
            }
        }.start()
    }

    /** web applyPushPull: the panel's distance applied in one go (the session's tilt is not used). */
    private fun stApply() {
        val s = st ?: return
        if (abs(s.slider) < 1e-9) { toast("Set a distance first: drag the arrow or the slider"); return }
        stCommit(s, s.slider, 0) {
            toast(if (faceOp == 1) (if (s.slider > 0) "Extruded face" else "Cut into face") else (if (s.slider > 0) "Pulled face" else "Pushed face"))
            st = null
        }
    }

    private fun stHint(s: St?): String = when {
        s != null && s.drag == 2 && s.active -> "${s.draft}° · rotate on the arc: shrink or grow the pulled face"
        s != null && s.drag == 1 && s.active -> "${SketchTools.fmtDim(abs(s.value))} · ${if (s.value < 0) "pushing in" else "pulling out"} · release, then tap elsewhere to finish"
        s != null && (abs(s.value) > 1e-9 || s.recorded) -> "Drag the arrow to adjust the distance · drag the small arrow along the arc to tilt the wall · tap elsewhere to finish"
        faceOp == 1 -> "Face selected · drag the blue arrow to extrude a straight block (or set a distance and Apply)"
        else -> "Face selected · drag the blue arrow to push or pull it (or set a distance and Apply) · Extrude face keeps the body's shape"
    }

    /** web GZ: the blue double arrow (46 dp shaft each way, 12 dp heads, white handle), the dashed axis, the tilt handle and its arc. */
    private fun stBatches(s: St): List<EditorRenderer.Batch> {
        val out = ArrayList<EditorRenderer.Batch>()
        val pos = stPos(s)
        val w = stWpp(s)
        val eye = SsView.position(cam)
        fun side(d: DoubleArray, at: DoubleArray): DoubleArray {
            var q = Mover.cross(d, DoubleArray(3) { eye[it] - at[it] })
            if (Mover.len(q) < 1e-12) q = s.u
            return Mover.norm(q)
        }
        val sd = side(s.n, pos)
        val tri = ArrayList<Float>()
        fun put(p: DoubleArray) { for (k in 0..2) tri.add(p[k].toFloat()) }
        fun at(o: DoubleArray, d: DoubleArray, sv: DoubleArray, along: Double, across: Double) = DoubleArray(3) { o[it] + (d[it] * along + sv[it] * across) * w }
        fun shaft(o: DoubleArray, d: DoubleArray, sv: DoubleArray, a0: Double, a1: Double, h: Double) {
            put(at(o, d, sv, a0, -h)); put(at(o, d, sv, a1, -h)); put(at(o, d, sv, a1, h))
            put(at(o, d, sv, a0, -h)); put(at(o, d, sv, a1, h)); put(at(o, d, sv, a0, h))
        }
        fun head(o: DoubleArray, d: DoubleArray, sv: DoubleArray, base: Double, len: Double, r: Double) {
            put(at(o, d, sv, base, -r)); put(at(o, d, sv, base, r)); put(at(o, d, sv, base + len, 0.0))
        }
        shaft(pos, s.n, sd, -Extruder.GZ_L, Extruder.GZ_L, 1.4)
        head(pos, s.n, sd, Extruder.GZ_L, 12.0, 5.0)
        head(pos, DoubleArray(3) { -s.n[it] }, sd, Extruder.GZ_L, 12.0, 5.0)
        val white = ArrayList<Float>()
        for (k in 0..2) white.add(pos[k].toFloat())
        run {
            // the tilt handle: a 22 dp shaft with 10 dp heads at 15 dp, along the wall direction, a white dot (web GZ.draft)
            val hw = stDraftWorld(s)
            val dir = if (s.value < 0) -1.0 else 1.0
            val th = s.draft * PI / 180
            val wd = DoubleArray(3) { s.u[it] * cos(th) + s.n[it] * dir * sin(th) }
            val ws = side(wd, hw)
            shaft(hw, wd, ws, -11.0, 11.0, 1.5)
            head(hw, wd, ws, 10.0, 10.0, 4.5)
            head(hw, DoubleArray(3) { -wd[it] }, ws, 10.0, 10.0, 4.5)
            for (k in 0..2) white.add(hw[k].toFloat())
            if (abs(s.value) < 1e-9) return@run
            // the arc round the base rim (the pivot), radius |v|, -60 to 60 degrees, dashed blue
            val h = abs(s.value)
            val piv = DoubleArray(3) { s.c[it] + s.u[it] * s.radius }
            val arc = ArrayList<Float>()
            var k = -60
            while (k < 60) {
                for (deg in intArrayOf(k, k + 2)) {
                    val a = deg * PI / 180
                    val x = -sin(a) * h
                    val z = cos(a) * h * dir
                    for (q in 0..2) arc.add((piv[q] + s.u[q] * x + s.n[q] * z).toFloat())
                }
                k += 4
            }
            out.add(EditorRenderer.Batch(GLES30.GL_LINES, 0x2f6fed, arc.toFloatArray(), alpha = if (s.drag == 2) 1f else 0.7f))
            // the dashed axis from the face's first place to the arrow
            val dash = ArrayList<Float>()
            val step = 6 * SsView.worldPerPx(cam, pos)
            var t = 0.0
            while (t < h) {
                val t1 = min(h, t + step * 0.6)
                for (q in doubleArrayOf(t, t1)) for (j in 0..2) dash.add((s.c[j] + s.n[j] * q * dir).toFloat())
                t += step
            }
            out.add(EditorRenderer.Batch(GLES30.GL_LINES, 0x3a3f4a, dash.toFloatArray()))
        }
        out.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, 0x2f6fed, tri.toFloatArray(), alpha = 0.95f))
        out.add(EditorRenderer.Batch(GLES30.GL_POINTS, 0xffffff, white.toFloatArray(), size = 9f))
        return out
    }

    /** web #gizmo-label and #draft-label: the distance by the axis's middle (34 dp right), the angle by the tilt handle. */
    @Composable
    private fun StLabels() {
        version
        val s = st ?: return
        val pos = stPos(s)
        if (abs(s.value) > 1e-9) SsView.project(cam, DoubleArray(3) { (s.c[it] + pos[it]) / 2 })?.let { m -> AtLeft(m[0] + 34, m[1]) { MonoPill(SketchTools.fmtDim(abs(s.value)), s.drag == 1 && s.active) } }
        // the angle shows while the tilt handle is dragged (owner, 2026-11-16)
        if (s.drag == 2 && s.active) SsView.project(cam, stDraftWorld(s))?.let { m -> AtLeft(m[0] + 22, m[1] - 22) { MonoPill("${s.draft}°", true) } }
    }

    /** A value pill on the model (web .fil-pill / #gizmo-label: 600 12.5px monospace, 1.5px blue border, radius 7, padding 2 x 8). */
    @Composable
    private fun MonoPill(text: String, live: Boolean) {
        Text(text, style = SsText.mono, color = Ss.fg, maxLines = 1, softWrap = false,
            modifier = Modifier.background(Ss.panel, Ss.rLabel).border(1.5.dp, Ss.accent, Ss.rLabel)
                .let { if (live) it.border(2.5.dp, Ss.accent, Ss.rLabel) else it }.padding(horizontal = 8.dp, vertical = 2.dp))
    }

    /** Places [content] with its left edge at x and its middle at y (web: transform: translate(0, -50%)), kept on screen. */
    @Composable
    private fun AtLeft(x: Double, y: Double, content: @Composable () -> Unit) {
        Box(Modifier.layout { measurable, constraints ->
            val pl = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val px = x.dp.toPx().roundToInt().coerceIn(6, max(6, constraints.maxWidth - pl.width - 6))
                pl.place(px, (y.dp.toPx() - pl.height / 2f).roundToInt())
            }
        }) { content() }
    }

    // ---- step 8.4: Shell (web startShell / shellPreview / shellApply; sscore ss_mesh_shell, the web's shell / shellAny on Manifold) ----

    private class Sh(val body: Extruder.Body, val n: DoubleArray, val p: DoubleArray) {
        var t = 0.5
        var preview: Extruder.Body? = null
        var working = false
        var pending = false
        var err = ""
    }
    private var sh by mutableStateOf<Sh?>(null)
    private var shLastT = 0.5  // web: SH && SH.t || 0.5 (the last thickness is kept while the app runs)

    /** web startShell: the tapped flat face is opened; the face is let go, the preview made. */
    private fun startShell(b: Extruder.Body, faceId: Int) {
        if (bodyBusy()) return
        val info = SsFaces.faceInfo(b.mesh, faceId)
        if (info == null || info[7] != 1.0) { toast("Tap a flat face to open first"); return }
        stDrop()
        sh = Sh(b, doubleArrayOf(info[4], info[5], info[6]), doubleArrayOf(info[1], info[2], info[3])).also { it.t = shLastT }
        selFace = -1
        face = null
        shPreview()
    }

    private fun shDrop() {
        val s = sh ?: return
        sh = null
        s.preview?.let { SsNative.free(it.mesh) }
        s.preview = null
    }

    /** web shellPreviewNow, on a worker; a change that comes meanwhile is taken up when it is done. */
    private fun shPreview() {
        val s = sh ?: return
        if (s.body !in extruder.bodies) { shDrop(); redraw(); return }
        if (s.working) { s.pending = true; redraw(); return }
        s.working = true
        val mesh = SsNative.retain(s.body.mesh)
        val t = s.t
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val res = SsMove.shell(mesh, t, s.n, s.p)
            val why = if (res == 0L) SsMove.shellError() else ""
            timeLog("Shell preview", t0)
            SsNative.free(mesh)
            runOnUiThread {
                s.working = false
                if (sh !== s) { if (res != 0L) SsNative.free(res); return@runOnUiThread }
                s.preview?.let { SsNative.free(it.mesh) }
                s.preview = if (res != 0L) Extruder.Body(s.body.id, s.body.name, s.body.color, res) else null
                s.err = why
                if (s.pending) { s.pending = false; shPreview() } else redraw()
            }
        }.start()
    }

    /** web shellApply: one undo step "Shell", toast "Shelled <name>". */
    private fun shApply() {
        val s = sh ?: return
        if (bodyBusy()) return
        val b = s.body
        moveBusy = true
        val mesh = SsNative.retain(b.mesh)
        val t = s.t
        redraw()
        val tok = jobStart("Shelling…")
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val res = SsMove.shell(mesh, t, s.n, s.p, tok)
            val why = if (res == 0L) SsMove.shellError() else ""
            timeLog("Shell apply${if (why == "Cancelled") " (cancelled)" else ""}", t0)
            SsNative.free(mesh)
            runOnUiThread {
                jobEnd(tok)
                moveBusy = false
                if (res == 0L || b !in extruder.bodies || sh !== s) {
                    if (res != 0L) SsNative.free(res)
                    toast(why.ifEmpty { "Operation failed because the resulting body wouldn't be valid" })
                } else {
                    shLastT = t
                    shDrop()
                    val pre = extruder.bodies.toList()
                    step("Shell")
                    replaceBody(b, Extruder.Body(b.id, b.name, b.color, res))
                    pushFeat("Shell", b.id, FeatP.Shell(t, s.n, s.p), pre)  // M9 item 19
                    toast("Shelled ${b.name}")
                }
                redraw()
            }
        }.start()
    }

    /** web panel for SH: the note, the Wall thickness slider (0.1 to 3, step 0.05), Apply and Cancel. */
    @Composable
    private fun ShRows(s: Sh) {
        version
        SsFoldHandle(panelHint())
        PRow { Text("Shell · the tapped face is opened and the body is hollowed to the wall thickness", fontSize = 12.sp, color = Ss.muted, style = SsText.base) }
        PRow { FilSlider("Wall thickness", s.t, 0.1, 3.0, 0.05, "%.2f") { v -> s.t = max(0.05, v); shPreview() } }
        if (s.err.isNotEmpty()) Text(s.err, fontSize = 12.sp, color = Color(0xFFD9534F), style = SsText.base)
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Apply", true, { shApply() })
                SsChip("Cancel", false, { shDrop(); redraw() })
            }
        }
    }

    // ---- web Union / Subtract / Intersect: tap the other body ----

    private var ub by mutableStateOf<UbRules?>(null)

    /** web startUB: the selected body is the first (kept) one; taps add or remove the others. */
    private fun startUB(op: Int, b: Extruder.Body) {
        if (bodyBusy()) return
        if (extruder.bodies.size < 2) { toast("Draw a second body first"); return }
        endMove()
        ub = UbRules(op, b.id)
        selFace = -1
        face = null
        toast(UbRules.startToast(op))
        redraw()
    }

    /** web xtUBTap: a tap on a body adds or removes it; a tap on nothing does nothing. */
    private fun ubTap(u: UbRules, x: Double, y: Double) {
        val h = pickAt(x, y)?.body ?: return
        u.tap(h.id)
        ub = null; ub = u  // the panel texts follow
        redraw()
    }

    /** The bodies drawn red / blue while the session runs (web syncScene for UB). */
    private fun ubTint(list: List<Extruder.Body>): List<Extruder.Body> {
        val u = ub ?: return list
        return list.map { when (u.role(it.id)) { 1 -> it.withColor(UbRules.CUT_RED); 0 -> it.withColor(UbRules.KEPT_BLUE); else -> it } }
    }

    /** web xtUBDone: union / intersect all, or subtract the union of the red bodies from the blue one. */
    private fun ubDone(u: UbRules) {
        u.keepOnly(extruder.bodies.map { it.id })
        u.refusal()?.let { toast(it); return }
        if (bodyBusy()) return
        val byId = extruder.bodies.associateBy { it.id }
        val bs = u.ids.mapNotNull { byId[it] }
        val ts = u.tools.mapNotNull { byId[it] }
        val a = bs.map { SsNative.retain(it.mesh) }
        val t = ts.map { SsNative.retain(it.mesh) }
        moveBusy = true
        toast(if (u.count > 3) u.busy() else "${u.name}…")
        redraw()
        Thread {
            val t0 = System.nanoTime()
            val res = UbGeom.run(u.op, a, t)
            a.forEach { SsNative.free(it) }
            t.forEach { SsNative.free(it) }
            val empty = res != 0L && kotlin.math.abs(SsNative.volume(res)) < 1e-9
            if (BuildConfig.DEBUG) android.util.Log.d("SsUB", "${u.label()} ${(System.nanoTime() - t0) / 1e6} ms")
            timeLog(u.name, SystemClock.uptimeMillis() - ((System.nanoTime() - t0) / 1_000_000))  // M9-C
            runOnUiThread {
                moveBusy = false
                if (res == 0L || empty || bs.any { it !in extruder.bodies } || ts.any { it !in extruder.bodies }) {
                    if (res != 0L) SsNative.free(res)
                    toast(if (empty) (if (u.op == UbRules.INTERSECT) "Result is empty: the bodies do not overlap" else "Result is empty")
                          else "Operation failed because the resulting body wouldn't be valid")
                } else {
                    val label = u.label()
                    step(label)
                    val out = u.outcome()
                    val first = bs.first()
                    val nb = if (out.replaced != null) Extruder.Body(first.id, first.name, first.color, res)
                             else extruder.namedBody(res, u.name)
                    val kept = extruder.bodies.filter { it.id !in out.removed }
                    extruder.setBodies(if (out.replaced != null) kept.map { if (it.id == out.replaced) nb else it } else kept + nb)
                    SsNative.free(res)
                    selBody = extruder.bodies.firstOrNull { it.id == nb.id }
                    selFace = -1
                    face = null
                    ub = null
                    toast(label)
                }
                redraw()
            }
        }.start()
    }

    /** The web UB panel: note, then Done · Keep Originals: Off/On · Select all · Cancel. */
    @Composable
    private fun UbRows(u: UbRules) {
        SsFoldHandle(panelHint())
        PRow(PR.FIRST) { Text(u.note(), color = Ss.muted, fontSize = 13.sp) }
        PRow(PR.ACT) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Done", true, { ubDone(u) })
                SsChip("Keep Originals: ${if (u.keep) "On" else "Off"}", u.keep, { u.keep = !u.keep; ub = null; ub = u; redraw() })
                SsChip("Select all", false, { u.selectAll(extruder.bodies.filter { !it.hidden }.map { it.id }); ub = null; ub = u; redraw() })
                SsChip("Cancel", false, { ub = null; redraw() })
            }
        }
    }

    // ---- bolt task: Revolve about a sketch line or the X / Y / Z axis, angle + height (a height makes a helix) ----

    private class Rv(val only: List<Int>?) {
        var angle by mutableStateOf(360.0)
        var height by mutableStateOf(0.0)
        var axis by mutableStateOf<DoubleArray?>(null)
        var preview: List<Extruder.Body> = emptyList()
        var gen = 0
        var working = false
    }
    private var rv by mutableStateOf<Rv?>(null)
    private var rvAngleAt: DoubleArray? = null
    private var rvHeightAt: DoubleArray? = null

    // ---- M9 items 9-10: profiles, paths, Sweep and Loft (web S.profiles / S.paths, startSweep / swBuild, startLoft) ----
    // Profiles and paths live with the session (not in Undo or the .ss file yet); taps with Select pick them.
    private val profs = mutableListOf<DoubleArray>()  // closed loops, world x, y, z
    private val paths = mutableListOf<DoubleArray>()  // polylines, world x, y, z
    private val selProfs = mutableListOf<Int>()       // in tap order: the loft's order
    private var selPath = -1
    private class Sw(val loft: Boolean) {
        var rounded = false; var round = 0.0; var smooth = true; var ends = false  // ends: Round ends
        var preview: Extruder.Body? = null; var working = false; var pending = false; var err = ""
    }
    private var sw by mutableStateOf<Sw?>(null)

    /** web makeProfileFromSketch: the selected region's outline becomes a profile; its lines leave the sketch. */
    private fun makeProfile() {
        val p = plane ?: return
        val r = tools.regions().getOrNull(tools.selectedRegion()) ?: run { toast("Close a shape first, or tap one"); return }
        val o = r.loops[0]
        val w = DoubleArray(o.size / 2 * 3)
        for (k in 0 until o.size / 2) p.toWorld(o[2 * k], o[2 * k + 1]).copyInto(w, 3 * k)
        step("Profile ${profs.size + 1}")
        profs.add(w)
        tools.deleteShape()
        setTool(SketchTools.SELECT)
        toast("Profile ${profs.size} made · tap it, then a path (Sweep) or more profiles (Loft)")
        redraw()
    }

    /** web makePathFromSketch: the chain of lines through the selected line becomes a path. */
    private fun makePath() {
        val p = plane ?: return
        step("Path ${paths.size + 1}")
        val ch = tools.takePath() ?: run { toast("Draw a chain of lines first"); return }
        val pts = if (ch.closed) ch.pts + listOf(ch.pts[0]) else ch.pts
        val w = DoubleArray(pts.size * 3)
        for ((k, q) in pts.withIndex()) p.toWorld(q[0], q[1]).copyInto(w, 3 * k)
        paths.add(w)
        setTool(SketchTools.SELECT)
        toast("Path ${paths.size} made · tap a profile and the path, then Sweep")
        redraw()
    }

    /** A tap near a profile or path (24 dp) picks or unpicks it. */
    private fun swPick(x: Double, y: Double): Boolean {
        if (profs.isEmpty() && paths.isEmpty()) return false
        val (kind, idx) = swAt(x, y)?.let { it[0].toInt() to it[1].toInt() } ?: return false
        clearSelection()
        if (kind == 1) { if (idx in selProfs) selProfs.remove(idx) else selProfs.add(idx) } else selPath = if (selPath == idx) -1 else idx
        redraw()
        return true
    }

    /** The profile (1) or path (2) nearest to (x, y) within 24 dp: kind, index, how much farther the next one is. */
    private fun swAt(x: Double, y: Double): DoubleArray? {
        fun dist(w: DoubleArray, closed: Boolean): Double {
            val n = w.size / 3
            var best = Double.MAX_VALUE
            for (j in 0 until (if (closed) n else n - 1)) {
                val a = SsView.project(cam, DoubleArray(3) { w[3 * j + it] }) ?: continue
                val b = SsView.project(cam, DoubleArray(3) { w[3 * ((j + 1) % n) + it] }) ?: continue
                best = min(best, SketchOps.distToSeg(doubleArrayOf(a[0], a[1], b[0], b[1]), doubleArrayOf(x, y)))
            }
            return best
        }
        var best = 24.0; var next = 1e3; var kind = 0; var idx = -1
        fun see(d: Double, k: Int, i: Int) { if (d < best) { if (idx >= 0) next = best; best = d; kind = k; idx = i } else next = min(next, d) }
        profs.forEachIndexed { i, w -> see(dist(w, true), 1, i) }
        paths.forEachIndexed { i, w -> see(dist(w, false), 2, i) }
        return if (idx < 0) null else doubleArrayOf(kind.toDouble(), idx.toDouble(), next - best)
    }

    private fun swDeselect() { selProfs.clear(); selPath = -1 }

    private fun swDelete() {
        for (i in selProfs.sortedDescending()) profs.removeAt(i)
        if (selPath >= 0) paths.removeAt(selPath)
        swDeselect()
        toast("Deleted")
        redraw()
    }

    private fun startSw(loft: Boolean) {
        val s = Sw(loft)
        sw = s
        swBuild(s)
    }

    private fun swDrop() {
        val s = sw ?: return
        sw = null
        s.preview?.let { SsNative.free(it.mesh) }
        s.preview = null
    }

    /** web swBuild / the loft preview, on a worker (green); a change meanwhile is taken up when it is done. */
    private fun swBuild(s: Sw) {
        if (s.working) { s.pending = true; redraw(); return }
        val prof = selProfs.map { profs[it] }
        val path = paths.getOrNull(selPath)
        if (prof.isEmpty() || (!s.loft && path == null)) return
        s.working = true
        val loft = s.loft; val smooth = s.smooth; val ends = s.ends; val round = if (s.rounded) s.round else 0.0
        redraw()
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val m = if (loft) SsMove.loftEnds(prof.fold(DoubleArray(0)) { a, b -> a + b }, IntArray(prof.size) { prof[it].size / 3 }, smooth, ends)
                    else SsMove.sweep(prof[0], path!!, round)
            val why = if (m == 0L) SsMove.sweepError() else ""
            timeLog(if (loft) "Loft preview" else "Sweep preview", t0)
            runOnUiThread {
                s.working = false
                if (sw !== s) { if (m != 0L) SsNative.free(m); return@runOnUiThread }
                s.preview?.let { SsNative.free(it.mesh) }
                s.preview = if (m != 0L) Extruder.Body(-1, if (loft) "Loft" else "Sweep", RV_GREEN, m) else null
                s.err = why
                if (s.pending) { s.pending = false; swBuild(s) } else redraw()
            }
        }.start()
    }

    /** web applySweep / the loft's Apply: the body joins the model (one undo step); the profiles and path stay. */
    private fun swApply(s: Sw) {
        val pv = s.preview ?: return
        if (s.working) { toast("Still working · wait a moment"); return }
        val name = if (s.loft) "Loft" else "Sweep"
        step(name)
        val made = extruder.namedBody(SsNative.retain(pv.mesh), name)
        extruder.setBodies(extruder.bodies + made)
        SsNative.free(made.mesh)
        swDrop()
        swDeselect()
        toast(if (s.loft) "Lofted" else "Swept")
        redraw()
    }

    /** The profiles (orange, picked blue) and paths (green, picked blue) as lines. */
    private fun swBatches(): List<EditorRenderer.Batch> {
        val out = ArrayList<EditorRenderer.Batch>()
        fun lines(w: DoubleArray, closed: Boolean, color: Int) {
            val n = w.size / 3
            val segs = if (closed) n else n - 1
            val v = FloatArray(segs * 6)
            for (j in 0 until segs) for (e in 0..1) for (d in 0..2) v[j * 6 + e * 3 + d] = w[3 * ((j + e) % n) + d].toFloat()
            out.add(EditorRenderer.Batch(GLES30.GL_LINES, color, v, size = 2f, depth = false))
        }
        profs.forEachIndexed { i, w -> lines(w, true, if (i in selProfs) SW_PICKED else LAT_ORANGE) }
        paths.forEachIndexed { i, w -> lines(w, false, if (i == selPath) SW_PICKED else RV_GREEN) }
        return out
    }

    /** web: the panel while profiles / a path are picked. */
    @Composable
    private fun SwPickRows() {
        version
        SsFoldHandle(panelHint())
        val n = selProfs.size
        val k = paths.getOrNull(selPath)?.let { it.size / 3 - 1 } ?: 0
        PRow(PR.FIRST) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(listOfNotNull(if (k > 0) "$k edge${if (k == 1) "" else "s"}" else null, if (n > 0) "$n profile${if (n == 1) "" else "s"}" else null)
                    .joinToString(" & "), color = Ss.fg, fontSize = 13.sp)
                if (n == 1 && k > 0) SsChip("Sweep", true, { startSw(false) })
                if (n >= 2 && k == 0) SsChip("Loft", true, { startSw(true) })
                SsChip("Delete", false, { swDelete() })
                SsChip("Deselect", false, { swDeselect(); redraw() })
            }
        }
        PRow { Text("Tap a path to sweep this profile along it, or more profiles to loft through them (in order).", color = Ss.muted, fontSize = 12.sp) }
    }

    /** web SW / LF panels: Sharp / Round + Round corners, or Smooth / Straight; Apply, Cancel. */
    @Composable
    private fun SwRows(s: Sw) {
        version
        SsFoldHandle(panelHint())
        PRow(PR.FIRST) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (s.loft) "Loft · ${selProfs.size} profiles" else "Sweep", color = Ss.fg, fontSize = 13.sp)
                if (s.loft) {
                    SsChip("Smooth", s.smooth, { s.smooth = true; swBuild(s) })
                    SsChip("Straight", !s.smooth, { s.smooth = false; swBuild(s) })
                    SsChip("Round ends", s.ends, { s.ends = !s.ends; swBuild(s) })
                } else {
                    SsChip("Sharp", !s.rounded, { s.rounded = false; swBuild(s) })
                    SsChip("Round", s.rounded, { s.rounded = true; if (s.round <= 0) s.round = swAutoRound(); swBuild(s) })
                }
            }
        }
        if (!s.loft && s.rounded) PRow { FilSlider("Round corners", s.round, 0.0, 10.0, 0.1, "%.1f") { s.round = it; swBuild(s) } }
        PRow {
            Text(s.err.ifEmpty {
                if (s.loft) "The loft passes through the profiles in the order they were tapped."
                else "The profile travels along the path and keeps its place relative to the path start. Round corners turns sharp corners into arcs (0 = sharp, mitred)."
            }, color = if (s.err.isEmpty()) Ss.muted else Color(0xFFD32F2F), fontSize = 12.sp)
        }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Apply", true, { swApply(s) }, enabled = s.preview != null && !s.working)
                SsChip("Cancel", false, { swDrop(); redraw() })
            }
        }
    }

    /** web: Round picks a bend that suits the profile (2.5 x its radius), at most the slider's 10. */
    private fun swAutoRound(): Double {
        val w = profs.getOrNull(selProfs.firstOrNull() ?: -1) ?: return 2.0
        val n = w.size / 3
        val c = DoubleArray(3) { d -> (0 until n).sumOf { w[3 * it + d] } / n }
        val r = (0 until n).maxOf { i -> sqrt((0..2).sumOf { d -> (w[3 * i + d] - c[d]).let { it * it } }) }
        return min(10.0, (2.5 * r * 10).roundToInt() / 10.0)
    }

    // ---- M9 item 19: History · Edit a step + Rebuild (web S.feats, FEAT, featEditable, openFeat, feRebuild) ----
    // A step that can be replayed keeps its settings and the bodies before and after it (their meshes held). Shell finds its
    // open face again, Fillet / Chamfer its edges (by centre and length), Pattern / Rotate axis / Split their body by id.
    private sealed class FeatP {
        data class Shell(val t: Double, val n: DoubleArray, val p: DoubleArray) : FeatP()
        data class Fil(val chamfer: Boolean, val r: Double, val r2: Double, val angle: Double, val rho: Double, val edges: List<DoubleArray>) : FeatP()
        data class Xf(val kind: Int, val axis: Int, val count: Int, val gap: Double, val angle: Double, val at: Double, val outIds: List<Int>) : FeatP()
        data class Mat(val key: Int, val base: Int) : FeatP()
        data class Off(val faces: List<Pair<DoubleArray, DoubleArray>>, val d: Double) : FeatP()
    }
    private class Feat(val name: String, val bodyId: Int, var p: FeatP, var pre: List<Extruder.Body>, var post: List<Extruder.Body>)
    private val feats = mutableListOf<Feat>()
    private class Fe(val i: Int, var p: FeatP)
    private var fe by mutableStateOf<Fe?>(null)

    /** A new model (Open, Clear all): the editable steps, profiles, paths and imprints of the old one go. */
    private fun dropSessionItems() {
        for (f in feats) { release(f.pre); release(f.post) }
        feats.clear(); fe = null
        profs.clear(); paths.clear(); swDeselect(); swDrop()
        imps.clear(); xi = null; impOp = null; pj = null
    }

    private fun hold(l: List<Extruder.Body>) = l.toList().onEach { SsNative.retain(it.mesh) }
    private fun release(l: List<Extruder.Body>) = l.forEach { SsNative.free(it.mesh) }
    private fun keys(l: List<Extruder.Body>) = l.map { FeatRules.Key(it.id, it.mesh, it.color) }

    /** web pushFeat, after a replayable step changed the model from [pre]. */
    private fun pushFeat(name: String, bodyId: Int, p: FeatP, pre: List<Extruder.Body>) {
        if (FeatRules.same(keys(pre), keys(extruder.bodies))) return
        feats.add(Feat(name, bodyId, p, hold(pre), hold(extruder.bodies)))
    }

    private fun featEditable(i: Int) = FeatRules.editable(i, feats.map { keys(it.pre) }, feats.map { keys(it.post) }, keys(extruder.bodies))

    private fun featSummary(f: Feat) = when (val p = f.p) {
        is FeatP.Shell -> FeatRules.shellSummary(p.t)
        is FeatP.Fil -> FeatRules.filletSummary(p.edges.size, p.r)
        is FeatP.Xf -> FeatRules.xfSummary(p.kind, p.count, p.gap, p.angle, p.at)
        is FeatP.Mat -> MatRules.name(p.key)
        is FeatP.Off -> "${p.faces.size} face${if (p.faces.size == 1) "" else "s"} · ${FeatRules.fmt(p.d)}"
    }

    /** The edge chains of [mesh] as references: centre x, y, z and length (web findEdges' memory). */
    private fun edgeRefs(mesh: Long, ids: IntArray): List<DoubleArray> = ids.toList().mapNotNull { i ->
        val c = SsFaces.chain(mesh, i) ?: return@mapNotNull null
        val n = (c.size - 4) / 3
        doubleArrayOf((0 until n).sumOf { c[4 + 3 * it] } / n, (0 until n).sumOf { c[5 + 3 * it] } / n, (0 until n).sumOf { c[6 + 3 * it] } / n, c[3])
    }

    private class Replay(msg: String) : Exception(msg)

    /** web findFace: the flat face with this normal nearest to this point. */
    private fun findFace(mesh: Long, faceCount: Int, n: DoubleArray, p: DoubleArray): DoubleArray {
        var best: DoubleArray? = null; var bd = Double.MAX_VALUE
        for (fi in 0 until faceCount) {
            val info = SsFaces.faceInfo(mesh, fi) ?: continue
            if (info[7] != 1.0 || info[4] * n[0] + info[5] * n[1] + info[6] * n[2] < 0.999) continue
            val d = abs(n[0] * (info[1] - p[0]) + n[1] * (info[2] - p[1]) + n[2] * (info[3] - p[2]))
            if (d < bd) { bd = d; best = info }
        }
        return best ?: throw Replay("A face this step used is gone")
    }

    /** web findEdges: the chains nearest the remembered ones (by centre, then by length). */
    private fun findEdges(mesh: Long, refs: List<DoubleArray>): IntArray {
        val out = mutableListOf<Int>()
        val k = SsFaces.chainCount(mesh)
        for (r in refs) {
            var best = -1; var bd = Double.MAX_VALUE
            for (i in 0 until k) {
                val c = SsFaces.chain(mesh, i) ?: continue
                val n = (c.size - 4) / 3
                val cx = (0 until n).sumOf { c[4 + 3 * it] } / n; val cy = (0 until n).sumOf { c[5 + 3 * it] } / n; val cz = (0 until n).sumOf { c[6 + 3 * it] } / n
                val d = sqrt((cx - r[0]) * (cx - r[0]) + (cy - r[1]) * (cy - r[1]) + (cz - r[2]) * (cz - r[2])) + 0.25 * abs(c[3] - r[3])
                if (d < bd) { bd = d; best = i }
            }
            if (best >= 0 && best !in out) out.add(best)
        }
        if (out.isEmpty()) throw Replay("The edges this step used are gone")
        return out.toIntArray()
    }

    /** web FEAT[kind] (worker): the bodies after replaying [f] with [p] on [bs]. New meshes go into [made] (the caller frees them). */
    private fun replayFeat(f: Feat, p: FeatP, bs: List<Extruder.Body>, made: MutableList<Long>): List<Extruder.Body> {
        val b = bs.firstOrNull { it.id == f.bodyId } ?: throw Replay("A body this step used is gone")
        fun keep(m: Long): Long { if (m != 0L) made.add(m); return m }
        return when (p) {
            is FeatP.Shell -> {
                val face = findFace(b.mesh, (b.faces.maxOrNull() ?: -1) + 1, p.n, p.p)
                val m = keep(SsMove.shell(b.mesh, p.t, doubleArrayOf(face[4], face[5], face[6]), doubleArrayOf(face[1], face[2], face[3])))
                if (m == 0L) throw Replay(SsMove.shellError())
                bs.map { if (it.id == b.id) Extruder.Body(b.id, b.name, b.color, m) else it }
            }
            is FeatP.Fil -> {
                val r = SsMove.filletEdges(b.mesh, findEdges(b.mesh, p.edges), p.chamfer, p.r, p.r2, p.angle, p.rho, false)
                if (keep(r[0]) == 0L) throw Replay("The fillet no longer fits")
                bs.map { if (it.id == b.id) Extruder.Body(b.id, b.name, b.color, r[0]) else it }
            }
            is FeatP.Mat -> bs.map { if (it.id == b.id) Extruder.Body(b.id, b.name, MatRules.color(p.key, p.base), b.mesh) else it }
            is FeatP.Off -> {
                val faces = p.faces.map { (n, q) -> findFace(b.mesh, (b.faces.maxOrNull() ?: -1) + 1, n, q) }
                val m = keep(offsetFacesSolid(b.mesh, faces, p.d))
                if (m == 0L) throw Replay("That offset does not rebuild")
                bs.map { if (it.id == b.id) Extruder.Body(b.id, b.name, b.color, m) else it }
            }
            is FeatP.Xf -> {
                val box = SsMove.bounds(b.mesh) ?: throw Replay("A body this step used is gone")
                val res = xfSolids(p.kind, b.mesh, box, p.axis, p.count, p.gap, p.angle, p.at).onEach { made.add(it) }
                when (p.kind) {
                    XfRules.ROTATE -> bs.map { if (it.id == b.id) Extruder.Body(b.id, b.name, b.color, res.firstOrNull() ?: throw Replay("That change does not rebuild")) else it }
                    XfRules.PATTERN -> bs.filter { it.id !in p.outIds } + res.mapIndexed { k, m ->
                        val id = p.outIds.getOrNull(k)
                        if (id != null) Extruder.Body(id, b.name + " copy", Extruder.PALETTE[id % Extruder.PALETTE.size], m)
                        else extruder.namedBody(m, "x").let { Extruder.Body(it.id, b.name + " copy", it.color, m) }
                    }
                    else -> {
                        if (res.size < 2) throw Replay("The plane does not cross the body")
                        bs.filter { it.id != b.id } + res.mapIndexed { k, m ->
                            val id = p.outIds.getOrNull(k)
                            if (id != null) Extruder.Body(id, b.name, Extruder.PALETTE[id % Extruder.PALETTE.size], m)
                            else extruder.namedBody(m, "x").let { Extruder.Body(it.id, b.name, it.color, m) }
                        }
                    }
                }
            }
        }
    }

    /** web openFeat. */
    private fun openFeat(i: Int) {
        if (!featEditable(i)) { toast(FeatRules.LOCKED); return }
        histOpen = false
        clearSelection()
        fe = Fe(i, feats[i].p)
        redraw()
    }

    /** web feRebuild: the step with its new settings, then every later step, on a worker; one undo step "Edit <name>". */
    private fun feRebuild(e: Fe) {
        if (bodyBusy()) return
        val start = e.i
        val list = feats.toList()
        val newP = e.p
        moveBusy = true
        val tok = jobStart("Rebuilding…")
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val made = mutableListOf<Long>()
            val pres = mutableListOf<List<Extruder.Body>>(); val posts = mutableListOf<List<Extruder.Body>>()
            val res: Any = try {
                var bs = list[start].pre
                for (j in start until list.size) {
                    if (jobCancelled) throw Replay("Cancelled")
                    pres.add(bs)
                    bs = replayFeat(list[j], if (j == start) newP else list[j].p, bs, made)
                    posts.add(bs)
                }
                bs
            } catch (x: Replay) { x.message ?: "That change does not rebuild" } catch (x: Throwable) { "That change does not rebuild" }
            timeLog("Rebuild from step ${start + 1}", t0)
            runOnUiThread {
                jobEnd(tok)
                moveBusy = false
                @Suppress("UNCHECKED_CAST")
                val bs = res as? List<Extruder.Body>
                if (bs == null || fe !== e) { made.forEach { SsNative.free(it) }; if (res is String) toast(res); redraw(); return@runOnUiThread }
                step("Edit ${list[start].name}")
                extruder.setBodies(bs)
                for ((k, j) in (start until list.size).withIndex()) {
                    val f = list[j]
                    release(f.pre); release(f.post)
                    f.pre = hold(pres[k]); f.post = hold(posts[k])
                    if (j == start) f.p = newP
                }
                made.forEach { SsNative.free(it) }
                fe = null
                clearSelection()
                toast(if (list.size - 1 > start) "Rebuilt from that step" else "Step updated")
                redraw()
            }
        }.start()
    }

    /** The edit panel (web FE): the step's settings, Rebuild, Cancel. */
    @Composable
    private fun FeRows(e: Fe) {
        version
        val f = feats.getOrNull(e.i) ?: run { fe = null; return }
        SsFoldHandle(panelHint())
        PRow(PR.FIRST) { Text("Edit ${f.name} · ${featSummary(Feat(f.name, f.bodyId, e.p, emptyList(), emptyList()))}", color = Ss.fg, fontSize = 13.sp) }
        when (val p = e.p) {
            is FeatP.Shell -> PRow { FilSlider("Wall thickness", p.t, 0.1, 3.0, 0.05, "%.2f") { e.p = p.copy(t = it); version++ } }
            is FeatP.Fil -> PRow { FilSlider(if (p.chamfer) "Distance" else "Radius", p.r, 0.05, 20.0, 0.05, "%.2f") { e.p = p.copy(r = it); version++ } }
            is FeatP.Mat -> PRow {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (k in -1 until MatRules.NAMES.size) SsChip(MatRules.name(k), p.key == k, { e.p = FeatP.Mat(k, p.base); version++ })
                }
            }
            is FeatP.Off -> PRow { FilSlider("Distance", p.d, -20.0, 20.0, 0.1, "%.1f") { e.p = p.copy(d = it); version++ } }
            is FeatP.Xf -> {
                PRow {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((i, n) in XfRules.AXES.withIndex()) SsChip((if (p.kind == XfRules.SPLIT) "Across " else "Axis ") + n, p.axis == i, { e.p = p.copy(axis = i); version++ })
                    }
                }
                when (p.kind) {
                    XfRules.PATTERN -> {
                        PRow { FilSlider("Count", p.count.toDouble(), 2.0, 20.0, 1.0, "%.0f") { e.p = (e.p as FeatP.Xf).copy(count = XfRules.count(it)); version++ } }
                        PRow { FilSlider("Spacing", p.gap, 0.1, 50.0, 0.1, "%.1f") { e.p = (e.p as FeatP.Xf).copy(gap = it); version++ } }
                    }
                    XfRules.ROTATE -> PRow { FilSlider("Angle °", p.angle, -180.0, 180.0, 5.0, "%.0f") { e.p = p.copy(angle = it); version++ } }
                    else -> PRow { FilSlider("Position %", p.at * 100, 1.0, 99.0, 1.0, "%.0f") { e.p = p.copy(at = XfRules.at(it)); version++ } }
                }
            }
        }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Rebuild", true, { feRebuild(e) }, enabled = !moveBusy)
                SsChip("Cancel", false, { fe = null; redraw() })
            }
        }
    }

    // ---- M9 item 17: Material (web MT / setMaterial / applyMaterial): the body's colour; Default brings its own back ----
    private val baseColors = HashMap<Int, Int>()  // body id -> its own colour, once a material was set
    private var matFor by mutableStateOf<Extruder.Body?>(null)

    private fun setMaterial(b: Extruder.Body, key: Int) {
        val cur = extruder.bodies.firstOrNull { it.id == b.id } ?: return
        val base = baseColors.getOrPut(b.id) { cur.color }
        val c = MatRules.color(key, base)
        if (c == cur.color) return
        val pre = extruder.bodies.toList()
        step("Material")
        val nb = Extruder.Body(cur.id, cur.name, c, SsNative.retain(cur.mesh)).withClay(cur.clay)
        replaceBody(cur, nb)
        matFor = nb
        pushFeat("Material", b.id, FeatP.Mat(key, base), pre)
        redraw()
    }

    @Composable
    private fun MatRows(b: Extruder.Body) {
        version
        SsFoldHandle(panelHint())
        val key = MatRules.keyOf(extruder.bodies.firstOrNull { it.id == b.id }?.color ?: b.color)
        PRow(PR.FIRST) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (k in -1 until MatRules.NAMES.size) SsChip(MatRules.name(k), key == k, { setMaterial(b, k) })
            }
        }
        PRow { Text("The colour shows the material (metal reflections are not in the app yet).", color = Ss.muted, fontSize = 12.sp) }
        PRow(PR.ACT) { Row { SsChip("Done", true, { matFor = null; redraw() }) } }
    }

    // ---- M9 item 11: Offset Face (web OF / offsetFacesSolid): the picked flat faces move along their normals by d, the
    // walls follow (the APK's face move of 6.6, one face after the other; each face is found again by its normal and point) ----
    private fun offsetFacesSolid(mesh: Long, faces: List<DoubleArray>, d: Double): Long {
        if (d == 0.0) return SsNative.retain(mesh)
        var m = SsNative.retain(mesh)
        for (f in faces) {
            val n = doubleArrayOf(f[4], f[5], f[6]); val p = doubleArrayOf(f[1], f[2], f[3])
            val count = (SsFaces.triFaces(m).maxOrNull() ?: -1) + 1
            val face = (0 until count).minByOrNull { fi ->
                val info = SsFaces.faceInfo(m, fi)
                if (info == null || info[7] != 1.0 || info[4] * n[0] + info[5] * n[1] + info[6] * n[2] < 0.999) Double.MAX_VALUE
                else abs(n[0] * (info[1] - p[0]) + n[1] * (info[2] - p[1]) + n[2] * (info[3] - p[2]))
            } ?: run { SsNative.free(m); return 0L }
            val mv = DoubleArray(16).also { it[0] = 1.0; it[5] = 1.0; it[10] = 1.0; it[15] = 1.0; it[12] = n[0] * d; it[13] = n[1] * d; it[14] = n[2] * d }
            val r = SsMove.moveFace(m, face, mv, false)
            SsNative.free(m)
            if (r[0] == 0L) return 0L
            m = r[0]
        }
        return m
    }

    private class Of(val body: Extruder.Body) {
        val faces = mutableListOf<DoubleArray>()  // faceInfo of each picked face
        var d = 0.5; var preview: Extruder.Body? = null; var working = false; var pending = false; var err = ""
    }
    private var of by mutableStateOf<Of?>(null)

    private fun startOffsetFace(b: Extruder.Body, fi: Int) {
        val info = SsFaces.faceInfo(b.mesh, fi)
        if (info == null || info[7] != 1.0) { toast("Pick a flat face"); return }
        val o = Of(b)
        o.faces.add(info)
        of = o
        selFace = -1; face = null
        toast("Offset Face · tap more faces to add them, set the distance, Apply")
        ofPreview(o)
    }

    private fun ofDrop() { val o = of ?: return; of = null; o.preview?.let { SsNative.free(it.mesh) }; o.preview = null }

    /** A tap on the body while Offset Face is open adds or removes a face (web: tap faces of the body). */
    private fun ofTap(o: Of, x: Double, y: Double): Boolean {
        val hit = pickAt(x, y) ?: return false
        if (hit.body !== o.body) return false
        val info = SsFaces.faceInfo(o.body.mesh, hit.face) ?: return true
        if (info[7] != 1.0) { toast("Pick a flat face"); return true }
        val same = o.faces.indexOfFirst { abs(it[1] - info[1]) + abs(it[2] - info[2]) + abs(it[3] - info[3]) < 1e-6 }
        if (same >= 0) o.faces.removeAt(same) else o.faces.add(info)
        ofPreview(o)
        return true
    }

    private fun ofPreview(o: Of) {
        if (o.working) { o.pending = true; return }
        if (o.faces.isEmpty()) { o.preview?.let { SsNative.free(it.mesh) }; o.preview = null; redraw(); return }
        o.working = true
        val mesh = SsNative.retain(o.body.mesh); val faces = o.faces.toList(); val d = o.d
        redraw()
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val m = offsetFacesSolid(mesh, faces, d)
            SsNative.free(mesh)
            timeLog("Offset Face preview", t0)
            runOnUiThread {
                o.working = false
                if (of !== o) { if (m != 0L) SsNative.free(m); return@runOnUiThread }
                o.preview?.let { SsNative.free(it.mesh) }
                o.preview = if (m != 0L) Extruder.Body(o.body.id, o.body.name, RV_GREEN, m) else null
                o.err = if (m == 0L) "That offset leaves nothing — make it smaller" else ""
                if (o.pending) { o.pending = false; ofPreview(o) } else redraw()
            }
        }.start()
    }

    private fun ofApply(o: Of) {
        val pv = o.preview ?: return
        if (o.working) { toast("Still working · wait a moment"); return }
        val b = o.body
        if (b !in extruder.bodies) { ofDrop(); redraw(); return }
        val pre = extruder.bodies.toList()
        step("Offset Face")
        replaceBody(b, Extruder.Body(b.id, b.name, b.color, SsNative.retain(pv.mesh)))
        pushFeat("Offset Face", b.id, FeatP.Off(o.faces.map { doubleArrayOf(it[4], it[5], it[6]) to doubleArrayOf(it[1], it[2], it[3]) }, o.d), pre)
        ofDrop()
        toast("Offset ${o.faces.size} face${if (o.faces.size == 1) "" else "s"} by ${FeatRules.fmt(o.d)}")
        redraw()
    }

    @Composable
    private fun OfRows(o: Of) {
        version
        SsFoldHandle(panelHint())
        PRow(PR.FIRST) { Text("Offset Face · ${o.faces.size} face${if (o.faces.size == 1) "" else "s"} · tap faces of the body to add or remove them", color = Ss.fg, fontSize = 13.sp) }
        PRow { FilSlider("Distance", o.d, -10.0, 10.0, 0.1, "%.1f") { o.d = it; ofPreview(o) } }
        if (o.err.isNotEmpty()) PRow { Text(o.err, color = Color(0xFFD32F2F), fontSize = 12.sp) }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Apply", true, { ofApply(o) }, enabled = o.preview != null && !o.working)
                SsChip("Cancel", false, { ofDrop(); redraw() })
            }
        }
    }

    // ---- M9 item 7: Offset Edge (web OE): the selected region's outline (or the face's, sketching on it) offset by d,
    // negative inside, positive outside; Apply adds the new outline to the sketch (own polygon offset, SketchOps.offsetLoop) ----
    private class Oe(val loop: DoubleArray) { var d = -0.3; var out: DoubleArray? = null }
    private var oe by mutableStateOf<Oe?>(null)

    private fun startOffsetEdge() {
        val regs = tools.regions()
        val r = regs.getOrNull(tools.selectedRegion()) ?: regs.singleOrNull() ?: run { toast("Select a sketch shape first"); return }
        val o = Oe(r.loops[0])
        o.out = SketchOps.offsetLoop(o.loop, o.d)
        oe = o
        toast("Offset Edge · negative = inside, positive = outside · Apply adds the new outline to the sketch")
        redraw()
    }

    private fun oeApply(o: Oe) {
        val q = o.out ?: run { toast("That offset leaves nothing — make it smaller"); return }
        step("Offset Edge")
        val n = q.size / 2
        for (i in 0 until n) { val j = (i + 1) % n; SsSketch.addLine(tools.sketch, q[2 * i], q[2 * i + 1], q[2 * j], q[2 * j + 1], 0) }
        oe = null
        toast("Offset outline added · tap inside it to extrude")
        redraw()
    }

    private fun oeBatch(o: Oe): EditorRenderer.Batch? {
        val p = plane ?: return null
        val q = o.out ?: return null
        val w = toWorld(p)
        val n = q.size / 2
        val v = FloatArray(n * 6)
        for (i in 0 until n) { val j = (i + 1) % n; w(q[2 * i], q[2 * i + 1]).copyInto(v, 6 * i); w(q[2 * j], q[2 * j + 1]).copyInto(v, 6 * i + 3) }
        return EditorRenderer.Batch(GLES30.GL_LINES, RV_GREEN, v, size = 2f, depth = false)
    }

    @Composable
    private fun OeRows(o: Oe) {
        version
        SsFoldHandle(panelHint())
        PRow(PR.FIRST) { Text("Offset Edge · the green outline is the offset — negative goes inside, positive outside", color = Ss.fg, fontSize = 13.sp) }
        PRow { FilSlider("Offset", o.d, -10.0, 10.0, 0.1, "%.1f") { o.d = it; o.out = SketchOps.offsetLoop(o.loop, it); redraw() } }
        if (o.out == null) PRow { Text("That offset leaves nothing — make it smaller", color = Color(0xFFD32F2F), fontSize = 12.sp) }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Apply", true, { oeApply(o) }, enabled = o.out != null)
                SsChip("Cancel", false, { oe = null; redraw() })
            }
        }
    }

    // ---- M9 items 12-13: Scale face (web SF: Uniform / Non-uniform %, about the face's centre, the walls follow) and
    // Scale (body; web: Uniform / Non-uniform, Pivot → centre, Copy) ----
    private class Sc(val body: Extruder.Body, val face: DoubleArray?) {  // face: faceInfo, or null for the body
        var uniform = true; val pct = doubleArrayOf(100.0, 100.0, 100.0); var copy = false
        var preview: Extruder.Body? = null; var working = false; var pending = false; var err = ""
    }
    private var sc by mutableStateOf<Sc?>(null)

    private fun startScale(b: Extruder.Body, face: Int) {
        val info = if (face >= 0) SsFaces.faceInfo(b.mesh, face)?.takeIf { it[7] == 1.0 } ?: run { toast("Pick a flat face"); return } else null
        val s = Sc(b, info)
        sc = s
        if (face >= 0) { stDrop(); selFace = -1; this.face = null }
        toast(if (info != null) "Scale face · set the percent, then Apply" else "Scale · set the percent, then Apply")
        redraw()
    }

    private fun scDrop() { val s = sc ?: return; sc = null; s.preview?.let { SsNative.free(it.mesh) }; s.preview = null }

    private fun scMatrix(s: Sc): DoubleArray {
        val p = if (s.uniform) DoubleArray(3) { s.pct[0] } else s.pct
        val f = s.face
        return if (f != null) ScaleRules.face(doubleArrayOf(f[1], f[2], f[3]), doubleArrayOf(f[4], f[5], f[6]), p[0], p[1])
               else ScaleRules.body(XfRules.centre(SsMove.bounds(s.body.mesh) ?: DoubleArray(6)), p[0], p[1], p[2])
    }

    private fun scPreview(s: Sc) {
        if (s.working) { s.pending = true; return }
        s.working = true
        val mesh = SsNative.retain(s.body.mesh); val m = scMatrix(s); val f = s.face
        redraw()
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val res = if (f != null) {
                val count = (SsFaces.triFaces(mesh).maxOrNull() ?: -1) + 1
                val fi = (0 until count).firstOrNull { k -> SsFaces.faceInfo(mesh, k)?.let { abs(it[1] - f[1]) + abs(it[2] - f[2]) + abs(it[3] - f[3]) < 1e-6 } == true } ?: -1
                if (fi < 0) 0L else SsMove.moveFace(mesh, fi, m, false)[0]
            } else SsMove.transform(mesh, m)
            SsNative.free(mesh)
            timeLog(if (f != null) "Scale face preview" else "Scale preview", t0)
            runOnUiThread {
                s.working = false
                if (sc !== s) { if (res != 0L) SsNative.free(res); return@runOnUiThread }
                s.preview?.let { SsNative.free(it.mesh) }
                s.preview = if (res != 0L) Extruder.Body(s.body.id, s.body.name, RV_GREEN, res) else null
                s.err = if (res == 0L) "Operation failed because the resulting body wouldn't be valid" else ""
                if (s.pending) { s.pending = false; scPreview(s) } else redraw()
            }
        }.start()
    }

    private fun scApply(s: Sc) {
        val pv = s.preview ?: run { toast("Set a percent first"); return }
        if (s.working) { toast("Still working · wait a moment"); return }
        val b = s.body
        if (b !in extruder.bodies) { scDrop(); redraw(); return }
        if (s.face != null) {
            step("Scale face")
            replaceBody(b, Extruder.Body(b.id, b.name, b.color, SsNative.retain(pv.mesh)))
            toast("Face scaled")
        } else if (s.copy) {
            step("Scale")
            val made = extruder.copyBody(SsNative.retain(pv.mesh), null)
            extruder.setBodies(extruder.bodies + made)
            SsNative.free(made.mesh)
            toast("Scaled copy made")
        } else {
            step("Scale")
            replaceBody(b, Extruder.Body(b.id, b.name, b.color, SsNative.retain(pv.mesh)))
            toast("Scaled ${b.name}")
        }
        scDrop()
        redraw()
    }

    @Composable
    private fun ScRows(s: Sc) {
        version
        SsFoldHandle(panelHint())
        val face = s.face != null
        PRow(PR.FIRST) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (face) "Scale face" else "Scale · about the body's centre", color = Ss.fg, fontSize = 13.sp)
                SsChip("Uniform", s.uniform, { s.uniform = true; scPreview(s) })
                SsChip("Non-uniform", !s.uniform, { s.uniform = false; scPreview(s) })
                if (!face) SsChip("Copy", s.copy, { s.copy = !s.copy; redraw() })
            }
        }
        val names = if (s.uniform) listOf("Scale %") else if (face) listOf("Width %", "Height %") else listOf("X %", "Y %", "Z %")
        for ((k, n) in names.withIndex()) PRow { FilSlider(n, s.pct[k], 1.0, 300.0, 1.0, "%.0f") { s.pct[k] = ScaleRules.clampPct(it); scPreview(s) } }
        if (s.err.isNotEmpty()) PRow { Text(s.err, color = Color(0xFFD32F2F), fontSize = 12.sp) }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Apply", true, { scApply(s) }, enabled = s.preview != null && !s.working)
                SsChip("Cancel", false, { scDrop(); redraw() })
            }
        }
    }

    // ---- M9-C: debug overlay (debug builds only: the native editor is not in the release APK): frame time (the last
    // frame's draw, and the time between frames when the view moves), memory (Java heap, native heap, the system's free
    // memory) and the last SSTIME timing, refreshed twice a second ----
    private var debugOverlay by mutableStateOf(true)
    private var overlayText by mutableStateOf("")

    @Composable
    private fun DebugOverlay() {
        LaunchedEffect(Unit) {
            val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            val mi = android.app.ActivityManager.MemoryInfo()
            while (true) {
                val rt = Runtime.getRuntime()
                am.getMemoryInfo(mi)
                overlayText = DebugRules.text(renderer.drawMs, renderer.frameGapMs, (rt.totalMemory() - rt.freeMemory()) / 1048576.0,
                    android.os.Debug.getNativeHeapAllocatedSize() / 1048576.0, mi.availMem / 1048576.0, lastTiming)
                kotlinx.coroutines.delay(500)
            }
        }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopStart) {
            Text(overlayText, fontSize = 11.sp, color = Color.White, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                modifier = Modifier.padding(start = 8.dp, top = 104.dp).background(Color(0xB0000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp))
        }
    }

    // ---- M9 item 8: reference image (one at a time, on the plane it was placed on; not in Undo or the .ss file) ----
    private class RefImg(val bitmap: android.graphics.Bitmap, val plane: SketchPlane, val page: Int = -1) {
        var size = 100.0; var du = 0.0; var dv = 0.0; var opacity = 0.6; var hidden = false
    }
    private var refImg by mutableStateOf<RefImg?>(null)
    private var imgPanel by mutableStateOf(false)

    private fun placeImage(bm: android.graphics.Bitmap) {
        val p = plane ?: run { toast("Pick a sketch plane first"); return }
        refImg = RefImg(bm, p)
        imgPanel = true
        toast("Reference image placed on the sketch plane · set its size and position")
        redraw()
    }

    // A PDF drawing as the reference: one page at a time, at its true paper size (1 mm on paper = 1 mm), its middle on the
    // plane's origin; it stays open, so the next plane gets its own page.
    private var refPages = 0
    private val refFile get() = java.io.File(cacheDir, "reference.pdf")
    private fun openRefPdf(s: java.io.InputStream) {
        refFile.outputStream().use { s.copyTo(it) }
        refPages = pdf { it.pageCount }
        placePage(0)
    }
    private fun <T> pdf(f: (android.graphics.pdf.PdfRenderer) -> T): T =
        android.os.ParcelFileDescriptor.open(refFile, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> android.graphics.pdf.PdfRenderer(fd).use(f) }
    private fun placePage(k: Int) {
        val pl = plane ?: run { toast("Pick a sketch plane first"); return }
        val i = k.coerceIn(0, refPages - 1)
        val old = refImg
        refImg = pdf { d ->
            d.openPage(i).use { pg ->
                val s = REF_PX.toDouble() / max(pg.width, pg.height)
                val bm = android.graphics.Bitmap.createBitmap((pg.width * s).roundToInt(), (pg.height * s).roundToInt(), android.graphics.Bitmap.Config.ARGB_8888)
                bm.eraseColor(android.graphics.Color.WHITE)
                pg.render(bm, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                RefImg(bm, pl, i).also { r -> r.size = RefImageRules.paperMm(pg.width); old?.let { r.opacity = it.opacity } }
            }
        }
        imgPanel = true
        toast("Page ${i + 1} of $refPages on the sketch plane at its true size")
        redraw()
    }

    /** The picture's corners on its plane, centred at (du, dv), [size] mm wide, its height by the picture's shape. */
    private fun imgCorners(r: RefImg): FloatArray {
        val out = FloatArray(12)
        for ((k, uv) in RefImageRules.cornersUv(r.bitmap.width, r.bitmap.height, r.size, r.du, r.dv).withIndex())
            r.plane.toWorld(uv[0], uv[1], -0.01).let { for (d in 0..2) out[3 * k + d] = it[d].toFloat() }
        return out
    }

    @Composable
    private fun ImgRows(r: RefImg) {
        version
        SsFoldHandle(panelHint())
        if (r.page >= 0) PRow(PR.FIRST) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SsChip("‹ Page", false, { placePage(r.page - 1) })
                SsChip("Page ${r.page + 1} / $refPages", true, {
                    keypad = Keypad("PAGE", r.page + 1.0, null, unit = "") { t ->
                        val v = t.trim().toDoubleOrNull()?.toInt()
                        if (v == null || v < 1 || v > refPages) "1 to $refPages" else { placePage(v - 1); null }
                    }
                })
                SsChip("Page ›", false, { placePage(r.page + 1) })
                if (r.plane !== plane && plane != null) SsChip("Bring here", false, { placePage(r.page) })
            }
        }
        PRow(if (r.page >= 0) PR.OTHER else PR.FIRST) { FilSlider("Size", r.size, 1.0, 1000.0, 1.0, "%.0f") { r.size = it; redraw() } }
        PRow { FilSlider("Move across", r.du, -500.0, 500.0, 0.5, "%.1f") { r.du = it; redraw() } }
        PRow { FilSlider("Move up", r.dv, -500.0, 500.0, 0.5, "%.1f") { r.dv = it; redraw() } }
        PRow { FilSlider("Opacity", r.opacity, 0.05, 1.0, 0.05, "%.2f") { r.opacity = it; redraw() } }
        PRow(PR.ACT) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Done", true, { imgPanel = false; redraw() })
                SsChip(if (r.hidden) "Show image" else "Hide image", false, { r.hidden = !r.hidden; redraw() })
                SsChip("Remove image", false, { refImg = null; imgPanel = false; toast("Image removed"); redraw() })
            }
        }
    }

    // ---- M9 items 20-23: DXF import / paste (LINE, LWPOLYLINE, ARC, CIRCLE), DXF drawing out, Gestures & help, Keep sketch ----
    private var pasteDxf by mutableStateOf<String?>(null)
    private var helpOpen by mutableStateOf(false)
    private val keepSketch0 by lazy { prefs.getBoolean(KEEP_SKETCH, true) }
    private var keepSketchSet: Boolean? = null
    private var keepSketch: Boolean
        get() = keepSketchSet ?: keepSketch0
        set(v) { keepSketchSet = v }
    private class Dx(val d: DxfRules.Drawing) { var mode = DxfRules.ONE_TO_ONE; var centred = true; val lines = mutableListOf<Int>(); val circles = mutableListOf<Int>() }
    private var dx by mutableStateOf<Dx?>(null)

    /** web importDxf: the drawing is put on the sketch plane (Top when there is none), 1 : 1 and centred; the panel changes it. */
    private fun importDxf(text: String) {
        val (d, skipped) = DxfRules.parse(text)
        if (d.empty) { toast("Import failed: no LINE, LWPOLYLINE, ARC or CIRCLE found"); return }
        if (plane == null) pickPlane(SsView.TOP)
        if (!tools.onSketch) setTool(SketchTools.LINE)
        step("Import DXF")
        val x = Dx(d)
        dx = x
        dxPlace(x)
        toast("Imported drawing on the ${plane?.name ?: "Top"} plane" + if (skipped > 0) " · $skipped other item${if (skipped == 1) "" else "s"} skipped" else "")
    }

    private fun dxPlace(x: Dx) {
        for (id in x.lines) SsSketch.removeLine(tools.sketch, id)
        for (id in x.circles) SsSketch.removeCircle(tools.sketch, id)
        x.lines.clear(); x.circles.clear()
        val d = x.d.placed(DxfRules.scale(x.mode, x.d), x.centred)
        for (g in d.segs) SsSketch.addLine(tools.sketch, g[0], g[1], g[2], g[3], 0).takeIf { it != 0 }?.let { x.lines.add(it) }
        for (c in d.circles) SsSketch.addCircle(tools.sketch, c[0], c[1], c[2], 0).takeIf { it != 0 }?.let { x.circles.add(it) }
        redraw()
    }

    @Composable
    private fun DxRows(x: Dx) {
        version
        SsFoldHandle(panelHint())
        PRow(PR.FIRST) { Text("Imported drawing · ${x.d.segs.size} lines, ${x.d.circles.size} circles · set its size, then Use as sketch", color = Ss.fg, fontSize = 13.sp) }
        PRow {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((m, n) in DxfRules.SCALE_NAMES.withIndex()) SsChip(n, x.mode == m, { x.mode = m; dxPlace(x) })
                SsChip("Centred", x.centred, { x.centred = !x.centred; dxPlace(x) })
            }
        }
        PRow(PR.ACT) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Use as sketch", true, { dx = null; toast("Drawing kept in the sketch · tap inside a closed shape to extrude"); redraw() })
                SsChip("Extrude all", false, { dx = null; val r = tools.regions(); if (r.isEmpty()) toast("No closed shapes to extrude") else extrudeNow(r.indices.toList()) })
                SsChip("Cancel", false, { for (id in x.lines) SsSketch.removeLine(tools.sketch, id); for (id in x.circles) SsSketch.removeCircle(tools.sketch, id); dx = null; redraw() })
            }
        }
    }

    @Composable
    private fun PasteDxfDialog() {
        AlertDialog(onDismissRequest = { pasteDxf = null },
            title = { Text("Paste DXF text") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Open the .dxf in any text app, copy everything, paste it here. (For phones where the file picker is blocked.)", fontSize = 13.sp, color = Color(0xFF6B7280))
                    OutlinedTextField(pasteDxf ?: "", { pasteDxf = it }, modifier = Modifier.heightIn(min = 120.dp, max = 240.dp), label = { Text("DXF text") })
                }
            },
            confirmButton = { TextButton(onClick = { val t = pasteDxf ?: ""; pasteDxf = null; importDxf(t) }, Modifier.heightIn(min = 48.dp)) { Text("Import") } },
            dismissButton = { TextButton(onClick = { pasteDxf = null }, Modifier.heightIn(min = 48.dp)) { Text("Cancel") } })
    }

    // ---- AI-0 (owner 2026-11-24): Gemma 4 E2B on the Qualcomm NPU, one tool createBox. Debug builds only. ----
    private var aiOpen by mutableStateOf(false)
    private var aiState by mutableStateOf("idle")
    private var aiError by mutableStateOf("")
    private var aiBusy by mutableStateOf(false)
    private var aiAccess by mutableStateOf(false)
    private var aiLog by mutableStateOf(listOf<String>())
    private var aiInput by mutableStateOf("Make a box 40 mm wide, 30 mm deep and 20 mm high")
    private var aiClient: AiClient? = null
    private var aiDiag by mutableStateOf("")
    private var aiSet by mutableStateOf(com.solidsketchapp.app.ai.AiNpuSets.MAVEN)
    private var aiDiagOpen by mutableStateOf(true)
    private var aiProgress by mutableStateOf(-1)

    // ---- Genie NPU model (owner 2026-12-09: loads by itself, no /genie to type) ----
    private val aiGenieBundle by lazy { com.solidsketchapp.app.ai.AiModel.isGenieBundle(com.solidsketchapp.app.ai.AiModel.inApk(this)) }
    /** idle, unpacking, extracting, loading, ready, failed */
    private var aiGenieState by mutableStateOf("idle")
    private var aiGenieProgress by mutableStateOf(-1)
    private var aiGenieLog by mutableStateOf("")
    /** The complete failure text (header, versions, error, all steps + Genie log of both tries); the Copy button uses it once a load failed. */
    private var aiGenieFull by mutableStateOf("")
    private fun aiGenieFullText(): String = aiGenieFull.ifEmpty { aiGenieSummary() + "\n" + aiGenieLog + "\n" + aiGenieError }
    /** QAIRT build numbers of the ctx bin(s), libGenie and the QNN libs: from the files themselves, not from the file names. */
    private fun aiGenieVersions(d: java.io.File, cfgText: String?): String {
        val nl = java.io.File(applicationInfo.nativeLibraryDir)
        fun one(f: java.io.File) = "${f.name} " + (com.solidsketchapp.app.ai.AiGenie.qairtVersions(f).joinToString("/").ifEmpty { "no version string" }) + " sha256 " +
            (try { java.security.MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }.take(12) } catch (_: Exception) { "?" })
        val bins = d.listFiles { f -> f.name.endsWith(".bin") && !f.name.startsWith("lora-") }.orEmpty().sortedBy { it.name }.map { it.name + " " + com.solidsketchapp.app.ai.AiGenie.qairtVersions(it).joinToString("/").ifEmpty { "no version string" } }
        return "ctx " + bins.joinToString("; ").ifEmpty { "none" } + " | " + listOf("libGenie.so", "libQnnHtp.so", "libQnnSystem.so", "libQnnHtpV79Stub.so", "libQnnHtpNetRunExtensions.so")
            .joinToString("; ") { n -> java.io.File(nl, n).takeIf { it.exists() }?.let { one(it) } ?: "$n MISSING" }
    }
    private var aiGenieError by mutableStateOf("")
    private val aiGenieRunning = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun aiGenieStep(line: String) { val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        synchronized(aiGenieRaw) { aiGenieRaw.append("$t $line\n") }   // complete and in order even before the UI thread has caught up
        runOnUiThread { aiGenieLog += "$t $line\n" }; android.util.Log.i("SsAi", "genie: $line") }
    private val aiGenieRaw = StringBuilder()
    /** The Genie bundle loads by itself: on the first AI use / a few seconds after the app opens (background thread, never the UI thread). */
    private fun aiGenieAuto() {
        if (!AiTool.ENABLED || !aiGenieBundle || aiFakeModel != null || aiRemote != null) return
        if (com.solidsketchapp.app.ai.AiGenieRoute.shouldAutoStart(true, aiGenieState, aiGenieRunning.get())) aiGenieRun(listOf("genie", "3", "all")) { ok, d -> android.util.Log.i("SsAi", "genie auto: $ok $d") }
    }
    /** One line that names the failing step (the Model screen shows it, Copy diagnostics includes it). */
    /** lib/arm64-v8a as installed: the app's native-lib folder, plus the lib/ entries of the base and split APKs (a split APK keeps its libs inside the split). */
    private fun aiLibListing(): String {
        val inApks = (listOf(applicationInfo.sourceDir) + (applicationInfo.splitSourceDirs ?: emptyArray())).joinToString("; ") { p ->
            try { java.util.zip.ZipFile(p).use { z -> java.io.File(p).name + ": " + z.entries().asSequence().filter { it.name.startsWith("lib/") }.joinToString(", ") { "${it.name.removePrefix("lib/")} ${it.size}" }.ifEmpty { "no lib/" } } }
            catch (e: Exception) { java.io.File(p).name + ": unreadable" } }
        return "nativeLibraryDir ${applicationInfo.nativeLibraryDir}: ${com.solidsketchapp.app.ai.AiGenie.libListing(java.io.File(applicationInfo.nativeLibraryDir))} | in APKs: $inApks"
    }
    private fun aiGenieSummary(): String {
        val libs = listOf("libGenie.so", "libss_genie.so", "libQnnHtpNetRunExtensions.so", "libQnnHtp.so", "libQnnHtpV79Stub.so", "libQnnHtpV79Skel.so", "libQnnSystem.so").joinToString(", ") { n -> "$n ${if (java.io.File(applicationInfo.nativeLibraryDir, n).exists()) "present" else "MISSING"}" }
        return "Genie bundle: state $aiGenieState${if (aiGenieProgress >= 0) " $aiGenieProgress %" else ""} · $libs · SsGenie.available=${com.solidsketchapp.app.ai.SsGenie.available}"
    }
    private fun aiGenieRun(args: List<String>, done: (Boolean, String) -> Unit) {
        if (!aiGenieRunning.compareAndSet(false, true)) { done(false, "genie: already running"); return }
        aiGenieState = "unpacking"; aiGenieProgress = -1; aiGenieLog = ""; aiGenieFull = ""; synchronized(aiGenieRaw) { aiGenieRaw.setLength(0) }
        Thread {
            val d = java.io.File(filesDir, args.getOrNull(0) ?: "genie")
            var cf = java.io.File(d, "genie_config.json")
            // the phone APK (apk-genie): the bundle genie.tar comes as the packed model (parts + sha256), unpacked once here
            val bundle = com.solidsketchapp.app.ai.AiModel.inApk(this@EditorActivity)?.takeIf { it.name.endsWith(".tar") }
            val tu = System.currentTimeMillis()
            aiGenieStep("route: Genie bundle ${bundle?.name} (${bundle?.parts?.size} parts), LiteRT-LM not used")
            val unpackErr = if (!cf.exists() && bundle != null) try {
                aiGenieStep("step 1 copy + sha256 check of ${bundle.name} (once; skipped when already checked)")
                val t = com.solidsketchapp.app.ai.AiModel.ensure(this@EditorActivity, bundle) { dn, tot -> runOnUiThread { aiGenieProgress = (dn * 100 / tot).toInt() } }
                aiGenieStep("step 1 ok: $t")
                runOnUiThread { aiGenieState = "extracting"; aiGenieProgress = -1 }
                aiGenieStep("step 2 unpack the bundle into ${d.path}")
                com.solidsketchapp.app.ai.AiTar.extract(java.io.File(t), d)
                aiGenieStep("step 2 ok: genie_config.json ${if (java.io.File(d, "genie_config.json").exists()) "found" else "NOT found"}"); null
            } catch (e: Exception) { aiGenieStep("FAILED at the unpack: ${e.message}"); "bundle: ${e.message}" } else { aiGenieStep("steps 1-2 skipped: already unpacked in ${d.path}"); null }
            runOnUiThread { aiGenieState = "loading" }
            val unpackMs = System.currentTimeMillis() - tu
            if (!cf.exists()) java.io.File(d, args.getOrNull(3) ?: "genie_config.json").takeIf { it.exists() }?.let { cf = it }
            val roles = listOf("worker", "retry", "judge", "plan").filter { java.io.File(d, "lora-$it.bin").exists() }
            val t0 = System.currentTimeMillis()
            val cfg = if (cf.exists() && unpackErr == null) try {
                java.io.File(d, com.solidsketchapp.app.ai.AiGenie.EXT_FILE).takeIf { !it.exists() }?.writeText(com.solidsketchapp.app.ai.AiGenie.EXT_JSON)
                com.solidsketchapp.app.ai.AiGenie.config(cf.readText(), d.path, roles) } catch (e: Exception) { null } else null
            val gone = cfg?.let { com.solidsketchapp.app.ai.AiGenie.missingFiles(it) }.orEmpty()
            aiGenieStep("step 3a bundle files: ${if (cfg == null) "config unreadable" else if (gone.isEmpty()) "all present" else "MISSING " + gone.joinToString()}")
            val verText = try { aiGenieVersions(d, cfg) } catch (e: Exception) { "versions unreadable: ${e.message}" }
            aiGenieStep("QAIRT versions: $verText")
            // owner 2026-12-11 12:33 UTC: the whole Genie log of every try goes to the file, not only a digest
            val genieAll = StringBuilder()
            fun keepLog(label: String) { genieAll.append("===== genie log, $label =====\n").append(com.solidsketchapp.app.ai.SsGenie.nLog().trimEnd('\n')).append('\n') }
            val why = when {
                unpackErr != null -> unpackErr
                !com.solidsketchapp.app.ai.SsGenie.available -> "libss_genie.so missing (no third_party/genie at build time)"
                !cf.exists() -> "no ${cf.path}"
                cfg == null -> "genie_config.json could not be read"
                gone.isNotEmpty() -> "bundle file missing: " + gone.joinToString()
                !com.solidsketchapp.app.ai.SsGenie.load(cfg) -> {
                    // try 2 (one install, two tests): the lora block exactly as the build wrote it (empty adapters list + alpha tensor),
                    // because the context binary has LoRA graph nodes (lora_alpha, loraA/loraB) and Genie may want the block
                    val e1 = com.solidsketchapp.app.ai.SsGenie.nLastError()
                    aiGenieStep("step 3 try 1 (no lora block) failed: $e1"); keepLog("try 1 (no lora block)")
                    com.solidsketchapp.app.ai.AiGenie.logDigest(com.solidsketchapp.app.ai.SsGenie.nLog(), 30).forEach { aiGenieStep("genie log try 1: $it") }
                    val cfg2 = com.solidsketchapp.app.ai.AiGenie.config(cf.readText(), d.path, roles, keepEmptyLora = true)
                    val r2 = if (cfg2 == cfg) e1 else { val ok2 = com.solidsketchapp.app.ai.SsGenie.load(cfg2); keepLog("try 2 (lora block as built)")
                        if (ok2) null else "try 1 (no lora block): $e1; try 2 (lora block as built): ${com.solidsketchapp.app.ai.SsGenie.nLastError()}" }
                    if (r2 == null || !com.solidsketchapp.app.ai.AiGenie.triesHelp(e1)) r2 else {
                        // owner 2026-12-11: config-only tries 3+ in this same launch (base.apk only, no 5 GB download), each logged
                        com.solidsketchapp.app.ai.AiGenie.logDigest(com.solidsketchapp.app.ai.SsGenie.nLog(), 30).forEach { aiGenieStep("genie log try 2: $it") }
                        val tried = mutableListOf<String>(); var good: String? = null
                        for ((i, v) in com.solidsketchapp.app.ai.AiGenie.variants(cfg).withIndex()) {
                            val n = i + 3
                            val okN = com.solidsketchapp.app.ai.SsGenie.load(v.second); keepLog("try $n (${v.first})")
                            if (okN) { good = v.first; aiGenieStep("step 3 try $n (${v.first}): OK, Genie loaded"); break }
                            val e = com.solidsketchapp.app.ai.SsGenie.nLastError(); tried += "try $n (${v.first}): $e"
                            aiGenieStep("step 3 try $n (${v.first}) failed: $e")
                            com.solidsketchapp.app.ai.AiGenie.logDigest(com.solidsketchapp.app.ai.SsGenie.nLog(), 30).forEach { aiGenieStep("genie log try $n: $it") }
                        }
                        if (good != null) null else r2 + "; " + tried.joinToString("; ")
                    }
                }
                else -> null
            }
            val ms = System.currentTimeMillis() - t0
            aiGenieStep(if (why == null) "step 3 Genie load ok in $ms ms" else "FAILED at step 3 (Genie runtime): $why")
            if (com.solidsketchapp.app.ai.SsGenie.available && why != null && unpackErr == null) {
                // the whole Genie log (every line, none cut) goes to files/genie_failure.txt, to logcat (SsAi) and into the screen log
                val full = com.solidsketchapp.app.ai.AiGenie.failureReport(why, com.solidsketchapp.app.ai.SsGenie.nLog(), aiLibListing())
                try { java.io.File(filesDir, "genie_failure.txt").writeText(full) } catch (_: Exception) {}
                full.lines().chunked(40).forEach { c -> android.util.Log.i("SsAi", "genie failure:\n" + c.joinToString("\n")) }
                com.solidsketchapp.app.ai.AiGenie.logDigest(com.solidsketchapp.app.ai.SsGenie.nLog(), 30).forEach { aiGenieStep("genie log: $it") }
            }
            if (why != null || genieAll.isNotEmpty()) {
                // owner 2026-12-11 12:33 UTC: one file with every line: the steps, Genie's log of every try, and this app's own logcat
                // (QnnDsp / adsprpc / Genie lines from the NPU side). The screen and Copy keep the short form; the file is the whole.
                val steps = synchronized(aiGenieRaw) { aiGenieRaw.toString() }
                val logcat = try {
                    val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "--pid=${android.os.Process.myPid()}").redirectErrorStream(true).start()
                    val t = p.inputStream.bufferedReader().readText(); p.waitFor(); t } catch (e: Exception) { "logcat unreadable: ${e.message}" }
                val err = why ?: "loaded on a later try (see steps)"
                aiGenieFull = com.solidsketchapp.app.ai.AiGenie.fullLog(aiGenieSummary(), steps, err, verText)
                val (name, bytes) = com.solidsketchapp.app.ai.AiGenie.logFile(com.solidsketchapp.app.ai.AiGenie.fullLog(aiGenieSummary(), steps, err, verText, genieAll.toString(), logcat))
                val saved = downloadsSave(name, if (name.endsWith(".gz")) "application/gzip" else "text/plain", bytes)
                aiGenieStep("full log: $saved (${bytes.size / 1024} KB, ${genieAll.count { it == '\n' }} genie lines, ${logcat.count { it == '\n' }} logcat lines)")
            }

            runOnUiThread {
                aiGenieRunning.set(false); aiGenieState = if (why == null) "ready" else "failed"
                if (why != null) aiGenieError = why
                val mi = android.app.ActivityManager.MemoryInfo().also { (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it) }
                val ram = "app PSS ${android.os.Debug.getPss() / 1024} MB, phone free ${mi.availMem shr 20} of ${mi.totalMem shr 20} MB"
                aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Bot((if (why != null) "NPU team not loaded: $why" else
                    "NPU team ready: Genie load ${ms} ms, seats chat=plan, worker, retry, judge (adapters ${roles.ifEmpty { listOf("none") }}). Ask for a team task now.") +
                    "\nunpack ${if (bundle == null) "no bundle" else "${unpackMs / 1000} s"} · $ram"))
                if (why != null) { aiGenieLog += aiGenieSummary() + "\n"; done(false, "genie not loaded: $why") } else {
                    // the bundle's own window (8192 for the full stage 2 Genie build): the prompt is fitted to it, not to 4096
                    com.solidsketchapp.app.ai.AiGenie.contextSize(cf.readText()).takeIf { it > 0 }?.let { aiCtx = it }
                    val g = com.solidsketchapp.app.ai.AiGenie(com.solidsketchapp.app.ai.SsGenie, roles)
                    // owner: no adb on the phone, so every NPU turn is printed in the chat (seat, swap µs, ms, tok/s, errors)
                    g.onTurn = { t -> runOnUiThread { aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Bot(t.line())) } }
                    val lm = com.solidsketchapp.app.ai.AiLlama(g, roles.map { com.solidsketchapp.app.ai.AiLlama.Role.valueOf(it.uppercase()) }, systemTurn = true)
                    val main = aiFakeModel ?: aiModel()
                    aiLlama = lm; aiTeamTries = args.getOrNull(1)?.toIntOrNull()
                    // owner 2026-12-12: no connected LiteRT service (Genie bundle) -> every seat on Genie, plain chat too
                    val mainOk = aiClient?.connected == true || (aiFakeModel != null && aiFakeModel !is com.solidsketchapp.app.ai.AiLlama)
                    aiFakeModel = com.solidsketchapp.app.ai.AiLlama.team(main, lm, liaisonToo = args.getOrNull(2) == "all", mainUsable = mainOk)
                    done(true, "genie loaded in $ms ms: ${d.name}, adapters $roles")
                }
            }
        }.start()
    }

    private fun aiStart() {
        if (!AiTool.ENABLED) return
        aiSet = com.solidsketchapp.app.ai.AiNpuSets.current(this)
        val c = aiClient ?: AiClient(this) { b ->
            aiState = b.getString("state") ?: "idle"; aiError = b.getString("error") ?: ""
            aiProgress = b.getInt("progress", -1)
            aiPacked = b.getBoolean("packed", aiPacked); aiVision = b.getBoolean("vision", aiVision)
            b.getInt("ctx", -1).let { if (it > 0) aiCtx = it }
            b.getString("diag")?.let { if (it.isNotEmpty()) aiDiag = it }
        }.also { aiClient = it }
        c.onNote = { n -> aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Bot("NPU: the turn failed with the grammar / greedy sampler, sent again with the plain defaults (now off for this session). ${n.take(400)}")) }
        if (!aiGenieBundle) c.start()  // a Genie bundle never goes to the LiteRT-LM loader (its load() throws and set the red failed state)
        if (aiGenieBundle) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ aiGenieAuto() }, 8000)  // after the editor is up; the work runs on its own thread
        // SKILLS-LOOP 1.2: the built-in skills to filesDir (keeps the learned rules)
        Thread { val line = try { com.solidsketchapp.app.ai.AiSkills.install(this) } catch (t: Throwable) { "skills install failed: ${t.message}" }
            android.util.Log.i("SsAi", line); aiSkillsLine = line }.start()
    }

    /** The model's context (tokens) as the :ai process measured it; -1 until known. */
    @Volatile private var aiCtx = -1
    @Volatile private var aiSkillsLine = ""
    /** owner 2026-12-17: every skill is OFF by default ("aiSkillsOn" starts empty; the old "aiSkillsOff" is not read). A skill
     *  the user switches on on the AI skills screen stays on for every request. */
    private fun aiSkillsOn(): Set<String> = prefs.getStringSet("aiSkillsOn", emptySet()) ?: emptySet()
    /** The skills a request may use: all of them; one that is off is turned on for this request only (chosen for it, or
     *  load_skill / read_skill) and goes off again when the request's last model session closes ([aiSkillsNow]). */
    private fun aiSkillsAll() = com.solidsketchapp.app.ai.AiSkills.forRequest(com.solidsketchapp.app.ai.AiSkills.all(this), aiSkillsOn())
    /** The skills on for the request running now (owner 2026-12-17), and the model sessions still open for it. */
    @Volatile private var aiSkillsNow: Set<String> = emptySet()
    /** The skills still loaded when unload_skill reopens a session (its close would turn every skill off; the open puts these back). */
    @Volatile private var aiSkillsKeep: Set<String>? = null
    private val aiOpenSessions = java.util.Collections.synchronizedSet(HashSet<String>())
    private fun aiSkillsTurnOn(names: Collection<String>) {
        if (names.isEmpty()) return
        aiSkillsNow = aiSkillsNow + names
        android.util.Log.i("SsAi", "skills on for this request: ${aiSkillsNow.joinToString(", ")}")
        runOnUiThread { skillsTick++ }
    }
    /** Every session of the request closed: the skills it turned on go off (their text left the model's context with it). */
    private fun aiSkillsTurnOffIfIdle() {
        if (aiOpenSessions.isNotEmpty() || aiSkillsNow.isEmpty()) return
        android.util.Log.i("SsAi", "skills off again: ${aiSkillsNow.joinToString(", ")}")
        aiSkillsNow = emptySet(); runOnUiThread { skillsTick++ }
    }

    /** Part C: the visible (or an agent's own) bodies as the model sees them, with [last] and [selected]. */
    private fun aiBodyList(list: List<Extruder.Body>): String {
        fun f(v: Double) = "%.1f".format(java.util.Locale.US, v)
        return AiAgent.bodyList(list.map { b -> val bb = b.bounds
            b.name to "${f(bb[3] - bb[0])} x ${f(bb[4] - bb[1])} x ${f(bb[5] - bb[2])} mm at x ${f((bb[0] + bb[3]) / 2)}, y ${f((bb[1] + bb[4]) / 2)}, z ${f(bb[2])}..${f(bb[5])}" },
            selBody?.name)
    }

    private fun aiFileAccess(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 30) android.os.Environment.isExternalStorageManager()
        else checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun aiAskAccess() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            try { startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (e: Exception) { startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 77)
    }

    /** The tool: a box w × d × h mm, standing on the ground plane, centred; one undo step. */
    private fun aiCreateBox(w: Double, d: Double, h: Double): String {
        if (extruder.busy) return "not added: the editor is busy"
        step("AI: Box")
        val made = extruder.namedBody(SsNative.box(-w / 2, -d / 2, 0.0, w, d, h), "Box")
        extruder.setBodies(extruder.bodies + made)
        SsNative.free(made.mesh)
        redraw()
        return "added ${made.name} (one undo step)"
    }

    private fun aiSend() {
        val c = aiClient ?: return
        val text = aiInput.trim()
        if (text.isEmpty() || aiBusy) return
        aiBusy = true
        aiLog = aiLog + "You: $text"
        Thread {
            val out = try { AiAgent.run(text, { c.ask(it) }, AiHost(text)) }
                catch (e: Throwable) { AiAgent.Outcome.Failed(e.message ?: e.toString(), emptyList()) }
            runOnUiThread {
                aiBusy = false
                aiSkillsTurnOffIfIdle()   // owner 2026-12-17: a skill loaded for this question goes off with its answer
                val st = c.last
                val s = c.stats
                val head = AiTool.statsText("NPU", st.getLong("loadMs"), s?.ttft ?: -1.0, s?.tps ?: -1.0, st.getString("delegate"))
                val calls = out.steps.joinToString("\n") { (if (it.ok) "✓ " else "✗ ") + "${it.call}: ${it.result}" }
                aiLog = aiLog + (head + (if (calls.isEmpty()) "" else "\n$calls") + "\n" + when (out) {
                    is AiAgent.Outcome.Done -> "Model: ${out.answer}"
                    is AiAgent.Outcome.Failed -> "Error: ${out.error}"
                })
                redraw()
            }
        }.start()
    }

    /** AI-1: runs [block] on the UI thread and waits (the agent loop runs on a worker). */
    private fun <T> onUi(block: () -> T): T {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return block()
        val l = java.util.concurrent.CountDownLatch(1)
        var r: Result<T>? = null
        runOnUiThread { r = runCatching(block); l.countDown() }
        l.await()
        return r!!.getOrThrow()
    }

    /** AI-1: the assistant's tools on the editor's bodies. Geometry runs on the worker with the mesh retained; the body list
     *  changes on the UI thread. All changes of one request are one undo step ("AI: <request>"). */
    private inner class AiHost(private val request: String, private val scope: AgentScope? = null, private val record: Boolean = true) : AiAgent.Host {
        override fun beginChange() = onUi {
            if (extruder.busy) error("the editor is busy; try again in a moment")
            // an agent's step is recorded when it finishes (agentDone); a team step by the team (one undo group per step)
            if (scope == null && record) step("AI: " + request.take(40))
        }

        /** AI team: [op].n separate copies of a body, copy k moved by k (its size along the axis + the gap). */
        fun copy(op: com.solidsketchapp.app.ai.AiTeamPlan.Op.Copy): String {
            val (b, m) = take(op.body)
            try {
                val bb = SsMove.bounds(m) ?: error("no bounds")
                val ax = when (op.axis) { 'x' -> 0; 'y' -> 1; else -> 2 }
                val step = bb[3 + ax] - bb[ax] + op.gap
                val names = (1..op.n).map { k ->
                    val t = DoubleArray(3); t[ax] = k * step
                    add(SsMove.transform(m, SsMove.translation(t)), "Copy", "copy $k of \"${b.name}\"").substringAfter("created ").substringBefore(" (")
                }
                return "copied \"${b.name}\" ${op.n} time${if (op.n == 1) "" else "s"} along ${op.axis}: ${names.joinToString()}"
            } finally { SsNative.free(m) }
        }

        /** The bodies this host may use: all visible ones, or an agent's own (its target and what it made). */
        private fun mine(): List<Extruder.Body> = extruder.bodies.filter { !it.hidden && (scope == null || scope.owns(it.id)) }

        /** The visible body called [name] ("last" = the newest), with its mesh retained (free it after use). */
        private fun take(name: String): Pair<Extruder.Body, Long> = onUi {
            if (scope != null && extruder.bodies.any { !it.hidden && it.name.equals(name.trim(), true) && !scope.owns(it.id) })
                error("agent ${scope.agent.n} works only on ${scope.agent.task.target} and the bodies it makes; \"${name.trim()}\" belongs to another task")
            val vis = mine()
            val b = (if (name.equals("last", true)) vis.lastOrNull() else vis.firstOrNull { it.name.equals(name.trim(), true) })
                ?: error("no body \"$name\"; the bodies are ${vis.joinToString { "\"${it.name}\"" }.ifEmpty { "none" }}")
            b to SsNative.retain(b.mesh)
        }

        private fun add(mesh: Long, kind: String, what: String): String {
            if (mesh == 0L) error("$kind could not be made: ${SsNative.lastError()}")
            return onUi {
                val b = extruder.namedBody(mesh, kind)
                extruder.setBodies(extruder.bodies + b)
                SsNative.free(mesh)
                scope?.created?.add(b.id)
                "created \"${b.name}\" ($what)"
            }
        }

        /** [b]'s mesh replaced by [mesh] (same name and colour); [drop] removed too. */
        private fun replace(b: Extruder.Body, mesh: Long, what: String, drop: Extruder.Body? = null): String {
            if (mesh == 0L) error(what.substringBefore(':') + " failed")
            return onUi {
                if (extruder.bodies.none { it.id == b.id }) { SsNative.free(mesh); error("\"${b.name}\" changed meanwhile") }
                scope?.keep(extruder.bodies.first { it.id == b.id }); drop?.let { d -> extruder.bodies.firstOrNull { it.id == d.id }?.let { scope?.keep(it) } }
                extruder.setBodies(extruder.bodies.mapNotNull {
                    when (it.id) { b.id -> Extruder.Body(b.id, b.name, b.color, mesh); drop?.id -> null; else -> it }
                })
                SsNative.free(mesh)
                what
            }
        }

        private fun size(mesh: Long): String {
            val bb = SsMove.bounds(mesh) ?: return "?"
            fun f(v: Double) = "%.1f".format(java.util.Locale.US, v)
            return "${f(bb[3] - bb[0])} x ${f(bb[4] - bb[1])} x ${f(bb[5] - bb[2])} mm at x ${f((bb[0] + bb[3]) / 2)}, " +
                "y ${f((bb[1] + bb[4]) / 2)}, z ${f(bb[2])}..${f(bb[5])}, volume ${f(abs(SsNative.volume(mesh)))} mm3"
        }

        override fun exec(call: AiAgent.Call): String = when (call) {
            is AiAgent.Call.Block -> exec(call.box())
            is AiAgent.Call.Box -> add(SsNative.box(call.x - call.w / 2, call.y - call.d / 2, call.z, call.w, call.d, call.h), "Box",
                "${call.w} x ${call.d} x ${call.h} mm")
            is AiAgent.Call.Cylinder -> add(SsNative.cylinder(call.x, call.y, call.z, call.dia / 2, call.h, 64), "Cylinder",
                "d ${call.dia}, h ${call.h} mm")
            is AiAgent.Call.Sphere -> add(SsNative.sphere(call.x, call.y, call.z, call.dia / 2, 48, 24), "Sphere", "d ${call.dia} mm")
            is AiAgent.Call.Move -> {
                val (b, m) = take(call.body)
                try { replace(b, SsMove.transform(m, SsMove.translation(doubleArrayOf(call.dx, call.dy, call.dz))), "moved \"${b.name}\"") }
                finally { SsNative.free(m) }
            }
            is AiAgent.Call.Rotate -> {
                val (b, m) = take(call.body)
                try {
                    val bb = SsMove.bounds(m) ?: error("no bounds")
                    val c = doubleArrayOf((bb[0] + bb[3]) / 2, (bb[1] + bb[4]) / 2, (bb[2] + bb[5]) / 2)
                    replace(b, SsMove.transform(m, AiGeom.rotationAbout(c, call.axis, call.deg)), "turned \"${b.name}\" ${call.deg} deg about ${call.axis}")
                } finally { SsNative.free(m) }
            }
            is AiAgent.Call.Combine -> {
                val (t, tm) = take(call.target)
                val (u, um) = try { take(call.with) } catch (e: Exception) { SsNative.free(tm); throw e }
                try {
                    if (t.id == u.id) error("target and with are the same body")
                    val op = when (call.op) { "union" -> UbRules.UNION; "subtract" -> UbRules.SUBTRACT; else -> UbRules.INTERSECT }
                    val r = SsNative.booleanOp(tm, um, op)
                    if (r == 0L) error("${call.op} failed: ${SsNative.lastError()}")
                    // as the UI's boolean: an empty result is refused, nothing changes (spot check bushing-047: it crashed the view)
                    if (kotlin.math.abs(SsNative.volume(r)) < 1e-9) { SsNative.free(r); error("the result of ${call.op} is empty (nothing is left); nothing was changed") }
                    replace(t, r, "\"${t.name}\" = ${t.name} ${call.op} ${u.name} (\"${u.name}\" used up)", u)
                } finally { SsNative.free(tm); SsNative.free(um) }
            }
            is AiAgent.Call.Shell -> {
                val (b, m) = take(call.body)
                try {
                    val r = SsMove.shell(m, call.t, null, null)
                    if (r == 0L) error("shell failed: ${SsMove.shellError()}")
                    replace(b, r, "shelled \"${b.name}\" to ${call.t} mm walls")
                } finally { SsNative.free(m) }
            }
            is AiAgent.Call.Delete -> {
                val (b, m) = take(call.body)
                SsNative.free(m)
                onUi { extruder.bodies.firstOrNull { it.id == b.id }?.let { scope?.keep(it) }; extruder.setBodies(extruder.bodies.filter { it.id != b.id }); "deleted \"${b.name}\"" }
            }
            is AiAgent.Call.Calc -> com.solidsketchapp.app.ai.AiCalc.result(call.expr)
            AiAgent.Call.ListBodies -> onUi { aiBodyList(mine()) }
            is AiAgent.Call.Prism, is AiAgent.Call.HexBolt, is AiAgent.Call.HexNut, is AiAgent.Call.Revolve, is AiAgent.Call.Loft, is AiAgent.Call.Sweep -> {
                val (m, kind, what) = com.solidsketchapp.app.ai.AiParts.make(call)!!
                add(m, kind, what)
            }
            is AiAgent.Call.Chamfer, is AiAgent.Call.Thread, is AiAgent.Call.Hole, is AiAgent.Call.CornerHole, is AiAgent.Call.HoleCircle, is AiAgent.Call.Keyway, is AiAgent.Call.Place,
            is AiAgent.Call.Fillet, is AiAgent.Call.Mirror, is AiAgent.Call.LinearPattern, is AiAgent.Call.CircularPattern -> {
                val (b, m) = take(com.solidsketchapp.app.ai.AiParts.changedBody(call))
                try {
                    val (r, what) = com.solidsketchapp.app.ai.AiParts.change(call, m)!!
                    replace(b, r, "\"${b.name}\": $what")
                } finally { SsNative.free(m) }
            }
            is AiAgent.Call.SubtractKeep -> {
                val (t, tm) = take(call.target)
                val (u, um) = try { take(call.with) } catch (e: Exception) { SsNative.free(tm); throw e }
                try {
                    if (t.id == u.id) error("target and with are the same body")
                    val r = SsNative.booleanOp(tm, um, UbRules.SUBTRACT)
                    if (r == 0L) error("subtract failed: ${SsNative.lastError()}")
                    if (kotlin.math.abs(SsNative.volume(r)) < 1e-9) { SsNative.free(r); error("the result of subtract is empty (nothing is left); nothing was changed") }
                    replace(t, r, "\"${t.name}\" = ${t.name} minus ${u.name} (\"${u.name}\" kept)")
                } finally { SsNative.free(tm); SsNative.free(um) }
            }
            is AiAgent.Call.ReadSkill -> com.solidsketchapp.app.ai.AiSkills.read(aiSkillsAll(), call.skill, call.section)
                .also { aiSkillsTurnOn(listOfNotNull(aiSkillsAll().firstOrNull { s -> s.name.equals(call.skill.trim(), true) }?.name)) }
            is AiAgent.Call.LoadSkill -> com.solidsketchapp.app.ai.AiSkills.load(aiSkillsAll(), call.skill)
                .also { aiSkillsTurnOn(listOfNotNull(com.solidsketchapp.app.ai.AiSkills.loadedName(it))) }
            // stage 6 (owner 2026-12-17): the model is done with a skill; AiAgent.run reopens the session without its text
            is AiAgent.Call.UnloadSkill -> { if (call.reopen) aiSkillsKeep = aiSkillsNow - call.skill; aiSkillsNow = aiSkillsNow - call.skill; runOnUiThread { skillsTick++ }; "unloaded: ${call.skill}" }
            is AiAgent.Call.SketchExtrude -> {  // AI plan Phase 1 (the factory's sketch + extrude; not in the model's tool list yet)
                val m = com.solidsketchapp.app.ai.AiParts.sketchExtrude(call)
                if (m == 0L) error("the profile has no closed region")
                if (call.op == "new") add(m, "Extrude", "profile extruded ${call.from}..${call.to} mm") else {
                    val (t, tm) = try { take(call.target) } catch (e: Exception) { SsNative.free(m); throw e }
                    try {
                        val op = when (call.op) { "union" -> UbRules.UNION; "subtract" -> UbRules.SUBTRACT; else -> UbRules.INTERSECT }
                        val r = SsNative.booleanOp(tm, m, op)
                        if (r == 0L) error("${call.op} failed: ${SsNative.lastError()}")
                        if (kotlin.math.abs(SsNative.volume(r)) < 1e-9) { SsNative.free(r); error("the result of ${call.op} is empty (nothing is left); nothing was changed") }
                        replace(t, r, "\"${t.name}\" ${call.op} profile extruded ${call.from}..${call.to} mm")
                    } finally { SsNative.free(tm); SsNative.free(m) }
                }
            }
        }
    }

    // ---- AI agents (owner 2026-12-02): the assistant as a chat that can split a request into agents ----
    private val aiChat = com.solidsketchapp.app.ai.AiChat()
    /** The model is packed in the APK (no file access needed); it reads pictures (both from the :ai process). */
    private var aiPacked by mutableStateOf(com.solidsketchapp.app.ai.AiModel.inApk(this) != null)
    private var aiVision by mutableStateOf(false)

    // "+" in the chat (owner 2026-12-03): Camera, Photos, Files; each attachment a chip above the text box
    private val aiCameraPicker = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) aiAddPicture(bmp, "Camera photo")
    }
    private val aiPhotoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) Thread {
            val bmp = try { contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it) } } catch (e: Throwable) { null }
            runOnUiThread { if (bmp != null) aiAddPicture(bmp, displayName(u) ?: "Photo") else toast("The picture could not be read") }
        }.start()
    }
    private val aiFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) aiAddFile(u) }

    private fun aiAddPicture(bmp: android.graphics.Bitmap, name: String) {
        val small = android.graphics.Bitmap.createScaledBitmap(bmp, 96, (96f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
        val png = java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        aiChat.attachments.add(com.solidsketchapp.app.ai.AiChat.Attachment(com.solidsketchapp.app.ai.AiChat.Attachment.Kind.PICTURE, name, null,
            small.asImageBitmap(), png))
    }

    private val AI_FILE_TYPES = listOf("ss", "dxf", "stl", "step", "stp")
    private fun aiAddFile(u: Uri) {
        val name = displayName(u) ?: "file"
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext == "pdf" || contentResolver.getType(u) == "application/pdf") {  // SKILLS-LOOP 1.4: a drawing
            aiChat.attachments.add(com.solidsketchapp.app.ai.AiChat.Attachment(com.solidsketchapp.app.ai.AiChat.Attachment.Kind.PDF, name, u)); return
        }
        if (ext !in AI_FILE_TYPES) { toast("The assistant reads .pdf drawings and .ss, .dxf, .stl and .step files"); return }
        aiChat.attachments.add(com.solidsketchapp.app.ai.AiChat.Attachment(com.solidsketchapp.app.ai.AiChat.Attachment.Kind.FILE, name, u))
    }

    private fun aiPick(what: String) {
        try {
            when (what) {
                "camera" -> aiCameraPicker.launch(null)
                "photos" -> aiPhotoPicker.launch("image/*")
                else -> aiFilePicker.launch(arrayOf("*/*"))
            }
        } catch (e: Throwable) { toast("Could not open the picker: ${e.message}") }
    }

    /** A file attached in the chat, loaded into the model (worker thread): .ss bodies are added, .stl and .step solids become
     *  bodies, .dxf goes into the sketch. Returns what the request says about it. */
    private fun aiLoadFile(a: com.solidsketchapp.app.ai.AiChat.Attachment): String {
        val name = a.name
        val bytes = (a.uri?.let { contentResolver.openInputStream(it) } ?: error("$name could not be read")).use { it.readBytes() }
        val base = name.substringBeforeLast('.').take(24).ifEmpty { "Part" }
        fun addAll(meshes: List<Long>): String = onUi {
            step("AI: $name")
            val made = meshes.mapIndexed { i, m -> extruder.namedBody(m, if (meshes.size == 1) base else "$base ${i + 1}") }
            extruder.setBodies(extruder.bodies + made)
            for (m in meshes) SsNative.free(m)
            redraw()
            "the file \"$name\" was loaded into the model as ${made.joinToString { "\"${it.name}\"" }}"
        }
        return when (name.substringAfterLast('.').lowercase()) {
            "ss" -> {
                val (list, _) = bodiesOf(SsDoc.decode(bytes).doc)
                addAll(list.map { it.mesh })
            }
            "stl" -> {
                val (vp, tv) = com.solidsketchapp.app.ai.AiFiles.stl(bytes)
                val m = SsFile.body(vp, tv); if (m == 0L) error("$name: not a closed solid")
                addAll(listOf(m))
            }
            "step", "stp" -> {
                val f = java.io.File(cacheDir, "ai-import.step"); f.writeBytes(bytes)
                val ms = SsOcct.stepRead(f.path).toList(); f.delete()
                if (ms.isEmpty()) error("$name: ${SsOcct.lastError()}")
                addAll(ms)
            }
            else -> onUi { importDxf(String(bytes, Charsets.ISO_8859_1)); "the file \"$name\" was loaded as sketch lines (DXF)" }
        }
    }

    /** Emulator: the TEST model (ai/AiScripted, not Gemma): the plan makes one task per listed part, and each agent does what
     *  its task says (spheres, a plate with pins, hollow) or says it cannot (a cross); [think] ms per answer. */
    private fun aiScripted(think: Long) = object : com.solidsketchapp.app.ai.AiAgents.Model {
        val agents = java.util.Collections.synchronizedMap(HashMap<String, com.solidsketchapp.app.ai.AiScripted.Agent>())
        override fun open(id: String, system: String) { if (!id.endsWith("-plan")) agents[id] = com.solidsketchapp.app.ai.AiScripted.Agent(system) }
        override fun send(id: String, text: String): String {
            Thread.sleep(think)
            return if (id.endsWith("-plan")) com.solidsketchapp.app.ai.AiScripted.plan(text) else agents[id]!!.next()
        }
        override fun close(id: String) { agents.remove(id) }
    }

    /** The model line of the chat (owner 2026-12-03): unpacking, loading, ready; Send waits for "ready". */
    private fun aiModelLine(): com.solidsketchapp.app.ai.AiModelLine = if (!aiGenieBundle || aiRemote != null) aiModelLine0() else when {
        aiGenieState == "ready" || aiFakeModel != null && aiGenieState == "ready" -> com.solidsketchapp.app.ai.AiModelLine("Model ready · Gemma 4 E2B on the NPU (Genie, context ${aiCtx.takeIf { it > 0 } ?: 8192})", true)
        aiGenieState == "unpacking" -> com.solidsketchapp.app.ai.AiModelLine("Unpacking the model from the APK (first start only, about 4 GB)… ${aiGenieProgress.coerceAtLeast(0)} %", false, genie = true)
        aiGenieState == "extracting" -> com.solidsketchapp.app.ai.AiModelLine("Unpacking the Genie bundle (first start only)…", false, genie = true)
        aiGenieState == "loading" -> com.solidsketchapp.app.ai.AiModelLine("Loading the model on the NPU (Genie)…", false, genie = true)
        aiGenieState == "failed" -> com.solidsketchapp.app.ai.AiModelLine("The Genie model did not load: ${aiGenieError.lineSequence().firstOrNull() ?: ""} (Model for the diagnostics; Load again retries)", false, true, genie = true)
        aiFakeModel != null -> aiModelLine0()
        else -> com.solidsketchapp.app.ai.AiModelLine("Starting the Genie model…", false, genie = true)
    }
    private fun aiModelLine0(): com.solidsketchapp.app.ai.AiModelLine = when {
        aiRemote != null -> com.solidsketchapp.app.ai.AiModelLine("Model ready · Gemma 4 E2B, CPU build on the PC ($aiRemoteName) · not the NPU", true)
        aiFakeModel != null -> com.solidsketchapp.app.ai.AiModelLine("Model ready · TEST model (scripted, not Gemma: the emulator has no NPU)", true)
        aiState == "copying" -> com.solidsketchapp.app.ai.AiModelLine("Unpacking the model from the APK (first start only)… ${aiProgress.coerceAtLeast(0)} %", false)
        aiState == "loading" -> com.solidsketchapp.app.ai.AiModelLine("Loading the model on the NPU…", false)
        aiState == "ready" -> com.solidsketchapp.app.ai.AiModelLine("Model ready · Gemma 4 E2B on the NPU" + (if (aiVision) " · reads pictures" else " · text only"), true)
        aiState == "failed" -> com.solidsketchapp.app.ai.AiModelLine("The model did not load: ${aiError.lineSequence().firstOrNull() ?: ""} (Model for details)", false, true,
            askFileAccess = !aiPacked && !aiAccess)
        else -> com.solidsketchapp.app.ai.AiModelLine("Starting the model…", false, askFileAccess = !aiPacked && !aiAccess)
    }
    private var aiRunNo = 0
    /** Emulator / tests: a trace of the run (model turns, tool calls, waits) for the user guide. */
    @Volatile private var aiTrace: ((String, org.json.JSONObject) -> Unit)? = null
    /** Emulator recording: the real Gemma CPU build on the PC (hook "ai-remote"); also set as [aiFakeModel]. */
    private var aiRemote: com.solidsketchapp.app.ai.AiRemote? = null
    private var aiRemoteName = ""
    /** Emulator / tests: a scripted model instead of Gemma (no NPU on the emulator). */
    private var aiFakeModel: com.solidsketchapp.app.ai.AiAgents.Model? = null

    /** One agent's share of the model: the bodies it may use (its target, then what it makes) and the originals of the
     *  bodies it changed (retained), so its changes can be one undo step, or taken back when it is cancelled. */
    private inner class AgentScope(val agent: com.solidsketchapp.app.ai.AiAgents.Agent, val target: Set<Int>) {
        val created = HashSet<Int>()
        val orig = LinkedHashMap<Int, Extruder.Body>()
        @Volatile var committed = false
        fun owns(id: Int) = id in target || id in created
        /** Before [b] (pre-existing) changes for the first time, its original is kept. */
        fun keep(b: Extruder.Body) { if (b.id !in created && b.id !in orig) { SsNative.retain(b.mesh); orig[b.id] = b } }
        val changed get() = created.isNotEmpty() || orig.isNotEmpty()
        /** [list] without this agent's changes. */
        fun revert(list: List<Extruder.Body>): List<Extruder.Body> =
            list.filter { it.id !in created }.map { orig[it.id] ?: it } + orig.values.filter { o -> list.none { it.id == o.id } }
        fun release() { for (b in orig.values) SsNative.free(b.mesh); orig.clear() }
    }
    private val aiScopes = HashMap<com.solidsketchapp.app.ai.AiAgents.Agent, AgentScope>()

    private fun aiBodiesText(): String = extruder.bodies.filter { !it.hidden }.joinToString("; ") { b ->
        val bb = b.bounds; fun f(v: Double) = "%.0f".format(java.util.Locale.US, v)
        "${b.name}: ${f(bb[3] - bb[0])} x ${f(bb[4] - bb[1])} x ${f(bb[5] - bb[2])} mm at x ${f((bb[0] + bb[3]) / 2)}, y ${f((bb[1] + bb[4]) / 2)}, z ${f(bb[2])}"
    }

    /** The model's side for the agents: Gemma through the :ai process (one conversation per agent), or the test script. */
    private fun aiModel(): com.solidsketchapp.app.ai.AiAgents.Model? {
        aiFakeModel?.let { return it }
        val c = aiClient ?: return null
        return object : com.solidsketchapp.app.ai.AiAgents.Model {
            override fun open(id: String, system: String) {
                aiOpenSessions.add(id)
                aiSkillsKeep?.let { aiSkillsNow = it; aiSkillsKeep = null }
                val b = c.open(id, system)
                if (b != null) android.util.Log.i("SsAi", "agent session $id: ${b.getString("mode")}, pss +${b.getLong("pssDeltaKb")} kB, native +${b.getLong("nativeDeltaKb")} kB")
                if (system.startsWith(AiAgent.SYSTEM_PROMPT)) b?.let { aiGrammar = if (it.getBoolean("grammar")) "grammar on" else "grammar off" }
                b?.let { o -> runOnUiThread { aiChat.status = "Sessions: ${o.getString("mode")} · ${o.getInt("live")} live · +${o.getLong("pssDeltaKb") / 1024} MB for the last one · $aiGrammar" } }
            }
            override fun send(id: String, text: String) = c.ask(id, text)
            override fun close(id: String) { try { c.close(id) } finally { aiOpenSessions.remove(id); aiSkillsTurnOffIfIdle() } }
            override fun cancel(id: String) = c.cancel()
        }
    }

    private fun aiChatSend() {
        val typed = aiChat.input.trim()
        val atts = aiChat.attachments.toList()
        if ((typed.isEmpty() && atts.isEmpty()) || aiChat.busy) return
        // owner 2026-12-12 09:18 UTC: "/log" saves the whole AI log to Download/SolidSketch/ai-log.txt (phone without adb)
        if (atts.isEmpty() && typed == "/log") {
            aiChat.input = ""; aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.User(typed))
            val chat = aiChat.msgs.map { m -> when (m) {
                is com.solidsketchapp.app.ai.AiChat.Msg.User -> "you: ${m.text}"
                is com.solidsketchapp.app.ai.AiChat.Msg.Bot -> "bot: ${m.text}"
                is com.solidsketchapp.app.ai.AiChat.Msg.Agents -> "bot: ${m.head} " + m.agents.joinToString(" | ") { it.line() }
                is com.solidsketchapp.app.ai.AiChat.Msg.Lines -> "bot: " + m.lines.joinToString(" | ")
                is com.solidsketchapp.app.ai.AiChat.Msg.Status -> "status: ${m.text}"
                is com.solidsketchapp.app.ai.AiChat.Msg.Team -> "team card"
                is com.solidsketchapp.app.ai.AiChat.Msg.Picture -> "picture: ${m.name}"
            } } + "busy=${aiChat.busy} status=${aiChat.status}"
            Thread {
                val logcat = try {
                    val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "--pid=${android.os.Process.myPid()}").redirectErrorStream(true).start()
                    val t = p.inputStream.bufferedReader().readText(); p.waitFor(); t } catch (e: Exception) { "logcat unreadable: ${e.message}" }
                val genie = try { if (com.solidsketchapp.app.ai.SsGenie.available) com.solidsketchapp.app.ai.SsGenie.nLog() else "libss_genie not loaded" } catch (t: Throwable) { "genie log unreadable: ${t.message}" }
                val steps = synchronized(aiGenieRaw) { aiGenieRaw.toString() }
                val text = com.solidsketchapp.app.ai.AiGenie.chatLog("$aiGenieState ${aiError}", chat, steps, genie, logcat)
                val (name, bytes) = com.solidsketchapp.app.ai.AiGenie.logFile(text, base = "ai-log")
                val saved = downloadsSave(name, if (name.endsWith(".gz")) "application/gzip" else "text/plain", bytes)
                aiBot("Log saved: $saved (${bytes.size / 1024} KB, ${logcat.count { it == '\n' }} logcat lines)")
            }.start()
            return
        }
        // NPU LoRA (owner 2026-12-07, phone without adb): "/genie [tries]" = the debug switch ai-genie from the chat: unpacks
        // the Genie bundle of this APK once, then the team's 4 seats run on the NPU with their adapters
        if (atts.isEmpty() && typed.startsWith("/genie")) {
            aiChat.input = ""; aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.User(typed))
            aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Bot("NPU team: loading the Genie bundle (the first time unpacks about 4 GB, a few minutes)..."))
            testCommand("ai-genie", listOf("genie", typed.removePrefix("/genie").trim().ifEmpty { "3" }, "all")); return
        }
        // AI team (owner 2026-12-06): controls of a running team, saved skills, and the team itself only when asked for
        if (atts.isEmpty() && aiTeamSend(typed)) return
        // point 10c: explicit commands run directly, without the model (works before the model is ready)
        if (atts.isEmpty()) when (val d = AiCommands.parse(typed, extruder.bodies.filter { !it.hidden }.map { it.name })) {
            is AiCommands.Result.Direct -> { aiLastPath = "direct"; aiDirect(typed, d); return }
            is AiCommands.Result.Bad -> {
                aiLastPath = "bad"; aiChat.input = ""; aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.User(typed))
                aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Bot((if (com.solidsketchapp.app.ai.AiChat.arabic(typed)) "أمر مباشر (من غير النموذج)، ما اتنفذش: " else
                    "Direct command (no model), not run: ") + "${d.part}: ${d.why}"))
                return
            }
            else -> aiLastPath = "model"
        } else aiLastPath = "model"  // an attachment always goes to the model (bolt run: the path was empty)
        if (!aiModelLine().ready) return
        val model = aiModel() ?: run { aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Bot("The model is not loaded: ${aiError.ifEmpty { aiState }}")); return }
        val ar = com.solidsketchapp.app.ai.AiChat.arabic(typed)
        aiChat.input = ""; aiChat.attachments.clear(); aiChat.plusOpen = false
        aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.User(typed.ifEmpty { atts.joinToString { it.name } }))
        aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Bot(if (ar) "← للنموذج (مش أمر من القاموس)" else "→ the model (not a dictionary command)"))
        aiChat.busy = true
        val run = "r${++aiRunNo}"
        Thread {
            val notes = ArrayList<String>()
            var image: String? = null
            var drawing: String? = null  // SKILLS-LOOP 1.4: the PDF's page text (AiDrawing.request adds the values found)
            val mimes = ArrayList<String>()
            for (a in atts) when (a.kind) {
                com.solidsketchapp.app.ai.AiChat.Attachment.Kind.PDF -> try {
                    val pages = com.solidsketchapp.app.ai.AiPdf.read(this, a.uri!!)
                    mimes += "application/pdf"
                    drawing = (drawing ?: "") + com.solidsketchapp.app.ai.AiPdf.textBlock(pages)
                    android.util.Log.i("SsAi", "pdf ${a.name}: ${pages.size} pages, ${pages.sumOf { it.text.size }} text items")
                    val first = pages.firstOrNull()
                    if (first != null) runOnUiThread { aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Picture(
                        android.graphics.Bitmap.createScaledBitmap(first.picture, 96, (96f * first.picture.height / first.picture.width).toInt().coerceAtLeast(1), true).asImageBitmap(), a.name)) }
                    // the model reads one picture per request (the first turn): page 1 whole (AiPdf's crops stay for a later turn)
                    if (first != null && aiVision && (aiFakeModel == null || aiRemote != null) && image == null) {
                        val f = java.io.File(cacheDir, "ai-pdf-$run.jpg")
                        f.outputStream().use { first.picture.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                        image = f.path; mimes += "image/jpeg"
                    }
                    if (pages.all { it.text.isEmpty() }) aiBot(if (ar) "الـ PDF ده مالوش نص (أندرويد أقدم من 15 أو رسمة متصورة): الأرقام هتيجي من الصورة بس." else
                        "This PDF gave no text (Android before 15, or a scanned drawing): the numbers can only come from the picture.")
                } catch (t: Throwable) { aiBot((if (ar) "مقدرتش أقرا " else "Could not read ") + "${a.name}: ${t.message}") }
                com.solidsketchapp.app.ai.AiChat.Attachment.Kind.FILE -> try { notes.add(aiLoadFile(a)) }
                    catch (t: Throwable) { aiBot((if (ar) "مقدرتش أفتح " else "Could not load ") + "${a.name}: ${t.message}") }
                com.solidsketchapp.app.ai.AiChat.Attachment.Kind.PICTURE -> {
                    runOnUiThread { a.thumb?.let { aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Picture(it, a.name)) } }
                    if (aiVision && aiFakeModel == null && a.bytes != null) {
                        image = java.io.File(cacheDir, "ai-picture-$run.jpg").also { it.writeBytes(a.bytes) }.path
                    } else aiBot(if (ar) "الموديل ده (Gemma 4 E2B على الـ NPU) بيقرا نص بس، فالصورة ما اتبعتتلوش." else
                        "This model (Gemma 4 E2B on the NPU) reads text only, so the picture was not sent to it.")
                }
            }
            val ask = drawing?.let { com.solidsketchapp.app.ai.AiDrawing.request(typed.ifEmpty { "Model the part in the attached drawing." }, it) }
                ?: typed.ifEmpty { if (ar) "استخدم الملف المرفق" else "Use the attached file" }
            aiRun(ask, run, if (image == null) model else aiWithImage(model, image), notes, mimes)
        }.start()
    }

    /** The first model turn of the request (the plan, or the only agent's first turn) gets the picture. */
    private fun aiWithImage(m: com.solidsketchapp.app.ai.AiAgents.Model, path: String) = object : com.solidsketchapp.app.ai.AiAgents.Model {
        @Volatile var pending: String? = path
        override fun open(id: String, system: String) = m.open(id, system)
        override fun send(id: String, text: String): String {
            val img = pending; pending = null
            val c = aiClient
            aiRemote?.let { r -> if (img != null) return r.send(id, text, img) }
            return if (img != null && c != null && aiFakeModel == null) c.ask(id, text, img) else m.send(id, text)
        }
        override fun close(id: String) = m.close(id)
        override fun cancel(id: String) = m.cancel(id)
    }

    @Volatile private var aiGrammar = "grammar ?"
    /** The path of the last chat message: direct, bad (a command with a wrong value) or model (point 10c). */
    private var aiLastPath = ""

    /** Point 10c: the dictionary commands of one message, in order, as one undo step, without the model. */
    private fun aiDirect(text: String, d: AiCommands.Result.Direct) {
        val ar = com.solidsketchapp.app.ai.AiChat.arabic(text)
        aiChat.input = ""; aiChat.plusOpen = false
        aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.User(text))
        aiChat.busy = true
        Thread {
            val host = AiHost(text)
            val out = ArrayList<String>()
            var begun = false
            var failed = false
            for ((i, c) in d.calls.withIndex()) {
                if (failed) { out += "– ${d.lines[i]}: " + (if (ar) "ما اتنفذش" else "not run"); continue }
                out += try {
                    if (c.changes && !begun) { host.beginChange(); begun = true }
                    "✓ ${d.lines[i]}\n   ${host.exec(c)}"
                } catch (t: Throwable) { failed = true; "✗ ${d.lines[i]}\n   ${t.message}" }
            }
            val n = d.calls.size
            val head = if (ar) "أمر مباشر (من غير النموذج) · $n ${if (n == 1) "أمر" else "أوامر"}" else "Direct command (no model) · $n command${if (n == 1) "" else "s"}"
            runOnUiThread {
                aiChat.busy = false
                aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Bot(head + "\n" + out.joinToString("\n")))
                redraw()
            }
        }.start()
    }

    private fun aiBot(t: String) = runOnUiThread { aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Bot(t)) }

    /** A request: planned into agents when it lists several tasks or names a number of agents, else one agent. */
    private fun aiRun(text: String, run: String, model: com.solidsketchapp.app.ai.AiAgents.Model, notes: List<String> = emptyList(),
                      mimes: List<String> = emptyList()) {
        // the attachments' notes go with the bodies to the planner, and after the task to a single agent
        fun whole() = listOf(AiPlan.Task(text.take(40), (text + notes.joinToString("") { "\n($it)" }), com.solidsketchapp.app.ai.AiAgent.TOOLS.map { it.name }, AiPlan.Target.Region(0.0, 0.0, 0.0, 2.0e6)))
        val tasks = try {
            // a drawing is one agent (the harness's 3 passing bolt runs are one agent; its text lists would look like tasks)
            if (!AiPlan.wantsAgents(text) || "application/pdf" in mimes) whole() else {
                runOnUiThread { aiChat.status = if (com.solidsketchapp.app.ai.AiChat.arabic(text)) "بخطّط للوكلاء…" else "Planning the agents…" }
                val names = onUi { extruder.bodies.filter { !it.hidden }.map { it.name.lowercase() }.toSet() }
                val sid = "$run-plan"
                model.open(sid, "You plan CAD work for SolidSketch. Answer with one line of JSON only.")
                val t0 = System.currentTimeMillis()
                val ans = try { model.send(sid, AiPlan.prompt(text, onUi { aiBodiesText() }, notes)) } finally { model.close(sid) }
                aiTrace?.invoke("plan", org.json.JSONObject().put("t0", t0).put("t1", System.currentTimeMillis()).put("answer", ans))
                when (val p = AiPlan.parse(ans, { it.trim().lowercase() in names }, AiPlan.namedCount(text))) {
                    is AiPlan.Result.Plan -> p.tasks
                    is AiPlan.Result.Invalid -> { aiBot(if (com.solidsketchapp.app.ai.AiChat.arabic(text)) "الخطة مش سليمة (${p.why}). هعملها بوكيل واحد." else
                        "The plan was not valid (${p.why}). I'll do it as one agent."); whole() }
                }
            }
        } catch (t: Throwable) { aiBot("Planning failed (${t.message}). I'll do it as one agent."); whole() }
        val ag = com.solidsketchapp.app.ai.AiAgents(model, object : com.solidsketchapp.app.ai.AiAgents.Listener {
            override fun changed(a: com.solidsketchapp.app.ai.AiAgents.Agent) = runOnUiThread {
                aiChat.tick++
                if (a.state.ordinal >= com.solidsketchapp.app.ai.AiAgents.State.DONE.ordinal && aiScopes[a]?.committed == false)
                    aiTrace?.invoke("finished", org.json.JSONObject().put("agent", a.n).put("state", a.state.name).put("line", a.line())
                        .put("created", org.json.JSONArray(extruder.bodies.filter { it.id in (aiScopes[a]?.created ?: emptySet()) }.map { it.name }))
                        .put("changed", org.json.JSONArray(aiScopes[a]?.orig?.values?.map { it.name } ?: emptyList<String>())))
                if (a.state.ordinal >= com.solidsketchapp.app.ai.AiAgents.State.DONE.ordinal) agentDone(a)
            }
            override fun turn(a: com.solidsketchapp.app.ai.AiAgents.Agent) = runOnUiThread { aiFrame(a) }
            override fun turnEnd(a: com.solidsketchapp.app.ai.AiAgents.Agent, sent: String, answer: String, t0: Long, t1: Long) {
                aiTrace?.invoke("turn", org.json.JSONObject().put("agent", a.n).put("t0", t0).put("t1", t1).put("sent", sent.take(300)).put("answer", answer))
            }
            override fun tool(a: com.solidsketchapp.app.ai.AiAgents.Agent, call: com.solidsketchapp.app.ai.AiAgent.Call, result: String, ok: Boolean, t0: Long, t1: Long) {
                aiTrace?.invoke("tool", org.json.JSONObject().put("agent", a.n).put("call", call.toString()).put("result", result).put("ok", ok).put("t0", t0).put("t1", t1))
            }
            override fun waits(a: com.solidsketchapp.app.ai.AiAgents.Agent, other: com.solidsketchapp.app.ai.AiAgents.Agent) {
                aiTrace?.invoke("waits", org.json.JSONObject().put("agent", a.n).put("for", other.n))
            }
        })
        ag.ctx = if (aiCtx > 0) aiCtx else 4096   // owner's S25 Ultra 2026-12-08: the prompt is fitted to this window
        // SKILLS-LOOP 1.2: each agent's skills within the real context budget; the body list before its task
        val all = try { aiSkillsAll() } catch (t: Throwable) { emptyList() }
        ag.skillIndex = com.solidsketchapp.app.ai.AiAgent.skillIndex(all)   // owner 2026-12-08 ~08:35 UTC: skills load on demand
        ag.skills = { a ->
            val c = com.solidsketchapp.app.ai.AiSkills.choose(all, a.task.task, mimes, com.solidsketchapp.app.ai.AiAgent.skillsBudget(aiCtx))
            android.util.Log.i("SsAi", "agent ${a.n}: ${c.note} (context $aiCtx tokens)")
            aiSkillsTurnOn(c.skills.map { it.name })
            aiTrace?.invoke("skills", org.json.JSONObject().put("agent", a.n).put("note", c.note).put("ctx", aiCtx))
            com.solidsketchapp.app.ai.AiSkills.promptBlock(c)
        }
        ag.bodies = { onUi { aiBodyList(extruder.bodies.filter { !it.hidden }) } }
        // the size and position check reads the user's own words: plain text only (a drawing or picture gives sizes the text does not)
        ag.request = if (notes.isEmpty() && mimes.isEmpty()) text else null
        val list = onUi {
            val l = ag.agents(tasks, run) { tg -> aiBox(tg) }
            for (a in l) aiScopes[a] = AgentScope(a, aiTargetIds(a))
            aiChat.agents = l; aiChat.splitAt = System.currentTimeMillis(); aiChat.status = ""
            aiTrace?.invoke("split", org.json.JSONObject().put("agents", l.size))
            val ar = com.solidsketchapp.app.ai.AiChat.arabic(text)
            aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Agents(
                if (l.size == 1) (if (ar) "حاضر:" else "On it:") else if (ar) "هقسّمها على ${l.size} وكلاء، كل وكيل ليه مهمته:" else "I'll split this into ${l.size} agents, each with its own task:", l))
            // the chips show for a moment, then the model with the agents at work; the robot button brings the chat back
            if (l.size > 1) glView.postDelayed({ if (aiChat.running) { aiChat.open = false; aiChat.splitAt = System.currentTimeMillis() } }, 2200)
            l
        }
        ag.start(list, { a -> AiHost(a.task.task, aiScopes[a]) }) { all ->
            runOnUiThread {
                aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Lines(all.map { it.line() }))
                aiChat.busy = false; aiChat.tick++
                aiTrace?.invoke("all-done", org.json.JSONObject())
                glView.postDelayed({ aiChat.open = true }, 2500)  // the ticks on the model first, then the chat's summary
                redraw()
            }
        }
    }

    /** A target's box: a body's bounds, or the region's cube. */
    private fun aiBox(t: com.solidsketchapp.app.ai.AiPlan.Target): DoubleArray? = when (t) {
        is com.solidsketchapp.app.ai.AiPlan.Target.Body -> extruder.bodies.firstOrNull { !it.hidden && it.name.equals(t.name, true) }?.bounds?.copyOf()
        is com.solidsketchapp.app.ai.AiPlan.Target.Region -> com.solidsketchapp.app.ai.AiAgents.regionBox(t)
    }

    /** The bodies an agent may use from the start: its target body, or the bodies in its region. */
    private fun aiTargetIds(a: com.solidsketchapp.app.ai.AiAgents.Agent): Set<Int> = when (val t = a.task.target) {
        is com.solidsketchapp.app.ai.AiPlan.Target.Body -> extruder.bodies.filter { it.name.equals(t.name, true) }.map { it.id }.toSet()
        is com.solidsketchapp.app.ai.AiPlan.Target.Region -> {
            val r = com.solidsketchapp.app.ai.AiAgents.regionBox(t)
            extruder.bodies.filter { !it.hidden && com.solidsketchapp.app.ai.AiAgents.overlap(it.bounds, r) }.map { it.id }.toSet()
        }
    }

    /** An agent finished (UI thread): its changes become one undo step ("before" = the model without them and without the
     *  changes of the agents still working); a cancelled agent's changes are taken back. */
    private fun agentDone(a: com.solidsketchapp.app.ai.AiAgents.Agent) {
        val sc = aiScopes[a] ?: return
        if (sc.committed) return
        // the camera shows the finished agent's result; when the last one finishes, all of them
        val rest = aiScopes.keys.filter { it !== a && it.state.ordinal < com.solidsketchapp.app.ai.AiAgents.State.DONE.ordinal }
        if (rest.isEmpty()) aiFrameAll(aiScopes.keys.toList(), true) else aiFrame(a, true)
        sc.committed = true
        if (a.state == com.solidsketchapp.app.ai.AiAgents.State.CANCELLED) {
            if (sc.changed) extruder.setBodies(sc.revert(extruder.bodies))
        } else if (sc.changed) {
            var before = sc.revert(extruder.bodies)
            for ((o, other) in aiScopes) if (o !== a && !other.committed && o.state.ordinal < com.solidsketchapp.app.ai.AiAgents.State.DONE.ordinal) before = other.revert(before)
            history.recordBodies("AI agent ${a.n}: ${a.task.title}", before)
        }
        sc.release()
        if (aiScopes.values.all { it.committed }) aiScopes.clear()
        redraw()
    }

    private var aiFrameAt = 0L
    /** The camera frames the agent the model works for (at most every 1.2 s, so it does not jump). */
    private fun aiFrame(a: com.solidsketchapp.app.ai.AiAgents.Agent, force: Boolean = false) = aiFrameAll(listOf(a), force)

    /** The camera frames [agents]' targets and what they made ([force]: now, not at most every 1.2 s). */
    private fun aiFrameAll(agents: List<com.solidsketchapp.app.ai.AiAgents.Agent>, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - aiFrameAt < 1200) return
        aiFrameAt = now
        val boxes = agents.flatMap { a ->
            val created = aiScopes[a]?.created ?: emptySet()
            extruder.bodies.filter { !it.hidden && (it.id in created || it.id in (aiScopes[a]?.target ?: emptySet())) }.map { it.bounds } +
                listOfNotNull(a.box?.takeIf { a.task.target is com.solidsketchapp.app.ai.AiPlan.Target.Body || it[3] - it[0] < 1e5 })
        }
        val bb = boxes.reduceOrNull { x, y -> DoubleArray(6) { if (it < 3) min(x[it], y[it]) else max(x[it], y[it]) } } ?: return
        aiTrace?.invoke("frame", org.json.JSONObject().put("agents", org.json.JSONArray(agents.map { it.n })))
        val goalC = DoubleArray(3) { (bb[it] + bb[3 + it]) / 2 }
        val goalD = max(0.01, hypot(hypot(bb[3] - bb[0], bb[4] - bb[1]), bb[5] - bb[2]) * 2.6)
        val c0 = DoubleArray(3) { cam[it] }; val d0 = cam[SsView.DIST]
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            addUpdateListener { v -> val k = v.animatedFraction.toDouble()
                for (i in 0..2) cam[i] = c0[i] + (goalC[i] - c0[i]) * k
                cam[SsView.DIST] = d0 + (goalD - d0) * k; redraw() }
            start()
        }
    }

    private fun aiCancel(a: com.solidsketchapp.app.ai.AiAgents.Agent) {
        if (a.state.ordinal >= com.solidsketchapp.app.ai.AiAgents.State.DONE.ordinal) return
        a.cancel(); toast("${a.label}: cancelling"); aiChat.tick++
    }

    // ---- AI team (owner 2026-12-06, docs/ai/IN-APP-AGENTS.md): liaison / worker / reviewer in the chat, opt-in only ----

    /** The team's CAD side on the editor: a step's bodies are kept at its start; commit = ONE undo step "AI team k: title",
     *  rollback = the kept bodies back. Called on the team's thread (the body list changes on the UI thread). */
    private inner class TeamHost(request: String) : com.solidsketchapp.app.ai.AiTeam.Host {
        private val ai = AiHost(request, record = false)
        private var kept: List<Extruder.Body>? = null
        override fun snapshot() = onUi {
            extruder.bodies.filter { !it.hidden }.map { b ->
                val v = SsNative.volume(b.mesh)
                // closed: a Manifold solid (sscore keeps closed 2-manifolds only) with triangles and a positive volume
                com.solidsketchapp.app.ai.AiTeam.Body(b.name, b.bounds.copyOf(), abs(v), SsNative.triangleCount(b.mesh) > 0 && v > 0)
            }
        }
        override fun begin(step: Int, title: String) = onUi {
            if (extruder.busy) error("the editor is busy; try again in a moment")
            kept?.let { for (b in it) SsNative.free(b.mesh) }
            kept = extruder.bodies.toList().also { l -> for (b in l) SsNative.retain(b.mesh) }
        }
        override fun exec(call: AiAgent.Call) = ai.exec(call).also { runOnUiThread { redraw() } }
        override fun copy(op: com.solidsketchapp.app.ai.AiTeamPlan.Op.Copy) = ai.copy(op).also { runOnUiThread { redraw() } }
        override fun commit(step: Int, title: String) = onUi {
            kept?.let { history.recordBodies("AI team $step: $title", it); for (b in it) SsNative.free(b.mesh) }
            kept = null; redraw()
        }
        override fun rollback(step: Int) = onUi {
            kept?.let { extruder.setBodies(it, carry = false); for (b in it) SsNative.free(b.mesh) }
            kept = null; redraw()
        }
    }

    /** Stage 5 debug switch: the workers' llama.cpp model (null = off) and a tries override for slow emulator runs. */
    private var aiLlama: com.solidsketchapp.app.ai.AiLlama? = null
    private var aiTeamTries: Int? = null
    private object SsLlamaGate { val available get() = com.solidsketchapp.app.ai.SsLlama.available }

    private val aiSkillStore by lazy { com.solidsketchapp.app.ai.AiTeamSkillStore(java.io.File(filesDir, "team-skills")) }
    /** The interval for the next team run, set in the chat before it starts ("تقرير كل 5 دقايق"). */
    private var aiTeamEvery = com.solidsketchapp.app.ai.AiTeamStatus.DEFAULT_MIN
    private var aiSkillToExport: com.solidsketchapp.app.ai.AiTeamSkill? = null
    private val aiSkillExporter = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        val sk = aiSkillToExport; aiSkillToExport = null
        if (u != null && sk != null) try {
            contentResolver.openOutputStream(u)?.use { it.write(com.solidsketchapp.app.ai.AiTeamSkill.export(sk).toByteArray()) }
            aiBot("Exported the skill \"${sk.name}\".")
        } catch (t: Throwable) { aiBot("The skill could not be exported: ${t.message}") }
    }
    private val aiSkillImporter = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) try {
            val text = contentResolver.openInputStream(u)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: error("could not read the file")
            val sk = aiSkillStore.importFile(text); aiSkillsRefresh()
            aiBot("Imported the skill \"${sk.name}\" (${sk.steps.size} steps).")
        } catch (t: Throwable) { aiBot("Not imported: ${t.message}") }
    }

    private fun aiSkillsRefresh() { aiChat.skills = try { aiSkillStore.all() } catch (t: Throwable) { emptyList() } }

    private val aiTeamUi = object : com.solidsketchapp.app.ai.AiTeamUi {
        override fun toggleTeam() {
            aiChat.teamMode = !aiChat.teamMode
            aiBot(if (aiChat.teamMode) "Team mode on: your next requests go to the team (liaison, worker, reviewer). Tap again to turn it off."
                else "Team mode off: requests run as before.")
        }
        override fun control(c: com.solidsketchapp.app.ai.AiTeamPlan.Control) { aiChat.team?.takeIf { it.running }?.control(c) }
        override fun openSkills() { aiSkillsRefresh(); aiChat.skillsOpen = !aiChat.skillsOpen }
        override fun runSkill(s: com.solidsketchapp.app.ai.AiTeamSkill) { aiChat.skillsOpen = false; aiSkillRun(s, emptyMap(), false) }
        override fun exportSkill(s: com.solidsketchapp.app.ai.AiTeamSkill) {
            aiSkillToExport = s
            try { aiSkillExporter.launch(s.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "_") + ".skill.json") } catch (t: Throwable) { toast("Could not open the picker: ${t.message}") }
        }
        override fun deleteSkill(s: com.solidsketchapp.app.ai.AiTeamSkill) { aiSkillStore.delete(s.name); aiSkillsRefresh(); aiBot("Deleted the skill \"${s.name}\".") }
        override fun importSkill() { try { aiSkillImporter.launch(arrayOf("application/json", "text/plain", "*/*")) } catch (t: Throwable) { toast("Could not open the picker: ${t.message}") } }
    }

    private fun aiUserMsg(typed: String) {
        aiChat.input = ""; aiChat.plusOpen = false; aiChat.skillsOpen = false
        aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.User(typed))
    }

    /** The team's part of Send: true if the message was for the team or the skills (handled here). */
    private fun aiTeamSend(typed: String): Boolean {
        val ar = com.solidsketchapp.app.ai.AiChat.arabic(typed)
        val team = aiChat.team?.takeIf { it.running }
        val c = com.solidsketchapp.app.ai.AiTeamPlan.control(typed)
        if (team != null) {
            if (c != null) { aiUserMsg(typed); aiLastPath = "team-control"; team.ar = ar; team.control(c); return true }
        } else if (c is com.solidsketchapp.app.ai.AiTeamPlan.Control.Interval) {
            aiUserMsg(typed); aiLastPath = "team-control"; aiTeamEvery = c.minutes
            aiBot(if (ar) (if (c.minutes == 0) "تمام، الفريق الجاي مش هيبعت تقارير لوحده." else "تمام، الفريق الجاي هيبعت تقرير كل ${c.minutes} دقيقة.")
                else if (c.minutes == 0) "OK, the next team run sends no timed reports." else "OK, the next team run reports every ${c.minutes} min.")
            return true
        }
        com.solidsketchapp.app.ai.AiTeamSkill.command(typed)?.let { cmd -> aiUserMsg(typed); aiLastPath = "skill"; aiSkillCmd(cmd, ar); return true }
        val req = com.solidsketchapp.app.ai.AiTeamPlan.optIn(typed) ?: if (aiChat.teamMode) typed else null
        if (team != null) {  // a team is working: one at a time, the user steers it
            aiUserMsg(typed); aiLastPath = "team-busy"
            aiBot(if (ar) "الفريق شغال دلوقتي. قول: فين وصلنا / استنى / كمل / الغي / غير الخطوة N: ... / زود: ..." else
                "The team is working. Say: where are we / pause / resume / cancel / change step N: ... / add: ...")
            return true
        }
        if (req == null) return false
        aiUserMsg(typed); aiLastPath = "team"
        aiTeamStart(req, ar, null, null)
        return true
    }

    /** Starts a team run: [given] steps (a skill) or the request planned by the liaison. */
    private fun aiTeamStart(req: String, ar: Boolean, given: List<com.solidsketchapp.app.ai.AiTeamPlan.Step>?, skill: com.solidsketchapp.app.ai.AiTeamSkill?) {
        val t = com.solidsketchapp.app.ai.AiTeam(aiModel(), TeamHost(req), object : com.solidsketchapp.app.ai.AiTeam.Listener {
            override fun changed(team: com.solidsketchapp.app.ai.AiTeam) = runOnUiThread {
                aiChat.tick++
                val cur = team.steps.firstOrNull { it.state == com.solidsketchapp.app.ai.AiTeam.StepState.RUNNING || it.state == com.solidsketchapp.app.ai.AiTeam.StepState.CHECKING }
                if (cur != null) com.solidsketchapp.app.ai.AiTeamService.update(this@EditorActivity, "Step ${cur.n} of ${team.steps.size}: ${cur.step.title} (try ${cur.tries})")
            }
            override fun say(text: String) = aiBot(text)
            override fun status(text: String) = runOnUiThread {
                aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Status(text))
                com.solidsketchapp.app.ai.AiTeamService.update(this@EditorActivity, text)
                aiTrace?.invoke("team-status", org.json.JSONObject().put("text", text))
            }
        })
        t.autoTickMs = 15_000
        // a worker step is the chat agent's own turn: the same skills (within the context budget) and body list (aiRun)
        val allSkills = try { aiSkillsAll() } catch (e: Throwable) { emptyList() }
        t.skills = { task -> com.solidsketchapp.app.ai.AiSkills.choose(allSkills, task, emptyList(),
            com.solidsketchapp.app.ai.AiAgent.skillsBudget(aiCtx)).also { aiSkillsTurnOn(it.skills.map { s -> s.name }) }
            .let { com.solidsketchapp.app.ai.AiSkills.promptBlock(it) } }
        t.bodies = { onUi { aiBodyList(extruder.bodies.filter { !it.hidden }) } }
        t.timer.set(skill?.everyMin ?: aiTeamEvery, System.currentTimeMillis())
        skill?.let { t.tries = it.tries }
        aiTeamTries?.let { t.tries = it }
        aiChat.team = t
        aiChat.msgs.add(com.solidsketchapp.app.ai.AiChat.Msg.Team(t))
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            try { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4242) } catch (e: Throwable) { }
        com.solidsketchapp.app.ai.AiTeamService.start(this, if (ar) "الفريق شغال" else "The team is working")
        if (given != null) t.start(given, ar, req) else t.start(req, ar)
        Thread {
            t.await(Long.MAX_VALUE)
            runOnUiThread { com.solidsketchapp.app.ai.AiTeamService.stop(this); aiChat.tick++; redraw() }
        }.start()
    }

    private fun aiSkillRun(s: com.solidsketchapp.app.ai.AiTeamSkill, values: Map<String, String>, ar: Boolean) {
        if (aiChat.team?.running == true) { aiBot(if (ar) "الفريق شغال دلوقتي؛ استنى لما يخلص أو الغيه." else "The team is working now; wait for it or cancel it."); return }
        when (val e = s.expand(values)) {
            is com.solidsketchapp.app.ai.AiTeamSkill.Expanded.Missing -> aiBot(if (ar) "محتاج قيمة ${e.param}: شغّل skill ${s.name} ${e.param}=..." else "I need a value for ${e.param}: run skill ${s.name} ${e.param}=...")
            is com.solidsketchapp.app.ai.AiTeamSkill.Expanded.Ok -> {
                val names = extruder.bodies.filter { !it.hidden }.map { it.name }
                val steps = e.texts.mapIndexed { i, txt ->
                    val st = com.solidsketchapp.app.ai.AiTeamPlan.stepOf(txt, names) ?: com.solidsketchapp.app.ai.AiTeamPlan.whole(txt)
                    // an exact step's title is made from its own (filled-in) values; a model step keeps the skill's title
                    if (st.ops.isNotEmpty()) st else st.copy(title = s.steps.getOrNull(i)?.title?.takeIf { it.isNotBlank() } ?: st.title)
                }
                aiBot((if (ar) "بشغّل الـ skill \"${s.name}\"" else "Running the skill \"${s.name}\"") + if (values.isEmpty()) "" else " (${values.entries.joinToString { "${it.key}=${it.value}" }})")
                aiTeamStart(e.texts.joinToString("; "), ar, steps, s)
            }
        }
    }

    private fun aiSkillCmd(cmd: com.solidsketchapp.app.ai.AiTeamSkill.Cmd, ar: Boolean) {
        try {
            when (cmd) {
                is com.solidsketchapp.app.ai.AiTeamSkill.Cmd.Save -> {
                    val t = aiChat.team
                    if (t == null || t.steps.isEmpty()) { aiBot(if (ar) "مفيش خطوات أحفظها لسه: شغّل الفريق الأول (فريق: ...)." else "Nothing to save yet: run the team first (team: ...)."); return }
                    val name = cmd.name.ifEmpty { (if (ar) "طريقة " else "skill ") + (aiSkillStore.all().size + 1) }
                    val sk = aiSkillStore.save(com.solidsketchapp.app.ai.AiTeamSkill.fromSteps(name,
                        t.steps.map { com.solidsketchapp.app.ai.AiTeamSkill.SkillStep(it.step.title, it.step.text) }, cmd.params, t.timer.everyMin))
                    aiSkillsRefresh()
                    aiBot((if (ar) "حفظت الـ skill \"${sk.name}\": ${sk.steps.size} خطوات" else "Saved the skill \"${sk.name}\": ${sk.steps.size} steps") +
                        (if (sk.params.isEmpty()) "" else " · " + sk.params.entries.joinToString { "${it.key}=${it.value}" }) +
                        (if (ar) ". شغّله بـ: شغّل skill ${sk.name}" else ". Run it with: run skill ${sk.name}"))
                }
                is com.solidsketchapp.app.ai.AiTeamSkill.Cmd.Run -> {
                    val sk = aiSkillStore.find(cmd.name) ?: run { aiBot((if (ar) "مفيش skill اسمها " else "No skill called ") + "\"${cmd.name}\""); return }
                    aiSkillRun(sk, cmd.values, ar)
                }
                com.solidsketchapp.app.ai.AiTeamSkill.Cmd.List -> {
                    aiSkillsRefresh(); aiChat.skillsOpen = true
                    val l = aiChat.skills
                    aiBot(if (l.isEmpty()) (if (ar) "مفيش skills محفوظة لسه." else "No saved skills yet.") else
                        (if (ar) "الـ skills المحفوظة:" else "Saved skills:") + l.joinToString("") { "\n• ${it.name} (${it.steps.size})" + if (it.params.isEmpty()) "" else " " + it.params.entries.joinToString { e -> "${e.key}=${e.value}" } })
                }
                is com.solidsketchapp.app.ai.AiTeamSkill.Cmd.Delete -> aiBot(if (aiSkillStore.delete(cmd.name)) "${if (ar) "مسحت" else "Deleted"} \"${cmd.name}\"" else "${if (ar) "مفيش skill اسمها" else "No skill called"} \"${cmd.name}\"").also { aiSkillsRefresh() }
                is com.solidsketchapp.app.ai.AiTeamSkill.Cmd.Rename -> { val sk = aiSkillStore.rename(cmd.from, cmd.to); aiSkillsRefresh(); aiBot("${if (ar) "بقى اسمها" else "Renamed to"} \"${sk.name}\"") }
                is com.solidsketchapp.app.ai.AiTeamSkill.Cmd.Set -> { val sk = aiSkillStore.setParams(cmd.name, cmd.params); aiSkillsRefresh()
                    aiBot("\"${sk.name}\": " + sk.params.entries.joinToString { "${it.key}=${it.value}" }) }
            }
        } catch (t: Throwable) { aiBot((if (ar) "مقدرتش: " else "Could not: ") + (t.message ?: t.toString())) }
    }

    @Composable
    private fun AiDialog() {
        val clip = androidx.compose.ui.platform.LocalClipboardManager.current
        AlertDialog(onDismissRequest = { aiOpen = false },
            title = { Text("AI assistant · Gemma 4 E2B · NPU") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (aiGenieBundle) {
                        Text(when (aiGenieState) { "ready" -> "Genie model ready (NPU)"; "failed" -> "The Genie model did not load:"; "idle" -> "Genie model: starting…"
                            else -> "Genie model: $aiGenieState${if (aiGenieProgress >= 0) " $aiGenieProgress %" else ""}…" }, fontSize = 13.sp)
                        if (aiGenieError.isNotEmpty() && aiGenieState == "failed") Text(aiGenieError, fontSize = 11.sp, color = Color(0xFFD32F2F))
                        if (aiGenieState == "failed") TextButton(onClick = { aiGenieError = ""; aiGenieState = "idle"; aiGenieAuto() }, Modifier.heightIn(min = 48.dp)) { Text("Load again (Genie)") }
                        Text(aiGenieSummary() + "\n" + aiGenieLog, fontSize = 9.sp, lineHeight = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                        TextButton(onClick = { clip.setText(androidx.compose.ui.text.AnnotatedString(aiGenieFullText())); toast("Diagnostics copied (${aiGenieFullText().length} chars)") },
                            Modifier.heightIn(min = 48.dp)) { Text("Copy Genie diagnostics") }
                    } else
                    Text(when (aiState) {
                        "copying" -> "Unpacking the model from the APK (first start only)… ${aiProgress.coerceAtLeast(0)} %"
                        "loading" -> "Loading the model on the NPU…"
                        "ready" -> "Model ready (NPU)"
                        "failed" -> "The model did not load:"
                        else -> "Not loaded"
                    }, fontSize = 13.sp)
                    if (aiError.isNotEmpty()) Text(aiError, fontSize = 11.sp, color = Color(0xFFD32F2F))
                    if (aiState == "failed" && !aiBusy) TextButton(onClick = { aiDiag = ""; aiError = ""; aiState = "loading"; aiClient?.retry() },
                        Modifier.heightIn(min = 48.dp)) { Text("Load again (new AI process)") }
                    // owner 2026-12-03: only when the model is not packed in the APK and must be read from Download
                    if (!aiAccess && !aiPacked) TextButton(onClick = { aiAskAccess() }, Modifier.heightIn(min = 48.dp)) { Text("Allow file access (to read the model)") }
                    // AI-0b: the Qualcomm library set (the :ai process restarts; no CPU/GPU fallback)
                    Text("NPU libraries:", fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    Row {
                        for (set in listOf(com.solidsketchapp.app.ai.AiNpuSets.MAVEN, com.solidsketchapp.app.ai.AiNpuSets.PR407)) {
                            TextButton(onClick = {
                                if (aiState != "loading" && !aiBusy) { aiSet = set; aiDiag = ""; aiError = ""; aiState = "loading"; aiClient?.restartWith(set) }
                            }, Modifier.heightIn(min = 48.dp)) {
                                Text((if (aiSet == set) "● " else "○ ") + com.solidsketchapp.app.ai.AiNpuSets.label(set), fontSize = 12.sp)
                            }
                        }
                    }
                    if (aiDiag.isNotEmpty()) {
                        TextButton(onClick = { aiDiagOpen = !aiDiagOpen }, Modifier.heightIn(min = 48.dp)) {
                            Text((if (aiDiagOpen) "▾ " else "▸ ") + "Diagnostics (libraries, paths, last 200 log lines)")
                        }
                        if (aiDiagOpen) Text(aiDiag, fontSize = 9.sp, lineHeight = 11.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                        TextButton(onClick = {
                            clip.setText(androidx.compose.ui.text.AnnotatedString("state: $aiState\n$aiError\n\n$aiDiag"))
                            toast("Diagnostics copied")
                        }, Modifier.heightIn(min = 48.dp)) { Text("Copy diagnostics") }
                    }
                    OutlinedTextField(aiInput, { aiInput = it }, Modifier.fillMaxWidth(), label = { Text("Ask") })
                    for (l in aiLog.takeLast(12)) Text(l, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        clip.setText(androidx.compose.ui.text.AnnotatedString(
                            (listOf("state: $aiState", aiError) + aiLog + listOf(aiDiag)).filter { it.isNotEmpty() }.joinToString("\n\n")))
                        toast("Copied")
                    }, Modifier.heightIn(min = 48.dp)) { Text("Copy") }
                    TextButton(onClick = { aiSend() }, Modifier.heightIn(min = 48.dp), enabled = !aiBusy && aiState == "ready") {
                        Text(if (aiBusy) "Working…" else "Send")
                    }
                }
            },
            dismissButton = { TextButton(onClick = { aiOpen = false }, Modifier.heightIn(min = 48.dp)) { Text("Close") } })
    }

    /** SKILLS-LOOP 1.5: ⋮ > AI skills…: each skill on/off, name, description, version, tokens, built-in/user; Open, Export (.zip),
     *  Delete (user skills); Add a .md or .zip (header checked, text files only). */
    @Composable
    private fun SkillsDialog() {
        val tick = skillsTick
        val all = remember(tick) { try { com.solidsketchapp.app.ai.AiSkills.install(this); com.solidsketchapp.app.ai.AiSkills.all(this) } catch (t: Throwable) { emptyList() } }
        val pinned = remember(tick) { aiSkillsOn() }
        val now = aiSkillsNow
        val shown = skillShown
        if (shown != null) {
            AlertDialog(onDismissRequest = { skillShown = null }, title = { Text(shown.name) },
                text = { Text("v${shown.version} · ${if (shown.tokensMeasured) "" else "~"}${shown.tokens} tokens · ${if (shown.builtin) "built-in" else "user"}\n\n" + shown.body +
                    shown.refs.keys.joinToString("") { "\n• $it" }, fontSize = 12.sp, modifier = Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { TextButton(onClick = { skillShown = null }, Modifier.heightIn(min = 48.dp)) { Text("Close") } })
            return
        }
        AlertDialog(onDismissRequest = { skillsOpen = false },
            title = { Text("AI skills") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Every skill is off until a request needs it: it is turned on for that request only and off again when " +
                        "the answer is done. A skill you switch on here stays on for every request. " + aiSkillsLine, fontSize = 12.sp)
                    if (now.isNotEmpty()) Text("On for the request running now: ${now.joinToString(", ")}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth()) {
                        TextButton(onClick = { prefs.edit().putStringSet("aiSkillsOn", emptySet()).apply(); skillsTick++ },
                            Modifier.heightIn(min = 48.dp).weight(1f)) { Text("Turn all skills off") }
                        TextButton(onClick = { prefs.edit().putStringSet("aiSkillsOn", com.solidsketchapp.app.ai.AiSkills.allOff(all)).apply(); skillsTick++ },
                            Modifier.heightIn(min = 48.dp).weight(1f)) { Text("Turn all skills on") }
                    }
                    for (sk in all) {
                        val on = sk.name in pinned
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${sk.name}  v${sk.version} · ${if (sk.tokensMeasured) "" else "~"}${sk.tokens} tok · ${if (sk.builtin) "built-in" else "user"}" +
                                    (if (sk.name in now) " · on now" else ""),
                                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                androidx.compose.material3.Switch(checked = on, onCheckedChange = { v ->
                                    prefs.edit().putStringSet("aiSkillsOn", if (v) pinned + sk.name else pinned - sk.name).apply(); skillsTick++ })
                            }
                            Text(sk.description, fontSize = 12.sp)
                            Row {
                                TextButton(onClick = { skillShown = sk }, Modifier.heightIn(min = 48.dp)) { Text("Open") }
                                TextButton(onClick = { skillExport = sk; try { skillOutPicker.launch("${sk.name}.zip") } catch (t: Throwable) { toast("${t.message}") } },
                                    Modifier.heightIn(min = 48.dp)) { Text("Export") }
                                if (!sk.builtin) TextButton(onClick = {
                                    com.solidsketchapp.app.ai.AiSkills.deleteUser(this@EditorActivity, sk.name); toast("Deleted ${sk.name}"); skillsTick++ },
                                    Modifier.heightIn(min = 48.dp)) { Text("Delete") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { skillsOpen = false }, Modifier.heightIn(min = 48.dp)) { Text("Done") } },
            dismissButton = { TextButton(onClick = { try { skillInPicker.launch(arrayOf("text/markdown", "text/plain", "application/zip", "application/octet-stream")) }
                catch (t: Throwable) { toast("${t.message}") } }, Modifier.heightIn(min = 48.dp)) { Text("Add (.md / .zip)…") } })
    }

    private var skillsOpen by mutableStateOf(false)
    private var skillsTick by mutableStateOf(0)
    private var skillShown by mutableStateOf<com.solidsketchapp.app.ai.AiSkills.Skill?>(null)
    private var skillExport: com.solidsketchapp.app.ai.AiSkills.Skill? = null
    private val skillInPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) Thread {
            val msg = try {
                val bytes = contentResolver.openInputStream(u)!!.use { it.readBytes() }
                "Added skill " + com.solidsketchapp.app.ai.AiSkills.addUser(this, displayName(u) ?: "skill.md", bytes)
            } catch (t: Throwable) { "Not added: ${t.message}" }
            runOnUiThread { toast(msg); skillsTick++ }
        }.start()
    }
    private val skillOutPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u ->
        val sk = skillExport
        if (u != null && sk != null) try { contentResolver.openOutputStream(u)!!.use { com.solidsketchapp.app.ai.AiSkills.exportZip(sk, it) }; toast("Exported ${sk.name}.zip") }
        catch (t: Throwable) { toast("Export failed: ${t.message}") }
    }

    /** web m-help, in the app's words. */
    @Composable
    private fun HelpDialog() {
        AlertDialog(onDismissRequest = { helpOpen = false },
            title = { Text("Gestures & help") },
            text = {
                Text("One finger: orbit (or draw, with \"Finger: draw\"). Two fingers: pan and pinch to zoom. Tap a body to select it, a face to " +
                    "push or pull it, an edge to fillet it; double tap a body for the whole body.\n\n" +
                    "Sketch: pick Top, Front or Side (or tap a face), draw with Line, Polyline, Rectangle or Circle, tap a size to type it, " +
                    "tap inside a closed shape to extrude. Undo and Redo are at the top; History lists every step and edits Shell, " +
                    "Fillet, Pattern, Split, Material and Offset Face.\n\nEngine: Manifold (exact OpenCASCADE for fillets, shell and STEP " +
                    "where this build has it).", fontSize = 13.sp)
            },
            confirmButton = { TextButton(onClick = { helpOpen = false }, Modifier.heightIn(min = 48.dp)) { Text("Got it") } })
    }

    /** web exportDxfDrawing: drawing.dxf in a zip, the visible bodies' edges from the top and the current sketch. */
    private fun exportDxfTo(uri: Uri) {
        val p = plane
        val sketch = if (p != null) tools.segments().map { g -> val a = p.toWorld(g[0], g[1]); val b = p.toWorld(g[2], g[3]); doubleArrayOf(a[0], a[1], b[0], b[1]) } else emptyList()
        val bodies = extruder.bodies.filter { !it.hidden }.onEach { SsNative.retain(it.mesh) }
        fileBusy = true
        Thread {
            val res = try {
                val edges = bodies.flatMap { b -> val e = SsFaces.featureEdges(b.mesh); (0 until e.size / 6).map { k -> doubleArrayOf(e[6 * k].toDouble(), e[6 * k + 1].toDouble(), e[6 * k + 3].toDouble(), e[6 * k + 4].toDouble()) } }
                    .filter { abs(it[0] - it[2]) + abs(it[1] - it[3]) > 1e-9 }
                val text = DxfRules.write(listOf("OUTLINE" to edges, "SKETCH" to sketch))
                val zip = ZipStore.zip(listOf("drawing.dxf" to text.toByteArray(Charsets.US_ASCII)))
                (contentResolver.openOutputStream(uri) ?: error("The file could not be opened")).use { it.write(zip) }
                "Saved ${displayName(uri) ?: DXF_ZIP} (drawing.dxf inside) — open it in AutoCAD and save as DWG if needed"
            } catch (e: Throwable) { "Export failed: ${e.message ?: e}" } finally { bodies.forEach { SsNative.free(it.mesh) } }
            runOnUiThread { fileBusy = false; toast(res) }
        }.start()
    }

    // ---- M9 item 18 + D5: Project (web PJ: ① closed sketch shapes ② a face; Imprinted Body Edges or Sketches), an imprint's
    // Offset (raise / sink) and Remove imprint. Flat faces (a round face: not in the app yet). An imprint belongs to the exact
    // body it was made on (any later edit of the body drops it, as in the web). ----
    /** Is the tap [h] on the imprint's face plane and inside its outline? */
    private fun impInside(im: Imp, h: Hit, x: Double, y: Double): Boolean {
        val info = SsFaces.faceInfo(h.body.mesh, h.face) ?: return false
        if (info[4] * im.n[0] + info[5] * im.n[1] + info[6] * im.n[2] < 0.999) return false
        val ray = SsView.ray(cam, x, y)
        val q = DoubleArray(3) { ray[it] + ray[3 + it] * h.dist }
        val (u, v) = ScaleRules.frame(im.n)
        val pts = DoubleArray(im.loop.size / 3 * 2) { k -> val j = k / 2; val a = if (k % 2 == 0) u else v; (0..2).sumOf { c -> (im.loop[3 * j + c] - im.o[c]) * a[c] } }
        val qx = (0..2).sumOf { c -> (q[c] - im.o[c]) * u[c] }; val qy = (0..2).sumOf { c -> (q[c] - im.o[c]) * v[c] }
        var inside = false
        val n = pts.size / 2
        for (i in 0 until n) { val j = (i + 1) % n; val yi = pts[2 * i + 1]; val yj = pts[2 * j + 1]
            if ((yi > qy) != (yj > qy) && qx < (pts[2 * j] - pts[2 * i]) * (qy - yi) / (yj - yi) + pts[2 * i]) inside = !inside }
        return inside
    }
    private class PjItem(val loop: DoubleArray, val n: DoubleArray)  // world x, y, z; the sketch plane's normal
    private class Pj { val items = mutableListOf<PjItem>(); var body: Extruder.Body? = null; var face = -1; var sketch = false }
    private var pj by mutableStateOf<Pj?>(null)
    private class Imp(val bodyId: Int, val mesh: Long, val o: DoubleArray, val n: DoubleArray, val loop: DoubleArray)
    private val imps = mutableListOf<Imp>()
    private class ImpOp(val imp: Imp) { var d = 1.0; var preview: Extruder.Body? = null; var working = false; var pending = false; var err = "" }
    private var xi by mutableStateOf<Imp?>(null)
    private var impOp by mutableStateOf<ImpOp?>(null)

    private fun liveImps() = imps.filter { im -> extruder.bodies.any { it.id == im.bodyId && it.mesh == im.mesh } }

    private fun startProject() {
        clearSelection()
        pj = Pj()
        toast("Project · tap the closed sketch shapes to project, then the face to project them onto")
        redraw()
    }

    /** The outline of the kept sketch [k]'s region under plane point [uv], in world coordinates. */
    private fun keptLoop(k: KeptSketch, uv: DoubleArray): DoubleArray? {
        val r = SsSketch.regions(k.sketch)
        if (r == 0L) return null
        try {
            val idx = SsSketch.regionAt(r, uv[0], uv[1])
            if (idx < 0) return null
            val d = SsSketch.regionsData(r)
            var at = 1
            for (i in 0 until d[0].toInt()) {
                val nLoops = d[at + 3].toInt(); at += 4
                var outer: DoubleArray? = null
                repeat(nLoops) { li -> val n = d[at].toInt(); if (li == 0) outer = d.copyOfRange(at + 1, at + 1 + 2 * n); at += 1 + 2 * n }
                val nt = d[at].toInt(); at += 1 + 6 * nt
                if (i == idx) {
                    val o = outer ?: return null
                    val w = DoubleArray(o.size / 2 * 3)
                    for (j in 0 until o.size / 2) k.plane.toWorld(o[2 * j], o[2 * j + 1]).copyInto(w, 3 * j)
                    return w
                }
            }
            return null
        } finally { SsSketch.regionsFree(r) }
    }

    private fun pjTap(p: Pj, x: Double, y: Double) {
        val kr = keptRegionAt(x, y)
        val hit = pickAt(x, y)
        if (kr != null && (hit == null || kr.third <= hit.dist + 1e-6)) {
            val k = kept[kr.first]
            val loop = keptLoop(k, kr.second) ?: return
            val i = p.items.indexOfFirst { it.loop.size == loop.size && abs(it.loop[0] - loop[0]) + abs(it.loop[1] - loop[1]) + abs(it.loop[2] - loop[2]) < 1e-9 }
            if (i >= 0) p.items.removeAt(i) else p.items.add(PjItem(loop, k.plane.normal))
        } else if (hit != null) {
            if (p.body === hit.body && p.face == hit.face) { p.body = null; p.face = -1 } else { p.body = hit.body; p.face = hit.face }
        }
        redraw()
    }

    /** web xtLand: a point carried along the item's normal onto the face plane (straight down when they are at right angles). */
    private fun land(w: DoubleArray, n: DoubleArray, o: DoubleArray, nf: DoubleArray, out: DoubleArray, at: Int) {
        val dn = n[0] * nf[0] + n[1] * nf[1] + n[2] * nf[2]
        val dir = if (abs(dn) > 1e-6) n else nf
        val t = ((o[0] - w[0]) * nf[0] + (o[1] - w[1]) * nf[1] + (o[2] - w[2]) * nf[2]) / (dir[0] * nf[0] + dir[1] * nf[1] + dir[2] * nf[2])
        for (c in 0..2) out[at + c] = w[c] + dir[c] * t
    }

    private fun pjDone(p: Pj) {
        if (p.items.isEmpty()) { toast("Select items to project first: tap a closed sketch shape"); return }
        val b = p.body ?: run { toast("Select the projection plane: tap a face of a body"); return }
        val info = SsFaces.faceInfo(b.mesh, p.face)
        if (info == null || info[7] != 1.0) {
            toast(if (SsFaces.faceCylinder(b.mesh, p.face)?.let { it[7] == 1.0 } == true) "Projecting into a bore is not supported yet — pick an outer face"
                  else if (p.sketch) "Sketches can be projected onto a flat face — use Imprinted Body Edges for a round face"
                  else "Imprinted Body Edges on round faces are not in the app yet — pick a flat face")
            return
        }
        val o = doubleArrayOf(info[1], info[2], info[3]); val nf = doubleArrayOf(info[4], info[5], info[6])
        val landed = p.items.map { it -> DoubleArray(it.loop.size).also { out -> for (j in 0 until it.loop.size / 3) land(doubleArrayOf(it.loop[3 * j], it.loop[3 * j + 1], it.loop[3 * j + 2]), it.n, o, nf, out, 3 * j) } }
        pj = null
        if (p.sketch) {
            val f = facePlane(b, p.face) ?: run { toast("Could not read that face"); return }
            sketchOnFace(f)
            step("Project sketch")
            var n = 0
            for (w in landed) {
                val m = w.size / 3
                for (j in 0 until m) {
                    val a = f.toPlane(doubleArrayOf(w[3 * j], w[3 * j + 1], w[3 * j + 2])); val c = f.toPlane(doubleArrayOf(w[3 * ((j + 1) % m)], w[3 * ((j + 1) % m) + 1], w[3 * ((j + 1) % m) + 2]))
                    if (SsSketch.addLine(tools.sketch, a[0], a[1], c[0], c[1], 0) != 0) n++
                }
            }
            toast("Projected as a sketch on the face · $n lines")
        } else {
            step("Project onto ${b.name}")  // the imprint changes no geometry; the step marks it in History
            for (w in landed) imps.add(Imp(b.id, b.mesh, o, nf, w))
            xi = imps.last()
            toast("Imprinted ${landed.size} region${if (landed.size == 1) "" else "s"} on ${b.name} · now Offset Face it")
        }
        redraw()
    }

    /** The solid of the imprint pushed out (d > 0) or in (d < 0) across its face: the outline swept along the normal. */
    private fun impTool(im: Imp, d: Double): Long {
        val e = 1e-3 * (1 + abs(d))
        val z0 = if (d > 0) -e else d; val z1 = if (d > 0) d else e
        val prof = DoubleArray(im.loop.size) { im.loop[it] + im.n[it % 3] * z0 }
        val c = DoubleArray(3) { k -> (0 until im.loop.size / 3).sumOf { im.loop[3 * it + k] } / (im.loop.size / 3) }
        val path = doubleArrayOf(c[0] + im.n[0] * z0, c[1] + im.n[1] * z0, c[2] + im.n[2] * z0, c[0] + im.n[0] * z1, c[1] + im.n[1] * z1, c[2] + im.n[2] * z1)
        return SsMove.sweep(prof, path, 0.0)
    }

    private fun impPreview(op: ImpOp) {
        if (op.working) { op.pending = true; return }
        val b = extruder.bodies.firstOrNull { it.id == op.imp.bodyId && it.mesh == op.imp.mesh } ?: run { impOp = null; xi = null; redraw(); return }
        op.working = true
        val mesh = SsNative.retain(b.mesh); val d = op.d; val im = op.imp
        redraw()
        Thread {
            val tool = if (abs(d) < 1e-6) 0L else impTool(im, d)
            val res = if (tool == 0L) 0L else SsNative.booleanOp(mesh, tool, if (d > 0) UbRules.UNION else UbRules.SUBTRACT)
            if (tool != 0L) SsNative.free(tool)
            SsNative.free(mesh)
            runOnUiThread {
                op.working = false
                if (impOp !== op) { if (res != 0L) SsNative.free(res); return@runOnUiThread }
                op.preview?.let { SsNative.free(it.mesh) }
                op.preview = if (res != 0L) Extruder.Body(b.id, b.name, RV_GREEN, res) else null
                op.err = if (abs(d) < 1e-6) "Set a distance first" else if (res == 0L) "The imprint does not reach the body there" else ""
                if (op.pending) { op.pending = false; impPreview(op) } else redraw()
            }
        }.start()
    }

    private fun impApply(op: ImpOp) {
        val pv = op.preview ?: return
        if (op.working) { toast("Still working · wait a moment"); return }
        val b = extruder.bodies.firstOrNull { it.id == op.imp.bodyId && it.mesh == op.imp.mesh } ?: return
        if (abs(SsNative.volume(pv.mesh)) < 1e-9) { toast("That would remove the whole body"); return }
        val label = "Offset Face ${if (op.d > 0) "+" else ""}${FeatRules.fmt(op.d)} mm"
        step(label)
        replaceBody(b, Extruder.Body(b.id, b.name, b.color, SsNative.retain(pv.mesh)))
        op.preview?.let { SsNative.free(it.mesh) }
        impOp = null; xi = null
        toast(label)
        redraw()
    }

    private fun pjBatches(): List<EditorRenderer.Batch> {
        val out = ArrayList<EditorRenderer.Batch>()
        fun loopLines(w: DoubleArray, color: Int) {
            val n = w.size / 3
            val v = FloatArray(n * 6)
            for (j in 0 until n) for (e in 0..1) for (d in 0..2) v[j * 6 + e * 3 + d] = w[3 * ((j + e) % n) + d].toFloat()
            out.add(EditorRenderer.Batch(GLES30.GL_LINES, color, v, size = 2f, depth = false))
        }
        pj?.items?.forEach { loopLines(it.loop, SW_PICKED) }
        for (im in liveImps()) loopLines(im.loop, if (im === xi) SW_PICKED else IMP_YELLOW)
        return out
    }

    @Composable
    private fun PjRows(p: Pj) {
        version
        SsFoldHandle(panelHint())
        PRow(PR.FIRST) { Text("Project   ① Select items to project (${p.items.size})   ${if (p.body != null) "✅" else "②"} Select projection plane", color = Ss.fg, fontSize = 13.sp) }
        PRow {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Projection Type:", color = Ss.muted, fontSize = 12.sp)
                SsChip("Imprinted Body Edges", !p.sketch, { p.sketch = false; redraw() })
                SsChip("Sketches", p.sketch, { p.sketch = true; redraw() })
            }
        }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Done", true, { pjDone(p) })
                SsChip("Cancel", false, { pj = null; redraw() })
            }
        }
    }

    @Composable
    private fun ImpRows(im: Imp) {
        version
        SsFoldHandle(panelHint())
        val op = impOp
        if (op == null) {
            PRow(PR.FIRST) { Text("Imprint selected · Offset Face raises it (positive) or sinks it (negative)", color = Ss.fg, fontSize = 13.sp) }
            PRow(PR.ACT) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SsChip("Offset Face", true, { val o = ImpOp(im); impOp = o; impPreview(o) })
                    SsChip("Remove imprint", false, { imps.remove(im); xi = null; toast("Imprint removed"); redraw() })
                    SsChip("Deselect", false, { xi = null; redraw() })
                }
            }
        } else {
            PRow(PR.FIRST) { FilSlider("Distance", op.d, -10.0, 10.0, 0.1, "%.1f") { op.d = it; impPreview(op) } }
            if (op.err.isNotEmpty()) PRow { Text(op.err, color = Color(0xFFD32F2F), fontSize = 12.sp) }
            PRow(PR.ACT) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SsChip("Apply", true, { impApply(op) }, enabled = op.preview != null && !op.working)
                    SsChip("Cancel", false, { op.preview?.let { SsNative.free(it.mesh) }; impOp = null; redraw() })
                }
            }
        }
    }

    // ---- M9 items 14-16: Pattern, Rotate axis, Split (web XF: startXf, xfSolids, xfPreview, xfApply) ----
    private class Xf(val kind: Int, val body: Extruder.Body, val box: DoubleArray) {
        var axis = if (kind == XfRules.ROTATE) 2 else 0
        var count = 3; var gap = XfRules.startGap(box, 0); var angle = 90.0; var at = 0.5
        var preview: List<Extruder.Body> = emptyList(); var gen = 0; var working = false
    }
    private var xf by mutableStateOf<Xf?>(null)

    private fun startXf(kind: Int, b: Extruder.Body) {
        if (bodyBusy()) return
        val box = SsMove.bounds(b.mesh) ?: return
        val x = Xf(kind, b, box)
        xf = x
        xfPreview(x)
    }

    private fun xfDrop() {
        val x = xf ?: return
        x.gen++
        x.preview.forEach { SsNative.free(it.mesh) }
        x.preview = emptyList()
        xf = null
    }

    /** web xfSolids (worker): the copies, the turned body, or the two halves. */
    private fun xfSolids(kind: Int, mesh: Long, box: DoubleArray, axis: Int, count: Int, gap: Double, angle: Double, at: Double): List<Long> = when (kind) {
        XfRules.PATTERN -> XfRules.patternMoves(axis, count, gap).map { SsMove.transform(mesh, it) }.filter { it != 0L }
        XfRules.ROTATE -> listOf(SsMove.transform(mesh, SsMove.rotation(DoubleArray(3).also { it[axis] = 1.0 }, angle, XfRules.centre(box)))).filter { it != 0L }
        else -> XfRules.splitPlanes(box, axis, at).map { (n, d) -> SsMove.trimPlane(mesh, n, d) }
            .filter { it != 0L }.filter { m -> (abs(SsNative.volume(m)) > 1e-9).also { if (!it) SsNative.free(m) } }
    }

    private fun xfPreview(x: Xf) {
        val g = ++x.gen
        val mesh = SsNative.retain(x.body.mesh)
        val kind = x.kind; val box = x.box; val axis = x.axis; val count = x.count; val gap = x.gap; val angle = x.angle; val at = x.at
        x.working = true
        redraw()
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val res = xfSolids(kind, mesh, box, axis, count, gap, angle, at)
            SsNative.free(mesh)
            timeLog(listOf("Pattern", "Rotate axis", "Split")[kind] + " preview", t0)
            val color = if (kind == XfRules.SPLIT) XF_SPLIT else RV_GREEN
            runOnUiThread {
                if (xf !== x || x.gen != g) { res.forEach { SsNative.free(it) }; return@runOnUiThread }
                x.working = false
                x.preview.forEach { SsNative.free(it.mesh) }
                x.preview = res.map { Extruder.Body(-1, "", color, it) }
                redraw()
            }
        }.start()
    }

    /** web xfApply: one undo step ("Pattern", "Rotate around axis", "Split body"). */
    private fun xfApply(x: Xf) {
        if (x.working) { toast("Still working · wait a moment"); return }
        val b = x.body
        if (b !in extruder.bodies) { xfDrop(); redraw(); return }
        val pre = extruder.bodies.toList()
        val before = pre.map { it.id }.toSet()
        when (x.kind) {
            XfRules.PATTERN -> {
                if (x.preview.isEmpty()) return
                step("Pattern")
                val made = x.preview.map { pv -> extruder.namedBody(SsNative.retain(pv.mesh), "x").let { Extruder.Body(it.id, b.name + " copy", it.color, it.mesh) } }
                extruder.setBodies(extruder.bodies + made)
                made.forEach { SsNative.free(it.mesh) }
                toast("${made.size + 1} bodies in a row")
            }
            XfRules.ROTATE -> {
                val pv = x.preview.firstOrNull() ?: return
                step("Rotate around axis")
                replaceBody(b, Extruder.Body(b.id, b.name, b.color, SsNative.retain(pv.mesh)))
                toast("Rotated ${b.name}")
            }
            else -> {
                if (x.preview.size < 2) { toast("The plane does not cross the body"); return }
                step("Split body")
                val made = x.preview.map { pv -> extruder.namedBody(SsNative.retain(pv.mesh), "x").let { Extruder.Body(it.id, b.name, it.color, it.mesh) } }
                extruder.setBodies(extruder.bodies.filter { it !== b } + made)
                made.forEach { SsNative.free(it.mesh) }
                if (selBody === b) clearSelection()
                toast("Split into ${made.size} bodies")
            }
        }
        if (extruder.bodies.size != pre.size || extruder.bodies.any { it !in pre })  // M9 item 19
            pushFeat(listOf("Pattern", "Rotate around axis", "Split body")[x.kind], b.id,
                FeatP.Xf(x.kind, x.axis, x.count, x.gap, x.angle, x.at, extruder.bodies.map { it.id }.filter { it !in before }), pre)
        xfDrop()
        redraw()
    }

    /** web XF panel. */
    @Composable
    private fun XfRows(x: Xf) {
        version
        SsFoldHandle(panelHint())
        PRow(PR.FIRST) { Text(XfRules.note(x.kind), color = Ss.muted, fontSize = 12.sp) }
        PRow {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((i, n) in XfRules.AXES.withIndex()) SsChip((if (x.kind == XfRules.SPLIT) "Across " else "Axis ") + n, x.axis == i, {
                    x.axis = i
                    if (x.kind == XfRules.PATTERN) x.gap = XfRules.startGap(x.box, i)
                    xfPreview(x)
                })
            }
        }
        when (x.kind) {
            XfRules.PATTERN -> {
                PRow { FilSlider("Count", x.count.toDouble(), 2.0, 20.0, 1.0, "%.0f") { x.count = XfRules.count(it); xfPreview(x) } }
                PRow { FilSlider("Spacing", x.gap, 0.1, 50.0, 0.1, "%.1f") { x.gap = it; xfPreview(x) } }
            }
            XfRules.ROTATE -> PRow { FilSlider("Angle °", x.angle, -180.0, 180.0, 5.0, "%.0f") { x.angle = it; xfPreview(x) } }
            else -> PRow { FilSlider("Position %", x.at * 100, 1.0, 99.0, 1.0, "%.0f") { x.at = XfRules.at(it); xfPreview(x) } }
        }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Apply", true, { xfApply(x) }, enabled = !x.working)
                SsChip("Cancel", false, { xfDrop(); redraw() })
            }
        }
    }

    /** web startRevolvePick: the selected shape (or every closed shape), then an axis. */
    private fun startRevolve() {
        if (plane == null || tools.regions().isEmpty()) { toast("Draw a closed shape first"); return }
        val sel = tools.selectedRegion()
        rv = Rv(if (sel >= 0) listOf(sel) else null)
        toast("Tap the line to revolve around")
        redraw()
    }

    private fun rvDrop() {
        val r = rv ?: return
        r.gen++
        r.preview.forEach { SsNative.free(it.mesh) }
        r.preview = emptyList()
        rv = null
    }

    private fun rvAxis(r: Rv, ax: DoubleArray) { r.axis = ax; rvPreview(r) }

    /** The regions' loops (outline, holes) on the sketch plane. */
    private fun rvRegions(r: Rv): List<List<DoubleArray>> {
        val regs = tools.regions()
        return (r.only ?: regs.indices.toList()).mapNotNull { regs.getOrNull(it)?.loops }
    }

    /** The solids for the current angle / height (worker thread): handles, or the web's message. */
    private fun rvBuild(plan: RevolveRules.Plan, ang: Double, h: Double): Any {
        val out = ArrayList<Long>()
        for (loops in plan.loops) {
            var m = SsMove.revolve(loops[0], ang, h, plan.frame)
            if (m == 0L) { out.forEach { SsNative.free(it) }; return SsMove.revolveError() }
            for (hole in loops.drop(1)) {
                val c = SsMove.revolve(hole, ang, h, plan.frame)
                if (c == 0L) continue
                val n = SsNative.booleanOp(m, c, UbRules.SUBTRACT)
                SsNative.free(c)
                if (n != 0L) { SsNative.free(m); m = n }
            }
            out.add(m)
        }
        return out
    }

    /** web rvPreview: the result drawn green while the angle and height are set (worked out off the UI thread). */
    private fun rvPreview(r: Rv) {
        val ax = r.axis ?: return
        val p = plane ?: return
        val plan = RevolveRules.plan(ax, rvRegions(r), p.basis)
        if (plan is String) { toast(plan); redraw(); return }
        plan as RevolveRules.Plan
        val g = ++r.gen
        val ang = r.angle; val h = r.height
        r.working = true
        redraw()
        Thread {
            val t0 = System.nanoTime()
            val res = rvBuild(plan, ang, h)
            val bodies = (res as? List<*>)?.map { Extruder.Body(-1, "Revolve", RV_GREEN, it as Long) }
            if (BuildConfig.DEBUG && bodies != null)
                android.util.Log.d("SsRevolve", "${bodies.sumOf { SsNative.triangleCount(it.mesh) }} triangles, ${(System.nanoTime() - t0) / 1e6} ms")
            runOnUiThread {
                if (rv !== r || r.gen != g) { bodies?.forEach { SsNative.free(it.mesh) }; return@runOnUiThread }
                r.working = false
                r.preview.forEach { SsNative.free(it.mesh) }
                r.preview = bodies ?: emptyList()
                if (res is String) toast(res)
                redraw()
            }
        }.start()
    }

    /** web rvSet. */
    private fun rvSet(r: Rv, angle: Double = r.angle, height: Double = r.height) {
        r.height = height
        r.angle = RevolveRules.clampAngle(angle, height)
        rvPreview(r)
    }

    /** web revolveDone: the bodies join the model (one undo step), the sketch stays. */
    private fun rvDone(r: Rv) {
        if (r.axis == null) return
        if (r.working) { toast("Still working · wait a moment"); return }
        if (r.preview.isEmpty()) { rvPreview(r); return }
        val hand = RevolveRules.hand(r.angle, r.height)
        step("Revolve")
        val made = r.preview.map { extruder.namedBody(SsNative.retain(it.mesh), "Revolve") }
        extruder.setBodies(extruder.bodies + made)
        made.forEach { SsNative.free(it.mesh) }
        rvDrop()
        tools.clearRegion()
        toast(if (hand.isNotEmpty()) hand else if (made.size == 1) "Revolved around the line" else "Revolved ${made.size} shapes around the line")
        redraw()
    }

    /** The web RV panel. */
    @Composable
    private fun RvRows(r: Rv) {
        SsFoldHandle(panelHint())
        val ax = r.axis
        if (ax == null) {
            PRow(PR.FIRST) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    plane?.let { p -> for ((name, seg) in RevolveRules.axes(p.basis)) SsChip(name, false, { rvAxis(r, seg) }) }
                    SsChip("Vertical axis", false, { rvAxis(r, doubleArrayOf(0.0, 0.0, 0.0, 1.0)) })
                    SsChip("Cancel", false, { rvDrop(); redraw() })
                }
            }
            return
        }
        PRow(PR.FIRST) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.onGloballyPositioned { rvAngleAt = anchorOf(it) }) {
                    SsChip("Angle ${RevolveRules.num(r.angle)}°", false, {
                        keypad = Keypad("ANGLE", r.angle, rvAngleAt, unit = "°") { t ->
                            val v = t.trim().removeSuffix("°").toDoubleOrNull()
                            if (v == null || v == 0.0) "Type an angle in degrees, for example 360" else { rvSet(r, angle = v); null }
                        }
                    })
                }
                Box(Modifier.onGloballyPositioned { rvHeightAt = anchorOf(it) }) {
                    SsChip("Height ${RevolveRules.num(r.height)} mm", false, {
                        keypad = Keypad("HEIGHT", r.height, rvHeightAt) { t ->
                            val v = t.trim().removeSuffix("mm").trim().toDoubleOrNull()
                            if (v == null) "Type a height in mm, for example -60" else { rvSet(r, height = v); null }
                        }
                    })
                }
            }
        }
        RevolveRules.note(r.angle, r.height)?.let { n -> PRow { Text(n, color = Ss.muted, fontSize = 13.sp) } }
        PRow { FilSlider("Angle °", max(-360.0, min(360.0, r.angle)), -360.0, 360.0, 5.0, "%.0f") { v -> r.angle = if (v == 0.0) 1.0 else v; rvPreview(r) } }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Done", true, { rvDone(r) })
                SsChip("Cancel", false, { rvDrop(); redraw() })
            }
        }
    }

    // ---- bolt task: Section View (web x24Section / secSync / secPill): the half away from the eye, cut faces yellow ----

    private class Sec(val axis: Int, val n: DoubleArray, val d: Double = 0.0) { val key get() = "${n.toList()}|$d" }
    private var sec by mutableStateOf<Sec?>(null)
    /** Per body id: the mesh and key it was cut for, and the cut half + the yellow cap (a thin slab on the cut face). */
    private class SecCut(val mesh: Long, val key: String, val shown: List<Extruder.Body>)
    private val secCuts = HashMap<Int, SecCut>()
    private var secGen = 0
    private var secRunning = false
    private var secAgain = false

    /** web x24Section: on with the axis most along the view (or [axis]), keeping the half away from the eye. */
    private fun section(on: Boolean, axis: Int? = null) {
        if (on) {
            val eye = SsView.position(cam)
            val dir = DoubleArray(3) { cam[it] - eye[it] }
            val k = axis ?: (0..2).maxByOrNull { abs(dir[it]) }!!
            val n = DoubleArray(3); n[k] = if (dir[k] > 0) 1.0 else -1.0
            sec = Sec(k, n)
            clearSelection()
            toast("Section View ON")
        } else { sec = null; toast("Section View OFF") }
        secSync()
    }

    private fun secFlip() { val s = sec ?: return; sec = Sec(s.axis, DoubleArray(3) { -s.n[it] }, -s.d); secSync() }

    /** web secSync: cut every shown body that has no cut for its mesh and the plane yet (on a worker). */
    private fun secSync() {
        val s = sec
        if (s == null) { secCuts.values.forEach { c -> c.shown.forEach { SsNative.free(it.mesh) } }; secCuts.clear(); redraw(); return }
        val todo = extruder.shown.filter { b -> secCuts[b.id]?.let { it.mesh != b.mesh || it.key != s.key } ?: true }
        val alive = extruder.shown.map { it.id }.toSet()
        for (id in secCuts.keys.filter { it !in alive }) secCuts.remove(id)?.shown?.forEach { SsNative.free(it.mesh) }
        if (todo.isEmpty()) { redraw(); return }
        if (secRunning) { secAgain = true; return }
        secRunning = true
        val g = ++secGen
        val jobs = todo.map { Triple(it, SsNative.retain(it.mesh), it.bounds) }
        Thread {
            val out = jobs.map { (b, m, bb) ->
                val size = max(1.0, hypot(hypot(bb[3] - bb[0], bb[4] - bb[1]), bb[5] - bb[2]))
                val half = SsMove.trimPlane(m, s.n, s.d)
                val eps = 2e-3 * size  // the cap: the body between d - eps and d, drawn yellow in front of the cut
                val a = SsMove.trimPlane(m, s.n, s.d - eps)
                val cap = if (a != 0L) SsMove.trimPlane(a, DoubleArray(3) { -s.n[it] }, -s.d).also { SsNative.free(a) } else 0L
                SsNative.free(m)
                // M10 K8: a body wholly on the cut-away side trims to an empty mesh; drawing it crashed the GL thread
                // (EditorRenderer.drawMesh: newPosition > limit, run 46388380365, Sky section line): not shown
                fun part(h: Long, color: Int) = if (h == 0L) null else if (SsNative.triangleCount(h) == 0) { SsNative.free(h); null } else Extruder.Body(b.id, b.name, color, h)
                // owner 2026-12-01: in Sky the cut is the HTML's orange (#D85A30)
                val shown = listOfNotNull(part(half, b.color), part(cap, if (skyMade && sky.on) 0xd85a30 else SEC_YELLOW))
                Triple(b, s.key, shown)
            }
            runOnUiThread {
                secRunning = false
                if (g != secGen || sec?.key != s.key) out.forEach { o -> o.third.forEach { SsNative.free(it.mesh) } }
                else for ((b, key, shown) in out) { secCuts.remove(b.id)?.shown?.forEach { SsNative.free(it.mesh) }; secCuts[b.id] = SecCut(b.mesh, key, shown) }
                if (secAgain || sec?.key != s.key) { secAgain = false; secSync() } else redraw()
            }
        }.start()
    }

    /** The bodies drawn while Section View is on: each body's cut half and cap (the whole body until its cut is ready). */
    private fun secShown(list: List<Extruder.Body>): List<Extruder.Body> {
        val s = sec ?: return list
        if (list.any { b -> secCuts[b.id]?.let { it.mesh != b.mesh || it.key != s.key } ?: true }) secSyncIfStale()
        return list.flatMap { b -> secCuts[b.id]?.takeIf { it.mesh == b.mesh && it.key == s.key }?.shown ?: listOf(b) }
    }

    private var secPending = false
    private fun secSyncIfStale() { if (secPending) return; secPending = true; glView.post { secPending = false; if (sec != null) secSync() } }

    /** web #x24-sec: the dark pill under the top bar: "Section View ON", X Y Z, ⇄, ✕. */
    @Composable
    private fun SecPill() {
        val s = sec ?: return
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
            Row(Modifier.padding(top = 66.dp).ssShadow(10.dp, 2.dp, 10.dp, 0x4D000000).background(Color(0xFF2B2F38), RoundedCornerShape(16.dp))
                .padding(start = 14.dp, end = 8.dp, top = 5.dp, bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Section View ON", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                @Composable fun B(t: String, on: Boolean, f: () -> Unit) = Text(t, color = if (on) Color(0xFF222222) else Color.White,
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.background(if (on) Color(0xFFF2C94C) else Color(0xFF4A5060), RoundedCornerShape(10.dp))
                        .clickable(onClick = f).padding(horizontal = 8.dp, vertical = 3.dp))
                for (a in 0..2) B("XYZ"[a].toString(), a == s.axis) { section(true, a) }
                B("⇄", false) { secFlip() }
                B("✕", false) { section(false) }
            }
        }
    }

    // ---- bolt task: Polygon (web v27 PG: tap the centre, then a corner; the sides and across-flats labels type them) ----

    private class Pg(n: Int) {
        var n by mutableStateOf(n)
        var c by mutableStateOf<DoubleArray?>(null)
        var v by mutableStateOf<DoubleArray?>(null)
        var ids by mutableStateOf<List<Int>>(emptyList())
        var lock by mutableStateOf(false)
    }
    private var pg by mutableStateOf<Pg?>(null)
    private var pgSides = 8

    /** web startPolygon. */
    private fun startPolygon() {
        if (plane == null) { toast("Pick a sketch plane first"); return }
        if (tools.tool != SketchTools.LINE) setTool(SketchTools.LINE)
        pg = Pg(pgSides)
        toast("Polygon · tap the centre, then a corner")
        redraw()
    }

    /** web pgPlace: the polygon's lines in the sketch, replacing the previous version of it (one undo step). */
    private fun pgPlace(g: Pg, c: DoubleArray, v: DoubleArray, n: Int, name: String = "Polygon") {
        step(name)
        for (id in g.ids) SsSketch.removeLine(tools.sketch, id)
        val shape = SsSketch.newShape(tools.sketch)
        val pts = PolygonRules.points(c, v, n)
        g.ids = List(n) { i -> val a = pts[i]; val b = pts[(i + 1) % n]; SsSketch.addLine(tools.sketch, a[0], a[1], b[0], b[1], shape) }
        g.c = c; g.v = v; g.n = n; pgSides = n
        tools.clearRegion()
        redraw()
    }

    /** web pgTap: centre, then a corner; a tap after a placed polygon starts a new one. */
    private fun pgTap(g: Pg, x: Double, y: Double) {
        val p = plane ?: return
        val h = SsView.planeRayHit(p.basis, SsView.ray(cam, x, y)) ?: return
        val q = tools.snap(doubleArrayOf(h[0], h[1]))
        var cur = g
        if (cur.ids.isNotEmpty()) { cur = Pg(cur.n); pg = cur }
        val c = cur.c
        if (c == null) { cur.c = q; toast("Polygon · ${cur.n} sides · tap a corner"); redraw(); return }
        if (hypot(q[0] - c[0], q[1] - c[1]) < 1e-9) return
        pgPlace(cur, c, q, cur.n)
        toast("Tap \"${cur.n} Sides\" or the size to type them")
    }

    /** web pgOverlay: "N Sides" above the polygon (or the centre) and its across-flats size below; tap to type. */
    @Composable
    private fun PgLabels(p: SketchPlane, wpp: Double) {
        val g = pg ?: return
        val c = g.c ?: return
        val v = g.v
        val pts = v?.let { PolygonRules.points(c, it, g.n) }
        val topY = pts?.maxOf { it[1] }?.plus(22 * wpp) ?: (c[1] + 30 * wpp)
        SsView.project(cam, worldOf(p, c[0], topY))?.let { sp ->
            At(sp[0], sp[1], 0f, 0.5f) {
                PgPill("${g.n} Sides") {
                    keypad = Keypad("SIDES", g.n.toDouble(), doubleArrayOf(sp[0] + 40, sp[1]), unit = " Sides") { t ->
                        val k = t.trim().removeSuffix("Sides").trim().toDoubleOrNull() ?: return@Keypad "Type a number of sides, 3 to 64"
                        val n = PolygonRules.sides(k)
                        val vv = g.v
                        if (vv != null && g.ids.isNotEmpty()) pgPlace(g, c, vv, n, "$n Sides") else { g.n = n; pgSides = n; redraw() }
                        null
                    }
                }
            }
        }
        if (v == null || pts == null) return
        val r = hypot(v[0] - c[0], v[1] - c[1])
        val botY = pts.minOf { it[1] } - 24 * wpp
        SsView.project(cam, worldOf(p, c[0], botY))?.let { sp ->
            At(sp[0], sp[1], 0f, 0.5f) {
                PgPill(xtNum(PolygonRules.af(r, g.n))) {
                    keypad = Keypad("DISTANCE", PolygonRules.af(r, g.n), doubleArrayOf(sp[0] + 40, sp[1])) { t ->
                        val af = SsSketch.parseLength(t)
                        if (af.isNaN() || af <= 0) "Type a size in mm, for example 19" else { pgPlace(g, c, PolygonRules.cornerFor(c, v, g.n, af), g.n, "Polygon size"); null }
                    }
                }
            }
        }
    }

    /** web .x24-pill.big: white, 1 px #c8cfdb border, radius 12, mono 600 13 px, padding 4 x 11; 48 dp to tap. */
    @Composable
    private fun PgPill(text: String, onTap: () -> Unit) {
        Box(Modifier.clickable(onClick = onTap).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Text(text, style = SsText.mono, fontSize = 13.sp, color = Color(0xFF1A1D24),
                modifier = Modifier.ssShadow(4.dp, 1.dp, 4.dp, 0x2E000000).background(Color.White, RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0xFFC8CFDB), RoundedCornerShape(12.dp)).padding(horizontal = 11.dp, vertical = 4.dp))
        }
    }

    /** The web PG panel: "N Sides", Lock center (once there is a centre), Done. */
    @Composable
    private fun PgRows(g: Pg) {
        SsFoldHandle(panelHint())
        PRow(PR.ACT) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("${g.n} Sides", false, {
                    keypad = Keypad("SIDES", g.n.toDouble(), null, unit = " Sides") { t ->
                        val k = t.trim().removeSuffix("Sides").trim().toDoubleOrNull() ?: return@Keypad "Type a number of sides, 3 to 64"
                        val n = PolygonRules.sides(k)
                        val c = g.c; val v = g.v
                        if (c != null && v != null && g.ids.isNotEmpty()) pgPlace(g, c, v, n, "$n Sides") else { g.n = n; pgSides = n; redraw() }
                        null
                    }
                })
                if (g.c != null) SsChip(if (g.lock) "🔒 Center locked" else "Lock center", g.lock, { g.lock = !g.lock; redraw() })
                SsChip("Done", true, { pg = null; redraw() })
            }
        }
    }

    // ---- owner 2026-11-18: Lattice deform (3ds Max FFD): control points round the body, the body follows smoothly ----

    private class Lat(val body: Extruder.Body, var base: Long, var lat: LatticeRules.Lattice, val capped: Boolean) {
        var moved: DoubleArray = lat.rest.copyOf()
        val sel = LinkedHashSet<Int>()
        var preview: Extruder.Body? = null
        var working = false
        var pending = false
        var boxSelect by mutableStateOf(false)
        var rect: DoubleArray? = null       // x0, y0, x1, y1 while a frame is dragged
        var dragFrom: DoubleArray? = null   // the points as they were when the gizmo drag began
        var typeName by mutableStateOf("4×4×4")
        var scalePct by mutableStateOf(100.0)
        var rev by mutableStateOf(0)       // bumped on every change, so the panel follows
        // owner 2026-11-18 review: per-axis scale, the whole lattice, Only In Volume / All Vertices, Tension / Continuity
        var uniform by mutableStateOf(true)
        val axisPct = doubleArrayOf(100.0, 100.0, 100.0)
        var whole by mutableStateOf(false)
        var allVertices by mutableStateOf(false)
        var tension by mutableStateOf(0.0)
        var continuity by mutableStateOf(0.0)
        // docs/CLAY.md: the lattice on a part of the body: its box (null: the whole body), the soft border inside it
        var part: DoubleArray? = null
        var soft = 0.0
        var framing by mutableStateOf(false)   // the next frame picks the part
        var front by mutableStateOf(false)     // only the side that faces the eye
        fun box(nx: Int, ny: Int, nz: Int) = part?.let { LatticeRules.box(it, nx, ny, nz, 0.0) } ?: LatticeRules.box(body.bounds, nx, ny, nz)
        fun open() = part?.let { ClayRules.openSides(it, body.bounds) } ?: 63
        /** The box the points inside follow in. */
        fun region() = part ?: lat.frame.let { f -> doubleArrayOf(f[0], f[1], f[2], f[0] + f[3], f[1] + f[7], f[2] + f[11]) }
        /** A body with a control cage: the lattice moves the cage's points, when enough of them are inside. */
        fun cage(): Clay? = body.clay?.takeIf { c ->
            val r = region()
            lat.kind == LatticeRules.BOX && (part == null || (0 until c.cage[0].toInt()).count { p -> (0..2).all { c.cage[3 + 3 * p + it] > r[it] && c.cage[3 + 3 * p + it] < r[3 + it] } } >= 4)
        }
        /** The points the gizmo and Scale work on: all of them in Lattice mode, else the picked ones. */
        fun eff(): Collection<Int> = if (whole) (0 until lat.count).toList() else sel
    }
    private var lat by mutableStateOf<Lat?>(null)
    private val latMover by lazy { Mover(cam) }
    private var latGrab: Mover.Handle? = null

    /** Lattice deform on [b]: the body refined (edges up to 1/60 of its size, at most 150,000 triangles) on a worker,
     *  then a 4x4x4 box lattice round it. */
    private fun startLattice(b: Extruder.Body, part: DoubleArray? = null) {
        if (bodyBusy()) return
        endMove()
        moveBusy = true
        toast("Lattice deform…")
        val mesh = SsNative.retain(b.mesh)
        val bb = b.bounds
        val diag = hypot(hypot(bb[3] - bb[0], bb[4] - bb[1]), bb[5] - bb[2])
        Thread {
            val r = SsMove.latticeRefine(mesh, max(diag / 60, 1e-4), LatticeRules.MAX_TRIS)
            val capped = SsMove.latticeCapped()
            SsNative.free(mesh)
            runOnUiThread {
                moveBusy = false
                if (r == 0L || b !in extruder.bodies) { if (r != 0L) SsNative.free(r); toast("Operation failed because the resulting body wouldn't be valid"); redraw(); return@runOnUiThread }
                clearSelection()
                lat = Lat(b, r, LatticeRules.box(bb, 4, 4, 4), capped)
                toast(if (capped) "The body is big · refined only up to 150,000 triangles, the bend may show facets"
                      else "Lattice deform · tap control points, then drag the gizmo")
                if (part != null) latPartSet(lat!!, part, 3, null)
                redraw()
            }
        }.start()
    }

    private fun latDrop() {
        val l = lat ?: return
        lat = null
        l.preview?.let { SsNative.free(it.mesh) }
        SsNative.free(l.base)
        latMover.session = null
        latGrab = null
    }

    /** A new lattice (type change or Reset): the points back at rest, nothing picked, the body as it was. */
    private fun latSet(l: Lat, nl: LatticeRules.Lattice, name: String) {
        l.lat = nl; l.moved = nl.rest.copyOf(); l.sel.clear(); l.typeName = name; l.scalePct = 100.0; l.axisPct.fill(100.0)
        l.preview?.let { SsNative.free(it.mesh) }; l.preview = null
        l.rev++
        redraw()
    }

    /** The part inside the frame [r] (dp); framed again from another side, only what both frames hold. */
    private fun latPart(l: Lat, r: DoubleArray) {
        if (moveBusy) return
        moveBusy = true
        val c = cam.copyOf(); val eye = SsView.position(c); val tris = l.body.tris; val front = l.front; val was = l.part
        Thread {
            val b = ClayRules.partBox(tris, { SsView.project(c, it) }, { SceneRules.sub(eye, it) }, r, front, was)
            runOnUiThread {
                moveBusy = false
                if (lat !== l) return@runOnUiThread
                if (b == null) { toast("Nothing of the body in the frame"); redraw() } else latPartSet(l, b, l.lat.n[0].coerceAtMost(3), null)
            }
        }.start()
    }

    /** The lattice on the part of the body inside [box] (null: the whole body again): that part cut finer on a worker. */
    private fun latPartSet(l: Lat, box: DoubleArray?, n: Int, soft: Double?) {
        if (moveBusy) return
        moveBusy = true
        val src = l.body.mesh.let { SsNative.retain(it) }
        val on = box ?: l.body.bounds
        val diag = sqrt((0..2).sumOf { (on[3 + it] - on[it]).let { d -> d * d } })
        Thread {
            val r = if (box == null) SsMove.latticeRefine(src, max(diag / 60, 1e-4), LatticeRules.MAX_TRIS) else SsClay.refinePart(src, box, max(diag / 50, 1e-4), LatticeRules.MAX_TRIS)
            SsNative.free(src)
            runOnUiThread {
                moveBusy = false
                if (r == 0L || lat !== l) { if (r != 0L) SsNative.free(r); redraw(); return@runOnUiThread }
                SsNative.free(l.base); l.base = r
                l.part = box
                l.soft = soft ?: ((0..2).minOf { on[3 + it] - on[it] } / 3)
                l.whole = false; l.allVertices = false; l.framing = false
                latSet(l, l.box(n, n, n), "$n×$n×$n")
            }
        }.start()
    }

    /** The deformed body for the points as they are, made on a worker (changes meanwhile are taken up when it is done). */
    private fun latChanged(l: Lat) {
        l.rev++
        if (l.working) { l.pending = true; redraw(); return }
        l.working = true
        val ll = l.lat; val mv = l.moved.copyOf()
        val flags = if (l.allVertices) 1 else 0; val ten = l.tension / 100; val con = l.continuity / 100
        val m = SsNative.retain(l.base)
        val cage = l.cage(); val part = l.part != null; val region = l.region(); val soft = if (part) l.soft else 0.0; val open = l.open()
        Thread {
            val t0 = System.nanoTime()
            var made: Clay? = null
            var err: String? = null
            val r = if (cage != null) {
                val p = SsClay.latticePoints(cage.cage.copyOfRange(3, 3 + 3 * cage.cage[0].toInt()), ll.n, ll.frame, ll.rest, mv, region, soft, open, ten, con)
                made = p?.let { Clay(cage.cage.copyOf().also { c -> p.copyInto(c, 3) }, cage.level) }
                (made?.let { SsClay.mesh(it.cage, it.level) } ?: 0L).also { if (it == 0L) err = SsClay.error() }
            } else if (part) SsClay.latticePart(m, ll.n, ll.frame, ll.rest, mv, region, soft, open, ten, con).also { if (it == 0L) err = SsClay.error() }
            else SsMove.lattice(m, ll.kind, ll.n, ll.frame, ll.rest, mv, flags, ten, con).also { if (it == 0L) err = SsMove.latticeError() }
            val nb = if (r != 0L) Extruder.Body(l.body.id, l.body.name, l.body.color, r).withClay(made) else null
            if (BuildConfig.DEBUG) android.util.Log.d("SsLattice", "${SsNative.triangleCount(m)} triangles, ${(System.nanoTime() - t0) / 1e6} ms")
            SsNative.free(m)
            runOnUiThread {
                l.working = false
                if (lat !== l) { nb?.let { SsNative.free(it.mesh) }; return@runOnUiThread }
                if (nb != null) { l.preview?.let { SsNative.free(it.mesh) }; l.preview = nb } else err?.let { toast(it) }
                if (l.pending) { l.pending = false; latChanged(l) } else redraw()
            }
        }.start()
    }

    private fun latApply() {
        val l = lat ?: return
        if (l.working || l.pending) { toast("Still working · wait a moment"); return }
        val p = l.preview
        if (p == null) { toast("Nothing applied · move control points first"); return }
        if (l.body !in extruder.bodies) { latDrop(); redraw(); return }
        step(if (l.part != null) "Lattice on a part" else "Lattice deform")
        val nb = Extruder.Body(l.body.id, l.body.name, l.body.color, SsNative.retain(p.mesh)).withClay(p.clay)
        replaceBody(l.body, nb)
        latDrop()
        toast("Lattice deform applied · Undo takes it back")
        redraw()
    }

    /** The control points on screen (x, y each; NaN when behind the eye). */
    private fun latScreen(l: Lat): DoubleArray {
        val out = DoubleArray(2 * l.lat.count)
        for (c in 0 until l.lat.count) {
            val q = SsView.project(cam, doubleArrayOf(l.moved[3 * c], l.moved[3 * c + 1], l.moved[3 * c + 2]))
            out[2 * c] = q?.get(0) ?: Double.NaN; out[2 * c + 1] = q?.get(1) ?: Double.NaN
        }
        return out
    }

    /** The gizmo on the picked points: their centre, the world axes. */
    private fun latTarget(l: Lat): Mover.Target? {
        val e = l.eff()
        if (e.isEmpty()) return null
        val f = l.lat.frame
        val diag = sqrt((0..2).sumOf { d -> (f[3 + d] + f[6 + d] + f[9 + d]).let { it * it } })
        val axes = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))
        return Mover.Target(null, LatticeRules.centre(l.moved, e), axes, diag / 2, diag, false)
    }

    /** A tap: the nearest control point (24 dp) is picked or unpicked; a tap on nothing unpicks all. */
    private fun latTap(l: Lat, x: Double, y: Double) {
        if (l.whole) return  // Lattice mode: the gizmo works on the whole lattice
        val c = LatticeRules.nearest(latScreen(l), x, y, 24.0)
        if (c < 0) l.sel.clear() else if (!l.sel.remove(c)) l.sel.add(c)
        l.rev++
        redraw()
    }

    /** The lattice lines (orange, as in 3ds Max), its points (picked ones red) and the gizmo, for the renderer. */
    private fun latBatches(l: Lat): List<EditorRenderer.Batch> {
        val out = ArrayList<EditorRenderer.Batch>()
        val lines = l.lat.lines()
        val v = FloatArray(lines.size * 6)
        for ((n, p) in lines.withIndex()) for (e in 0..1) for (d in 0..2) v[n * 6 + e * 3 + d] = l.moved[3 * p[e] + d].toFloat()
        // owner 2026-11-18 review: clear orange lines (2 dp) and points (radius 6 dp), the picked ones red (radius 7 dp)
        out.add(EditorRenderer.Batch(GLES30.GL_LINES, LAT_ORANGE, v, size = 2f, depth = false))
        val picked = l.eff().toSet()
        val free = (0 until l.lat.count).filter { it !in picked }
        out.add(EditorRenderer.Batch(GLES30.GL_POINTS, LAT_ORANGE, FloatArray(free.size * 3) { l.moved[3 * free[it / 3] + it % 3].toFloat() }, size = 12f))
        if (picked.isNotEmpty()) {
            val s = picked.toList()
            out.add(EditorRenderer.Batch(GLES30.GL_POINTS, LAT_PICKED, FloatArray(s.size * 3) { l.moved[3 * s[it / 3] + it % 3].toFloat() }, size = 14f))
            latTarget(l)?.let { t -> out.addAll(latMover.batches(latMover.live(t))) }
        }
        return out
    }

    @Composable
    private fun LatRect() {
        val r = lat?.rect ?: clay?.rect ?: return
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val d = density
            val tl = androidx.compose.ui.geometry.Offset((minOf(r[0], r[2]) * d).toFloat(), (minOf(r[1], r[3]) * d).toFloat())
            val sz = androidx.compose.ui.geometry.Size((abs(r[2] - r[0]) * d).toFloat(), (abs(r[3] - r[1]) * d).toFloat())
            drawRect(Ss.accent.copy(alpha = 0.12f), tl, sz)
            drawRect(Ss.accent, tl, sz, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * d))
        }
    }

    /** The Lattice deform panel (the native Bend / Shell layout): type, picking, the whole lattice, scale (uniform or per
     *  axis), Only In Volume / All Vertices, Tension / Continuity, Reset, Apply / Cancel. Chip rows wrap to more lines. */
    @Composable
    private fun LatRows(l: Lat) {
        l.rev
        SsFoldHandle(panelHint())
        val bb = l.body.bounds
        PRow(PR.FIRST) {  // docs/CLAY.md: the whole body, or the part inside a frame
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Whole body", l.part == null && !l.framing, { if (l.part != null) latPartSet(l, null, 4, null) else { l.framing = false; redraw() } })
                SsChip(if (l.part == null) "Frame a part" else "Frame again", l.framing, { l.framing = !l.framing; l.boxSelect = false; redraw() })
                if (l.framing || l.part != null) SsChip("Front side only", l.front, { l.front = !l.front; redraw() })
                l.part?.let { p ->
                    for (d in 0..2) SsChip("${"XYZ"[d]} ${ClayRules.num(p[d])} … ${ClayRules.num(p[3 + d])}", false, {
                        keypad = Keypad("${"XYZ"[d]} FROM", p[d], null) { t ->
                            val a = t.toDoubleOrNull() ?: return@Keypad "Type a number"
                            glView.post { keypad = Keypad("${"XYZ"[d]} TO", p[3 + d], null) { u ->
                                val b = u.toDoubleOrNull() ?: return@Keypad "Type a number"
                                if (b - a < 1e-3) return@Keypad "Type more than ${ClayRules.num(a)}"
                                latPartSet(l, p.copyOf().also { q -> q[d] = a; q[3 + d] = b }, l.lat.n[0], null); null
                            }; redraw() }
                            null
                        }
                    })
                }
            }
        }
        l.part?.let { p -> PRow { FilSlider("Soft border", l.soft, 0.0, (0..2).maxOf { p[3 + it] - p[it] } / 2, 0.1, "%.1f") { v -> l.soft = max(0.0, v); latChanged(l); redraw() } } }
        PRow(PR.FIRST) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((name, k) in listOf("2×2×2" to 2, "3×3×3" to 3, "4×4×4" to 4))
                    SsChip(name, l.typeName == name, { latSet(l, l.box(k, k, k), name) })
                SsChip(if (l.typeName.startsWith("Custom")) l.typeName else "Custom", l.typeName.startsWith("Custom"), {
                    keypad = Keypad("POINTS A SIDE", 5.0, null, unit = "") { t ->
                        val n = LatticeRules.parseSize(t) ?: return@Keypad "Type 2 to 8 points a side, for example 5"
                        latSet(l, l.box(n[0], n[1], n[2]), "Custom ${n[0]}×${n[1]}×${n[2]}"); null
                    }
                })
                if (l.part == null) SsChip("Cylinder", l.typeName == "Cylinder", { latSet(l, LatticeRules.cylinder(bb), "Cylinder") })
            }
        }
        PRow {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Control points", !l.whole, { l.whole = false; l.rev++; redraw() })
                SsChip("Lattice", l.whole, { l.whole = true; l.boxSelect = false; l.rev++; redraw() })
                if (!l.whole) {
                    SsChip("Select all", false, { l.sel.clear(); l.sel.addAll(0 until l.lat.count); l.rev++; redraw() })
                    SsChip("Frame select", l.boxSelect, { l.boxSelect = !l.boxSelect; l.framing = false; redraw() })
                    if (l.sel.isNotEmpty()) SsChip("Deselect", false, { l.sel.clear(); l.rev++; redraw() })
                }
                SsChip("Reset", false, { latSet(l, l.lat.let { LatticeRules.Lattice(it.kind, it.n, it.frame, it.rest) }, l.typeName) })
            }
        }
        if (l.eff().isNotEmpty()) {
            PRow {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SsChip("Uniform", l.uniform, { l.uniform = !l.uniform; l.rev++; redraw() })
                }
            }
            if (l.uniform) PRow {
                FilSlider("Scale %", l.scalePct, 10.0, 300.0, 5.0, "%.0f") { v ->
                    val k = v / l.scalePct
                    l.moved = LatticeRules.scale(l.moved, l.eff(), k); l.scalePct = v
                    latChanged(l); redraw()
                }
            } else for ((a, name) in listOf("Scale X %", "Scale Y %", "Scale Z %").withIndex()) PRow {
                FilSlider(name, l.axisPct[a], 10.0, 300.0, 5.0, "%.0f") { v ->
                    val k = DoubleArray(3) { 1.0 }; k[a] = v / l.axisPct[a]
                    l.moved = LatticeRules.scaleAxes(l.moved, l.eff(), k[0], k[1], k[2]); l.axisPct[a] = v
                    latChanged(l); redraw()
                }
            }
        }
        if (l.part == null) PRow {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Only In Volume", !l.allVertices, { l.allVertices = false; latChanged(l); redraw() })
                SsChip("All Vertices", l.allVertices, { l.allVertices = true; latChanged(l); redraw() })
            }
        }
        PRow { FilSlider("Tension", l.tension, 0.0, 100.0, 5.0, "%.0f") { v -> l.tension = v; latChanged(l); redraw() } }
        PRow { FilSlider("Continuity", l.continuity, 0.0, 100.0, 5.0, "%.0f") { v -> l.continuity = v; latChanged(l); redraw() } }
        PRow { Text("The result is a mesh body (not B-rep): a STEP export of it is faceted.", color = Ss.muted, fontSize = 12.sp) }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Apply", true, { latApply() })
                SsChip("Cancel", false, { latDrop(); redraw() })
            }
        }
    }

    // ---- owner 6.6h: Bend (the agreed concept solidsketch-bend-concept.html; sscore ss_mesh_bend) ----

    // ---- scene tools (docs/SCENE-TOOLS.md; the tools themselves are in SceneTool.kt) ----

    private val sceneHost = object : SceneTool.Host {
        override val cam get() = this@EditorActivity.cam
        override fun holds(b: Extruder.Body) = b in extruder.bodies
        override fun hit(x: Double, y: Double) = pickAt(x, y)?.let { h ->
            val r = SsView.ray(cam, x, y)
            h.body to DoubleArray(3) { r[it] + r[3 + it] * h.dist }
        }
        override fun line(segs: FloatArray, color: Int, px: Double) = thick(segs, color, px)
        override fun ui(f: () -> Unit) = runOnUiThread(f)
        override fun redraw() = this@EditorActivity.redraw()
        override fun toast(text: String) = this@EditorActivity.toast(text)
        override fun isOpen(t: SceneTool) = scene === t
        override fun close() = closeScene()
        override fun commit(label: String, replace: Extruder.Body?, make: () -> Long, color: Int, then: (Extruder.Body?) -> Unit) {
            if (bodyBusy()) return
            moveBusy = true
            val held = replace?.let { SsNative.retain(it.mesh) }
            Thread {
                val h = make()
                val why = if (h == 0L) SsMove.sweepError() else ""
                val nb = if (h == 0L) null else replace?.let { Extruder.Body(it.id, it.name, it.color, h) } ?: extruder.colouredBody(h, label, color)
                held?.let { SsNative.free(it) }
                runOnUiThread {
                    moveBusy = false
                    if (nb == null || (replace != null && replace !in extruder.bodies)) {
                        nb?.let { SsNative.free(it.mesh) }
                        toast(why.ifEmpty { "Operation failed because the resulting body wouldn't be valid" })
                        then(null)
                    } else {
                        step(label)
                        if (replace != null) replaceBody(replace, nb)
                        else { extruder.setBodies(extruder.bodies + nb); SsNative.free(nb.mesh) }
                        then(nb)
                    }
                    redraw()
                }
            }.start()
        }
    }

    // ---- Clay (docs/CLAY.md; the tool itself is in ClayTool.kt) ----

    private var clay by mutableStateOf<ClayTool?>(null)
    private val clayHost = object : ClayTool.Host {
        override val cam get() = this@EditorActivity.cam
        override fun ui(f: () -> Unit) = runOnUiThread(f)
        override fun redraw() = this@EditorActivity.redraw()
        override fun toast(text: String) = this@EditorActivity.toast(text)
        override fun isOpen(t: ClayTool) = clay === t
        override fun line(segs: FloatArray, color: Int, px: Double) = thick(segs, color, px)
        override fun seen(p: DoubleArray): Boolean {
            val s = SsView.project(cam, p) ?: return false
            val b = clay?.preview ?: clay?.body ?: return true
            val r = SsView.ray(cam, s[0], s[1])
            val h = SsFaces.pick(b.mesh, r) ?: return true
            return SceneRules.dot(SceneRules.sub(p, r.copyOf(3)), r.copyOfRange(3, 6)) < h[1] + 0.02 * (clay?.cage?.size ?: 0.0)
        }
        override fun apply(t: ClayTool, made: Extruder.Body, clay: Clay) {
            if (t.body !in extruder.bodies) { closeClay(); return }
            step("Clay")
            replaceBody(t.body, Extruder.Body(t.body.id, t.body.name, t.body.color, SsNative.retain(made.mesh)).withClay(clay))
            closeClay()
            toast("Clay applied · Undo takes it back · open Clay again to go on")
        }
    }

    /** Clay on [b]: its kept cage, or the start that suits it ([ClayTool.guess]). */
    private fun startClay(b: Extruder.Body, kind: Int = ClayTool.guess(b), parts: IntArray = intArrayOf(2, 2, 2), then: () -> Unit = {}) {
        if (bodyBusy()) return
        endMove()
        tr = null
        mir = null
        press = null
        if (b.sky.isNotEmpty()) { toast("Apply this before the Sky steps of the body"); return }
        moveBusy = true
        Thread {
            var k = kind
            var c = ClayTool.start(b, k, parts)
            if (c == null && k == ClayTool.OWN) { k = ClayTool.BOX; c = ClayTool.start(b, k, parts) }
            val why = if (c == null) SsClay.error() else ""
            runOnUiThread {
                moveBusy = false
                if (c == null || b !in extruder.bodies) toast(why.ifEmpty { "This body cannot be shaped" })
                else {
                    clearSelection()
                    selBody = b
                    clay = ClayTool(b, c, k, clayHost).also { if (k != ClayTool.KEPT && k != ClayTool.OWN) it.restart(c.cage, c.level, k) }
                }
                redraw()
                then()
            }
        }.start()
    }

    private fun closeClay() {
        val t = clay ?: return
        clay = null
        t.cancel()
        t.drop()
        redraw()
    }

    // ---- Views (docs/CLAY.md): drawings on Plan, Front and Side to shape a body on ----
    private var vwOpen by mutableStateOf(false)
    private var vw = 0              // the one the panel shows
    private var vwTap = 0           // the next tap: 1 the origin, 2 the first point of a known distance, 3 the second
    private var vwFirst: DoubleArray? = null
    private var vwPlane = SsView.TOP
    private var vwPdf: java.io.File? = null
    private var vwPages = 0
    private var vwName = ""
    private val vwPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vwFrom(u) }

    private fun openViews() { vwOpen = true; vwTap = 0; vwPlane = views.getOrNull(vw)?.plane ?: SsView.TOP; redraw() }
    private fun closeViews() { vwOpen = false; vwTap = 0; vwFirst = null; redraw() }
    private fun vwHint() = when (vwTap) {
        1 -> "Tap the point of the drawing that is the model's origin"
        2 -> "Tap the first end of a length you know"
        3 -> "Tap its other end"
        else -> if (views.isEmpty()) "Views · lay the plan and the elevations on their planes and shape the body on them" else "View ${vw + 1} of ${views.size} · ${Underlay.NAMES[views[vw].plane]}"
    }

    /** One undo step: the view shown becomes [u] (null: it is taken off). */
    private fun vwSet(label: String, u: Underlay?, record: Boolean = true) {
        if (record) step(label)
        views = if (u == null) views.filterIndexed { i, _ -> i != vw } else views.mapIndexed { i, o -> if (i == vw) u else o }
        vw = vw.coerceIn(0, max(0, views.size - 1))
        redraw()
    }

    private fun vwFrom(u: Uri) {
        val name = displayName(u) ?: "Drawing"
        try {
            val isPdf = contentResolver.getType(u) == "application/pdf" || name.lowercase().endsWith(".pdf")
            val bytes = contentResolver.openInputStream(u)?.use { it.readBytes() } ?: error("not readable")
            if (isPdf) {
                val f = java.io.File(cacheDir, "views.pdf")
                f.writeBytes(bytes)
                vwPdf = f; vwPages = Underlay.pages(f); vwName = name
                vwAdd({ Underlay.page(f, 0, name) })
            } else vwAdd({ Underlay.picture(bytes, name) })
        } catch (e: Exception) { toast("Import failed: ${e.message ?: e}") }
    }

    /** [make] on a worker; then the picture is a new view on [vwPlane], or ([swap]) takes the place of the one shown. */
    private fun vwAdd(make: () -> Underlay.Pic, swap: Boolean = false, then: (String?) -> Unit = {}) {
        if (!swap && views.size >= Underlay.MAX) { toast("Up to ${Underlay.MAX} views · remove one first"); then("full"); return }
        busyText = "Reading the drawing…"
        Thread {
            val r = runCatching(make)
            runOnUiThread {
                busyText = null
                val p = r.getOrNull()
                if (p == null) { val why = "Import failed: ${r.exceptionOrNull()?.message}"; toast(why); then(why); return@runOnUiThread }
                val old = views.getOrNull(vw)
                if (swap && old != null) vwSet("View page", Underlay(p, old.plane, if (old.pic.paperMm > 0 && p.paperMm > 0) p.paperMm * old.scale else old.size, old.du, old.dv, old.off, old.opacity, old.hidden, old.lines))
                else {
                    step("Add view")
                    views = views + Underlay(p, vwPlane, if (p.paperMm > 0) p.paperMm else 100.0)
                    vw = views.size - 1
                }
                redraw()
                then(null)
            }
        }.start()
    }

    private fun vwTapped(x: Double, y: Double) {
        val u = views.getOrNull(vw) ?: return
        val h = SsView.planeRayHit(SsView.planeBasis(u.plane), SsView.ray(cam, x, y)) ?: return toast("Look at the view's plane first")
        when (vwTap) {
            1 -> { vwTap = 0; vwSet("View origin", u.originAt(h[0], h[1])) }
            2 -> { vwFirst = doubleArrayOf(h[0], h[1]); vwTap = 3; redraw() }
            else -> {
                val a = vwFirst ?: return
                vwTap = 0
                keypad = Keypad("REAL LENGTH", kotlin.math.hypot(h[0] - a[0], h[1] - a[1]), null) { s ->
                    val mm = s.trim().replace(',', '.').toDoubleOrNull() ?: return@Keypad "Type a number"
                    val n = u.realSize(a[0], a[1], h[0], h[1], mm) ?: return@Keypad "Tap two points apart and type more than 0"
                    vwSet("View scale", n); null
                }
                redraw()
            }
        }
    }

    @Composable
    private fun ViewRows() {
        version
        SsFoldHandle(panelHint())
        @Composable fun chips(content: @Composable () -> Unit) =
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
        fun ask(title: String, start: Double, unit: String = " mm", ok: (Double) -> Unit) {
            keypad = Keypad(title, start, null, unit = unit) { s ->
                val v = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@Keypad "Type a number"
                ok(v); redraw(); null
            }
        }
        val u = views.getOrNull(vw)
        PRow(PR.FIRST) { chips {
            for ((i, o) in views.withIndex()) SsChip("${i + 1} ${Underlay.NAMES[o.plane]}", i == vw, { vw = i; vwPlane = o.plane; vwTap = 0; redraw() })
            if (views.size < Underlay.MAX) SsChip("Add drawing", views.isEmpty(), { vwPicker.launch(arrayOf("image/*", "application/pdf")) })
        } }
        PRow(PR.FIRST) { chips { for (p in 0..2) SsChip(Underlay.NAMES[p], (u?.plane ?: vwPlane) == p, {
            vwPlane = p
            if (u != null && u.plane != p) vwSet("View plane", u.with(plane = p))
            changeView(listOf(1, 2, 3)[p])
            redraw()
        }) } }
        if (u != null) {
            if (vwPages > 1 && u.pic.paperMm > 0) PRow { chips {
                val f = vwPdf!!
                SsChip("Page of $vwPages", false, { ask("PAGE", 1.0, "") { v -> val k = v.toInt().coerceIn(1, vwPages) - 1; vwAdd({ Underlay.page(f, k, vwName) }, swap = true) } })
            } }
            PRow(PR.FIRST) { chips {
                if (u.scale > 0) SsChip("Scale 1 : ${ClayRules.num(u.scale)}", false, { ask("DRAWING SCALE 1 :", u.scale, "") { v -> if (v > 0) vwSet("View scale", u.sized(u.pic.paperMm * v)) } })
                SsChip("Width ${ClayRules.num(u.size)}", false, { ask("WIDTH OF THE DRAWING", u.size) { v -> if (v > 0) vwSet("View scale", u.sized(v)) } })
                SsChip("Known length", vwTap >= 2, { vwTap = 2; redraw() })
                SsChip("Origin here", vwTap == 1, { vwTap = 1; redraw() })
            } }
            PRow { chips {
                SsChip("Across ${ClayRules.num(u.du)}", false, { ask("MOVE ACROSS", u.du) { v -> vwSet("Move view", u.with(du = v)) } })
                SsChip("Up ${ClayRules.num(u.dv)}", false, { ask("MOVE UP", u.dv) { v -> vwSet("Move view", u.with(dv = v)) } })
                SsChip("Stand off ${ClayRules.num(u.off)}", false, { ask("STAND OFF THE PLANE", u.off) { v -> vwSet("Move view", u.with(off = v)) } })
            } }
            PRow { FilSlider("Opacity", u.opacity, 0.05, 1.0, 0.05, "%.2f") { v -> vwSet("", u.with(opacity = v), record = false) } }
            PRow { chips {
                SsChip("Lines only", u.lines, { vwSet("View lines", u.with(lines = !u.lines)) })
                SsChip(if (u.hidden) "Show" else "Hide", false, { vwSet("Hide view", u.with(hidden = !u.hidden)) })
                SsChip("Remove", false, { vwSet("Remove view", null) })
            } }
        }
        PRow(PR.ACT) { SsChip("Done", true, { closeViews() }) }
    }

    @Composable
    private fun ClayRows(t: ClayTool) {
        version
        SsFoldHandle(panelHint())
        @Composable fun chips(content: @Composable () -> Unit) =
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
        fun ask(title: String, start: Double, unit: String = " mm", ok: (Double) -> Boolean) {
            keypad = Keypad(title, start, null, unit = unit) { s ->
                val v = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@Keypad "Type a number"
                ok(v); redraw(); null
            }
        }
        val step = Math.round(t.cage.size * 2) / 100.0
        if (t.liveConnect || t.liveBevel) {  // Connect, Bevel: the body follows while the numbers change
            val v = t.liveValues
            fun put(i: Int, x: Double) { t.tune(v.copyOf().also { it[i] = x }); redraw() }
            if (t.liveConnect) {
                PRow(PR.FIRST) { FilSlider("Rings", v[0], 1.0, 8.0, 1.0, "%.0f") { put(0, it) } }
                PRow { FilSlider("Pinch %", v[1], -99.0, 99.0, 1.0, "%.0f") { put(1, it) } }
                PRow { FilSlider("Slide %", v[2], -99.0, 99.0, 1.0, "%.0f") { put(2, it) } }
            } else {
                val m = max(1.0, t.cage.size / 2)
                PRow(PR.FIRST) { FilSlider("Height", v[0], -m, m, 0.1, "%.1f") { put(0, it) } }
                PRow { FilSlider("Outline", v[1], -m / 2, m / 2, 0.1, "%.1f") { put(1, it) } }
            }
            PRow(PR.ACT) { chips {
                SsChip("OK", true, { t.endLive(true); redraw() })
                SsChip("Back", false, { t.endLive(false); redraw() })
            } }
            return
        }
        PRow(PR.FIRST) { chips {
            for ((m, n) in listOf(ClayRules.POINTS to "Points", ClayRules.EDGES to "Edges", ClayRules.FACES to "Faces")) SsChip(n, t.mode == m, { t.mode(m) })
            SsChip("Frame", t.frame, { t.frame = !t.frame; redraw() })
            SsChip("All", false, { t.all() })
            if (t.sel.isNotEmpty()) {
                if (t.mode == ClayRules.EDGES) { SsChip("Loop", false, { t.loops() }); SsChip("Ring", false, { t.rings() }) }
                SsChip("Grow", false, { t.grow() })
                SsChip("Deselect", false, { t.pick(emptyList()) })
            }
        } }
        if (t.sel.isNotEmpty()) {
            val c = ClayRules.centre(t.cage, t.picked())
            PRow(PR.FIRST) { chips { for (a in 0..2) SsChip("${"XYZ"[a]} ${ClayRules.num(c[a])}", false, { ask("PLACE ${"XYZ"[a]}", c[a]) { v -> t.placeAt(a, v); true } }) } }
            PRow { chips {
                for (a in 0..2) t.span(a).let { s -> if (s > 1e-6) SsChip("Size ${"XYZ"[a]} ${ClayRules.num(s)}", false, { ask("SIZE ${"XYZ"[a]}", s) { v -> t.sizeTo(a, v) } }) }
                SsChip("Uniform", t.uniform, { t.uniform = !t.uniform; redraw() })
                for (a in 0..2) SsChip("Turn ${"XYZ"[a]}", false, { ask("TURN ROUND ${"XYZ"[a]}", 90.0, "°") { v -> t.turn(a, v); true } })
            } }
            if (t.uniform) PRow { FilSlider("Scale %", t.scalePct, 10.0, 300.0, 1.0, "%.0f") { v -> val k = max(1.0, v) / t.scalePct; t.scalePct = max(1.0, v); t.scaleBy(doubleArrayOf(k, k, k), "scale") } }
            else for (a in 0..2) PRow { FilSlider("Scale ${"XYZ"[a]} %", t.axisPct[a], 10.0, 300.0, 1.0, "%.0f") { v -> val k = max(1.0, v) / t.axisPct[a]; t.axisPct[a] = max(1.0, v); t.scaleBy(DoubleArray(3) { if (it == a) k else 1.0 }, "scale$a") } }
        }
        PRow(PR.FIRST) { chips {
            when (t.mode) {
                ClayRules.FACES -> if (t.sel.isNotEmpty()) {
                    SsChip("Extrude", false, { ask("EXTRUDE (below 0: a hollow)", step) { v -> t.edit(SsClay.EXTRUDE, v) } })
                    SsChip("Inset", false, { ask("INSET", step) { v -> t.edit(SsClay.INSET, v) } })
                    SsChip("Bevel", false, { t.startLive(false, doubleArrayOf(step, -step / 2, 0.0)); redraw() })
                    SsChip("Outline", false, { ask("OUTLINE (below 0: smaller)", -step) { v -> t.edit(SsClay.OUTLINE, v) } })
                    SsChip("Bridge", false, { t.edit(SsClay.BRIDGE, 0.0) })
                }
                ClayRules.EDGES -> {
                    if (t.sel.size == 1) SsChip("Add ring", false, { ask("PLACE ALONG THE EDGE", 50.0, " %") { v -> t.edit(SsClay.RING, v / 100) } })
                    if (t.sel.isNotEmpty()) SsChip("Connect", false, { t.startLive(true, doubleArrayOf(2.0, 0.0, 0.0)); redraw() })
                    if (t.sel.isNotEmpty()) for ((k, n) in listOf(0.0 to "Round", 1.5 to "Firm", ClayRules.SHARP to "Sharp")) SsChip(n, false, { t.edit(SsClay.CREASE, k) })
                }
                else -> {}
            }
            SsChip(if (t.mode == ClayRules.FACES && t.sel.isNotEmpty()) "Divide faces" else "Divide all", false, { t.edit(SsClay.DIVIDE, 0.0) })
            SsChip("Relax", false, { t.relax() })
            if (t.sel.isNotEmpty()) SsChip("Lattice here", false, { clayLattice(t) })
            if (t.sel.isNotEmpty()) views.filter { !it.hidden && it.lines }.distinctBy { it.plane }.let { l ->
                for (u in l) SsChip("Snap to ${Underlay.NAMES[u.plane]}", false, { ask("SNAP TO LINES WITHIN", max(1.0, Math.round(t.cage.size * 5) / 100.0)) { v -> if (v > 0) t.snap(u, v); true } })
            }
        } }
        PRow { chips { for (k in 0..4) SsChip(if (k == 0) "Smooth 0" else "$k", t.level == k, { t.smooth(k) })
            SsChip("Hide cage", t.bare, { t.bare = !t.bare; redraw() }) } }
        PRow { chips {
            for (a in 0..2) SsChip(if (a == t.axis) "Both sides ${"XYZ"[a]}" else "${"XYZ"[a]}", t.both && t.axis == a, { t.setBoth(a) })
            SsChip("Far side too", t.farSide, { t.farSide = !t.farSide; redraw() })
        } }
        PRow { FilSlider("Soft selection", t.soft, 0.0, t.cage.size / 2, 0.1, "%.1f") { v -> t.soft = max(0.0, v); redraw() } }
        PRow { chips {
            SsChip(if (views.isEmpty()) "Views" else "Views ✓", views.isNotEmpty(), { openViews() })
        } }
        PRow { chips {  // what the cage is made from
            for ((k, n) in listOf(ClayTool.OWN to "Own faces", ClayTool.BOX to "Box", ClayTool.BALL to "Ball", ClayTool.ROUND to "Cylinder")) SsChip(n, t.shape == k, {
                fun go(p: IntArray) = Thread { val c = ClayTool.start(t.body, k, p); val why = if (c == null) SsClay.error() else ""; runOnUiThread { if (clay === t) { if (c == null) toast(why) else t.restart(c.cage, c.level, k); redraw() } } }.start()
                when (k) {
                    ClayTool.OWN -> go(intArrayOf(1, 1, 1))
                    ClayTool.BOX -> keypad = Keypad("PARTS A SIDE", 3.0, null, unit = "") { s -> val n3 = LatticeRules.parseSize(s) ?: return@Keypad "Type 2 to 8 parts a side"; go(n3); null }
                    ClayTool.BALL -> ask("PARTS A SIDE", 4.0, "") { v -> go(intArrayOf(v.roundToInt().coerceIn(2, 60), 3, 3)); true }
                    else -> keypad = Keypad("SIDES x RINGS", 12.0, null, "x", "") { s ->  // "24", or "24 x 16" with the rings along it
                        val v = ClayRules.sidesRings(s) ?: return@Keypad "Type the sides round it, or sides x rings: 24 x 16"
                        go(intArrayOf(v[0], v[1], v[1])); null
                    }
                }
            })
        } }
        PRow(PR.ACT) { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SsChip("Apply", true, { t.apply() })
            if (t.canUndo) SsChip("Undo step", false, { t.undo() })
            SsChip("Cancel", false, { closeClay() })
        } }
    }

    /** Lattice here: what is picked becomes the part a 3 x 3 x 3 lattice shapes; Clay's own changes are kept first. */
    private fun clayLattice(t: ClayTool) {
        if (t.working) { toast("Still working · wait a moment"); return }
        val b = t.cage.boundsOf(t.picked())
        val pad = t.cage.size * 0.05
        val id = t.body.id
        if (t.changed) t.apply() else closeClay()
        extruder.bodies.firstOrNull { it.id == id }?.let { startLattice(it, DoubleArray(6) { k -> b[k] + if (k < 3) -pad else pad }) }
    }

    private fun startScene(kind: Int, b: Extruder.Body, on: SketchPlane? = null) {
        if (bodyBusy()) return
        endMove()
        tr = null
        mir = null
        press = null
        if (b.sky.isNotEmpty() && kind != SceneTool.LINE) { toast("Apply this before the Sky steps of the body"); return }
        val t = SceneTool(kind, b, sceneHost)
        if (kind == SceneTool.MOUNTAIN && (on == null || !t.setGround(on))) { toast("Mountain works on a flat rectangular ground · a box"); return }
        stDrop()
        selFace = -1
        face = null
        selBody = b
        scene = t
        if (kind == SceneTool.SMOOTH) t.changed()
        redraw()
    }

    /** Cancel, Done, Undo or the body is gone. */
    private fun closeScene() {
        val t = scene ?: return
        scene = null
        t.drop()
        redraw()
    }

    private fun setLens(deg: Double) {
        val h = cam[SsView.DIST] * kotlin.math.tan(Math.toRadians(cam[6] / 2))
        cam[6] = deg
        cam[SsView.DIST] = h / kotlin.math.tan(Math.toRadians(deg / 2))  // the target keeps its size on screen
        redraw()
    }

    @Composable
    private fun SceneRows(t: SceneTool) {
        version
        SsFoldHandle(panelHint())
        @Composable fun chips(content: @Composable () -> Unit) =
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
        when (t.kind) {
            SceneTool.SMOOTH -> {
                PRow(PR.FIRST) { FilSlider("Amount %", Math.round(t.amount * 100).toDouble(), 0.0, 100.0, 1.0, "%.0f") { t.amount = (it / 100).coerceIn(0.0, 1.0); t.changed() } }
                PRow { chips { for ((k, n) in listOf(1 to "Coarse", 2 to "Fine", 3 to "Finer")) SsChip(n, t.level == k, { t.level = k; t.changed() }) } }
            }
            SceneTool.LINE -> {
                PRow(PR.FIRST) { FilSlider("Thickness", t.radius * 2, t.size * 0.001, t.size * 0.03, 0.05, "%.2f") { t.radius = max(0.005, it / 2); redraw() } }
                PRow {
                    chips {
                        for (k in listOf(0, 1, 2, 4)) SsChip(if (k == 0) "One line" else "+$k threads", t.threads == k, { t.threads = k; redraw() })
                        SsChip("Arrow", t.arrow, { t.arrow = !t.arrow; redraw() })
                        SsChip("Straight", t.straight, { t.straight = !t.straight; redraw() })
                    }
                }
                if (t.threads > 0) PRow { FilSlider("Spread", t.spread, 0.0, t.size * 0.2, 0.1, "%.1f") { t.spread = max(0.0, it); redraw() } }
            }
            SceneTool.MOUNTAIN -> {
                PRow(PR.FIRST) { FilSlider("Roughness %", Math.round(t.rough * 100).toDouble(), 0.0, 100.0, 1.0, "%.0f") { t.rough = (it / 100).coerceIn(0.0, 1.0); t.changed() } }
                t.ridges.lastOrNull()?.let { r -> PRow { FilSlider("Width of the last one", r.width, r.height.max() * 0.3, r.height.max() * 4, 0.5, "%.1f") { t.setWidth(max(0.01, it)) } } }
            }
            SceneTool.OPENING -> {
                PRow(PR.FIRST) { chips {
                    SsChip("Sunk", !t.raised, { t.raised = false; redraw() })
                    SsChip("Raised", t.raised, { t.raised = true; redraw() })
                } }
                PRow { FilSlider(if (t.raised) "Height" else "Depth", t.depth, t.size * 0.001, t.size * 0.1, 0.05, "%.2f") { t.depth = max(0.01, it); redraw() } }
                ProjectRow(t)
                PRow { FilSlider("Wall slope %", Math.round(t.slope * 100).toDouble(), 0.0, 90.0, 1.0, "%.0f") { t.slope = (it / 100).coerceIn(0.0, 0.9); redraw() } }
            }
            SceneTool.LINES -> {
                PRow(PR.FIRST) { FilSlider("Thickness", t.penWidth, 0.05, 2.0, 0.05, "%.2f") { t.penWidth = max(0.02, it); redraw() } }
                ProjectRow(t)
            }
            else -> {
                ProjectRow(t)
                PRow(PR.FIRST) { chips {
                    SsChip("Along the finger", !t.around, { t.around = false; redraw() })
                    SsChip("Around the body", t.around, { t.around = true; redraw() })
                } }
                PRow { FilSlider("Width", t.grooveWidth, t.size * 0.0005, t.size * 0.02, 0.05, "%.2f") { t.grooveWidth = max(0.01, it); redraw() } }
            }
        }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (t.kind == SceneTool.SMOOTH || t.kind == SceneTool.MOUNTAIN || t.kind == SceneTool.LINES) {
                    SsChip("Apply", true, { t.apply() })
                    if (t.kind == SceneTool.MOUNTAIN && (t.foot != null || t.ridges.isNotEmpty())) SsChip("Undo line", false, { t.dropRidge() })
                    if (t.inks.isNotEmpty()) SsChip("Undo line", false, { t.inks.removeAt(t.inks.size - 1); redraw() })
                    SsChip("Cancel", false, { closeScene() })
                } else SsChip("Done", true, { closeScene() })
            }
        }
    }

    /** Project (scene tools): the kept profiles and paths go onto the body, each along its own plane's normal. */
    @Composable
    private fun ProjectRow(t: SceneTool) {
        version  // Both sides turns blue when it is on
        val n = profs.size + paths.size
        if (n > 0) PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Project ${if (n == 1) "the profile" else "$n profiles"}", true, { projectProfiles(t) })
                SsChip("Both sides", t.both, { t.both = !t.both; redraw() })
            }
        }
    }

    private fun projectProfiles(t: SceneTool, then: (Boolean) -> Unit = {}) {
        fun pts(w: DoubleArray) = List(w.size / 3) { w.copyOfRange(3 * it, 3 * it + 3) }
        val side = plane?.normal
        val all = profs.map { Triple(pts(it), true, SceneRules.loopNormal(pts(it))) } + paths.map { Triple(pts(it), false, SceneRules.loopNormal(pts(it)) ?: side) }
        t.project(all.mapNotNull { (p, c, n) -> n?.let { Triple(p, c, SceneRules.facing(it, SceneRules.sub(SsView.position(cam), p[0]))) } }) { ok ->
            if (ok) { profs.clear(); paths.clear(); swDeselect(); redraw() }
            then(ok)
        }
    }

    private fun cleanLines(b: Extruder.Body) = sceneHost.commit("Clean lines", b, { SsMove.clean(b.mesh, 40.0) }) {}

    /** Bend in the body panel: the body's bend frame, the concept's start values, the live result drawn. */
    private fun startBend(b: Extruder.Body) {
        if (bodyBusy()) return
        endMove()
        tr = null
        mir = null
        press = null
        val f = SsMove.bendFrame(b.mesh) ?: run { toast("This body cannot be bent"); return }
        bend = Bend(b, f)
        bendChanged()
    }

    /** Cancel (or the body is gone, or Undo): nothing changes. */
    private fun closeBend() {
        val bd = bend ?: return
        bend = null
        setBendPreview(bd, null)
        redraw()
    }

    private fun setBendPreview(bd: Bend, p: Extruder.Body?) {
        val old = bd.preview
        bd.preview = p
        if (old != null && old !== p && old.mesh != bd.body.mesh) SsNative.free(old.mesh)
    }

    /** After every change of the bend: red while refused, the body as it is at 0 degrees, else the live result made on
     *  a worker (values that come meanwhile are taken up when it is done). */
    private fun bendChanged() {
        val bd = bend ?: return
        if (bd.body !in extruder.bodies) { closeBend(); return }
        val st = bd.st
        if (!st.valid || st.phi <= 0) {
            setBendPreview(bd, if (!st.valid) bd.body.withColor(BEND_BAD) else null)
            redraw()
            return
        }
        if (bd.working) { bd.pending = true; redraw(); return }
        bd.working = true
        val mesh = SsNative.retain(bd.body.mesh)
        val o = bd.o.copyOf()
        val a = bd.a.copyOf()
        val dir = bd.dir()
        val start = st.start
        val r = st.r
        val phi = st.phi
        val src = bd.body
        Thread {
            val res = SsMove.bend(mesh, o, a, dir, start, r, phi, true)
            val body = if (res[0] != 0L) Extruder.Body(src.id, src.name, src.color, res[0]) else null
            SsNative.free(mesh)
            runOnUiThread {
                bd.working = false
                if (bend !== bd) { body?.let { SsNative.free(it.mesh) }; return@runOnUiThread }
                setBendPreview(bd, body ?: src.withColor(BEND_BAD))
                if (bd.pending) { bd.pending = false; bendChanged() } else redraw()
            }
        }.start()
    }

    /** Apply: one undo step "Bend"; the final result (rings of 3 degrees) made on a worker; refused while R is too small. */
    private fun bendApply() {
        val bd = bend ?: return
        val st = bd.st
        if (!st.valid) { toast("Operation refused · R must be over ${BendRules.f1(st.half())} mm"); return }
        if (st.phi <= 0) { toast("Nothing applied · drag the free part round the centre"); return }
        if (bodyBusy()) return
        val b = bd.body
        if (b !in extruder.bodies) { closeBend(); return }
        step("Bend")
        moveBusy = true
        val mesh = SsNative.retain(b.mesh)
        val o = bd.o.copyOf()
        val a = bd.a.copyOf()
        val dir = bd.dir()
        val start = st.start
        val r = st.r
        val phi = st.phi
        closeBend()
        Thread {
            val res = SsMove.bend(mesh, o, a, dir, start, r, phi, false)
            val nb = if (res[0] != 0L) Extruder.Body(b.id, b.name, b.color, res[0]) else null
            SsNative.free(mesh)
            runOnUiThread {
                moveBusy = false
                if (nb == null || b !in extruder.bodies) {
                    nb?.let { SsNative.free(it.mesh) }
                    toast("Operation failed because the resulting body wouldn't be valid")
                } else {
                    replaceBody(b, nb)
                    toast("Bend applied · Undo takes it back")
                }
                redraw()
            }
        }.start()
    }

    /** Where the handles are (world): the centre, the green knob at the end of the angle arc, the start arrows' middle. */
    private fun bendCentre(bd: Bend) = bd.at(bd.st.start, bd.st.r).let { c -> val f = bd.front(SsView.position(cam)); DoubleArray(3) { c[it] + f[it] } }

    private fun bendKnob(bd: Bend): DoubleArray {
        val st = bd.st
        val g = 0.8 * st.thick()  // concept: R + 1.6 on its 2 mm bar
        val ta = -PI / 2 + st.phi * PI / 180
        val c = bendCentre(bd)
        val b = bd.dir()
        return DoubleArray(3) { c[it] + (st.r + g) * (cos(ta) * bd.a[it] + sin(ta) * b[it]) }
    }

    private fun bendStartAt(bd: Bend): DoubleArray {
        val st = bd.st
        val p = bd.at(st.start, -(st.half() + 0.5 * st.thick()))  // concept: under the bar, T / 2 + 1.0
        val f = bd.front(SsView.position(cam))
        return DoubleArray(3) { p[it] + f[it] }
    }

    /** concept pointerdown: the knob, the centre, the start arrows; else the free part of the body (past the start, or
     *  bent up); else nothing (the camera). */
    private fun bendHit(bd: Bend, x: Double, y: Double): Int {
        fun near(p: DoubleArray, r: Double) = SsView.project(cam, p)?.let { hypot(it[0] - x, it[1] - y) < r } == true
        if (near(bendKnob(bd), 28.0)) return 1
        if (near(bendCentre(bd), 28.0)) return 2
        val s = bendStartAt(bd)
        val wpp = SsView.worldPerPx(cam, s)
        val p0 = SsView.project(cam, DoubleArray(3) { s[it] - bd.a[it] * Mover.L * wpp })
        val p1 = SsView.project(cam, DoubleArray(3) { s[it] + bd.a[it] * Mover.L * wpp })
        if (p0 != null && p1 != null) {
            val dx = p1[0] - p0[0]
            val dy = p1[1] - p0[1]
            val l2 = (dx * dx + dy * dy).takeIf { it > 0 } ?: 1.0
            val t = (((x - p0[0]) * dx + (y - p0[1]) * dy) / l2).coerceIn(0.0, 1.0)
            if (hypot(p0[0] + dx * t - x, p0[1] + dy * t - y) < 24) return 3
        }
        val ray = SsView.ray(cam, x, y)
        val drawn = bd.preview ?: bd.body
        val h = SsSketch.rayHit(drawn.mesh, ray) ?: return 0
        val p = DoubleArray(3) { ray[it] + ray[3 + it] * h[1] }
        val st = bd.st
        val b = bd.dir()
        val t = (0..2).sumOf { (p[it] - bd.o[it]) * bd.a[it] }
        val yb = (0..2).sumOf { (p[it] - bd.o[it]) * b[it] }
        return if (t > st.start + 0.15 * st.thick() || st.phi > 1 && yb > 0.25 * st.thick()) 1 else 0
    }

    /** concept pointermove: the finger on the handles' plane, in the bend's own along / across coordinates. */
    private fun bendDrag(bd: Bend, x: Double, y: Double) {
        val c = bendCentre(bd)
        val n = Mover.norm(Mover.cross(bd.a, bd.dir()))
        val h = SsView.planeRayHit(doubleArrayOf(*c, *bd.a, *bd.dir(), *n), SsView.ray(cam, x, y)) ?: return
        // h: along a and across (towards the current side) from the centre
        val along = bd.st.start + h[0]
        val across = bd.st.r + h[1]
        when (bd.grab) {
            1 -> bd.st.angleFrom(along, across)
            2 -> bd.st.dragR(across)
            3 -> bd.st.dragStart(along)
        }
        bendChanged()
    }

    /** The concept's handles and guides, drawn over the bodies. */
    private fun bendBatches(bd: Bend): List<EditorRenderer.Batch> {
        val st = bd.st
        val out = mutableListOf<EditorRenderer.Batch>()
        val b = bd.dir()
        val n = Mover.norm(Mover.cross(bd.a, b))
        val f = bd.front(SsView.position(cam))
        val T = st.thick()
        fun fl(vararg ps: DoubleArray) = ps.flatMap { p -> p.map { it.toFloat() } }.toFloatArray()
        fun box(c: DoubleArray, ha: Double, hb: Double, hn: Double): FloatArray {
            fun v(sa: Int, sb: Int, sn: Int) = DoubleArray(3) { c[it] + bd.a[it] * ha * sa + b[it] * hb * sb + n[it] * hn * sn }
            val q = listOf(intArrayOf(-1, -1, -1), intArrayOf(1, -1, -1), intArrayOf(1, 1, -1), intArrayOf(-1, 1, -1),
                intArrayOf(-1, -1, 1), intArrayOf(1, -1, 1), intArrayOf(1, 1, 1), intArrayOf(-1, 1, 1)).map { v(it[0], it[1], it[2]) }
            val faces = listOf(0, 1, 2, 3, 4, 5, 6, 7, 0, 1, 5, 4, 3, 2, 6, 7, 0, 3, 7, 4, 1, 2, 6, 5)
            val tri = ArrayList<DoubleArray>()
            for (k in 0 until 6) {
                val i = faces.subList(4 * k, 4 * k + 4)
                tri.addAll(listOf(q[i[0]], q[i[1]], q[i[2]], q[i[0]], q[i[2]], q[i[3]]))
            }
            return fl(*tri.toTypedArray())
        }
        // the clamp: the part before the bend start stays put (grey, see-through)
        out.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, BEND_CLAMP, box(bd.at(st.start - 0.25 * T), 0.25 * T,
            st.thick() / 2 + 0.3 * T, st.width() / 2 + 0.3 * T), alpha = 0.55f))
        // the bend start plane (purple, see-through)
        run {
            val c = bd.at(st.start)
            val hb = st.thick() / 2 + 0.6 * T
            val hn = st.width() / 2 + 0.6 * T
            fun v(sb: Int, sn: Int) = DoubleArray(3) { c[it] + b[it] * hb * sb + n[it] * hn * sn }
            out.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, BEND_ACCENT, fl(v(-1, -1), v(1, -1), v(1, 1), v(-1, -1), v(1, 1), v(-1, 1)), alpha = 0.18f))
        }
        val centre = bendCentre(bd)
        val axisPt = DoubleArray(3) { bd.at(st.start)[it] + f[it] }
        // the bend axis through the centre (orange)
        val ext = st.width() / 2 + 0.75 * T
        val c0 = bd.at(st.start, st.r)
        out.add(EditorRenderer.Batch(GLES30.GL_LINES, BEND_CENTRE, fl(DoubleArray(3) { c0[it] - n[it] * ext }, DoubleArray(3) { c0[it] + n[it] * ext })))
        // R: dashed from the centre to the axis
        out.add(EditorRenderer.Batch(GLES30.GL_LINES, BEND_ACCENT, dashedLines(listOf(centre, axisPt), SsView.worldPerPx(cam, centre))))
        // the angle arc (purple) out to the green knob
        val g = 0.8 * T
        val arc = ArrayList<DoubleArray>()
        val m = 48
        for (i in 0..m) {
            val t = -PI / 2 + st.phi * PI / 180 * i / m
            arc.add(DoubleArray(3) { centre[it] + (st.r + g) * (cos(t) * bd.a[it] + sin(t) * b[it]) })
        }
        val seg = ArrayList<Float>()
        for (i in 1 until arc.size) { arc[i - 1].forEach { seg.add(it.toFloat()) }; arc[i].forEach { seg.add(it.toFloat()) } }
        if (seg.isNotEmpty()) out.add(EditorRenderer.Batch(GLES30.GL_LINES, BEND_ACCENT, seg.toFloatArray()))
        // the straight body it came from (dashed grey)
        out.add(EditorRenderer.Batch(GLES30.GL_LINES, BEND_GHOST, dashedLines(listOf(bd.at(st.start), bd.at(st.len)), SsView.worldPerPx(cam, bd.at(st.start)))))
        // the start handle: a purple double arrow under the body
        val sp = bendStartAt(bd)
        val held = { k: Int -> if (bd.grab == k && bd.grabActive) 1f else 0.96f }
        out.add(mover.arrow(sp, bd.a, BEND_ACCENT, held(3)))
        out.add(mover.arrow(sp, DoubleArray(3) { -bd.a[it] }, BEND_ACCENT, held(3)))
        // the centre (orange) and the angle knob (green)
        out.add(EditorRenderer.Batch(GLES30.GL_POINTS, BEND_CENTRE, fl(centre), size = 22f))
        out.add(EditorRenderer.Batch(GLES30.GL_POINTS, BEND_KNOB, fl(bendKnob(bd)), size = 20f))
        return out
    }

    /** A dashed line through [pts] (6 dp on, 4 off), as GL_LINES. */
    private fun dashedLines(pts: List<DoubleArray>, wpp: Double): FloatArray {
        val dash = ArrayList<Float>()
        var on = true
        var left = 6 * wpp
        for (i in 1 until pts.size) {
            var a = pts[i - 1]
            val b = pts[i]
            var rest = Mover.len(Mover.sub(b, a))
            val dir = Mover.norm(Mover.sub(b, a))
            while (rest > 1e-12) {
                val step = min(left, rest)
                val e = DoubleArray(3) { a[it] + dir[it] * step }
                if (on) { a.forEach { dash.add(it.toFloat()) }; e.forEach { dash.add(it.toFloat()) } }
                a = e
                rest -= step
                left -= step
                if (left <= 1e-12) { on = !on; left = (if (on) 6 else 4) * wpp }
            }
        }
        return dash.toFloatArray()
    }

    /** The Bend panel (concept #panel), compact (owner, m6.6h phone test: the body gets most of the screen): the title
     *  with ? (the full note and the handles' help), Apply and Cancel; the three typed fields and the four sides in one
     *  scrolling row; the note on one line. */
    @Composable
    private fun BendRows(bd: Bend) {
        version
        val st = bd.st
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Bending: ${bd.body.name}", color = Color(0xFFE8590C), fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            TextButton({ bendHelp = !bendHelp }, Modifier.size(48.dp), contentPadding = ButtonDefaults.TextButtonContentPadding) {
                Text("?", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            ToolButton("Apply", true) { bendApply() }
            ToolButton("Cancel", false) { closeBend() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            BendField("Start", BendRules.f1(st.start), "mm") { st.typeStart(it) }
            BendField("R", BendRules.f1(st.r), "mm") { st.typeR(it) }
            BendField("Angle", "${st.phi.roundToInt()}", "°") { st.typeAngle(it) }
            for (k in 0..3) ToolButton(BendRules.SIDE_SHORT[k], st.side == k) { st.chooseSide(k); bendChanged() }
        }
        Text(st.note(), color = if (st.valid) Color(0xFF5B6270) else Color(0xFFC92A2A), fontSize = 12.sp,
            maxLines = if (bendHelp) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { bendHelp = !bendHelp })
        if (bendHelp) Text("On the body: drag the free part round the centre = the angle · drag the orange point towards or " +
            "away from the body = the radius · drag the purple arrows along the body = the bend position · drag empty space " +
            "= the camera", color = Color(0xFF5B6270), fontSize = 12.sp)
    }

    /** A typed bend value, compact (48 dp tall): taken when the keyboard's Done is pressed (concept: onchange). */
    @Composable
    private fun BendField(label: String, value: String, unit: String, set: (Double) -> Unit) {
        var text by remember(value) { mutableStateOf(value) }
        val take = {
            text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }?.let { set(it); bendChanged() }
            Unit
        }
        Row(Modifier.heightIn(min = 48.dp).border(1.dp, Color(0xFFD6D0E6), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 11.sp, color = Color(0xFF5D6778))
            BasicTextField(text, { text = it }, Modifier.width(52.dp).padding(horizontal = 4.dp), singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp, textAlign = TextAlign.Center, color = Color(0xFF1C2330)),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { take() }))
            Text(unit, fontSize = 11.sp, color = Color(0xFF5D6778))
        }
    }

    /** The concept's tags on the handles: "Bend centre", "R 3.0 mm", "start 7.0 mm", "90° · arc 4.71 mm". */
    @Composable
    private fun BendTags() {
        version
        val bd = bend ?: return
        val st = bd.st
        val centre = bendCentre(bd)
        val axisPt = bd.at(st.start).let { p -> val f = bd.front(SsView.position(cam)); DoubleArray(3) { p[it] + f[it] } }
        val mid = DoubleArray(3) { (centre[it] + axisPt[it]) / 2 }
        @Composable
        fun tag(p: DoubleArray, text: String, border: Long, bad: Boolean = false, fy: Float = 1.4f) {
            val sp = SsView.project(cam, p) ?: return
            At(sp[0], sp[1], 0f, fy) {
                Text(text, style = SsText.mono, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 11.sp,
                    color = if (bad) Color(0xFFC92A2A) else Color(0xFF1C2330),
                    modifier = Modifier.background(Color.White, RoundedCornerShape(8.dp))
                        .border(1.5.dp, Color(if (bad) 0xFFC92A2A else border), RoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp))
            }
        }
        tag(centre, "Bend centre", 0xFFE8590C)
        tag(mid, st.rTag(), 0xFF6750A4, bad = !st.valid, fy = -0.6f)  // below the point: never over "Bend centre"
        tag(bendStartAt(bd), st.startTag(), 0xFF6750A4, fy = -1.9f)  // a row lower than the R tag
        tag(bendKnob(bd), st.angleTag(), 0xFF6750A4, bad = !st.valid)
    }

    /** Duplicate in the body panel (web: duplicateSelected, one step "Duplicate"): a new body "Copy N", moved along X by
     *  the body's width + 1 mm. */
    private fun duplicateSelected() {
        val b = selBody ?: return
        if (bodyBusy()) return
        endMove()
        step("Duplicate")
        val dx = b.bounds[3] - b.bounds[0] + 1
        transformBody(b, SsMove.translation(doubleArrayOf(dx, 0.0, 0.0)), { extruder.namedBody(it, "Copy") }) { nb ->
            if (nb == null) toast("Operation failed because the resulting body wouldn't be valid") else addBody(nb)
        }
    }

    /** web startDrag (Select): a one-finger drag that starts on the selected body moves it across the grid. */
    private fun startBodyDrag(x: Double, y: Double): Boolean {
        val b = selBody ?: return false
        if (tools.tool != SketchTools.SELECT || sketching || tr != null || mir != null || offset != null || bodyBusy()) return false
        if (b !in extruder.bodies) return false
        val ray = SsView.ray(cam, x, y)
        val h = SsFaces.pick(b.mesh, ray) ?: return false
        val z = ray[2] + ray[5] * h[1]
        val g = horizontalHit(ray, z) ?: return false
        press = null
        bodyDrag = BodyDrag(b, z, g)
        return true
    }

    /** Where the ray meets the horizontal plane at height z: x, y (web: planeHit(ray, z)). */
    private fun horizontalHit(ray: DoubleArray, z: Double): DoubleArray? {
        if (abs(ray[5]) < 1e-9) return null
        val t = (z - ray[2]) / ray[5]
        if (!(t > 0)) return null
        return doubleArrayOf(ray[0] + ray[3] * t, ray[1] + ray[4] * t)
    }

    /** web moveBodyDrag: the body follows the finger in its plane; with Grid snap on, in 0.5 mm steps. */
    private fun moveBodyDrag(g: BodyDrag, x: Double, y: Double) {
        val p = horizontalHit(SsView.ray(cam, x, y), g.z) ?: return
        var dx = p[0] - g.from[0]
        var dy = p[1] - g.from[1]
        if (tools.gridSnap) { dx = Math.round(dx * 2) / 2.0; dy = Math.round(dy * 2) / 2.0 }
        g.dx = dx
        g.dy = dy
        redraw()
    }

    /** web endBodyDrag: the body is moved there (one undo step), or stays if it did not move. */
    private fun endBodyDrag(g: BodyDrag) {
        if (g.dx == 0.0 && g.dy == 0.0 || g.body !in extruder.bodies) { redraw(); return }
        step("Move ${g.body.name}")
        bodyDrag = BodyDrag(g.body, g.z, g.from).also { it.dx = g.dx; it.dy = g.dy }  // keeps showing it there meanwhile
        transformBody(g.body, SsMove.translation(doubleArrayOf(g.dx, g.dy, 0.0)), null) { nb ->
            bodyDrag = null
            if (nb == null) toast("Operation failed because the resulting body wouldn't be valid") else replaceBody(g.body, nb)
        }
    }

    /** Translate in the body panel or the Move/Rotate panel (web: startTranslate). */
    private fun startTranslate(b: Extruder.Body) {
        if (bodyBusy()) return
        endMove()
        press = null
        tr = Tr(b)
        redraw()
    }

    /** web trPoints: the start snaps to the body's own points; the end to any body's points, sketch points, the origin. */
    private fun trPoints(t: Tr, start: Boolean): List<DoubleArray> {
        if (start) return t.body.snapPoints
        val out = ArrayList<DoubleArray>()
        for (b in extruder.shown) out.addAll(b.snapPoints)  // step 6.7: a hidden body offers no points
        plane?.let { p -> for (l in tools.segments()) { out.add(p.toWorld(l[0], l[1])); out.add(p.toWorld(l[2], l[3])) } }
        out.add(doubleArrayOf(0.0, 0.0, 0.0))
        return out
    }

    /** web trPickAt: the nearest snap point within 24 dp, else the surface under the finger (the start: on the body). */
    private fun trPickAt(t: Tr, x: Double, y: Double, start: Boolean): DoubleArray? {
        var best: DoubleArray? = null
        var bd = Double.MAX_VALUE
        for (w in trPoints(t, start)) {
            val s2 = SsView.project(cam, w) ?: continue
            val d = hypot(s2[0] - x, s2[1] - y)
            if (d < 24 && d < bd) { bd = d; best = w }
        }
        if (best != null) return best.copyOf()
        val h = pickAt(x, y) ?: return null
        if (start && h.body !== t.body) return null
        val ray = SsView.ray(cam, x, y)
        return DoubleArray(3) { ray[it] + ray[3 + it] * h.dist }
    }

    /** web trTap: the first tap sets the start point, the second the end point. */
    private fun trTap(t: Tr, x: Double, y: Double) {
        if (t.end != null) return
        val first = t.start == null
        val q = trPickAt(t, x, y, first)
        if (q == null) { toast(if (first) "Tap a point on the selected body" else "Tap a point to move to"); return }
        if (first) t.start = q else { t.end = q; t.cand = null }
        redraw()
    }

    /** web trMove: where the end point would be under a resting finger. */
    private fun trMove(t: Tr, x: Double, y: Double) {
        if (t.start == null || t.end != null) return
        t.cand = trPickAt(t, x, y, false)
        redraw()
    }

    /** web trDone: the body moves so the start point sits exactly on the end point (one step); Copy keeps the original. */
    private fun trDone() {
        val t = tr ?: return
        val a = t.start ?: return
        val e = t.end ?: return
        if (t.body !in extruder.bodies) { tr = null; redraw(); return }
        if (bodyBusy()) return
        val dv = DoubleArray(3) { e[it] - a[it] }
        val b = t.body
        val copy = t.copy
        step("Translate ${b.name}${if (copy) " (copy)" else ""}")
        tr = null
        transformBody(b, SsMove.translation(dv), if (copy) { m -> extruder.namedBody(m, "${b.name} copy") } else null) { nb ->
            when {
                nb == null -> toast("Operation failed because the resulting body wouldn't be valid")
                copy -> addBody(nb)
                else -> replaceBody(b, nb)
            }
            if (nb != null) toast("Moved by ${Mover.num(Math.round(hypot(hypot(dv[0], dv[1]), dv[2]) * 1000) / 1000.0)} mm")
        }
    }

    /** web trDraw: the start dot (green), the end or candidate dot, the dashed line between them. */
    private fun trBatches(t: Tr): List<EditorRenderer.Batch> {
        val out = mutableListOf<EditorRenderer.Batch>()
        fun dot(w: DoubleArray, col: Int, size: Float) =
            out.add(EditorRenderer.Batch(GLES30.GL_POINTS, col, FloatArray(3) { w[it].toFloat() }, size = size))
        val a = t.start ?: return out
        val to = t.end ?: t.cand
        if (to != null) {
            val wpp = SsView.worldPerPx(cam, a)
            val d = DoubleArray(3) { to[it] - a[it] }
            val l = hypot(hypot(d[0], d[1]), d[2])
            val dash = ArrayList<Float>()
            var s0 = 0.0
            while (s0 < l) {
                val s1 = min(l, s0 + 6 * wpp)
                for (s in doubleArrayOf(s0, s1)) for (k in 0..2) dash.add((a[k] + d[k] * s / l).toFloat())
                s0 = s1 + 4 * wpp
            }
            out.add(EditorRenderer.Batch(GLES30.GL_LINES, TR_LINE, dash.toFloatArray()))
        }
        dot(a, TR_DOT, 14f)
        if (to != null) dot(to, if (t.end != null) TR_DOT else HOVER, 12f)
        return out
    }

    /** web trLen: the distance pill at the line's middle. */
    @Composable
    private fun TrLabel() {
        version
        val t = tr ?: return
        val a = t.start ?: return
        val to = t.end ?: t.cand ?: return
        val d = Math.round(hypot(hypot(to[0] - a[0], to[1] - a[1]), to[2] - a[2]) * 1000) / 1000.0
        val m = SsView.project(cam, DoubleArray(3) { (a[it] + to[it]) / 2 }) ?: return
        At(m[0], m[1], 0f, 0.5f) {
            Text("${Mover.num(d)} mm", style = SsText.mono, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp,
                color = Color(0xFF1A1D24), modifier = Modifier.background(Color(0xEBFFFFFF), RoundedCornerShape(10.dp))
                    .border(1.dp, Color(0x14000000), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp))
        }
    }

    /** web trPanel: "Translate Extrusion 1 · d mm", the step's note, Done (once both points are set), Copy, Cancel. */
    @Composable
    private fun TrRows(t: Tr) {
        version
        val a = t.start
        val e = t.end
        val d = if (a != null && e != null) Math.round(hypot(hypot(e[0] - a[0], e[1] - a[1]), e[2] - a[2]) * 1000) / 1000.0 else null
        Text("Translate ${t.body.name}${if (d != null) " · ${Mover.num(d)} mm" else ""}", fontWeight = FontWeight.SemiBold)
        Text(when {
            a == null -> "Tap the start point on the body: corners, edge middles and face centres snap."
            e == null -> "Tap the end point: a corner, edge middle or face centre of any body (or a sketch point)."
            else -> "Done moves the body so the start point sits exactly on the end point."
        }, color = Color(0xFF5B6270), fontSize = 13.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (e != null) ToolButton("Done", true) { trDone() }
            ToolButton("Copy", t.copy) { t.copy = !t.copy; redraw() }
            ToolButton("Cancel", false) { tr = null; redraw() }
        }
    }

    /** Delete in the body panel (web: deleteSelected): one undo step. */
    private fun deleteSelected() {
        val b = selBody ?: return
        if (extruder.busy || moveBusy) return
        endMove()
        if (extruder.session != null) finishExtrude()
        step("Delete ${b.name}")
        clearSelection()
        extruder.setBodies(extruder.bodies.filter { it !== b })
        toast("Deleted ${b.name} · Undo brings it back")
        redraw()
    }

    // ---------- Items list (step 6.7; web xtItems, x24ItemDel: Shapr3D "All Items", sketch planes and bodies with eyes) ----------

    /** A change from the Items list waits for a worker and keeps an extrusion being set up first (as Undo does). */
    private fun itemsReady(): Boolean {
        if (extruder.busy) { toast("Still working · wait or tap Cancel"); return false }
        if (moveBusy || faceWorking) { toast("Still working · wait a moment"); return false }
        endMove()
        if (extruder.session != null) finishExtrude()
        return !extruder.busy
    }

    /** The sketch rows (web: S.kept, then the active sketch if it has lines; index -1). */
    private fun itemSketches(): List<Triple<Int, Int, Int>> {
        // owner's M7 answer 3: lines and circles counted apart (a circle is 1 circle, not its 96 drawn sides)
        val count = { h: Long -> SsSketch.lines(h).size / 6 to SsSketch.circles(h).size / 5 }
        val out = kept.mapIndexed { i, k -> count(k.sketch).let { Triple(i, it.first, it.second) } }.toMutableList()
        if (plane != null) count(tools.sketch).takeIf { it.first + it.second > 0 }?.let { out.add(Triple(-1, it.first, it.second)) }
        return out
    }

    /** web: the sketch row's eye. The active sketch is put away first, hidden (one step "Hide sketch"); a kept one is
     *  hidden or shown (not a step of its own, as the web build). */
    private fun itemsToggleSketch(i: Int) {
        if (!itemsReady()) return
        if (i < 0) {
            step("Hide sketch")
            archiveSketch()
            tools.setFace(null, doubleArrayOf(0.0, 0.0))
            plane = null
            offset = null
            val n = kept.size - 1
            kept = kept.mapIndexed { m, q -> if (m == n) q.withHidden(true) else q }
        } else kept = ItemsRules.toggle(kept, kept[i], { it.hidden }) { k, h -> k.withHidden(h) }
        redraw()
    }

    /** web: a tap on a shown kept sketch's row opens it again (activateKept). */
    private fun itemsTapSketch(i: Int) {
        val k = kept.getOrNull(i) ?: return
        if (k.hidden || !itemsReady()) return
        activateKept(i)
    }

    /** web x24ItemDel('sketch'): one step "Delete sketch". */
    private fun itemsDeleteSketch(i: Int) {
        if (!itemsReady()) return
        step("Delete sketch")
        if (i < 0) {
            tools.clearAll()
            tools.setFace(null, doubleArrayOf(0.0, 0.0))
            plane = null
            offset = null
        } else kept = kept.filterIndexed { m, _ -> m != i }
        toast("Sketch deleted")
        redraw()
    }

    /** web: the body row's eye; a hidden body is not drawn and never picked; hiding the selected body drops the
     *  selection. Not a step of its own (web). */
    private fun itemsToggleBody(b: Extruder.Body) {
        if (!itemsReady()) return
        if (selBody?.id == b.id) clearSelection()
        extruder.setBodies(ItemsRules.toggle(extruder.bodies, b, { it.hidden }) { x, h -> x.withHidden(h) })
        redraw()
    }

    /** web: a tap on a shown body's row selects it (whole body); Select comes on unless Select or Move/Rotate is on. */
    private fun itemsTapBody(b: Extruder.Body) {
        if (b.hidden) return
        if (tools.tool != SketchTools.SELECT && tools.tool != SketchTools.MOVE) setTool(SketchTools.SELECT)
        tools.clearRegion()
        selEdge = null
        moveSurf = null
        selBody = b
        selFace = -1
        face = null
        redraw()
    }

    /** web x24ItemDel('body'): one step "Delete", toast "Body deleted". */
    private fun itemsDeleteBody(b: Extruder.Body) {
        if (!itemsReady()) return
        step("Delete")
        if (selBody?.id == b.id) clearSelection()
        extruder.setBodies(extruder.bodies.filter { it !== b })
        toast("Body deleted")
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
        bend?.let { status = it.st.status(); statusKey = emptyList(); return }  // owner 6.6h: the bend's numbers
        st?.let { q -> val pv = q.preview; if (pv != null && q.previewFace >= 0) { status = "1 face · ${xtNum(SsFaces.faceInfo(pv.mesh, q.previewFace)?.get(0) ?: 0.0)} mm²"; statusKey = emptyList(); return } }
        ub?.let { u -> val n = u.count; status = if (n > 0) "$n bod${if (n == 1) "y" else "ies"}" else null; statusKey = emptyList(); return }  // web xtStatusText for UB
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
        val m = DoubleArray(3); val s = DoubleArray(3)  // kept through the loop: a big cage has thousands of lines a frame
        var k = 0
        for (i in 0 until segs.size / 6) {
            val o = 6 * i
            for (j in 0..2) m[j] = (segs[o + j].toDouble() + segs[o + 3 + j]) / 2
            val dx = segs[o + 3].toDouble() - segs[o]; val dy = segs[o + 4].toDouble() - segs[o + 1]; val dz = segs[o + 5].toDouble() - segs[o + 2]
            val vx = m[0] - eye[0]; val vy = m[1] - eye[1]; val vz = m[2] - eye[2]
            val sx = dy * vz - dz * vy
            val sy = dz * vx - dx * vz
            val sz = dx * vy - dy * vx
            val l = sqrt(sx * sx + sy * sy + sz * sz)
            if (!(l > 0)) continue
            val w = SsView.worldPerPx(cam, m) * px / 2 / l
            s[0] = sx * w; s[1] = sy * w; s[2] = sz * w
            for (c in 0..5) {  // a-, a+, b+, a-, b+, b-
                val p = if (c == 2 || c >= 4) o + 3 else o; val sign = if (c == 1 || c == 2 || c == 4) 1 else -1
                for (j in 0..2) out[k++] = (segs[p + j] + sign * s[j]).toFloat()
            }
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
            h.kind == PICK_KEPT -> kept.getOrNull(h.index)?.let { listOf(thick(it.world, HOVER)) } ?: emptyList()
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
        animateCam(from, to)
    }

    /** Eases the camera from [from] to [to] in 420 ms (web animateCamera: ease-out cubic; the turn by slerp). */
    private var playBox: DoubleArray? = null; private var playMm = 1e9

    /** The replay's "frame": the part [e] (u0 v0 u1 v1) of plane [p] seen straight, clear of the bars, the round buttons and the panel ([near] = only a closer look at one point). */
    private fun playFrame(p: SketchPlane, e: DoubleArray, near: Boolean = false, then: (Boolean) -> Unit) {
        val g = hand.free()
        // the panel grows by a row (34) with the first line; beside the round buttons, or above them: where it is larger
        val a = doubleArrayOf(g[0], g[1], g[2] - 66, g[3] - 34); val b = doubleArrayOf(g[0], g[1], g[2], g[3] - 34 - 196)
        fun room(f: DoubleArray) = min((f[2] - f[0]) / (e[2] - e[0]), (f[3] - f[1]) / (e[3] - e[1]))
        val f = if (near) g else if (room(b) > room(a)) b else a
        val to = SsView.lookAtPlane(cam, p.basis, e)
        fun box(): DoubleArray? {
            val c = listOf(e[0] to e[1], e[2] to e[1], e[2] to e[3], e[0] to e[3]).map { SsView.project(to, p.toWorld(it.first, it.second)) ?: return null }
            return doubleArrayOf(c.minOf { it[0] }, c.minOf { it[1] }, c.maxOf { it[0] }, c.maxOf { it[1] })
        }
        repeat(3) {
            val c0 = box() ?: return then(false)
            to[SsView.DIST] *= max((c0[2] - c0[0]) / (f[2] - f[0]), (c0[3] - c0[1]) / (f[3] - f[1])) * 1.04
            val c = box() ?: return then(false)
            val m = SsView.planeRayHit(p.basis, SsView.ray(to, (c[0] + c[2]) / 2, (c[1] + c[3]) / 2)); val q = SsView.planeRayHit(p.basis, SsView.ray(to, (f[0] + f[2]) / 2, (f[1] + f[3]) / 2))
            if (m != null && q != null) for (k in 0..2) to[k] += m[k] - q[k]
        }
        animateCam(cam.copyOf(), to)
        glView.postDelayed({ anim?.cancel(); to.copyInto(cam); redraw(); if (!near) playMm = SsView.worldPerPx(cam, null); then(true) }, 520)
    }

    private fun animateCam(from: DoubleArray, to: DoubleArray) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            interpolator = LinearInterpolator()
            addUpdateListener {
                val k = 1 - (1 - it.animatedFraction.toDouble()).pow(3)
                for (i in 0..SsView.PITCH) cam[i] = from[i] + (to[i] - from[i]) * k
                SsView.slerp(from, to, k).copyInto(cam, SsView.Q)  // owner 2026-11-17: the free turn eases over too
                // turns in perspective, then lands flat (orthographic) on a side view: the size at the target matches
                cam[SsView.ORTHO] = if (it.animatedFraction >= 1f) to[SsView.ORTHO] else 0.0
                redraw()
            }
            start()
        }
    }

    // ---- owner 2026-11-17: Change view (not in the web build): Isometric, Top, Front, Right, Back, Left, Bottom ----
    private var viewsOpen by mutableStateOf(false)

    /** The camera turns to look straight from that side at the middle of the shown bodies (or where it looks now);
     *  nothing else changes: bodies, selection, sketch and its plane stay as they are, and the view stays free. */
    private fun changeView(which: Int) {
        viewsOpen = false
        val list = extruder.shown.map { b -> clay?.takeIf { it.body.id == b.id }?.preview ?: b }  // while shaping: the shape on the screen
        val center = if (list.isNotEmpty()) {
            val lo = DoubleArray(3) { k -> list.minOf { it.bounds[k] } }
            val hi = DoubleArray(3) { k -> list.maxOf { it.bounds[3 + k] } }
            DoubleArray(3) { (lo[it] + hi[it]) / 2 }
        } else doubleArrayOf(cam[0], cam[1], cam[2])
        val to = SsView.standardView(cam, which, center) ?: return
        animateCam(cam.copyOf(), to)
        toast(if (which == 0) "Isometric view" else "Viewing from ${SsView.VIEW_NAMES[which]}")
    }

    // ---- owner 2026-11-17: grid plane button: moves the grid and axes only (no camera turn, no drawing command) ----
    private var gridOpen by mutableStateOf(false)
    private var gridPick by mutableStateOf(SsView.TOP)
    private var gridChosen = false  // once picked here, a drawing tool with no sketch plane starts on it

    private fun pickGrid(which: Int) {
        gridOpen = false
        gridPick = which
        gridChosen = true
        val name = SketchPlane.PRINCIPAL_NAMES[which]
        toast(if (sketching && plane != null) "$name plane — the grid lies on it after this sketch; new sketches start on it"
              else "$name plane — the grid now lies on it")
        redraw()
    }

    /** The round buttons at the bottom right (owner 2026-11-17): grid plane, Change view, then the web's 2D button
     *  when a sketch plane is set. Their menus open to the left, styled as the web's ⋮ menu (#menu). */
    @Composable
    private fun FloatButtons(modifier: Modifier, lifted: Boolean) {
        @Composable
        fun MenuCard(title: String, items: List<String>, current: Int, note: String, pick: (Int) -> Unit) {
            Column(Modifier.padding(end = 72.dp, bottom = 4.dp).widthIn(min = 190.dp).ssShadow(30.dp, 8.dp, 30.dp, 0x40000000)
                .background(Ss.panel, Ss.rMenu).border(1.dp, Ss.border, Ss.rMenu).verticalScroll(rememberScrollState()).padding(6.dp)) {
                Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ss.muted, modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 2.dp))
                for ((i, name) in items.withIndex())
                    Text(name, fontSize = 14.sp, color = if (i == current) Ss.accent else Ss.fg, fontWeight = if (i == current) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.widthIn(min = 178.dp).heightIn(min = 48.dp).clip(Ss.rSmall).clickable { pick(i) }.padding(horizontal = 12.dp, vertical = 14.dp))
                Text(note, fontSize = 12.sp, color = Ss.muted, modifier = Modifier.widthIn(max = 200.dp).padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
        Box(modifier.padding(end = 12.dp, bottom = if (lifted) 76.dp else 12.dp), contentAlignment = Alignment.BottomEnd) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SsGridButton(listOf("TOP", "FRONT", "SIDE")[gridPick]) { viewsOpen = false; gridOpen = !gridOpen }
                SsViewsButton { gridOpen = false; viewsOpen = !viewsOpen }
            }
            if (viewsOpen) MenuCard("Change view", listOf("Isometric (default)", "Top", "Front", "Right (Side)", "Back", "Left", "Bottom"), -1,
                "Turns the camera only; the six sides are flat (no perspective). The grid button moves the grid.") { changeView(it) }
            if (gridOpen) Box(Modifier.padding(bottom = 64.dp)) {
                MenuCard("Grid plane", listOf("Top (horizontal)", "Front (elevation)", "Side (elevation)"), gridPick,
                    "Moves the grid and axes only; new sketches start on it. VIEW turns the camera; Change plane moves a sketch.") { pickGrid(it) }
            }
        }
    }

    /** A short message near the top of the screen, as in the web build (#toast), clear of the bottom panel. */
    private fun toast(text: String) {
        toastText = text
        lastToast = text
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
        tr?.let { trTap(it, x, y); return }  // web: Translate takes every tap
        if (sh != null) return  // Shell: Apply or Cancel in the panel
        if (viewsOpen || gridOpen) { viewsOpen = false; gridOpen = false; return }  // a tap outside the menus closes them
        if (vwOpen && vwTap != 0) { vwTapped(x, y); return }
        lat?.let { latTap(it, x, y); return }
        clay?.let { it.tap(x, y); return }
        pg?.let { pgTap(it, x, y); return }
        rv?.let { r -> if (r.axis == null) lineAt(x, y)?.uv?.let { rvAxis(r, it) }; return }
        ub?.let { ubTap(it, x, y); return }
        fil?.let { filTap(it, x, y); return }  // step 8.2b: the Fillet session takes every tap
        if (scene != null) return  // the scene tools take strokes, never taps
        if (bend != null) return  // owner 6.6h: while bending, the handles and the body are dragged; a tap does nothing
        mir?.let { mirTap(it, x, y); return }  // the Mirror panel takes every tap (Face, Line)
        if (tools.tool == SketchTools.MOVE) {
            moveTap(x, y)
            return
        }
        if (!sketching) {
            selectTap(x, y)
            return
        }
        // web onTap (v27 line 10446): a finished shape with its extrude arrows: a tap on empty space (not the shape, not a body,
        // not the arrow) leaves the command; the shape turns back to blue and stays on the plane, ready to be tapped again.
        // With Line, a tap off the shape only lets go of it and a new line starts there.
        if (plane != null && extruder.session == null) {
            val t = tools.tool
            // web: S.sketchClosed && S.sketch.length >= 3, i.e. the shape just made (a new tool starts with nothing ready)
            val shapeReady = ((t == SketchTools.RECT || t == SketchTools.CIRCLE) && tools.shapeReady) ||
                (t == SketchTools.POLYLINE && tools.polyClosed && tools.polyPoints().size >= 3)
            val lineReady = t == SketchTools.LINE && tools.lineStart == null && tools.selectedRegion() >= 0
            if (shapeReady || lineReady) {
                val onShape = regionAt(x, y, null) != null || lineAt(x, y) != null
                val onArrow = arrowTarget()?.let { extruder.hitArrow(it, cam, x, y) } == true
                if (!onShape && lineReady && !onArrow) { tools.clearRegion(); redraw() }
                else if (!onShape && pickAt(x, y) == null && !onArrow) {
                    tools.clearRegion()
                    setTool(SketchTools.SELECT)
                    toast("Out of the command · tap the shape again to extrude or revolve it")
                    return
                }
            }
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
        if (plane != null && tools.mode != 0) {  // M9 items 1-2: Arc / Trim taps
            val p = planeHit(x, y) ?: return
            updateSnap()
            if (tools.mode == SketchTools.MODE_ARC) {
                if (tools.arcPts.size == 2) step("Arc")
                toast(tools.arcTap(p))
            } else if (tools.mode == SketchTools.MODE_CURVE) {
                val wpp = SsView.worldPerPx(cam, null)
                if (tools.curveFresh()) step("Curve")
                toast(tools.curveTap(p, 14 * wpp, if (wpp < 1.0) 0.1 else 0.5))
            } else if (tools.mode == SketchTools.MODE_SYM) {  // M9 item 4
                if (tools.symPicks.size == 2) step("Symmetry")
                tools.symTap(p, 24 * SsView.worldPerPx(cam, null))?.let { toast(it) }
            } else if (tools.mode == SketchTools.MODE_MIRROR) {  // M9 item 6
                tools.mirTap(p, 24 * SsView.worldPerPx(cam, null))?.let { toast(it) }
            } else {
                step("Trim")
                toast(tools.trimAt(p, 24 * SsView.worldPerPx(cam, null)) ?: "Tap the piece of a line to cut away")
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
    private val gestures: Gestures by lazy { Gestures() }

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
        private var handle: Mover.Handle? = null  // the Move/Rotate handle under the finger (web: pendingHandle)
        private var handleTapFirst = false        // owner 6.6c: the centre over the body: a tap there picks the face under it
        // the press highlight (step 6.2): shown once the finger has rested a moment, so a quick tap or the start of a
        // gesture does no picking work (web: pressTimer)
        private val showPress = Runnable {
            if (mode == 1 && !orbiting && hypot(lastX - downX, lastY - downY) <= PRESS_SLOP) {
                tr?.let { trMove(it, downX, downY); return@Runnable }  // web: a resting finger shows Translate's end point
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
            if (sky.touch(e)) return true  // M10: while Sky is on, its layer sees every touch first
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    anim?.cancel()
                    if (moveBusy || faceWorking) { mode = 3; return true }  // the moved body is being built
                    mode = 1
                    downX = e.x / d; downY = e.y / d; lastX = downX; lastY = downY
                    downTime = SystemClock.uptimeMillis()
                    orbiting = false
                    // Move/Rotate (web: gesture 'mgizmo'): a handle under the finger; the move starts on the first real
                    // movement, a plain tap falls through to selection
                    handle = null
                    if (tools.tool == SketchTools.MOVE && extruder.session == null)
                        moveTarget()?.let { t ->
                            handle = mover.hit(mover.live(t), downX, downY)
                            // the gizmo sits inside a hole and covers its wall: on the centre, a tap goes to the face under it
                            handleTapFirst = handle?.let { h -> h.mode == Mover.PLANE && h.pair == null } == true &&
                                t.body != null && pickAt(downX, downY)?.body === t.body
                        }
                    if (handle != null) { endPress(); onArrow = null; reshape = null; drawCandidate = false; return true }
                    lat?.takeIf { !moveBusy }?.let { l ->  // owner 2026-11-18: the lattice gizmo, or a frame
                        latGrab = latTarget(l)?.let { t -> latMover.hit(latMover.live(t), downX, downY) }
                        if (latGrab == null && (l.boxSelect || l.framing)) l.rect = doubleArrayOf(downX, downY, downX, downY)
                        if (latGrab != null || l.rect != null) { endPress(); onArrow = null; reshape = null; drawCandidate = false; return true }
                    }
                    if (!(vwOpen && vwTap != 0) && clay?.down(downX, downY) == true) { endPress(); onArrow = null; reshape = null; drawCandidate = false; return true }
                    mirGrab = mir?.takeIf { extruder.session == null && !moveBusy }?.let { mirHit(it, downX, downY) }
                    if (mirGrab != null) { endPress(); onArrow = null; reshape = null; drawCandidate = false; return true }
                    if (scene?.down(downX, downY) == true) { endPress(); onArrow = null; reshape = null; drawCandidate = false; return true }
                    bend?.takeIf { !moveBusy }?.let { bd ->  // owner 6.6h: a bend handle or the free part of the body
                        bd.grab = bendHit(bd, downX, downY)
                        bd.grabActive = false
                    }
                    st?.takeIf { !moveBusy && extruder.session == null }?.let { s -> val k = stHit(s, downX, downY); if (k != 0) stBegin(s, k, downX, downY) }
                    if ((st?.drag ?: 0) != 0) { endPress(); onArrow = null; reshape = null; drawCandidate = false; return true }
                    fil?.takeIf { !moveBusy }?.let { f -> f.grabKind = filHit(f, downX, downY); f.grabActive = false; f.trace.clear() }
                    if ((fil?.grabKind ?: 0) != 0) { endPress(); onArrow = null; reshape = null; drawCandidate = false; return true }
                    if ((bend?.grab ?: 0) != 0) { endPress(); onArrow = null; reshape = null; drawCandidate = false; return true }
                    onArrow = arrowTarget()?.takeIf { !extruder.busy && extruder.hitArrow(it, cam, downX, downY) }
                    onArrow?.let { s ->
                        if (extruder.session == null) { step("Extrude"); extruder.start(s) }
                        extruder.grab(s, SsView.ray(cam, downX, downY))
                        extruder.startReach(tools, s)
                        redraw()
                    }
                    reshape = null
                    if (onArrow == null && extruder.session == null && !extruder.busy && plane != null && tools.tool != SketchTools.MOVE) {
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
                    bodyDrag?.let { g -> bodyDrag = null; endBodyDrag(g) }  // web: the drag ends where it is
                    if (mover.session?.drag == true) endMoveDrag()  // web: a second finger ends a gizmo drag
                    handle = null
                    latGrab = null; latMover.session = null; lat?.let { it.rect = null; it.dragFrom = null }  // and a lattice drag or frame
                    mirGrab = null  // the mirror plane stays where it was moved to
                    bend?.grab = 0
                    scene?.cancelStroke()
                    clay?.cancel()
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
                        lat?.let { l ->
                            l.rect?.let { r -> r[2] = x; r[3] = y; redraw(); return true }
                            latGrab?.let { h ->
                                if (latMover.session == null) {
                                    if (hypot(x - downX, y - downY) <= 3.0) return true
                                    val t = latTarget(l) ?: return true
                                    val s = Mover.Session(t, emptyList(), h.mode, h.k, h.pair, false)
                                    latMover.session = s
                                    l.dragFrom = l.moved.copyOf()
                                    latMover.begin(s, downX, downY)
                                }
                                latMover.session?.let { s ->
                                    latMover.drag(s, x, y, emptyList())
                                    l.moved = LatticeRules.transform(l.dragFrom!!, l.eff(), latMover.matrix(s))
                                    latChanged(l)
                                }
                                redraw()
                                return true
                            }
                        }
                        clay?.takeIf { it.busy }?.let { it.move(x, y, downX, downY); return true }
                        st?.takeIf { it.drag != 0 }?.let { s ->
                            if (!s.active) {
                                if (hypot(x - downX, y - downY) <= 3.0) return true
                                s.active = true
                            }
                            stMove(s, x, y)
                            return true
                        }
                        fil?.takeIf { it.grabKind != 0 }?.let { f ->
                            if (!f.grabActive) {
                                if (hypot(x - downX, y - downY) <= 3.0) return true
                                f.grabActive = true
                            }
                            filDrag(f, x, y)
                            return true
                        }
                        scene?.takeIf { it.grab }?.let { t ->
                            for (h in 0 until e.historySize) t.move(e.getHistoricalX(h) / d, e.getHistoricalY(h) / d)
                            t.move(x, y)
                            return true
                        }
                        bend?.takeIf { it.grab != 0 }?.let { bd ->
                            if (!bd.grabActive) {
                                if (hypot(x - downX, y - downY) <= 3.0) return true
                                bd.grabActive = true
                            }
                            bendDrag(bd, x, y)
                            return true
                        }
                        mirGrab?.let { g ->
                            if (!g.active) {
                                if (hypot(x - downX, y - downY) <= (if (g.arrow) 3.0 else SLOP)) return true
                                g.active = true
                            }
                            mir?.let { m -> m.offset = Mover.snapDist(g.off0 + mover.along(SsView.ray(cam, x, y), g.q, g.n) - g.p0) }
                            redraw()
                            return true
                        }
                        handle?.let { h ->
                            if (mover.session?.drag != true) {
                                if (hypot(x - downX, y - downY) <= (if (handleTapFirst) TAP_SLOP else 3.0)) return true
                                if (!beginMoveDrag(h, downX, downY)) handle = null
                            }
                            if (handle != null) {
                                mover.session?.let { s ->
                                    mover.drag(s, x, y, moveCentres(s))
                                    if (s.target.body == null) applySketchMove(s)  // the sketch follows as it goes
                                    else if (s.target.kind == Mover.FACE) faceMove(s)  // web: the face's result live
                                }
                                redraw()
                                return true
                            }
                        }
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
                        bodyDrag?.let { g -> moveBodyDrag(g, x, y); lastX = x; lastY = y; return true }
                        if (!orbiting && hypot(x - downX, y - downY) > SLOP) {
                            if (startBodyDrag(downX, downY)) { endPress(); bodyDrag?.let { moveBodyDrag(it, x, y) }; lastX = x; lastY = y; return true }
                            orbiting = true
                        }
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
                    clay?.takeIf { it.busy }?.let { mode = 0; it.up(downX, downY); return true }
                    lat?.let { l ->
                        l.rect?.let { r ->
                            l.rect = null
                            if (l.framing) { if (hypot(r[2] - r[0], r[3] - r[1]) > 6) latPart(l, r); mode = 0; redraw(); return true }
                            if (hypot(r[2] - r[0], r[3] - r[1]) > 6) { l.sel.addAll(LatticeRules.inRect(latScreen(l), r[0], r[1], r[2], r[3])); l.rev++ }
                            else latTap(l, r[0], r[1])
                            mode = 0; redraw(); return true
                        }
                        if (latGrab != null) {
                            latGrab = null
                            val moved = latMover.session != null
                            latMover.session = null
                            l.dragFrom = null
                            mode = 0
                            if (!moved) latTap(l, downX, downY) else redraw()
                            return true
                        }
                    }
                    bodyDrag?.let { g -> bodyDrag = null; endBodyDrag(g); mode = 0; return true }
                    mirGrab?.let { g -> mirGrab = null; if (g.active) { mode = 0; redraw(); return true } }
                    st?.takeIf { it.drag != 0 }?.let { s -> val moved = s.active; s.active = false; if (moved) stRelease(s) else { s.drag = 0; redraw() }; mode = 0; return true }
                    fil?.takeIf { it.grabKind != 0 }?.let { f -> filRelease(f, f.grabActive); f.grabActive = false; mode = 0; redraw(); return true }
                    scene?.takeIf { it.grab }?.let { t -> mode = 0; t.up(); return true }
                    bend?.takeIf { it.grab != 0 }?.let { bd -> bd.grab = 0; mode = 0; redraw(); return true }
                    if (handle != null) {
                        handle = null
                        if (mover.session?.drag == true) { endMoveDrag(); mode = 0; return true }
                        // a tap on the gizmo of a sketch or circle keeps it (a tap off a body would close the sketch)
                        if (moveTarget()?.body == null) { mode = 0; return true }
                    }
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
                                          extruder.session == null && tr == null && mir == null) pickAt(x, y) else null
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
                    if (bodyDrag != null) { bodyDrag = null; redraw() }
                    if (mover.session?.drag == true) endMoveDrag()
                    handle = null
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
            if (sky.on) sky.Overlay(version) else {  // M10: Sky on = the bare 3D view
            Labels()
            FitAll()
            SecPill()
            LatRect()
            BusyPill()
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                // web top .bar: title, body count, Undo, Redo, delete, menu
                SsTopBar("${extruder.bodies.size} ${if (extruder.bodies.size == 1) "body" else "bodies"}",
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp)) {  // owner 2026-11-17: room for the whole "SolidSketch"
                    SsIconButton("◫", true) { itemsOpen = !itemsOpen }  // web xt-items-btn, before Undo
                    SsIconButton("◧", true) { section(sec == null) }  // web x24-sec-btn (Section View)
                    SsTextButton("Undo", history.canUndo, { historyMove(back = true) })
                    SsTextButton("Redo", history.canRedo, { historyMove(back = false) })
                    SsHistoryIcon { if (!histOpen) { endMove(); if (extruder.session != null) finishExtrude() }; histOpen = !histOpen }  // web #hist after Redo
                    SsIconButton("🗑", selBody != null) { deleteSelected() }
                    Menu()
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        StatusLine()
                        Toast()
                        if (playSay.isNotEmpty()) Column(Modifier.padding(6.dp).background(Color(0xE61A1D24), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            for ((k, t) in Hand.caption(playSay).withIndex())
                                Text(t, color = if (k == 0) Color.White else Color(0xFFC9CED4), fontSize = if (k == 0) 15.sp else 12.5.sp,
                                    fontWeight = if (k == 0) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center,
                                    style = androidx.compose.ui.text.TextStyle(textDirection = if (k == 0) androidx.compose.ui.text.style.TextDirection.Rtl else androidx.compose.ui.text.style.TextDirection.Ltr))
                            if (playNote.isNotEmpty()) Text(playNote, color = Color(0xFFFFD27A), fontSize = 14.sp, textAlign = TextAlign.Center, style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Rtl))
                        }
                    }
                    if (plane != null && offset == null) TwoD(Modifier.align(Alignment.BottomEnd))
                    FloatButtons(Modifier.align(Alignment.BottomEnd), lifted = plane != null && offset == null)
                }
                if (!SsFold.away) if (sketching || (plane != null && (tools.tool != SketchTools.SELECT || tools.selectedRegion() >= 0 || extruder.session != null)) ||
                    face != null || offset != null || selBody != null || selEdge != null || sh != null ||
                    tools.tool == SketchTools.MOVE || tr != null || mir != null || rv != null || ub != null || pg != null || lat != null || scene != null || clay != null || vwOpen ||
                    selProfs.isNotEmpty() || selPath >= 0 || sw != null || pj != null) {
                    if (SsFold.open) Box(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 8.dp), Alignment.Center) { SsHint(panelHint()) }  // web #hint: above the panel unless folded into the handle
                    Panel()
                } else Box(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 8.dp), Alignment.Center) {
                    SsHint("Tap a body to select · drag to orbit · pinch to zoom")  // web hint() with nothing selected
                }
                // tools (web: TOOLS), then the sketch chips
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // web: Undo and Redo at the top left (owner decision E8), with the three-finger swipe
                    // step 6.7 (web xt-items-btn): the Items list button, before Undo
                    ToolButton("Select", tools.tool == SketchTools.SELECT) { setTool(SketchTools.SELECT) }
                    ToolButton("Move/Rotate", tools.tool == SketchTools.MOVE) { setTool(SketchTools.MOVE) }  // web: TOOLS
                    ToolButton("Line", tools.tool == SketchTools.LINE) { setTool(SketchTools.LINE) }
                    ToolButton("Polyline", tools.tool == SketchTools.POLYLINE) { setTool(SketchTools.POLYLINE) }
                    ToolButton("Rectangle", tools.tool == SketchTools.RECT) { setTool(SketchTools.RECT) }
                    ToolButton("Circle", tools.tool == SketchTools.CIRCLE) { setTool(SketchTools.CIRCLE) }
                    ToolButton("Edit sketch", tools.tool == SketchTools.EDIT) { setTool(SketchTools.EDIT) }
                    if (tools.sketchTool) ToolButton(if (fingerDraws) "Finger: draw" else "Finger: orbit", fingerDraws) {
                        fingerDraws = !fingerDraws
                        toast(if (fingerDraws) "One finger draws · two fingers pan and zoom" else "One finger orbits · tap to place points")
                        redraw()
                    }
                }
            }
            if (itemsOpen) Items()
            if (histOpen) HistorySheet()
            keypad?.let { KeypadView(it) }
            if (circleEdit) CircleDialog()
            if (saveName != null) SaveDialog()
            if (stepWarn != null) StepWarnDialog()
            if (debugOverlay) DebugOverlay()  // M9-C
            if (pasteDxf != null) PasteDxfDialog()
            if (helpOpen) HelpDialog()
            if (skillsOpen) SkillsDialog()
            if (devOpen) DeveloperDialog()
            scoreText?.let { AiScoreDialog(it) }
            // AI agents: the agents on the model, the assistant's button, the chat
            if (AiTool.ENABLED) {
                val fab = androidx.compose.ui.geometry.Offset((cam[SsView.WIDTH] - 40).toFloat(), (cam[SsView.HEIGHT] - 305).toFloat())  // above the TOP / VIEW buttons (run 47021578750: it covered them)
                com.solidsketchapp.app.ai.AiAgentsOverlay(aiChat, fab, { p -> SsView.project(cam, p) }, version, { aiCancel(it) })
                if (!aiChat.open && (aiChat.msgs.isNotEmpty() || aiChat.agents.isNotEmpty()))
                    com.solidsketchapp.app.ai.AiFabAt(fab) { aiChat.open = true }
                // the chat closed (X, or the agents start): the keyboard closes from the window too (run 47029244633: after the
                // Arabic send it stayed open and the editor stayed squeezed above it)
                androidx.compose.runtime.LaunchedEffect(aiChat.open) { if (!aiChat.open) {
                    currentFocus?.clearFocus()
                    (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(window.decorView.windowToken, 0)
                } }
                if (aiChat.open) com.solidsketchapp.app.ai.AiChatOverlay(aiChat, aiModelLine(),
                    onSend = { aiChatSend() }, onClose = { aiChat.open = false; aiChat.plusOpen = false }, onCancel = { aiCancel(it) }, onModel = { aiOpen = true },
                    onPick = { aiPick(it) }, onFileAccess = { aiAskAccess() }, team = aiTeamUi)
            }
            if (aiOpen) AiDialog()
            }  // M10 K0: end of the normal UI (hidden while Sky is on)
        }
    }

    /** M10: a typed letter while Sky is on. */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean =
        sky.key(event) || super.onKeyDown(keyCode, event)

    /** The menu (web: the app menu): Auto view turn on or off, remembered. */
    @Composable
    private fun Menu() {
        Box {
            SsIconButton("⋮", true) { menu = true }
            // SKILLS-LOOP 1.5: the items are English; in an Arabic system language keep them left to right (the "…" at the end)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                // M10 K0: Sky mode (all menus hidden; the "Sky ON" switch turns it off)
                DropdownMenuItem(text = { Text("Sky mode on") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    sky.turn(true)
                })
                // step 7.2: the web menu's first two items (Android's own pickers: owner's M7 answer 7)
                DropdownMenuItem(text = { Text("Open model (.ss)…") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    openStart()
                })
                DropdownMenuItem(text = { Text("Save model as .ss…") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    saveStart()
                })
                // step 7.4: the web menu's export (its Import / Paste DXF come in milestone 9)
                DropdownMenuItem(text = { Text("Export STL + OBJ (zip)") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    exportStart()
                })
                // M9 items 20-21 (owner: add the web's missing items, keep the app's order)
                DropdownMenuItem(text = { Text("Import DXF…") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    dxfPicker.launch(arrayOf("*/*"))
                })
                DropdownMenuItem(text = { Text("Paste DXF text…") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    pasteDxf = ""
                })
                DropdownMenuItem(text = { Text("Export DXF drawing (zip)") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    if (extruder.bodies.none { !it.hidden } && tools.segments().isEmpty()) toast("Nothing to export yet") else dxfOutPicker.launch(DXF_ZIP)
                })
                // step 8.5 (not in the web build v27 yet; its pattern: Export …, "Saved … (… inside)", "Nothing to export yet")
                DropdownMenuItem(text = { Text("Export STEP…") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    exportStepStart()
                })
                DropdownMenuItem(text = { Text("Reset view") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    zoomTo(null)  // web: m-reset
                })
                // M9 items 22-23
                if (AiTool.ENABLED) DropdownMenuItem(text = { Text("AI assistant") }, modifier = Modifier.heightIn(min = 48.dp), onClick = { menu = false; aiChat.open = true; aiAccess = aiFileAccess() })
                if (AiTool.ENABLED) DropdownMenuItem(text = { Text("AI skills…", maxLines = 1) }, modifier = Modifier.heightIn(min = 48.dp), onClick = { menu = false; skillsOpen = true; skillsTick++ })
                DropdownMenuItem(text = { Text("Gestures & help") }, modifier = Modifier.heightIn(min = 48.dp), onClick = { menu = false; helpOpen = true })
                DropdownMenuItem(text = { Text("Keep sketch when leaving: ${if (keepSketch) "on" else "off"}") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    keepSketch = !keepSketch
                    prefs.edit().putBoolean(KEEP_SKETCH, keepSketch).apply()
                    menu = false
                    toast(if (keepSketch) "Lines kept · sketches are now kept when you leave them (⋮ menu to change)"
                          else "Sketches are now cleared when you leave them (⋮ menu to change)")
                })
                DropdownMenuItem(text = { Text("Studio view: ${if (studioOn) "on" else "off"}") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    studioOn = !studioOn
                    prefs.edit().putBoolean(STUDIO, studioOn).apply()
                    menu = false
                    redraw()
                    toast(if (studioOn) "Studio view · every mesh edge on a dark background" else "Studio view off")
                })
                DropdownMenuItem(text = { Text("Lens: ${LENS.minByOrNull { abs(it.second - cam[6]) }!!.first}") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    val k = (LENS.indices.minByOrNull { abs(LENS[it].second - cam[6]) }!! + 1) % LENS.size
                    setLens(LENS[k].second)
                    menu = false
                    toast("Lens: ${LENS[k].first}")
                })
                DropdownMenuItem(text = { Text("Auto view turn: ${if (autoTurn) "on" else "off"}") },
                    modifier = Modifier.heightIn(min = 48.dp), onClick = {
                        autoTurn = !autoTurn
                        prefs.edit().putBoolean(AUTO_TURN, autoTurn).apply()
                        menu = false
                        toast(if (autoTurn) "Picking a sketch plane turns the view to 2D" else "The view stays where you put it")
                    })
                // step 7.3 (owner's M7 answer 8d): the web menu's last item
                DropdownMenuItem(text = { Text("Grid snap: ${if (tools.gridSnap) "on" else "off"}") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    tools.gridSnap = !tools.gridSnap
                    redraw()
                })
                DropdownMenuItem(text = { Text("Clear all") }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    menu = false
                    clearModel()
                })
                // owner 2026-12-03: the debug tools that used to be on the start screen, in one place (debug builds only)
                DropdownMenuItem(text = { Text("Developer") }, modifier = Modifier.heightIn(min = 48.dp), onClick = { menu = false; devOpen = true })
            }
            }
        }
    }

    private var devOpen by mutableStateOf(false)

    // ---- #2 (owner 2026-12-06 11:45 Cairo): the debug score screen. The first 20 of the 150 held-out turns (asset
    // score/heldout.json, made at APK build time by tools/train/export/score_assets.py) on the phone's own model (NPU when
    // loaded), each in a conversation of its own with its system prompt (the app's sampler: greedy for map lines / task
    // calls, #19); exact / valid / tool / ids / numbers per kind (AiScore = metrics.py), backend, tokens/s;
    // score-export.json goes to Download/SolidSketch and can be shared. NOT VERIFIED on a phone until the owner runs it.
    private var scoreText by mutableStateOf<String?>(null)
    @Volatile private var scoreRunning = false
    @Volatile private var scoreJson = ""

    private fun aiScoreRun() {
        if (scoreRunning) { scoreText = scoreText ?: "Running…"; return }
        val held = try { org.json.JSONObject(assets.open("score/heldout.json").bufferedReader().use { it.readText() }) }
            catch (e: Exception) { scoreText = "This build has no held-out turns (assets/score/heldout.json): build it with plan=apk-model-<which>."; return }
        if (aiClient == null) aiStart()
        val c = aiClient ?: run { scoreText = "The AI is off in this build."; return }
        scoreRunning = true; scoreJson = ""; scoreText = "Waiting for the model…"
        Thread {
            val turns = held.getJSONArray("turns")
            val rows = ArrayList<com.solidsketchapp.app.ai.AiScore.Row>()
            var tps = 0.0; var tpsN = 0
            fun show(t: String) = runOnUiThread { scoreText = t }
            try {
                val until = SystemClock.uptimeMillis() + 20 * 60_000L
                var k = 0
                while (c.last.getString("state") != "ready") {
                    val st = c.last.getString("state")
                    if (st == "idle" && k++ % 10 == 0) c.load()  // the service may still be binding
                    if (st == "failed") error("The model did not load: ${c.last.getString("error")}")
                    if (SystemClock.uptimeMillis() > until) error("The model is not ready after 20 min (state $st)")
                    show("Waiting for the model… ($st${c.last.getInt("progress", -1).let { if (it >= 0) " $it %" else "" }})")
                    Thread.sleep(1000)
                }
                for (i in 0 until turns.length()) {
                    val t = turns.getJSONObject(i)
                    show("Turn ${i + 1} / ${turns.length()} (${t.optString("kind")})…\n" + scoreTable(rows))
                    val sid = "score-$i"; val t0 = SystemClock.elapsedRealtime()
                    val got = try { c.open(sid, t.optString("system")); c.ask(sid, t.optString("user")).trim() }
                        catch (e: Throwable) { "ERROR: ${e.message}" } finally { c.close(sid) }
                    c.stats?.tps?.takeIf { it > 0 }?.let { tps += it; tpsN++ }
                    rows.add(com.solidsketchapp.app.ai.AiScore.Row(t.optString("kind"), t.optString("sample"), got, t.optString("want"),
                        (SystemClock.elapsedRealtime() - t0) / 1000.0))
                }
                val backend = c.last.getString("backend") ?: "NPU"
                val avg = if (tpsN > 0) tps / tpsN else -1.0
                scoreJson = com.solidsketchapp.app.ai.AiScore.export(rows, backend, avg, c.last.getString("model") ?: "")
                val saved = scoreSave(scoreJson)
                show("Backend $backend · ${"%.1f".format(java.util.Locale.US, avg)} tokens/s\n" + scoreTable(rows) + "\n$saved")
            } catch (e: Throwable) {
                show("Stopped: ${e.message}\n" + scoreTable(rows))
            } finally { scoreRunning = false }
        }.start()
    }

    private fun scoreTable(rows: List<com.solidsketchapp.app.ai.AiScore.Row>): String {
        if (rows.isEmpty()) return ""
        val t = com.solidsketchapp.app.ai.AiScore.table(rows.map { Triple(it.kind, it.got, it.want) })
        val all = rows.count { com.solidsketchapp.app.ai.AiScore.check(it.kind, it.got, it.want).exact == 1 }
        return "Exact $all / ${rows.size}\nkind: exact · valid · tool · ids · numbers\n" + t.entries.joinToString("\n") { (k, m) ->
            val n = m["n"]; fun f(x: String) = m[x]?.let { "$it/$n" } ?: "–"
            "$k: ${f("exact")} · ${f("valid")} · ${f("tool")} · ${f("ids")} · ${f("nums")}" }
    }

    /** score-export.json to Download/SolidSketch (API 29+: MediaStore; older: the app's own files). */
    private fun scoreSave(json: String): String =
        downloadsSave("score-export-${java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())}.json", "application/json", json)

    /** A text file to Download/SolidSketch/<name>; an older file of the same name is replaced (API 29+: MediaStore; older: the app's own files). */
    private fun downloadsSave(name: String, mime: String, json: String): String = downloadsSave(name, mime, json.toByteArray())
    private fun downloadsSave(name: String, mime: String, bytes: ByteArray): String = try {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            try { contentResolver.delete(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${android.provider.MediaStore.Downloads.DISPLAY_NAME}=? AND ${android.provider.MediaStore.Downloads.RELATIVE_PATH} LIKE ?", arrayOf(name, android.os.Environment.DIRECTORY_DOWNLOADS + "/SolidSketch%")) } catch (_: Exception) {}
            val v = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name); put(android.provider.MediaStore.Downloads.MIME_TYPE, mime)
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/SolidSketch")
            }
            val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("no Downloads entry")
            contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            "Saved: Download/SolidSketch/$name"
        } else {
            val f = java.io.File(getExternalFilesDir(null), name); f.writeBytes(bytes); "Saved: ${f.path}"
        }
    } catch (e: Exception) { "Not saved: ${e.message}" }

    @Composable
    private fun AiScoreDialog(text: String) {
        AlertDialog(onDismissRequest = { scoreText = null }, title = { Text("AI score (held-out turns)") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(text, fontSize = 13.sp) } },
            confirmButton = { TextButton(onClick = { scoreText = null }, Modifier.heightIn(min = 48.dp)) { Text("Close") } },
            dismissButton = { if (scoreJson.isNotEmpty()) TextButton(onClick = {
                startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType("application/json").putExtra(android.content.Intent.EXTRA_TEXT, scoreJson), "Share score-export.json"))
            }, Modifier.heightIn(min = 48.dp)) { Text("Share") } })
    }

    /** ⋮ > Developer (owner 2026-12-03): the web build (license skipped, or with the real gate), the engine benchmark, the
     *  3D viewer, the native core self-test and the frame / memory overlay. Nothing of these was deleted. */
    @Composable
    private fun DeveloperDialog() {
        @Composable fun item(label: String, onClick: () -> Unit) =
            TextButton(onClick = { devOpen = false; onClick() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label, Modifier.fillMaxWidth()) }
        AlertDialog(onDismissRequest = { devOpen = false }, title = { Text("Developer") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    item("Web build (license skipped)") { startActivity(android.content.Intent(this@EditorActivity, MainActivity::class.java).putExtra("ss.dev.web", true)) }
                    item("Web build with the real license gate") {
                        startActivity(android.content.Intent(this@EditorActivity, MainActivity::class.java).putExtra("ss.dev.web", true).putExtra("ss.dev.realGate", true)) }
                    item("Engine benchmark") { startActivity(android.content.Intent(this@EditorActivity, BenchmarkActivity::class.java)) }
                    item("3D viewer") { startActivity(android.content.Intent(this@EditorActivity, ViewerActivity::class.java)) }
                    item("Native core self-test") { NativeSelfTestDialog.show(this@EditorActivity, null) }
                    item("AI score: 20 held-out turns on this phone's model") { aiScoreRun() }
                    item("Frame / memory overlay: ${if (debugOverlay) "on" else "off"}") {
                        debugOverlay = !debugOverlay
                        prefs.edit().putBoolean(DEBUG_OVERLAY, debugOverlay).apply()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { devOpen = false }, Modifier.heightIn(min = 48.dp)) { Text("Close") } })
    }

    /** web ssSaveDialog (#ss-save): the file name first (default the last name, "model"), then Android's save picker. */
    @Composable
    private fun SaveDialog() {
        AlertDialog(onDismissRequest = { saveName = null },
            title = { Text("Save model") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Saves every body, the sketch and the kept sketches as one SolidSketch file. Open it later from " +
                        "the ⋮ menu (Open model), in this app or in the web version.", fontSize = 13.sp, color = Color(0xFF6B7280))
                    OutlinedTextField(saveName ?: "", { saveName = it }, singleLine = true, label = { Text("File name") },
                        suffix = { Text(SsDoc.EXT) })
                }
            },
            confirmButton = { TextButton(onClick = {
                ssFileName = SsDoc.base(saveName) + SsDoc.EXT  // web: ssBase(name) + '.ss'
                saveName = null
                savePicker.launch(ssFileName)
            }, Modifier.heightIn(min = 48.dp)) { Text("Save") } },
            dismissButton = { TextButton(onClick = { saveName = null }, Modifier.heightIn(min = 48.dp)) { Text("Cancel") } })
    }

    /** Before Save or Open: the work in hand is finished (web: commitFil, endSession); false if something is still busy. */
    private fun fileReady(): Boolean {
        if (fileBusy || extruder.busy || moveBusy || faceWorking) { toast("Still working · wait a moment"); return false }
        endMove()
        tr = null
        mir = null
        moveCircle = null
        if (extruder.session != null) finishExtrude()
        return !extruder.busy
    }

    /** web ssSave: nothing to save, or the name dialog. */
    private fun saveStart() {
        if (!fileReady()) return
        val profiles = docState?.let { SsDoc.Doc(1, 0, SsDoc.Sketch.EMPTY, null, emptyList(), emptyList(), it.rest).webOnly[0] } ?: 0
        if (extruder.bodies.isEmpty() && tools.segments().isEmpty() && profiles == 0 && kept.isEmpty()) {
            toast("Nothing to save yet")
            return
        }
        saveName = SsDoc.base(ssFileName)
    }

    /** A sketch's lines and exact circles as the document has them. */
    private fun docSketch(h: Long): SsDoc.Sketch {
        val l = SsSketch.lines(h)   // id, shape, ax, ay, bx, by
        val c = SsSketch.circles(h) // id, shape, cx, cy, r
        val n = l.size / 6
        val m = c.size / 5
        return SsDoc.Sketch(DoubleArray(4 * n) { l[6 * (it / 4) + 2 + it % 4] }, IntArray(n) { l[6 * it + 1].toInt() },
            DoubleArray(4 * m) { k -> val i = k / 4; when (k % 4) { 3 -> c[5 * i + 1]; else -> c[5 * i + 2 + k % 4] } })
    }

    /** The sketch a document's [s] stands for, on [p] (its face edges and origin as setSketchPlane gives them). */
    private fun sketchFrom(s: SsDoc.Sketch, p: SketchPlane?): Long {
        val h = SsSketch.create()
        val shapes = HashMap<Int, Int>()
        val shape = { k: Int -> shapes.getOrPut(k) { SsSketch.newShape(h) } }
        for (i in 0 until s.lineCount)
            SsSketch.addLine(h, s.lines[4 * i], s.lines[4 * i + 1], s.lines[4 * i + 2], s.lines[4 * i + 3], shape(s.shapes[i]))
        for (i in 0 until s.circleCount)
            SsSketch.addCircle(h, s.circles[4 * i], s.circles[4 * i + 1], s.circles[4 * i + 2], shape(s.circles[4 * i + 3].toInt()))
        SsSketch.setFace(h, p?.loops)
        SsSketch.setOrigin(h, p?.originUv() ?: doubleArrayOf(0.0, 0.0))
        return h
    }

    /** The model as a .ss document needs it, taken on the UI thread (the bodies held until [release]). */
    private inner class Capture {
        val bodies = extruder.bodies.toList().onEach { SsNative.retain(it.mesh) }  // the worker's own hold
        val st = docState
        val counters = extruder.counters
        val sketch = docSketch(tools.sketch)
        val kept = this@EditorActivity.kept.map { SsDoc.Kept(it.plane, it.hidden, docSketch(it.sketch), it.extra) }
        val plane = this@EditorActivity.plane
        val skyState = if (skyMade) sky.sketch?.state() else null  // L5: the Sky sketch (a Loft stays editable)
        val savedAt: String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

        /** The document, on a worker: the bodies' points and triangles from sscore. */
        fun doc(): SsDoc.Doc {
            val docBodies = bodies.map { b ->
                // M10 K2 (MAPPING section 5): a Sky body is written as shown, its base and ops in its "sky" field
                val shown = com.solidsketchapp.app.sky.SkySs.shownArrays(b)
                SsDoc.Body(b.id, b.name, b.color, b.hidden, shown?.first ?: SsFile.points(b.mesh) ?: error("A body could not be written"),
                    shown?.second ?: SsFile.triangles(b.mesh) ?: error("A body could not be written"),
                    Clay.extra(com.solidsketchapp.app.sky.SkySs.extra(st?.bodyExtra?.get(b.id), b), b))
            }
            // L5: "skySketch" at the top level (the web build keeps unknown fields and opens the bodies as meshes)
            val rest = org.json.JSONObject(st?.rest ?: "{}").apply { if (skyState != null) put("skySketch", org.json.JSONObject(skyState)) else remove("skySketch"); st?.views?.takeIf { it.isNotEmpty() }?.let { put(Underlay.KEY, Underlay.write(it)) } }.toString()
            return SsDoc.Doc(counters[0], counters[1], sketch, plane, kept, docBodies, rest)
        }

        fun release() { for (b in bodies) SsNative.free(b.mesh) }
    }

    /** web ssSave, after the picker: the document written on a worker, gzipped (owner's M7 answers 1-10). */
    private fun saveTo(uri: Uri) {
        if (!fileReady()) return
        val cap = Capture()
        displayName(uri)?.let { ssFileName = SsDoc.base(it) + SsDoc.EXT }  // web: the name the file was saved under
        val name = ssFileName
        fileBusy = true
        toast("Saving $name…")
        Thread {
            val result = try {
                val data = SsDoc.encode(name, cap.savedAt, cap.doc())
                // "wt" replaces an existing file's bytes; a provider without it gets the plain mode
                val out = try { contentResolver.openOutputStream(uri, "wt") } catch (e: Exception) { contentResolver.openOutputStream(uri) }
                (out ?: error("The file could not be opened")).use { it.write(data) }
                val kb = if (data.size < 1_000_000) "${max(1, (data.size / 1024.0).roundToInt())} KB"
                         else String.format(Locale.US, "%.1f MB", data.size / 1048576.0)
                "Saved $name · $kb"
            } catch (e: Throwable) {
                "Save failed: ${e.message ?: e}"
            } finally {
                cap.release()
            }
            runOnUiThread { fileBusy = false; toast(result); autosaveCheck() }
        }.start()
    }

    /** Step 7.3 (web save): the model to the app's own storage when it is due ([Autosave.due]), on a worker; a failed
     *  write is ignored. Called after every redraw and so after every change. */
    private fun autosaveCheck() {
        // leaving the Editor empties the model (onDestroy): that must never be saved over the last copy
        if (isFinishing || isDestroyed) return
        val s = mover.session
        val busy = restoring || autosaveBusy || fileBusy || extruder.busy || extruder.session != null || moveBusy ||
            faceWorking || s?.drag == true
        if (!Autosave.due(autosaveForce, busy, extruder.bodies, docState, savedBodies, savedDoc)) return
        autosaveForce = false
        savedBodies = extruder.bodies.toList()
        savedDoc = docState
        val cap = Capture()
        autosaveBusy = true
        Thread {
            try { autosave.write(SsDoc.encode(SsDoc.base(ssFileName), cap.savedAt, cap.doc())) } catch (e: Throwable) { /* ignored, as the web build */ }
            finally { cap.release() }
            runOnUiThread { autosaveBusy = false; autosaveCheck() }  // a change that came meanwhile
        }.start()
    }

    /** Step 7.3 (web load, once at start): the stored copy read on a worker and put in place without an undo step (the
     *  history starts empty, decision E2); "Restored 2 bodies from your last session". A copy that cannot be read is
     *  ignored. If the user already started a model meanwhile, theirs stays. */
    private fun restoreAutosave() {
        Thread {
            var made: List<Extruder.Body> = emptyList()
            val f = try { autosave.read()?.also { made = bodiesOf(it.doc).first } } catch (e: Throwable) { null }
            runOnUiThread {
                restoring = false
                val empty = extruder.bodies.isEmpty() && tools.segments().isEmpty() && kept.isEmpty() && extruder.session == null
                if (f == null || !empty || extruder.busy) {
                    for (b in made) SsNative.free(b.mesh)
                    savedBodies = if (f == null) extruder.bodies.toList() else emptyList()
                    savedDoc = docState
                } else {
                    putModel(f.doc, made)
                    savedBodies = extruder.bodies.toList()
                    savedDoc = docState
                    Autosave.restoredText(made.size, f.doc.webOnly[0])?.let { toast(it) }
                }
                redraw()
            }
        }.start()
    }

    /** web clearAll (⋮ Clear all, owner's M7 answer 8d): the bodies and the sketch go in one step "Clear all" (the kept
     *  sketches stay, as in the web build; a plane on a face of a body that is gone is dropped, web commit). */
    private fun clearModel() {
        if (!fileReady()) return
        val skySketch = if (skyMade) sky.sketch?.sketch else null
        if (extruder.bodies.isEmpty() && tools.segments().isEmpty() && tools.lineStart == null && skySketch?.snapshot() == null && views.isEmpty()) return
        step("Clear all")
        if (views.isNotEmpty()) views = emptyList()
        skySketch?.restoreSnapshot(null)  // owner 2026-12-01 bug 2: in Sky too: the sketch, its sections, its rail go in the same step
        dropSessionItems()  // M9 (emulator m9 final): editable steps, profiles, paths and imprints belong to the model
        extruder.setBodies(emptyList())
        tools.clearAll()
        val p = plane
        if (p != null && p.onFace) { plane = null; tools.setFace(null, doubleArrayOf(0.0, 0.0)) }
        else if (p != null) tools.setFace(p.loops, p.originUv())
        clearSelection()
        offset = null
        press = null
        toast("Cleared — Undo brings it back")
        redraw()
    }

    /** The name the picker gave the file, or null. */
    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) { null }

    /** web exportModel: nothing there, "Nothing to export yet"; else Android's save picker for solidsketch-model.zip. */
    private fun exportStart() {
        if (!fileReady()) return
        if (extruder.bodies.isEmpty()) { toast("Nothing to export yet"); return }
        exportPicker.launch(EXPORT_NAME)
    }

    /** web exportModel: one zip, files stored, with model.stl (binary) and model.obj of every body, hidden ones too
     *  (owner's M7 answer 9), made and written on a worker; "Saved solidsketch-model.zip (STL + OBJ inside)". */
    private fun exportTo(uri: Uri) {
        if (!fileReady()) return
        val bodies = extruder.bodies.toList().onEach { SsNative.retain(it.mesh) }  // the worker's own hold
        val name = displayName(uri) ?: EXPORT_NAME
        fileBusy = true
        toast("Exporting $name…")
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val result = try {
                val meshes = LongArray(bodies.size) { bodies[it].mesh }
                val stl = SsFile.stl(meshes) ?: error("The STL could not be made")
                val obj = SsFile.obj(meshes) ?: error("The OBJ could not be made")
                val zip = ZipStore.zip(listOf("model.stl" to stl, "model.obj" to obj))
                val out = try { contentResolver.openOutputStream(uri, "wt") } catch (e: Exception) { contentResolver.openOutputStream(uri) }
                (out ?: error("The file could not be opened")).use { it.write(zip) }
                "Saved $name (STL + OBJ inside)"
            } catch (e: OutOfMemoryError) {
                "Export failed: the model is too big for this phone's memory"
            } catch (e: Throwable) {
                "Export failed: ${e.message ?: e}"
            } finally {
                for (b in bodies) SsNative.free(b.mesh)
            }
            timeLog("Export STL + OBJ", t0)  // M9-C
            runOnUiThread { fileBusy = false; toast(result) }
        }.start()
    }

    /** Step 8.5: the visible bodies (hidden ones are not exported: owner's decision); none: "Nothing to export yet". */
    private fun exportStepStart() {
        if (!fileReady()) return
        if (extruder.bodies.none { !it.hidden }) { toast("Nothing to export yet"); return }
        if (!SsOcct.available()) { toast("STEP export needs the exact engine (OpenCASCADE), which this build does not have"); return }
        val vis = extruder.bodies.filter { !it.hidden }
        val tris = vis.sumOf { SsNative.triangleCount(it.mesh) }
        if (StepRules.warns(tris)) { stepWarn = intArrayOf(tris, vis.size); return }  // M8 gap 3: Export or Cancel first
        stepPicker.launch(STEP_NAME)
    }

    /** M8 gap 3: before a heavy STEP export, the triangle count and the largest file size; Export goes on, Cancel stops. */
    @Composable
    private fun StepWarnDialog() {
        val w = stepWarn ?: return
        AlertDialog(onDismissRequest = { stepWarn = null },
            title = { Text("Large STEP export") },
            text = { Text(StepRules.warnText(w[0], w[1]), fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { stepWarn = null; stepPicker.launch(STEP_NAME) }, Modifier.heightIn(min = 48.dp)) { Text("Export") } },
            dismissButton = { TextButton(onClick = { stepWarn = null }, Modifier.heightIn(min = 48.dp)) { Text("Cancel") } })
    }

    /** Step 8.5: one solid per visible body, AP214, millimetres, made on a worker body by body ("Exporting STEP · body 2 of 5…"),
     *  written to a temporary file and copied where the picker said. True surfaces where the body has them (planes, cylinders,
     *  spheres, cones, tori: the 8.1 recovery); every other face faceted (its triangles), and the toast says so. */
    private fun exportStepTo(uri: Uri) {
        exportStepRun(displayName(uri) ?: STEP_NAME) {
            try { contentResolver.openOutputStream(uri, "wt") } catch (e: Exception) { contentResolver.openOutputStream(uri) }
        }
    }

    /** The STEP export proper: [open] gives where the file goes (the picker's Uri, or a file for the emulator check). */
    private fun exportStepRun(name: String, open: () -> java.io.OutputStream?) {
        if (!fileReady()) return
        val bodies = extruder.bodies.filter { !it.hidden }.onEach { SsNative.retain(it.mesh) }  // the worker's own hold
        if (bodies.isEmpty()) { toast("Nothing to export yet"); return }
        fileBusy = true
        val tok = jobStart("Exporting STEP · body 1 of ${bodies.size}…")
        val t0 = SystemClock.uptimeMillis()
        Thread {
            val tmp = java.io.File(cacheDir, "export-${System.nanoTime()}.step")
            val h = SsOcct.stepNew()
            var faceted = 0
            var tris = 0
            val result = try {
                if (h == 0L) error(SsOcct.lastError().ifEmpty { "The STEP writer could not start" })
                SsOcct.stepSetCancel(h, tok)
                for ((i, b) in bodies.withIndex()) {
                    if (jobCancelled) throw CancelledJob()
                    runOnUiThread { if (!jobCancelled) busyText = "Exporting STEP · body ${i + 1} of ${bodies.size}…" }
                    val r = SsOcct.stepAdd(h, b.mesh)
                    if (jobCancelled) throw CancelledJob()
                    if (r[0] == 0.0) error("${b.name}: ${SsOcct.lastError()}")
                    if (r[4] > 0) { faceted++; tris += r[4].toInt() }  // triangles written (filling surfaces are true surfaces)
                }
                runOnUiThread { if (!jobCancelled) busyText = "Writing $name…" }
                if (!SsOcct.stepWrite(h, tmp.path)) error(SsOcct.lastError())
                if (jobCancelled) throw CancelledJob()  // the file is not written where the picker said
                (open() ?: error("The file could not be opened")).use { o -> tmp.inputStream().use { it.copyTo(o) } }
                "Saved $name (STEP)" + StepRules.facetNote(faceted, bodies.size, tris)
            } catch (e: CancelledJob) {
                "Cancelled"
            } catch (e: OutOfMemoryError) {
                "Export failed: the model is too big for this phone's memory"
            } catch (e: Throwable) {
                "Export failed: ${e.message ?: e}"
            } finally {
                if (h != 0L) SsOcct.stepFree(h)
                tmp.delete()
                for (b in bodies) SsNative.free(b.mesh)
            }
            timeLog("STEP export ${bodies.size} bodies${if (result == "Cancelled") " (cancelled)" else ""}", t0)
            runOnUiThread { fileBusy = false; jobEnd(tok); toast(result) }
        }.start()
    }

    /** web #xt-busy's panel (panel colour, radius 14, padding 14 x 18, gap 12, 14 px, shadow 0 8 30 .25, a 22 px accent
     *  spinner), as a pill under the top bar that does not block the view (the export runs on a worker). */
    @Composable
    private fun BusyPill() {
        val t = busyText ?: return
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
            Row(Modifier.padding(top = 104.dp).ssShadow(14.dp, 8.dp, 30.dp, 0x40000000).background(Ss.panel, RoundedCornerShape(14.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = Ss.accent, strokeWidth = 3.dp, trackColor = Ss.chip)
                Text(t, fontSize = 14.sp, color = Ss.fg)
                if (jobToken != 0L && !jobCancelled) SsChip("Cancel", false, { jobCancel() }, Modifier.heightIn(min = 48.dp))  // M8 gap 4
            }
        }
    }

    /** web m-ss-open: Android's open picker (any file: .ss has no registered type). */
    private fun openStart() {
        if (!fileReady()) return
        openPicker.launch(arrayOf("*/*"))
    }

    /** web ssOpenData: read and unpacked on a worker, the bodies rebuilt there (web C.deserialize + clean); then the
     *  whole model replaced in one step "Open <file>". Errors: "Could not open <file>: …". */
    private fun openFrom(uri: Uri) {
        if (!fileReady()) return
        val name = displayName(uri) ?: "model.ss"
        fileBusy = true
        toast("Opening $name…")
        val t0 = SystemClock.uptimeMillis()
        Thread {
            var made: List<Extruder.Body> = emptyList()
            val result: Any = try {
                val bytes = (contentResolver.openInputStream(uri) ?: error("The file could not be read")).use { it.readBytes() }
                val doc = SsDoc.decode(bytes).doc
                val (list, skipped) = bodiesOf(doc)
                made = list
                Triple(doc, list, skipped)
            } catch (e: SsDoc.Error) {
                e.message ?: SsDoc.NOT_SS
            } catch (e: OutOfMemoryError) {
                "The file is too big for this phone's memory"
            } catch (e: Throwable) {
                e.message ?: e.toString()
            }
            timeLog("Open $name", t0)  // M9-C
            runOnUiThread {
                fileBusy = false
                @Suppress("UNCHECKED_CAST")
                if (result is Triple<*, *, *>) applyOpened(name, result.first as SsDoc.Doc, result.second as List<Extruder.Body>, result.third as Int)
                else {
                    for (b in made) SsNative.free(b.mesh)
                    toast("Could not open $name: $result")
                }
            }
        }.start()
    }

    /** A document's bodies made on a worker (web C.deserialize + clean), and how many could not be rebuilt. */
    private fun bodiesOf(doc: SsDoc.Doc): Pair<List<Extruder.Body>, Int> {
        var skipped = 0
        val list = ArrayList<Extruder.Body>()
        for (b in doc.bodies) {
            val mesh = if (b.vp.isNotEmpty() && b.tv.isNotEmpty()) SsFile.body(b.vp, b.tv) else 0L
            if (mesh == 0L) { skipped++; continue }  // a body this app cannot rebuild (web: skipped and counted)
            val body = Clay.read(b.extra, com.solidsketchapp.app.sky.SkySs.read(b.extra, b.id, b.name, b.color, mesh))  // M10 K2: a Sky body from its "sky" field
            list.add(if (b.hidden) body.withHidden(true) else body)
        }
        return list to skipped
    }

    /** web applyDoc: the model becomes [doc]'s (its [bodies] already made; the Extruder takes them over), the selection
     *  cleared. Open puts it in an undo step first; the start's restore does not. */
    private fun putModel(doc: SsDoc.Doc, bodies: List<Extruder.Body>) {
        extruder.setBodies(bodies, carry = false)  // M10 K2: an opened file as it is
        for (b in bodies) SsNative.free(b.mesh)  // the Extruder holds them now
        extruder.setCounters(doc.nextId, doc.colorIdx)
        val h = sketchFrom(doc.sketch, doc.plane)
        tools.clearAll()
        tools.restore(h, null)
        SsSketch.free(h)
        plane = doc.plane
        kept = doc.kept.map { k ->
            val made = keptFrom(k.plane, sketchFrom(k.sketch, k.plane))
            KeptSketch(made.plane, made.sketch, made.world, k.hidden, k.extra)
        }
        val extras = HashMap<Int, String>()
        for (b in doc.bodies) b.extra?.let { extras[b.id] = it }
        val restJson = org.json.JSONObject(doc.rest)
        docState = DocState(doc.rest.takeIf { !restJson.has(Underlay.KEY) } ?: org.json.JSONObject(doc.rest).apply { remove(Underlay.KEY) }.toString(),
            extras, Underlay.read(restJson.optJSONArray(Underlay.KEY)))
        vw = 0
        vwOpen = false
        // L5: the Sky sketch saved with the file comes back editable over its bodies
        val skySk = runCatching { org.json.JSONObject(doc.rest).optJSONObject("skySketch") }.getOrNull()
        if (skySk != null) sky.sketch?.adopt(skySk.toString()) else if (skyMade) sky.sketch?.adopt(null)
        clearSelection()
        offset = null
        press = null
    }

    /** web ssOpenData's step: everything replaced by the file's model (bodies, the sketch and its plane, the kept
     *  sketches, what this app keeps for the web build), the selection cleared, the view fitted to the bodies. */
    private fun applyOpened(name: String, doc: SsDoc.Doc, bodies: List<Extruder.Body>, skipped: Int) {
        if (!fileReady()) { for (b in bodies) SsNative.free(b.mesh); return }
        step("Open $name")
        dropSessionItems()
        putModel(doc, bodies)
        ssFileName = SsDoc.base(name) + SsDoc.EXT
        if (bodies.isNotEmpty()) {  // web fitAll
            val bb = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
            for (b in bodies) for (k in 0..2) { bb[k] = min(bb[k], b.bounds[k]); bb[3 + k] = max(bb[3 + k], b.bounds[3 + k]) }
            zoomToBox(bb)
        }
        val n = bodies.size
        val w = doc.webOnly
        val kept4web = listOfNotNull(
            if (w[0] > 0) "${w[0]} profile${if (w[0] == 1) "" else "s"}" else null,
            if (w[1] > 0) "${w[1]} path${if (w[1] == 1) "" else "s"}" else null).joinToString(" and ")
        toast("Opened $ssFileName · $n bod${if (n == 1) "y" else "ies"}" + (if (skipped > 0) " ($skipped could not be rebuilt)" else "") +
            (if (kept4web.isNotEmpty()) " · $kept4web kept for the web build (not shown here)" else ""))
        redraw()
    }

    /** The round 2D button (web: 52 px, right, above the panel, while a plane is set): look straight at the plane. */
    @Composable
    private fun TwoD(modifier: Modifier) {
        SsCam2D(modifier.padding(end = 12.dp, bottom = 12.dp)) {
            val s = extruder.session
            if (s != null && !s.dragging) finishExtrude()
            viewPlane()
            plane?.let { toast("2D view · ${it.name}") }
        }
    }

    // ---- web History sheet (#hist-sheet): every step, tap one to go back (or forward) to right after it ----
    private var histOpen by mutableStateOf(false)
    private var lineTypeOpen by mutableStateOf(false)  // M9 item 3: the web's Line Type ▾ row

    /** web gotoStep: undoes or redoes as many steps as needed. */
    private fun historyGoto(k: Int) {
        if (extruder.busy || moveBusy || faceWorking) { toast("Still working · wait a moment"); return }
        endMove()
        if (extruder.session != null) extruder.end()
        closeBend()
        closeScene()
        while (history.doneCount > k && history.undo() != null) {}
        while (history.doneCount < k && history.redo() != null) {}
        autosaveForce = true
        redraw()
    }

    @Composable
    private fun HistorySheet() {
        version
        val steps = history.steps()
        val cur = history.doneCount
        // web: left 8, right 8, top 64, bottom 150; panel colour over white, 1 px #2c3240 border, radius 16, shadow 0 8 30 rgba(0,0,0,.45)
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 8.dp, end = 8.dp, top = 64.dp, bottom = 150.dp)) {
            Column(Modifier.fillMaxSize().ssShadow(16.dp, 8.dp, 30.dp, 0x73000000).background(Color.White, Ss.rPanel).background(Ss.panel, Ss.rPanel)
                .border(1.dp, Color(0xFF2C3240), Ss.rPanel)) {
                Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("History", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ss.fg, style = SsText.base)
                    Text("${steps.size} step${if (steps.size == 1) "" else "s"}", fontSize = 13.sp, color = Ss.fg.copy(alpha = 0.6f), style = SsText.base,
                        modifier = Modifier.weight(1f))
                    SsTextButton("×", true, { histOpen = false })
                }
                Text("Tap a step to go back (or forward) to right after it. Greyed steps were undone: a new command replaces them.",
                    fontSize = 12.sp, color = Ss.fg.copy(alpha = 0.6f), style = SsText.base, modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp))
                if (feats.isNotEmpty()) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {  // M9 item 19 (web feat-box)
                    Text("Edit a step (the model rebuilds)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ss.fg, style = SsText.base,
                        modifier = Modifier.padding(vertical = 4.dp))
                    feats.forEachIndexed { i, f ->
                        val ok = featEditable(i)
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).background(Ss.accent.copy(alpha = 0.08f))
                            .clickable { openFeat(i) }.padding(horizontal = 10.dp).alpha(if (ok) 1f else 0.45f),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("✎ ${f.name}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ss.fg, style = SsText.base)
                            Text(featSummary(f), fontSize = 14.sp, color = Ss.fg, style = SsText.base)
                        }
                        Box(Modifier.size(4.dp))
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 10.dp)) {
                    @Composable fun row(n: String, label: String, k: Int) {
                        val current = k == cur
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (current) Ss.accent else Color.Transparent)
                            .clickable { historyGoto(k) }.padding(10.dp).alpha(if (!current && k > cur) 0.38f else 1f),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(n, fontSize = 15.sp, color = if (current) Color.White.copy(alpha = 0.85f) else Ss.fg.copy(alpha = 0.5f), textAlign = TextAlign.End,
                                style = SsText.base, modifier = Modifier.widthIn(min = 28.dp))
                            Text(label, fontSize = 15.sp, color = if (current) Color.White else Ss.fg, style = SsText.base)
                        }
                    }
                    row("·", "Start", 0)
                    steps.forEachIndexed { i, l -> row("${i + 1}", l, i + 1) }
                }
            }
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
                Text(text, style = SsText.mono, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp,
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
        MoveLabel()
        MirLabel()
        BendTags()
        FilLabels()
        StLabels()
        GizmoButtons()
        TrLabel()
        val p = plane ?: return
        val wpp = SsView.worldPerPx(cam, null)
        for (dim in tools.dimensions()) DimLabel(p, wpp, dim)
        AngleLabel(p, wpp)
        PgLabels(p, wpp)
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
                Text("${SketchTools.fmtNum(abs(a))}°", style = SsText.mono, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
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
                Text(SketchTools.fmtDim(abs(s.value)), style = SsText.mono, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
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
                Text(k.title, style = SsText.mono, fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 0.66.sp,
                    color = Color(0xFF5B6270), modifier = Modifier.padding(start = 10.dp, top = 8.dp, end = 10.dp))
                Text(k.shown, style = SsText.mono, fontFamily = FontFamily.Monospace, fontSize = 22.sp, color = Color(0xFF1A1D24),
                    maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp).padding(bottom = 6.dp).heightIn(min = 30.dp))
                @Composable
                fun Key(label: String, modifier: Modifier, bg: Color = Color.Transparent, fg: Color = Color(0xFF1A1D24),
                        size: Int = 16, onClick: () -> Unit = { k.key(label) }) {
                    Box(modifier.background(bg).border(0.5.dp, line).clickable(onClick = onClick),
                        contentAlignment = Alignment.Center) {
                        Text(label, style = SsText.mono, fontFamily = FontFamily.Monospace, fontSize = size.sp, color = fg)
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

    /** The Move/Rotate value label (web: #move-label, 26 px right of its anchor): the distance or angle; after a drag tap
     *  it (48 dp) for the DISTANCE / ROTATION keypad, which redoes the move for the typed value. */
    @Composable
    private fun MoveLabel() {
        version
        val s = mover.session ?: return
        val mt = moveTarget() ?: return
        val (anchor, text) = mover.label(mover.live(mt)) ?: return
        val sp = SsView.project(cam, anchor) ?: return
        val editable = !s.drag && s.mode != Mover.PLANE && !moveBusy
        At(sp[0] + 26 + 30, sp[1] - 6, 0f, 0.5f) {
            Box(Modifier.then(if (editable) Modifier.clickable {
                    val rot = s.mode == Mover.ROT
                    val v0 = s.value
                    // owner, 6.5: the keypad shows the value with its sign ("-34°"), ± changes it, the typed value is used as is
                    keypad = Keypad(if (rot) "ROTATION" else "DISTANCE", v0, doubleArrayOf(sp[0] + 86, sp[1]),
                                    unit = if (rot) "°" else " mm") { t ->
                        val v = t.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
                        when {
                            v == null -> if (rot) "Type an angle in degrees, for example 90" else "Type a distance in mm, for example 20"
                            mover.session !== s || moveBusy -> null
                            else -> { s.value = v; s.raw = v; applyMove(s); null }
                        }
                    }
                } else Modifier).heightIn(min = if (editable) 48.dp else 0.dp), contentAlignment = Alignment.Center) {
                Text(text, style = SsText.mono, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp,
                    color = Color(0xFF1A1D24), textDecoration = if (editable) TextDecoration.Underline else null,
                    modifier = Modifier.background(Color(0xEBFFFFFF), RoundedCornerShape(6.dp))
                        .border(1.dp, if (editable) Color(0xFF2F6FED) else Color(0x14000000), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp))
            }
        }
    }

    /** The mirror plane's offset next to its arrow tip (owner, 6.5b): "+12.5 mm"; tap it (48 dp) for the DISTANCE
     *  keypad (± for the other side). */
    @Composable
    private fun MirLabel() {
        version
        val m = mir ?: return
        if (!m.movable) return
        val pl = m.plane ?: return
        val f = mirFrame(m.body, pl)
        val wpp = SsView.worldPerPx(cam, f.q)
        val sp = SsView.project(cam, DoubleArray(3) { f.q[it] + f.n[it] * (Mover.L + 18) * wpp }) ?: return
        At(sp[0] + 26 + 30, sp[1] - 6, 0f, 0.5f) {
            Box(Modifier.clickable {
                    keypad = Keypad("DISTANCE", m.offset, doubleArrayOf(sp[0] + 86, sp[1])) { t ->
                        val v = t.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
                        when {
                            v == null -> "Type a distance in mm, for example 20"
                            mir !== m -> null
                            else -> { m.offset = v; redraw(); null }
                        }
                    }
                }.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Text(signedMm(m.offset), style = SsText.mono, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp,
                    color = Color(0xFF1A1D24), textDecoration = TextDecoration.Underline,
                    modifier = Modifier.background(Color(0xEBFFFFFF), RoundedCornerShape(6.dp))
                        .border(1.dp, Color(0xFF0891B2), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp))
            }
        }
    }

    /** The gizmo's own buttons under its centre (web: xtGizmoUi, XG_OFF 54 px): the relocate dot (drag it to move the
     *  gizmo; turns then go about it) and Copy ⧉, each a 48 dp touch target. */
    @Composable
    private fun GizmoButtons() {
        version
        if (tools.tool != SketchTools.MOVE || sketching) return
        val base = moveTarget() ?: return
        if (base.kind != Mover.BODY && base.kind != Mover.FACE) return  // web xtGizmoUi: bodies and faces only
        val t = mover.live(base)
        val p = SsView.project(cam, t.center) ?: return
        val y = min(cam[SsView.HEIGHT] - 200, p[1] + XG_OFF)
        val density = resources.displayMetrics.density.toDouble()
        // the touch area stays put while the dot is dragged (it would move away under the finger), the dot follows
        val box = relocBox ?: doubleArrayOf(p[0] - 24, y - 24)
        Box(Modifier.offset(box[0].dp, box[1].dp).size(48.dp).pointerInput(Unit) {
            // owner 6.6c: a tap on the dot (no drag) is a tap on what lies under it (the hole wall it covers)
            detectTapGestures { o ->
                val at = relocBox ?: return@detectTapGestures run {
                    val tb = moveTarget() ?: return@run
                    val pp = SsView.project(cam, mover.live(tb).center) ?: return@run
                    moveTap(pp[0] - 24 + o.x / density, min(cam[SsView.HEIGHT] - 200, pp[1] + XG_OFF) - 24 + o.y / density)
                }
                moveTap(at[0] + o.x / density, at[1] + o.y / density)
            }
        }.pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { o ->
                    val sb = selBody
                    if (sb == null || moveBusy || faceWorking) return@detectDragGestures
                    endMove()
                    val tb = moveTarget() ?: return@detectDragGestures
                    val pp = SsView.project(cam, mover.live(tb).center) ?: return@detectDragGestures
                    val at = doubleArrayOf(pp[0] - 24, min(cam[SsView.HEIGHT] - 200, pp[1] + XG_OFF) - 24)
                    relocBox = at
                    val f = doubleArrayOf(at[0] + o.x / density, at[1] + o.y / density)
                    relocFinger = f
                    // web: a face's own centre is a snap point too
                    val snaps = if (tb.kind == Mover.FACE) sb.snapPoints + listOf(SsFaces.faceInfo(sb.mesh, tb.face)?.copyOfRange(1, 4)
                        ?: tb.center) else sb.snapPoints
                    mover.beginRelocate(tb, f[0], f[1] - XG_OFF, snaps, sb.circleCentres)
                    redraw()
                },
                onDrag = { change, amount ->
                    change.consume()
                    val f = relocFinger ?: return@detectDragGestures
                    f[0] += amount.x / density
                    f[1] += amount.y / density
                    mover.moveRelocate(f[0], f[1] - XG_OFF)
                    redraw()
                },
                onDragEnd = {
                    relocBox = null
                    if (relocFinger != null) {
                        relocFinger = null
                        toast(if (mover.endRelocate()) "Gizmo moved · it snapped onto the point — rotations now turn about it"
                              else "Gizmo moved · rotations now turn about it")
                        redraw()
                    }
                },
                onDragCancel = { relocBox = null; relocFinger = null; mover.endRelocate(); redraw() })
        })
        Box(Modifier.offset((p[0] - 6).dp, (y - 6).dp).size(12.dp).shadow(2.dp, CircleShape)
            .background(if (mover.relocating) Color(0xFFF29A2E) else Color.White, CircleShape)
            .border(2.5.dp, Color(0xFF2B3140), CircleShape))
        if (!mover.relocating && base.kind == Mover.BODY) Box(Modifier.offset((p[0] + 40 - 24).dp, (y - 24).dp).size(48.dp).clickable {
            if (moveBusy) return@clickable
            if (mover.session?.drag != true) endMove()
            mover.copy = !mover.copy
            toast(if (mover.copy) "Copy ON" else "Copy OFF")
            redraw()
        }, contentAlignment = Alignment.Center) {
            val on = mover.copy
            Box(Modifier.size(30.dp).shadow(2.dp, CircleShape).background(if (on) Color(0xFF2F6FED) else Color.White, CircleShape)
                .border(1.5.dp, if (on) Color(0xFF2F6FED) else Color(0xFF8A93A3), CircleShape), contentAlignment = Alignment.Center) {
                Text("⧉", fontSize = 15.sp, color = if (on) Color.White else Color(0xFF1A1D24))
            }
        }
    }

    /** The Move/Rotate panel (web: the move tool's panel): the body, Copy, Delete, Zoom to; the typed move (axis, value,
     *  Move mm, Rotate °); the hint. Translate comes in step 6.4, the face of a body in 6.6. */
    @Composable
    private fun MoveRows() {
        version
        val b = selBody
        val note = Color(0xFF5B6270)
        val mk = if (b == null) moveTarget()?.kind else null
        if (mk == Mover.CIRCLE) {  // web: the move panel's notes for a circle and a sketch (step 6.5)
            Text("Moving the circle · drag the centre or an arrow to slide it across its sketch plane — its centre snaps to circle and face centres (orange dot); the blue arrow lifts it, a ring turns or tilts it (it gets a plane of its own) · tap empty space to finish",
                color = note, fontSize = 13.sp)
            return
        }
        if (mk == Mover.SKETCH) {
            Text("Moving the sketch · drag an arrow to slide it along its plane or lift it, drag a ring to turn or tilt it (tap the value to type it) · tap empty space to finish",
                color = note, fontSize = 13.sp)
            return
        }
        if (b == null) {
            Text("Tap a body to move or rotate it.", color = note, fontSize = 13.sp)
            Text("Move/Rotate · tap a body to select it · drag empty space to orbit", color = note, fontSize = 13.sp)
            return
        }
        val ft = moveTarget()?.takeIf { it.kind == Mover.FACE }  // step 6.6: one face of the body (web: S.moveSurf)
        SsFoldHandle(panelHint())
        PRow(PR.FIRST) { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            // owner 6.6c: what will move, clear and bold
            val hole = ft != null && SsFaces.faceCylinder(b.mesh, ft.face)?.get(7) == 1.0
            Text(when {
                ft == null -> "Moving: whole body ${b.name}"
                hole -> "Moving: hole of ${b.name}"
                else -> "Moving: face of ${b.name}"
            }, color = if (ft != null) Color(0xFFC25E00) else Color(0xFF1A1D24), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            if (ft != null) ToolButton("Whole body", false) {
                if (moveBusy || faceWorking) return@ToolButton
                endMove()
                moveSurf = null
                redraw()
            } else ToolButton("Copy", mover.copy) {
                if (moveBusy) return@ToolButton
                endMove()
                mover.copy = !mover.copy
                toast(if (mover.copy) "Copy on: the original stays, a copy moves" else "Copy off")
                redraw()
            }
            if (ft == null) {
                ToolButton("Translate", false) { startTranslate(b) }
                ToolButton("Delete", false) { deleteSelected() }
            }
            ToolButton("Zoom to", false) { zoomTo(b) }
        } }
        PRow { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Type a value · axis:", color = note, fontSize = 13.sp)
            val names = if (ft != null) listOf("Along", "Across", "Normal") else listOf("X", "Y", "Z")
            for ((k, name) in names.withIndex()) ToolButton(name, moveAxis == k) { moveAxis = k; redraw() }
        } }
        PRow(PR.ACT) { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.onGloballyPositioned { typedAt = anchorOf(it) }) {
                ToolButton("Value ${keyNum(moveTyped)}", false) {
                    keypad = Keypad("VALUE", moveTyped, typedAt, unit = "") { t ->
                        val v = t.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
                        if (v == null) "Type a number, for example 20 or -90" else { moveTyped = v; redraw(); null }
                    }
                }
            }
            ToolButton("Move mm", true) { if (!moveBusy && !faceWorking) typedMove(Mover.AXIS) }
            ToolButton("Rotate °", false) { if (!moveBusy && !faceWorking) typedMove(Mover.ROT) }
        } }
        PRow { Text("Drag an arrow to move, an arc to rotate, the centre to slide in the plane. Values snap to 0.1 and 1° (15° " +
            "steps nearby); tap the value after a drag to type it exactly.", color = note, fontSize = 12.sp) }
    }

    /** The status line under the top bar (web: #xt-status): what is selected and how big it is. */
    @Composable
    private fun StatusLine() {
        version
        val text = status ?: return
        Text(text, color = Ss.fg, style = SsText.mono.copy(fontSize = 12.sp),
            maxLines = 1, modifier = Modifier.padding(top = 6.dp).shadow(2.dp, Ss.rPill)
                .background(Ss.panel, Ss.rPill).border(1.dp, Ss.border, Ss.rPill)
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
                .background(Ss.toast, Ss.rMenu).padding(horizontal = 16.dp, vertical = 10.dp))
    }

    @Composable
    private fun Panel() {
        version
        SsPanel(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 8.dp), PaddingValues(0.dp)) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val p = plane
                val o = offset
                val f = face
                val tt = tr
                val mm = mir
                val bd = bend
                val fl = fil
                val shs = sh
                if (vwOpen) ViewRows()
                else if (scene != null) SceneRows(scene!!)
                else if (clay != null) ClayRows(clay!!)
                else if (fl != null) FilRows(fl)
                else if (shs != null) ShRows(shs)
                else if (bd != null) BendRows(bd)
                else if (lat != null) LatRows(lat!!)
                else if (mm != null) MirRows(mm)
                else if (tt != null) TrRows(tt)
                else if (o != null) OffsetRows(o)
                else if (tools.tool == SketchTools.MOVE) MoveRows()
                else if (pg != null) PgRows(pg!!)
                else if (rv != null) RvRows(rv!!)
                else if (fe != null) FeRows(fe!!)
                else if (oe != null) OeRows(oe!!)
                else if (pj != null) PjRows(pj!!)
                else if (xi != null) ImpRows(xi!!)
                else if (dx != null) DxRows(dx!!)
                else if (imgPanel && refImg != null) ImgRows(refImg!!)
                else if (sc != null) ScRows(sc!!)
                else if (of != null) OfRows(of!!)
                else if (matFor != null) MatRows(matFor!!)
                else if (sw != null) SwRows(sw!!)
                else if (xf != null) XfRows(xf!!)
                else if (selProfs.isNotEmpty() || selPath >= 0) SwPickRows()
                else if (ub != null) UbRows(ub!!)
                else if (f != null && !sketching) {
                    val q = st
                    SsFoldHandle(panelHint())
                    PRow(PR.FIRST) {  // web: the modes row with its note beside the chips (the note wraps)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            SsChip("Stretch body", faceOp == 0, { faceOp = 0; q?.let { stPreview(it, false) }; redraw() })
                            SsChip("Extrude face", faceOp == 1, { faceOp = 1; q?.let { stPreview(it, false) }; redraw() })
                            Text(if (faceOp == 1) "a straight block grows from the face (a push cuts one in); the body keeps its shape"
                                 else "the face moves and the walls bend with it; tilting leans the walls from the base",
                                fontSize = 12.sp, color = Ss.muted, style = SsText.base, modifier = Modifier.weight(1f))
                        }
                    }
                    PRow { FilSlider(if (faceOp == 1) "Extrude distance" else "Push/Pull distance", q?.slider ?: 0.0, -8.0, 8.0, 0.25, "%.2f") { v -> q?.slider = v; redraw() } }
                    PRow {  // the web's action row (its Shell, Offset Face, Scale face, Offset Edge are not in the app); wraps so nothing is cut
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SsChip("Apply", true, { stApply() })
                            SsChip("Move/Rotate face", false, { setTool(SketchTools.MOVE) })
                            SsChip("Shell", false, { selBody?.let { b -> startShell(b, selFace) } })  // web: Shell after Move/Rotate face
                            SsChip("Offset Face", false, { selBody?.let { b -> stDrop(); startOffsetFace(b, selFace) } })  // M9 item 11
                            SsChip("Offset Edge", false, { sketchOnFace(f); startOffsetEdge() })  // M9 item 7: the face's outline
                            SsChip("Scale face", false, { selBody?.let { b -> startScale(b, selFace) } })  // M9 item 12
                            SsChip("Offset plane", false, { startOffset() })
                            SsChip("Sketch", false, { sketchOnFace(f) })
                            SsChip("Mountain", false, { selBody?.let { b -> startScene(SceneTool.MOUNTAIN, b, f) } })  // docs/SCENE-TOOLS.md
                            SsChip("Cancel", false, { stDrop(); selFace = -1; face = null; redraw() })  // web: the body stays selected
                        }
                    }
                    PRow(PR.ACT) { Row { SsChip("Project", false, { startProject() }) } }  // web xtPanel: the last row
                } else if (!sketching && selBody != null && selFace >= 0) {
                    SsFoldHandle(panelHint())
                    PRow(PR.FIRST) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Curved face selected", color = Ss.muted, fontSize = 12.sp, maxLines = 2, style = SsText.base, modifier = Modifier.widthIn(max = 60.dp))
                            SsChip("Move/Rotate face", true, { setTool(SketchTools.MOVE) })
                            SsChip("Whole body", false, { selFace = -1; face = null; redraw() })
                            SsChip("Deselect", false, { clearSelection(); redraw() })
                        }
                    }
                    PRow { Text("Push/pull works on flat faces. Move/Rotate can move or turn this surface, or the whole body.", fontSize = 12.sp, color = Ss.muted, style = SsText.base) }
                    PRow(PR.ACT) { Row { SsChip("Project", false, { startProject() }) } }  // web xtPanel: the last row
                } else if (!sketching && selBody != null) {
                    val b = selBody!!
                    SsFoldHandle(panelHint())
                    PRow(PR.FIRST) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SsChip("Move/Rotate", true, { setTool(SketchTools.MOVE) })
                            SsChip("Union", false, { startUB(UbRules.UNION, b) })
                            SsChip("Subtract", false, { startUB(UbRules.SUBTRACT, b) })
                            SsChip("Intersect", false, { startUB(UbRules.INTERSECT, b) })
                        }
                    }
                    PRow {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SsChip("Mirror", false, { startMirror(b) })
                            SsChip("Duplicate", false, { duplicateSelected() })
                            SsChip("Material", false, { matFor = b; redraw() })  // M9 item 17
                            SsChip("Pattern", false, { startXf(XfRules.PATTERN, b) })  // M9 items 14-16 (web XF)
                            SsChip("Rotate axis", false, { startXf(XfRules.ROTATE, b) })
                            SsChip("Split", false, { startXf(XfRules.SPLIT, b) })
                            SsChip("Scale", false, { startScale(b, -1) })  // M9 item 13
                            SsChip("Bend", false, { startBend(b) })  // owner 6.6h
                            SsChip("Lattice deform", false, { startLattice(b) })  // owner 2026-11-18 (FFD)
                            SsChip("Clay", false, { startClay(b) })  // docs/CLAY.md
                            SsChip("Smooth", false, { startScene(SceneTool.SMOOTH, b) })  // docs/SCENE-TOOLS.md
                            SsChip("Field line", false, { startScene(SceneTool.LINE, b) })
                            SsChip("Groove", false, { startScene(SceneTool.GROOVE, b) })
                            SsChip("Opening", false, { startScene(SceneTool.OPENING, b) })
                            SsChip("Surface lines", false, { startScene(SceneTool.LINES, b) })
                            SsChip("Clean lines", false, { cleanLines(b) })
                            SsChip("Translate", false, { startTranslate(b) })
                            SsChip("Zoom to", false, { zoomTo(b) })
                            SsChip("Delete", false, { deleteSelected() })
                        }
                    }
                    PRow(PR.ACT) { Row { SsChip("Project", false, { startProject() }) } }  // web xtPanel: the last row
                } else if (p == null) {
                    SsFoldHandle(panelHint())
                    PRow(PR.FIRST) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((k, label) in listOf("Top (horizontal)", "Front (elevation)", "Side (elevation)").withIndex())
                                SsChip(label, false, { pickPlane(k) })
                        }
                    }
                    PRow { Text("The grid moves onto it; extrusions go perpendicular to it. Or tap any face of a body to sketch on that face.", color = Ss.muted, fontSize = 12.sp) }
                } else {
                    val extra = extrudeRowsShown()
                    SsFoldHandle(panelHint())
                    PRow(PR.FIRST) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Sketch plane: ${p.name}", color = Ss.muted, fontSize = 12.sp, maxLines = 1, softWrap = false)
                            if (tools.mode == SketchTools.MODE_CURVE && tools.curveFresh() && tools.selectedRegion() >= 0) SsChip("Make profile", true, { makeProfile() })
                            SsChip("View plane", false, { viewPlane() })
                            SsChip("Change plane", false, { changePlane() })
                            SsChip("Offset plane", false, { startOffset() })
                            SsChip(if (refImg != null) "Image ✓" else "Image", refImg != null, { if (refImg != null) { imgPanel = true; redraw() } else playPdf?.let { openRefPdf(it.inputStream()) } ?: imagePicker.launch(arrayOf("image/*", "application/pdf")) })  // M9 item 8
                            SsChip(if (views.isEmpty()) "Views" else "Views ✓", views.isNotEmpty(), { openViews() })
                        }
                    }
                    PRow(if (extra) PR.OTHER else PR.ACT) { ToolRow() }
                    if (sketching && tools.drawing == null && extruder.session == null) PRow {  // web: Polygon · Mirror · Revolve · Line Type
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (tools.mode == SketchTools.MODE_MIRROR) {
                                SsChip("Select mirror line", tools.mirPickAxis, { tools.mirPickAxis = true; redraw() })
                                SsChip("Keep Originals: ${if (tools.mirKeep) "On" else "Off"}", tools.mirKeep, { tools.mirKeep = !tools.mirKeep; redraw() })
                                SsChip("Done", true, { step("Mirror"); toast(tools.mirDone()); redraw() })
                                SsChip("Cancel", false, { tools.endModes(); redraw() })
                            } else if (tools.mode != 0) SsChip("Done", true, { tools.endModes(); redraw() })
                            if (tools.tool == SketchTools.LINE) {  // web: Arc and Trim sit with the Line tool's buttons
                                SsChip("Arc", tools.mode == SketchTools.MODE_ARC, { tools.startArc(); redraw() })
                                SsChip("Curve", tools.mode == SketchTools.MODE_CURVE, { tools.startCurve(); redraw() })
                                SsChip("Trim", tools.mode == SketchTools.MODE_TRIM, { tools.startTrim(); redraw() })
                            }
                            SsChip("⬡ Polygon", false, { startPolygon() })
                            SsChip("Mirror", tools.mode == SketchTools.MODE_MIRROR, { tools.startMirror(); redraw() })  // M9 item 6 (sketch lines)
                            SsChip("Revolve", false, { startRevolve() })
                            SsChip(if (lineTypeOpen) "Line Type ▴" else "Line Type ▾", lineTypeOpen, { lineTypeOpen = !lineTypeOpen })
                        }
                    }
                    if (sketching && lineTypeOpen && tools.drawing == null && extruder.session == null) PRow {  // web LT row (item 3)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SsChip("Automatic", tools.tool == SketchTools.LINE && tools.mode == 0, { lineTypeOpen = false; tools.endModes(); setTool(SketchTools.LINE) })
                            SsChip("Line", false, { lineTypeOpen = false; tools.endModes(); setTool(SketchTools.LINE) })
                            SsChip("Arc", tools.mode == SketchTools.MODE_ARC, { lineTypeOpen = false; setTool(SketchTools.LINE); tools.startArc(); redraw() })
                        }
                    }
                    if (sketching && tools.drawing == null && extruder.session == null) PRow { ConstraintRow() }
                    ExtrudeRows()
                    PRow { Text(extrudeHint() ?: tools.hint(fingerDraws), color = Ss.muted, fontSize = 12.sp) }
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
        version  // o.d is not Compose state: without this the Distance label did not follow the slider
        // web OP panel: the note, the slider "Distance" -50 to 50 in 0.1 steps (tap its value to type it), Sketch and Cancel
        val note = "Offset plane · a new sketch plane parallel to the face or plane — set the distance, then Sketch"
        SsFoldHandle(panelHint())
        PRow { Text(note, color = Ss.muted, fontSize = 12.sp, style = SsText.base) }
        PRow { FilSlider("Distance", o.d, -50.0, 50.0, 0.1, "") { v -> o.d = (v * 10).roundToInt() / 10.0; redraw() } }
        PRow { FilSlider("Tilt °", o.tilt, -90.0, 90.0, 0.5, "") { v -> o.tilt = (v * 10).roundToInt() / 10.0; redraw() } }
        PRow { FilSlider("Turn °", o.turn, -90.0, 90.0, 0.5, "") { v -> o.turn = (v * 10).roundToInt() / 10.0; redraw() } }
        PRow(PR.ACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SsChip("Sketch", true, { sketchOnOffset() })
                SsChip("Cancel", false, { offset = null; redraw() })
            }
        }
    }

    /** web hint(): the line above the panel (and in its handle while it is folded) for what is on now. */
    private fun panelHint(): String {
        if (vwOpen) return vwHint()
        scene?.let { return it.hint() }
        clay?.let { return it.hint() }
        fil?.let { return filHint(it) }
        sh?.let { return "${it.body.name} selected · tap a face to push/pull · drag to move" }  // web: the body stays selected while shelling
        offset?.let { return "Offset plane · a new sketch plane parallel to the face or plane — set the distance, then Sketch" }
        if (tools.tool == SketchTools.MOVE) selBody?.let { return moveHint(it) }
        lat?.takeIf { it.framing }?.let { return if (it.part == null) "Lattice on a part · drag a frame round the part of the body to shape" else "Frame it again from another side to narrow it · or go on with the points" }
        lat?.let { return LatticeRules.hint(it.sel.size, it.lat.count, it.boxSelect, it.whole) }
        pg?.let { return PolygonRules.hint(it.c != null, it.ids.isNotEmpty(), it.n) }
        rv?.let { return RevolveRules.hint(it.axis != null) }
        ub?.let { return it.hint() }
        val b = selBody
        if (!sketching && face != null) return stHint(st)
        if (!sketching && b != null && selFace >= 0) return "Curved face selected · Move/Rotate can move or turn it · tap elsewhere to deselect"
        if (!sketching && b != null) return "${b.name} selected · tap a face to push/pull · drag to move"
        if (plane == null) return "Choose a sketch plane: tap Top, Front or Side at the origin (or the chips below), or tap a body face"
        return extrudeHint() ?: tools.hint(fingerDraws)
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
            PRow(PR.ACT) { Row { SsChip("Cancel", false, { extruder.job?.cancel() }) } }
            return
        }
        if (s == null && regs.isEmpty()) return
        if (s == null) PRow { FilSlider("Extrude height", extruder.height, 0.5, 20.0, 0.5, "%.1f") { extruder.height = it; redraw() } }  // web: 0.5 to 20, step 0.5
        PRow(PR.ACT) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    ToolButton("Revolve", false) { startRevolve() }
                    ToolButton("Offset Edge", false) { startOffsetEdge() }  // M9 item 7
                }
            }
        }
        PRow(PR.ACT) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((m, name) in Extruder.MODE_NAMES.withIndex()) ToolButton(name, extruder.mode == m) {
                    extruder.mode = m
                    if (s != null && abs(s.built) > 1e-9) extruder.apply(tools, s)  // rebuild in the new mode
                    redraw()
                }
            }
        }
    }

    private fun extrudeRowsShown(): Boolean =
        extruder.busy || extruder.session != null || (plane != null && tools.drawing == null && tools.regions().isNotEmpty())

    /** web fit-all: a button at the top, shown only when the model is lost (nothing on screen, or the whole scene a speck under 2 % of it). */
    private fun modelLost(): Boolean {
        val list = extruder.shown
        if (list.isEmpty()) return false
        val w = resources.displayMetrics.widthPixels / resources.displayMetrics.density.toDouble()
        val h = resources.displayMetrics.heightPixels / resources.displayMetrics.density.toDouble()
        var any = false
        var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
        for (b in list) {
            val bb = b.bounds
            val c = SsView.project(cam, DoubleArray(3) { (bb[it] + bb[3 + it]) / 2 })
            if (c != null && c[0] > 0 && c[0] < w && c[1] > 0 && c[1] < h) any = true
            for (k in 0 until 8) SsView.project(cam, doubleArrayOf(bb[if (k and 1 != 0) 3 else 0], bb[if (k and 2 != 0) 4 else 1], bb[if (k and 4 != 0) 5 else 2]))?.let {
                minX = min(minX, it[0]); maxX = max(maxX, it[0]); minY = min(minY, it[1]); maxY = max(maxY, it[1])
            }
        }
        if (!any) return true
        return maxX - minX < 0.02 * w && maxY - minY < 0.02 * h
    }

    private fun fitAll() {
        val list = extruder.shown.map { b -> clay?.takeIf { it.body.id == b.id }?.preview ?: b }
        if (list.isEmpty()) return
        anim?.cancel()
        val lo = DoubleArray(3) { Double.MAX_VALUE }
        val hi = DoubleArray(3) { -Double.MAX_VALUE }
        for (b in list) for (k in 0..2) { lo[k] = min(lo[k], b.bounds[k]); hi[k] = max(hi[k], b.bounds[3 + k]) }
        for (k in 0..2) cam[k] = (lo[k] + hi[k]) / 2
        cam[SsView.DIST] = max(0.01, hypot(hypot(hi[0] - lo[0], hi[1] - lo[1]), hi[2] - lo[2]) * 1.8)
        redraw()
    }

    @Composable
    private fun FitAll() {
        version
        if (!modelLost()) return
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.padding(top = 84.dp).heightIn(min = 48.dp).clickable { fitAll() }, contentAlignment = Alignment.Center) {
                Text("⤢ Fit all", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ss.accent,
                    modifier = Modifier.background(Ss.panel, Ss.rPill).border(1.dp, Ss.border, Ss.rPill).padding(horizontal = 14.dp, vertical = 7.dp))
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
            ToolButton("Symmetry", tools.mode == SketchTools.MODE_SYM) { tools.startSymmetry(); toast("Symmetry · tap the line to copy"); redraw() }  // M9 item 4
            ToolButton("Lock", false) { toast(tools.lockSelected()); redraw() }  // M9 item 5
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
            tools.selLine != 0 -> {
                ToolButton("Make path", false) { makePath() }  // M9 item 9 (web: Make path)
                ToolButton("Delete line", false, del(tools::deleteLine))
            }
            tools.selCircle != 0 -> {
                ToolButton("X, Y, radius", true) { circleEdit = true }
                ToolButton("Delete circle", false, del(tools::deleteCircle))
            }
            tools.hasEditSelection || tools.selectedRegion() >= 0 -> {
                if (tools.selectedRegion() >= 0) ToolButton("Make profile", false) { makeProfile() }  // M9 items 9-10
                ToolButton("Delete shape", false, del(tools::deleteShape))
            }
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

    /** The Items list (web #xt-items: left 10 px, 104 px from the top, up to 300 px wide and 60 % of the height). */
    @Composable
    private fun Items() {
        version
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Surface(Modifier.padding(start = 10.dp, top = 104.dp).widthIn(max = minOf(300.dp, maxWidth * 0.82f))
                .heightIn(max = maxHeight * 0.6f), shape = Ss.rPanel, shadowElevation = 8.dp,
                color = Ss.panel, border = BorderStroke(1.dp, Ss.border)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("◈ All Items", fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        TextButton({ itemsOpen = false }, Modifier.size(48.dp), contentPadding = ButtonDefaults.TextButtonContentPadding) {
                            Text("✕", fontSize = 15.sp)
                        }
                    }
                    val sketches = itemSketches()
                    sketches.forEachIndexed { j, (i, n, c) ->
                        val on = i < 0 || !kept[i].hidden
                        ItemRow("✎", ItemsRules.sketchName(j), ItemsRules.lineCount(n, c),
                            on, false, { itemsToggleSketch(i) }, { itemsTapSketch(i) }, { itemsDeleteSketch(i) })
                    }
                    for (b in extruder.bodies)
                        ItemRow("⬢", b.name, "solid", !b.hidden, selBody?.id == b.id && !b.hidden, { itemsToggleBody(b) },
                            { itemsTapBody(b) }, { itemsDeleteBody(b) })
                    if (sketches.isEmpty() && extruder.bodies.isEmpty())
                        Text("Nothing yet — sketch something or add a body.", fontSize = 13.sp, color = Color(0xFF6B7280),
                            modifier = Modifier.padding(8.dp))
                }
            }
        }
    }

    /** One row of the Items list (web: row): icon, name and detail (faded when hidden), eye, delete; 48 dp targets. */
    @Composable
    private fun ItemRow(icon: String, name: String, sub: String, on: Boolean, sel: Boolean, onEye: () -> Unit,
                        onTap: () -> Unit, onDel: () -> Unit) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .background(if (sel) Color(0x2E38BDF0) else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(onClick = onTap).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(icon, Modifier.width(22.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp).alpha(if (on) 1f else 0.45f)) {
                Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, fontSize = 11.sp, color = Color(0xFF6B7280))
            }
            TextButton(onEye, Modifier.size(48.dp), contentPadding = ButtonDefaults.TextButtonContentPadding) {
                Text(if (on) "👁" else "⊘", fontSize = 16.sp)
            }
            TextButton(onDel, Modifier.size(48.dp), contentPadding = ButtonDefaults.TextButtonContentPadding) {
                Text("🗑", fontSize = 15.sp, color = Color(0xFFD0342C))
            }
        }
    }

    @Composable
    private fun ToolButton(label: String, selected: Boolean, onClick: () -> Unit) = SsChip(label, selected, onClick)

    private companion object {
        const val CARD = 6.0          // plane card size (web: sz)
        const val SLOP = 9.0          // dp a finger moves before the view turns
        const val TAP_SLOP = 16.0     // a touch shorter than TAP_MS that moved less than this is a tap
        const val TAP_MS = 220L
        const val PINCH_MIN = 60.0    // finger distances below this count as this (web: pinch)
        const val MAX_PIXEL_RATIO = 2.0  // web: renderer.setPixelRatio(min(devicePixelRatio, 2))
        const val TOAST_MS = 2500L
        const val REF_PX = 3072       // longest side of a PDF page used as the reference
        const val SNAP_DP = 24.0      // snap distance under the finger (owner decision D4; the web build uses 16 px)
        const val KEPT_LINE = 0x0f2f7a  // web: keptLines
        const val KEPT_POINT = 0x2f6fed // web: keptPts
        const val FACE_SEL = 0xff8a1f   // the selected face's outline (web: the selection colour)
        // step 6.2 (web): the selected face (faceMesh 0x1ea7d8, x-ray 0x5cc8ee at 38 %), the press highlight (HOVER_COL,
        // HOVER_REGION)
        const val FACE_BLUE = 0x1ea7d8
        const val MOVE_FACE = 0xff7a00       // owner 6.6c: the face Move/Rotate moves (strong orange)
        const val MOVE_FACE_XRAY = 0xffa040
        const val SS_UNION = 0
        const val SS_SUBTRACT = 1
        const val SS_INTERSECT = 2
        val UB_NAMES = listOf("Union", "Subtract", "Intersect")
        const val LAT_ORANGE = 0xff9a00  // owner 2026-11-18: the lattice lines and points (3ds Max FFD orange)
        const val LAT_POINT = 0x1a1d24
        const val LAT_PICKED = 0xe5484d
        const val SEC_YELLOW = 0xf5cf4a  // web: the Section View cut faces
        const val RV_GREEN = 0x3fb950   // web: the revolve preview
        const val SW_PICKED = 0x2f6fed  // M9: a picked profile or path
        const val XF_SPLIT = 0xf59e0b   // web: the split preview
        const val IMP_YELLOW = 0xf5c542 // M9 item 18: an imprint's outline
        const val FIL_BLUE = 0x3fc9ff   // web: the body while a Fillet session runs
        const val SEL_EDGE = 0x38bdf0   // web: the selection colour
        const val FACE_XRAY = 0x5cc8ee
        const val HOVER = 0xffc53d
        const val HOVER_REGION = 0xff9a2e
        const val PICK_FACE = 0
        const val PICK_EDGE = 1
        const val PICK_REGION = 2
        const val PICK_LINE = 3
        const val PICK_CENTRE = 4
        const val PICK_KEPT = 5
        const val PRESS_MS = 150L     // web: the press highlight shows once the finger has rested 150 ms
        const val PRESS_SLOP = 8.0    // and moved under 8 px
        const val DOUBLE_TAP_MS = 320L  // web: a second tap within 320 ms and 30 px is a double tap
        const val DOUBLE_TAP_DP = 30.0
        const val XG_OFF = 54.0       // web: the gizmo's buttons sit 54 px under its centre
        const val TR_DOT = 0x2fd26a   // web trDraw: the start and end points
        const val MIR_X = 0           // the owner's Mirror panel: X, Y, Z, Face, Line, Next to it
        const val MIR_Y = 1
        const val MIR_Z = 2
        const val MIR_FACE = 3
        const val MIR_LINE = 4
        const val MIR_NEXT = 5
        const val TR_LINE = 0xe8ebf0  // web trDraw: the dashed line
        const val MIR_ARROW = 0x0891b2     // the mirror plane's arrow (owner, 6.5b), a darker cyan than the plane
        const val OFFSET_COLOR = 0x22d3ee  // web: the offset plane preview, opacity 0.25
        const val STUDIO = "studioView"
        /** ⋮ > Lens: the vertical field of view; the shape keeps its size on screen, only the perspective changes. */
        val LENS = listOf("normal" to 45.0, "wide" to 85.0, "very wide" to 105.0)
        const val AUTO_TURN = "autoTurn"
        const val EXPORT_NAME = "solidsketch-model.zip"  // web exportModel
        const val DXF_ZIP = "solidsketch-drawing.zip"    // web exportDxfDrawing
        const val KEEP_SKETCH = "keepSketch"
        const val DEBUG_OVERLAY = "debugOverlay"
        const val STEP_NAME = "solidsketch-model.step"  // step 8.5
        // owner 6.6h, Bend: the concept's colours
        const val BEND_ACCENT = 0x6750a4  // purple: the start plane and arrows, R, the angle arc
        const val BEND_CENTRE = 0xe8590c  // orange: the bend centre and its axis
        const val BEND_KNOB = 0x2f9e44    // green: the angle knob
        const val BEND_CLAMP = 0x7d8796   // grey: the clamp
        const val BEND_GHOST = 0x8a94a6   // grey dashed: the straight body it came from
        const val BEND_BAD = 0xd9534f     // red: the body while the bend is refused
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

    /** 4x multisampling, like the web build's antialias: true; plain 8-bit colour if the device has none. Owner 6.6f: a
     *  24-bit depth buffer like the web build's (WebGL's default; a 16-bit one could not tell a lifted hole's wall from
     *  the shoulder just behind it: a dark band with a sawtooth edge below the rim); 16 bits only if there is none. */
    private class Antialiased : GLSurfaceView.EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            for (depth in intArrayOf(24, 16)) for (samples in intArrayOf(4, 0)) {
                val attrs = intArrayOf(EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_ALPHA_SIZE, 8, EGL10.EGL_DEPTH_SIZE, depth, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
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

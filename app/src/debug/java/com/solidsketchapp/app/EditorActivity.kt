package com.solidsketchapp.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.animation.LinearInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Debug-only native Editor (milestone 5, step 5.1): the 3D view with the web build's grid, axes and camera, and the
 * sketch plane picker. Gestures as in the web build: one finger turns the view, two fingers pinch to zoom and move it,
 * a tap on a plane card picks that plane. All camera math is in sscore (SsView); this class keeps only the UI state.
 */
class EditorActivity : ComponentActivity() {
    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: EditorRenderer

    // the camera in dp (the web build's CSS pixels); changed in place by SsView
    private val cam = SsView.cameraDefault(1.0, 1.0)
    private var sketching by mutableStateOf(false)
    private var plane by mutableStateOf<Int?>(null)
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

    private fun redraw() {
        val p = plane
        val grid = if (sketching && p != null) p else SsView.TOP  // the grid lies on the sketch plane only while sketching
        renderer.setState(EditorRenderer.State(cam.copyOf(), grid, sketching && p == null))
        glView.requestRender()
    }

    private fun startSketch(on: Boolean) {
        sketching = on
        redraw()
    }

    /**
     * Picks a plane and turns the view to look straight at it (owner's request after the 5.1 phone test; the web build
     * v25 leaves the view where it is and turns it only on "View plane").
     */
    private fun pickPlane(which: Int) {
        plane = which
        toast("Sketching on the ${NAMES[which]} plane — the grid now lies on it")
        redraw()
        viewPlane()
    }

    private fun changePlane() {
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

    /** Tap at (x, y) dp: picks the plane card under it while the picker is shown. */
    private fun tap(x: Double, y: Double) {
        if (!sketching || plane != null) return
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
                }
                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2 && mode != 3) {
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
                    if (mode == 1) {
                        val x = e.x / d
                        val y = e.y / d
                        val quick = hypot(x - downX, y - downY) < TAP_SLOP && SystemClock.uptimeMillis() - downTime < TAP_MS
                        if (!orbiting || quick) tap(x, y)
                    }
                    mode = 0
                }
                MotionEvent.ACTION_CANCEL -> mode = 0
            }
            return true
        }

        private fun mid(e: MotionEvent, d: Double) = Pair((e.getX(0) + e.getX(1)) / 2 / d, (e.getY(0) + e.getY(1)) / 2 / d)
        private fun spread(e: MotionEvent, d: Double) = hypot((e.getX(0) - e.getX(1)).toDouble(), (e.getY(0) - e.getY(1)).toDouble()) / d
    }

    @Composable
    private fun Screen() {
        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { glView }, modifier = Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ToolButton("Select", !sketching) { startSketch(false) }
                    // stand-in for the sketch tools (Line, Rectangle, ...) that arrive in step 5.2
                    ToolButton("Sketch", sketching) { startSketch(true) }
                    Box(Modifier.weight(1f))
                    Text("DEBUG – native editor (M5.1)", color = Color.White, fontSize = 11.sp,
                        modifier = Modifier.background(Color(0xFFC81E1E)).padding(horizontal = 8.dp, vertical = 2.dp))
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) { Toast() }
                if (sketching) Panel()
            }
        }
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("View plane", false) { viewPlane() }
                        ToolButton("Change plane", false) { changePlane() }
                    }
                }
            }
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
        val NAMES = arrayOf("Top (horizontal)", "Front (elevation)", "Side (elevation)")
        const val CARD = 6.0          // plane card size (web: sz)
        const val SLOP = 9.0          // dp a finger moves before the view turns
        const val TAP_SLOP = 16.0     // a touch shorter than TAP_MS that moved less than this is a tap
        const val TAP_MS = 220L
        const val PINCH_MIN = 60.0    // finger distances below this count as this (web: pinch)
        const val MAX_PIXEL_RATIO = 2.0  // web: renderer.setPixelRatio(min(devicePixelRatio, 2))
        const val TOAST_MS = 2500L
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

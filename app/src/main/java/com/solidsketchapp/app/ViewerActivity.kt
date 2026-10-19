package com.solidsketchapp.app

import android.app.Activity
import android.graphics.Color
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Milestone 3 test viewer (debug builds open it from the self-test dialog): a box combined with a cylinder or a
 * sphere by a boolean in sscore (Manifold first, CGAL fallback), the result mesh sent back to Kotlin and drawn with
 * OpenGL ES 3. One finger orbits, pinch zooms. While a boolean runs, Cancel stops it; if it fails, times out or is
 * cancelled, the model on screen and the selected buttons stay as they were.
 */
class ViewerActivity : Activity() {
    private lateinit var glView: GLSurfaceView
    private lateinit var status: TextView
    private val renderer = MeshRenderer()
    private val worker = Executors.newSingleThreadExecutor()
    private var op = SsNative.SUBTRACT
    private var useSphere = false
    private val opButtons = mutableListOf<Button>()
    private lateinit var shapeButton: Button
    private lateinit var cancelButton: Button
    private val ui = Handler(Looper.getMainLooper())
    private var computeId = 0  // only the latest request updates the screen
    private var job: BooleanJob? = null  // the boolean running now
    private var stopping = false  // Cancel was tapped
    private var shownOp = -1  // what the model on screen shows (-1: nothing yet)
    private var shownSphere = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val dp = resources.displayMetrics.density

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
        installGestures()

        status = TextView(this).apply {
            setTextColor(Color.rgb(26, 29, 36))
            textSize = 14f
            setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (4 * dp).toInt())
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            isAllCaps = false
            minHeight = (48 * dp).toInt()
            minimumHeight = (48 * dp).toInt()
            minWidth = (64 * dp).toInt()
            minimumWidth = (64 * dp).toInt()
            setOnClickListener { onClick() }
            row.addView(this, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = (4 * dp).toInt() })
        }
        listOf("Union" to SsNative.UNION, "Subtract" to SsNative.SUBTRACT, "Intersect" to SsNative.INTERSECT)
            .forEach { (label, o) -> opButtons += button(label) { op = o; compute() }.also { it.tag = o } }
        shapeButton = button("") { useSphere = !useSphere; compute() }
        cancelButton = button("Cancel") { job?.cancel(); stopping = true }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(225, 255, 255, 255))
            addView(HorizontalScrollView(this@ViewerActivity).apply {
                isHorizontalScrollBarEnabled = false
                setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), 0)
                addView(row)
            })
            addView(status)
        }
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(glView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
        })
        compute()
    }

    /** Selected buttons for the op and shape; while busy only Cancel works (one boolean at a time). */
    private fun showButtons(busy: Boolean) {
        opButtons.forEach { it.isEnabled = !busy && it.tag != op }
        shapeButton.isEnabled = !busy
        shapeButton.text = if (useSphere) "B: sphere" else "B: cylinder"
        cancelButton.visibility = if (busy) View.VISIBLE else View.GONE
    }

    /** Builds box (op) cylinder/sphere in sscore on a worker thread, then shows the result. */
    private fun compute() {
        if (job != null) return
        val o = op
        val sphere = useSphere
        val j = BooleanJob(this)
        job = j
        stopping = false
        showButtons(true)
        val opName = when (o) { SsNative.UNION -> "∪"; SsNative.SUBTRACT -> "−"; else -> "∩" }
        val title = "Box $opName ${if (sphere) "Sphere" else "Cylinder"}"
        val id = ++computeId
        val start = SystemClock.elapsedRealtime()
        val ticker = object : Runnable {
            override fun run() {
                if (id != computeId || isDestroyed) return
                status.text = "$title: computing… ${(SystemClock.elapsedRealtime() - start) / 1000} s" +
                    if (stopping) " Stopping…" else ""
                ui.postDelayed(this, 1000)
            }
        }
        ticker.run()
        worker.execute {
            val t0 = SystemClock.elapsedRealtime()
            val a = SsNative.box(-1.0, -1.0, -1.0, 2.0, 2.0, 2.0)
            val b = if (sphere) SsNative.sphere(0.7, 0.7, 0.7, 0.95, 64, 32)
                    else SsNative.cylinder(0.3, 0.3, -1.6, 0.7, 3.2, 64)
            val res = j.run(a, b, o)  // also with a or b = 0 (fails with ERR_ARGS), so the job is released
            val r = res.handle
            val ms = SystemClock.elapsedRealtime() - t0
            val text: String
            var data: FloatArray? = null
            if (r == 0L) {
                val keep = "The model was not changed."
                text = if (a == 0L || b == 0L) "$title FAILED: could not build the shapes. $keep" else when (res.code) {
                    SsNative.ERR_CANCELLED -> "$title: cancelled. $keep"
                    SsNative.ERR_TIMEOUT -> "$title: Manifold could not do it and the exact engine (CGAL) did not " +
                        "finish within ${SsNative.FALLBACK_MS_DEFAULT / 1000} s. $keep"
                    SsNative.ERR_FAILED -> "$title failed on both engines (${res.error}). $keep"
                    SsNative.ERR_MEMORY -> "$title: ${res.error} $keep"
                    else -> "$title FAILED: ${res.error}. $keep"
                }
            } else {
                data = SsNative.renderData(r, 30.0)
                val engine = if (res.engine == SsNative.ENGINE_CGAL) "CGAL fallback (${res.fallbackReason})"
                             else "Manifold"
                text = String.format(Locale.US, "%s: %d triangles, volume %.6f, %s, %d ms",
                    title, SsNative.triangleCount(r), SsNative.volume(r), engine, ms)
            }
            for (h in longArrayOf(a, b, r)) if (h != 0L) SsNative.free(h)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                job = null
                computeId++  // stops the ticker
                status.text = text
                if (data != null) {
                    shownOp = o
                    shownSphere = sphere
                    glView.queueEvent { renderer.setMesh(data) }
                    glView.requestRender()
                } else if (shownOp >= 0) {  // keep the model and the buttons that match it
                    op = shownOp
                    useSphere = shownSphere
                }
                showButtons(false)
            }
        }
    }

    private fun installGestures() {
        val scale = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                renderer.zoom = (renderer.zoom / d.scaleFactor).coerceIn(0.05f, 20f)
                glView.requestRender()
                return true
            }
        })
        var lastX = 0f
        var lastY = 0f
        var orbiting = false
        glView.setOnTouchListener { _, e ->
            scale.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y; orbiting = true }
                MotionEvent.ACTION_POINTER_DOWN -> orbiting = false  // two fingers: zoom only
                MotionEvent.ACTION_MOVE -> if (orbiting && e.pointerCount == 1) {
                    renderer.yaw += (e.x - lastX) * 0.4f
                    renderer.pitch = (renderer.pitch + (e.y - lastY) * 0.4f).coerceIn(-89f, 89f)
                    lastX = e.x; lastY = e.y
                    glView.requestRender()
                }
            }
            true
        }
    }

    override fun onResume() { super.onResume(); glView.onResume() }
    override fun onPause() { glView.onPause(); super.onPause() }
    override fun onDestroy() { job?.cancel(); worker.shutdown(); super.onDestroy() }
}

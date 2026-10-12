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
 * sphere by an exact CGAL boolean in sscore, the result mesh sent back to Kotlin and drawn with OpenGL ES 3.
 * One finger orbits, pinch zooms.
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
    private val ui = Handler(Looper.getMainLooper())
    private var computeId = 0  // only the latest request updates the screen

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

    /** Builds box (op) cylinder/sphere in sscore on a worker thread, then shows the result. */
    private fun compute() {
        val o = op
        val sphere = useSphere
        opButtons.forEach { it.isEnabled = it.tag != o }
        shapeButton.text = if (sphere) "B: sphere" else "B: cylinder"
        val opName = when (o) { SsNative.UNION -> "∪"; SsNative.SUBTRACT -> "−"; else -> "∩" }
        val title = "Box $opName ${if (sphere) "Sphere" else "Cylinder"}"
        val id = ++computeId
        val start = SystemClock.elapsedRealtime()
        val ticker = object : Runnable {
            override fun run() {
                if (id != computeId || isDestroyed) return
                status.text = "$title: computing… ${(SystemClock.elapsedRealtime() - start) / 1000} s"
                ui.postDelayed(this, 1000)
            }
        }
        ticker.run()
        worker.execute {
            val t0 = SystemClock.elapsedRealtime()
            val a = SsNative.box(-1.0, -1.0, -1.0, 2.0, 2.0, 2.0)
            val b = if (sphere) SsNative.sphere(0.7, 0.7, 0.7, 0.95, 64, 32)
                    else SsNative.cylinder(0.3, 0.3, -1.6, 0.7, 3.2, 64)
            val r = if (a != 0L && b != 0L) SsNative.booleanOp(a, b, o) else 0L
            val ms = SystemClock.elapsedRealtime() - t0
            val text: String
            var data: FloatArray? = null
            if (r == 0L) {
                text = "$title FAILED: ${SsNative.lastError()}"
            } else {
                data = SsNative.renderData(r, 30.0)
                text = String.format(Locale.US, "%s: %d triangles, volume %.6f, boolean %d ms",
                    title, SsNative.triangleCount(r), SsNative.volume(r), ms)
            }
            for (h in longArrayOf(a, b, r)) if (h != 0L) SsNative.free(h)
            runOnUiThread {
                if (isDestroyed || id != computeId) return@runOnUiThread
                computeId++  // stops the ticker
                status.text = text
                data?.let { d -> glView.queueEvent { renderer.setMesh(d) } }
                glView.requestRender()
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
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}

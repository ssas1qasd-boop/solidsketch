package com.solidsketchapp.app

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the native Editor's 3D view (milestone 5.1), as the web build does: the infinite grid (lines every 0.5, 1, 10
 * and 100 grid steps, fading with distance) on the ground or on the active sketch plane, the world axes (X red, Y
 * green, Z blue), the bodies with their edge lines (step 5.5; web: body material, hemisphere + directional lights,
 * edgeMaterial) and the translucent prism while the extrude arrow is dragged, and, while a plane is being chosen, the
 * three plane cards at the origin.
 * Colours are the web build's light theme as it looks in the app (its WebView uses the app's light theme).
 * Everything it reads is set from the UI thread through [setState].
 */
class EditorRenderer : GLSurfaceView.Renderer {
    /**
     * Lines or points in world coordinates (x, y, z per vertex), drawn over everything (web: depthTest false), in
     * order. [size] is the point size in dp (web: PointsMaterial size, which is in CSS pixels). [depth]: drawn right after
     * the bodies instead, hidden where a body is in front and pulled a little toward the eye so it lies on top of the
     * face it covers (step 6.2: the face highlights, web: polygonOffset -2).
     */
    class Batch(val mode: Int, val color: Int, val verts: FloatArray, val alpha: Float = 1f, val size: Float = 1f,
                val depth: Boolean = false)

    /**
     * What one frame shows. [gridPlane] is the plane the grid lies on (origin, u, v, n); [cards] shows the plane picker; [overlay] is the
     * sketch; [pxPerDp] is the drawing buffer's pixels per dp (for point sizes). [previewThrough]: the extrude preview is
     * drawn over the bodies too (a cut, step 5.8), so the part inside a body shows. Step 6.2: [selected] is drawn in the
     * selection colour (web: a selected body shows as a whole in cyan); [shaded] are lit triangles (x, y, z, nx, ny, nz per
     * corner: the selected face, web: faceMesh) drawn like the [Batch.depth] batches. Step 6.3: while the Move/Rotate
     * gizmo is dragged, [moving] is drawn moved by [movingMatrix] (column-major; web: setPreviewMatrix); with [ghost]
     * (Copy) it stays where it is and a copy in its own colour is drawn moved (web: xtGhost); step 6.4: Translate's
     * ghost is [ghostColor] at [ghostAlpha] (web: trDraw, 0x38bdf0 at 25 %, no edges).
     */
    class State(val cam: DoubleArray, val gridPlane: DoubleArray, val cards: Boolean,
                val overlay: List<Batch> = emptyList(), val pxPerDp: Float = 1f,
                val bodies: List<Extruder.Body> = emptyList(), val preview: FloatArray = FloatArray(0),
                val previewColor: Int = 0x5c9eed, val previewThrough: Boolean = false,
                val selected: Extruder.Body? = null, val shaded: List<Batch> = emptyList(),
                val moving: Extruder.Body? = null, val movingMatrix: FloatArray? = null, val ghost: Boolean = false,
                val ghostColor: Int? = null, val ghostAlpha: Float = 1f, val refImage: RefImage? = null,
                /** Studio view (docs/SCENE-TOOLS.md): every mesh edge, a dark graded background, no grid and no axes. */
                val studio: Boolean = false)

    /** M9 item 8: a reference image on the sketch plane: its picture and its four corners (world, in strip order:
     *  bottom-left, bottom-right, top-left, top-right), drawn behind the bodies at [opacity] (web: refImgs, renderOrder -1). */
    class RefImage(val bitmap: android.graphics.Bitmap, val corners: FloatArray, val opacity: Float,
                   val over: Boolean = false)  // over: its dark lines also show through the bodies (while drawing over it)

    @Volatile private var state = State(SsView.cameraDefault(1.0, 1.0), SsView.planeBasis(SsView.TOP), false)

    fun setState(s: State) {
        state = s
    }

    private var gridProgram = 0
    private var flatProgram = 0
    private var texProgram = 0
    private var tex = 0
    private var texOf: android.graphics.Bitmap? = null
    private var meshProgram = 0
    private var backProgram = 0
    private val wires = HashMap<Extruder.Body, FloatBuffer>()  // Studio view: the mesh edges, made when first shown
    // GPU-side copies of the bodies (direct buffers), made on the GL thread when a body first shows
    private val bodyBuffers = HashMap<Extruder.Body, Pair<FloatBuffer, FloatBuffer>>()
    private val view = FloatArray(16)
    private val proj = FloatArray(16)
    private val viewProj = FloatArray(16)
    private val quad = buffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val cardFill = Array(3) { buffer(cardCorners(it, false)) }
    private val cardEdge = Array(3) { buffer(cardCorners(it, true)) }
    private val axes = buffer(floatArrayOf(-1f, 0f, 0f, 1f, 0f, 0f, 0f, -1f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 1f))
    // owner 2026-11-17 (grid plane button): the two axes in the grid's plane both ways, the third one way only
    private val axesFront = buffer(floatArrayOf(-1f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f, 0f, 0f, 1f))
    private val axesSide = buffer(floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f, 0f, 0f, 1f, 0f, 0f, 0f, -1f, 0f, 0f, 1f))

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(r(BACKGROUND), g(BACKGROUND), b(BACKGROUND), 1f)
        gridProgram = link(GRID_VS, GRID_FS)
        flatProgram = link(FLAT_VS, FLAT_FS)
        meshProgram = link(MESH_VS, MESH_FS)
        texProgram = link(TEX_VS, TEX_FS)
        backProgram = link(BACK_VS, BACK_FS)
        tex = 0; texOf = null; big.fill(0); fine = 0
        bodyBuffers.clear()
        wires.clear()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        wide = width; high = height; fine = 0
        GLES30.glGetIntegerv(GLES30.GL_SAMPLES, samples, 0)
    }

    // Studio on a screen without multisampling: drawn at twice the size and shrunk, so thin lines do not break into dashes
    private var wide = 0; private var high = 0
    private var fine = 0  // the big picture's framebuffer; 0 = none yet, -1 = this device cannot
    private val samples = IntArray(1)
    private val big = IntArray(3)  // framebuffer, colour, depth

    private fun drawFine() {
        if (fine == 0) {
            if (big[0] != 0) { GLES30.glDeleteFramebuffers(1, big, 0); GLES30.glDeleteRenderbuffers(2, big, 1) }  // of the old size
            GLES30.glGenFramebuffers(1, big, 0); GLES30.glGenRenderbuffers(2, big, 1)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, big[0])
            for ((k, f) in intArrayOf(GLES30.GL_RGBA8, GLES30.GL_DEPTH_COMPONENT24).withIndex()) {
                GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, big[1 + k])
                GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, f, wide * 2, high * 2)
                GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, if (k == 0) GLES30.GL_COLOR_ATTACHMENT0 else GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, big[1 + k])
            }
            fine = if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) big[0] else -1
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            while (GLES30.glGetError() != GLES30.GL_NO_ERROR) { }
        }
        if (fine < 0) return drawFrame()
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fine)
        GLES30.glViewport(0, 0, wide * 2, high * 2)
        GLES30.glLineWidth(2f)
        drawFrame()
        GLES30.glLineWidth(1f)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
        GLES30.glBlitFramebuffer(0, 0, wide * 2, high * 2, 0, 0, wide, high, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_LINEAR)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, wide, high)
    }

    // M9-C (debug overlay): how long the last frame took to draw, and the time between frames
    @Volatile var drawMs = 0.0
    @Volatile var frameGapMs = 0.0
    private var lastFrameNs = 0L

    /** Owner 2026-12-01 bug 1: the depth range from the scene every frame (perspective): far just past the farthest body
     *  corner, near at half the distance to the nearest body box (the eye outside all), so the 24-bit depth buffer keeps
     *  its precision from 0.1 mm to hundreds of metres; never cutting the view near the target (grid, sketch, overlays).
     *  The last values, for the emulator check: [lastNear], [lastFar], [insideBodies]. */
    @Volatile var lastNear = 0.0; @Volatile var lastFar = 0.0
    @Volatile var insideBodies: Set<Extruder.Body> = emptySet()
    /** For the emulator check (bug 1): the projection the last frame used, and whether a body around the eye is drawn
     *  with its back faces. */
    val lastProj = FloatArray(16)
    val drawsInsideBacks = true
    private fun depthFromScene(s: State, cam: DoubleArray, dist: Double) {
        if (cam[SsView.ORTHO] > 0.5) { insideBodies = emptySet(); return }
        val e = SsView.position(cam)
        var dmin = Double.MAX_VALUE; var dmax = 0.0
        val inside = HashSet<Extruder.Body>()
        for (b in s.bodies) {
            val bb = b.bounds
            if (bb[0] > bb[3]) continue
            var o = 0.0; var far = 0.0
            for (k in 0..2) {
                val lo = bb[k]; val hi = bb[3 + k]
                val d = if (e[k] < lo) lo - e[k] else if (e[k] > hi) e[k] - hi else 0.0
                o += d * d
                val f = max(kotlin.math.abs(e[k] - lo), kotlin.math.abs(e[k] - hi)); far += f * f
            }
            if (o == 0.0) inside.add(b)
            dmin = min(dmin, Math.sqrt(o)); dmax = max(dmax, Math.sqrt(far))
        }
        insideBodies = inside
        val fa = max(dmax * 1.05, dist * 3)  // the target, the grid and the axes near it stay in
        var n = if (dmin == Double.MAX_VALUE) dist * 0.001 else dmin * 0.5
        n = min(n, dist * 0.5)                // never in front of the target
        n = max(n, max(fa * 1e-5, 1e-4))      // 24-bit depth: far / near at most 1e5
        lastNear = n; lastFar = fa
        proj[10] = (-(fa + n) / (fa - n)).toFloat(); proj[14] = (-2 * fa * n / (fa - n)).toFloat()
    }

    override fun onDrawFrame(gl: GL10?) {
        val t0 = System.nanoTime()
        if (lastFrameNs != 0L) frameGapMs = (t0 - lastFrameNs) / 1e6
        lastFrameNs = t0
        if (state.studio && samples[0] < 2 && wide > 0) drawFine() else drawFrame()
        GLES30.glFinish()
        drawMs = (System.nanoTime() - t0) / 1e6
    }

    private fun drawFrame() {
        val s = state
        val cam = s.cam
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        SsView.matrices(cam, view, proj)
        val dist = cam[SsView.DIST]
        depthFromScene(s, cam, dist)
        proj.copyInto(lastProj)
        android.opengl.Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0)
        val size = max(1.0, dist * 400).toFloat()  // the grid and the axes reach far past the view (web: gs)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)

        // grid: one big quad on the plane, shaded per pixel; it writes no depth (web: renderOrder -1, depthWrite false)
        GLES30.glDepthMask(false)
        val p = s.gridPlane
        val camPos = SsView.position(cam)
        if (s.studio) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glUseProgram(backProgram)
            uniform3(backProgram, "uTop", STUDIO_TOP[0], STUDIO_TOP[1], STUDIO_TOP[2])
            uniform3(backProgram, "uBottom", STUDIO_BOTTOM[0], STUDIO_BOTTOM[1], STUDIO_BOTTOM[2])
            draw(quad, 2, GLES30.GL_TRIANGLE_STRIP, 4)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        }
        GLES30.glUseProgram(gridProgram)
        uniformMatrix(gridProgram, "uViewProj", viewProj)
        uniform3(gridProgram, "uOrigin", p[0], p[1], p[2])
        uniform3(gridProgram, "uU", p[3], p[4], p[5])
        uniform3(gridProgram, "uV", p[6], p[7], p[8])
        GLES30.glUniform1f(loc(gridProgram, "uSize"), size)
        // orthographic: the eye sits ORTHO_BACK x dist back; the grid fades from where a perspective eye would be
        val fadeEye = if (cam[SsView.ORTHO] > 0.5) DoubleArray(3) { cam[it] + (camPos[it] - cam[it]) / SsView.ORTHO_BACK } else camPos
        uniform3(gridProgram, "uCamPos", fadeEye[0], fadeEye[1], fadeEye[2])
        GLES30.glUniform1f(loc(gridProgram, "uFade"), max(0.01, dist * 14).toFloat())
        GLES30.glUniform1f(loc(gridProgram, "uStep"), SsView.gridStep(cam).toFloat())
        GLES30.glUniform3f(loc(gridProgram, "uMinor"), r(GRID_MINOR), g(GRID_MINOR), b(GRID_MINOR))
        GLES30.glUniform3f(loc(gridProgram, "uMajor"), r(GRID_MAJOR), g(GRID_MAJOR), b(GRID_MAJOR))
        if (!s.studio) draw(quad, 2, GLES30.GL_TRIANGLE_STRIP, 4)
        s.refImage?.let { drawImage(it) }  // M9 item 8: behind everything else, no depth
        GLES30.glDepthMask(true)

        // world axes: X and Y through the origin both ways, Z upward
        GLES30.glUseProgram(flatProgram)
        uniformMatrix(flatProgram, "uViewProj", viewProj)
        uniformMatrix(flatProgram, "uModel", IDENTITY)
        GLES30.glUseProgram(meshProgram)
        uniformMatrix(meshProgram, "uModel", IDENTITY)
        GLES30.glUseProgram(flatProgram)
        GLES30.glUniform1f(loc(flatProgram, "uScale"), size)
        if (!s.studio) for ((i, c) in AXES.withIndex()) {
            GLES30.glUniform4f(loc(flatProgram, "uColor"), r(c), g(c), b(c), 1f)
            val n = s.gridPlane
            val ax = if (kotlin.math.abs(n[10]) > 0.9) axesFront else if (kotlin.math.abs(n[9]) > 0.9) axesSide else axes
            draw(ax, 3, GLES30.GL_LINES, 2, i * 2)
        }

        // bodies: lit faces pushed back a little so their edge lines show on top
        bodyBuffers.keys.retainAll(s.bodies.toSet())
        wires.keys.retainAll(s.bodies.toSet())
        if (s.bodies.isNotEmpty() || s.preview.isNotEmpty()) {
            GLES30.glUseProgram(meshProgram)
            uniformMatrix(meshProgram, "uViewProj", viewProj)
            GLES30.glUniform1f(loc(meshProgram, "uInflate"), 0f)
            GLES30.glUniform1f(loc(meshProgram, "uStudio"), if (s.studio) 1f else 0f)
            GLES30.glUniform1f(loc(meshProgram, "uReach"), reach(s, cam))
            GLES30.glUniform3f(loc(meshProgram, "uEye"), camPos[0].toFloat(), camPos[1].toFloat(), camPos[2].toFloat())
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(1f, 1f)
            // owner 6.6f: bodies show their front faces only (web bodyMaterial: three.js FrontSide); a body's back faces
            // are never seen from outside, and drawn they could win the depth test against the wall in front of them
            // (a lifted hole's shoulder seen through the hole's wall just below the rim)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glCullFace(GLES30.GL_BACK)
            GLES30.glFrontFace(GLES30.GL_CCW)
            val lamps = if (s.studio) lamps(s.bodies) else NO_LAMPS
            GLES30.glUniform1i(loc(meshProgram, "uLamps"), lamps.size / 4)
            if (lamps.isNotEmpty()) GLES30.glUniform4fv(loc(meshProgram, "uLamp"), lamps.size / 4, lamps, 0)
            val moved = s.movingMatrix?.takeIf { s.moving != null }
            for (lines in 0..1) { if (lines == 1) {  // Studio: the see-through lines after everything solid and the light round them
                if (s.studio) drawOutline(s, cam, moved)
                drawHalos(s, cam, moved)
                if (!s.studio) break
            }
            for (body in s.bodies) {
                val lineBody = s.studio && body !== s.selected && (body.color == MatRules.GLOW || body.color == MatRules.DARK)
                if (lineBody != (lines == 1)) continue
                val (tris, _) = bodyBuffers.getOrPut(body) { buffer(body.tris) to buffer(body.edges) }
                // owner 2026-12-01 bug 1: the eye inside a body (a huge one after a step): its back faces are what is seen
                val inside = body in insideBodies
                if (inside) GLES30.glDisable(GLES30.GL_CULL_FACE)
                val sel = body === s.selected && !(s.ghost && body === s.moving)  // a Copy drag shows the original as it is
                val c = if (sel) SELECTED else body.color
                val e = if (sel) SELECTED_GLOW else if (c == MatRules.GLOW) (if (lineBody) GLOW_CORE else GLOW_LIGHT) else if (c == MatRules.BLUE) BLUE_LIGHT else if (c == MatRules.ICE) ICE_LIGHT else if (c == MatRules.BRIGHT) BRIGHT_LIGHT else 0
                val shown = if (lineBody && c == MatRules.GLOW) GLOW_LINE else c
                GLES30.glUniform4f(loc(meshProgram, "uColor"), r(shown), g(shown), b(shown), if (!lineBody) 1f else if (c == MatRules.DARK) STUDIO_DARK else lightStrength(body, cam))
                GLES30.glUniform3f(loc(meshProgram, "uEmissive"), r(e), g(e), b(e))
                val shift = moved != null && body === s.moving && !s.ghost
                if (shift) uniformMatrix(meshProgram, "uModel", moved!!)
                // Studio: light and dark lines never get thinner than a line on the screen; far or thin ones fade instead
                if (lineBody) lineMode(cam, true)
                drawMesh(tris, body.tris.size / 6)
                if (lineBody) lineMode(cam, false)
                if (shift) uniformMatrix(meshProgram, "uModel", IDENTITY)
                if (inside) GLES30.glEnable(GLES30.GL_CULL_FACE)
            } }
            GLES30.glDisable(GLES30.GL_CULL_FACE)  // ghosts, previews and highlights: both sides (web DoubleSide)
            if (moved != null && s.ghost) bodyBuffers[s.moving]?.let { (tris, _) ->
                val c = s.ghostColor ?: s.moving!!.color
                GLES30.glUniform4f(loc(meshProgram, "uColor"), r(c), g(c), b(c), s.ghostAlpha)
                GLES30.glUniform3f(loc(meshProgram, "uEmissive"), 0f, 0f, 0f)
                uniformMatrix(meshProgram, "uModel", moved)
                if (s.ghostAlpha < 1f) GLES30.glDepthMask(false)
                drawMesh(tris, s.moving!!.tris.size / 6)
                GLES30.glDepthMask(true)
                uniformMatrix(meshProgram, "uModel", IDENTITY)
            }
            GLES30.glUniform3f(loc(meshProgram, "uEmissive"), 0f, 0f, 0f)
            // face highlights lie on the faces they cover: pulled toward the eye, hidden behind other faces, no depth kept
            GLES30.glPolygonOffset(-2f, -2f)
            GLES30.glDepthMask(false)
            for (batch in s.shaded) {
                if (batch.verts.isEmpty()) continue
                val c = batch.color
                GLES30.glUniform4f(loc(meshProgram, "uColor"), r(c), g(c), b(c), batch.alpha)
                drawMesh(buffer(batch.verts), batch.verts.size / 6)
            }
            GLES30.glUseProgram(flatProgram)
            uniformMatrix(flatProgram, "uViewProj", viewProj)
            GLES30.glUniform1f(loc(flatProgram, "uScale"), 1f)
            for (batch in s.overlay) {
                if (!batch.depth || batch.verts.isEmpty()) continue
                val c = batch.color
                GLES30.glUniform4f(loc(flatProgram, "uColor"), r(c), g(c), b(c), batch.alpha)
                draw(buffer(batch.verts), 3, batch.mode, batch.verts.size / 3)
            }
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glUseProgram(flatProgram)
            uniformMatrix(flatProgram, "uViewProj", viewProj)
            GLES30.glUniform1f(loc(flatProgram, "uScale"), 1f)
            GLES30.glUniform4f(loc(flatProgram, "uColor"), r(EDGE), g(EDGE), b(EDGE), 1f)
            GLES30.glUniform1f(loc(flatProgram, "uReach"), reach(s, cam))
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            for (body in s.bodies) {
                if (s.studio) {
                    if (MatRules.bare(body.color) || moved != null && body === s.moving) continue  // light, glass and lines have no wires
                    val w = wires.getOrPut(body) { buffer(body.wires) }
                    GLES30.glUniform4f(loc(flatProgram, "uColor"), r(STUDIO_INK), g(STUDIO_INK), b(STUDIO_INK), STUDIO_WIRE)
                    if (w.capacity() > 0) draw(w, 3, GLES30.GL_LINES, w.capacity() / 3)
                    GLES30.glUniform4f(loc(flatProgram, "uColor"), r(STUDIO_INK), g(STUDIO_INK), b(STUDIO_INK), STUDIO_EDGE)
                    bodyBuffers[body]?.second?.let { draw(it, 3, GLES30.GL_LINES, body.edges.size / 3) }
                    continue
                }
                val edges = bodyBuffers[body]?.second ?: continue
                // owner 2026-11-17: dense edges (a thread's teeth seen whole) fade so the faces' colour shows
                GLES30.glUniform4f(loc(flatProgram, "uColor"), r(EDGE), g(EDGE), b(EDGE), edgeAlpha(body, cam))
                val shift = moved != null && body === s.moving
                if (shift && s.ghost) draw(edges, 3, GLES30.GL_LINES, body.edges.size / 3)
                if (shift && s.ghost && s.ghostAlpha < 1f) continue  // a see-through ghost has no edges
                if (shift) uniformMatrix(flatProgram, "uModel", moved!!)
                draw(edges, 3, GLES30.GL_LINES, body.edges.size / 3)
                if (shift) uniformMatrix(flatProgram, "uModel", IDENTITY)
            }
            GLES30.glUniform1f(loc(flatProgram, "uReach"), 0f)
            // the prism while the extrude arrow is dragged: translucent, behind nothing it is in front of; a cut shows
            // through the bodies
            if (s.preview.isNotEmpty()) {
                GLES30.glUseProgram(meshProgram)
                GLES30.glDepthMask(false)
                if (s.previewThrough) GLES30.glDisable(GLES30.GL_DEPTH_TEST)
                val c = s.previewColor
                GLES30.glUniform4f(loc(meshProgram, "uColor"), r(c), g(c), b(c), 0.55f)
                drawMesh(buffer(s.preview), s.preview.size / 6)
                if (s.previewThrough) GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                GLES30.glDepthMask(true)
            }
            GLES30.glUseProgram(flatProgram)
        }

        s.refImage?.takeIf { it.over && s.bodies.isNotEmpty() }?.let {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST); GLES30.glDepthMask(false)
            GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            drawImage(it, true)
            GLES30.glDepthMask(true); GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glUseProgram(flatProgram)
        }

        // plane picker: translucent 6 x 6 cards at the origin (web: pickerGroup, renderOrder 5)
        if (s.cards) {
            GLES30.glDepthMask(false)
            GLES30.glUniform1f(loc(flatProgram, "uScale"), 1f)
            val c = CARD_COLOR
            for (k in 0..2) {
                GLES30.glUniform4f(loc(flatProgram, "uColor"), r(c), g(c), b(c), 0.22f)
                draw(cardFill[k], 3, GLES30.GL_TRIANGLE_STRIP, 4)
                GLES30.glUniform4f(loc(flatProgram, "uColor"), r(c), g(c), b(c), 0.8f)
                draw(cardEdge[k], 3, GLES30.GL_LINE_LOOP, 4)
            }
            GLES30.glDepthMask(true)
        }

        // the sketch: on top of everything
        if (s.overlay.isNotEmpty()) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glUniform1f(loc(flatProgram, "uScale"), 1f)
            for (batch in s.overlay) {
                if (batch.depth || batch.verts.isEmpty()) continue
                val c = batch.color
                GLES30.glUniform4f(loc(flatProgram, "uColor"), r(c), g(c), b(c), batch.alpha)
                GLES30.glUniform1f(loc(flatProgram, "uPointSize"), batch.size * s.pxPerDp)
                val wide = batch.mode == GLES30.GL_LINES && batch.size > 1f  // owner 2026-11-18: thick lattice lines
                if (wide) GLES30.glLineWidth(batch.size * s.pxPerDp)
                draw(buffer(batch.verts), 3, batch.mode, batch.verts.size / 3)
                if (wide) GLES30.glLineWidth(1f)
            }
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        }
    }

    /** World size of a dp at distance 1 from the eye (perspective) or everywhere (orthographic). */
    private fun perDp(cam: DoubleArray) =
        if (cam[SsView.ORTHO] > 0.5) SsView.worldPerPx(cam, null) else 2 * kotlin.math.tan(Math.toRadians(cam[6] / 2)) / cam[SsView.HEIGHT]

    /** Studio: the distance from the eye to what it looks at; the lines of what lies far behind that fade. 0 = off. */
    private fun reach(s: State, cam: DoubleArray) = if (!s.studio || cam[SsView.ORTHO] > 0.5) 0f
        else kotlin.math.sqrt((0..2).sumOf { (cam[it] - cam[it + 3]) * (cam[it] - cam[it + 3]) }).toFloat()

    private fun lineMode(cam: DoubleArray, on: Boolean) {
        if (on) { GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA) }
        GLES30.glDepthMask(!on)
        GLES30.glUniform1f(loc(meshProgram, "uFar"), if (cam[SsView.ORTHO] > 0.5) 0f else 1f)
        GLES30.glUniform1f(loc(meshProgram, "uHalo"), if (on) 3f else 0f)
        GLES30.glUniform1f(loc(meshProgram, "uInflate"), if (on) (STUDIO_THIN * perDp(cam)).toFloat() else 0f)
    }

    /** A thin line of light is fainter than a thick one: 1 from [LIGHT_FULL] dp of radius on the screen, down to [LIGHT_LEAST]. */
    private val NO_LAMPS = FloatArray(0)
    private var lampsOf: List<Extruder.Body> = emptyList()
    private var lampsAre = NO_LAMPS

    /** The lamps of the glowing bodies (SceneRules.lamps), worked out again only when those change. */
    private fun lamps(bodies: List<Extruder.Body>): FloatArray {
        val on = bodies.filter { it.color == MatRules.GLOW }
        if (on != lampsOf) {
            lampsOf = on
            val size = if (on.isEmpty()) 0.0 else kotlin.math.sqrt((0..2).sumOf { j -> val x = on.maxOf { it.bounds[3 + j] } - on.minOf { it.bounds[j] }; (x * x).toDouble() })
            lampsAre = SceneRules.lamps(on.filter { it.tris.isNotEmpty() }.map { it.lightTop }, size)
        }
        return lampsAre
    }

    private fun lightStrength(body: Extruder.Body, cam: DoubleArray): Float {
        val b = body.bounds; val e = SsView.position(cam)
        val d = if (cam[SsView.ORTHO] > 0.5) 1.0 else kotlin.math.sqrt((0..2).sumOf { val x = (b[it] + b[3 + it]) / 2 - e[it]; x * x })
        return (body.lightRadius / (d * perDp(cam)) / LIGHT_FULL).coerceIn(LIGHT_LEAST, 1.0).toFloat()
    }

    /** Studio: a dark line round every body: its back faces, blown up by [STUDIO_LINE] dp. */
    private fun drawOutline(s: State, cam: DoubleArray, moved: FloatArray?) {
        GLES30.glCullFace(GLES30.GL_FRONT)
        GLES30.glUniform1f(loc(meshProgram, "uFar"), if (cam[SsView.ORTHO] > 0.5) 0f else 1f)
        GLES30.glUniform1f(loc(meshProgram, "uHalo"), 2f)
        GLES30.glUniform1f(loc(meshProgram, "uInflate"), (STUDIO_LINE * perDp(cam)).toFloat())
        GLES30.glUniform4f(loc(meshProgram, "uColor"), 0.07f, 0.08f, 0.09f, 1f)
        for (body in s.bodies) {
            if (MatRules.bare(body.color) || (moved != null && body === s.moving)) continue
            drawMesh(bodyBuffers[body]?.first ?: continue, body.tris.size / 6)
        }
        GLES30.glUniform1f(loc(meshProgram, "uInflate"), 0f)
        GLES30.glUniform1f(loc(meshProgram, "uHalo"), 0f)
        GLES30.glCullFace(GLES30.GL_BACK)
    }

    /** Glow (docs/SCENE-TOOLS.md): light around the glowing bodies: a few shells of the body blown up by some pixels,
     *  added to what is behind them, strongest where the shell faces the eye, hidden behind other bodies. */
    private fun drawHalos(s: State, cam: DoubleArray, moved: FloatArray?) {
        if (s.bodies.none { it.color == MatRules.GLOW }) return
        val ortho = cam[SsView.ORTHO] > 0.5
        val per = perDp(cam)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)  // a veil: many lines together stay blue, never white
        GLES30.glUniform1f(loc(meshProgram, "uFar"), if (ortho) 0f else 1f)
        GLES30.glUniform1f(loc(meshProgram, "uHalo"), 1f)
        GLES30.glUniform3f(loc(meshProgram, "uEmissive"), 0f, 0f, 0f)
        val c = GLOW_HALO
        for (body in s.bodies) {
            if (body.color != MatRules.GLOW || (moved != null && body === s.moving)) continue
            val tris = bodyBuffers[body]?.first ?: continue
            val k = lightStrength(body, cam)
            for ((dp, a) in HALO) {
                GLES30.glUniform1f(loc(meshProgram, "uInflate"), (dp * per * k).toFloat())
                GLES30.glUniform4f(loc(meshProgram, "uColor"), r(c), g(c), b(c), a * k)
                drawMesh(tris, body.tris.size / 6)
            }
        }
        GLES30.glUniform1f(loc(meshProgram, "uInflate"), 0f)
        GLES30.glUniform1f(loc(meshProgram, "uHalo"), 0f)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(true)
    }

    /** How strongly a body's edge lines are drawn: 1 when they lie 8 screen units or more apart on average (the body's
     *  two largest box sides over its edge length), down to 0.2 when they crowd (a thread seen whole). */
    private fun edgeAlpha(body: Extruder.Body, cam: DoubleArray): Float {
        val len = body.edgeLength
        if (len <= 0) return 1f
        val b = body.bounds
        val d = doubleArrayOf(b[3] - b[0], b[4] - b[1], b[5] - b[2]).sortedDescending()
        val wpp = SsView.worldPerPx(cam, DoubleArray(3) { (b[it] + b[3 + it]) / 2 })
        val px = d[0] * d[1] / len / max(wpp, 1e-12)
        return ((px - 1.5) / 6.5).coerceIn(0.2, 1.0).toFloat()
    }

    private fun drawImage(im: RefImage, inkOnly: Boolean = false) {
        if (texOf !== im.bitmap) {
            if (tex == 0) { val t = IntArray(1); GLES30.glGenTextures(1, t, 0); tex = t[0] }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            android.opengl.GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, im.bitmap, 0)
            texOf = im.bitmap
        }
        GLES30.glUseProgram(texProgram)
        uniformMatrix(texProgram, "uViewProj", viewProj)
        GLES30.glUniform1f(loc(texProgram, "uOpacity"), if (inkOnly) 1f else im.opacity)
        GLES30.glUniform1f(loc(texProgram, "uInk"), if (inkOnly) 1f else 0f)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glUniform1i(loc(texProgram, "uTex"), 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        val pos = buffer(im.corners)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, pos)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 0, uvs)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(1)
    }
    private val uvs = buffer(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))

    private fun draw(buf: FloatBuffer, components: Int, mode: Int, count: Int, first: Int = 0) {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glEnableVertexAttribArray(0)
        buf.position(0)
        GLES30.glVertexAttribPointer(0, components, GLES30.GL_FLOAT, false, 0, buf)
        GLES30.glDrawArrays(mode, first, count)
    }

    /** Triangles with normals: x,y,z,nx,ny,nz per corner. */
    private fun drawMesh(buf: FloatBuffer, count: Int) {
        if (count <= 0 || buf.limit() < 6) return  // an empty body draws nothing (spot check 2026-12-04: position(3) > limit 0 crashed)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        buf.position(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, buf)
        buf.position(3)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, buf)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, count)
        GLES30.glDisableVertexAttribArray(1)
    }

    private fun loc(program: Int, name: String) = GLES30.glGetUniformLocation(program, name)
    private fun uniformMatrix(program: Int, name: String, m: FloatArray) =
        GLES30.glUniformMatrix4fv(loc(program, name), 1, false, m, 0)
    private fun uniform3(program: Int, name: String, x: Double, y: Double, z: Double) =
        GLES30.glUniform3f(loc(program, name), x.toFloat(), y.toFloat(), z.toFloat())

    private fun link(vs: String, fs: String): Int {
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, vs))
        GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fs))
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "shader link failed: " + GLES30.glGetProgramInfoLog(p) }
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "shader compile failed: " + GLES30.glGetShaderInfoLog(s) }
        return s
    }

    companion object {
        const val CARD = 6.0  // plane card size (web: sz)

        // the web build's light theme (buildGrid, pickerCards)
        const val BACKGROUND = 0xeef1f5
        val AXES = intArrayOf(0xd9605f, 0x67bd6b, 0x5c9eed)  // X, Y, Z
        const val CARD_COLOR = 0x7f92b3                      // fill at 22 %, edge at 80 %
        const val EDGE = 0x262b34                            // web: edgeMaterial (light theme)
        val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        // Glow and Studio view (docs/SCENE-TOOLS.md)
        const val GLOW_LIGHT = 0xa00a00
        const val GLOW_LINE = 0x78daf0   // Studio: the pale light of a line and what its thickest part adds
        const val GLOW_CORE = 0x501c0c
        const val BLUE_LIGHT = 0x395b62
        const val ICE_LIGHT = 0x577878
        const val BRIGHT_LIGHT = 0x0c0d0f
        const val GLOW_HALO = 0x7ccff6
        val HALO = listOf(0.6 to 0.40f, 1.5 to 0.22f, 3.5 to 0.11f, 7.0 to 0.08f, 14.0 to 0.06f)  // dp out, strength
        const val LIGHT_FULL = 0.45
        const val LIGHT_LEAST = 0.3
        val STUDIO_TOP = doubleArrayOf(0.17, 0.17, 0.17)
        val STUDIO_BOTTOM = doubleArrayOf(0.80, 0.80, 0.80)
        const val STUDIO_LINE = 0.35  // dp
        const val STUDIO_THIN = 0.16  // dp added round a line body
        const val STUDIO_DARK = 0.7f  // strength of a dark line body
        const val STUDIO_INK = 0x0c0d0f  // its lines on the bodies
        const val STUDIO_EDGE = 0.75f
        const val STUDIO_WIRE = 0.5f
        const val SELECTED = 0x38bdf0
        const val SELECTED_TINT = 0x38bdf0                   // web trDraw: Translate's see-through ghost                        // web: a selected body, colour and emissive (step 6.2)
        const val SELECTED_GLOW = 0x143a4a
        // The web grid's colours are 0xcfd4dc (minor) and 0xa3abb8 (major), but three.js turns them into linear values
        // and its grid shader writes them to the screen without turning them back, so on screen they are these:
        const val GRID_MINOR = 0x9fa8b7
        const val GRID_MAJOR = 0x5d687a

        fun r(c: Int) = ((c shr 16) and 255) / 255f
        fun g(c: Int) = ((c shr 8) and 255) / 255f
        fun b(c: Int) = (c and 255) / 255f

        fun buffer(v: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(v).also { it.position(0) }

        /** Corners of a plane card (u, v from 0 to 6): strip order for the fill, loop order for the edge. */
        fun cardCorners(plane: Int, loop: Boolean): FloatArray {
            val p = SsView.planeBasis(plane)
            val uv = if (loop) listOf(0.0 to 0.0, CARD to 0.0, CARD to CARD, 0.0 to CARD)
                     else listOf(0.0 to 0.0, CARD to 0.0, 0.0 to CARD, CARD to CARD)
            return uv.flatMap { (u, v) -> (0..2).map { k -> (p[k] + p[3 + k] * u + p[6 + k] * v).toFloat() } }.toFloatArray()
        }

        const val TEX_VS = """#version 300 es
uniform mat4 uViewProj;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
out vec2 vUv;
void main() { vUv = aUv; gl_Position = uViewProj * vec4(aPos, 1.0); }
"""
        const val TEX_FS = """#version 300 es
precision mediump float;
uniform sampler2D uTex;
uniform float uOpacity;
uniform float uInk;
in vec2 vUv;
out vec4 frag;
void main() { vec4 c = texture(uTex, vUv); frag = vec4(c.rgb, c.a * uOpacity * mix(1.0, 1.0 - dot(c.rgb, vec3(0.299, 0.587, 0.114)), uInk)); }
"""
        const val GRID_VS = """#version 300 es
uniform mat4 uViewProj;
uniform vec3 uOrigin;
uniform vec3 uU;
uniform vec3 uV;
uniform float uSize;
layout(location = 0) in vec2 aPos;
out vec2 vLocal;
out vec3 vWorld;
void main() {
    vLocal = aPos * uSize;
    vWorld = uOrigin + uU * vLocal.x + uV * vLocal.y;
    gl_Position = uViewProj * vec4(vWorld, 1.0);
}"""

        // the web build's grid shader (gridMat): lines every 0.5, 1, 10 and 100 steps that fade as they get denser or
        // farther away
        const val GRID_FS = """#version 300 es
precision highp float;
in vec2 vLocal;
in vec3 vWorld;
uniform vec3 uMinor;
uniform vec3 uMajor;
uniform vec3 uCamPos;
uniform float uFade;
uniform float uStep;
out vec4 color;
float gridLine(vec2 p, float stepSize) {
    vec2 q = p / stepSize;
    vec2 dq = fwidth(q);
    float lod = clamp(1.0 - max(dq.x, dq.y) * 2.5, 0.0, 1.0);
    vec2 g = abs(fract(q - 0.5) - 0.5) / dq;
    float l = min(g.x, g.y);
    return (1.0 - min(l, 1.0)) * lod;
}
void main() {
    float fine = gridLine(vLocal, uStep * 0.5) * 0.28;
    float unit = gridLine(vLocal, uStep) * 0.6;
    float ten = gridLine(vLocal, uStep * 10.0) * 0.9;
    float hundred = gridLine(vLocal, uStep * 100.0) * 1.0;
    float d = distance(vWorld, uCamPos);
    float fade = 1.0 - smoothstep(uFade * 0.2, uFade, d);
    float a = max(max(fine, unit), max(ten, hundred)) * fade;
    vec3 col = (ten > unit || hundred > unit) ? uMajor : uMinor;
    if (a < 0.004) discard;
    color = vec4(col, a);
}"""

        // bodies (owner 2026-11-17, not the web's lights): a headlight that goes with the camera plus a soft ambient, so
        // every face is lit from any side (the underside is never black after a free orbit)
        const val MESH_VS = """#version 300 es
uniform mat4 uViewProj;
uniform mat4 uModel;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNor;
uniform vec3 uEye;
uniform float uInflate;
uniform highp float uHalo;
uniform float uFar;
centroid out vec3 vNor;  // centroid: a line thinner than a pixel must not read its width outside its own triangle
out vec3 vToEye;
out highp vec3 vAt;
uniform float uReach;  // Studio: see FLAT_VS
out float vFade;
void main() {
    vNor = mat3(uModel) * aNor;
    vec4 w = uModel * vec4(aPos, 1.0);
    // owner 2026-11-17: the direction to the eye is worked out here, at full precision: in the orthographic views the
    // eye is 1000 x the distance away, and uEye - position overflowed the fragment shader's mediump (white bodies)
    vToEye = normalize(uEye - w.xyz);
    vAt = w.xyz;
    if (uInflate > 0.0) w.xyz += (uHalo > 1.5 ? normalize(vNor) : vNor) * uInflate * (uFar > 0.5 ? distance(uEye, w.xyz) : 1.0);
    gl_Position = uViewProj * w;
    vFade = uReach > 0.0 ? 1.0 - 0.6 * smoothstep(1.9, 4.0, gl_Position.w / uReach) : 1.0;
}"""

        const val MESH_FS = """#version 300 es
precision mediump float;
uniform vec4 uColor;
uniform vec3 uEmissive;
uniform highp float uHalo;
uniform float uStudio;
centroid in vec3 vNor;
in vec3 vToEye;
in highp vec3 vAt;
in float vFade;
uniform int uLamps;          // Studio: lamps, x y z and reach (SceneRules.lamps)
uniform highp vec4 uLamp[8];
out vec4 color;
void main() {
    vec3 n = normalize(vNor);
    vec3 v = normalize(vToEye);
    float head = abs(dot(n, v));                    // headlight: with the camera, both sides (previews are double-sided)
    if (uHalo > 2.5) { float w = length(vNor); color = vec4(uColor.rgb + uEmissive * w, uColor.a * (uEmissive.b > 0.0 ? smoothstep(0.05, 0.7, w) : 1.0)); return; }    // Studio line body
    if (uHalo > 1.5) { color = vec4(uColor.rgb, uColor.a * vFade); return; }    // Studio outline
    if (uHalo > 0.5) { color = vec4(uColor.rgb, uColor.a * head * head * length(vNor)); return; }
    float light = min(0.45 + 0.55 * head, 1.0);     // ambient 0.45 + headlight 0.55: never above 1, no face goes black
    // Studio view: light from the sky, so tops are bright and undersides dark (docs/SCENE-TOOLS.md)
    if (uStudio > 0.5) light = 0.493 + 0.423 * smoothstep(-0.841, 0.107, n.z) - 0.063 * max(0.0, n.z - 0.2) - 0.259 * max(0.0, dot(n.xy, vec2(-0.869, 0.495)));  // and one side a little darker
    vec3 warm = uStudio > 0.5 ? vec3(1.015, 1.0, 0.985) : vec3(1.0);  // Studio's lamp is a little warm: steel reads grey, not blue
    vec3 lit = uColor.rgb * light * warm;
    float near = 0.0;
    for (int i = 0; i < uLamps; i++) {              // the light of glowing bodies on what is next to them
        highp vec3 d = (uLamp[i].xyz - vAt) / uLamp[i].w;
        near += exp(-dot(d, d)) * smoothstep(0.0, 0.5, dot(n, normalize(d)));
    }
    lit = mix(lit, lit * vec3(0.72, 1.12, 1.22) + vec3(0.03, 0.09, 0.11), min(near, 1.0) * 0.6);
    color = vec4(lit + uEmissive, uColor.a);
}"""

        const val BACK_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
out float vUp;
void main() { vUp = aPos.y * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }"""

        const val BACK_FS = """#version 300 es
precision mediump float;
uniform vec3 uTop;
uniform vec3 uBottom;
in float vUp;
out vec4 color;
void main() { color = vec4(mix(uBottom, uTop, vUp), 1.0); }"""

        const val FLAT_VS = """#version 300 es
uniform mat4 uViewProj;
uniform mat4 uModel;
uniform float uScale;
uniform float uPointSize;
uniform float uReach;  // Studio: the distance to what is looked at; lines beyond it fade (0 = off)
out float vFade;
layout(location = 0) in vec3 aPos;
void main() {
    gl_Position = uViewProj * uModel * vec4(aPos * uScale, 1.0);
    gl_PointSize = uPointSize;
    vFade = uReach > 0.0 ? 1.0 - 0.6 * smoothstep(1.9, 4.0, gl_Position.w / uReach) : 1.0;
}"""

        const val FLAT_FS = """#version 300 es
precision mediump float;
uniform vec4 uColor;
in float vFade;
out vec4 color;
void main() { color = vec4(uColor.rgb, uColor.a * vFade); }"""
    }
}

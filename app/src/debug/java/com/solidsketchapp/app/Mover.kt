package com.solidsketchapp.app

import android.opengl.GLES30
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The Move/Rotate gizmo of the native Editor (milestone 6, step 6.3), ported from the web build v27
 * (reference/solidsketch_v27.html: MVX, moveTargetBase, withGizmo, deltaMatrix, liveTarget, hitMoveGizmo, rotAngleAt,
 * planePointAt, snapDist, snapAngle, snapMoveToCentre, beginGizmoRelocate, moveGizmoRelocate, syncMoveGizmo): three
 * arrows (move along X / Y / Z, 0.1 mm steps), three arcs (turn about an axis, 1° steps and 15° nearby), the white
 * centre and three small squares (slide in a plane), all in dp sizes scaled to the screen like the web build's pixels.
 * A moved centre clicks onto circle centres within 18 dp. The relocated gizmo (the relocate dot under it) is the pivot
 * every turn goes about. A session is one undo step (the Editor records it); the drawn body follows by a matrix while
 * dragging and the real move is made on release. Screen points are dp, camera [cam] is SsView's array (kept up to date
 * by the Editor).
 */
class Mover(private val cam: DoubleArray) {
    /** What the gizmo stands on (web: moveTargetBase): a body's box centre and the world axes (or a relocated gizmo);
     *  step 6.5: the active sketch ([kind] SKETCH, its plane's axes) or one circle of it (CIRCLE; [circle] its id);
     *  step 6.6: one face of the body (FACE; [face] its number, [planar] whether it is flat). */
    class Target(val body: Extruder.Body?, val center: DoubleArray, val axes: Array<DoubleArray>, val radius: Double,
                 val diag: Double, val relocated: Boolean, val kind: Int = BODY, val circle: Int = 0, val face: Int = -1,
                 val planar: Boolean = true)

    /** A relocated gizmo (web: S.moveGizmo), for the body with this id, or one face of it ([face] >= 0; web gizmoKey). */
    class Gizmo(val bodyId: Int, val center: DoubleArray, val axes: Array<DoubleArray>, val face: Int = -1)

    /** A handle under the finger (web: hitMoveGizmo): mode, axis [k], or the plane [pair] (null: the centre). */
    class Handle(val mode: Int, val k: Int = 0, val pair: IntArray? = null)

    /** A move session (web: MV): one undo step, from the bodies as they were before it. */
    class Session(val target: Target, val before: List<Extruder.Body>, val mode: Int, val k: Int, val pair: IntArray?,
                  val copy: Boolean) {
        var value = 0.0
        var du = 0.0
        var dv = 0.0
        var raw = 0.0
        var p0 = 0.0
        var q0 = doubleArrayOf(0.0, 0.0)
        var prev = 0.0
        var a0 = 0.0
        var drag = false
        var invalid = false
        var copyBody: Extruder.Body? = null  // the copy this session made (web: MV.copyId), kept when it is redone
        var good: DoubleArray? = null         // value, du, dv, raw of the last valid result (web: MV.valid)
        val host get() = target.body!!          // a body session's body
        var planeBefore: SketchPlane? = null    // a sketch or circle session: the plane (web: MV.planeBefore)
        var circleBefore: DoubleArray? = null   // a circle session: its centre u, v and radius before
        /** Owner 6.6g: a flat face turned about its own normal is a twist (3ds Max Twist): the twist already on the face
         *  (degrees) and the body's length along the normal (mm); null for any other session. */
        var twist: DoubleArray? = null
    }

    /** Owner 6.6g: the twist label, "785° · 2.18 turns · 1 turn / 810 mm" (the total angle; the drag's own part in
     *  brackets when the face was twisted before). */
    fun twistText(s: Session, value: Double = s.value): String? {
        val tw = s.twist ?: return null
        val total = tw[0] + value
        val head = if (abs(tw[0]) > 1e-9) "${num(total)}° (${if (value >= 0) "+" else ""}${num(value)}°)" else "${num(total)}°"
        if (abs(total) < 1e-9 || !(tw[1] > 0)) return head
        val turns = abs(total) / 360
        return "$head · ${String.format(java.util.Locale.US, "%.2f", turns)} turns · 1 turn / ${SketchTools.fmtDim(360 * tw[1] / abs(total))}"
    }

    var gizmo: Gizmo? = null
    var copy = false            // web: S.moveCopy
    var session: Session? = null
    var snapAt: DoubleArray? = null  // web: mvSnapAt, the orange dot where a move clicked on
    private var reloc: Reloc? = null
    /** An arrow's steps in one mm: 10 (0.1 mm); Clay takes finer ones the nearer the view is. */
    var perMm = 10.0

    private class Reloc(val bodyId: Int, val face: Int, val center: DoubleArray, val axes: Array<DoubleArray>, val t: Target,
                        val snaps: List<DoubleArray>, val circ: List<DoubleArray>, val q0: DoubleArray)

    val relocating get() = reloc != null

    /** web moveTargetBase (a body) with withGizmo. */
    fun target(b: Extruder.Body): Target {
        val bb = b.bounds
        val diag = hypot(hypot(bb[3] - bb[0], bb[4] - bb[1]), bb[5] - bb[2]).takeIf { it > 0 } ?: 1.0
        val g = gizmo
        if (g != null && (g.bodyId != b.id || g.face >= 0)) gizmo = null
        val c = DoubleArray(3) { (bb[it] + bb[3 + it]) / 2 }
        val axes = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))
        val gg = gizmo
        return if (gg != null) Target(b, gg.center.copyOf(), Array(3) { gg.axes[it].copyOf() }, diag / 2, diag, true)
        else Target(b, c, axes, diag / 2, diag, false)
    }

    /** web withGizmo for a face target (step 6.6): the relocated gizmo when it belongs to this face, else none. */
    fun withGizmo(t: Target): Target {
        val g = gizmo ?: return t
        if (g.bodyId != t.body?.id || g.face != t.face) { gizmo = null; return t }
        return Target(t.body, g.center.copyOf(), Array(3) { g.axes[it].copyOf() }, t.radius, t.diag, true, t.kind, t.circle,
                      t.face, t.planar)
    }

    /** web liveTarget: the session's start frame carried along by the current move, or the gizmo as it stands. */
    fun live(b: Extruder.Body): Target = live(target(b))

    fun live(base: Target): Target {
        val s = session ?: return base
        val t = s.target
        val m = matrix(s)
        val c = SsMove.apply(m, t.center)
        val axes = Array(3) { i -> norm(sub(SsMove.apply(m, add(t.center, t.axes[i])), c)) }
        return Target(t.body, c, axes, t.radius, t.diag, t.relocated, t.kind, t.circle, t.face, t.planar)
    }

    fun identity(s: Session) = if (s.mode == PLANE) hypot(s.du, s.dv) < 1e-9 else abs(s.value) < 1e-9

    /** web deltaMatrix: the session's move or turn as a column-major 4x4. */
    fun matrix(s: Session): DoubleArray {
        val t = s.target
        return when (s.mode) {
            ROT -> SsMove.rotation(t.axes[s.k], s.value, t.center)
            PLANE -> {
                val pr = s.pair ?: intArrayOf(0, 1)
                val u = t.axes[pr[0]]
                val v = t.axes[pr[1]]
                SsMove.translation(DoubleArray(3) { u[it] * s.du + v[it] * s.dv })
            }
            else -> SsMove.translation(DoubleArray(3) { t.axes[s.k][it] * s.value })
        }
    }

    /** web mvFit / fitWpp: world units per dp of the gizmo, smaller for a small body (down to 56 of its 172 dp). */
    fun gizmoWpp(t: Target): Double {
        val wpp = SsView.worldPerPx(cam, t.center)
        val objPx = (if (t.kind == FACE) max(2 * t.radius, 0.25 * t.diag) else t.diag) / wpp
        val fMin = min(1.0, MIN_PX / REACH)
        return wpp * max(fMin, min(1.0, HANDLE_FIT * objPx / REACH))
    }

    private fun project(p: DoubleArray): DoubleArray? = SsView.project(cam, p)

    private fun segDist(a: DoubleArray, b: DoubleArray, x: Double, y: Double): Double {
        val pa = project(a) ?: return Double.MAX_VALUE
        val pb = project(b) ?: return Double.MAX_VALUE
        val dx = pb[0] - pa[0]
        val dy = pb[1] - pa[1]
        val l2 = (dx * dx + dy * dy).takeIf { it > 0 } ?: 1.0
        val u = (((x - pa[0]) * dx + (y - pa[1]) * dy) / l2).coerceIn(0.0, 1.0)
        return hypot(pa[0] + dx * u - x, pa[1] + dy * u - y)
    }

    /** web hitMoveGizmo: the nearest handle under (x, y); each reaches [TOUCH] dp, the 48 dp touch rule (web: 12-17 px). */
    fun hit(t: Target, x: Double, y: Double): Handle? {
        val wpp = gizmoWpp(t)
        val c = t.center
        val ax = t.axes
        fun at(d: DoubleArray, k: Double) = DoubleArray(3) { c[it] + d[it] * k * wpp }
        var best: Handle? = null
        var bd = Double.MAX_VALUE
        fun consider(d: Double, h: Handle) { if (d < TOUCH && d < bd) { bd = d; best = h } }
        project(c)?.let { consider(hypot(it[0] - x, it[1] - y) - 3, Handle(PLANE)) }
        for (pr in PAIRS) project(DoubleArray(3) { c[it] + (ax[pr[0]][it] + ax[pr[1]][it]) * PQ * wpp })
            ?.let { consider(hypot(it[0] - x, it[1] - y) - 2, Handle(PLANE, 0, pr)) }
        for (k in 0..2) consider(segDist(at(ax[k], 12.0), at(ax[k], L + 12), x, y) - 4, Handle(AXIS, k))
        for (k in 0..2) {
            val e1 = ax[(k + 1) % 3]
            val e2 = ax[(k + 2) % 3]
            var dm = Double.MAX_VALUE
            for (i in 0..12) {
                val a = ARC0 + (ARC1 - ARC0) * i / 12
                val q = project(at(DoubleArray(3) { cos(a) * e1[it] + sin(a) * e2[it] }, R)) ?: continue
                dm = min(dm, hypot(q[0] - x, q[1] - y))
            }
            consider(dm, Handle(ROT, k))
        }
        return best
    }

    private fun viewDir(): DoubleArray {
        val eye = SsView.position(cam)
        return norm(DoubleArray(3) { cam[it] - eye[it] })
    }

    /** Where the ray meets the plane (origin, u, v, n) in front of the eye: u and v there, or null (web: planeHit2D). */
    private fun planeHit2D(o: DoubleArray, u: DoubleArray, v: DoubleArray, n: DoubleArray, ray: DoubleArray): DoubleArray? {
        val d = doubleArrayOf(ray[3], ray[4], ray[5])
        val den = dot(d, n)
        if (abs(den) < 1e-12) return null
        val tt = dot(sub(o, ray), n) / den
        if (!(tt > 0)) return null
        val p = DoubleArray(3) { ray[it] + d[it] * tt - o[it] }
        return doubleArrayOf(dot(p, u), dot(p, v))
    }

    /** web axisParam: the point of the axis line nearest to the ray, as a distance along it from [center]. */
    private fun axisParam(ray: DoubleArray, center: DoubleArray, n: DoubleArray): Double {
        val w0 = sub(ray, center)
        val d = doubleArrayOf(ray[3], ray[4], ray[5])
        val b = dot(d, n)
        val dd = dot(w0, d)
        val e = dot(w0, n)
        val den = 1 - b * b
        return if (abs(den) < 1e-9) e else (e - b * dd) / den
    }

    /** [axisParam] for other tools (owner, 6.5b: the mirror plane's arrow). */
    fun along(ray: DoubleArray, center: DoubleArray, n: DoubleArray) = axisParam(ray, center, n)

    /** One gizmo-style arrow from [c] along unit [d] (owner, 6.5b: the mirror plane's arrow), [L] dp long. */
    fun arrow(c: DoubleArray, d: DoubleArray, color: Int, alpha: Float = 0.96f): EditorRenderer.Batch {
        val wpp = SsView.worldPerPx(cam, c)
        val view = viewDir()
        val tri = ArrayList<DoubleArray>()
        fun at(f: Double) = DoubleArray(3) { c[it] + d[it] * f * wpp }
        band(tri, at(0.0), at(L), 4.2 * wpp, view)
        cone(tri, at(L - 1), d, 14 * wpp, 6.2 * wpp, view)
        return EditorRenderer.Batch(GLES30.GL_TRIANGLES, color, tris(tri), alpha = alpha)
    }

    /** web rotAngleAt: the finger's angle about axis k, on the ring's plane when it faces the eye, else on screen. */
    private fun rotAngleAt(t: Target, k: Int, x: Double, y: Double, ray: DoubleArray): Double {
        val n = t.axes[k]
        val d = viewDir()
        if (abs(dot(d, n)) > 0.3) {
            planeHit2D(t.center, t.axes[(k + 1) % 3], t.axes[(k + 2) % 3], n, ray)?.let { return Math.toDegrees(atan2(it[1], it[0])) }
        }
        val p = project(t.center) ?: return 0.0
        val toward = if (dot(d, n) < 0) 1 else -1
        return toward * Math.toDegrees(atan2(-(y - p[1]), x - p[0]))
    }

    /** web planePointAt: the finger in the gizmo's (u, v) plane; edge-on, it moves in the screen's plane instead. */
    private fun planePointAt(t: Target, ray: DoubleArray, pair: IntArray?): DoubleArray? {
        val pr = pair ?: intArrayOf(0, 1)
        val u = t.axes[pr[0]]
        val v = t.axes[pr[1]]
        val n = t.axes[3 - pr[0] - pr[1]]
        val d = viewDir()
        if (abs(dot(d, n)) > 0.25) planeHit2D(t.center, u, v, n, ray)?.let { return it }
        val right = norm(cross(d, doubleArrayOf(0.0, 0.0, 1.0)))
        val up = norm(cross(right, d))
        val q = planeHit2D(t.center, right, up, d, ray) ?: return null
        val w = DoubleArray(3) { right[it] * q[0] + up[it] * q[1] }
        return doubleArrayOf(dot(w, u), dot(w, v))
    }

    /** web beginMoveDrag (after startMoveSession): where the finger starts on the handle. */
    fun begin(s: Session, x: Double, y: Double) {
        s.drag = true
        val ray = SsView.ray(cam, x, y)
        val t = s.target
        when (s.mode) {
            AXIS -> s.p0 = axisParam(ray, t.center, t.axes[s.k])
            PLANE -> s.q0 = planePointAt(t, ray, s.pair) ?: doubleArrayOf(0.0, 0.0)
            else -> { s.prev = rotAngleAt(t, s.k, x, y, ray); s.a0 = s.prev }
        }
    }

    /** web moveMoveDrag: the new value under the finger, snapped; a move clicks onto a centre in [centres]. */
    fun drag(s: Session, x: Double, y: Double, centres: List<DoubleArray>) {
        val t = s.target
        val ray = SsView.ray(cam, x, y)
        when (s.mode) {
            AXIS -> s.value = Math.round((axisParam(ray, t.center, t.axes[s.k]) - s.p0) * perMm) / perMm
            PLANE -> {
                val q = planePointAt(t, ray, s.pair) ?: return
                s.du = snapDist(q[0] - s.q0[0])
                s.dv = snapDist(q[1] - s.q0[1])
            }
            else -> {
                val a = rotAngleAt(t, s.k, x, y, ray)
                var d = a - s.prev
                while (d > 180) d -= 360
                while (d < -180) d += 360
                s.prev = a
                s.raw += d
                s.value = snapAngle(s.raw)
            }
        }
        if (s.mode != ROT) snapToCentre(s, centres)
    }

    /** web snapMoveToCentre: while moving, the moved centre clicks onto a nearby centre (within 18 dp on screen). */
    private fun snapToCentre(s: Session, centres: List<DoubleArray>) {
        snapAt = null
        val t = s.target
        val pc = project(SsMove.apply(matrix(s), t.center)) ?: return
        var best: DoubleArray? = null
        var bd = Double.MAX_VALUE
        for (w in centres) {
            val p = project(w) ?: continue
            val d = hypot(p[0] - pc[0], p[1] - pc[1])
            if (d < 18 && d < bd) { bd = d; best = w }
        }
        val w = best ?: return
        val d = sub(w, t.center)
        if (s.mode == PLANE) {
            val pr = s.pair ?: intArrayOf(0, 1)
            s.du = dot(d, t.axes[pr[0]])
            s.dv = dot(d, t.axes[pr[1]])
        } else {
            val a = t.axes[s.k]
            val v = dot(d, a)
            val off = len(DoubleArray(3) { d[it] - v * a[it] })
            if (off > 1e-6 * max(1.0, len(d)) && bd > 10) return
            s.value = v
        }
        snapAt = w.copyOf()
    }

    /** web beginGizmoRelocate (the relocate dot: the centre slides): [snaps] corners, edge middles and face centres,
     *  [circ] circle centres (they win). */
    fun beginRelocate(base: Target, x: Double, y: Double, snaps: List<DoubleArray>, circ: List<DoubleArray>): Boolean {
        val b = base.body ?: return false
        val t = live(base)
        val q0 = planePointAt(t, SsView.ray(cam, x, y), null) ?: doubleArrayOf(0.0, 0.0)
        reloc = Reloc(b.id, t.face, t.center.copyOf(), Array(3) { t.axes[it].copyOf() }, t, snaps, circ, q0)
        return true
    }

    /** web moveGizmoRelocate, mode 'plane': a circle centre within 26 dp, else a snap point within 20 dp, else the point
     *  of the body under the finger, else the gizmo's plane. */
    fun moveRelocate(x: Double, y: Double) {
        val r = reloc ?: return
        var center = r.center.copyOf()
        var best: DoubleArray? = null
        var bd = Double.MAX_VALUE
        for (q in r.circ) {
            val p = project(q) ?: continue
            val d = hypot(p[0] - x, p[1] - y)
            if (d < 26 && d < bd) { bd = d; best = q }
        }
        if (best == null) for (q in r.snaps) {
            val p = project(q) ?: continue
            val d = hypot(p[0] - x, p[1] - y)
            if (d < 20 && d < bd) { bd = d; best = q }
        }
        val ray = SsView.ray(cam, x, y)
        if (best != null) { center = best.copyOf(); snapAt = best.copyOf() }
        else if (snapAt != null) snapAt = null
        else {
            val h = r.t.body?.let { SsFaces.pick(it.mesh, ray) }
            if (h != null) center = DoubleArray(3) { ray[it] + ray[3 + it] * h[1] }
            else planePointAt(r.t, ray, null)?.let { q ->
                val u = r.t.axes[0]
                val v = r.t.axes[1]
                val du = q[0] - r.q0[0]
                val dv = q[1] - r.q0[1]
                center = DoubleArray(3) { center[it] + u[it] * du + v[it] * dv }
            }
        }
        gizmo = Gizmo(r.bodyId, center, r.axes, r.face)
    }

    /** Ends the relocation; true if it snapped onto a point. */
    fun endRelocate(): Boolean {
        reloc = null
        val snapped = snapAt != null
        snapAt = null
        return snapped
    }

    /** After a move with a relocated gizmo it stays where it was put, carried along (web: applyMove finalize). */
    fun carryGizmo(s: Session, newBodyId: Int, newFace: Int = -1) {
        val t = s.target
        if (!t.relocated) return
        val m = matrix(s)
        val c = SsMove.apply(m, t.center)
        gizmo = Gizmo(newBodyId, c, Array(3) { i -> norm(sub(SsMove.apply(m, add(t.center, t.axes[i])), c)) }, newFace)
    }

    /**
     * The gizmo as drawn (web: MVX meshes, all depthTest false), in world coordinates: arrows, arcs with their tips, the
     * centre, the plane squares; while dragging the dashed guide (axis line or big ring) and the swept band, and the
     * orange dot where it snapped.
     */
    fun batches(t: Target): List<EditorRenderer.Batch> {
        val out = mutableListOf<EditorRenderer.Batch>()
        val wpp = gizmoWpp(t)
        val c = t.center
        val ax = t.axes
        val view = viewDir()
        val s = session
        val dragging = s != null && s.drag
        // the web build's light theme: X red, Y green, Z blue
        for (pr in PAIRS) {
            val col = mix(COLS[pr[0]], COLS[pr[1]])
            val active = s != null && s.mode == PLANE && s.pair != null && s.pair[0] == pr[0] && s.pair[1] == pr[1]
            val q = DoubleArray(3) { c[it] + (ax[pr[0]][it] + ax[pr[1]][it]) * PQ * wpp }
            val h = 5.5 * wpp
            val a = ax[pr[0]]
            val b = ax[pr[1]]
            val corner = { su: Int, sv: Int -> DoubleArray(3) { q[it] + (su * a[it] + sv * b[it]) * h } }
            out.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, col, tris(listOf(corner(-1, -1), corner(1, -1), corner(1, 1),
                corner(-1, -1), corner(1, 1), corner(-1, 1))), alpha = if (dragging && !active) 0.2f else 0.85f))
        }
        for (k in 0..2) {
            val alpha = if (dragging && s!!.mode != PLANE && s.k != k) 0.22f else 0.96f
            val tri = ArrayList<DoubleArray>()
            val d = ax[k]
            fun at(f: Double) = DoubleArray(3) { c[it] + d[it] * f * wpp }
            band(tri, at(16.0), at(L), 4.2 * wpp, view)
            cone(tri, at(L - 1), d, 14 * wpp, 6.2 * wpp, view)
            val e1 = ax[(k + 1) % 3]
            val e2 = ax[(k + 2) % 3]
            fun on(a: Double) = DoubleArray(3) { c[it] + R * wpp * (cos(a) * e1[it] + sin(a) * e2[it]) }
            for (i in 0 until 28) band(tri, on(ARC0 + (ARC1 - ARC0) * i / 28), on(ARC0 + (ARC1 - ARC0) * (i + 1) / 28), 5.2 * wpp, view)
            for ((a, dir) in listOf(ARC1 to -1, ARC0 to 1)) {
                val th = a + dir * PI / 2
                val dd = DoubleArray(3) { -sin(th) * e1[it] + cos(th) * e2[it] }  // web: the cone's +Y turned by th
                val p = on(a)
                cone(tri, DoubleArray(3) { p[it] - dd[it] * 5 * wpp }, dd, 10 * wpp, 5 * wpp, view)
            }
            out.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, COLS[k], tris(tri), alpha = alpha))
        }
        val disk = ArrayList<DoubleArray>()
        val right = norm(cross(view, doubleArrayOf(0.0, 0.0, 1.0)).let { if (len(it) < 1e-9) doubleArrayOf(1.0, 0.0, 0.0) else it })
        val up = norm(cross(right, view))
        for (i in 0 until 16) {
            val a0 = 2 * PI * i / 16
            val a1 = 2 * PI * (i + 1) / 16
            disk.add(c)
            disk.add(DoubleArray(3) { c[it] + 5.5 * wpp * (cos(a0) * right[it] + sin(a0) * up[it]) })
            disk.add(DoubleArray(3) { c[it] + 5.5 * wpp * (cos(a1) * right[it] + sin(a1) * up[it]) })
        }
        out.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, if (relocating) RELOCATING else 0xffffff, tris(disk),
            alpha = if (dragging && s!!.mode != PLANE) 0.35f else 0.96f))
        if (s != null && (s.drag || !identity(s))) out.addAll(guides(s, t, wpp))
        snapAt?.let { out.add(EditorRenderer.Batch(GLES30.GL_POINTS, SNAP, it.map { v -> v.toFloat() }.toFloatArray(), size = 16f)) }
        return out
    }

    /** web syncMoveGizmo: the dashed axis line, or the big dashed ring with the swept band (blue). */
    private fun guides(s: Session, live: Target, wpp: Double): List<EditorRenderer.Batch> {
        val t0 = s.target
        val dash = ArrayList<Float>()
        fun dashed(pts: List<DoubleArray>) {
            var on = true
            var left = 6 * wpp
            for (i in 1 until pts.size) {
                var a = pts[i - 1]
                val b = pts[i]
                var rest = len(sub(b, a))
                val dir = norm(sub(b, a))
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
        }
        val out = mutableListOf<EditorRenderer.Batch>()
        if (s.mode == ROT) {
            val e1 = t0.axes[(s.k + 1) % 3]
            val e2 = t0.axes[(s.k + 2) % 3]
            val c = t0.center
            val rw = max(t0.radius * 1.05, 46 * wpp)
            fun on(a: Double, r: Double = rw) = DoubleArray(3) { c[it] + r * (cos(a) * e1[it] + sin(a) * e2[it]) }
            dashed((0..96).map { on(2 * PI * it / 96) })
            val a0 = Math.toRadians(s.a0)
            val sweep = Math.toRadians(s.value)
            if (abs(sweep) > 1e-6) {
                val n = max(8, (abs(s.value) / 3).roundToInt())
                val from = if (sweep > 0) a0 else a0 + sweep
                val band = ArrayList<DoubleArray>()
                for (i in 0 until n) {
                    val a = from + abs(sweep) * i / n
                    val b = from + abs(sweep) * (i + 1) / n
                    val p = listOf(on(a, rw - 2.2 * wpp), on(a, rw + 2.2 * wpp), on(b, rw + 2.2 * wpp), on(b, rw - 2.2 * wpp))
                    band.addAll(listOf(p[0], p[1], p[2], p[0], p[2], p[3]))
                }
                out.add(EditorRenderer.Batch(GLES30.GL_TRIANGLES, BAND, tris(band), alpha = 0.75f))
            }
        } else dashed(listOf(t0.center, live.center))
        out.add(0, EditorRenderer.Batch(GLES30.GL_LINES, GUIDE, dash.toFloatArray()))
        return out
    }

    /** Value, du, dv a label shows for [s] ([MoveRules.applied]). */
    fun shown(s: Session): DoubleArray =
        MoveRules.applied(s.target.kind == FACE, s.invalid, doubleArrayOf(s.value, s.du, s.dv), s.good)

    /** web syncMoveGizmo: the value label's world anchor and text (null: none to show). */
    fun label(live: Target): Pair<DoubleArray, String>? {
        val s = session ?: return null
        if (!s.drag && identity(s)) return null
        val t0 = s.target
        val wpp = gizmoWpp(live)
        val v = shown(s)  // owner 6.6g: a face move's label is the value of the result on screen
        var text: String
        val anchor: DoubleArray
        if (s.mode == ROT) {
            val e1 = t0.axes[(s.k + 1) % 3]
            val e2 = t0.axes[(s.k + 2) % 3]
            val rw = max(t0.radius * 1.05, 46 * wpp)
            val a = Math.toRadians(s.a0 + s.value)
            anchor = DoubleArray(3) { t0.center[it] + rw * (cos(a) * e1[it] + sin(a) * e2[it]) }
            text = twistText(s, v[0]) ?: "${num(v[0])}°"
        } else {
            val d = if (s.mode == PLANE) hypot(v[1], v[2]) else abs(v[0])
            anchor = if (s.mode == AXIS) DoubleArray(3) { live.center[it] + live.axes[s.k][it] * (L + 18) * wpp } else live.center
            text = SketchTools.fmtDim(d)
        }
        if (s.copy) text += " · Copy"
        if (s.invalid) text += " · invalid"
        return anchor to text
    }

    companion object {
        const val BODY = 0     // target kinds
        const val SKETCH = 1
        const val CIRCLE = 2
        const val FACE = 3
        const val AXIS = 0
        const val PLANE = 1
        const val ROT = 2
        // the web build's MVX sizes, in its pixels (dp here)
        const val R = 38.0
        const val L = 66.0
        const val ARC0 = 0.24
        const val ARC1 = 1.2
        const val PQ = 24.0
        const val REACH = 2 * (L + 20)   // web mvFit: the gizmo spreads both ways from its centre
        const val MIN_PX = 56.0
        const val HANDLE_FIT = 0.8
        const val TOUCH = 24.0           // 48 dp touch targets (owner rule); the web build reaches 12-17 px
        val PAIRS = arrayOf(intArrayOf(0, 1), intArrayOf(1, 2), intArrayOf(0, 2))
        val COLS = intArrayOf(0xd9605f, 0x67bd6b, 0x5c9eed)
        const val GUIDE = 0x3a3f4a
        const val BAND = 0x2f6fed
        const val SNAP = 0xff9a2e
        const val RELOCATING = 0xf29a2e

        /** web snapDist: 0.1 mm steps. */
        fun snapDist(v: Double) = Math.round(v * 10) / 10.0

        /** web snapAngle: whole degrees, and the 15° step when within 2.5° of it. */
        fun snapAngle(raw: Double): Double {
            var r = Math.round(raw).toDouble()
            val m = Math.round(raw / 15) * 15.0
            if (abs(raw - m) < 2.5) r = m
            return r
        }

        /** A number as the web build prints it (no trailing zeros). */
        fun num(v: Double): String =
            java.math.BigDecimal(v).setScale(6, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

        fun sub(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] - b[it] }
        fun add(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] + b[it] }
        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        fun cross(a: DoubleArray, b: DoubleArray) =
            doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun len(a: DoubleArray) = sqrt(dot(a, a))
        fun norm(a: DoubleArray): DoubleArray {
            val l = len(a)
            return if (l > 0) DoubleArray(3) { a[it] / l } else a.copyOf()
        }

        private fun mix(a: Int, b: Int): Int {
            fun ch(c: Int, s: Int) = (c shr s) and 255
            return (((ch(a, 16) + ch(b, 16)) / 2) shl 16) or (((ch(a, 8) + ch(b, 8)) / 2) shl 8) or ((ch(a, 0) + ch(b, 0)) / 2)
        }

        private fun tris(pts: List<DoubleArray>): FloatArray {
            val out = FloatArray(pts.size * 3)
            for ((i, p) in pts.withIndex()) for (k in 0..2) out[i * 3 + k] = p[k].toFloat()
            return out
        }

        /** A band from a to b, [w] wide, facing the eye (a flat-coloured shaft or arc, as the web build's unlit meshes). */
        private fun band(out: MutableList<DoubleArray>, a: DoubleArray, b: DoubleArray, w: Double, view: DoubleArray) {
            val s = cross(sub(b, a), view)
            val l = len(s)
            if (!(l > 0)) return
            val h = DoubleArray(3) { s[it] / l * w / 2 }
            val p = listOf(sub(a, h), add(a, h), add(b, h), sub(b, h))
            out.addAll(listOf(p[0], p[1], p[2], p[0], p[2], p[3]))
        }

        /** A cone seen from the side: base centre [base], pointing along unit [d], [h] long, base radius [r]. */
        private fun cone(out: MutableList<DoubleArray>, base: DoubleArray, d: DoubleArray, h: Double, r: Double, view: DoubleArray) {
            val s0 = cross(d, view)
            val l = len(s0)
            val s = if (l > 1e-9) DoubleArray(3) { s0[it] / l * r } else return
            out.addAll(listOf(sub(base, s), add(base, s), DoubleArray(3) { base[it] + d[it] * h }))
        }
    }
}

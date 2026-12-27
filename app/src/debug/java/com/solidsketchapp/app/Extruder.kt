package com.solidsketchapp.app

import android.content.Context
import android.opengl.GLES30
import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * The Editor's bodies and the Extrude tool (milestone 5, step 5.5), as in the web build (reference/solidsketch_v25.html:
 * gizmoTarget, syncGizmo, hitGizmo, axisParam, beginGizmo/moveGizmo, applySession, endSession, extrudeLineRegions,
 * dirChip, PALETTE): a blue double arrow on the selected region; drag it to extrude (0.1 mm steps), let go and the
 * result is built; drag again or tap the height to type it; a tap on empty space keeps the result and consumes the
 * sketch. Direction: front / back / both (web dirChip).
 *
 * Modes (owner decision 2026-10-20): Auto is the web build's rule on a sketch plane (the extrusion cuts every body it
 * passes through, otherwise it is a new body); New body, Add (joins the bodies it overlaps) and Cut (cuts them, and
 * nothing happens if it reaches none) force one result. On a body face (step 5.7, web: Auto on a face) Auto cuts when the
 * extrusion goes into a body and otherwise joins the face's body. While the arrow is dragged only the prism is drawn; the
 * booleans run once on release, on a worker thread with Cancel (BooleanJob: Manifold first, CGAL fallback), and a
 * failure leaves the bodies as they were.
 */
class Extruder(private val context: Context, private val toast: (String) -> Unit, private val changed: () -> Unit) {
    /** A solid in the Editor; [tris] (x,y,z,nx,ny,nz per corner) and [edges] are made once, off the UI thread. */
    class Body private constructor(val id: Int, val name: String, val color: Int, val mesh: Long,
                                   /** Hidden in the Items list (step 6.7, web: b.hidden): not drawn, never picked. */
                                   val hidden: Boolean, src: Body?,
                                   /** M10 K2 (MAPPING section 2, no bake): the Sky ops evaluated on top of [mesh], which is the
                                    *  base every normal command edits; empty = no Sky. */
                                   val sky: List<com.solidsketchapp.app.sky.SkyOp> = emptyList(),
                                   /** M10 K2 (MAPPING section 6): the Extrude direction it was made with, or null. */
                                   val extrudeDir: DoubleArray? = null,
                                   /** docs/CLAY.md: the control cage it was shaped with, or null. */
                                   val clay: Clay? = null) {
        constructor(id: Int, name: String, color: Int, mesh: Long) : this(id, name, color, mesh, false, null)
        constructor(id: Int, name: String, color: Int, mesh: Long, sky: List<com.solidsketchapp.app.sky.SkyOp>, extrudeDir: DoubleArray?) :
            this(id, name, color, mesh, false, null, sky, extrudeDir)
        /** M10 K2: per shown triangle, the base triangle it lies on (null: no Sky, or its evaluation failed). */
        val skyParent: IntArray? = src?.skyParent ?: if (sky.isEmpty()) null else com.solidsketchapp.app.sky.SkyCache.with(mesh, sky) { it.parent }
        private val shownTris: FloatArray? = src?.shownTris
            ?: if (skyParent == null) null else com.solidsketchapp.app.sky.SkyCache.with(mesh, sky) { SsNative.renderData(it.shown, CREASE) }
        /** What is drawn: the shown mesh (base + Sky ops) or the body itself. */
        val tris: FloatArray = src?.tris ?: shownTris ?: SsNative.renderData(mesh, if (color == MatRules.GLOW || color == MatRules.DARK) 180.0 else CREASE) ?: FloatArray(0)
        // step 6.2: the web build v27's faces (whole smooth surfaces) and edges, worked out here (on the worker for a
        // new result), so a tap finds them ready. M10 K2: faces and chains are the base's (commands edit the base)
        val faces: IntArray = src?.faces ?: SsFaces.triFaces(mesh)
        /** M10 K2: the base face of each drawn triangle (= [faces] without Sky). */
        val drawnFaces: IntArray = src?.drawnFaces ?: skyParent?.let { p -> IntArray(p.size) { if (p[it] < 0) -1 else faces[p[it]] } }  /* K4: -1 = only in a slicer result */ ?: faces
        val edges: FloatArray = src?.edges
            ?: (if (skyParent == null) null else com.solidsketchapp.app.sky.SkyCache.with(mesh, sky) { SsFaces.featureEdges(it.shown) })
            ?: SsFaces.featureEdges(mesh)
        /** Studio view's wires, worked out when first shown (a Sky body's from its drawn triangles). */
        val wires: FloatArray by lazy { (if (skyParent == null) SsSketch.wireData(mesh) else null) ?: SceneRules.meshEdges(tris) }
        /** The radius of a light body's thickest part (its normals are as long as its width there): the middle one of its
         *  triangles' tightest bends. */
        val lightRadius: Double by lazy { SceneRules.lightRadius(tris) }
        /** Total length of [edges] (owner 2026-11-17: the renderer fades crowded edge lines). */
        val edgeLength: Double by lazy {
            var l = 0.0
            for (i in 0 until edges.size / 6) l += Math.sqrt(((0..2).sumOf { val q = (edges[i * 6 + 3 + it] - edges[i * 6 + it]).toDouble(); q * q }))
            l
        }
        /** The same body hidden or shown (web: { ...b, hidden }): a new record sharing the mesh, so an undo step taken
         *  before keeps the body as it was then. */
        fun withHidden(h: Boolean) = Body(id, name, color, mesh, h, this, sky, extrudeDir, clay)
        /** The same body with the cage [c] (null: none). */
        fun withClay(c: Clay?) = if (c == null && clay == null) this else Body(id, name, color, mesh, hidden, this, sky, extrudeDir, c)
        /** Owner 6.6h: the same body drawn in another colour (the Bend tool's red refusal), sharing everything. */
        fun withColor(c: Int) = Body(id, name, c, mesh, hidden, this, sky, extrudeDir, clay)
        /** M10 K2: the same base with other Sky ops (a Sky step). */
        fun withSky(ops: List<com.solidsketchapp.app.sky.SkyOp>) = Body(id, name, color, mesh, hidden, null, ops, extrudeDir)
        /** M10 K2: a normal edit's new base, with this body's Sky ops (evaluated again on it) and Extrude direction. */
        fun carryTo(b: Body) = if (sky.isEmpty() && extrudeDir == null || b.sky.isNotEmpty()) b
            else Body(b.id, b.name, b.color, b.mesh, b.hidden, null, sky, b.extrudeDir ?: extrudeDir, if (sky.isEmpty()) b.clay else null)
        /** The edges to pick (web: edgeChains): face a, face b, closed, length, then x, y, z per point. M10 K2: a Sky body's
         *  chains are the base's (ids for commands) with their points moved into the shown space (where they are seen). */
        val chains: List<DoubleArray> by lazy {
            val base = (0 until SsFaces.chainCount(mesh)).map { SsFaces.chain(mesh, it)!! }
            if (skyParent == null) base else base.map { c ->
                val pts = com.solidsketchapp.app.sky.SsSky.forward(mesh, com.solidsketchapp.app.sky.SkyOp.pack(sky), c.copyOfRange(4, c.size))
                c.copyOf().also { pts.copyInto(it, 4) }
            }
        }
        /** Face [f]'s triangles as [tris] has them (x, y, z, nx, ny, nz per corner). */
        fun faceTris(f: Int): FloatArray {
            val n = drawnFaces.count { it == f }
            val out = FloatArray(n * 18)
            var k = 0
            for (t in drawnFaces.indices) if (drawnFaces[t] == f) { tris.copyInto(out, k, t * 18, t * 18 + 18); k += 18 }
            return out
        }
        /** Centres of its round edges (web: circleCentres): every closed edge whose points lie on a circle, and the
         *  middle of every round face's axis (web: xtAxisCentres). Step 6.3: a move clicks onto them. */
        val circleCentres: List<DoubleArray> by lazy {
            val out = ArrayList<DoubleArray>()
            for (c in chains) {
                val n = (c.size - 4) / 3
                if (c[2] != 1.0 || n < 8) continue
                val m = DoubleArray(3) { k -> (0 until n).sumOf { c[4 + 3 * it + k] } / n }
                val r = (0 until n).map { i -> sqrt((0..2).sumOf { k -> (c[4 + 3 * i + k] - m[k]).let { it * it } }) }
                val mean = r.average()
                if (mean > 0 && r.all { abs(it - mean) <= 1e-3 * mean }) out.add(m)
            }
            for (f in 0 until (faces.maxOrNull() ?: -1) + 1)
                SsFaces.faceCylinder(mesh, f)?.let { out.add(doubleArrayOf(it[1], it[2], it[3])) }
            out
        }
        /** Its round edges as circles (web: circleCentres' p, n, r; step 6.6, the gizmo on a round flat face's centre):
         *  centre x, y, z, unit normal x, y, z, mean radius. */
        val roundEdges: List<DoubleArray> by lazy {
            val out = ArrayList<DoubleArray>()
            for (c in chains) {
                val n = (c.size - 4) / 3
                if (c[2] != 1.0 || n < 8) continue
                val p = { i: Int, k: Int -> c[4 + 3 * (i % n) + k] }
                val m = DoubleArray(3) { k -> (0 until n).sumOf { p(it, k) } / n }
                val r = (0 until n).map { i -> sqrt((0..2).sumOf { k -> (p(i, k) - m[k]).let { it * it } }) }
                val mean = r.average()
                if (!(mean > 0) || r.any { abs(it - mean) > 1e-3 * mean }) continue
                val nn = DoubleArray(3)
                for (i in 0 until n) {  // Newell
                    nn[0] += (p(i, 1) - p(i + 1, 1)) * (p(i, 2) + p(i + 1, 2))
                    nn[1] += (p(i, 2) - p(i + 1, 2)) * (p(i, 0) + p(i + 1, 0))
                    nn[2] += (p(i, 0) - p(i + 1, 0)) * (p(i, 1) + p(i + 1, 1))
                }
                val l = sqrt(nn[0] * nn[0] + nn[1] * nn[1] + nn[2] * nn[2])
                if (l > 0) out.add(doubleArrayOf(m[0], m[1], m[2], nn[0] / l, nn[1] / l, nn[2] / l, mean))
            }
            out
        }
        /** Corners, edge middles, flat face centres and the box middle (web: scaleSnapPoints; steps 6.3 and 6.4). */
        val snapPoints: List<DoubleArray> by lazy {
            val v = SsMove.snapPoints(mesh)
            (0 until v.size / 3).map { v.copyOfRange(it * 3, it * 3 + 3) }
        }
        /** The box round the body: min x, y, z, max x, y, z. */
        val bounds: DoubleArray by lazy {
            val b = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
            for (i in 0 until tris.size / 6) for (k in 0..2) {
                b[k] = min(b[k], tris[i * 6 + k].toDouble())
                b[3 + k] = max(b[3 + k], tris[i * 6 + k].toDouble())
            }
            b
        }
    }

    var bodies: List<Body> = emptyList()
        private set
    /** The bodies the Items list shows (step 6.7): drawn and picked. */
    val shown get() = ItemsRules.shown(bodies) { it.hidden }
    private var nextId = 1
    private var colorIdx = 0

    /** Step 7.2 (web S.nextId, S.colorIdx): the next body number and palette colour, as a .ss file stores them. */
    val counters: IntArray get() = synchronized(this) { intArrayOf(nextId, colorIdx) }

    /** Step 7.2 (web applyDoc): the counters a .ss file brought. */
    fun setCounters(next: Int, color: Int) = synchronized(this) { nextId = next; colorIdx = color }

    var mode = AUTO
    var direction = FRONT
    var height = 4.0  // web: S.height, used by Extrude / Extrude all

    /** The live extrusion (web: SESSION): its regions, where the arrow sits, and the bodies from before it. */
    class Session(val regions: List<SketchTools.Region>, val indices: List<Int>, val plane: DoubleArray,
                  val center: DoubleArray, val n: DoubleArray, val before: List<Body>, val host: Int? = null) {
        var value = 0.0       // signed height along n (web: SESSION.value)
        var dragging = false
        var t0 = 0.0          // axis parameter under the finger minus value, when the drag began
        var built = 0.0       // the value the bodies on screen were built for
        var didCut = false
        /** Per body of [before]: how far the extrusion goes to the front and to the back before it enters it (infinite:
         *  never); null until [startReach] has worked it out (step 5.8, the preview colour). */
        var reach: List<DoubleArray>? = null
        var reachStarted = false
    }
    var session: Session? = null
        private set
    var job: BooleanJob? = null
        private set
    val busy get() = job != null || working
    private var working = false
    private val main = Handler(Looper.getMainLooper())
    private var reachThread: Thread? = null

    /** Starts [s] (web: beginGizmo): from now on the bodies it was made with are its "before". */
    fun start(s: Session) {
        session = s
    }

    /** What the arrow acts on: these regions of the sketch, with the bodies as they are now (web: gizmoTarget). Not
     *  started yet: see [start]. */
    fun target(tools: SketchTools, indices: List<Int>, plane: SketchPlane): Session? {
        val regs = tools.regions()
        if (indices.isEmpty() || indices.any { it !in regs.indices }) return null
        val c = centroid(regs[indices[0]].loops[0])
        return Session(indices.map { regs[it] }, indices, plane.basis, plane.toWorld(c[0], c[1]), plane.normal, bodies,
            plane.bodyId)
    }

    /** The finger moved along the arrow: web moveGizmo, 0.1 mm steps. */
    fun drag(s: Session, ray: DoubleArray) {
        val raw = axisParam(ray, s.center, s.n) - s.t0
        s.value = (raw * 10).roundToLong() / 10.0
    }

    /** Offsets along the normal for a signed value: the sign says front or back (the arrow's drag, or the Extrude
     *  buttons with Direction: back), Direction: both puts half on each side (web: placeInFrame, mirror, sym). */
    fun span(v: Double): Pair<Double, Double> {
        val h = abs(v)
        return when {
            direction == BOTH -> -h / 2 to h / 2
            v < 0 -> -h to 0.0
            else -> 0.0 to h
        }
    }

    /**
     * Builds the result for the session's current value (web: applySession), from the bodies before the session:
     * prisms here, booleans on a worker. [done] runs on the UI thread when it is on screen (true) or failed (false).
     */
    fun apply(tools: SketchTools, s: Session, done: (Boolean) -> Unit = {}) {
        if (busy) return
        if (abs(s.value) < 1e-9) {
            show(s.before)
            s.built = 0.0
            done(true)
            return
        }
        val (from, to) = span(s.value)
        val prisms = ArrayList<Long>()
        for (i in s.indices) {
            val m = tools.extrudeRegion(i, s.plane, from, to)
            if (m == 0L) {
                prisms.forEach { SsNative.free(it) }
                toast("Could not extrude: ${SsNative.lastError()}")
                done(false)
                return
            }
            prisms.add(m)
        }
        val value = s.value
        val mode = this.mode
        working = true
        changed()
        Thread {
            val dir = DoubleArray(3) { s.n[it] * (if (s.value < 0 && direction != BOTH) -1.0 else 1.0) }  // M10 K2: the Extrude direction
            val r = try { build(s.before, prisms, mode, s.host, dir) } catch (e: Exception) { Outcome(null, e.message ?: "error") }
            main.post {
                working = false
                job = null
                if (session !== s) {  // cancelled meanwhile
                    r.bodies?.let { free(it, s.before) }
                    prisms.forEach { if (r.bodies?.any { b -> b.mesh == it } != true) SsNative.free(it) }
                    changed()
                    return@post
                }
                prisms.forEach { m -> if (r.bodies?.any { it.mesh == m } != true) SsNative.free(m) }
                val list = r.bodies
                if (list == null) {
                    show(s.before)
                    s.built = 0.0
                    toast(r.message)
                    done(false)
                } else {
                    show(list)
                    s.built = value
                    s.didCut = r.cut
                    if (r.message.isNotEmpty()) toast(r.message)
                    done(true)
                }
                changed()
            }
        }.start()
    }

    private class Outcome(val bodies: List<Body>?, val message: String, val cut: Boolean = false)

    /** On the worker: the bodies after adding the prisms to [before] in [mode]. Never changes [before] or the prisms;
     *  every other mesh it makes is either in the result or released. */
    private fun build(before: List<Body>, prisms: List<Long>, mode: Int, host: Int?, dir: DoubleArray? = null): Outcome {
        val made = ArrayList<Long>()
        fun op(a: Long, b: Long, o: Int): Long {
            val j = BooleanJob(context)
            main.post { if (working) job = j }
            val r = j.run(a, b, o)
            if (r.handle == 0L) throw BoolFailed(r.code, r.error)
            made.add(r.handle)
            return r.handle
        }
        fun overlaps(b: Body, p: Long): Boolean {
            if (!boxesMeet(b.tris, p)) return false
            val ix = op(b.mesh, p, SsNative.INTERSECT)
            return SsNative.volume(ix) > 1e-6 * maxOf(1e-12, SsNative.volume(p))
        }
        fun done(o: Outcome): Outcome {
            val keep = o.bodies?.map { it.mesh }?.toSet() ?: emptySet()
            for (m in made) if (m !in keep) SsNative.free(m)
            return o
        }
        try {
            if (mode == NEW) return done(Outcome(before + prisms.map { newBody(it, dir) }, ""))
            val found = before.filter { b -> prisms.any { overlaps(b, it) } }
            val onHost = before.firstOrNull { it.id == host }
            // Auto on a face that goes into no body: it grows the face's body (web: Auto on a face joins its host)
            val hit = if (found.isEmpty() && mode == AUTO && onHost != null) listOf(onHost) else found
            if (mode == ADD || (mode == AUTO && found.isEmpty() && onHost != null)) {
                if (hit.isEmpty()) return done(Outcome(before + prisms.map { newBody(it, dir) }, "Nothing to add to · made a new body"))
                var m = hit[0].mesh
                for (other in hit.drop(1)) m = op(m, other.mesh, SsNative.UNION)
                for (p in prisms) m = op(m, p, SsNative.UNION)
                val joined = hit[0].carryTo(Body(hit[0].id, hit[0].name, hit[0].color, m))  // M10 K2: its Sky ops stay
                return done(Outcome(before.filter { it !in hit.drop(1) }.map { if (it === hit[0]) joined else it },
                    "Added to ${names(hit)}"))
            }
            if (hit.isEmpty()) return done(if (mode == CUT) Outcome(null, "The extrusion reaches no body · nothing to cut")
                                           else Outcome(before + prisms.map { newBody(it, dir) }, ""))  // Auto: a new body
            val out = ArrayList<Body>()
            for (b in before) {
                if (b !in hit) { out.add(b); continue }
                var m = b.mesh
                for (p in prisms) m = op(m, p, SsNative.SUBTRACT)
                if (SsNative.volume(m) > 1e-9) out.add(b.carryTo(Body(b.id, b.name, b.color, m)))  // M10 K2: its Sky ops stay
                else if (mode == CUT) return done(Outcome(null, "Cut removed the whole body · try a smaller depth"))
            }
            return done(Outcome(out, if (mode == AUTO) "The extrusion goes through ${names(hit)} and cuts it"
                                     else "Cut into ${names(hit)}", cut = true))
        } catch (e: BoolFailed) {
            return done(Outcome(null, when (e.code) {
                SsNative.ERR_CANCELLED -> "Cancelled · the bodies are unchanged"
                SsNative.ERR_TIMEOUT -> "The operation took too long and was stopped · the bodies are unchanged"
                else -> "${e.text} · the bodies are unchanged"
            }))
        }
    }

    private class BoolFailed(val code: Int, val text: String) : Exception(text)

    private fun names(hit: List<Body>) = hit.joinToString(", ") { it.name }

    /** A new body named "[name] N" in the next colour (web: makeBodyRecord: "Mirror 3", "Copy 4"). Safe on a worker. */
    fun namedBody(mesh: Long, name: String): Body {
        val id = synchronized(this) { nextId++ }
        return Body(id, "$name $id", PALETTE[synchronized(this) { colorIdx++ } % PALETTE.size], mesh)
    }

    /** A new body in a given colour (Field line: Glow). Safe on a worker. */
    fun colouredBody(mesh: Long, name: String, color: Int): Body {
        val id = synchronized(this) { nextId++ }
        return Body(id, "$name $id", color, mesh)
    }

    /** A copy made by Move/Rotate with Copy (web: "Copy N", the next colour); [like] keeps a copy this session made
     *  already. Safe on a worker. */
    fun copyBody(mesh: Long, like: Body?): Body {
        if (like != null) return Body(like.id, like.name, like.color, mesh)
        val id = synchronized(this) { nextId++ }
        return Body(id, "Copy $id", PALETTE[synchronized(this) { colorIdx++ } % PALETTE.size], mesh)
    }

    private fun newBody(mesh: Long, dir: DoubleArray? = null): Body {
        val id = synchronized(this) { nextId++ }
        return Body(id, "Extrusion $id", PALETTE[synchronized(this) { colorIdx++ } % PALETTE.size], mesh, emptyList(), dir)  // M10 K2: keeps its Extrude direction
    }

    /** Quick reject before a boolean: the body's and the prism's bounding boxes do not meet. */
    private fun boxesMeet(tris: FloatArray, prism: Long): Boolean {
        val a = bounds(tris)
        val b = bounds(SsNative.renderData(prism, CREASE) ?: return true)
        return (0..2).all { a[it] <= b[3 + it] + 1e-6 && b[it] <= a[3 + it] + 1e-6 }
    }

    private fun bounds(tris: FloatArray): DoubleArray {
        val out = doubleArrayOf(1e300, 1e300, 1e300, -1e300, -1e300, -1e300)
        for (i in 0 until tris.size / 6) for (k in 0..2) {
            val x = tris[i * 6 + k].toDouble()
            out[k] = minOf(out[k], x)
            out[3 + k] = maxOf(out[3 + k], x)
        }
        return out
    }

    private fun show(list: List<Body>) {
        val keep = (list + (session?.before ?: emptyList())).map { it.mesh }.toSet()
        for (b in bodies) if (b.mesh !in keep) SsNative.free(b.mesh)
        bodies = list
    }

    private fun free(list: List<Body>, keep: List<Body>) {
        val k = keep.map { it.mesh }.toSet()
        for (b in list) if (b.mesh !in k) SsNative.free(b.mesh)
    }

    /** Undo / Redo (step 6.1): the bodies become [list] (from an undo step, which goes on holding its own meshes). The
     *  Extruder holds each mesh it shows once: it takes a holder of every new one and lets go of the ones it had. */
    fun setBodies(list0: List<Body>, carry: Boolean = true) {
        check(session == null && !busy) { "setBodies during an extrusion" }
        // M10 K2 (MAPPING section 2, no bake): a body that keeps its id and gets a new base from a normal edit keeps its
        // Sky ops (evaluated again on the new base) and its Extrude direction. Not for Undo / Redo / Open (carry = false).
        val list = if (!carry) list0 else list0.map { b ->
            val old = bodies.firstOrNull { it.id == b.id }
            if (old != null && b.mesh != old.mesh && b.sky.isEmpty() && (old.sky.isNotEmpty() || old.extrudeDir != null)) old.carryTo(b) else b
        }
        for (b in list) SsNative.retain(b.mesh)
        for (b in bodies) SsNative.free(b.mesh)
        bodies = list
    }

    /** Keeps the result (web: endSession): the bodies from before that were replaced are released. */
    fun end(): Session? {
        val s = session ?: return null
        reachThread?.join()  // it reads the bodies from before, freed below
        session = null
        val now = bodies.map { it.mesh }.toSet()
        for (b in s.before) if (b.mesh !in now) SsNative.free(b.mesh)
        return s
    }

    /** Drops the session's result: back to the bodies from before it. */
    fun cancel() {
        job?.cancel()
        val s = session ?: return
        show(s.before)
        session = null
    }

    fun clear() {
        cancel()
        reachThread?.join()
        for (b in bodies) SsNative.free(b.mesh)
        bodies = emptyList()
    }

    // ---- the preview's colour (step 5.8, owner): red when letting go will cut ----

    /**
     * Works out on a worker, once per session, how far its regions reach before they enter each body from before (both
     * sides), so [previewColor] can tell while the arrow is dragged whether letting go will cut. Manifold only
     * (SsSketch.overlapReach); a failure counts as "never enters" (the body colour is shown).
     */
    fun startReach(tools: SketchTools, s: Session) {
        if (s.reachStarted) return
        s.reachStarted = true
        if (s.before.isEmpty()) { s.reach = emptyList(); return }
        val o = s.plane.copyOfRange(0, 3)
        var far = 1.0  // the long prisms pass every body: as far as the farthest body corner, plus 1 mm
        for (b in s.before) {
            val box = bounds(b.tris)
            for (k in 0 until 8) {
                val c = DoubleArray(3) { box[if (k shr it and 1 == 1) 3 + it else it] }
                far = maxOf(far, abs(dot(DoubleArray(3) { c[it] - o[it] }, s.n)) + 1)
            }
        }
        val prisms = s.indices.map { tools.extrudeRegion(it, s.plane, 0.0, far) to tools.extrudeRegion(it, s.plane, -far, 0.0) }
        val back = DoubleArray(3) { -s.n[it] }
        reachThread?.join()
        reachThread = Thread {
            val out = s.before.map { b ->
                fun side(pick: (Pair<Long, Long>) -> Long, n: DoubleArray) = prisms.minOf { p ->
                    val m = pick(p)
                    val r = if (m == 0L) null else SsSketch.overlapReach(b.mesh, m, o, n)
                    if (r != null && r[0] == 1.0) r[1] else Double.POSITIVE_INFINITY
                }
                doubleArrayOf(side({ it.first }, s.n), side({ it.second }, back))
            }
            prisms.forEach { (a, b) -> if (a != 0L) SsNative.free(a); if (b != 0L) SsNative.free(b) }
            main.post {
                s.reach = out
                if (session === s) changed()
            }
        }.apply { start() }
    }

    /**
     * The colour of the prism drawn while the arrow is dragged (owner, step 5.8): red when letting go will cut (Cut, or
     * Auto going into a body), otherwise the colour of the body it joins (Add, Auto on a face) or of the new body. The
     * rule is [build]'s; until [startReach] is done, Auto shows as not cutting.
     */
    fun previewColor(s: Session): Int {
        val (a, b) = span(s.value)
        val r = s.reach ?: emptyList()
        val hit = s.before.filterIndexed { i, _ -> r.size > i && (b > r[i][0] + REACH_EPS || -a > r[i][1] + REACH_EPS) }
        val next = PALETTE[colorIdx % PALETTE.size]
        val host = s.before.firstOrNull { it.id == s.host }
        return when {
            mode == CUT || (mode == AUTO && hit.isNotEmpty()) -> CUT_RED
            mode == ADD -> hit.firstOrNull()?.color ?: next
            mode == AUTO && host != null -> host.color
            else -> next
        }
    }

    // ---- drawing: the prism while dragging, the arrow ----

    /** The prism of the session's regions at its value, as triangles with normals (drawn while the arrow is dragged). */
    fun preview(s: Session): FloatArray {
        if (abs(s.value) < 1e-9) return FloatArray(0)
        val p = s.plane
        val (a, b) = span(s.value)
        val out = ArrayList<Float>()
        fun put(u: Double, v: Double, w: Double, nu: Double, nv: Double, nw: Double) {
            for (k in 0..2) out.add((p[k] + p[3 + k] * u + p[6 + k] * v + p[9 + k] * w).toFloat())
            for (k in 0..2) out.add((p[3 + k] * nu + p[6 + k] * nv + p[9 + k] * nw).toFloat())
        }
        for (r in s.regions) {
            val t = r.tris
            for (i in 0 until t.size / 6) {
                for (j in intArrayOf(0, 2, 1)) put(t[i * 6 + j * 2], t[i * 6 + j * 2 + 1], a, 0.0, 0.0, -1.0)
                for (j in 0..2) put(t[i * 6 + j * 2], t[i * 6 + j * 2 + 1], b, 0.0, 0.0, 1.0)
            }
            for (l in r.loops) {
                val n = l.size / 2
                for (k in 0 until n) {
                    val k1 = (k + 1) % n
                    val (x0, y0, x1, y1) = listOf(l[2 * k], l[2 * k + 1], l[2 * k1], l[2 * k1 + 1])
                    val len = hypot(x1 - x0, y1 - y0)
                    if (len <= 0) continue
                    val nu = (y1 - y0) / len
                    val nv = -(x1 - x0) / len
                    for ((x, y, w) in listOf(Triple(x0, y0, a), Triple(x1, y1, a), Triple(x1, y1, b),
                                             Triple(x0, y0, a), Triple(x1, y1, b), Triple(x0, y0, b)))
                        put(x, y, w, nu, nv, 0.0)
                }
            }
        }
        return out.toFloatArray()
    }

    /** Where the arrow sits: the region's centre moved by the value along the normal. */
    fun arrowAt(s: Session): DoubleArray = DoubleArray(3) { s.center[it] + s.n[it] * s.value }

    /** The blue double arrow (web: GZ, 46 dp shaft each way, 12 dp heads), its white handle and the dashed axis. */
    fun arrowBatches(s: Session, cam: DoubleArray): List<EditorRenderer.Batch> {
        val pos = arrowAt(s)
        val wpp = SsView.worldPerPx(cam, pos)
        val eye = SsView.position(cam)
        var w = cross(s.n, DoubleArray(3) { eye[it] - pos[it] })
        if (norm(w) < 1e-12) w = s.plane.copyOfRange(3, 6)
        w = scale(w, 1 / norm(w))
        fun at(along: Double, side: Double) = FloatArray(3) { (pos[it] + (s.n[it] * along + w[it] * side) * wpp).toFloat() }
        val tri = ArrayList<Float>()
        fun quad(a0: Double, a1: Double, h: Double) {
            for ((x, y) in listOf(a0 to -h, a1 to -h, a1 to h, a0 to -h, a1 to h, a0 to h)) tri.addAll(at(x, y).toList())
        }
        quad(-GZ_L, GZ_L, 1.4)
        for (sgn in doubleArrayOf(1.0, -1.0)) {
            tri.addAll(at(sgn * GZ_L, -5.0).toList())
            tri.addAll(at(sgn * GZ_L, 5.0).toList())
            tri.addAll(at(sgn * (GZ_L + 12), 0.0).toList())
        }
        val out = mutableListOf(
            EditorRenderer.Batch(GLES30.GL_TRIANGLES, GZ_BLUE, tri.toFloatArray(), alpha = 0.95f),
            EditorRenderer.Batch(GLES30.GL_POINTS, 0xffffff, at(0.0, 0.0), size = 9f),
        )
        if (abs(s.value) > 1e-9) {
            val dash = ArrayList<Float>()
            val len = abs(s.value)
            val step = 0.6 * wpp * 10  // dashes about 6 dp long
            var t = 0.0
            while (t < len) {
                val t1 = minOf(len, t + step * 0.6)
                for (q in doubleArrayOf(t, t1)) for (k in 0..2) dash.add((s.center[k] + s.n[k] * q * (if (s.value < 0) -1 else 1)).toFloat())
                t += step
            }
            out.add(0, EditorRenderer.Batch(GLES30.GL_LINES, 0x3a3f4a, dash.toFloatArray()))
        }
        return out
    }

    /** True if the screen point (dp) is on the arrow (web: hitGizmo 'dist'; an arrow seen end-on is not grabbable). */
    fun hitArrow(s: Session, cam: DoubleArray, x: Double, y: Double): Boolean {
        val pos = arrowAt(s)
        val wpp = SsView.worldPerPx(cam, pos)
        val a = SsView.project(cam, DoubleArray(3) { pos[it] + s.n[it] * (GZ_L + 12) * wpp }) ?: return false
        val b = SsView.project(cam, DoubleArray(3) { pos[it] - s.n[it] * (GZ_L + 12) * wpp }) ?: return false
        val len = hypot(b[0] - a[0], b[1] - a[1])
        if (len !in 12.0..2.5 * (GZ_L + 12)) return false
        val t = (((x - a[0]) * (b[0] - a[0]) + (y - a[1]) * (b[1] - a[1])) / (len * len)).coerceIn(0.0, 1.0)
        return hypot(a[0] + (b[0] - a[0]) * t - x, a[1] + (b[1] - a[1]) * t - y) < HIT_DP
    }

    /** Starts dragging the arrow from the finger's ray (web: beginGizmo). */
    fun grab(s: Session, ray: DoubleArray) {
        s.t0 = axisParam(ray, s.center, s.n) - s.value
        s.dragging = true
    }

    companion object {
        const val AUTO = 0
        const val NEW = 1
        const val ADD = 2
        const val CUT = 3
        val MODE_NAMES = arrayOf("Auto", "New body", "Add", "Cut")

        const val FRONT = 0
        const val BACK = 1
        const val BOTH = 2
        val DIRECTION_NAMES = arrayOf("Direction: front", "Direction: back", "Direction: both")  // web dirChip

        const val CREASE = 40.0                 // web: shadedMesh(…, 40)
        val PALETTE = intArrayOf(0x5c9eed, 0xf28c4c, 0x73cc8c, 0xcc80d9, 0xe6bf59, 0x66c7cc)  // web PALETTE
        const val GZ_L = 46.0                   // web: GZ.L
        const val GZ_BLUE = 0x2f6fed
        const val CUT_RED = 0xe5484d            // the cut preview (web's red, e.g. the X axis)
        const val REACH_EPS = 1e-4              // mm an extrusion must go into a body before it counts as cutting
        const val HIT_DP = 22.0                 // web: segDist(...) < 22

        /** web axisParam: the parameter along the axis (center, n) of its point closest to the ray (o, d). */
        fun axisParam(ray: DoubleArray, center: DoubleArray, n: DoubleArray): Double {
            val w0 = DoubleArray(3) { ray[it] - center[it] }
            val d = doubleArrayOf(ray[3], ray[4], ray[5])
            val b = dot(d, n)
            val dd = dot(w0, d)
            val e = dot(w0, n)
            val den = 1 - b * b
            return if (abs(den) < 1e-9) e else (e - b * dd) / den
        }

        /** The area centroid of a loop (x, y pairs). */
        fun centroid(l: DoubleArray): DoubleArray {
            var a = 0.0
            var cx = 0.0
            var cy = 0.0
            val n = l.size / 2
            for (i in 0 until n) {
                val j = (i + 1) % n
                val c = l[2 * i] * l[2 * j + 1] - l[2 * j] * l[2 * i + 1]
                a += c
                cx += (l[2 * i] + l[2 * j]) * c
                cy += (l[2 * i + 1] + l[2 * j + 1]) * c
            }
            return if (abs(a) < 1e-12) doubleArrayOf(l[0], l[1]) else doubleArrayOf(cx / (3 * a), cy / (3 * a))
        }

        private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        private fun cross(a: DoubleArray, b: DoubleArray) =
            doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        private fun norm(a: DoubleArray) = sqrt(dot(a, a))
        private fun scale(a: DoubleArray, k: Double) = DoubleArray(3) { a[it] * k }
    }
}

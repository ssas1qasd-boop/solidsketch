package com.solidsketchapp.app.sky

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsFaces
import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import com.solidsketchapp.app.SsSketch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * M10 K6 (agent C): the Sky sketch in the Editor. [SkySketch] holds the profiles and the gestures; this turns what it makes
 * into normal SolidSketch bodies (MAPPING: bodies made here are normal bodies, normal edits, normal history), with the
 * existing sscore commands: Extrude = the sketch regions' extrusion (SsSketch.extrude, as the Editor's Extrude), Revolve and
 * Helical = SsMove.revolve, Sweep = SsMove.sweep, Loft = SsMove.loft. One history step per gesture ("Sky: Extrude", ...):
 * recorded when the gesture starts; the live preview is built on a worker (the latest frame wins) and shown without a step;
 * the result is built on release. Extrude gives each body its Extrude direction (MAPPING section 6), and ends the sketch
 * (the HTML goes to the box scene: the body takes Twist, Bend, ... at once).
 */
class SkySketchTool(private val host: Host) {
    interface Host {
        val view: android.view.View
        /** The ray under the screen point (dp): origin, direction (6 numbers). */
        fun ray(x: Double, y: Double): DoubleArray?
        fun project(p: DoubleArray): DoubleArray?
        fun viewDir(): DoubleArray
        fun bodies(): List<Extruder.Body>
        /** One history step before the change. */
        fun record(label: String)
        /** Add [b], or replace the body with its id (no step). */
        fun put(b: Extruder.Body)
        fun remove(id: Int)
        /** A new body record named "[name] N" in the next colour (id and colour only are kept). */
        fun namedBody(mesh: Long, name: String): Extruder.Body
        fun save(): String
        fun open(): String
        fun stl(): String
        /** N: every body goes (one step). */
        fun newModel(): String
        fun busy(text: String?)
        fun live(text: String?)
        fun flash(k: String, msg: String)
        fun toast(text: String)
        /** Fit the view to the model (HTML fit). */
        fun fit() {}
    }

    /** Goes up when the overlay must redraw. */
    var tick by mutableIntStateOf(0)
        private set

    val sketch = SkySketch(object : SkySketch.Cam {
        override fun ground(x: Double, y: Double): DoubleArray? {
            val r = host.ray(x, y) ?: return null
            if (abs(r[5]) < 1e-9) return null
            val t = -r[2] / r[5]
            return if (t > 0) doubleArrayOf(r[0] + t * r[3], r[1] + t * r[4]) else null
        }
        override fun project(p: DoubleArray) = host.project(p)
        override fun viewDir() = host.viewDir()
        override fun size(): DoubleArray { val d = host.view.resources.displayMetrics.density.toDouble(); return doubleArrayOf(host.view.width / d, host.view.height / d) }
        override fun now() = SystemClock.uptimeMillis()
        override fun ray(x: Double, y: Double) = host.ray(x, y)
        override fun faceAt(x: Double, y: Double) = flatFace(x, y)
    })

    /** L4: the flat face under (x, y) dp: normal, centre, outline (its outer boundary, counter-clockwise from outside). */
    private fun flatFace(x: Double, y: Double): DoubleArray? {
        val r = host.ray(x, y) ?: return null
        var best: Extruder.Body? = null; var hit: DoubleArray? = null
        for (b in host.bodies()) if (!b.hidden && b.sky.isEmpty()) SsFaces.pick(b.mesh, r)?.let { if (hit == null || it[1] < hit!![1]) { best = b; hit = it } }
        val b = best ?: return null
        val face = b.faces.getOrNull(hit!![0].toInt()) ?: return null
        val info = SsFaces.faceInfo(b.mesh, face) ?: return null
        if (info[7] < 0.5) return null
        val t = b.tris
        fun key(i: Int) = "%.5f,%.5f,%.5f".format(java.util.Locale.US, t[i], t[i + 1], t[i + 2])
        val pos = HashMap<String, DoubleArray>(); val next = HashMap<String, String>(); val edges = HashSet<Pair<String, String>>()
        for (k in b.faces.indices) if (b.faces[k] == face && (k + 1) * 18 <= t.size)
            for (c in 0..2) { val a = key(k * 18 + c * 6); val bb = key(k * 18 + ((c + 1) % 3) * 6)
                pos[a] = doubleArrayOf(t[k * 18 + c * 6].toDouble(), t[k * 18 + c * 6 + 1].toDouble(), t[k * 18 + c * 6 + 2].toDouble())
                if (!edges.remove(bb to a)) edges.add(a to bb) }
        for ((a, bb) in edges) next[a] = bb
        // the longest closed chain is the outer boundary
        var loop = listOf<String>(); val seen = HashSet<String>()
        for (st in next.keys) if (st !in seen) {
            val l = ArrayList<String>(); var c = st
            while (c !in seen) { seen.add(c); l.add(c); c = next[c] ?: break }
            if (c == st && l.size > loop.size) loop = l
        }
        if (loop.size < 3) return null
        val pts = loop.map { pos[it]!! }.filterIndexed { i, p ->  // collinear corners go
            val a = pts0(loop, pos, i - 1); val c = pts0(loop, pos, i + 1)
            val u = DoubleArray(3) { p[it] - a[it] }; val v = DoubleArray(3) { c[it] - p[it] }
            val cr = doubleArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
            kotlin.math.sqrt(cr.sumOf { it * it }) > 1e-6 * (kotlin.math.sqrt(u.sumOf { it * it }) * kotlin.math.sqrt(v.sumOf { it * it }))
        }
        return doubleArrayOf(info[4], info[5], info[6], info[1], info[2], info[3]) + pts.flatMap { it.asList() }
    }
    private fun pts0(l: List<String>, pos: Map<String, DoubleArray>, i: Int) = pos[l[(i + l.size) % l.size]]!!

    /** The bodies this sketch made (id, name, colour), one per profile, in order. */
    private val results = mutableListOf<Extruder.Body>()
    private var depth = 0
    private val worker = Executors.newSingleThreadExecutor()
    private val pending = AtomicReference<SkySketch.Solid?>(null)
    @Volatile private var generation = 0

    init {
        sketch.listener = object : SkySketch.Listener {
            override fun begin(label: String) { if (depth++ == 0) host.record(label) }
            override fun live() { preview() }
            override fun end(label: String) { if (depth > 0) depth--; if (depth == 0) finish(label) }
            override fun changed() { tick++ }
        }
    }

    private val fx = object : SkySketch.Effects {
        override fun save() = host.save()
        override fun open() = host.open()
        override fun newModel(): String { results.clear(); return host.newModel() }
        override fun box(): String = makeBox()
        override fun detach() { results.clear() }
    }

    /** A letter (SkyCommands k6), or null when it is not a sketch command now. */
    fun command(k: String): String? = sketch.command(k, fx).also { tick++ }
    fun stl() = host.stl()

    // ---- touches from SkyInk ----
    fun down(id: Int, x: Double, y: Double) = sketch.active && sketch.down(id, x, y)
    fun move(id: Int, x: Double, y: Double) { sketch.move(id, x, y) }
    fun up(id: Int, x: Double, y: Double) { sketch.up(id, x, y) }
    fun cancel(id: Int) = sketch.cancelStroke(id)
    fun onAxis(x: Double, y: Double) = sketch.active && sketch.hitAt(x, y)

    /** B: the prototype's column (1 x 1 x 6 units = 10 x 10 x 60 mm) standing on the ground at the origin, axis Z. */
    private fun makeBox(): String {
        host.record("Sky: Box")
        val m = SsNative.box(-5.0, -5.0, 0.0, 10.0, 10.0, 60.0)
        if (m == 0L) return "Box refused · ${SsNative.lastError()}"
        val r = host.namedBody(m, "Box")
        host.put(Extruder.Body(r.id, r.name, r.color, m, emptyList(), doubleArrayOf(0.0, 0.0, 1.0)))
        SsNative.free(m)
        host.fit()  // K9 video 01: the HTML B goes to the box scene, whose camera frames the box
        return "Box · 10 × 10 × 60 mm"
    }

    // ---- building (on the worker) ----
    class Built(val meshes: List<Long>, val dirs: List<DoubleArray?>, val name: String, val error: String?)

    /** A profile in its own plane (a body's face), as world points. */
    private fun ccw3(pr: SkySketch.Prof) = pr.p.flatMap { sketch.p3(pr, it).asList() }.toDoubleArray()
    private fun loop3(p: List<DoubleArray>, z: Double) = DoubleArray(p.size * 3) { i -> if (i % 3 == 2) z else p[i / 3][i % 3] }

    private fun prism(p: List<DoubleArray>, circle: Boolean, h: Double, z: Double = 0.0): Long {
        val sk = SsSketch.create()
        try {
            val shape = SsSketch.newShape(sk)
            if (circle) {
                val cx = (p.minOf { it[0] } + p.maxOf { it[0] }) / 2; val cy = (p.minOf { it[1] } + p.maxOf { it[1] }) / 2
                SsSketch.addCircle(sk, cx, cy, hypot(p[0][0] - cx, p[0][1] - cy), shape)
            } else for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; SsSketch.addLine(sk, a[0], a[1], b[0], b[1], shape) }
            val r = SsSketch.regions(sk)
            try {
                val n = SsSketch.regionsData(r).firstOrNull()?.toInt() ?: 0
                val plane = doubleArrayOf(0.0, 0.0, z, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)  // v3: from the profile's level
                var acc = 0L
                for (i in 0 until n) {
                    val m = SsSketch.extrude(r, i, plane, min(0.0, h), max(0.0, h))
                    if (m == 0L) continue
                    acc = if (acc == 0L) m else SsNative.booleanOp(acc, m, SsNative.UNION).also { SsNative.free(acc); SsNative.free(m) }
                }
                return acc
            } finally { SsSketch.regionsFree(r) }
        } finally { SsSketch.free(sk) }
    }

    /** The revolve loop [r, z, ...] of a profile about the axis, and the frame (origin, U toward the profile, V, N). */
    fun revolveInput(p: List<DoubleArray>, ax: SkySketch.Axis): Pair<DoubleArray, DoubleArray> {
        val d = ax.d
        val side = p.map { d[0] * (it[1] - ax.a[1]) - d[1] * (it[0] - ax.a[0]) }.firstOrNull { abs(it) > 1e-9 }?.let { if (it > 0) 1.0 else -1.0 } ?: 1.0
        val u = doubleArrayOf(-d[1] * side, d[0] * side, 0.0)
        val n = doubleArrayOf(d[0], d[1], 0.0)
        val v = doubleArrayOf(n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0])  // N x U
        val loop = DoubleArray(p.size * 2)
        for (i in p.indices) {
            val q = doubleArrayOf(p[i][0] - ax.a[0], p[i][1] - ax.a[1])
            loop[2 * i] = q[0] * u[0] + q[1] * u[1]
            loop[2 * i + 1] = q[0] * n[0] + q[1] * n[1]
        }
        return loop to doubleArrayOf(ax.a[0], ax.a[1], 0.0, u[0], u[1], u[2], v[0], v[1], v[2], n[0], n[1], n[2])
    }

    /** The sweep profile standing across the path at its start (HTML build: x across, the HTML's z up). */
    fun sweepProfile(s: SkySketch.Solid.Sweep): DoubleArray {
        val p0 = s.path[0]; val p1 = s.path[1]
        val l = hypot(p1[0] - p0[0], p1[1] - p0[1]); val t = doubleArrayOf((p1[0] - p0[0]) / l, (p1[1] - p0[1]) / l)
        val sd = doubleArrayOf(t[1], -t[0])  // HTML sd = (-t.z, 0, t.x) in native
        val ymax = s.prof.p.maxOf { it[1] }
        return DoubleArray(s.prof.p.size * 3) { i ->
            val q = s.prof.p[i / 3]; val across = q[0] - s.prof.c[0]
            when (i % 3) { 0 -> p0[0] + sd[0] * across; 1 -> p0[1] + sd[1] * across; else -> ymax - q[1] }
        }
    }

    fun build(s: SkySketch.Solid, circle: Boolean): Built {
        val out = mutableListOf<Long>(); val dirs = mutableListOf<DoubleArray?>()
        var err: String? = null
        val name: String
        when (s) {
            is SkySketch.Solid.Prism -> {
                name = "Extrude"
                for ((i, pr) in s.profs.withIndex()) {
                    val m = prism(pr.p, circle && i == 0, s.h, pr.z)
                    if (m == 0L) { err = SsNative.lastError(); continue }
                    out.add(m); dirs.add(doubleArrayOf(0.0, 0.0, if (s.h < 0) -1.0 else 1.0))
                }
            }
            is SkySketch.Solid.Revolve -> {
                name = if (abs(s.hgt) >= 0.05) "Helical" else "Revolve"
                for (pr in s.profs) {
                    val (loop, frame) = revolveInput(pr.p, s.axis)
                    val m = SsMove.revolve(loop, s.angle * 180 / Math.PI, if (abs(s.hgt) < 0.05) 0.0 else s.hgt, frame)
                    if (m == 0L) { err = SsMove.revolveError(); continue }
                    out.add(m); dirs.add(null)
                }
            }
            is SkySketch.Solid.Sweep -> {
                name = "Sweep"
                val m = SsMove.sweep(sweepProfile(s), DoubleArray(s.path.size * 3) { i -> if (i % 3 == 2) 0.0 else s.path[i / 3][i % 3] }, 0.0)
                if (m == 0L) err = SsMove.sweepError() else { out.add(m); dirs.add(null) }
            }
            is SkySketch.Solid.LoftM -> {
                name = "Loft"
                val pts = s.secs.fold(DoubleArray(0)) { acc, pr -> acc + if (pr.frame == null) loop3(pr.p, pr.z) else ccw3(pr) }
                val rail = s.rail?.let { r -> DoubleArray(r.size * 3) { r[it / 3][it % 3] } } ?: DoubleArray(0)
                val m = if (s.tangent0 == null && s.tangent1 == null) SsMove.loftRail(pts, IntArray(s.secs.size) { s.secs[it].p.size }, s.smooth, rail)
                    else SsMove.loftTangent(pts, IntArray(s.secs.size) { s.secs[it].p.size }, s.smooth, rail, s.tangent0 ?: DoubleArray(0), s.w0, s.tangent1 ?: DoubleArray(0), s.w1)
                if (m == 0L) err = SsMove.sweepError() else { out.add(m); dirs.add(doubleArrayOf(0.0, 0.0, 1.0)) }
            }
            is SkySketch.Solid.Loft -> {
                name = s.neck?.let { nk -> if (nk.isNeck) "Neck" else if (nk.e < 0) "Hole" else "Boss" } ?: "Loft"
                val pts = (s.bottomPts?.flatMap { it.asList() }?.toDoubleArray() ?: loop3(s.bottom.p, 0.0)) +  // F: a moved bottom face
                    (s.topPts?.flatMap { it.asList() }?.toDoubleArray() ?: loop3(s.top.p, s.h))  // C: a tilted top
                var m = SsMove.loft(pts, intArrayOf(s.bottom.p.size, s.top.p.size), false)
                if (m == 0L) err = SsMove.sweepError()
                val nk = s.neck
                if (m != 0L && nk != null) {  // D / E: the neck (Y) or the boss / hole (Ex) on the top face, one body
                    fun flat(l: List<DoubleArray>) = l.flatMap { it.asList() }.toDoubleArray()
                    val n = DoubleArray(3) { k -> (nk.end[0][k] - nk.base[0][k]).let { d -> d } }
                    val nl = Math.sqrt(n.sumOf { it * it }).takeIf { it > 0 } ?: 1.0
                    fun shift(l: List<DoubleArray>, d: Double) = l.map { q -> DoubleArray(3) { q[it] + n[it] / nl * d } }
                    if (nk.isNeck) {  // HTML: the top cap gives way to the neck: one straight loft bottom -> face -> circle
                        SsNative.free(m)
                        m = SsMove.loft(flat(nk.bottom) + flat(nk.face) + flat(nk.end), intArrayOf(48, 48, 48), false)
                        if (m == 0L) err = SsMove.sweepError()
                    }
                    // Ex: a boss from just inside the face (or, below 0, a cutter from just above it: a hole)
                    val tool = if (nk.isNeck || m == 0L) -1L else SsMove.loft(flat(shift(nk.base, -0.02)) + flat(nk.end), intArrayOf(nk.base.size, nk.end.size), false)
                    if (tool == -1L) Unit
                    else if (tool == 0L) { err = SsMove.sweepError(); SsNative.free(m); m = 0L }
                    else {
                        val r = SsNative.booleanOp(m, tool, if (nk.e < 0 && !nk.isNeck) SsNative.SUBTRACT else SsNative.UNION)
                        SsNative.free(tool); SsNative.free(m); m = r
                        if (r == 0L) err = SsNative.lastError()
                    }
                }
                if (m != 0L) { out.add(m); dirs.add(doubleArrayOf(0.0, 0.0, 1.0)) }
            }
        }
        return Built(out, dirs, name, err)
    }

    /** Shows [b] as the sketch's bodies (fewer than before: the rest go). Frees the meshes (the bodies hold them). */
    private fun show(b: Built) {
        for ((i, m) in b.meshes.withIndex()) {
            val r = results.getOrNull(i) ?: host.namedBody(m, b.name).also { results.add(it) }
            host.put(Extruder.Body(r.id, r.name, r.color, m, emptyList(), b.dirs[i]))
            SsNative.free(m)
        }
        while (results.size > b.meshes.size) host.remove(results.removeAt(results.size - 1).id)
    }

    private fun preview() {
        val s = sketch.solid()
        host.live(liveText())
        if (s == null) { generation++; while (results.isNotEmpty()) host.remove(results.removeAt(results.size - 1).id); return }
        val circle = sketch.ptype == "circle"
        if (pending.getAndSet(s) == null) {
            val gen = generation
            worker.execute {
                while (true) {
                    val q = pending.getAndSet(null) ?: break
                    val b = build(q, circle)
                    host.view.post { if (gen == generation && depth > 0) show(b) else b.meshes.forEach { SsNative.free(it) } }
                }
            }
        }
    }

    private fun liveText(): String? = when {
        sketch.extDrag && sketch.loft != 0.0 -> "H ${SkySketch.num(sketch.loft)} mm"
        sketch.extDrag -> "H ${SkySketch.num(sketch.ext)} mm"
        sketch.spin != null || sketch.pinS() != null -> "${Math.round(abs(sketch.eff()) * 180 / Math.PI)}°" + if (abs(sketch.hgt) >= 0.05) " · H ${"%.1f".format(java.util.Locale.US, sketch.hgt)}" else ""
        else -> null
    }

    private fun finish(label: String) {
        generation++; pending.set(null)
        host.live(null)
        val s = sketch.solid()
        val circle = sketch.ptype == "circle"
        val extrude = label == "Sky: Extrude"
        val rw = sketch.rw; val rh = sketch.rh
        if (s == null) { while (results.isNotEmpty()) host.remove(results.removeAt(results.size - 1).id); return }
        host.busy(label.removePrefix("Sky: ") + "…")
        worker.execute {
            val b = build(s, circle)
            host.view.post {
                host.busy(null)
                show(b)
                if (b.error != null) host.toast("${b.name} refused · ${b.error}")
                // HTML pointerup 'pin' / 'spin': a body that runs out of the view is fitted
                if ((label == "Sky: Revolve" || label == "Sky: Helical") && outOfView()) host.fit()
                if (extrude && b.meshes.isNotEmpty()) {
                    // HTML pointerup 'ext' -> __toBox: the body leaves the sketch and takes every Sky tool
                    val h = abs((s as SkySketch.Solid.Prism).h)
                    results.clear(); sketch.reset(); sketch.active = false
                    host.flash("✓", "Now a body: ${SkySketch.num(rw)} × ${SkySketch.num(rh)} × ${SkySketch.num(h)} mm · twist, bend… work on it")
                }
            }
        }
    }

    private fun outOfView(): Boolean {
        val d = host.view.resources.displayMetrics.density.toDouble()
        val w = host.view.width / d; val h = host.view.height / d
        for (r in results) {
            val b = host.bodies().firstOrNull { it.id == r.id } ?: continue
            val bb = SsMove.bounds(b.mesh) ?: continue
            for (k in 0 until 8) {
                val q = host.project(doubleArrayOf(bb[if (k and 1 == 0) 0 else 3], bb[if (k and 2 == 0) 1 else 4], bb[if (k and 4 == 0) 2 else 5])) ?: return true
                if (q[0] < -w * 0.1 || q[0] > w * 1.1 || q[1] < -h * 0.1 || q[1] > h * 1.1) return true
            }
        }
        return false
    }

    /** The bodies the current sketch shows (the tests). */
    fun resultIds(): List<Int> = results.map { it.id }

    /** L5: the sketch (a Loft's sections, levels, rail, faces, mode) and the bodies it shows, for the .ss file; null if none. */
    fun state(): String? = sketch.snapshot()?.let { org.json.JSONObject().put("v", 1).put("state", org.json.JSONObject(it)).put("results", org.json.JSONArray(resultIds())).toString() }
    /** L5: [state] back from an opened file (its bodies already there): the sketch editable again; null clears it. */
    fun adopt(json: String?) {
        results.clear()
        val o = json?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
        if (o == null || o.optInt("v") != 1) { sketch.restoreSnapshot(null); return }
        val ids = o.optJSONArray("results")
        if (ids != null) for (i in 0 until ids.length()) host.bodies().firstOrNull { it.id == ids.getInt(i) }?.let { results.add(it) }
        sketch.restoreSnapshot(o.getJSONObject("state").toString())
    }
}

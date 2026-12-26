package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import kotlin.math.PI
import kotlin.math.tan

/** AI skills loop (owner 2026-12-03, "the bolt MUST pass" point 2): composite tools, one call = one finished feature, built
 *  in code from the app's own sscore calls (box, cylinder, revolve, helix revolve, booleans), so the model never has to plan
 *  the geometry. The same code runs in the APK and in the JVM tests / ai_loop harness (scripts/host_jni.sh).
 *  Every function returns a new mesh handle (free with SsNative.free) or throws with the reason. Z is the axis; a hexagon
 *  has its corners on X (bounding box s / cos 30 in X, s in Y), as the owner's bolt-m12.ss. */
object AiParts {
    const val UNION = 0
    const val SUBTRACT = 1
    const val INTERSECT = 2
    /** Thread depth per pitch: M12 x 1.75 -> depth 1.0, root D10.0 (the owner's bolt-m12.ss). */
    const val DEPTH_PER_PITCH = 1.0 / 1.75
    /** The V profile's base along the axis per pitch: the owner's V is 1.6 wide for pitch 1.75 (60° flanks, so it reaches
     *  0.39 above the major diameter; the turns must not overlap). */
    const val BASE_PER_PITCH = 1.6 / 1.75

    private val FRAME = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
    private fun frameAt(x: Double, y: Double) = FRAME.copyOf().also { it[0] = x; it[1] = y }

    private fun ok(m: Long, what: String): Long {
        if (m == 0L) error("$what failed: ${SsNative.lastError().ifEmpty { SsMove.revolveError() }}")
        return m
    }

    /** a op b; frees a and b. */
    fun op(a: Long, b: Long, op: Int, what: String): Long {
        try { return ok(SsNative.booleanOp(a, b, op), what) } finally { SsNative.free(a); SsNative.free(b) }
    }

    /** TOOLS.md loft: each section [z, d] (64-point circle round x, y) or [z, x1, y1, ...] at height z. */
    fun loft(c: AiAgent.Call.Loft): Long {
        val pts = ArrayList<Double>(); val counts = IntArray(c.sections.size)
        for ((i, s) in c.sections.withIndex()) {
            if (s.size == 2) { for (k in 0 until 64) { val t = 2 * PI * k / 64; pts += c.x + s[1] / 2 * Math.cos(t); pts += c.y + s[1] / 2 * Math.sin(t); pts += s[0] }; counts[i] = 64 }
            else { for (k in 0 until (s.size - 1) / 2) { pts += s[1 + 2 * k]; pts += s[2 + 2 * k]; pts += s[0] }; counts[i] = (s.size - 1) / 2 }
        }
        val m = SsMove.loft(pts.toDoubleArray(), counts, c.smooth)
        if (m == 0L) error("loft failed: ${SsMove.sweepError()}")
        return m
    }

    /** TOOLS.md sweep: the section (a circle of d, or u, v points) square to the path's first leg round its start. */
    fun sweep(c: AiAgent.Call.Sweep): Long {
        val p = c.path; val t = doubleArrayOf(p[3] - p[0], p[4] - p[1], p[5] - p[2]).let { v -> val l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            if (l < 1e-9) error("the path's first two points are the same"); DoubleArray(3) { v[it] / l } }
        val ref = if (Math.abs(t[2]) < 0.9) doubleArrayOf(0.0, 0.0, 1.0) else doubleArrayOf(1.0, 0.0, 0.0)
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        val u = cross(ref, t).let { v -> val l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / l } }; val v = cross(t, u)
        val uv = if (c.d > 0) DoubleArray(128) { i -> val a = 2 * PI * (i / 2) / 64; if (i % 2 == 0) c.d / 2 * Math.cos(a) else c.d / 2 * Math.sin(a) } else c.profile
        val prof = DoubleArray(uv.size / 2 * 3) { i -> val k = i / 3; val q = i % 3; p[q] + u[q] * uv[2 * k] + v[q] * uv[2 * k + 1] }
        val m = SsMove.sweep(prof, p, c.round)
        if (m == 0L) error("sweep failed: ${SsMove.sweepError()}")
        return m
    }

    /** A closed (r, z) loop turned 360° about the vertical axis through (x, y). */
    fun revolve(loop: DoubleArray, x: Double = 0.0, y: Double = 0.0): Long =
        ok(SsMove.revolve(loop, 360.0, 0.0, frameAt(x, y)), "revolve")

    /** A regular hexagon prism: across flats [s], height [h], base centre (x, y, z). */
    fun hexPrism(s: Double, h: Double, x: Double = 0.0, y: Double = 0.0, z: Double = 0.0): Long {
        require(s > 0 && h > 0) { "s and h must be > 0" }
        fun slab(deg: Double): Long {
            val b = ok(SsNative.box(x - s, y - s / 2, z, 2 * s, s, h), "box")
            if (deg == 0.0) return b
            try { return ok(SsMove.transform(b, AiGeom.rotationAbout(doubleArrayOf(x, y, z), 'z', deg)), "rotate") } finally { SsNative.free(b) }
        }
        return op(op(slab(0.0), slab(60.0), INTERSECT, "hexagon"), slab(120.0), INTERSECT, "hexagon")
    }

    /** The solid that keeps a body and cuts a conical chamfer at the face z = [zf]: the cone starts at diameter [d] on the
     *  face and makes [deg] with it; [up] = the body lies above the face (a bottom face), else below (a top face).
     *  [rMax]: the body's largest radius; [len]: its length along Z. */
    fun chamferCutter(zf: Double, d: Double, deg: Double, up: Boolean, rMax: Double, len: Double, x: Double, y: Double): Long {
        require(d > 0 && deg > 0 && deg < 90) { "chamfer: d > 0 and 0 < deg < 90" }
        val s = if (up) 1.0 else -1.0
        val r0 = d / 2; val big = rMax + 1.0; val far = len + 1.0
        val zc = (big - r0) * tan(deg * PI / 180)  // where the cone reaches the outer radius
        val loop = if (zc < far) doubleArrayOf(0.0, zf, r0, zf, big, zf + s * zc, big, zf + s * far, 0.0, zf + s * far)
            else doubleArrayOf(0.0, zf, r0, zf, r0 + far / tan(deg * PI / 180), zf + s * far, 0.0, zf + s * far)
        return revolve(if (up) loop else flip(loop), x, y)
    }

    /** The same loop in the other direction (so it stays counter-clockwise in (r, z)). */
    private fun flip(l: DoubleArray): DoubleArray {
        val n = l.size / 2
        return DoubleArray(l.size) { i -> l[2 * (n - 1 - i / 2) + i % 2] }
    }

    /** [body] (freed) with a chamfer on its top (top = true) or bottom face, about the vertical axis through its centre. */
    fun chamfer(body: Long, top: Boolean, d: Double, deg: Double): Long {
        val bb = SsMove.bounds(body) ?: run { SsNative.free(body); error("chamfer: the body has no bounds") }
        val x = (bb[0] + bb[3]) / 2; val y = (bb[1] + bb[4]) / 2
        val rMax = Math.hypot(bb[3] - bb[0], bb[4] - bb[1]) / 2
        val c = try { chamferCutter(if (top) bb[5] else bb[2], d, deg, !top, rMax, bb[5] - bb[2], x, y) } catch (e: Throwable) { SsNative.free(body); throw e }
        return op(body, c, INTERSECT, "chamfer")
    }

    /** The helical V groove of an external thread (to subtract): major diameter [d], [pitch], from z [zTop] down [length]
     *  (a negative [length] goes up from zTop), on the axis through (x, y). Profile: 60° V, tip at the root (d - 2 depth),
     *  [BASE_PER_PITCH] x pitch wide (above the major diameter) (the owner's build: helical revolve height -60, 34.3 turns). */
    fun threadGroove(d: Double, pitch: Double, length: Double, zTop: Double, x: Double = 0.0, y: Double = 0.0,
                     depth: Double = DEPTH_PER_PITCH * pitch): Long {
        require(d > 2 * depth && pitch > 0 && length != 0.0) { "thread: d > 2 depth, pitch > 0, length != 0" }
        val root = d / 2 - depth; val hw = BASE_PER_PITCH * pitch / 2
        val out = root + hw / tan(PI / 6)  // 60° V
        val loop = doubleArrayOf(root, zTop, out, zTop - hw, out, zTop + hw)
        val turns = Math.abs(length) / pitch
        return ok(SsMove.revolve(loop, 360.0 * turns, -length, frameAt(x, y)), "thread")
    }

    /** A hexagon head bolt (ISO 4017 style), axis Z through (x, y), [z] = the head's bearing face (head z - k .. z, shank
     *  z .. z + L): thread M[d] x [pitch] over the last [b] mm, end chamfer [endChamfer] x 45°, head chamfer [headChamfer]°
     *  starting at diameter [s] on the head's top. */
    fun hexBolt(d: Double, pitch: Double, L: Double, b: Double, s: Double, k: Double, endChamfer: Double, headChamfer: Double,
                x: Double = 0.0, y: Double = 0.0, z: Double = 0.0): Long {
        require(s > d) { "the head (s $s) must be wider than the shank (d $d)" }
        require(b in 0.0..L) { "the thread length b must be 0..L" }
        var head = hexPrism(s, k, x, y, z - k)
        if (headChamfer > 0) head = op(head, chamferCutter(z - k, s, headChamfer, true, s, k, x, y), INTERSECT, "head chamfer")
        val r = d / 2; val e = endChamfer.coerceIn(0.0, r * 0.9)
        val shankLoop = if (e > 0) doubleArrayOf(0.0, z - 0.01, r, z - 0.01, r, z + L - e, r - e, z + L, 0.0, z + L)
            else doubleArrayOf(0.0, z - 0.01, r, z - 0.01, r, z + L, 0.0, z + L)
        var bolt = op(head, revolve(shankLoop, x, y), UNION, "head + shank")
        if (b > 0) bolt = op(bolt, threadGroove(d, pitch, b, z + L, x, y), SUBTRACT, "thread")
        return bolt
    }

    /** A hexagon nut blank: across flats [s], height [m], from z [z] up, axis through (x, y), drilled [hole], [chamfer]° on
     *  both faces starting at diameter s. Threaded only by subtracting [bolt] (kept, not freed) when given; the tool hexNut
     *  makes the blank and the model taps it with subtractKeep (COMMANDS.md part B), as the owner's build. */
    fun hexNut(d: Double, pitch: Double, s: Double, m: Double, hole: Double, chamfer: Double, z: Double,
               x: Double = 0.0, y: Double = 0.0, bolt: Long = 0L): Long {
        require(hole < s && hole > 0) { "the hole must be 0..s" }
        var nut = hexPrism(s, m, x, y, z)
        if (chamfer > 0) {
            nut = op(nut, chamferCutter(z, s, chamfer, true, s, m, x, y), INTERSECT, "nut chamfer")
            nut = op(nut, chamferCutter(z + m, s, chamfer, false, s, m, x, y), INTERSECT, "nut chamfer")
        }
        nut = op(nut, ok(SsNative.cylinder(x, y, z - 1, hole / 2, m + 2, 64), "hole"), SUBTRACT, "hole")
        if (bolt != 0L) return op(nut, SsNative.retain(bolt), SUBTRACT, "nut thread")
        return nut
    }

    /** A new body for a creating composite call: (mesh, kind for the name, what was made), or null for other calls. */
    fun make(c: AiAgent.Call): Triple<Long, String, String>? = when (c) {
        is AiAgent.Call.Prism -> Triple(prism(c.sides, c.af, c.h, c.x, c.y, c.z), "Prism", "${c.sides} sides, af ${c.af}, h ${c.h} mm")
        is AiAgent.Call.HexBolt -> Triple(hexBolt(c.d, c.pitch, c.L, c.b, c.s, c.k, c.endChamfer, c.headChamfer, c.x, c.y, c.z), "Bolt",
            "M${f(c.d)} x ${f(c.pitch)} x ${f(c.L)}, thread ${f(c.b)}, head s ${f(c.s)} k ${f(c.k)}")
        is AiAgent.Call.Revolve -> Triple(ok(SsMove.revolve(c.profile, c.deg, 0.0, frameAt(c.x, c.y)), "revolve"), "Revolve",
            "${c.profile.size / 2} points turned ${f(c.deg)}° about x ${f(c.x)}, y ${f(c.y)}")
        is AiAgent.Call.Loft -> Triple(loft(c), "Loft", "${c.sections.size} sections, z ${f(c.sections.first()[0])}..${f(c.sections.last()[0])}")
        is AiAgent.Call.Sweep -> Triple(sweep(c), "Sweep", (if (c.d > 0) "Ø${f(c.d)}" else "${c.profile.size / 2}-point section") + " along ${c.path.size / 3} points")
        is AiAgent.Call.HexNut -> Triple(hexNut(c.d, c.pitch, c.s, c.m, c.hole, c.chamfer, c.z, c.x, c.y), "Nut",
            "M${f(c.d)} s ${f(c.s)} m ${f(c.m)}, hole ${f(c.hole)}, z ${f(c.z)}..${f(c.z + c.m)}, not threaded yet: subtractKeep it with the bolt")
        else -> AiScene.make(c)
    }

    /** The body a changing composite call works on. */
    fun changedBody(c: AiAgent.Call): String = when (c) {
        is AiAgent.Call.Chamfer -> c.body; is AiAgent.Call.Thread -> c.body; is AiAgent.Call.Hole -> c.body; is AiAgent.Call.CornerHole -> c.body
        is AiAgent.Call.HoleCircle -> c.body; is AiAgent.Call.Keyway -> c.body; is AiAgent.Call.Place -> c.body
        is AiAgent.Call.Fillet -> c.body; is AiAgent.Call.Mirror -> c.body; is AiAgent.Call.LinearPattern -> c.body
        is AiAgent.Call.CircularPattern -> c.body; else -> AiScene.changedBody(c)
    }

    /** [m] (kept) changed by a Chamfer or Thread call: a new mesh and what was done, or null for other calls. */
    fun change(c: AiAgent.Call, m: Long): Pair<Long, String>? = when (c) {
        is AiAgent.Call.Place -> SsMove.transform(m, c.m.toDoubleArray()).also { if (it == 0L) error("placing failed") } to "placed by its frame"
        is AiAgent.Call.Chamfer -> {
            val bb = SsMove.bounds(m) ?: error("the body has no bounds")
            val d0 = minOf(bb[3] - bb[0], bb[4] - bb[1]) - 2 * c.c
            if (d0 <= 0) error("c ${c.c} is too big for a body ${f(minOf(bb[3] - bb[0], bb[4] - bb[1]))} wide")
            var r = SsNative.retain(m)
            if (c.edges != "bottom") r = chamfer(r, true, d0, c.deg)
            if (c.edges != "top") r = chamfer(r, false, d0, c.deg)
            r to "chamfered ${c.edges} (${f(c.c)} mm, ${f(c.deg)}°)"
        }
        is AiAgent.Call.Thread -> {
            val bb = SsMove.bounds(m) ?: error("the body has no bounds")
            if (c.length > bb[5] - bb[2] + 1e-6) error("length ${f(c.length)} is longer than the body (${f(bb[5] - bb[2])} mm)")
            val top = c.from == "top"
            val g = threadGroove(c.d, c.pitch, if (top) c.length else -c.length, if (top) bb[5] else bb[2], (bb[0] + bb[3]) / 2, (bb[1] + bb[4]) / 2)
            op(SsNative.retain(m), g, SUBTRACT, "thread") to "thread M${f(c.d)} x ${f(c.pitch)}, ${f(c.length)} mm from the ${c.from}"
        }
        is AiAgent.Call.Hole -> {
            val bb = SsMove.bounds(m) ?: error("the body has no bounds")
            val i = "xyz".indexOf(c.axis); val lo = bb[i]; val hi = bb[3 + i]
            if (c.depth > hi - lo + 1e-6) error("depth ${f(c.depth)} is deeper than the body (${f(hi - lo)} mm along ${c.axis})")
            fun drill(d: Double, depth: Double): Long {
                val a = if (depth <= 0) lo - 1 else hi - depth; val b = hi + 1
                val p = doubleArrayOf(c.x, c.y, c.z); p[i] = (a + b) / 2
                val cyl = ok(SsNative.cylinder(p[0], p[1], p[2] - (b - a) / 2, d / 2, b - a, 64), "hole")
                if (c.axis == 'z') return cyl
                try { return ok(SsMove.transform(cyl, AiGeom.rotationAbout(p, if (c.axis == 'x') 'y' else 'x', 90.0)), "rotate") } finally { SsNative.free(cyl) }
            }
            var r = op(SsNative.retain(m), drill(c.d, c.depth), SUBTRACT, "hole")
            if (c.cbore > 0) r = op(r, drill(c.cbore, c.cdepth), SUBTRACT, "counterbore")
            r to "hole Ø${f(c.d)} along ${c.axis} " + (if (c.depth > 0) "${f(c.depth)} deep" else "through") +
                (if (c.cbore > 0) ", counterbore Ø${f(c.cbore)} x ${f(c.cdepth)}" else "")
        }
        is AiAgent.Call.CornerHole -> {
            val bb = SsMove.bounds(m) ?: error("the body has no bounds")
            val pts = try { AiAgent.cornerPoints(bb, c.corner, c.ex, c.ey, c.d) } catch (e: IllegalArgumentException) { error(e.message ?: "bad corner") }
            var r = SsNative.retain(m)
            for (p in pts) {   // each corner is a plain z hole; change() keeps its input, so free the one before
                val (n, _) = change(AiAgent.Call.Hole(c.body, c.d, 'z', p[0], p[1], 0.0, c.depth, c.cbore, c.cdepth), r)!!
                SsNative.free(r); r = n
            }
            r to AiAgent.cornersWhat(c, pts)
        }
        is AiAgent.Call.HoleCircle -> {
            val bb = SsMove.bounds(m) ?: error("the body has no bounds")
            val a = if (c.depth <= 0) bb[2] - 1 else bb[5] - c.depth; val h = bb[5] + 1 - a
            var r = SsNative.retain(m)
            for (k in 0 until c.n) {
                val t = Math.toRadians(c.angle + 360.0 * k / c.n)
                r = op(r, ok(SsNative.cylinder(c.x + c.pcd / 2 * Math.cos(t), c.y + c.pcd / 2 * Math.sin(t), a, c.d / 2, h, 64), "hole"), SUBTRACT, "hole ${k + 1}")
            }
            r to "${c.n} holes Ø${f(c.d)} on PCD ${f(c.pcd)} " + (if (c.depth > 0) "${f(c.depth)} deep" else "through")
        }
        is AiAgent.Call.Fillet -> {
            val bb = SsMove.bounds(m) ?: error("the body has no bounds")
            val tol = 1e-4 * maxOf(1.0, bb[5] - bb[2])
            val ids = (0 until com.solidsketchapp.app.SsFaces.chainCount(m)).filter { i ->
                val ch = com.solidsketchapp.app.SsFaces.chain(m, i) ?: return@filter false
                val zs = (4 until ch.size step 3).map { ch[it + 2] }
                val xs = (4 until ch.size step 3).map { ch[it] }; val ys = (4 until ch.size step 3).map { ch[it + 1] }
                when (c.edges) { "top" -> zs.all { Math.abs(it - bb[5]) < tol }; "bottom" -> zs.all { Math.abs(it - bb[2]) < tol }
                    // a straight vertical edge: every point over the first one
                    "vertical" -> zs.max() - zs.min() > tol && xs.all { Math.abs(it - xs[0]) < tol } && ys.all { Math.abs(it - ys[0]) < tol }
                    else -> true }
            }
            if (ids.isEmpty()) error("the body has no ${c.edges} edges to round")
            val res = SsMove.filletEdges(m, ids.toIntArray(), c.chamfer, c.r, c.r, 0.0, 0.0, false)
            if (res[0] == 0L) error("${if (c.chamfer) "chamfer" else "fillet"} failed: ${SsMove.filletError()}")
            res[0] to (if (c.chamfer) "${ids.size} ${c.edges} edges chamfered ${f(c.r)}" else "${ids.size} ${c.edges} edges rounded R${f(c.r)}")
        }
        is AiAgent.Call.Mirror -> {
            val n = DoubleArray(3).also { it["xyz".indexOf(c.plane)] = 1.0 }
            val cp = ok(SsMove.transform(m, SsMove.mirror(DoubleArray(3) { k -> n[k] * c.at }, n)), "mirror")
            op(SsNative.retain(m), cp, UNION, "mirror") to "joined with its mirror image across ${c.plane} = ${f(c.at)}"
        }
        is AiAgent.Call.LinearPattern -> {
            var r = SsNative.retain(m)
            for (k in 1 until c.n) r = op(r, ok(SsMove.transform(m, SsMove.translation(doubleArrayOf(k * c.dx, k * c.dy, k * c.dz))), "copy"), UNION, "pattern copy ${k + 1}")
            r to "${c.n} in a row, step (${f(c.dx)}, ${f(c.dy)}, ${f(c.dz)})"
        }
        is AiAgent.Call.CircularPattern -> {
            val step = if (c.deg >= 360.0 - 1e-9) 360.0 / c.n else c.deg / (c.n - 1)
            var r = SsNative.retain(m)
            for (k in 1 until c.n) r = op(r, ok(SsMove.transform(m, AiGeom.rotationAbout(doubleArrayOf(c.x, c.y, 0.0), 'z', k * step)), "copy"), UNION, "pattern copy ${k + 1}")
            r to "${c.n} round x ${f(c.x)}, y ${f(c.y)}, ${f(step)}° apart"
        }
        is AiAgent.Call.Keyway -> {
            val rad = shaftRadius(m, c.z, c.z + c.length)
            if (c.t1 >= rad) error("t1 ${f(c.t1)} is not less than the shaft radius there (${f(rad)} mm)")
            val w = c.t1 + 2
            op(SsNative.retain(m), ok(SsNative.box(rad - c.t1, -c.b / 2, c.z, w, c.b, c.length), "keyway"), SUBTRACT, "keyway") to
                "keyway ${f(c.b)} x ${f(c.t1)} deep, z ${f(c.z)}..${f(c.z + c.length)} on the Ø${f(2 * rad)} part"
        }
        else -> AiScene.change(c, m)
    }

    /** The largest distance from the Z axis of the points of [m]'s triangles that reach into z0..z1 (a shaft's radius
     *  along a keyway). */
    private fun shaftRadius(m: Long, z0: Double, z1: Double): Double {
        val p = com.solidsketchapp.app.SsFile.points(m) ?: error("the body has no points")
        val t = com.solidsketchapp.app.SsFile.triangles(m) ?: error("the body has no triangles")
        var best = 0.0
        for (k in 0 until t.size / 3) {
            var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
            for (q in 0..2) { val z = p[3 * t[3 * k + q] + 2]; lo = minOf(lo, z); hi = maxOf(hi, z) }
            if (hi <= z0 + 1e-6 || lo >= z1 - 1e-6) continue
            for (q in 0..2) { val i = 3 * t[3 * k + q]; best = maxOf(best, Math.hypot(p[i], p[i + 1])) }
        }
        if (best <= 0) error("the body has nothing between z ${f(z0)} and ${f(z1)}")
        return best
    }

    /** A regular prism with [n] sides (4, 6, 8): across flats [af], height [h], base centre (x, y, z), a corner on X. */
    fun prism(n: Int, af: Double, h: Double, x: Double, y: Double, z: Double): Long {
        if (n == 6) return hexPrism(af, h, x, y, z)
        require(n == 4 || n == 8) { "sides must be 4, 6 or 8" }
        fun slab(deg: Double): Long {
            val b = ok(SsNative.box(x - af / 2, y - af / 2, z, af, af, h), "box")
            if (deg == 0.0) return b
            try { return ok(SsMove.transform(b, AiGeom.rotationAbout(doubleArrayOf(x, y, z), 'z', deg)), "rotate") } finally { SsNative.free(b) }
        }
        return if (n == 4) slab(0.0) else op(slab(0.0), slab(45.0), INTERSECT, "octagon")
    }

    private fun f(v: Double) = AiCommands.f(v)

    /** "x x y x z mm at x, y, z min..max, volume v mm3" (the text the model gets back, same as the editor's AiHost). */
    /** AI plan Phase 1: [c]'s profile in the app's sketch (lines, circles), its closed regions, the ones inside an odd
     *  number of profile loops (even-odd fill, so holes stay open) extruded on the plane and joined. 0 if nothing closed. */
    fun sketchExtrude(c: AiAgent.Call.SketchExtrude): Long {
        val sk = com.solidsketchapp.app.SsSketch
        val h = sk.create()
        try {
            val ls = c.segs
            for (i in 0 until ls.size / 4) sk.addLine(h, ls[4 * i], ls[4 * i + 1], ls[4 * i + 2], ls[4 * i + 3], 0)
            for (i in 0 until c.circles.size / 3) sk.addCircle(h, c.circles[3 * i], c.circles[3 * i + 1], c.circles[3 * i + 2], 0)
            val r = sk.regions(h)
            try {
                val d = sk.regionsData(r); var k = 1; val n = d[0].toInt()
                val inside = ArrayList<Int>()
                for (i in 0 until n) {
                    val x = d[k + 1]; val y = d[k + 2]; val loops = d[k + 3].toInt(); k += 4
                    repeat(loops) { k += 1 + 2 * d[k].toInt() }
                    k += 1 + 6 * d[k].toInt()
                    if (crossings(c, x, y) % 2 == 1) inside += i
                }
                val n3 = doubleArrayOf(c.u[1] * c.v[2] - c.u[2] * c.v[1], c.u[2] * c.v[0] - c.u[0] * c.v[2], c.u[0] * c.v[1] - c.u[1] * c.v[0])
                val plane = c.origin + c.u + c.v + n3
                var out = 0L
                for (i in inside) {
                    val m = sk.extrude(r, i, plane, c.from, c.to); if (m == 0L) continue
                    out = if (out == 0L) m else op(out, m, UNION, "profile regions")
                }
                return out
            } finally { sk.regionsFree(r) }
        } finally { sk.free(h) }
    }

    /** Profile edges crossed by a ray from (x, y) along +X (circles as 96 sides, as the sketch draws them). */
    private fun crossings(c: AiAgent.Call.SketchExtrude, x: Double, y: Double): Int {
        var n = 0
        fun seg(ax: Double, ay: Double, bx: Double, by: Double) {
            if ((ay > y) != (by > y) && x < ax + (y - ay) * (bx - ax) / (by - ay)) n++
        }
        val ls = c.segs
        for (i in 0 until ls.size / 4) seg(ls[4 * i], ls[4 * i + 1], ls[4 * i + 2], ls[4 * i + 3])
        for (i in 0 until c.circles.size / 3) { val cx = c.circles[3 * i]; val cy = c.circles[3 * i + 1]; val rr = c.circles[3 * i + 2]
            if (Math.hypot(x - cx, y - cy) < rr) n++ }
        return n
    }

    fun describe(mesh: Long): String {
        val bb = SsMove.bounds(mesh) ?: return "?"
        fun f(v: Double) = "%.1f".format(java.util.Locale.US, v)
        return "${f(bb[3] - bb[0])} x ${f(bb[4] - bb[1])} x ${f(bb[5] - bb[2])} mm at x ${f((bb[0] + bb[3]) / 2)}, " +
            "y ${f((bb[1] + bb[4]) / 2)}, z ${f(bb[2])}..${f(bb[5])}, volume ${f(Math.abs(SsNative.volume(mesh)))} mm3"
    }
}

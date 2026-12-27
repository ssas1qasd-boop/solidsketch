package com.solidsketchapp.app

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The .ss file of the web build v27, both ways (milestone 7, step 7.2; web ssDocument, docObject, ssEncode, ssDecode,
 * applyDoc), in Kotlin with Android's own org.json and java.util.zip (owner's M7 answer 1). Free of the native core,
 * so the JVM unit tests check it; the bodies' points and triangles come from and go to sscore (SsFile) in the Editor.
 *
 * - Header: { format: 'solidsketch', version: 1, app, unit: 'mm', name, savedAt, doc }, JSON, gzipped. Plain JSON opens
 *   too; gzip is known by its first two bytes.
 * - doc: v, nextId, colorIdx, sketchLines, sketchPlane (not on a face), paths, nextPathId, profiles, nextProfileId,
 *   bodies { id, name, color, hidden, shape { vp, tv } }, kept { plane, hidden, lines }.
 * - Owner's answers: full doubles (2); a circle written as its 96 lines plus a native-only exact circle, which the web
 *   build ignores and this app uses while the 96 lines are still there (3); a kept face plane with bodyId and loops, no
 *   faceId (6); everything this app does not use (profiles, paths, any field a newer web build adds, a web face plane's
 *   faceId) kept as it was and written back (5); app "SolidSketch Android" (10).
 */
object SsDoc {
    const val FORMAT = "solidsketch"
    const val EXT = ".ss"
    const val APP = "SolidSketch Android"
    const val CIRCLE_SEG = 96            // web: a circle is 96 lines
    const val NOT_SS = "This is not a SolidSketch file"
    const val NEWER = "This file was saved by a newer SolidSketch — update the app to open it"
    private const val NATIVE = "android" // native-only fields (answer 3): the web build ignores them
    private val KEYS = arrayOf("top", "front", "side")  // web PLANES keys, in SketchPlane.principal's order
    private val PLANE_KEYS = setOf("origin", "u", "v", "n", "name", "key", "bodyId", "loops")
    private val KEPT_KEYS = setOf("plane", "hidden", "lines", NATIVE)
    private val BODY_KEYS = setOf("id", "name", "color", "hidden", "shape")
    private val DOC_KEYS = setOf("v", "nextId", "colorIdx", "sketchLines", "sketchPlane", "kept", "bodies", NATIVE)

    class Error(message: String) : Exception(message)

    /** A sketch in its plane's coordinates: [lines] ax, ay, bx, by each, with their [shapes]; exact [circles] cx, cy,
     *  r, shape each. */
    class Sketch(val lines: DoubleArray, val shapes: IntArray, val circles: DoubleArray) {
        val lineCount get() = lines.size / 4
        val circleCount get() = circles.size / 4
        val isEmpty get() = lines.isEmpty() && circles.isEmpty()

        /** Every line, then every circle as its 96 sides: what the file's `lines` hold (web: the drawn segments). */
        fun segments(): List<DoubleArray> {
            val out = ArrayList<DoubleArray>(lineCount + CIRCLE_SEG * circleCount)
            for (i in 0 until lineCount) out.add(lines.copyOfRange(4 * i, 4 * i + 4))
            for (i in 0 until circleCount) {
                val r = ring(circles[4 * i], circles[4 * i + 1], circles[4 * i + 2], CIRCLE_SEG)
                for (k in 0 until CIRCLE_SEG) out.add(doubleArrayOf(r[k][0], r[k][1], r[k + 1][0], r[k + 1][1]))
            }
            return out
        }

        companion object {
            val EMPTY = Sketch(DoubleArray(0), IntArray(0), DoubleArray(0))
        }
    }

    class Kept(val plane: SketchPlane, val hidden: Boolean, val sketch: Sketch, val extra: String? = null)
    class Body(val id: Int, val name: String, val color: Int, val hidden: Boolean, val vp: DoubleArray, val tv: IntArray,
               val extra: String? = null)

    /**
     * A document. [sketch] / [plane]: the active sketch and its plane (read: only when it has lines and a plane, as the
     * web applyDoc; written: [plane] only when it is not on a face). [rest]: every part this app does not use, as JSON
     * text (profiles, paths, …), written back as it was.
     */
    class Doc(val nextId: Int, val colorIdx: Int, val sketch: Sketch, val plane: SketchPlane?, val kept: List<Kept>,
              val bodies: List<Body>, val rest: String = "{}") {
        /** How many profiles and paths this app keeps for the web build without showing them (answer 5). */
        val webOnly: IntArray get() {
            val r = JSONObject(rest)
            return intArrayOf(r.optJSONArray("profiles")?.length() ?: 0, r.optJSONArray("paths")?.length() ?: 0)
        }
    }

    class File(val name: String, val app: String, val unit: String, val savedAt: String, val doc: Doc)

    /** web ssBase: the name without .ss, unsafe characters made "-", "model" if nothing is left. */
    fun base(n: String?): String {
        val s = (if (n.isNullOrEmpty()) "model" else n).replace(Regex("\\.ss$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[\\\\/:*?\"<>|]+"), "-").trim()
        return s.ifEmpty { "model" }
    }

    /** n + 1 points round a circle, the last equal to the first (as SketchTools.ring). */
    fun ring(cx: Double, cy: Double, r: Double, n: Int): List<DoubleArray> =
        (0..n).map { val t = 2 * Math.PI * (it % n) / n; doubleArrayOf(cx + r * cos(t), cy + r * sin(t)) }

    // ---- writing ----

    /** The file's bytes (web ssEncode): the header with [doc], JSON, gzipped. [savedAt]: ISO time. */
    fun encode(name: String, savedAt: String, doc: Doc): ByteArray {
        val head = JSONObject()
        head.put("format", FORMAT)
        head.put("version", 1)
        head.put("app", APP)
        head.put("unit", "mm")
        head.put("name", base(name))
        head.put("savedAt", savedAt)
        head.put("doc", docJson(doc))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).bufferedWriter(Charsets.UTF_8).use { JsonOut.write(head, it) }
        return out.toByteArray()
    }

    fun docJson(doc: Doc): JSONObject {
        val rest = JSONObject(doc.rest)
        val o = JSONObject()
        o.put("v", 1)
        o.put("nextId", doc.nextId)
        o.put("colorIdx", doc.colorIdx)
        val onFace = doc.plane?.bodyId != null
        o.put("sketchLines", if (onFace || doc.plane == null) JSONArray() else linesJson(doc.sketch))
        o.put("sketchPlane", if (doc.plane != null && !onFace) planeJson(doc.plane) else JSONObject.NULL)
        o.put("paths", rest.opt("paths") ?: JSONArray())
        o.put("nextPathId", rest.opt("nextPathId") ?: 1)
        o.put("profiles", rest.opt("profiles") ?: JSONArray())
        o.put("nextProfileId", rest.opt("nextProfileId") ?: 1)
        for (k in rest.keys()) if (!o.has(k) && k !in DOC_KEYS) o.put(k, rest.get(k))
        val bodies = JSONArray()
        for (b in doc.bodies) {
            val e = if (b.extra != null) JSONObject(b.extra) else JSONObject()
            e.put("id", b.id)
            e.put("name", b.name)
            e.put("color", b.color)
            e.put("hidden", b.hidden)
            e.put("shape", JSONObject().put("vp", JSONArray(b.vp)).put("tv", JSONArray(b.tv)))
            bodies.put(e)
        }
        o.put("bodies", bodies)
        // answer 4: the active sketch on a face goes in as one more kept sketch on that face plane
        val kept = if (onFace && !doc.sketch.isEmpty) doc.kept + Kept(doc.plane!!, false, doc.sketch) else doc.kept
        val ks = JSONArray()
        for (k in kept) {
            val e = if (k.extra != null) JSONObject(k.extra) else JSONObject()
            e.put("plane", planeJson(k.plane))
            e.put("hidden", k.hidden)
            e.put("lines", linesJson(k.sketch))
            nativeJson(k.sketch)?.let { e.put(NATIVE, it) }
            ks.put(e)
        }
        o.put("kept", ks)
        if (!onFace && doc.plane != null) nativeJson(doc.sketch)?.let { o.put(NATIVE, JSONObject().put("sketch", it)) }
        return o
    }

    private fun vec(b: DoubleArray, at: Int) = JSONArray().put(b[at]).put(b[at + 1]).put(b[at + 2])

    private fun pt(x: Double, y: Double) = JSONArray().put(x).put(y)

    private fun linesJson(s: Sketch): JSONArray {
        val a = JSONArray()
        for (l in s.segments()) a.put(JSONArray().put(pt(l[0], l[1])).put(pt(l[2], l[3])))
        return a
    }

    /** Answer 3: how many of the lines are lines, their shapes, and the exact circles the rest stand for. */
    private fun nativeJson(s: Sketch): JSONObject? {
        if (s.isEmpty) return null
        val circles = JSONArray()
        for (i in 0 until s.circleCount)
            circles.put(JSONArray().put(s.circles[4 * i]).put(s.circles[4 * i + 1]).put(s.circles[4 * i + 2]).put(s.circles[4 * i + 3].toInt()))
        return JSONObject().put("lines", s.lineCount).put("shapes", JSONArray(s.shapes)).put("circles", circles)
    }

    fun planeJson(p: SketchPlane): JSONObject {
        val o = if (p.extra != null) JSONObject(p.extra) else JSONObject()
        o.put("origin", vec(p.basis, 0))
        o.put("u", vec(p.basis, 3))
        o.put("v", vec(p.basis, 6))
        o.put("n", vec(p.basis, 9))
        val principal = p.principal
        when {
            p.bodyId != null -> {  // a face plane (web: origin, u, v, n, bodyId, faceId, loops; no faceId here, answer 6)
                o.put("bodyId", p.bodyId)
                val loops = JSONArray()
                for (l in p.loopList()) {
                    val a = JSONArray()
                    for (i in 0 until l.size / 2) a.put(pt(l[2 * i], l[2 * i + 1]))
                    loops.put(a)
                }
                o.put("loops", loops)
            }
            principal != null -> { o.put("key", KEYS[principal]); o.put("name", p.name) }
            p.moved -> { o.put("key", "moved"); o.put("name", p.name) }
            else -> o.put("name", p.name)
        }
        return o
    }

    // ---- reading ----

    /** web ssDecode: gzip known by its first two bytes, then JSON; NOT_SS or NEWER as the web build says them. */
    fun decode(bytes: ByteArray): File {
        val raw = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())
            try { GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() } } catch (e: Exception) { throw Error(NOT_SS) }
        else bytes
        val head = try { JSONObject(String(raw, Charsets.UTF_8)) } catch (e: JSONException) { throw Error(NOT_SS) }
        val doc = head.optJSONObject("doc")
        if (head.optString("format") != FORMAT || doc == null) throw Error(NOT_SS)
        val version = head.opt("version")
        if (version is Number && version.toDouble() > 1) throw Error(NEWER)
        return File(head.optString("name", "model"), head.optString("app", ""), head.optString("unit", "mm"),
            head.optString("savedAt", ""), docOf(doc))
    }

    fun docOf(o: JSONObject): Doc {
        val bodies = ArrayList<Body>()
        o.optJSONArray("bodies")?.let { a ->
            for (i in 0 until a.length()) {
                val b = a.optJSONObject(i) ?: continue
                val shape = b.optJSONObject("shape")
                bodies.add(Body((b.opt("id") as? Number)?.toInt() ?: 0, b.optString("name", "Body"),
                    (b.opt("color") as? Number)?.toInt() ?: 0x5c9eed, b.optBoolean("hidden", false),
                    doubles(shape?.optJSONArray("vp")), ints(shape?.optJSONArray("tv")), extraOf(b, BODY_KEYS)))
            }
        }
        val names = bodies.associate { it.id to it.name }
        val kept = ArrayList<Kept>()
        o.optJSONArray("kept")?.let { a ->
            for (i in 0 until a.length()) {
                val k = a.optJSONObject(i) ?: continue
                val p = k.optJSONObject("plane")?.let { planeOf(it, names) } ?: continue
                kept.add(Kept(p, k.optBoolean("hidden", false), sketchOf(k.optJSONArray("lines"), k.optJSONObject(NATIVE)),
                    extraOf(k, KEPT_KEYS)))
            }
        }
        // web applyDoc: the active sketch only when it has lines and a plane
        var sketch = sketchOf(o.optJSONArray("sketchLines"), o.optJSONObject(NATIVE)?.optJSONObject("sketch"))
        var plane = o.optJSONObject("sketchPlane")?.let { planeOf(it, names) }
        if (sketch.isEmpty || plane == null) { sketch = Sketch.EMPTY; plane = null }
        val rest = JSONObject()
        for (k in o.keys()) if (k !in DOC_KEYS) rest.put(k, o.get(k))
        var nextId = (o.opt("nextId") as? Number)?.toInt()?.takeIf { it > 0 } ?: 1
        for (b in bodies) nextId = maxOf(nextId, b.id + 1)
        return Doc(nextId, (o.opt("colorIdx") as? Number)?.toInt() ?: 0, sketch, plane, kept, bodies, rest.toString())
    }

    private fun doubles(a: JSONArray?): DoubleArray = if (a == null) DoubleArray(0) else DoubleArray(a.length()) { a.optDouble(it) }

    private fun ints(a: JSONArray?): IntArray = if (a == null) IntArray(0) else IntArray(a.length()) { a.optInt(it, -1) }

    private fun extraOf(o: JSONObject, known: Set<String>): String? {
        val e = JSONObject()
        for (k in o.keys()) if (k !in known) e.put(k, o.get(k))
        return if (e.length() == 0) null else e.toString()
    }

    private fun vec3(a: JSONArray?): DoubleArray? {
        if (a == null || a.length() < 3) return null
        val v = DoubleArray(3) { a.optDouble(it) }
        return if (v.all { it.isFinite() }) v else null
    }

    /** A plane from a file; a face plane without a name (web) is called after its body. Null if it is broken. */
    fun planeOf(o: JSONObject, bodyNames: Map<Int, String> = emptyMap()): SketchPlane? {
        val origin = vec3(o.optJSONArray("origin")) ?: return null
        val u = vec3(o.optJSONArray("u")) ?: return null
        val v = vec3(o.optJSONArray("v")) ?: return null
        val n = vec3(o.optJSONArray("n")) ?: return null
        val basis = origin + u + v + n
        val bodyId = (o.opt("bodyId") as? Number)?.toInt()
        val principal = KEYS.indexOf(o.optString("key")).takeIf { it >= 0 && bodyId == null }
        val given = o.opt("name") as? String
        val name = given ?: when {
            bodyId != null -> "Face of ${bodyNames[bodyId] ?: "a body"}"
            principal != null -> SketchPlane.PRINCIPAL_NAMES[principal]
            o.optString("key") == "moved" -> SketchPlane.MOVED_NAME
            else -> "Sketch plane"
        }
        val loops = if (bodyId == null) null else o.optJSONArray("loops")?.let { a ->
            val flat = ArrayList<Double>()
            var count = 0
            for (i in 0 until a.length()) {
                val l = a.optJSONArray(i) ?: continue
                val pts = ArrayList<Double>()
                for (j in 0 until l.length()) {
                    val p = l.optJSONArray(j) ?: continue
                    pts.add(p.optDouble(0)); pts.add(p.optDouble(1))
                }
                count++
                flat.add((pts.size / 2).toDouble()); flat.addAll(pts)
            }
            (listOf(count.toDouble()) + flat).toDoubleArray()
        }
        return SketchPlane(basis, name, principal, bodyId, loops, extraOf(o, PLANE_KEYS))
    }

    /** A sketch from a file's lines: with the native field (answer 3) and its 96 lines of each circle still there, the
     *  exact circles and the lines' shapes come back; otherwise every line is a line of its own (a web sketch). */
    fun sketchOf(lines: JSONArray?, nat: JSONObject?): Sketch {
        val segs = ArrayList<DoubleArray>()
        if (lines != null) for (i in 0 until lines.length()) {
            val l = lines.optJSONArray(i) ?: continue
            val a = l.optJSONArray(0) ?: continue
            val b = l.optJSONArray(1) ?: continue
            val s = doubleArrayOf(a.optDouble(0), a.optDouble(1), b.optDouble(0), b.optDouble(1))
            if (s.all { it.isFinite() }) segs.add(s)
        }
        exact(segs, nat)?.let { return it }
        return Sketch(DoubleArray(4 * segs.size) { segs[it / 4][it % 4] }, IntArray(segs.size) { it }, DoubleArray(0))
    }

    private fun exact(segs: List<DoubleArray>, nat: JSONObject?): Sketch? {
        if (nat == null) return null
        val n = nat.optInt("lines", -1)
        val shapes = nat.optJSONArray("shapes")
        val cs = nat.optJSONArray("circles") ?: JSONArray()
        if (n < 0 || shapes == null || shapes.length() != n || n + CIRCLE_SEG * cs.length() != segs.size) return null
        val circles = DoubleArray(4 * cs.length())
        for (i in 0 until cs.length()) {
            val c = cs.optJSONArray(i) ?: return null
            for (k in 0..3) circles[4 * i + k] = c.optDouble(k)
            if (!circles.copyOfRange(4 * i, 4 * i + 4).all { it.isFinite() }) return null
            val r = ring(circles[4 * i], circles[4 * i + 1], circles[4 * i + 2], CIRCLE_SEG)
            val tol = 1e-9 * (1 + abs(circles[4 * i]) + abs(circles[4 * i + 1]) + abs(circles[4 * i + 2]))
            for (k in 0 until CIRCLE_SEG) {
                val s = segs[n + CIRCLE_SEG * i + k]
                if (abs(s[0] - r[k][0]) > tol || abs(s[1] - r[k][1]) > tol || abs(s[2] - r[k + 1][0]) > tol ||
                    abs(s[3] - r[k + 1][1]) > tol) return null  // the circle was changed by the web build
            }
        }
        return Sketch(DoubleArray(4 * n) { segs[it / 4][it % 4] }, IntArray(n) { shapes.optInt(it) }, circles)
    }
}

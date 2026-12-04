package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** AI plan Phase 1, second source (owner 2026-12-03): a DeepCAD model (cad_json: sketches + extrudes from public Onshape
 *  documents, MIT, https://github.com/ChrisWu1997/DeepCAD; tests and examples only, never in the APK) turned into the
 *  app's sketch + extrude calls ([AiAgent.Call.SketchExtrude]). Rules as DeepCAD's own cadlib/visualize.py: one body,
 *  NewBody / Join = union, Cut = subtract, Intersect = intersect; one side 0..e1, symmetric -e1..e1, two sides -e2..e1
 *  (side two always opposite side one, also when e1 < 0, as the stored boxes show).
 *  Metres become mm (3 decimals, the same on the drawing and in the calls); arcs stay arcs (start, end, centre, sweep). */
object AiDeepCad {
    class Unsupported(why: String) : Exception(why)

    /** Owner 2026-12-04: no model is skipped for its size. A model whose largest size is over the app's 10 m, under
     *  [TINY_MM], or with an extrude shorter than the app's [AiAgent.MIN_MM], is scaled uniformly so its largest size
     *  is about 200 mm (factor to 3 significant figures); shape and steps are kept. */
    const val TINY_MM = 5.0
    private var k = 1.0

    /** The scale factor [sample] used for the last model (1 = not scaled). */
    var lastScale = 1.0; private set

    /** The model as a factory sample (name = its DeepCAD id), scaled when its size needs it (see [TINY_MM]). */
    fun sample(id: String, d: JSONObject, n: Int): AiFactory.Sample {
        k = 1.0
        val s1 = build(id, d, n, 1.0)
        val (big, shortest) = extent(s1.calls)
        if (big <= AiAgent.MAX_MM && big >= TINY_MM && shortest >= AiAgent.MIN_MM) { lastScale = 1.0; return s1 }
        val f = 200.0 / big; val e = Math.floor(Math.log10(f)) - 2; val fac = Math.round(f / Math.pow(10.0, e)) * Math.pow(10.0, e)
        k = fac
        try { return build(id, d, n, fac).also { lastScale = fac } } finally { k = 1.0 }
    }

    /** The largest size (mm) of the box round every extrude of [calls], and the shortest extrude. */
    private fun extent(calls: List<AiAgent.Call>): Pair<Double, Double> {
        val lo = DoubleArray(3) { Double.MAX_VALUE }; val hi = DoubleArray(3) { -Double.MAX_VALUE }; var shortest = Double.MAX_VALUE
        for (c in calls) { c as AiAgent.Call.SketchExtrude
            var x0 = Double.MAX_VALUE; var x1 = -x0; var y0 = x0; var y1 = -x0
            val ls = c.segs; for (i in 0 until ls.size / 2) { x0 = minOf(x0, ls[2 * i]); x1 = maxOf(x1, ls[2 * i]); y0 = minOf(y0, ls[2 * i + 1]); y1 = maxOf(y1, ls[2 * i + 1]) }
            for (i in 0 until c.circles.size / 3) { val r = c.circles[3 * i + 2]
                x0 = minOf(x0, c.circles[3 * i] - r); x1 = maxOf(x1, c.circles[3 * i] + r); y0 = minOf(y0, c.circles[3 * i + 1] - r); y1 = maxOf(y1, c.circles[3 * i + 1] + r) }
            val u = c.u; val v = c.v; val nn = doubleArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
            for (x in listOf(x0, x1)) for (y in listOf(y0, y1)) for (z in listOf(c.from, c.to)) for (j in 0..2) {
                val q = c.origin[j] + x * u[j] + y * v[j] + z * nn[j]; lo[j] = minOf(lo[j], q); hi[j] = maxOf(hi[j], q) }
            shortest = minOf(shortest, c.to - c.from)
        }
        return maxOf(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]) to shortest
    }

    private fun build(id: String, d: JSONObject, n: Int, scale: Double): AiFactory.Sample {
        val ents = d.getJSONObject("entities"); val seq = d.getJSONArray("sequence")
        val calls = ArrayList<AiAgent.Call>(); val notes = ArrayList<String>(); val feats = JSONArray()
        var sketchNo = 0; val sketchNames = HashMap<String, Int>()
        for (k in 0 until seq.length()) {
            val step = seq.getJSONObject(k); if (step.getString("type") != "ExtrudeFeature") continue
            val e = ents.getJSONObject(step.getString("entity"))
            if (e.getJSONObject("start_extent").getString("type") != "ProfilePlaneStartDefinition") throw Unsupported("extrude from an offset start")
            val type = e.getString("extent_type")
            val e1 = mm(e.getJSONObject("extent_one").getJSONObject("distance").getDouble("value"))
            val e2 = if (type == "TwoSidesFeatureExtentType") mm(e.getJSONObject("extent_two").getJSONObject("distance").getDouble("value")) else 0.0
            for (t in listOf("extent_one", "extent_two")) e.optJSONObject(t)?.optJSONObject("taper_angle")?.let { if (abs(it.optDouble("value", 0.0)) > 1e-9) throw Unsupported("tapered extrude") }
            val (from, to) = when (type) { "OneSideFeatureExtentType" -> 0.0 to e1; "SymmetricFeatureExtentType" -> -abs(e1) to abs(e1)
                // side two goes the other way from side one (a negative e1 flips side one: 0096/00969646 spans e1..+e2)
                "TwoSidesFeatureExtentType" -> { val b2 = if (e1 >= 0) -e2 else e2; minOf(0.0, e1, b2) to maxOf(0.0, e1, b2) }
                else -> throw Unsupported("extent $type") }
            if (abs(to - from) < 1e-9) throw Unsupported("zero-length extrude")
            val opName = e.getString("operation")
            val profs = e.getJSONArray("profiles")
            for (p in 0 until profs.length()) {
                val ref = profs.getJSONObject(p); val sk = ents.getJSONObject(ref.getString("sketch"))
                val no = sketchNames.getOrPut(ref.getString("sketch")) { ++sketchNo }
                val tr = sk.getJSONObject("transform")
                val origin = v3(tr.getJSONObject("origin")).map { mm(it) }.toDoubleArray()
                val u = v3(tr.getJSONObject("x_axis")).map { r3(it) }.toDoubleArray(); val v = v3(tr.getJSONObject("y_axis")).map { r3(it) }.toDoubleArray()
                val loops = sk.getJSONObject("profiles").getJSONObject(ref.getString("profile")).getJSONArray("loops")
                val lines = ArrayList<Double>(); val circles = ArrayList<Double>(); val arcs = ArrayList<Double>(); val said = ArrayList<String>()
                for (li in 0 until loops.length()) {
                    val curves = loops.getJSONObject(li).getJSONArray("profile_curves")
                    val ent = ArrayList<String>()
                    for (ci in 0 until curves.length()) {
                        val c = curves.getJSONObject(ci)
                        when (c.getString("type")) {
                            "Line3D" -> { val a = xy(c.getJSONObject("start_point")); val b = xy(c.getJSONObject("end_point"))
                                if (hypot(b[0] - a[0], b[1] - a[1]) > 1e-6) { lines += listOf(a[0], a[1], b[0], b[1]); ent += "line ${p2(a)} to ${p2(b)}" } }
                            "Arc3D" -> { val q = arc(c); arcs += q.toList()
                                ent += "arc ${p2(doubleArrayOf(q[0], q[1]))} to ${p2(doubleArrayOf(q[2], q[3]))}, centre ${p2(doubleArrayOf(q[4], q[5]))}, sweep ${n3(q[6])}°" }
                            "Circle3D" -> { val ctr = xy(c.getJSONObject("center_point")); val r = mm(c.getDouble("radius"))
                                circles += listOf(ctr[0], ctr[1], r); said += "circle centre ${p2(ctr)} r ${n3(r)} (Ø${n3(2 * r)})" }
                            else -> throw Unsupported("curve ${c.getString("type")}")
                        }
                    }
                    if (ent.isNotEmpty()) said += "outline: " + ent.joinToString(", ")
                }
                val op = if (calls.isEmpty()) "new" else when (opName) { "NewBodyFeatureOperation", "JoinFeatureOperation" -> "union"
                    "CutFeatureOperation" -> "subtract"; "IntersectFeatureOperation" -> "intersect"; else -> throw Unsupported("operation $opName") }
                if (calls.isEmpty() && opName != "NewBodyFeatureOperation" && opName != "JoinFeatureOperation") throw Unsupported("first extrude is $opName")
                val call = AiAgent.Call.SketchExtrude(origin, u, v, lines.toDoubleArray(), circles.toDoubleArray(), minOf(from, to), maxOf(from, to), op,
                    if (op == "new") "" else "Extrude 1", arcs.toDoubleArray())
                // the same join/cut twice in a row changes nothing (DeepCAD 060, 191): keep one, so the map has no repeated line
                if (op != "new" && calls.isNotEmpty() && AiFactory.json(calls.last()) == AiFactory.json(call)) continue
                calls += call
                val nrm = doubleArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
                notes += "${calls.size}. Sketch $no on the plane through (${origin.joinToString(", ") { n3(it) }}), " +
                    "x axis u (${u.joinToString(", ") { n3(it) }}), y axis v (${v.joinToString(", ") { n3(it) }}), normal (${nrm.joinToString(", ") { n3(r3(it)) }}): ${said.joinToString("; ")}."
                notes += "   Extrude ${n3(minOf(from, to))} to ${n3(maxOf(from, to))} along the normal: " +
                    when (op) { "new" -> "new body"; "union" -> "joined"; "subtract" -> "cut"; else -> "intersected" } + "."
                feats.put(JSONObject().put("id", "F${calls.size}").put("type", "sketch_extrude").put("sketch", no).put("op", op)
                    .put("from", minOf(from, to)).put("to", maxOf(from, to)).put("loops", loops.length()).put("deepcad_extent", type))
            }
        }
        if (calls.isEmpty()) throw Unsupported("no extrude")
        val bb = d.optJSONObject("properties")?.optJSONObject("bounding_box")
        if (bb != null) feats.put(JSONObject().put("type", "deepcad_bounding_box_mm").put("min", JSONArray(v3(bb.getJSONObject("min_point")).map { mm(it) }))
            .put("max", JSONArray(v3(bb.getJSONObject("max_point")).map { mm(it) })))
        if (scale != 1.0) feats.put(JSONObject().put("type", "deepcad_scale").put("factor", scale))
        val wrapped = wrap((if (scale != 1.0) listOf("Scaled ×${AiSheet.num3(scale)} from the DeepCAD model (owner rule: largest size about 200 mm); shape and steps kept.") else emptyList()) + notes)
        return AiFactory.Sample("deepcad", n, "DeepCAD model $id", wrapped + "One body. Source: DeepCAD (MIT), public Onshape model $id.",
            listOf("Part $id: ${calls.size} sketch extrude${if (calls.size == 1) "" else "s"}"), feats, calls, null, 1)
    }

    /** The DeepCAD bounding box (mm) from [sample]'s features, or null. */
    fun bbox(s: AiFactory.Sample): DoubleArray? {
        for (i in 0 until s.features.length()) { val f = s.features.getJSONObject(i)
            if (f.optString("type") == "deepcad_bounding_box_mm") { val a = f.getJSONArray("min"); val b = f.getJSONArray("max")
                return doubleArrayOf(a.getDouble(0), a.getDouble(1), a.getDouble(2), b.getDouble(0), b.getDouble(1), b.getDouble(2)) } }
        return null
    }

    /** mm, 3 decimals: the numbers on the drawing and in the calls are the same (owner 2026-12-04: copy, never compute). */
    private fun mm(m: Double) = r3(m * 1000 * k)
    private fun r3(v: Double) = Math.round(v * 1000) / 1000.0 + 0.0
    /** A value as the drawing prints it: the same 2 decimals as the calls (AiFactory.json), so the map's number check
     *  finds every call number on the drawing (the factory check refused 118 DeepCAD maps with 3-decimal notes). */
    private fun n3(v: Double): String = AiSheet.num(r3(v))
    private fun p2(p: DoubleArray) = "(${n3(p[0])}, ${n3(p[1])})"
    private fun v3(o: JSONObject) = doubleArrayOf(o.getDouble("x"), o.getDouble("y"), o.getDouble("z"))
    private fun xy(o: JSONObject) = doubleArrayOf(mm(o.getDouble("x")), mm(o.getDouble("y")))

    /** An arc as the drawing gives it: start, end, centre (mm, 3 decimals) and the signed sweep in degrees (+ counter-
     *  clockwise from start to end), the direction DeepCAD's start / end angles and normal give. */
    private fun arc(c: JSONObject): DoubleArray {
        val s = xy(c.getJSONObject("start_point")); val e = xy(c.getJSONObject("end_point")); val ctr = xy(c.getJSONObject("center_point"))
        // DeepCAD: point(t) = centre + r (cos t ref + sin t perp), perp = normal x ref, t from start_angle to end_angle
        // (counter-clockwise in the plane when the normal is +Z); the arc runs from whichever end point(start_angle) is at
        val a0 = c.getDouble("start_angle"); val a1 = c.getDouble("end_angle"); val sw = abs(Math.toDegrees(a1 - a0))
        val ref = c.getJSONObject("reference_vector").let { doubleArrayOf(it.getDouble("x"), it.getDouble("y")) }
        val nz = c.getJSONObject("normal").getDouble("z").let { if (it < 0) -1.0 else 1.0 }
        val perp = doubleArrayOf(-ref[1] * nz, ref[0] * nz); val r = mm(c.getDouble("radius"))
        val p0 = doubleArrayOf(ctr[0] + r * (cos(a0) * ref[0] + sin(a0) * perp[0]), ctr[1] + r * (cos(a0) * ref[1] + sin(a0) * perp[1]))
        val ccw = (if (a1 >= a0) 1.0 else -1.0) * nz  // the turn from a0 to a1 in the plane
        val fromS = hypot(p0[0] - s[0], p0[1] - s[1]) <= hypot(p0[0] - e[0], p0[1] - e[1])
        val sign = if (fromS) ccw else -ccw
        return doubleArrayOf(s[0], s[1], e[0], e[1], ctr[0], ctr[1], r3(sign * sw))
    }

    /** Long note lines cut to about 120 characters for the sheet. */
    private fun wrap(lines: List<String>): List<String> = lines.flatMap { l ->
        if (l.length <= 120) listOf(l) else { val o = ArrayList<String>(); var cur = ""
            for (w in l.split(' ')) { if (cur.length + w.length + 1 > 120) { o += cur; cur = "   $w" } else cur = if (cur.isEmpty()) w else "$cur $w" }
            if (cur.isNotBlank()) o += cur; o } }
}

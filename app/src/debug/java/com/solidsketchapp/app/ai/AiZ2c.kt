package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject

/** Zero-to-CAD samples (docs/ai/ZERO-TO-CAD.md): tools/z2c/convert.py's calls (world numbers, the host's body names) as a
 *  factory sample. The drawing gives one numbered step per call with every number of that call, the way the DeepCAD
 *  drawings do; the check volume is CadQuery's own (± 0.5 %), the box CadQuery's (± 1 %). Never committed. */
object AiZ2c {
    fun sample(o: JSONObject, n: Int): AiFactory.Sample {
        val id = o.getString("uuid").take(8)
        val calls = ArrayList<AiAgent.Call>(); val notes = ArrayList<String>(); val stepOf = HashMap<String, Int>()
        val lines = o.getJSONArray("calls"); var made = 0; val seenLines = HashSet<String>()
        // owner 2026-12-05: each number exactly as the map line writes it (the call read back from AiFactory.json: 2 decimals
        // for positions, 3 for directions and the AiCommands tools); rounding to 2 here made the map refuse 0.966 / 1.124
        fun num(v: Double) = java.math.BigDecimal.valueOf(Math.round(v * 1e6) / 1e6 + 0.0).stripTrailingZeros().toPlainString()
        fun pt(a: DoubleArray) = a.joinToString(", ", "(", ")") { num(it) }
        for (i in 0 until lines.length()) {
            val line = lines.getJSONObject(i).toString()
            val c0 = (AiAgent.validate(line) as? AiAgent.Parsed.Tool ?: throw IllegalArgumentException("call ${i + 1}: ${AiAgent.validate(line)}")).call
            val c = (AiAgent.validate(AiFactory.json(c0)).let { it as? AiAgent.Parsed.Tool ?: throw IllegalArgumentException("call ${i + 1} written back: $it") }).call
            if (lines.getJSONObject(i).toString() in seenLines) throw IllegalArgumentException("call ${i + 1} repeats an earlier call: the map refuses a line written twice")
            seenLines += lines.getJSONObject(i).toString()
            calls += c; val k = calls.size
            fun ref(body: String) = "the body of step ${stepOf[body] ?: throw IllegalArgumentException("no step for $body")}"
            fun created(kind: String) { made++; stepOf["$kind $made"] = k }
            notes += "$k. " + when (c) {
                is AiAgent.Call.Block -> { created("Box"); "Block x ${num(c.x0)} to ${num(c.x1)}, y ${num(c.y0)} to ${num(c.y1)}, z ${num(c.z0)} to ${num(c.z1)}: new body." }
                is AiAgent.Call.Cylinder -> { created("Cylinder"); "Cylinder Ø${num(c.dia)}, height ${num(c.h)}, base centre ${pt(doubleArrayOf(c.x, c.y, c.z))}: new body." }
                is AiAgent.Call.Sphere -> { created("Sphere"); "Sphere Ø${num(c.dia)}, centre ${pt(doubleArrayOf(c.x, c.y, c.z))}: new body." }
                is AiAgent.Call.Revolve -> { created("Revolve")
                    "Revolve the outline (r, z) " + (0 until c.profile.size / 2).joinToString(", ") { "(${num(c.profile[2 * it])}, ${num(c.profile[2 * it + 1])})" } +
                        " by ${num(c.deg)}° about the vertical axis through (${num(c.x)}, ${num(c.y)}): new body." }
                is AiAgent.Call.SketchExtrude -> { created("Extrude")
                    val s = ArrayList<String>()
                    for (q in 0 until c.lines.size / 4) s += "line (${num(c.lines[4 * q])}, ${num(c.lines[4 * q + 1])}) to (${num(c.lines[4 * q + 2])}, ${num(c.lines[4 * q + 3])})"
                    for (q in 0 until c.arcs.size / 7) s += "arc (${num(c.arcs[7 * q])}, ${num(c.arcs[7 * q + 1])}) to (${num(c.arcs[7 * q + 2])}, ${num(c.arcs[7 * q + 3])}) " +
                        "centre (${num(c.arcs[7 * q + 4])}, ${num(c.arcs[7 * q + 5])}) sweep ${num(c.arcs[7 * q + 6])}°"
                    for (q in 0 until c.circles.size / 3) s += "circle centre (${num(c.circles[3 * q])}, ${num(c.circles[3 * q + 1])}) radius ${num(c.circles[3 * q + 2])}"
                    val nrm = doubleArrayOf(c.u[1] * c.v[2] - c.u[2] * c.v[1], c.u[2] * c.v[0] - c.u[0] * c.v[2], c.u[0] * c.v[1] - c.u[1] * c.v[0])
                    "Sketch on the plane through ${pt(c.origin)}, x axis u ${pt(c.u)}, y axis v ${pt(c.v)}, normal ${pt(nrm)}: ${s.joinToString(", ")}.\n" +
                        "   Extrude ${num(c.from)} to ${num(c.to)} along the normal: new body." }
                is AiAgent.Call.Loft -> { created("Loft")
                    "Loft through ${c.sections.size} horizontal sections (" + (if (c.smooth) "smooth" else "straight") + "): " + c.sections.joinToString("; ") { s ->
                        "z ${num(s[0])}: " + (if (s.size == 2) "circle Ø${num(s[1])} centred on (${num(c.x)}, ${num(c.y)})"
                            else "outline " + (0 until (s.size - 1) / 2).joinToString(", ") { "(${num(s[1 + 2 * it])}, ${num(s[2 + 2 * it])})" }) } + ": new body." }
                is AiAgent.Call.Sweep -> { created("Sweep")
                    val path = (0 until c.path.size / 3).joinToString(", ") { pt(doubleArrayOf(c.path[3 * it], c.path[3 * it + 1], c.path[3 * it + 2])) }
                    (if (c.d > 0) "Sweep a circle Ø${num(c.d)}" else "Sweep the section (u, v) " +
                        (0 until c.profile.size / 2).joinToString(", ") { "(${num(c.profile[2 * it])}, ${num(c.profile[2 * it + 1])})" }) +
                        " square to the path at its start, along the path $path, " + (if (c.round > 0) "corners rounded R${num(c.round)}" else "sharp corners") + ": new body." }
                is AiAgent.Call.Combine -> "${ref(c.with)} " + when (c.op) { "union" -> "joined to"; "subtract" -> "cut from"; else -> "intersected with" } + " ${ref(c.target)}."
                is AiAgent.Call.Fillet -> "${if (c.chamfer) "Chamfer" else "Round"} the ${c.edges} edges of ${ref(c.body)}: ${if (c.chamfer) "chamfer ${num(c.r)}" else "R${num(c.r)}"}."
                is AiAgent.Call.Mirror -> "Mirror ${ref(c.body)} across ${c.plane} = ${num(c.at)} and join the copy."
                is AiAgent.Call.Shell -> "Hollow ${ref(c.body)} to a wall of ${num(c.t)}, closed."
                else -> throw IllegalArgumentException("no drawing step for ${c.javaClass.simpleName}")
            }
            // a step that changes a body keeps that body's step for later steps (the host keeps the target's name)
        }
        val t = o.getJSONObject("truth"); val bb = t.getJSONArray("bbox")
        val feats = JSONArray().put(JSONObject().put("type", "deepcad_bounding_box_mm")
            .put("min", JSONArray(listOf(bb.getDouble(0), bb.getDouble(1), bb.getDouble(2)))).put("max", JSONArray(listOf(bb.getDouble(3), bb.getDouble(4), bb.getDouble(5)))))
            .put(JSONObject().put("type", "z2c").put("uuid", o.getString("uuid")).put("ops", o.getJSONArray("ops")).put("split", o.getString("split")))
        // owner 2026-12-05: no id in the title (its digits were read as a drawing number); lines wrapped at a space (a long
        // step line was broken inside 31.64 on the sheet). The id stays in the source line, which the map checks skip.
        return AiFactory.Sample("z2c", n, "Zero-to-CAD model", AiDeepCad.wrap(notes.flatMap { it.split("\n") }) + "One body. Source: Zero-to-CAD 1M (Apache-2.0), sample $id.",
            listOf("Part $id: ${calls.size} steps"), feats, calls, t.getDouble("volume"), 1)
    }
}

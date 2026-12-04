package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** AI plan Phase 1 (owner 2026-12-03): the data factory. Families of parts with random (seeded, repeatable) parameters.
 *  Each [Sample] holds what the drawing says ([notes], [parts]), the feature table ([features]), the exact tool calls the
 *  agent would send ([calls], the app's own grammar) and, where a formula exists, the part's volume ([formula]).
 *  The builder (AiFactoryTest on the JVM, the app later) runs the calls on sscore, writes the .ss and the PDF. */
object AiFactory {
    class Sample(val family: String, val n: Int, val title: String, val notes: List<String>, val parts: List<String>,
                 val features: JSONArray, val calls: List<AiAgent.Call>, val formula: Double?, val bodies: Int,
                 /** Owner 2026-12-04 (docs/ai/ID-FRAMES.md): per call, the part-id prefix and name for map.jsonl (null = by tool). */
                 val tags: List<Pair<String, String>?> = emptyList()) {
        /** The calls as the agent writes them (one JSON line each), parsed back by AiAgent.validate. */
        fun lines(): List<String> = calls.map { json(it) }
    }

    val FAMILIES = listOf("plate", "flange", "stepped_shaft", "bushing", "bolt_nut", "l_bracket", "crank_shaft")

    fun sample(family: String, n: Int): Sample {
        val r = java.util.Random(family.hashCode() * 100003L + n)
        return when (family) {
            "plate" -> plate(r, n); "flange" -> flange(r, n); "stepped_shaft" -> steppedShaft(r, n); "bushing" -> bushing(r, n)
            "bolt_nut" -> boltNut(r, n); "l_bracket" -> lBracket(r, n); "crank_shaft" -> crankShaft(r, n)
            else -> error("no family $family")
        }
    }

    // ---- helpers ----
    private fun pick(r: java.util.Random, lo: Double, hi: Double, step: Double): Double {
        val k = ((hi - lo) / step).toInt(); return lo + step * r.nextInt(k + 1)
    }
    private fun cyl(d: Double, h: Double) = PI * d * d / 4 * h
    private fun n(v: Double) = AiSheet.num(v)
    /** A value as the drawing prints it (2 decimals): the calls use exactly that number. */
    private fun dn(v: Double) = n(v).toDouble()

    /** Names the bodies the way the app does ("Box 1", "Cylinder 2", ...): one counter for every body made. */
    private class B {
        val calls = ArrayList<AiAgent.Call>(); private var id = 1
        val tags = ArrayList<Pair<String, String>?>()
        private fun made(kind: String) = "$kind ${id++}"
        private fun add(c: AiAgent.Call, r: String? = null, nm: String? = null) { calls += c; tags += r?.let { it to (nm ?: it) } }
        fun box(w: Double, d: Double, h: Double, x: Double, y: Double, z: Double, r: String? = null, nm: String? = null): String { add(AiAgent.Call.Box(w, d, h, x, y, z), r, nm); return made("Box") }
        fun cyl(d: Double, h: Double, x: Double, y: Double, z: Double, r: String? = null, nm: String? = null): String { add(AiAgent.Call.Cylinder(d, h, x, y, z), r, nm); return made("Cylinder") }
        fun prism(sides: Int, af: Double, h: Double, x: Double, y: Double, z: Double): String { add(AiAgent.Call.Prism(sides, af, h, x, y, z)); return made("Prism") }
        fun union(t: String, w: String) { add(AiAgent.Call.Combine("union", t, w)) }
        fun cut(t: String, w: String) { add(AiAgent.Call.Combine("subtract", t, w)) }
        fun rotate(b: String, axis: Char, deg: Double) { add(AiAgent.Call.Rotate(b, axis, deg)) }
        fun chamfer(b: String, c: Double, edges: String, deg: Double) { add(AiAgent.Call.Chamfer(b, c, edges, deg)) }
        fun bolt(c: AiAgent.Call.HexBolt): String { add(c, "BT", "hex bolt"); return made("Bolt") }
        fun nut(c: AiAgent.Call.HexNut): String { add(c, "N", "hex nut"); return made("Nut") }
        fun subtractKeep(t: String, w: String) { add(AiAgent.Call.SubtractKeep(t, w)) }
        // owner 2026-12-04: the training calls use the feature tools and calc, numbers as the drawing gives them
        fun block(x0: Double, x1: Double, y0: Double, y1: Double, z0: Double, z1: Double, r: String? = null, nm: String? = null): String { add(AiAgent.Call.Block(x0, x1, y0, y1, z0, z1), r, nm); return made("Box") }
        fun calc(expr: String): Double { add(AiAgent.Call.Calc(expr)); return Math.round(AiCalc.eval(expr) * 1e6) / 1e6 }
        fun hole(body: String, d: Double, axis: Char, x: Double, y: Double, z: Double, cbore: Double = 0.0, cdepth: Double = 0.0, r: String = "H", nm: String = "hole") {
            add(AiAgent.Call.Hole(body, d, axis, x, y, z, 0.0, cbore, cdepth), r, nm) }
        fun holeCircle(body: String, n: Int, d: Double, pcd: Double) { add(AiAgent.Call.HoleCircle(body, n, d, pcd, 0.0, 0.0, 0.0, 0.0), "HC", "hole circle") }
        fun keyway(body: String, b: Double, t1: Double, length: Double, z: Double) { add(AiAgent.Call.Keyway(body, b, t1, length, z), "K", "keyway") }
    }
    private fun feat(vararg kv: Pair<String, Any>) = JSONObject().apply { for ((k, v) in kv) put(k, v) }

    /** Every tool as the agent's JSON line (AiCommands.line for the newer tools). */
    fun json(c: AiAgent.Call): String {
        AiCommands.line(c)?.let { return it }
        fun f(v: Double) = n(v)
        return when (c) {
            is AiAgent.Call.Box -> "{\"tool\":\"createBox\",\"w\":${f(c.w)},\"d\":${f(c.d)},\"h\":${f(c.h)},\"x\":${f(c.x)},\"y\":${f(c.y)},\"z\":${f(c.z)}}"
            is AiAgent.Call.Cylinder -> "{\"tool\":\"createCylinder\",\"d\":${f(c.dia)},\"h\":${f(c.h)},\"x\":${f(c.x)},\"y\":${f(c.y)},\"z\":${f(c.z)}}"
            is AiAgent.Call.Sphere -> "{\"tool\":\"createSphere\",\"d\":${f(c.dia)},\"x\":${f(c.x)},\"y\":${f(c.y)},\"z\":${f(c.z)}}"
            is AiAgent.Call.Move -> "{\"tool\":\"move\",\"body\":\"${c.body}\",\"dx\":${f(c.dx)},\"dy\":${f(c.dy)},\"dz\":${f(c.dz)}}"
            is AiAgent.Call.Rotate -> "{\"tool\":\"rotate\",\"body\":\"${c.body}\",\"axis\":\"${c.axis}\",\"deg\":${f(c.deg)}}"
            is AiAgent.Call.Combine -> "{\"tool\":\"combine\",\"op\":\"${c.op}\",\"target\":\"${c.target}\",\"with\":\"${c.with}\"}"
            is AiAgent.Call.Shell -> "{\"tool\":\"shell\",\"body\":\"${c.body}\",\"t\":${f(c.t)}}"
            is AiAgent.Call.Delete -> "{\"tool\":\"delete\",\"body\":\"${c.body}\"}"
            is AiAgent.Call.SketchExtrude -> {
                fun v3(a: DoubleArray) = "[${f(a[0])},${f(a[1])},${f(a[2])}]"
                fun dir(a: DoubleArray) = a.joinToString(",", "[", "]") { AiCommands.f(it) }   // 3 decimals: a turned u, v stays a unit vector
                fun groups(a: DoubleArray, n: Int) = (0 until a.size / n).joinToString(",", "[", "]") { i -> (0 until n).joinToString(",", "[", "]") { f(a[n * i + it]) } }
                "{\"tool\":\"sketchExtrude\",\"origin\":${v3(c.origin)},\"u\":${dir(c.u)},\"v\":${dir(c.v)},\"lines\":${groups(c.lines, 4)}," +
                    "\"circles\":${groups(c.circles, 3)},\"arcs\":${groups(c.arcs, 7)},\"from\":${f(c.from)},\"to\":${f(c.to)},\"op\":\"${c.op}\"" +
                    (if (c.op == "new") "" else ",\"target\":\"${c.target}\"") + "}"
            }
            else -> error("no line for $c")
        }
    }

    // ---- families ----

    private fun plate(r: java.util.Random, n: Int): Sample {
        val l = pick(r, 40.0, 200.0, 5.0); val w = pick(r, 30.0, minOf(150.0, l), 5.0); val t = pick(r, 5.0, 25.0, 1.0)
        val d = pick(r, 4.0, minOf(20.0, w / 3), 1.0); val e = maxOf(d, 8.0)
        val pattern = r.nextInt(4)  // 0 none, 1 centre, 2 two on X, 3 four corners
        val holes = when (pattern) { 0 -> emptyList(); 1 -> listOf(0.0 to 0.0); 2 -> listOf(-l / 2 + e to 0.0, l / 2 - e to 0.0)
            else -> listOf(-l / 2 + e to -w / 2 + e, l / 2 - e to -w / 2 + e, l / 2 - e to w / 2 - e, -l / 2 + e to w / 2 - e) }
        val b = B(); val p = b.box(l, w, t, 0.0, 0.0, 0.0, "PL", "plate")
        for ((x, y) in holes) b.hole(p, d, 'z', dn(x), dn(y), 0.0)
        val notes = mutableListOf("Plate ${n(l)} × ${n(w)} × ${n(t)}: length ${n(l)} (X), width ${n(w)} (Y), thickness ${n(t)} (Z).",
            "Base on z = 0, centred on the origin.")
        if (holes.isNotEmpty()) notes += "${holes.size} through hole${if (holes.size > 1) "s" else ""} Ø${n(d)} at " +
            holes.joinToString("; ") { (x, y) -> "x = ${n(x)}, y = ${n(y)}" } + "."
        val f = JSONArray().put(feat("id" to "F1", "type" to "box", "l" to l, "w" to w, "t" to t))
        holes.forEachIndexed { i, (x, y) -> f.put(feat("id" to "F${i + 2}", "type" to "hole", "d" to d, "x" to x, "y" to y, "through" to true)) }
        return Sample("plate", n, "Plate ${n(l)} × ${n(w)} × ${n(t)}" + if (holes.isEmpty()) "" else ", ${holes.size} × Ø${n(d)}", notes,
            listOf("Plate ${n(l)} × ${n(w)} × ${n(t)}" + if (holes.isEmpty()) "" else ", holes ${holes.size} × Ø${n(d)} through"),
            f, b.calls, l * w * t - holes.size * cyl(d, t), 1, b.tags)
    }

    private fun flange(r: java.util.Random, n: Int): Sample {
        val od = pick(r, 60.0, 200.0, 5.0); val t = pick(r, 8.0, 25.0, 1.0)
        val hub = Math.round(od * (0.4 + 0.2 * r.nextDouble()) / 2) * 2.0; val hh = pick(r, 10.0, 40.0, 1.0)
        val bore = Math.round(hub * (0.4 + 0.3 * r.nextDouble())).toDouble()
        val pcd = Math.round((od + hub) / 4) * 2.0; val holes = 3 + r.nextInt(6)
        val hd = pick(r, 5.0, minOf(14.0, (od - hub) / 2 - 4, PI * pcd / holes - 4), 1.0)
        val b = B(); val f0 = b.cyl(od, t, 0.0, 0.0, 0.0, "D", "disc"); b.union(f0, b.cyl(hub, hh, 0.0, 0.0, t, "HB", "hub")); b.hole(f0, bore, 'z', 0.0, 0.0, 0.0, r = "B", nm = "bore")
        b.holeCircle(f0, holes, hd, pcd)
        val f = JSONArray().put(feat("id" to "F1", "type" to "disc", "d" to od, "t" to t)).put(feat("id" to "F2", "type" to "hub", "d" to hub, "h" to hh))
            .put(feat("id" to "F3", "type" to "bore", "d" to bore, "through" to true))
            .put(feat("id" to "F4", "type" to "hole_circle", "n" to holes, "d" to hd, "pcd" to pcd, "start_deg" to 0))
        return Sample("flange", n, "Flange Ø${n(od)} with hub Ø${n(hub)}", listOf(
            "Disc Ø${n(od)}, thickness ${n(t)}, from z = 0 to ${n(t)}, axis Z through the origin.",
            "Hub Ø${n(hub)}, height ${n(hh)}, on top of the disc (z = ${n(t)} to ${n(t + hh)}).",
            "Bore Ø${n(bore)} through disc and hub.",
            "$holes holes Ø${n(hd)} through the disc, equally spaced on PCD ${n(pcd)}, the first on +X."),
            listOf("Flange Ø${n(od)} × ${n(t)}, hub Ø${n(hub)} × ${n(hh)}, bore Ø${n(bore)}, $holes × Ø${n(hd)} on PCD ${n(pcd)}"),
            f, b.calls, cyl(od, t) + cyl(hub, hh) - cyl(bore, t + hh) - holes * cyl(hd, t), 1, b.tags)
    }

    /** DIN 6885 A keys: shaft over d -> width b, shaft keyway depth t1. */
    private val KEYS = listOf(doubleArrayOf(10.0, 4.0, 2.5), doubleArrayOf(12.0, 5.0, 3.0), doubleArrayOf(17.0, 6.0, 3.5), doubleArrayOf(22.0, 8.0, 4.0),
        doubleArrayOf(30.0, 10.0, 5.0), doubleArrayOf(38.0, 12.0, 5.0), doubleArrayOf(44.0, 14.0, 5.5), doubleArrayOf(50.0, 16.0, 6.0), doubleArrayOf(58.0, 18.0, 7.0))

    /** The area of a keyway (width b, depth t1 from the top of a circle of radius r) inside the circle. */
    private fun keyArea(rad: Double, b: Double, t1: Double): Double {
        val k = 4000; var a = 0.0
        for (i in 0 until k) { val y = -b / 2 + b * (i + 0.5) / k; a += maxOf(0.0, sqrt(rad * rad - y * y) - (rad - t1)) * b / k }
        return a
    }

    private fun steppedShaft(r: java.util.Random, n: Int): Sample {
        val steps = 2 + r.nextInt(3)
        var d = pick(r, 20.0, 60.0, 2.0); val seg = ArrayList<DoubleArray>()  // d, length
        for (i in 0 until steps) { seg += doubleArrayOf(d, pick(r, 15.0, 60.0, 5.0)); d = maxOf(12.0, d - pick(r, 4.0, 12.0, 2.0)) }
        val ki = seg.indices.maxByOrNull { seg[it][1] }!!; val kd = seg[ki][0]
        val key = KEYS.last { kd > it[0] }; val kb = key[1]; val kt = key[2]
        val kl = minOf(seg[ki][1] - 6, pick(r, 12.0, 50.0, 2.0)).coerceAtLeast(6.0)
        val b = B(); var z = 0.0; var shaft = ""
        val f = JSONArray()
        for ((i, s) in seg.withIndex()) {
            val c = b.cyl(s[0], s[1], 0.0, 0.0, z, "S", "step ${i + 1}"); if (i == 0) shaft = c else b.union(shaft, c)
            f.put(feat("id" to "F${i + 1}", "type" to "step", "d" to s[0], "l" to s[1], "z" to z)); z += s[1]
        }
        val z0 = seg.take(ki).sumOf { it[1] }; val kz = z0 + (seg[ki][1] - kl) / 2
        b.keyway(shaft, kb, kt, kl, dn(kz))
        f.put(feat("id" to "F${seg.size + 1}", "type" to "keyway", "on" to "F${ki + 1}", "b" to kb, "t1" to kt, "l" to kl, "z" to kz, "side" to "+X", "ends" to "square"))
        val notes = mutableListOf("Stepped shaft along Z, axis through the origin, starting at z = 0.")
        z = 0.0
        for ((i, s) in seg.withIndex()) { notes += "Step ${i + 1}: Ø${n(s[0])}, length ${n(s[1])} (z = ${n(z)} to ${n(z + s[1])})."; z += s[1] }
        notes += "Keyway on step ${ki + 1} (DIN 6885 A, square ends): width ${n(kb)}, depth t1 = ${n(kt)}, length ${n(kl)}, on +X, z = ${n(kz)} to ${n(kz + kl)}."
        val vol = seg.sumOf { cyl(it[0], it[1]) } - keyArea(kd / 2, kb, kt) * kl
        return Sample("stepped_shaft", n, "Stepped shaft ${seg.joinToString(" / ") { "Ø" + n(it[0]) }} with keyway", notes,
            listOf("Shaft, ${steps} steps, total length ${n(z)}, keyway ${n(kb)} × ${n(kt)} × ${n(kl)}"), f, b.calls, vol, 1, b.tags)
    }

    private fun bushing(r: java.util.Random, n: Int): Sample {
        val od = pick(r, 20.0, 80.0, 2.0); val l = pick(r, 15.0, 60.0, 1.0)
        val bore = Math.round(od * (0.3 + 0.3 * r.nextDouble())).toDouble()
        val cb = minOf(Math.round(od * 0.85).toDouble() - 1, bore + pick(r, 4.0, 14.0, 1.0)); val cbd = pick(r, 2.0, maxOf(2.0, Math.floor(l / 3)), 1.0)
        val b = B(); val s = b.cyl(od, l, 0.0, 0.0, 0.0, "BU", "bushing")
        b.hole(s, bore, 'z', 0.0, 0.0, 0.0, cb, cbd, "B", "bore and counterbore")
        val f = JSONArray().put(feat("id" to "F1", "type" to "cylinder", "d" to od, "l" to l)).put(feat("id" to "F2", "type" to "bore", "d" to bore, "through" to true))
            .put(feat("id" to "F3", "type" to "counterbore", "d" to cb, "depth" to cbd, "face" to "top"))
        return Sample("bushing", n, "Bushing Ø${n(od)} × ${n(l)} with counterbore", listOf(
            "Bushing Ø${n(od)}, length ${n(l)} along Z, from z = 0 to ${n(l)}, axis through the origin.",
            "Bore Ø${n(bore)} through.", "Counterbore Ø${n(cb)}, depth ${n(cbd)}, from the top face (z = ${n(l)})."),
            listOf("Bushing Ø${n(od)} × ${n(l)}, bore Ø${n(bore)}, counterbore Ø${n(cb)} × ${n(cbd)}"),
            f, b.calls, cyl(od, l) - cyl(bore, l - cbd) - cyl(cb, cbd), 1, b.tags)
    }

    /** ISO 261 coarse pitch, ISO 4014 / 4017 head (s, k), ISO 4032 nut (m). */
    private val ISO = listOf("M5" to doubleArrayOf(5.0, 0.8, 8.0, 3.5, 4.7), "M6" to doubleArrayOf(6.0, 1.0, 10.0, 4.0, 5.2),
        "M8" to doubleArrayOf(8.0, 1.25, 13.0, 5.3, 6.8), "M10" to doubleArrayOf(10.0, 1.5, 16.0, 6.4, 8.4),
        "M12" to doubleArrayOf(12.0, 1.75, 18.0, 7.5, 10.8), "M14" to doubleArrayOf(14.0, 2.0, 21.0, 8.8, 12.8),
        "M16" to doubleArrayOf(16.0, 2.0, 24.0, 10.0, 14.8), "M20" to doubleArrayOf(20.0, 2.5, 30.0, 12.5, 18.0))
    private val LENGTHS = listOf(16.0, 20.0, 25.0, 30.0, 35.0, 40.0, 45.0, 50.0, 55.0, 60.0, 65.0, 70.0, 80.0, 90.0, 100.0, 110.0, 120.0, 130.0, 140.0, 150.0)

    private fun boltNut(r: java.util.Random, n: Int): Sample {
        val (name, v) = ISO[r.nextInt(ISO.size)]; val d = v[0]; val p = v[1]; val s = v[2]; val k = v[3]; val m = v[4]
        val ls = LENGTHS.filter { it >= 3 * d + m && it <= 10 * d }; val l = ls[r.nextInt(ls.size)]
        val full = 2 * d + 6 >= l - 2 * p
        val bt = if (full) l else 2 * d + 6
        val ec = maxOf(0.5, Math.round(d / 8 * 2) / 2.0)
        val hole = Math.round((d - 1.0825 * p) * 10) / 10.0
        val zn = (l - bt + Math.ceil(r.nextDouble() * (bt - m - 1))).coerceAtMost(l - m).let { Math.floor(it) }
        val b = B()
        val bolt = b.bolt(AiAgent.Call.HexBolt(d, p, l, bt, s, k, ec, 30.0, 0.0, 0.0, 0.0))
        val nut = b.nut(AiAgent.Call.HexNut(d, p, s, m, hole, 30.0, 0.0, 0.0, zn))
        b.subtractKeep(nut, bolt)
        val f = JSONArray().put(feat("id" to "F1", "type" to "hex_bolt", "standard" to if (full) "ISO 4017" else "ISO 4014", "size" to name,
            "d" to d, "pitch" to p, "L" to l, "b" to bt, "s" to s, "k" to k, "end_chamfer" to ec, "head_chamfer_deg" to 30))
            .put(feat("id" to "F2", "type" to "hex_nut", "standard" to "ISO 4032", "size" to name, "s" to s, "m" to m, "hole" to hole, "chamfer_deg" to 30, "z" to zn))
            .put(feat("id" to "F3", "type" to "thread", "on" to "F2", "from" to "F1", "how" to "nut minus bolt, bolt kept"))
        return Sample("bolt_nut", n, "Hex bolt $name × ${n(p)} × ${n(l)} with nut $name", listOf(
            "Bolt ${if (full) "ISO 4017" else "ISO 4014"} $name × ${n(p)} × ${n(l)}: head s = ${n(s)}, k = ${n(k)} from z = -${n(k)} to 0 (corners along X);",
            "shank Ø${n(d)} from z = 0 to ${n(l)}, thread length b = ${n(bt)} from the end, pitch ${n(p)}, end chamfer ${n(ec)} × 45°, head chamfer 30°.",
            "Nut ISO 4032 $name: s = ${n(s)}, m = ${n(m)}, hole Ø${n(hole)}, 30° chamfers both faces, on the bolt from z = ${n(zn)} to ${n(zn + m)}.",
            "The nut is threaded by the bolt (nut minus bolt, bolt kept): 2 bodies."),
            listOf("Hex bolt $name × ${n(p)} × ${n(l)}, b = ${n(bt)}, s = ${n(s)}, k = ${n(k)}", "Hex nut $name, s = ${n(s)}, m = ${n(m)}, z = ${n(zn)}"),
            f, b.calls, null, 2, b.tags)
    }

    private fun lBracket(r: java.util.Random, n: Int): Sample {
        val a = pick(r, 40.0, 150.0, 5.0); val w = pick(r, 20.0, 100.0, 5.0); val t = pick(r, 4.0, 15.0, 1.0); val h = pick(r, 30.0, 120.0, 5.0)
        val hd = pick(r, 4.0, minOf(14.0, w / 3, (h - t) / 3), 1.0); val e = maxOf(hd, 8.0)
        val b = B(); val hw = b.calc("${n(w)}/2")
        val base = b.block(0.0, a, -hw, hw, 0.0, t, "BL", "base"); b.union(base, b.block(0.0, t, -hw, hw, 0.0, h, "BL", "upright"))
        val bh = listOf(t + (a - t) / 2 to -w / 4, t + (a - t) / 2 to w / 4).takeIf { a - t > 2 * e } ?: emptyList()
        for ((x, y) in bh) b.hole(base, hd, 'z', dn(x), dn(y), 0.0)
        val zu = t + (h - t) / 2
        val uh = listOf(-w / 4, w / 4).takeIf { w > 4 * hd } ?: emptyList()
        for (y in uh) b.hole(base, hd, 'x', 0.0, dn(y), dn(zu))
        val f = JSONArray().put(feat("id" to "F1", "type" to "base", "l" to a, "w" to w, "t" to t)).put(feat("id" to "F2", "type" to "upright", "h" to h, "t" to t, "at" to "x = 0"))
        bh.forEach { (x, y) -> f.put(feat("id" to "F${f.length() + 1}", "type" to "hole", "d" to hd, "x" to x, "y" to y, "axis" to "Z")) }
        uh.forEach { y -> f.put(feat("id" to "F${f.length() + 1}", "type" to "hole", "d" to hd, "y" to y, "z" to zu, "axis" to "X")) }
        val notes = mutableListOf("L-bracket, thickness ${n(t)} everywhere, width ${n(w)} (Y), centred on y = 0.",
            "Base: length ${n(a)} along +X from x = 0, z = 0 to ${n(t)}. Upright: at x = 0 to ${n(t)}, height ${n(h)} (z = 0 to ${n(h)}).")
        if (bh.isNotEmpty()) notes += "Base: 2 holes Ø${n(hd)} through, at x = ${n(bh[0].first)}, y = ±${n(w / 4)}."
        if (uh.isNotEmpty()) notes += "Upright: 2 holes Ø${n(hd)} through along X, at z = ${n(zu)}, y = ±${n(w / 4)}."
        return Sample("l_bracket", n, "L-bracket ${n(a)} × ${n(h)} × ${n(w)}, t ${n(t)}", notes,
            listOf("L-bracket ${n(a)} × ${n(h)} × ${n(w)}, t = ${n(t)}, holes ${bh.size + uh.size} × Ø${n(hd)}"),
            f, b.calls, a * w * t + t * w * (h - t) - (bh.size + uh.size) * cyl(hd, t), 1, b.tags)
    }

    private fun crankShaft(r: java.util.Random, n: Int): Sample {
        val dj = pick(r, 16.0, 50.0, 2.0); val lj = pick(r, 15.0, 50.0, 5.0); val dp = pick(r, 12.0, dj, 2.0); val lp = pick(r, 10.0, 40.0, 2.0)
        val e = pick(r, (dj + dp) / 4 + 4, dj * 1.2 + 10, 1.0); val tw = pick(r, 6.0, 20.0, 1.0)
        val ww = Math.ceil(maxOf(dj, dp) + 8); val wl = e + dj / 2 + dp / 2 + 8
        val wx = (e + dp / 2 + 4 - (dj / 2 + 4)) / 2  // web centre on X: from -(dj/2+4) to e + dp/2 + 4
        val b = B(); var z = 0.0
        val x0 = dn(wx - wl / 2); val x1 = dn(wx + wl / 2)
        val s = b.cyl(dj, lj, 0.0, 0.0, z, "J", "journal 1"); z += lj
        val hw = b.calc("${n(ww)}/2")
        b.union(s, b.block(x0, x1, -hw, hw, z, b.calc("${n(z)} + ${n(tw)}"), "W", "web")); z += tw
        b.union(s, b.cyl(dp, lp, e, 0.0, z, "P", "pin")); z += lp
        b.union(s, b.block(x0, x1, -hw, hw, z, b.calc("${n(z)} + ${n(tw)}"), "W", "web")); z += tw
        b.union(s, b.cyl(dj, lj, 0.0, 0.0, z, "J", "journal 2")); z += lj
        val f = JSONArray().put(feat("id" to "F1", "type" to "journal", "d" to dj, "l" to lj, "z" to 0)).put(feat("id" to "F2", "type" to "web", "l" to wl, "w" to ww, "t" to tw, "z" to lj))
            .put(feat("id" to "F3", "type" to "pin", "d" to dp, "l" to lp, "throw" to e, "z" to lj + tw)).put(feat("id" to "F4", "type" to "web", "mirror_of" to "F2", "z" to lj + tw + lp))
            .put(feat("id" to "F5", "type" to "journal", "mirror_of" to "F1", "z" to lj + 2 * tw + lp))
        return Sample("crank_shaft", n, "Crank shaft, 1 throw ${n(e)}", listOf(
            "Crank-like shaft along Z, main axis through the origin, z = 0 to ${n(z)}.",
            "Main journals Ø${n(dj)}, length ${n(lj)}: z = 0 to ${n(lj)} and z = ${n(z - lj)} to ${n(z)}.",
            "Webs: blocks ${n(wl)} (X) × ${n(ww)} (Y) × ${n(tw)} (Z), x = ${n(wx - wl / 2)} to ${n(wx + wl / 2)}, at z = ${n(lj)} and z = ${n(lj + tw + lp)}.",
            "Crank pin Ø${n(dp)}, length ${n(lp)}, axis at x = ${n(e)} (throw ${n(e)}), z = ${n(lj + tw)} to ${n(lj + tw + lp)}.",
            "One body (all joined)."),
            listOf("Crank shaft: journals Ø${n(dj)} × ${n(lj)}, pin Ø${n(dp)} × ${n(lp)}, throw ${n(e)}, webs ${n(wl)} × ${n(ww)} × ${n(tw)}"),
            f, b.calls, 2 * cyl(dj, lj) + cyl(dp, lp) + 2 * wl * ww * tw, 1, b.tags)
    }

    private fun round3(v: Double) = Math.round(v * 1000) / 1000.0
}

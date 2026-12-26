package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsDoc
import com.solidsketchapp.app.SsFile
import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** AI plan Phase 1: builds the factory samples with the app's geometry (libsscore_jni.so on the host), writes per sample
 *  drawing.pdf (AiSheet), part.ss (SsDoc), features.json, calls.jsonl, truth.json, then the check: the calls read back
 *  from calls.jsonl through AiAgent.validate, replayed on a fresh host, must give the .ss bodies (count, box ± 0.05,
 *  volume ± 0.5 %), and the formula volume where the family has one (± 0.5 %). DeepCAD samples (when
 *  scripts/fetch_deepcad.sh has run): the test split in order, any number of extrudes, scaled when too big or tiny (AiDeepCad.TINY_MM); the built box must match
 *  DeepCAD's own bounding box (± max(0.5 mm, 1 %)); models the converter cannot take are counted by reason.
 *    default: 2 samples per family into build/ai_factory (a normal unit test)
 *    AI_FACTORY_N=200 AI_FACTORY_OUT=tests/ai/factory [AI_FACTORY_FAMILIES=plate,deepcad]: the full set + REPORT.md */
class AiFactoryTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val count = System.getenv("AI_FACTORY_N")?.toIntOrNull() ?: 2
    private val out = File(root, System.getenv("AI_FACTORY_OUT") ?: "build/ai_factory")
    private val deepcadData = File(root, "tests/ai/factory/deepcad/data")
    private val z2cData = File(root, System.getenv("AI_Z2C_DIR") ?: "build/z2c/conv")
    private val families = System.getenv("AI_FACTORY_FAMILIES")?.split(',')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
        ?: (AiFactory.FAMILIES + if (File(deepcadData, ".done").isFile) listOf("deepcad") else emptyList())
    private val colors = intArrayOf(6069997, 13402329, 3381555, 15761536)

    private class Got(val bbox: DoubleArray, val volume: Double)
    private fun got(mesh: Long): Got { val b = SsMove.bounds(mesh)!!; return Got(b, Math.abs(SsNative.volume(mesh))) }
    private fun r2(v: Double) = Math.round(v * 100) / 100.0

    private fun build(lines: List<String>): AiLoopTest.Host {
        val h = AiLoopTest.Host(emptyList())
        try {
            for (l in lines) {
                val p = AiAgent.validate(l)
                require(p is AiAgent.Parsed.Tool) { "not a tool line: ${l.take(120)} -> $p" }
                h.exec(p.call)
            }
        } catch (e: Throwable) { h.bodies.forEach { SsNative.free(it.mesh) }; throw e }
        return h
    }

    /** Problems of [h] against the .ss bodies [ref] (empty = same). */
    private fun compare(h: AiLoopTest.Host, ref: List<Got>): List<String> {
        if (h.bodies.size != ref.size) return listOf("bodies ${h.bodies.size}, the .ss has ${ref.size}")
        val bad = ArrayList<String>()
        for ((i, b) in h.bodies.withIndex()) {
            val g = got(b.mesh); val w = ref[i]
            if ((0..5).any { Math.abs(g.bbox[it] - w.bbox[it]) > 0.05 }) bad += "${b.name} box ${g.bbox.map(::r2)} vs ${w.bbox.map(::r2)}"
            if (Math.abs(g.volume - w.volume) > w.volume * 0.005) bad += "${b.name} volume ${r2(g.volume)} vs ${r2(w.volume)}"
        }
        return bad
    }

    /** The sample's calls as map lines: each task gets a name (the builder's tag, else by tool) and the part id the app would give, and body names
     *  become those ids; calc lines stay. The ids come from replaying the calls, so they match the bodies exactly. */
    private fun mapLines(s: AiFactory.Sample, lines: List<String>): List<String> {
        val h = AiLoopTest.Host(emptyList()); val refOf = HashMap<String, String>(); val cnt = HashMap<String, Int>(); val out = ArrayList<String>()
        fun byTool(c: AiAgent.Call): Pair<String, String> = when (c) {
            is com.solidsketchapp.app.ai.AiAgent.Call.Smooth, is com.solidsketchapp.app.ai.AiAgent.Call.FieldLine, is com.solidsketchapp.app.ai.AiAgent.Call.Groove, is com.solidsketchapp.app.ai.AiAgent.Call.RingGroove, is com.solidsketchapp.app.ai.AiAgent.Call.Opening, is com.solidsketchapp.app.ai.AiAgent.Call.Mountain, is com.solidsketchapp.app.ai.AiAgent.Call.Material, is com.solidsketchapp.app.ai.AiAgent.Call.StudioView, is com.solidsketchapp.app.ai.AiAgent.Call.Lens -> error("scene tool: not in this test host")
            is AiAgent.Call.Combine -> "U" to (if (c.op == "union") "join" else if (c.op == "subtract") "cut" else "common part")
            is AiAgent.Call.SubtractKeep -> "U" to "tap"; is AiAgent.Call.Hole -> "H" to "hole"; is AiAgent.Call.HoleCircle -> "HC" to "hole circle"
            is AiAgent.Call.Keyway -> "K" to "keyway"; is AiAgent.Call.Chamfer -> "C" to "chamfer"; is AiAgent.Call.Thread -> "TH" to "thread"
            is AiAgent.Call.SketchExtrude -> "E" to (if (c.op == "new") "sketch extrude" else "sketch extrude ${c.op}")
            is AiAgent.Call.Box, is AiAgent.Call.Block -> "BL" to "block"; is AiAgent.Call.Cylinder -> "S" to "cylinder"
            is AiAgent.Call.HexBolt -> "BT" to "hex bolt"; is AiAgent.Call.HexNut -> "N" to "hex nut"; else -> "X" to "part"
        }
        try {
            for ((i, l) in lines.withIndex()) {
                val call = (AiAgent.validate(l) as AiAgent.Parsed.Tool).call
                val r = h.exec(call)
                if (call is AiAgent.Call.Calc) { out += l; continue }
                val name = (s.tags.getOrNull(i) ?: byTool(call)).second
                // plan item 8: the id the app gives (type from the name, as AiMap does), so the data matches the app
                val pre = AiMap.prefixFor(name, org.json.JSONObject(l))
                val ref = pre + cnt.merge(pre, 1, Int::plus)
                Regex("created \"([^\"]+)\"").find(r)?.let { refOf[it.groupValues[1]] = ref }
                val c = Regex("\"(body|target|with)\":\"([^\"]+)\"").replace(l) { m ->
                    "\"${m.groupValues[1]}\":\"${refOf[m.groupValues[2]] ?: error("no part id for body ${m.groupValues[2]}")}\"" }
                out += "{\"name\":\"$name\",\"call\":$c}"
            }
        } finally { h.bodies.forEach { SsNative.free(it.mesh) } }
        return out
    }

    /** One sample: build, write the five files, check. Returns the problems (empty = passed). */
    private fun run(s: AiFactory.Sample, dir: File, drawingNo: String, bbox: DoubleArray?): List<String> {
        val problems = ArrayList<String>()
        val lines = s.lines(); var vol0 = 0.0
        val h = build(lines)
        try {
            if (h.bodies.size != s.bodies) problems += "bodies ${h.bodies.size}, want ${s.bodies}"
            val meshes = h.bodies.map { AiSheet.Mesh(SsFile.points(it.mesh)!!, SsFile.triangles(it.mesh)!!) }
            val vol = h.bodies.sumOf { got(it.mesh).volume }; vol0 = vol
            if (s.formula != null && Math.abs(vol - s.formula) > s.formula * 0.005) problems += "volume ${r2(vol)} vs formula ${r2(s.formula)}"
            if (bbox != null && h.bodies.size == 1) { val g = got(h.bodies[0].mesh).bbox
                val size = maxOf(bbox[3] - bbox[0], bbox[4] - bbox[1], bbox[5] - bbox[2])
                if ((0..5).any { Math.abs(g[it] - bbox[it]) > maxOf(0.5, size * 0.01) }) problems += "box ${g.map(::r2)} vs DeepCAD ${bbox.map(::r2)}" }
            if (problems.isNotEmpty()) return problems
            dir.mkdirs()
            val bodies = h.bodies.mapIndexed { i, b -> SsDoc.Body(i + 1, b.name, colors[i % colors.size], false, meshes[i].vp, meshes[i].tv) }
            val doc = SsDoc.Doc(bodies.size + 1, bodies.size, SsDoc.Sketch.EMPTY, null, emptyList(), bodies)
            File(dir, "part.ss").writeBytes(SsDoc.encode(drawingNo.lowercase(), "2026-12-04T00:00:00Z", doc))
            File(dir, "calls.jsonl").writeText(lines.joinToString("\n", postfix = "\n"))
            // owner 2026-12-04 (docs/ai/ID-FRAMES.md, F8): the same tasks as map lines with part ids, checked by the map grammar
            val map = mapLines(s, lines); val re = Regex(AiMap.REGEX)
            map.firstOrNull { !re.matches(it) }?.let { problems += "map line not in the map grammar: ${it.take(200)}" }
            val cre = Regex(AiCommands.REGEX)
            lines.firstOrNull { !cre.matches(it) }?.let { problems += "call line not in the agent grammar: ${it.take(200)}" }
            File(dir, "map.jsonl").writeText(map.joinToString("\n", postfix = "\n"))
            File(dir, "features.json").writeText(JSONObject().put("family", s.family).put("n", s.n).put("title", s.title).put("features", s.features).toString(1))
            val truth = JSONArray()
            for (b in h.bodies) { val g = got(b.mesh)
                truth.put(JSONObject().put("name", b.name).put("bbox", JSONArray(listOf(g.bbox[3] - g.bbox[0], g.bbox[4] - g.bbox[1], g.bbox[5] - g.bbox[2]).map(::r2)))
                    .put("z", JSONArray(listOf(r2(g.bbox[2]), r2(g.bbox[5])))).put("volume", Math.round(g.volume * 10) / 10.0)) }
            File(dir, "truth.json").writeText(JSONObject().put("drawing", s.title).put("units", "mm").put("bodies", h.bodies.size).put("check", truth)
                .put("formula_volume", s.formula ?: JSONObject.NULL).put("tolerance_pc", 0.5).toString(1))
            File(dir, "drawing.pdf").writeBytes(AiSheet.pdf(s.title, drawingNo, s.notes, s.parts, meshes))
        } finally { h.bodies.forEach { SsNative.free(it.mesh) } }
        // the check: .ss read back vs the calls read back and replayed
        val ref = SsDoc.decode(File(dir, "part.ss").readBytes()).doc.bodies.map { b ->
            val m = SsFile.body(b.vp, b.tv); require(m != 0L) { "${b.name}: not a closed solid in the .ss" }
            got(m).also { SsNative.free(m) } }
        val h2 = build(File(dir, "calls.jsonl").readLines().filter { it.isNotBlank() })
        try { problems += compare(h2, ref).map { "$it (first build ${r2(vol0)})" } } finally { h2.bodies.forEach { SsNative.free(it.mesh) } }
        return problems
    }

    @Test fun factory() {
        assumeTrue("host libsscore_jni.so (bash scripts/host_jni.sh)", AiPartsTest.hostLib())
        val rows = ArrayList<String>(); var fails = 0
        for (fam in families) {
            var ok = 0; var ms = 0L; val why = ArrayList<String>(); var tried = 0; val skipped = HashMap<String, Int>()
            if (fam == "deepcad") {
                val split = File(deepcadData, "data/train_val_test_split.json")
                val ids = System.getenv("AI_FACTORY_DC_IDS")?.let { JSONArray(it.split(',')) } ?: JSONObject(split.readText()).getJSONArray("test")
                var i = 0; val allWhy = ArrayList<String>(); val skipLog = ArrayList<String>(); val scaledLog = ArrayList<String>(); var maxCalls = 0
                // owner 2026-12-04: the models the old rules skipped (over 6 extrudes, over 10 m) are added: with N = 200 the
                // walk covers at least the 227 ids the old 200-sample run tried
                val oldRange = if (count >= 200 && System.getenv("AI_FACTORY_DC_IDS") == null) 227 else 0
                while ((ok < count || i < oldRange) && i < ids.length()) {
                    val id = ids.getString(i++); val f = File(deepcadData, "cad_json/$id.json"); if (!f.isFile) { skipped.merge("no file", 1, Int::plus); continue }
                    val t0 = System.currentTimeMillis()
                    val s = try { AiDeepCad.sample(id.replace('/', '-'), JSONObject(f.readText()), ok) } catch (e: AiDeepCad.Unsupported) {
                        skipped.merge(e.message ?: "?", 1, Int::plus); skipLog += "| $id | ${e.message} |"; continue }
                    tried++
                    val dir = File(out, "deepcad/%03d".format(ok)); val scale = AiDeepCad.lastScale
                    val p = try { run(s, dir, "DC-${id.replace('/', '-')}", AiDeepCad.bbox(s)) } catch (e: Throwable) { listOf("${e.javaClass.simpleName}: ${e.message}") }
                    ms += System.currentTimeMillis() - t0
                    if (p.isEmpty() && scale != 1.0) scaledLog += "| $id | %03d | ×${AiSheet.num3(scale)} | ${s.calls.size} |".format(ok)
                    if (p.isEmpty()) { ok++; maxCalls = maxOf(maxCalls, s.calls.size) } else { skipped.merge(if (p[0].startsWith("box ")) "DeepCAD's stored box differs from its own sequence" else "build/check: " + p[0].substringBefore(':').take(40), 1, Int::plus); if (why.size < 3) why += "$id: ${p.joinToString("; ").take(160)}"; allWhy += "$id: ${p.joinToString("; ")}"
                        skipLog += "| $id | ${if (p[0].startsWith("box ")) "DeepCAD's stored box differs from its own sequence: " else "build/check: "}${p.joinToString("; ").replace("|", "/")} |" }
                }
                out.mkdirs(); File(out, "deepcad_skips.txt").writeText(allWhy.joinToString("\n", postfix = "\n"))
                File(out, "deepcad_log.md").writeText("## DeepCAD: every skip and every scaled model\n\nOwner rules 2026-12-04: no extrude limit; " +
                    "no skip for size (scaled uniformly to about 200 mm when over 10 m, under ${AiSheet.num(AiDeepCad.TINY_MM)} mm, or with an extrude under " +
                    "${AiAgent.MIN_MM} mm); skipped only when the model's own data is inconsistent. Test split in order until $count built; most extrudes in one model: $maxCalls.\n\n" +
                    "### Skipped (${skipLog.size})\n\n| DeepCAD id | Why |\n|---|---|\n" + skipLog.joinToString("\n") +
                    "\n\n### Scaled (${scaledLog.size})\n\n| DeepCAD id | Sample | Factor | Extrudes |\n|---|---|---|---|\n" + scaledLog.joinToString("\n") + "\n")
                if (ok < count) fails++
                rows += "| deepcad | $ok of $tried converted (test split, any number of extrudes) | $ok | box = DeepCAD ± 1 % | ${if (tried == 0) 0 else ms / tried} | " +
                    "skipped: ${skipped.entries.sortedByDescending { it.value }.take(6).joinToString(", ") { "${it.key} ${it.value}" }}; ${why.joinToString(" · ").replace("|", "/")} |"
                println("factory deepcad: $ok ok of $tried tried, skipped $skipped ${why.joinToString(" · ")}")
                continue
            }
            if (fam == "z2c") {
                // Zero-to-CAD (docs/ai/ZERO-TO-CAD.md): tools/z2c/convert.py's samples; volume = CadQuery's ± 0.5 %, box ± 1 %
                val files = (z2cData.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).sortedBy { it.name }
                val log = ArrayList<String>()
                // scripts/z2c_gate.sh: the sample being built is in z2c-running.txt; a sample that fails (or that the script's
                // watchdog stopped: a native call that never returns) is in z2c-failed.tsv at once, so a rerun skips it
                out.mkdirs(); val running = File(out, "z2c-running.txt"); val failFile = File(out, "z2c-failed.tsv")
                val failed = HashMap<String, String>()
                if (failFile.isFile) failFile.readLines().forEach { l -> val q = l.split('\t', limit = 2); if (q.size == 2) failed[q[0]] = q[1] }
                for (f in files) {
                    if (ok >= count) break
                    // safe to stop and run again: a sample that passed has its "ok" file; exam samples (Zero-to-CAD test split)
                    // go to z2c-exam, which the training turns never read
                    val o = JSONObject(f.readText()); val dir = File(out, (if (o.optString("split") == "exam") "z2c-exam/" else "z2c/") + f.name.take(8))
                    if (File(dir, "ok").isFile) { ok++; tried++; continue }
                    val w0 = failed[f.name.take(8)]
                    if (w0 != null) { tried++; skipped.merge(w0.substringBefore(' ').take(30), 1, Int::plus); log += "| ${f.name.take(8)} | $w0 |"; continue }
                    running.writeText(f.name.take(8))
                    val t0 = System.currentTimeMillis(); tried++
                    val p = try { val s = AiZ2c.sample(o, ok)
                        run(s, dir, "ZC-${f.name.take(8)}", AiDeepCad.bbox(s)) } catch (e: Throwable) { listOf("${e.javaClass.simpleName}: ${e.message}") }
                    ms += System.currentTimeMillis() - t0
                    if (p.isEmpty()) { ok++; File(dir, "ok").writeText("") } else { dir.deleteRecursively(); val k = p[0].substringBefore(' ').take(30); skipped.merge(k, 1, Int::plus)
                        val w = p.joinToString("; ").replace("|", "/").replace("\n", " ").take(300); log += "| ${f.name.take(8)} | $w |"; failFile.appendText("${f.name.take(8)}\t$w\n") }
                }
                running.writeText("")
                out.mkdirs(); File(out, "z2c_log.md").writeText("## Zero-to-CAD: samples that failed the build/check gate (${log.size} of $tried)\n\n| Sample | Why |\n|---|---|\n" + log.joinToString("\n") + "\n")
                rows += "| z2c | $ok of $tried | $ok | CadQuery volume ± 0.5 %, box ± 1 % | ${if (tried == 0) 0 else ms / tried} | " +
                    "failed: ${skipped.entries.sortedByDescending { it.value }.take(6).joinToString(", ") { "${it.key} ${it.value}" }} |"
                println("factory z2c: $ok ok of $tried, failed $skipped")
                continue
            }
            var formulaN = 0
            for (n in 0 until count) {
                val t0 = System.currentTimeMillis()
                val dir = File(out, "$fam/%03d".format(n))
                val p = try { val s = AiFactory.sample(fam, n); if (s.formula != null) formulaN++; run(s, dir, "F-${fam.uppercase()}-%03d".format(n), null) }
                    catch (e: Throwable) { listOf("${e.javaClass.simpleName}: ${e.message}") }
                ms += System.currentTimeMillis() - t0
                if (p.isEmpty()) ok++ else { fails++; if (why.size < 3) why += "$n: ${p.joinToString("; ")}" }
            }
            rows += "| $fam | $count | $ok | ${if (formulaN == 0) "– (thread)" else "$ok/$formulaN"} | ${ms / count} | ${why.joinToString(" · ").replace("|", "/")} |"
            println("factory $fam: $ok/$count, ${ms / count} ms each ${why.joinToString(" · ")}")
        }
        out.mkdirs()
        File(out, "REPORT.md").writeText("# Factory check (AI plan Phase 1)\n\nEach sample: built from its calls, written as part.ss + drawing.pdf, then " +
            "the calls read back from calls.jsonl (AiAgent.validate) and replayed must give the .ss bodies (box ± 0.05, volume ± 0.5 %); " +
            "the family formula volume ± 0.5 % where there is one; DeepCAD: the box of DeepCAD's own bounding box.\n\n" +
            "| Family | Samples | Rebuilt = .ss | Formula / extra check | ms each | Notes |\n|---|---|---|---|---|---|\n" + rows.joinToString("\n") + "\n")
        assertEquals("factory problems (see ${out}/REPORT.md)", 0, fails)
    }
}

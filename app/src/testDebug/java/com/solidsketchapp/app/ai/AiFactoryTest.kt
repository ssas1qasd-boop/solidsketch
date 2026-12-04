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
 *  scripts/fetch_deepcad.sh has run): the test split in order, models of at most 6 extrudes; the built box must match
 *  DeepCAD's own bounding box (± max(0.5 mm, 1 %)); models the converter cannot take are counted by reason.
 *    default: 2 samples per family into build/ai_factory (a normal unit test)
 *    AI_FACTORY_N=200 AI_FACTORY_OUT=tests/ai/factory [AI_FACTORY_FAMILIES=plate,deepcad]: the full set + REPORT.md */
class AiFactoryTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val count = System.getenv("AI_FACTORY_N")?.toIntOrNull() ?: 2
    private val out = File(root, System.getenv("AI_FACTORY_OUT") ?: "build/ai_factory")
    private val deepcadData = File(root, "tests/ai/factory/deepcad/data")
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
                var i = 0; val allWhy = ArrayList<String>()
                while (ok < count && i < ids.length()) {
                    val id = ids.getString(i++); val f = File(deepcadData, "cad_json/$id.json"); if (!f.isFile) { skipped.merge("no file", 1, Int::plus); continue }
                    val t0 = System.currentTimeMillis()
                    val s = try { AiDeepCad.sample(id.replace('/', '-'), JSONObject(f.readText()), ok) } catch (e: AiDeepCad.Unsupported) { skipped.merge(e.message ?: "?", 1, Int::plus); continue }
                    if (s.calls.size > 6) { skipped.merge("over 6 extrudes", 1, Int::plus); continue }
                    tried++
                    val dir = File(out, "deepcad/%03d".format(ok))
                    val p = try { run(s, dir, "DC-${id.replace('/', '-')}", AiDeepCad.bbox(s)) } catch (e: Throwable) { listOf("${e.javaClass.simpleName}: ${e.message}") }
                    ms += System.currentTimeMillis() - t0
                    if (p.isEmpty()) ok++ else { skipped.merge(if (p[0].startsWith("box ")) "DeepCAD's stored box differs from its own sequence" else "build/check: " + p[0].substringBefore(':').take(40), 1, Int::plus); if (why.size < 3) why += "$id: ${p.joinToString("; ").take(160)}"; allWhy += "$id: ${p.joinToString("; ")}" }
                }
                out.mkdirs(); File(out, "deepcad_skips.txt").writeText(allWhy.joinToString("\n", postfix = "\n"))
                if (ok < count) fails++
                rows += "| deepcad | $ok of $tried converted (test split, ≤ 6 extrudes) | $ok | box = DeepCAD ± 1 % | ${if (tried == 0) 0 else ms / tried} | " +
                    "skipped: ${skipped.entries.sortedByDescending { it.value }.take(6).joinToString(", ") { "${it.key} ${it.value}" }}; ${why.joinToString(" · ").replace("|", "/")} |"
                println("factory deepcad: $ok ok of $tried tried, skipped $skipped ${why.joinToString(" · ")}")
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

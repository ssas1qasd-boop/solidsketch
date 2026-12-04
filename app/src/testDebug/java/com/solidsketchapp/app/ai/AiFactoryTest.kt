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
 *  volume ± 0.5 %), and the formula volume where the family has one (± 0.5 %).
 *    default: 2 samples per family into build/ai_factory (a normal unit test)
 *    AI_FACTORY_N=200 AI_FACTORY_OUT=tests/ai/factory [AI_FACTORY_FAMILIES=plate,flange]: the full set + REPORT.md */
class AiFactoryTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val count = System.getenv("AI_FACTORY_N")?.toIntOrNull() ?: 2
    private val out = File(root, System.getenv("AI_FACTORY_OUT") ?: "build/ai_factory")
    private val families = System.getenv("AI_FACTORY_FAMILIES")?.split(',')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: AiFactory.FAMILIES
    private val colors = intArrayOf(6069997, 13402329, 3381555, 15761536)

    private class Got(val bbox: DoubleArray, val volume: Double)
    private fun got(mesh: Long): Got { val b = SsMove.bounds(mesh)!!; return Got(b, Math.abs(SsNative.volume(mesh))) }
    private fun r2(v: Double) = Math.round(v * 100) / 100.0

    private fun build(lines: List<String>): AiLoopTest.Host {
        val h = AiLoopTest.Host(emptyList())
        for (l in lines) {
            val p = AiAgent.validate(l)
            require(p is AiAgent.Parsed.Tool) { "not a tool line: $l -> $p" }
            h.exec(p.call)
        }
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

    @Test fun factory() {
        assumeTrue("host libsscore_jni.so (bash scripts/host_jni.sh)", AiPartsTest.hostLib())
        val rows = ArrayList<String>(); var fails = 0
        for (fam in families) {
            var ok = 0; var formulaOk = 0; var formulaN = 0; var ms = 0L; val why = ArrayList<String>()
            for (n in 0 until count) {
                val t0 = System.currentTimeMillis()
                val s = AiFactory.sample(fam, n)
                val dir = File(out, "$fam/%03d".format(n)); dir.mkdirs()
                val problems = ArrayList<String>()
                try {
                    // 1. build from the calls, as the agent would send them
                    val lines = s.lines()
                    val h = build(lines)
                    if (h.bodies.size != s.bodies) problems += "bodies ${h.bodies.size}, want ${s.bodies}"
                    val meshes = h.bodies.map { AiSheet.Mesh(SsFile.points(it.mesh)!!, SsFile.triangles(it.mesh)!!) }
                    val vol = h.bodies.sumOf { got(it.mesh).volume }
                    if (s.formula != null) { formulaN++; if (Math.abs(vol - s.formula) <= s.formula * 0.005) formulaOk++ else problems += "volume ${r2(vol)} vs formula ${r2(s.formula)}" }
                    // 2. the files
                    val bodies = h.bodies.mapIndexed { i, b -> SsDoc.Body(i + 1, b.name, colors[i % colors.size], false, meshes[i].vp, meshes[i].tv) }
                    val doc = SsDoc.Doc(bodies.size + 1, bodies.size, SsDoc.Sketch.EMPTY, null, emptyList(), bodies)
                    File(dir, "part.ss").writeBytes(SsDoc.encode("$fam-%03d".format(n), "2026-12-04T00:00:00Z", doc))
                    File(dir, "calls.jsonl").writeText(lines.joinToString("\n", postfix = "\n"))
                    File(dir, "features.json").writeText(JSONObject().put("family", fam).put("n", n).put("title", s.title)
                        .put("features", s.features).toString(1))
                    val truth = JSONArray()
                    for (b in h.bodies) { val g = got(b.mesh)
                        truth.put(JSONObject().put("name", b.name).put("bbox", JSONArray(listOf(g.bbox[3] - g.bbox[0], g.bbox[4] - g.bbox[1], g.bbox[5] - g.bbox[2]).map(::r2)))
                            .put("z", JSONArray(listOf(r2(g.bbox[2]), r2(g.bbox[5])))).put("volume", Math.round(g.volume * 10) / 10.0)) }
                    File(dir, "truth.json").writeText(JSONObject().put("drawing", s.title).put("units", "mm").put("bodies", h.bodies.size).put("check", truth)
                        .put("formula_volume", s.formula ?: JSONObject.NULL).put("tolerance_pc", 0.5).toString(1))
                    File(dir, "drawing.pdf").writeBytes(AiSheet.pdf(s.title, "F-${fam.uppercase()}-%03d".format(n), s.notes, s.parts, meshes))
                    h.bodies.forEach { SsNative.free(it.mesh) }
                    // 3. the check: .ss read back vs the calls read back and replayed
                    val ref = SsDoc.decode(File(dir, "part.ss").readBytes()).doc.bodies.map { b ->
                        val m = SsFile.body(b.vp, b.tv); require(m != 0L) { "${b.name}: not a closed solid in the .ss" }
                        got(m).also { SsNative.free(m) } }
                    val h2 = build(File(dir, "calls.jsonl").readLines().filter { it.isNotBlank() })
                    problems += compare(h2, ref)
                    h2.bodies.forEach { SsNative.free(it.mesh) }
                } catch (e: Throwable) { problems += "${e.javaClass.simpleName}: ${e.message}" }
                ms += System.currentTimeMillis() - t0
                if (problems.isEmpty()) ok++ else { fails++; if (why.size < 3) why += "$n: ${problems.joinToString("; ")}" }
            }
            rows += "| $fam | $count | $ok | ${if (formulaN == 0) "– (thread)" else "$formulaOk/$formulaN"} | ${ms / count} | ${why.joinToString(" · ").replace("|", "/")} |"
            println("factory $fam: $ok/$count rebuilt, formula $formulaOk/$formulaN, ${ms / count} ms each ${why.joinToString(" · ")}")
        }
        out.mkdirs()
        File(out, "REPORT.md").writeText("# Factory check (AI plan Phase 1)\n\nEach sample: built from its calls, written as part.ss + drawing.pdf, then " +
            "the calls read back from calls.jsonl (AiAgent.validate) and replayed must give the .ss bodies (box ± 0.05, volume ± 0.5 %).\n\n" +
            "| Family | Samples | Rebuilt = .ss | Formula ± 0.5 % | ms each | First problems |\n|---|---|---|---|---|---|\n" + rows.joinToString("\n") + "\n")
        assertEquals("factory problems (see ${out}/REPORT.md)", 0, fails)
    }
}

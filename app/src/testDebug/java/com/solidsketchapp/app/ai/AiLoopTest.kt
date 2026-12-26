package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** SKILLS-LOOP step 2 harness: the ladder (tests/ai/ladder) with the REAL Gemma 4 E2B CPU build (tools/ai_loop/gemma_server.py)
 *  driven by the app's own Kotlin (AiAgents, AiAgent.run, AiSkills.choose / promptBlock from the debug assets, AiCommands.REGEX,
 *  AiDrawing.request) on the app's own geometry (libsscore_jni.so + AiParts). Off unless AI_LOOP is set:
 *    AI_LOOP=http://127.0.0.1:8765 [AI_LOOP_STEPS=01,10] [AI_LOOP_RUNS=3] gradlew testDebugUnitTest --tests '*AiLoopTest*'
 *  Results: build/ai_loop/results.json (one record per run) and the turns in the server's log. */
class AiLoopTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val url = System.getenv("AI_LOOP") ?: ""
    private fun call(path: String, body: JSONObject?): JSONObject {
        val c = java.net.URL("$url$path").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 600000
        if (body != null) {
            c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val text = (if (c.responseCode < 400) c.inputStream else c.errorStream).bufferedReader().readText()
        val o = JSONObject(text); if (o.has("error")) error("model server: ${o.getString("error")}")
        return o
    }
    private fun post(path: String, body: JSONObject) = call(path, body)

    /** The model as the app's AiAgents sees it: agent sessions answer under the command grammar (AiService.constrained). */
    inner class Model(private val image: String?) : AiAgents.Model {
        @Volatile private var pending = image
        val systems = HashMap<String, String>()
        override fun open(id: String, system: String) { systems[id] = system; post("/open", JSONObject().put("id", id).put("system", system)) }
        override fun send(id: String, text: String): String {
            val req = JSONObject().put("id", id).put("text", text)
            AiMap.regexFor(systems[id])?.let { req.put("regex", it) }
            pending?.let { req.put("image", it); pending = null }  // the first turn gets the page picture (aiWithImage)
            return post("/send", req).getString("text")
        }
        override fun close(id: String) { post("/close", JSONObject().put("id", id)) }
    }

    /** The editor's AiHost on plain lists: the same calls, names ("Box 3") and result texts. */
    class Host(private val skills: List<AiSkills.Skill>) : AiAgent.Host {
        class Body(val name: String, var mesh: Long)
        val bodies = ArrayList<Body>()
        private var nextId = 1
        override fun beginChange() {}
        private fun take(n: String) = (if (n.equals("last", true)) bodies.lastOrNull() else bodies.firstOrNull { it.name.equals(n.trim(), true) })
            ?: error("no body \"$n\"; the bodies are ${bodies.joinToString { "\"${it.name}\"" }.ifEmpty { "none" }}")
        private fun add(m: Long, kind: String, what: String): String {
            if (m == 0L) error("$kind could not be made: ${SsNative.lastError()}")
            val b = Body("$kind ${nextId++}", m); bodies += b; return "created \"${b.name}\" ($what)"
        }
        private fun set(b: Body, m: Long, what: String): String { if (m == 0L) error(what.substringBefore(':') + " failed"); SsNative.free(b.mesh); b.mesh = m; return what }
        fun list() = AiAgent.bodyList(bodies.map { it.name to AiParts.describe(it.mesh).substringBefore(", volume") }, null)
        override fun exec(call: AiAgent.Call): String = when (call) {
            is AiAgent.Call.Block -> exec(call.box())
            is AiAgent.Call.Box -> add(SsNative.box(call.x - call.w / 2, call.y - call.d / 2, call.z, call.w, call.d, call.h), "Box", "${call.w} x ${call.d} x ${call.h} mm")
            is AiAgent.Call.Cylinder -> add(SsNative.cylinder(call.x, call.y, call.z, call.dia / 2, call.h, 64), "Cylinder", "d ${call.dia}, h ${call.h} mm")
            is AiAgent.Call.Sphere -> add(SsNative.sphere(call.x, call.y, call.z, call.dia / 2, 48, 24), "Sphere", "d ${call.dia} mm")
            is AiAgent.Call.Move -> take(call.body).let { b -> set(b, SsMove.transform(b.mesh, SsMove.translation(doubleArrayOf(call.dx, call.dy, call.dz))), "moved \"${b.name}\"") }
            is AiAgent.Call.Rotate -> take(call.body).let { b ->
                val bb = SsMove.bounds(b.mesh)!!
                set(b, SsMove.transform(b.mesh, AiGeom.rotationAbout(doubleArrayOf((bb[0] + bb[3]) / 2, (bb[1] + bb[4]) / 2, (bb[2] + bb[5]) / 2), call.axis, call.deg)),
                    "turned \"${b.name}\" ${call.deg} deg about ${call.axis}")
            }
            is AiAgent.Call.Combine -> {
                val t = take(call.target); val u = take(call.with)
                if (t === u) error("target and with are the same body")
                val r = SsNative.booleanOp(t.mesh, u.mesh, when (call.op) { "union" -> 0; "subtract" -> 1; else -> 2 })
                if (r == 0L) error("${call.op} failed: ${SsNative.lastError()}")
                if (Math.abs(SsNative.volume(r)) < 1e-9) { SsNative.free(r); error("the result of ${call.op} is empty (nothing is left); nothing was changed") }
                bodies.remove(u); SsNative.free(u.mesh)
                set(t, r, "\"${t.name}\" = ${t.name} ${call.op} ${u.name} (\"${u.name}\" used up)")
            }
            is AiAgent.Call.Shell -> take(call.body).let { b -> set(b, SsMove.shell(b.mesh, call.t, null, null), "shelled \"${b.name}\" to ${call.t} mm walls") }
            is AiAgent.Call.Delete -> take(call.body).let { b -> bodies.remove(b); SsNative.free(b.mesh); "deleted \"${b.name}\"" }
            is AiAgent.Call.Calc -> AiCalc.result(call.expr)
            AiAgent.Call.ListBodies -> bodies.joinToString("; ") { "\"${it.name}\": ${AiParts.describe(it.mesh)}" }.ifEmpty { "no bodies" }
            is AiAgent.Call.Prism, is AiAgent.Call.HexBolt, is AiAgent.Call.HexNut, is AiAgent.Call.Revolve, is AiAgent.Call.Loft, is AiAgent.Call.Sweep -> AiParts.make(call)!!.let { (m, k, w) -> add(m, k, w) }
            is AiAgent.Call.Chamfer, is AiAgent.Call.Thread, is AiAgent.Call.Hole, is AiAgent.Call.CornerHole, is AiAgent.Call.HoleCircle, is AiAgent.Call.Keyway, is AiAgent.Call.Place,
            is AiAgent.Call.Fillet, is AiAgent.Call.Mirror, is AiAgent.Call.LinearPattern, is AiAgent.Call.CircularPattern -> take(AiParts.changedBody(call)).let { b ->
                AiParts.change(call, b.mesh)!!.let { (m, w) -> set(b, m, "\"${b.name}\": $w") }
            }
            is AiAgent.Call.SubtractKeep -> {
                val t = take(call.target); val u = take(call.with)
                if (t === u) error("target and with are the same body")
                val r = SsNative.booleanOp(t.mesh, u.mesh, 1); if (r == 0L) error("subtract failed: ${SsNative.lastError()}")
                set(t, r, "\"${t.name}\" = ${t.name} minus ${u.name} (\"${u.name}\" kept)")
            }
            is AiAgent.Call.SketchExtrude -> {
                val m = AiParts.sketchExtrude(call); if (m == 0L) error("the profile has no closed region")
                if (call.op == "new") add(m, "Extrude", "profile extruded ${call.from}..${call.to} mm") else {
                    val t = take(call.target)
                    val r = SsNative.booleanOp(t.mesh, m, when (call.op) { "union" -> 0; "subtract" -> 1; else -> 2 }); SsNative.free(m)
                    if (r == 0L) error("${call.op} failed: ${SsNative.lastError()}")
                    set(t, r, "\"${t.name}\" ${call.op} profile extruded ${call.from}..${call.to} mm")
                }
            }
            is AiAgent.Call.FieldLine -> AiParts.make(call)!!.let { (m, k, w) -> add(m, k, w) }
            is AiAgent.Call.Smooth, is AiAgent.Call.Groove, is AiAgent.Call.RingGroove, is AiAgent.Call.Opening, is AiAgent.Call.Mountain ->
                take(AiParts.changedBody(call)).let { b -> AiParts.change(call, b.mesh)!!.let { (m, w) -> set(b, m, "\"${b.name}\": $w") } }
            is AiAgent.Call.Material -> "\"${take(call.body).name}\" is now ${call.mat}"
            is AiAgent.Call.StudioView -> "studio view ${if (call.on) "on" else "off"}"
            is AiAgent.Call.Lens -> "lens ${call.kind}"
            is AiAgent.Call.ReadSkill -> AiSkills.read(skills, call.skill, call.section)
            is AiAgent.Call.LoadSkill -> AiSkills.load(skills, call.skill)
            is AiAgent.Call.UnloadSkill -> "unloaded: ${call.skill}"
        }
    }

    data class Check(val pass: Boolean, val why: String, val got: JSONArray)

    /** The bodies against the truth: count, each truth body matched to a different body by bbox, volume and z range. */
    fun check(host: Host, truth: JSONObject): Check {
        val got = JSONArray()
        val list = host.bodies.map { b ->
            val bb = SsMove.bounds(b.mesh)!!; val v = Math.abs(SsNative.volume(b.mesh))
            got.put(JSONObject().put("name", b.name).put("bbox", JSONArray(listOf(bb[3] - bb[0], bb[4] - bb[1], bb[5] - bb[2]).map { Math.round(it * 100) / 100.0 }))
                .put("z", JSONArray(listOf(bb[2], bb[5]).map { Math.round(it * 100) / 100.0 })).put("volume", Math.round(v * 10) / 10.0))
            Triple(b, bb, v)
        }
        val want = truth.getJSONArray("check"); val tol = truth.optDouble("tolerance_pc", 0.5) / 100
        if (list.size != want.length()) return Check(false, "bodies ${list.size}, want ${want.length()}", got)
        val used = HashSet<Int>(); val why = ArrayList<String>()
        for (i in 0 until want.length()) {
            val w = want.getJSONObject(i); val wb = w.getJSONArray("bbox"); val wz = w.getJSONArray("z"); val wv = w.getDouble("volume")
            val j = list.indices.firstOrNull { k -> k !in used && list[k].let { (_, bb, v) ->
                val dims = listOf(bb[3] - bb[0], bb[4] - bb[1], bb[5] - bb[2])
                (0..2).all { Math.abs(dims[it] - wb.getDouble(it)) <= maxOf(0.05, wb.getDouble(it) * 0.005) } &&
                    Math.abs(bb[2] - wz.getDouble(0)) <= 0.05 && Math.abs(bb[5] - wz.getDouble(1)) <= 0.05 && Math.abs(v - wv) <= wv * tol } }
            if (j == null) why += "no body matches ${w}" else used += j
        }
        return Check(why.isEmpty(), why.joinToString("; ").ifEmpty { "ok" }, got)
    }

    private fun drawingText(pdf: File, out: File): Pair<String, String> {
        val p = ProcessBuilder("python3", "-I", File(root, "tools/ai_loop/pdf_text.py").path, pdf.path, out.path).redirectErrorStream(true).start()
        val log = p.inputStream.bufferedReader().readText(); check(p.waitFor() == 0) { log }
        return File(out.path + ".txt").readText() to (out.path + ".png")
    }

    @Test fun ladder() {
        assumeTrue("set AI_LOOP to the gemma_server URL", url.startsWith("http"))
        assumeTrue("run scripts/host_jni.sh", AiPartsTest.hostLib())
        val info = call("/info", null)
        val skills = AiSkills.fromDir(File(root, "app/src/debug/assets/ai/skills"))
        val steps = (System.getenv("AI_LOOP_STEPS") ?: "").split(',').filter { it.isNotBlank() }
        val runs = (System.getenv("AI_LOOP_RUNS") ?: "1").toInt()
        val user = System.getenv("AI_LOOP_ASK") ?: "Model the part in the attached drawing."
        val out = File(root, "build/ai_loop").apply { mkdirs() }
        val results = File(out, "results.jsonl")
        // AI_LOOP_SAMPLES=tests/ai/factory/l_bracket/005,...: factory samples (truth.json + drawing.pdf) instead of the ladder
        val samples = (System.getenv("AI_LOOP_SAMPLES") ?: "").split(',').filter { it.isNotBlank() }.map { File(root, it) }
        val ladder = if (samples.isNotEmpty()) samples.map { File(it, "truth.json") } else
            File(root, "tests/ai/ladder").listFiles { f -> f.name.endsWith(".json") }!!.sortedBy { it.name }
                .filter { f -> steps.isEmpty() || steps.any { f.name.startsWith(it) } }
        for (tf in ladder) {
            val truth = JSONObject(tf.readText())
            val pdf = if (samples.isNotEmpty()) File(tf.parentFile, "drawing.pdf") else File(tf.parentFile, truth.optString("pdf", tf.name.removeSuffix(".json") + ".pdf"))
            val label = if (samples.isNotEmpty()) "${tf.parentFile.parentFile.name}-${tf.parentFile.name}" else tf.name.removeSuffix(".json")
            val (text, png) = drawingText(pdf, File(out, label))
            for (run in 1..runs) {
                val host = Host(skills)
                val image = if (System.getenv("AI_LOOP_IMAGE") == "0") null else png
                val model = Model(image)
                val trace = JSONArray()
                val ag = AiAgents(model, object : AiAgents.Listener {
                    override fun changed(a: AiAgents.Agent) {}
                    override fun turnEnd(a: AiAgents.Agent, sent: String, answer: String, t0: Long, t1: Long) {
                        trace.put(JSONObject().put("agent", a.n).put("sent", sent.take(200)).put("answer", answer).put("ms", t1 - t0))
                    }
                    override fun tool(a: AiAgents.Agent, call: AiAgent.Call, result: String, ok: Boolean, t0: Long, t1: Long) {
                        trace.put(JSONObject().put("agent", a.n).put("call", call.toString()).put("ok", ok).put("result", result.take(300)))
                    }
                })
                val mimes = listOf("application/pdf", "image/png")
                var note = ""
                ag.skills = { a -> AiSkills.choose(skills, a.task.task, mimes, AiAgent.skillsBudget(info.optInt("ctx", 4096))).also { note = it.note }.let(AiSkills::promptBlock) }
                ag.bodies = { host.list() }
                val task = AiDrawing.request(user, text)
                val tasks = listOf(AiPlan.Task(user.take(40), task, AiAgent.TOOLS.map { it.name }, AiPlan.Target.Region(0.0, 0.0, 0.0, 2.0e6)))
                val agents = ag.agents(tasks, "loop-${label.take(20)}-$run") { null }
                val t0 = System.currentTimeMillis()
                ag.runAll(agents, { host }, 1800)
                val c = check(host, truth)
                val calls = (0 until trace.length()).count { trace.getJSONObject(it).has("call") }
                val rec = JSONObject().put("step", label).put("run", run).put("pass", c.pass).put("why", c.why)
                    .put("got", c.got).put("calls", calls).put("ms", System.currentTimeMillis() - t0).put("skills", note)
                    .put("outcome", agents.joinToString { it.line() }).put("model", info.optString("model")).put("trace", trace)
                results.appendText(rec.toString() + "\n")
                println("${rec.getString("step")} run $run: ${if (c.pass) "PASS" else "FAIL"} (${c.why.take(200)}) calls $calls · ${agents.joinToString { it.line() }.take(200)}")
                for (b in host.bodies) SsNative.free(b.mesh)
            }
        }
    }
}

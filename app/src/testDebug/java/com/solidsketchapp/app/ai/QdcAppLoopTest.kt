package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Owner 2026-12-14 16:24 ("انت بتجرب علي الموديل المعدل صح ؟"): the QDC batches run through the APK's own Kotlin, not a
 *  hand-made prompt. Per question, as EditorActivity.aiChatSend / aiRun do on the phone with the Genie bundle loaded:
 *  AiCommands.parse (a dictionary command runs without the model), AiPlan (2+ named things: the plan turn), AiAgents with
 *  the request check (ag.request), the skills from the debug assets, the context of the bundle's config, and
 *  AiLlama(systemTurn = true, maxTokens 200) over a Native whose generate() runs genie-t2t-run on the QDC phone (adb).
 *  The CAD side is [Host]: the editor's result texts ("created \"Box 1\" (40.0 x 20.0 x 10.0 mm)"), no real geometry.
 *  Off unless QDC_LOOP_BATCH is set (a file of "name|kind|text" lines); results: QDC_LOOP_OUT (one JSON line per question). */
class QdcAppLoopTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val env = System.getenv()

    /** genie-t2t-run on the phone: the prompt as a file, the reply between [BEGIN]: and [END]. */
    class Device(private val adb: String, private val dir: String, private val config: String, private val promptFile: Boolean) : AiLlama.Native {
        class Call(val prompt: String, val reply: String, val seconds: Double, val error: String?)
        val calls = ArrayList<Call>()
        private var n = 0
        private fun sh(vararg a: String, timeout: Long = 600): Pair<Int, String> {
            val p = ProcessBuilder(adb, *a).redirectErrorStream(true).start()
            val out = StringBuilder(); val t = Thread { out.append(p.inputStream.bufferedReader().readText()) }.apply { start() }
            if (!p.waitFor(timeout, TimeUnit.SECONDS)) { p.destroyForcibly(); t.join(2000); return -1 to "timeout after $timeout s\n$out" }
            t.join(); return p.exitValue() to out.toString()
        }
        override fun format(roles: Array<String>, contents: Array<String>) = AiLlama.chat("gemma4", roles.indices.map { roles[it] to contents[it] })
        override fun generate(prompt: String, adapter: Int, maxTokens: Int): String {
            val f = File.createTempFile("qdc", ".txt").apply { writeText(prompt) }
            val name = "lp_${++n}.txt"
            val t0 = System.nanoTime()
            val push = sh("push", f.path, "$dir/b/$name"); f.delete()
            val arg = if (promptFile) "--prompt_file $name" else "-p \"\$(cat $name)\""
            val (code, out) = if (push.first != 0) push else
                sh("shell", "cd $dir/b && export LD_LIBRARY_PATH=$dir/lib ADSP_LIBRARY_PATH=$dir/lib && $dir/lib/genie-t2t-run -c $config $arg 2>&1; rm -f $name")
            val s = (System.nanoTime() - t0) / 1e9
            val lines = out.lines().filter { !it.contains("QnnDsp <V>") && !it.contains("FWL_MTSB") }.joinToString("\n")
            val b = lines.indexOf("[BEGIN]:"); val e = lines.indexOf("[END]", if (b < 0) 0 else b)
            if (b < 0 || e < 0) {
                val err = "genie-t2t-run exit $code: " + lines.lines().filter { it.contains("rror") || it.contains("ail") }.take(5).joinToString(" | ").take(400)
                calls += Call(prompt, "", s, err)
                return "Tool error: NPU query failed: $err"   // what AiGenie.generate returns when the query fails
            }
            val reply = lines.substring(b + 8, e).trim()
            calls += Call(prompt, reply, s, null)
            return reply
        }
    }

    /** The editor's AiHost (EditorActivity.AiHost) on a plain list: the same names ("Box 1", one counter as Extruder.namedBody),
     *  the same result texts (AiParts.make / change), rough bounds for the body list; no geometry. */
    class Host(private val skills: List<AiSkills.Skill>) : AiAgent.Host {
        val bodies = LinkedHashMap<String, DoubleArray>()   // name -> x0 y0 z0 x1 y1 z1 (rough)
        private var next = 1
        override fun beginChange() {}
        private fun f(v: Double) = AiCommands.f(v)
        private fun add(kind: String, what: String, bb: DoubleArray = DoubleArray(6)): String {
            val n = "$kind ${next++}"; bodies[n] = bb; return "created \"$n\" ($what)" }
        private fun take(name: String): String = bodies.keys.firstOrNull { it.equals(name.trim(), true) }
            ?: error("no body \"$name\"; the bodies are ${bodies.keys.joinToString { "\"$it\"" }.ifEmpty { "none" }}")
        private fun box(x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double) = doubleArrayOf(x0, y0, z0, x1, y1, z1)
        fun list(): String {
            fun g(v: Double) = "%.1f".format(java.util.Locale.US, v)
            return AiAgent.bodyList(bodies.map { (n, b) -> n to "${g(b[3] - b[0])} x ${g(b[4] - b[1])} x ${g(b[5] - b[2])} mm at x ${g((b[0] + b[3]) / 2)}, y ${g((b[1] + b[4]) / 2)}, z ${g(b[2])}..${g(b[5])}" }, null)
        }
        override fun exec(call: AiAgent.Call): String = when (call) {
            is com.solidsketchapp.app.ai.AiAgent.Call.Smooth, is com.solidsketchapp.app.ai.AiAgent.Call.FieldLine, is com.solidsketchapp.app.ai.AiAgent.Call.Groove, is com.solidsketchapp.app.ai.AiAgent.Call.RingGroove, is com.solidsketchapp.app.ai.AiAgent.Call.Opening, is com.solidsketchapp.app.ai.AiAgent.Call.Mountain, is com.solidsketchapp.app.ai.AiAgent.Call.Material, is com.solidsketchapp.app.ai.AiAgent.Call.StudioView, is com.solidsketchapp.app.ai.AiAgent.Call.Lens -> error("scene tool: not in this test host")
            is AiAgent.Call.Block -> exec(call.box())
            is AiAgent.Call.Box -> add("Box", "${call.w} x ${call.d} x ${call.h} mm",
                box(call.x - call.w / 2, call.y - call.d / 2, call.z, call.x + call.w / 2, call.y + call.d / 2, call.z + call.h))
            is AiAgent.Call.Cylinder -> add("Cylinder", "d ${call.dia}, h ${call.h} mm",
                box(call.x - call.dia / 2, call.y - call.dia / 2, call.z, call.x + call.dia / 2, call.y + call.dia / 2, call.z + call.h))
            is AiAgent.Call.Sphere -> add("Sphere", "d ${call.dia} mm",
                box(call.x - call.dia / 2, call.y - call.dia / 2, call.z - call.dia / 2, call.x + call.dia / 2, call.y + call.dia / 2, call.z + call.dia / 2))
            is AiAgent.Call.Prism -> add("Prism", "${call.sides} sides, af ${call.af}, h ${call.h} mm",
                box(call.x - call.af / 2, call.y - call.af / 2, call.z, call.x + call.af / 2, call.y + call.af / 2, call.z + call.h))
            is AiAgent.Call.HexBolt -> add("Bolt", "M${f(call.d)} x ${f(call.pitch)} x ${f(call.L)}, thread ${f(call.b)}, head s ${f(call.s)} k ${f(call.k)}")
            is AiAgent.Call.HexNut -> add("Nut", "M${f(call.d)} s ${f(call.s)} m ${f(call.m)}, hole ${f(call.hole)}, z ${f(call.z)}..${f(call.z + call.m)}, not threaded yet: subtractKeep it with the bolt")
            is AiAgent.Call.Revolve -> add("Revolve", "${call.profile.size / 2} points turned ${f(call.deg)}° about x ${f(call.x)}, y ${f(call.y)}")
            is AiAgent.Call.Loft -> add("Loft", "${call.sections.size} sections, z ${f(call.sections.first()[0])}..${f(call.sections.last()[0])}")
            is AiAgent.Call.Sweep -> add("Sweep", (if (call.d > 0) "Ø${f(call.d)}" else "${call.profile.size / 2}-point section") + " along ${call.path.size / 3} points")
            is AiAgent.Call.SketchExtrude -> if (call.op == "new") add("Extrude", "profile extruded ${call.from}..${call.to} mm")
                else take(call.target).let { "\"$it\" ${call.op} profile extruded ${call.from}..${call.to} mm" }
            is AiAgent.Call.Move -> take(call.body).let { n -> val b = bodies[n]!!
                bodies[n] = box(b[0] + call.dx, b[1] + call.dy, b[2] + call.dz, b[3] + call.dx, b[4] + call.dy, b[5] + call.dz); "moved \"$n\"" }
            is AiAgent.Call.Rotate -> take(call.body).let { "turned \"$it\" ${call.deg} deg about ${call.axis}" }
            is AiAgent.Call.Combine -> { val t = take(call.target); val u = take(call.with)
                if (t == u) error("target and with are the same body")
                val a = bodies[t]!!; val b = bodies.remove(u)!!
                if (call.op == "union") bodies[t] = box(minOf(a[0], b[0]), minOf(a[1], b[1]), minOf(a[2], b[2]), maxOf(a[3], b[3]), maxOf(a[4], b[4]), maxOf(a[5], b[5]))
                "\"$t\" = $t ${call.op} $u (\"$u\" used up)" }
            is AiAgent.Call.SubtractKeep -> { val t = take(call.target); val u = take(call.with)
                if (t == u) error("target and with are the same body"); "\"$t\" = $t minus $u (\"$u\" kept)" }
            is AiAgent.Call.Shell -> take(call.body).let { "shelled \"$it\" to ${call.t} mm walls" }
            is AiAgent.Call.Delete -> take(call.body).let { bodies.remove(it); "deleted \"$it\"" }
            is AiAgent.Call.Calc -> AiCalc.result(call.expr)
            AiAgent.Call.ListBodies -> list()
            is AiAgent.Call.ReadSkill -> AiSkills.read(skills, call.skill, call.section)
            is AiAgent.Call.LoadSkill -> AiSkills.load(skills, call.skill)
            is AiAgent.Call.UnloadSkill -> "unloaded: ${call.skill}"
            is AiAgent.Call.Place -> "\"${take(call.body)}\": placed by its frame"
            is AiAgent.Call.Chamfer -> "\"${take(call.body)}\": chamfered ${call.edges} (${f(call.c)} mm, ${f(call.deg)}°)"
            is AiAgent.Call.Thread -> "\"${take(call.body)}\": thread M${f(call.d)} x ${f(call.pitch)}, ${f(call.length)} mm from the ${call.from}"
            is AiAgent.Call.Hole -> "\"${take(call.body)}\": hole Ø${f(call.d)} along ${call.axis} " + (if (call.depth > 0) "${f(call.depth)} deep" else "through") +
                (if (call.cbore > 0) ", counterbore Ø${f(call.cbore)} x ${f(call.cdepth)}" else "")
            is AiAgent.Call.CornerHole -> take(call.body).let { n -> "\"$n\": " + AiAgent.cornersWhat(call, AiAgent.cornerPoints(bodies[n]!!, call.corner, call.ex, call.ey, call.d)) }
            is AiAgent.Call.HoleCircle -> "\"${take(call.body)}\": ${call.n} holes Ø${f(call.d)} on PCD ${f(call.pcd)} " + (if (call.depth > 0) "${f(call.depth)} deep" else "through")
            is AiAgent.Call.Fillet -> "\"${take(call.body)}\": ${call.edges} edges " + (if (call.chamfer) "chamfered ${f(call.r)}" else "rounded R${f(call.r)}")
            is AiAgent.Call.Mirror -> "\"${take(call.body)}\": joined with its mirror image across ${call.plane} = ${f(call.at)}"
            is AiAgent.Call.LinearPattern -> "\"${take(call.body)}\": ${call.n} in a row, step (${f(call.dx)}, ${f(call.dy)}, ${f(call.dz)})"
            is AiAgent.Call.CircularPattern -> "\"${take(call.body)}\": ${call.n} round x ${f(call.x)}, y ${f(call.y)}, ${f(if (call.deg >= 360.0 - 1e-9) 360.0 / call.n else call.deg / (call.n - 1))}° apart"
            is AiAgent.Call.Keyway -> "\"${take(call.body)}\": keyway ${f(call.b)} x ${f(call.t1)}, ${f(call.length)} long from z ${f(call.z)}"
        }
    }

    @Test fun batch() {
        val batch = env["QDC_LOOP_BATCH"] ?: ""
        assumeTrue("set QDC_LOOP_BATCH", batch.isNotEmpty())
        val adb = env["QDC_ADB"] ?: "adb"; val dir = env["QDC_DIR"] ?: "/data/local/tmp/ss_aq"
        val config = env["QDC_CONFIG"] ?: "genie_config_app.json"
        val ctx = (env["QDC_CTX"] ?: "0").toInt()
        val only = (env["QDC_LOOP_ONLY"] ?: "").split(',').filter { it.isNotBlank() }.toSet()
        val out = File(env["QDC_LOOP_OUT"] ?: "build/qdc_loop.jsonl").apply { parentFile?.mkdirs() }
        val all = try { AiSkills.fromDir(File(root, "app/src/debug/assets/ai/skills")) } catch (t: Throwable) { emptyList() }
        val aiCtx = if (ctx > 0) ctx else 4096
        val lines = File(batch).readLines(Charsets.UTF_8).filter { it.count { c -> c == '|' } >= 2 }
        println("QDC loop: ${lines.size} questions, ctx $aiCtx, skills ${all.size}, config $config")
        var no = 0
        for (line in lines) {
            val (name, kind) = line.split('|', limit = 3).let { it[0] to it[1] }
            val text = line.split('|', limit = 3)[2].let { if (kind == "retry") it.substringBefore('§') else it }
            if (only.isNotEmpty() && name !in only) continue
            val run = "r${++no}"
            val rec = JSONObject().put("name", name).put("kind", kind).put("q", text).put("normTask", AiAgent.normTask(text))
            val t0 = System.nanoTime()
            val dev = Device(adb, dir, config, env["QDC_PF"] == "1")
            val host = Host(all)
            try {
                when (val d = AiCommands.parse(text, emptyList())) {
                    is AiCommands.Result.Direct -> {
                        rec.put("path", "direct")
                        val res = JSONArray(); for (c in d.calls) res.put(try { host.exec(c) } catch (e: Exception) { "error: ${e.message}" })
                        rec.put("direct", JSONObject().put("lines", JSONArray(d.lines)).put("calls", JSONArray(d.calls.map { it.toString() })).put("results", res))
                    }
                    is AiCommands.Result.Bad -> rec.put("path", "bad").put("bad", "${d.part}: ${d.why}")
                    else -> {
                        rec.put("path", "model")
                        val lm = AiLlama(dev, emptyList(), systemTurn = true)
                        // aiRun: the plan turn only for 2+ named things (no PDF here)
                        fun whole() = listOf(AiPlan.Task(text.take(40), text, AiAgent.TOOLS.map { it.name }, AiPlan.Target.Region(0.0, 0.0, 0.0, 2.0e6)))
                        val tasks = try {
                            if (!AiPlan.wantsAgents(text)) whole() else {
                                val sid = "$run-plan"
                                lm.open(sid, "You plan CAD work for SolidSketch. Answer with one line of JSON only.")
                                val ans = try { lm.send(sid, AiPlan.prompt(text, "", emptyList())) } finally { lm.close(sid) }
                                rec.put("plan", ans)
                                when (val p = AiPlan.parse(ans, { false }, AiPlan.namedCount(text))) {
                                    is AiPlan.Result.Plan -> p.tasks
                                    is AiPlan.Result.Invalid -> { rec.put("planInvalid", p.why); whole() }
                                }
                            }
                        } catch (t: Throwable) { rec.put("planFailed", t.message); whole() }
                        val turns = JSONArray(); val tools = JSONArray()
                        val ag = AiAgents(lm, object : AiAgents.Listener {
                            override fun changed(a: AiAgents.Agent) {}
                            override fun turnEnd(a: AiAgents.Agent, sent: String, answer: String, t0: Long, t1: Long) {
                                synchronized(turns) { turns.put(JSONObject().put("agent", a.n).put("sent", sent).put("answer", answer).put("s", (t1 - t0) / 1000.0)) }
                            }
                            override fun tool(a: AiAgents.Agent, call: AiAgent.Call, result: String, ok: Boolean, t0: Long, t1: Long) {
                                synchronized(tools) { tools.put(JSONObject().put("agent", a.n).put("call", call.toString()).put("ok", ok).put("result", result)) }
                            }
                        })
                        ag.ctx = aiCtx
                        ag.skillIndex = AiAgent.skillIndex(all)
                        ag.skills = { a -> AiSkills.promptBlock(AiSkills.choose(all, a.task.task, emptyList(), AiAgent.skillsBudget(aiCtx))) }
                        ag.bodies = { host.list() }
                        ag.request = text   // plain text, no attachment
                        val list = ag.agents(tasks, run) { tg -> if (tg is AiPlan.Target.Region) AiAgents.regionBox(tg) else null }
                        val done = CountDownLatch(1)
                        ag.start(list, { host }) { done.countDown() }
                        if (!done.await(40, TimeUnit.MINUTES)) rec.put("timeout", true)
                        val agents = JSONArray()
                        for (a in list) agents.put(JSONObject().put("n", a.n).put("task", a.task.task).put("fit", a.fit).put("line", a.line())
                            .put("outcome", when (val o = a.outcome) { is AiAgent.Outcome.Done -> "done"; is AiAgent.Outcome.Failed -> "failed"; null -> "none" })
                            .put("text", when (val o = a.outcome) { is AiAgent.Outcome.Done -> o.answer; is AiAgent.Outcome.Failed -> o.error; null -> "" }))
                        rec.put("agents", agents).put("turns", turns).put("tools", tools)
                    }
                }
            } catch (t: Throwable) { rec.put("error", t.toString()) }
            val prompts = JSONArray()
            for (c in dev.calls) prompts.put(JSONObject().put("prompt", c.prompt).put("reply", c.reply).put("s", c.seconds).put("error", c.error ?: ""))
            rec.put("genie", prompts).put("bodies", JSONArray(host.bodies.keys)).put("seconds", (System.nanoTime() - t0) / 1e9)
            out.appendText(rec.toString() + "\n")
            // the CI log is the only way out (artifacts are not reachable): the record, with the full prompt of the first turn only
            val log = JSONObject(rec.toString()); log.optJSONArray("genie")?.let { g -> for (i in 1 until g.length()) g.getJSONObject(i).remove("prompt") }
            println("JSONL " + log.toString())
            val summary = rec.optJSONArray("agents")?.let { a -> (0 until a.length()).joinToString(" | ") { a.getJSONObject(it).let { o -> o.getString("outcome") + ": " + o.getString("text").take(160) } } }
                ?: rec.optJSONObject("direct")?.getJSONArray("results")?.join("; ") ?: rec.optString("bad", rec.optString("error"))
            println("LOOP $name (${rec.getString("path")}, ${"%.1f".format(rec.getDouble("seconds"))} s, ${dev.calls.size} turns) Q: $text")
            println("LOOP $name A: $summary bodies=${host.bodies.keys}")
        }
    }
}

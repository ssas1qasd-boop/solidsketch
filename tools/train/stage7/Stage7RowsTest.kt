package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File

/** Stage 7 training rows (copy of stage6/Stage6RowsTest.kt plus hexBolt, hexNut, subtractKeep with the app's Result texts). Stage 6 training rows, recorded through the app's own code (copied into a genie-diag worktree by
 *  tools/train/stage7/rows.sh; never committed there). Each spec is one plain request on the scene it gives; it runs through
 *  AiAgents exactly as EditorActivity.aiRun does for one agent (whole request, every tool, ctx 8192, the skills index,
 *  AiSkills.choose for the question prompt), with a scripted gold model and a host whose Result texts are the app's own
 *  (EditorActivity.AiHost.exec and AiParts). Every conversation the app opens (unload_skill opens a fresh one) is a row.
 *  A spec is rejected when the app turns down a gold line that the spec did not mark "w0", or the script is not used up. */
class Stage7RowsTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val all = AiSkills.fromDir(File(root, "app/src/debug/assets/ai/skills"))
    private fun f(v: Double) = AiCommands.f(v)

    private class Body(val name: String, var bb: DoubleArray)

    private class Host(val skills: List<AiSkills.Skill>, scene: List<Body>) : AiAgent.Host {
        val bodies = ArrayList(scene)
        private val count = HashMap<String, Int>()
        init { for (b in scene) { val k = b.name.substringBefore(' '); count[k] = maxOf(count[k] ?: 0, b.name.substringAfter(' ').toIntOrNull() ?: 0) } }
        override fun beginChange() {}
        private fun add(kind: String, bb: DoubleArray, what: String): String {
            val n = (count[kind] ?: 0) + 1; count[kind] = n
            bodies.add(Body("$kind $n", bb)); return "created \"$kind $n\" ($what)"
        }
        private fun take(n: String): Body = (if (n.equals("last", true)) bodies.lastOrNull() else bodies.firstOrNull { it.name.equals(n.trim(), true) })
            ?: error("no body \"$n\"; the bodies are ${bodies.joinToString { "\"${it.name}\"" }.ifEmpty { "none" }}")
        private fun f(v: Double) = AiCommands.f(v)
        override fun exec(call: AiAgent.Call): String = when (call) {
            is AiAgent.Call.Block -> exec(call.box())
            is AiAgent.Call.Box -> add("Box", doubleArrayOf(call.x - call.w / 2, call.y - call.d / 2, call.z, call.x + call.w / 2, call.y + call.d / 2, call.z + call.h),
                "${call.w} x ${call.d} x ${call.h} mm")
            is AiAgent.Call.Cylinder -> add("Cylinder", doubleArrayOf(call.x - call.dia / 2, call.y - call.dia / 2, call.z, call.x + call.dia / 2, call.y + call.dia / 2, call.z + call.h),
                "d ${call.dia}, h ${call.h} mm")
            is AiAgent.Call.Sphere -> add("Sphere", doubleArrayOf(call.x - call.dia / 2, call.y - call.dia / 2, call.z - call.dia / 2, call.x + call.dia / 2, call.y + call.dia / 2, call.z + call.dia / 2),
                "d ${call.dia} mm")
            is AiAgent.Call.Prism -> { val r = call.af / 2 / Math.cos(Math.PI / call.sides)
                add("Prism", doubleArrayOf(call.x - r, call.y - r, call.z, call.x + r, call.y + r, call.z + call.h), "${call.sides} sides, af ${call.af}, h ${call.h} mm") }
            is AiAgent.Call.Move -> { val b = take(call.body); b.bb = DoubleArray(6) { b.bb[it] + doubleArrayOf(call.dx, call.dy, call.dz)[it % 3] }; "moved \"${b.name}\"" }
            is AiAgent.Call.Shell -> { val b = take(call.body); "shelled \"${b.name}\" to ${call.t} mm walls" }
            is AiAgent.Call.Delete -> { val b = take(call.body); bodies.remove(b); "deleted \"${b.name}\"" }
            is AiAgent.Call.Combine -> {
                val t = take(call.target); val u = take(call.with)
                if (t === u) error("target and with are the same body")
                if (call.op != "union") error("not in the row recorder: ${call.op}")
                t.bb = DoubleArray(6) { if (it < 3) minOf(t.bb[it], u.bb[it]) else maxOf(t.bb[it], u.bb[it]) }; bodies.remove(u)
                "\"${t.name}\" = ${t.name} ${call.op} ${u.name} (\"${u.name}\" used up)"
            }
            is AiAgent.Call.Hole -> {
                val b = take(call.body); val i = "xyz".indexOf(call.axis)
                if (call.depth > b.bb[3 + i] - b.bb[i] + 1e-6) error("depth ${f(call.depth)} is deeper than the body (${f(b.bb[3 + i] - b.bb[i])} mm along ${call.axis})")
                "\"${b.name}\": hole Ø${f(call.d)} along ${call.axis} " + (if (call.depth > 0) "${f(call.depth)} deep" else "through") +
                    (if (call.cbore > 0) ", counterbore Ø${f(call.cbore)} x ${f(call.cdepth)}" else "")
            }
            is AiAgent.Call.CornerHole -> {
                val b = take(call.body)
                val pts = try { AiAgent.cornerPoints(b.bb, call.corner, call.ex, call.ey, call.d) } catch (e: IllegalArgumentException) { error(e.message ?: "bad corner") }
                "\"${b.name}\": " + AiAgent.cornersWhat(call, pts)
            }
            is AiAgent.Call.HoleCircle -> { val b = take(call.body)
                "\"${b.name}\": ${call.n} holes Ø${f(call.d)} on PCD ${f(call.pcd)} " + (if (call.depth > 0) "${f(call.depth)} deep" else "through") }
            is AiAgent.Call.Calc -> AiCalc.result(call.expr)
            // stage 7: the app's own texts (AiParts.make / EditorActivity.AiHost.exec); head z-k..z, shank z..z+L
            is AiAgent.Call.HexBolt -> { val e = call.s / Math.cos(Math.PI / 6) / 2
                add("Bolt", doubleArrayOf(call.x - e, call.y - e, call.z - call.k, call.x + e, call.y + e, call.z + call.L),
                    "M${f(call.d)} x ${f(call.pitch)} x ${f(call.L)}, thread ${f(call.b)}, head s ${f(call.s)} k ${f(call.k)}") }
            is AiAgent.Call.HexNut -> { val e = call.s / Math.cos(Math.PI / 6) / 2
                add("Nut", doubleArrayOf(call.x - e, call.y - e, call.z, call.x + e, call.y + e, call.z + call.m),
                    "M${f(call.d)} s ${f(call.s)} m ${f(call.m)}, hole ${f(call.hole)}, z ${f(call.z)}..${f(call.z + call.m)}, not threaded yet: subtractKeep it with the bolt") }
            is AiAgent.Call.SubtractKeep -> { val t = take(call.target); val u = take(call.with)
                if (t === u) error("target and with are the same body")
                "\"${t.name}\" = ${t.name} minus ${u.name} (\"${u.name}\" kept)" }
            AiAgent.Call.ListBodies -> AiAgent.bodyList(bodies.map { it.name to sizeText(it.bb) }, null)
            is AiAgent.Call.LoadSkill -> AiSkills.load(skills, call.skill)
            is AiAgent.Call.UnloadSkill -> "unloaded: ${call.skill}"
            else -> throw UnsupportedOperationException("not in the row recorder: $call")
        }
    }

    companion object {
        /** EditorActivity.aiBodyList's text for one body. */
        fun sizeText(bb: DoubleArray): String {
            fun f(v: Double) = "%.1f".format(java.util.Locale.US, v)
            return "${f(bb[3] - bb[0])} x ${f(bb[4] - bb[1])} x ${f(bb[5] - bb[2])} mm at x ${f((bb[0] + bb[3]) / 2)}, y ${f((bb[1] + bb[4]) / 2)}, z ${f(bb[2])}..${f(bb[5])}"
        }
    }

    /** The scripted gold model; records every conversation as the app sent it. */
    private class Gold(val say: List<String>) : AiAgents.Model {
        class Conv(val system: String) { val turns = ArrayList<Pair<String, String>>(); val idx = ArrayList<Int>() }
        val convs = ArrayList<Conv>(); var i = 0
        override fun open(id: String, system: String) { if (!id.endsWith("-plan")) convs.add(Conv(system)) }
        override fun close(id: String) {}
        override fun send(id: String, text: String): String {
            if (i >= say.size) throw IllegalStateException("script used up")
            val c = convs.last(); val a = say[i]; c.turns.add(text to a); c.idx.add(i); i++; return a
        }
    }

    @Test fun rows() {
        val inP = System.getProperty("s6.specs") ?: return
        val out = File(System.getProperty("s6.out")!!); val rej = File(System.getProperty("s6.rejects") ?: (out.path + ".rejects"))
        out.parentFile?.mkdirs()
        val index = AiAgent.skillIndex(all)
        val ctx = (System.getProperty("s6.ctx") ?: "8192").toInt()   // 12288 if the NPU build gets the bigger window
        var nOk = 0; var nBad = 0
        out.bufferedWriter().use { w -> rej.bufferedWriter().use { r ->
            for (line in File(inP).readLines()) {
                if (line.isBlank()) continue
                val s = JSONObject(line); val id = s.getString("id"); val task = s.getString("task")
                fun reject(why: String) { r.write(JSONObject().put("id", id).put("why", why).toString()); r.newLine(); nBad++ }
                if (AiPlan.wantsAgents(task)) { reject("the app plans agents for this request"); continue }
                val say = (0 until s.getJSONArray("say").length()).map { s.getJSONArray("say").getString(it) }
                val w0 = s.optJSONArray("w0")?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() } ?: emptySet()
                val scene = s.optJSONArray("scene")?.let { a -> (0 until a.length()).map { k -> val b = a.getJSONArray(k)
                    Body(b.getString(0), DoubleArray(6) { b.getDouble(it + 1) }) } } ?: emptyList()
                val gold = Gold(say); val host = Host(all, scene)
                val errors = ArrayList<Pair<Int, String>>()
                val ag = AiAgents(gold, object : AiAgents.Listener {
                    override fun changed(a: AiAgents.Agent) {}
                    override fun turnEnd(a: AiAgents.Agent, sent: String, answer: String, t0: Long, t1: Long) {}
                })
                ag.ctx = ctx; ag.skillIndex = index
                ag.skills = { a -> AiSkills.promptBlock(AiSkills.choose(all, a.task.task, emptyList(), AiAgent.skillsBudget(ctx))) }
                ag.bodies = { AiAgent.bodyList(host.bodies.map { it.name to sizeText(it.bb) }, null) }
                ag.request = task
                val tasks = listOf(AiPlan.Task(task.take(40), task, AiAgent.TOOLS.map { it.name }, AiPlan.Target.Region(0.0, 0.0, 0.0, 2.0e6)))
                val agents = ag.agents(tasks, "s6") { null }
                ag.runAll(agents, { host }, 30)
                val o = agents[0].outcome
                // a gold line the app answered with "Tool error" must be one the spec marked w0
                for (c in gold.convs) for ((k, t) in c.turns.withIndex()) {
                    val next = c.turns.getOrNull(k + 1)?.first ?: continue
                    if (next.startsWith("Tool error:") && c.idx[k] !in w0) errors += c.idx[k] to next
                }
                for (k in w0) if (k >= gold.i) errors += k to "w0 line never sent"
                val want = s.optString("expect", "done")
                when {
                    gold.i != say.size -> reject("used ${gold.i} of ${say.size} lines; outcome $o")
                    errors.isNotEmpty() -> reject("tool errors on gold lines: " + errors.joinToString(" | ") { "${it.first}: ${it.second.take(200)}" })
                    want == "done" && o !is AiAgent.Outcome.Done -> reject("outcome $o")
                    want == "failed" && o !is AiAgent.Outcome.Failed -> reject("outcome $o")
                    else -> {
                        for ((ci, c) in gold.convs.withIndex()) {
                            val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", c.system))
                            val wts = JSONArray()
                            for ((k, t) in c.turns.withIndex()) {
                                msgs.put(JSONObject().put("role", "user").put("content", t.first))
                                msgs.put(JSONObject().put("role", "assistant").put("content", t.second))
                                wts.put(if (c.idx[k] in w0) 0 else 1)
                            }
                            w.write(JSONObject().put("id", "$id-c$ci").put("kind", s.optString("kind")).put("messages", msgs).put("weights", wts).toString()); w.newLine()
                        }
                        nOk++
                    }
                }
            }
        } }
        println("STAGE7 ROWS: $nOk specs recorded, $nBad rejected")
    }
}

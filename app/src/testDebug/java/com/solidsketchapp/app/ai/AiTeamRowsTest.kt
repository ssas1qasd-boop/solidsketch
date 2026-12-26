package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Stage 5 (docs/ai/STAGE5.md): team-mode training rows, recorded from the app's OWN team code. Each spec
 *  (tools/train/stage5/specs.py) is run through [AiTeam] with a gold model that answers the spec's tool calls; every model
 *  conversation is written exactly as the app sent it (system, user, assistant, ...). A wrong turn the app must correct
 *  (the "Made a flange" claim before any tool call) is kept with weight 0, so only the right turns are learned.
 *
 *  Always on: [sampleRows] on tools/train/stage5/specs_sample.jsonl. Full build: AI_TEAM_SPECS=<specs.jsonl>
 *  AI_TEAM_ROWS=<out.jsonl> (tools/train/stage5_data.sh). */
class AiTeamRowsTest {
    private fun repoFile(rel: String) = listOf(File("../$rel"), File(rel)).first { it.exists() || it.parentFile?.exists() == true }
    private val grammar = Regex(AiCommands.REGEX)

    /** Boxes only: enough for the team's code checks (count, closed, size). Names as the app gives them. */
    private class GeoHost(var counter: Int) : AiTeam.Host {
        val bodies = ArrayList<AiTeam.Body>(); private var kept: List<AiTeam.Body>? = null
        override fun snapshot() = bodies.toList()
        override fun begin(step: Int, title: String) { kept = bodies.toList() }
        override fun commit(step: Int, title: String) { kept = null }
        override fun rollback(step: Int) { kept?.let { bodies.clear(); bodies.addAll(it) }; kept = null }
        /** The Result texts are the app's own (EditorActivity.AiHost.exec and AiParts.change). */
        private fun add(kind: String, b: DoubleArray, what: String): String {
            val n = AiTeam.Body("$kind ${++counter}", b, (b[3] - b[0]) * (b[4] - b[1]) * (b[5] - b[2]), true); bodies.add(n)
            return "created \"${n.name}\" ($what)"
        }
        private fun f(v: Double) = AiCommands.f(v)
        private fun find(n: String) = if (n == "last") bodies.last() else bodies.firstOrNull { it.name == n } ?: error("no body \"$n\"; the bodies are ${bodies.joinToString { "\"${it.name}\"" }.ifEmpty { "none" }}")
        override fun exec(call: AiAgent.Call): String = when (call) {
            is com.solidsketchapp.app.ai.AiAgent.Call.Smooth, is com.solidsketchapp.app.ai.AiAgent.Call.FieldLine, is com.solidsketchapp.app.ai.AiAgent.Call.Groove, is com.solidsketchapp.app.ai.AiAgent.Call.RingGroove, is com.solidsketchapp.app.ai.AiAgent.Call.Opening, is com.solidsketchapp.app.ai.AiAgent.Call.Mountain, is com.solidsketchapp.app.ai.AiAgent.Call.Material, is com.solidsketchapp.app.ai.AiAgent.Call.StudioView, is com.solidsketchapp.app.ai.AiAgent.Call.Lens -> error("scene tool: not in this test host")
            is AiAgent.Call.Cylinder -> add("Cylinder", doubleArrayOf(call.x - call.dia / 2, call.y - call.dia / 2, call.z, call.x + call.dia / 2, call.y + call.dia / 2, call.z + call.h),
                "d ${call.dia}, h ${call.h} mm")
            is AiAgent.Call.Box -> add("Box", doubleArrayOf(call.x - call.w / 2, call.y - call.d / 2, call.z, call.x + call.w / 2, call.y + call.d / 2, call.z + call.h),
                "${call.w} x ${call.d} x ${call.h} mm")
            is AiAgent.Call.Block -> exec(call.box())
            is AiAgent.Call.Hole -> { val b = find(call.body); "\"${b.name}\": hole Ø${f(call.d)} along ${call.axis} " + (if (call.depth > 0) "${f(call.depth)} deep" else "through") }
            is AiAgent.Call.CornerHole -> { val b = find(call.body); "\"${b.name}\": " + AiAgent.cornersWhat(call, AiAgent.cornerPoints(b.box, call.corner, call.ex, call.ey, call.d)) }
            is AiAgent.Call.HoleCircle -> { val b = find(call.body); "\"${b.name}\": ${call.n} holes Ø${f(call.d)} on PCD ${f(call.pcd)} " + (if (call.depth > 0) "${f(call.depth)} deep" else "through") }
            is AiAgent.Call.Combine -> {
                val t = find(call.target); val w = find(call.with)
                val bb = DoubleArray(6) { if (it < 3) minOf(t.box[it], w.box[it]) else maxOf(t.box[it], w.box[it]) }
                bodies.remove(w); bodies[bodies.indexOf(t)] = t.copy(box = bb, volume = t.volume + w.volume)
                "\"${t.name}\" = ${t.name} ${call.op} ${w.name} (\"${w.name}\" used up)"
            }
            AiAgent.Call.ListBodies -> bodies.joinToString { it.name }
            else -> error("not in the row builder's host: $call")
        }
        override fun copy(op: AiTeamPlan.Op.Copy): String {
            val b = find(op.body); val ax = when (op.axis) { 'x' -> 0; 'y' -> 1; else -> 2 }
            val step = b.box[3 + ax] - b.box[ax] + op.gap
            for (k in 1..op.n) bodies.add(AiTeam.Body("Copy ${++counter}", DoubleArray(6) { if (it % 3 == ax) b.box[it] + k * step else b.box[it] }, b.volume, true))
            return "copied \"${b.name}\" ${op.n} times"
        }
    }

    /** The gold model: answers each conversation from the spec; records every conversation as the app sent it. */
    private class Gold(val spec: JSONObject, val wrongFirst: String?) : AiAgents.Model {
        class Conv(val id: String, val system: String) { val msgs = ArrayList<Pair<String, String>>(); val weights = ArrayList<Int>() }
        val convs = LinkedHashMap<String, Conv>()
        private val lang = spec.getString("lang")
        private val steps = spec.getJSONArray(if (spec.has("skill")) "skill_run_steps" else "steps")
        private val queue = HashMap<String, ArrayDeque<String>>()
        private val made = HashMap<String, ArrayList<String>>()
        override fun open(id: String, system: String) { convs[id] = Conv(id, system) }
        override fun close(id: String) {}
        private fun say(id: String, text: String, answer: String, weight: Int = 1): String {
            val c = convs[id]!!; c.msgs.add("user" to text); c.msgs.add("assistant" to answer); c.weights.add(weight); return answer
        }
        private fun summary() = JSONObject().put("answer", if (lang == "ar") "تمام، اتعملت." else "Done: built as asked.").toString()

        override fun send(id: String, text: String): String {
            if (id.endsWith("-liaison")) return say(id, text, plan())
            if (id.contains("-review-")) {
                // a judge spec's try 1 is built too high: the gold reviewer says why, with the numbers; try 2 is right
                val wrong = wrongFirst == "size" && id.substringAfterLast('-') == "1"
                if (!wrong) return say(id, text, JSONObject().put("ok", true).toString())
                val got = Regex("Bodies after: \\S+ \\S+ ([0-9.]+)x([0-9.]+)x([0-9.]+)").find(text)?.groupValues?.drop(1) ?: listOf("?", "?", "?")
                val want = steps.getJSONObject(0).getJSONArray("size").let { a -> (0..2).map { AiCommands.f(a.getDouble(it)) } }
                return say(id, text, JSONObject().put("ok", false).put("why", "the part is ${got.joinToString(" x ")} mm; the step asks for ${want.joinToString(" x ")} mm").toString())
            }
            val parts = id.substringAfter("-worker-").split('-'); val step = parts[0].toInt(); val tryNo = parts[1].toInt()
            val st = steps.getJSONObject(step - 1)
            // Result: created "Cylinder 27" ... -> the body names for $1, $2
            Regex("created \"([^\"]+)\"").find(text)?.let { made.getOrPut(id) { ArrayList() }.add(it.groupValues[1]) }
            val q = queue.getOrPut(id) {
                val calls = (0 until st.getJSONArray("calls").length()).map { st.getJSONArray("calls").getString(it) }
                val lines = if (wrongFirst == "size" && tryNo == 1) calls.map { wrongSize(it) } else calls
                ArrayDeque(lines + summary())
            }
            if (wrongFirst == "claim" && tryNo == 1 && convs[id]!!.msgs.isEmpty())
                return say(id, text, JSONObject().put("answer", if (lang == "ar") "عملت القطعة." else "Made the part as asked.").toString(), weight = 0)
            var next = q.removeFirst()
            made[id]?.forEachIndexed { i, n -> next = next.replace("\$${i + 1}", n) }
            return say(id, text, next)
        }

        /** Try 1 of a retry spec: the first create is three times as high (+8), as the stage 2 model's extra hub did. */
        private fun wrongSize(line: String): String {
            val o = JSONObject(line)
            when (o.getString("tool")) {
                "createCylinder", "createBox" -> o.put("h", o.getDouble("h") * 3 + 8)
                "createBlock" -> o.put("z1", o.getDouble("z1") * 3 + 8)
            }
            return AiTeamRowsTest.line(o)
        }

        private fun plan(): String {
            val arr = JSONArray()
            val s0 = steps.getJSONObject(0)
            // a real title: the part and its size (spot check 2026-12-07: "create a disc 96 mm" was the request cut short)
            val fam = spec.optString("family"); val sz = s0.optJSONArray("size")
            val name = mapOf("flange" to ("Flange" to "فلانشة"), "bushing" to ("Bushing" to "جلبة"), "plate" to ("Plate" to "لوح"),
                "shaft" to ("Stepped shaft" to "عمود بدرجتين"), "bracket" to ("L bracket" to "كتيفة L"))[fam]
            val dims = sz?.let { a -> (0..2).joinToString(" x ") { AiCommands.f(a.getDouble(it)) } } ?: ""
            val title = if (name == null) s0.getString("text").split(' ').take(5).joinToString(" ") else (if (lang == "ar") name.second else name.first) + " " + dims
            arr.put(JSONObject().put("title", title).put("do", s0.getString("text")))
            for (i in 1 until steps.length()) {
                val s = steps.getJSONObject(i)
                arr.put(JSONObject().put("title", if (lang == "ar") "نسخ" else "Copy").put("do", s.getString("text"))
                    .put("call", JSONObject().put("tool", "copy").put("body", "last").put("n", s.optInt("copy", 1))))
            }
            return JSONObject().put("steps", arr).toString()
        }
    }

    companion object {
        /** A tool line with the keys in the order they came (org.json keeps the insertion order in the app). */
        fun line(o: JSONObject): String = o.toString()
    }

    private fun source(kind: String, role: String) = when {
        role == "liaison" -> "team_plan"; role == "review" -> "team_judge"
        kind == "retry" -> "team_retry"; kind == "nudge" -> "team_nudge"; kind == "skill" -> "team_skill"
        else -> "team_worker"
    }

    /** The rows of one spec (the app's team code run with the gold model). */
    private fun rows(spec: JSONObject, skills: List<AiSkills.Skill>, counter: Int): List<JSONObject> {
        val kind = spec.getString("kind"); val ar = spec.getString("lang") == "ar"
        if (spec.has("skill")) spec.put("skill_run_steps", spec.getJSONObject("skill").getJSONArray("run_steps"))
        val gold = Gold(spec, when (kind) { "retry", "judge" -> "size"; "nudge" -> "claim"; else -> null })
        val host = GeoHost(counter)
        val said = ArrayList<String>()
        val t = AiTeam(gold, host, object : AiTeam.Listener { override fun say(text: String) { said.add(text) } }, run = "s5")
        t.skills = { task -> AiSkills.promptBlock(AiSkills.choose(skills, task, emptyList(), AiAgent.skillsBudget(-1))) }
        t.reviewWithModel = kind == "judge"
        val request = spec.getString("request")
        val body = AiTeamPlan.optIn(request) ?: request
        when (kind) {
            "skill" -> {
                val sk = spec.getJSONObject("skill"); val st0 = spec.getJSONArray("steps").getJSONObject(0)
                val saved = AiTeamSkill.fromSteps(sk.getString("name"), listOf(AiTeamSkill.SkillStep(st0.getString("text").take(40), st0.getString("text"))),
                    mapOf("n" to sk.getJSONObject("saved").getString("n")))
                val texts = (saved.expand(mapOf("n" to sk.getJSONObject("run").getString("n"))) as AiTeamSkill.Expanded.Ok).texts
                t.start(texts.map { AiTeamPlan.stepOf(it) ?: AiTeamPlan.whole(it) }, ar)
            }
            "judge" -> t.start(listOf(AiTeamPlan.whole(body).copy(expect = null)), ar)   // no code size check: the model judges
            else -> t.start(body, ar)
        }
        val ended = t.await(20_000)
        if (!ended) t.control(AiTeamPlan.Control.Cancel)
        assertTrue("team did not end: ${spec.getString("id")} ${t.state} ${said.joinToString(" | ")}", ended)
        val out = ArrayList<JSONObject>()
        for (c in gold.convs.values) {
            if (c.msgs.isEmpty()) continue
            val role = when { c.id.endsWith("-liaison") -> "liaison"; c.id.contains("-review-") -> "review"; else -> "worker" }
            if (kind == "retry" && role == "worker" && c.id.endsWith("-1")) continue        // the wrong try is not a row
            if (kind == "judge" && role != "review") continue
            val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", c.system))
            val w = JSONArray().put(0)
            c.msgs.forEachIndexed { i, (r, x) -> msgs.put(JSONObject().put("role", r).put("content", x)); w.put(if (r == "user") 0 else c.weights[i / 2]) }
            out += JSONObject().put("messages", msgs).put("weights", w).put("source", source(kind, role)).put("lang", spec.getString("lang"))
                .put("sample", spec.getString("id")).put("kind", "team:$role").put("team_state", t.state.name)
        }
        return out
    }

    private fun build(specs: File, out: File, skills: List<AiSkills.Skill>): Map<String, Int> {
        val counts = LinkedHashMap<String, Int>(); var n = 0
        out.bufferedWriter().use { w ->
            for (l in specs.readLines().filter { it.isNotBlank() }) {
                val spec = JSONObject(l)
                for (r in rows(spec, skills, 1 + Math.floorMod(spec.getString("id").hashCode(), 40))) {
                    w.write(r.toString()); w.write("\n"); counts[r.getString("source")] = (counts[r.getString("source")] ?: 0) + 1; n++
                }
            }
        }
        return counts
    }

    private fun skillsDir(): List<AiSkills.Skill> = try { AiSkills.fromDir(repoFile("app/src/debug/assets/ai/skills")) } catch (e: Throwable) { emptyList() }

    @Test fun sampleRows() {
        val out = File.createTempFile("team-rows", ".jsonl")
        val counts = build(repoFile("tools/train/stage5/specs_sample.jsonl"), out, skillsDir())
        val rows = out.readLines().filter { it.isNotBlank() }.map { JSONObject(it) }
        assertTrue(counts.toString(), counts.keys.containsAll(listOf("team_worker", "team_retry", "team_nudge", "team_plan", "team_skill", "team_judge")))
        for (r in rows) {
            assertEquals("DONE", r.getString("team_state"))
            val m = r.getJSONArray("messages"); val w = r.getJSONArray("weights")
            assertEquals("system", m.getJSONObject(0).getString("role"))
            for (i in 0 until m.length()) {
                val o = m.getJSONObject(i)
                if (o.getString("role") != "assistant" || w.getInt(i) == 0) continue
                val a = o.getString("content")
                if (r.getString("kind") == "team:worker") assertTrue("not in the grammar: $a", grammar.matches(a))
                if (r.getString("kind") == "team:liaison") assertTrue(AiTeamPlan.parse(a) is AiTeamPlan.Parsed.Steps)
            }
        }
        // a worker row's system is the chat agent's own; the first user turn is "Bodies ...\nTask: ..."
        val wr = rows.first { it.getString("source") == "team_worker" }.getJSONArray("messages")
        assertTrue(wr.getJSONObject(0).getString("content").startsWith(AiAgent.SYSTEM_PROMPT))
        assertTrue(wr.getJSONObject(1).getString("content").startsWith("Bodies: none\nTask: "))
        // a retry row starts with the reviewer's numbers; a nudge row keeps the claim with weight 0, then the first tool call
        val rr = rows.first { it.getString("source") == "team_retry" }.getJSONArray("messages").getJSONObject(1).getString("content")
        assertTrue(rr, rr.contains("The reviewer refused try 1: the part is") || rr.contains("الشكل مقاسه"))
        val nr = rows.first { it.getString("source") == "team_nudge" }
        assertEquals(0, nr.getJSONArray("weights").getInt(2))
        assertTrue(nr.getJSONArray("messages").getJSONObject(3).getString("content").startsWith("Tool error: nothing is built yet"))
        assertTrue(grammar.matches(nr.getJSONArray("messages").getJSONObject(4).getString("content")))
    }

    @Test fun fullBuild() {
        val specs = System.getenv("AI_TEAM_SPECS"); assumeTrue("set AI_TEAM_SPECS and AI_TEAM_ROWS", specs != null)
        val counts = build(File(specs!!), File(System.getenv("AI_TEAM_ROWS") ?: "build/team_rows.jsonl"), skillsDir())
        println("team rows: $counts")
    }
}

package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Plan item 12 (owner 2026-12-04): synthetic "mistake -> fix" examples. From each factory sample's correct map
 *  (map.jsonl), one known mistake is injected at a time (the top refusal rules of the rule log: unknown part, task id as a
 *  part, same part twice, combine with several bodies, map_done too early (body count / unused Ø / missing feature),
 *  round part as a box, a number not on the drawing, depth on a through hole, an invented feature, a group with no
 *  repeated set); the real AiMap answers it with its refusal message, then the correct line follows. Kept only when the
 *  code refused the mistake and then accepted the correct line, so every example is correct by construction.
 *  Also checks that every correct factory map is accepted as it is (the map must not refuse the right answer).
 *    AI_MISTAKES=tests/ai/factory [AI_MISTAKES_OUT=build/ai_train] : writes mistake_fix_synthetic.jsonl + clean_maps.txt */
class AiMistakeFactoryTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val user = "Model the part in the attached drawing."

    /** Serves the map lines; a task conversation ends the run (only the map is wanted). */
    private class Lines(val lines: List<String>) : AiMap.Talk {
        val sent = ArrayList<String>(); private var i = 0; private var sys = ""
        /** Each map turn's whole prompt (system, message), for the training examples. */
        val prompts = ArrayList<Pair<String, String>>()
        override fun open(id: String, system: String) { sys = system }
        override fun close(id: String) {}
        override fun send(id: String, text: String): String {
            if (!id.endsWith("-map")) throw Stop()
            sent += AiMap.reply(text); prompts += sys to text
            return if (i < lines.size) lines[i++] else """{"ask":"end of script"}"""
        }
    }
    private class Stop : RuntimeException()

    /** Serves the map lines, then answers every task with the map's call (the task prompt's own call), for the task turns. */
    private class Full(val lines: List<String>) : AiMap.Talk {
        private var i = 0; private val sys = HashMap<String, String>()
        val tasks = ArrayList<Pair<Pair<String, String>, String>>()
        override fun open(id: String, system: String) { sys[id] = system }
        override fun close(id: String) {}
        override fun send(id: String, text: String): String {
            if (id.endsWith("-map")) return if (i < lines.size) lines[i++] else """{"ask":"end of script"}"""
            val want = Regex("""\): (\{.*\})\nDo only this task""").find(text)?.groupValues?.get(1)
                ?: return """{"answer":"${id.substringAfterLast('-')} done"}"""
            tasks += (sys[id]!! to text) to want
            return want
        }
    }
    private val noHost = object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "no bodies" }

    /** The map's replies to [lines] (reply i answers line i); the last reply is cut when the map closed. */
    private fun replies(req: String, lines: List<String>): List<String> = run(req, lines).first
    private var last: Lines? = null

    /** The replies and whether the map closed (the task phase began). A drawing of several pages needs one map_done per
     *  page, so the closing map_done is repeated. */
    private fun run(req: String, lines: List<String>): Pair<List<String>, Boolean> {
        val t = Lines(lines).also { last = it }; var closed = false
        try { AiMap(t, noHost, null).run(req, "s", "", { "" }) } catch (_: Stop) { closed = true }
        return t.sent.drop(1) to closed
    }

    private fun text(pdf: File): String {
        val out = File(root, "build/ai_mistakes/" + pdf.parentFile.parentFile.name + "-" + pdf.parentFile.name).apply { parentFile.mkdirs() }
        val p = ProcessBuilder("python3", "-I", File(root, "tools/ai_loop/pdf_text.py").path, pdf.path, out.path).redirectErrorStream(true).start()
        val log = p.inputStream.bufferedReader().readText(); check(p.waitFor() == 0) { log }
        return File(out.path + ".txt").readText()
    }

    private fun refused(r0: String): Boolean { val r = r0.removePrefix(SAME); return r.startsWith("Map error") || r.startsWith("Not added") || r.startsWith("Tool error") }
    private val SAME = "You wrote that same line already; it was answered: write the NEXT line (a new task, or {\"map_done\":true}).\n"

    /** The mistakes that fit at line [k] of [m] (the correct map), as (kind, mistake line); the fix is m[k]. */
    private fun mistakes(m: List<JSONObject>, k: Int, drawing: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val o = m[k]; val c = o.optJSONObject("call") ?: return out
        fun with(f: (JSONObject) -> Unit) = JSONObject(o.toString()).also { f(it.getJSONObject("call")) }.let { line(it) }
        val creates = (0 until k).filter { m[it].optJSONObject("call")?.let { c2 -> !c2.has("body") && !c2.has("target") && c2.optString("tool") != "calc" } == true }
        for (key in listOf("body", "target")) if (c.has(key)) {
            out += "unknown part" to with { it.put(key, "Q9") }
            out += "task id as part" to with { it.put(key, "T1") }
        }
        // stage 1 chat report (owner 2026-12-05, item 2): the four mistakes the trained model made that the factory never showed it
        if (c.has("target") || c.has("body")) out += "target world" to with { it.put(if (it.has("target")) "target" else "body", "world") }
        if (c.optString("tool") == "subtractKeep" && c.optString("with").isNotEmpty())
            out += "subtractKeep reversed" to with { it.put("target", c.getString("with")).put("with", c.getString("target")) }
        if (c.optString("tool") == "revolve") c.optJSONArray("profile")?.let { pr ->
            if (pr.length() > 2) out += "revolve missing points" to with { it.put("profile", org.json.JSONArray().put(pr.get(0)).put(pr.get(1))) }
            val i = (0 until pr.length()).firstOrNull { pr.getJSONArray(it).optDouble(0, 0.0) > 0 }
            if (i != null) out += "revolve negative r" to with { p ->
                val np = org.json.JSONArray(pr.toString()); val pt = np.getJSONArray(i); pt.put(0, -pt.getDouble(0)); p.put("profile", np) }
        }
        if (k > 0 && c.optString("tool") in setOf("hole", "thread", "chamfer", "fillet")) m[k - 1].optJSONObject("call")?.let { pc ->
            if (pc.optString("tool") == c.optString("tool") && !pc.similar(c)) out += "same feature twice" to line(m[k - 1]) }
        if (c.optString("tool") == "combine" && creates.size >= 2) out += "several bodies in with" to with { it.put("with", c.getString("with") + " " + c.getString("target")) }
        if (creates.isNotEmpty() && creates.last() == k - 1) out += "same part twice" to line(m[k - 1])
        out += "map_done too early" to """{"map_done":true}"""
        if (c.optString("tool") == "createCylinder") out += "round part as a box" to line(JSONObject().put("name", o.getString("name"))
            .put("call", JSONObject().put("tool", "createBox").put("w", c.get("d")).put("d", c.get("d")).put("h", c.get("h")).put("x", c.get("x")).put("y", c.get("y")).put("z", c.get("z"))))
        listOf("h", "d", "w", "L", "depth", "x1", "z1").firstOrNull { c.has(it) && c.optDouble(it, 0.0) > 3 }?.let { kk ->
            out += "number not on the drawing" to with { it.put(kk, Math.round((c.getDouble(kk) + 0.7) * 10) / 10.0) } }
        if (c.optString("tool") == "hole" && c.optDouble("depth", 1.0) == 0.0) out += "depth on a through hole" to with { it.put("depth", 10) }
        if (!Regex("chamfer", RegexOption.IGNORE_CASE).containsMatchIn(drawing) && creates.isNotEmpty())
            out += "invented feature" to line(JSONObject().put("name", "edge chamfer").put("call", JSONObject().put("tool", "chamfer").put("body", "X1").put("c", 1).put("edges", "top").put("deg", 45)))
        // stage 6 step-412 misses (owner 2026-12-21, tools/train/stage6/out/S6FIX.md on stage6): three mistakes the stage 6 model made
        if (c.optString("tool") == "combine" && c.optString("op") in setOf("union", "subtract"))
            out += "op swapped" to with { it.put("op", if (c.getString("op") == "union") "subtract" else "union") }
        if (c.optString("tool") == "sketchExtrude") c.optJSONArray("u")?.let { u ->
            out += "sign flipped" to with { it.put("u", org.json.JSONArray((0 until u.length()).map { i -> -u.getDouble(i) })) } }
        if (c.optString("tool") == "hole" && c.optDouble("y", 0.0) != 0.0) out += "sign flipped" to with { it.put("y", -c.getDouble("y")) }
        if (c.optString("tool") == "combine") {   // another body the map already named (a real part, not an unknown one)
            val tg = c.optString("target"); val wi = c.optString("with")
            (0 until k).flatMap { i -> m[i].optJSONObject("call")?.let { p -> listOf("target", "with", "body").map { p.optString(it) } } ?: emptyList() }
                .firstOrNull { it.isNotEmpty() && it != tg && it != wi && ' ' !in it }?.let { o2 -> out += "wrong target" to with { it.put("target", o2) } }
        }
        if (k == 0) out += "group with no repeated set" to """{"name":"assembly","frame":{"in":"","at":[0,0,0],"axis":[0,0,1],"deg":0}}"""
        return out
    }

    /** One line in the map grammar's key order (org.json on the host does not keep key order). */
    private fun line(o: JSONObject): String {
        val c = o.optJSONObject("call") ?: return o.toString()
        val p = AiAgent.validate(c.toString()) as? AiAgent.Parsed.Tool ?: return o.toString()
        return "{\"name\":" + JSONObject.quote(o.getString("name")) + ",\"call\":" + AiFactory.json(p.call) + "}"
    }

    /** Check gate (plan, owner 2026-12-04): each injected mistake the map accepts is a hole unless it is harmless. The mistake
     *  takes the place of the correct line (the model was not told, so it goes on with the rest of the map); the map must
     *  then still close (map_done coverage + body count = the final check), and the part built from those calls is compared
     *  with the correct part (body count, box ± 0.05, volume ± 0.5 %). Writes check_gate.md + check_gate_holes.jsonl. */
    @Test fun checkGate() {
        val dirArg = System.getenv("AI_MISTAKES"); assumeTrue("set AI_MISTAKES to the factory dir", dirArg != null)
        val outDir = File(root, System.getenv("AI_MISTAKES_OUT") ?: "build/ai_train").apply { mkdirs() }
        val samples = File(root, dirArg!!).walkTopDown().filter { it.name == "map.jsonl" }.map { it.parentFile }.sortedBy { it.path }.toList()
        val only = System.getenv("AI_GATE_ONLY")
        val count = java.util.TreeMap<String, IntArray>()   // kind -> [accepted, caught by the final check, harmless, hole]
        val holes = File(outDir, "check_gate_holes.jsonl").bufferedWriter()
        try {
            for (dir in samples) {
                val label = dir.parentFile.name + "/" + dir.name
                if (only != null && !label.startsWith(only)) continue
                val m = File(dir, "map.jsonl").readLines().filter { it.isNotBlank() }
                val calls = File(dir, "calls.jsonl").readLines().filter { it.isNotBlank() }
                if (calls.size != m.size) continue
                val drawing = text(File(dir, "drawing.pdf")); val req = AiDrawing.request(user, drawing)
                val objs = m.map { JSONObject(it) }
                // map ids -> the app's body names, from the correct map against its calls
                val names = HashMap<String, String>()
                for (j in m.indices) { val a = objs[j].optJSONObject("call") ?: continue; val b = JSONObject(calls[j])
                    for (key in listOf("body", "target", "with")) if (a.has(key) && b.has(key)) names[a.getString(key)] = b.getString(key) }
                val good = build(calls) ?: continue
                try {
                    for (k in m.indices) {
                        if (!m[k].startsWith("{\"name\"")) continue
                        for ((kind, mistake) in mistakes(objs, k, drawing)) {
                            val r = replies(req, m.subList(0, k) + mistake + m[k])
                            val c = count.getOrPut(kind) { IntArray(6) }
                            // the mistake was refused: an example, or (the correct line then refused too) a dropped one
                            if (r.size > k && refused(r[k])) { if (r.size < k + 2 || refused(r[k + 1])) { c[4]++
                                if (c[4] <= 3) println("DROPPED $kind $label k=$k: ${r[k + 1 - (if (r.size < k + 2) 1 else 0)].lineSequence().first().take(200)}") } else c[5]++; continue }
                            c[0]++   // accepted (r.size <= k: the map closed on it)
                            val early = mistake.contains("map_done")
                            val lines = if (early) m.subList(0, k) else m.subList(0, k) + mistake + m.subList(k + 1, m.size)
                            val (rr, closed) = run(req, lines + List(6) { """{"map_done":true}""" })
                            if (!closed || rr.any { refused(it) }) { c[1]++; continue }
                            val bad = if (early) calls.subList(0, k) else calls.subList(0, k) + callOf(mistake, names) + calls.subList(k + 1, calls.size)
                            val diff = build(bad)?.let { h -> try { diff(h, good) } finally { h.bodies.forEach { SsNative.free(it.mesh) } } } ?: "does not build"
                            if (diff == null) c[2]++ else { c[3]++
                                holes.write(JSONObject().put("sample", label).put("kind", kind).put("k", k).put("mistake", mistake).put("fix", m[k]).put("diff", diff).toString()); holes.write("\n") }
                        }
                    }
                } finally { good.bodies.forEach { SsNative.free(it.mesh) } }
            }
        } finally { holes.close() }
        val t = StringBuilder("| Injected mistake | Refused (example) | Refused, correct line then refused too (dropped) | Accepted by the map | Caught by the final check | Same part (harmless) | Different part (hole) |\n|---|---|---|---|---|---|---|\n")
        for ((k, c) in count) t.append("| $k | ${c[5]} | ${c[4]} | ${c[0]} | ${c[1]} | ${c[2]} | ${c[3]} |\n")
        val tot = IntArray(6).also { a -> count.values.forEach { c -> for (i in 0..5) a[i] += c[i] } }
        t.append("| all | ${tot[5]} | ${tot[4]} | ${tot[0]} | ${tot[1]} | ${tot[2]} | ${tot[3]} |\n")
        File(outDir, "check_gate.md").writeText(t.toString()); println(t)
    }

    /** A map line's call with the map ids turned into the app's body names (an unknown id stays: the call then fails). */
    private fun callOf(line: String, names: Map<String, String>): String {
        val c = JSONObject(line).getJSONObject("call")
        for (key in listOf("body", "target", "with")) if (c.has(key)) c.put(key, names[c.getString(key)] ?: c.getString(key))
        return c.toString()
    }

    private fun build(lines: List<String>): AiLoopTest.Host? {
        val h = AiLoopTest.Host(emptyList())
        return try { for (l in lines) { val p = AiAgent.validate(l) as AiAgent.Parsed.Tool; h.exec(p.call) }; h }
        catch (e: Throwable) { h.bodies.forEach { SsNative.free(it.mesh) }; null }
    }

    /** null = the same part (body count, box ± 0.05, volume ± 0.5 %), else what differs. */
    private fun diff(a: AiLoopTest.Host, b: AiLoopTest.Host): String? {
        if (a.bodies.size != b.bodies.size) return "bodies ${a.bodies.size} vs ${b.bodies.size}"
        for (i in a.bodies.indices) {
            val ba = SsMove.bounds(a.bodies[i].mesh)!!; val bb = SsMove.bounds(b.bodies[i].mesh)!!
            val va = Math.abs(SsNative.volume(a.bodies[i].mesh)); val vb = Math.abs(SsNative.volume(b.bodies[i].mesh))
            if ((0..5).any { Math.abs(ba[it] - bb[it]) > 0.05 }) return "body ${i + 1} box ${ba.toList()} vs ${bb.toList()}"
            if (Math.abs(va - vb) > vb * 0.005) return "body ${i + 1} volume ${Math.round(va)} vs ${Math.round(vb)}"
        }
        return null
    }

    /** The right turns of a map: each prompt with its line. Only a map that was accepted AND closed has them (z2c-turns
     *  2026-12-05: a map that did not close had asked once more than it has lines, IndexOutOfBounds 56 of 56). */
    internal fun rightTurns(prompts: List<Pair<String, String>>, all: List<String>, refused: Boolean, closed: Boolean) =
        if (refused || !closed) emptyList() else prompts.zip(all)

    @Test fun rightTurnsOnlyFromAClosedMap() {
        val p = List(57) { "s" to "p$it" }; val all = List(56) { "l$it" }
        assertTrue(rightTurns(p, all, refused = false, closed = false).isEmpty())
        assertTrue(rightTurns(p, all, refused = true, closed = true).isEmpty())
        val r = rightTurns(p.take(56), all, refused = false, closed = true)
        assertTrue(r.size == 56 && r.last() == ("s" to "p55") to "l55")
    }

    /** Stage 1 chat report item 2: the factory makes the four new mistake kinds, each with the correct line as its fix. */
    @Test fun theFourStage1MistakeKinds() {
        val m = listOf(
            """{"name":"plate","call":{"tool":"createBox","w":40,"d":20,"h":5}}""",
            """{"name":"hole y5","call":{"tool":"hole","body":"plate","d":6,"axis":"z","x":0,"y":5,"z":0,"depth":0,"cbore":0,"cdepth":0}}""",
            """{"name":"hole y-5","call":{"tool":"hole","body":"plate","d":6,"axis":"z","x":0,"y":-5,"z":0,"depth":0,"cbore":0,"cdepth":0}}""",
            """{"name":"shaft","call":{"tool":"revolve","profile":[[0,0],[5,0],[5,20],[0,20]]}}""",
            """{"name":"tapped","call":{"tool":"subtractKeep","target":"plate","with":"shaft"}}""").map { JSONObject(it) }
        val kinds = m.indices.flatMap { k -> mistakes(m, k, "plate 40 x 20 x 5").map { k to it } }
        fun has(k: Int, kind: String, check: (JSONObject) -> Boolean) =
            assertTrue("$kind at line $k", kinds.any { (kk, km) -> kk == k && km.first == kind && check(JSONObject(km.second).getJSONObject("call")) })
        has(2, "same feature twice") { it.getDouble("y") == 5.0 }
        has(1, "target world") { it.getString("body") == "world" }
        has(4, "target world") { it.getString("target") == "world" }
        has(4, "subtractKeep reversed") { it.getString("target") == "shaft" && it.getString("with") == "plate" }
        has(3, "revolve missing points") { it.getJSONArray("profile").length() == 2 }
        has(3, "revolve negative r") { (0 until it.getJSONArray("profile").length()).any { i -> it.getJSONArray("profile").getJSONArray(i).getDouble(0) < 0 } }
        assertTrue("no same feature twice on the first hole", kinds.none { it.first == 1 && it.second.first == "same feature twice" })
    }

    @Test fun synthetic() {
        val dirArg = System.getenv("AI_MISTAKES"); assumeTrue("set AI_MISTAKES to the factory dir", dirArg != null)
        val outDir = File(root, System.getenv("AI_MISTAKES_OUT") ?: "build/ai_train").apply { mkdirs() }
        val samples = File(root, dirArg!!).walkTopDown().filter { it.name == "map.jsonl" && "z2c-exam" !in it.path }.map { it.parentFile }.sortedBy { it.path }.toList()
        val ex = File(outDir, "mistake_fix_synthetic.jsonl").bufferedWriter()
        // Phase 10 training turns, exactly as AiMap prompts the model (fresh context per line): the right answer of every
        // turn of every correct map, and each refused mistake's next turn (with the refusal) answered by the fix.
        // Eval = the spot chat samples (tests/ai/spot/chat.txt), never trained on. Systems are stored once (by hash).
        val evalIds = File(root, "tests/ai/spot/chat.txt").takeIf { it.exists() }?.readText()?.split(Regex("\\s+"))?.toSet() ?: emptySet()
        val turns = File(outDir, "turns.jsonl").bufferedWriter(); val systems = LinkedHashMap<String, String>()
        fun turn(label: String, kind: String, sp: Pair<String, String>, answer: String) {
            val h = Integer.toHexString(sp.first.hashCode()); systems[h] = sp.first
            val id = label.replace('/', '-')
            turns.write(JSONObject().put("sample", label).put("split", if (id in evalIds) "eval" else "train").put("kind", kind)
                .put("sys", h).put("prompt", sp.second).put("answer", answer).toString()); turns.write("\n")
        }
        val clean = ArrayList<String>(); var cleanOk = 0; var n = 0; var notRefused = 0; var taskFail = 0
        // owner 2026-12-05, Zero-to-CAD turns in 16 CI shards: AI_TURNS_NO_GUIDE=1 leaves out the user-guide questions (one
        // shard set has them), AI_TURNS_MAX_S = a sample whose correct map takes longer to build keeps its map and task turns
        // but gets no mistake turns (each mistake rebuilds the map up to that line: a heavy part would hold the shard for hours)
        val noGuide = System.getenv("AI_TURNS_NO_GUIDE") == "1"; val maxS = System.getenv("AI_TURNS_MAX_S")?.toDoubleOrNull()
        var heavy = 0
        // owner 2026-12-21 (stage 7 from the stage 6 misses): AI_MISTAKES_KINDS = only these kinds (comma list); per kind, how many the map refused (a row) or took
        val onlyKinds = System.getenv("AI_MISTAKES_KINDS")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
        val perKind = java.util.TreeMap<String, IntArray>()
        try {
            for (dir in samples) {
                val m = File(dir, "map.jsonl").readLines().filter { it.isNotBlank() }
                val drawing = text(File(dir, "drawing.pdf")); val req = AiDrawing.request(user, drawing)
                val label = dir.parentFile.name + "/" + dir.name
                // the correct map must be accepted as it is
                val t0 = System.nanoTime()
                val (ok, closed) = run(req, m + List(6) { """{"map_done":true}""" })
                val slow = maxS != null && (System.nanoTime() - t0) / 1e9 > maxS; if (slow) heavy++
                val bad = ok.withIndex().firstOrNull { refused(it.value) }
                if (bad == null && closed) cleanOk++ else clean += "$label: line ${bad?.index?.plus(1)} ${m.getOrNull(bad?.index ?: -1)?.take(120)} -> ${bad?.value?.lineSequence()?.first()?.take(200) ?: "map ended after ${ok.size} of ${m.size} lines: ${ok.lastOrNull()?.lineSequence()?.first()?.take(200)}"}"
                val all = m + List(6) { """{"map_done":true}""" }
                val right = rightTurns(last!!.prompts, all, bad != null, closed); if (right.isEmpty()) continue
                right.forEach { (sp, line) -> turn(label, "right", sp, line) }
                // the task turns: each task is its own fresh conversation with only its tool
                val full = Full(all); val h = AiLoopTest.Host(emptyList())
                try { if (AiMap(full, h, null).run(req, "s", "", { "" }) !is AiAgent.Outcome.Done) taskFail++ } catch (e: Throwable) { taskFail++ }
                finally { h.bodies.forEach { SsNative.free(it.mesh) } }
                full.tasks.forEach { (sp, a) -> turn(label, "task", sp, a) }
                val objs = m.map { JSONObject(it) }
                for (k in m.indices) {
                    if (slow) break
                    if (!m[k].startsWith("{\"name\"")) continue   // calc lines stay as they are
                    for ((kind, mistake) in mistakes(objs, k, drawing)) {
                        if (onlyKinds != null && kind !in onlyKinds) continue
                        val pk = perKind.getOrPut(kind) { IntArray(2) }
                        val r = replies(req, m.subList(0, k) + mistake + m[k])
                        if (r.size < k + 2 || !refused(r[k]) || refused(r[k + 1])) { notRefused++; pk[1]++; continue }
                        pk[0]++
                        turn(label, "fix:$kind", last!!.prompts[k + 1], m[k])
                        ex.write(JSONObject().put("sample", label).put("kind", kind).put("k", k).put("mistake", mistake)
                            .put("check", r[k].removePrefix(SAME).substringBefore("\nParts:")).put("fix", m[k]).toString()); ex.write("\n"); n++
                    }
                }
            }
            // the user guide's "how do I ..." sections (owner 2026-12-04): a question, the section it loads, the steps as the answer.
            // Every tenth section is held out (eval). The question's own system: the head, no tools, the chosen section.
            val skills = AiSkills.fromDir(File(root, "app/src/debug/assets/ai/skills"))
            for (g in AiSkills.trainable(skills).filter { it.name.startsWith("guide-") && !noGuide }) {   // never the CS-4L60 exam answer
                val title = g.body.lines().first { it.startsWith("# ") }.removePrefix("# ").trim()
                val steps = g.body.substringAfter("# $title\n").substringBefore("\nGemma's tool for this").trim()
                for (q in listOf("How do I use $title?", "How can I do \"$title\" in SolidSketch?", "ازاي أعمل $title؟")) {
                    val c = AiSkills.choose(skills, q, emptyList(), 2000)
                    if (c.skills.none { it.name == g.name }) continue
                    val sys = AiAgent.systemFor(emptySet()) + AiSkills.promptBlock(AiSkills.Choice(listOf(g), ""))
                    val split = if (Math.floorMod(g.name.hashCode(), 10) == 0) "eval" else "train"
                    val h = Integer.toHexString(sys.hashCode()); systems[h] = sys
                    turns.write(JSONObject().put("sample", g.name).put("split", split).put("kind", "howto").put("sys", h).put("prompt", q)
                        .put("answer", JSONObject().put("answer", steps).toString()).toString()); turns.write("\n")
                }
            }
        } finally { ex.close(); turns.close()
            File(outDir, "systems.json").writeText(JSONObject(systems as Map<*, *>).toString()) }
        File(outDir, "clean_maps.txt").writeText("${samples.size} factory maps, $cleanOk accepted as they are\n" + clean.joinToString("\n", postfix = "\n"))
        perKind.forEach { (kk, v) -> println("KIND $kk: refused (a row) ${v[0]}, taken by the map ${v[1]}") }
        println("synthetic mistake -> fix: $n examples, $notRefused injected lines not refused; clean maps $cleanOk/${samples.size}, task runs failed $taskFail; heavy (no mistake turns) $heavy")
        assertTrue("no factory maps under $dirArg", samples.isNotEmpty())
    }
}

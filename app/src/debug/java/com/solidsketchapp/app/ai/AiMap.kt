package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Owner 2026-12-04, standing principle "Map, then task by task" (docs/ai/AI-IDEAS-PLAN.md), for every drawing request:
 *  1. Map: the model reads the drawing (in pages of [PAGE] characters) and writes the task map one task per answer,
 *     {"map":"<task>","main":"<main task>","call":{<one tool line>}}; a later task names the body an earlier one made by
 *     its id (T1, T2, ...). Every number must be on the drawing, minus one, or a calc result (never guessed or computed in
 *     the head); {"ask":"..."} when a value is missing. The map is kept in plan.json, not in the context.
 *  2. One task at a time: a fresh conversation per task that gets only that task and a one-line map summary.
 *  3. The code checks each call against the map before the task is marked done ("T3 web: x0 map -13, yours -12").
 *  4. A stopped request resumes from plan.json (done tasks whose bodies still exist are not redone).
 *  5. Final check: every task done and the drawing's body count. */
class AiMap(private val model: Talk, private val host: AiAgent.Host, private val file: File?) {
    /** The model's side: [open] a conversation with a system prompt, [send] a turn, [close] it. */
    interface Talk { fun open(id: String, system: String); fun send(id: String, text: String): String; fun close(id: String) }

    class Task(val id: String, val name: String, val main: String, val call: JSONObject) {
        var done = false; var body: String? = null
        fun json(): JSONObject = JSONObject().put("id", id).put("task", name).put("main", main).put("call", call).put("done", done).put("body", body ?: JSONObject.NULL)
    }

    val tasks = ArrayList<Task>()
    /** Trace lines (map turns, checks), for the logs. */
    val log = ArrayList<String>()

    companion object {
        const val PAGE = 1500
        const val MAP_TURNS = 60
        const val TASK_TRIES = 2
        const val SYSTEM = "You are the PLANNER of SolidSketch, a CAD app (mm, Z up, ground z = 0). You read a drawing and write its task map, " +
            "one task per answer, ONE line of JSON:\n" +
            "- {\"map\":\"<short task name>\",\"main\":\"<main task it belongs to>\",\"call\":{<the one tool call that does it>}}\n" +
            "- {\"tool\":\"calc\",\"expr\":\"...\"} for ANY value you would work out; copy its Result number into the next task\n" +
            "- {\"map_done\":true} after the last task of the drawing text you were given\n" +
            "- {\"ask\":\"<question>\"} when a value the part needs is not on the drawing (never guess)\n" +
            "Tasks are numbered T1, T2, ... in order; a call names the body an earlier task made by that task's id (\"target\":\"T1\").\n" +
            "Main tasks first, each split into small tasks with their own numbers and position. Copy the drawing's numbers exactly.\n"
        val REGEX: String = (AiCommands.TOOL_LINES.map { "\\{\"map\":\"[^\"\\\\\\n]{1,60}\",\"main\":\"[^\"\\\\\\n]{1,60}\",\"call\":$it\\}" } +
            listOf("\\{\"tool\":\"calc\",\"expr\":\"[-+*/^(). 0-9a-z×]{1,120}\"\\}", "\\{\"map_done\":true\\}", "\\{\"ask\":\"[^\"\\\\\\n]{1,400}\"\\}"))
            .joinToString("|", "(", ")")
        fun systemPrompt(): String = SYSTEM + "Tools for \"call\":\n" + AiAgent.TOOLS.filter { it.name != "listBodies" && it.name != "calc" }
            .joinToString("") { "- ${it.name}(${it.args}): ${it.what}\n" }

        /** The grammar for a conversation with [system]: the map lines, the command lines, or none. */
        fun regexFor(system: String?): String? = when {
            system == null -> null
            system.startsWith(SYSTEM) -> REGEX
            system.startsWith(AiAgent.SYSTEM_PROMPT) -> AiCommands.REGEX
            else -> null
        }

        /** A drawing request (AiDrawing.request) goes through the map. */
        fun applies(task: String) = task.contains("\nDrawing text:\n")

        private val NUM = Regex("-?\\d+(?:\\.\\d+)?")
        /** Numbers a map call may use without a calc: small constants of the tools (none, centre, quarter turns). */
        /** A feature tool is mapped only when the drawing names that feature. */
        private val FEATURE_WORDS = mapOf(
            "chamfer" to ("chamfer" to Regex("chamfer", RegexOption.IGNORE_CASE)),
            "thread" to ("thread" to Regex("thread|\\bM\\d", RegexOption.IGNORE_CASE)),
            "hexBolt" to ("bolt" to Regex("bolt", RegexOption.IGNORE_CASE)),
            "hexNut" to ("nut" to Regex("\\bnut", RegexOption.IGNORE_CASE)),
            "subtractKeep" to ("nut" to Regex("\\bnut", RegexOption.IGNORE_CASE)),
            "shell" to ("shell or wall" to Regex("shell|wall", RegexOption.IGNORE_CASE)),
            "keyway" to ("keyway" to Regex("key\\s?way", RegexOption.IGNORE_CASE)),
            "holeCircle" to ("hole circle (PCD)" to Regex("PCD|bolt circle|equally spaced", RegexOption.IGNORE_CASE)),
            "createSphere" to ("sphere" to Regex("sphere|ball|\\bSR", RegexOption.IGNORE_CASE)),
            "createPrism" to ("hexagon or prism" to Regex("hex|prism|across flats", RegexOption.IGNORE_CASE)))
        private val FREE = setOf(0.0, 90.0, 180.0, 270.0, 360.0, 45.0, 30.0, 1.0, 2.0)
    }

    private val known = HashSet<Double>()
    private var drawing = ""
    private fun learn(text: String) { for (m in NUM.findAll(text)) m.value.toDoubleOrNull()?.let { known += Math.round(it * 1000) / 1000.0 } }
    private fun isKnown(v: Double): Boolean { val r = Math.round(v * 1000) / 1000.0; return r in FREE || r in known || -r in known }

    /** Runs [request] (an AiDrawing.request text) for agent session [sid] with [skills] (the skills block). */
    fun run(request: String, sid: String, skills: String, bodies: () -> String): AiAgent.Outcome {
        val steps = ArrayList<AiAgent.Step>()
        val user = request.substringBefore("\nDrawing text:\n"); val page = request.substringAfter("\nDrawing text:\n")
        learn(request); drawing = page
        if (!resume()) {
            mapPhase(user, page, sid, skills)?.let { return it }
        }
        for (t in tasks) {
            if (t.done) continue
            val r = taskPhase(t, sid, skills, bodies, steps)
            if (r != null) return AiAgent.Outcome.Failed(r, steps)
        }
        // final check: every task done, the drawing's body count
        val want = wantBodies()
        val have = Regex("\"([^\"]+)\": ").findAll(host.exec(AiAgent.Call.ListBodies)).count()
        if (want != null && have != want) return AiAgent.Outcome.Failed("final check: $have bodies, the drawing says $want", steps)
        log += "final check passed: ${tasks.size} tasks, $have bodies"
        return AiAgent.Outcome.Done("Done: ${tasks.size} tasks, all checked (${tasks.joinToString(", ") { it.name }}).", steps)
    }

    /** The map conversation; null when the map is complete, else the outcome (a question or a failure). */
    private fun mapPhase(user: String, page: String, sid: String, skills: String): AiAgent.Outcome? {
        val pages = page.chunked(PAGE).ifEmpty { listOf("") }
        val ms = "$sid-map"
        model.open(ms, systemPrompt() + skills)
        try {
            var p = 0
            var msg = "$user\nDrawing text (part 1 of ${pages.size}):\n${pages[0]}\nWrite the map: first task T1."
            var bad = 0; var same = 0; var lastBad = ""
            for (turn in 0 until MAP_TURNS) {
                val said = model.send(ms, msg)
                log += "map> $said"
                val o = try { JSONObject(said.substring(said.indexOf('{'), said.lastIndexOf('}') + 1)) } catch (e: Exception) { null }
                msg = when {
                    o == null -> { bad++; "Map error: write one line of JSON (a map line, calc, map_done or ask)." }
                    o.has("ask") -> return AiAgent.Outcome.Done(o.getString("ask"), emptyList())
                    o.optString("tool") == "calc" -> try { "Result: " + AiCalc.result(o.getString("expr")).also { learn(it.substringAfter("=")) } }
                        catch (e: Exception) { bad++; "Tool error: calc: ${e.message}" }
                    o.optBoolean("map_done") -> {
                        if (++p < pages.size) "Drawing text (part ${p + 1} of ${pages.size}):\n${pages[p]}\nAdd its tasks (next T${tasks.size + 1}), then {\"map_done\":true}."
                        else if (tasks.isEmpty()) { bad++; "Map error: the map has no task yet; write T1." }
                        else mapLeftover()?.let { bad++; "Map error: $it" } ?: run { save(); log += "map done: ${tasks.size} tasks"; return null }
                    }
                    o.has("map") && o.has("call") -> {
                        val e = addTask(o)
                        if (e == null) { bad = 0; "Added T${tasks.size} (${tasks.last().name}). Next task T${tasks.size + 1}, or {\"map_done\":true} after the last one." }
                        // loop map-5 (flange-001 wrote the refused chamfer 3 times): a feature the drawing does not name is
                        // dropped, not an error to repeat
                        else if (e.startsWith("SKIP:")) "Not added: ${e.removePrefix("SKIP:")}. Next task T${tasks.size + 1}, or {\"map_done\":true} if every feature of the drawing has its task."
                        else { bad++; "Map error: $e. Write that task again." }
                    }
                    else -> { bad++; "Map error: write a map line, calc, map_done or ask." }
                }
                // loop map-4 (flange-001: two chamfer refusals, then a refused map_done ended the map): only the SAME refused
                // answer 3 times in a row ends it; different refused answers mean the model is working through the refusals
                if (msg.startsWith("Map error") || msg.startsWith("Tool error")) { same = if (said.trim() == lastBad) same + 1 else 1; lastBad = said.trim() } else same = 0
                if (same >= 3) return AiAgent.Outcome.Failed("map: the same refused answer 3 times; last: $msg", emptyList())
            }
            return AiAgent.Outcome.Failed("map: more than $MAP_TURNS turns", emptyList())
        } finally { model.close(ms) }
    }

    /** Checks and adds a map line; the reason when it is refused. */
    private fun addTask(o: JSONObject): String? {
        val call = o.getJSONObject("call")
        // loop map-2 (bushing-001: combine T1 with "T2 T3", the holes on T1)
        if (call.optString("tool") == "combine" && call.optString("with").trim().contains(Regex("[\\s,]"))) {
            val ws = call.getString("with").split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
            return if (ws.all { Regex("^T\\d+$").matches(it) } && ws.all { root(it) == root(call.optString("target")) })
                "${ws.joinToString(" and ")} changed ${root(call.optString("target"))}'s body itself and made no new body; there is nothing to join. If every feature of the drawing has its task, answer {\"map_done\":true}"
            else "\"with\" names ONE body: write one combine per body"
        }
        // loop map-2 (flange-001 added chamfers, a thread and a hex bolt the drawing does not have)
        FEATURE_WORDS[call.optString("tool")]?.let { (word, re) -> if (!re.containsMatchIn(drawing))
            return "SKIP:the drawing names no $word, so that task is not added (map only the features the drawing lists)" }
        for (k in listOf("target", "with", "body")) if (call.has(k)) {
            val r = call.getString(k); val m = Regex("^T(\\d+)$").find(r) ?: return "\"$k\" must name an earlier task's body by its id (T1, T2, ...)"
            if (m.groupValues[1].toInt() !in 1..tasks.size) return "\"$k\":\"$r\" is not an earlier task (T1..T${tasks.size})"
        }
        if (call.optString("tool") == "combine") {
            val t = root(call.getString("target")); val w = root(call.getString("with"))
            if (t == w) { val ch = call.getString(if (call.getString("with") != t) "with" else "target")
                return "$ch changed $t's body itself and made no new body; there is nothing to join. If every feature of the drawing has its task, answer {\"map_done\":true}" }
        }
        val p = AiAgent.validate(call.toString())
        if (p !is AiAgent.Parsed.Tool) return (p as? AiAgent.Parsed.Invalid)?.error ?: "the call is not a tool call"
        AiAgent.roundAsBox(p.call, AiAgent.diameters(drawing))?.let { return it }
        // loop 2026-12-04 (flange-001: "Bore Ø17 through disc and hub" mapped as depth 20)
        if (p.call is AiAgent.Call.Hole && p.call.depth > 0) {
            val d = AiCommands.f(p.call.d)
            drawing.lines().firstOrNull { Regex("[ØΦ⌀]\\s*${Regex.escape(d)}(?![\\d.])").containsMatchIn(it) && it.contains("through", true) }
                ?.let { return "the drawing says \"${it.trim()}\": a through hole has depth 0 (through the whole body)" }
        }
        // loop 2026-12-04 (flange-001 ended the map with delete T3, the part itself)
        if (call.optString("tool") == "delete") { val r = root(call.getString("body"))
            if (tasks.any { it.call.optString("tool") != "delete" && root(it.id) == r && it.id != r }) return "$r is the part this map builds; deleting it removes the part. If every feature of the drawing has its task, answer {\"map_done\":true}" }
        val bad = numbers(call).filter { !isKnown(it) }
        if (bad.isNotEmpty()) return "${bad.joinToString { AiCommands.f(it) }} ${if (bad.size == 1) "is" else "are"} not on the drawing: copy the drawing's number, or calc it first"
        tasks += Task("T${tasks.size + 1}", o.getString("map"), o.getString("main"), call)
        return null
    }

    /** The drawing's body count: "One body" / "2 bodies", else the rows of its parts list (one numbered row per body:
     *  loop map-3, flange-001 states no count). */
    private fun wantBodies(): Int? {
        Regex("\\b(One|one|\\d+) bod(y|ies)\\b").find(drawing)?.groupValues?.get(1)?.let { return if (it.equals("one", true)) 1 else it.toInt() }
        val lines = drawing.lines().map { it.replace(Regex("^p\\d+ \\([\\d.]+,[\\d.]+\\): "), "").trim() }
        val head = lines.indexOfFirst { Regex("^N\\s+Part").containsMatchIn(it) }
        if (head < 0) return null
        var n = 0
        for (l in lines.drop(head + 1)) { if (Regex("^${n + 1}\\s+\\S").containsMatchIn(l)) n++ else break }
        return n.takeIf { it > 0 }
    }

    /** Loop map-2 (flange-001: the bore was a new cylinder that no task cut away): at map_done, the bodies the map leaves
     *  against the drawing's body count; the refusal names the bodies no task joins or cuts. */
    private fun mapLeftover(): String? {
        val want = wantBodies() ?: return null
        val alive = LinkedHashSet<String>()
        for (t in tasks) { val c = t.call; val tool = c.optString("tool")
            when {
                tool == "combine" -> c.optString("with").split(Regex("[\\s,]+")).forEach { alive.remove(root(it)) }
                tool == "delete" -> alive.remove(root(c.optString("body")))
                !c.has("body") && !c.has("target") && tool != "calc" && tool != "listBodies" -> alive += t.id
            } }
        if (alive.size == want) return null
        val names = alive.joinToString { id -> "$id (${tasks.first { it.id == id }.name})" }
        val a = alive.toList()
        return if (alive.size > want) "the map leaves ${alive.size} bodies ($names) but the drawing has $want: add the combine that joins or cuts each extra body, " +
            "e.g. {\"map\":\"...\",\"main\":\"...\",\"call\":{\"tool\":\"combine\",\"op\":\"subtract or union\",\"target\":\"${a[0]}\",\"with\":\"${a[1]}\"}} (next T${tasks.size + 1}), then {\"map_done\":true}"
        else "the map leaves ${alive.size} bodies but the drawing has $want: add the missing body's task (next T${tasks.size + 1})"
    }

    /** The task that made the body task [id] works on (a hole, move or combine on T1 works on T1's body). */
    private fun root(id: String): String {
        val c = tasks.firstOrNull { it.id == id }?.call ?: return id
        val r = c.optString("body").ifEmpty { if (c.optString("tool") == "combine") c.optString("target") else "" }
        return if (r.isEmpty() || r == id) id else root(r)
    }

    private fun numbers(o: Any?): List<Double> = when (o) {
        is JSONObject -> o.keys().asSequence().filter { it != "tool" }.flatMap { numbers(o.get(it)).asSequence() }.toList()
        is JSONArray -> (0 until o.length()).flatMap { numbers(o.get(it)) }
        is Number -> listOf(o.toDouble())
        else -> emptyList()
    }

    /** [t]'s call with task ids turned into body names. */
    private fun resolved(t: Task): JSONObject {
        val c = JSONObject(t.call.toString())
        for (k in listOf("target", "with", "body")) if (c.has(k)) {
            val ref = tasks.firstOrNull { it.id == c.getString(k) }
            c.put(k, ref?.body ?: c.getString(k))
        }
        return c
    }

    /** The first differences between the map's call [want] and the model's [got] ("x0 map -13, yours -12"), or "". */
    private fun differ(want: JSONObject, got: AiAgent.Call): String {
        val g = JSONObject(AiFactory.json(got)); val w = JSONObject(AiFactory.json((AiAgent.validate(want.toString()) as AiAgent.Parsed.Tool).call))
        if (g.optString("tool") != w.optString("tool")) return "the map says ${w.optString("tool")}, yours is ${g.optString("tool")}"
        val out = ArrayList<String>()
        for (k in w.keys()) {
            val a = w.get(k); val b = g.opt(k)
            val same = if (a is Number && b is Number) Math.abs(a.toDouble() - b.toDouble()) < 1e-6 else a.toString().equals(b?.toString(), true)
            if (!same) out += "$k map ${a}, yours ${b ?: "missing"}"
        }
        return out.take(3).joinToString("; ")
    }

    /** One task in its own conversation; null when done and checked, else why it failed. */
    private fun taskPhase(t: Task, sid: String, skills: String, bodies: () -> String, steps: ArrayList<AiAgent.Step>): String? {
        val want = resolved(t)
        val summary = "Map: " + tasks.joinToString(", ") { "${it.id} ${it.name}" + (if (it.done) " ✓" else if (it === t) " ← now" else "") }
        val ts = "$sid-${t.id}"
        var lastWhy = ""
        for (attempt in 1..TASK_TRIES) {
            model.open(ts, AiAgent.SYSTEM_PROMPT + skills)
            try {
                val checked = object : AiAgent.Host {
                    override fun beginChange() = host.beginChange()
                    override fun exec(call: AiAgent.Call): String {
                        if (!call.changes) return host.exec(call)
                        if (t.done) error("${t.id} is done; answer {\"answer\":\"${t.id} done\"}")
                        val d = differ(want, call)
                        if (d.isNotEmpty()) { log += "check ${t.id}: $d"; error("${t.id} ${t.name}: $d. Use the map's call") }
                        val r = host.exec(call)
                        t.done = true
                        t.body = Regex("created \"([^\"]+)\"").find(r)?.groupValues?.get(1) ?: want.optString("target").ifEmpty { want.optString("body") }.ifEmpty { null }
                        save(); log += "done ${t.id} ${t.name} -> ${t.body}"
                        return r
                    }
                }
                val first = bodies().let { if (it.isEmpty()) "" else "$it\n" } + summary + "\nTask ${t.id} (${t.name}, part of ${t.main}): " + want.toString() +
                    "\nDo only this task now: that one tool call (calc first if a value needs a sum), then {\"answer\":\"${t.id} done\"}."
                val out = AiAgent.run(first, { model.send(ts, it) }, checked, 4)
                steps += out.steps
                if (t.done) return null
                lastWhy = when (out) { is AiAgent.Outcome.Failed -> out.error; is AiAgent.Outcome.Done -> "answered \"${out.answer.take(80)}\" before the call" }
            } finally { model.close(ts) }
        }
        return "${t.id} ${t.name} not done after $TASK_TRIES tries: $lastWhy"
    }

    private fun save() {
        val f = file ?: return
        val o = JSONObject().put("tasks", JSONArray(tasks.map { it.json() }))
        f.parentFile?.mkdirs(); val tmp = File(f.path + ".part"); tmp.writeText(o.toString(1)); tmp.renameTo(f)
    }

    /** The map from plan.json when its done tasks' bodies still exist; false = write a new map. */
    private fun resume(): Boolean {
        val f = file ?: return false
        if (!f.isFile) return false
        return try {
            val a = JSONObject(f.readText()).getJSONArray("tasks")
            val list = (0 until a.length()).map { val o = a.getJSONObject(it)
                Task(o.getString("id"), o.getString("task"), o.getString("main"), o.getJSONObject("call")).also { t -> t.done = o.optBoolean("done"); t.body = o.optString("body").takeIf { b -> b.isNotEmpty() && b != "null" } } }
            val names = host.exec(AiAgent.Call.ListBodies)
            if (list.none { it.done } || list.filter { it.done }.any { it.body != null && !names.contains("\"${it.body}\"") }) { f.delete(); false }
            else { tasks.clear(); tasks += list; log += "resumed: ${list.count { it.done }} of ${list.size} done"; true }
        } catch (e: Exception) { f.delete(); false }
    }
}

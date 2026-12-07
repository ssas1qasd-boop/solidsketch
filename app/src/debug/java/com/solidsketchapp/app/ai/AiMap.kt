package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Owner 2026-12-04, standing principle "Map, then task by task" (docs/ai/AI-IDEAS-PLAN.md), with fixed ids and frames
 *  (docs/ai/ID-FRAMES.md), for every drawing request:
 *  1. Map: the model reads the drawing (in pages of [PAGE] characters) and writes the task map one task per answer:
 *     {"name":"web 1","on":"","after":"T1","row":0,"frame":{"in":"G1","at":[x,y,z],"axis":[ax,ay,az],"deg":a},
 *     "call":{<one tool line, local values, bodies named by part ids>}}. The model never writes an id (plan item 8): the
 *     code gives the task id (T2, or G1's next sub-task T1.2) and the part id by type (W1), replies with them and lists
 *     the parts that exist, so the model only picks a target or parent from that list. A group task has no call;
 *     {"name":"...","frame":{...},"repeat":"G1"} copies group G1 and its sub-tasks with the next free ids. Every number must be on the drawing, minus one, or a calc result (never guessed or worked out in
 *     the head); {"ask":"..."} when a value is missing. The map is kept in plan.json, not in the context.
 *  2. One task at a time: a fresh conversation per task that gets only that task (local values) and a one-line map summary.
 *  3. The code checks each call against the map in the id's own frame ("W1 x0 map -13, yours -12"), then turns it into
 *     world positions (the model never adds or turns numbers).
 *  4. A stopped request resumes from plan.json (done tasks whose bodies still exist are not redone).
 *  5. Final check: every task done and the drawing's body count. */
class AiMap(private val model: Talk, private val host: AiAgent.Host, private val file: File?) {
    /** The model's side: [open] a conversation with a system prompt, [send] a turn, [close] it. */
    interface Talk { fun open(id: String, system: String); fun send(id: String, text: String): String; fun close(id: String)
        /** Owner 2026-12-06 23:30: the turn after a repeat is sampled warm (not greedy) so it can leave the loop. */
        fun openHot(id: String, system: String) = open(id, system) }

    /** A map task: [id] T1 / T1.2, [ref] the part or feature id it makes (J1, H1, THROW1), [on] the part it acts on,
     *  [after] the task that must be done first, [row] the parts-list row or balloon (0 = none), [frame] its frame,
     *  [call] its tool call in local values (null for a group), [body] the app's body name once built. */
    class Task(val id: String, val ref: String, val name: String, val on: String, val after: String, val row: Int,
               val frame: AiFrame, val call: JSONObject?) {
        var done = false; var body: String? = null
        fun json(): JSONObject = JSONObject().put("task", id).put("ref", ref).put("name", name).put("on", on).put("after", after).put("row", row)
            .put("frame", frame.json()).put("call", call ?: JSONObject.NULL).put("done", done).put("body", body ?: JSONObject.NULL)
        companion object {
            fun of(o: JSONObject) = Task(o.getString("task"), o.getString("ref"), o.getString("name"), o.optString("on"), o.optString("after"),
                o.optInt("row"), AiFrame.parse(o.optJSONObject("frame")), o.optJSONObject("call")).also { t ->
                t.done = o.optBoolean("done"); t.body = o.optString("body").takeIf { b -> b.isNotEmpty() && b != "null" } }
        }
    }

    val tasks = ArrayList<Task>()
    /** Trace lines (map turns, checks), for the logs. */
    val log = ArrayList<String>()

    companion object {
        private val TITLE_SIZE = Regex("(?<![M\\d.])(\\d+(?:\\.\\d+)?)\\s*×\\s*(\\d+(?:\\.\\d+)?)\\s*×\\s*(\\d+(?:\\.\\d+)?)(?!\\s*[ØΦ⌀\\d])")
        /** Report fix 3 (stage 1 chat test, plate-212: "all checked" with 175 x 130 x 10 for the title's 165 × 135 × 5): one
         *  body must have the title's three sizes, in any order (± 0.15, the list prints one decimal). 460 of 460 one-body
         *  spot samples with such a title match. Null when it fits or there is nothing to compare. */
        fun sizeProblem(bodyList: String, title: String): String? {
            val t = TITLE_SIZE.find(title)?.groupValues?.drop(1)?.map { it.toDouble() } ?: return null; val want = t.sorted()
            val sizes = Regex("\"([^\"]+)\": ([\\d.]+) x ([\\d.]+) x ([\\d.]+) mm").findAll(bodyList).toList()
            if (sizes.size != 1) return null
            val m = sizes[0].groupValues; val got = m.drop(2).map { it.toDouble() }.sorted()
            if (want.zip(got).all { (a, b) -> Math.abs(a - b) <= 0.15 }) return null
            return "${m[1]} is ${m[2]} x ${m[3]} x ${m[4]} mm, the drawing's title says ${t.joinToString(" × ") { AiCommands.f(it) }}"
        }
        private val AXIS_SIZE = Regex("(\\d+(?:\\.\\d+)?)\\s*\\(([XYZ])\\)")
        private val BODY_SIZE = Regex("\"([^\"]+)\": ([\\d.]+) x ([\\d.]+) x ([\\d.]+) mm at x (-?[\\d.]+), y (-?[\\d.]+)")
        /** Owner 2026-12-06 23:30 (plate-205 "all checked" standing on its end, 21 x 35 x 130): the drawing's own size line
         *  ("Plate 130 × 35 × 21: length 130 (X), width 35 (Y), thickness 21 (Z)", the line that starts with the title's first
         *  word and names X, Y and Z) against the one body's extents per axis. 30 of 30 one-body spot plates match; feature
         *  lines (crank "Webs: 60 (X) × ...") are not checked. Null when it fits or there is nothing to compare. */
        fun axisProblem(bodyList: String, drawing: String): String? {
            val lines = drawing.lines().filter { it.isNotBlank() }; val w = lines.firstOrNull()?.trim()?.substringBefore(' ')?.lowercase() ?: return null
            // the line with X, Y and Z labels that also gives the title's a × b × c (or starts with the title's first word)
            val line = lines.firstOrNull { l -> AXIS_SIZE.findAll(l).map { it.groupValues[2] }.toSet() == setOf("X", "Y", "Z") && (TITLE_SIZE.containsMatchIn(l) || l.trim().lowercase().startsWith(w)) } ?: return null
            val want = AXIS_SIZE.findAll(line).associate { it.groupValues[2] to it.groupValues[1].toDouble() }
            val b = BODY_SIZE.findAll(bodyList).toList().singleOrNull()?.groupValues ?: return null
            val got = mapOf("X" to b[2].toDouble(), "Y" to b[3].toDouble(), "Z" to b[4].toDouble())
            if (want.all { (a, v) -> Math.abs(got.getValue(a) - v) <= 0.15 }) return null
            return "${b[1]} is ${b[2]} x ${b[3]} x ${b[4]} mm (X, Y, Z), the drawing says ${listOf("X", "Y", "Z").joinToString(", ") { "${AiCommands.f(want.getValue(it))} ($it)" }}"
        }
        /** Owner 2026-12-06 23:30: holes along Z that miss the one body (their x, y outside it, read both as world and as
         *  relative to the body's centre) cut nothing; the hole count of the done tasks then overstates what was made. */
        fun holesOffBody(bodyList: String, calls: List<JSONObject>): String? {
            val b = BODY_SIZE.findAll(bodyList).toList().singleOrNull()?.groupValues ?: return null
            val w = b[2].toDouble() / 2; val d = b[3].toDouble() / 2; val cx = b[5].toDouble(); val cy = b[6].toDouble()
            val holes = calls.filter { it.optString("tool") == "hole" && it.optString("axis", "z") == "z" }
            if (holes.isEmpty()) return null
            val off = holes.filter { h -> val x = h.optDouble("x"); val y = h.optDouble("y")
                !(Math.abs(x - cx) < w && Math.abs(y - cy) < d) && !(Math.abs(x) < w && Math.abs(y) < d) }
            if (off.isEmpty()) return null
            return "${off.size} of ${holes.size} holes (${off.joinToString("; ") { "Ø${AiCommands.f(it.optDouble("d"))} at x = ${AiCommands.f(it.optDouble("x"))}, y = ${AiCommands.f(it.optDouble("y"))}" }}) miss ${b[1]} (${b[2]} x ${b[3]} mm across)"
        }
        const val PAGE = 1500
        const val MAP_TURNS = 60
        /** Room kept for one map message (request, drawing part of PAGE characters, reply, parts, what is left). */
        const val MAP_MSG_CHARS = 3200
        /** The line between a map turn's fixed part (request, drawing part, calc results) and the reply to the last line. */
        const val HEAD_END = "—\n"
        /** The reply part of a map turn's message (tests and logs). */
        fun reply(prompt: String): String = if (prompt.contains("\n$HEAD_END")) prompt.substringAfter("\n$HEAD_END") else prompt
        /** Context (owner 2026-12-04): every map line and every task starts a fresh conversation; its whole prompt (system,
         *  skills, message) stays well under the phone NPU context, 4096 tokens until the phone value is measured: at most
         *  80 % of it at 2.5 characters per token (chat round 3: 8,192 tokens were full at about 20,000 characters). */
        const val CTX_TOKENS = 4096
        const val PROMPT_CHARS = CTX_TOKENS * 8 / 10 * 5 / 2
        const val TASK_TRIES = 2
        const val SYSTEM = "You are the PLANNER of SolidSketch, a CAD app (mm, Z up, ground z = 0). You read a drawing and write its task map, " +
            "one task per answer, ONE line of JSON:\n" +
            "- {\"name\":\"<what it is, e.g. disc>\",\"call\":{<the one tool call that does it>}}\n" +
            "  You never write ids: the app gives each task and part its id and replies with the list of parts (e.g. \"T1 PL1 plate\"). " +
            "A call names the part it acts on by an id FROM THAT LIST (\"body\":\"PL1\", \"target\":\"D1\").\n" +
            "- optional keys, in this order after name: \"on\":\"<part id it acts on>\", \"after\":\"<task id that must be done first>\", " +
            "\"row\":<parts-list row or balloon, 0 = none>, \"frame\":{\"in\":\"<parent id from the list, empty = world>\",\"at\":[x,y,z],\"axis\":[ax,ay,az],\"deg\":a}\n" +
            "- most parts need no group: every task has a call. ONLY when the drawing repeats a set of parts: a group line with no call " +
            "({\"name\":\"<set>\",\"frame\":{...}}), then its parts with \"frame\":{\"in\":\"<the group's id>\",...}; " +
            "the next copy is one line {\"name\":\"<set> 2\",\"frame\":{<its place from the drawing>},\"repeat\":\"<the group's id>\"}\n" +
            "- {\"tool\":\"calc\",\"expr\":\"...\"} for ANY value you would work out; copy its Result number into the next task\n" +
            "- {\"map_done\":true} after the last task of the drawing text you were given\n" +
            "- {\"ask\":\"<question>\"} when a value the part needs is not on the drawing (never guess)\n" +
            "Frames: write each part's numbers in its OWN frame (its frame's origin and axis), copied from the drawing; the app turns them " +
            "into world positions. A feature's frame is the part it acts on unless you give one.\n"
        private const val N = "-?\\d{1,5}(?:\\.\\d{1,3})?"
        private const val TID = "T\\d{1,3}(?:\\.\\d{1,3}){0,3}"
        private const val RID = "[A-Z]{1,6}\\d{1,3}"
        private const val FRAME = "\\{\"in\":\"(?:$RID)?\",\"at\":\\[$N,$N,$N\\],\"axis\":\\[$N,$N,$N\\],\"deg\":$N\\}"
        private const val HEAD = "\\{\"name\":\"[^\"\\\\\\n]{1,60}\"(?:,\"on\":\"(?:$RID)?\")?(?:,\"after\":\"(?:$TID)?\")?(?:,\"row\":\\d{1,3})?(?:,\"frame\":$FRAME)?"
        val REGEX: String = (AiCommands.TOOL_LINES.map { "$HEAD,\"call\":$it\\}" } +
            listOf("$HEAD,\"repeat\":\"$RID\"\\}", "$HEAD\\}", "\\{\"tool\":\"calc\",\"expr\":\"[-+*/^(). 0-9a-z×]{1,120}\"\\}", "\\{\"map_done\":true\\}", "\\{\"ask\":\"[^\"\\\\\\n]{1,400}\"\\}"))
            .joinToString("|", "(", ")")
        fun systemPrompt(): String = SYSTEM + "Tools for \"call\":\n" + AiAgent.TOOLS.filter { it.name != "listBodies" && it.name != "calc" }
            .joinToString("") { "- ${it.name}(${it.args}): ${it.what}\n" }

        /** The grammar for a conversation with [system]: the map lines, the command lines, or none. */
        fun regexFor(system: String?): String? = when {
            system == null -> null
            system.startsWith(SYSTEM) -> REGEX
            system.startsWith(AiAgent.SYSTEM_HEAD) -> AiCommands.REGEX
            else -> null
        }

        /** A drawing request (AiDrawing.request) goes through the map. */
        fun applies(task: String) = task.contains("\nDrawing text:\n")

        private val NUM = Regex("-?\\d+(?:\\.\\d+)?")
        private val TASK_ID = Regex("^$TID$"); private val REF_ID = Regex("^([A-Z]{1,6})(\\d{1,3})$")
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
            "fillet" to ("fillet or round" to Regex("fillet|round|\\bR\\d", RegexOption.IGNORE_CASE)),
            "createPrism" to ("hexagon or prism" to Regex("hex|prism|across flats", RegexOption.IGNORE_CASE)))
        /** Numbers a map line may use without a calc: small constants of the tools (none, centre, quarter turns, axes). */
        private val FREE = setOf(0.0, 90.0, 180.0, 270.0, 360.0, 45.0, 30.0, 1.0, 2.0)
        private val BODY_KEYS = listOf("target", "with", "body")
        /** Drawing words that need a tool in the map (loop map-12). */
        private val REQUIRED = listOf(Regex("threaded by the bolt|nut minus bolt", RegexOption.IGNORE_CASE) to "subtractKeep",
            Regex("key\\s?way", RegexOption.IGNORE_CASE) to "keyway", Regex("equally spaced|\\bPCD\\b", RegexOption.IGNORE_CASE) to "holeCircle")
        /** Words of a drawing that repeats a set of parts (groups are only for those). */
        private val REPEATED = Regex("\\b(throw|set|group|unit) [2-9]\\b|\\b(two|three|four|five|six|[2-9]) (identical|equal|same) |\\brepeat|\\bsame as\\b|\\bidentical\\b|\\b(two|three|four|[2-9]) throws\\b", RegexOption.IGNORE_CASE)
        /** The id type of a feature or change, for ids the app gives. */
        private val TOOL_PREFIX = mapOf("hole" to "H", "holeCircle" to "HC", "keyway" to "K", "chamfer" to "C", "thread" to "TH",
            "combine" to "U", "subtractKeep" to "U", "shell" to "SH", "delete" to "X")
        /** The id type of a new part, from the words of its name (ID-FRAMES.md); X when none fits. */
        private val NAME_PREFIX = listOf("journal" to "J", "pin" to "P", "web" to "W", "counterbore" to "CB", "bore" to "B", "hub" to "HB",
            "disc" to "D", "disk" to "D", "plate" to "PL", "bush" to "BU", "bolt" to "BT", "nut" to "N", "flange" to "F", "block" to "BL",
            "base" to "BL", "upright" to "BL", "shaft" to "S", "step" to "S", "keyway" to "K", "hole" to "H", "chamfer" to "C", "thread" to "TH")
        fun prefixFor(name: String, call: JSONObject?): String {
            if (call == null) return "G"
            val tool = call.optString("tool")
            // a join, cut or delete is a change, whatever it is called
            if (tool in setOf("combine", "subtractKeep", "delete", "shell")) return TOOL_PREFIX.getValue(tool)
            // the word that comes first in the name ("bore and counterbore" is a bore)
            val n = name.lowercase()
            NAME_PREFIX.mapNotNull { (w, pre) -> n.indexOf(w).takeIf { it >= 0 }?.let { Triple(it, -w.length, pre) } }
                .minWithOrNull(compareBy({ it.first }, { it.second }))?.let { return it.third }
            return TOOL_PREFIX[tool] ?: "X"
        }
    }

    private val known = HashSet<Double>()
    /** The numbers of the map's calc lines and their results (they use drawing numbers too: "100/2"). */
    private val calcNumbers = ArrayList<Double>()
    private var drawing = ""
    private fun learn(text: String) { for (m in NUM.findAll(text)) m.value.toDoubleOrNull()?.let { known += Math.round(it * 1000) / 1000.0 } }
    private fun isKnown(v: Double): Boolean { val r = Math.round(v * 1000) / 1000.0; return r in FREE || -r in FREE || r in known || -r in known }

    private fun task(ref: String) = tasks.firstOrNull { it.ref == ref }
    private val mirrorAsked = HashSet<String>()   // same-feature keys already refused once (report fix 1)
    private var autoNote = ""
    private fun frames(): Map<String, AiFrame> = tasks.associate { it.ref to it.frame }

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
        sizeProblem(host.exec(AiAgent.Call.ListBodies), drawing.lines().firstOrNull { it.isNotBlank() }.orEmpty())?.let { return AiAgent.Outcome.Failed("final check: $it", steps) }
        val listed = host.exec(AiAgent.Call.ListBodies)
        axisProblem(listed, drawing)?.let { return AiAgent.Outcome.Failed("final check: $it", steps) }
        holesOffBody(listed, tasks.filter { it.done }.mapNotNull { it.call })?.let { return AiAgent.Outcome.Failed("final check: $it", steps) }
        // plan item 11: the count of holes / features per Ø of the done tasks against the drawing
        countProblem(tasks.filter { it.done }.mapNotNull { it.call })?.let { return AiAgent.Outcome.Failed("final check: ${it.substringBefore(":")}", steps) }
        log += "final check passed: ${tasks.size} tasks, $have bodies"
        return AiAgent.Outcome.Done("Done: ${tasks.size} tasks, all checked (${tasks.joinToString(", ") { "${it.id} ${it.ref} ${it.name}" }}).", steps)
    }

    /** The map conversation; null when the map is complete, else the outcome (a question or a failure). */
    private fun mapPhase(user: String, page: String, sid: String, skills: String): AiAgent.Outcome? {
        val pages = page.chunked(PAGE).ifEmpty { listOf("") }
        val ms = "$sid-map"
        val base = systemPrompt()
        // only the skills that fit beside the map's grammar and one message (learned rules first, then the part's recipe)
        val system = base + fitSkills(skills, PROMPT_CHARS - base.length - MAP_MSG_CHARS, listOf("learned-rules", "recipe-"))
        run {
            var p = 0
            // plan item 11: the code drafts the skeleton (the drawing's lines with a Ø, a size or a named feature); the model
            // writes a task for each, in order, and does not invent others
            val sk = skeleton()
            var msg = (if (sk.isEmpty()) "" else "Features of the drawing (one or more tasks each, no others): ${sk.joinToString("; ") { "${it.first} ${it.second}" }}\n") +
                "Write the map: the first task's line."
            var same = 0; var lastBad = ""; var rep = 0; var lastSaid = ""
            // owner 2026-12-06 23:30: refused answers counted over the whole map (A B A B loops); a warm turn after a repeat
            val refusedTimes = HashMap<String, Int>(); var roundHinted = false; var hot = false
            val calcLog = ArrayList<String>()
            for (turn in 0 until MAP_TURNS) {
                // context (owner 2026-12-04, principle item 2): every map line is a fresh conversation with only the request,
                // this part of the drawing, the calc results, and the last reply (with the parts so far and what is left)
                val head = "$user\nDrawing text (part ${p + 1} of ${pages.size}):\n${pages[p]}\n" +
                    (if (calcLog.isEmpty()) "" else "Calc results: ${calcLog.takeLast(4).joinToString("; ") { it.takeLast(60) }}\n") + HEAD_END
                val prompt = head + msg
                log += "context map turn ${turn + 1}: ${system.length + prompt.length} chars, about ${(system.length + prompt.length) * 2 / 5} tokens"
                if (hot) model.openHot(ms, system) else model.open(ms, system)
                hot = false
                val said = try { model.send(ms, prompt) } finally { model.close(ms) }
                log += "map> $said"
                // loop map-13 (l_bracket-011 sent calc "90/2" 57 times, each answered): the same answer 3 times in a row,
                // accepted or not, ends the map; the 2nd time it is told so
                rep = if (said.trim() == lastSaid) rep + 1 else 1; lastSaid = said.trim()
                val o = try { JSONObject(said.substring(said.indexOf('{'), said.lastIndexOf('}') + 1)) } catch (e: Exception) { null }
                msg = when {
                    o == null -> "Map error: write one line of JSON (a map line, calc, map_done or ask)."
                    o.has("ask") -> return AiAgent.Outcome.Done(o.getString("ask"), emptyList())
                    // loop map-7 (plate-001: calc "140", then 140 in a frame): a calc of a bare number teaches nothing
                    o.optString("tool") == "calc" && NUM.matches(o.optString("expr").trim()) ->
                        // loop map-12 (deepcad-010 asked calc "13.5" three times): say where the number can go
                        if (isKnown(o.optString("expr").trim().toDouble())) "Map error: ${o.optString("expr").trim()} is known already (on the drawing or a calc result): write it as it is in the next task's call (no calc needed)."
                        else "Map error: calc of a single number adds nothing; use the drawing's own numbers, or calc a sum of them."
                    o.optString("tool") == "calc" -> try { "Result: " + AiCalc.result(o.getString("expr")).also { learn(it.substringAfter("=")); calcLog += it
                            NUM.findAll(it).forEach { n -> n.value.toDoubleOrNull()?.let { v -> calcNumbers += v } } } }
                        catch (e: Exception) { "Tool error: calc: ${e.message}" }
                    o.optBoolean("map_done") -> {
                        // data gate (10 DeepCAD maps): each part of the drawing takes its own map_done; a new part is new input
                        if (p + 1 < pages.size) { p++; rep = 0; lastSaid = ""; "Now part ${p + 1} of ${pages.size} of the drawing (above): add its tasks, then {\"map_done\":true}." }
                        else if (tasks.isEmpty()) "Map error: the map has no task yet; write the first task's line."
                        else mapLeftover()?.let { "Map error: $it" } ?: run { save(); log += "map done: ${tasks.size} tasks"; return null }
                    }
                    o.has("name") -> {
                        val n0 = tasks.size
                        val e = try { addTask(o) } catch (x: Exception) { lineError(x) }
                        when {
                            e == null -> "Added ${tasks.drop(n0).joinToString(", ") { "${it.id} ${it.ref}" }} (${tasks[n0].name})${tasks[n0].on.let { if (it.isEmpty()) "" else " on $it" }}.$autoNote Next task's line, or {\"map_done\":true} after the last one.".also { autoNote = "" }
                            // loop map-5 (flange-001 wrote the refused chamfer 3 times): a feature the drawing does not name is
                            // dropped, not an error to repeat
                            e.startsWith("SKIP:") -> "Not added: ${e.removePrefix("SKIP:")}. Next task's line, or {\"map_done\":true} if every feature of the drawing has its task."
                            e.contains("this one is extra") -> "Map error: $e"
                            else -> "Map error: $e. Write that task again."
                        }
                    }
                    else -> "Map error: write a map line, calc, map_done or ask."
                }
                // try 2 (l_bracket): the 3rd identical line ends the map only if it was not taken (the code may add a mirror copy)
                if (rep >= 3 && !msg.startsWith("Added")) return AiAgent.Outcome.Failed("map: the same answer 3 times in a row: ${said.trim().take(120)}", emptyList())
                if (rep >= 3) rep = 1
                // loop map-4 (flange-001: two chamfer refusals, then a refused map_done ended the map): only the SAME refused
                // answer 3 times in a row ends it; different refused answers mean the model is working through the refusals
                if (msg.startsWith("Map error") || msg.startsWith("Tool error")) { same = if (said.trim() == lastBad) same + 1 else 1; lastBad = said.trim() } else same = 0
                if (same >= 3) return AiAgent.Outcome.Failed("map: the same refused answer 3 times; last: $msg", emptyList())
                // owner 2026-12-06 23:30 (bushing / stepped_shaft: 60 turns of two refused answers in turn): an answer refused a
                // 3rd time gets one hint (what is left, the answers already refused) and a warm turn; refused again after that ends it
                if (msg.startsWith("Map error") || msg.startsWith("Tool error") || msg.startsWith("Not added")) {
                    val n = (refusedTimes[said.trim()] ?: 0) + 1; refusedTimes[said.trim()] = n
                    if (n >= 3 && roundHinted) return AiAgent.Outcome.Failed("map: going round, the same refused answers after a hint: ${said.trim().take(120)}", emptyList())
                    if (n >= 3) {
                        roundHinted = true; hot = true
                        msg = "You are going round: these answers were refused, the same ones again will not help. Already refused, do not write again: " +
                            refusedTimes.filterValues { it >= 2 }.keys.joinToString(" | ") { it.take(150) } + ". Write a DIFFERENT next line: the next feature of the drawing that has no task yet, or {\"map_done\":true} if each one has its task.\n$msg"
                    }
                }
                // plan item 8: every turn lists the parts that exist, so the model picks ids from it
                if (rep == 2) { hot = true
                    msg = if (msg.startsWith("Map error") || msg.startsWith("Tool error"))
                        "You wrote that same refused line again: change it as the refusal below says (a number not on the drawing needs its calc line first); the same line again ends the map.\n$msg"
                    else "You wrote that same line already; it was answered: write the NEXT line (a new task, or {\"map_done\":true}).\n$msg" }
                // fresh context every line: the parts so far and what is left go with every reply
                if (tasks.isNotEmpty()) msg += "\nParts: ${partList()}"
                if (tasks.isNotEmpty()) left().let { l -> if (l.isNotEmpty()) msg += "\nLeft from the drawing: ${l.take(3).joinToString("; ") { "${it.first} ${it.second}" }}" }
            }
            return AiAgent.Outcome.Failed("map: more than $MAP_TURNS turns", emptyList())
        }
    }

    /** The skill sections of [skills] ("# Skill: <name>" blocks) whose name starts with one of [order], in that order,
     *  while they fit in [room] characters. */
    private fun fitSkills(skills: String, room: Int, order: List<String>): String {
        val parts = skills.split(Regex("(?=\n?# Skill: )")).filter { it.isNotBlank() }
        val out = StringBuilder()
        for (o in order) for (sec in parts) { val name = sec.trim().removePrefix("# Skill:").trim().substringBefore('\n')
            if (name.startsWith(o) && out.length + sec.length <= room) out.append(sec) }
        return out.toString()
    }

    /** The next top-level task id. */
    private fun nextTask() = "T${(tasks.maxOfOrNull { it.id.removePrefix("T").substringBefore('.').toInt() } ?: 0) + 1}"

    /** Checks and adds a map line (or a repeated group); the reason when it is refused. */
    private fun addTask(o: JSONObject): String? {
        val call0 = o.optJSONObject("call")
        val frame = try { AiFrame.parse(o.optJSONObject("frame")) } catch (e: Exception) { return "frame: ${e.message}" }
        if (frame.parent.isNotEmpty() && task(frame.parent) == null) return "frame \"in\":\"${frame.parent}\" is not a part of this map (${refs()})"
        // plan item 8: the code gives the ids; a part framed in a group is that group's next sub-task
        val ref = if (o.has("repeat")) nextRef("G") else nextRef(prefixFor(o.optString("name"), call0))
        val id = task(frame.parent)?.takeIf { it.call == null }?.let { g -> "${g.id}.${tasks.count { it.id.startsWith("${g.id}.") && it.id.count { c -> c == '.' } == g.id.count { c -> c == '.' } + 1 } + 1}" } ?: nextTask()
        val after = o.optString("after")
        if (after.isNotEmpty() && tasks.none { it.id == after }) return "\"after\":\"$after\" is not an earlier task"
        val row = o.optInt("row")
        if (row > 0) { val rows = partsRows(); if (rows != null && row > rows) return "\"row\":$row is not on the parts list (rows 1..$rows)" }
        frameNumbers(frame).filter { !isKnown(it) }.let { if (it.isNotEmpty()) return notOnDrawing(it) }

        val call = o.optJSONObject("call")
        // loop map-10 (flange-001 copied the whole flange into groups G1..G4): groups only when the drawing repeats a set
        if ((o.has("repeat") || call == null) && !REPEATED.containsMatchIn(drawing))
            return "SKIP:the drawing repeats no set of parts, so no group is needed; write each part as a task with a call"
        if (o.has("repeat")) return repeat(o.getString("repeat"), id, ref, o.getString("name"), after, row, frame)
        // loop map-7 (plate-001: 21 empty groups copied from the prompt): a group must get its parts before anything else
        emptyGroup()?.let { g -> if (!id.startsWith("${g.id}.")) return "group ${g.id} ${g.ref} has no part yet: write its first part with a call and \"frame\":{\"in\":\"${g.ref}\",...}, " +
            "or, if the drawing does not repeat a set of parts, write each part as a task with a call (no group)" }
        if (call == null) { tasks += Task(id, ref, o.getString("name"), "", after, row, frame, null); return null }
        // loop map-2 (bushing-001: combine T1 with "T2 T3", the holes on T1)
        if (call.optString("tool") == "combine" && call.optString("with").trim().contains(Regex("[\\s,]"))) {
            val ws = call.getString("with").split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
            return if (ws.all { task(it) != null } && ws.all { root(it) == root(call.optString("target")) })
                "${ws.joinToString(" and ")} changed ${root(call.optString("target"))}'s body itself and made no new body; there is nothing to join. If every feature of the drawing has its task, answer {\"map_done\":true}"
            else "\"with\" names ONE body: write one combine per body"
        }
        // loop map-2 (flange-001 added chamfers, a thread and a hex bolt the drawing does not have)
        FEATURE_WORDS[call.optString("tool")]?.let { (word, re) -> if (!re.containsMatchIn(drawing))
            return "SKIP:the drawing names no $word, so that task is not added (map only the features the drawing lists)" }
        // loop map-12 (four families wrote "body":"T1 BU1", copied from the parts list): one id of the list in the value is that id
        for (k in BODY_KEYS) if (call.has(k)) { val v = call.getString(k).trim()
            if (v.contains(' ')) v.split(Regex("[\\s\\[\\]()]+")).filter { w -> task(w) != null }.distinct().singleOrNull()?.let { call.put(k, it) } }
        for (k in BODY_KEYS) if (call.has(k)) {
            val r = call.getString(k)
            if (TASK_ID.matches(r)) return "\"$k\":\"$r\" is a task id; name the part by its id (${refs()})"
            val p = task(r) ?: return "\"$k\":\"$r\" is not a part of this map (${refs()})"
            if (p.call == null) return "\"$k\":\"$r\" is a group (no body); name one of its parts"
        }
        val on = o.optString("on").ifEmpty { call.optString("body").ifEmpty { call.optString("target") } }
        if (on.isNotEmpty() && task(on) == null) return "\"on\":\"$on\" is not a part of this map (${refs()})"
        if (call.optString("tool") == "combine") {
            val t = root(call.getString("target")); val w = root(call.getString("with"))
            if (t == w) { val ch = call.getString(if (call.getString("with") != t) "with" else "target")
                return "$ch changed $t's body itself and made no new body; there is nothing to join. If every feature of the drawing has its task, answer {\"map_done\":true}" }
        }
        val p = AiAgent.validate(call.toString())
        // plan item 12: name the tool with the cause (the generic "tool error" split into exact messages)
        if (p !is AiAgent.Parsed.Tool) return "the ${call.optString("tool").ifEmpty { "call" }} call: " + ((p as? AiAgent.Parsed.Invalid)?.error ?: "\"call\" must be one tool call {\"tool\":...}")
        AiAgent.roundAsBox(p.call, AiAgent.diameters(drawing))?.let { return it }
        // loop map-12 (flange-010: "Disc Ø145, thickness 16" as a 145 x 16 x 30 box): a box side that is a drawing Ø
        ((p.call as? AiAgent.Call.Block)?.box() ?: p.call as? AiAgent.Call.Box)?.let { b ->
            listOf(b.w, b.d).firstOrNull { it in AiAgent.diameters(drawing) && drawing.contains(Regex("(Disc|Hub|Bushing|Shaft|Step|Journal|Pin|Flange|Cylinder|Rod|Boss)[^\\n]{0,20}[ØΦ⌀]\\s*${Regex.escape(AiCommands.f(it))}(?![\\d.])", RegexOption.IGNORE_CASE)) }
                ?.let { return "the drawing gives a round part Ø${AiCommands.f(it)}: write it with createCylinder (d ${AiCommands.f(it)}, h its length or thickness), not a box" } }
        // loop 2026-12-04 (flange-001: "Bore Ø17 through disc and hub" mapped as depth 20)
        if (p.call is AiAgent.Call.Hole && p.call.depth > 0) {
            val d = AiCommands.f(p.call.d)
            drawing.lines().firstOrNull { Regex("[ØΦ⌀]\\s*${Regex.escape(d)}(?![\\d.])").containsMatchIn(it) && it.contains("through", true) }
                ?.let { return "the drawing says \"${it.trim()}\": a through hole has depth 0 (through the whole body)" }
        }
        // report fix 3 (stage 1 chat test, bolt_nut 18/18): target bolt, with nut cut the bolt and left the nut whole
        if (call.optString("tool") == "subtractKeep") { val tg = task(call.optString("target")); val w = task(call.optString("with"))
            if (tg?.call?.optString("tool") == "hexBolt" && w?.call?.optString("tool") == "hexNut")
                return "the nut is cut by its bolt: \"target\":\"${w.ref}\", \"with\":\"${tg.ref}\" (the bolt is kept)" }
        // loop 2026-12-04 (flange-001 ended the map with delete T3, the part itself)
        if (call.optString("tool") == "delete") { val r = root(call.getString("body"))
            if (tasks.any { it.call != null && it.call.optString("tool") != "delete" && root(it.ref) == r && it.ref != r }) return "$r is the part this map builds; deleting it removes the part. If every feature of the drawing has its task, answer {\"map_done\":true}" }
        numbers(call).filter { !isKnown(it) }.let { if (it.isNotEmpty()) return notOnDrawing(it) }
        // a feature's frame is the part it acts on unless the line gives one
        val fr = if (o.has("frame") || on.isEmpty()) frame else AiFrame(on, AiFrame.WORLD.at, AiFrame.WORLD.axis, 0.0)
        // loop map-10: the same part again (same tool, numbers and world place) is refused; map-11 (flange-001 added the
        // same bore H1..H9): the same feature on the same part too
        val key = same(call, fr)
        tasks.firstOrNull { it.call != null && same(it.call, it.frame) == key }?.let { dup ->
            // report fix 1 (stage 1 chat test, l_bracket 20/20): the y = 5 hole again while the drawing's y = -5 one is
            // missing. The refusal names the mirror copy; the 2nd time, the code adds it.
            val m = mirrorCopies(call, tasks.mapNotNull { it.call }).firstOrNull()
            if (m != null && !mirrorAsked.add(key)) {
                val e = addTask(JSONObject(o.toString()).put("call", m))
                if (e == null) { autoNote = " Added by the app: the mirror copy at ${place(m)} (the same feature was written twice)."; return null }
            }
            return "this is the same ${if (on.isEmpty()) "part" else "feature"} as ${dup.id} ${dup.ref} (${dup.name}), already in the map; " +
                (if (m != null) "the drawing has it more times: the next one is its mirror at ${place(m)}; write that task with those numbers" else "write the NEXT feature of the drawing, or {\"map_done\":true}") }
        // plan item 11: one Ø more than the drawing has is refused here, after the other checks (a refused line leaves nothing behind)
        countProblem(tasks.mapNotNull { it.call } + call, overOnly = true)?.let { return it }
        tasks += Task(id, ref, o.getString("name"), on, after, row, fr, call)
        return null
    }

    /** Report fix 1: holes of [c]'s Ø that the drawing has more times than [calls] make, as [c] mirrored (the sign of
     *  one or both coordinates across its axis flipped: "y = ±5", "x = ±40"), not yet at a place of the map. */
    private fun mirrorCopies(c: JSONObject, calls: List<JSONObject>): List<JSONObject> {
        if (c.optString("tool") != "hole") return emptyList()
        val d = c.optDouble("d", -1.0)
        val n = repeats().entries.firstOrNull { Math.abs(it.key - d) < 1e-6 }?.value ?: return emptyList()
        val same = calls.filter { it.optString("tool") == "hole" && Math.abs(it.optDouble("d", -1.0) - d) < 1e-6 }
        if (same.size >= n) return emptyList()
        fun at(o: JSONObject) = o.optString("body") + listOf("x", "y", "z").joinToString { Math.round(o.optDouble(it, 0.0) * 1000).toString() }
        val taken = same.map { at(it) }.toMutableSet()
        val ks = listOf("x", "y", "z").filter { it != c.optString("axis", "z") }
        val out = ArrayList<JSONObject>()
        // try 2 (l_bracket, a hole along X at y = 20, z = 44): the flip the drawing writes as "y = ±20" comes first
        fun pm(k: String) = Regex("\\b$k = ±${Regex.escape(AiCommands.f(Math.abs(c.optDouble(k, 0.0))))}(?!\\d|\\.\\d)").containsMatchIn(drawing)
        for (flip in listOf(listOf(ks[1]), listOf(ks[0]), ks).sortedByDescending { f -> f.all { pm(it) } }) {
            if (flip.any { Math.abs(c.optDouble(it, 0.0)) < 1e-9 }) continue
            val m = JSONObject(c.toString()); for (k in flip) m.put(k, -c.optDouble(k))
            if (taken.add(at(m))) out += m
        }
        return out
    }
    private fun place(c: JSONObject) = listOf("x", "y", "z").filter { it != c.optString("axis", "z") }.joinToString(", ") { "$it = ${AiCommands.f(c.optDouble(it))}" }

    /** The last group task that has no sub-task yet, or null. */
    private fun emptyGroup() = tasks.lastOrNull { it.call == null }?.takeIf { g -> tasks.none { it.id.startsWith("${g.id}.") } }

    /** A part's call and world place, for spotting the same part twice. */
    private fun same(call: JSONObject, f: AiFrame): String {
        val fs = frames().toMutableMap(); fs["?"] = f
        val m = try { AiFrame.world("?", fs) } catch (e: Exception) { return call.toString() }
        return AiFactory.json((AiAgent.validate(call.toString()) as? AiAgent.Parsed.Tool)?.call ?: return call.toString()) + m.joinToString { Math.round(it * 1000).toString() }
    }

    private fun notOnDrawing(bad: List<Double>): String {
        // owner 2026-12-06 23:30 (l_bracket, run 47705189365: y0 -40 / y1 40 for a width 80 centred on y = 0, the same line
        // 3 times): a value that is half of a drawing number gets its calc line named
        val half = bad.map { Math.abs(it) }.distinct().firstOrNull { isKnown(it * 2) }
        val calc = if (half == null) "" else ": ${AiCommands.f(half)} = ${AiCommands.f(half * 2)}/2, so first write {\"tool\":\"calc\",\"expr\":\"${AiCommands.f(half * 2)}/2\"}, then this line again"
        return "${bad.joinToString { AiCommands.f(it) }} ${if (bad.size == 1) "is" else "are"} not on the drawing" + calc.ifEmpty { ": copy the drawing's number, or calc it first" }
    }
    private fun frameNumbers(f: AiFrame) = f.at.toList() + f.axis.toList() + f.deg
    private fun refs() = tasks.filter { it.call != null }.joinToString(", ") { it.ref }.ifEmpty { "none yet" }
    /** The map so far, id first (loop map-12: "T1 BU1 ..." was copied whole as a body): "PL1 plate [T1]; H1 hole on PL1 [T2]". */
    private fun partList() = tasks.joinToString("; ") { "${it.ref} ${it.name}" + (if (it.on.isNotEmpty()) " on ${it.on}" else if (it.call == null) " (group)" else "") + " [${it.id}]" }
    private fun nextRef(prefix: String) = prefix + ((tasks.mapNotNull { REF_ID.find(it.ref)?.takeIf { m -> m.groupValues[1] == prefix }?.groupValues?.get(2)?.toInt() }.maxOrNull() ?: 0) + 1)

    /** A repeated group: group task [of] and its sub-tasks again under [ref] with [frame]; copied parts get the next free
     *  ids of their type, and every reference inside the group follows. */
    private fun repeat(of: String, id: String, ref: String, name: String, after: String, row: Int, frame: AiFrame): String? {
    // of: the group's part id (G1)
        val g = task(of) ?: return "\"repeat\":\"$of\" is not a part of this map (${partList()})"
        if (g.call != null) return "\"repeat\":\"$of\" is not a group (it has a call); repeat a group"
        val gid = g.id
        val subs = tasks.filter { it.id.startsWith("$gid.") }
        if (subs.isEmpty()) return "group $of has no parts yet"
        val refMap = HashMap<String, String>(); refMap[g.ref] = ref
        val added = ArrayList<Task>()
        fun put(t: Task) { tasks += t; added += t }
        try {
            put(Task(id, ref, name, "", after, row, frame, null))
            for (s in subs) {
                val nr = nextRef(REF_ID.find(s.ref)!!.groupValues[1]); refMap[s.ref] = nr
                val c = s.call?.let { JSONObject(it.toString()) }?.also { c -> for (k in BODY_KEYS) if (c.has(k)) c.put(k, refMap[c.getString(k)] ?: c.getString(k)) }
                val f = s.frame.copy(parent = refMap[s.frame.parent] ?: s.frame.parent)
                put(Task(id + s.id.removePrefix(gid), nr, s.name, refMap[s.on] ?: s.on, if (s.after.startsWith("$gid.") || s.after == gid) id + s.after.removePrefix(gid) else s.after, s.row, f, c))
            }
        } catch (e: Exception) { tasks.removeAll(added.toSet()); throw e }
        return null
    }

    /** Rows of the drawing's parts list (one numbered row per body), or null when it has none. */
    private fun partsRows(): Int? {
        val lines = drawing.lines().map { it.replace(Regex("^p\\d+ \\([\\d.]+,[\\d.]+\\): "), "").trim() }
        val head = lines.indexOfFirst { Regex("^N\\s+Part").containsMatchIn(it) }
        if (head < 0) return null
        var n = 0
        for (l in lines.drop(head + 1)) { if (Regex("^${n + 1}\\s+\\S").containsMatchIn(l)) n++ else break }
        return n.takeIf { it > 0 }
    }

    /** The drawing's body count: "One body" / "2 bodies", else the rows of its parts list (loop map-3, flange-001). */
    private fun wantBodies(): Int? {
        Regex("\\b(One|one|\\d+) bod(y|ies)\\b").find(drawing)?.groupValues?.get(1)?.let { return if (it.equals("one", true)) 1 else it.toInt() }
        return partsRows()
    }

    /** Loop map-2 (flange-001: the bore was a new cylinder that no task cut away): at map_done, the bodies the map leaves
     *  against the drawing's body count; the refusal names the parts no task joins or cuts. */
    private fun mapLeftover(): String? {
        // loop map-9: an empty group adds nothing; it is dropped, not refused
        emptyGroup()?.let { g -> tasks.remove(g); log += "dropped empty group ${g.id} ${g.ref}"; return mapLeftover() }
        val want = wantBodies() ?: return coverage()
        val alive = LinkedHashSet<String>()
        for (t in tasks) { val c = t.call ?: continue; val tool = c.optString("tool")
            when {
                tool == "combine" -> c.optString("with").split(Regex("[\\s,]+")).forEach { alive.remove(root(it)) }
                tool == "delete" -> alive.remove(root(c.optString("body")))
                !c.has("body") && !c.has("target") && tool != "calc" && tool != "listBodies" -> alive += t.ref
            } }
        if (alive.size == want) return coverage()
        val names = alive.joinToString { r -> "$r (${task(r)!!.name})" }
        val a = alive.toList()
        return if (alive.size > want) "the map leaves ${alive.size} bodies ($names) but the drawing has $want: add the combine that joins or cuts each extra body, " +
            "e.g. {\"name\":\"...\",\"call\":{\"tool\":\"combine\",\"op\":\"subtract or union\",\"target\":\"${a[0]}\",\"with\":\"${a[1]}\"}}, then {\"map_done\":true}"
        else "the map leaves ${alive.size} bodies but the drawing has $want: add the missing body's task"
    }

    /** Plan item 11: the drawing's feature lines (before the parts list; not view numbers, titles or notes) as candidates
     *  F1, F2 ...: each line with a Ø, an "a × b" size or a named feature. */
    fun skeleton(): List<Pair<String, String>> {
        val out = ArrayList<String>()
        for (raw in drawing.lines()) {
            val l = raw.replace(Regex("^p\\d+ \\([\\d.]+,[\\d.]+\\): "), "").trim()
            if (Regex("^(Parts list|N\\s+Part)").containsMatchIn(l)) break
            if (l.isEmpty() || NUM.matches(l) || l.contains(" view") || l.startsWith("Scale") || Regex("Drawing .*Sheet").containsMatchIn(l)) continue
            if (out.isEmpty() && Regex("[ØΦ⌀]").containsMatchIn(l) && !l.contains(",") && !l.contains("=")) continue  // the title line
            if (Regex("[ØΦ⌀]|\\d\\s*[×x]\\s*\\d|key\\s?way|PCD|chamfer|thread|\\bM\\d", RegexOption.IGNORE_CASE).containsMatchIn(l)) out += l.removeSuffix(".")
        }
        return out.mapIndexed { i, l -> "F${i + 1}" to l }
    }

    /** Skeleton lines no task covers yet: every Ø of the line used, else half of its numbers (not ISO/DIN numbers, not 0). */
    private fun left(): List<Pair<String, String>> {
        val used = tasks.mapNotNull { it.call }.flatMap { numbers(it) }.map { Math.round(it * 1000) / 1000.0 }.toSet()
        return skeleton().filter { (_, l) ->
            val ds = AiAgent.diameters(l)
            if (ds.isNotEmpty()) return@filter ds.any { it !in used }
            val ns = NUM.findAll(l.replace(Regex("(ISO|DIN)\\s*\\d+"), "")).mapNotNull { it.value.toDoubleOrNull() }.map { Math.abs(it) }.filter { it != 0.0 }.toList()
            ns.isNotEmpty() && ns.count { it in used || -it in used } * 2 < ns.size
        }
    }

    /** The Ø of a sketch's circles ([cx, cy, r]) and arcs (centre to start): the factory's DeepCAD maps were refused at
     *  map_done ("Ø4 that no task uses") because a circle gives its radius. */
    private fun sketchDiameters(c: JSONObject, arcs: Boolean = true): List<Double> {
        if (c.optString("tool") != "sketchExtrude") return emptyList()
        val out = ArrayList<Double>()
        c.optJSONArray("circles")?.let { a -> for (i in 0 until a.length()) a.optJSONArray(i)?.let { q -> if (q.length() >= 3) out += 2 * q.getDouble(2) } }
        if (arcs) c.optJSONArray("arcs")?.let { a -> for (i in 0 until a.length()) a.optJSONArray(i)?.let { q -> if (q.length() >= 6) out += 2 * Math.hypot(q.getDouble(0) - q.getDouble(4), q.getDouble(1) - q.getDouble(5)) } }
        return out
    }

    /** Plan item 12: a line that could not be read, as its exact cause and fix (not a generic error). */
    private fun lineError(x: Exception): String {
        val m = x.message ?: ""
        Regex("JSONObject\\[\"(\\w+)\"] not found").find(m)?.let { return "the line has no \"${it.groupValues[1]}\": a task line is {\"name\":\"<what it is>\",\"call\":{<one tool call>}}" }
        Regex("JSONObject\\[\"(\\w+)\"] is not a (\\w+)").find(m)?.let { return "\"${it.groupValues[1]}\" must be a ${it.groupValues[2].removePrefix("JSON").lowercase().replace("object", "{...} object").replace("array", "[...] list")}" }
        return if (m.isEmpty()) "the line could not be read (${x.javaClass.simpleName}); write {\"name\":\"<what it is>\",\"call\":{<one tool call>}}" else m
    }

    /** At map_done, after the body count: the drawing's Ø and named features that no task covers; null when all are. */
    private fun coverage(): String? {
        // loop map-12 (bushing-010 ended after the cylinder; bolt_nut-010 drilled the nut Ø8, not Ø6.6, and left out
        // subtractKeep): every Ø of the drawing and every feature it names has a task
        val used = tasks.mapNotNull { it.call }.flatMap { numbers(it) }.map { Math.round(it * 1000) / 1000.0 }.toSet()
        // a sketch radius printed to 0.01 mm gives its Ø to ± 0.01 (r 3.18 for Ø6.35)
        val sketchD = tasks.mapNotNull { it.call }.flatMap { sketchDiameters(it) }
        val unused = AiAgent.diameters(drawing).filter { d -> d !in used && sketchD.none { Math.abs(it - d) <= 0.0101 } }
        if (unused.isNotEmpty()) return "the drawing has ${unused.joinToString { "Ø" + AiCommands.f(it) }} that no task uses: add the task for each (copy the line of the drawing that gives it), then {\"map_done\":true}"
        // check gate (1,366 injected "map_done too early" made a different part): each Ø as many times as the drawing has it
        countProblem(tasks.mapNotNull { it.call })?.let { return it }
        // and every number of the drawing's feature lines (a 2nd web at z = 97, the upright's 120)
        unusedNumber()?.let { (v, l) -> return "the drawing's ${AiCommands.f(v)} (\"${l.take(100)}\") is in no task: add the task it belongs to, then {\"map_done\":true}" }
        REQUIRED.firstOrNull { (re, tool) -> re.containsMatchIn(drawing) && tasks.none { it.call?.optString("tool") == tool } }
            ?.let { (re, tool) -> return "the drawing says \"${re.find(drawing)!!.value}\": add its $tool task, then {\"map_done\":true}" }
        return null
    }

    /** Plan item 11: each Ø of the drawing made exactly as many times as the drawing has it (map_done and the final
     *  check); null when all match. A call counts a Ø when it is its d / cbore (holeCircle: n of them) or a sketch circle. */
    private fun countProblem(calls: List<JSONObject>, overOnly: Boolean = false): String? {
        for ((d, n) in repeats()) {
            // a bore and its counterbore drilled as two holes at one place make that Ø once
            val places = HashSet<String>()
            // an arc prints no Ø on the drawing (DeepCAD 054: an arc of r 21 beside the circle Ø42), so only circles count
            val have = calls.sumOf { c -> val sk = sketchDiameters(c, arcs = false).count { Math.abs(it - d) <= 0.0101 }
                // a nut's d is its thread size (M8), not a Ø on the drawing
                val dia = listOf("d", "cbore", "hole").filter { !(it == "d" && c.optString("tool") == "hexNut") }.any { k -> c.has(k) && Math.abs(c.optDouble(k, -1.0) - d) < 1e-6 }
                when { sk > 0 -> sk; !dia -> 0; c.optString("tool") == "holeCircle" -> c.optInt("n", 1)
                    c.optString("tool") == "hole" -> if (places.add(listOf("body", "axis", "x", "y", "z").joinToString { c.opt(it).toString() })) 1 else 0
                    else -> 1 } }
            if (have < n && !overOnly) return "the drawing has Ø${AiCommands.f(d)} $n times but the map has it $have times: add the task for each one left (copy its line of the drawing), then {\"map_done\":true}" +
                (calls.firstNotNullOfOrNull { c -> if (Math.abs(c.optDouble("d", -1.0) - d) < 1e-6) mirrorCopies(c, calls).firstOrNull() else null }?.let { " (the next one is probably the mirror at ${place(it)})" } ?: "")
            if (have > n) return "the drawing has Ø${AiCommands.f(d)} $n times but the map would have it $have times: this one is extra; write the next task, or {\"map_done\":true}"
        }
        // numbered sketch steps ("2. Sketch 1 on the plane ..."): one sketchExtrude each (a missing DeepCAD step)
        val steps = Regex("(?m)^(?:p\\d+ \\([\\d.]+,[\\d.]+\\): )?\\d+\\.\\s+Sketch\\b").findAll(drawing).count()
        if (steps > 0) { val have = calls.count { it.optString("tool") == "sketchExtrude" }
            if (have > steps) return "the drawing has $steps sketch steps but the map would have $have sketchExtrude tasks: this one is extra; write the next task, or {\"map_done\":true}"
            if (have < steps && !overOnly) return "the drawing has $steps sketch steps but the map has $have sketchExtrude tasks: add the task for each step left, then {\"map_done\":true}" }
        return null
    }

    /** The drawing's feature lines: before the parts list, without the title, sheet, scale, view and source lines. */
    private fun featureLines(): List<String> {
        val out = ArrayList<String>(); var first = true
        for (raw in drawing.lines()) {
            val l = raw.replace(Regex("^p\\d+ \\([\\d.]+,[\\d.]+\\): "), "").trim()
            if (Regex("^(Parts list|N\\s+Part)").containsMatchIn(l)) break
            if (l.isEmpty() || NUM.matches(l)) continue
            if (first) { first = false; continue }   // the title line
            if (l.contains(" view") || l.startsWith("Scale") || Regex("Drawing .*Sheet").containsMatchIn(l)) continue
            if (l.startsWith("DeepCAD model")) continue
            out += l.substringBefore("Source:")
        }
        return out
    }

    /** Ø -> how many times the drawing has it: "4 through holes Ø6", "2 holes Ø10", "3 holes Ø7", "Ø50 ... z = 0 to 45 and
     *  z = 117 to 162" (positions joined by "and"); summed over the feature lines. */
    private fun repeats(): Map<Double, Int> {
        val out = HashMap<Double, Int>()
        for (l in featureLines()) for (d in AiAgent.diameters(l).distinct()) {
            val k = Regex("[ØΦ⌀]\\s*(\\d+(?:\\.\\d+)?)").findAll(l).count { it.groupValues[1].toDouble() == d }   // DeepCAD: one "(Ø4.06)" per circle
            val n = Regex("\\b(\\d+)\\s+(?:through\\s+)?holes?\\b|\\b(\\d+)\\s*[×x]\\s*[ØΦ⌀]").find(l)?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).toInt() }
                ?: Regex("\\b(\\d+)\\s+places\\b").find(l)?.groupValues?.get(1)?.toInt()
                ?: maxOf(k, 1 + Regex("\\band\\s+[xyz]\\s*=").findAll(l).count())
            out[d] = (out[d] ?: 0) + n
        }
        return out
    }

    /** The first number of a feature line that no task, calc or sketch Ø uses (not 0, ISO/DIN numbers, thread names or
     *  angles), with its line. */
    private fun unusedNumber(): Pair<Double, String>? {
        val signed = tasks.mapNotNull { it.call }.flatMap { numbers(it) + sketchDiameters(it) } + calcNumbers
        val used = signed.map { Math.abs(it) }
        for (l in featureLines()) {
            val t = l.replace(Regex("(ISO|DIN)\\s*\\d+"), "").replace(Regex("\\bM\\d+(\\.\\d+)?"), "").replace(Regex("-?\\d+(\\.\\d+)?\\s*°"), "")
                // the end of a range is a sum the tools make (z = 20 to 26.8 is the start + m), and t1 / x0 are names
                .replace(Regex("\\bto\\s+-?\\d+(\\.\\d+)?"), "to").replace(Regex("\\b[A-Za-z]+\\d+(\\.\\d+)?\\b"), "")
                // counts and step numbers are no sizes: "4 through holes", "4 × Ø6", "2 bodies", "1. Sketch 1", "Step 2"
                .replace(Regex("\\b\\d+\\s+(through\\s+)?(holes?|bod(y|ies)|throws?|places)\\b|\\b\\d+\\s*[×x]\\s*(?=[ØΦ⌀])|^\\d+\\.\\s|\\b(Sketch|Step|part|Sheet)\\s+\\d+", RegexOption.IGNORE_CASE), "")
            for (m in NUM.findAll(t)) { val v = Math.abs(m.value.toDoubleOrNull() ?: continue); if (v == 0.0) continue
                // a size the tool takes as two coordinates (a web 88.5 long from x = -29 to 59.5) is their difference
                if (used.none { Math.abs(it - v) <= 0.0101 } && signed.none { a -> signed.any { b -> Math.abs(Math.abs(a - b) - v) <= 0.0101 } }) return v to l }
        }
        return null
    }

    /** The part whose body [ref] ends up in (a hole, move or combine on D1 works on D1's body). */
    private fun root(ref: String): String {
        val c = task(ref)?.call ?: return ref
        val r = c.optString("body").ifEmpty { if (c.optString("tool") == "combine") c.optString("target") else "" }
        return if (r.isEmpty() || r == ref) ref else root(r)
    }

    private fun numbers(o: Any?): List<Double> = when (o) {
        is JSONObject -> o.keys().asSequence().filter { it != "tool" }.flatMap { numbers(o.get(it)).asSequence() }.toList()
        is JSONArray -> (0 until o.length()).flatMap { numbers(o.get(it)) }
        is Number -> listOf(o.toDouble())
        else -> emptyList()
    }

    /** [c] with part ids turned into the app's body names. */
    private fun named(c: JSONObject): JSONObject {
        val r = JSONObject(c.toString())
        for (k in BODY_KEYS) if (r.has(k)) r.put(k, task(root(r.getString(k)))?.body ?: r.getString(k))
        return r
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

    private fun identity(m: DoubleArray) = (0 until 16).all { Math.abs(m[it] - (if (it % 5 == 0) 1.0 else 0.0)) < 1e-12 }

    /** [c] (local values in [t]'s frame) in world values; for a new body, the matrix that places it (null = none). */
    private fun world(t: Task, c: AiAgent.Call): Pair<AiAgent.Call, DoubleArray?> {
        val m = AiFrame.world(t.ref, frames())
        if (identity(m)) return c to null
        fun axisOf(v: DoubleArray): Char {
            val i = (0 until 3).maxByOrNull { Math.abs(v[it]) }!!
            require(Math.abs(Math.abs(v[i]) - 1) < 1e-9) { "${t.ref}: its frame turns the ${c.javaClass.simpleName.lowercase()} off the x, y and z axes; the tool works along x, y or z only" }
            return "xyz"[i]
        }
        fun unit(a: Char) = DoubleArray(3) { if ("xyz"[it] == a) 1.0 else 0.0 }
        val nc: AiAgent.Call? = when (c) {
            is AiAgent.Call.Hole -> { val p = AiFrame.point(m, doubleArrayOf(c.x, c.y, c.z)); c.copy(axis = axisOf(AiFrame.vector(m, unit(c.axis))), x = p[0], y = p[1], z = p[2]) }
            is AiAgent.Call.HoleCircle -> { axisOf(AiFrame.vector(m, unit('z'))).let { require(it == 'z') { "${t.ref}: a hole circle drills along z; its frame turns z to $it" } }
                val p = AiFrame.point(m, doubleArrayOf(c.x, c.y, 0.0)); val a = AiFrame.vector(m, doubleArrayOf(1.0, 0.0, 0.0))
                c.copy(x = p[0], y = p[1], angle = c.angle + Math.toDegrees(Math.atan2(a[1], a[0]))) }
            is AiAgent.Call.Keyway -> { require((0 until 12).all { Math.abs(m[it] - (if (it % 5 == 0) 1.0 else 0.0)) < 1e-12 } && Math.abs(m[12]) < 1e-9 && Math.abs(m[13]) < 1e-9) { "${t.ref}: a keyway frame may only move along z" }
                c.copy(z = c.z + m[14]) }
            // a sketch on a plane: its plane goes into the world; the result needs no placing
            is AiAgent.Call.SketchExtrude -> AiAgent.Call.SketchExtrude(AiFrame.point(m, c.origin), AiFrame.vector(m, c.u), AiFrame.vector(m, c.v), c.lines, c.circles, c.from, c.to, c.op, c.target, c.arcs)
            is AiAgent.Call.Combine, is AiAgent.Call.Delete, is AiAgent.Call.Shell, is AiAgent.Call.Chamfer, is AiAgent.Call.Thread, is AiAgent.Call.SubtractKeep,
            is AiAgent.Call.Fillet, is AiAgent.Call.LinearPattern -> c
            // a mirror plane and a pattern axis are points of the part: they move with a frame that only moves
            is AiAgent.Call.Mirror, is AiAgent.Call.CircularPattern -> {
                require((0 until 12).all { Math.abs(m[it] - (if (it % 5 == 0) 1.0 else 0.0)) < 1e-12 }) { "${t.ref}: a mirror or circular pattern frame may only move, not turn" }
                if (c is AiAgent.Call.Mirror) c.copy(at = c.at + m[12 + "xyz".indexOf(c.plane)]) else (c as AiAgent.Call.CircularPattern).copy(x = c.x + m[12], y = c.y + m[13]) }
            is AiAgent.Call.Move, is AiAgent.Call.Rotate -> throw IllegalArgumentException("${t.ref}: give the part a frame instead of moving or turning it")
            else -> null   // a new body: built in its local frame, then placed
        }
        return if (nc == null) c to m else nc to null
    }

    /** One task in its own conversation; null when done and checked, else why it failed. */
    private fun taskPhase(t: Task, sid: String, skills: String, bodies: () -> String, steps: ArrayList<AiAgent.Step>): String? {
        if (t.after.isNotEmpty() && tasks.firstOrNull { it.id == t.after }?.done != true) return "${t.id} ${t.ref} needs ${t.after} first, which is not done"
        if (t.call == null) { t.done = true; save(); log += "done ${t.id} ${t.ref} (group frame)"; return null }
        val want = named(t.call)
        val summary = "Map: " + tasks.joinToString(", ") { "${it.id} ${it.ref} ${it.name}" + (if (it.done) " ✓" else if (it === t) " ← now" else "") }
        val ts = "$sid-${t.id}"
        var lastWhy = ""
        for (attempt in 1..TASK_TRIES) {
            // context (owner 2026-12-04): a task's conversation has only its own tool (and calc), no skills
            val tsys = AiAgent.systemFor(setOf(t.call.optString("tool"), "calc"))
            model.open(ts, tsys)
            try {
                val checked = object : AiAgent.Host {
                    override fun beginChange() = host.beginChange()
                    override fun exec(call: AiAgent.Call): String {
                        if (!call.changes) return host.exec(call)
                        if (t.done) error("${t.id} is done; answer {\"answer\":\"${t.id} done\"}")
                        val d = differ(want, call)
                        if (d.isNotEmpty()) { log += "check ${t.id} ${t.ref}: $d"; error("${t.id} ${t.ref} ${t.name}: $d (in ${t.ref}'s frame). Use the map's call") }
                        val (wc, place) = world(t, call)
                        var r = host.exec(wc)
                        val made = Regex("created \"([^\"]+)\"").find(r)?.groupValues?.get(1)
                        if (place != null && made != null) r += "; " + host.exec(AiAgent.Call.Place(made, place.toList()))
                        t.done = true
                        t.body = made ?: task(root(t.ref))?.body
                        save(); log += "done ${t.id} ${t.ref} ${t.name} -> ${t.body}"
                        return r
                    }
                }
                val first = bodies().let { if (it.isEmpty()) "" else "$it\n" } + summary + "\nTask ${t.id} (${t.ref} ${t.name}" +
                    (if (t.on.isNotEmpty()) " on ${t.on}" else "") + (if (t.after.isNotEmpty()) ", after ${t.after}" else "") + "): " + want.toString() +
                    "\nDo only this task now: that one tool call (calc first if a value needs a sum), then {\"answer\":\"${t.id} done\"}."
                log += "context ${t.id} try $attempt: ${tsys.length + first.length} chars, about ${(tsys.length + first.length) * 2 / 5} tokens"
                val out = AiAgent.run(first, { model.send(ts, it) }, checked, 4)
                steps += out.steps
                if (t.done) return null
                lastWhy = when (out) { is AiAgent.Outcome.Failed -> out.error; is AiAgent.Outcome.Done -> "answered \"${out.answer.take(80)}\" before the call" }
            } finally { model.close(ts) }
        }
        return "${t.id} ${t.ref} ${t.name} not done after $TASK_TRIES tries: $lastWhy"
    }

    /** Owner 2026-12-04: moving a parent frame moves all its children. Sets [ref]'s frame and moves every built body
     *  whose frame is [ref] or below it by the change (new world · old world⁻¹). */
    fun moveFrame(ref: String, frame: AiFrame) {
        val t = task(ref) ?: throw IllegalArgumentException("$ref is not a part of this map")
        val before = tasks.associate { it.ref to AiFrame.world(it.ref, frames()) }
        val i = tasks.indexOf(t)
        tasks[i] = Task(t.id, t.ref, t.name, t.on, t.after, t.row, frame, t.call).also { it.done = t.done; it.body = t.body }
        val after = frames()
        fun under(r: String): Boolean { var c: String? = r; while (!c.isNullOrEmpty()) { if (c == ref) return true; c = after[c]?.parent }; return false }
        for (b in tasks) if (b.done && under(b.ref) && b.call != null && b.body != null && root(b.ref) == b.ref) {
            val delta = AiFrame.mul(AiFrame.world(b.ref, after), AiFrame.inverse(before[b.ref]!!))
            if (!identity(delta)) host.exec(AiAgent.Call.Place(b.body!!, delta.toList()))
        }
        save()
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
            val list = (0 until a.length()).map { Task.of(a.getJSONObject(it)) }
            val names = host.exec(AiAgent.Call.ListBodies)
            if (list.none { it.done } || list.filter { it.done }.any { it.body != null && !names.contains("\"${it.body}\"") }) { f.delete(); false }
            else { tasks.clear(); tasks += list; log += "resumed: ${list.count { it.done }} of ${list.size} done"; true }
        } catch (e: Exception) { f.delete(); false }
    }
}

package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject

/** AI agents (owner 2026-12-02): a request with several tasks, or "N agents: ...", is first planned by the model as a JSON
 *  list of tasks; each task becomes one agent with its own conversation. Plain Kotlin (org.json) for the JVM tests.
 *
 *  Plan format (one line of JSON):
 *  {"tasks":[{"title":"short title","task":"what to do","tools":["createBox",...],"target":{"body":"Box 1"}}, ...]}
 *  target: {"body":"<name>"} an existing body, or {"region":[x, y, z, size]} a cube of side size (mm) centred at x, y, z
 *  (new bodies go there). */
object AiPlan {
    const val MAX_AGENTS = 4

    /** Where an agent works: a body by name, or a region (centre + side, mm). */
    sealed class Target {
        data class Body(val name: String) : Target() { override fun toString() = name }
        data class Region(val x: Double, val y: Double, val z: Double, val size: Double) : Target() {
            override fun toString() = "region at ${f(x)}, ${f(y)}, ${f(z)} (${f(size)} mm)"
        }
    }

    data class Task(val title: String, val task: String, val tools: List<String>, val target: Target)

    sealed class Result {
        data class Plan(val tasks: List<Task>) : Result()
        data class Invalid(val why: String) : Result()
    }

    private fun f(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)

    private val NUMBER_WORDS = mapOf("two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "اثنين" to 2, "اتنين" to 2, "ثلاثة" to 3, "تلاتة" to 3, "ثلاث" to 3, "تلات" to 3, "أربعة" to 4, "اربعة" to 4, "أربع" to 4, "اربع" to 4)

    /** The number of agents the user names ("3 agents", "three agents", "3 وكلاء"), or 0. */
    /** Arabic-Indic and Persian digits as 0-9 (a request typed in Arabic: "٣ وكلاء"). */
    fun digits(s: String) = s.map { c -> when (c) { in '\u0660'..'\u0669' -> '0' + (c - '\u0660'); in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0'); else -> c } }.joinToString("")

    fun namedCount(text: String): Int {
        val t = digits(text.lowercase())
        Regex("""(\d+)\s*(agents?|tasks?|وكلاء|وكيل|ايجنت|إيجنت|مهام|مهمات|مهمة)""").find(t)?.let { return it.groupValues[1].toInt() }
        Regex("""(\p{L}+)\s+(agents|tasks|وكلاء|مهام|مهمات)""").find(t)?.let { m -> NUMBER_WORDS[m.groupValues[1]]?.let { return it } }
        return 0
    }

    /** The answer's language: Arabic when the request is written in Arabic. */
    fun language(text: String) = if (text.any { it in '\u0600'..'\u06FF' }) "Arabic" else "English"

    /** The request's separate tasks when it lists them (numbered lines, "1." / "1)" / "-" items, or ";"), else empty. */
    fun listedTasks(text: String): List<String> {
        val body = text.substringAfter(':', text).takeIf { namedCount(text) > 0 } ?: text
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val items = lines.filter { Regex("""^(\d+[.)-]|[-•*])\s*\S""").containsMatchIn(it) }
        if (items.size >= 2) return items.map { it.replace(Regex("""^(\d+[.)-]|[-•*])\s*"""), "") }
        val inline = Regex("""\s*\d+[.)]\s+""").split(body).map { it.trim().trimEnd(',', ';') }.filter { it.isNotEmpty() }
        if (Regex("""\d+[.)]\s+\S""").findAll(body).count() >= 2 && inline.size >= 2) return inline
        val seps = if (namedCount(text) > 0) charArrayOf(';', '؛', '،') else charArrayOf(';', '؛')
        val semi = body.split(*seps).map { it.trim() }.filter { it.isNotEmpty() }
        return if (semi.size >= 2) semi else emptyList()
    }

    /** Should this request be planned into agents? (several listed tasks, or a number of agents named) */
    fun wantsAgents(text: String): Boolean = namedCount(text) >= 2 || listedTasks(text).size >= 2

    /** The planner's instructions; [bodies] lists the model's bodies ("Box 1: 40 x 30 x 20 mm at x .., y .., z ..");
     *  [notes]: what the request's attachments did ("the file .. was loaded as .."), listed with the bodies, never in the
     *  request (a note after the last listed task became part of that task, owner 2026-12-03). */
    fun prompt(request: String, bodies: String, notes: List<String> = emptyList()): String = buildString {
        append("You split a CAD request of SolidSketch into independent tasks, one per agent (at most $MAX_AGENTS).\n")
        append("Each task works on ONE target: an existing body, or an empty region where it makes new bodies. Different tasks ")
        append("must have different targets that do not overlap, so the agents can work at the same time.\n")
        append("Answer with exactly ONE line of JSON and nothing else:\n")
        append("{\"tasks\":[{\"title\":\"<3 to 6 words>\",\"task\":\"<the full instruction for this agent>\",")
        append("\"tools\":[\"<tool>\",...],\"target\":{\"body\":\"<body name>\"} or {\"region\":[x,y,z,size]}}]}\n")
        append("Tools: ").append(AiAgent.TOOLS.joinToString(", ") { it.name }).append(".\n")
        append("Units mm, Z up, ground z = 0. Bodies now: ").append(bodies.ifEmpty { "none" }).append('\n')
        for (n in notes) append("Just now: ").append(n).append('\n')
        val n = namedCount(request)
        if (n > 0) append("The user asks for $n agents: make exactly $n tasks (at most $MAX_AGENTS).\n")
        append("The user wrote in ${language(request)}: write each title and task in ${language(request)}; keep the JSON keys and tool names in English.\n")
        append("Request: ").append(request)
    }

    /** The plan in the model's answer, checked: 1..[MAX_AGENTS] tasks, each with a title, a task, known tools and a target;
     *  a named body must exist ([bodyExists]). With [wanted] > 0 the count must match. */
    fun parse(answer: String, bodyExists: (String) -> Boolean, wanted: Int = 0): Result {
        val s = answer.indexOf('{'); val e = answer.lastIndexOf('}')
        if (s < 0 || e <= s) return Result.Invalid("the plan is not JSON")
        val o = try { JSONObject(answer.substring(s, e + 1)) } catch (x: Exception) { return Result.Invalid("the plan's JSON could not be read (${x.message})") }
        val arr: JSONArray = o.optJSONArray("tasks") ?: o.optJSONArray("agents") ?: return Result.Invalid("the plan has no \"tasks\" list")
        if (arr.length() == 0) return Result.Invalid("the plan has no tasks")
        if (arr.length() > MAX_AGENTS) return Result.Invalid("the plan has ${arr.length()} tasks; at most $MAX_AGENTS agents")
        if (wanted in 2..MAX_AGENTS && arr.length() != wanted) return Result.Invalid("the plan has ${arr.length()} tasks, not the $wanted agents asked for")
        if (wanted > MAX_AGENTS) return Result.Invalid("$wanted agents were asked for; at most $MAX_AGENTS")
        val names = AiAgent.TOOLS.map { it.name }.toSet()
        val tasks = ArrayList<Task>()
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: return Result.Invalid("task ${i + 1} is not an object")
            val title = t.optString("title").trim()
            if (title.isEmpty()) return Result.Invalid("task ${i + 1} has no title")
            val task = t.optString("task").trim().ifEmpty { title }
            val ta = t.optJSONArray("tools") ?: return Result.Invalid("task ${i + 1} has no tools list")
            val tools = (0 until ta.length()).map { ta.optString(it) }
            if (tools.isEmpty()) return Result.Invalid("task ${i + 1} names no tools")
            tools.firstOrNull { it !in names }?.let { return Result.Invalid("task ${i + 1} names an unknown tool \"$it\"") }
            val tg = t.optJSONObject("target") ?: return Result.Invalid("task ${i + 1} has no target")
            val target = when {
                tg.has("body") -> {
                    val n = tg.optString("body").trim()
                    if (n.isEmpty() || !bodyExists(n)) return Result.Invalid("task ${i + 1}: there is no body \"$n\"")
                    Target.Body(n)
                }
                tg.has("region") -> {
                    val r = tg.optJSONArray("region") ?: return Result.Invalid("task ${i + 1}: the region is not a list")
                    if (r.length() != 4) return Result.Invalid("task ${i + 1}: the region needs x, y, z, size")
                    val v = (0 until 4).map { r.optDouble(it, Double.NaN) }
                    if (v.any { it.isNaN() } || v[3] <= 0) return Result.Invalid("task ${i + 1}: the region needs numbers and a size > 0")
                    Target.Region(v[0], v[1], v[2], v[3])
                }
                else -> return Result.Invalid("task ${i + 1}: the target needs \"body\" or \"region\"")
            }
            tasks.add(Task(title.take(48), task, tools, target))
        }
        return Result.Plan(tasks)
    }
}

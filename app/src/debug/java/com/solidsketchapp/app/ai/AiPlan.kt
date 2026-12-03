package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject

/** AI agents (owner 2026-12-02; 2026-12-03: up to 50, the number only from the user's message, [AiCount]): the request is
 *  planned by the model as a JSON list of exactly that many tasks; each task becomes one agent with its own conversation.
 *  Plain Kotlin (org.json) for the JVM tests.
 *
 *  Plan format (one line of JSON):
 *  {"tasks":[{"title":"short title","task":"what to do","tools":["createBox",...],"target":{"body":"Box 1"},
 *             "calls":[{"tool":"createBox",...},...]}, ...], "fewer":"<why fewer tasks than agents>"}
 *  target: {"body":"<name>"} an existing body, or {"region":[x, y, z, size]} a cube of side size (mm) centred at x, y, z
 *  (new bodies go there). "calls" (optional): the agent's whole list of tool calls, run without asking the model again
 *  unless one fails. "fewer" (optional): why the request has fewer separate parts than the agents asked for. */
object AiPlan {
    const val MAX_AGENTS = AiCount.MAX
    /** Up to this many agents the planner also writes each agent's calls; above it, each agent writes its own calls in its
     *  first answer (all agents decode at the same time, so that is faster than one long plan). */
    const val CALLS_IN_PLAN = 8

    /** Where an agent works: a body by name, or a region (centre + side, mm). */
    sealed class Target {
        data class Body(val name: String) : Target() { override fun toString() = name }
        data class Region(val x: Double, val y: Double, val z: Double, val size: Double) : Target() {
            override fun toString() = "region at ${f(x)}, ${f(y)}, ${f(z)} (${f(size)} mm)"
        }
    }

    data class Task(val title: String, val task: String, val tools: List<String>, val target: Target, val calls: List<AiAgent.Call> = emptyList())

    sealed class Result {
        /** [fewer]: null when the plan has as many tasks as agents asked for, else the planner's reason ("" if it gave none). */
        data class Plan(val tasks: List<Task>, val fewer: String? = null) : Result()
        data class Invalid(val why: String) : Result()
    }

    private fun f(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)

    /** The answer's language: Arabic when the request is written in Arabic. */
    fun language(text: String) = if (text.any { it in '\u0600'..'\u06FF' }) "Arabic" else "English"

    /** The request's separate parts when it lists them (numbered lines, "1." / "1)" / "-" items, ";" or "؛"), else empty. */
    fun listedTasks(text: String): List<String> {
        val named = AiCount.read(text).asked > 0
        val body = text.substringAfter(':', text).takeIf { named } ?: text
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val items = lines.filter { Regex("""^(\d+[.)-]|[-•*])\s*\S""").containsMatchIn(it) }
        if (items.size >= 2) return items.map { it.replace(Regex("""^(\d+[.)-]|[-•*])\s*"""), "") }
        val inline = Regex("""\s*\d+[.)]\s+""").split(body).map { it.trim().trimEnd(',', ';') }.filter { it.isNotEmpty() }
        if (Regex("""\d+[.)]\s+\S""").findAll(body).count() >= 2 && inline.size >= 2) return inline
        val seps = if (named) charArrayOf(';', '؛', '،') else charArrayOf(';', '؛')
        val semi = body.split(*seps).map { it.trim() }.filter { it.isNotEmpty() }
        return if (semi.size >= 2) semi else emptyList()
    }

    /** The planner's instructions for [n] agents; [bodies] lists the model's bodies ("Box 1: 40 x 30 x 20 mm at x .., y ..,
     *  z .."); [notes]: what the request's attachments did, listed with the bodies, never in the request (owner 2026-12-03). */
    fun prompt(request: String, bodies: String, n: Int, notes: List<String> = emptyList()): String = buildString {
        append("You split a CAD request of SolidSketch into independent tasks, one per agent.\n")
        append("The user asks for $n agents: make exactly $n tasks. Only if the request has fewer than $n separate parts, make ")
        append("one task per part and add \"fewer\":\"<why, one short sentence>\". Never make more than $n tasks.\n")
        append("Each task works on ONE target: an existing body, or an empty region where it makes new bodies. Different tasks ")
        append("must have different targets that do not overlap, so the agents can work at the same time.\n")
        append("Answer with exactly ONE line of JSON and nothing else:\n")
        append("{\"tasks\":[{\"title\":\"<3 to 6 words>\",\"task\":\"<the full instruction for this agent>\",")
        append("\"tools\":[\"<tool>\",...],\"target\":{\"body\":\"<body name>\"} or {\"region\":[x,y,z,size]}")
        if (n <= CALLS_IN_PLAN) append(",\"calls\":[{\"tool\":\"<name>\",<arguments>},...]")
        append("}]}\n")
        if (n <= CALLS_IN_PLAN) append("\"calls\" is the task's whole list of tool calls (arguments as below), inside its target; leave it out if you cannot write it yet.\n")
        append("Tools:\n")
        for (t in AiAgent.TOOLS) append("- ").append(t.name).append('(').append(t.args).append("): ").append(t.what).append('\n')
        append("Units mm, Z up, ground z = 0. Bodies now: ").append(bodies.ifEmpty { "none" }).append('\n')
        for (x in notes) append("Just now: ").append(x).append('\n')
        append("The user wrote in ${language(request)}: write each title and task in ${language(request)}; keep the JSON keys and tool names in English.\n")
        append("Request: ").append(request)
    }

    /** The plan in the model's answer, checked: 1..[wanted] tasks (at most [MAX_AGENTS]), each with a title, a task, known
     *  tools and a target; a named body must exist ([bodyExists]). Fewer than [wanted] is allowed (the chat says so). */
    val NEW_WORDS = setOf("", "none", "new", "null", "nothing", "-", "n/a", "empty", "new body", "new bodies")
    const val FREE_SIZE = 300.0

    /** Gives each free-region task (x = NaN) its own region in a row beside [occupied] boxes and the other regions. */
    fun placeFree(tasks: List<Task>, occupied: List<DoubleArray>): List<Task> {
        val taken = ArrayList(occupied)
        tasks.forEach { t -> (t.target as? Target.Region)?.takeIf { !it.x.isNaN() }?.let { taken.add(AiAgents.regionBox(it)) } }
        var x = (taken.maxOfOrNull { it[3] } ?: -FREE_SIZE / 2 - 50) + 50 + FREE_SIZE / 2
        return tasks.map { t ->
            val r = t.target as? Target.Region
            if (r == null || !r.x.isNaN()) t else t.copy(target = Target.Region(x, 0.0, FREE_SIZE / 2, FREE_SIZE)).also { x += FREE_SIZE + 50 }
        }
    }

    fun parse(answer: String, bodyExists: (String) -> Boolean, wanted: Int = MAX_AGENTS, occupied: List<DoubleArray> = emptyList()): Result {
        val s = answer.indexOf('{'); val e = answer.lastIndexOf('}')
        if (s < 0 || e <= s) return Result.Invalid("the plan is not JSON")
        val o = try { JSONObject(answer.substring(s, e + 1)) } catch (x: Exception) { return Result.Invalid("the plan's JSON could not be read (${x.message})") }
        val arr: JSONArray = o.optJSONArray("tasks") ?: o.optJSONArray("agents") ?: return Result.Invalid("the plan has no \"tasks\" list")
        if (arr.length() == 0) return Result.Invalid("the plan has no tasks")
        if (arr.length() > MAX_AGENTS) return Result.Invalid("the plan has ${arr.length()} tasks; at most $MAX_AGENTS agents")
        if (arr.length() > wanted) return Result.Invalid("the plan has ${arr.length()} tasks, more than the $wanted agents asked for")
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
            // C1: no target, an empty one, or "none" / "new": a task that only makes new bodies gets a free region of its own
            val tg = t.optJSONObject("target") ?: JSONObject()
            val target = when {
                tg.length() == 0 || (tg.has("body") && tg.optString("body").trim().lowercase() in NEW_WORDS) ||
                    (tg.opt("region") is String && tg.optString("region").trim().lowercase() in NEW_WORDS) ->
                    Target.Region(Double.NaN, 0.0, 0.0, FREE_SIZE)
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
            // the planned calls: all valid, or none (then the agent asks the model)
            val calls = t.optJSONArray("calls")?.let { AiAgent.calls(it) } ?: emptyList()
            tasks.add(Task(title.take(48), task, tools, target, calls))
        }
        val fewer = if (tasks.size < wanted) o.optString("fewer", "").trim() else null
        return Result.Plan(placeFree(tasks, occupied), fewer)
    }
}

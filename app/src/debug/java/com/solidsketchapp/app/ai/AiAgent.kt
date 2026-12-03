package com.solidsketchapp.app.ai

import org.json.JSONObject

/** AI-1 (owner 2026-11-26): every tool of the assistant, the ToolValidator for each and the AgentLoop. Plain Kotlin (org.json),
 *  so the JVM tests run it with a fake LLM and a fake CAD host.
 *
 *  Protocol: each model turn is ONE line of JSON, either a tool call {"tool":"<name>", ...arguments} or the final answer
 *  {"answer":"<text>"}; plain text is also taken as the final answer. After each call the app sends back "Result: ..." or
 *  "Tool error: ..." and the model goes on. An invalid call (unknown tool, missing or out-of-range argument, unknown body) is
 *  sent back as an error; [TRIES] invalid answers in a row end the request. At most [MAX_STEPS] tool calls per request. */
object AiAgent {
    const val TRIES = 3
    const val MAX_STEPS = 24
    const val MIN_MM = 0.1
    const val MAX_MM = 2000.0  // owner 2026-12-03 (phone test: "where?" made a 10,000 mm box)
    const val MAX_POS = 100000.0

    /** A validated tool call. Sizes and positions in mm, angles in degrees. Positions: the base centre of a box or a
     *  cylinder (Z up), the centre of a sphere. */
    sealed class Call {
        /** Changes the model (one undo step per request covers all of them). */
        open val changes = true
        data class Box(val w: Double, val d: Double, val h: Double, val x: Double, val y: Double, val z: Double) : Call()
        data class Cylinder(val dia: Double, val h: Double, val x: Double, val y: Double, val z: Double) : Call()
        data class Sphere(val dia: Double, val x: Double, val y: Double, val z: Double) : Call()
        data class Move(val body: String, val dx: Double, val dy: Double, val dz: Double) : Call()
        data class Rotate(val body: String, val axis: Char, val deg: Double) : Call()
        data class Combine(val op: String, val target: String, val with: String) : Call()
        data class Shell(val body: String, val t: Double) : Call()
        data class Delete(val body: String) : Call()
        /** Joins every body (the agent's own ones) into the first one, when it runs. */
        object UnionAll : Call() { override fun toString() = "UnionAll" }
        object ListBodies : Call() { override val changes = false; override fun toString() = "ListBodies" }
    }

    class Spec(val name: String, val args: String, val what: String)

    val TOOLS = listOf(
        Spec("createBox", "w, d, h (mm), x, y, z (optional, base centre)", "a new box w wide (X), d deep (Y), h high (Z)"),
        Spec("createCylinder", "d, h (mm), x, y, z (optional, base centre)", "a new upright cylinder of diameter d and height h"),
        Spec("createSphere", "d (mm), x, y, z (optional, centre)", "a new sphere of diameter d"),
        Spec("move", "body, dx, dy, dz (mm)", "moves a body"),
        Spec("rotate", "body, axis (x|y|z), deg", "turns a body about its own centre"),
        Spec("combine", "op (union|subtract|intersect), target, with", "target op with; the result keeps the target's name, the \"with\" body is used up"),
        Spec("unionAll", "", "joins all the bodies into the first one"),
        Spec("shell", "body, t (mm)", "hollows a body to wall thickness t (closed)"),
        Spec("delete", "body", "removes a body"),
        Spec("listBodies", "", "the bodies with their sizes"))

    val SYSTEM_PROMPT: String = buildString {
        append("You are the assistant of SolidSketch, a CAD app. Units are millimetres; Z is up; the ground is z = 0.\n")
        append("Work in steps. Each answer is exactly ONE line of JSON and nothing else:\n")
        append("- a tool call: {\"tool\":\"<name>\", <arguments>}\n")
        append("- several tool calls, run in order (best: ALL the calls of your task in one answer): {\"calls\":[{\"tool\":\"<name>\", <arguments>}, ...]}\n")
        append("- when the task is done: {\"answer\":\"<short reply to the user>\"}\n")
        append("- when the tools cannot do the task: {\"cannot\":\"<why, in one short sentence>\"} (never pretend it is done)\n")
        append("After each tool call you get \"Result: ...\" (new bodies are named there, e.g. \"Box 3\") or \"Tool error: ...\" (fix the call).\n")
        append("Tools:\n")
        for (t in TOOLS) append("- ").append(t.name).append('(').append(t.args).append("): ").append(t.what).append('\n')
        append("Bodies are named as listBodies shows them; \"last\" means the newest body. Sizes $MIN_MM to $MAX_MM mm.\n")
        append(AiCommands.promptBlock())  // owner 2026-12-03 C7a: the command dictionary's examples
    }

    sealed class Parsed {
        data class Tool(val call: Call) : Parsed()
        /** {"calls":[...]}: several valid calls, run in order. */
        data class Calls(val calls: List<Call>) : Parsed()
        data class Invalid(val error: String) : Parsed()
        data class Answer(val text: String) : Parsed()
        /** {"cannot":"<why>"}: the model says it cannot do the task with these tools; the request fails (a cross, not a tick). */
        data class Cannot(val text: String) : Parsed()
    }

    /** ToolValidator for every tool. */
    fun validate(answer0: String): Parsed {
        val answer = AiFormats.normalize(answer0)  // C4 C5: fences, <tool_call>, tool_calls, string arguments; no invented results
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return Parsed.Answer(answer.trim())
        val json = try { JSONObject(answer.substring(start, end + 1)) } catch (e: Exception) {
            return if (TOOLS.any { answer.contains(it.name) }) Parsed.Invalid("the JSON could not be read (${e.message})")
            else Parsed.Answer(answer.trim())
        }
        if (json.has("cannot")) return Parsed.Cannot(json.optString("cannot"))
        if (json.has("answer")) return Parsed.Answer(json.optString("answer"))
        json.optJSONArray("calls")?.let { arr ->
            if (arr.length() == 0) return Parsed.Invalid("\"calls\" is empty")
            val out = ArrayList<Call>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: return Parsed.Invalid("call ${i + 1} is not an object")
                val a = o.optJSONObject("args") ?: o.optJSONObject("arguments") ?: o
                try { out.add(call(o.optString("tool", o.optString("name", "")), a)) } catch (e: Bad) { return Parsed.Invalid("call ${i + 1}: ${e.message}") }
            }
            return Parsed.Calls(out)
        }
        val tool = json.optString("tool", json.optString("name", ""))
        if (tool.isEmpty()) return Parsed.Answer(answer.trim())
        val a = json.optJSONObject("args") ?: json.optJSONObject("arguments") ?: json
        return try { Parsed.Tool(call(tool, a)) } catch (e: Bad) { Parsed.Invalid(e.message ?: "invalid call") }
    }

    private class Bad(msg: String) : Exception(msg)

    /** A plan's "calls" list: every call valid, or empty (the agent then asks the model). */
    fun calls(arr: org.json.JSONArray): List<Call> = try {
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            call(o.optString("tool", o.optString("name", "")), o.optJSONObject("args") ?: o.optJSONObject("arguments") ?: o)
        }
    } catch (e: Exception) { emptyList() }

    private fun num(a: JSONObject, k: String, lo: Double, hi: Double, def: Double? = null): Double {
        if (!a.has(k)) return def ?: throw Bad("\"$k\" is missing")
        val v = a.optDouble(k, Double.NaN)
        if (v.isNaN()) throw Bad("\"$k\" must be a number, got ${a.opt(k)}")
        if (v < lo || v > hi) throw Bad("\"$k\" = $v is out of range: give $lo to $hi")
        return v
    }

    private fun size(a: JSONObject, k: String) = num(a, k, MIN_MM, MAX_MM)
    private fun pos(a: JSONObject, k: String) = num(a, k, -MAX_POS, MAX_POS, 0.0)
    private fun body(a: JSONObject, k: String = "body"): String {
        val v = a.optString(k, "").trim()
        if (v.isEmpty()) throw Bad("\"$k\" is missing: give a body name from listBodies, or \"last\"")
        return v
    }

    private fun call(tool: String, a: JSONObject): Call = when (tool) {
        "createBox" -> Call.Box(size(a, "w"), size(a, "d"), size(a, "h"), pos(a, "x"), pos(a, "y"), pos(a, "z"))
        "createCylinder" -> Call.Cylinder(size(a, "d"), size(a, "h"), pos(a, "x"), pos(a, "y"), pos(a, "z"))
        "createSphere" -> Call.Sphere(size(a, "d"), pos(a, "x"), pos(a, "y"), pos(a, "z"))
        "move" -> Call.Move(body(a), pos(a, "dx"), pos(a, "dy"), pos(a, "dz")).also {
            if (it.dx == 0.0 && it.dy == 0.0 && it.dz == 0.0) throw Bad("give at least one of dx, dy, dz")
        }
        "rotate" -> {
            val ax = a.optString("axis", "").lowercase()
            if (ax !in listOf("x", "y", "z")) throw Bad("\"axis\" must be x, y or z")
            Call.Rotate(body(a), ax[0], num(a, "deg", -360.0, 360.0))
        }
        "combine" -> {
            val op = a.optString("op", "").lowercase()
            if (op !in listOf("union", "subtract", "intersect")) throw Bad("\"op\" must be union, subtract or intersect")
            val t = body(a, "target"); val u = body(a, "with")  // not "tool": that key names the tool
            if (t.equals(u, ignoreCase = true)) throw Bad("target and with must be two different bodies")
            Call.Combine(op, t, u)
        }
        "shell" -> Call.Shell(body(a), size(a, "t"))
        "delete" -> Call.Delete(body(a))
        "listBodies" -> Call.ListBodies
        "unionAll" -> Call.UnionAll
        else -> throw Bad("unknown tool \"$tool\"; the tools are ${TOOLS.joinToString(", ") { it.name }}")
    }

    /** The CAD side: runs a valid call and returns the result text, or throws with the reason (sent back to the model). */
    interface Host {
        /** Called once before the first call that changes the model (the request's one undo step). */
        fun beginChange()
        fun exec(call: Call): String
    }

    data class Step(val call: Call, val result: String, val ok: Boolean)

    sealed class Outcome {
        abstract val steps: List<Step>
        /** [error]: the last refused answer or tool error before the final answer ("" = none). */
        data class Done(val answer: String, override val steps: List<Step>, val error: String = "") : Outcome()
        data class Failed(val error: String, override val steps: List<Step>) : Outcome()
    }

    fun feedback(error: String) = "Tool error: $error. Answer with exactly one corrected line of JSON."

    /** The AgentLoop: ask, validate, run, send the result back, until the model answers, [TRIES] invalid answers in a row,
     *  or [MAX_STEPS] calls. [planned]: calls the planner already wrote; they run first without the model, and the model is
     *  asked only if one of them fails (then it gets the task, what was done and the error). */
    fun run(user: String, llm: (String) -> String, host: Host, planned: List<Call> = emptyList()): Outcome {
        val steps = ArrayList<Step>()
        var bad = 0
        var lastError = ""
        var begun = false
        /** Runs [list] in order; null when all succeeded, else the index and error of the first failure. */
        fun runAll(list: List<Call>): Pair<Int, String>? {
            for ((i, c) in list.withIndex()) {
                if (steps.size >= MAX_STEPS) return i to "stopped after $MAX_STEPS tool calls"
                if (c.changes && !begun) { host.beginChange(); begun = true }
                try { steps.add(Step(c, host.exec(c), true)) } catch (e: Exception) {
                    val err = e.message ?: e.toString(); steps.add(Step(c, err, false)); return i to err
                }
            }
            return null
        }
        fun results(from: Int) = steps.drop(from).withIndex().filter { it.value.ok }.joinToString("\n") { "${it.index + 1}) ${it.value.result}" }
        var msg = user
        if (planned.isNotEmpty()) {
            val fail = runAll(planned) ?: return Outcome.Done("", steps)
            msg = "$user\nAlready done:\n${results(0)}\nThis call failed: ${planned[fail.first]}: ${fail.second}\n" +
                "Go on from here: answer with exactly one line of JSON."
        }
        while (true) {
            when (val p = validate(llm(msg))) {
                is Parsed.Answer -> return Outcome.Done(p.text, steps, lastError)
                is Parsed.Cannot -> return Outcome.Failed(p.text, steps)
                is Parsed.Invalid -> {
                    bad++; lastError = p.error
                    if (bad >= TRIES) return Outcome.Failed("$TRIES invalid answers in a row; last: $lastError", steps)
                    msg = feedback(p.error)
                }
                is Parsed.Tool, is Parsed.Calls -> {
                    if (steps.size >= MAX_STEPS) return Outcome.Failed("stopped after $MAX_STEPS tool calls", steps)
                    val list = if (p is Parsed.Tool) listOf(p.call) else (p as Parsed.Calls).calls
                    val from = steps.size
                    val fail = runAll(list)
                    if (fail == null) { bad = 0; msg = if (list.size == 1) "Result: ${steps.last().result}" else "Results:\n${results(from)}" }
                    else {
                        if (fail.second.startsWith("stopped after")) return Outcome.Failed(fail.second, steps)
                        bad++; lastError = fail.second
                        if (bad >= TRIES) return Outcome.Failed("$TRIES failed answers in a row; last: ${fail.second}", steps)
                        msg = if (list.size == 1) feedback(fail.second) else
                            (if (fail.first > 0) "Results:\n${results(from)}\n" else "") + "Tool error at call ${fail.first + 1}: ${fail.second}. " +
                                "The calls after it were not run. Answer with exactly one corrected line of JSON."
                    }
                }
            }
        }
    }
}

package com.solidsketchapp.app.ai

import org.json.JSONObject

/** AI-0 (owner 2026-11-24): the one tool, createBox(w, d, h mm), its validator and the loop that sends a validation error back
 *  to the model (3 tries). Plain Kotlin (org.json), so the JVM tests run it with a fake LLM. */
object AiTool {
    const val NAME = "createBox"
    const val MIN_MM = 0.1
    const val MAX_MM = 10000.0
    const val TRIES = 3
    /** AI-0 flag: the AI code is in the debug source set only, and on only in debug builds. */
    val ENABLED = com.solidsketchapp.app.BuildConfig.DEBUG

    /** What the model is told (the system instruction). */
    val SYSTEM_PROMPT = """You are the assistant of SolidSketch, a CAD app. Sizes are in millimetres.
To make a box, answer with exactly one line of JSON and nothing else: {"tool":"createBox","w":<width>,"d":<depth>,"h":<height>}
Each size is a number from $MIN_MM to $MAX_MM. For anything else, answer in plain text."""

    sealed class Parsed {
        data class Box(val w: Double, val d: Double, val h: Double) : Parsed()
        data class Invalid(val error: String) : Parsed()
        data class Text(val text: String) : Parsed()
    }

    /** ToolValidator: the model's answer as a createBox call, a reason it is not a valid one, or plain text. */
    fun validate(answer: String): Parsed {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return Parsed.Text(answer.trim())
        val json = try { JSONObject(answer.substring(start, end + 1)) } catch (e: Exception) {
            return if (answer.contains(NAME)) Parsed.Invalid("the JSON could not be read (${e.message})") else Parsed.Text(answer.trim())
        }
        val tool = json.optString("tool", json.optString("name", ""))
        if (tool != NAME) return if (tool.isEmpty()) Parsed.Text(answer.trim()) else Parsed.Invalid("unknown tool \"$tool\"; the only tool is $NAME")
        val args = json.optJSONObject("args") ?: json.optJSONObject("arguments") ?: json
        val out = DoubleArray(3)
        for ((i, k) in listOf("w", "d", "h").withIndex()) {
            if (!args.has(k)) return Parsed.Invalid("\"$k\" is missing; give w, d and h in mm")
            val v = args.optDouble(k, Double.NaN)
            if (v.isNaN()) return Parsed.Invalid("\"$k\" must be a number in mm, got ${args.opt(k)}")
            if (v < MIN_MM || v > MAX_MM) return Parsed.Invalid("\"$k\" = $v mm is out of range: give $MIN_MM to $MAX_MM mm")
            out[i] = v
        }
        return Parsed.Box(out[0], out[1], out[2])
    }

    /** What to tell the model after an invalid call. */
    fun feedback(error: String) = "Tool error: $error. Answer again with exactly one corrected line of JSON."

    sealed class Outcome {
        data class Box(val w: Double, val d: Double, val h: Double, val tries: Int) : Outcome()
        data class Text(val text: String) : Outcome()
        data class Failed(val error: String, val tries: Int) : Outcome()
    }

    /** The loop: ask, validate, and on an invalid call send the error back (up to [TRIES] answers). */
    fun run(user: String, llm: (String) -> String): Outcome {
        var msg = user
        var last = ""
        for (t in 1..TRIES) {
            when (val p = validate(llm(msg))) {
                is Parsed.Box -> return Outcome.Box(p.w, p.d, p.h, t)
                is Parsed.Text -> return Outcome.Text(p.text)
                is Parsed.Invalid -> { last = p.error; msg = feedback(p.error) }
            }
        }
        return Outcome.Failed(last, TRIES)
    }

    /** The results line over the answer (owner: backend, load time, first token, tokens/s, the delegate line). */
    /** AI-0d: the line LiteRT really writes ("Replacing 1 out of 1 node(s) with delegate (DispatchDelegate) node, ..."). */
    val DELEGATE = Regex("Replacing (\\d+) out of (\\d+) node\\(s\\) with delegate \\(DispatchDelegate\\)")

    /** The first DispatchDelegate line in [log], e.g. "Replacing 1 out of 1 node(s) with delegate (DispatchDelegate)", or "". */
    fun delegateLine(log: Sequence<String>): String = log.firstNotNullOfOrNull { DELEGATE.find(it)?.value } ?: ""

    fun statsText(backend: String, loadMs: Long, ttftS: Double, tokPerS: Double, delegateLine: String?): String =
        "backend: $backend · load ${"%.1f".format(java.util.Locale.US, loadMs / 1000.0)} s · first token ${"%.2f".format(java.util.Locale.US, ttftS)} s · " +
            "${"%.1f".format(java.util.Locale.US, tokPerS)} tokens/s · DispatchDelegate: " +
            when (delegateLine) { null -> "not checked"; "" -> "NOT found"; else -> "\"$delegateLine\"" }
}

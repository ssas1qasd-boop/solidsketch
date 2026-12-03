package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject

/** Owner 2026-12-03 (phone tests, C3 C4 C5): the model's answer in the formats seen on the phone and Qwen's own, turned
 *  into the one line [AiAgent.validate] reads; short human reasons for errors. Plain Kotlin, JVM-tested. */
object AiFormats {
    /** Lines only the app writes ("Result: ...", "Tool error: ..."): a model that writes them is inventing results. */
    private val INVENTED = Regex("^\\s*(Results?|Tool error)\\s*:.*$", RegexOption.IGNORE_CASE)
    private val FENCE = Regex("```[a-zA-Z]*\\s*([\\s\\S]*?)```")
    private val TOOL_CALL = Regex("<tool_call>\\s*([\\s\\S]*?)\\s*</tool_call>")

    /** The answer as one line of the app's protocol (a call, {"calls":[...]}, {"answer"}, {"cannot"}) or, when it is
     *  none of them, the text without invented result lines. */
    fun normalize(answer: String): String {
        // Qwen's native tool calls, in order
        val tc = TOOL_CALL.findAll(answer).mapNotNull { obj(it.groupValues[1]) }.toList()
        if (tc.isNotEmpty()) return calls(tc)
        var s = answer
        FENCE.find(s)?.let { s = it.groupValues[1] }
        s = s.lines().filterNot { INVENTED.matches(it) }.joinToString("\n").trim()
        // one JSON object, or one per line
        obj(s)?.let { o ->
            (o.optJSONArray("tool_calls") ?: o.optJSONArray("calls"))?.let { arr ->
                return calls((0 until arr.length()).mapNotNull { arr.optJSONObject(it) })
            }
            return if (o.has("tool") || o.has("name")) calls(listOf(o)) else o.toString()
        }
        val perLine = s.lines().map { it.trim() }.filter { it.startsWith("{") }.mapNotNull { obj(it) }
        if (perLine.size > 1 && perLine.all { it.has("tool") || it.has("name") }) return calls(perLine)
        if (perLine.size == 1) return normalize(perLine[0].toString())
        return s
    }

    private fun obj(s: String): JSONObject? {
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return try {  // the whole text must be ONE object (org.json would stop after the first of several)
            val t = org.json.JSONTokener(s.substring(a, b + 1)); val o = t.nextValue() as? JSONObject
            if (t.more() && t.nextClean() != 0.toChar()) null else o
        } catch (e: Exception) { null }
    }

    /** {"tool":..., args} for each call ("name" / "function" and "arguments" / "args" as an object or a string). */
    private fun calls(list: List<JSONObject>): String {
        val out = list.map { flat(it) }
        return if (out.size == 1) out[0].toString() else JSONObject().put("calls", JSONArray(out)).toString()
    }

    private fun flat(o0: JSONObject): JSONObject {
        val o = o0.optJSONObject("function") ?: o0
        val tool = o.optString("tool", o.optString("name", ""))
        val r = JSONObject().put("tool", tool)
        when (val a = o.opt("arguments") ?: o.opt("args")) {
            is JSONObject -> a.keys().forEach { k -> r.put(k, a.get(k)) }
            is String -> {
                val inner = try { JSONObject(a) } catch (e: Exception) { null }
                if (inner != null) inner.keys().forEach { k -> r.put(k, inner.get(k)) } else positional(tool, a, r)
            }
            else -> o.keys().forEach { k -> if (k != "tool" && k != "name") r.put(k, o.get(k)) }
        }
        return r
    }

    /** "50 40 -100 0 40" for createCylinder = d h x y z; "journal 90 y" for rotate = body, deg, axis (by kind). */
    private fun positional(tool: String, args: String, r: JSONObject) {
        val shape = AiCommands.SHAPES.firstOrNull { it.tool == tool } ?: return
        val toks = args.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        val nums = ArrayDeque(toks.filter { it.toDoubleOrNull() != null }.map { it.toDouble() })
        val words = toks.filter { it.toDoubleOrNull() == null }.toMutableList()
        for ((k, v) in shape.keys) when (v) {
            AiCommands.V.NUM -> nums.removeFirstOrNull()?.let { r.put(k, it) }
            AiCommands.V.AXIS -> words.firstOrNull { it.lowercase() in listOf("x", "y", "z") }?.let { r.put(k, it.lowercase()); words.remove(it) }
            AiCommands.V.OP -> words.firstOrNull { it.lowercase() in listOf("union", "subtract", "intersect") }?.let { r.put(k, it.lowercase()); words.remove(it) }
            AiCommands.V.BODY -> {}
        }
        val bodyKeys = shape.keys.filter { it.second == AiCommands.V.BODY }.map { it.first }
        if (bodyKeys.size == 1 && words.isNotEmpty()) r.put(bodyKeys[0], words.joinToString(" "))
        if (bodyKeys.size == 2) {
            val i = words.indexOfFirst { it.lowercase() in listOf("with", "and", "from") }
            if (i > 0) { r.put(bodyKeys[0], words.take(i).joinToString(" ")); r.put(bodyKeys[1], words.drop(i + 1).joinToString(" ")) }
        }
        if (shape.pos) for (k in listOf("x", "y", "z")) nums.removeFirstOrNull()?.let { r.put(k, it) }
    }

    /** A question about the model (no action): answered from listBodies, never by making bodies. */
    fun isQuestion(text: String): Boolean {
        val t = AiCommands.norm(text)
        return text.trim().endsWith("?") || text.trim().endsWith("؟") ||
            Regex("^(where|what|which|how many|how big|list|show|is there|are there|bodies)\\b").containsMatchIn(t)
    }

    /** One short line for the chat; the full text goes to the AI log (C3: never a Java exception in the chat). */
    fun human(t: Throwable, arabic: Boolean = false): String {
        val c = generateSequence(t) { it.cause }.toList()
        return when {
            c.any { it is java.util.concurrent.CancellationException || it is InterruptedException } ->
                if (arabic) "اتوقف قبل ما يخلص" else "stopped before it finished"
            c.any { it is java.util.concurrent.TimeoutException } || (t.message ?: "").startsWith("No answer from the model") ->
                if (arabic) "النموذج ما ردّش في الوقت" else "the model did not answer in time"
            c.any { it is OutOfMemoryError } -> if (arabic) "الذاكرة مش كفاية" else "not enough memory"
            else -> short(t.message ?: t.javaClass.simpleName)
        }
    }

    /** A reason cut to one short line: no raw JSON, no class names (C2). */
    fun short(why: String): String {
        var s = why.lineSequence().first()
        s = s.replace(Regex("(?:[a-z]+\\.)+[A-Z][A-Za-z]*(Exception|Error):?\\s*"), "")
        val raw = s.indexOfAny(charArrayOf('{', '[', '`'))
        if (raw >= 0) s = s.substring(0, raw).replace(Regex("[\\s(:]*(\\bof)?[\\s(:]*$"), "")
        if (s.length > 90) s = s.take(88).trimEnd() + "…"
        return s.ifEmpty { "unreadable" }
    }
}

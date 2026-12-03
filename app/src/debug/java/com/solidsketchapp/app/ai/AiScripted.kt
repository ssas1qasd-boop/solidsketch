package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject

/** The emulator's TEST model (not Gemma; the emulator has no NPU), owner 2026-12-03: it follows each task, in English and in
 *  Arabic, so the pictures show what was asked. Spheres / كور -> three createSphere in a row; a plate with pins / لوح +
 *  مسمارين -> a plate box and two cylinders standing on it; hollow / فرّغ -> shell of the target body; anything else ->
 *  {"cannot": ...} (the agent fails: a cross). Plain Kotlin for the JVM tests (AiScriptedTest). */
object AiScripted {
    private val SPHERES = Regex("""sphere|ball|كور|كرة|كرات""", RegexOption.IGNORE_CASE)
    private val PLATE = Regex("""plate|base|لوح|قاعدة""", RegexOption.IGNORE_CASE)
    private val PINS = Regex("""pin|peg|مسمار|مسامير""", RegexOption.IGNORE_CASE)
    private val HOLLOW = Regex("""hollow|shell|فرّغ|فرغ|تفريغ|فضّي|فضي""", RegexOption.IGNORE_CASE)

    enum class Kind { SPHERES, PLATE, HOLLOW, NONE }
    fun kind(task: String) = when {
        HOLLOW.containsMatchIn(task) -> Kind.HOLLOW
        PLATE.containsMatchIn(task) && PINS.containsMatchIn(task) || PLATE.containsMatchIn(task) -> Kind.PLATE
        SPHERES.containsMatchIn(task) -> Kind.SPHERES
        else -> Kind.NONE
    }
    fun tools(k: Kind) = when (k) {
        Kind.SPHERES -> listOf("createSphere"); Kind.PLATE -> listOf("createBox", "createCylinder")
        Kind.HOLLOW -> listOf("shell"); Kind.NONE -> listOf("listBodies")
    }

    private class B(val name: String, val w: Double, val d: Double, val h: Double, val x: Double, val y: Double, val z: Double)
    private val BODY = Regex("""([^;:]+): (-?[\d.]+) x (-?[\d.]+) x (-?[\d.]+) mm at x (-?[\d.]+), y (-?[\d.]+), z (-?[\d.]+)""")
    private fun bodies(prompt: String): List<B> {
        val line = prompt.lineSequence().firstOrNull { it.contains("Bodies now: ") }?.substringAfter("Bodies now: ") ?: return emptyList()
        return BODY.findAll(line).map { m -> val v = m.groupValues
            B(v[1].trim(), v[2].toDouble(), v[3].toDouble(), v[4].toDouble(), v[5].toDouble(), v[6].toDouble(), v[7].toDouble()) }.toList()
    }

    /** The planner's answer for [prompt] (AiPlan.prompt): exactly the asked number of tasks. One task per listed part;
     *  when the request gives every agent the same work ("each"/"every"/"كل وكيل"), that part for every agent; else, with
     *  fewer parts than agents, one task per part and "fewer". Regions in a grid beside the model (+Y); titles in the
     *  request's words. */
    fun plan(prompt: String): String {
        val req = prompt.substringAfterLast("Request: ").trim()
        val n = Regex("""asks for (\d+) agents""").find(prompt)?.groupValues?.get(1)?.toInt() ?: 1
        val listed = AiPlan.listedTasks(req).ifEmpty { listOf(req.substringAfter(':', req).trim()) }
        val each = Regex("""\b(each|every)\b|كل وكيل|كل واحد""").containsMatchIn(req.lowercase())
        val parts = if (each && listed.size < n) List(n) { listed[it % listed.size] } else listed.take(n)
        val bs = bodies(prompt)
        val x0 = if (bs.isEmpty()) 0.0 else (bs.minOf { it.x - it.w / 2 } + bs.maxOf { it.x + it.w / 2 }) / 2
        val y0 = (if (bs.isEmpty()) 0.0 else bs.maxOf { it.y + it.d / 2 }) + 120
        val z0 = if (bs.isEmpty()) 0.0 else bs.minOf { it.z }
        val cols = if (parts.size <= 4) parts.size else Math.ceil(Math.sqrt(parts.size.toDouble())).toInt()
        val tasks = JSONArray()
        parts.forEachIndexed { i, p ->
            val k = kind(p)
            val named = bs.lastOrNull { p.contains(it.name, true) } ?: if (k == Kind.HOLLOW) bs.lastOrNull() else null
            val c = i % cols; val r = i / cols
            val target = if (named != null && k == Kind.HOLLOW) JSONObject().put("body", named.name)
                else JSONObject().put("region", JSONArray(listOf(Math.rint(x0 + (c - (cols - 1) / 2.0) * 180), Math.rint(y0 + r * 180), z0, 160.0)))
            tasks.put(JSONObject().put("title", p.take(40)).put("task", p).put("tools", JSONArray(tools(k))).put("target", target))
        }
        val out = JSONObject().put("tasks", tasks)
        if (parts.size < n) out.put("fewer", if (AiPlan.language(req) == "Arabic") "الطلب فيه ${parts.size} أجزاء بس" else "the request has only ${parts.size} parts")
        return out.toString()
    }

    /** One agent's turns, from its system prompt (AiAgents.system): its task and its target. */
    class Agent(system: String) {
        private val task = system.substringAfter("Do only this task: ").substringBefore('\n').trim()
        private val ar = AiPlan.language(task) == "Arabic"
        private val region = Regex("""region at (-?[\d.]+), (-?[\d.]+), (-?[\d.]+)""").find(system)?.groupValues?.drop(1)?.map { it.toDouble() }
        private val body = Regex("""Work only on (.+?) \(and bodies you create\)""").find(system)?.groupValues?.get(1)
        private val turns: List<String> = script()
        private var k = 0
        fun next(): String = turns.getOrElse(k++) { turns.last() }

        private fun f(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)
        private fun cannot(): List<String> = listOf(JSONObject().put("cannot",
            if (ar) "مقدرتش أعمل دي بالأدوات اللي عندي: $task" else "I could not do this with my tools: $task").toString())
        private fun done(en: String, arText: String) = JSONObject().put("answer", if (ar) arText else en).toString()

        private fun script(): List<String> = when (kind(task)) {
            Kind.SPHERES -> region?.let { (x, y, z) -> (-1..1).map { i ->
                """{"tool":"createSphere","d":30,"x":${f(x + 50.0 * i)},"y":${f(y)},"z":${f(z + 15)}}""" } +
                done("three spheres in a row", "تلات كور في صف") } ?: cannot()
            Kind.PLATE -> region?.let { (x, y, z) -> listOf(
                """{"tool":"createBox","w":100,"d":80,"h":8,"x":${f(x)},"y":${f(y)},"z":${f(z)}}""",
                """{"tool":"createCylinder","d":10,"h":30,"x":${f(x - 35)},"y":${f(y - 25)},"z":${f(z + 8)}}""",
                """{"tool":"createCylinder","d":10,"h":30,"x":${f(x + 35)},"y":${f(y + 25)},"z":${f(z + 8)}}""",
                done("a plate with two pins", "لوح قاعدة عليه مسمارين")) } ?: cannot()
            Kind.HOLLOW -> body?.let { listOf("""{"tool":"shell","body":"$it","t":3}""", done("$it hollowed to 3 mm", "فرّغت $it لسمك 3 مم")) } ?: cannot()
            Kind.NONE -> cannot()
        }
    }
}

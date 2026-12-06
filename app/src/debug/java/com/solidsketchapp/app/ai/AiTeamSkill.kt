package com.solidsketchapp.app.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Saved skills (owner 2026-12-06, docs/ai/IN-APP-AGENTS.md section 7b): a way of working agreed in the chat, saved in the
 *  app: name, trigger phrases, description, parameters with defaults, steps with {param} placeholders and the team
 *  settings. Running one replays its steps through the team (one checked undo group per step). NOT the model's prompt
 *  skills ([AiSkills]): nothing here touches the model's prompt, grammar or training data. Plain Kotlin (org.json). */
data class AiTeamSkill(val id: String, val name: String, val triggers: List<String>, val description: String,
                       val params: LinkedHashMap<String, String>, val steps: List<SkillStep>, val everyMin: Int = AiTeamStatus.DEFAULT_MIN,
                       val tries: Int = AiTeam.TRIES) {
    data class SkillStep(val title: String, val text: String)

    sealed class Expanded {
        data class Ok(val texts: List<String>) : Expanded()
        data class Missing(val param: String) : Expanded()
    }

    sealed class Cmd {
        data class Save(val name: String, val params: Map<String, String>) : Cmd()
        data class Run(val name: String, val values: Map<String, String>) : Cmd()
        object List : Cmd() { override fun toString() = "List" }
        data class Delete(val name: String) : Cmd()
        data class Rename(val from: String, val to: String) : Cmd()
        data class Set(val name: String, val params: Map<String, String>) : Cmd()
    }

    /** The step texts with the parameters filled in ([values] over the defaults). */
    fun expand(values: Map<String, String>): Expanded {
        val v = LinkedHashMap(params); for ((k, x) in values) if (x.isNotBlank()) v[k] = x
        for (p in placeholders()) if (v[p].isNullOrBlank()) return Expanded.Missing(p)
        return Expanded.Ok(steps.map { s -> PH.replace(s.text) { m -> v[m.groupValues[1]] ?: m.value } })
    }

    fun placeholders(): Set<String> = steps.flatMap { s -> PH.findAll(s.text).map { it.groupValues[1] }.toList() }.toSet()

    fun toJson(): JSONObject = JSONObject().put("format", FORMAT).put("version", VERSION).put("id", id).put("name", name)
        .put("triggers", JSONArray(triggers)).put("description", description)
        .put("params", JSONObject().apply { for ((k, x) in params) put(k, x) })
        .put("steps", JSONArray().apply { for (s in steps) put(JSONObject().put("title", s.title).put("text", s.text)) })
        .put("team", JSONObject().put("everyMin", everyMin).put("tries", tries))

    companion object {
        const val FORMAT = "solidsketch-skill"
        const val VERSION = 1
        private val PH = Regex("\\{([A-Za-z\\u0600-\\u06FF_][A-Za-z0-9\\u0600-\\u06FF_]*)\\}")

        fun newId(name: String) = "s" + Integer.toHexString((name + System.nanoTime()).hashCode())

        /** A skill from the steps agreed in the chat; each number equal to a parameter's value becomes {name}. */
        fun fromSteps(name: String, steps: List<SkillStep>, params: Map<String, String>, everyMin: Int = AiTeamStatus.DEFAULT_MIN,
                      description: String = "", triggers: List<String> = emptyList()): AiTeamSkill {
            val ps = LinkedHashMap(params)
            val out = steps.map { s ->
                var t = AiPlan.digits(s.text)
                for ((k, v) in ps) if (v.isNotBlank()) t = Regex("(?<![0-9.{])" + Regex.escape(AiPlan.digits(v)) + "(?![0-9.}])").replace(t, "{$k}")
                SkillStep(s.title, t)
            }
            val desc = description.ifEmpty { steps.joinToString("; ") { it.title } }
            return AiTeamSkill(newId(name), name.trim(), (listOf(name.trim()) + triggers).distinct(), desc, ps, out, everyMin)
        }

        fun export(s: AiTeamSkill): String = s.toJson().toString()

        /** A skill file read back; throws IllegalArgumentException when it is not one. */
        fun import(text: String): AiTeamSkill {
            val o = try { JSONObject(text.trim()) } catch (e: Exception) { throw IllegalArgumentException("not a skill file (not JSON)") }
            require(o.optString("format") == FORMAT) { "not a SolidSketch skill file" }
            require(o.optInt("version", -1) == VERSION) { "skill file version ${o.optInt("version", -1)} is not supported" }
            val name = o.optString("name").trim(); require(name.isNotEmpty()) { "the skill has no name" }
            val arr = o.optJSONArray("steps") ?: JSONArray()
            require(arr.length() in 1..AiTeamPlan.MAX_STEPS * 2) { "the skill has no steps" }
            val steps = (0 until arr.length()).map { i -> arr.optJSONObject(i)?.let { SkillStep(it.optString("title").ifEmpty { it.optString("text").take(48) }, it.optString("text")) }
                ?.takeIf { it.text.isNotBlank() } ?: throw IllegalArgumentException("step ${i + 1} is empty") }
            val params = LinkedHashMap<String, String>()
            o.optJSONObject("params")?.let { p -> for (k in p.keys()) params[k] = p.optString(k) }
            val tr = o.optJSONArray("triggers")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList()
            val team = o.optJSONObject("team")
            return AiTeamSkill(o.optString("id").ifEmpty { newId(name) }, name, (listOf(name) + tr).distinct(), o.optString("description"), params, steps,
                team?.optInt("everyMin", AiTeamStatus.DEFAULT_MIN) ?: AiTeamStatus.DEFAULT_MIN, (team?.optInt("tries", AiTeam.TRIES) ?: AiTeam.TRIES).coerceIn(1, AiTeam.TRIES))
        }

        private fun kv(s: String): Map<String, String> {
            val m = LinkedHashMap<String, String>()
            Regex("([A-Za-z\\u0600-\\u06FF_][A-Za-z0-9\\u0600-\\u06FF_]*)\\s*=\\s*(-?[0-9.]+|\\S+)").findAll(AiPlan.digits(s)).forEach { m[it.groupValues[1]] = it.groupValues[2] }
            return m
        }

        /** Splits "<name> n=6 d=80" into the name and the values. */
        private fun nameAndValues(s: String): Pair<String, Map<String, String>> {
            val i = Regex("\\s[A-Za-z\\u0600-\\u06FF_][A-Za-z0-9\\u0600-\\u06FF_]*\\s*=").find(" $s")?.range?.first ?: (s.length + 1)
            val cut = (i - 1).coerceIn(0, s.length)
            return s.substring(0, cut).trim() to kv(s.substring(cut))
        }

        private const val SK = "(?:skill|سكيل|مهارة)"

        /** The skill commands of the chat, or null. */
        fun command(text: String): Cmd? {
            val t = text.trim().trimEnd('.', '!', '؟', '?').trim()
            // save: "save this as skill <name> [with parameters k=v ...]", "احفظ الخطوات دي باسم <name> [بمتغيرات k=v]", "احفظ الطريقة دي كـ skill"
            Regex("^(?:save|احفظ|حفظ)(?=\\s|$)\\s*(.*)$", RegexOption.IGNORE_CASE).find(t)?.let { m ->
                var rest = m.groupValues[1].trim()
                if (!Regex("(?i)$SK|باسم|as\\s|named|طريقة|خطوات|steps|this|دي|ده").containsMatchIn(rest)) return null
                var params: Map<String, String> = emptyMap()
                Regex("(?i)\\s*(?:with\\s+)?(?:parameters?|params?|بمتغيرات|بالمتغيرات|متغيرات)\\s*[:：]?\\s*(.*)$").find(rest)?.let { params = kv(it.groupValues[1]); rest = rest.removeRange(it.range) }
                val name = Regex("(?i)(?:باسم|named|called|as\\s+$SK|كـ\\s*$SK|ك\\s*$SK|as)\\s*[:：]?\\s*(.*)$").find(rest)?.groupValues?.get(1)?.trim() ?: ""
                val clean = name.replace(Regex("(?i)^$SK\\s*"), "").trim().trim('"', '\'', '«', '»')
                return Cmd.Save(if (Regex("(?i)^($SK)?$").matches(clean)) "" else clean, params)
            }
            Regex("(?i)^(?:run|start|use|شغل|شغّل|نفذ|نفّذ|استخدم)\\s+$SK\\s+(.+)$").find(t)?.let { m -> val (n, v) = nameAndValues(m.groupValues[1]); return Cmd.Run(n, v) }
            if (Regex("(?i)^(skills|list skills|my skills|show skills|اعرض\\s*(ال)?\\s*$SK?s?|(ال)?skills?\\s*بتاعتي|عرض\\s*(ال)?skills)$").matches(t)) return Cmd.List
            Regex("(?i)^(?:delete|remove|امسح|احذف|شيل)\\s+$SK\\s+(.+)$").find(t)?.let { return Cmd.Delete(it.groupValues[1].trim()) }
            Regex("(?i)^(?:rename|سمي|غير\\s+اسم)\\s+$SK\\s+(.+?)\\s+(?:to|ل|إلى|الى)\\s+(.+)$").find(t)?.let { return Cmd.Rename(it.groupValues[1].trim(), it.groupValues[2].trim()) }
            Regex("(?i)^(?:set|خلي|عدل|عدّل)\\s+$SK\\s+(.+)$").find(t)?.let { m -> val (n, v) = nameAndValues(m.groupValues[1]); if (v.isNotEmpty()) return Cmd.Set(n, v) }
            return null
        }
    }
}

/** The saved skills: one JSON file each in [dir] (the app's files, kept across app updates). */
class AiTeamSkillStore(private val dir: File) {
    init { dir.mkdirs() }

    private fun file(s: AiTeamSkill) = File(dir, s.id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    fun all(): List<AiTeamSkill> = (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
        .mapNotNull { f -> try { AiTeamSkill.import(f.readText()) } catch (e: Exception) { null } }.sortedBy { it.name.lowercase() }

    /** By name, then by a trigger phrase (case ignored). */
    fun find(nameOrTrigger: String): AiTeamSkill? {
        val q = nameOrTrigger.trim().lowercase()
        val l = all()
        return l.firstOrNull { it.name.lowercase() == q } ?: l.firstOrNull { s -> s.triggers.any { it.lowercase() == q } }
    }

    /** Saves [s]; with [replace] a skill of the same name is replaced, else that throws. Written to a .part file first. */
    fun save(s: AiTeamSkill, replace: Boolean = true): AiTeamSkill {
        val old = all().firstOrNull { it.name.equals(s.name, true) }
        if (old != null && !replace) throw IllegalArgumentException("a skill called \"${s.name}\" exists")
        val keep = if (old != null) s.copy(id = old.id) else s
        val f = file(keep); val part = File(dir, f.name + ".part")
        part.writeText(keep.toJson().toString(1)); if (!part.renameTo(f)) { f.writeText(part.readText()); part.delete() }
        return keep
    }

    fun delete(name: String): Boolean = find(name)?.let { file(it).delete() } ?: false

    fun rename(from: String, to: String): AiTeamSkill {
        val s = find(from) ?: throw IllegalArgumentException("no skill \"$from\"")
        require(to.isNotBlank()) { "the new name is empty" }
        require(all().none { it.name.equals(to.trim(), true) && it.id != s.id }) { "a skill called \"$to\" exists" }
        return save(s.copy(name = to.trim(), triggers = (listOf(to.trim()) + s.triggers.filter { !it.equals(s.name, true) }).distinct()))
    }

    fun setParams(name: String, values: Map<String, String>): AiTeamSkill {
        val s = find(name) ?: throw IllegalArgumentException("no skill \"$name\"")
        return save(s.copy(params = LinkedHashMap(s.params).apply { putAll(values) }))
    }

    /** An imported skill file; a name already used gets " (2)", " (3)" ... */
    fun importFile(text: String): AiTeamSkill {
        val s = AiTeamSkill.import(text)
        val names = all().map { it.name.lowercase() }.toSet()
        var name = s.name; var k = 2
        while (name.lowercase() in names) name = "${s.name} (${k++})"
        return save(s.copy(id = AiTeamSkill.newId(name), name = name, triggers = (listOf(name) + s.triggers.filter { !it.equals(s.name, true) }).distinct()), replace = false)
    }
}

package com.solidsketchapp.app.ai

import android.content.Context
import java.io.File

/** AI skills (owner 2026-12-03, docs/ai/SKILLS-LOOP.md): packs of text the model reads and follows.
 *  - Built-in skills are in the APK: app/src/debug/assets/ai/skills/<name>/SKILL.md (+ reference/ files). Every build
 *    packs them automatically (they are plain assets); nothing to register.
 *  - On start, [install] copies the built-ins to filesDir/ai/skills/builtin when their version is newer, so the
 *    learned-rules skill can grow on the phone. The user's own skills live in filesDir/ai/skills/user (added from the
 *    "AI skills…" screen); a user skill with the same name wins.
 *  - [choose] picks the skills for one request in code (no model): "load: always" ones, then trigger / attachment matches,
 *    at most [MAX_BODIES] bodies within the token budget; a skill whose "exclude" words appear in the request is skipped.
 *  Skills are text only: nothing in them is ever run. */
object AiSkills {
    const val MAX_BODIES = 3  // 2026-12-04: commands + drawing-reading + a part recipe (spot check)
    const val ASSET_DIR = "ai/skills"
    const val LEARNED = "learned-rules"

    data class Skill(
        val name: String,
        val description: String,
        val version: Int,
        val always: Boolean,
        val triggers: List<String>,
        val attach: List<String>,
        val exclude: List<String>,
        val body: String,
        val refs: Map<String, String>,
        val builtin: Boolean,
    ) {
        /** Gemma's real token count of the body (assets/ai/skills-tokens.json, made by tools/ai_skill_tokens.py with the
         *  bundle's own tokenizer.json at build time) when this exact body was counted; else the Gemma 4 table's count ([AiTokens]). */
        val tokens: Int get() = realTokens[bodyKey(body)] ?: AiTokens.count(body)
        /** False only when neither the bundle's count nor the Gemma 4 table ([AiTokens]) is there: the screen shows "~". */
        val tokensMeasured: Boolean get() = realTokens.containsKey(bodyKey(body)) || AiTokens.measured
    }

    // ---- owner 2026-12-17: real per-skill token counts (not the estimate) ----
    /** sha256 (hex) of a body -> Gemma tokens. Empty until [loadRealTokens]; a changed body (learned rules, a user skill) is not in it. */
    @Volatile var realTokens: Map<String, Int> = emptyMap()
    fun bodyKey(body: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    /** Reads {"by_sha":{"<sha256>":<tokens>,...}} (other keys ignored). Bad text -> nothing changes. */
    fun loadRealTokens(json: String) {
        try {
            val o = org.json.JSONObject(json).getJSONObject("by_sha"); val m = HashMap<String, Int>()
            for (k in o.keys()) m[k] = o.getInt(k)
            realTokens = m
        } catch (t: Throwable) { }
    }

    // ---- owner 2026-12-17: every skill is OFF by default; a skill is on only for the request that needs it ----
    /** The skills a request may use: all of them (a skill switched off is turned on for this request only, by [choose] or
     *  load_skill, and is off again when the request's session closes). Only the ones in [on] (switched on by the user on
     *  the skills screen) stay on for every request, like "load: always"; no skill is "always" by default. */
    fun forRequest(all: List<Skill>, on: Set<String>): List<Skill> = all.map { it.copy(always = it.name in on) }
    /** The name in load()'s answer ("# Skill: <name>\n..."), or null. */
    fun loadedName(text: String): String? = text.lineSequence().firstOrNull()?.takeIf { it.startsWith("# Skill: ") }?.removePrefix("# Skill: ")?.trim()

    /** About 4 characters per token (good enough for the budget; the log shows the real prompt size). */
    /** Gemma's tokens, estimated on the high side (owner's S25 Ultra 2026-12-08: chars / 4 said the agent prompt fit, the
     *  NPU build refused it at 4,166 >= 4,096): ~1.8 characters per token for ASCII (the JSON-heavy agent prompt: 4,310 tokens on
     *  the phone for about 7,900 characters), ~1.4 for Arabic and other non-ASCII text. */
    fun approxTokens(s: String): Int { var a = 0; var o = 0; for (ch in s) if (ch.code < 128) a++ else o++; return (a * 55 + o * 70 + 99) / 100 }

    // ---- pure parsing (JVM-tested in AiSkillsTest) ----

    /** Splits "---\nkey: value\n---\nbody" into the header map and the body. No header -> empty map, whole text. */
    fun parse(text: String): Pair<Map<String, String>, String> {
        val t = text.replace("\r\n", "\n")
        if (!t.startsWith("---\n")) return emptyMap<String, String>() to t.trim()
        val end = t.indexOf("\n---", 4)
        if (end < 0) return emptyMap<String, String>() to t.trim()
        val head = LinkedHashMap<String, String>()
        for (line in t.substring(4, end).lines()) {
            val i = line.indexOf(':')
            if (i > 0) head[line.substring(0, i).trim()] = line.substring(i + 1).trim()
        }
        val bodyStart = t.indexOf('\n', end + 1).let { if (it < 0) t.length else it + 1 }
        return head to t.substring(bodyStart).trim()
    }

    fun list(v: String?): List<String> = v?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    fun build(skillMd: String, refs: Map<String, String>, builtin: Boolean): Skill? {
        val (h, body) = parse(skillMd)
        val name = h["name"] ?: return null
        val desc = h["description"] ?: return null
        return Skill(name, desc, h["version"]?.toIntOrNull() ?: 1, h["load"] == "always",
            list(h["triggers"]), list(h["attach"]), list(h["exclude"]), body, refs, builtin)
    }

    /** One section of a reference file: from the heading line that starts with "## <id>" or "<id>" (e.g. "E", "A1",
     *  "Part 2") to the next heading of the same level. Null if not found. */
    fun section(text: String, id: String): String? {
        val lines = text.replace("\r\n", "\n").lines()
        val start = lines.indexOfFirst { l ->
            val s = l.trimStart('#', ' ')
            l.startsWith("#") && (s.startsWith("$id.") || s.startsWith("$id ") || s == id)
        }
        if (start < 0) return null
        val level = lines[start].takeWhile { it == '#' }.length
        var end = lines.size
        for (i in start + 1 until lines.size) {
            val l = lines[i]
            val lv = l.takeWhile { it == '#' }.length
            if (lv in 1..level) { end = i; break }
        }
        return lines.subList(start, end).joinToString("\n").trim()
    }

    /** The skills for one request: always-loaded first, then matches by trigger word or attachment type; skip a skill
     *  whose exclude words appear; at most [MAX_BODIES] within [budgetTokens] (the first one is kept even if too big,
     *  and [Choice.note] says so for the AI log). */
    data class Choice(val skills: List<Skill>, val note: String)

    private val QUESTION = Regex("\\b(how|what|where|why|which|can i|is there)\\b|ازاي|إزاي|ازّاي|كيف|ايه|إيه|فين")

    /** Owner 2026-12-04: a skill that holds the CS-4L60 exam answer (crankshaft-example, the guide's crankshaft project)
     *  excludes "CS-4L60"; it never goes into the training data. */
    fun examAnswer(s: Skill) = s.exclude.any { it.equals("CS-4L60", ignoreCase = true) }
    fun trainable(all: List<Skill>) = all.filter { !examAnswer(it) }

    /** Owner 2026-12-17: solidsketch-commands is off by default like every skill, but any request that is a command to
     *  use the program (make, change, move, show, ask about bodies) always turns it on. Missing it is worse than loading
     *  it once too often, so the test is wide: any tool name, its English or Arabic word, a modelling verb or noun, or a
     *  size in mm. */
    const val COMMANDS = "solidsketch-commands"
    const val C1_BONUS = 0.5
    private val COMMAND_WORDS = listOf(
        "box", "cube", "cylinder", "sphere", "cone", "prism", "plate", "block", "rod", "tube", "pipe", "ring", "disc", "disk",
        "hole", "slot", "keyway", "fillet", "round", "chamfer", "thread", "bolt", "nut", "screw", "washer", "flange",
        "shaft", "gear", "bracket", "extrude", "revolve", "sweep", "loft", "sketch", "pattern", "mirror", "array", "scale",
        "resize", "move", "rotate", "turn", "union", "combine", "join", "merge", "subtract", "cut", "intersect", "shell",
        "hollow", "delete", "remove", "erase", "undo", "redo", "select", "frame", "zoom", "show", "hide", "where", "body", "bodies",
        "what is there", "what's there", "how big", "how long", "how far", "part",
        "make", "create", "draw", "add", "build", "model", "place", "put", "insert", "change", "set ", "edit", "modify",
        "bigger", "smaller", "wider", "taller", "thicker", "height", "width", "depth", "diameter", "radius", "thickness",
        "صندوق", "مكعب", "اسطوانة", "أسطوانة", "اسطوانه", "كرة", "كره", "مخروط", "منشور", "لوح", "لوحة", "بلاطة", "ماسورة", "حلقة",
        "ثقب", "خرم", "فتحة", "شطف", "تدوير", "سن", "مسمار", "صامولة", "صاموله", "فلانشة", "عمود", "ترس", "حامل", "بثق",
        "حرك", "حرّك", "لف", "دور", "ادمج", "اجمع", "اطرح", "اقطع", "قص", "تقاطع", "فرغ", "امسح", "احذف", "شيل", "تراجع",
        "اختار", "اختر", "اعرض", "وري", "ورّي", "اخفي", "فين", "اعمل", "إعمل", "ارسم", "إرسم", "ضيف", "أضف", "اضف", "انشئ",
        "أنشئ", "عدل", "عدّل", "غير", "غيّر", "كبر", "كبّر", "صغر", "صغّر", "ارتفاع", "عرض", "عمق", "قطر", "نصف قطر", "سمك",
        "جسم", "اجسام", "أجسام", "موجود", "مقاس")
    private val SIZE = Regex("[0-9٠-٩]+(\\.[0-9]+)?\\s*(mm|مم|ملم|ملي)|\\b(x|y|z)\\s*-?[0-9]")

    fun isCommand(request: String): Boolean {
        val req = request.lowercase()
        return AiAgent.KEYS.keys.any { req.contains(it.lowercase()) } || COMMAND_WORDS.any { req.contains(it) } ||
            SIZE.containsMatchIn(req)
    }

    fun choose(all: List<Skill>, request: String, attachMimes: List<String>, budgetTokens: Int): Choice {
        val req = request.lowercase()
        fun excluded(s: Skill) = s.exclude.any { req.contains(it.lowercase()) }
        fun mimeOk(s: Skill) = s.attach.any { p -> attachMimes.any { m ->
            if (p.endsWith("/*")) m.startsWith(p.dropLast(1)) else m == p } }
        // the user guide's sections (guide-*) answer questions about using the app; a modelling task keeps its context
        val question = req.contains('?') || req.contains('؟') || QUESTION.containsMatchIn(req)
        val command = isCommand(request)
        // owner 2026-12-17: the question -> skills link (BM25F over every skill, Arabic and English, AiSkillMatch)
        val eligible = all.filter { !it.always && !excluded(it) && !(it.name.startsWith("guide-") && !question) }
        val matched = AiSkillMatch.pick(eligible, all, request).toMap()
        fun score(s: Skill): Double = if (s.name.startsWith("guide-") && !question) 0.0
            else if (s.name == COMMANDS && command) 1000.0
            else 3.0 * s.triggers.count { req.contains(it.lowercase()) } + (if (mimeOk(s)) 9.0 else 0.0) + (matched[s.name] ?: 0.0) +
                // chapter 1 of the guide is this native app (chapter 2 is Sky mode, 3 the AI assistant): it wins a near tie
                (if (s.name.startsWith("guide-c1-") && s.name in matched) C1_BONUS else 0.0)
        val ordered = all.filter { it.always && !excluded(it) } +
            all.filter { !it.always && !excluded(it) && score(it) > 0 }.sortedByDescending { score(it) }
        val picked = ArrayList<Skill>(); var used = 0; val skipped = ArrayList<String>()
        for (s in ordered) {
            // learned-rules is a short list of lessons: it never takes one of the [MAX_BODIES] places (else it never loads with a PDF)
            if (picked.count { it.name != LEARNED } >= MAX_BODIES && s.name != LEARNED) { skipped += s.name; continue }
            if (picked.isNotEmpty() && used + s.tokens > budgetTokens) { skipped += s.name; continue }
            picked += s; used += s.tokens
        }
        val note = "skills: " + (if (picked.isEmpty()) "none" else picked.joinToString(", ") { it.name }) +
            " (~$used tokens of $budgetTokens)" + (if (skipped.isEmpty()) "" else "; not loaded: " + skipped.joinToString(", ")) +
            (if (matched.isEmpty()) "" else "; match: " + matched.entries.joinToString(", ") { "${it.key} " + String.format(java.util.Locale.ROOT, "%.1f", it.value) })
        return Choice(picked, note)
    }

    /** The block added to the system prompt. */
    fun promptBlock(c: Choice): String = buildString {
        for (s in c.skills) {
            append("\n# Skill: ").append(s.name).append('\n').append(s.body).append('\n')
            if (s.refs.isNotEmpty()) append("(reference files: ").append(s.refs.keys.joinToString(", "))
                .append("; ask one section with {\"read_skill\":\"").append(s.name).append("\",\"section\":\"<heading>\"})\n")
        }
    }

    /** The answer to {"load_skill":<name or words>}: the skill of that exact name, else the best match for the words
     *  (as a question, so a guide-* section can answer); its text capped at 6,000 characters. Else an error naming the skills. */
    fun load(all: List<Skill>, nameOrWords: String): String {
        val w = nameOrWords.trim()
        val s = all.firstOrNull { it.name.equals(w, true) }
            ?: choose(all.filter { !it.always }, "$w ?", emptyList(), Int.MAX_VALUE).skills.firstOrNull { !examAnswer(it) }
            ?: error("no skill \"$w\"; the skills are ${all.filter { !it.name.startsWith("guide-") && !examAnswer(it) }.joinToString(", ") { it.name }}")
        return promptBlock(Choice(listOf(s), "")).trimStart('\n').take(6000)
    }

    /** The answer to {"read_skill":<skill>,"section":<id>}: that section from the skill's reference files (or its body),
     *  else an error naming what exists (sent back to the model). */
    fun read(all: List<Skill>, skill: String, id: String): String {
        val s = all.firstOrNull { it.name.equals(skill.trim(), true) }
            ?: error("no skill \"$skill\"; the skills are ${all.joinToString(", ") { it.name }}")
        for (t in s.refs.values + s.body) section(t, id.trim())?.let { return it.take(4000) }
        val heads = (s.refs.values + s.body).flatMap { t -> t.lines().filter { it.startsWith("## ") }.map { it.removePrefix("## ").take(30) } }
        error("no section \"$id\" in $skill; sections: ${heads.take(20).joinToString("; ")}")
    }

    /** Every skill in a folder of skill folders (the JVM tests and the ai_loop harness read app/src/debug/assets/ai/skills). */
    fun fromDir(dir: File, builtin: Boolean = true): List<Skill> =
        dir.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.mapNotNull { readDirSkill(it, builtin) } ?: emptyList()

    // ---- Android: load and install ----

    private fun readAssetSkill(ctx: Context, dir: String): Skill? {
        val am = ctx.assets
        val md = try { am.open("$ASSET_DIR/$dir/SKILL.md").bufferedReader().readText() } catch (e: Exception) { return null }
        val refs = LinkedHashMap<String, String>()
        val names = try { am.list("$ASSET_DIR/$dir/reference") ?: emptyArray() } catch (e: Exception) { emptyArray() }
        for (n in names) try { refs["reference/$n"] = am.open("$ASSET_DIR/$dir/reference/$n").bufferedReader().readText() } catch (_: Exception) {}
        return build(md, refs, true)
    }

    private fun readDirSkill(d: File, builtin: Boolean): Skill? {
        val md = File(d, "SKILL.md"); if (!md.isFile) return null
        val refs = LinkedHashMap<String, String>()
        File(d, "reference").listFiles()?.filter { it.isFile }?.sortedBy { it.name }?.forEach { refs["reference/${it.name}"] = it.readText() }
        return build(md.readText(), refs, builtin)
    }

    fun root(ctx: Context) = File(ctx.filesDir, ASSET_DIR)

    /** Copies each built-in skill from the APK to filesDir/ai/skills/builtin/<name> when it is missing or older.
     *  The learned-rules skill keeps the phone's learned lines: only its header and intro are refreshed. */
    fun install(ctx: Context): String {
        val out = File(root(ctx), "builtin"); out.mkdirs()
        val dirs = try { ctx.assets.list(ASSET_DIR) ?: emptyArray() } catch (e: Exception) { emptyArray() }
        val done = ArrayList<String>()
        for (dir in dirs) {
            val apk = readAssetSkill(ctx, dir) ?: continue
            val dst = File(out, apk.name)
            val have = readDirSkill(dst, true)
            if (have != null && have.version >= apk.version) continue
            val keepRules = if (apk.name == "learned-rules" && have != null) section(have.body, "Rules") else null
            dst.mkdirs(); File(dst, "reference").mkdirs()
            var md = ctx.assets.open("$ASSET_DIR/$dir/SKILL.md").bufferedReader().readText()
            if (keepRules != null && !keepRules.contains("(none yet)")) md = md.substringBefore("## Rules").trimEnd() + "\n\n" + keepRules + "\n"
            File(dst, "SKILL.md").writeText(md)
            for ((k, v) in apk.refs) File(dst, k).writeText(v)
            done += "${apk.name} v${apk.version}"
        }
        return if (done.isEmpty()) "skills up to date" else "skills installed: " + done.joinToString(", ")
    }

    /** Every skill: installed built-ins, then the user's (same name replaces). Disabled names come from the Skills screen. */
    /** The "all off" button (owner 2026-12-08): every skill's name goes into the off set; "all on" is the empty set. */
    fun allOff(all: List<Skill>): Set<String> = all.map { it.name }.toSet()
    fun withoutDisabled(all: List<Skill>, disabled: Set<String>): List<Skill> = all.filter { it.name !in disabled }

    fun all(ctx: Context, disabled: Set<String> = emptySet()): List<Skill> {
        AiTokens.init(ctx)
        if (realTokens.isEmpty()) try { ctx.assets.open("ai/skills-tokens.json").use { loadRealTokens(String(it.readBytes(), Charsets.UTF_8)) } } catch (t: Throwable) { }
        val map = LinkedHashMap<String, Skill>()
        File(root(ctx), "builtin").listFiles()?.sortedBy { it.name }?.forEach { d -> readDirSkill(d, true)?.let { map[it.name] = it } }
        File(root(ctx), "user").listFiles()?.sortedBy { it.name }?.forEach { d -> readDirSkill(d, false)?.let { map[it.name] = it } }
        return withoutDisabled(map.values.toList(), disabled)
    }

    // ---- the AI skills screen (SKILLS-LOOP 1.5) ----

    /** A user skill from a .md (SKILL.md alone) or a .zip (SKILL.md + reference .md files, text files only, any folder prefix).
     *  Checks the header (name, description) and the files; installs to filesDir/ai/skills/user/<name>. Returns the
     *  skill's name, or throws with the reason shown to the user. */
    fun addUser(ctx: Context, fileName: String, bytes: ByteArray): String {
        val files = LinkedHashMap<String, String>()
        if (fileName.lowercase().endsWith(".zip")) {
            java.util.zip.ZipInputStream(bytes.inputStream()).use { z ->
                var e = z.nextEntry; var total = 0
                while (e != null) {
                    if (!e.isDirectory) {
                        val n = e.name.replace('\\', '/')
                        if (n.contains("..")) error("bad path in the zip: ${e.name}")
                        if (!Regex("(?i).*\\.(md|txt)$").matches(n)) error("only text files (.md, .txt) may be in a skill: ${e.name}")
                        val data = z.readBytes(); total += data.size
                        if (total > 512 * 1024) error("the skill is too big (over 512 kB of text)")
                        files[n] = String(data, Charsets.UTF_8)
                    }
                    e = z.nextEntry
                }
            }
        } else if (fileName.lowercase().endsWith(".md")) files["SKILL.md"] = String(bytes, Charsets.UTF_8)
        else error("a skill is a .md file or a .zip of text files")
        val mdKey = files.keys.filter { it.substringAfterLast('/') == "SKILL.md" }.minByOrNull { it.length } ?: error("no SKILL.md in the file")
        val prefix = mdKey.removeSuffix("SKILL.md")
        val refs = files.filterKeys { it != mdKey && it.startsWith(prefix) }.mapKeys { (k, _) ->
            "reference/" + k.removePrefix(prefix).removePrefix("reference/").replace('/', '_') }
        val sk = build(files[mdKey]!!, refs, false) ?: error("SKILL.md needs a header with name: and description:")
        if (!Regex("[a-z0-9][a-z0-9-]{0,39}").matches(sk.name)) error("name must be lower-case letters, digits and -, e.g. my-parts")
        val dst = File(root(ctx), "user/${sk.name}")
        dst.deleteRecursively(); File(dst, "reference").mkdirs()
        File(dst, "SKILL.md").writeText(files[mdKey]!!)
        for ((k, v) in refs) File(dst, k).writeText(v)
        return sk.name
    }

    /** Deletes a user skill (built-ins cannot be deleted, only switched off). */
    fun deleteUser(ctx: Context, name: String): Boolean = File(root(ctx), "user/$name").let { it.isDirectory && it.deleteRecursively() }

    /** A skill as a .zip (<name>/SKILL.md + <name>/reference/...), the format Add takes and ai_skills_check.py --zip writes. */
    fun exportZip(s: Skill, out: java.io.OutputStream) {
        java.util.zip.ZipOutputStream(out).use { z ->
            val md = buildString {
                append("---\nname: ").append(s.name).append("\ndescription: ").append(s.description).append("\nversion: ").append(s.version)
                append("\nload: ").append(if (s.always) "always" else "match")
                if (s.triggers.isNotEmpty()) append("\ntriggers: ").append(s.triggers.joinToString(", "))
                if (s.attach.isNotEmpty()) append("\nattach: ").append(s.attach.joinToString(", "))
                if (s.exclude.isNotEmpty()) append("\nexclude: ").append(s.exclude.joinToString(", "))
                append("\n---\n").append(s.body)
            }
            z.putNextEntry(java.util.zip.ZipEntry("${s.name}/SKILL.md")); z.write(md.toByteArray()); z.closeEntry()
            for ((k, v) in s.refs) { z.putNextEntry(java.util.zip.ZipEntry("${s.name}/$k")); z.write(v.toByteArray()); z.closeEntry() }
        }
    }

    /** The self-rules loop and the Skills screen add one learned rule (one line, general words). */
    fun addLearnedRule(ctx: Context, rule: String, proof: String) {
        val f = File(root(ctx), "builtin/learned-rules/SKILL.md"); if (!f.isFile) return
        val line = "- " + rule.replace('\n', ' ').trim() + " (" + proof.replace('\n', ' ').trim() + ")"
        f.writeText(f.readText().replace("(none yet)\n", "").replace("(none yet)", "").trimEnd() + "\n" + line + "\n")
    }
}

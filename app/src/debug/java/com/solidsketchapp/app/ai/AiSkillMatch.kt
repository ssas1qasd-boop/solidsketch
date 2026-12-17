package com.solidsketchapp.app.ai

import kotlin.math.ln

/** Owner 2026-12-17: link each question to the skills it needs, on the phone, offline, with no extra model.
 *  The method is BM25F ranking (the classic search-engine score: rare words that appear often in a skill count most,
 *  long skills are not favoured) over each skill's name, triggers, description, headings and body, with:
 *  - Arabic normalisation (diacritics and tatweel removed; أ إ آ ٱ -> ا, ى -> ي, ة -> ه; Arabic digits -> 0-9) and a light
 *    stemmer (ال / بال / وال ... in front, ات / ين / ون / ها / ه at the end; English -s / -es / -ed / -ing);
 *  - an Arabic -> English glossary of CAD words, because almost every skill is written in English (فلانشة -> flange);
 *  - a cut-off: a skill is picked only when its score is at least [ABS] and at least [REL] of the best score, so a
 *    greeting or a thank-you picks nothing.
 *  Why this and not an embedding model: it needs no second model in memory next to Gemma on the NPU, it runs in well
 *  under a millisecond for 162 skills, it handles Arabic and English, and every pick can be explained in the AI log.
 *  [AiSkills.choose] adds it to the trigger words, the attachment types and the solidsketch-commands rule. */
object AiSkillMatch {
    const val ABS = 4.0
    const val REL = 0.5
    private const val K1 = 1.2
    private const val B = 0.75

    private val DIAC = Regex("[\u064B-\u0652\u0640\u0670]")
    private val WORD = Regex("[a-z0-9\u0600-\u06ff]+")
    private val ASCII = Regex("^[a-z]+$")
    private const val FROM = "أإآٱىة٠١٢٣٤٥٦٧٨٩"
    private const val TO = "اااايه0123456789"

    fun norm(t: String): String {
        val s = DIAC.replace(t.lowercase(), "")
        val sb = StringBuilder(s.length)
        for (ch in s) { val i = FROM.indexOf(ch); sb.append(if (i >= 0) TO[i] else ch) }
        return sb.toString()
    }

    fun stem(word: String): String {
        var w = word
        if (ASCII.matches(w)) {
            for (s in listOf("ing", "es", "ed", "s")) if (w.endsWith(s) && w.length - s.length >= 3) return w.dropLast(s.length)
            return w
        }
        for (p in listOf("وال", "بال", "كال", "فال", "لل", "ال")) if (w.startsWith(p) && w.length - p.length >= 2) { w = w.drop(p.length); break }
        for (s in listOf("ات", "ين", "ون", "ها", "ه")) if (w.endsWith(s) && w.length - s.length >= 3) { w = w.dropLast(s.length); break }
        return w
    }

    private val STOP: Set<String> = "the a an of to in on at for and or with is are be it this that by from as into your my me i we مع في من على الى عن او و ده دي انا انت اللي الي يا do does how what where why which ازاي إزاي كيف ايه إيه فين عاوز عايز ممكن لو سمحت".split(' ').map { norm(it) }.toSet()

    fun tokens(text: String): List<String> =
        WORD.findAll(norm(text)).map { it.value }.filter { it.length >= 2 && it !in STOP }.map { stem(it) }.toList()

    /** Arabic CAD words -> the English words the skills use (keys are normalised and stemmed like the request). */
    private val GLOSSARY: Map<String, List<String>> = mapOf(
        "فلانشه" to "flange",
        "فلنجه" to "flange",
        "خرم" to "hole",
        "ثقب" to "hole",
        "فتحه" to "hole",
        "شطف" to "chamfer",
        "تدوير" to "fillet round",
        "فيليه" to "fillet",
        "ترس" to "gear",
        "مسمار" to "bolt",
        "صامول" to "nut",
        "عمود" to "shaft",
        "لوح" to "plate",
        "بلاطه" to "plate",
        "صندوق" to "box",
        "مكعب" to "box",
        "اسطوان" to "cylinder",
        "كر" to "sphere",
        "بثق" to "extrude",
        "مرا" to "mirror",
        "انعكاس" to "mirror",
        "نمط" to "pattern",
        "تكرار" to "pattern array",
        "تصدير" to "export",
        "صدر" to "export",
        "رسم" to "drawing sketch",
        "رسمه" to "drawing",
        "مقطع" to "section",
        "قطاع" to "section",
        "اسكتش" to "sketch",
        "حامل" to "bracket",
        "زاويه" to "bracket angle",
        "جلبه" to "bushing",
        "بوش" to "bushing",
        "تفريغ" to "shell",
        "فرغ" to "shell",
        "امسح" to "delete",
        "احذف" to "delete",
        "حرك" to "move",
        "لف" to "rotate",
        "دور" to "rotate revolve",
        "دمج" to "union",
        "ادمج" to "union",
        "اطرح" to "subtract",
        "طرح" to "subtract",
        "مجري" to "keyway slot",
        "خابور" to "keyway",
        "سن" to "thread",
        "قلاووظ" to "thread",
        "احفظ" to "save",
        "حفظ" to "save",
        "افتح" to "open",
        "تراجع" to "undo",
        "قيس" to "measure",
        "قياس" to "measure",
        "خام" to "material",
        "ماد" to "material",
        "مستوي" to "plane",
        "خط" to "line",
        "دائر" to "circle",
        "دايره" to "circle",
        "مستطيل" to "rectangle",
        "مضلع" to "polygon",
        "قوس" to "arc",
        "وجه" to "face",
        "حرف" to "edge",
        "حواف" to "edge",
        "ملف" to "file",
        "استيراد" to "import",
        "dxf" to "dxf",
        "pdf" to "pdf",
        "ابعاد" to "dimensions",
        "مركب" to "assembly",
        "كرنك" to "crankshaft",
        "زنبرك" to "spring",
        "مفصل" to "hinge",
        "نص" to "text letters",
        "كتاب" to "text letters",
        "حروف" to "letters",
        "قطر" to "diameter",
        "سمك" to "thickness",
        "ارتفاع" to "height",
        "عرض" to "width view",
        "اقيس" to "measure",
        "مسافه" to "distance measure",
        "متدرج" to "stepped",
        "اصدر" to "export",
        "مراه" to "mirror",
    ).entries.associate { (k, v) -> stem(norm(k)) to v.split(' ').map { stem(it) } }

    /** The request's words plus the English words of its Arabic words. */
    fun queryTokens(request: String): Set<String> {
        val out = LinkedHashSet<String>()
        for (t in tokens(request)) { out += t; GLOSSARY[t]?.let { out += it } }
        return out
    }

    private class Doc(val tf: Map<String, Double>, val len: Double)
    private class Index(val key: String, val docs: Map<String, Doc>, val df: Map<String, Int>, val avg: Double)
    @Volatile private var cache: Index? = null

    private fun docOf(s: AiSkills.Skill): Doc {
        val tf = HashMap<String, Double>(); var len = 0.0
        val heads = s.body.lineSequence().filter { it.startsWith("#") }.joinToString(" ") { it.trimStart('#') }
        for ((text, w) in listOf(s.name.replace('-', ' ') to 3.0, s.triggers.joinToString(" ") to 3.0,
                s.description to 2.0, heads to 1.5, s.body to 1.0)) {
            val t = tokens(text)
            for (x in t) tf[x] = (tf[x] ?: 0.0) + w
            len += w * t.size
        }
        return Doc(tf, len)
    }

    private fun index(all: List<AiSkills.Skill>): Index {
        val key = all.joinToString("|") { it.name + ":" + it.body.length + ":" + it.description.length }
        cache?.let { if (it.key == key) return it }
        val docs = all.associate { it.name to docOf(it) }
        val df = HashMap<String, Int>()
        for (d in docs.values) for (t in d.tf.keys) df[t] = (df[t] ?: 0) + 1
        val avg = if (docs.isEmpty()) 1.0 else docs.values.sumOf { it.len } / docs.size
        return Index(key, docs, df, if (avg > 0) avg else 1.0).also { cache = it }
    }

    /** BM25F score of every skill for [request] (0 when no word matches). */
    fun scores(all: List<AiSkills.Skill>, request: String): Map<String, Double> {
        val ix = index(all); val n = ix.docs.size.toDouble(); val q = queryTokens(request)
        return ix.docs.mapValues { (_, d) ->
            var sc = 0.0
            for (t in q) {
                val f = d.tf[t] ?: continue
                val df = ix.df[t] ?: continue
                val idf = ln(1 + (n - df + 0.5) / (df + 0.5))
                sc += idf * f * (K1 + 1) / (f + K1 * (1 - B + B * d.len / ix.avg))
            }
            sc
        }
    }

    /** The names whose score passes the cut-off among [eligible] (best first). */
    fun pick(eligible: List<AiSkills.Skill>, all: List<AiSkills.Skill>, request: String): List<Pair<String, Double>> {
        val sc = scores(all, request)
        val ranked = eligible.map { it.name to (sc[it.name] ?: 0.0) }.sortedByDescending { it.second }
        val top = ranked.firstOrNull()?.second ?: 0.0
        if (top < ABS) return emptyList()
        return ranked.filter { it.second >= maxOf(ABS, REL * top) }
    }
}

package com.solidsketchapp.app.ai

/** How many agents (owner 2026-12-03): ONLY the user's own message says it, never the model. "5 agents", "agents: 12",
 *  "٥ وكلاء", "عاوز 10 وكلاء", "عشرين وكيل", "خمسة وعشرين وكيل", "وكيلين"; English or Arabic digits or number words. No
 *  number = one agent. More than [MAX] = [MAX] (and the chat says so, [limitLine]). Plain Kotlin for the JVM tests. */
object AiCount {
    const val MAX = 50

    /** [agents]: how many start (1..[MAX]); [asked]: the number the message names (0 = none). */
    data class Result(val agents: Int, val asked: Int) { val capped get() = asked > MAX }

    private val KEYWORDS = setOf("agent", "agents", "وكلاء", "الوكلاء", "وكلا", "وكيل", "الوكيل", "وكيلين", "ايجنت", "ايجنتس", "ايجنتات")
    private val CONNECTORS = setOf("and", "و")
    /** "N tasks" counts only when the message also gives each task its own agent ("كل مهمة ينفذها وكيل", "one agent each"). */
    private val PER = setOf("each", "per", "لكل")
    private val TASKS = setOf("tasks", "task", "مهام", "مهمات", "مهمه", "مهمتين")

    private val WORDS: Map<String, Int> = HashMap<String, Int>().apply {
        val en = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
        en.forEachIndexed { i, w -> put(w, i) }
        listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety").forEachIndexed { i, w -> put(w, 20 + 10 * i) }
        put("hundred", 100)
        fun ar(v: Int, vararg ws: String) { for (w in ws) put(norm(w), v) }
        ar(1, "واحد", "واحدة", "احد")
        ar(2, "اتنين", "اثنين", "اثنان", "اثنا", "اتنان")
        ar(3, "تلاتة", "ثلاثة", "تلات", "ثلاث")
        ar(4, "أربعة", "اربعة", "أربع", "اربع")
        ar(5, "خمسة", "خمس")
        ar(6, "ستة", "ست")
        ar(7, "سبعة", "سبع")
        ar(8, "تمانية", "ثمانية", "تمان", "ثمان", "تمن", "ثماني")
        ar(9, "تسعة", "تسع")
        ar(10, "عشرة", "عشر")
        ar(11, "حداشر", "احداشر", "حداشار")
        ar(12, "اتناشر", "اطناشر", "اتناشار")
        ar(13, "تلتاشر", "تلطاشر")
        ar(14, "اربعتاشر", "اربعطاشر")
        ar(15, "خمستاشر", "خمسطاشر")
        ar(16, "ستاشر", "سطاشر")
        ar(17, "سبعتاشر", "سبعطاشر")
        ar(18, "تمنتاشر", "طمنطاشر", "تمانتاشر")
        ar(19, "تسعتاشر", "تسعطاشر")
        ar(20, "عشرين", "عشرون"); ar(30, "تلاتين", "ثلاثين", "ثلاثون"); ar(40, "أربعين", "اربعين", "أربعون")
        ar(50, "خمسين", "خمسون"); ar(60, "ستين", "ستون"); ar(70, "سبعين", "سبعون"); ar(80, "تمانين", "ثمانين", "ثمانون")
        ar(90, "تسعين", "تسعون"); ar(100, "مية", "مائة", "مئة", "ماية")
    }

    /** Lower case, Arabic-Indic and Persian digits as 0-9, one form of alef / teh marbuta / yeh, no tatweel or harakat. */
    fun norm(s: String): String = buildString {
        for (c in s.lowercase()) when (c) {
            in '٠'..'٩' -> append('0' + (c - '٠'))
            in '۰'..'۹' -> append('0' + (c - '۰'))
            'أ', 'إ', 'آ' -> append('ا')
            'ة' -> append('ه')
            'ى' -> append('ي')
            'ـ', in 'ً'..'ْ' -> {}
            else -> append(c)
        }
    }

    private val TOKEN = Regex("""[\p{L}\p{N}]+""")

    /** The value of one number token: digits, a number word, or "و" + a number word ("وعشرين"); else null. */
    private fun value(t: String): Int? {
        if (t.all { it in '0'..'9' }) return t.take(6).toIntOrNull()
        WORDS[t]?.let { return it }
        if (t.length > 1 && t[0] == 'و') WORDS[t.substring(1)]?.let { return it }
        return null
    }

    /** The number written in [toks] next to index [k]: before it ([dir] = -1, nearest first) or after it ([dir] = 1). */
    private fun numberNear(toks: List<String>, k: Int, dir: Int): Int? {
        var i = k + dir
        var sum = 0; var any = false
        var count = 0
        while (i in toks.indices && count < 5) {
            val t = toks[i]
            val v = value(t)
            when {
                v != null && t.all { it in '0'..'9' } -> return if (any) sum else v  // digits: that number alone
                v != null -> { sum += v; any = true }
                t in CONNECTORS && any -> {}
                t in CONNECTORS && dir > 0 -> {}
                else -> break
            }
            i += dir; count++
        }
        return if (any) sum else null
    }

    /** The agents the message asks for. */
    fun read(text: String): Result {
        val toks = TOKEN.findAll(norm(text)).map { it.value }.toList()
        for ((k, t) in toks.withIndex()) {
            if (t !in KEYWORDS) continue
            if ((t == "agent" || t == "وكيل") && toks.getOrNull(k + 1) in PER) continue  // "one agent each": the tasks give the number
            val n = numberNear(toks, k, -1) ?: numberNear(toks, k, 1) ?: if (t == "وكيلين") 2 else null
            if (n != null && n > 0) return Result(minOf(n, MAX), n)
        }
        if (toks.any { it in KEYWORDS }) for ((k, t) in toks.withIndex()) {
            if (t !in TASKS) continue
            val n = numberNear(toks, k, -1) ?: if (t == "مهمتين") 2 else null
            if (n != null && n > 0) return Result(minOf(n, MAX), n)
        }
        return Result(1, 0)
    }

    /** The chat's line when the message asks for more than [MAX] agents. */
    fun limitLine(r: Result, arabic: Boolean): String =
        if (arabic) "طلبت ${r.asked} وكيل، والحد $MAX، فهيشتغل $MAX وكيل."
        else "You asked for ${r.asked} agents; the limit is $MAX, so $MAX agents will work."
}

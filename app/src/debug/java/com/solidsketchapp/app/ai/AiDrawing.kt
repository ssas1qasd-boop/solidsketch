package com.solidsketchapp.app.ai

/** SKILLS-LOOP "the bolt MUST pass" point 1: the numbers never come from pixels. A code pass pulls the values a drawing's
 *  text states (parts list, title block, notes: "M12 × 1.75 × 80, b = 60, s = 19, k = 8", "m = 7", "Ø10.1", "1.5 × 45°",
 *  "30°", "z = 40") into a short "values found" list sent with the request, and [request] builds the one message the agent
 *  gets for an attached drawing. Plain Kotlin: the app (AiPdf text) and the ai_loop harness (pdftotext) use the same code. */
object AiDrawing {
    /** Text longer than this is cut (the agent's context also holds the skills and the turns). */
    const val MAX_TEXT = 12000  // the whole drawing; AiMap reads it in pages of [AiMap.PAGE] (owner 2026-12-04: map, then task by task)

    private val N = "(\\d+(?:[.,]\\d+)?)"
    private val X = "\\s*[×xX*]\\s*"
    private val PATTERNS = listOf(
        Regex("M$N$X$N(?:$X$N)?"),                                   // M12 × 1.75 × 80
        Regex("(?<![A-Za-z])([bskmLtdhDH])\\s*=?\\s*$N(?![\\d.])"),     // b = 60, s 19, k8, m = 7
        Regex("[Ø⌀∅]\\s*$N"),                                         // Ø10.1
        Regex("$N$X$N°"),                                             // 1.5 × 45°
        Regex("(?<![×x*]\\s?)$N\\s*°"),                               // 30°
        Regex("$N$X$N$X$N(?!\\s*°)"),                                 // 100 × 60 × 20
        Regex("(?<![A-Za-z])([xyz])\\s*=\\s*(-?−?$N)"),               // z = 40
        Regex("(?i)(?:thread length|length|depth|pitch|across flats|height|thick(?:ness)?|wall)\\s*:?\\s*$N"))

    /** The values a drawing's text states, in order of appearance, each once ("M12 × 1.75 × 80", "b 60", "Ø10.1", ...). */
    fun values(text: String): List<String> {
        val hits = ArrayList<Pair<Int, String>>()
        for (p in PATTERNS) for (m in p.findAll(text)) {
            val v = m.value.replace(Regex("\\s+"), " ").replace('−', '-').replace(Regex("\\s*=\\s*"), " ").trim()
            hits += m.range.first to v
        }
        val seen = LinkedHashSet<String>()
        // longest first at the same place (M12 × 1.75 × 80 over 12 × 1.75), then in reading order
        val taken = ArrayList<IntRange>()
        for ((at, v) in hits.sortedWith(compareBy({ it.first }, { -it.second.length }))) {
            val r = at until at + v.length
            if (taken.any { it.first <= r.first && r.last <= it.last + 2 }) continue
            taken += r; seen += v
        }
        return seen.toList()
    }

    /** The agent's message for an attached drawing: the user's words, the values found, then the page text. */
    fun request(user: String, pageText: String): String = buildString {
        append(user.ifBlank { "Model the part in the attached drawing." }).append('\n')
        val v = values(pageText)
        if (v.isNotEmpty()) append("Values found in the drawing text (use these numbers, mm): ").append(v.joinToString("; ")).append('\n')
        if (pageText.isNotBlank()) append("Drawing text:\n").append(pageText.take(MAX_TEXT)).append(if (pageText.length > MAX_TEXT) "\n…" else "")
    }
}

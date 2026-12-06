package com.solidsketchapp.app.ai

/** Owner 2026-12-06 11:45 Cairo (#19): map lines and task calls (the conversations that have a grammar, [AiMap.regexFor])
 *  decode greedy, top_k 1 / temperature 0, like the held-out eval; free text (user-guide answers, chat) keeps the model's
 *  default sampler (null). */
object AiDecode {
    data class Sampler(val topK: Int, val topP: Double, val temperature: Double)
    val GREEDY = Sampler(topK = 1, topP = 1.0, temperature = 0.0)
    /** Owner 2026-12-06 23:30: the one map turn after a repeat, so the model can leave a loop (AiMap.Talk.openHot). */
    val WARM = Sampler(topK = 40, topP = 0.95, temperature = 0.8)
    fun forSystem(system: String?): Sampler? = if (AiMap.regexFor(system) != null) GREEDY else null
}

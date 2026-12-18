package com.solidsketchapp.app.ai

/** Owner's S25 Ultra, 2026-12-08: a chat agent's turn on the NPU failed ("LiteRtLmJniException: Status Code: 13. Message:
 *  Task failed with state: 7", "grammar on", greedy sampler of #19). Which of the two the NPU executor refuses is NOT
 *  VERIFIED (no phone log), so a failed turn that produced no text is sent once more in a fresh conversation with the
 *  engine's plain defaults, and what failed is switched off for the rest of the process ([AiService]); a failure of the
 *  plain turn shows both errors in the chat. */
object AiNpuRetry {
    class Retry(val dropGrammar: Boolean, val dropSampler: Boolean)

    fun after(usedGrammar: Boolean, usedSampler: Boolean, gotText: Boolean): Retry? =
        if (gotText || !(usedGrammar || usedSampler)) null else Retry(usedGrammar, usedSampler)

    fun both(first: String, second: String, grammar: Boolean, sampler: Boolean): String {
        val what = listOfNotNull("grammar".takeIf { grammar }, "greedy sampler".takeIf { sampler }).joinToString(" + ")
        return "first try ($what): $first\nplain retry: $second"
    }

    /** One conversation at a time on the NPU (the phone); the emulator's CPU build keeps one per session. */
    fun oneConversation(onEmulator: Boolean) = !onEmulator

    /** Owner's S25 Ultra 2026-12-08 ("Input token ids are too long ... 4166 >= 4096"): the turn is checked before it is sent;
     *  null = it fits with [answerRoom] tokens left for the answer, else the clear message the chat shows. */
    fun tooLong(system: String, history: List<String>, text: String, ctx: Int, answerRoom: Int = 300): String? {
        if (ctx <= 0) return null
        // owner 2026-12-18: real Gemma 4 tokens; the chat template adds <bos> 1, "<|turn>role\n" + "<turn|>\n" 5 a message, "<|turn>model\n" 3
        val n = 1 + AiTokens.count(system) + 5 + history.sumOf { AiTokens.count(it) + 5 } + AiTokens.count(text) + 5 + 3
        return if (n + answerRoom <= ctx) null else
            "This request does not fit the model's window (about $n tokens + $answerRoom for the answer, the model takes $ctx). Start a new chat or ask in shorter steps."
    }
}

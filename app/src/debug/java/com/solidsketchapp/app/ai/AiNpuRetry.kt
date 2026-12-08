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
}

package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner's S25 Ultra, 2026-12-08: a chat agent's turn on the NPU failed ("LiteRtLmJniException: Status Code: 13. Message:
 *  Task failed with state: 7") with the grammar and the greedy sampler on. A failed turn with no text is sent again in a
 *  fresh conversation with the plain engine defaults (no grammar, no custom sampler); both errors are kept for the chat. */
class AiNpuRetryTest {
    @Test fun aFailureWithGrammarOrSamplerRetriesPlain() {
        val r = AiNpuRetry.after(usedGrammar = true, usedSampler = true, gotText = false)!!
        assertTrue(r.dropGrammar && r.dropSampler)
        val s = AiNpuRetry.after(usedGrammar = false, usedSampler = true, gotText = false)!!
        assertTrue(!s.dropGrammar && s.dropSampler)
    }

    @Test fun plainFailuresAndPartialAnswersAreNotRetried() {
        assertNull(AiNpuRetry.after(usedGrammar = false, usedSampler = false, gotText = false))
        assertNull(AiNpuRetry.after(usedGrammar = true, usedSampler = true, gotText = true))
    }

    @Test fun bothErrorsAreShown() {
        assertEquals("first try (grammar + greedy sampler): A\nplain retry: B", AiNpuRetry.both("A", "B", grammar = true, sampler = true))
        assertEquals("first try (greedy sampler): A\nplain retry: B", AiNpuRetry.both("A", "B", grammar = false, sampler = true))
    }

    @Test fun theNpuKeepsOneConversation() {
        assertTrue(AiNpuRetry.oneConversation(onEmulator = false))
        assertTrue(!AiNpuRetry.oneConversation(onEmulator = true))
    }

    @Test fun tokensAreEstimatedHighForArabicAndJson() {
        assertTrue(AiSkills.approxTokens("اعمل صندوق ٤٠ في ٢٠") >= 10)   // 19 chars: chars/4 said 5
        assertEquals(30, AiSkills.approxTokens("x".repeat(100)))
    }

    @Test fun theAgentPromptLeavesRoomOn4096() {
        val sys = AiSkills.approxTokens(AiAgent.SYSTEM_PROMPT)
        assertTrue("system $sys + skills ${AiAgent.skillsBudget(4096)}", sys + AiAgent.skillsBudget(4096) <= 3000)
    }

    @Test fun aTurnThatDoesNotFitIsRefusedWithAClearMessage() {
        assertNull(AiNpuRetry.tooLong("s".repeat(3000), listOf("hi"), "make a box", 4096))
        val m = AiNpuRetry.tooLong("s".repeat(13000), emptyList(), "انت فاهم انا عاوز ايه ؟", 4096)!!
        assertTrue(m, m.contains("does not fit") && m.contains("4096"))
    }
}

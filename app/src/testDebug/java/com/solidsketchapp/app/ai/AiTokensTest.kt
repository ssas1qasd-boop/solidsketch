package com.solidsketchapp.app.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Owner 2026-12-18 "خليه يقيس بالحقيقي": the app counts Gemma 4 tokens the way the model's own tokenizer does.
 *  tools/ai_gemma_tokens_fixture.json holds 166 texts with the count that sentencepiece gives with Google's
 *  tokenizer_gemma4.model: the agent prompt, the skills, 150 stage 6 requests and edge cases (spaces, Arabic, emoji, bytes). */
class AiTokensTest {
    private val root = File(System.getProperty("ss.root") ?: "..")

    @Test fun theTableLoadsFromTheRepo() {
        assertTrue(AiTokens.measured)
    }

    @Test fun everyCountIsSentencepieces() {
        val texts = JSONObject(File(root, "tools/ai_gemma_tokens_fixture.json").readText()).getJSONArray("texts")
        assertTrue(texts.length() >= 150)
        val wrong = (0 until texts.length()).map { texts.getJSONArray(it) }
            .filter { AiTokens.count(it.getString(0)) != it.getInt(1) }
            .map { "${it.getString(0).take(40)}: ${AiTokens.count(it.getString(0))} != ${it.getInt(1)}" }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test fun theAgentPromptIs1667Tokens() {
        assertEquals(1667, AiTokens.count(AiAgent.SYSTEM_PROMPT))
    }

    @Test fun withoutTheTableTheCountIsTheOldEstimate() {
        val s = AiAgent.SYSTEM_PROMPT
        assertEquals(AiSkills.approxTokens(s), AiTokens.withoutTable { AiTokens.count(s) })
        assertEquals(1667, AiTokens.count(s))   // the table is back
    }

    @Test fun theSkillsBudgetIsInRealTokens() {
        assertEquals(8192 - AiAgent.RESERVE - 1667, AiAgent.skillsBudget(8192))
    }
}

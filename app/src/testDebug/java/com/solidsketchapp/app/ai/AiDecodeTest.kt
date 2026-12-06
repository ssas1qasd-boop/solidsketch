package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Owner 2026-12-06 11:45 Cairo (#19): map lines and task calls decode greedy (top_k 1, temperature 0) like the held-out eval;
 *  free-text answers keep the model's default sampler. */
class AiDecodeTest {
    private val root = File(System.getProperty("ss.root") ?: "..")

    @Test fun mapLinesAreGreedy() = assertEquals(AiDecode.GREEDY, AiDecode.forSystem(AiMap.SYSTEM + "\nmore"))

    @Test fun taskCallsAreGreedy() {
        assertEquals(AiDecode.GREEDY, AiDecode.forSystem(AiAgent.SYSTEM_HEAD + "task agent"))
        assertEquals(AiDecode.GREEDY, AiDecode.forSystem(AiAgent.SYSTEM_PROMPT))
    }

    @Test fun greedyIsTopK1Temperature0() {
        assertEquals(1, AiDecode.GREEDY.topK); assertEquals(0.0, AiDecode.GREEDY.temperature, 0.0); assertEquals(1.0, AiDecode.GREEDY.topP, 0.0)
    }

    @Test fun freeTextKeepsTheDefault() {
        assertNull(AiDecode.forSystem("You answer questions about SolidSketch's user guide."))
        assertNull(AiDecode.forSystem(null))
    }

    @Test fun theServiceUsesIt() {
        val f = listOf(File(root, "app/src/debug/java/com/solidsketchapp/app/ai/AiService.kt"), File("src/debug/java/com/solidsketchapp/app/ai/AiService.kt")).first { it.exists() }
        val src = f.readText()
        assertFalse("no conversation keeps samplerConfig = null", src.contains("samplerConfig = null"))
        assertTrue(Regex("samplerConfig = sampler\\(").findAll(src).count() >= 2)
    }
}

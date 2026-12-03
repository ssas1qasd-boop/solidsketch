package com.solidsketchapp.app

import com.solidsketchapp.app.ai.AiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** AI-0d: the manifest written by scripts/pack_model.ps1 / .sh. */
class AiModelTest {
    private val ok = listOf(
        "model\tgemma-4-E2B_q4_0-it.gguf\t3349516256\tFA401B55B07EE70A54C6DAE3903C783A6E65064312529EA57175CB5F8DEC6634",
        "part\tpart000.gguf\t1073741824\taa", "part\tpart001.gguf\t1073741824\tbb", "part\tpart002.gguf\t1073741824\tcc", "part\tpart003.gguf\t128290784\tdd", "")

    @Test fun fourPartsOfTheRealModel() {
        val m = AiModel.parse(ok)!!
        assertEquals("gemma-4-E2B_q4_0-it.gguf", m.name)
        assertEquals(3349516256L, m.size)
        assertEquals("fa401b55b07ee70a54c6dae3903c783a6e65064312529ea57175cb5f8dec6634", m.sha)
        assertEquals(listOf("part000.gguf", "part001.gguf", "part002.gguf", "part003.gguf"), m.parts.map { it.name })
    }

    @Test fun partsThatDoNotAddUpAreRefused() {
        assertNull(AiModel.parse(ok.filter { !it.contains("part003") }))
        assertNull(AiModel.parse(ok.filter { !it.startsWith("model") }))
        assertNull(AiModel.parse(emptyList()))
    }
}

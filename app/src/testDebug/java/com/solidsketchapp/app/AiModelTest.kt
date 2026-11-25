package com.solidsketchapp.app

import com.solidsketchapp.app.ai.AiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** AI-0d: the manifest written by scripts/pack_model.ps1 / .sh. */
class AiModelTest {
    private val ok = listOf(
        "model\tgemma-4-E2B-it_qualcomm_sm8750.litertlm\t3016294400\t41DD675FBE735B6029012B5576A5716BAC614FD8156DE0128DB4C9DFF3CEBD4E",
        "part\tpart000.litertlm\t1073741824\taa", "part\tpart001.litertlm\t1073741824\tbb", "part\tpart002.litertlm\t868810752\tcc", "")

    @Test fun threePartsOfTheRealModel() {
        val m = AiModel.parse(ok)!!
        assertEquals("gemma-4-E2B-it_qualcomm_sm8750.litertlm", m.name)
        assertEquals(3016294400L, m.size)
        assertEquals("41dd675fbe735b6029012b5576a5716bac614fd8156de0128db4c9dff3cebd4e", m.sha)
        assertEquals(listOf("part000.litertlm", "part001.litertlm", "part002.litertlm"), m.parts.map { it.name })
    }

    @Test fun partsThatDoNotAddUpAreRefused() {
        assertNull(AiModel.parse(ok.filter { !it.contains("part002") }))
        assertNull(AiModel.parse(ok.filter { !it.startsWith("model") }))
        assertNull(AiModel.parse(emptyList()))
    }
}

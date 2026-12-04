package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The user guide as skill sections (tools/guide/split_guide.py, owner 2026-12-04): small, each tool line valid, and loaded
 *  only for a question about using the app (a drawing task keeps its recipe and its context). */
class AiGuideTest {
    private val all = AiSkills.fromDir(File(System.getProperty("ss.root") ?: "..", "app/src/debug/assets/ai/skills"))
    private val guide = all.filter { it.name.startsWith("guide-") }

    @Test fun everySectionIsSmallAndItsToolLineIsValid() {
        assertTrue("${guide.size} guide sections", guide.size >= 80)
        for (s in guide) {
            assertTrue("${s.name}: ${s.body.length} chars", s.body.length <= 1800)
            assertTrue("${s.name} has no trigger", s.triggers.isNotEmpty())
            s.body.lines().filter { it.startsWith("{\"tool\"") }.forEach { assertTrue("${s.name}: $it", AiAgent.validate(it) is AiAgent.Parsed.Tool) }
        }
    }

    private fun pick(req: String) = AiSkills.choose(all, req, emptyList(), 2000).skills.map { it.name }

    @Test fun aQuestionLoadsItsSection() {
        assertEquals("guide-c1-mirror", pick("How do I mirror a body?").first { it.startsWith("guide-") })
        assertEquals("guide-c2-polar-array", pick("how can I make a polar array in Sky mode").first { it.startsWith("guide-c2") })
        assertTrue(pick("ازاي أعمل fillet؟").any { it.startsWith("guide-") && it.contains("fillet") })
    }

    @Test fun aModellingTaskLoadsNoGuideSection() {
        for (r in listOf("Make a box 40 x 30 x 20 and fillet the top edges R3", "Model the part in the attached drawing. Bushing with counterbore",
                "mirror B1 across x = 0"))
            assertTrue("$r -> ${pick(r)}", pick(r).none { it.startsWith("guide-") })
    }
}

class AiGuideQuestionTest {
    private val all = AiSkills.fromDir(java.io.File(System.getProperty("ss.root") ?: "..", "app/src/debug/assets/ai/skills"))

    /** A question answered from a guide section gets the same small prompt as its training turns (no tool list), well
     *  under the phone context; a modelling task keeps the full prompt. */
    @Test fun aQuestionGetsTheSmallSystemItWasTrainedOn() {
        val q = "How do I mirror a body?"
        val block = AiSkills.promptBlock(AiSkills.choose(all, q, emptyList(), 2000))
        val sys = AiAgent.questionSystem(block)
        org.junit.Assert.assertNotNull(sys)
        assertTrue(sys!!.startsWith(AiAgent.systemFor(emptySet())))
        assertTrue("${sys.length} chars", sys.length < AiMap.PROMPT_CHARS)
        org.junit.Assert.assertNull(AiAgent.questionSystem(AiSkills.promptBlock(AiSkills.choose(all, "Make a box 40 x 30 x 20", emptyList(), 2000))))
    }
}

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

    @Test fun everyChapterAndWorkedExampleHasItsSections() {
        // owner 2026-12-04: one section per tool and one per worked example; the two-column contents page hid chapters 3 and 4
        // and the crankshaft project
        val names = guide.map { it.name }
        for (c in 1..4) assertTrue("chapter $c: ${names.filter { it.startsWith("guide-c$c-") }}", names.count { it.startsWith("guide-c$c-") } >= 3)
        for (w in listOf("guide-c1-9-project-a-crankshaft", "guide-c4-a-the-drawing", "guide-c4-b-by-hand", "guide-c4-c-the-ai-assistant-builds",
                "guide-c3-request-1-10-agents", "guide-c3-request-3-50-agents"))
            assertTrue("$w missing", names.any { it.startsWith(w) })
        assertTrue(guide.first { it.name.startsWith("guide-c4-b-by-hand") }.body.contains("{\"tool\":\"hexBolt\""))
    }

    @Test fun theCrankshaftSectionsAreTheExamAnswer() {
        // owner 2026-12-04: the guide's crankshaft project is the CS-4L60 exam answer, excluded like crankshaft-example:
        // never loaded for a crankshaft / CS-4L60 request, never in the training data
        val crank = guide.filter { it.name.startsWith("guide-c1-9-project") || it.name == "guide-c1-the-drawing-cs-4l60" ||
            it.name.startsWith("guide-c1-crankshaft-step-") || it.name == "guide-c1-the-check" }
        assertEquals(crank.map { it.name }.toString(), 30, crank.size)
        for (r in listOf("Build the crankshaft CS-4L60 from this drawing", "how do I make the crankshaft web?", "ازاي أعمل عمود الكرنك؟",
                "crankshaft step 11", "How do I check the CS-4L60 volume?"))
            assertTrue("$r -> ${pick(r)}", pick(r).none { n -> crank.any { it.name == n } })
        assertTrue(crank.all { AiSkills.examAnswer(it) })
        assertTrue(AiSkills.trainable(all).none { s -> crank.any { it.name == s.name } || s.name == "crankshaft-example" })
        assertTrue(AiSkills.trainable(all).any { it.name == "guide-c1-mirror" })
    }

    private fun pick(req: String) = AiSkills.choose(all, req, emptyList(), 4400).skills.map { it.name }   // 2,000 in the old chars/4 units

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
        val block = AiSkills.promptBlock(AiSkills.choose(all, q, emptyList(), 4400))   // 2,000 in the old chars/4 units
        val sys = AiAgent.questionSystem(block)
        org.junit.Assert.assertNotNull(sys)
        assertTrue(sys!!.startsWith(AiAgent.systemFor(emptySet())))
        assertTrue("${sys.length} chars", sys.length < AiMap.PROMPT_CHARS)
        org.junit.Assert.assertNull(AiAgent.questionSystem(AiSkills.promptBlock(AiSkills.choose(all, "Make a box 40 x 30 x 20", emptyList(), 2000))))
    }
}

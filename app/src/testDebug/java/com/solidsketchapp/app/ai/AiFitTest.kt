package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner's S25 Ultra 2026-12-08 (recordings 2-8): every model turn overflowed the NPU build's 4,096-token window
 *  (4,166 .. 4,344), even "انت مين؟" with no skills: the full agent prompt alone is about 4,000 tokens there. */
class AiFitTest {
    private val ctx = 4096
    private fun est(s: String) = AiSkills.approxTokens(s)

    @Test fun theEstimateMatchesThePhone() {   // phone 2026-12-08: the old system(a) + a short first message = 4,310 tokens
        // owner 2026-12-18 "الأمثلة تقل": the shrunk prompt is 1,667 real Gemma 4 tokens; the app's estimate is about 2,800 here
        val n = est(AiAgent.SYSTEM_PROMPT + "\nYou are Agent 1 of 1. Do only this task: انت مين؟\n" + "x".repeat(300))
        assertTrue("estimate $n", n in 2400..3200)
    }

    @Test fun generalQuestionsTakeTheLightPrompt() {
        for (q in listOf("انت مين؟", "و بتعمل ايه هنا", "who are you?", "what can you do", "النهاردة ايه ؟", "hello", "انت فاهم انا عاوز ايه ؟")) {
            assertTrue(q, AiAgent.isChat(q))
            val f = AiAgent.fitSystem(q, ctx, skillsBlock = "\n# Skill: solidsketch-commands\n" + "y".repeat(3600))
            assertEquals(q, "light", f.kind)
            assertTrue(q, est(f.system) < 400)
        }
    }

    @Test fun modellingRequestsAreNotChat() {
        for (q in listOf("اعمل صندوق 40×20×10", "sphere d 30 at x 0 y 0 z 50", "عاوز اعمل انحناء للاسطوانة ٩٠ درجة",
                "المكعب اللي أنا حددته اعملي ليه twist حول محور z مقداره 30 درجة", "make a flange 80 mm")) assertTrue(q, !AiAgent.isChat(q))
    }

    @Test fun theWorstCaseFitsByDroppingSkillsThenTools() {
        // solidsketch-commands 907 + the 2 largest skills (611 + 474) + learned rules, a selection and history on top
        val skills = "\n# Skill: solidsketch-commands\n" + "c".repeat(3000) + "\n# Skill: recipe-crank-shaft\n" + "r".repeat(2000) +
            "\n# Skill: recipe-sketch-extrude\n" + "s".repeat(1600) + "\n# Skill: learned-rules\n" + "l".repeat(400)
        val req = "المكعب اللي أنا حددته اعملي ليه twist حول محور z مقداره 30 درجة"
        val f = AiAgent.fitSystem(req, ctx, skills, reserve = AiAgent.RESERVE)
        assertTrue("${f.kind} ${est(f.system)}", est(f.system) + AiAgent.RESERVE <= ctx)
        assertTrue(f.kind, f.kind == "compact" || f.kind == "no-skills")
        assertTrue(f.system.contains("twist") || f.system.contains("bend"))   // no tool: says so, points to Sky-mode bend
    }

    @Test fun aBigWindowKeepsTheFullPrompt() {
        val f = AiAgent.fitSystem("make a box 10 x 10 x 10", 32768, "\n# Skill: x\nabc")
        assertEquals("full", f.kind); assertTrue(f.system.startsWith(AiAgent.SYSTEM_PROMPT))
    }
}

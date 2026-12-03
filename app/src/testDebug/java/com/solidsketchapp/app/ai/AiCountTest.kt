package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The number of agents comes only from the user's own message (owner 2026-12-03), never from the model. */
class AiCountTest {
    private fun n(s: String) = AiCount.read(s).agents

    @Test fun englishDigitsAndWords() {
        assertEquals(5, n("5 agents: make spheres"))
        assertEquals(12, n("agents: 12, build a row of pins"))
        assertEquals(12, n("Agents = 12"))
        assertEquals(3, n("Use three agents for this"))
        assertEquals(25, n("twenty-five agents, each makes a box"))
        assertEquals(25, n("twenty five agents"))
        assertEquals(1, n("one agent: a box"))
        assertEquals(2, n("2 agents: a plate with two pins; three spheres in a row"))
        assertEquals(50, n("50 agents"))
    }

    @Test fun arabicDigits() {
        assertEquals(5, n("٥ وكلاء: كور في صف"))
        assertEquals(10, n("عاوز 10 وكلاء يعملوا لوح"))
        assertEquals(10, n("عاوز ١٠ وكلاء"))
        assertEquals(3, n("٣ وكلاء: لوح قاعدة بمسمارين؛ تلات كور في صف؛ ارسم وردة"))
        assertEquals(7, n("الوكلاء: ٧"))
    }

    @Test fun arabicWords() {
        assertEquals(20, n("عشرين وكيل"))
        assertEquals(20, n("عاوز عشرين وكيل يعملوا كور"))
        assertEquals(2, n("وكيلين: لوح؛ كور"))
        assertEquals(3, n("تلات وكلاء"))
        assertEquals(3, n("ثلاثة وكلاء"))
        assertEquals(25, n("خمسة وعشرين وكيل"))
        assertEquals(11, n("حداشر وكيل"))
        assertEquals(15, n("خمستاشر وكيل"))
        assertEquals(40, n("أربعين وكيل"))
        assertEquals(1, n("وكيل واحد يعمل صندوق"))
    }

    @Test fun tasksCountOnlyWhenEachHasItsOwnAgent() {
        assertEquals(3, n("عندي ٣ مهمات، عاوز كل مهمة ينفذها وكيل لوحده: قاعدة؛ مكعب؛ كور"))
        assertEquals(4, n("4 tasks, one agent each: a; b; c; d"))
        assertEquals(1, n("do these 3 tasks: a; b; c"))
    }

    @Test fun noNumberIsOneAgent() {
        assertEquals(1, n("Make a box 40 mm wide"))
        assertEquals(1, n("a plate with 2 pins; three spheres in a row"))
        assertEquals(1, n("اعمل لوح عليه ٤ مسامير"))
        assertEquals(1, n("an agent should make 3 boxes"))
        assertEquals(0, AiCount.read("Make 3 boxes").asked)
    }

    @Test fun overFiftyIsCappedAndSaid() {
        val r = AiCount.read("80 agents: spheres")
        assertEquals(50, r.agents); assertEquals(80, r.asked); assertTrue(r.capped)
        assertEquals(50, n("ستين وكيل"))
        assertTrue(AiCount.read("ستين وكيل").capped)
        assertFalse(AiCount.read("50 agents").capped)
        assertTrue(AiCount.limitLine(r, false).contains("50"))
        // the emulator run's two requests (plan many)
        assertEquals(60, AiCount.read("٦٠ وكيل: كل وكيل يعمل لوح قاعدة بمسمارين").asked)
        assertEquals(50, AiCount.read("50 agents, each makes three spheres in a row").agents)
        assertTrue(AiCount.limitLine(r, true).contains("٥٠") || AiCount.limitLine(r, true).contains("50"))
    }
}

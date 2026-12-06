package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The status timer (every N minutes, default 20, set in the chat, off) and the three-part status text. */
class AiTeamStatusTest {
    private val MIN = 60_000L

    @Test fun defaultTwentyMinutes() {
        val t = AiTeamStatus.Timer(start = 0)
        assertEquals(20, t.everyMin)
        assertFalse(t.due(19 * MIN))
        assertTrue(t.due(20 * MIN))
        t.reported(20 * MIN)
        assertFalse(t.due(39 * MIN)); assertTrue(t.due(40 * MIN + 1))
    }

    @Test fun userSetsTheIntervalAndAnAskedStatusRestartsIt() {
        val t = AiTeamStatus.Timer(start = 0)
        t.set(5, 2 * MIN)
        assertFalse(t.due(6 * MIN)); assertTrue(t.due(7 * MIN))
        t.reported(7 * MIN)  // "فين وصلنا" at 7 min: the next one 5 min later
        assertFalse(t.due(11 * MIN)); assertTrue(t.due(12 * MIN))
        t.set(0, 12 * MIN)
        assertFalse(t.due(1000 * MIN))  // off
        assertEquals(20, AiTeamStatus.Timer(start = 0, everyMin = 20).everyMin)
    }

    @Test fun threePartsInTheUsersLanguage() {
        val v = AiTeamStatus.View(done = 1, total = 3, worker = "step 2 of 3 (Copy), try 1 of 3", reviewer = "step 1 passed: +1 body, closed",
            waiting = "", elapsedMin = 4, paused = false)
        val en = AiTeamStatus.text(v, ar = false)
        assertTrue(en, en.contains("Worker:") && en.contains("Reviewer:") && en.contains("Waiting on you: nothing"))
        assertTrue(en.contains("1 of 3"))
        val ar = AiTeamStatus.text(v.copy(waiting = "step 2 failed 3 times"), ar = true)
        assertTrue(ar, ar.contains("العامل") && ar.contains("المراجع") && ar.contains("مستني منك"))
        assertTrue(ar.contains("step 2 failed 3 times"))
    }
}

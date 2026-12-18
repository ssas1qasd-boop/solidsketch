package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** owner 2026-12-18 "هنعمل رقم ١": the model copies the corner and the edge distances; the app works out x and y. */
class AiCornerHoleTest {
    private val line = """{"tool":"cornerHole","body":"Box 1","d":7,"corner":"all","ex":8,"ey":8,"depth":0,"cbore":0,"cdepth":0}"""
    private val box = doubleArrayOf(-47.5, -37.5, 0.0, 47.5, 37.5, 13.0)   // 95 x 75 x 13 at the origin

    private fun call(l: String): AiAgent.Call.CornerHole {
        val p = AiAgent.validate(l); assertTrue("$p", p is AiAgent.Parsed.Tool)
        return (p as AiAgent.Parsed.Tool).call as AiAgent.Call.CornerHole
    }

    @Test fun theLineParsesPassesTheGrammarAndWritesBackTheSame() {
        assertTrue(AiCommands.allowed(line))
        assertEquals(line, AiCommands.line(call(line)))
        for (c in listOf("+x+y", "+x-y", "-x+y", "-x-y")) assertTrue(c, AiCommands.allowed(line.replace("\"all\"", "\"$c\"")))
        assertTrue(!AiCommands.allowed(line.replace("\"all\"", "\"front-left\"")))
        assertTrue(AiAgent.validate(line.replace("\"all\"", "\"xy\"")) is AiAgent.Parsed.Invalid)
    }

    @Test fun theAppPutsEachCornerAtTheEdgeDistances() {
        val pts = AiAgent.cornerPoints(box, "all", 8.0, 8.0, 7.0).map { it.toList() }
        assertEquals(listOf(listOf(-39.5, -29.5), listOf(39.5, -29.5), listOf(39.5, 29.5), listOf(-39.5, 29.5)), pts)
        assertEquals(listOf(39.5, -27.5), AiAgent.cornerPoints(box, "+x-y", 8.0, 10.0, 7.0)[0].toList())
        assertEquals("4 holes Ø7 through at x -39.5 y -29.5, x 39.5 y -29.5, x 39.5 y 29.5, x -39.5 y 29.5",
            AiAgent.cornersWhat(call(line), AiAgent.cornerPoints(box, "all", 8.0, 8.0, 7.0)))
    }

    @Test fun aHoleThatCutsTheEdgeOrHolesThatMeetAreAToolError() {
        for ((ex, ey) in listOf(3.0 to 8.0, 8.0 to 3.0, 45.0 to 8.0, 8.0 to 35.0))
            try { AiAgent.cornerPoints(box, "all", ex, ey, 7.0); throw AssertionError("ex $ex ey $ey should fail") }
            catch (e: IllegalArgumentException) { }
    }
}

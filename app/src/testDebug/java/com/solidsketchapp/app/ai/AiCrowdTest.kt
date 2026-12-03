package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The UI with up to 50 agents (owner 2026-12-03). */
class AiCrowdTest {
    @Test fun onlyAgentsOnScreenGetAMarker() {
        val g = AiCrowd.groups(listOf(1 to floatArrayOf(100f, 200f), 2 to null, 3 to floatArrayOf(-50f, 200f), 4 to floatArrayOf(300f, 5000f)),
            w = 400f, h = 800f)
        assertEquals(listOf(listOf(1)), g.map { it.agents })
    }

    @Test fun overlappingMarkersAreGrouped() {
        // 1, 2 and 3 within a marker's size of each other; 4 far away
        val g = AiCrowd.groups(listOf(1 to floatArrayOf(100f, 100f), 2 to floatArrayOf(110f, 105f), 3 to floatArrayOf(130f, 120f),
            4 to floatArrayOf(300f, 600f)), w = 400f, h = 800f)
        assertEquals(listOf(listOf(1, 2, 3), listOf(4)), g.map { it.agents })
        assertEquals(113.3f, g[0].x, 0.1f)
    }

    @Test fun fiftyAgentsInAGridMakeFewMarkersWhenSmall() {
        val pts = (1..50).map { n -> n to floatArrayOf(100f + ((n - 1) % 7) * 6f, 300f + ((n - 1) / 7) * 6f) }
        val g = AiCrowd.groups(pts, w = 400f, h = 800f)
        assertEquals(50, g.sumOf { it.agents.size })
        assertTrue(g.size <= 4)
    }

    @Test fun theCameraFollowsOnlyOneToFourAgents() {
        assertFalse(AiCrowd.follow(0))
        for (n in 1..4) assertTrue(AiCrowd.follow(n))
        assertFalse(AiCrowd.follow(5)); assertFalse(AiCrowd.follow(50))
    }

    @Test fun theStripSaysHowManyAreWorking() {
        assertEquals("37 of 50 agents working", AiCrowd.line(37, 50, false))
        assertEquals("50 agents finished", AiCrowd.line(0, 50, false))
        assertEquals("٣٧ من ٥٠ وكيل شغالين", AiCrowd.line(37, 50, true))
    }

    /** More than 4 markers on screen: a single agent's label is its number only (the titles ran into each other, run 47119959137). */
    @Test fun crowdedMarkersHaveShortLabels() {
        assertEquals("Agent 3 · three spheres in a row", AiCrowd.label(listOf(3), 0, "Agent 3 · three spheres in a row", groups = 4))
        assertEquals("3", AiCrowd.label(listOf(3), 0, "Agent 3 · three spheres in a row", groups = 5))
        assertEquals("2/7", AiCrowd.label(listOf(1, 2, 3, 4, 5, 6, 7), 2, "", groups = 2))
    }
}

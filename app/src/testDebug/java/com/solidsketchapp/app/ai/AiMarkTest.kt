package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class AiMarkTest {
    /** An agent that could not do its task shows a cross, like the summary line, never a tick. */
    @Test fun aFailedAgentShowsACross() {
        assertEquals("✗", mark(AiAgents.State.FAILED))
        assertEquals("✓", mark(AiAgents.State.DONE))
    }
}

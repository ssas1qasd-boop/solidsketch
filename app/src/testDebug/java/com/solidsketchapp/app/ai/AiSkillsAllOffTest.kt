package com.solidsketchapp.app.ai

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner 2026-12-08: one button turns every skill off, one turns them all on; the names-only index then lists none. */
class AiSkillsAllOffTest {
    private val dir = File("src/debug/assets/ai/skills").takeIf { it.exists() } ?: File("app/src/debug/assets/ai/skills")
    private val all = AiSkills.fromDir(dir)

    @Test fun allOffListsEverySkillAndTheIndexIsEmpty() {
        val off = AiSkills.allOff(all)
        assertTrue(all.size > 20)
        assertEquals(all.map { it.name }.toSet(), off)
        assertEquals(emptyList<AiSkills.Skill>(), AiSkills.withoutDisabled(all, off))
        assertEquals("", AiAgent.skillIndex(AiSkills.withoutDisabled(all, off)))
    }

    @Test fun allOnIsTheEmptySetAndTheIndexIsBackAndOneSwitchStillWorks() {
        assertEquals(all, AiSkills.withoutDisabled(all, emptySet()))
        assertTrue(AiAgent.skillIndex(AiSkills.withoutDisabled(all, emptySet())).contains("recipe-flange"))
        val one = AiAgent.skillIndex(AiSkills.withoutDisabled(all, setOf("recipe-flange")))
        assertTrue(!one.contains("recipe-flange") && one.contains("recipe-plate"))
    }
}

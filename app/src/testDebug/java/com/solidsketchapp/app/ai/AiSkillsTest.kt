package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The built-in skills in app/src/debug/assets/ai/skills parse, fit the budget, and are chosen right. */
class AiSkillsTest {
    private val dir = listOf(File("src/debug/assets/ai/skills"), File("app/src/debug/assets/ai/skills")).first { it.isDirectory }

    private fun load(): List<AiSkills.Skill> = dir.listFiles()!!.filter { it.isDirectory }.sortedBy { it.name }.map { d ->
        val refs = File(d, "reference").listFiles()?.associate { "reference/${it.name}" to it.readText() } ?: emptyMap()
        assertNotNull("${d.name}: SKILL.md header", AiSkills.build(File(d, "SKILL.md").readText(), refs, true))
        AiSkills.build(File(d, "SKILL.md").readText(), refs, true)!!
    }

    @Test fun everySkillParsesAndFitsTheBudget() {
        val all = load()
        assertEquals(setOf("solidsketch-commands", "scene-tools", "drawing-reading", "shape-to-commands", "crankshaft-example", "learned-rules",
            "recipe-plate", "recipe-flange", "recipe-stepped-shaft", "recipe-bushing", "recipe-l-bracket", "recipe-crank-shaft", "recipe-sketch-extrude"),
            all.map { it.name }.filter { !it.startsWith("guide-") }.toSet())   // guide-*: AiGuideTest
        for (s in all) {
            assertTrue("${s.name} description", s.description.length in 20..300)
            assertTrue("${s.name} body ${s.tokens} tokens", s.tokens <= 3300)   // 1,500 in the old chars/4 units (estimate x2.2 since 2026-12-08)
            assertEquals("${s.name}: folder = name", true, File(dir, s.name).isDirectory)
        }
    }

    @Test fun commandsSkillIsAlwaysLoaded() {
        val c = AiSkills.choose(load(), "create box", emptyList(), 3000)
        assertEquals("solidsketch-commands", c.skills.first().name)
    }

    @Test fun pdfDrawingLoadsDrawingReadingNotTheCrankExampleForTheCrank() {
        val c = AiSkills.choose(load(), "build this crankshaft drawing", listOf("application/pdf"), 4000)
        assertTrue(c.note, c.skills.count { it.name != AiSkills.LEARNED } <= AiSkills.MAX_BODIES)  // learned-rules takes no place (ladder fix 1)
        assertFalse(c.note, c.skills.any { it.name == "crankshaft-example" })
        val c2 = AiSkills.choose(load().filter { !it.always }, "make this part", listOf("application/pdf"), 4000)
        assertTrue(c2.note, c2.skills.any { it.name == "drawing-reading" })
    }

    @Test fun sectionAndHeader() {
        val ref = File(dir, "drawing-reading/reference/GENERAL-DRAWING-RULES.md").readText()
        val e = AiSkills.section(ref, "E")
        assertNotNull(e); assertTrue(e!!.contains("Counterbore"))
        val (h, body) = AiSkills.parse("---\nname: x\ndescription: y\n---\nhello")
        assertEquals("x", h["name"]); assertEquals("hello", body)
    }
}

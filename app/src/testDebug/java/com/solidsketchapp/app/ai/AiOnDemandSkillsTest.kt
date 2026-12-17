package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Owner 2026-12-08 ~08:35 UTC: the skills are not in the system prompt; the model loads one on demand with {"load_skill":"<name or words>"}. */
class AiOnDemandSkillsTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val all = AiSkills.fromDir(File(root, "app/src/debug/assets/ai/skills"))
    private fun est(s: String) = AiSkills.approxTokens(s)

    @Test fun loadSkillIsInTheGrammarAndTheValidator() {
        val line = """{"load_skill":"recipe-flange"}"""
        assertTrue(AiCommands.allowed(line))
        val c = (AiAgent.validate(line) as AiAgent.Parsed.Tool).call as AiAgent.Call.LoadSkill
        assertEquals("recipe-flange", c.skill); assertTrue(!c.changes)
        assertTrue(AiCommands.allowed("""{"load_skill":"how do I save a project"}"""))
        assertTrue(!AiCommands.allowed("""{"load_skill":""}"""))
    }

    @Test fun anExactNameLoadsThatSkill() {
        val t = AiSkills.load(all, "recipe-flange")
        assertTrue(t, t.startsWith("# Skill: recipe-flange")); assertTrue(t.length <= 6200)
    }

    @Test fun wordsFindTheBestSkillAndNonsenseSaysWhatExists() {
        assertTrue(AiSkills.load(all, "flange").startsWith("# Skill: recipe-flange"))
        val e = try { AiSkills.load(all, "qqqzzz"); "" } catch (x: IllegalStateException) { x.message!! }
        assertTrue(e, e.startsWith("no skill") && e.contains("recipe-flange"))
    }

    @Test fun theIndexIsShortAndHasNoGuideOrExamAnswer() {
        val line = AiAgent.skillIndex(all)
        assertTrue(line, line.contains("recipe-flange") && line.contains("drawing-reading") && line.contains("load_skill"))
        assertTrue(line, !line.contains("guide-") && !line.contains("crankshaft-example"))
        assertTrue("index ${est(line)} tokens", est(line) < 1000)   // stage 6: name + one-line description each (~875 tokens on 2026-12-17)
        assertEquals("", AiAgent.skillIndex(emptyList()))
    }

    @Test fun at8192TheFullPromptWithTheIndexLeavesTheRoom() {
        val f = AiAgent.fitSystem("make a flange 80 mm", 8192, "", AiAgent.skillIndex(all))
        assertEquals("full", f.kind)
        assertTrue(est(f.system) + AiAgent.RESERVE <= 8192 - 2500)   // the 8192 window keeps >= 2,500 more tokens than before for the work
        assertTrue(f.system.contains("load_skill"))
    }

    @Test fun at4096TheIndexIsTheFirstThingDropped() {
        val f = AiAgent.fitSystem("make a flange 80 mm", 4096, "", AiAgent.skillIndex(all))
        assertTrue(f.kind, f.kind != "light"); assertTrue(est(f.system) + AiAgent.RESERVE <= 4096)
    }
}

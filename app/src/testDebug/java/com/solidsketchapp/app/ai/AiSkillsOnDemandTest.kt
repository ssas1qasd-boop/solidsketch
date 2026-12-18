package com.solidsketchapp.app.ai

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Owner 2026-12-17: every skill is off by default (solidsketch-commands too); a request turns on only the skills it
 *  needs, for that request only; the user may keep one on; the token counts are Gemma's real ones when measured. */
class AiSkillsOnDemandTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val dir = File(root, "app/src/debug/assets/ai/skills")
    private val all = AiSkills.fromDir(dir)
    private val byDefault = AiSkills.forRequest(all, emptySet())
    private fun chosen(skills: List<AiSkills.Skill>, req: String) = AiSkills.choose(skills, req, emptyList(), 100_000).skills.map { it.name }

    @Test fun noSkillIsAlwaysOnByDefaultButEveryOneCanStillBeLoaded() {
        assertTrue(all.any { it.always })                       // the files still say load: always (training data unchanged)
        assertTrue(byDefault.none { it.always })
        val index = AiAgent.skillIndex(byDefault)
        assertTrue(index, index.contains("solidsketch-commands") && index.contains("recipe-flange"))
    }

    @Test fun aRequestThatDoesNotNeedTheCommandsSkillNoLongerGetsIt() {
        assertTrue(chosen(all, "hello").contains("solidsketch-commands"))          // before: always
        assertTrue(!chosen(byDefault, "hello").contains("solidsketch-commands"))   // now: off
    }

    @Test fun aRequestThatNeedsItTurnsItOn() {
        assertTrue(chosen(byDefault, "make a box 20 x 20 x 10 mm").contains("solidsketch-commands"))
        assertTrue(chosen(byDefault, "اعمل اسطوانة قطرها 50 مم").contains("solidsketch-commands"))
    }

    /** Owner 2026-12-17: every command to use the program turns solidsketch-commands on, whatever its words. */
    @Test fun everyCommandRequestTurnsTheCommandsSkillOn() {
        val commands = AiCommands.TABLE.flatMap { listOf(it.en, it.ar) } + listOf(
            "plate 100 x 60 x 5 mm", "make a flange", "add a hole d 6 at x 10 y 0", "fillet the top edges r 2",
            "draw a bolt M12", "show Cylinder 2", "what is there?", "اعمل لوح 100 في 60 سمك 5", "ارسم فلانشة", "ضيف ثقب قطر 6",
            "غير ارتفاع الصندوق ل 30", "احذف الكرة", "وريني الاسطوانة", "شطف الحرف 1 مم")
        val missed = commands.filter { !chosen(byDefault, it).contains(AiSkills.COMMANDS) }
        assertEquals(emptyList<String>(), missed)
        assertTrue(!AiSkills.isCommand("hello") && !AiSkills.isCommand("شكرا"))
    }

    @Test fun aSkillSwitchedOnByTheUserStaysOn() {
        assertTrue(chosen(AiSkills.forRequest(all, setOf("recipe-flange")), "hello").contains("recipe-flange"))
    }

    @Test fun loadSkillWorksOnASkillThatIsOffAndNamesIt() {
        val t = AiSkills.load(byDefault, "recipe-flange")
        assertEquals("recipe-flange", AiSkills.loadedName(t))
        assertEquals(null, AiSkills.loadedName("no skill here"))
    }

    @Test fun realTokensReplaceTheEstimateOnlyForTheSameText() {
        val s = all.first { it.name == "recipe-flange" }
        val keep = AiSkills.realTokens
        try {
            AiSkills.loadRealTokens("""{"by_sha":{"${AiSkills.bodyKey(s.body)}":123}}""")
            assertEquals(123, s.tokens); assertTrue(s.tokensMeasured)
            val changed = s.copy(body = s.body + "\n- one more rule")
            assertEquals(AiTokens.count(changed.body), changed.tokens); assertEquals(AiTokens.measured, changed.tokensMeasured)
            AiSkills.loadRealTokens("not json")                   // bad text: nothing changes
            assertEquals(123, s.tokens)
        } finally { AiSkills.realTokens = keep }
    }

    /** When the build made assets/ai/skills-tokens.json (tools/ai_skill_tokens.py), its body hashes match the app's parse. */
    @Test fun theBuildsCountsMatchEveryBuiltInSkill() {
        val f = File(dir.parentFile, "skills-tokens.json")
        assumeTrue(f.isFile)
        val keep = AiSkills.realTokens
        try {
            AiSkills.loadRealTokens(f.readText())
            val missing = all.filter { !it.tokensMeasured }.map { it.name }
            assertEquals(emptyList<String>(), missing)
        } finally { AiSkills.realTokens = keep }
    }
}

package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Saved skills (owner 2026-12-06): save, load, run, parameters, export / import, chat commands. */
class AiTeamSkillTest {
    private fun dir(): File = Files.createTempDirectory("team-skills").toFile()

    private val steps = listOf(AiTeamSkill.SkillStep("Disc", "cylinder d 80 h 10"), AiTeamSkill.SkillStep("Copies", "copy it 6 times gap 8"))

    @Test fun saveFromStepsTurnsNamedNumbersIntoParameters() {
        val s = AiTeamSkill.fromSteps("فلانشة 6 خروم", steps, mapOf("n" to "6", "d" to "80"), everyMin = 5)
        assertEquals("cylinder d {d} h 10", s.steps[0].text)
        assertEquals("copy it {n} times gap 8", s.steps[1].text)
        assertEquals(mapOf("n" to "6", "d" to "80"), s.params)
        assertEquals(5, s.everyMin)
        assertTrue(s.triggers.contains("فلانشة 6 خروم"))
        // a number written against a letter ("40x20") is a parameter too; 140 or 4.0 are not 40
        val r = AiTeamSkill.fromSteps("block", listOf(AiTeamSkill.SkillStep("E", "extrude a 40x20 rectangle 10 mm at x 140 y 4.0")), mapOf("w" to "40"))
        assertEquals("extrude a {w}x20 rectangle 10 mm at x 140 y 4.0", r.steps[0].text)
    }

    @Test fun expandUsesDefaultsAndOverridesAndAsksForMissing() {
        val s = AiTeamSkill.fromSteps("flange", steps, mapOf("n" to "6", "d" to "80"))
        assertEquals(listOf("cylinder d 80 h 10", "copy it 6 times gap 8"), (s.expand(emptyMap()) as AiTeamSkill.Expanded.Ok).texts)
        assertEquals(listOf("cylinder d 100 h 10", "copy it 3 times gap 8"), (s.expand(mapOf("n" to "3", "d" to "100")) as AiTeamSkill.Expanded.Ok).texts)
        val noDefault = s.copy(params = linkedMapOf("n" to "", "d" to "80"))
        assertEquals("n", (noDefault.expand(emptyMap()) as AiTeamSkill.Expanded.Missing).param)
        // the expanded texts are the team's checked steps (one undo group each)
        val planned = AiTeamPlan.split((s.expand(mapOf("n" to "2")) as AiTeamSkill.Expanded.Ok).texts.joinToString("; "))!!
        assertEquals(2, (planned[1].ops.single() as AiTeamPlan.Op.Copy).n)
    }

    @Test fun storeSavesLoadsRenamesSetsDeletesAndSurvivesANewStore() {
        val d = dir()
        val st = AiTeamSkillStore(d)
        st.save(AiTeamSkill.fromSteps("flange", steps, mapOf("n" to "6")))
        st.save(AiTeamSkill.fromSteps("plate", listOf(AiTeamSkill.SkillStep("P", "box 50 x 40 x 6")), emptyMap()))
        val again = AiTeamSkillStore(d)  // e.g. after an app update: the files stay
        assertEquals(listOf("flange", "plate"), again.all().map { it.name })
        assertNotNull(again.find("FLANGE"))
        assertNotNull(again.find("flange"))
        again.rename("flange", "flange 6 holes")
        assertNull(again.find("flange")); assertNotNull(again.find("flange 6 holes"))
        again.setParams("flange 6 holes", mapOf("n" to "8"))
        assertEquals("8", AiTeamSkillStore(d).find("flange 6 holes")!!.params["n"])
        assertTrue(again.delete("plate"))
        assertEquals(listOf("flange 6 holes"), AiTeamSkillStore(d).all().map { it.name })
        try { again.save(AiTeamSkill.fromSteps("flange 6 holes", steps, emptyMap()), replace = false); fail("same name twice") } catch (e: IllegalArgumentException) { }
    }

    @Test fun exportImportRoundTripAndRejectsOtherFiles() {
        val s = AiTeamSkill.fromSteps("flange", steps, mapOf("n" to "6"), everyMin = 10)
        val json = AiTeamSkill.export(s)
        assertTrue(json.contains("\"format\":\"solidsketch-skill\""))
        val back = AiTeamSkill.import(json)
        assertEquals(s.name, back.name); assertEquals(s.steps, back.steps); assertEquals(s.params, back.params); assertEquals(10, back.everyMin)
        for (bad in listOf("{}", "not json", """{"format":"solidsketch","version":1}""", """{"format":"solidsketch-skill","version":9,"name":"x","steps":[]}""",
                """{"format":"solidsketch-skill","version":1,"name":"","steps":[{"title":"a","text":"b"}]}""",
                """{"format":"solidsketch-skill","version":1,"name":"x","steps":[]}""")) {
            try { AiTeamSkill.import(bad); fail(bad) } catch (e: IllegalArgumentException) { }
        }
        val st = AiTeamSkillStore(dir())
        st.save(back)
        val dup = st.importFile(json)  // the same name again: kept as "flange (2)"
        assertEquals("flange (2)", dup.name)
    }

    @Test fun chatCommands() {
        assertEquals(AiTeamSkill.Cmd.Save("فلانشة 6 خروم", emptyMap()), AiTeamSkill.command("احفظ الخطوات دي باسم فلانشة 6 خروم"))
        assertEquals(AiTeamSkill.Cmd.Save("", emptyMap()), AiTeamSkill.command("احفظ الطريقة دي كـ skill"))
        assertEquals(AiTeamSkill.Cmd.Save("flange", mapOf("n" to "6", "d" to "80")), AiTeamSkill.command("save this as skill flange with parameters n=6 d=80"))
        assertEquals(AiTeamSkill.Cmd.Run("فلانشة", emptyMap()), AiTeamSkill.command("شغّل skill فلانشة"))
        assertEquals(AiTeamSkill.Cmd.Run("flange", mapOf("n" to "8")), AiTeamSkill.command("run skill flange n=8"))
        assertEquals(AiTeamSkill.Cmd.List, AiTeamSkill.command("skills"))
        assertEquals(AiTeamSkill.Cmd.List, AiTeamSkill.command("اعرض الskills"))
        assertEquals(AiTeamSkill.Cmd.Delete("flange"), AiTeamSkill.command("delete skill flange"))
        assertEquals(AiTeamSkill.Cmd.Rename("flange", "disc"), AiTeamSkill.command("rename skill flange to disc"))
        assertEquals(AiTeamSkill.Cmd.Set("flange", mapOf("n" to "4")), AiTeamSkill.command("set skill flange n=4"))
        assertNull(AiTeamSkill.command("box 10 x 10 x 10"))
        assertNull(AiTeamSkill.command("make a flange"))
    }

    @Test fun savingNeverTouchesTheModelGrammar() {
        val before = AiCommands.REGEX
        AiTeamSkill.fromSteps("x", steps, mapOf("n" to "6"))
        assertEquals(before, AiCommands.REGEX)
        assertTrue(AiAgent.TOOLS.none { it.name == "copy" })
    }
}

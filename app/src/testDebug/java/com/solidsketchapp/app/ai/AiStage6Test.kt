package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Stage 6 app changes (owner 2026-12-17): the skills index with one-line descriptions, {"unload_skill":"NAME"}, and the
 *  STAGE6-ISSUES fixes for group 6 (Arabic decimal mark), group 7 (requests for two bodies) and group 9 (inch and m). */
class AiStage6Test {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val all = AiSkills.fromDir(File(root, "app/src/debug/assets/ai/skills"))

    // ---- the skills index ----
    @Test fun theIndexHasOneDescribedLinePerSkillAndTheUnloadCommand() {
        val index = AiAgent.skillIndex(all)
        assertTrue(index, index.contains("{\"load_skill\":\"<name>\"}") && index.contains("{\"unload_skill\":\"<name>\"}"))
        val lines = index.lines().filter { it.startsWith("- ") }
        val names = all.filter { !it.name.startsWith("guide-") && !AiSkills.examAnswer(it) }
        assertEquals(names.size, lines.size)
        for (s in names) assertTrue(s.name, lines.any { it.startsWith("- ${s.name}: ") && it.length <= s.name.length + 4 + AiAgent.DESC_MAX })
        assertTrue(lines.first { it.startsWith("- recipe-flange: ") }.contains("flange"))
        assertFalse(index, index.contains("guide-") || index.contains("crankshaft-example"))
        // the text of a skill is not in the index
        assertFalse(index.contains(all.first { it.name == "recipe-flange" }.body.trim().lines().first { it.isNotBlank() && !it.startsWith("#") }))
    }

    @Test fun aLongDescriptionIsCutToOneLine() {
        val d = "word ".repeat(80) + "\nsecond line"
        val o = AiAgent.oneLine(d)
        assertFalse(o.contains('\n')); assertTrue(o.length <= AiAgent.DESC_MAX); assertTrue(o.endsWith("..."))
        assertEquals("short one", AiAgent.oneLine("  short\n one "))
        assertEquals("Recipe for a flange.", AiAgent.oneLine("Recipe for a flange (disc + hub) (AI plan family \"flange\"). More text."))
    }

    // ---- unload_skill ----
    @Test fun unloadSkillIsInTheGrammarAndTheValidator() {
        val line = """{"unload_skill":"recipe-flange"}"""
        assertTrue(AiCommands.allowed(line))
        val c = (AiAgent.validate(line) as AiAgent.Parsed.Tool).call as AiAgent.Call.UnloadSkill
        assertEquals("recipe-flange", c.skill); assertFalse(c.changes)
        assertTrue(AiAgent.validate("""{"unload_skill":""}""") is AiAgent.Parsed.Invalid)
    }

    private class Host(val skills: List<AiSkills.Skill>) : AiAgent.Host {
        var n = 0
        override fun beginChange() {}
        override fun exec(call: AiAgent.Call): String = when (call) {
            is com.solidsketchapp.app.ai.AiAgent.Call.Smooth, is com.solidsketchapp.app.ai.AiAgent.Call.FieldLine, is com.solidsketchapp.app.ai.AiAgent.Call.Groove, is com.solidsketchapp.app.ai.AiAgent.Call.RingGroove, is com.solidsketchapp.app.ai.AiAgent.Call.Opening, is com.solidsketchapp.app.ai.AiAgent.Call.Mountain, is com.solidsketchapp.app.ai.AiAgent.Call.Material, is com.solidsketchapp.app.ai.AiAgent.Call.StudioView, is com.solidsketchapp.app.ai.AiAgent.Call.Lens -> error("scene tool: not in this test host")
            is AiAgent.Call.LoadSkill -> AiSkills.load(skills, call.skill)
            is AiAgent.Call.UnloadSkill -> "unloaded: ${call.skill}"
            is AiAgent.Call.Box -> "created \"Box ${++n}\" (${call.w} x ${call.d} x ${call.h} mm)"
            else -> error("not in this test")
        }
    }

    private fun script(vararg said: String): Pair<MutableList<String>, (String) -> String> {
        val sent = ArrayList<String>(); var i = 0
        return sent to { m: String -> sent += m; said[i++] }
    }

    private val TASK = "make a plate 60 x 40 x 5 mm at x 0 y 0"
    /** The first message as AiAgents sends it on an empty scene: the body list, then the task. */
    private val FIRST = "${AiAgent.bodyList(emptyList(), null)}\nTask: $TASK"
    private val SAID = arrayOf("""{"load_skill":"recipe-plate"}""", """{"tool":"createBox","w":60,"d":40,"h":5,"x":0,"y":0,"z":0}""",
        """{"unload_skill":"recipe-plate"}""", """{"answer":"Made Box 1, a 60 x 40 x 5 mm plate."}""")

    @Test fun unloadReopensTheSessionAndSendsTheTurnsWithoutTheSkillText() {
        val (sent, llm) = script(*SAID)
        var reopened = 0
        val out = AiAgent.run(FIRST, llm, Host(all), request = TASK, reopen = { reopened++ })
        assertTrue(out.toString(), out is AiAgent.Outcome.Done)
        assertEquals(1, reopened)
        assertTrue(sent[1].startsWith("Result: # Skill: recipe-plate"))
        assertEquals("Result: created \"Box 1\" (60.0 x 40.0 x 5.0 mm)", sent[2])
        assertEquals("$FIRST\nDone so far:\n${SAID[1]}\nResult: created \"Box 1\" (60.0 x 40.0 x 5.0 mm)\nunloaded: recipe-plate", sent[3])
        assertFalse(sent[3].contains("# Skill:"))
        assertEquals(3, out.steps.size)   // load, createBox, unload; the answer is not a step
        writeExample(sent)
    }

    @Test fun withoutReopenTheReplyGoesOnInTheSameSession() {
        val (sent, llm) = script(*SAID)
        AiAgent.run(TASK, llm, Host(all), request = TASK)
        assertEquals("unloaded: recipe-plate", sent[3])
    }

    @Test fun aSkillStillLoadedStaysInTheRebuiltMessage() {
        val (sent, llm) = script("""{"load_skill":"recipe-plate"}""", """{"load_skill":"recipe-flange"}""", """{"unload_skill":"Recipe-Plate"}""", """{"answer":"ok"}""")
        AiAgent.run("flange 80 mm", llm, Host(all), reopen = {})
        assertTrue(sent[3].startsWith("flange 80 mm\nDone so far:\n{\"load_skill\":\"recipe-flange\"}\nResult: # Skill: recipe-flange"))
        assertFalse(sent[3].contains("# Skill: recipe-plate"))
        assertTrue(sent[3].endsWith("\nunloaded: recipe-plate"))
    }

    @Test fun unloadingASkillThatIsNotLoadedIsAToolError() {
        val (sent, llm) = script("""{"unload_skill":"recipe-plate"}""", """{"answer":"ok"}""")
        var reopened = 0
        AiAgent.run("hello box", llm, Host(all), reopen = { reopened++ })
        assertEquals(0, reopened)
        assertTrue(sent[1], sent[1].startsWith("Tool error: \"recipe-plate\" is not loaded; no skill is loaded"))
    }

    /** The worked example in app-prompt-format-s6.md comes from this run (system prompt as AiAgents builds it at 8,192). */
    private fun writeExample(sent: List<String>) {
        // as AiAgents builds it: agent 1 of 1 (the region is an example; the app takes it from the plan)
        val a = AiAgents.Agent(1, 1, AiPlan.Task(TASK, TASK, listOf("createBox"), AiPlan.Target.Region(0.0, 0.0, 0.0, 60.0)), null, "s")
        val sys = AiAgent.fitSystem(TASK, 8192, "", AiAgents.system(a).removePrefix(AiAgent.SYSTEM_PROMPT) + AiAgent.skillIndex(all)).system
        assertTrue(sys, sys.contains(".\nSkills (load one") && !sys.contains(").Skills"))
        File(root, "app/build").mkdirs()
        File(root, "app/build/stage6-prompt-example.txt").writeText(buildString {
            append("=== SYSTEM ===\n").append(sys).append("\n")
            sent.forEachIndexed { i, m -> append("=== USER ${i + 1} ===\n").append(m).append("\n=== MODEL ${i + 1} ===\n").append(SAID[i]).append("\n") }
        })
    }

    // ---- group 6: ٫ ----
    @Test fun theArabicDecimalMarkIsAPoint() {
        assertEquals("كرة قطرها 7.5", AiAgent.normTask("كرة قطرها ٧٫٥"))
        assertEquals("اعمل اسطوانة قطرها 12.5 وارتفاعها 7.5 عند x 2 y 3", AiAgent.normTask("اعمل اسطوانة قطرها ١٢٫٥ وارتفاعها ٧٫٥ عند x ٢ y ٣"))
        val c = (AiAgent.validate("""{"tool":"createSphere","d":7.5,"x":0,"y":0,"z":0}""") as AiAgent.Parsed.Tool).call
        assertNull(AiAgent.notInRequest(c, "كرة قطرها ٧٫٥"))
    }

    // ---- group 9: inch and m ----
    @Test fun inchAndMeterBecomeMm() {
        assertEquals("cylinder diameter 50.8 mm height 76.2 mm at x 0 y 0", AiAgent.normTask("cylinder diameter 2 inch height 3 inch at x 0 y 0"))
        assertEquals("cylinder diameter 63.5 mm height 25.4 mm at x 0 y 0", AiAgent.normTask("cylinder diameter 2.5 inch height 1 inch at x 0 y 0"))
        assertEquals("make a box 32000 x 32000 x 5000 mm at x 0 y 0", AiAgent.normTask("make a box 32 x 32 x 5 meters at x 0 y 0"))
        assertEquals("box 2000 mm", AiAgent.normTask("box 2 m"))
        assertEquals("اسطوانة قطرها 50.8 mm", AiAgent.normTask("اسطوانة قطرها ٢ بوصة"))
        // left as they are: mm, cm (already), m3, a word after the number
        assertEquals("box 20 mm", AiAgent.normTask("box 20 mm"))
        assertEquals("box 200 mm", AiAgent.normTask("box 20 cm"))
        assertEquals("5 m3", AiAgent.normTask("5 m3"))
        assertEquals("cube 5 mx", AiAgent.normTask("cube 5 mx"))
        val c = (AiAgent.validate("""{"tool":"createCylinder","d":50.8,"h":76.2,"x":0,"y":0,"z":0}""") as AiAgent.Parsed.Tool).call
        assertNull(AiAgent.notInRequest(c, "cylinder diameter 2 inch height 3 inch at x 0 y 0"))
    }

    // ---- group 7: two bodies ----
    private fun call(j: String) = (AiAgent.validate(j) as AiAgent.Parsed.Tool).call

    @Test fun twoCubesTheFirstAtXZeroPasses() {
        val r = "create two cubes of 20 mm, one at x 0 y 0 and one at x 84 y 0"
        assertTrue(AiAgent.multiBody(r))
        assertNull(AiAgent.notInRequest(call("""{"tool":"createBox","w":20,"d":20,"h":20,"x":0,"y":0,"z":0}"""), r))
        assertNull(AiAgent.notInRequest(call("""{"tool":"createBox","w":20,"d":20,"h":20,"x":84,"y":0,"z":0}"""), r))
        val e = AiAgent.notInRequest(call("""{"tool":"createBox","w":20,"d":20,"h":20,"x":50,"y":0,"z":0}"""), r)
        assertTrue(e, e!!.startsWith("the request gives x 0 or 84"))
    }

    @Test fun boxUnderACylinderAtZZeroPasses() {
        val r = "make a box 66 x 66 x 10 mm at x 0 y 0, put a cylinder diameter 8 mm height 40 mm on top of it at x 0 y 0 z 10, and join them"
        assertTrue(AiAgent.multiBody(r))
        assertNull(AiAgent.notInRequest(call("""{"tool":"createBox","w":66,"d":66,"h":10,"x":0,"y":0,"z":0}"""), r))
        assertNull(AiAgent.notInRequest(call("""{"tool":"createCylinder","d":8,"h":40,"x":0,"y":0,"z":10}"""), r))
    }

    @Test fun aOneBodyRequestKeepsTheStrictPlaceCheck() {
        val r = "make a box 40 x 30 x 20 mm at x 10 y -5"
        assertFalse(AiAgent.multiBody(r))
        assertEquals("the request gives x 10, not 0: use \"x\":10", AiAgent.notInRequest(call("""{"tool":"createBox","w":40,"d":30,"h":20,"x":0,"y":-5,"z":0}"""), r))
        assertFalse(AiAgent.multiBody("make a cube 20 mm at x 0 y 0, then delete it"))
        assertFalse(AiAgent.multiBody("make a box 84 x 45 x 58 mm at x 0 y 0 and make it hollow with 2 mm walls"))
        assertTrue(AiAgent.multiBody("اعمل مكعبين 20 مم واحد عند x 0 والتاني عند x 50"))
    }
}

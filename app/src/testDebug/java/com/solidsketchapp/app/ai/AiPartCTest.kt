package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** solidsketch-commands part C (app side) and read_skill. */
class AiPartCTest {
    private fun skills() = AiSkills.fromDir(listOf(File("src/debug/assets/ai/skills"), File("app/src/debug/assets/ai/skills")).first { it.isDirectory })

    @Test fun repairsTheUsualSlipsOnce() {
        val box = """{"tool":"createBox","w":20,"d":30,"h":40}"""
        for (bad in listOf("createBox(20, 30, 40)", "createBox(w=20, d=30, h=40)", """["createBox", 20, 30, 40]""",
                """{"tool":"createBox","args":[20,30,40]}""", "```json\ncreateBox(20,30,40)\n```")) {
            val r = AiAgent.repair(bad)
            assertEquals(bad, AiAgent.validate(box), AiAgent.validate(r ?: "x"))
        }
        // "20" as text is read as the number
        assertEquals(AiAgent.validate(box), AiAgent.validate("""{"tool":"createBox","w":"20","d":"30","h":"40"}"""))
    }

    @Test fun theLoopRunsARepairedCall() {
        val made = ArrayList<AiAgent.Call>()
        val out = AiAgent.run("box 20 30 40", listOf("createBox(20, 30, 40)", """{"answer":"done"}""").iterator().let { i -> { _: String -> i.next() } },
            object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "ok".also { made += call } })
        assertTrue(out is AiAgent.Outcome.Done)
        assertEquals(listOf<AiAgent.Call>(AiAgent.Call.Box(20.0, 30.0, 40.0, 0.0, 0.0, 0.0)), made)
    }

    @Test fun aboveAThousandMillimetresAsksFirst() {
        val sent = ArrayList<String>()
        val answers = listOf("""{"tool":"createBox","w":2000,"d":20,"h":20}""", """{"answer":"That is 2000 mm - sure?"}""").iterator()
        val out = AiAgent.run("a 2 m beam", { m -> sent += m; answers.next() },
            object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = error("must not build") })
        assertTrue(out is AiAgent.Outcome.Done)
        assertTrue(sent[1], sent[1].contains("above 1000"))
        // after the user's yes it builds
        val made = ArrayList<AiAgent.Call>()
        AiAgent.run("yes, 2000 mm", listOf("""{"tool":"createBox","w":2000,"d":20,"h":20}""", """{"answer":"ok"}""").iterator().let { i -> { _: String -> i.next() } },
            object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "ok".also { made += call } })
        assertEquals(1, made.size)
    }

    @Test fun jsonWithoutAToolOrAnswerIsSentBack() {
        assertTrue(AiAgent.validate("""{"w":20}""") is AiAgent.Parsed.Invalid)
    }

    @Test fun drawingTasksGetTwentySteps() {
        assertEquals(20, AiAgent.maxSteps("Model the part in the attached drawing (pdf)"))
        assertEquals(AiAgent.MAX_STEPS, AiAgent.maxSteps("box 20"))
    }

    @Test fun bodyListMarksLastAndSelected() {
        val l = AiAgent.bodyList(listOf("Box 1" to "20 x 20 x 20 mm", "Bolt 2" to "21.9 x 19.0 x 88.0 mm"), "Box 1")
        assertEquals("Bodies: \"Box 1\": 20 x 20 x 20 mm [selected]; \"Bolt 2\": 21.9 x 19.0 x 88.0 mm [last]", l)
    }

    @Test fun readSkillAnswersASectionAndTheGrammarTakesIt() {
        val line = """{"read_skill":"drawing-reading","section":"E"}"""
        assertTrue(AiCommands.allowed(line))
        val c = (AiAgent.validate(line) as AiAgent.Parsed.Tool).call as AiAgent.Call.ReadSkill
        val text = AiSkills.read(skills(), c.skill, c.section)
        assertTrue(text, text.contains("Counterbore"))
        val err = try { AiSkills.read(skills(), "drawing-reading", "ZZ"); "" } catch (e: IllegalStateException) { e.message!! }
        assertTrue(err, err.startsWith("no section"))
    }

    @Test fun compositeToolsMatchTheGrammar() {
        for (l in listOf("""{"tool":"hexBolt","d":12,"pitch":1.75,"L":80,"b":60,"s":19,"k":8,"endChamfer":1.5,"headChamfer":30,"x":0,"y":0,"z":0}""",
                """{"tool":"hexNut","d":12,"pitch":1.75,"s":19,"m":7,"hole":10.1,"chamfer":30,"x":0,"y":0,"z":40}""",
                """{"tool":"subtractKeep","target":"Nut 2","with":"Bolt 1"}""")) {
            assertTrue(l, AiCommands.allowed(l)); assertTrue(l, AiAgent.validate(l) is AiAgent.Parsed.Tool)
        }
    }

    /** Ladder 06 / 08 (real Gemma): after a union it deleted the used-up body, then the finished part. */
    @Test fun deletingAUsedUpBodyOrTheOnlyPartIsRefused() {
        val sent = ArrayList<String>(); val ran = ArrayList<AiAgent.Call>()
        val answers = listOf("""{"tool":"createPrism","sides":6,"af":19,"h":8,"x":0,"y":0,"z":-8}""", """{"tool":"createCylinder","d":12,"h":80}""",
            """{"tool":"combine","op":"union","target":"Prism 1","with":"Cylinder 2"}""", """{"tool":"delete","body":"Cylinder 2"}""",
            """{"tool":"delete","body":"Prism 1"}""", """{"answer":"done"}""").iterator()
        var n = 0
        val out = AiAgent.run("drawing", { m -> sent += m; answers.next() }, object : AiAgent.Host {
            override fun beginChange() {}
            override fun exec(call: AiAgent.Call): String { ran += call; return when (call) {
                is com.solidsketchapp.app.ai.AiAgent.Call.Smooth, is com.solidsketchapp.app.ai.AiAgent.Call.FieldLine, is com.solidsketchapp.app.ai.AiAgent.Call.Groove, is com.solidsketchapp.app.ai.AiAgent.Call.RingGroove, is com.solidsketchapp.app.ai.AiAgent.Call.Opening, is com.solidsketchapp.app.ai.AiAgent.Call.Mountain, is com.solidsketchapp.app.ai.AiAgent.Call.Material, is com.solidsketchapp.app.ai.AiAgent.Call.StudioView, is com.solidsketchapp.app.ai.AiAgent.Call.Lens -> error("scene tool: not in this test host")
                is AiAgent.Call.Prism -> "created \"Prism ${++n}\" (...)"; is AiAgent.Call.Cylinder -> "created \"Cylinder ${++n}\" (...)"
                else -> "ok" } }
        }, 20)
        assertTrue(out is AiAgent.Outcome.Done)
        assertTrue(ran.none { it is AiAgent.Call.Delete })
        assertTrue(sent[4], sent[4].contains("already used up"))
        assertTrue(sent[5], sent[5].contains("the part you are building"))
    }
}

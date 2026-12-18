package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The command dictionary (owner 2026-12-03, point 10): every entry in all three layers. */
class AiCommandsTest {
    private fun direct(text: String, bodies: List<String> = emptyList()): List<String> {
        val r = AiCommands.parse(text, bodies)
        assertTrue("\"$text\" should be a direct command, got $r", r is AiCommands.Result.Direct)
        return (r as AiCommands.Result.Direct).lines
    }

    @Test fun everyEntryParsesToItsCallInEnglishAndArabic() {
        for (e in AiCommands.TABLE) {
            assertEquals(e.en, listOf(e.call), direct(e.en))
            assertEquals(e.ar, listOf(e.call), direct(e.ar))
        }
    }

    @Test fun everyEntryIsAValidToolCallAndMatchesTheGrammar() {
        for (e in AiCommands.TABLE) {
            assertTrue(e.call, AiAgent.validate(e.call) is AiAgent.Parsed.Tool)
            assertTrue("grammar: ${e.call}", AiCommands.allowed(e.call))
        }
    }

    @Test fun everyEntryIsInThePromptAndInCommandsMd() {
        val prompt = AiAgent.SYSTEM_PROMPT
        val doc = listOf(File("../docs/ai/COMMANDS.md"), File("docs/ai/COMMANDS.md")).first { it.exists() }.readText()
        for (e in AiCommands.TABLE) {
            assertTrue("COMMANDS.md: ${e.en}", doc.contains(e.en))
            assertTrue("COMMANDS.md: ${e.ar}", doc.contains(e.ar))
            assertTrue("COMMANDS.md: ${e.call}", doc.contains(e.call))
        }
        assertTrue(prompt.contains("{\"tool\":\"listBodies\"}"))
        // owner 2026-12-18 "الأمثلة تقل": the prompt keeps a few examples; each one is in the prompt and its call is allowed
        for (ex in AiCommands.PROMPT_EXAMPLES) {
            assertTrue("prompt: $ex", prompt.contains(ex))
            val call = ex.substringAfter(" -> ").substringBefore(", then")
            assertTrue("allowed: $call", AiCommands.allowed(call))
        }
        assertTrue(doc.contains(AiCommands.UNION_ALL_EN) && doc.contains(AiCommands.UNION_ALL_AR))
    }

    @Test fun theGrammarRefusesWhatTheModelWroteOnThePhone() {
        // phone test 2 (ai-agents 330352b): the model wrote result lines itself, several lines, and an unknown key
        for (bad in listOf("Result: Box 1", "{\"tool\":\"createBox\",\"w\":10000,\"d\":10000,\"h\":10000}\nResult: Box 1",
                "```json {\"tool\":\"createCylinder\",\"arguments\":\"50 40 -100 0 40\"}```",
                "{\"tool\":\"rotate\",\"body\":\"journal\",\"axis\":\"y\"}", "{\"tool\":\"createBox\",\"w\":20}", "Sure! Here is the box."))
            assertFalse(bad, AiCommands.allowed(bad))
        for (ok in listOf("{\"answer\":\"Box 1 is at x 0, y 0.\"}", "{\"cannot\":\"there is no fillet tool\"}",
                "{\"answer\":\"الصندوق عند x 0\"}", "{\"tool\":\"createBox\",\"w\":20.5,\"d\":60,\"h\":100,\"x\":-70,\"y\":0,\"z\":0}"))
            assertTrue(ok, AiCommands.allowed(ok))
    }

    @Test fun theGrammarTakesEveryNewTool() {
        // the z2c factory (2026-12-04): revolve, loft, sweep, fillet, chamferEdges, mirror and the patterns were refused by the grammar
        for (l in listOf("{\"tool\":\"revolve\",\"profile\":[[15,-10],[40,-10],[40,10],[15,10]],\"deg\":120,\"x\":0,\"y\":0}",
                "{\"tool\":\"loft\",\"sections\":[[0,40],[30,20]],\"x\":0,\"y\":0,\"smooth\":false}",
                // z2c gate (2026-12-04): an outline section [z,x1,y1,x2,y2,x3,y3,...] was refused by the grammar (list(2) only)
                "{\"tool\":\"loft\",\"sections\":[[0,-15,-15,15,-15,15,15,-15,15],[60,24]],\"x\":0,\"y\":0,\"smooth\":false}",
                "{\"tool\":\"loft\",\"sections\":[[-7.5,42.5,-6,47.5,-6,47.5,6],[7.5,84,-6,96,-6,96,6],[20,8]],\"x\":1.5,\"y\":0,\"smooth\":true}",
                "{\"tool\":\"sweep\",\"d\":8,\"path\":[[0,0,0],[0,0,40],[30,0,40]],\"round\":10}",
                "{\"tool\":\"sweep\",\"profile\":[[0,0],[4,0],[4,2],[0,2]],\"path\":[[0,0,0],[0,0,40]],\"round\":0}",
                "{\"tool\":\"fillet\",\"body\":\"Box 1\",\"r\":2,\"edges\":\"vertical\"}",
                "{\"tool\":\"chamferEdges\",\"body\":\"Extrude 1\",\"c\":0.5,\"edges\":\"all\"}",
                "{\"tool\":\"mirror\",\"body\":\"Box 1\",\"plane\":\"x\",\"at\":0}",
                "{\"tool\":\"linearPattern\",\"body\":\"Box 1\",\"n\":4,\"dx\":20,\"dy\":0,\"dz\":0}",
                "{\"tool\":\"circularPattern\",\"body\":\"Box 1\",\"n\":6,\"x\":0,\"y\":0,\"deg\":360}")) {
            val p = AiAgent.validate(l); assertTrue("$l -> $p", p is AiAgent.Parsed.Tool)
            assertEquals(l, AiCommands.line((p as AiAgent.Parsed.Tool).call))
            assertTrue("grammar: $l", AiCommands.allowed(l))
        }
    }

    @Test fun severalCommandsRunInOrder() {
        val en = direct("cylinder d 50 h 40 at x -100 y 0 z 40; box w 20 d 60 h 100 then rotate last about y by 90")
        assertEquals(listOf(
            """{"tool":"createCylinder","d":50,"h":40,"x":-100,"y":0,"z":40}""",
            """{"tool":"createBox","w":20,"d":60,"h":100}""",
            """{"tool":"rotate","body":"last","axis":"y","deg":90}"""), en)
        val ar = direct("اسطوانة قطر ٥٠ ارتفاع ٤٠ عند x -100 y 0 z 40 ثم صندوق عرض 20 عمق 60 ارتفاع 100 وبعدين لف الأخير حول y بزاوية ٩٠")
        assertEquals(en, ar)
        assertEquals(3, direct("sphere d 10؛ sphere d 20\nsphere d 30").size)
    }

    @Test fun unionAllUsesTheBodyList() {
        assertEquals(listOf(
            """{"tool":"combine","op":"union","target":"Box 1","with":"Cylinder 2"}""",
            """{"tool":"combine","op":"union","target":"Box 1","with":"Sphere 3"}"""),
            direct("union all", listOf("Box 1", "Cylinder 2", "Sphere 3")))
        assertEquals(direct("union all", listOf("Box 1", "Box 2")), direct(AiCommands.UNION_ALL_AR, listOf("Box 1", "Box 2")))
        assertTrue(AiCommands.parse("union all", listOf("Box 1")) is AiCommands.Result.Bad)
    }

    @Test fun vagueRequestsGoToTheModel() {
        for (t in listOf("make a phone stand", "3 agents: journals: three cylinders d 50", "اعمل حامل موبايل",
                "box for my phone", "box w 20 d 60 h 100 then make it pretty", "rotate it a bit", "تلات كور في صف"))
            assertEquals(t, AiCommands.Result.Model, AiCommands.parse(t))
    }

    @Test fun aCommandWithAWrongValueIsToldNotGuessed() {
        assertTrue(AiCommands.parse("box w 20 d 60") is AiCommands.Result.Bad)                 // no h
        assertTrue(AiCommands.parse("box w 0 d 60 h 100") is AiCommands.Result.Bad)            // out of range
        assertTrue(AiCommands.parse("rotate Box 1 about y") is AiCommands.Result.Bad)          // no angle
        assertTrue(AiCommands.parse("cylinder d 50 h 40 at x 1 y 2 z 3 ; box w 1 d 2") is AiCommands.Result.Bad)
    }

    @Test fun questionsListTheBodies() {
        for (q in listOf("where?", "where is Box 1?", "فين؟", "فين Box 1", "list bodies", "اعرض الأجسام", "what is there?"))
            assertEquals(q, listOf("""{"tool":"listBodies"}"""), direct(q))
    }

    @Test fun otherSpellings() {
        assertEquals(listOf("""{"tool":"createBox","w":40,"d":30,"h":10}"""), direct("make a box 40x30x10 mm"))
        assertEquals(listOf("""{"tool":"createCylinder","d":12.5,"h":30,"x":1,"y":2,"z":3}"""), direct("cylinder diameter 12.5 height 30 at (1, 2, 3)"))
        assertEquals(listOf("""{"tool":"move","body":"Sphere 2","dx":0,"dy":0,"dz":-5}"""), direct("move sphere 2 down 5"))
        assertEquals(listOf("""{"tool":"createSphere","d":30}"""), direct("كرة نصف قطر ١٥"))
    }

    @Test fun aKeyboardYouIsY() {   // owner's phone 2026-12-08: "sphere d 30 at x 0 you 0 z 50" went to the model
        assertEquals(direct("sphere d 30 at x 0 y 0 z 50"), direct("sphere d 30 at x 0 you 0 z 50"))
    }
}

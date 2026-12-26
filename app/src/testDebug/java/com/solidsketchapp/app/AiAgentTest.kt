package com.solidsketchapp.app

import com.solidsketchapp.app.ai.AiAgent
import com.solidsketchapp.app.ai.AiAgent.Call
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI-1: the tools' validator and the AgentLoop with a fake LLM and a fake CAD host. */
class AiAgentTest {
    /** Answers in order; records what the app sent. */
    private class FakeLlm(vararg val answers: String) : (String) -> String {
        val sent = ArrayList<String>(); private var i = 0
        override fun invoke(msg: String): String { sent.add(msg); return answers[i++] }
    }

    /** Bodies by name; refuses unknown names like the editor. */
    private class FakeHost : AiAgent.Host {
        val bodies = LinkedHashMap<String, String>(); var begins = 0; private var n = 0
        override fun beginChange() { begins++ }
        override fun exec(call: Call): String {
            fun need(b: String) = (if (b == "last") bodies.keys.lastOrNull() else bodies.keys.firstOrNull { it.equals(b, true) })
                ?: error("no body \"$b\"; the bodies are ${bodies.keys}")
            return when (call) {
                is com.solidsketchapp.app.ai.AiAgent.Call.Smooth, is com.solidsketchapp.app.ai.AiAgent.Call.FieldLine, is com.solidsketchapp.app.ai.AiAgent.Call.Groove, is com.solidsketchapp.app.ai.AiAgent.Call.RingGroove, is com.solidsketchapp.app.ai.AiAgent.Call.Opening, is com.solidsketchapp.app.ai.AiAgent.Call.Mountain, is com.solidsketchapp.app.ai.AiAgent.Call.Material, is com.solidsketchapp.app.ai.AiAgent.Call.StudioView, is com.solidsketchapp.app.ai.AiAgent.Call.Lens -> error("scene tool: not in this test host")
                is Call.Box, is Call.Block -> "Box ${++n}".also { bodies[it] = "box" }.let { "created $it" }
                is Call.Cylinder -> "Cylinder ${++n}".also { bodies[it] = "cyl" }.let { "created $it" }
                is Call.Sphere -> "Sphere ${++n}".also { bodies[it] = "sph" }.let { "created $it" }
                is Call.Combine -> { val t = need(call.target); val u = need(call.with); bodies.remove(u); "$t = $t ${call.op} $u" }
                is Call.Move -> "moved ${need(call.body)}"
                is Call.Rotate -> "turned ${need(call.body)}"
                is Call.Shell -> "shelled ${need(call.body)}"
                is Call.Delete -> { val b = need(call.body); bodies.remove(b); "deleted $b" }
                Call.ListBodies -> bodies.keys.joinToString()
                else -> "${call.javaClass.simpleName} ${++n}".also { bodies[it] = "part" }.let { "created $it" }
            }
        }
    }

    @Test fun validatorForEveryTool() {
        fun tool(s: String) = (AiAgent.validate(s) as AiAgent.Parsed.Tool).call
        assertEquals(Call.Box(40.0, 30.0, 20.0, 0.0, 0.0, 0.0), tool("""{"tool":"createBox","w":40,"d":30,"h":20}"""))
        assertEquals(Call.Cylinder(10.0, 50.0, 5.0, 0.0, 0.0), tool("""{"tool":"createCylinder","args":{"d":10,"h":50,"x":5}}"""))
        assertEquals(Call.Sphere(8.0, 0.0, 0.0, 4.0), tool("""{"tool":"createSphere","d":8,"z":4}"""))
        assertEquals(Call.Move("Box 1", 0.0, 0.0, 5.0), tool("""{"tool":"move","body":"Box 1","dz":5}"""))
        assertEquals(Call.Rotate("last", 'z', 90.0), tool("""{"tool":"rotate","body":"last","axis":"Z","deg":90}"""))
        assertEquals(Call.Combine("subtract", "Box 1", "Cylinder 2"), tool("""{"tool":"combine","op":"subtract","target":"Box 1","with":"Cylinder 2"}"""))
        assertEquals(Call.Shell("Box 1", 2.0), tool("""{"tool":"shell","body":"Box 1","t":2}"""))
        assertEquals(Call.Delete("Box 1"), tool("""{"tool":"delete","body":"Box 1"}"""))
        assertEquals(Call.ListBodies, tool("""{"tool":"listBodies"}"""))
        assertEquals(AiAgent.Parsed.Answer("Done."), AiAgent.validate("""{"answer":"Done."}"""))
        assertEquals(AiAgent.Parsed.Answer("Hello"), AiAgent.validate("Hello"))
    }

    @Test fun invalidCallsSayWhy() {
        fun err(s: String) = (AiAgent.validate(s) as AiAgent.Parsed.Invalid).error
        assertTrue(err("""{"tool":"createBox","w":40,"d":30}""").contains("\"h\" is missing"))
        assertTrue(err("""{"tool":"createBox","w":40,"d":-3,"h":2}""").contains("out of range"))
        assertTrue(err("""{"tool":"rotate","body":"Box 1","axis":"q","deg":90}""").contains("x, y or z"))
        assertTrue(err("""{"tool":"combine","op":"merge","target":"A","with":"B"}""").contains("union, subtract or intersect"))
        assertTrue(err("""{"tool":"combine","op":"union","target":"A","with":"a"}""").contains("two different"))
        assertTrue(err("""{"tool":"move","body":"A"}""").contains("at least one"))
        assertTrue(err("""{"tool":"fillet","body":"A"}""").contains("\"r\" is missing"))   // TOOLS.md: fillet is a tool now
        assertTrue(err("""{"tool":"emboss","body":"A"}""").contains("unknown tool"))
    }

    /** A plate with a hole: box, cylinder, subtract, answer; one undo step for the whole request. */
    @Test fun plateWithAHole() {
        val llm = FakeLlm(
            """{"tool":"createBox","w":60,"d":40,"h":5}""",
            """{"tool":"createCylinder","d":10,"h":5}""",
            """{"tool":"combine","op":"subtract","target":"Box 1","with":"Cylinder 2"}""",
            """{"answer":"A 60 x 40 x 5 mm plate with a 10 mm hole."}""")
        val host = FakeHost()
        val out = AiAgent.run("Make a plate 60x40x5 with a 10 mm hole in the middle", llm, host)
        assertEquals(AiAgent.Outcome.Done("A 60 x 40 x 5 mm plate with a 10 mm hole.", out.steps), out)
        assertEquals(3, out.steps.size)
        assertEquals(1, host.begins)
        assertEquals(listOf("Box 1"), host.bodies.keys.toList())
        assertEquals("Result: created Box 1", llm.sent[1])
    }

    /** A host error (unknown body) goes back to the model, which fixes the call. */
    @Test fun hostErrorGoesBackAndTheModelFixesIt() {
        val llm = FakeLlm(
            """{"tool":"createBox","w":10,"d":10,"h":10}""",
            """{"tool":"move","body":"Box 7","dx":5}""",
            """{"tool":"move","body":"last","dx":5}""",
            """{"answer":"Moved."}""")
        val out = AiAgent.run("box, then move it 5 mm", llm, FakeHost())
        assertTrue(out is AiAgent.Outcome.Done)
        assertTrue(llm.sent[2].startsWith("Tool error: no body \"Box 7\""))
        assertEquals(listOf(true, false, true), out.steps.map { it.ok })
    }

    /** Spot check 2026-12-04 (l_bracket-039: box, shell, hole, subtract, then the same 4 calls again and again): the exact
     *  same create as an earlier one is refused with a Tool error that names the body it made; nothing is built twice. */
    @Test fun repeatedCreateIsRefused() {
        val llm = FakeLlm(
            """{"tool":"createBox","w":90,"d":65,"h":90,"x":0,"y":0,"z":0}""",
            """{"tool":"createBox","w":90,"d":65,"h":90,"x":0,"y":0,"z":0}""",
            """{"answer":"Done."}""")
        val host = FakeHost()
        val out = AiAgent.run("L-bracket", llm, host)
        assertTrue(out is AiAgent.Outcome.Done)
        assertEquals(listOf("Box 1"), host.bodies.keys.toList())
        assertTrue(llm.sent[2], llm.sent[2].startsWith("Tool error:") && llm.sent[2].contains("Box 1"))
    }

    /** Spot check error 7 (approach e): flange-001/002/004 made the disc "Ø60" as a 60 x 60 box despite the recipe. */
    @Test fun squareBoxOfADrawingDiameterIsRefused() {
        val llm = FakeLlm(
            """{"tool":"createBox","w":60,"d":60,"h":20,"x":0,"y":0,"z":0}""",
            """{"tool":"createCylinder","d":60,"h":20,"x":0,"y":0,"z":0}""",
            """{"answer":"Done."}""")
        val host = FakeHost()
        val out = AiAgent.run("Drawing text: Disc Ø60, thickness 20", llm, host)
        assertTrue(out is AiAgent.Outcome.Done)
        assertEquals(listOf("Cylinder 1"), host.bodies.keys.toList())
        assertTrue(llm.sent[1], llm.sent[1].startsWith("Tool error:") && llm.sent[1].contains("createCylinder"))
        // a square box with no such diameter is fine
        val h2 = FakeHost()
        AiAgent.run("Plate 60 x 60, hole Ø8", FakeLlm("""{"tool":"createBox","w":60,"d":60,"h":5,"x":0,"y":0,"z":0}""", """{"answer":"ok"}"""), h2)
        assertEquals(1, h2.bodies.size)
    }

    /** createBlock: a box by the extents a drawing gives ("x = -13 to 39.5"), the same Box call. */
    @Test fun createBlockIsABoxByExtents() {
        val p = AiAgent.validate("""{"tool":"createBlock","x0":-13,"x1":39.5,"y0":-13,"y1":13,"z0":15,"z1":29}""")
        assertEquals(AiAgent.Call.Box(52.5, 26.0, 14.0, 13.25, 0.0, 15.0), ((p as AiAgent.Parsed.Tool).call as AiAgent.Call.Block).box())
        assertTrue(com.solidsketchapp.app.ai.AiCommands.allowed("""{"tool":"createBlock","x0":-13,"x1":39.5,"y0":-13,"y1":13,"z0":15,"z1":29}"""))
        assertTrue(AiAgent.validate("""{"tool":"createBlock","x0":5,"x1":5,"y0":0,"y1":1,"z0":0,"z1":1}""") is AiAgent.Parsed.Invalid)
    }

    @Test fun threeInvalidAnswersEndTheRequest() {
        val llm = FakeLlm("""{"tool":"createBox","w":1}""", """{"tool":"nope"}""", """{"tool":"createBox","w":1,"d":1}""")
        val out = AiAgent.run("x", llm, FakeHost())
        assertTrue(out is AiAgent.Outcome.Failed && out.error.startsWith("3 invalid answers in a row"))
    }

    @Test fun stepLimit() {
        val llm = FakeLlm(*Array(2 * AiAgent.MAX_STEPS + 1) { """{"tool":"listBodies"}""" })  // calls that change nothing: 2 x the limit (calc)
        val host = FakeHost()
        val out = AiAgent.run("loop", llm, host)
        assertTrue(out is AiAgent.Outcome.Failed && out.error.contains("stopped after"))
        assertEquals(0, host.begins)  // listBodies changes nothing: no undo step
    }

    @Test fun promptListsEveryTool() {
        for (t in AiAgent.TOOLS) assertTrue(t.name, AiAgent.SYSTEM_PROMPT.contains("- ${t.name}("))
    }
}

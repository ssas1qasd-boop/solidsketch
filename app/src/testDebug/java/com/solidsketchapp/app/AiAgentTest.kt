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
                is Call.Box -> "Box ${++n}".also { bodies[it] = "box" }.let { "created $it" }
                is Call.Cylinder -> "Cylinder ${++n}".also { bodies[it] = "cyl" }.let { "created $it" }
                is Call.Sphere -> "Sphere ${++n}".also { bodies[it] = "sph" }.let { "created $it" }
                is Call.Combine -> { val t = need(call.target); val u = need(call.with); bodies.remove(u); "$t = $t ${call.op} $u" }
                is Call.Move -> "moved ${need(call.body)}"
                is Call.Rotate -> "turned ${need(call.body)}"
                is Call.Shell -> "shelled ${need(call.body)}"
                is Call.Delete -> { val b = need(call.body); bodies.remove(b); "deleted $b" }
                Call.ListBodies -> bodies.keys.joinToString()
                Call.UnionAll -> { val k = bodies.keys.toList(); k.drop(1).forEach { bodies.remove(it) }; "${k.first()} = union of ${k.size}" }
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
        assertTrue(err("""{"tool":"fillet","body":"A"}""").contains("unknown tool"))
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

    @Test fun threeInvalidAnswersEndTheRequest() {
        val llm = FakeLlm("""{"tool":"createBox","w":1}""", """{"tool":"nope"}""", """{"tool":"createBox","w":1,"d":1}""")
        val out = AiAgent.run("x", llm, FakeHost())
        assertTrue(out is AiAgent.Outcome.Failed && out.error.startsWith("3 invalid answers in a row"))
    }

    @Test fun stepLimit() {
        val llm = FakeLlm(*Array(AiAgent.MAX_STEPS + 1) { """{"tool":"listBodies"}""" })
        val host = FakeHost()
        val out = AiAgent.run("loop", llm, host)
        assertTrue(out is AiAgent.Outcome.Failed && out.error.contains("stopped after"))
        assertEquals(0, host.begins)  // listBodies changes nothing: no undo step
    }

    @Test fun severalCallsInOneAnswer() {
        val llm = FakeLlm("""{"calls":[{"tool":"createSphere","d":30,"x":-50},{"tool":"createSphere","d":30},{"tool":"createSphere","d":30,"x":50}]}""",
            """{"answer":"three spheres"}""")
        val host = FakeHost()
        val out = AiAgent.run("three spheres in a row", llm, host)
        assertTrue(out is AiAgent.Outcome.Done)
        assertEquals(3, out.steps.size); assertEquals(2, llm.sent.size); assertEquals(1, host.begins)
        assertTrue(llm.sent[1].contains("Sphere 1") && llm.sent[1].contains("Sphere 3"))
    }

    @Test fun aFailingCallInABatchStopsItAndGoesBack() {
        val llm = FakeLlm("""{"calls":[{"tool":"createBox","w":10,"d":10,"h":10},{"tool":"shell","body":"Box 9","t":1},{"tool":"createSphere","d":5}]}""",
            """{"tool":"shell","body":"Box 1","t":1}""", """{"answer":"ok"}""")
        val host = FakeHost()
        val out = AiAgent.run("hollow box", llm, host)
        assertTrue(out is AiAgent.Outcome.Done)
        assertTrue(llm.sent[1].contains("call 2") && llm.sent[1].contains("no body"))
        assertEquals(listOf("Box 1"), host.bodies.keys.toList())  // the sphere after the failed call was not made
    }

    @Test fun plannedCallsRunWithoutTheModelUnlessOneFails() {
        val host = FakeHost()
        val none = FakeLlm()
        val out = AiAgent.run("row", none, host, listOf(Call.Sphere(30.0, -50.0, 0.0, 0.0), Call.Sphere(30.0, 0.0, 0.0, 0.0)))
        assertTrue(out is AiAgent.Outcome.Done); assertEquals(0, none.sent.size); assertEquals(2, out.steps.size)
        val llm = FakeLlm("""{"tool":"shell","body":"Box 1","t":1}""", """{"answer":"fixed"}""")
        val host2 = FakeHost()
        val out2 = AiAgent.run("hollow", llm, host2, listOf(Call.Box(10.0, 10.0, 10.0, 0.0, 0.0, 0.0), Call.Shell("Box 7", 1.0)))
        assertTrue(out2 is AiAgent.Outcome.Done); assertEquals(2, llm.sent.size)
        assertTrue(llm.sent[0].startsWith("hollow") && llm.sent[0].contains("Box 7") && llm.sent[0].contains("created Box 1"))
    }

    @Test fun promptListsEveryTool() {
        for (t in AiAgent.TOOLS) assertTrue(t.name, AiAgent.SYSTEM_PROMPT.contains("- ${t.name}("))
    }
}

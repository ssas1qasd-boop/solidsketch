package com.solidsketchapp.app

import com.solidsketchapp.app.ai.AiTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiToolTest {
    /** A fake LLM that answers from a script and records what it was sent. */
    private class Fake(vararg val answers: String) : (String) -> String {
        val sent = mutableListOf<String>()
        override fun invoke(p: String): String { sent.add(p); return answers[sent.size - 1] }
    }

    @Test fun validBoxFirstTime() {
        val f = Fake("""{"tool":"createBox","w":40,"d":30,"h":20}""")
        assertEquals(AiTool.Outcome.Box(40.0, 30.0, 20.0, 1), AiTool.run("a box 40 by 30 by 20", f))
    }

    @Test fun errorGoesBackAndTheModelFixesIt() {
        val f = Fake("""{"tool":"createBox","w":40,"d":-3,"h":20}""", """Sure: {"tool":"createBox","w":40,"d":3,"h":20}""")
        assertEquals(AiTool.Outcome.Box(40.0, 3.0, 20.0, 2), AiTool.run("box", f))
        assertTrue(f.sent[1].startsWith("Tool error: \"d\" = -3.0 mm is out of range"))
    }

    @Test fun threeBadAnswersFail() {
        val f = Fake("""{"tool":"createBox","w":1}""", """{"tool":"createBox","w":1,"d":2}""", """{"tool":"makeCube","w":1}""")
        val r = AiTool.run("box", f)
        assertEquals(AiTool.Outcome.Failed("unknown tool \"makeCube\"; the only tool is createBox", 3), r)
        assertEquals(3, f.sent.size)
    }

    @Test fun plainTextAndOtherForms() {
        assertEquals(AiTool.Outcome.Text("Hello!"), AiTool.run("hi", Fake("Hello!")))
        assertEquals(AiTool.Parsed.Box(1.0, 2.0, 3.0), AiTool.validate("""{"name":"createBox","arguments":{"w":1,"d":2,"h":3}}"""))
        assertEquals(AiTool.Parsed.Invalid("\"h\" must be a number in mm, got ten"), AiTool.validate("""{"tool":"createBox","w":1,"d":2,"h":"ten"}"""))
        assertTrue(AiTool.validate("""createBox {w: 1""") is AiTool.Parsed.Text)
        assertTrue(AiTool.validate("""{"tool":"createBox","w":1,"d":2,"h":20000}""") is AiTool.Parsed.Invalid)
    }

    @Test fun stats() {
        assertEquals("backend: NPU · load 12.3 s · first token 0.45 s · 46.2 tokens/s · \"Replacing 1/1 nodes with delegate (DispatchDelegate)\": found",
            AiTool.statsText("NPU", 12345, 0.449, 46.21, true))
    }
}

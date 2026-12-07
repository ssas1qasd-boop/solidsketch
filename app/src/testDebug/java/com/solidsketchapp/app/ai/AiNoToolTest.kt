package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Agent 4's control case (run 47723303681, real stage 2 model): in the normal chat, "make a flange 80 mm diameter 10 mm
 *  thick with 4 holes of 8 mm on a 60 mm circle" got "Made a 80 mm ... flange with 4 holes" with no tool call, 0 bodies and
 *  a green ✓. A request that asks for a part and ends with no body change must never be Done: the model is told once in
 *  the same conversation ("nothing is built yet, call a tool first"), and a second answer with nothing built fails. A
 *  question back to the user, or a question that asks for no part, stays a normal answer. */
class AiNoToolTest {
    private class Fake : AiAgent.Host {
        val calls = ArrayList<AiAgent.Call>()
        override fun beginChange() {}
        override fun exec(call: AiAgent.Call): String { calls += call; return if (call.changes) "created \"Cylinder 1\"" else "no bodies" }
    }
    private fun script(vararg a: String): Pair<(String) -> String, ArrayList<String>> {
        val q = a.toMutableList(); val sent = ArrayList<String>()
        return { m: String -> sent += m; if (q.isEmpty()) """{"answer":"stop"}""" else q.removeAt(0) } to sent
    }
    private val flange = "make a flange 80 mm diameter 10 mm thick with 4 holes of 8 mm on a 60 mm circle"

    @Test fun anAnswerBeforeAnyToolIsSentBackOnceThenTheModelBuilds() {
        val (llm, sent) = script("""{"answer":"Made a 80 mm flange with 4 holes"}""", """{"tool":"createCylinder","d":80,"h":10,"x":0,"y":0,"z":0}""", """{"answer":"Done"}""")
        val h = Fake(); val out = AiAgent.run(flange, llm, h)
        assertTrue("$out", out is AiAgent.Outcome.Done)
        assertTrue(sent[1], sent[1].contains("nothing is built yet") && sent[1].contains("{\"tool\":"))
        assertEquals(1, h.calls.count { it.changes })
    }

    @Test fun answeringAgainWithNothingBuiltFails() {
        val (llm, _) = script("""{"answer":"Made a flange"}""", """{"answer":"Made a flange"}""")
        val out = AiAgent.run(flange, llm, Fake())
        assertTrue("$out", out is AiAgent.Outcome.Failed && (out as AiAgent.Outcome.Failed).error.contains("nothing was built"))
    }

    @Test fun theSameInEgyptianArabic() {
        val (llm, _) = script("""{"answer":"عملت الفلانشة"}""", """{"answer":"عملت الفلانشة"}""")
        val out = AiAgent.run("اعمل فلانشة قطرها 80 وسمكها 10 فيها 4 خروم 8 مم على دايرة 60", llm, Fake())
        assertTrue("$out", out is AiAgent.Outcome.Failed)
    }

    /** Lessons run 47728656823 ff.: "كبّرها" (make it bigger) got "Made a 20 mm box" with no tool call and a ✓. */
    @Test fun changeRequestsInArabicCountToo() {
        val (llm, _) = script("""{"answer":"Made a 20 mm box"}""", """{"answer":"Made a 20 mm box"}""")
        assertTrue(AiAgent.run("كبّرها", llm, Fake()) is AiAgent.Outcome.Failed)
    }

    @Test fun aQuestionBackOrAQuestionThatAsksForNoPartIsANormalAnswer() {
        val (l1, s1) = script("""{"answer":"What thickness do you want?"}""")
        assertTrue(AiAgent.run("make a flange 80 mm diameter", l1, Fake()) is AiAgent.Outcome.Done)
        assertEquals(1, s1.size)
        val (l2, s2) = script("""{"answer":"A fillet rounds an edge."}""")
        assertTrue(AiAgent.run("what is a fillet?", l2, Fake()) is AiAgent.Outcome.Done)
        assertEquals(1, s2.size)
    }
}

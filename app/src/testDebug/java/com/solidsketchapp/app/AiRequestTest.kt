package com.solidsketchapp.app

import com.solidsketchapp.app.ai.AiAgent
import com.solidsketchapp.app.ai.AiAgent.Call
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** QDC 100-question test, 2026-12-14: the 24 failed requests with the reply the phone model gave. The app now refuses a
 *  first create that uses a size, a position or a number of sides the request does not give (AiAgent.notInRequest) and
 *  hands the model the request with Arabic digits, a letter O in a number and cm turned into plain mm (AiAgent.normTask). */
class AiRequestTest {
    private class FakeLlm(vararg val answers: String) : (String) -> String {
        val sent = ArrayList<String>(); private var i = 0
        override fun invoke(msg: String): String { sent.add(msg); return answers[i++] }
    }
    private class FakeHost : AiAgent.Host {
        val made = ArrayList<Call>()
        override fun beginChange() {}
        override fun exec(call: Call): String { made.add(call); return "created Body ${made.size}" }
    }
    private fun call(json: String) = (AiAgent.validate(json) as AiAgent.Parsed.Tool).call

    /** request, the phone's reply, what the refusal must say. */
    private val failed = listOf(
        Triple("cylinder diameter 40 mm at x 0 , y 0", """{"tool":"createCylinder","d":40,"h":50,"x":0,"y":0}""", "height"),
        Triple("اسطوانة قطرها ٣٠ وارتفاعها ٥٠ عند x 0 y 0", """{"tool":"createCylinder","d":30,"h":50,"x":0,"y":0,"z":50}""", "z 0"),
        Triple("sphere at x 10 y 10 z 10", """{"tool":"createSphere","d":20,"x":10,"y":10,"z":10}""", "diameter"),
        Triple("box 50 x 25 mm at x 0 , y 0", """{"tool":"createBox","w":50,"d":25,"h":10}""", "height"),
        Triple("pentagon prism across flats 30 mm , height 12 mm at x -20 , y -20", """{"tool":"createPrism","sides":4,"af":30,"h":12,"x":-20,"y":-20,"z":0}""", "cannot"),
        Triple("triangle prism across flats 20 mm , height 15 mm at x 0 , y 0", """{"tool":"createPrism","sides":3,"af":20,"h":15,"x":0,"y":0}""", "cannot"),
        Triple("منشور سداسي عرضه ١٨ وارتفاعه ٦ عند x ٠ y ٠", """{"tool":"createPrism","sides":6,"af":14,"h":6,"x":0,"y":0}""", "across-flats size 14"),
        Triple("منشور مثلث عرضه 15 وارتفاعه 10 عند x 0 y 0", """{"tool":"createBox","w":15,"d":1,"h":10,"x":0,"y":0}""", "cannot"),
        Triple("cylindr diameter 1O mm , height 5O mm at x 0 , y 0", """{"tool":"createCylinder","d":10,"h":5,"x":0,"y":0}""", "height 5"),
        Triple("box 2 x 3 x 4 cm at x 0 y 0", """{"tool":"createBox","w":2,"d":3,"h":4,"x":0,"y":0}""", "width 2"),
        Triple("cylinder diameter 1 cm , height 5 cm at x 0 , y 0", """{"tool":"createCylinder","d":1,"h":5,"x":0,"y":0,"z":5}""", "diameter 1"),
        Triple("cylinder height 30 mm at x 0 , y 0", """{"tool":"createCylinder","d":25,"h":30,"x":0,"y":0}""", "diameter"),
        Triple("box 40 x 40 at x 10 y 10", """{"tool":"createBox","w":40,"d":40,"h":1,"x":10,"y":10}""", "height"),
        Triple("cube at x 0 y 0", """{"tool":"createBox","w":2000,"d":2000,"h":2000,"x":0,"y":0}""", "width"),
        Triple("cylinder at x 5 , y 5", """{"tool":"createCylinder","d":2,"h":1,"x":5,"y":5}""", "diameter"),
        Triple("اعمل كرة عند x ٠ y ٠ z ١٠", """{"tool":"createSphere","d":20,"x":0,"y":0,"z":10}""", "diameter"),
        Triple("صندوق عند x 0 y 0", """{"tool":"createBox","w":2000,"d":600,"h":1600,"x":0,"y":0}""", "width"),
        Triple("hexagon prism height 10 mm at x 0 , y 0", """{"tool":"createPrism","sides":6,"af":16,"h":10,"x":0,"y":0}""", "across-flats"),
        Triple("prism across flats 20 mm , height 10 mm at x 0 , y 0", """{"tool":"createPrism","sides":6,"af":20,"h":10,"x":0,"y":0}""", "How many sides"),
        Triple("box 10 x 20 mm at x 0 , y 0 , z 5", """{"tool":"createBox","w":10,"d":20,"h":1,"x":0,"y":0,"z":5}""", "height"),
        Triple("اسطوانة ارتفاعها 20 عند x 0 y 0", """{"tool":"createCylinder","d":1,"h":20,"x":0,"y":0}""", "diameter"),
        Triple("pentagon prism across flats 22 mm , height 9 mm at x 0 , y 0", """{"tool":"createPrism","sides":4,"af":22,"h":9,"x":0,"y":0}""", "cannot"),
        Triple("heptagon prism across flats 28 mm , height 14 mm at x 0 , y 0", """{"tool":"createPrism","sides":4,"af":28,"h":14,"x":0,"y":0}""", "cannot"),
        Triple("12-sided prism across flats 50 mm , height 5 mm at x 0 , y 0", """{"tool":"createPrism","sides":12,"af":50,"h":5,"x":0,"y":0}""", "cannot"),
    )

    @Test fun everyFailedReplyIsRefused() {
        for ((req, reply, why) in failed) {
            val c = AiAgent.validate(reply)
            if (c !is AiAgent.Parsed.Tool) continue   // the validator already refuses it (sides 3 / 12, a size of 0)
            val err = AiAgent.notInRequest(c.call, req)
            assertTrue("$req -> $reply should be refused", err != null)
            assertTrue("$req: \"$err\" should say $why", err!!.contains(why, ignoreCase = true))
        }
    }

    /** The passing controls of the test still pass, and correct answers to the fixed requests pass. */
    @Test fun rightRepliesPass() {
        listOf(
            "box 40 x 30 x 20 mm at x 10 y -5" to """{"tool":"createBox","w":40,"d":30,"h":20,"x":10,"y":-5,"z":0}""",
            "cylinder diameter 12 mm , height 80 mm at x -30 , y 15" to """{"tool":"createCylinder","d":12,"h":80,"x":-30,"y":15}""",
            "hexagon prism across flats 17 mm , height 8 mm at x 0 , y 0" to """{"tool":"createPrism","sides":6,"af":17,"h":8,"x":0,"y":0}""",
            "octagon prism across flats 40 mm , height 20 mm at x 30 , y 0" to """{"tool":"createPrism","sides":8,"af":40,"h":20,"x":30,"y":0}""",
            "صندوق طوله 70 وعرضه 30 وارتفاعه 15 عند x 5 y 5" to """{"tool":"createBox","w":70,"d":30,"h":15,"x":5,"y":5}""",
            "cylinder diameter 5o mm , height 10 mm at x 0 , y 0" to """{"tool":"createCylinder","d":50,"h":10,"x":0,"y":0}""",
            "box 2 x 3 x 4 cm at x 0 y 0" to """{"tool":"createBox","w":20,"d":30,"h":40,"x":0,"y":0}""",
            "منشور سداسي عرضه ١٨ وارتفاعه ٦ عند x ٠ y ٠" to """{"tool":"createPrism","sides":6,"af":18,"h":6,"x":0,"y":0}""",
            "cube 25 at x 0 y 0" to """{"tool":"createBox","w":25,"d":25,"h":25,"x":0,"y":0}""",
            "cylinder radius 5 height 10" to """{"tool":"createCylinder","d":10,"h":10}""",
            "box 60x40x5" to """{"tool":"createBox","w":60,"d":40,"h":5}""",
        ).forEach { (req, reply) -> assertNull(req, AiAgent.notInRequest(call(reply), req)) }
    }

    @Test fun requestIsNormalised() {
        assertEquals("box 20 x 30 x 40 mm at x 0 y 0", AiAgent.normTask("box 2 x 3 x 4 cm at x 0 y 0"))
        assertEquals("cylinder diameter 10 mm , height 50 mm", AiAgent.normTask("cylinder diameter 1 cm , height 5 cm"))
        assertEquals("cylindr diameter 10 mm , height 50 mm", AiAgent.normTask("cylindr diameter 1O mm , height 5O mm"))
        assertEquals("منشور سداسي عرضه 18 وارتفاعه 6 عند x 0 y 0", AiAgent.normTask("منشور سداسي عرضه ١٨ وارتفاعه ٦ عند x ٠ y ٠"))
        assertEquals("a box of wood 5 mm", AiAgent.normTask("a box of wood 5 mm"))
        assertEquals(5, AiAgent.sidesNamed("pentagon prism"))
        assertEquals(12, AiAgent.sidesNamed("12-sided prism"))
        assertEquals(3, AiAgent.sidesNamed("منشور مثلث"))
        assertNull(AiAgent.sidesNamed("prism across flats 20"))
    }

    /** In the loop: the invented height is refused once, the model asks back, nothing is built. */
    @Test fun loopAsksInsteadOfInventing() {
        val req = "cylinder diameter 40 mm at x 0 , y 0"
        val llm = FakeLlm("""{"tool":"createCylinder","d":40,"h":50,"x":0,"y":0}""", """{"answer":"What height should the cylinder be?"}""")
        val host = FakeHost()
        val out = AiAgent.run(req, llm, host, request = req)
        assertTrue(out is AiAgent.Outcome.Done)
        assertTrue(host.made.isEmpty())
        assertTrue(llm.sent[1], llm.sent[1].startsWith("Tool error:") && llm.sent[1].contains("height"))
        // without the request (the drawing flow) nothing changes
        val host2 = FakeHost()
        AiAgent.run(req, FakeLlm("""{"tool":"createCylinder","d":40,"h":50,"x":0,"y":0}""", """{"answer":"Done."}"""), host2)
        assertEquals(1, host2.made.size)
    }

    /** e10: sides 3 fails the validator; the model is told to answer cannot, not to pick 4. e38: an invented 2000 mm cube is
     *  refused as invented before the large-size question. */
    @Test fun loopSaysCannotAndRefusesInventedCube() {
        val req = "triangle prism across flats 20 mm , height 15 mm at x 0 , y 0"
        val llm = FakeLlm("""{"tool":"createPrism","sides":3,"af":20,"h":15,"x":0,"y":0}""", """{"cannot":"createPrism makes 4, 6 or 8 sides only"}""")
        val host = FakeHost()
        AiAgent.run(req, llm, host, request = req)
        assertTrue(host.made.isEmpty())
        assertTrue(llm.sent[1], llm.sent[1].contains("cannot"))
        val req2 = "cube at x 0 y 0"
        val llm2 = FakeLlm("""{"tool":"createBox","w":2000,"d":2000,"h":2000}""", """{"answer":"What size should the cube be?"}""")
        val host2 = FakeHost()
        AiAgent.run(req2, llm2, host2, request = req2)
        assertTrue(host2.made.isEmpty())
        assertTrue(llm2.sent[1], llm2.sent[1].contains("never invent"))
    }

    /** e40 and the other Arabic requests: the question the model is handed back is Arabic. */
    @Test fun arabicRequestGetsArabicQuestion() {
        assertTrue(AiAgent.notInRequest(call("""{"tool":"createSphere","d":20,"x":0,"y":0,"z":10}"""), "اعمل كرة عند x ٠ y ٠ z ١٠")!!.contains("الكرة: كام القطر المطلوب؟"))
        assertTrue(AiAgent.notInRequest(call("""{"tool":"createCylinder","d":1,"h":20,"x":0,"y":0}"""), "اسطوانة ارتفاعها 20 عند x 0 y 0")!!.contains("الأسطوانة: كام القطر المطلوب؟"))
        assertTrue(AiAgent.unsupportedPrism("منشور خماسي عرضه 15 وارتفاعه 10 عند x 0 y 0")!!.contains("المنشور بيتعمل بـ 4 أو 6 أو 8 أضلاع بس"))
        assertTrue(AiAgent.notInRequest(call("""{"tool":"createCylinder","d":40,"h":50,"x":0,"y":0}"""), "cylinder diameter 40 mm at x 0 , y 0")!!.contains("What height should the cylinder be?"))
    }
}

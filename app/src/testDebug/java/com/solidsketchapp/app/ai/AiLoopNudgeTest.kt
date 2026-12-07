package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner 2026-12-06 23:30 Cairo (stage 2 chat test: l_bracket 1/30 "the same answer 3 times in a row", bushing 15/30 and
 *  stepped_shaft 19/30 "more than 60 turns"; tools/ai_loop/loops.py on runs 47662381139 ff.: the 60-turn maps alternate two
 *  refused answers, A B A B ..., which the same-answer guard never sees). A repeat gets a hint naming what is left and the
 *  answers already refused, and the next turn is sampled warm (Talk.openHot); the map stops only if it repeats again after
 *  that. Final check: a body standing on its end (plate-205: 21 x 35 x 130, "all checked") or holes that miss the body. */
class AiLoopNudgeTest {
    private val drawing = "Bushing Ø26 × 54 with counterbore\nBushing Ø26, length 54 along Z, from z = 0 to 54.\nBore Ø11 through.\n" +
        "Counterbore Ø21, depth 17, from the top face (z = 54).\nOne body."
    private val request = AiDrawing.request("Model the part in the attached drawing.", drawing)
    private val noHost = object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "no bodies" }
    private val bu = """{"name":"bushing","row":1,"call":{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}}"""
    private val bore = """{"name":"bore and counterbore","on":"BU1","call":{"tool":"hole","body":"BU1","d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":21,"cdepth":17}}"""
    private val fillet = """{"name":"part","call":{"tool":"fillet","body":"BU1","r":1,"edges":"all"}}"""

    /** Records each map turn's reply and whether its conversation was opened warm. */
    private class Script(val map: MutableList<String>) : AiMap.Talk {
        val sent = ArrayList<String>(); val hot = ArrayList<Boolean>(); private var warm = false
        override fun open(id: String, system: String) { warm = false }
        override fun openHot(id: String, system: String) { warm = true }
        override fun close(id: String) {}
        override fun send(id: String, text: String): String {
            if (!id.endsWith("-map")) return """{"answer":"stop"}"""
            sent += AiMap.reply(text); hot += warm
            return if (map.isEmpty()) """{"ask":"stop"}""" else map.removeAt(0)
        }
    }

    @Test fun theSecondSameAnswerGetsAHintAndAWarmTurnThenItGoesOn() {
        val c = """{"tool":"calc","expr":"54/2"}"""
        val t = Script(mutableListOf(bu, c, c, bore, """{"map_done":true}"""))
        val out = AiMap(t, noHost, null).run(request, "s", "", { "" })
        assertTrue(t.sent[3], t.sent[3].startsWith("You wrote that same line already"))
        assertEquals("only the turn after the repeat is warm", listOf(false, false, false, true, false), t.hot.take(5))
        assertTrue("$out", out !is AiAgent.Outcome.Failed || !(out as AiAgent.Outcome.Failed).error.startsWith("map:"))
    }

    @Test fun aRepeatAfterTheHintStillEndsTheMap() {
        val c = """{"tool":"calc","expr":"54/2"}"""
        val t = Script(mutableListOf(c, c, c, """{"ask":"never reached"}"""))
        val out = AiMap(t, noHost, null).run(request, "s", "", { "" })
        assertTrue("$out", out is AiAgent.Outcome.Failed && (out as AiAgent.Outcome.Failed).error.startsWith("map: the same answer 3 times"))
        assertTrue(t.hot[2])
    }

    @Test fun twoRefusedAnswersGoingRoundGetAHintThenStopLongBefore60Turns() {
        val again = """{"name":"bore and counterbore","on":"BU1","call":{"tool":"hole","body":"BU1","d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":21,"cdepth":17}}"""
        val t = Script((listOf(bu, bore) + List(40) { if (it % 2 == 0) fillet else again }).toMutableList())
        val out = AiMap(t, noHost, null).run(request, "s", "", { "" })
        assertTrue("$out", out is AiAgent.Outcome.Failed && (out as AiAgent.Outcome.Failed).error.startsWith("map: going round"))
        assertTrue("${t.sent.size} turns", t.sent.size <= 12)
        val hint = t.sent.firstOrNull { it.startsWith("You are going round") }
        assertTrue(t.sent.joinToString("\n"), hint != null && hint.contains("Already refused, do not write again") && t.hot[t.sent.indexOf(hint)])
    }

    @Test fun legitimateRefusedMapDonesAreNotALoop() {
        // the map_done refused twice while the model fills in what is left (different answers in between) is normal work
        val t = Script(mutableListOf(bu, """{"map_done":true}""", bore, """{"map_done":true}"""))
        AiMap(t, noHost, null).run(request, "s", "", { "" })
        assertTrue(t.sent.joinToString("\n"), t.sent.none { it.startsWith("You are going round") } && t.hot.none { it })
    }

    @Test fun finalCheckSeesAPlateStandingOnItsEnd() {
        val d = "Plate 130 × 35 × 21, 2 × Ø11\nDrawing F-PLATE-205\nPlate 130 × 35 × 21: length 130 (X), width 35 (Y), thickness 21 (Z).\nBase on z = 0, centred on the origin."
        val standing = "\"Box 25\": 21.0 x 35.0 x 130.0 mm at x 0.0, y 0.0, z 0.0..130.0"
        val lying = "\"Box 25\": 130.0 x 35.0 x 21.0 mm at x 0.0, y 0.0, z 0.0..21.0"
        assertTrue(AiMap.axisProblem(standing, d)!!.contains("130 (X), 35 (Y), 21 (Z)"))
        assertEquals(null, AiMap.axisProblem(lying, d))
        // a crank's feature line (webs 60 (X) × 30 (Y) × 10 (Z)) is not the part's size: no check
        assertEquals(null, AiMap.axisProblem(standing, "Crank shaft, 4 webs\nWebs: blocks 60 (X) × 30 (Y) × 10 (Z), x = -15 to 45"))
    }

    /** Chat run 47705189365 (l_bracket 1/30): the model wrote the base block with y0 -40, y1 40; the drawing gives width 80
     *  centred on y = 0 and the factory map starts with calc "80/2". The refusal names that calc; a refused line written
     *  again is told to change as the refusal says (not "write the NEXT line"). */
    @Test fun aHalfOfADrawingSizeIsAnsweredWithItsCalc() {
        val d = AiDrawing.request("Model the part in the attached drawing.", "L-bracket 105 × 80 × 80, t 8\nL-bracket, thickness 8 everywhere, width 80 (Y), centred on y = 0.\n" +
            "Base: length 105 along +X from x = 0, z = 0 to 8. Upright: at x = 0 to 8, height 80 (z = 0 to 80).\nOne body.")
        val block = """{"name":"base","call":{"tool":"createBlock","x0":0,"x1":105,"y0":-40,"y1":40,"z0":0,"z1":8}}"""
        val t = Script(mutableListOf(block, block, """{"tool":"calc","expr":"80/2"}""", block))
        AiMap(t, noHost, null).run(d, "s", "", { "" })
        assertTrue(t.sent[1], t.sent[1].contains("""{"tool":"calc","expr":"80/2"}"""))
        assertTrue(t.sent[2], t.sent[2].startsWith("You wrote that same refused line again") && !t.sent[2].contains("write the NEXT line"))
        assertTrue(t.sent[4], t.sent[4].startsWith("Added T1"))
    }

    /** Try 2 (runs 47714337395 ff., l_bracket 2/30): the model wrote the upright's hole (along X, y = 20, z = 44) three
     *  times in a row. The refusal named the mirror at "y = 20, z = -44" (the drawing says y = ±20), and the 3rd identical
     *  line ended the map before the code could add the mirror itself. Now the mirror follows the drawing's ± and the 3rd
     *  time the code adds it, and the map goes on. */
    @Test fun aRepeatedHoleGetsTheDrawingsMirrorAddedNotAStop() {
        val d = AiDrawing.request("Model the part in the attached drawing.", "L-bracket 105 × 80 × 80, t 8\nL-bracket, thickness 8 everywhere, width 80 (Y), centred on y = 0.\n" +
            "Base: length 105 along +X from x = 0, z = 0 to 8. Upright: at x = 0 to 8, height 80 (z = 0 to 80).\nBase: 2 holes Ø14 through, at x = 56.5, y = ±20.\n" +
            "Upright: 2 holes Ø14 through along X, at z = 44, y = ±20.\nParts list\n1 L-bracket 105 × 80 × 80, t = 8, holes 4 × Ø14")
        val up = """{"name":"hole","on":"BL1","call":{"tool":"hole","body":"BL1","d":14,"axis":"x","x":0,"y":20,"z":44,"depth":0,"cbore":0,"cdepth":0}}"""
        val t = Script(mutableListOf("""{"tool":"calc","expr":"80/2"}""",
            """{"name":"base","call":{"tool":"createBlock","x0":0,"x1":105,"y0":-40,"y1":40,"z0":0,"z1":8}}""",
            """{"name":"upright","call":{"tool":"createBlock","x0":0,"x1":8,"y0":-40,"y1":40,"z0":0,"z1":80}}""",
            """{"name":"join","on":"BL1","call":{"tool":"combine","op":"union","target":"BL1","with":"BL2"}}""",
            up, up, up))
        val out = AiMap(t, noHost, null).run(d, "s", "", { "" })
        val i = t.sent.indexOfFirst { it.contains("the next one is its mirror") }
        assertTrue(t.sent.joinToString("\n"), i > 0 && t.sent[i].contains("mirror at y = -20, z = 44"))
        assertTrue(t.sent.joinToString("\n"), t.sent.getOrNull(i + 1)?.contains("Added by the app: the mirror copy at y = -20, z = 44") == true)
        assertTrue("$out", out !is AiAgent.Outcome.Failed || !(out as AiAgent.Outcome.Failed).error.startsWith("map: the same answer"))
    }

    @Test fun finalCheckFindsTheSizeLineAfterOtherLines() {
        // the app's drawing text can start with other lines (values found, sheet header): the size line is the one with
        // X, Y and Z labels and the title's a × b × c
        val d = "Values found: 115, 50, 19\nDrawing F-PLATE-218\nPlate 115 × 50 × 19: length 115 (X), width 50 (Y), thickness 19 (Z)."
        assertTrue(AiMap.axisProblem("\"Box 30\": 19.0 x 50.0 x 115.0 mm at x 0.0, y 0.0, z 0.0..115.0", d) != null)
    }

    @Test fun finalCheckCountsOnlyHolesThatLandOnTheBody() {
        val holes = listOf(-54.0, 54.0).map { org.json.JSONObject("""{"tool":"hole","body":"PL1","d":11,"axis":"z","x":$it,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}""") }
        val standing = "\"Box 25\": 21.0 x 35.0 x 130.0 mm at x 0.0, y 0.0, z 0.0..130.0"
        val lying = "\"Box 25\": 130.0 x 35.0 x 21.0 mm at x 0.0, y 0.0, z 0.0..21.0"
        assertTrue(AiMap.holesOffBody(standing, holes)!!.contains("2 of 2 holes"))
        assertEquals(null, AiMap.holesOffBody(lying, holes))
        // a body placed off the origin, holes given relative to its centre: on the body
        assertEquals(null, AiMap.holesOffBody("\"Box 2\": 130.0 x 35.0 x 21.0 mm at x 200.0, y 0.0, z 0.0..21.0", holes))
    }
}

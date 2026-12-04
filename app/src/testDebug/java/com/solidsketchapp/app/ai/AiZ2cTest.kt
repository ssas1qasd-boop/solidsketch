package com.solidsketchapp.app.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Zero-to-CAD sample -> factory sample (AiZ2c): every number of a call is on the drawing, and each body is named by the
 *  step that made it, with the host's "<Kind> <n>" counter. */
class AiZ2cTest {
    private val json = """{"uuid":"091a8806-51bf","split":"train","ops":["revolve","fillet/chamfer","holes/threads"],"calls":[
        {"tool":"revolve","profile":[[15,-10],[40,-10],[40,10],[15,10]],"deg":120,"x":0,"y":0},
        {"tool":"chamferEdges","body":"Revolve 1","c":2,"edges":"all"},
        {"tool":"createCylinder","d":4,"h":73.9939,"x":12,"y":9,"z":-63.9939},
        {"tool":"combine","op":"subtract","target":"Revolve 1","with":"Cylinder 2"},
        {"tool":"sketchExtrude","origin":[0,0,10],"u":[1,0,0],"v":[0,1,0],"lines":[[-5,-3,5,-3],[5,-3,5,3],[5,3,-5,3],[-5,3,-5,-3]],"circles":[],"arcs":[],"from":0,"to":2,"op":"new"},
        {"tool":"combine","op":"subtract","target":"Revolve 1","with":"Extrude 3"}],
        "truth":{"volume":27906.4,"bbox":[-19,0,-10,39.95,40,10],"bodies":1}}"""

    @Test fun everyNumberIsOnTheDrawing() {
        val s = AiZ2c.sample(JSONObject(json), 0)
        assertEquals(6, s.calls.size)
        val text = s.notes.joinToString("\n").replace("\n   ", " ")   // wrapped sheet lines read as one
        for (w in listOf("(15, -10)", "(40, 10)", "120°", "chamfer 2", "Ø4", "73.99", "(12, 9, -63.99)", "the body of step 3 cut from the body of step 1",
            "line (-5, -3) to (5, -3)", "Extrude 0 to 2", "the body of step 5 cut from the body of step 1")) assertTrue("missing $w in\n$text", w in text)
        assertEquals(27906.4, s.formula!!, 1e-9)
        assertEquals(listOf(-19.0, 0.0, -10.0, 39.95, 40.0, 10.0), AiDeepCad.bbox(s)!!.toList())
    }

    @Test fun aTurnedSketchPlaneReadsBack() {
        // z2c factory: u (-0.809, 0.588, 0) was written back with 2 decimals and was then no longer a unit vector
        val t = json.replace("\"u\":[1,0,0],\"v\":[0,1,0]", "\"u\":[-0.809,0.588,0],\"v\":[-0.588,-0.809,0]")
        val s = AiZ2c.sample(JSONObject(t), 0)
        assertEquals(-0.809, (s.calls[4] as AiAgent.Call.SketchExtrude).u[0], 1e-9)
    }

    @Test fun loftAndSweepHaveTheirDrawingSteps() {
        // owner 2026-12-04: Zero-to-CAD lofts and sweeps (tools/z2c/convert.py), each number on the drawing, bodies "Loft n" / "Sweep n"
        val s = AiZ2c.sample(JSONObject("""{"uuid":"5e1f0c2a-0000","split":"train","ops":["loft","sweep"],"calls":[
            {"tool":"loft","sections":[[0,-10,-5,10,-5,10,5,-10,5],[15,8]],"x":0,"y":0,"smooth":false},
            {"tool":"sweep","d":4,"path":[[0,0,0],[0,0,20],[20,0,20]],"round":5},
            {"tool":"sweep","profile":[[-1,-2],[1,-2],[1,2],[-1,2]],"path":[[30,0,0],[30,0,10]],"round":0},
            {"tool":"combine","op":"union","target":"Loft 1","with":"Sweep 2"},
            {"tool":"combine","op":"subtract","target":"Loft 1","with":"Sweep 3"}],
            "truth":{"volume":1000,"bbox":[-10,-5,0,30,5,20],"bodies":1}}"""), 0)
        val text = s.notes.joinToString("\n").replace("\n   ", " ")   // wrapped sheet lines read as one
        for (w in listOf("Loft through", "z 0: outline (-10, -5), (10, -5), (10, 5), (-10, 5)", "z 15: circle Ø8 centred on (0, 0)", "straight",
            "Sweep a circle Ø4", "path (0, 0, 0), (0, 0, 20), (20, 0, 20)", "corners rounded R5",
            "section (u, v) (-1, -2), (1, -2), (1, 2), (-1, 2)", "path (30, 0, 0), (30, 0, 10)", "sharp corners",
            "the body of step 2 joined to the body of step 1", "the body of step 3 cut from the body of step 1")) assertTrue("missing $w in\n$text", w in text)
    }

    @Test fun theDrawingKeepsTheCallsNumbersWhole() {
        // owner 2026-12-05, Zero-to-CAD turns: half the maps were refused by the map checks: 0.966 / 1.124 shown as 0.97 / 1.12,
        // a long step line broken in the middle of 31.64 on the sheet, and the title's id 029411b6 read as the number 29411
        val t = json.replace("\"u\":[1,0,0],\"v\":[0,1,0]", "\"u\":[0.966,0.259,0],\"v\":[-0.259,0.966,0]")
            .replace("[[-5,-3,5,-3],[5,-3,5,3],[5,3,-5,3],[-5,3,-5,-3]]", "[[31.64,-3,37.64,-3],[37.64,-3,37.64,3],[37.64,3,31.64,3],[31.64,3,31.64,-3]]")
        val s = AiZ2c.sample(JSONObject(t), 0); val text = s.notes.joinToString("\n").replace("\n   ", " ")   // wrapped sheet lines read as one
        for (w in listOf("(0.966, 0.259, 0)", "(-0.259, 0.966, 0)", "73.99")) assertTrue("missing $w in\n$text", w in text)
        assertTrue("a sheet line over 120 characters", s.notes.all { it.length <= 120 })
        assertTrue("a number cut at a line end", s.notes.zipWithNext().none { (a, b) -> a.trimEnd().last().isDigit() && b.trim().firstOrNull()?.isDigit() == true })
        assertTrue("31.64 whole on the sheet", s.notes.any { "(31.64, -3)" in it })
        assertTrue("the title has the sample id: ${s.title}", s.title.none { it.isDigit() })
    }

    @Test(expected = IllegalArgumentException::class) fun theSameCallTwiceIsRefused() {
        // the map refuses a line written twice ("You wrote that same line already"), so such a sample has no clean map
        val last = """{"tool":"combine","op":"subtract","target":"Revolve 1","with":"Extrude 3"}"""
        val t = json.replace(last, "$last,\n        $last")
        AiZ2c.sample(JSONObject(t), 0)
    }

    @Test(expected = IllegalArgumentException::class) fun aBodyNoStepMadeIsRefused() {
        AiZ2c.sample(JSONObject(json.replace("\"with\":\"Cylinder 2\"", "\"with\":\"Cylinder 9\"")), 0)
    }
}

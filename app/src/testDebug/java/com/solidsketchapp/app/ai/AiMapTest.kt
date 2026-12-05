package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsMove
import com.solidsketchapp.app.SsNative
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Owner 2026-12-04, "Map, then task by task" (AiMap) with fixed ids and frames (docs/ai/ID-FRAMES.md): a scripted model
 *  writes the map, then does one task per conversation; the code checks each call against the map in the id's own frame,
 *  refuses numbers that are not on the drawing, places bodies by their frames, keeps plan.json and resumes from it. */
class AiMapTest {
    private val root = File(System.getProperty("ss.root") ?: "..")
    private val drawing = "Bushing Ø26 × 54 with counterbore\nBushing Ø26, length 54 along Z, from z = 0 to 54.\nBore Ø11 through.\n" +
        "Counterbore Ø21, depth 17, from the top face (z = 54).\nOne body."
    private val request = AiDrawing.request("Model the part in the attached drawing.", drawing)

    /** Answers per conversation: the map's, then each task's ("-T1", "-T2"), in order; records what each was sent. */
    private class Script(val lines: Map<String, MutableList<String>>) : AiMap.Talk {
        val sent = ArrayList<Pair<String, String>>(); val systems = HashMap<String, String>()
        override fun open(id: String, system: String) { systems[id] = system }
        override fun close(id: String) {}
        override fun send(id: String, text: String): String { sent += id to AiMap.reply(text)
            return (lines.entries.firstOrNull { id.endsWith(it.key) } ?: lines.entries.first { id.contains(it.key) }).value.removeAt(0) }
    }

    private val noHost = object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "no bodies" }
    private fun mapOnly(req: String, vararg lines: String): List<String> {
        val talk = Script(mapOf("-map" to (lines.toMutableList() + """{"ask":"stop"}""").toMutableList(), "-T" to MutableList(40) { """{"answer":"stop"}""" }))
        AiMap(talk, noHost, null).run(req, "s", "", { "" })
        return talk.sent.filter { it.first.endsWith("-map") }.map { it.second }
    }

    private val bu = """{"name":"bushing","row":1,"call":{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}}"""
    private val bore = """{"name":"bore and counterbore","on":"BU1","call":{"tool":"hole","body":"BU1","d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":21,"cdepth":17}}"""

    @Test fun mapThenTaskByTask() {
        assumeTrue("host libsscore_jni.so", AiPartsTest.hostLib())
        val talk = Script(mapOf("-map" to mutableListOf(
            """{"name":"bushing","call":{"tool":"createCylinder","d":26,"h":41,"x":0,"y":0,"z":0}}""",  // 41: not on the drawing
            bu, bore, """{"map_done":true}"""),
            "-T1" to mutableListOf("""{"tool":"createCylinder","d":26,"h":50,"x":0,"y":0,"z":0}""",  // wrong: the check says so
                """{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}""", """{"answer":"T1 done"}"""),
            "-T2" to mutableListOf("""{"tool":"hole","body":"Cylinder 1","d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":21,"cdepth":17}""", """{"answer":"T2 done"}""")))
        val host = AiLoopTest.Host(emptyList())
        val plan = File.createTempFile("plan", ".json").also { it.delete() }
        try {
            val out = AiMap(talk, host, plan).run(request, "s", "", { "" })
            assertTrue("$out", out is AiAgent.Outcome.Done)
            assertTrue(talk.sent.any { it.first == "s-map" && it.second.contains("41 is not on the drawing") })
            // the check names the part id and its frame
            assertTrue(talk.sent.any { it.first == "s-T1" && it.second.contains("T1 BU1 bushing: h map 54, yours 50 (in BU1's frame)") })
            assertTrue(talk.sent.filter { it.first.startsWith("s-T") }.none { it.second.contains("Counterbore Ø21, depth 17") })
            // the task names its part, what it acts on, and gets the body name for the part id
            val t2 = talk.sent.first { it.first == "s-T2" }.second
            assertTrue(t2, t2.contains("Map: T1 BU1 bushing ✓, T2 B1 bore and counterbore ← now") && t2.contains("Task T2 (B1 bore and counterbore on BU1)") && t2.contains("\"body\":\"Cylinder 1\""))
            assertTrue(talk.systems["s-map"]!!.startsWith(AiMap.SYSTEM) && AiMap.regexFor(talk.systems["s-map"]) == AiMap.REGEX)
            for (l in listOf(bu, bore)) assertTrue(l, Regex(AiMap.REGEX).matches(l))
            assertEquals(1, host.bodies.size)
            val want = AiLoopTest.Host(emptyList())
            try {
                for (l in File(root, "tests/ai/factory/bushing/001/calls.jsonl").readLines().filter { it.isNotBlank() }) want.exec((AiAgent.validate(l) as AiAgent.Parsed.Tool).call)
                assertEquals(Math.abs(SsNative.volume(want.bodies[0].mesh)), Math.abs(SsNative.volume(host.bodies[0].mesh)), 1.0)
            } finally { want.bodies.forEach { SsNative.free(it.mesh) } }
            // plan.json keeps ids, rows, frames and the body link; a second run resumes and asks the model nothing
            val saved = JSONObject(plan.readText()).getJSONArray("tasks")
            assertEquals("BU1", saved.getJSONObject(0).getString("ref")); assertEquals(1, saved.getJSONObject(0).getInt("row"))
            assertEquals("Cylinder 1", saved.getJSONObject(0).getString("body")); assertEquals("BU1", saved.getJSONObject(1).getJSONObject("frame").getString("in"))
            val again = Script(emptyMap())
            val out2 = AiMap(again, host, plan).run(request, "s", "", { "" })
            assertTrue("$out2", out2 is AiAgent.Outcome.Done && again.sent.isEmpty())
        } finally { host.bodies.forEach { SsNative.free(it.mesh) }; plan.delete() }
    }

    /** Owner 2026-12-04: a repeated group is one task list plus a frame; Gemma writes only local values, the code places
     *  the copies (THROW2 = THROW1's tasks at x 140, turned 180° about X), and moving a parent moves its children. */
    @Test fun repeatedGroupIsPlacedByItsFrameAndMovesWithItsParent() {
        assumeTrue("host libsscore_jni.so", AiPartsTest.hostLib())
        val d = AiDrawing.request("Model the part in the attached drawing.", "Two throws. Pin Ø14 × 26 at throw 23.5; throw 1 at x = 40, throw 2 at x = 140, " +
            "turned 180° about X; web 46.5 × 24 × 7.\nParts list\nN Part / size\n1 Throw 1\n2 Throw 2")
        val talk = Script(mapOf("-map" to mutableListOf(
            """{"name":"throw 1","row":1,"frame":{"in":"","at":[40,0,0],"axis":[0,0,1],"deg":0}}""",
            """{"name":"pin","frame":{"in":"G1","at":[0,23.5,0],"axis":[0,0,1],"deg":0},"call":{"tool":"createCylinder","d":14,"h":26,"x":0,"y":0,"z":0}}""",
            """{"name":"throw 2","row":2,"frame":{"in":"","at":[140,0,0],"axis":[1,0,0],"deg":180},"repeat":"G1"}""",
            """{"map_done":true}"""),
            "-T1.1" to mutableListOf("""{"tool":"createCylinder","d":14,"h":26,"x":0,"y":0,"z":0}""", """{"answer":"done"}"""),
            "-T2.1" to mutableListOf("""{"tool":"createCylinder","d":14,"h":26,"x":0,"y":0,"z":0}""", """{"answer":"done"}""")))
        val host = AiLoopTest.Host(emptyList())
        try {
            val m = AiMap(talk, host, null)
            val out = m.run(d, "s", "", { "" })
            assertTrue("$out", out is AiAgent.Outcome.Done)
            assertTrue(talk.sent.any { it.second.startsWith("Added T2 G2, T2.1 P2") })   // next free id of type P
            assertEquals(listOf("T1", "T1.1", "T2", "T2.1"), m.tasks.map { it.id })
            assertEquals("G2", m.tasks[3].frame.parent)
            fun box(i: Int) = SsMove.bounds(host.bodies[i].mesh)!!
            // P1: x 40 ± 7, y 23.5 ± 7, z 0..26; P2: x 140 ± 7, y -23.5 ± 7, z -26..0 (turned 180° about X)
            assertArrayEquals(doubleArrayOf(33.0, 16.5, 0.0, 47.0, 30.5, 26.0), box(0), 0.05)
            assertArrayEquals(doubleArrayOf(133.0, -30.5, -26.0, 147.0, -16.5, 0.0), box(1), 0.05)
            // moving THROW2 to x 100 moves P2 with it
            m.moveFrame("G2", AiFrame("", doubleArrayOf(100.0, 0.0, 0.0), doubleArrayOf(1.0, 0.0, 0.0), 180.0))
            assertArrayEquals(doubleArrayOf(93.0, -30.5, -26.0, 107.0, -16.5, 0.0), box(1), 0.05)
            assertArrayEquals(doubleArrayOf(33.0, 16.5, 0.0, 47.0, 30.5, 26.0), box(0), 0.05)
        } finally { host.bodies.forEach { SsNative.free(it.mesh) } }
    }

    /** A hole in a placed part: local values in the part's frame; the code drills it at the world point. */
    @Test fun featureUsesItsPartsFrame() {
        assumeTrue("host libsscore_jni.so", AiPartsTest.hostLib())
        val d = AiDrawing.request("Model the part in the attached drawing.", "Plate 60 × 40 × 5 at x = 100. Hole Ø8 through at 10 from its centre on X.\nOne body.")
        val talk = Script(mapOf("-map" to mutableListOf(
            """{"name":"plate","frame":{"in":"","at":[100,0,0],"axis":[0,0,1],"deg":0},"call":{"tool":"createBox","w":60,"d":40,"h":5,"x":0,"y":0,"z":0}}""",
            """{"name":"hole","on":"PL1","after":"T1","call":{"tool":"hole","body":"PL1","d":8,"axis":"z","x":10,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}}""",
            """{"map_done":true}"""),
            "-T1" to mutableListOf("""{"tool":"createBox","w":60,"d":40,"h":5,"x":0,"y":0,"z":0}""", """{"answer":"done"}"""),
            "-T2" to mutableListOf("""{"tool":"hole","body":"Box 1","d":8,"axis":"z","x":10,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}""", """{"answer":"done"}""")))
        val host = AiLoopTest.Host(emptyList())
        try {
            val out = AiMap(talk, host, null).run(d, "s", "", { "" })
            assertTrue("$out", out is AiAgent.Outcome.Done)
            assertArrayEquals(doubleArrayOf(70.0, -20.0, 0.0, 130.0, 20.0, 5.0), SsMove.bounds(host.bodies[0].mesh)!!, 0.05)
            // the hole went through at world x 110: the volume lost is π·4²·5
            assertEquals(60.0 * 40 * 5 - Math.PI * 16 * 5, Math.abs(SsNative.volume(host.bodies[0].mesh)), 2.0)
            assertTrue(talk.sent.first { it.first == "s-T2" }.second.contains("Task T2 (H1 hole on PL1, after T1)"))
        } finally { host.bodies.forEach { SsNative.free(it.mesh) } }
    }

    /** Plan item 8 (owner 2026-12-04): the model never writes an id. The code gives the task id and the part id by type,
     *  replies with them and lists the parts; a call that names an id not on that list is refused with the list. */
    @Test fun idsAreGivenByTheCodeAndPickedFromTheList() {
        val h = """"d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}}"""
        val r = mapOnly(request, bu,
            """{"name":"bore","call":{"tool":"hole","body":"T1",$h""",
            """{"name":"bore","call":{"tool":"hole","body":"P9",$h""",
            """{"name":"bore","frame":{"in":"Q1","at":[0,0,0],"axis":[0,0,1],"deg":0},"call":{"tool":"hole","body":"BU1",$h""",
            """{"name":"bore","after":"T7","call":{"tool":"hole","body":"BU1",$h""",
            """{"name":"bore","after":"T1","call":{"tool":"hole","body":"BU1",$h""",
            """{"name":"through holes","call":{"tool":"hole","body":"BU1","d":21,"axis":"z","x":0,"y":0,"z":54,"depth":17,"cbore":0,"cdepth":0}}""")
        assertTrue(r[1], r[1].startsWith("Added T1 BU1 (bushing).") && r[1].contains("Parts: BU1 bushing [T1]\n"))
        assertTrue(r[2], r[2].contains("\"body\":\"T1\" is a task id; name the part by its id (BU1)"))
        assertTrue(r[3], r[3].contains("\"body\":\"P9\" is not a part of this map (BU1)"))
        assertTrue(r[4], r[4].contains("frame \"in\":\"Q1\" is not a part"))
        assertTrue(r[5], r[5].contains("\"after\":\"T7\" is not an earlier task"))
        assertTrue(r[6], r[6].startsWith("Added T2 B1 (bore) on BU1") && r[6].contains("Parts: BU1 bushing [T1]; B1 bore on BU1 [T2]\n"))
        assertTrue(r[7], r[7].startsWith("Added T3 H1 (through holes) on BU1"))
        // the grammar has no place for an id written by the model
        assertTrue(!Regex(AiMap.REGEX).matches("""{"task":"T1","ref":"BU1","name":"bushing","call":{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}}"""))
        assertEquals("CB", AiMap.prefixFor("counterbore", JSONObject("""{"tool":"hole"}""")))
        assertEquals("U", AiMap.prefixFor("cut bore", JSONObject("""{"tool":"combine"}""")))
        assertEquals("G", AiMap.prefixFor("throw 1", null))
    }

    /** Loop map-10 (flange-001): after the right tasks the planner opened a group and wrote the whole flange again inside
     *  it, again and again. A group is dropped when the drawing repeats no set, and the same part twice is refused. */
    @Test fun groupsOnlyForRepeatedSetsAndNoSamePartTwice() {
        val r = mapOnly(request, bu,
            """{"name":"assembly","frame":{"in":"","at":[0,0,0],"axis":[0,0,1],"deg":0}}""",
            """{"name":"outer cylinder","call":{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}}""")
        assertTrue(r[2], r[2].startsWith("Not added: the drawing repeats no set of parts"))
        assertTrue(r[3], r[3].contains("same part as T1 BU1"))
        // loop map-11 (flange-001): the same bore again on the same part
        val r2 = mapOnly(request, bu, bore, bore)
        assertTrue(r2[3], r2[3].contains("same feature as T2 B1"))
    }

    /** Loop map-12 (new samples 010): "body":"T1 BU1" copied from the parts list; map_done after the cylinder alone
     *  (bore Ø8 and counterbore Ø18 missing); calc of a drawing number; the disc Ø145 as a 145 x 16 box; the nut left
     *  unthreaded. */
    @Test fun copiedListEntriesMissingDiametersAndFeatures() {
        val r = mapOnly(request, bu,
            """{"name":"bore","call":{"tool":"hole","body":"T1 BU1","d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}}""",
            """{"map_done":true}""",
            """{"tool":"calc","expr":"21"}""")
        assertTrue(r[2], r[2].startsWith("Added T2 B1 (bore) on BU1"))
        assertTrue(r[3], r[3].contains("the drawing has Ø21 that no task uses"))
        assertTrue(r[4], r[4].contains("21 is known already"))
        val fl = AiDrawing.request("Model the part in the attached drawing.", "Disc Ø145, thickness 16, from z = 0 to 16.\nOne body.")
        val f = mapOnly(fl, """{"name":"flange","call":{"tool":"createBox","w":145,"d":16,"h":16,"x":0,"y":0,"z":0}}""")
        assertTrue(f[1], f[1].contains("round part Ø145: write it with createCylinder"))
        val bn = AiDrawing.request("Model the part in the attached drawing.", "Bolt M8 × 1.25 × 40, s = 13, k = 5.3.\nNut M8 s = 13, m = 6.8, hole Ø6.6 at z = 19.\n" +
            "The nut is threaded by the bolt (nut minus bolt, bolt kept): 2 bodies.")
        val b = mapOnly(bn, """{"name":"bolt","call":{"tool":"hexBolt","d":8,"pitch":1.25,"L":40,"b":0,"s":13,"k":5.3,"endChamfer":0,"headChamfer":30,"x":0,"y":0,"z":0}}""",
            """{"name":"nut","call":{"tool":"hexNut","d":8,"pitch":1.25,"s":13,"m":6.8,"hole":6.6,"chamfer":30,"x":0,"y":0,"z":19}}""", """{"map_done":true}""")
        assertTrue(b[3], b[3].contains("threaded by the bolt\": add its subtractKeep task"))
        // report fix 3 (stage 1 chat test, bolt_nut 18/18): subtractKeep target bolt, with nut cut the bolt and left the nut
        // whole; the nut is cut by its bolt
        val bolt = """{"name":"bolt","call":{"tool":"hexBolt","d":8,"pitch":1.25,"L":40,"b":0,"s":13,"k":5.3,"endChamfer":0,"headChamfer":30,"x":0,"y":0,"z":0}}"""
        val nut = """{"name":"nut","call":{"tool":"hexNut","d":8,"pitch":1.25,"s":13,"m":6.8,"hole":6.6,"chamfer":30,"x":0,"y":0,"z":19}}"""
        val rev = mapOnly(bn, bolt, nut, """{"name":"tap","call":{"tool":"subtractKeep","target":"BT1","with":"N1"}}""",
            """{"name":"tap","call":{"tool":"subtractKeep","target":"N1","with":"BT1"}}""")
        assertTrue(rev.joinToString("\n"), rev[3].startsWith("Map error: the nut is cut by its bolt: \"target\":\"N1\", \"with\":\"BT1\""))
        assertTrue(rev.joinToString("\n"), rev[4].startsWith("Added T3"))
    }

    /** Report fix 3 (stage 1 chat test, plate-212/219): "Done: all checked" with a 175 x 130 x 10 plate for the title's
     *  165 × 135 × 5. One body: its size must be the title's three sizes (in any order). */
    @Test fun finalCheckComparesTheBodyWithTheTitleSize() {
        val list = AiAgent.bodyList(listOf("Box 25" to "10.0 x 130.0 x 175.0 mm at x 0.0, y 0.0, z 0.0..10.0"), null)
        assertTrue(AiMap.sizeProblem(list, "Plate 165 × 135 × 5, 4 × Ø6")!!.contains("165 × 135 × 5"))
        val ok = AiAgent.bodyList(listOf("Box 1" to "165.0 x 135.0 x 5.0 mm at x 0.0, y 0.0, z 0.0..5.0"), null)
        assertEquals(null, AiMap.sizeProblem(ok, "Plate 165 × 135 × 5, 4 × Ø6"))
        // no three sizes in the title (a bolt's M8 × 1.25 × 60 is a thread, not a size), or 2 bodies: no check
        assertEquals(null, AiMap.sizeProblem(list, "Hex bolt M8 × 1.25 × 60 with nut M8"))
        assertEquals(null, AiMap.sizeProblem(list, "Flange Ø145 × 16"))
        val two = AiAgent.bodyList(listOf("A" to "1.0 x 1.0 x 1.0 mm at x 0.0, y 0.0, z 0.0..1.0", "B" to "1.0 x 1.0 x 1.0 mm at x 0.0, y 0.0, z 0.0..1.0"), null)
        assertEquals(null, AiMap.sizeProblem(two, "Plate 165 × 135 × 5"))
    }

    /** Plan item 11: the code drafts the skeleton from the drawing (lines with a Ø, a size or a named feature; not the
     *  title, view numbers or the parts list); each reply names what is left. */
    @Test fun skeletonFromTheDrawing() {
        val fl = AiDrawing.request("Model the part in the attached drawing.", "p1 (51,60): Flange Ø145 with hub Ø78\n" +
            "p1 (51,84): Drawing F-FLANGE-010 - Sheet 1 of 1 - All dimensions in mm - Z up - third-angle views\n" +
            "p1 (51,112): Disc Ø145, thickness 16, from z = 0 to 16, axis Z through the origin.\np1 (51,127): Hub Ø78, height 30, on top of the disc (z = 16 to 46).\n" +
            "p1 (51,142): Bore Ø40 through disc and hub.\np1 (51,156): 3 holes Ø5 through the disc, equally spaced on PCD 112, the first on +X.\n" +
            "p1 (51,185): Parts list\np1 (51,201): N Part / size\np1 (51,215): 1 Flange Ø145 × 16\np1 (71,539): 145\np1 (166,652): Top view")
        val talk = Script(mapOf("-map" to mutableListOf("""{"name":"disc","call":{"tool":"createCylinder","d":145,"h":16,"x":0,"y":0,"z":0}}""", """{"ask":"stop"}""")))
        AiMap(talk, noHost, null).run(fl, "s", "", { "" })
        val r = talk.sent.map { it.second }
        assertTrue(r[0], r[0].contains("Features of the drawing (one or more tasks each, no others): F1 Disc Ø145, thickness 16, from z = 0 to 16, axis Z through the origin; " +
            "F2 Hub Ø78, height 30, on top of the disc (z = 16 to 46); F3 Bore Ø40 through disc and hub; F4 3 holes Ø5 through the disc, equally spaced on PCD 112, the first on +X\nWrite"))
        assertTrue(r[1], r[1].endsWith("Left from the drawing: F2 Hub Ø78, height 30, on top of the disc (z = 16 to 46); F3 Bore Ø40 through disc and hub; " +
            "F4 3 holes Ø5 through the disc, equally spaced on PCD 112, the first on +X"))
    }

    /** Loop map-13 (l_bracket-011 sent the same calc 57 times; each one was answered): the same answer twice is told
     *  so, three times ends the map. */
    @Test fun theSameAnswerThreeTimesEndsTheMap() {
        val c = """{"tool":"calc","expr":"54/2"}"""
        val talk = Script(mapOf("-map" to mutableListOf(c, c, c, """{"ask":"never reached"}""")))
        val out = AiMap(talk, noHost, null).run(request, "s", "", { "" })
        assertTrue("$out", out is AiAgent.Outcome.Failed && (out as AiAgent.Outcome.Failed).error.startsWith("map: the same answer 3 times"))
        assertTrue(talk.sent[2].second, talk.sent[2].second.startsWith("You wrote that same line already"))
    }

    /** Plan item 12: the generic tool error is split; the refusal names the tool and the exact cause. */
    @Test fun toolErrorsNameTheToolAndTheCause() {
        val r = mapOnly(request, """{"name":"bushing","call":{"tool":"createCylinder","d":"big","h":54,"x":0,"y":0,"z":0}}""")
        assertTrue(r[1], r[1].startsWith("Map error: the createCylinder call: \"d\" must be a number"))
    }

    /** Check gate (owner 2026-12-04): map_done before the last of a repeated feature was accepted (1,366 injected
     *  "map_done too early" made a different part: the 4th plate hole, a 2nd web or journal, a DeepCAD step). The map
     *  must cover each Ø as many times as the drawing has it, and every number of the drawing's feature lines. */
    @Test fun mapDoneNeedsEveryRepeatAndEveryNumber() {
        val plate = AiDrawing.request("Model the part in the attached drawing.", "Plate 135 × 70 × 8, 4 × Ø6\n" +
            "Plate 135 × 70 × 8: length 135 (X), width 70 (Y), thickness 8 (Z).\nBase on z = 0, centred on the origin.\n" +
            "4 through holes Ø6 at x = -59.5, y = -27; x = 59.5, y = -27; x = 59.5, y = 27; x = -59.5, y = 27.\nParts list\n")
        fun hole(x: Double, y: Double) = """{"name":"hole","call":{"tool":"hole","body":"PL1","d":6,"axis":"z","x":$x,"y":$y,"z":0,"depth":0,"cbore":0,"cdepth":0}}"""
        val box = """{"name":"plate","call":{"tool":"createBox","w":135,"d":70,"h":8,"x":0,"y":0,"z":0}}"""
        val r = mapOnly(plate, box, hole(-59.5, -27.0), hole(59.5, -27.0), hole(59.5, 27.0), """{"map_done":true}""")
        assertTrue(r.last(), r.last().startsWith("Map error: the drawing has Ø6 4 times"))
        val ok = mapOnly(plate, box, hole(-59.5, -27.0), hole(59.5, -27.0), hole(59.5, 27.0), hole(-59.5, 27.0), """{"map_done":true}""")
        assertTrue(ok.joinToString("\n"), ok.size == 6 && ok.none { it.startsWith("Map error") })
        val lb = AiDrawing.request("Model the part in the attached drawing.", "L-bracket 145 × 120 × 100, t 4\n" +
            "L-bracket, thickness 4 everywhere, width 100 (Y), centred on y = 0.\n" +
            "Base: length 145 along +X from x = 0, z = 0 to 4. Upright: at x = 0 to 4, height 120 (z = 0 to 120).\nParts list\n")
        val r2 = mapOnly(lb, """{"tool":"calc","expr":"100/2"}""", """{"name":"base","call":{"tool":"createBlock","x0":0,"x1":145,"y0":-50,"y1":50,"z0":0,"z1":4}}""", """{"map_done":true}""")
        assertTrue(r2.last(), r2.last().startsWith("Map error: the drawing's 120 (") )
    }

    /** Stage 1 chat test (owner 2026-12-05, report fix 1): l_bracket "2 holes Ø6 through, at x = 27, y = ±5". The model wrote
     *  the y = 5 hole, then map_done (Ø6 1 of 2), then the y = 5 hole again (same feature), map_done, ... until the map
     *  stopped (20 of 20 l_bracket, 12 plate). The refusals now name the missing mirror copy (y = -5), and the 2nd time the
     *  same feature is written while that Ø is short, the code adds the mirror itself. */
    @Test fun repeatedFeatureNamesAndAddsTheMirrorCopy() {
        val lb = AiDrawing.request("Model the part in the attached drawing.", "L-bracket 45 × 20 × 55, t = 9, holes 2 × Ø6\n" +
            "Base: length 45 along +X from x = 0, width 20 (Y) centred on y = 0, z = 0 to 9. Upright: x = 0 to 9, z = 0 to 55.\n" +
            "Base: 2 holes Ø6 through, at x = 27, y = ±5.\nParts list\n")
        val base = """{"name":"base","call":{"tool":"createBlock","x0":0,"x1":45,"y0":-10,"y1":10,"z0":0,"z1":9}}"""
        val hole = """{"name":"hole","call":{"tool":"hole","body":"BL1","d":6,"axis":"z","x":27,"y":5,"z":0,"depth":0,"cbore":0,"cdepth":0}}"""
        val done = """{"map_done":true}"""
        val r = mapOnly(lb, """{"tool":"calc","expr":"20/2"}""", base, hole, done, hole, done, hole, done)
        val all = r.joinToString("\n")
        assertTrue(all, r[4].startsWith("Map error: the drawing has Ø6 2 times but the map has it 1 times") && r[4].contains("y = -5"))
        assertTrue(all, r[5].contains("same feature as T2") && r[5].contains("y = -5"))
        // the 2nd same-feature line while Ø6 is short: the code adds the mirror (y = -5) and the map then closes
        assertTrue(all, r[7].startsWith("Added T3") && r[7].contains("y = -5"))
        assertTrue(all, r.size == 8)
    }

    /** Plan item 11 (owner 2026-12-04): the made count must EQUAL the drawing's count (6× Ø8, 4 holes, n on PCD, 2 places). */
    @Test fun repeatCountsMustBeEqual() {
        fun req(l: String) = AiDrawing.request("Model the part in the attached drawing.", "Plate 100 × 60 × 10\n" +
            "Plate 100 × 60 × 10: length 100 (X), width 60 (Y), thickness 10 (Z), on z = 0, centred.\n$l\nParts list\n")
        val box = """{"name":"plate","call":{"tool":"createBox","w":100,"d":60,"h":10,"x":0,"y":0,"z":0}}"""
        fun hole(x: Int, y: Int = 20) = """{"name":"hole","call":{"tool":"hole","body":"PL1","d":8,"axis":"z","x":$x,"y":$y,"z":0,"depth":0,"cbore":0,"cdepth":0}}"""
        val done = """{"map_done":true}"""
        // 6× Ø8 written as a count with no space; 2 made
        val six = mapOnly(req("6× Ø8 through at y = 20, x = -40 to 40."), box, hole(-40), hole(40), done)
        assertTrue(six.last(), six.last().startsWith("Map error: the drawing has Ø8 6 times but the map has it 2 times"))
        // one too many
        val two = req("Ø8 through, 2 places, at y = 20, x = ±40 (y = -20 is free).")
        val three = mapOnly(two, box, hole(-40), hole(40), hole(40, -20), done)
        assertTrue(three.joinToString("\n"), three.any { it.contains("Ø8 2 times but the map would have it 3 times: this one is extra") })
        val ok = mapOnly(two, box, hole(-40), hole(40), done)
        assertTrue(ok.joinToString("\n"), ok.size == 4 && ok.none { it.startsWith("Map error") })
        // check gate: a DeepCAD drawing of 2 numbered sketch steps closed after the first (same outline, other extent)
        val dc = AiDrawing.request("Model the part in the attached drawing.", "DeepCAD model 0000-1\n" +
            "1. Sketch 1 on the plane through (0, 0, 0), x axis u (1, 0, 0), y axis v (0, 1, 0), normal (0, 0, 1): outline: circle centre (0, 0) r 5 (Ø10).\n" +
            "   Extrude 0 to 10 along the normal: new body.\n" +
            "2. Sketch 1 on the plane through (0, 0, 0), x axis u (1, 0, 0), y axis v (0, 1, 0), normal (0, 0, 1): outline: circle centre (0, 0) r 5 (Ø10).\n" +
            "   Extrude 0 to 30 along the normal: joined.\nOne body.\nParts list\n")
        fun sk(to: Int, op: String) = """{"name":"sketch extrude","call":{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[],"circles":[[0,0,5]],"arcs":[],"from":0,"to":$to,"op":"$op"${if (op == "new") "" else ",\"target\":\"X1\""}}}"""
        val one = mapOnly(dc, sk(10, "new"), done)
        assertTrue(one.last(), one.last().startsWith("Map error: the drawing has Ø10 2 times") || one.last().startsWith("Map error: the drawing has 2 sketch steps"))
        val both = mapOnly(dc, sk(10, "new"), sk(30, "union"), done)
        assertTrue(both.joinToString("\n"), both.size == 3 && both.none { it.startsWith("Map error") })
    }

    /** Data gate (173 crank maps, DeepCAD 054): a size given as two coordinates either side of 0 (web 88.5 from x = -29 to
     *  59.5) is their difference; an arc of a sketch prints no Ø, so it does not count as one more Ø42. */
    @Test fun signedDifferencesAndArcsAreNoExtraDiameters() {
        val web = AiDrawing.request("Model the part in the attached drawing.", "Web 88.5 × 58 × 20\n" +
            "Web: block 88.5 (X) × 58 (Y) × 20 (Z), x = -29 to 59.5, y = -29 to 29, z = 0 to 20.\nParts list\n")
        val r = mapOnly(web, """{"name":"web","call":{"tool":"createBlock","x0":-29,"x1":59.5,"y0":-29,"y1":29,"z0":0,"z1":20}}""", """{"map_done":true}""")
        assertTrue(r.joinToString("\n"), r.size == 2 && r.none { it.startsWith("Map error") })
        val dc = AiDrawing.request("Model the part in the attached drawing.", "DeepCAD model 0000-2\n" +
            "1. Sketch 1 on the plane through (0, 0, 0), x axis u (1, 0, 0), y axis v (0, 1, 0), normal (0, 0, 1): outline: circle centre (0, 0) r 21 (Ø42).\n" +
            "   Extrude 0 to 10 along the normal: new body.\n" +
            "2. Sketch 2 on the plane through (0, 0, 0), x axis u (1, 0, 0), y axis v (0, 1, 0), normal (0, 0, 1): outline: line (-21, 0) to (21, 0), arc (21, 0) to (-21, 0), centre (0, 0), sweep 180°.\n" +
            "   Extrude 0 to 30 along the normal: joined.\nOne body.\nParts list\n")
        val r2 = mapOnly(dc, """{"name":"sketch extrude","call":{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[],"circles":[[0,0,21]],"arcs":[],"from":0,"to":10,"op":"new"}}""",
            """{"name":"sketch extrude","call":{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[[-21,0,21,0]],"circles":[],"arcs":[[21,0,-21,0,0,0,180]],"from":0,"to":30,"op":"union","target":"X1"}}""", """{"map_done":true}""")
        assertTrue(r2.joinToString("\n"), r2.size == 3 && r2.none { it.startsWith("Map error") })
    }

    /** Context (owner 2026-12-04, principle item 2; chat round 3: 37 runs stopped with a full context, all in the map
     *  conversation after 18–33 turns, its system prompt with skills alone 11,956 characters): every map line and every
     *  task is a fresh conversation, and each conversation's whole prompt (system, skills, messages, answers) stays under
     *  AiMap.PROMPT_CHARS (80 % of 4096 tokens at 2.5 characters per token), with skills as big as the real ones. */
    @Test fun everyMapLineAndTaskFitsThePhoneContext() {
        class Counting(val map: MutableList<String>) : AiMap.Talk {
            var chars = 0; var most = 0; var mostId = ""; var sends = 0; var mostSends = 0; val sent = ArrayList<String>()
            override fun open(id: String, system: String) { chars = system.length; sends = 0 }
            override fun close(id: String) {}
            override fun send(id: String, text: String): String {
                sends++; mostSends = maxOf(mostSends, if (id.endsWith("-map")) sends else 0)
                val a = if (id.endsWith("-map")) { sent += AiMap.reply(text); if (map.isEmpty()) """{"ask":"stop"}""" else map.removeAt(0) }
                    else if (sends == 1) text.substringAfter("): ").substringBefore("\nDo only").let { c -> "{" + c.substringAfter("{") }
                    else """{"answer":"done"}"""
                chars += text.length + a.length; if (chars > most) { most = chars; mostId = id }; return a
            }
        }
        val skills = listOf("solidsketch-commands" to 3700, "drawing-reading" to 1900, "learned-rules" to 700, "recipe-bushing" to 1400)
            .joinToString("") { (n, k) -> "\n# Skill: $n\n" + "rule text. ".repeat(k / 11) }
        // 30 different sums, then the parts: far more lines than the 18 that filled the context
        val calcs = (1..30).map { """{"tool":"calc","expr":"54 - $it${" + 0".repeat(20)}"}""" }
        val t = Counting((listOf(bu) + calcs + bore + """{"map_done":true}""").toMutableList())
        val out = AiMap(t, noHost, null).run(request, "s", skills, { "" })
        assertTrue("most ${t.most} chars in $mostIdOf", t.most <= AiMap.PROMPT_CHARS)
        assertTrue("map conversations had up to ${t.mostSends} lines", t.mostSends == 1)
        assertTrue(t.sent.last(), t.sent.last().contains("Added T2 B1 (bore and counterbore) on BU1"))
        assertTrue("$out", out.steps.size == 2 && out.steps.all { it.ok })   // both tasks done (noHost lists no bodies)
    }
    private val mostIdOf = "one conversation"

    /** Clean refusal (owner 2026-12-04): a refused line changes nothing; the correct line right after it is accepted. */
    @Test fun aRefusedLineLeavesNothingBehind() {
        val r = mapOnly(request, """{"name":"bushing","row":1,"call":{"tool":"createCylinder","d":26,"h":99,"x":0,"y":0,"z":0}}""", bu, bore)
        assertTrue(r[1], r[1].startsWith("Map error") || r[1].startsWith("Not added"))
        assertTrue(r[2], r[2].startsWith("Added T1 BU1 "))
        assertTrue(r[3], r[3].startsWith("Added T2 B1 "))
    }

    /** Data gate (AiMistakeFactoryTest, 10 DeepCAD maps): a drawing of 3+ parts needs one map_done per part; the repeat
     *  guard must not end the map on the 3rd map_done, since each one was answered with a new part of the drawing. */
    @Test fun eachDrawingPartTakesItsOwnMapDone() {
        val d = AiDrawing.request("Model the part in the attached drawing.", "1. Sketch 1: outline: circle centre (0, 0) r 2 (Ø4).\n" +
            "   Extrude 0 to 3 along the normal: new body.\nOne body.\n" + "Drawing notes continue here.\n".repeat(130))
        val r = mapOnly(d, """{"name":"sketch extrude","call":{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[],"circles":[[0,0,2]],"arcs":[],"from":0,"to":3,"op":"new"}}""",
            """{"map_done":true}""", """{"map_done":true}""", """{"map_done":true}""")
        assertTrue(r.joinToString("\n"), r[1].startsWith("Added T1") && r.size == 4 && r.none { it.startsWith("You wrote") })
    }

    /** Factory check (AiMistakeFactoryTest): 22 correct DeepCAD maps were refused at map_done because a sketch circle
     *  gives its radius (r 2) and the drawing its Ø (Ø4). */
    @Test fun sketchCirclesCoverTheirDiameter() {
        val d = AiDrawing.request("Model the part in the attached drawing.", "1. Sketch 1: outline: line (10, -15) to (10, 15), circle centre (0, 15) r 2 (Ø4).\n" +
            "   Extrude 0 to 3 along the normal: new body.\nOne body.")
        val r = mapOnly(d, """{"name":"sketch extrude","call":{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[[10,-15,10,15]],"circles":[[0,15,2]],"arcs":[],"from":0,"to":3,"op":"new"}}""",
            """{"map_done":true}""")
        assertTrue(r[1], r[1].startsWith("Added T1"))
        assertTrue(r.joinToString("\n"), r.size == 2)   // map_done closed the map (no refusal, no further turn)
        // a radius printed to 0.01 mm: r 3.18 covers Ø6.35
        val d2 = AiDrawing.request("Model the part in the attached drawing.", "1. Sketch 1: circle centre (0, 0) r 3.18 (Ø6.35).\n   Extrude 0 to 3 along the normal: new body.\nOne body.")
        val r2 = mapOnly(d2, """{"name":"sketch extrude","call":{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[],"circles":[[0,0,3.18]],"arcs":[],"from":0,"to":3,"op":"new"}}""",
            """{"map_done":true}""")
        assertTrue(r2.joinToString("\n"), r2.size == 2)
    }

    @Test fun askWhenAValueIsMissing() {
        val talk = Script(mapOf("-map" to mutableListOf("""{"ask":"The drawing gives no length for the bushing. How long is it?"}""")))
        val out = AiMap(talk, noHost, null).run(request, "s", "", { "" })
        assertTrue("$out", out is AiAgent.Outcome.Done && (out as AiAgent.Outcome.Done).answer.startsWith("The drawing gives no length"))
    }

    /** Loop 2026-12-04 (bushing-001): after "hole on T1" the planner joined T1 with the holes. A hole changes its part
     *  itself and makes no body: the refusal says so and points to map_done. */
    @Test fun joiningAFeatureToItsOwnBodyIsRefused() {
        val r = mapOnly(request, bu, bore, """{"name":"join","call":{"tool":"combine","op":"union","target":"BU1","with":"B1"}}""")
        assertTrue(r[3], r[3].contains("B1 changed BU1's body") && r[3].contains("map_done"))
    }

    /** Loop 2026-12-04 (flange-001): the map made "Disc Ø60" a 60 x 60 box, the through bore 20 deep, and ended with
     *  delete (the part). Each is refused with the reason. */
    @Test fun mapRefusesBoxDiscShallowThroughHoleAndDeletingThePart() {
        val fl = AiDrawing.request("Model the part in the attached drawing.", "Disc Ø60, thickness 20, from z = 0 to 20.\n" +
            "Hub Ø26, height 34, on top of the disc (z = 20 to 54).\nBore Ø17 through disc and hub.\nOne body.")
        val r = mapOnly(fl,
            """{"name":"disc","call":{"tool":"createBox","w":60,"d":60,"h":20,"x":0,"y":0,"z":0}}""",
            """{"name":"disc","call":{"tool":"createCylinder","d":60,"h":20,"x":0,"y":0,"z":0}}""",
            """{"name":"bore","call":{"tool":"hole","body":"D1","d":17,"axis":"z","x":0,"y":0,"z":0,"depth":20,"cbore":0,"cdepth":0}}""",
            """{"name":"bore","call":{"tool":"hole","body":"D1","d":17,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}}""",
            """{"name":"end","call":{"tool":"delete","body":"D1"}}""")
        assertTrue(r[1], r[1].contains("createCylinder"))
        assertTrue(r[2], r[2].startsWith("Added T1 D1"))
        assertTrue(r[3], r[3].contains("depth 0"))
        assertTrue(r[4], r[4].startsWith("Added T2 B1"))
        assertTrue(r[5], r[5].contains("D1 is the part"))
    }

    /** Loop map-2: joining several ids at once; a chamfer the drawing does not have; the bore as a loose cylinder. */
    @Test fun mapRefusesMultiJoinInventedFeaturesAndLooseBodies() {
        val r = mapOnly(request, bu, bore,
            """{"name":"counterbore","call":{"tool":"hole","body":"BU1","d":21,"axis":"z","x":0,"y":0,"z":0,"depth":17,"cbore":0,"cdepth":0}}""",
            """{"name":"join","call":{"tool":"combine","op":"union","target":"BU1","with":"B1 CB1"}}""",
            """{"name":"edge","call":{"tool":"chamfer","body":"BU1","c":1,"edges":"top","deg":45}}""",
            """{"name":"loose block","call":{"tool":"createBox","w":54,"d":17,"h":54,"x":0,"y":0,"z":0}}""",
            """{"map_done":true}""")
        assertTrue(r[4], r[4].contains("B1 and CB1 changed BU1's body"))
        assertTrue(r[5], r[5].startsWith("Not added: the drawing names no chamfer"))
        assertTrue(r[6], r[6].startsWith("Added T4 "))
        val loose = r[6].removePrefix("Added T4 ").substringBefore(" ")
        assertTrue(r[7], r[7].contains("leaves 2 bodies") && r[7].contains("$loose (loose block)") && r[7].contains("\"target\":\"BU1\",\"with\":\"$loose\""))
    }

    /** Loop map-3 (flange-001): the drawing states no body count; the parts list (one numbered row per body) gives it. */
    @Test fun partsListGivesTheBodyCount() {
        val fl = AiDrawing.request("Model the part in the attached drawing.", "p1 (51,112): Disc Ø60, thickness 20, from z = 0 to 20.\n" +
            "p1 (51,142): Bore Ø17 through disc and hub.\np1 (51,185): Parts list\np1 (51,201): N Part / size\n" +
            "p1 (51,215): 1 Flange Ø60 × 20, bore Ø17\np1 (76,575): 40")
        val r = mapOnly(fl,
            """{"name":"disc","row":1,"call":{"tool":"createCylinder","d":60,"h":20,"x":0,"y":0,"z":0}}""",
            """{"name":"rod","row":2,"call":{"tool":"createCylinder","d":17,"h":20,"x":0,"y":0,"z":0}}""",
            """{"name":"rod","call":{"tool":"createCylinder","d":17,"h":20,"x":0,"y":0,"z":0}}""",
            """{"map_done":true}""")
        assertTrue(r[2], r[2].contains("\"row\":2 is not on the parts list (rows 1..1)"))
        assertTrue(r[4], r[4].contains("leaves 2 bodies") && r[4].contains("drawing has 1"))
    }

    /** Loop map-4/5: different refusals do not end the map, and a feature the drawing does not name is dropped. */
    @Test fun differentRefusalsDoNotEndTheMapAndInventedFeaturesAreDropped() {
        val ch = """{"name":"edge","call":{"tool":"chamfer","body":"BU1","c":1,"edges":"top","deg":45}}"""
        val talk = Script(mapOf("-map" to mutableListOf(bu,
            """{"name":"rod","call":{"tool":"createCylinder","d":11,"h":54,"x":0,"y":0,"z":0}}""", ch, ch,
            """{"map_done":true}""",
            """{"name":"cut","call":{"tool":"combine","op":"subtract","target":"BU1","with":"X1"}}""",
            """{"map_done":true}""",
            """{"name":"counterbore","call":{"tool":"hole","body":"BU1","d":21,"axis":"z","x":0,"y":0,"z":54,"depth":17,"cbore":0,"cdepth":0}}""",
            """{"map_done":true}"""),
            "-T" to MutableList(12) { """{"answer":"stop"}""" }))
        AiMap(talk, noHost, null).run(request, "s", "", { "" })
        val r = talk.sent.filter { it.first.endsWith("-map") }.map { it.second }
        assertTrue(r.subList(3, 5).all { it.startsWith("Not added") || it.contains("\nNot added") })
        assertTrue(r[5], r[5].contains("\"target\":\"BU1\",\"with\":\"X1\""))
        assertTrue(r[6], r[6].startsWith("Added T3 U1"))
        assertTrue(talk.sent.any { it.first.endsWith("-T1") })  // the map was finished; T1's conversation started
    }

    /** Loop map-7 (plate-001): the planner wrote empty groups again and again (copied from the prompt) and got 140 past
     *  the number check with calc "140". A group must get its parts first, a bare-number calc teaches nothing, and an
     *  empty group cannot end the map. */
    @Test fun emptyGroupsAndBareNumberCalcAreRefused() {
        val g1 = """{"name":"set","frame":{"in":"","at":[0,0,0],"axis":[0,0,1],"deg":0}}"""
        val rep = AiDrawing.request("Model the part in the attached drawing.", drawing.replace("One body.", "Two identical sets. One body."))
        val r = mapOnly(rep, g1,
            """{"name":"set 2","frame":{"in":"","at":[0,0,0],"axis":[0,0,1],"deg":0}}""",
            """{"tool":"calc","expr":"140"}""",
            """{"map_done":true}""")
        assertTrue(r[2], r[2].contains("group T1 G1 has no part yet"))
        assertTrue(r[3], r[3].contains("calc of a single number adds nothing"))
        // map_done drops the empty group (loop map-9), then the map is empty
        assertTrue(r[4], r[4].contains("the map has no task yet") || r[4].contains("leaves 0 bodies"))
    }

    @Test fun onlyDrawingRequestsUseTheMap() {
        assertTrue(AiMap.applies(request))
        assertTrue(!AiMap.applies("make a box 20 x 20 x 20"))
    }
}

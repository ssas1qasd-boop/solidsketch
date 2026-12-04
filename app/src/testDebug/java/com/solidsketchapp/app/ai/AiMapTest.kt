package com.solidsketchapp.app.ai

import com.solidsketchapp.app.SsNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Owner 2026-12-04, "Map, then task by task" (AiMap): a scripted model writes the map, then does one task per
 *  conversation; the code checks each call against the map, refuses numbers that are not on the drawing, keeps
 *  plan.json and resumes from it. */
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
        override fun send(id: String, text: String): String { sent += id to text
            return lines.entries.first { id.endsWith(it.key) }.value.removeAt(0) }
    }

    private val map = mutableListOf(
        """{"map":"outer cylinder","main":"body","call":{"tool":"createCylinder","d":26,"h":41,"x":0,"y":0,"z":0}}""",  // 41: not on the drawing
        """{"map":"outer cylinder","main":"body","call":{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}}""",
        """{"map":"bore and counterbore","main":"holes","call":{"tool":"hole","body":"T1","d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":21,"cdepth":17}}""",
        """{"map_done":true}""")

    @Test fun mapThenTaskByTask() {
        assumeTrue("host libsscore_jni.so", AiPartsTest.hostLib())
        val talk = Script(mapOf("-map" to map,
            "-T1" to mutableListOf("""{"tool":"createCylinder","d":26,"h":50,"x":0,"y":0,"z":0}""",  // wrong: the check says so
                """{"tool":"createCylinder","d":26,"h":54,"x":0,"y":0,"z":0}""", """{"answer":"T1 done"}"""),
            "-T2" to mutableListOf("""{"tool":"hole","body":"Cylinder 1","d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":21,"cdepth":17}""", """{"answer":"T2 done"}""")))
        val host = AiLoopTest.Host(emptyList())
        val plan = File.createTempFile("plan", ".json").also { it.delete() }
        try {
            val out = AiMap(talk, host, plan).run(request, "s", "", { "" })
            assertTrue("$out", out is AiAgent.Outcome.Done)
            // the invented 41 was refused in the map; T1's wrong h was refused by the check, with the exact difference
            assertTrue(talk.sent.any { it.first == "s-map" && it.second.contains("41 is not on the drawing") })
            assertTrue(talk.sent.any { it.first == "s-T1" && it.second.contains("h map 54, yours 50") })
            // each task got only its own task and the one-line map, never the drawing text
            assertTrue(talk.sent.filter { it.first.startsWith("s-T") }.none { it.second.contains("Counterbore Ø21, depth 17") })
            assertTrue(talk.sent.first { it.first == "s-T2" }.second.contains("Map: T1 outer cylinder ✓, T2 bore and counterbore ← now"))
            assertTrue(talk.systems["s-map"]!!.startsWith(AiMap.SYSTEM) && AiMap.regexFor(talk.systems["s-map"]) == AiMap.REGEX)
            // the map line grammar accepts the map lines
            assertTrue(Regex(AiMap.REGEX).matches("""{"map":"bore and counterbore","main":"holes","call":{"tool":"hole","body":"T1","d":11,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":21,"cdepth":17}}"""))
            assertEquals(1, host.bodies.size)
            val want = AiLoopTest.Host(emptyList())
            try {
                for (l in File(root, "tests/ai/factory/bushing/001/calls.jsonl").readLines().filter { it.isNotBlank() }) want.exec((AiAgent.validate(l) as AiAgent.Parsed.Tool).call)
                assertEquals(Math.abs(SsNative.volume(want.bodies[0].mesh)), Math.abs(SsNative.volume(host.bodies[0].mesh)), 1.0)
            } finally { want.bodies.forEach { SsNative.free(it.mesh) } }
            // plan.json has both tasks done; a second run resumes and asks the model nothing
            assertTrue(plan.readText().contains("\"done\": true"))
            val again = Script(emptyMap())
            val out2 = AiMap(again, host, plan).run(request, "s", "", { "" })
            assertTrue("$out2", out2 is AiAgent.Outcome.Done && again.sent.isEmpty())
        } finally { host.bodies.forEach { SsNative.free(it.mesh) }; plan.delete() }
    }

    @Test fun askWhenAValueIsMissing() {
        val talk = Script(mapOf("-map" to mutableListOf("""{"ask":"The drawing gives no length for the bushing. How long is it?"}""")))
        val out = AiMap(talk, object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "no bodies" }, null).run(request, "s", "", { "" })
        assertTrue("$out", out is AiAgent.Outcome.Done && (out as AiAgent.Outcome.Done).answer.startsWith("The drawing gives no length"))
    }

    /** Loop 2026-12-04 (bushing-001): after "hole T1" the planner wrote combine union T1 with "T2 T3" three times. A hole
     *  changes T1 itself and makes no body: the refusal says so and points to map_done. */
    @Test fun joiningAFeatureToItsOwnBodyIsRefused() {
        val talk = Script(mapOf("-map" to mutableListOf(map[1], map[2],
            """{"map":"join","main":"body","call":{"tool":"combine","op":"union","target":"T1","with":"T2"}}""",
            """{"ask":"stop"}""")))
        AiMap(talk, object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "no bodies" }, null).run(request, "s", "", { "" })
        val last = talk.sent.last().second
        assertTrue(last, last.contains("T2 changed T1's body") && last.contains("map_done"))
    }

    /** Loop 2026-12-04 (flange-001): the map made "Disc Ø60" a 60 x 60 box, the through bore 20 deep, and ended with
     *  delete T3 (the part). Each is refused with the reason. */
    @Test fun mapRefusesBoxDiscShallowThroughHoleAndDeletingThePart() {
        val fl = AiDrawing.request("Model the part in the attached drawing.", "Disc Ø60, thickness 20, from z = 0 to 20.\n" +
            "Hub Ø26, height 34, on top of the disc (z = 20 to 54).\nBore Ø17 through disc and hub.\nOne body.")
        val talk = Script(mapOf("-map" to mutableListOf(
            """{"map":"disc","main":"body","call":{"tool":"createBox","w":60,"d":60,"h":20,"x":0,"y":0,"z":0}}""",
            """{"map":"disc","main":"body","call":{"tool":"createCylinder","d":60,"h":20,"x":0,"y":0,"z":0}}""",
            """{"map":"bore","main":"holes","call":{"tool":"hole","body":"T1","d":17,"axis":"z","x":0,"y":0,"z":0,"depth":20,"cbore":0,"cdepth":0}}""",
            """{"map":"bore","main":"holes","call":{"tool":"hole","body":"T1","d":17,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}}""",
            """{"map":"end","main":"end","call":{"tool":"delete","body":"T1"}}""",
            """{"ask":"stop"}""")))
        AiMap(talk, object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "no bodies" }, null).run(fl, "s", "", { "" })
        val r = talk.sent.map { it.second }
        assertTrue(r[1], r[1].contains("createCylinder"))
        assertTrue(r[2], r[2].startsWith("Added T1"))
        assertTrue(r[3], r[3].contains("depth 0"))
        assertTrue(r[4], r[4].startsWith("Added T2"))
        assertTrue(r[5], r[5].contains("T1 is the part"))
    }

    /** Loop map-2: bushing joined "T2 T3" (holes on T1); flange added a chamfer the drawing does not have, and ended the
     *  map with the bore as a loose cylinder (2 bodies, the drawing says one). */
    @Test fun mapRefusesMultiJoinInventedFeaturesAndLooseBodies() {
        val talk = Script(mapOf("-map" to mutableListOf(map[1], map[2],
            """{"map":"counterbore","main":"holes","call":{"tool":"hole","body":"T1","d":21,"axis":"z","x":0,"y":0,"z":0,"depth":17,"cbore":0,"cdepth":0}}""",
            """{"map":"join","main":"body","call":{"tool":"combine","op":"union","target":"T1","with":"T2 T3"}}""",
            """{"map":"edge","main":"body","call":{"tool":"chamfer","body":"T1","c":1,"edges":"top","deg":45}}""",
            """{"map":"bore","main":"body","call":{"tool":"createCylinder","d":11,"h":54,"x":0,"y":0,"z":0}}""",
            """{"map_done":true}""",
            """{"ask":"stop"}""")))
        AiMap(talk, object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "no bodies" }, null).run(request, "s", "", { "" })
        val r = talk.sent.map { it.second }
        assertTrue(r[4], r[4].contains("T2 and T3 changed T1's body"))
        assertTrue(r[5], r[5].contains("names no chamfer"))
        assertTrue(r[6], r[6].startsWith("Added T4"))
        assertTrue(r[7], r[7].contains("leaves 2 bodies") && r[7].contains("T4 (bore)"))
    }

    /** Loop map-3 (flange-001): the drawing states no body count, so the loose bore cylinder passed map_done; the parts
     *  list (one numbered row per body) gives the count. */
    @Test fun partsListGivesTheBodyCount() {
        val fl = AiDrawing.request("Model the part in the attached drawing.", "p1 (51,112): Disc Ø60, thickness 20, from z = 0 to 20.\n" +
            "p1 (51,142): Bore Ø17 through disc and hub.\np1 (51,185): Parts list\np1 (51,201): N Part / size\n" +
            "p1 (51,215): 1 Flange Ø60 × 20, bore Ø17\np1 (76,575): 40")
        val talk = Script(mapOf("-map" to mutableListOf(
            """{"map":"disc","main":"body","call":{"tool":"createCylinder","d":60,"h":20,"x":0,"y":0,"z":0}}""",
            """{"map":"bore","main":"body","call":{"tool":"createCylinder","d":17,"h":20,"x":0,"y":0,"z":0}}""",
            """{"map_done":true}""", """{"ask":"stop"}""")))
        AiMap(talk, object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "no bodies" }, null).run(fl, "s", "", { "" })
        val r = talk.sent.map { it.second }
        assertTrue(r[3], r[3].contains("leaves 2 bodies") && r[3].contains("drawing has 1"))
    }

    /** Loop map-4 (flange-001): two different refusals then a refused map_done ended the map; now only the same refused
     *  answer 3 times does, and the loose-body refusal shows the combine to add (main body as target). */
    @Test fun differentRefusalsDoNotEndTheMap() {
        val talk = Script(mapOf("-map" to mutableListOf(map[1],
            """{"map":"bore","main":"body","call":{"tool":"createCylinder","d":11,"h":54,"x":0,"y":0,"z":0}}""",
            """{"map":"edge","main":"body","call":{"tool":"chamfer","body":"T1","c":1,"edges":"top","deg":45}}""",
            """{"map":"edge","main":"body","call":{"tool":"chamfer","body":"T1","c":1,"edges":"top","deg":45}}""",
            """{"map_done":true}""",
            """{"map":"cut","main":"body","call":{"tool":"combine","op":"subtract","target":"T1","with":"T2"}}""",
            """{"map_done":true}"""),
            "-T1" to MutableList(12) { """{"answer":"stop"}""" }))
        val out = AiMap(talk, object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "no bodies" }, null).run(request, "s", "", { "" })
        val r = talk.sent.map { it.second }
        assertTrue(r[5], r[5].contains("\"target\":\"T1\",\"with\":\"T2\""))
        assertTrue(r[6], r[6].startsWith("Added T3"))
        assertTrue("$out", talk.sent.any { it.first.endsWith("-T1") })  // the map was finished; T1's conversation started
    }

    /** Loop map-5 (flange-001): the refused chamfer came back 3 times and ended the map; a feature the drawing does not
     *  name is now dropped ("Not added"), never counted as a repeated error. */
    @Test fun featureNotOnTheDrawingIsDroppedNotRepeated() {
        val ch = """{"map":"edge","main":"body","call":{"tool":"chamfer","body":"T1","c":1,"edges":"top","deg":45}}"""
        val talk = Script(mapOf("-map" to mutableListOf(map[1], ch, ch, ch, ch, """{"map_done":true}"""),
            "-T1" to MutableList(12) { """{"answer":"stop"}""" }))
        AiMap(talk, object : AiAgent.Host { override fun beginChange() {}; override fun exec(call: AiAgent.Call) = "no bodies" }, null).run(request, "s", "", { "" })
        assertTrue(talk.sent.filter { it.first.endsWith("-map") }.drop(2).take(4).all { it.second.startsWith("Not added") })
        assertTrue(talk.sent.any { it.first.endsWith("-T1") })
    }

    @Test fun onlyDrawingRequestsUseTheMap() {
        assertTrue(AiMap.applies(request))
        assertTrue(!AiMap.applies("make a box 20 x 20 x 20"))
    }
}

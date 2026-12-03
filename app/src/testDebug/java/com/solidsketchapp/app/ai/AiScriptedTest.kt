package com.solidsketchapp.app.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner 2026-12-03: the chat check's scripted model (a TEST model, not Gemma) must follow each agent's task, in English and in
 *  Arabic: spheres -> three createSphere in a row; a plate with pins -> a plate box and two cylinders on it; hollow -> shell;
 *  anything else -> it says it cannot (the agent fails: a cross, no tick). */
class AiScriptedTest {
    private val region = AiPlan.Target.Region(100.0, 200.0, 0.0, 150.0)

    /** The agent's whole run with the scripted model, as the app runs it (AiAgents.system -> AiAgent.run). */
    private fun run(task: String, target: AiPlan.Target = region): Pair<AiAgent.Outcome, List<AiAgent.Call>> {
        val a = AiAgents.Agent(1, 1, AiPlan.Task(task, task, listOf("createBox"), target), null, "s")
        val turns = AiScripted.Agent(AiAgents.system(a))
        val calls = ArrayList<AiAgent.Call>()
        val out = AiAgent.run(task, { turns.next() }, object : AiAgent.Host {
            override fun beginChange() {}
            override fun exec(c: AiAgent.Call): String { calls.add(c); return "ok" }
        })
        return out to calls
    }

    @Test fun threeSpheresInARowInArabicAndEnglish() {
        for (t in listOf("تلات كور في صف", "three spheres in a row")) {
            val (out, calls) = run(t)
            assertTrue(t, out is AiAgent.Outcome.Done)
            val s = calls.filterIsInstance<AiAgent.Call.Sphere>()
            assertEquals(t, 3, s.size); assertEquals(t, 3, calls.size)
            assertEquals(t, 1, s.map { it.y }.toSet().size)            // one row
            assertEquals(t, 3, s.map { it.x }.toSet().size)            // apart
            assertTrue(t, s.all { it.z == 15.0 && it.dia == 30.0 })  // on the ground
        }
        assertTrue((run("تلات كور في صف").first as AiAgent.Outcome.Done).answer.any { it in '؀'..'ۿ' })
    }

    @Test fun aPlateWithTwoPinsInArabicAndEnglish() {
        for (t in listOf("لوح قاعدة بمسمارين", "a plate with two pins")) {
            val (out, calls) = run(t)
            assertTrue(t, out is AiAgent.Outcome.Done)
            val plate = calls.filterIsInstance<AiAgent.Call.Box>().single()
            val pins = calls.filterIsInstance<AiAgent.Call.Cylinder>()
            assertEquals(t, 2, pins.size)
            assertTrue(t, pins.all { it.z == plate.z + plate.h })      // standing on the plate
            assertTrue(t, pins.all { kotlin.math.abs(it.x - plate.x) < plate.w / 2 && kotlin.math.abs(it.y - plate.y) < plate.d / 2 })
        }
    }

    @Test fun hollowShellsTheTargetBody() {
        for (t in listOf("فرّغ المكعب لسمك 3 مم", "hollow the cube to 3 mm walls")) {
            val (out, calls) = run(t, AiPlan.Target.Body("Box 24"))
            assertTrue(t, out is AiAgent.Outcome.Done)
            assertEquals(t, listOf<AiAgent.Call>(AiAgent.Call.Shell("Box 24", 3.0)), calls)
        }
    }

    @Test fun aTaskItCannotDoFailsWithoutGeometry() {
        for (t in listOf("ارسم وردة", "draw a rose")) {
            val (out, calls) = run(t)
            assertTrue(t, out is AiAgent.Outcome.Failed)
            assertTrue(t, calls.isEmpty())
        }
        val ar = run("ارسم وردة").first as AiAgent.Outcome.Failed
        assertTrue(ar.error.any { it in '؀'..'ۿ' })
        // the protocol: {"cannot": ...} is a failure for any model (Gemma is told so too)
        assertTrue(AiAgent.validate("""{"cannot":"no tool for that"}""") is AiAgent.Parsed.Cannot)
        assertTrue(AiAgent.SYSTEM_PROMPT.contains("\"cannot\""))
    }

    @Test fun thePlanGivesEachTaskItsTools() {
        val p = JSONObject(AiScripted.plan(AiPlan.prompt("٣ وكلاء: لوح قاعدة بمسمارين؛ تلات كور في صف؛ ارسم وردة", "Extrusion 1: 10 x 10 x 10 mm at x 0, y 0, z 0", 3)))
        val t = p.getJSONArray("tasks")
        assertEquals(3, t.length())
        assertEquals("لوح قاعدة بمسمارين", t.getJSONObject(0).getString("title"))
        assertEquals(listOf("createBox", "createCylinder"), (0 until 2).map { t.getJSONObject(0).getJSONArray("tools").getString(it) })
        assertEquals("createSphere", t.getJSONObject(1).getJSONArray("tools").getString(0))
        val parsed = AiPlan.parse(p.toString(), { false }, 3)
        assertTrue(parsed.toString(), parsed is AiPlan.Result.Plan)
    }

    @Test fun fiftyAgentsEachWithTheSameWorkInAGrid() {
        val req = "٥٠ وكيل: كل وكيل يعمل تلات كور في صف"
        val n = AiCount.read(req).agents
        assertEquals(50, n)
        val p = JSONObject(AiScripted.plan(AiPlan.prompt(req, "", n)))
        val t = p.getJSONArray("tasks")
        assertEquals(50, t.length())
        val regions = (0 until 50).map { t.getJSONObject(it).getJSONObject("target").getJSONArray("region").let { r -> r.getDouble(0) to r.getDouble(1) } }
        assertEquals("every agent has its own region", 50, regions.toSet().size)
        assertTrue(AiPlan.parse(p.toString(), { false }, 50) is AiPlan.Result.Plan)
    }

    /** The guide's requests (docs/guide/ai-many): the number read from the text, every agent its own task in a grid. */
    @Test fun theGuideRequestsGiveOneTaskPerAgent() {
        for ((req, want) in listOf("10 agents, each: a base plate with two pins; three spheres in a row" to 10,
                "٢٠ وكيل، كل وكيل: تلات كور في صف؛ لوح قاعدة بمسمارين" to 20, "50 agents, each: three spheres in a row" to 50)) {
            val n = AiCount.read(req).agents
            assertEquals(req, want, n)
            val t = JSONObject(AiScripted.plan(AiPlan.prompt(req, "", n))).getJSONArray("tasks")
            assertEquals(req, want, t.length())
            val kinds = (0 until t.length()).map { AiScripted.kind(t.getJSONObject(it).getString("task")) }
            if (want < 50) assertEquals(req, setOf(AiScripted.Kind.PLATE, AiScripted.Kind.SPHERES), kinds.toSet())
            else assertEquals("three spheres in a row", t.getJSONObject(49).getString("title"))
        }
    }

    @Test fun fewerPartsThanAgentsSaySo() {
        val req = "10 agents: a plate with two pins; three spheres in a row"
        val p = AiPlan.parse(AiScripted.plan(AiPlan.prompt(req, "", AiCount.read(req).agents)), { false }, 10) as AiPlan.Result.Plan
        assertEquals(2, p.tasks.size)
        assertTrue(p.fewer!!.contains("2"))
    }
}

package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner 2026-12-03, C1-C6: the exact answers Gemma 4 E2B gave on the phone (phone_test_2, ai-agents 330352b), and Qwen's
 *  own tool-call format. Each must be read right, or end with a cross and a short reason, never a false tick. */
class AiPhoneAnswersTest {
    // the agent's answer on the phone (12 s into the recording): a fence, a tool_calls array, arguments as one string
    private val phoneToolCalls = "```json\n{\"tool_calls\":[" +
        "{\"tool\":\"createCylinder\",\"arguments\":\"50 40 -100 0 40\"}," +
        "{\"tool\":\"createCylinder\",\"arguments\":\"50 40 0 0 40\"}," +
        "{\"tool\":\"createCylinder\",\"arguments\":\"50 40 100 0 40\"}," +
        "{\"tool\":\"rotate\",\"arguments\":\"journal 90 y\"}," +
        "{\"tool\":\"createBox\",\"arguments\":\"20 60 100 -70 -30 30\"}]}\n```"

    // the invented results that got a tick with 0 bodies
    private val phoneInvented = (1..200).joinToString("\n") { "Result: Box $it" } +
        "\nThe requested operations have been executed. Three cylinders were created and rotated, four boxes were created, " +
        "and two cylinders were created and rotated. No combination or deletion was performed as per the instructions."

    // the plan with a target of "none" for tasks that only make new bodies (rejected on the phone)
    private val phonePlan = """{"tasks":[""" +
        """{"title":"Create three cylinders","task":"Create three cylinders with diameter 50 and height 40 at positions x=-100, 0, and 100, y=0, z=40. Then rotate each cylinder by 90 degrees around the y-axis.","tools":["createCylinder","rotate"],"target":{"body":"none"}},""" +
        """{"title":"Create four boxes","task":"Create four boxes w 20 d 60 h 100 at x -70, -30, 30 and 70, y 0, z 30","tools":["createBox"],"target":{}},""" +
        """{"title":"Create two pins","task":"Create two cylinders d 40 h 20 at x -50 and 50, y 0, z 90, then rotate each about y by 90","tools":["createCylinder","rotate"]}]}"""

    @Test fun c4_theToolCallsArrayWithStringArgumentsRunsInOrder() {
        val p = AiAgent.validate(phoneToolCalls)
        assertTrue("$p", p is AiAgent.Parsed.Calls)
        val c = (p as AiAgent.Parsed.Calls).calls
        assertEquals(5, c.size)
        assertEquals(AiAgent.Call.Cylinder(50.0, 40.0, -100.0, 0.0, 40.0), c[0])
        assertEquals(AiAgent.Call.Cylinder(50.0, 40.0, 100.0, 0.0, 40.0), c[2])
        assertEquals(AiAgent.Call.Rotate("journal", 'y', 90.0), c[3])  // the host then says there is no body "journal"
        assertEquals(AiAgent.Call.Box(20.0, 60.0, 100.0, -70.0, -30.0, 30.0), c[4])
    }

    @Test fun c4_qwenNativeToolCalls() {
        val q = "<tool_call>\n{\"name\": \"createCylinder\", \"arguments\": {\"d\": 50, \"h\": 40, \"x\": -100, \"y\": 0, \"z\": 40}}\n</tool_call>\n" +
            "<tool_call>\n{\"name\": \"rotate\", \"arguments\": {\"body\": \"last\", \"axis\": \"y\", \"deg\": 90}}\n</tool_call>"
        val p = AiAgent.validate(q) as AiAgent.Parsed.Calls
        assertEquals(listOf(AiAgent.Call.Cylinder(50.0, 40.0, -100.0, 0.0, 40.0), AiAgent.Call.Rotate("last", 'y', 90.0)), p.calls)
        val one = AiAgent.validate("<tool_call>{\"name\":\"listBodies\",\"arguments\":{}}</tool_call>")
        assertEquals(AiAgent.Parsed.Tool(AiAgent.Call.ListBodies), one)
        val str = AiAgent.validate("{\"name\":\"createBox\",\"arguments\":\"{\\\"w\\\":20,\\\"d\\\":60,\\\"h\\\":100}\"}")
        assertEquals(AiAgent.Parsed.Tool(AiAgent.Call.Box(20.0, 60.0, 100.0, 0.0, 0.0, 0.0)), str)
        val lines = AiAgent.validate("{\"tool\":\"createSphere\",\"d\":30}\n{\"tool\":\"createSphere\",\"d\":20}") as AiAgent.Parsed.Calls
        assertEquals(2, lines.calls.size)
    }

    @Test fun c5_inventedResultsAreStrippedAndGiveNoTick() {
        assertFalse(AiFormats.normalize(phoneInvented).contains("Result:"))
        val model = AiAgentsTest.FakeModel({ _, _, _ -> phoneInvented })
        val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} })
        val a = ag.agents(listOf(AiPlan.Task("Crank", "three cylinders d 50 h 40", listOf("createCylinder"), AiPlan.Target.Region(0.0, 0.0, 0.0, 300.0))), "t") { null }
        assertTrue(ag.runAll(a, { AiAgentsTest.FakeHost(1, AiAgentsTest.Spans(), 1) }, 20))
        assertEquals(AiAgents.State.FAILED, a[0].state)
        assertTrue(a[0].line(), a[0].line().contains("nothing was made"))
    }

    @Test fun c5_aQuestionAnsweredFromTheBodiesGetsATick() {
        val model = AiAgentsTest.FakeModel({ _, turn, _ -> if (turn == 1) "{\"tool\":\"listBodies\"}" else "{\"answer\":\"Box 1 is at x 0\"}" })
        val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} })
        val a = ag.agents(listOf(AiPlan.Task("where?", "where?", listOf("listBodies"), AiPlan.Target.Region(0.0, 0.0, 0.0, 300.0))), "t") { null }
        assertTrue(ag.runAll(a, { AiAgentsTest.FakeHost(1, AiAgentsTest.Spans(), 1) }, 20))
        assertEquals(AiAgents.State.DONE, a[0].state)
    }

    @Test fun c1_targetNoneEmptyOrMissingGetsAFreeRegionEach() {
        val r = AiPlan.parse(phonePlan, { false }, 3, listOf(doubleArrayOf(-200.0, -50.0, 0.0, 200.0, 50.0, 110.0)))
        assertTrue("$r", r is AiPlan.Result.Plan)
        val regions = (r as AiPlan.Result.Plan).tasks.map { it.target as AiPlan.Target.Region }
        assertEquals(3, regions.size)
        assertTrue(regions.all { !it.x.isNaN() && it.x - it.size / 2 > 200 })  // beside the existing body
        for (i in regions.indices) for (j in 0 until i)
            assertFalse(AiAgents.overlap(AiAgents.regionBox(regions[i]), AiAgents.regionBox(regions[j])))
        for (w in listOf("new", "None", "", "null"))
            assertTrue(w, AiPlan.parse("""{"tasks":[{"title":"a","task":"a box","tools":["createBox"],"target":{"body":"$w"}}]}""", { false }, 1) is AiPlan.Result.Plan)
    }

    @Test fun c2_aRejectedPlanGivesOneShortLine() {
        val raw = "the plan's JSON could not be read (Unterminated object at character 740 of {\"tasks\":[{\"title\":\"Create three cylinders\",\"task\":\"Create three cylinders with diameter 50 and height 40\"...)"
        val s = AiFormats.short(raw)
        assertFalse(s, s.contains("{") || s.contains("\"tasks\""))
        assertTrue(s, s.length <= 90 && s.startsWith("the plan's JSON could not be read"))
    }

    @Test fun c3_noJavaExceptionInTheChat() {
        val h = AiFormats.human(java.util.concurrent.CancellationException("Task cancelled"))
        assertFalse(h, h.contains("java") || h.contains("Exception"))
        assertEquals("stopped before it finished", h)
        assertEquals("اتوقف قبل ما يخلص", AiFormats.human(RuntimeException(java.util.concurrent.CancellationException("Task cancelled")), true))
        assertEquals("the model did not answer in time", AiFormats.human(IllegalStateException("No answer from the model in 180 s")))
        assertFalse(AiFormats.human(IllegalStateException("java.lang.IllegalStateException: bad")).contains("java.lang"))
    }

    @Test fun c6_tenMetreBoxIsRefusedAndWhereIsAQuestion() {
        val p = AiAgent.validate("{\"tool\":\"createBox\",\"w\":10000,\"d\":10000,\"h\":10000}")
        assertTrue("$p", p is AiAgent.Parsed.Invalid)
        assertTrue(AiAgent.validate("{\"tool\":\"createBox\",\"w\":2000,\"d\":0.1,\"h\":5}") is AiAgent.Parsed.Tool)
        for (q in listOf("where?", "فين؟", "where is Box 1", "what is there", "how many bodies")) assertTrue(q, AiFormats.isQuestion(q))
        for (q in listOf("make a box", "3 agents: journals")) assertFalse(q, AiFormats.isQuestion(q))
        assertEquals(AiCommands.Result.Direct(listOf("{\"tool\":\"listBodies\"}"), listOf(AiAgent.Call.ListBodies)), AiCommands.parse("where?"))
    }

    @Test fun b_theModelLineSaysQwenAndWhere() {
        assertEquals("Qwen3-VL-4B · llama.cpp on HTP0", AiModelLine.qwen("NPU HTP0 (Hexagon V79)", true))
        assertEquals("Qwen3-VL-4B · llama.cpp on CPU", AiModelLine.qwen("CPU", true))
        assertEquals("Qwen3-VL-4B · llama.cpp on CPU · text only (no vision part)", AiModelLine.qwen("CPU", false))
    }

    @Test fun c5_aFailedRotateFollowedByDoneIsACross() {
        // emulator run 47144511432: the phone's tool_calls made 3 cylinders, "rotate journal" failed, then "done" got a tick
        val model = AiAgentsTest.FakeModel({ _, turn, _ -> if (turn == 1) phoneToolCalls else "{\"answer\":\"done\"}" })
        val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} })
        val a = ag.agents(listOf(AiPlan.Task("Journals", "three cylinders d 50 h 40, rotate each", listOf("createCylinder", "rotate"), AiPlan.Target.Region(0.0, 0.0, 0.0, 300.0))), "t") { null }
        val host = object : AiAgent.Host {
            override fun beginChange() {}
            override fun exec(call: AiAgent.Call): String =
                if (call is AiAgent.Call.Rotate) throw IllegalArgumentException("no body \"journal\"") else "created \"Cylinder 1\""
        }
        assertTrue(ag.runAll(a, { host }, 20))
        assertEquals(a[0].line(), AiAgents.State.FAILED, a[0].state)
        assertTrue(a[0].line(), a[0].line().contains("a step failed: rotate"))
    }

    @Test fun c6_theTenMetreBoxCrossSaysTheSizeLimit() {
        // emulator run 47153018502: the cross said "the model only wrote text" instead of the size limit
        val model = AiAgentsTest.FakeModel({ _, turn, _ -> if (turn == 1) "{\"tool\":\"createBox\",\"w\":10000,\"d\":10000,\"h\":10000}" else "{\"answer\":\"done\"}" })
        val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} })
        val a = ag.agents(listOf(AiPlan.Task("Big", "make one big box", listOf("createBox"), AiPlan.Target.Region(0.0, 0.0, 0.0, 300.0))), "t") { null }
        assertTrue(ag.runAll(a, { AiAgentsTest.FakeHost(1, AiAgentsTest.Spans(), 1) }, 20))
        assertEquals(AiAgents.State.FAILED, a[0].state)
        assertTrue(a[0].line(), a[0].line().contains("2000"))
    }
}

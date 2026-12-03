package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** AI agents (owner 2026-12-02): the plan parser, separate contexts, the scheduler with a fake model (2, 3, 4 agents),
 *  parallel geometry on different bodies, overlapping targets in order, cancel, and a bad plan. */
class AiAgentsTest {
    /** A fake model: each session answers from its own script; it records every message each session got. */
    class FakeModel(private val script: (String, Int, String) -> String, private val thinkMs: Long = 40) : AiAgents.Model {
        val seen = Collections.synchronizedMap(LinkedHashMap<String, MutableList<String>>())
        val systems = Collections.synchronizedMap(LinkedHashMap<String, String>())
        val opened = Collections.synchronizedList(ArrayList<String>())
        val closed = Collections.synchronizedList(ArrayList<String>())
        @Volatile var busy = 0; @Volatile var maxBusy = 0
        val cancels = Collections.synchronizedList(ArrayList<String>())
        override fun open(id: String, system: String) { opened.add(id); systems[id] = system; seen[id] = Collections.synchronizedList(ArrayList()) }
        override fun send(id: String, text: String): String {
            synchronized(this) { busy++; maxBusy = maxOf(maxBusy, busy) }
            try {
                val turns = seen[id] ?: error("session $id not open")
                turns.add(text)
                Thread.sleep(thinkMs)
                return script(id, turns.size, text)
            } finally { synchronized(this) { busy-- } }
        }
        override fun close(id: String) { closed.add(id) }
        override fun cancel(id: String) { cancels.add(id) }
    }

    /** A fake CAD host per agent: each tool call takes [geomMs] on the agent's thread; it records the time span. */
    class Spans { val list = Collections.synchronizedList(ArrayList<Triple<Int, Long, Long>>()) }
    class FakeHost(private val n: Int, private val spans: Spans, private val geomMs: Long, private val block: (() -> Unit)? = null) : AiAgent.Host {
        var begun = 0
        override fun beginChange() { begun++ }
        override fun exec(call: AiAgent.Call): String {
            block?.invoke()
            val t0 = System.nanoTime(); Thread.sleep(geomMs); spans.list.add(Triple(n, t0, System.nanoTime()))
            return "created \"Box ${n}0\""
        }
    }

    /** Agent n: two boxes in its region, then the answer. */
    private fun twoBoxes(id: String, turn: Int, @Suppress("UNUSED_PARAMETER") text: String): String {
        val n = id.substringAfterLast('-').toInt()
        return when (turn) {
            1 -> """{"tool":"createBox","w":10,"d":10,"h":10,"x":${n * 100},"y":0}"""
            2 -> """{"tool":"createBox","w":5,"d":5,"h":5,"x":${n * 100},"y":20}"""
            else -> """{"answer":"agent $n made two boxes"}"""
        }
    }

    private fun tasks(k: Int) = (1..k).map { AiPlan.Task("Boxes $it", "Make two boxes for part $it", listOf("createBox"), AiPlan.Target.Region(it * 100.0, 0.0, 0.0, 60.0)) }

    private fun runK(k: Int): Triple<List<AiAgents.Agent>, FakeModel, Spans> {
        val model = FakeModel(::twoBoxes)
        val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} })
        val spans = Spans()
        val list = ag.agents(tasks(k), "r$k") { AiAgents.regionBox(it as AiPlan.Target.Region) }
        assertTrue(ag.runAll(list, { FakeHost(it.n, spans, 300) }))
        return Triple(list, model, spans)
    }

    private fun overlapping(s: Spans, a: Int, b: Int) = s.list.filter { it.first == a }.any { x -> s.list.filter { it.first == b }.any { y -> x.second < y.third && y.second < x.third } }

    @Test fun twoThreeFourAgentsRunWithTheirOwnSessionsAndGeometryInParallel() {
        for (k in 2..4) {
            val t0 = System.nanoTime()
            val (list, model, spans) = runK(k)
            val ms = (System.nanoTime() - t0) / 1_000_000
            for (a in list) {
                assertEquals("$k agents: $a", AiAgents.State.DONE, a.state)
                assertEquals(2, (a.outcome as AiAgent.Outcome.Done).steps.size)
            }
            assertEquals("all $k agents think in the same decode steps", k, model.maxBusy)
            assertEquals(k, model.opened.size); assertEquals(k, model.closed.size)
            // different bodies: the agents' geometry runs at the same time (each 2 x 300 ms)
            assertTrue("$k agents: geometry of 1 and 2 overlaps in time", overlapping(spans, 1, 2))
            val serial = k * (2 * 300 + 3 * 40)
            assertTrue("$k agents took $ms ms, one after the other would be $serial ms", ms < serial * 0.75)
        }
    }

    @Test fun eachAgentSeesOnlyItsOwnTaskAndResults() {
        val (list, model, _) = runK(3)
        for (a in list) {
            val mine = model.seen[a.session]!!
            assertTrue(model.systems[a.session]!!.contains(a.task.task))
            for (b in list) if (b !== a) {
                assertFalse("${a.session} saw ${b.task.task}", model.systems[a.session]!!.contains(b.task.task))
                assertFalse(mine.any { it.contains(b.task.task) || it.contains("Box ${b.n}0") })
            }
            assertEquals(a.task.task, mine.first())
            assertTrue(mine.drop(1).all { it.contains("Box ${a.n}0") })
        }
    }

    @Test fun geometryRunsOnAPoolOfFixedSize() {
        val model = FakeModel(::twoBoxes, thinkMs = 5)
        val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} }, geomThreads = 2)
        val spans = Spans()
        val list = ag.agents(tasks(6), "pool") { AiAgents.regionBox(it as AiPlan.Target.Region) }
        assertTrue(ag.runAll(list, { FakeHost(it.n, spans, 150) }))
        assertTrue(list.all { it.state == AiAgents.State.DONE })
        val ev = spans.list.flatMap { listOf(it.second to 1, it.third to -1) }.sortedWith(compareBy({ it.first }, { it.second }))
        var cur = 0; var most = 0
        for (e in ev) { cur += e.second; most = maxOf(most, cur) }
        assertEquals("at most the pool's 2 threads build geometry at once", 2, most)
    }

    @Test fun fiftyAgentsAllFinish() {
        val model = FakeModel(::twoBoxes, thinkMs = 20)
        val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} }, geomThreads = 4)
        val spans = Spans()
        val list = ag.agents(tasks(50), "fifty") { AiAgents.regionBox(it as AiPlan.Target.Region) }
        assertTrue(ag.runAll(list, { FakeHost(it.n, spans, 10) }, 60))
        assertEquals(50, list.count { it.state == AiAgents.State.DONE })
        assertTrue("many agents think at once (${model.maxBusy})", model.maxBusy >= 25)
    }

    @Test fun overlappingTargetsRunOneAfterTheOther() {
        val model = FakeModel(::twoBoxes)
        val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} })
        val spans = Spans()
        val t = listOf(
            AiPlan.Task("Round Box 1", "Shell Box 1", listOf("shell"), AiPlan.Target.Body("Box 1")),
            AiPlan.Task("Box 1 again", "Move Box 1", listOf("move"), AiPlan.Target.Body("box 1")),
            AiPlan.Task("Elsewhere", "Boxes far away", listOf("createBox"), AiPlan.Target.Region(500.0, 0.0, 0.0, 50.0)))
        val boxes = mapOf("box 1" to doubleArrayOf(0.0, 0.0, 0.0, 10.0, 10.0, 10.0))
        val list = ag.agents(t, "ov") { tg -> if (tg is AiPlan.Target.Body) boxes[tg.name.lowercase()] else AiAgents.regionBox(tg as AiPlan.Target.Region) }
        assertEquals(listOf(list[0]), list[1].after); assertTrue(list[2].after.isEmpty())
        assertTrue(ag.runAll(list, { FakeHost(it.n, spans, 200) }))
        val end1 = spans.list.filter { it.first == 1 }.maxOf { it.third }
        val start2 = spans.list.filter { it.first == 2 }.minOf { it.second }
        assertTrue("agent 2 (same body) starts after agent 1 ends", start2 >= end1)
        assertTrue("agent 3 (elsewhere) ran with agent 1", overlapping(spans, 1, 3))
        assertTrue(list.all { it.state == AiAgents.State.DONE })
    }

    @Test fun anAgentCanBeCancelledAndTheOthersFinish() {
        val model = FakeModel(::twoBoxes)
        val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} })
        val spans = Spans()
        val list = ag.agents(tasks(3), "cx") { AiAgents.regionBox(it as AiPlan.Target.Region) }
        val ts = ag.start(list, { a -> FakeHost(a.n, spans, if (a.n == 2) 600 else 100) })
        Thread.sleep(250); list[1].cancel()
        ts.forEach { it.join(10000) }
        assertEquals(AiAgents.State.CANCELLED, list[1].state)
        assertTrue(list[1].line().contains("cancelled"))
        assertEquals(AiAgents.State.DONE, list[0].state); assertEquals(AiAgents.State.DONE, list[2].state)
        assertTrue("agent 2 made at most its first box", spans.list.count { it.first == 2 } <= 1)
        assertTrue(model.closed.contains(list[1].session))
    }

    @Test fun aCancelledAgentWaitingForAnOverlapNeverStarts() {
        val model = FakeModel(::twoBoxes)
        val ag = AiAgents(model, object : AiAgents.Listener { override fun changed(a: AiAgents.Agent) {} })
        val spans = Spans()
        val t = listOf(AiPlan.Task("A", "first on Box 1", listOf("move"), AiPlan.Target.Body("Box 1")),
            AiPlan.Task("B", "second on Box 1", listOf("move"), AiPlan.Target.Body("Box 1")))
        val list = ag.agents(t, "cw") { null }
        val ts = ag.start(list, { a -> FakeHost(a.n, spans, 300) })
        Thread.sleep(100); list[1].cancel()
        ts.forEach { it.join(10000) }
        assertEquals(AiAgents.State.CANCELLED, list[1].state)
        assertFalse(model.opened.contains(list[1].session))
    }

    // ---- the plan ----
    private val bodies = setOf("box 1", "cylinder 2")
    private fun exists(n: String) = n.lowercase() in bodies

    @Test fun aGoodPlanParses() {
        val p = AiPlan.parse("""Here: {"tasks":[{"title":"Hollow the box","task":"Shell Box 1 to 2 mm","tools":["shell"],"target":{"body":"Box 1"}},""" +
            """{"title":"Three pins","task":"Three cylinders d 4 h 10","tools":["createCylinder"],"target":{"region":[100,0,0,40]}}]}""", ::exists, 2)
        p as AiPlan.Result.Plan
        assertEquals(2, p.tasks.size)
        assertEquals(AiPlan.Target.Body("Box 1"), p.tasks[0].target)
        assertEquals(AiPlan.Target.Region(100.0, 0.0, 0.0, 40.0), p.tasks[1].target)
    }

    @Test fun badPlansSayWhy() {
        fun why(s: String, wanted: Int = AiPlan.MAX_AGENTS) = (AiPlan.parse(s, ::exists, wanted) as AiPlan.Result.Invalid).why
        assertTrue(why("I will do it").contains("not JSON"))
        assertTrue(why("""{"tasks":[]}""").contains("no tasks"))
        val many = (1..51).joinToString(",") { """{"title":"t$it","tools":["createBox"],"target":{"region":[${it * 50},0,0,20]}}""" }
        assertTrue(why("""{"tasks":[$many]}""").contains("at most 50"))
        val four = (1..4).joinToString(",") { """{"title":"t$it","tools":["createBox"],"target":{"region":[${it * 50},0,0,20]}}""" }
        assertTrue(why("""{"tasks":[$four]}""", 3).contains("more than the 3 agents"))
        assertTrue(why("""{"tasks":[{"title":"x","tools":["fly"],"target":{"body":"Box 1"}}]}""").contains("unknown tool"))
        assertTrue(why("""{"tasks":[{"title":"x","tools":["shell"],"target":{"body":"Box 9"}}]}""").contains("no body"))
        // owner 2026-12-03 C1: no target = a task that makes new bodies, in a free region of its own
        assertTrue(AiPlan.parse("""{"tasks":[{"title":"x","tools":["shell"]}]}""", ::exists) is AiPlan.Result.Plan)
        assertTrue(why("""{"tasks":[{"title":"x","tools":["shell"],"target":{"region":[1,2,3]}}]}""").contains("x, y, z, size"))
    }

    @Test fun thePlannerMakesExactlyTheAskedNumberOrSaysWhyFewer() {
        assertTrue(AiPlan.prompt("7 agents: spheres", "", 7).contains("exactly 7 tasks"))
        val two = """{"tasks":[{"title":"a","tools":["createBox"],"target":{"region":[0,0,0,20]}},{"title":"b","tools":["createBox"],"target":{"region":[100,0,0,20]}}]"""
        val p = AiPlan.parse("""$two,"fewer":"the request has only two parts"}""", ::exists, 3) as AiPlan.Result.Plan
        assertEquals(2, p.tasks.size); assertEquals("the request has only two parts", p.fewer)
        val q = AiPlan.parse("$two}", ::exists, 3) as AiPlan.Result.Plan
        assertEquals("", q.fewer)
        val r = AiPlan.parse("$two}", ::exists, 2) as AiPlan.Result.Plan
        assertEquals(null, r.fewer)
    }

    @Test fun thePlanCanCarryEachAgentsCalls() {
        val p = AiPlan.parse("""{"tasks":[{"title":"row","tools":["createSphere"],"target":{"region":[0,0,0,160]},"calls":[""" +
            """{"tool":"createSphere","d":30,"x":-50},{"tool":"createSphere","d":30},{"tool":"createSphere","d":30,"x":50}]},""" +
            """{"title":"bad","tools":["createBox"],"target":{"region":[300,0,0,100]},"calls":[{"tool":"createBox","w":1}]}]}""", ::exists, 2) as AiPlan.Result.Plan
        assertEquals(3, p.tasks[0].calls.size)
        assertEquals(AiAgent.Call.Sphere(30.0, -50.0, 0.0, 0.0), p.tasks[0].calls[0])
        assertTrue("an invalid call: the agent asks the model instead", p.tasks[1].calls.isEmpty())
    }

    // ---- Arabic (owner 2026-12-03): the reference video's request was Arabic ----
    @Test fun anArabicRequestIsPlannedAndAnsweredInArabic() {
        val req = "عندي ٣ مهمات، عاوز كل مهمة ينفذها وكيل لوحده: الوكيل الأول قاعدة بمسمارين، والتاني فرّغ المكعب، والتالت تلات كور"
        assertEquals(3, AiCount.read(req).agents)
        assertEquals(3, AiCount.read("3 وكلاء: قاعدة؛ مكعب؛ كور").agents)
        assertEquals("Arabic", AiPlan.language(req)); assertEquals("English", AiPlan.language("3 agents: a box"))
        assertTrue(AiPlan.prompt(req, "", 3).contains("write each title and task in Arabic"))
        // an Arabic plan parses (titles in Arabic, keys and tools in English)
        val p = AiPlan.parse("""{"tasks":[{"title":"قاعدة بمسمارين","task":"اعمل قاعدة 100 × 80 × 8","tools":["createBox","createCylinder"],"target":{"region":[0,0,0,140]}},""" +
            """{"title":"فرّغ المكعب","task":"فرّغ Box 1 لسمك 3 مم","tools":["shell"],"target":{"body":"Box 1"}},""" +
            """{"title":"تلات كور","task":"تلات كور قطرها 30","tools":["createSphere"],"target":{"region":[-170,0,0,150]}}]}""", ::exists, 3)
        p as AiPlan.Result.Plan
        assertEquals("فرّغ المكعب", p.tasks[1].title)
        val a = AiAgents.Agent(2, 3, p.tasks[1], null, "s")
        assertTrue(AiAgents.system(a).contains("in Arabic"))
    }

    // ---- owner 2026-12-03, emulator run 47019381124: an attached file's note became part of the last task, and an
    // Arabic title broke the order of "Agent N · <title>: <answer>" in the summary ----
    @Test fun aFileNoteGoesToTheBodiesNotIntoTheLastTask() {
        val req = "2 agents: a plate with two pins; three spheres in a row"
        val note = "the file \"ai-wedge.stl\" was loaded into the model as \"ai-wedge 24\""
        val pr = AiPlan.prompt(req, "Extrusion 1: 1 x 1 x 1 mm", 2, listOf(note))
        assertTrue(pr.trimEnd().endsWith("Request: $req"))
        assertTrue(pr.contains("Bodies now: Extrusion 1: 1 x 1 x 1 mm\nJust now: $note"))
        assertEquals(listOf("a plate with two pins", "three spheres in a row"), AiPlan.listedTasks(req))
    }

    @Test fun anArabicTitleStaysInPlaceInTheSummaryLine() {
        val t = AiPlan.Task("لوح قاعدة بمسمارين", "لوح", listOf("createBox"), AiPlan.Target.Region(0.0, 0.0, 0.0, 10.0))
        val a = AiAgents.Agent(1, 2, t, null, "s")
        assertEquals("Agent 1 · \u2068لوح قاعدة بمسمارين\u2069", a.label)
    }

    // ---- "+" > Files: STL ----
    @Test fun stlFilesBecomeOnePointPerCorner() {
        val ascii = """solid cube
facet normal 0 0 1
 outer loop
  vertex 0 0 0
  vertex 1 0 0
  vertex 0 1 0
 endloop
endfacet
facet normal 0 0 1
 outer loop
  vertex 1 0 0
  vertex 1 1 0
  vertex 0 1 0
 endloop
endfacet
endsolid cube"""
        val (vp, tv) = AiFiles.stl(ascii.toByteArray())
        assertEquals(4, vp.size / 3); assertEquals(6, tv.size)
        val bb = java.nio.ByteBuffer.allocate(84 + 50).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bb.position(80); bb.putInt(1); bb.position(84 + 12)
        for (v in floatArrayOf(0f, 0f, 0f, 2f, 0f, 0f, 0f, 3f, 0f)) bb.putFloat(v)
        val (vp2, tv2) = AiFiles.stl(bb.array())
        assertEquals(listOf(0, 1, 2), tv2.toList()); assertEquals(2.0, vp2[3], 1e-9); assertEquals(3.0, vp2[7], 1e-9)
    }
}

package com.solidsketchapp.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The team run (docs/ai/IN-APP-AGENTS.md): one undo group per step, the reviewer's checks, the 3-try rule, pause, cancel,
 *  change, the planner and the status timer. Fake model, fake CAD host (bodies with a box and a volume). */
class AiTeamTest {
    /** A CAD host in memory: each body a box; undo groups recorded as labels. */
    class FakeHost : AiTeam.Host {
        val bodies = ArrayList<AiTeam.Body>()
        private var kept: List<AiTeam.Body>? = null
        val undo = ArrayList<String>(); val rollbacks = ArrayList<Int>()
        var n = 0
        /** Test hook: makes the next creates wrong (the reviewer must catch it). */
        var squash = 1.0
        @Volatile var slow = 0L
        override fun snapshot() = synchronized(this) { bodies.toList() }
        override fun begin(step: Int, title: String) { synchronized(this) { kept = bodies.toList() } }
        override fun commit(step: Int, title: String) { synchronized(this) { undo.add("AI team $step: $title"); kept = null } }
        override fun rollback(step: Int) { synchronized(this) { kept?.let { bodies.clear(); bodies.addAll(it) }; kept = null; rollbacks.add(step) } }
        private fun add(kind: String, x0: Double, y0: Double, z0: Double, w: Double, d: Double, h: Double, vol: Double): String {
            val b = AiTeam.Body("$kind ${++n}", doubleArrayOf(x0, y0, z0, x0 + w, y0 + d, z0 + h), vol * squash, true)
            synchronized(this) { bodies.add(b) }
            return "created \"${b.name}\""
        }
        private fun find(name: String) = synchronized(this) { if (name == "last") bodies.last() else bodies.first { it.name == name } }
        override fun exec(call: AiAgent.Call): String {
            if (slow > 0) Thread.sleep(slow)
            return when (call) {
                is com.solidsketchapp.app.ai.AiAgent.Call.Smooth, is com.solidsketchapp.app.ai.AiAgent.Call.FieldLine, is com.solidsketchapp.app.ai.AiAgent.Call.Groove, is com.solidsketchapp.app.ai.AiAgent.Call.RingGroove, is com.solidsketchapp.app.ai.AiAgent.Call.Opening, is com.solidsketchapp.app.ai.AiAgent.Call.Mountain, is com.solidsketchapp.app.ai.AiAgent.Call.Material, is com.solidsketchapp.app.ai.AiAgent.Call.StudioView, is com.solidsketchapp.app.ai.AiAgent.Call.Lens -> error("scene tool: not in this test host")
                is AiAgent.Call.Box -> add("Box", call.x - call.w / 2, call.y - call.d / 2, call.z, call.w, call.d, call.h, call.w * call.d * call.h)
                is AiAgent.Call.SketchExtrude -> {
                    val s = call.segs; val xs = s.filterIndexed { i, _ -> i % 2 == 0 }; val ys = s.filterIndexed { i, _ -> i % 2 == 1 }
                    val w = xs.max() - xs.min(); val d = ys.max() - ys.min(); val h = call.to - call.from
                    add("Extrude", xs.min(), ys.min(), call.from, w, d, h, w * d * h)
                }
                is AiAgent.Call.Cylinder -> add("Cylinder", call.x - call.dia / 2, call.y - call.dia / 2, call.z, call.dia, call.dia, call.h, Math.PI * call.dia * call.dia / 4 * call.h)
                is AiAgent.Call.Move -> { val b = find(call.body); synchronized(this) { bodies[bodies.indexOf(b)] = b.copy(box = DoubleArray(6) { b.box[it] + doubleArrayOf(call.dx, call.dy, call.dz)[it % 3] }) }; "moved" }
                AiAgent.Call.ListBodies -> bodies.joinToString { it.name }
                else -> error("not in the fake host: $call")
            }
        }
        override fun copy(op: AiTeamPlan.Op.Copy): String {
            val b = find(op.body)
            val step = (b.box[3] - b.box[0]) + op.gap
            val made = (1..op.n).map { k -> AiTeam.Body("Copy ${++n}", DoubleArray(6) { if (it % 3 == 0) b.box[it] + k * step else b.box[it] }, b.volume, true) }
            synchronized(this) { bodies.addAll(made) }
            return "copied \"${b.name}\" ${op.n} times"
        }
    }

    /** A scripted model: answers per session prefix from a queue. */
    class FakeModel(val answer: (id: String, text: String) -> String) : AiAgents.Model {
        val sent = java.util.Collections.synchronizedList(ArrayList<Pair<String, String>>())
        val systems = java.util.concurrent.ConcurrentHashMap<String, String>()
        override fun open(id: String, system: String) { systems[id] = system }
        override fun close(id: String) {}
        override fun send(id: String, text: String): String { sent.add(id to text); return answer(id, text) }
    }

    private class Rec : AiTeam.Listener {
        val said = java.util.Collections.synchronizedList(ArrayList<String>())
        val statuses = java.util.Collections.synchronizedList(ArrayList<String>())
        override fun say(text: String) { said.add(text) }
        override fun status(text: String) { statuses.add(text) }
    }

    private fun team(host: FakeHost, model: AiAgents.Model? = null, rec: Rec = Rec(), clock: () -> Long = { 0L }) =
        AiTeam(model, host, rec, clock = clock)

    @Test fun extrudeThenCopyTwiceIsTwoCheckedUndoSteps() {
        val h = FakeHost(); val rec = Rec(); val m = FakeModel { _, _ -> error("the model is not needed") }
        val t = team(h, m, rec)
        t.start("extrude a 40x20 rectangle 10 mm, then copy it twice", ar = false)
        assertTrue(t.await(5000))
        assertEquals(AiTeam.RunState.DONE, t.state)
        assertEquals(3, h.bodies.size)
        assertEquals(listOf("AI team 1: Extrude 40 x 20 rectangle 10 mm", "AI team 2: Copy last 2 times"), h.undo)
        assertTrue(t.steps.all { it.state == AiTeam.StepState.DONE && it.tries == 1 })
        assertTrue(m.sent.isEmpty())
        assertTrue(rec.statuses.last().contains("2 of 2"))
    }

    @Test fun reviewerRefusesWrongGeometryThreeTimesThenTheUserDecides() {
        val h = FakeHost().apply { squash = 0.5 }; val rec = Rec()
        val t = team(h, null, rec)
        t.start("box 10 x 10 x 10; box 20 x 20 x 20", ar = false)
        val end = System.currentTimeMillis() + 5000
        while (t.state != AiTeam.RunState.WAITING_USER && System.currentTimeMillis() < end) Thread.sleep(5)
        assertEquals(AiTeam.RunState.WAITING_USER, t.state)
        assertEquals(AiTeam.StepState.FAILED, t.steps[0].state)
        assertEquals(3, t.steps[0].tries)
        assertEquals(listOf(1, 1, 1), h.rollbacks)
        assertTrue(h.bodies.isEmpty()); assertTrue(h.undo.isEmpty())
        assertTrue(t.steps[0].check, t.steps[0].check.contains("volume"))
        assertTrue(rec.statuses.last().contains("Waiting on you:") && !rec.statuses.last().contains("Waiting on you: nothing"))
        h.squash = 1.0
        t.control(AiTeamPlan.Control.Skip)
        assertTrue(t.await(5000))
        assertEquals(AiTeam.StepState.SKIPPED, t.steps[0].state)
        assertEquals(AiTeam.StepState.DONE, t.steps[1].state)
        assertEquals(listOf("AI team 2: box 20 x 20 x 20"), h.undo)
    }

    @Test fun workerModelStepFixedOnTheSecondTryWithTheReviewersReason() {
        val h = FakeHost()
        var tryNo = 0
        val m = FakeModel { id, text ->
            when {
                id.contains("-worker-") && text.startsWith("Result:") -> """{"answer":"done"}"""
                // try 1 only ever answers (also after the two "nothing is built yet" nudges): the reviewer refuses it
                id.contains("-worker-1-1") -> { tryNo++; """{"answer":"done"}""" }
                id.contains("-worker-") -> """{"tool":"createBox","w":30,"d":30,"h":5}"""
                id.contains("-review-") -> """{"ok":true}"""
                else -> error(id)
            }
        }
        val t = team(h, m)
        t.start(listOf(AiTeamPlan.Step("Base plate", "make a base plate 30 x 30 x 5", emptyList(), null)), ar = false)
        assertTrue(t.await(5000))
        assertEquals(AiTeam.RunState.DONE, t.state)
        assertEquals(2, t.steps[0].tries)
        val second = m.sent.filter { it.first.contains("-worker-1-2") }.first().second
        assertTrue(second, second.contains("refused") && second.contains("nothing"))
        assertEquals(1, h.bodies.size); assertEquals(listOf("AI team 1: Base plate"), h.undo)
    }

    /** Run 47704880997: the stage 2 model, which makes flanges in the normal chat, answered {"answer":"createCylinder 80 10
     *  0 0 0"} three times as the team's worker. The worker's turn must be the chat agent's own (same system prompt, skills
     *  block, "Bodies ...\nTask: ..." first message), and a tool call written as answer text is run. */
    @Test fun theWorkerTurnIsTheChatAgentsTurn() {
        val h = FakeHost()
        val m = FakeModel { id, text -> if (id.contains("-worker-") && !text.startsWith("Result:")) """{"tool":"createCylinder","d":80,"h":10}"""
            else if (id.contains("-worker-")) """{"answer":"done"}""" else """{"ok":true}""" }
        val t = team(h, m)
        t.skills = { task -> if (task.contains("flange")) "\n# Skill: flange-basics\nA flange is a cylinder with holes." else "" }
        t.start(listOf(AiTeamPlan.Step("Flange", "make a flange 80 mm diameter 10 mm thick", emptyList(), null)), ar = false)
        assertTrue(t.await(5000))
        val id = m.systems.keys.first { it.contains("-worker-1-1") }
        val agent = AiAgents.Agent(1, 1, AiPlan.Task("Flange", "make a flange 80 mm diameter 10 mm thick", AiAgent.TOOLS.map { it.name },
            AiPlan.Target.Region(0.0, 0.0, 0.0, 2.0e6)), null, id)
        assertEquals(AiAgents.system(agent) + "\n# Skill: flange-basics\nA flange is a cylinder with holes.", m.systems[id])
        assertEquals("Bodies: none\nTask: make a flange 80 mm diameter 10 mm thick", m.sent.first { it.first == id }.second)
    }

    @Test fun aToolCallWrittenAsAnswerTextIsRun() {
        val h = FakeHost()
        val m = FakeModel { id, text -> if (id.contains("-worker-") && !text.startsWith("Result:")) """{"answer":"createCylinder 80 10 0 0 0"}"""
            else if (id.contains("-worker-")) """{"answer":"done"}""" else """{"ok":true}""" }
        val t = team(h, m)
        t.start(listOf(AiTeamPlan.Step("Disc", "a disc d 80 h 10", emptyList(), null)), ar = false)
        assertTrue(t.await(5000))
        assertEquals(AiTeam.RunState.DONE, t.state)
        assertEquals(1, t.steps[0].tries)
        assertEquals(80.0, h.bodies.single().box[3] - h.bodies.single().box[0], 1e-9)
        assertEquals(10.0, h.bodies.single().box[5] - h.bodies.single().box[2], 1e-9)
    }

    /** Run 47719623858: the worker's first answer was "Made a flange ..." with no tool call. It is told so in the same
     *  conversation (no try used), and builds. */
    @Test fun anAnswerBeforeAnyToolCallIsSentBackInTheSameConversation() {
        val h = FakeHost(); var n = 0
        val m = FakeModel { id, text ->
            when {
                id.contains("-worker-") && n == 0 -> { n++; """{"answer":"Made a flange."}""" }
                id.contains("-worker-") && text.startsWith("Tool error") -> """{"tool":"createCylinder","d":80,"h":10}"""
                id.contains("-worker-") -> """{"answer":"done"}"""
                else -> """{"ok":true}"""
            }
        }
        val t = team(h, m)
        t.start(listOf(AiTeamPlan.Step("Flange", "make a flange 80 mm diameter 10 mm thick", emptyList(), AiTeamPlan.Expect(size = doubleArrayOf(80.0, 80.0, 10.0)))), ar = false)
        assertTrue(t.await(5000))
        assertEquals(AiTeam.RunState.DONE, t.state)
        assertEquals(1, t.steps[0].tries)
        assertTrue(m.sent.any { it.first.contains("-worker-1-1") && it.second.startsWith("Tool error") && it.second.contains("nothing is built") })
    }

    @Test fun theReviewerChecksTheNamedSizeByCode() {
        val h = FakeHost()
        val m = FakeModel { id, text ->
            when {
                id.contains("-worker-1-1") && !text.startsWith("Result:") -> """{"tool":"createCylinder","d":80,"h":48}"""
                id.contains("-worker-") && !text.startsWith("Result:") -> """{"tool":"createCylinder","d":80,"h":10}"""
                id.contains("-worker-") -> """{"answer":"done"}"""
                else -> error("no model reviewer turn when the size is checked by code: $id")
            }
        }
        val t = team(h, m)
        t.start(listOf(AiTeamPlan.Step("Flange", "make a flange 80 mm diameter 10 mm thick", emptyList(), AiTeamPlan.Expect(size = doubleArrayOf(80.0, 80.0, 10.0)))), ar = false)
        assertTrue(t.await(5000))
        assertEquals(AiTeam.RunState.DONE, t.state)
        assertEquals(2, t.steps[0].tries)
        val second = m.sent.first { it.first.contains("-worker-1-2") }.second
        assertTrue(second, second.contains("80 x 80 x 48") && second.contains("80 x 80 x 10"))
    }

    @Test fun cancelRollsBackTheStepInProgressAndKeepsFinishedSteps() {
        val h = FakeHost(); val t = team(h)
        val started = CountDownLatch(1)
        t.listenerHook = { s -> if (s.n == 2 && s.state == AiTeam.StepState.RUNNING) { h.slow = 300; started.countDown() } }
        t.start("box 10 x 10 x 10; box 20 x 20 x 20; box 30 x 30 x 30", ar = false)
        assertTrue(started.await(5, TimeUnit.SECONDS))
        t.control(AiTeamPlan.Control.Cancel)
        assertTrue(t.await(5000))
        assertEquals(AiTeam.RunState.CANCELLED, t.state)
        assertEquals(AiTeam.StepState.DONE, t.steps[0].state)
        assertEquals(AiTeam.StepState.CANCELLED, t.steps[1].state)
        assertEquals(AiTeam.StepState.CANCELLED, t.steps[2].state)
        assertEquals(listOf("AI team 1: box 10 x 10 x 10"), h.undo)
        assertEquals(1, h.bodies.size)
    }

    @Test fun pauseHoldsTheNextStepUntilResume() {
        val h = FakeHost(); val t = team(h)
        t.listenerHook = { s -> if (s.n == 1 && s.state == AiTeam.StepState.DONE) t.control(AiTeamPlan.Control.Pause) }
        t.start("box 10 x 10 x 10; box 20 x 20 x 20", ar = false)
        val end = System.currentTimeMillis() + 5000
        while (t.state != AiTeam.RunState.PAUSED && System.currentTimeMillis() < end) Thread.sleep(5)
        assertEquals(AiTeam.RunState.PAUSED, t.state)
        Thread.sleep(100)
        assertEquals(1, h.bodies.size)
        assertEquals(AiTeam.StepState.PENDING, t.steps[1].state)
        // while paused: change step 2 and add a step 3
        t.control(AiTeamPlan.Control.Change(2, "box 5 x 5 x 5"))
        t.control(AiTeamPlan.Control.Add("copy it twice"))
        t.control(AiTeamPlan.Control.Resume)
        assertTrue(t.await(5000))
        assertEquals(AiTeam.RunState.DONE, t.state)
        assertEquals(listOf("AI team 1: box 10 x 10 x 10", "AI team 2: box 5 x 5 x 5", "AI team 3: Copy last 2 times"), h.undo)
        assertEquals(4, h.bodies.size)
    }

    @Test fun theLiaisonPlansWithTheModelWhenTheDictionaryCannot() {
        val h = FakeHost()
        val m = FakeModel { id, _ ->
            when {
                id.endsWith("-liaison") -> """{"steps":[{"title":"Plate","do":"a plate","call":{"tool":"createBox","w":50,"d":40,"h":6}},{"title":"Copies","do":"copy it 3 times","call":{"tool":"copy","body":"last","n":3}}]}"""
                else -> error(id)
            }
        }
        val t = team(h, m)
        t.start("make a plate and three more like it", ar = false)
        assertTrue(t.await(5000))
        assertEquals(AiTeam.RunState.DONE, t.state)
        assertEquals(listOf("Plate", "Copies"), t.steps.map { it.step.title })
        assertEquals(4, h.bodies.size)
    }

    @Test fun anInvalidPlanBecomesOneModelStep() {
        val h = FakeHost()
        val m = FakeModel { id, text ->
            when {
                id.endsWith("-liaison") -> "sorry"
                id.contains("-worker-") && !text.startsWith("Result:") -> """{"tool":"createBox","w":10,"d":10,"h":10}"""
                id.contains("-worker-") -> """{"answer":"done"}"""
                id.contains("-review-") -> """{"ok":true}"""
                else -> error(id)
            }
        }
        val t = team(h, m)
        t.start("make something nice", ar = false)
        assertTrue(t.await(5000))
        assertEquals(1, t.steps.size); assertEquals(AiTeam.RunState.DONE, t.state)
    }

    @Test fun statusEveryNMinutesAndOnRequest() {
        val h = FakeHost(); val rec = Rec(); var now = 0L
        val gate = CountDownLatch(1)
        val m = FakeModel { id, text ->
            if (id.contains("-worker-") && !text.startsWith("Result:")) { gate.await(5, TimeUnit.SECONDS); """{"tool":"createBox","w":10,"d":10,"h":10}""" }
            else if (id.contains("-worker-")) """{"answer":"done"}""" else """{"ok":true}"""
        }
        val t = team(h, m, rec) { now }
        t.start(listOf(AiTeamPlan.Step("Slow", "a slow step", emptyList(), null)), ar = true)
        Thread.sleep(50)
        val n0 = rec.statuses.size
        now = 19 * 60_000L; t.tick(); assertEquals(n0, rec.statuses.size)
        now = 20 * 60_000L; t.tick(); assertEquals(n0 + 1, rec.statuses.size)
        assertTrue(rec.statuses.last(), rec.statuses.last().contains("العامل"))
        t.control(AiTeamPlan.Control.Interval(5))
        now = 24 * 60_000L; t.tick(); assertEquals(n0 + 1, rec.statuses.size)
        now = 25 * 60_000L; t.tick(); assertEquals(n0 + 2, rec.statuses.size)
        t.control(AiTeamPlan.Control.Status); assertEquals(n0 + 3, rec.statuses.size)
        gate.countDown()
        assertTrue(t.await(5000))
        assertFalse(rec.said.isEmpty())
    }
}

package com.solidsketchapp.app.ai

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

/** AI agents (owner 2026-12-02): runs a plan's tasks as agents. Plain Kotlin, so the JVM tests run it with a fake model.
 *
 *  - Each agent has its own conversation ([Model.open] with its own id): only its own task and results are in it.
 *  - One model (one NPU): [Model.send] is called for one agent at a time; the lock is fair, so waiting agents take turns
 *    (round robin). An agent's geometry ([AiAgent.Host.exec]) runs on that agent's own thread, outside the lock, so it runs
 *    while the model thinks for the next agent.
 *  - Agents whose targets overlap ([boxes] intersect, or the same body) run one after the other, in plan order.
 *  - [Agent.cancel] stops an agent at its next model turn or tool call (and asks the model to stop its current answer). */
class AiAgents(private val model: Model, private val listener: Listener) {
    /** SKILLS-LOOP: the skills block for an agent's system prompt (AiSkills.promptBlock of its choice). */
    var skills: (Agent) -> String = { "" }
    /** The model's window in tokens ([AiAgent.fitSystem]). */
    var ctx: Int = 4096
    /** The line that names the loadable skills ([AiAgent.skillIndex]); owner 2026-12-08: the skills are loaded on demand, not put in the prompt. */
    var skillIndex: String = ""
    /** Part C: the body list put before an agent's task (AiAgent.bodyList), or "". */
    var bodies: () -> String = { "" }
    /** The user's own words when the whole request is one plain-text task: only then does the agent loop refuse sizes the request never gave (AiAgent.notInRequest). Planner-written tasks keep their own sizes. */
    @Volatile var request: String? = null
    /** Where drawing requests keep their task map (AiMap plan-<hash>.json), or null (not kept). */
    var mapDir: java.io.File? = null

    /** The model's side: one conversation per id, sharing one loaded model. */
    interface Model {
        fun open(id: String, system: String)
        fun send(id: String, text: String): String
        fun close(id: String)
        /** Stop the answer being written for [id] (if any). */
        fun cancel(id: String) {}
    }

    interface Listener {
        /** Any change of [a]'s state or progress (from the agent's thread). */
        fun changed(a: Agent)
        /** The model starts thinking for [a] (the camera frames it). */
        fun turn(a: Agent) {}
        /** Trace: a model turn of [a] ([t0]..[t1], wall clock ms) and what it answered. */
        fun turnEnd(a: Agent, sent: String, answer: String, t0: Long, t1: Long) {}
        /** Trace: one tool call of [a] on its own thread ([t0]..[t1], wall clock ms). */
        fun tool(a: Agent, call: AiAgent.Call, result: String, ok: Boolean, t0: Long, t1: Long) {}
        /** Trace: [a]'s task map lines (AiMap.log: map turns, checks, done tasks). */
        fun mapLog(a: Agent, lines: List<String>) {}
        /** Trace: [a] waits for [other] (their targets overlap). */
        fun waits(a: Agent, other: Agent) {}
    }

    enum class State { WAITING, THINKING, WORKING, DONE, FAILED, CANCELLED }

    class Cancelled : RuntimeException("cancelled")

    class Agent(val n: Int, val of: Int, val task: AiPlan.Task, val box: DoubleArray?, val session: String) {
        @Volatile var state = State.WAITING; internal set
        @Volatile var steps = 0; internal set
        @Volatile var outcome: AiAgent.Outcome? = null; internal set
        /** Agents this one waits for (their targets overlap). */
        val after = ArrayList<Agent>()
        internal val done = CountDownLatch(1)
        internal val stop = AtomicBoolean(false)
        internal var cancelHook: (() -> Unit)? = null
        val cancelled get() = stop.get()
        /** Which system prompt fitted: full / no-skills / compact / light / guide. */
        @Volatile var fit: String = ""
        /** The title isolated (U+2068..U+2069), so an Arabic title keeps its place in "Agent N · <title>: <answer>". */
        val label get() = if (of == 1) "\u2068${task.title}\u2069" else "Agent $n · \u2068${task.title}\u2069"   // one request = no "Agent" wording (owner: team only when asked)
        /** 0..1: grows with each tool call, 1 when finished. */
        val progress: Double get() = when (state) {
            State.DONE, State.FAILED, State.CANCELLED -> 1.0
            else -> 0.9 * steps / (steps + 1.5)
        }
        fun cancel() { if (stop.compareAndSet(false, true)) cancelHook?.invoke() }
        /** One line for the chat at the end. */
        fun line(): String = when (val o = outcome) {
            is AiAgent.Outcome.Done -> "✓ $label: \u2068${o.answer.ifEmpty { "done" }}\u2069"
            is AiAgent.Outcome.Failed -> if (state == State.CANCELLED) "✗ $label: cancelled" else "✗ $label: ${o.error}"
            null -> "… $label"
        }
        override fun toString() = "Agent $n ($state, ${task.target})"
    }

    private val modelLock = ReentrantLock(true)
    @Volatile private var thinking: Agent? = null
    /** The order in which agents got the model (for the tests: round robin). */
    val turns: MutableList<Int> = java.util.Collections.synchronizedList(ArrayList())

    companion object {
        fun overlap(a: DoubleArray?, b: DoubleArray?): Boolean {
            if (a == null || b == null) return true  // unknown extent: play safe
            return (0..2).all { a[it] < b[3 + it] && b[it] < a[3 + it] }
        }

        /** The box of a region target [x, y, z, size] (centre, side). */
        fun regionBox(r: AiPlan.Target.Region): DoubleArray {
            val h = r.size / 2
            return doubleArrayOf(r.x - h, r.y - h, r.z - h, r.x + h, r.y + h, r.z + h)
        }

        fun system(a: Agent): String = AiAgent.SYSTEM_PROMPT + "\nYou are Agent ${a.n} of ${a.of}. Do only this task: ${AiAgent.normTask(a.task.task)}\n" +
            "Work only on ${a.task.target}" + (if (a.task.target is AiPlan.Target.Body) " (and bodies you create)" else
            " (make new bodies there)") + "; never change other bodies. Tools you need: ${a.task.tools.joinToString(", ")}.\n" +
            "Write your final {\"answer\"} in ${AiPlan.language(a.task.task + a.task.title)}."
    }

    /** Makes the agents for [tasks] ([boxOf]: a target's box, or null if unknown) and the overlap order. */
    fun agents(tasks: List<AiPlan.Task>, run: String, boxOf: (AiPlan.Target) -> DoubleArray?): List<Agent> {
        val list = tasks.mapIndexed { i, t -> Agent(i + 1, tasks.size, t, boxOf(t.target), "$run-agent-${i + 1}") }
        for (j in list.indices) for (i in 0 until j) {
            val a = list[i]; val b = list[j]
            val sameBody = a.task.target is AiPlan.Target.Body && b.task.target is AiPlan.Target.Body &&
                (a.task.target as AiPlan.Target.Body).name.equals((b.task.target as AiPlan.Target.Body).name, true)
            if (sameBody || overlap(a.box, b.box)) b.after.add(a)
        }
        return list
    }

    /** Starts every agent on its own thread ([hostFor]: its CAD side); [finished] once all are over. */
    fun start(agents: List<Agent>, hostFor: (Agent) -> AiAgent.Host, finished: (List<Agent>) -> Unit = {}): List<Thread> {
        val left = java.util.concurrent.atomic.AtomicInteger(agents.size)
        return agents.map { a ->
            Thread({
                try { runOne(a, hostFor(a)) } finally {
                    a.done.countDown()
                    if (left.decrementAndGet() == 0) finished(agents)
                }
            }, "ai-${a.session}").also { it.start() }
        }
    }

    /** Runs [agents] and waits (tests). */
    fun runAll(agents: List<Agent>, hostFor: (Agent) -> AiAgent.Host, timeoutS: Long = 60): Boolean {
        val ts = start(agents, hostFor)
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutS)
        for (t in ts) t.join(maxOf(1, TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime())))
        return ts.none { it.isAlive }
    }

    private fun runOne(a: Agent, host: AiAgent.Host) {
        for (d in a.after) { listener.waits(a, d); while (!d.done.await(100, TimeUnit.MILLISECONDS)) if (a.cancelled) break }
        if (a.cancelled) { finish(a, State.CANCELLED, AiAgent.Outcome.Failed("cancelled", emptyList())); return }
        a.cancelHook = { if (thinking === a) model.cancel(a.session) }
        try {
            // owner 2026-12-04: a drawing request goes "map, then task by task" (AiMap), each task in its own conversation
            if (AiMap.applies(a.task.task)) {
                val talk = object : AiMap.Talk {
                    override fun open(id: String, system: String) = model.open(id, system)
                    override fun close(id: String) = model.close(id)
                    override fun send(id: String, text: String): String {
                        if (a.cancelled) throw Cancelled()
                        a.state = State.WAITING; listener.changed(a)
                        modelLock.lock()
                        val answer = try {
                            if (a.cancelled) throw Cancelled()
                            thinking = a; turns.add(a.n); a.state = State.THINKING; listener.changed(a); listener.turn(a)
                            val t0 = System.currentTimeMillis()
                            model.send(id, text).also { listener.turnEnd(a, text, it, t0, System.currentTimeMillis()) }
                        } finally { thinking = null; modelLock.unlock() }
                        if (a.cancelled) throw Cancelled()
                        return answer
                    }
                }
                val counted = object : AiAgent.Host {
                    override fun beginChange() { if (a.cancelled) throw Cancelled(); host.beginChange() }
                    override fun exec(call: AiAgent.Call): String {
                        if (a.cancelled) throw Cancelled()
                        a.state = State.WORKING; listener.changed(a)
                        val t0 = System.currentTimeMillis(); var res = ""; var ok = false
                        try { res = host.exec(call); ok = true; return res } catch (t: Throwable) { res = t.message ?: t.toString(); throw t }
                        finally { a.steps++; listener.tool(a, call, res, ok, t0, System.currentTimeMillis()); listener.changed(a) }
                    }
                }
                val file = mapDir?.let { java.io.File(it, "plan-" + Integer.toHexString(a.task.task.hashCode()) + ".json") }
                val m = AiMap(talk, counted, file)
                val out = try { m.run(a.task.task, a.session, skills(a), bodies) } catch (c: Cancelled) { AiAgent.Outcome.Failed("cancelled", emptyList()) }
                listener.mapLog(a, m.log)
                when {
                    a.cancelled -> finish(a, State.CANCELLED, AiAgent.Outcome.Failed("cancelled", out.steps))
                    out is AiAgent.Outcome.Done -> finish(a, State.DONE, out)
                    else -> finish(a, State.FAILED, out)
                }
                return
            }
            val block = skills(a)
            // owner's S25 Ultra 2026-12-08: the prompt must fit the model's window (NPU build: 4,096) with room to work
            val q = AiAgent.questionSystem(block)?.takeIf { AiSkills.approxTokens(it) + AiAgent.RESERVE <= ctx }
            val fit = AiAgent.fitSystem(a.task.task, ctx, "", system(a).removePrefix(AiAgent.SYSTEM_PROMPT) + skillIndex)
            a.fit = if (q != null) "guide" else fit.kind
            model.open(a.session, q ?: fit.system)
            val llm: (String) -> String = { msg ->
                if (a.cancelled) throw Cancelled()
                a.state = State.WAITING; listener.changed(a)
                modelLock.lock()
                val answer = try {
                    if (a.cancelled) throw Cancelled()
                    thinking = a; turns.add(a.n)
                    a.state = State.THINKING; listener.changed(a); listener.turn(a)
                    val t0 = System.currentTimeMillis()
                    model.send(a.session, msg).also { listener.turnEnd(a, msg, it, t0, System.currentTimeMillis()) }
                } finally { thinking = null; modelLock.unlock() }
                if (a.cancelled) throw Cancelled()
                answer
            }
            val counted = object : AiAgent.Host {
                override fun beginChange() { if (a.cancelled) throw Cancelled(); host.beginChange() }
                override fun exec(call: AiAgent.Call): String {
                    if (a.cancelled) throw Cancelled()
                    a.state = State.WORKING; listener.changed(a)
                    val t0 = System.currentTimeMillis()
                    var res = ""; var ok = false
                    try { res = host.exec(call); ok = true; return res }
                    catch (t: Throwable) { res = t.message ?: t.toString(); throw t }
                    finally { a.steps++; listener.tool(a, call, res, ok, t0, System.currentTimeMillis()); listener.changed(a) }
                }
            }
            val task = AiAgent.normTask(a.task.task)
            val first = bodies().let { if (it.isEmpty()) task else "$it\nTask: $task" }
            val out = try { AiAgent.run(first, llm, counted, AiAgent.maxSteps(a.task.task), request = request?.takeIf { a.of == 1 && a.task.task == it },
                reopen = { modelLock.lock(); try { model.close(a.session); model.open(a.session, q ?: fit.system) } finally { modelLock.unlock() } }) } catch (c: Cancelled) { AiAgent.Outcome.Failed("cancelled", emptyList()) }
            when {
                a.cancelled -> finish(a, State.CANCELLED, AiAgent.Outcome.Failed("cancelled", out.steps))
                out is AiAgent.Outcome.Done -> finish(a, State.DONE, out)
                else -> finish(a, State.FAILED, out)
            }
        } catch (c: Cancelled) {
            finish(a, State.CANCELLED, AiAgent.Outcome.Failed("cancelled", emptyList()))
        } catch (t: Throwable) {
            finish(a, State.FAILED, AiAgent.Outcome.Failed(t.message ?: t.toString(), emptyList()))
        } finally {
            try { model.close(a.session) } catch (t: Throwable) { }
        }
    }

    private fun finish(a: Agent, s: State, o: AiAgent.Outcome) { a.outcome = o; a.state = s; listener.changed(a) }
}

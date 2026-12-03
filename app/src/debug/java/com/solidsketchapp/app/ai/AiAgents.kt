package com.solidsketchapp.app.ai

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** AI agents (owner 2026-12-02): runs a plan's tasks as agents. Plain Kotlin, so the JVM tests run it with a fake model.
 *
 *  - Each agent has its own conversation ([Model.open] with its own id): only its own task and results are in it.
 *  - One model copy decodes all agents at once (owner 2026-12-03: llama.cpp parallel sequences, one per agent): every agent
 *    calls [Model.send] from its own thread at the same time; the engine batches them into the same decode steps.
 *  - Geometry ([AiAgent.Host.exec]) runs on a CPU thread pool of [geomThreads] threads (default: the cores) with a queue.
 *  - Agents whose targets overlap ([boxes] intersect, or the same body) run one after the other, in plan order.
 *  - [Agent.cancel] stops an agent at its next model turn or tool call (and asks the model to stop its current answer). */
class AiAgents(private val model: Model, private val listener: Listener,
               geomThreads: Int = Runtime.getRuntime().availableProcessors()) {
    private val geom = java.util.concurrent.Executors.newFixedThreadPool(maxOf(1, geomThreads)) { r -> Thread(r, "ai-geom").also { it.isDaemon = true } }
    /** The model's side: one conversation per id, sharing one loaded model; [send] is called from many threads at once. */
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
        /** Trace: [a] waits for [other] (their targets overlap). */
        fun waits(a: Agent, other: Agent) {}
    }

    enum class State { WAITING, THINKING, WORKING, DONE, FAILED, CANCELLED }

    class Cancelled : RuntimeException("cancelled")

    class Agent(val n: Int, val of: Int, val task: AiPlan.Task, val box: DoubleArray?, val session: String) {
        @Volatile var state = State.WAITING; internal set
        @Volatile var steps = 0; internal set
        @Volatile var outcome: AiAgent.Outcome? = null; internal set
        /** The full error text behind a short reason (for the AI log, never the chat). */
        @Volatile var detail: String? = null; internal set
        /** Agents this one waits for (their targets overlap). */
        val after = ArrayList<Agent>()
        internal val done = CountDownLatch(1)
        internal val stop = AtomicBoolean(false)
        internal var cancelHook: (() -> Unit)? = null
        val cancelled get() = stop.get()
        /** The title isolated (U+2068..U+2069), so an Arabic title keeps its place in "Agent N · <title>: <answer>". */
        val label get() = "Agent $n · \u2068${task.title}\u2069"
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

    /** The order in which agents' turns started (trace). */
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

        fun system(a: Agent): String = AiAgent.SYSTEM_PROMPT + "\nYou are Agent ${a.n} of ${a.of}. Do only this task: ${a.task.task}\n" +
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
        a.cancelHook = { if (a.state == State.THINKING) model.cancel(a.session) }
        try {
            model.open(a.session, system(a))
            val llm: (String) -> String = { msg ->
                if (a.cancelled) throw Cancelled()
                turns.add(a.n)
                a.state = State.THINKING; listener.changed(a); listener.turn(a)
                val t0 = System.currentTimeMillis()
                val answer = model.send(a.session, msg).also { listener.turnEnd(a, msg, it, t0, System.currentTimeMillis()) }
                if (a.cancelled) throw Cancelled()
                answer
            }
            val counted = object : AiAgent.Host {
                override fun beginChange() { if (a.cancelled) throw Cancelled(); host.beginChange() }
                override fun exec(call: AiAgent.Call): String {
                    if (a.cancelled) throw Cancelled()
                    a.state = State.WORKING; listener.changed(a)
                    // the geometry pool's queue: at most geomThreads calls build at once
                    val f = geom.submit(java.util.concurrent.Callable {
                        val t0 = System.currentTimeMillis()
                        var res = ""; var ok = false
                        try { res = host.exec(call); ok = true; res }
                        catch (t: Throwable) { res = t.message ?: t.toString(); throw t }
                        finally { a.steps++; listener.tool(a, call, res, ok, t0, System.currentTimeMillis()); listener.changed(a) }
                    })
                    return try { f.get() } catch (e: java.util.concurrent.ExecutionException) { throw (e.cause as? Exception) ?: RuntimeException(e.cause) }
                }
            }
            val out = try { AiAgent.run(a.task.task, llm, counted, a.task.calls) } catch (c: Cancelled) { AiAgent.Outcome.Failed("cancelled", emptyList()) }
            val ar = AiPlan.language(a.task.task + a.task.title) == "Arabic"
            when {
                a.cancelled -> finish(a, State.CANCELLED, AiAgent.Outcome.Failed("cancelled", out.steps))
                // C5: a tick only when the agent's calls really changed bodies (or it was a question, answered from the bodies)
                out is AiAgent.Outcome.Done && !madeSomething(out) && !AiFormats.isQuestion(a.task.task) ->
                    finish(a, State.FAILED, AiAgent.Outcome.Failed((out.steps.lastOrNull { !it.ok }?.result ?: out.error.ifEmpty { null })?.let {  // the tool's own reason
                        (if (ar) "ما اتعملش أي جسم: " else "nothing was made: ") + AiFormats.short(it) }
                        ?: if (ar) "ما اتعملش أي جسم: النموذج كتب كلام بس" else "nothing was made: the model only wrote text", out.steps))
                // a call that failed and was never done right after it (phone: "rotate journal", then "done"): no tick
                out is AiAgent.Outcome.Done && out.steps.lastOrNull { it.call.changes }?.ok == false -> {
                    val bad = out.steps.last { it.call.changes && !it.ok }
                    finish(a, State.FAILED, AiAgent.Outcome.Failed((if (ar) "خطوة ما اتنفذتش: " else "a step failed: ") +
                        AiFormats.short("${bad.call.javaClass.simpleName.lowercase()}: ${bad.result}"), out.steps))
                }
                out is AiAgent.Outcome.Done -> finish(a, State.DONE, out)
                else -> finish(a, State.FAILED, out)
            }
        } catch (c: Cancelled) {
            finish(a, State.CANCELLED, AiAgent.Outcome.Failed("cancelled", emptyList()))
        } catch (t: Throwable) {
            a.detail = t.stackTraceToString().take(4000)  // C3: the AI log has it; the chat gets a short reason
            finish(a, State.FAILED, AiAgent.Outcome.Failed(AiFormats.human(t, AiPlan.language(a.task.task) == "Arabic"), emptyList()))
        } finally {
            try { model.close(a.session) } catch (t: Throwable) { }
        }
    }

    /** At least one call that changes bodies ran without an error. */
    private fun madeSomething(o: AiAgent.Outcome) = o.steps.any { it.ok && it.call.changes }

    private fun finish(a: Agent, s: State, o: AiAgent.Outcome) { a.outcome = o; a.state = s; listener.changed(a) }
}

package com.solidsketchapp.app.ai

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** AI team (owner 2026-12-06, docs/ai/IN-APP-AGENTS.md): our own operating model inside the app's chat, for modeling work.
 *  - LIAISON (this class's voice, [Listener.say] / [Listener.status]): plans the request, shows the steps, answers the
 *    user's controls, writes the status every N minutes.
 *  - WORKER: runs one step at a time; exact operations directly, otherwise the model with the agent prompt and tools.
 *  - REVIEWER: checks each step's result (body count, closed solids, volume); a refusal rolls the step back and the worker
 *    tries again, at most [tries] times, then the run waits for the user (retry / skip / change / cancel).
 *  Each step is one undo group ([Host.begin] .. [Host.commit] or [Host.rollback]). The roles share one model through
 *  [AiTeamScheduler]. Plain Kotlin: the JVM tests run it with a fake model and a fake CAD host. */
class AiTeam(model: AiAgents.Model?, private val host: Host, private val listener: Listener,
             private val clock: () -> Long = { System.currentTimeMillis() }, val run: String = "team" + (++runs)) {
    companion object {
        const val TRIES = 3
        @Volatile private var runs = 0
    }

    /** A body as the reviewer sees it: [box] = x0, y0, z0, x1, y1, z1; [closed]: a closed solid. */
    data class Body(val name: String, val box: DoubleArray, val volume: Double, val closed: Boolean)

    /** The editor's side. Called on the team's thread. */
    interface Host {
        fun snapshot(): List<Body>
        /** A step starts: keep the bodies (the undo group's "before"). */
        fun begin(step: Int, title: String)
        fun exec(call: AiAgent.Call): String
        fun copy(op: AiTeamPlan.Op.Copy): String
        /** The step passed: ONE undo step "AI team <step>: <title>". */
        fun commit(step: Int, title: String)
        /** The step failed or was cancelled: the bodies go back to the kept ones. */
        fun rollback(step: Int)
    }

    interface Listener {
        fun changed(team: AiTeam) {}
        /** A liaison message for the chat. */
        fun say(text: String) {}
        /** A status card for the chat (three parts). */
        fun status(text: String) {}
    }

    enum class StepState { PENDING, RUNNING, CHECKING, DONE, FAILED, SKIPPED, CANCELLED }
    enum class RunState { PLANNING, RUNNING, PAUSED, WAITING_USER, DONE, CANCELLED }

    class StepRun(val n: Int, step: AiTeamPlan.Step) {
        @Volatile var step = step; internal set
        @Volatile var state = StepState.PENDING; internal set
        @Volatile var tries = 0; internal set
        /** The reviewer's last word on this step. */
        @Volatile var check = ""; internal set
        @Volatile var result = ""; internal set
        /** Time spent on this step (all tries), ms. */
        @Volatile var ms = 0L; internal set
    }

    val steps = CopyOnWriteArrayList<StepRun>()
    @Volatile var state = RunState.PLANNING; private set
    /** The liaison's language: the request's, then the language of the user's latest control message. */
    @Volatile var ar = false
    @Volatile var request = ""; private set
    /** Tries per step (1..3). */
    var tries = TRIES
        set(v) { field = v.coerceIn(1, TRIES) }
    /** A model step's result is also judged by the reviewer's model turn (when a model is there). */
    var reviewWithModel = true
    /** > 0: a ticker calls [tick] this often (the app); the tests call [tick] themselves. */
    var autoTickMs = 0L
    /** The skills block for a worker step (the app: AiSkills.choose + promptBlock, as the chat agent gets it), or "". */
    var skills: (String) -> String = { "" }
    /** The body list before a worker's task (the app: the same list the chat agent gets); null = this team's own. */
    var bodies: (() -> String)? = null
    /** Tests: called on every step state change (on the team's thread). */
    var listenerHook: ((StepRun) -> Unit)? = null
    val timer = AiTeamStatus.Timer(clock())
    private var startAt = clock()

    private val sched = model?.let { AiTeamScheduler(it) }
    private val lock = Object()
    @Volatile private var cancelled = false
    @Volatile private var lastReview = ""
    private val finished = CountDownLatch(1)

    val running get() = state == RunState.PLANNING || state == RunState.RUNNING || state == RunState.PAUSED || state == RunState.WAITING_USER

    /** Plans [request] (dictionary split first, else the model) and runs it on a thread of its own. */
    fun start(request: String, ar: Boolean): Thread { this.request = request; this.ar = ar; return launch { plan(request) } }

    /** Runs the given steps (a saved skill, or the tests). */
    fun start(given: List<AiTeamPlan.Step>, ar: Boolean, request: String = given.joinToString("; ") { it.text }): Thread {
        this.request = request; this.ar = ar; return launch { given }
    }

    fun await(ms: Long): Boolean = finished.await(ms, TimeUnit.MILLISECONDS)

    private fun launch(make: () -> List<AiTeamPlan.Step>): Thread {
        startAt = clock(); timer.reported(startAt)
        if (autoTickMs > 0) Thread({ while (finished.count > 0) { try { Thread.sleep(autoTickMs) } catch (e: InterruptedException) { return@Thread }; tick() } }, "ai-$run-tick")
            .apply { isDaemon = true; start() }
        return Thread({
            try {
                state = RunState.PLANNING; changed()
                val list = try { make() } catch (c: AiTeamScheduler.Cancelled) { emptyList() }
                list.forEachIndexed { i, s -> steps.add(StepRun(i + 1, s)) }
                if (!cancelled) {
                    synchronized(lock) { if (state == RunState.PLANNING) state = RunState.RUNNING }
                    say(planText())  // the steps; the task list card shows them live (no status before any work)
                    loop()
                }
            } catch (t: Throwable) {
                say((if (ar) "الفريق وقف: " else "The team stopped: ") + (t.message ?: t.toString()))
            } finally {
                if (cancelled || state != RunState.DONE) {
                    for (s in steps) if (s.state == StepState.PENDING || s.state == StepState.RUNNING || s.state == StepState.CHECKING) s.state = StepState.CANCELLED
                    if (cancelled) state = RunState.CANCELLED
                }
                changed()
                say(summary()); status()
                finished.countDown()
            }
        }, "ai-$run").apply { start() }
    }

    // ---- the liaison ----
    private fun bodiesText(): String = AiAgent.bodyList(host.snapshot().map { b ->
        fun f(v: Double) = "%.1f".format(java.util.Locale.US, v)
        b.name to "${f(b.box[3] - b.box[0])} x ${f(b.box[4] - b.box[1])} x ${f(b.box[5] - b.box[2])} mm at x ${f((b.box[0] + b.box[3]) / 2)}, y ${f((b.box[1] + b.box[4]) / 2)}, z ${f(b.box[2])}"
    }, null)

    private fun plan(request: String): List<AiTeamPlan.Step> {
        val names = host.snapshot().map { it.name }
        AiTeamPlan.split(request, names)?.let { return it }
        AiTeamPlan.mixed(request, names)?.let { return it }
        val s = sched ?: return listOf(AiTeamPlan.whole(request))
        val id = "$run-liaison"
        s.open(id, "You plan CAD work for SolidSketch. Answer with one line of JSON only.")
        val ans = try { s.send(AiTeamScheduler.Role.LIAISON, id, AiTeamPlan.prompt(request, bodiesText())) } finally { s.close(id) }
        return when (val p = AiTeamPlan.parse(ans)) {
            is AiTeamPlan.Parsed.Steps -> p.steps
            is AiTeamPlan.Parsed.Invalid -> {
                say(if (ar) "الخطة مش سليمة (${p.why})، هعملها خطوة واحدة." else "The plan was not valid (${p.why}); I'll do it as one step.")
                listOf(AiTeamPlan.whole(request))
            }
        }
    }

    private fun planText(): String = (if (ar) "الفريق شغال: ${steps.size} ${if (steps.size == 1) "خطوة" else "خطوات"}، واحدة ورا التانية، والمراجع بيراجع كل خطوة:"
        else "The team is on it: ${steps.size} step${if (steps.size == 1) "" else "s"} in order, each one checked by the reviewer:") +
        steps.joinToString("") { "\n${it.n}. ${it.step.title}" }

    private fun summary(): String {
        val ok = steps.count { it.state == StepState.DONE }
        val head = when (state) {
            RunState.DONE -> if (ar) "الفريق خلص: $ok من ${steps.size} خطوات اتعملت." else "The team finished: $ok of ${steps.size} steps done."
            RunState.CANCELLED -> if (ar) "اتلغى. الخطوات اللي خلصت فضلت (كل واحدة Undo لوحدها)." else "Cancelled. The finished steps stay (one Undo each)."
            else -> if (ar) "الفريق وقف." else "The team stopped."
        }
        return head + steps.joinToString("") { "\n${AiChatMark.of(it.state)} ${it.n}. ${it.step.title}" + if (it.check.isNotEmpty() && it.state != StepState.DONE) ": ${it.check}" else "" }
    }

    fun view(): AiTeamStatus.View {
        val cur = steps.firstOrNull { it.state == StepState.RUNNING || it.state == StepState.CHECKING }
        val failed = steps.firstOrNull { it.state == StepState.FAILED }
        val worker = when {
            state == RunState.PLANNING -> if (ar) "بيستنى الخطة" else "waiting for the plan"
            cur != null -> if (ar) "الخطوة ${cur.n} من ${steps.size} (${cur.step.title})، المحاولة ${cur.tries} من $tries" + (if (cur.state == StepState.CHECKING) "، عند المراجع" else "")
                else "step ${cur.n} of ${steps.size} (${cur.step.title}), try ${cur.tries} of $tries" + (if (cur.state == StepState.CHECKING) ", with the reviewer" else "")
            else -> ""
        }
        val waiting = when {
            failed != null -> if (ar) "الخطوة ${failed.n} (${failed.step.title}) فشلت $tries مرات: ${failed.check}. قول: حاول تاني / نط / غير الخطوة ${failed.n}: ... / الغي"
                else "step ${failed.n} (${failed.step.title}) failed $tries times: ${failed.check}. Say: retry / skip / change step ${failed.n}: ... / cancel"
            state == RunState.PAUSED -> if (ar) "متوقف مؤقتاً: قول كمل" else "paused: say resume"
            else -> ""
        }
        return AiTeamStatus.View(steps.count { it.state == StepState.DONE }, steps.size, worker, lastReview, waiting, (clock() - startAt) / 60_000L, state == RunState.PAUSED)
    }

    fun statusText() = AiTeamStatus.text(view(), ar)

    private fun status() { timer.reported(clock()); listener.status(statusText()) }
    private fun say(t: String) = listener.say(t)
    private fun changed() = listener.changed(this)
    private fun stepChanged(s: StepRun) { listenerHook?.invoke(s); changed() }

    /** The ticker: a status when the interval has passed. */
    fun tick() { if (running && state != RunState.PLANNING && timer.due(clock())) status() }

    /** The user's control from the chat; returns what the liaison answered. */
    fun control(c: AiTeamPlan.Control): String {
        val reply: String = synchronized(lock) {
            when (c) {
                AiTeamPlan.Control.Status -> { status(); return "" }
                is AiTeamPlan.Control.Interval -> { timer.set(c.minutes, clock())
                    if (c.minutes == 0) (if (ar) "تمام، مش هبعت تقارير لوحدي (اسأل \"فين وصلنا\" في أي وقت)." else "OK, no more timed reports (ask \"where are we\" any time).")
                    else if (ar) "تمام، تقرير كل ${c.minutes} دقيقة." else "OK, a status every ${c.minutes} min." }
                AiTeamPlan.Control.Pause -> if (state == RunState.RUNNING) { state = RunState.PAUSED; lock.notifyAll()
                    if (ar) "حاضر، هوقف بعد الخطوة اللي شغالة." else "OK, pausing after the current step." } else notNow()
                AiTeamPlan.Control.Resume -> if (state == RunState.PAUSED) { state = RunState.RUNNING; lock.notifyAll(); if (ar) "كملنا." else "Resumed." } else notNow()
                AiTeamPlan.Control.Cancel -> if (running) { cancelled = true; sched?.cancelAll(); lock.notifyAll(); if (ar) "بلغي…" else "Cancelling…" } else notNow()
                AiTeamPlan.Control.Skip -> steps.firstOrNull { it.state == StepState.FAILED }?.let { s ->
                    s.state = StepState.SKIPPED; state = RunState.RUNNING; lock.notifyAll(); stepChanged(s)
                    if (ar) "نطيت الخطوة ${s.n}." else "Skipped step ${s.n}." } ?: notNow()
                AiTeamPlan.Control.Retry -> steps.firstOrNull { it.state == StepState.FAILED }?.let { s ->
                    s.state = StepState.PENDING; s.tries = 0; state = RunState.RUNNING; lock.notifyAll(); stepChanged(s)
                    if (ar) "هحاول الخطوة ${s.n} تاني." else "Trying step ${s.n} again." } ?: notNow()
                is AiTeamPlan.Control.Change -> {
                    val s = steps.firstOrNull { it.n == c.step }
                    if (s == null) (if (ar) "مفيش خطوة ${c.step}." else "There is no step ${c.step}.")
                    else if (s.state != StepState.PENDING && s.state != StepState.FAILED) (if (ar) "الخطوة ${c.step} اتعملت خلاص؛ زود خطوة جديدة بدالها." else "Step ${c.step} has run already; add a new step instead.")
                    else {
                        s.step = AiTeamPlan.stepOf(c.text, host.snapshot().map { it.name }) ?: AiTeamPlan.whole(c.text)
                        val wasFailed = s.state == StepState.FAILED
                        s.state = StepState.PENDING; s.tries = 0; s.check = ""
                        if (wasFailed) { state = RunState.RUNNING; lock.notifyAll() }
                        stepChanged(s)
                        if (ar) "غيرت الخطوة ${c.step}: ${s.step.title}" else "Step ${c.step} is now: ${s.step.title}"
                    }
                }
                is AiTeamPlan.Control.Add -> if (!running) notNow() else if (steps.size >= AiTeamPlan.MAX_STEPS * 2) (if (ar) "كفاية خطوات." else "Too many steps.") else {
                    val s = StepRun(steps.size + 1, AiTeamPlan.stepOf(c.text, host.snapshot().map { it.name }) ?: AiTeamPlan.whole(c.text))
                    steps.add(s); stepChanged(s)
                    if (ar) "زودت الخطوة ${s.n}: ${s.step.title}" else "Added step ${s.n}: ${s.step.title}"
                }
            }
        }
        if (reply.isNotEmpty()) say(reply)
        changed()
        return reply
    }

    private fun notNow() = if (ar) "مينفعش دلوقتي (الفريق ${stateWord()})." else "Not now (the team is ${stateWord()})."
    private fun stateWord() = when (state) {
        RunState.PLANNING -> if (ar) "بيخطط" else "planning"; RunState.RUNNING -> if (ar) "شغال" else "running"
        RunState.PAUSED -> if (ar) "متوقف مؤقتاً" else "paused"; RunState.WAITING_USER -> if (ar) "مستنيك" else "waiting for you"
        RunState.DONE -> if (ar) "خلص" else "done"; RunState.CANCELLED -> if (ar) "اتلغى" else "cancelled"
    }

    // ---- the run ----
    private fun loop() {
        var i = 0
        while (true) {
            synchronized(lock) {
                while (!cancelled && (state == RunState.PAUSED || state == RunState.WAITING_USER)) lock.wait(250)
            }
            if (cancelled) return
            // a retried / changed failed step goes again: the first step not finished
            i = steps.indexOfFirst { it.state == StepState.PENDING }.takeIf { it >= 0 } ?: break
            val s = steps[i]
            runStep(s)
            if (cancelled) return
            if (s.state == StepState.FAILED) {
                // the liaison tells the user first, then the run waits (the status names the decision needed)
                say(if (ar) "الخطوة ${s.n} (${s.step.title}) فشلت $tries مرات: ${s.check}" else "Step ${s.n} (${s.step.title}) failed $tries times: ${s.check}")
                status()
                synchronized(lock) { if (!cancelled && s.state == StepState.FAILED) state = RunState.WAITING_USER }
            }
        }
        synchronized(lock) { if (!cancelled) state = RunState.DONE }
    }

    private fun runStep(s: StepRun) {
        val t0 = clock()
        try { runTries(s) } finally { s.ms += clock() - t0 }
    }

    private fun runTries(s: StepRun) {
        var feedback = ""
        s.state = StepState.RUNNING; stepChanged(s)
        while (s.tries < tries) {
            if (cancelled) { s.state = StepState.CANCELLED; return }
            s.tries++; stepChanged(s)
            val before = host.snapshot()
            host.begin(s.n, s.step.title)
            var err: String? = null
            try { s.result = work(s, feedback) }
            catch (c: AiTeamScheduler.Cancelled) { }
            catch (c: AiAgents.Cancelled) { }
            catch (t: Throwable) { err = t.message ?: t.toString() }
            if (cancelled) { host.rollback(s.n); s.state = StepState.CANCELLED; stepChanged(s); return }
            val verdict = if (err != null) (if (ar) "العامل فشل: $err" else "the worker failed: $err") else {
                s.state = StepState.CHECKING; stepChanged(s)
                try { review(s, before, host.snapshot()) } catch (c: AiTeamScheduler.Cancelled) { null }
            }
            if (cancelled) { host.rollback(s.n); s.state = StepState.CANCELLED; stepChanged(s); return }
            if (verdict == null) {
                host.commit(s.n, s.step.title)
                val after = host.snapshot()
                s.check = passedText(before, after)
                lastReview = (if (ar) "الخطوة ${s.n} عدت: " else "step ${s.n} passed: ") + s.check
                s.state = StepState.DONE; stepChanged(s)
                return
            }
            host.rollback(s.n)
            s.check = verdict
            lastReview = (if (ar) "رفض الخطوة ${s.n} (المحاولة ${s.tries}): " else "refused step ${s.n} (try ${s.tries}): ") + verdict
            feedback = "The reviewer refused try ${s.tries}: $verdict. Fix it."
            s.state = StepState.RUNNING; stepChanged(s)
        }
        s.state = StepState.FAILED; stepChanged(s)
    }

    private fun passedText(before: List<Body>, after: List<Body>): String {
        val dn = after.size - before.size
        val closed = if (ar) "مقفولة" else "closed"
        val bodies = if (ar) "${if (dn >= 0) "+" else ""}$dn جسم" else "${if (dn >= 0) "+" else ""}$dn bod${if (abs(dn) == 1) "y" else "ies"}"
        return "$bodies, $closed"
    }

    /** The worker: exact operations directly, else the model in a fresh conversation for this try. */
    private fun work(s: StepRun, feedback: String): String {
        val ops = s.step.ops
        if (ops.isNotEmpty()) {
            val out = ArrayList<String>()
            for (o in ops) {
                if (cancelled) throw AiTeamScheduler.Cancelled()
                out += when (o) { is AiTeamPlan.Op.Tool -> host.exec(o.call); is AiTeamPlan.Op.Copy -> host.copy(o) }
            }
            return out.joinToString("; ")
        }
        val sc = sched ?: error(if (ar) "الخطوة دي محتاجة النموذج، والنموذج مش جاهز" else "this step needs the model, and no model is loaded")
        val id = "$run-worker-${s.n}-${s.tries}"
        // the chat agent's own turn (run 47704880997: a team-only prompt without the skills made the stage 2 model write its
        // call as answer text): the same system prompt as a one-agent chat request, its skills block, "Bodies ...\nTask: ..."
        val agent = AiAgents.Agent(1, 1, AiPlan.Task(s.step.title, s.step.text, AiAgent.TOOLS.map { it.name },
            AiPlan.Target.Region(0.0, 0.0, 0.0, 2.0e6)), null, id)
        val block = skills(s.step.text)
        sc.open(id, AiAgent.questionSystem(block) ?: (AiAgents.system(agent) + block))
        try {
            val list = bodies?.invoke() ?: bodiesText()
            val first = (if (list.isEmpty()) s.step.text else "$list\nTask: ${s.step.text}") + (if (feedback.isEmpty()) "" else "\n$feedback")
            var ran = 0
            val llm: (String) -> String = { msg ->
                if (cancelled) throw AiTeamScheduler.Cancelled()
                var said = callAsAnswer(sc.send(AiTeamScheduler.Role.WORKER, id, msg))
                // run 47719623858: "Made a flange ..." before any tool call; told in the same conversation (no try used)
                var nudges = 0
                while (ran == 0 && nudges < 2 && AiAgent.validate(said) is AiAgent.Parsed.Answer) {
                    nudges++
                    if (cancelled) throw AiTeamScheduler.Cancelled()
                    said = callAsAnswer(sc.send(AiTeamScheduler.Role.WORKER, id, "Tool error: nothing is built yet (no tool was called). " +
                        "Your next line must be the first tool call, {\"tool\":...}. Answer only after the part is built."))
                }
                said
            }
            val h = object : AiAgent.Host {
                override fun beginChange() {}
                override fun exec(call: AiAgent.Call): String { if (cancelled) throw AiTeamScheduler.Cancelled(); return host.exec(call).also { if (call.changes) ran++ } }
            }
            return when (val o = AiAgent.run(first, llm, h, AiAgent.maxSteps(s.step.text))) {
                is AiAgent.Outcome.Done -> o.answer
                is AiAgent.Outcome.Failed -> error(o.error)
            }
        } finally { sc.close(id) }
    }

    /** {"answer":"createCylinder 80 10 0 0 0"}: a tool call written as answer text (keys in the tool's order, or k=v) becomes
     *  the tool line; anything else is returned as it was. */
    internal fun callAsAnswer(said: String): String {
        val p = AiAgent.validate(said) as? AiAgent.Parsed.Answer ?: return said
        val t = p.text.trim().trim('`').trim()
        val tool = AiAgent.KEYS.keys.sortedByDescending { it.length }.firstOrNull { t.startsWith(it) } ?: return said
        AiAgent.repair(t)?.let { r -> if (AiAgent.validate(r) is AiAgent.Parsed.Tool) return r }
        val keys = AiAgent.KEYS[tool] ?: return said
        val vals = t.removePrefix(tool).trim().split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        if (vals.isEmpty() || vals.size > keys.size) return said
        val o = org.json.JSONObject().put("tool", tool)
        var i = 0
        for (v in vals) {
            val kv = Regex("^([A-Za-z]+)\\s*[=:]\\s*(.+)$").find(v)
            val (k, x) = if (kv != null) kv.groupValues[1] to kv.groupValues[2] else (keys.getOrNull(i++) ?: return said) to v
            o.put(k, x.toDoubleOrNull() ?: return said)
        }
        return if (AiAgent.validate(o.toString()) is AiAgent.Parsed.Tool) o.toString() else said
    }

    /** The reviewer: null = accepted, else why not. */
    internal fun review(s: StepRun, before: List<Body>, after: List<Body>): String? {
        val changed = after.filter { a -> before.none { b -> b.name == a.name && b.box.contentEquals(a.box) && abs(b.volume - a.volume) < 1e-6 } }
        changed.filter { !it.closed || !(it.volume > 0.0) || it.volume.isNaN() }.takeIf { it.isNotEmpty() }?.let { bad ->
            return (if (ar) "مش جسم مقفول: " else "not a closed solid: ") + bad.joinToString { "\"${it.name}\"" } }
        val dn = after.size - before.size
        val e = s.step.expect
        e?.size?.let { want ->
            if (changed.isEmpty()) return if (ar) "الخطوة ما غيرتش حاجة (nothing)" else "the step changed nothing"
            val bb = DoubleArray(6) { i -> if (i < 3) changed.minOf { it.box[i] } else changed.maxOf { it.box[i] } }
            val got = doubleArrayOf(bb[3] - bb[0], bb[4] - bb[1], bb[5] - bb[2])
            if ((0..2).any { abs(got[it] - want[it]) > maxOf(0.5, 0.02 * want[it]) }) {
                val g = got.joinToString(" x ") { r(it) }; val w = want.joinToString(" x ") { r(it) }
                return if (ar) "الشكل مقاسه $g مم والخطوة طالبة $w مم (X x Y x Z)" else "the part is $g mm; the step asks for $w mm (X x Y x Z)"
            }
            if (e.bodies == null && e.volume == null) return null  // the size is checked by code: no model turn
        }
        if (e != null && (e.bodies != null || e.volume != null)) {
            e.bodies?.let { want -> if (dn != want) return if (ar) "المفروض ${sign(want)} جسم، اللي حصل ${sign(dn)}" else "expected ${sign(want)} bodies, got ${sign(dn)}" }
            val want = e.volume ?: copyVolume(s.step.ops, before)
            if (want != null) {
                val got = after.sumOf { it.volume } - before.sumOf { it.volume }
                val tol = maxOf(1.0, 0.03 * abs(want))
                if (abs(got - want) > tol) return if (ar) "الحجم اتغير ${r(got)} mm3 والمفروض ${r(want)} mm3 (volume)" else "the volume changed by ${r(got)} mm3, expected ${r(want)} mm3"
            }
            return null
        }
        if (changed.isEmpty() && dn == 0 && before.size == after.size) return if (ar) "الخطوة ما غيرتش حاجة (nothing)" else "the step changed nothing"
        val sc = sched
        if (sc != null && reviewWithModel) {
            val id = "$run-review-${s.n}-${s.tries}"
            sc.open(id, "You check one CAD step of SolidSketch. Answer with ONE line: {\"ok\":true} or {\"ok\":false,\"why\":\"<short reason>\"}.")
            val ans = try {
                sc.send(AiTeamScheduler.Role.REVIEWER, id, "Step: ${s.step.text}\nBodies before: ${listText(before)}\nBodies after: ${listText(after)}")
            } finally { sc.close(id) }
            val o = try { org.json.JSONObject(ans.substring(ans.indexOf('{'), ans.lastIndexOf('}') + 1)) } catch (x: Exception) { null }
            if (o != null && o.has("ok") && !o.optBoolean("ok", true)) return o.optString("why").ifEmpty { if (ar) "المراجع رفض" else "the reviewer said no" }
        }
        return null
    }

    private fun listText(l: List<Body>) = if (l.isEmpty()) "none" else l.joinToString("; ") { b ->
        "${b.name} ${r(b.box[3] - b.box[0])}x${r(b.box[4] - b.box[1])}x${r(b.box[5] - b.box[2])} vol ${r(b.volume)}" }

    private fun copyVolume(ops: List<AiTeamPlan.Op>, before: List<Body>): Double? {
        var v = 0.0
        for (o in ops) v += when (o) {
            is AiTeamPlan.Op.Copy -> {
                val src = if (o.body.equals("last", true)) before.lastOrNull() else before.firstOrNull { it.name.equals(o.body, true) }
                (src ?: return null).volume * o.n
            }
            is AiTeamPlan.Op.Tool -> AiTeamPlan.addedVolume(listOf(o)) ?: return null
        }
        return v
    }

    private fun sign(n: Int) = if (n >= 0) "+$n" else "$n"
    private fun r(v: Double) = if (abs(v - Math.rint(v)) < 0.05) Math.rint(v).toLong().toString() else "%.1f".format(java.util.Locale.US, v)
}

/** The step marks of the chat (plain text, so the summary reads in any font). */
object AiChatMark {
    fun of(s: AiTeam.StepState) = when (s) {
        AiTeam.StepState.DONE -> "✓"; AiTeam.StepState.FAILED -> "✗"; AiTeam.StepState.SKIPPED -> "↷"
        AiTeam.StepState.CANCELLED -> "–"; AiTeam.StepState.RUNNING, AiTeam.StepState.CHECKING -> "…"; AiTeam.StepState.PENDING -> "○"
    }
}

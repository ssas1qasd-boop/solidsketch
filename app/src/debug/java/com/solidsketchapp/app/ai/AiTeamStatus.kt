package com.solidsketchapp.app.ai

/** AI team (docs/ai/IN-APP-AGENTS.md): the liaison's status, in the three parts of our own operating model
 *  (docs/ai/OPERATING-MODEL.md): the worker, the reviewer, what is waiting on the user. A template (no model), so it is
 *  never stuck behind the model queue. */
object AiTeamStatus {
    const val DEFAULT_MIN = 20

    /** Every [everyMin] minutes (0 = off), counted from the last status ([reported]); [start] = the run's start (ms). */
    class Timer(start: Long, everyMin: Int = DEFAULT_MIN) {
        @Volatile var everyMin = everyMin; private set
        @Volatile private var last = start
        fun due(now: Long): Boolean = everyMin > 0 && now - last >= everyMin * 60_000L
        fun reported(now: Long) { last = now }
        /** The user's interval; the next status [minutes] after now. */
        fun set(minutes: Int, now: Long) { everyMin = minutes.coerceAtLeast(0); last = now }
    }

    data class View(val done: Int, val total: Int, val worker: String, val reviewer: String, val waiting: String, val elapsedMin: Long, val paused: Boolean)

    fun text(v: View, ar: Boolean): String = if (ar) buildString {
        append("📋 تقرير الفريق · خلصنا ${v.done} من ${v.total} · ${v.elapsedMin} دقيقة").append(if (v.paused) " · متوقف مؤقتاً" else "").append('\n')
        append("• العامل: ").append(v.worker.ifEmpty { "فاضي" }).append('\n')
        append("• المراجع: ").append(v.reviewer.ifEmpty { "لسه مراجعش حاجة" }).append('\n')
        append("• مستني منك: ").append(v.waiting.ifEmpty { "ولا حاجة" })
    } else buildString {
        append("📋 Team status · ${v.done} of ${v.total} steps done · ${v.elapsedMin} min").append(if (v.paused) " · paused" else "").append('\n')
        append("• Worker: ").append(v.worker.ifEmpty { "idle" }).append('\n')
        append("• Reviewer: ").append(v.reviewer.ifEmpty { "nothing checked yet" }).append('\n')
        append("• Waiting on you: ").append(v.waiting.ifEmpty { "nothing" })
    }
}

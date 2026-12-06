package com.solidsketchapp.app.ai

/** AI team (docs/ai/IN-APP-AGENTS.md): the roles share ONE model (one Gemma on the phone). One call at a time; waiting calls
 *  are served liaison > reviewer > worker, first come first served within a role. [cancelAll] drops the waiting calls and
 *  stops the one in progress. Plain Kotlin for the JVM tests. */
class AiTeamScheduler(private val model: AiAgents.Model) {
    enum class Role { LIAISON, REVIEWER, WORKER }

    class Cancelled : RuntimeException("cancelled")

    private class Ticket(val role: Role, val seq: Long)

    private val lock = Object()
    private val queue = ArrayList<Ticket>()
    private var seq = 0L
    private var busy: String? = null
    @Volatile private var cancelled = false
    /** The roles in the order they got the model (tests, trace). */
    val order: MutableList<Role> = java.util.Collections.synchronizedList(ArrayList())

    /** Calls waiting for the model now. */
    fun waiting(): Int = synchronized(lock) { queue.size }

    fun open(id: String, system: String) { if (cancelled) throw Cancelled(); model.open(id, system) }
    fun close(id: String) { try { model.close(id) } catch (t: Throwable) { } }

    /** One model turn of conversation [id] for [role]; blocks until its turn. */
    fun send(role: Role, id: String, text: String): String {
        val me: Ticket
        synchronized(lock) {
            if (cancelled) throw Cancelled()
            me = Ticket(role, seq++); queue.add(me)
            try {
                while (true) {
                    if (cancelled) throw Cancelled()
                    val head = queue.minWith(compareBy<Ticket>({ it.role.ordinal }, { it.seq }))
                    if (busy == null && head === me) break
                    lock.wait(200)
                }
            } finally { queue.remove(me) }
            busy = id; order.add(role)
        }
        try { return model.send(id, text) }
        finally { synchronized(lock) { busy = null; lock.notifyAll() } }
    }

    /** Drops every waiting call and stops the answer being written; later calls throw [Cancelled]. */
    fun cancelAll() {
        val now: String?
        synchronized(lock) { cancelled = true; now = busy; lock.notifyAll() }
        if (now != null) try { model.cancel(now) } catch (t: Throwable) { }
    }
}

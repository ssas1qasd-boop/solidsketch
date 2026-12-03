package com.solidsketchapp.app.ai

import java.util.concurrent.CountDownLatch
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** AI engine (owner 2026-12-03): ONE model copy decodes MANY agents at the same time. Each agent ("session") owns one
 *  llama.cpp sequence (its own context in the KV cache); one decode thread puts the next token of every agent that is
 *  writing, and chunks of the prompts of agents that just got a message, into the SAME decode step. Agents join and leave
 *  between steps. Plain Kotlin over [Backend], so the JVM tests run it with a fake model.
 *
 *  Gemma 4 turns (the GGUF's chat template, llama.cpp models/templates/google-gemma-4-31B-it.jinja, thinking off):
 *  `<bos><|turn>system\n{system}<turn|>\n<|turn>user\n{text}<turn|>\n<|turn>model\n<|channel>thought\n<channel|>{answer}<turn|>\n...`
 *  Only the new text of each turn is fed (the earlier turns stay in the cache). */
class AiBatch(private val b: Backend, val nSeq: Int, val nCtx: Int, val nBatch: Int, private val maxNewDefault: Int = 768) {
    interface Backend {
        fun tokenize(text: String): IntArray
        /** One step: row i = token tok[i] at pos[i] of sequence seq[i]; logits where want[i]. 0 = ok. */
        fun decode(tok: IntArray, pos: IntArray, seq: IntArray, want: BooleanArray): Int
        /** The next token after row [row] of the last step (greedy). */
        fun argmax(row: Int): Int
        fun isEog(t: Int): Boolean
        fun piece(t: Int): ByteArray
        /** Forget sequence [seq] from position [p0] on. */
        fun seqRm(seq: Int, p0: Int): Boolean
    }

    /** What happened, for the benchmark and the trace. */
    class Stats {
        @Volatile var steps = 0L; @Volatile var rowsIn = 0L; @Volatile var tokensOut = 0L; @Volatile var decodeNs = 0L
        @Volatile var maxRows = 0; @Volatile var maxWriting = 0
    }

    class Answer(val text: String, val tokens: Int, val firstTokenMs: Long, val ms: Long, val error: String? = null)

    private class Session(val id: String, val slot: Int) {
        var pos = 0
        var pendingText = StringBuilder()
        var pending = IntArray(0); var pendingAt = 0
        var writing = false
        var lastTok = -1
        var out = java.io.ByteArrayOutputStream()
        var nNew = 0; var maxNew = 0
        var latch: CountDownLatch? = null
        var answer: Answer? = null
        @Volatile var cancel = false
        var t0 = 0L; var tFirst = 0L
        var turns = 0
    }

    val stats = Stats()
    private val lock = ReentrantLock()
    private val work = lock.newCondition()
    private val freed = lock.newCondition()
    private val sessions = LinkedHashMap<String, Session>()
    private val free = ArrayDeque((0 until nSeq).toList())
    /** Slots of closed sessions: the decode thread clears them (the model is only touched there), then frees them. */
    private val closing = ArrayList<Int>()
    @Volatile private var running = true
    private val thread = Thread(::loop, "ai-decode").also { it.isDaemon = true; it.start() }

    /** A sequence of its own for [id]; waits while all [nSeq] are taken. */
    fun open(id: String, system: String) {
        lock.withLock {
            close0(id)
            while (free.isEmpty()) freed.await()
            val s = Session(id, free.removeFirst())
            s.pendingText.append("<bos><|turn>system\n").append(system.trim()).append("<turn|>\n")
            sessions[id] = s
        }
    }

    /** One turn of [id]'s conversation; blocks until its answer is written (or cancelled: the text so far). */
    fun send(id: String, text: String, maxNew: Int = maxNewDefault): Answer {
        val l = CountDownLatch(1)
        lock.withLock {
            val s = sessions[id] ?: return Answer("", 0, 0, 0, "no session $id")
            if (s.turns > 0) s.pendingText.append("<turn|>\n")  // the end of the model's last turn (its EOG was not fed)
            s.pendingText.append("<|turn>user\n").append(text.trim()).append("<turn|>\n<|turn>model\n<|channel>thought\n<channel|>")
            s.turns++
            s.out = java.io.ByteArrayOutputStream(); s.nNew = 0; s.maxNew = maxNew; s.cancel = false
            s.latch = l; s.answer = null; s.t0 = System.nanoTime(); s.tFirst = 0
            work.signalAll()
        }
        l.await()
        return lock.withLock { sessions[id]?.answer } ?: Answer("", 0, 0, 0, "session $id closed")
    }

    /** Stops [id]'s answer at the next step (its text so far is the answer). */
    fun cancel(id: String) { lock.withLock { sessions[id]?.cancel = true; work.signalAll() } }

    /** Frees [id]'s sequence. */
    fun close(id: String) { lock.withLock { close0(id) } }

    private fun close0(id: String) {
        val s = sessions.remove(id) ?: return
        s.answer = s.answer ?: Answer("", 0, 0, 0, "closed"); s.latch?.countDown()
        closing.add(s.slot); work.signalAll()
    }

    fun shutdown() { running = false; lock.withLock { work.signalAll() }; thread.join(2000) }

    /** Sessions writing now (for the UI and the trace). */
    fun writing(): Int = lock.withLock { sessions.values.count { it.latch != null } }

    private fun finish(s: Session, error: String? = null) {
        val now = System.nanoTime()
        s.answer = Answer(String(s.out.toByteArray(), Charsets.UTF_8), s.nNew,
            if (s.tFirst == 0L) 0 else (s.tFirst - s.t0) / 1_000_000, (now - s.t0) / 1_000_000, error)
        s.writing = false
        val l = s.latch; s.latch = null; l?.countDown()
    }

    private fun loop() {
        val tok = IntArray(nBatch); val pos = IntArray(nBatch); val seq = IntArray(nBatch); val want = BooleanArray(nBatch)
        val rowOf = arrayOfNulls<Session>(nBatch)
        while (running) {
            var n = 0
            lock.withLock {
                while (running && closing.isEmpty() && sessions.values.none { it.latch != null }) work.await()
                if (!running) return
                for (slot in closing) { b.seqRm(slot, 0); free.addLast(slot) }
                if (closing.isNotEmpty()) { closing.clear(); freed.signalAll() }
                // cancelled answers end here
                for (s in sessions.values) if (s.latch != null && s.cancel) { s.pendingText.setLength(0); s.pending = IntArray(0); finish(s, "cancelled") }
                // new text to tokens (the decode thread is the only one that touches the model)
                for (s in sessions.values) if (s.pendingText.isNotEmpty()) {
                    val t = b.tokenize(s.pendingText.toString()); s.pendingText.setLength(0)
                    s.pending = s.pending + t
                    if (s.pos + s.pending.size + 16 > nCtx) { s.pending = IntArray(0); finish(s, "the agent's context is full ($nCtx tokens)") }
                }
                // writers first: one token each (all agents in the same step), then prompt chunks
                for (s in sessions.values) if (s.latch != null && s.writing && n < nBatch) {
                    tok[n] = s.lastTok; pos[n] = s.pos; seq[n] = s.slot; want[n] = true; rowOf[n] = s; n++
                }
                for (s in sessions.values) if (s.latch != null && !s.writing && s.pendingAt < s.pending.size && n < nBatch) {
                    var k = 0
                    while (s.pendingAt < s.pending.size && n < nBatch) {
                        tok[n] = s.pending[s.pendingAt]; pos[n] = s.pos + k; seq[n] = s.slot
                        s.pendingAt++; k++
                        want[n] = s.pendingAt == s.pending.size; rowOf[n] = if (want[n]) s else null; n++
                    }
                }
            }
            if (n == 0) continue
            val t0 = System.nanoTime()
            val rc = b.decode(tok.copyOf(n), pos.copyOf(n), seq.copyOf(n), want.copyOf(n))
            val dt = System.nanoTime() - t0
            lock.withLock {
                stats.steps++; stats.rowsIn += n; stats.decodeNs += dt; stats.maxRows = maxOf(stats.maxRows, n)
                // positions move on for the prompt rows fed
                val fed = HashMap<Session, Int>()
                val bySlot = sessions.values.associateBy { it.slot }
                for (i in 0 until n) { val s = bySlot[seq[i]] ?: continue; fed[s] = (fed[s] ?: 0) + 1 }
                if (rc != 0) {
                    for (s in fed.keys) { b.seqRm(s.slot, s.pos); s.pending = IntArray(0); s.pendingAt = 0; finish(s, "decode failed ($rc)") }
                    return@withLock
                }
                for ((s, k) in fed) {
                    s.pos += k
                    if (s.pendingAt > 0) { s.pending = s.pending.copyOfRange(s.pendingAt, s.pending.size); s.pendingAt = 0 }
                }
                var writers = 0
                for (i in 0 until n) {
                    val s = rowOf[i] ?: continue
                    if (!want[i] || s.latch == null) continue
                    val t = b.argmax(i)
                    if (s.tFirst == 0L) s.tFirst = System.nanoTime()
                    if (b.isEog(t) || s.cancel || s.nNew >= s.maxNew || s.pos + 2 >= nCtx) { finish(s, if (s.cancel) "cancelled" else null); continue }
                    s.out.write(b.piece(t)); s.nNew++; stats.tokensOut++
                    s.lastTok = t; s.writing = true; writers++
                }
                stats.maxWriting = maxOf(stats.maxWriting, writers)
            }
        }
    }
}

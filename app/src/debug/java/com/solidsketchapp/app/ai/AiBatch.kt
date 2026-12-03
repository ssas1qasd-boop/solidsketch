package com.solidsketchapp.app.ai

import java.util.concurrent.CountDownLatch
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** AI engine (owner 2026-12-03): ONE model copy decodes MANY agents at the same time. Each agent ("session") owns one
 *  llama.cpp sequence (its own context in the KV cache); one decode thread puts the next token of every agent that is
 *  writing, and chunks of the prompts of agents that just got a message, into the SAME decode step. Agents join and leave
 *  between steps. Plain Kotlin over [Backend], so the JVM tests run it with a fake model.
 *
 *  Qwen3-VL turns (ChatML, the GGUF's chat template; [CHATML] checks it):
 *  `<|im_start|>system\n{system}<|im_end|>\n<|im_start|>user\n{text}<|im_end|>\n<|im_start|>assistant\n{answer}<|im_end|>\n...`
 *  Only the new text of each turn is fed (the earlier turns stay in the cache).
 *
 *  Owner 2026-12-03 (Qwen3-VL-4B, 144 KiB of cache per token): all sequences share ONE pool of [nCtx] cells. A system
 *  prompt that starts with [shared] is computed once (in sequence [nSeq]) and copied to each agent ([Backend.seqCp]: shared
 *  cells, no extra memory). When the pool is full, the agent holding the most cells ends with [OUT_OF_ROOM] and the others
 *  go on. Each answer can have a grammar of its own ([Backend.grammar]) and one picture ([Image], only in its sequence). */
class AiBatch(private val b: Backend, val nSeq: Int, val nCtx: Int, val nBatch: Int, private val maxNewDefault: Int = 768,
              private val shared: String? = null) {
    companion object {
        const val OUT_OF_ROOM = "out of room for this many agents"
        /** The GGUF's template must be ChatML (Qwen): these are the turn marks written here. */
        fun isChatMl(template: String) = template.contains("<|im_start|>") && template.contains("<|im_end|>")
        private const val SYS = "<|im_start|>system\n"
    }

    /** A picture for one turn: RGB bytes, [nx] x [ny] (made at most 512 px on the long side by the caller). */
    class Image(val rgb: ByteArray, val nx: Int, val ny: Int)

    interface Backend {
        fun tokenize(text: String): IntArray
        /** One step: row i = token tok[i] at pos[i] of sequence seq[i]; logits where want[i]. 0 = ok. */
        fun decode(tok: IntArray, pos: IntArray, seq: IntArray, want: BooleanArray): Int
        /** The next token of sequence [seq] after row [row] of the last step (-1 = the last logits), through its grammar
         *  if it has one, else greedy. -2 = the grammar allowed nothing. */
        fun sample(row: Int, seq: Int): Int
        fun isEog(t: Int): Boolean
        fun piece(t: Int): ByteArray
        /** Forget sequence [seq] from position [p0] on. */
        fun seqRm(seq: Int, p0: Int): Boolean
        /** Copies sequence [src]'s cells to [dst] (shared, no extra memory). */
        fun seqCp(src: Int, dst: Int) {}
        /** A GBNF grammar for [seq]'s next answer ("" = none); false = it could not be made. */
        fun grammar(seq: Int, gbnf: String): Boolean = gbnf.isEmpty()
        /** Feeds [text] with one picture (at [marker]) into [seq] from [pos]; the next position, or < 0. */
        fun image(seq: Int, pos: Int, text: String, rgb: ByteArray, nx: Int, ny: Int): Int = -102
        val marker: String get() = "<__media__>"
    }

    /** What happened, for the benchmark and the trace. */
    class Stats {
        @Volatile var steps = 0L; @Volatile var rowsIn = 0L; @Volatile var tokensOut = 0L; @Volatile var decodeNs = 0L
        @Volatile var maxRows = 0; @Volatile var maxWriting = 0
        @Volatile var prefixTokens = 0; @Volatile var prefixCopies = 0; @Volatile var outOfRoom = 0
        @Volatile var grammarOn = 0; @Volatile var grammarOff = 0; @Volatile var images = 0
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
        var usePrefix = false
        var grammar: String? = null; var grammarSet = true
        var image: Image? = null
    }

    val stats = Stats()
    private val lock = ReentrantLock()
    private val work = lock.newCondition()
    private val freed = lock.newCondition()
    private val sessions = LinkedHashMap<String, Session>()
    private val free = ArrayDeque((0 until nSeq).toList())
    /** Slots of closed sessions: the decode thread clears them (the model is only touched there), then frees them. */
    private val closing = ArrayList<Int>()
    /** Tokens of the shared system prompt held in sequence [nSeq] (-1 = not yet, -2 = failed: each agent feeds its own). */
    private var prefixLen = -1
    /** Grammar state of the last answers, for the model line ("grammar on" / "grammar off"). */
    @Volatile var grammarOk: Boolean? = null; private set
    @Volatile private var running = true
    private val thread = Thread(::loop, "ai-decode").also { it.isDaemon = true; it.start() }

    /** A sequence of its own for [id]; waits while all [nSeq] are taken. */
    fun open(id: String, system: String) {
        lock.withLock {
            close0(id)
            while (free.isEmpty()) freed.await()
            val s = Session(id, free.removeFirst())
            if (shared != null && prefixLen != -2 && system.startsWith(shared)) {
                s.usePrefix = true
                s.pendingText.append(system.substring(shared.length).trimEnd()).append("<|im_end|>\n")
            } else s.pendingText.append(SYS).append(system.trim()).append("<|im_end|>\n")
            sessions[id] = s
        }
    }

    /** One turn of [id]'s conversation; blocks until its answer is written (or cancelled: the text so far). */
    fun send(id: String, text: String, maxNew: Int = maxNewDefault, grammar: String? = null, image: Image? = null): Answer {
        val l = CountDownLatch(1)
        lock.withLock {
            val s = sessions[id] ?: return Answer("", 0, 0, 0, "no session $id")
            if (s.turns > 0) s.pendingText.append("<|im_end|>\n")  // the end of the model's last turn (its EOG was not fed)
            s.pendingText.append("<|im_start|>user\n")
            if (image != null) s.pendingText.append(b.marker).append('\n')
            s.pendingText.append(text.trim()).append("<|im_end|>\n<|im_start|>assistant\n")
            s.grammar = grammar; s.grammarSet = false; s.image = image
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

    /** Feeds the shared system prompt once into sequence [nSeq] (decode thread, under the lock). */
    private fun prefix(): Boolean {
        if (prefixLen >= 0) return true
        if (prefixLen == -2 || shared == null) return false
        val t = b.tokenize(SYS + shared)
        var at = 0
        while (at < t.size) {
            val k = minOf(nBatch, t.size - at)
            val rc = b.decode(t.copyOfRange(at, at + k), IntArray(k) { at + it }, IntArray(k) { nSeq }, BooleanArray(k))
            if (rc != 0) { b.seqRm(nSeq, 0); prefixLen = -2; return false }
            at += k
        }
        prefixLen = t.size; stats.prefixTokens = t.size
        return true
    }

    /** Takes the sampled token [t] for [s]; true when [s] goes on writing. */
    private fun take(s: Session, t: Int): Boolean {
        if (t < 0) { finish(s, if (t == -2) "the grammar allowed no token" else "no token ($t)"); return false }
        if (s.tFirst == 0L) s.tFirst = System.nanoTime()
        if (b.isEog(t) || s.cancel || s.nNew >= s.maxNew || s.pos + 2 >= nCtx) { finish(s, if (s.cancel) "cancelled" else null); return false }
        s.out.write(b.piece(t)); s.nNew++; stats.tokensOut++
        s.lastTok = t; s.writing = true
        return true
    }

    private fun loop() {
        val tok = IntArray(nBatch); val pos = IntArray(nBatch); val seq = IntArray(nBatch); val want = BooleanArray(nBatch)
        val rowOf = arrayOfNulls<Session>(nBatch)
        while (running) {
            var n = 0
            lock.withLock {
                while (running && closing.isEmpty() && sessions.values.none { it.latch != null }) work.await()
                if (!running) return
                for (slot in closing) { b.seqRm(slot, 0); b.grammar(slot, ""); free.addLast(slot) }
                if (closing.isNotEmpty()) { closing.clear(); freed.signalAll() }
                // cancelled answers end here
                for (s in sessions.values) if (s.latch != null && s.cancel) { s.pendingText.setLength(0); s.pending = IntArray(0); finish(s, "cancelled") }
                // the shared system prompt: computed once, copied into each new agent's sequence
                for (s in sessions.values) if (s.usePrefix && s.latch != null) {
                    s.usePrefix = false
                    if (prefix()) { b.seqCp(nSeq, s.slot); s.pos = prefixLen; stats.prefixCopies++ }
                    else s.pendingText.insert(0, SYS + shared)
                }
                // this answer's grammar (the dictionary's GBNF for agents; none for the planner)
                for (s in sessions.values) if (s.latch != null && !s.grammarSet) {
                    s.grammarSet = true
                    val ok = b.grammar(s.slot, s.grammar ?: "")
                    if (s.grammar != null) { grammarOk = ok; if (ok) stats.grammarOn++ else stats.grammarOff++ }
                }
                // a turn with a picture: fed on its own (only into this sequence), then its first token is taken here
                for (s in sessions.values) if (s.latch != null && s.image != null && s.pending.isEmpty()) {
                    val im = s.image!!; s.image = null
                    val np = b.image(s.slot, s.pos, s.pendingText.toString(), im.rgb, im.nx, im.ny); s.pendingText.setLength(0)
                    if (np < 0) { finish(s, "the picture could not be read ($np)"); continue }
                    s.pos = np; stats.images++
                    take(s, b.sample(-1, s.slot))
                }
                // new text to tokens (the decode thread is the only one that touches the model)
                for (s in sessions.values) if (s.pendingText.isNotEmpty() && s.image == null) {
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
                        want[n] = s.pendingAt == s.pending.size && s.image == null  // a picture turn samples after its picture
                        rowOf[n] = if (want[n]) s else null; n++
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
                if (rc == 1 && fed.isNotEmpty()) {
                    // the shared pool is full: the agent holding the most cells ends, the others try the same step again
                    val victim = sessions.values.filter { it.latch != null }.maxByOrNull { it.pos } ?: fed.keys.first()
                    for (s in fed.keys) { b.seqRm(s.slot, s.pos); s.pendingAt = 0 }
                    victim.pending = IntArray(0); b.seqRm(victim.slot, 0); stats.outOfRoom++
                    finish(victim, OUT_OF_ROOM)
                    return@withLock
                }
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
                    if (take(s, b.sample(i, s.slot))) writers++
                }
                stats.maxWriting = maxOf(stats.maxWriting, writers)
            }
        }
    }
}

package com.solidsketchapp.app.ai

import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/** Gemma 4's real token count of a text (owner 2026-12-18 "خليه يقيس بالحقيقي"): the window checks (fitSystem, the skills
 *  budget, the guide prompt, a turn before it is sent) count tokens the way the model does, not the old estimate, which
 *  said about 1.5x the real count and made the app refuse skills that fit.
 *
 *  The table is assets/ai/gemma4-tokens.bin.gz, made by tools/ai_gemma_tokens.py from Google's official
 *  tokenizer_gemma4.model: its BPE pieces in id order (each score is one below the one before, so the order is the merge
 *  priority) and its user-defined pieces (<|turn>, <turn|>, "\n", HTML tags ...: matched whole, one token each).
 *  The count is SentencePiece's BPE: spaces become ▁, the text splits into user-defined pieces and single characters,
 *  the adjacent pair whose join is the highest piece is merged (the leftmost on a tie) until none is a piece; a symbol
 *  that is no piece takes one byte token per UTF-8 byte. Checked against sentencepiece on every skill, the prompts and
 *  the stage 6 requests (AiTokensTest). Until the table loads (or if it cannot), [count] is the old estimate. */
object AiTokens {
    class Table internal constructor(val rank: HashMap<String, Int>, val user: HashSet<String>, val userMax: Int, val userFirst: Set<Char>)

    @Volatile private var table: Table? = null
    @Volatile private var tried = false
    /** Where the table is read from: the app sets its assets ([init]); the JVM tests and the stage 6 recorder read the repo's file. */
    @Volatile private var source: (() -> InputStream)? = {
        File(System.getProperty("ss.root") ?: "..", "app/src/debug/assets/ai/$ASSET").inputStream()
    }
    const val ASSET = "gemma4-tokens.bin.gz"
    private val cache = ConcurrentHashMap<String, Int>()

    /** The app: read the table from its assets (on the first count, not here). */
    fun init(ctx: android.content.Context) {
        if (table != null || fromAssets) return
        val app = ctx.applicationContext ?: ctx
        synchronized(this) { if (!fromAssets) { source = { app.assets.open("ai/$ASSET") }; fromAssets = true; tried = false } }
    }
    @Volatile private var fromAssets = false

    /** True when counts are the model's (the table is loaded). */
    val measured: Boolean get() = tableOrNull() != null

    /** Gemma 4 tokens of [text] (no BOS, no chat markers); the estimate when there is no table. */
    fun count(text: String): Int {
        val t = tableOrNull() ?: return AiSkills.approxTokens(text)
        if (text.length < 64) return count(t, text)
        cache[text]?.let { return it }
        val n = count(t, text)
        if (cache.size > 256) cache.clear()
        cache[text] = n
        return n
    }

    /** Tests and the stage 6 comparison: run [block] with no table, so every count is the old estimate (the behaviour before
     *  2026-12-18), then put the table back. */
    internal fun <T> withoutTable(block: () -> T): T = synchronized(this) {
        tableOrNull()
        val keep = table; table = null; tried = true; cache.clear()
        try { block() } finally { table = keep; cache.clear() }
    }

    private fun tableOrNull(): Table? {
        table?.let { return it }
        if (tried) return null
        synchronized(this) {
            if (table == null && !tried) {
                tried = true
                table = try { source?.invoke()?.use { read(it) } } catch (t: Throwable) { null }
            }
        }
        return table
    }

    /** Reads the table file (gzip: "G4T1", n pieces, m user-defined pieces; each a varint length + UTF-8). */
    fun read(gz: InputStream): Table {
        val d = DataInputStream(GZIPInputStream(gz, 1 shl 16).buffered(1 shl 16))
        fun varint(): Int { var r = 0; var s = 0; while (true) { val b = d.readUnsignedByte(); r = r or ((b and 127) shl s); if (b < 128) return r; s += 7 } }
        fun str(): String { val b = ByteArray(varint()); d.readFully(b); return String(b, Charsets.UTF_8) }
        val magic = ByteArray(4); d.readFully(magic)
        require(String(magic, Charsets.US_ASCII) == "G4T1") { "not a Gemma 4 token table" }
        val n = varint(); val rank = HashMap<String, Int>(n * 4 / 3 + 1)
        for (i in 0 until n) rank[str()] = i
        val m = varint(); val user = HashSet<String>(m * 4 / 3 + 1)
        for (i in 0 until m) user.add(str())
        return Table(rank, user, user.maxOf { it.length }, user.mapNotNull { it.firstOrNull() }.toSet())
    }

    fun count(t: Table, text: String): Int {
        if (text.isEmpty()) return 0
        val s = text.replace(' ', '\u2581')
        // symbols: user-defined pieces (longest first) and single characters (a surrogate pair is one character)
        val sym = ArrayList<String>(s.length); val fixed = ArrayList<Boolean>(s.length)
        var i = 0
        while (i < s.length) {
            var len = 0
            if (s[i] in t.userFirst) for (l in minOf(t.userMax, s.length - i) downTo 1) if (s.substring(i, i + l) in t.user) { len = l; break }
            if (len > 0) { sym.add(s.substring(i, i + len)); fixed.add(true); i += len; continue }
            val c = if (Character.isHighSurrogate(s[i]) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1])) 2 else 1
            sym.add(s.substring(i, i + c)); fixed.add(false); i += c
        }
        val n = sym.size
        val prev = IntArray(n) { it - 1 }; val next = IntArray(n) { it + 1 }; val alive = BooleanArray(n) { true }
        class Cand(val rank: Int, val l: Int, val r: Int, val joined: String)
        val q = PriorityQueue<Cand>(maxOf(1, n), compareBy<Cand>({ it.rank }, { it.l }))
        fun add(l: Int, r: Int) {
            if (l < 0 || r >= n || fixed[l] || fixed[r]) return
            val j = sym[l] + sym[r]; val k = t.rank[j] ?: return
            q.add(Cand(k, l, r, j))
        }
        for (k in 0 until n - 1) add(k, k + 1)
        while (q.isNotEmpty()) {
            val p = q.poll()
            if (!alive[p.l] || !alive[p.r] || next[p.l] != p.r || sym[p.l] + sym[p.r] != p.joined) continue
            sym[p.l] = p.joined; alive[p.r] = false; next[p.l] = next[p.r]
            if (next[p.r] < n) prev[next[p.r]] = p.l
            add(prev[p.l], p.l); add(p.l, next[p.l])
        }
        var c = 0
        for (k in 0 until n) if (alive[k]) c += if (fixed[k] || t.rank.containsKey(sym[k])) 1 else sym[k].toByteArray(Charsets.UTF_8).size
        return c
    }
}

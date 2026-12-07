package com.solidsketchapp.app.ai

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.ResponseFormat
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** AI-0: Gemma 4 E2B on the Qualcomm NPU, in its own process (:ai, debug manifest). A failed NPU set-up can end in a native
 *  abort (LiteRT-LM #2226); then only this process dies and the Editor shows why. The backend is NPU, chosen once per
 *  process, with no fallback to the GPU or the CPU. */
@OptIn(com.google.ai.edge.litertlm.ExperimentalApi::class)
class AiService : Service() {
    companion object {
        const val MODEL = "/sdcard/Download/gemma-4-E2B-it_qualcomm_sm8750.litertlm"
        const val LOAD = 1; const val SEND = 2; const val RESTART = 3
        /** AI agents: one conversation per agent ("session"): OPEN (session, system), CLOSE, CANCEL; SEND with "session". */
        const val OPEN = 4; const val CLOSE = 5; const val CANCEL = 6
        const val STATE = 10; const val TOKEN = 11; const val DONE = 12; const val ERROR = 13; const val OPENED = 14
    }

    private val worker = Executors.newSingleThreadExecutor()
    private var engine: Engine? = null
    private var conv: Conversation? = null
    @Volatile private var state = "idle"  // idle, loading, ready, failed
    @Volatile private var error = ""
    @Volatile private var loadMs = 0L
    @Volatile private var delegate: String? = null
    @Volatile private var fileProblem = false
    @Volatile private var diag = ""
    @Volatile private var progress = -1
    @Volatile private var modelInfo = ""
    /** The model is packed in the APK (no file access needed), and it accepts pictures (LiteRT-LM's input modalities). */
    @Volatile private var packedModel = false
    @Volatile private var vision = false
    private val waiting = mutableListOf<Messenger>()
    // ---- AI agents: one conversation per agent on the one engine ("native"), or one at a time re-made from the agent's
    // own history ("swap") when the engine cannot hold a second one ----
    private val convs = HashMap<String, Conversation>()
    private val book = AiSessionBook()
    @Volatile private var sessionMode = "native"
    private var live: String? = null  // swap: whose conversation is made now
    @Volatile private var current: Conversation? = null  // the conversation writing an answer now (CANCEL)

    private val messenger = Messenger(Handler(Looper.getMainLooper()) { m -> handle(m); true })
    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun reply(to: Messenger?, what: Int, b: Bundle) {
        try { to?.send(Message.obtain(null, what).also { it.data = b }) } catch (e: Exception) { /* the Editor went away */ }
    }

    private fun stateBundle() = Bundle().apply {
        putString("state", state); putString("error", error); putLong("loadMs", loadMs); putString("backend", "NPU")
        putString("delegate", delegate)
        putString("diag", diag); putString("libset", AiNpuSets.current(this@AiService))
        putInt("progress", progress); putString("model", modelInfo)
        putBoolean("packed", packedModel); putBoolean("vision", vision); putInt("ctx", ctxTokens)
    }

    private fun handle(m: Message) {
        val to = m.replyTo
        when (m.what) {
            LOAD -> {
                // a missing model or permission can be fixed and retried; an engine failure stays (one backend per process)
                if (state == "failed" && fileProblem) state = "idle"
                if (state == "idle") { state = "loading"; worker.execute { load() } }
                if (state == "loading" || state == "copying") synchronized(waiting) { waiting.add(to) }
                reply(to, STATE, stateBundle())
            }
            // AI-0b: a new library set takes a new process (one backend per process)
            RESTART -> android.os.Process.killProcess(android.os.Process.myPid())
            SEND -> {
                val text = m.data.getString("text") ?: ""
                val sid = m.data.getString("session")
                val img = m.data.getString("image")
                worker.execute { if (sid == null) send(text, to) else sendTo(sid, text, to, img) }
            }
            OPEN -> { val sid = m.data.getString("session") ?: ""; val sys = m.data.getString("system") ?: ""
                if (m.data.getBoolean("warm")) warmSessions += sid else warmSessions -= sid
                worker.execute { open(sid, sys, to) } }
            CLOSE -> { val sid = m.data.getString("session") ?: ""; worker.execute { closeSession(sid) } }
            CANCEL -> try { current?.cancelProcess() } catch (t: Throwable) { }
        }
    }

    /** The model's context in tokens (ModelInfo.maxContextTokens), -1 if unknown. */
    @Volatile private var ctxTokens = -1

    private fun load() {
        val t0 = SystemClock.elapsedRealtime()
        try {
            // AI-0d: the model packed in the APK (joined into files/model, sha256-checked once); else the Download folder
            val packed = AiModel.inApk(this)
            packedModel = packed != null
            val path = if (packed != null) {
                if (!AiModel.ready(this, packed)) { state = "copying"; tell() }
                val p = AiModel.ensure(this, packed) { done, total ->
                    val pc = (done * 100 / total).toInt()
                    if (pc != progress) { progress = pc; tell() }
                }
                state = "loading"; progress = -1; tell()
                modelInfo = "model: in the APK (${packed.parts.size} parts), unpacked to $p, sha256 ${packed.sha.take(12)}… checked"
                p
            } else {
                modelInfo = "model: $MODEL (not in the APK)"
                MODEL
            }
            val f = File(path)
            fileProblem = true
            if (!f.exists()) error("Model not found: $path")
            if (!f.canRead()) error("Cannot read $path (permission denied): allow \"All files access\" for SolidSketch")
            fileProblem = false
            // AI-0d: a file that is not LiteRT-LM makes litertlm 0.20's JNI throw a message with raw bytes, which aborts
            // the whole process ("input is not valid Modified UTF-8"); check the magic first and say it plainly
            val magic = ByteArray(8).also { b -> f.inputStream().use { it.read(b) } }
            if (String(magic, Charsets.ISO_8859_1) != "LITERTLM")
                error("$path is not a LiteRT-LM model (header ${magic.joinToString(" ") { "%02x".format(it) }}, expected LITERTLM)")
            ExperimentalFlags.enableConversationConstrainedDecoding = true  // point 10b: the agents' grammar
            ExperimentalFlags.enableBenchmark = true
            // the emulator has no NPU: there (only there) the CPU backend loads a CPU build, so this load path, the encoder
            // choice included, is checked in CI (scripts/emulator_check.sh plan npu-audio); phones stay NPU only
            val onEmulator = android.os.Build.HARDWARE in setOf("ranchu", "goldfish")
            val set = AiNpuSets.current(this)
            val lib = if (onEmulator) "" else AiNpuSets.prepare(this, set)
            // owner 2026-12-07: the model's own inputs decide the encoder backends ("tf_lite_audio_encoder_hw not found":
            // our file has a vision encoder and no audio encoder); read BEFORE the engine is built (AiBackends)
            val need = try { com.google.ai.edge.litertlm.ModelInfo.from(path).use { AiBackends.need(it.inputModalities()) } }
                catch (t: Throwable) { android.util.Log.w("SsAi", "model inputs not readable: $t"); AiBackends.Need(vision = false, audio = false) }
            android.util.Log.i("SsAi", "loading ${f.length()} bytes on ${if (onEmulator) "CPU (emulator)" else "NPU"}, library set $set, dir $lib, encoders: vision ${need.vision}, audio ${need.audio}")
            val e = Engine(EngineConfig(modelPath = path, backend = if (onEmulator) Backend.CPU() else Backend.NPU(nativeLibraryDir = lib),
                visionBackend = if (need.vision) Backend.CPU() else null, audioBackend = if (need.audio) Backend.CPU() else null, cacheDir = cacheDir.path))
            e.initialize()
            engine = e
            conv = e.createConversation(ConversationConfig(systemInstruction = Contents.of(AiAgent.SYSTEM_PROMPT), samplerConfig = sampler(AiAgent.SYSTEM_PROMPT)))  // AI-1: all tools
            vision = need.vision
            // SKILLS-LOOP 1.2: the real context of this model file (the skills block must fit in it with the turns)
            ctxTokens = try { com.google.ai.edge.litertlm.ModelInfo.from(path).use { it.maxContextTokens() } } catch (t: Throwable) { -1 }
            android.util.Log.i("SsAi", "model context: $ctxTokens tokens")
            android.util.Log.i("SsAi", "model input: vision $vision")
            loadMs = SystemClock.elapsedRealtime() - t0
            delegate = delegateLine()
            diag = diagnostics()
            state = "ready"
        } catch (t: Throwable) {
            loadMs = SystemClock.elapsedRealtime() - t0
            error = describe(t)
            android.util.Log.e("SsAi", "NPU load failed: $error", t)
            diag = diagnostics()
            state = "failed"
        }
        val ws = synchronized(waiting) { waiting.toList().also { waiting.clear() } }
        for (w in ws) reply(w, STATE, stateBundle())
    }

    /** The state to every Editor waiting for the load (the copy progress). */
    private fun tell() {
        val ws = synchronized(waiting) { waiting.toList() }
        for (w in ws) reply(w, STATE, stateBundle())
    }

    private fun send(text: String, to: Messenger?) {
        val c = conv ?: run { reply(to, ERROR, Bundle().apply { putString("error", if (state == "failed") error else "The model is not loaded yet") }); return }
        val done = CountDownLatch(1)
        val all = StringBuilder()
        c.sendMessageAsync(text, object : MessageCallback {
            override fun onMessage(message: com.google.ai.edge.litertlm.Message) {
                val chunk = message.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                all.append(chunk)
                reply(to, TOKEN, Bundle().apply { putString("text", chunk) })
            }
            override fun onDone() {
                val b = try { c.getBenchmarkInfo() } catch (e: Throwable) { null }
                reply(to, DONE, Bundle().apply {
                    putString("text", all.toString())
                    putDouble("ttft", b?.timeToFirstTokenInSecond ?: -1.0)
                    putDouble("tps", b?.lastDecodeTokensPerSecond ?: -1.0)
                })
                done.countDown()
            }
            override fun onError(t: Throwable) { reply(to, ERROR, Bundle().apply { putString("error", describe(t)) }); done.countDown() }
        })
        done.await()
    }

    /** Memory now: PSS and native heap (kB), for the per-agent cost. */
    private fun mem(): Pair<Long, Long> {
        val pss = android.os.Debug.getPss()
        return pss to android.os.Debug.getNativeHeapAllocatedSize() / 1024
    }

    /** Point 10b: agent sessions (system prompt = the agent's) answer under the command grammar ([AiCommands.REGEX]) while
     *  the engine takes it; after the first refusal the grammar is off for the rest of the process (the chat says so). */
    @Volatile private var grammar = true
    private fun constrained(system: String) = grammar && AiMap.regexFor(system) != null
    private val format by lazy { ResponseFormat(ResponseFormat.Type.REGEX, AiCommands.REGEX) }
    private val mapFormat by lazy { ResponseFormat(ResponseFormat.Type.REGEX, AiMap.REGEX) }  // owner 2026-12-04: the map lines

    /** #19 (owner 2026-12-06): greedy for map lines / task calls, the default sampler (null) for free text. */
    private fun sampler(system: String, warm: Boolean = false) = (if (warm) AiDecode.WARM else AiDecode.forSystem(system))?.let { SamplerConfig(topK = it.topK, topP = it.topP, temperature = it.temperature) }
    /** Owner 2026-12-06 23:30: sessions opened warm (the map turn after a repeat). */
    private val warmSessions = java.util.Collections.synchronizedSet(HashSet<String>())

    private fun config(system: String, history: List<AiSessionBook.Turn> = emptyList(), sid: String? = null) = ConversationConfig(
        systemInstruction = Contents.of(system), samplerConfig = sampler(system, sid != null && sid in warmSessions), enableResponseFormat = constrained(system),
        initialMessages = history.map { if (it.user) com.google.ai.edge.litertlm.Message.user(it.text) else com.google.ai.edge.litertlm.Message.model(it.text) })

    /** AI agents: a conversation of its own for [sid]. Native: a new conversation on the engine (LiteRT-LM keeps each
     *  session's context and restores it for its turn); if the engine refuses a second one, swap mode from then on. */
    private fun open(sid: String, system: String, to: Messenger?) {
        val e = engine
        if (e == null) { reply(to, ERROR, Bundle().apply { putString("error", if (state == "failed") error else "The model is not loaded yet") }); return }
        val (pss0, nat0) = mem()
        book.open(sid, system)
        var why = ""
        if (sessionMode == "native") {
            try { convs[sid] = e.createConversation(config(system, sid = sid)) }
            catch (t: Throwable) {
                why = describe(t)
                android.util.Log.w("SsAi", "a second conversation failed, swap mode: $why")
                sessionMode = "swap"
                // swap: only one conversation lives at a time; the others are re-made from their history on their turn
                for ((k, c) in convs) if (k != live) try { c.close() } catch (x: Throwable) { }
                convs.keys.retainAll(setOfNotNull(live))
            }
        }
        val (pss1, nat1) = mem()
        android.util.Log.i("SsAi", "session $sid opened ($sessionMode): pss +${pss1 - pss0} kB, native +${nat1 - nat0} kB, ${convs.size} live")
        reply(to, OPENED, Bundle().apply {
            putString("session", sid); putString("mode", sessionMode); putString("why", why); putBoolean("grammar", constrained(system))
            putLong("pssKb", pss1); putLong("pssDeltaKb", pss1 - pss0); putLong("nativeDeltaKb", nat1 - nat0); putInt("live", convs.size)
        })
    }

    private fun closeSession(sid: String) {
        try { convs.remove(sid)?.close() } catch (t: Throwable) { }
        if (live == sid) live = null
        book.close(sid)
    }

    /** One turn of [sid]'s own conversation. */
    private fun sendTo(sid: String, text: String, to: Messenger?, image: String? = null) {
        val e = engine ?: run { reply(to, ERROR, Bundle().apply { putString("error", "The model is not loaded yet") }); return }
        if (!book.has(sid)) { reply(to, ERROR, Bundle().apply { putString("error", "no session $sid") }); return }
        val c = try {
            if (sessionMode == "native") convs[sid] ?: e.createConversation(config(book.system(sid), sid = sid)).also { convs[sid] = it }
            else {
                if (live != sid) {  // swap: this agent's conversation from its own history only
                    live?.let { try { convs.remove(it)?.close() } catch (t: Throwable) { } }
                    convs[sid] = e.createConversation(config(book.system(sid), book.history(sid), sid)); live = sid
                }
                convs[sid]!!
            }
        } catch (t: Throwable) { reply(to, ERROR, Bundle().apply { putString("error", describe(t)) }); return }
        book.add(sid, true, text)
        var done = CountDownLatch(1)
        val all = StringBuilder()
        current = c
        var useGrammar = constrained(book.system(sid))
        val cb = object : MessageCallback {
            override fun onMessage(message: com.google.ai.edge.litertlm.Message) {
                all.append(message.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text })
            }
            override fun onDone() {
                book.add(sid, false, all.toString())
                val b = try { c.getBenchmarkInfo() } catch (e: Throwable) { null }
                val (pss, nat) = mem()
                reply(to, DONE, Bundle().apply {
                    putString("text", all.toString()); putString("session", sid); putString("mode", sessionMode)
                    putDouble("ttft", b?.timeToFirstTokenInSecond ?: -1.0)
                    putDouble("tps", b?.lastDecodeTokensPerSecond ?: -1.0)
                    putLong("pssKb", pss); putLong("nativeKb", nat)
                })
                done.countDown()
            }
            override fun onError(t: Throwable) {
                if (useGrammar && all.isEmpty()) {  // the engine refused the grammar: say why once, then send the turn again without it
                    android.util.Log.w("SsAi", "grammar refused, sending without it: ${describe(t)}")
                    grammar = false; useGrammar = false
                } else reply(to, ERROR, Bundle().apply { putString("error", describe(t)) })
                done.countDown()
            }
        }
        // a picture goes with the turn only when the model reads pictures (the chat says so otherwise)
        fun go() {
            val fmt = if (!useGrammar) null else if (book.system(sid).startsWith(AiMap.SYSTEM)) mapFormat else format
            if (image != null && vision) c.sendMessageAsync(Contents.of(listOf(Content.ImageFile(image), Content.Text(text))), cb, emptyMap(), responseFormat = fmt)
            else c.sendMessageAsync(text, cb, emptyMap(), responseFormat = fmt)
        }
        val tried = useGrammar
        try { go() } catch (t: Throwable) {
            if (!tried) throw t
            android.util.Log.w("SsAi", "grammar refused, sending without it: ${describe(t)}"); grammar = false; useGrammar = false
            done.countDown()
        }
        done.await()
        if (tried && !useGrammar) { done = CountDownLatch(1); all.setLength(0); go(); done.await() }
        current = null
    }

    /** The exception and its causes, as one line each (shown on the screen as they are). */
    private fun describe(t: Throwable): String {
        val out = StringBuilder()
        var c: Throwable? = t
        while (c != null) { if (out.isNotEmpty()) out.append("\ncaused by "); out.append(c.javaClass.name).append(": ").append(c.message); c = c.cause }
        return out.toString()
    }

    /** AI-0b: the libraries and paths, then the last 200 log lines of this process with the NPU tags. */
    private fun diagnostics(): String {
        val keys = listOf("LiteRt", "litert", "LITERT", "QNN", "Qnn", "qnn", "tflite", "TfLite", "DispatchDelegate", "adsprpc", "SsAi",
            "dsp", "DSP", "F libc", "F DEBUG")
        val log = try {
            Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "--pid=${android.os.Process.myPid()}", "-t", "8000"))
                .inputStream.bufferedReader().readLines().filter { l -> keys.any { l.contains(it) } }.takeLast(200)
        } catch (e: Exception) { listOf("(could not read the log: $e)") }
        return modelInfo + "\n" + AiNpuSets.describe(this, AiNpuSets.current(this)) + "--- log (" + log.size + " lines) ---\n" + log.joinToString("\n")
    }

    /** AI-0d: the DispatchDelegate line of this process's log (LiteRT writes "Replacing 1 out of 1 node(s) with delegate
     *  (DispatchDelegate) node, ..."), "" when there is none. */
    private fun delegateLine(): String = try {
        Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "brief", "--pid=${android.os.Process.myPid()}")).inputStream
            .bufferedReader().useLines { AiTool.delegateLine(it) }
    } catch (e: Exception) { "" }

    override fun onDestroy() {
        try { convs.values.forEach { it.close() }; conv?.close(); engine?.close() } catch (e: Throwable) { }
        super.onDestroy()
    }
}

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
import java.io.File
import java.util.concurrent.Executors

/** The AI engine (owner 2026-12-03, debug builds only): Gemma 4 E2B (GGUF) on llama.cpp from Qualcomm AI Hub GenieX, on the
 *  Hexagon NPU, in its own process (:ai) so a native abort cannot take the editor down. ONE model copy; every agent has its
 *  own sequence and all agents decode in the same steps ([AiBatch]); the planner has a context of its own on the same model.
 *  Requests carry an id ("req"), so many agents can wait for their answers at the same time. */
class AiService : Service() {
    companion object {
        const val MODEL_NAME = "gemma-4-E2B_q4_0-it.gguf"
        const val MODEL = "/sdcard/Download/$MODEL_NAME"
        const val LOAD = 1; const val SEND = 2; const val RESTART = 3
        const val OPEN = 4; const val CLOSE = 5; const val CANCEL = 6; const val STATS = 7
        const val STATE = 10; const val DONE = 12; const val ERROR = 13; const val OPENED = 14; const val STATS_REPLY = 15
        /** Sequences for agents (50 + room for the benchmark's own), tokens per agent, tokens per decode step. */
        const val SEQS = 52; const val CTX = 2048; const val BATCH = 1024; const val PLAN_CTX = 8192
    }

    private val loader = Executors.newSingleThreadExecutor()
    private val waiters = Executors.newCachedThreadPool()
    @Volatile private var agents: AiBatch? = null
    @Volatile private var planner: AiBatch? = null
    @Volatile private var state = "idle"  // idle, copying, loading, ready, failed
    @Volatile private var error = ""
    @Volatile private var loadMs = 0L
    @Volatile private var fileProblem = false
    @Volatile private var progress = -1
    @Volatile private var modelInfo = ""
    @Volatile private var device = ""
    @Volatile private var packedModel = false
    private val waiting = mutableListOf<Messenger>()

    private val messenger = Messenger(Handler(Looper.getMainLooper()) { m -> handle(m); true })
    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun reply(to: Messenger?, what: Int, b: Bundle) {
        try { to?.send(Message.obtain(null, what).also { it.data = b }) } catch (e: Exception) { /* the Editor went away */ }
    }

    private fun stateBundle() = Bundle().apply {
        putString("state", state); putString("error", error); putLong("loadMs", loadMs)
        putString("device", device); putInt("progress", progress); putString("model", modelInfo)
        putBoolean("packed", packedModel); putBoolean("vision", false)
        if (state == "failed") putString("diag", diagnostics())
    }

    /** The planner's sessions end in "-plan" (a long context of their own); everything else is an agent. */
    private fun batchFor(session: String) = if (session.endsWith("-plan")) planner else agents

    private fun handle(m: Message) {
        val to = m.replyTo
        val d = m.data
        when (m.what) {
            LOAD -> {
                if (state == "failed" && fileProblem) state = "idle"
                if (state == "idle") { state = "loading"; loader.execute { load() } }
                if (state == "loading" || state == "copying") synchronized(waiting) { waiting.add(to) }
                reply(to, STATE, stateBundle())
            }
            RESTART -> android.os.Process.killProcess(android.os.Process.myPid())
            OPEN -> {
                val sid = d.getString("session") ?: ""; val sys = d.getString("system") ?: ""; val req = d.getLong("req")
                waiters.execute {
                    val b = batchFor(sid)
                    if (b == null) reply(to, ERROR, Bundle().apply { putLong("req", req); putString("error", notReady()) })
                    else { b.open(sid, sys); reply(to, OPENED, Bundle().apply { putLong("req", req); putString("session", sid) }) }
                }
            }
            SEND -> {
                val sid = d.getString("session") ?: ""; val text = d.getString("text") ?: ""; val req = d.getLong("req")
                waiters.execute {
                    val b = batchFor(sid)
                    if (b == null) { reply(to, ERROR, Bundle().apply { putLong("req", req); putString("error", notReady()) }); return@execute }
                    val a = b.send(sid, text)
                    if (a.error != null && a.error != "cancelled") reply(to, ERROR, Bundle().apply { putLong("req", req); putString("error", a.error) })
                    else reply(to, DONE, Bundle().apply {
                        putLong("req", req); putString("session", sid); putString("text", a.text)
                        putInt("tokens", a.tokens); putLong("firstMs", a.firstTokenMs); putLong("ms", a.ms)
                    })
                }
            }
            CLOSE -> { val sid = d.getString("session") ?: ""; waiters.execute { batchFor(sid)?.close(sid) } }
            CANCEL -> { val sid = d.getString("session") ?: ""; batchFor(sid)?.cancel(sid) }
            STATS -> reply(to, STATS_REPLY, statsBundle().apply { putLong("req", d.getLong("req")) })
        }
    }

    private fun notReady() = if (state == "failed") error else "The model is not loaded yet"

    /** The engine's counters and memory (for the benchmark). */
    private fun statsBundle() = Bundle().apply {
        val s = agents?.stats
        putLong("steps", s?.steps ?: 0); putLong("rowsIn", s?.rowsIn ?: 0); putLong("tokensOut", s?.tokensOut ?: 0)
        putLong("decodeMs", (s?.decodeNs ?: 0) / 1_000_000); putInt("maxRows", s?.maxRows ?: 0); putInt("maxWriting", s?.maxWriting ?: 0)
        val rt = Runtime.getRuntime()
        putLong("javaKb", (rt.totalMemory() - rt.freeMemory()) / 1024)
        putLong("nativeKb", android.os.Debug.getNativeHeapAllocatedSize() / 1024)
        putLong("pssKb", android.os.Debug.getPss())
        putString("device", device); putString("devices", if (LlamaNative.loadError.isEmpty()) LlamaNative.devices() else "")
        putString("npuLog", npuLines())
    }

    /** What llama.cpp / ggml said about the devices (the Hexagon session, the layers it took). */
    private fun npuLines(): String = try {
        LlamaNative.log().lineSequence().filter { l ->
            listOf("ggml-hex", "HTP", "offload", "offloaded", "device", "CPU_REPACK", "buffer size", "KV").any { l.contains(it) }
        }.toList().takeLast(40).joinToString("\n")
    } catch (t: Throwable) { "" }

    private fun load() {
        val t0 = SystemClock.elapsedRealtime()
        try {
            if (LlamaNative.loadError.isNotEmpty()) error(LlamaNative.loadError)
            LlamaNative.openLibs().let { if (it.isNotEmpty()) error(it) }
            // the model packed in the APK (joined into files/model, sha256-checked once); else the Download folder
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
            val magic = ByteArray(4).also { b -> f.inputStream().use { it.read(b) } }
            if (String(magic, Charsets.ISO_8859_1) != "GGUF") error("$path is not a GGUF model (header ${magic.joinToString(" ") { "%02x".format(it) }})")
            fileProblem = false
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
            android.util.Log.i("SsAi", "loading ${f.length()} bytes, devices:\n${LlamaNative.devices()}")
            LlamaNative.load(path, SEQS, CTX, BATCH, threads, "auto", PLAN_CTX).let { if (it.isNotEmpty()) error(it) }
            device = LlamaNative.info().split('\t').getOrNull(2) ?: ""
            modelInfo += "\n" + LlamaNative.info().replace('\t', ' ')
            agents = AiBatch(LlamaNative.Ctx(0), SEQS, CTX, BATCH)
            planner = AiBatch(LlamaNative.Ctx(1), 1, PLAN_CTX, BATCH, maxNewDefault = 6000)
            loadMs = SystemClock.elapsedRealtime() - t0
            state = "ready"
        } catch (t: Throwable) {
            loadMs = SystemClock.elapsedRealtime() - t0
            error = t.message ?: t.toString()
            android.util.Log.e("SsAi", "model load failed: $error", t)
            state = "failed"
        }
        val ws = synchronized(waiting) { waiting.toList().also { waiting.clear() } }
        for (w in ws) reply(w, STATE, stateBundle())
    }

    private fun tell() {
        val ws = synchronized(waiting) { waiting.toList() }
        for (w in ws) reply(w, STATE, stateBundle())
    }

    /** The model, the devices and the last lines of llama.cpp's log (shown under "Model"). */
    private fun diagnostics(): String = buildString {
        append(modelInfo).append('\n')
        if (LlamaNative.loadError.isNotEmpty()) append(LlamaNative.loadError).append('\n')
        else try { append("devices:\n").append(LlamaNative.devices()) } catch (t: Throwable) { }
        append("--- llama.cpp log ---\n")
        try { append(LlamaNative.log().lineSequence().toList().takeLast(120).joinToString("\n")) } catch (t: Throwable) { }
    }

    override fun onDestroy() {
        try { agents?.shutdown(); planner?.shutdown(); LlamaNative.free() } catch (e: Throwable) { }
        super.onDestroy()
    }
}

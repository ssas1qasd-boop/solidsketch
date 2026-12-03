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

/** The AI engine (owner 2026-12-03, debug builds only): Qwen3-VL-4B-Instruct (GGUF Q4_0 + its mmproj, reads pictures) on
 *  llama.cpp from Qualcomm AI Hub GenieX, on the Hexagon NPU, in its own process (:ai) so a native abort cannot take the editor down. ONE model copy; every agent has its
 *  own sequence and all agents decode in the same steps ([AiBatch]); the planner has a context of its own on the same model.
 *  Requests carry an id ("req"), so many agents can wait for their answers at the same time. */
class AiService : Service() {
    companion object {
        const val MODEL_NAME = "Qwen3-VL-4B-Instruct-Q4_0.gguf"
        const val MODEL = "/sdcard/Download/$MODEL_NAME"
        const val MMPROJ_NAME = "mmproj-F16.gguf"
        const val MMPROJ = "/sdcard/Download/$MMPROJ_NAME"
        const val LOAD = 1; const val SEND = 2; const val RESTART = 3
        const val OPEN = 4; const val CLOSE = 5; const val CANCEL = 6; const val STATS = 7
        const val STATE = 10; const val DONE = 12; const val ERROR = 13; const val OPENED = 14; const val STATS_REPLY = 15
        /** Sequences for agents (50 + room for the benchmark's own); ONE shared cache pool of CTX cells for all of them
         *  (Qwen3-VL-4B: 144 KiB per cell, 16,384 = 2.25 GiB; docs/ai/QWEN3VL.md); tokens per decode step; the planner's
         *  own context (a picture takes about 256 of it). */
        const val SEQS = 52; const val CTX = 16384; const val BATCH = 1024; const val PLAN_CTX = 4096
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
    @Volatile private var vision = false
    private val waiting = mutableListOf<Messenger>()

    private val messenger = Messenger(Handler(Looper.getMainLooper()) { m -> handle(m); true })
    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun reply(to: Messenger?, what: Int, b: Bundle) {
        try { to?.send(Message.obtain(null, what).also { it.data = b }) } catch (e: Exception) { /* the Editor went away */ }
    }

    private fun stateBundle() = Bundle().apply {
        putString("state", state); putString("error", error); putLong("loadMs", loadMs)
        putString("device", device); putInt("progress", progress); putString("model", modelInfo)
        putBoolean("packed", packedModel); putBoolean("vision", vision)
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
                    // agents answer through the command dictionary's grammar (docs/ai/COMMANDS.md); the planner writes freely
                    val g = if (sid.endsWith("-plan") || d.getBoolean("free")) null else AiCommands.GBNF
                    val img = d.getByteArray("jpeg")?.let { picture(it) }
                    if (d.getByteArray("jpeg") != null && img == null) {
                        reply(to, ERROR, Bundle().apply { putLong("req", req); putString("error", "the picture could not be read") }); return@execute
                    }
                    val a = b.send(sid, text, grammar = g, image = img)
                    if (a.error != null && a.error != "cancelled") reply(to, ERROR, Bundle().apply { putLong("req", req); putString("error", a.error) })
                    else reply(to, DONE, Bundle().apply {
                        putLong("req", req); putString("session", sid); putString("text", a.text)
                        putInt("tokens", a.tokens); putLong("firstMs", a.firstTokenMs); putLong("ms", a.ms)
                        putString("grammar", when (b.grammarOk) { true -> "on"; false -> "off"; null -> "" })
                    })
                }
            }
            CLOSE -> { val sid = d.getString("session") ?: ""; waiters.execute { batchFor(sid)?.close(sid) } }
            CANCEL -> { val sid = d.getString("session") ?: ""; batchFor(sid)?.cancel(sid) }
            STATS -> reply(to, STATS_REPLY, statsBundle().apply { putLong("req", d.getLong("req")) })
        }
    }

    /** A JPEG/PNG to RGB bytes, at most 512 px on the long side (about 256 image tokens). */
    private fun picture(bytes: ByteArray): AiBatch.Image? = try {
        var bm = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IllegalStateException()
        val k = 512.0 / maxOf(bm.width, bm.height)
        if (k < 1) bm = android.graphics.Bitmap.createScaledBitmap(bm, maxOf(1, (bm.width * k).toInt()), maxOf(1, (bm.height * k).toInt()), true)
        val px = IntArray(bm.width * bm.height).also { bm.getPixels(it, 0, bm.width, 0, 0, bm.width, bm.height) }
        val rgb = ByteArray(px.size * 3)
        for (i in px.indices) { val c = px[i]; rgb[3 * i] = (c shr 16).toByte(); rgb[3 * i + 1] = (c shr 8).toByte(); rgb[3 * i + 2] = c.toByte() }
        AiBatch.Image(rgb, bm.width, bm.height)
    } catch (t: Throwable) { null }

    private fun notReady() = if (state == "failed") error else "The model is not loaded yet"

    /** The engine's counters and memory (for the benchmark). */
    private fun statsBundle() = Bundle().apply {
        val s = agents?.stats
        putLong("steps", s?.steps ?: 0); putLong("rowsIn", s?.rowsIn ?: 0); putLong("tokensOut", s?.tokensOut ?: 0)
        putLong("decodeMs", (s?.decodeNs ?: 0) / 1_000_000); putInt("maxRows", s?.maxRows ?: 0); putInt("maxWriting", s?.maxWriting ?: 0)
        putInt("outOfRoom", s?.outOfRoom ?: 0); putInt("grammarOn", s?.grammarOn ?: 0); putInt("grammarOff", s?.grammarOff ?: 0)
        putInt("images", (s?.images ?: 0) + (planner?.stats?.images ?: 0)); putInt("prefixTokens", s?.prefixTokens ?: 0)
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
            // the model and its vision part packed in the APK (joined into files/, sha256-checked once); else Download
            val packed = AiModel.inApk(this, AiModel.DIR)
            val packedMm = AiModel.inApk(this, AiModel.MMPROJ_DIR)
            packedModel = packed != null
            val path = file(packed, MODEL, "model")
            val mmproj = try { file(packedMm, MMPROJ, "vision part") } catch (t: Throwable) {
                modelInfo += "\nvision part: ${t.message} (text only)"; ""
            }
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
            android.util.Log.i("SsAi", "loading ${File(path).length()} bytes, devices:\n${LlamaNative.devices()}")
            // +1 sequence: the shared system prompt, computed once and copied to each agent
            LlamaNative.load(path, mmproj, SEQS + 1, CTX, BATCH, threads, "auto", PLAN_CTX).let { if (it.isNotEmpty()) error(it) }
            val tpl = LlamaNative.chatTemplate()
            if (!AiBatch.isChatMl(tpl)) error("$path: the chat template is not ChatML (not Qwen3-VL?): ${tpl.take(80)}")
            val vi = LlamaNative.vision(); vision = vi.startsWith("vision: /") || vi.contains("(CPU)")
            device = LlamaNative.info().split('\t').getOrNull(2) ?: ""
            modelInfo += "\n" + LlamaNative.info().replace('\t', ' ') + "\n" + vi + "\nchat template: ChatML (from the GGUF)"
            agents = AiBatch(LlamaNative.Ctx(0), SEQS, CTX, BATCH, shared = AiAgent.SYSTEM_PROMPT)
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

    /** A GGUF file: unpacked from the APK ([m]) or read from Download ([download]); checked to be readable GGUF. */
    private fun file(m: AiModel.Manifest?, download: String, what: String): String {
        val path = if (m != null) {
            if (!AiModel.ready(this, m)) { state = "copying"; tell() }
            val p = AiModel.ensure(this, m) { done, total ->
                val pc = (done * 100 / total).toInt()
                if (pc != progress) { progress = pc; tell() }
            }
            state = "loading"; progress = -1; tell()
            modelInfo += "\n$what: in the APK (${m.parts.size} parts), unpacked to $p, sha256 ${m.sha.take(12)}… checked"
            p
        } else { modelInfo += "\n$what: $download (not in the APK)"; download }
        val f = File(path)
        fileProblem = true
        if (!f.exists()) error("Not found: $path")
        if (!f.canRead()) error("Cannot read $path (permission denied): allow \"All files access\" for SolidSketch")
        val magic = ByteArray(4).also { b -> f.inputStream().use { it.read(b) } }
        if (String(magic, Charsets.ISO_8859_1) != "GGUF") error("$path is not a GGUF file (header ${magic.joinToString(" ") { "%02x".format(it) }})")
        fileProblem = false
        return path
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

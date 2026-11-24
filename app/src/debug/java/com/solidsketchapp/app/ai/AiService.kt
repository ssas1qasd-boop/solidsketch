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
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.MessageCallback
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
        const val DELEGATE_LINE = "Replacing 1/1 nodes with delegate (DispatchDelegate)"
        const val LOAD = 1; const val SEND = 2
        const val STATE = 10; const val TOKEN = 11; const val DONE = 12; const val ERROR = 13
    }

    private val worker = Executors.newSingleThreadExecutor()
    private var engine: Engine? = null
    private var conv: Conversation? = null
    @Volatile private var state = "idle"  // idle, loading, ready, failed
    @Volatile private var error = ""
    @Volatile private var loadMs = 0L
    @Volatile private var delegate: Boolean? = null
    @Volatile private var fileProblem = false
    private val waiting = mutableListOf<Messenger>()

    private val messenger = Messenger(Handler(Looper.getMainLooper()) { m -> handle(m); true })
    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun reply(to: Messenger?, what: Int, b: Bundle) {
        try { to?.send(Message.obtain(null, what).also { it.data = b }) } catch (e: Exception) { /* the Editor went away */ }
    }

    private fun stateBundle() = Bundle().apply {
        putString("state", state); putString("error", error); putLong("loadMs", loadMs); putString("backend", "NPU")
        putString("delegate", delegate?.toString() ?: "")
    }

    private fun handle(m: Message) {
        val to = m.replyTo
        when (m.what) {
            LOAD -> {
                // a missing model or permission can be fixed and retried; an engine failure stays (one backend per process)
                if (state == "failed" && fileProblem) state = "idle"
                if (state == "idle") { state = "loading"; worker.execute { load() } }
                if (state == "loading") synchronized(waiting) { waiting.add(to) }
                reply(to, STATE, stateBundle())
            }
            SEND -> {
                val text = m.data.getString("text") ?: ""
                worker.execute { send(text, to) }
            }
        }
    }

    private fun load() {
        val t0 = SystemClock.elapsedRealtime()
        try {
            val f = File(MODEL)
            fileProblem = true
            if (!f.exists()) error("Model not found: $MODEL")
            if (!f.canRead()) error("Cannot read $MODEL (permission denied): allow \"All files access\" for SolidSketch")
            fileProblem = false
            ExperimentalFlags.enableConversationConstrainedDecoding = false
            ExperimentalFlags.enableBenchmark = true
            val lib = applicationInfo.nativeLibraryDir
            android.util.Log.i("SsAi", "loading ${f.length()} bytes on NPU, nativeLibraryDir $lib")
            val e = Engine(EngineConfig(modelPath = MODEL, backend = Backend.NPU(nativeLibraryDir = lib),
                visionBackend = Backend.CPU(), audioBackend = Backend.CPU(), cacheDir = cacheDir.path))
            e.initialize()
            engine = e
            conv = e.createConversation(ConversationConfig(systemInstruction = Contents.of(AiTool.SYSTEM_PROMPT), samplerConfig = null))
            loadMs = SystemClock.elapsedRealtime() - t0
            delegate = logcatHas(DELEGATE_LINE)
            state = "ready"
        } catch (t: Throwable) {
            loadMs = SystemClock.elapsedRealtime() - t0
            error = describe(t)
            state = "failed"
            android.util.Log.e("SsAi", "NPU load failed: $error", t)
        }
        val ws = synchronized(waiting) { waiting.toList().also { waiting.clear() } }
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

    /** The exception and its causes, as one line each (shown on the screen as they are). */
    private fun describe(t: Throwable): String {
        val out = StringBuilder()
        var c: Throwable? = t
        while (c != null) { if (out.isNotEmpty()) out.append("\ncaused by "); out.append(c.javaClass.name).append(": ").append(c.message); c = c.cause }
        return out.toString()
    }

    private fun logcatHas(line: String): Boolean = try {
        Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "brief")).inputStream.bufferedReader().useLines { s -> s.any { it.contains(line) } }
    } catch (e: Exception) { false }

    override fun onDestroy() {
        try { conv?.close(); engine?.close() } catch (e: Throwable) { }
        super.onDestroy()
    }
}

package com.solidsketchapp.app.ai

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** AI-0: the Editor's side of [AiService] (process :ai). [onState] runs on the main thread. [ask] blocks: call it from a
 *  worker. If the :ai process dies (a native abort in the NPU set-up), the pending call fails with the log lines. */
class AiClient(private val ctx: Context, private val onState: (Bundle) -> Unit) {
    class Stats(val ttft: Double, val tps: Double)

    @Volatile var last: Bundle = Bundle().apply { putString("state", "idle") }; private set
    @Volatile var stats: Stats? = null; private set
    /** [AiNpuRetry]: the service sent a turn again with the plain defaults; the chat shows why (owner has no adb). */
    @Volatile var onNote: ((String) -> Unit)? = null
    private var service: Messenger? = null
    /** The service is bound (false with the Genie bundle: LiteRT-LM not used). */
    val connected: Boolean get() = service != null
    private var bound = false
    @Volatile private var pending: CountDownLatch? = null
    @Volatile private var answer: String? = null
    @Volatile private var failure: String? = null
    @Volatile private var restarting = false
    /** The :ai process died on its own: the binding brings the service back, but it must not load again by itself
     *  (a load that crashes would crash again and again). A library-set switch or "Load again" loads. */
    @Volatile private var crashed = false
    /** Owner's phone 2026-12-08: the :ai process died natively after a run of failed turns and never came back. A crash
     *  of a READY model is restarted and loaded again automatically, at most once per 10 minutes (a load that crashes
     *  still stops, as before). */
    @Volatile private var autoReload = false
    @Volatile private var lastAuto = 0L

    private val incoming = Messenger(Handler(Looper.getMainLooper()) { m ->
        when (m.what) {
            AiService.STATE -> { last = m.data; onState(m.data) }
            AiService.DONE -> {
                stats = Stats(m.data.getDouble("ttft"), m.data.getDouble("tps"))
                m.data.getString("note")?.let { n -> onNote?.invoke(n) }
                answer = m.data.getString("text") ?: ""; pending?.countDown()
            }
            AiService.ERROR -> { failure = m.data.getString("error") ?: "unknown error"; pending?.countDown() }
            AiService.OPENED -> {
                sessionMode = m.data.getString("mode") ?: sessionMode
                m.data.getString("why")?.takeIf { it.isNotEmpty() }?.let { swapWhy = it }
                lastOpen = m.data; pending?.countDown()
            }
        }
        true
    })

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, b: IBinder?) {
            service = Messenger(b)
            if (crashed && !restarting && !autoReload) return
            autoReload = false; restarting = false; crashed = false; load()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            if (restarting) {  // AI-0b: the new library set; the binding brings the service back and it loads again
                last = Bundle().apply { putString("state", "loading"); putString("error", "") }
                onState(last); return
            }
            crashed = true
            val now = android.os.SystemClock.elapsedRealtime()
            if (last.getString("state") == "ready" && now - lastAuto > 10 * 60_000L) {
                autoReload = true; lastAuto = now
                val why = "The AI process stopped; restarting it and loading the model again (about a minute)."
                failure = why; pending?.countDown()
                last = Bundle().apply { putString("state", "loading"); putString("error", "") }; onState(last)
                return
            }
            val why = "The AI process stopped (native crash in the NPU set-up?).\n" + crashLog()
            last = Bundle().apply { putString("state", "failed"); putString("error", why) }
            onState(last)
            failure = why; pending?.countDown()
        }
    }

    /** Starts the service (and the model load in the background). */
    fun start() {
        if (!bound) bound = ctx.bindService(Intent(ctx, AiService::class.java), conn, Context.BIND_AUTO_CREATE)
        else load()
    }

    fun load() { send(AiService.LOAD, Bundle()) }

    /** "Load again" after a crash: a fresh :ai process (the backend is chosen once per process). */
    fun retry() { restartWith(AiNpuSets.current(ctx)) }

    /** AI-0b: use library set [set]: the :ai process ends and starts again with it. */
    fun restartWith(set: String) {
        AiNpuSets.choose(ctx, set)
        if (service == null) { start(); return }
        restarting = true
        send(AiService.RESTART, Bundle())
    }

    fun stop() { if (bound) { try { ctx.unbindService(conn) } catch (e: Exception) { }; bound = false } }

    private fun send(what: Int, b: Bundle) {
        try { service?.send(Message.obtain(null, what).also { it.data = b; it.replyTo = incoming }) } catch (e: Exception) { }
    }

    /** AI agents: how the engine holds the agents' conversations ("native": one conversation each on the one engine;
     *  "swap": one at a time, re-made from the agent's own history), and why swap was needed. */
    @Volatile var sessionMode = "native"; private set
    @Volatile var swapWhy = ""; private set
    @Volatile var lastOpen: Bundle? = null; private set
    private val sessionLock = Any()

    private fun call(what: Int, b: Bundle, wait: Long): Bundle? {
        if (service == null) error((last.getString("error") ?: "").ifEmpty { "The AI service is not connected" })
        val l = CountDownLatch(1)
        answer = null; failure = null; lastOpen = null; pending = l
        send(what, b)
        if (!l.await(wait, TimeUnit.SECONDS)) error("No answer from the model in $wait s")
        failure?.let { error(it) }
        return lastOpen
    }

    /** A conversation of its own for [session]; returns the OPENED bundle (mode, memory). */
    fun open(session: String, system: String): Bundle? = synchronized(sessionLock) {
        call(AiService.OPEN, Bundle().apply { putString("session", session); putString("system", system) }, 60)
    }

    /** One turn of [session]'s own conversation (one model call at a time: the agents' scheduler takes turns). */
    fun ask(session: String, text: String, image: String? = null): String = synchronized(sessionLock) {
        call(AiService.SEND, Bundle().apply { putString("session", session); putString("text", text); if (image != null) putString("image", image) }, 180)
        answer ?: ""
    }

    fun close(session: String) { send(AiService.CLOSE, Bundle().apply { putString("session", session) }) }
    /** Stops the answer being written now. */
    fun cancel() { send(AiService.CANCEL, Bundle()) }

    /** One turn of the conversation; throws with the exact error text. */
    fun ask(text: String): String {
        if (service == null) error((last.getString("error") ?: "").ifEmpty { "The AI service is not connected" })
        val l = CountDownLatch(1)
        answer = null; failure = null; pending = l
        send(AiService.SEND, Bundle().apply { putString("text", text) })
        if (!l.await(180, TimeUnit.SECONDS)) error("No answer from the model in 180 s")
        failure?.let { error(it) }
        return answer ?: ""
    }

    /** The last lines of this app's log that tell why the :ai process ended (same app, so readable). */
    private fun crashLog(): String = try {
        val keys = listOf("SsAi", "LiteRt", "litert", "Qnn", "QNN", "Dispatch", "Abort", "abort", "F libc", "F DEBUG", "FATAL")
        val lines = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "brief", "-t", "2000")).inputStream.bufferedReader()
            .readLines().filter { l -> keys.any { l.contains(it) } }
        lines.takeLast(20).joinToString("\n").ifEmpty { "(no log lines found)" }
    } catch (e: Exception) { "(could not read the log: $e)" }
}

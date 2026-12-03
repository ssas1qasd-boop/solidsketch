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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** The Editor's side of [AiService] (process :ai). [onState] runs on the main thread. [open] / [ask] block: call them from
 *  workers; many agents may wait at the same time (each request has its own id). If the :ai process dies, every pending
 *  call fails with the log lines. */
class AiClient(private val ctx: Context, private val onState: (Bundle) -> Unit) {
    @Volatile var last: Bundle = Bundle().apply { putString("state", "idle") }; private set
    private var service: Messenger? = null
    private var bound = false
    @Volatile private var restarting = false
    /** The :ai process died on its own: it must not load again by itself (a crashing load would crash again). */
    @Volatile private var crashed = false

    private class Pending { val latch = CountDownLatch(1); @Volatile var reply: Bundle? = null; @Volatile var error: String? = null }
    private val pending = ConcurrentHashMap<Long, Pending>()
    private val ids = AtomicLong()

    private val incoming = Messenger(Handler(Looper.getMainLooper()) { m ->
        when (m.what) {
            AiService.STATE -> { last = m.data; onState(m.data) }
            AiService.DONE, AiService.OPENED, AiService.STATS_REPLY ->
                pending.remove(m.data.getLong("req"))?.let { it.reply = m.data; it.latch.countDown() }
            AiService.ERROR -> pending.remove(m.data.getLong("req"))?.let { it.error = m.data.getString("error") ?: "unknown error"; it.latch.countDown() }
        }
        true
    })

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, b: IBinder?) {
            service = Messenger(b)
            if (crashed && !restarting) return
            restarting = false; crashed = false; load()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            if (restarting) {
                last = Bundle().apply { putString("state", "loading"); putString("error", "") }
                onState(last); return
            }
            crashed = true
            val why = "The AI process stopped (native crash in llama.cpp / the NPU set-up?).\n" + crashLog()
            last = Bundle().apply { putString("state", "failed"); putString("error", why) }
            onState(last)
            for (p in pending.values) { p.error = why; p.latch.countDown() }
            pending.clear()
        }
    }

    fun start() {
        if (!bound) bound = ctx.bindService(Intent(ctx, AiService::class.java), conn, Context.BIND_AUTO_CREATE)
        else load()
    }

    fun load() { send(AiService.LOAD, Bundle()) }

    /** "Load again" after a crash: a fresh :ai process. */
    fun retry() {
        if (service == null) { start(); return }
        restarting = true
        send(AiService.RESTART, Bundle())
    }

    fun stop() { if (bound) { try { ctx.unbindService(conn) } catch (e: Exception) { }; bound = false } }

    private fun send(what: Int, b: Bundle) {
        try { service?.send(Message.obtain(null, what).also { it.data = b; it.replyTo = incoming }) } catch (e: Exception) { }
    }

    private fun call(what: Int, b: Bundle, waitS: Long): Bundle {
        if (service == null) error((last.getString("error") ?: "").ifEmpty { "The AI service is not connected" })
        val id = ids.incrementAndGet()
        val p = Pending().also { pending[id] = it }
        send(what, b.apply { putLong("req", id) })
        if (!p.latch.await(waitS, TimeUnit.SECONDS)) { pending.remove(id); error("No answer from the model in $waitS s") }
        p.error?.let { error(it) }
        return p.reply ?: Bundle()
    }

    /** A sequence of its own for [session] (waits while all are taken). */
    fun open(session: String, system: String): Bundle =
        call(AiService.OPEN, Bundle().apply { putString("session", session); putString("system", system) }, 600)

    /** One turn of [session]'s own conversation; the DONE bundle has text, tokens, firstMs, ms. */
    fun turn(session: String, text: String, jpeg: ByteArray? = null): Bundle =
        call(AiService.SEND, Bundle().apply { putString("session", session); putString("text", text); jpeg?.let { putByteArray("jpeg", it) } }, 900)

    /** [jpeg]: a picture for this turn only (at most 512 px, so it stays small for the Binder). */
    fun ask(session: String, text: String, jpeg: ByteArray? = null): String = turn(session, text, jpeg).getString("text") ?: ""

    fun close(session: String) { send(AiService.CLOSE, Bundle().apply { putString("session", session) }) }
    fun cancel(session: String) { send(AiService.CANCEL, Bundle().apply { putString("session", session) }) }
    fun stats(): Bundle = call(AiService.STATS, Bundle(), 10)

    /** The last lines of this app's log that tell why the :ai process ended. */
    private fun crashLog(): String = try {
        val keys = listOf("SsAi", "ggml", "llama", "Abort", "abort", "F libc", "F DEBUG", "FATAL")
        val lines = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "brief", "-t", "2000")).inputStream.bufferedReader()
            .readLines().filter { l -> keys.any { l.contains(it) } }
        lines.takeLast(20).joinToString("\n").ifEmpty { "(no log lines found)" }
    } catch (e: Exception) { "(could not read the log: $e)" }
}

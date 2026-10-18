package com.solidsketchapp.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Debug builds only (milestone 4): runs every benchmark case on CGAL and then on Manifold, one at a time, in the
 * separate ":bench" process (BenchService) with a timeout, and shows the results as they come in. "Copy" puts the
 * results on the clipboard as a Markdown table (the same columns as scripts/host_tests.sh --bench).
 */
class BenchmarkActivity : Activity() {
    private class Result(val state: String, val f: DoubleArray?, val error: String)
    private class Row(val index: Int, val name: String) {
        var cgal: Result? = null
        var manifold: Result? = null
    }

    private lateinit var runButton: Button
    private lateinit var timeoutButton: Button
    private lateinit var status: TextView
    private lateinit var table: TextView
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val rows = mutableListOf<Row>()  // read and written on the UI thread only
    private var timeoutS = 120
    private var running = false
    @Volatile private var stopRequested = false
    private var startedAt = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val dp = resources.displayMetrics.density
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            isAllCaps = false
            minHeight = (48 * dp).toInt()
            minimumHeight = (48 * dp).toInt()
            setOnClickListener { onClick() }
            bar.addView(this, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = (4 * dp).toInt() })
        }
        runButton = button("Run all") { if (running) stopRequested = true else runAll() }
        button("Copy") { copy() }
        timeoutButton = button("") {
            if (!running) {
                timeoutS = when (timeoutS) { 60 -> 120; 120 -> 300; else -> 60 }
                showTimeout()
            }
        }
        showTimeout()
        status = TextView(this).apply {
            setTextColor(Color.rgb(26, 29, 36))
            textSize = 14f
            setPadding((12 * dp).toInt(), (4 * dp).toInt(), (12 * dp).toInt(), (4 * dp).toInt())
            text = "Runs ${SsBench.count()} cases on CGAL, then on Manifold, each in a separate process."
        }
        table = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(Color.rgb(26, 29, 36))
            setHorizontallyScrolling(true)
            setTextIsSelectable(true)
            setPadding((8 * dp).toInt(), 0, (8 * dp).toInt(), (24 * dp).toInt())
        }
        for (i in 0 until SsBench.count()) rows += Row(i, SsBench.name(i))
        render()
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Color.WHITE)
            addView(HorizontalScrollView(this@BenchmarkActivity).apply {
                setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), 0)
                addView(bar)
            })
            addView(status)
            addView(ScrollView(this@BenchmarkActivity).apply {
                addView(HorizontalScrollView(this@BenchmarkActivity).apply { addView(table) })
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
    }

    private fun showTimeout() { timeoutButton.text = "Timeout $timeoutS s" }

    // ---- running (worker thread) ----

    /** One binding to BenchService. Replies and "process died" both arrive in [queue]. */
    private inner class Connection(val id: Int, val queue: LinkedBlockingQueue<Message>) : ServiceConnection {
        val connected = CountDownLatch(1)
        @Volatile var service: Messenger? = null
        var pid = 0
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = Messenger(binder)
            connected.countDown()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            queue.put(Message.obtain(null, DIED, id, 0))
        }
    }

    private fun runAll() {
        running = true
        stopRequested = false
        runButton.text = "Stop"
        startedAt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date())
        rows.forEach { it.cgal = null; it.manifold = null }
        render()
        val timeoutMs = timeoutS * 1000L
        worker.execute {
            val queue = LinkedBlockingQueue<Message>()
            val replyThread = HandlerThread("bench-replies").apply { start() }
            val replyTo = Messenger(Handler(replyThread.looper) { m -> queue.put(Message.obtain(m)); true })
            var conn: Connection? = null
            var nextId = 0
            fun disconnect(kill: Boolean) {
                val c = conn ?: return
                if (kill && c.pid != 0) Process.killProcess(c.pid)
                try { unbindService(c) } catch (_: IllegalArgumentException) {}
                conn = null
            }
            fun connect(): Connection? {
                val c = Connection(++nextId, queue)
                if (!bindService(Intent(this, BenchService::class.java), c, Context.BIND_AUTO_CREATE)) return null
                conn = c
                if (!c.connected.await(15, TimeUnit.SECONDS)) return null
                queue.clear()
                c.service?.send(Message.obtain(null, BenchService.HELLO).apply { this.replyTo = replyTo })
                val m = queue.poll(15, TimeUnit.SECONDS) ?: return null
                c.pid = m.data.getInt(BenchService.KEY_PID)
                return c
            }
            outer@ for (i in 0 until SsBench.count()) {
                for (engine in intArrayOf(SsBench.CGAL, SsBench.MANIFOLD)) {
                    if (stopRequested) break@outer
                    val c = conn ?: connect()
                    if (c == null) {
                        disconnect(true)
                        publish(i, engine, Result("CRASH", null, "could not start the benchmark process"))
                        continue
                    }
                    val name = SsBench.name(i)
                    val engineName = if (engine == SsBench.CGAL) "CGAL" else "Manifold"
                    val t0 = SystemClock.elapsedRealtime()
                    queue.clear()
                    c.service?.send(Message.obtain(null, BenchService.RUN, i, engine).apply { this.replyTo = replyTo })
                    var result: Result? = null
                    while (result == null) {
                        val waited = SystemClock.elapsedRealtime() - t0
                        ui.post { if (running) status.text = "Running ${i + 1}/${SsBench.count()} $name on $engineName: ${waited / 1000} s" }
                        val m = queue.poll(500, TimeUnit.MILLISECONDS)
                        when {
                            m != null && m.what == DIED && m.arg1 == c.id -> {
                                disconnect(false)
                                result = Result("CRASH", null, "the benchmark process died")
                            }
                            m != null && m.what == BenchService.RUN && m.arg1 == i && m.arg2 == engine ->
                                result = Result("DONE", m.data.getDoubleArray(BenchService.KEY_FIELDS),
                                    m.data.getString(BenchService.KEY_ERROR) ?: "")
                            stopRequested -> {
                                disconnect(true)
                                result = Result("STOPPED", null, "")
                            }
                            SystemClock.elapsedRealtime() - t0 > timeoutMs -> {
                                disconnect(true)  // kill it: a stuck case must not run on beside the next ones
                                result = Result("TIMEOUT", null, "")
                            }
                        }
                    }
                    publish(i, engine, result!!)
                }
            }
            disconnect(false)
            replyThread.quit()
            ui.post {
                running = false
                runButton.text = "Run all"
                status.text = if (stopRequested) "Stopped. Copy puts the results so far on the clipboard."
                              else "Done. Tap Copy and paste the table to Claude."
            }
        }
    }

    private fun publish(i: Int, engine: Int, r: Result) = ui.post {
        if (engine == SsBench.CGAL) rows[i].cgal = r else rows[i].manifold = r
        render()
    }

    // ---- output (UI thread) ----

    private fun fmt(v: Double, pattern: String) = if (v.isNaN()) "-" else String.format(Locale.US, pattern, v)

    private fun outcome(r: Result): String = when (r.state) {
        "DONE" -> (if (r.f!![SsBench.PASSED] != 0.0) "OK" else "FAIL") + (if (r.error.isEmpty()) "" else ": ${r.error}")
        "TIMEOUT" -> "TIMEOUT >$timeoutS s"
        "CRASH" -> "CRASH: ${r.error}"
        else -> r.state
    }

    private fun volumeDiff(row: Row): String {
        val c = row.cgal?.f ?: return "-"
        val m = row.manifold?.f ?: return "-"
        val vc = c[SsBench.VOLUME]
        val vm = m[SsBench.VOLUME]
        if (vc.isNaN() || vm.isNaN()) return "-"
        val d = vm - vc
        return fmt(d, "%+.3g") + " (" + fmt(if (abs(vc) > 0) d / vc else 0.0, "%+.2e") + ")"
    }

    private fun render() {
        val sb = StringBuilder()
        for (row in rows) {
            sb.append(String.format(Locale.US, "%2d %s\n", row.index, row.name))
            for ((label, r) in listOf("CGAL    " to row.cgal, "Manifold" to row.manifold)) {
                sb.append("   ").append(label).append("  ")
                if (r == null) { sb.append("…\n"); continue }
                val f = r.f
                sb.append(outcome(r))
                if (f != null) {
                    sb.append("  engine ").append(fmt(f[SsBench.ENGINE_MS], "%.0f"))
                        .append(" + check ").append(fmt(f[SsBench.CHECK_MS], "%.0f"))
                        .append(" / total ").append(fmt(f[SsBench.TOTAL_MS], "%.0f")).append(" ms  ")
                        .append(if (f[SsBench.PEAK_HEAP] >= 0) fmt(f[SsBench.PEAK_HEAP] / 1048576.0, "%.1f") + " MB" else "- MB")
                        .append("  ").append(fmt(f[SsBench.TRIANGLES], "%.0f")).append(" tri  V ")
                        .append(fmt(f[SsBench.VOLUME], "%.10g"))
                        .append(if (f[SsBench.SOLID] != 0.0) "" else "  NOT CLOSED")
                }
                if (r === row.manifold && row.cgal != null) sb.append("  dV ").append(volumeDiff(row))
                sb.append('\n')
            }
        }
        table.text = sb
    }

    private fun markdown(): String {
        val sb = StringBuilder()
        sb.append("SolidSketch engine benchmark, ").append(startedAt).append('\n')
        sb.append("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ")
            .append(Build.SUPPORTED_ABIS.firstOrNull() ?: "?").append('\n')
        sb.append("Core: ").append(try { SsCore.buildInfo() } catch (e: Throwable) { "?" })
            .append(" | one process per case and engine, timeout $timeoutS s\n\n")
        sb.append("| # | case | engine | result | closed | booleans | engine ms | check ms | total ms | peak heap MB | ")
            .append("triangles | volume | volume diff vs CGAL |\n|---|---|---|---|---|---|---|---|---|---|---|---|---|\n")
        for (row in rows) {
            for ((label, r) in listOf("CGAL" to row.cgal, "Manifold" to row.manifold)) {
                val f = r?.f
                fun cell(i: Int, p: String) = if (f == null) "-" else fmt(f[i], p)
                sb.append("| ${row.index} | ${row.name.replace("|", "\\|")} | $label | ").append(if (r == null) "not run" else outcome(r)).append(" | ")
                    .append(if (f == null) "-" else if (f[SsBench.SOLID] != 0.0) "yes" else "no").append(" | ")
                    .append(cell(SsBench.BOOLEANS, "%.0f")).append(" | ").append(cell(SsBench.ENGINE_MS, "%.1f")).append(" | ")
                    .append(cell(SsBench.CHECK_MS, "%.1f")).append(" | ").append(cell(SsBench.TOTAL_MS, "%.1f")).append(" | ")
                    .append(if (f != null && f[SsBench.PEAK_HEAP] >= 0) fmt(f[SsBench.PEAK_HEAP] / 1048576.0, "%.2f") else "-")
                    .append(" | ").append(if (f != null && f[SsBench.TRIANGLES] >= 0) fmt(f[SsBench.TRIANGLES], "%.0f") else "-")
                    .append(" | ").append(cell(SsBench.VOLUME, "%.10g")).append(" | ")
                    .append(if (label == "Manifold") volumeDiff(row) else "").append(" |\n")
            }
        }
        return sb.toString()
    }

    private fun copy() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("SolidSketch benchmark", markdown()))
        Toast.makeText(this, "Benchmark table copied", Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        stopRequested = true
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val DIED = 99
    }
}

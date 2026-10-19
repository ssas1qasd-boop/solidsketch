package com.solidsketchapp.app

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log

/**
 * One boolean that a worker thread runs and the UI thread can cancel. Manifold runs first; if it fails, the CGAL
 * fallback gets [fallbackMs] (owner's decision 2026-10-19). The memory guard in sscore compares each engine's
 * estimated need with the free memory read here when the job is created. Use a new job per boolean.
 */
class BooleanJob(context: Context, private val fallbackMs: Int = SsNative.FALLBACK_MS_DEFAULT) {
    private val memAvailable = ActivityManager.MemoryInfo().also {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
    }.availMem

    /** Result handle (0 on failure; then [code] and [error] say why) and which engine made it. */
    class Result(val handle: Long, val code: Int, val error: String, val engine: Int, val fallbackReason: String,
                 val ms: Long)

    private var token = SsNative.cancelNew()

    /** From any thread. The boolean stops at its next check (CGAL checks often; a Manifold boolean or one CGAL Nef
     *  step runs to its end first). */
    @Synchronized fun cancel() {
        if (token != 0L) SsNative.cancelRequest(token)
    }

    /** On the worker thread, once. a and b stay valid and unchanged, also on failure. */
    fun run(a: Long, b: Long, op: Int): Result {
        val t0 = SystemClock.elapsedRealtime()
        val h = SsNative.booleanEx(a, b, op, fallbackMs, token, memAvailable)
        val r = Result(h, SsNative.lastErrorCode(), SsNative.lastError(), SsNative.lastEngine(),
            SsNative.lastFallbackReason(), SystemClock.elapsedRealtime() - t0)
        synchronized(this) {
            SsNative.cancelFree(token)
            token = 0L
        }
        if (BuildConfig.DEBUG) log(op, r)
        return r
    }

    private companion object {
        var manifold = 0
        var fallback = 0
        var failed = 0

        /** Debug builds only: which engine produced each result, and how often the fallback runs (logcat tag sscore). */
        @Synchronized fun log(op: Int, r: Result) {
            when {
                r.handle == 0L -> failed++
                r.engine == SsNative.ENGINE_CGAL -> fallback++
                else -> manifold++
            }
            val what = when {
                r.handle == 0L -> "FAILED code ${r.code}: ${r.error}"
                r.engine == SsNative.ENGINE_CGAL -> "CGAL fallback (${r.fallbackReason})"
                else -> "Manifold"
            }
            Log.d("sscore", "boolean op=$op: $what, ${r.ms} ms; " +
                "totals: Manifold $manifold, CGAL fallback $fallback, failed $failed")
        }
    }
}

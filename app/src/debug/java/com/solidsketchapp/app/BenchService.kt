package com.solidsketchapp.app

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process

/**
 * Debug builds only: runs benchmark cases in its own process (":bench", see app/src/debug/AndroidManifest.xml), one at
 * a time. The Benchmark screen kills this process when a case times out, so a stuck case cannot slow down the cases
 * after it, and a native crash in a case does not take the app down. Each heap measurement starts in this process.
 */
class BenchService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("sscore-bench").apply { start() }
        messenger = Messenger(object : Handler(thread.looper) {
            override fun handleMessage(msg: Message) {
                val replyTo = msg.replyTo ?: return
                val reply = Message.obtain(null, msg.what, msg.arg1, msg.arg2)
                reply.data = Bundle().apply {
                    putInt(KEY_PID, Process.myPid())
                    if (msg.what == RUN) {
                        val err = arrayOfNulls<String>(1)
                        putDoubleArray(KEY_FIELDS, SsBench.run(msg.arg1, msg.arg2, err))
                        putString(KEY_ERROR, err[0] ?: "")
                    }
                }
                replyTo.send(reply)
            }
        })
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        thread.quit()
        super.onDestroy()
    }

    companion object {
        const val HELLO = 1  // reply carries the pid only
        const val RUN = 2    // arg1 = case, arg2 = engine; reply carries the fields and the error text
        const val KEY_PID = "pid"
        const val KEY_FIELDS = "fields"
        const val KEY_ERROR = "error"
    }
}

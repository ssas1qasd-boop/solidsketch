package com.solidsketchapp.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build

/**
 * Owner 2026-11-23: the emulator check (scripts/emulator_check.sh) drives the editor with
 *   adb shell am broadcast -a com.solidsketchapp.app.TEST --es cmd fillet --es args "2.5"
 * Debug builds only (this source set); the release app has no editor and no receiver. No key or secret is involved.
 */
object EmulatorHooks {
    const val ACTION = "com.solidsketchapp.app.TEST"
    private var receiver: BroadcastReceiver? = null

    fun register(ctx: Context, run: (String, List<String>) -> Unit) {
        if (receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val cmd = i.getStringExtra("cmd") ?: return
                run(cmd, (i.getStringExtra("args") ?: "").split(' ').filter { it.isNotEmpty() })
            }
        }
        receiver = r
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, IntentFilter(ACTION), Context.RECEIVER_EXPORTED)
        else ctx.registerReceiver(r, IntentFilter(ACTION))
    }

    fun unregister(ctx: Context) {
        receiver?.let { try { ctx.unregisterReceiver(it) } catch (e: IllegalArgumentException) {} }
        receiver = null
    }
}

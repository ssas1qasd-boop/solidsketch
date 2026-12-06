package com.solidsketchapp.app.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/** AI team (docs/ai/IN-APP-AGENTS.md section 8): keeps the editor process and the CPU alive while a team run works with
 *  the screen off. A foreground service of type specialUse (the steps change the editor's bodies in memory, so the work
 *  stays on the editor's own thread; WorkManager would need this same notification for a long job and cannot hold the
 *  live editor state) and a partial wake lock (at most 6 h). The notification shows the step and the latest status;
 *  a tap opens the editor. Debug builds only (the AI is debug only). */
class AiTeamService : Service() {
    companion object {
        private const val CHANNEL = "ai-team"
        private const val ID = 4242
        private const val EXTRA = "text"
        private const val STOP = "stop"
        @Volatile var running = false; private set

        fun start(ctx: Context, text: String) = send(ctx, text)
        fun update(ctx: Context, text: String) { if (running) send(ctx, text) }
        fun stop(ctx: Context) { if (running) ctx.startService(Intent(ctx, AiTeamService::class.java).putExtra(STOP, true)) }

        private fun send(ctx: Context, text: String) {
            val i = Intent(ctx, AiTeamService::class.java).putExtra(EXTRA, text)
            try { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) }
            catch (t: Throwable) { android.util.Log.w("SsAi", "AI team service not started: $t") }
        }
    }

    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = note(intent?.getStringExtra(EXTRA) ?: "")
        // startForeground first, every time (a startForegroundService must be answered within seconds, also for a stop)
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(ID, n)
        if (intent?.getBooleanExtra(STOP, false) == true) { stopSelf(); return START_NOT_STICKY }
        running = true
        if (wake == null) wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SolidSketch:ai-team").apply { setReferenceCounted(false); acquire(6 * 3600_000L) }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        try { wake?.release() } catch (t: Throwable) { }
        wake = null
        super.onDestroy()
    }

    private fun note(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "AI team", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, com.solidsketchapp.app.EditorActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return b.setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("SolidSketch · AI team")
            .setContentText(text.ifEmpty { "Working…" }).setStyle(Notification.BigTextStyle().bigText(text.ifEmpty { "Working…" }))
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).build()
    }
}

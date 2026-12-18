package io.zealyinvites.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/**
 * Two channels: the ongoing progress notification (quiet, no sound) and a single note when a
 * run finishes. Both are created on app start (see InviteApp).
 */
object Notifications {
    const val CHANNEL_RUN = "zim_run"
    const val CHANNEL_DONE = "zim_done"

    const val ID_RUN = 41
    const val ID_DONE = 42

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RUN, "Run progress", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows how many accounts have been processed while a run is active."
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "Run finished", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "One note when a run stops or finishes."
            },
        )
    }

    /** Tapping a notification opens the app on the Run screen. */
    private fun openApp(ctx: Context): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            ctx,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** Debug builds: opens the run log. */
    private fun openLog(ctx: Context): PendingIntent {
        val intent = Intent(ctx, LogActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        return PendingIntent.getActivity(ctx, 2, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun stopRun(ctx: Context): PendingIntent {
        val intent = Intent(ctx, RunService::class.java).setAction(RunService.ACTION_STOP)
        return PendingIntent.getService(
            ctx,
            1,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** Placeholder used for the split second before a run object exists. */
    fun starting(ctx: Context): Notification =
        NotificationCompat.Builder(ctx, CHANNEL_RUN)
            .setSmallIcon(R.drawable.ic_stat_zim)
            .setContentTitle("Accepting invites")
            .setContentText("Starting…")
            .setContentIntent(openApp(ctx))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    fun progress(ctx: Context, run: Run): Notification {
        val current = run.results.firstOrNull { it.status == "running" }
        val text = if (current != null) {
            "${run.processed} / ${run.total} processed · ${current.label}"
        } else {
            "${run.processed} / ${run.total} processed"
        }
        val b = NotificationCompat.Builder(ctx, CHANNEL_RUN)
            .setSmallIcon(R.drawable.ic_stat_zim)
            .setContentTitle("Accepting invites")
            .setContentText(text)
            .setContentIntent(openApp(ctx))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(run.total.coerceAtLeast(1), run.processed, false)
            .addAction(0, "Stop", stopRun(ctx))
        if (DevTools.ENABLED) b.addAction(0, "Log", openLog(ctx))
        return b.build()
    }

    fun showProgress(ctx: Context, run: Run) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(ID_RUN, progress(ctx, run))
    }

    fun cancelProgress(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(ID_RUN)
    }

    /** Short summary after a run ends; harmless if notifications are not permitted. */
    fun finished(ctx: Context, run: Run) {
        val joined = run.results.count { it.status == "joined" }
        val title = if (run.status == "stopped") "Run stopped" else "Run finished"
        val body = if (run.target > 0) {
            "$joined / ${run.target} new joins · ${run.processed} / ${run.total} processed"
        } else {
            "$joined joined · ${run.processed} / ${run.total} processed"
        }
        val n = NotificationCompat.Builder(ctx, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_zim)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(if (DevTools.ENABLED) openLog(ctx) else openApp(ctx))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(ID_DONE, n)
        } catch (_: SecurityException) {
        }
    }
}

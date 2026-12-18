package io.zealyinvites.app

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Foreground service that keeps the run alive with the screen off or the app swiped away.
 * The engine does the work; this service only (a) raises the progress notification with its
 * Stop action, and (b) restarts the run after the process was killed (START_STICKY + run.json).
 */
class RunService : Service(), RunEngine.Listener {

    companion object {
        private const val ACTION_START = "io.zealyinvites.app.action.START"
        const val ACTION_STOP = "io.zealyinvites.app.action.STOP"

        fun start(ctx: Context) {
            val intent = Intent(ctx, RunService::class.java).setAction(ACTION_START)
            try {
                ContextCompat.startForegroundService(ctx, intent)
            } catch (_: Exception) {
                // Android 12+ can refuse a foreground start from the background. The run still
                // works while the app is open; it just loses the screen-off guarantee.
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, RunService::class.java))
        }
    }

    private lateinit var engine: RunEngine

    override fun onCreate() {
        super.onCreate()
        engine = RunEngine.get(this)
        engine.addListener(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            engine.stop()
            if (!engine.isRunning()) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        // The engine's run if it is live, otherwise whatever is persisted (service restart).
        val live = engine.current()?.takeIf { it.status == "running" }
        val saved = live ?: RunStore.current(this)?.takeIf { it.status == "running" }
        if (saved == null) {
            // Nothing to do (e.g. the run finished while the service was being recreated).
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        goForeground(Notifications.progress(this, saved))
        // A run still marked "running" (process killed, service restarted) picks up at the first
        // account that was not recorded yet.
        if (!engine.isRunning()) engine.start(saved)
        return START_STICKY
    }

    private fun goForeground(n: Notification) {
        try {
            goForegroundUnsafe(n)
        } catch (e: Exception) {
            DebugLog.d("startForeground failed: ${android.util.Log.getStackTraceString(e)}")
        }
    }

    private fun goForegroundUnsafe(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, Notifications.ID_RUN, n, type)
    }

    override fun onProgress(run: Run) {
        goForeground(Notifications.progress(this, run))
    }

    override fun onFinished(run: Run) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        engine.removeListener(this)
        super.onDestroy()
    }
}

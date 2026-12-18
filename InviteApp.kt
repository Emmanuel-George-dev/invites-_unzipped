package io.zealyinvites.app

import android.app.Application
import android.os.Build

/**
 * App-wide setup. A run that was interrupted is resumed by [RunService] (it is START_STICKY),
 * so nothing here starts work; this only prepares channels, the debug tools and the encrypted store.
 */
class InviteApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // The crash screen runs in its own process; only the main process needs the setup below.
        val isMain = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName() == packageName else true
        if (!isMain) return

        DebugLog.init(this)
        if (DevTools.ENABLED) CrashReporter.install(this)
        DebugLog.d("app start, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        try {
            Notifications.createChannels(this)
        } catch (e: Exception) {
            DebugLog.d("createChannels failed: ${android.util.Log.getStackTraceString(e)}")
        }
        // Open the encrypted store once, so a Keystore problem shows up at launch rather than
        // in the middle of a run.
        try {
            AccountStore.count(this)
        } catch (e: Exception) {
            DebugLog.d("AccountStore failed to open: ${android.util.Log.getStackTraceString(e)}")
        }
    }
}

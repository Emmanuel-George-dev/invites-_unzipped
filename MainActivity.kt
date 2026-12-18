package io.zealyinvites.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.getcapacitor.BridgeActivity

/**
 * The single activity that hosts the React app. On top of a stock Capacitor activity it
 * registers the InviteManager plugin and asks for the notification permission the run
 * notification needs (Android 13+).
 */
class MainActivity : BridgeActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        registerPlugin(InviteManagerPlugin::class.java)
        super.onCreate(savedInstanceState)
        askForNotifications()
    }

    override fun onResume() {
        super.onResume()
        // If the process was killed mid-run (or the service could not restart itself), pick the
        // persisted run up again as soon as the app is in front.
        val saved = RunStore.current(this)
        if (saved != null && saved.status == "running") {
            RunService.start(this)
            RunEngine.get(this).resume()
        }
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 41)
        }
    }
}

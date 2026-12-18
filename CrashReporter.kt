package io.zealyinvites.app

import android.app.Application
import android.content.Intent
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Date

/** Debug builds only: on a crash, save the stack trace and open [CrashActivity] to show it. */
object CrashReporter {
    const val FILE = "last_crash.txt"

    fun install(app: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                val report = buildString {
                    append("Invite Manager crash\n")
                    append("Time: ").append(Date().toString()).append('\n')
                    append("Android ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT)
                    append("), ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
                    append("Thread: ").append(thread.name).append("\n\n")
                    append(sw.toString())
                    append("\n--- last log lines ---\n")
                    append(DebugLog.read(app).takeLast(6000))
                }
                File(app.filesDir, FILE).writeText(report)
                val i = Intent(app, CrashActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                app.startActivity(i)
                Thread.sleep(700)
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}

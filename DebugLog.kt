package io.zealyinvites.app

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Debug builds only: a plain text trail of what the app did (run steps, pages seen, errors).
 * Never writes cookie values. Release builds ([DevTools.ENABLED] = false) log nothing.
 * Read it in the app via the "Log" button on the run notification.
 */
object DebugLog {
    private const val FILE = "debug.log"
    private const val MAX_BYTES = 200_000

    @Volatile private var dir: File? = null
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun init(ctx: Context) {
        dir = ctx.applicationContext.filesDir
    }

    @Synchronized
    fun d(msg: String) {
        if (!DevTools.ENABLED) return
        val d = dir ?: return
        try {
            val f = File(d, FILE)
            if (f.length() > MAX_BYTES) f.writeText(f.readText().takeLast(MAX_BYTES / 2))
            f.appendText(fmt.format(Date()) + "  " + msg + "\n")
        } catch (_: Exception) {
        }
    }

    fun read(ctx: Context): String = try {
        val f = File(ctx.filesDir, FILE)
        if (f.exists()) f.readText() else ""
    } catch (_: Exception) {
        ""
    }

    fun clear(ctx: Context) {
        try {
            File(ctx.filesDir, FILE).delete()
        } catch (_: Exception) {
        }
    }
}

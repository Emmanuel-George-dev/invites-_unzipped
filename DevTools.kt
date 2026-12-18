package io.zealyinvites.app

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Debug builds only: remembers what the last processed account actually saw, so an "Unknown
 * page" result can be diagnosed without guessing. This file is the debug variant.
 */
object DevTools {
    const val ENABLED = true
    private const val FILE = "debug_last_page.json"

    fun record(
        ctx: Context,
        label: String,
        status: String,
        url: String,
        text: String,
        clicked: String?,
        reason: String?,
    ) {
        try {
            val o = JSONObject()
                .put("label", label)
                .put("status", status)
                .put("url", url)
                .put("text", text)
                .put("clicked", clicked ?: JSONObject.NULL)
                .put("reason", reason ?: JSONObject.NULL)
                .put("at", System.currentTimeMillis())
            File(ctx.filesDir, FILE).writeText(o.toString())
        } catch (_: Exception) {
        }
    }

    fun last(ctx: Context): JSONObject? = try {
        val f = File(ctx.filesDir, FILE)
        if (f.exists()) JSONObject(f.readText()) else null
    } catch (_: Exception) {
        null
    }
}

package io.zealyinvites.app

import android.content.Context
import org.json.JSONObject
import kotlin.random.Random

/**
 * Run timing: the pause between two accounts, in whole seconds. Kept in a plain preference
 * file (no secrets here); defaults are 3-8 seconds.
 */
object SettingsStore {
    private const val PREFS = "zim_settings"
    private const val MIN = "delayMin"
    private const val MAX = "delayMax"

    fun toJson(ctx: Context): JSONObject {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return JSONObject()
            .put("delayMin", p.getInt(MIN, 3))
            .put("delayMax", p.getInt(MAX, 8))
    }

    /** Returns the saved values; invalid input is clamped instead of rejected. */
    fun save(ctx: Context, min: Int, max: Int): JSONObject {
        var a = min.coerceIn(0, 120)
        var b = max.coerceIn(0, 120)
        if (a > b) {
            val t = a
            a = b
            b = t
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(MIN, a)
            .putInt(MAX, b)
            .apply()
        return toJson(ctx)
    }

    /** Random wait for the next account, in milliseconds. */
    fun nextDelayMs(ctx: Context): Long {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val a = p.getInt(MIN, 3).coerceIn(0, 120)
        val b = p.getInt(MAX, 8).coerceIn(a, 120)
        val seconds = if (b <= a) a else Random.nextInt(a, b + 1)
        return seconds * 1000L
    }
}

package io.zealyinvites.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Remembers, per Zealy community, which saved accounts are already members, so a later run with
 * an invite link for the same community skips them instead of opening Zealy for nothing.
 * Only account ids are stored (random ids: no cookies, no secrets).
 */
object Ledger {
    private const val PREFS = "zim_ledger"
    private const val KEY = "communities"
    private const val KEY_BACKFILLED = "backfilled_v1"
    private val lock = Any()
    private val SLUG = Regex("/cw/([^/?#]+)")

    /** "liquidmanzana" from https://zealy.io/cw/liquidmanzana/invite/...; null if it is no community link. */
    fun slugOf(link: String): String? {
        val m = SLUG.find(link) ?: return null
        return m.groupValues[1].lowercase()
    }

    private fun read(ctx: Context): JSONObject {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun write(ctx: Context, o: JSONObject) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).apply()
    }

    /** Ids of the accounts known to be in [slug]. */
    fun used(ctx: Context, slug: String): Set<String> = synchronized(lock) {
        ensureBackfilled(ctx)
        val arr = read(ctx).optJSONArray(slug) ?: return@synchronized emptySet<String>()
        (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }.toSet()
    }

    fun add(ctx: Context, slug: String, accountId: String) = synchronized(lock) {
        ensureBackfilled(ctx)
        val o = read(ctx)
        val arr = o.optJSONArray(slug) ?: JSONArray()
        for (i in 0 until arr.length()) {
            if (arr.optString(i) == accountId) return@synchronized
        }
        arr.put(accountId)
        o.put(slug, arr)
        write(ctx, o)
    }

    /** Forget a community (an account left it, or was remembered by mistake). */
    fun clear(ctx: Context, slug: String) = synchronized(lock) {
        ensureBackfilled(ctx)
        val o = read(ctx)
        o.remove(slug)
        write(ctx, o)
    }

    /** One time: take over what earlier runs already proved (confirmed joins and "already in"). */
    private fun ensureBackfilled(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_BACKFILLED, false)) return
        val o = read(ctx)
        val runs = ArrayList<Run>()
        RunStore.current(ctx)?.let { runs.add(it) }
        runs.addAll(RunStore.history(ctx))
        for (run in runs) {
            val slug = slugOf(run.link) ?: continue
            val arr = o.optJSONArray(slug) ?: JSONArray()
            val have = HashSet<String>()
            for (i in 0 until arr.length()) have.add(arr.optString(i))
            for (r in run.results) {
                val proven = r.status == "already" || (r.status == "joined" && isConfirmed(r.reason))
                if (proven && have.add(r.accountId)) arr.put(r.accountId)
            }
            o.put(slug, arr)
        }
        write(ctx, o)
        prefs.edit().putBoolean(KEY_BACKFILLED, true).apply()
    }

    /** Only joins that Zealy's server confirmed count; the older "prompt closed" guesses do not. */
    private fun isConfirmed(reason: String?): Boolean =
        reason != null && (reason.startsWith("Confirmed by Zealy") || reason.startsWith("Zealy accepted"))
}

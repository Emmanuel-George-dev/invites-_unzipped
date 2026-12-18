package io.zealyinvites.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** One account's outcome inside a run. */
data class AccountResult(
    val accountId: String,
    val label: String,
    var status: String, // pending | running | joined | already | logged_out | failed
    var at: Long? = null,
    var reason: String? = null,
)

/**
 * A whole run. [results] is created up front for every account, all "pending", and each entry is
 * filled in as the engine reaches it. That makes a run resumable: after a restart the first
 * "pending" entry is simply the next account to process.
 */
data class Run(
    val id: String,
    val link: String,
    val startedAt: Long,
    var finishedAt: Long? = null,
    var status: String = "running",
    val results: MutableList<AccountResult>,
    var error: String? = null,
    val delayMin: Int,
    val delayMax: Int,
    val retry: Boolean = false,
    var currentAccountId: String? = null,
    /** 0 = use every account. Otherwise the run stops after this many NEW joins. */
    val target: Int = 0,
    /** Account ids waiting outside the list. One is pulled in whenever an account does not join. */
    val pool: MutableList<String> = mutableListOf(),
) {
    val total: Int get() = results.size
    val processed: Int get() = results.count { it.at != null }

    /** Only accounts that really joined count toward the target; "already" never does. */
    val joined: Int get() = results.count { it.status == "joined" }
    val targetReached: Boolean get() = target > 0 && joined >= target

    fun toJson(): JSONObject {
        val arr = JSONArray()
        results.forEach { r ->
            arr.put(
                JSONObject()
                    .put("accountId", r.accountId)
                    .put("label", r.label)
                    .put("status", r.status)
                    .put("at", r.at ?: JSONObject.NULL)
                    .put("reason", r.reason ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("id", id)
            .put("link", link)
            .put("startedAt", startedAt)
            .put("finishedAt", finishedAt ?: JSONObject.NULL)
            .put("status", status)
            .put("total", total)
            .put("processed", processed)
            .put("currentAccountId", currentAccountId ?: JSONObject.NULL)
            .put("results", arr)
            .put("error", error ?: JSONObject.NULL)
            .put("delayMin", delayMin)
            .put("delayMax", delayMax)
            .put("retry", retry)
            .put("target", target)
            .put("pool", JSONArray(pool))
    }

    companion object {
        fun new(link: String, accounts: List<Account>, delayMin: Int, delayMax: Int, retry: Boolean, target: Int = 0, pool: List<String> = emptyList()): Run = Run(
            id = UUID.randomUUID().toString(),
            link = link,
            startedAt = System.currentTimeMillis(),
            results = accounts.map { AccountResult(it.id, it.label, "pending") }.toMutableList(),
            delayMin = delayMin,
            delayMax = delayMax,
            retry = retry,
            target = target,
            pool = pool.toMutableList(),
        )

        fun fromJson(o: JSONObject): Run {
            val results = mutableListOf<AccountResult>()
            val arr = o.optJSONArray("results") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                val at = if (r.isNull("at")) null else r.optLong("at")
                results.add(
                    AccountResult(
                        accountId = r.optString("accountId"),
                        label = r.optString("label"),
                        // A process killed mid-account leaves "running": that account was not recorded,
                        // so it goes back to "pending" and is tried again on resume.
                        status = r.optString("status", "pending").let { if (it == "running") "pending" else it },
                        at = at,
                        reason = if (r.isNull("reason")) null else r.optString("reason"),
                    ),
                )
            }
            val pool = mutableListOf<String>()
            o.optJSONArray("pool")?.let { a ->
                for (i in 0 until a.length()) {
                    val id = a.optString(i, "")
                    if (id.isNotEmpty()) pool.add(id)
                }
            }
            return Run(
                id = o.optString("id"),
                link = o.optString("link"),
                startedAt = o.optLong("startedAt"),
                finishedAt = if (o.isNull("finishedAt")) null else o.optLong("finishedAt"),
                status = o.optString("status", "idle"),
                results = results,
                error = if (o.isNull("error")) null else o.optString("error"),
                delayMin = o.optInt("delayMin", 3),
                delayMax = o.optInt("delayMax", 8),
                retry = o.optBoolean("retry", false),
                currentAccountId = if (o.isNull("currentAccountId")) null else o.optString("currentAccountId"),
                target = o.optInt("target", 0),
                pool = pool,
            )
        }
    }
}

/**
 * Runs are plain JSON files in the app's private storage:
 *   run.json      the current (or last) run, so the UI and the service agree after a restart
 *   history.json  finished and stopped runs, newest first
 */
object RunStore {
    private const val HISTORY_MAX = 50
    private val lock = Any()

    private fun runFile(ctx: Context) = File(ctx.filesDir, "run.json")
    private fun historyFile(ctx: Context) = File(ctx.filesDir, "history.json")

    fun current(ctx: Context): Run? = synchronized(lock) {
        try {
            val f = runFile(ctx)
            if (!f.exists()) null else Run.fromJson(JSONObject(f.readText()))
        } catch (_: Exception) {
            null
        }
    }

    fun save(ctx: Context, run: Run) = synchronized(lock) {
        try {
            runFile(ctx).writeText(run.toJson().toString())
        } catch (_: Exception) {
        }
    }

    /** A finished or stopped run is kept at the top of the history (max [HISTORY_MAX]). */
    fun addHistory(ctx: Context, run: Run) = synchronized(lock) {
        try {
            val all = mutableListOf<JSONObject>()
            val f = historyFile(ctx)
            if (f.exists()) {
                val arr = JSONArray(f.readText())
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { all.add(it) }
            }
            all.removeAll { it.optString("id") == run.id }
            all.add(0, run.toJson())
            val out = JSONArray()
            all.take(HISTORY_MAX).forEach { out.put(it) }
            f.writeText(out.toString())
        } catch (_: Exception) {
        }
    }

    fun history(ctx: Context): List<Run> = synchronized(lock) {
        try {
            val f = historyFile(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            val out = mutableListOf<Run>()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(Run.fromJson(it)) }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clearHistory(ctx: Context) = synchronized(lock) {
        try {
            historyFile(ctx).delete()
        } catch (_: Exception) {
        }
    }
}

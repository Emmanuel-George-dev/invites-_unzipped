package io.zealyinvites.app

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * One saved Zealy login. The cookies ARE the session: no password is ever stored.
 * [health] is "ok" until a run sees the account logged out, then "expired".
 */
data class Account(
    val id: String,
    val label: String,
    val createdAt: Long,
    val lastUsedAt: Long,
    val health: String,
    val cookies: LinkedHashMap<String, String>,
) {
    /** What the web UI sees: everything except the cookie values themselves. */
    fun toPublicJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("label", label)
        .put("createdAt", createdAt)
        .put("lastUsedAt", lastUsedAt)
        .put("health", health)
        .put("cookieCount", cookies.size)

    fun toJson(): JSONObject {
        val jar = JSONObject()
        cookies.forEach { (name, value) -> jar.put(name, value) }
        return toPublicJson().put("cookies", jar)
    }

    companion object {
        fun fromJson(o: JSONObject): Account {
            val cookies = LinkedHashMap<String, String>()
            o.optJSONObject("cookies")?.let { c ->
                c.keys().forEach { k -> cookies[k] = c.optString(k) }
            }
            return Account(
                id = o.optString("id"),
                label = o.optString("label").ifEmpty { "Account" },
                createdAt = o.optLong("createdAt"),
                lastUsedAt = o.optLong("lastUsedAt"),
                health = o.optString("health", "ok"),
                cookies = cookies,
            )
        }
    }
}

/**
 * Accounts live in EncryptedSharedPreferences: the XML file on disk is encrypted with an
 * AES-256 key that the Android Keystore holds, so copying the file out gains nothing.
 * At most [MAX] accounts.
 */
object AccountStore {
    const val MAX = 100
    private const val PREFS = "zim_accounts"
    private const val KEY = "accounts"

    @Volatile private var cached: SharedPreferences? = null
    private val lock = Any()

    private fun prefs(ctx: Context): SharedPreferences {
        cached?.let { return it }
        return synchronized(lock) {
            cached ?: run {
                val app = ctx.applicationContext
                val masterKey = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
                EncryptedSharedPreferences.create(
                    app,
                    PREFS,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                ).also { cached = it }
            }
        }
    }

    private fun read(ctx: Context): MutableList<Account> {
        val raw = prefs(ctx).getString(KEY, null) ?: return mutableListOf()
        val arr = try {
            JSONArray(raw)
        } catch (_: Exception) {
            return mutableListOf()
        }
        val out = mutableListOf<Account>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(Account.fromJson(it)) }
        return out
    }

    private fun write(ctx: Context, accounts: List<Account>) {
        val arr = JSONArray()
        accounts.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    fun list(ctx: Context): List<Account> = synchronized(lock) { read(ctx) }

    fun get(ctx: Context, id: String): Account? = synchronized(lock) { read(ctx).firstOrNull { it.id == id } }

    fun count(ctx: Context): Int = synchronized(lock) { read(ctx).size }

    /** Throws when the 100-account limit is reached; the login screen shows the message. */
    fun add(ctx: Context, label: String, cookies: Map<String, String>): Account = synchronized(lock) {
        val accounts = read(ctx)
        if (accounts.size >= MAX) throw IllegalStateException("The limit is $MAX accounts.")
        if (cookies.isEmpty()) throw IllegalStateException("Zealy did not set a session.")
        val account = Account(
            id = UUID.randomUUID().toString(),
            label = label.trim().ifEmpty { "Account ${accounts.size + 1}" },
            createdAt = System.currentTimeMillis(),
            lastUsedAt = 0,
            health = "ok",
            cookies = LinkedHashMap(cookies),
        )
        accounts.add(account)
        write(ctx, accounts)
        account
    }

    fun remove(ctx: Context, id: String) = synchronized(lock) {
        write(ctx, read(ctx).filterNot { it.id == id })
    }

    fun clear(ctx: Context) = synchronized(lock) { write(ctx, emptyList()) }

    /**
     * "Log in again": replace the saved session of an existing account and mark it OK. The label,
     * creation time and last-use time stay as they were.
     */
    fun refreshSession(ctx: Context, id: String, cookies: Map<String, String>): Boolean = synchronized(lock) {
        if (cookies.isEmpty()) return@synchronized false
        val accounts = read(ctx)
        val i = accounts.indexOfFirst { it.id == id }
        if (i < 0) return@synchronized false
        accounts[i] = accounts[i].copy(cookies = LinkedHashMap(cookies), health = "ok")
        write(ctx, accounts)
        true
    }

    /**
     * After a run: keep the refreshed cookies, remember the last use and mark the session
     * expired when Zealy answered with the login page.
     */
    fun updateAfterRun(ctx: Context, id: String, cookies: Map<String, String>, loggedOut: Boolean) = synchronized(lock) {
        val accounts = read(ctx)
        val i = accounts.indexOfFirst { it.id == id }
        if (i < 0) return@synchronized
        val a = accounts[i]
        accounts[i] = a.copy(
            cookies = if (cookies.isNotEmpty()) LinkedHashMap(cookies) else a.cookies,
            lastUsedAt = System.currentTimeMillis(),
            health = if (loggedOut) "expired" else "ok",
        )
        write(ctx, accounts)
    }
}

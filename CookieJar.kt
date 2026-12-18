package io.zealyinvites.app

import android.webkit.CookieManager
import android.webkit.WebStorage

/**
 * The one WebView cookie jar (Android keeps a single jar per app). Because the run processes
 * accounts strictly one after another, each account's cookies are loaded into the jar right
 * before its page, and removed again right after it. Account cookies themselves live encrypted
 * in [AccountStore].
 */
object CookieJar {
    private val URLS = listOf(
        "https://zealy.io",
        "https://www.zealy.io",
        "https://api-v2.zealy.io",
        "https://api-v1.zealy.io",
    )

    /** Names Zealy is known to use; expired explicitly so nothing carries over between accounts. */
    private val KNOWN = listOf(
        "user_metadata", "access_token", "refresh_token", "id_token", "token", "session", "sessionid",
        "__Secure-next-auth.session-token", "next-auth.session-token", "next-auth.csrf-token",
        "zealy_session", "connect.sid", "csrftoken",
    )

    /** State of ONE invite link. Zealy sets it from the link itself, so an old value must not be replayed. */
    private val PER_INVITE = setOf("invitationId")

    private val NAME_OK = Regex("^[!#$%&'*+.^_`|~0-9A-Za-z-]+$")

    private fun cleanValue(v: String): String =
        v.trim().filter { it.code in 0x21..0x7e && it != ';' && it != '"' }

    /** Every cookie visible for Zealy's hosts, deduplicated by name (first one wins). */
    fun read(): LinkedHashMap<String, String> {
        val cm = CookieManager.getInstance()
        val map = LinkedHashMap<String, String>()
        for (url in URLS) {
            val header = try {
                cm.getCookie(url)
            } catch (_: Exception) {
                null
            } ?: continue
            header.split(";").forEach { pair ->
                val i = pair.indexOf('=')
                if (i <= 0) return@forEach
                val name = pair.substring(0, i).trim()
                val value = pair.substring(i + 1).trim()
                if (NAME_OK.matches(name) && name !in map) map[name] = value
            }
        }
        return map
    }

    fun hasSession(): Boolean = read().containsKey("user_metadata")

    /** Replace whatever is in the jar with [cookies]. Always follows [clear]. */
    fun inject(cookies: Map<String, String>) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        clear()
        // localStorage / IndexedDB are shared by every account in this app's WebView too; wipe them
        // so one account's page state can never leak into the next account's run.
        WebStorage.getInstance().deleteAllData()
        for ((name, value) in cookies) {
            if (!NAME_OK.matches(name)) continue
            if (name in PER_INVITE) continue
            val v = cleanValue(value)
            if (v.isEmpty()) continue
            // Domain=.zealy.io covers zealy.io and its api-* hosts.
            cm.setCookie("https://zealy.io", "$name=$v; Domain=.zealy.io; Path=/; Secure")
        }
        cm.flush()
    }

    /** Remove every Zealy cookie from the jar (and the names above, in case a path hides one). */
    fun clear() {
        val cm = CookieManager.getInstance()
        val names = LinkedHashSet<String>()
        for (url in URLS) {
            val header = try {
                cm.getCookie(url)
            } catch (_: Exception) {
                null
            } ?: continue
            header.split(";").forEach { pair ->
                val i = pair.indexOf('=')
                if (i > 0) names.add(pair.substring(0, i).trim())
            }
        }
        names.addAll(KNOWN)
        for (url in URLS) {
            for (name in names) {
                if (!NAME_OK.matches(name)) continue
                cm.setCookie(url, "$name=; Max-Age=0; Path=/")
                cm.setCookie(url, "$name=; Max-Age=0; Path=/; Secure")
                cm.setCookie(url, "$name=; Max-Age=0; Domain=.zealy.io; Path=/; Secure")
            }
        }
        cm.flush()
    }
}

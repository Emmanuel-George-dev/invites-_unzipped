package io.zealyinvites.app

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The run engine: one hidden WebView, one account at a time.
 *
 * For each pending account it loads that account's cookies into the (single) cookie jar, opens
 * the invite link, waits for the page, presses the Join button once it appears, then reads the
 * page and classifies it via [InviteRules]. It then refreshes the stored session, waits the
 * configured delay and moves on. Plain sequential processing, nothing else.
 *
 * Everything runs on the main thread (WebView requires it). State is written to disk after every
 * account, so the process can be killed and the run resumed.
 */
class RunEngine private constructor(private val ctx: Context) {

    interface Listener {
        fun onProgress(run: Run) {}
        fun onFinished(run: Run) {}
    }

    private val handler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Listener>()

    private var web: WebView? = null
    private var active: Run? = null
    private var stopped = false
    /** Bumped on every navigation/finish so late callbacks from an old page are ignored. */
    private var token = 0
    private var loaded = false
    private var startedAt = 0L

    // Last page seen, for the debug view only.
    private var lastUrl = ""
    private var lastText = ""
    private var lastClicked: String? = null

    fun addListener(l: Listener) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    fun isRunning(): Boolean = active?.status == "running"

    fun current(): Run? = active

    /**
     * Capacitor calls plugin methods on a background thread, but WebView and this engine's state
     * belong to the main thread. Every public entry point hops to it.
     */
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    /** Start a fresh run, or continue a persisted one (results already recorded are skipped). */
    fun start(run: Run) {
        onMain { startNow(run) }
    }

    private fun startNow(run: Run) {
        if (isRunning()) return
        handler.removeCallbacksAndMessages(null)
        token++
        stopped = false
        active = run
        run.status = "running"
        run.finishedAt = null
        run.error = null
        RunStore.save(ctx, run)
        DebugLog.d("run start: ${run.results.size} accounts, delay ${run.delayMin}-${run.delayMax}s, link=${run.link}")
        Notifications.showProgress(ctx, run)
        emitProgress(run)
        guard("start") { processNext() }
    }

    /** Called on app start: an unfinished run continues on its own. */
    fun resume() {
        onMain { resumeNow() }
    }

    private fun resumeNow() {
        if (isRunning()) return
        val saved = RunStore.current(ctx) ?: return
        if (saved.status != "running") return
        if (saved.results.none { it.at == null }) {
            // Every account was recorded; only the finish step was lost.
            saved.status = "done"
            saved.finishedAt = System.currentTimeMillis()
            RunStore.save(ctx, saved)
            RunStore.addHistory(ctx, saved)
            return
        }
        start(saved)
    }

    fun stop() {
        onMain { stopNow() }
    }

    private fun stopNow() {
        val run = active ?: return
        if (run.status != "running") return
        stopped = true
        finish("stopped")
    }

    // --- the loop ---------------------------------------------------------

    private fun processNext() {
        val run = active ?: return
        if (stopped) {
            finish("stopped")
            return
        }
        if (run.targetReached) {
            DebugLog.d("target reached: ${run.joined} / ${run.target} new joins")
            finish("done")
            return
        }
        val item = run.results.firstOrNull { it.at == null }
        if (item == null) {
            finish("done")
            return
        }

        val account = AccountStore.get(ctx, item.accountId)
        if (account == null || account.cookies.isEmpty()) {
            // Removed or never saved properly: nothing to load, so no point in waiting.
            lastUrl = run.link
            lastText = ""
            lastClicked = null
            complete(item, "logged_out", "Session missing", 0L)
            return
        }
        if (account.health == "expired") {
            // Zealy already answered with its login page for this account: do not spend a page load
            // on it again. "Log in again" on the Accounts screen brings it back.
            DebugLog.d("[${account.label}] skipped: session expired, use Log in again on the Accounts screen")
            lastUrl = run.link
            lastText = ""
            lastClicked = null
            complete(item, "logged_out", SKIPPED_REASON, 0L)
            return
        }

        item.status = "running"
        run.currentAccountId = account.id
        RunStore.save(ctx, run)
        Notifications.showProgress(ctx, run)
        emitProgress(run)

        DebugLog.d("[${account.label}] begin, ${account.cookies.size} saved cookies: ${account.cookies.keys.joinToString(",")}")
        CookieJar.inject(account.cookies)
        lastUrl = run.link
        lastText = ""
        lastClicked = null
        lastKey = ""
        clickedAt = 0L
        netSeen.clear()
        lastNetChangeAt = SystemClock.elapsedRealtime()
        startedAt = SystemClock.elapsedRealtime()
        load(run.link)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun webView(): WebView {
        web?.let { return it }
        val w = WebView(ctx)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.databaseEnabled = true
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(w, true)
        // Popups cannot be shown: there is no window. Swallow them.
        w.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: android.webkit.JsResult?): Boolean {
                result?.confirm()
                return true
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: android.webkit.JsResult?): Boolean {
                result?.confirm()
                return true
            }
        }
        w.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                if (view === web) {
                    loaded = false
                    DebugLog.d("  page started: $url")
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (view === web) {
                    loaded = true
                    DebugLog.d("  page finished: $url")
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                error: android.webkit.WebResourceError?,
            ) {
                if (request?.isForMainFrame == true) {
                    DebugLog.d("  load error: ${error?.description} (${error?.errorCode}) ${request.url}")
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                errorResponse: android.webkit.WebResourceResponse?,
            ) {
                if (request?.isForMainFrame == true) {
                    DebugLog.d("  HTTP ${errorResponse?.statusCode} for ${request.url}")
                }
            }

            /** A crashed browser engine must not take the whole app down. */
            override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                DebugLog.d("  WebView renderer gone (crashed=${detail?.didCrash()})")
                if (view === web) {
                    web = null
                    loaded = false
                    try {
                        view?.destroy()
                    } catch (_: Exception) {
                    }
                    guard("renderer") { completeCurrent("failed", "Browser engine crashed") }
                }
                return true
            }
        }
        web = w
        return w
    }

    private fun load(url: String) {
        val w = webView()
        token++
        val t = token
        loaded = false
        w.loadUrl(url)
        handler.postDelayed({ guard("poll") { poll(t) } }, InviteRules.POLL_MS)
    }

    private fun poll(t: Int) {
        val run = active ?: return
        if (t != token || stopped || run.status != "running") return
        val w = web ?: return
        val elapsed = SystemClock.elapsedRealtime() - startedAt

        // Do not inspect the previous account's document while the new one is loading.
        if (!loaded) {
            if (elapsed > InviteRules.TIMEOUT_MS) {
                completeCurrent("failed", "Timed out")
            } else {
                handler.postDelayed({ guard("poll") { poll(t) } }, InviteRules.POLL_MS)
            }
            return
        }

        val seq = ++probeSeq
        w.evaluateJavascript(InviteRules.probeScript(clickedAt > 0L)) { raw ->
            if (seq != probeSeq) return@evaluateJavascript // a newer probe already took over
            probeAnswered = seq
            guard("probe") { onProbe(t, elapsed, raw) }
        }
        // If the page navigates while the script runs, the answer never comes back and the run
        // would wait forever. Ask again, and give up when the time for this account is used up.
        handler.postDelayed({
            guard("probe-watchdog") {
                if (t == token && !stopped && seq == probeSeq && probeAnswered < seq) {
                    DebugLog.d("  probe got no answer, asking again")
                    if (SystemClock.elapsedRealtime() - startedAt > InviteRules.TIMEOUT_MS) {
                        completeCurrent("failed", "Page stopped responding")
                    } else {
                        poll(t)
                    }
                }
            }
        }, 3000L)
    }

    private var lastKey = ""
    private var clickedAt = 0L
    private var probeSeq = 0
    private var probeAnswered = 0

    /** Every request seen after the button was pressed (survives a page reload). */
    private val netSeen = LinkedHashSet<String>()
    private var lastNetChangeAt = 0L

    private class NetCall(val method: String, val status: Int, val url: String)

    private fun parseNet(entry: String): NetCall? {
        val parts = entry.split(" ", limit = 3)
        if (parts.size < 3) return null
        return NetCall(parts[0], parts[1].toIntOrNull() ?: 0, parts[2])
    }

    private fun isZealyUrl(url: String): Boolean {
        val host = try {
            android.net.Uri.parse(url).host.orEmpty()
        } catch (_: Exception) {
            ""
        }
        return host.isEmpty() || host.contains("zealy")
    }

    private fun shortUrl(url: String): String = try {
        val u = android.net.Uri.parse(url)
        ((u.host ?: "") + (u.path ?: "")).take(90)
    } catch (_: Exception) {
        url.take(90)
    }

    private val joinUrl = Regex("(join|member|invit|referr)", RegexOption.IGNORE_CASE)

    /**
     * Decides the outcome when the page text alone does not.
     *
     * After a join button was pressed, the result is what Zealy's SERVER answered to the requests
     * the page sent: a successful join request = joined, an error answer = failed with that
     * status. Nothing is counted as joined just because the prompt disappeared.
     *
     * With no prompt at all after 12 s on a community page, the account was already in. That one
     * is still inferred and says so in the reason.
     */
    private fun settle(page: Page, elapsed: Long): InviteRules.Verdict? {
        val now = SystemClock.elapsedRealtime()
        if (clickedAt > 0L) {
            val writes = netSeen.mapNotNull { parseNet(it) }.filter { c ->
                c.method != "GET" && c.method != "HEAD" && c.method != "OPTIONS" && isZealyUrl(c.url)
            }
            val joinCalls = writes.filter { joinUrl.containsMatchIn(it.url) }
            // After Zealy accepts the join, let the page finish what it does next (it sends more
            // requests) instead of navigating away in the middle of it.
            val quiet = now - lastNetChangeAt >= 2500L || now - clickedAt >= 15_000L
            joinCalls.firstOrNull { it.status in 200..299 }?.let {
                if (!quiet) return null
                return InviteRules.Verdict("joined", "Confirmed by Zealy: ${it.method} ${it.status} ${shortUrl(it.url)}")
            }
            val relevant = if (joinCalls.isNotEmpty()) joinCalls else writes
            relevant.firstOrNull { it.status == 0 || it.status >= 400 }?.let {
                return InviteRules.Verdict("failed", "Zealy answered ${it.status} to ${it.method} ${shortUrl(it.url)}")
            }
            writes.firstOrNull { it.status in 200..299 }?.let {
                if (!page.joinVisible && quiet) {
                    return InviteRules.Verdict("joined", "Zealy accepted ${it.method} ${it.status} ${shortUrl(it.url)}, prompt closed")
                }
            }
            if (now - clickedAt >= 10_000L) {
                val reason = if (writes.isEmpty()) {
                    "Join pressed but no request reached Zealy (${page.netTotal} requests seen)"
                } else {
                    "Join pressed, not confirmed: " + writes.joinToString(", ") { "${it.method} ${it.status}" }
                }
                return InviteRules.Verdict("failed", reason)
            }
            return null
        }
        val path = try {
            android.net.Uri.parse(page.url).path ?: ""
        } catch (_: Exception) {
            ""
        }
        if (!page.joinVisible && elapsed >= 12_000L && page.text.length > 100 && path.startsWith("/cw/")) {
            return InviteRules.Verdict("already", "No join prompt shown (likely already a member)")
        }
        return null
    }

    private fun onProbe(t: Int, elapsed: Long, raw: String?) {
        if (t != token || stopped) return
        val page = decode(raw)
        if (page != null) {
            lastUrl = page.url
            lastText = page.text
            lastClicked = page.clicked ?: lastClicked
            val seenBefore = netSeen.size
            netSeen.addAll(page.net)
            if (netSeen.size != seenBefore) lastNetChangeAt = SystemClock.elapsedRealtime()
            val key = page.url + "|" + page.clicked + "|" + page.joinVisible + "|" + page.buttons + "|" + page.net.joinToString(";") + "|" + page.detail.size + "|" + page.text.take(160)
            if (key != lastKey) {
                lastKey = key
                DebugLog.d(
                    "  probe url=${page.url} clicked=${page.clicked} join=${page.joinVisible}" +
                        "\n      buttons=[${page.buttons}]" +
                        "\n      net=[${page.net.joinToString(" ; ")}] seen=${page.netTotal}" +
                        (if (page.detail.isEmpty()) "" else "\n      detail=[${page.detail.joinToString(" ; ")}]") +
                        "\n      text=" + page.text.take(400).replace("\n", " / "),
                )
            }
            if (page.clicked != null && clickedAt == 0L) {
                clickedAt = SystemClock.elapsedRealtime()
                DebugLog.d("  pressed button: ${page.clicked}")
            }
        } else {
            DebugLog.d("  probe returned nothing (raw=${raw?.take(80)})")
        }
        var verdict = page?.let { InviteRules.classify(it.url, it.text) }
        if (verdict == null && page != null) verdict = settle(page, elapsed)
        when {
            verdict != null -> completeCurrent(verdict.status, verdict.reason)
            elapsed > InviteRules.TIMEOUT_MS -> completeCurrent("failed", "Unknown page")
            else -> handler.postDelayed({ guard("poll") { poll(t) } }, InviteRules.POLL_MS)
        }
    }

    /** Any unexpected exception becomes a logged failure for that account instead of a crash. */
    private fun guard(where: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            DebugLog.d("ERROR in $where: ${android.util.Log.getStackTraceString(e)}")
            val run = active ?: return
            if (run.results.any { it.status == "running" }) {
                completeCurrent("failed", "Internal error: ${e.javaClass.simpleName}")
            } else {
                run.error = e.message
                finish("error")
            }
        }
    }

    private fun completeCurrent(status: String, reason: String?) {
        val run = active ?: return
        val item = run.results.firstOrNull { it.status == "running" } ?: return
        complete(item, status, reason, -1L)
    }

    // --- recording --------------------------------------------------------

    /**
     * Store the outcome for [item]. A non-logged-out result also writes the refreshed cookies
     * back to the account, so a session that Zealy renewed stays valid for the next run.
     */
    private fun complete(item: AccountResult, status: String, reason: String?, delayMs: Long) {
        val run = active ?: return
        // A skipped account was never loaded: leave it (and its last-use time) as it was.
        if (reason != SKIPPED_REASON) {
            if (status == "logged_out") {
                AccountStore.updateAfterRun(ctx, item.accountId, emptyMap(), true)
            } else {
                AccountStore.updateAfterRun(ctx, item.accountId, CookieJar.read(), false)
            }
        }

        DebugLog.d("[${item.label}] RESULT $status${if (reason != null) " ($reason)" else ""}")
        item.status = status
        item.at = System.currentTimeMillis()
        item.reason = reason
        run.currentAccountId = null
        // Remember who is in this community, so later runs with a link for it skip the account.
        if (status == "joined" || status == "already") {
            Ledger.slugOf(run.link)?.let { Ledger.add(ctx, it, item.accountId) }
        }
        RunStore.save(ctx, run)
        Notifications.showProgress(ctx, run)
        DevTools.record(ctx, item.label, status, lastUrl, lastText, lastClicked, reason)
        emitProgress(run)

        CookieJar.clear()
        advance(delayMs)
    }

    /**
     * With a target, the list only holds as many waiting accounts as joins are still needed. An
     * account that was already in, needed a re-login or failed does not count, so the next account
     * from the pool is added in its place. When the target is reached nothing is left over.
     */
    private fun refill(run: Run) {
        if (run.target <= 0) return
        val needed = run.target - run.joined
        var waiting = run.results.count { it.at == null }
        while (waiting < needed && run.pool.isNotEmpty()) {
            val id = run.pool.removeAt(0)
            val acc = AccountStore.get(ctx, id) ?: continue
            run.results.add(AccountResult(acc.id, acc.label, "pending"))
            DebugLog.d("[${acc.label}] added to the run to replace an account that did not join")
            waiting++
        }
    }

    private fun advance(delayMs: Long) {
        val run = active ?: return
        if (stopped) {
            finish("stopped")
            return
        }
        if (run.targetReached) {
            DebugLog.d("target reached: ${run.joined} / ${run.target} new joins")
            finish("done")
            return
        }
        refill(run)
        if (run.results.none { it.at == null }) {
            finish("done")
            return
        }
        val wait = if (delayMs >= 0) delayMs else SettingsStore.nextDelayMs(ctx)
        handler.postDelayed({ guard("next") { processNext() } }, wait)
    }

    private fun finish(status: String) {
        val run = active ?: return
        token++
        handler.removeCallbacksAndMessages(null)
        stopped = false

        // The account that was in flight when the run ended was not recorded: leave it pending
        // so "Retry failed only" and a later resume still see it.
        run.results.forEach { if (it.status == "running") it.status = "pending" }
        DebugLog.d("run $status: ${run.processed}/${run.total} processed")
        run.status = status
        run.finishedAt = System.currentTimeMillis()
        run.currentAccountId = null
        RunStore.save(ctx, run)
        RunStore.addHistory(ctx, run)
        Notifications.cancelProgress(ctx)
        Notifications.finished(ctx, run)
        CookieJar.clear()
        destroyWeb()
        emitProgress(run)
        listeners.forEach { it.onFinished(run) }
        active = null
    }

    private fun destroyWeb() {
        val w = web ?: return
        web = null
        try {
            w.stopLoading()
            w.destroy()
        } catch (_: Exception) {
        }
    }

    private fun emitProgress(run: Run) {
        listeners.forEach { it.onProgress(run) }
    }

    // --- page data --------------------------------------------------------

    private data class Page(
        val url: String,
        val text: String,
        val clicked: String?,
        val joinVisible: Boolean = false,
        val buttons: String = "",
        /** Requests the page sent after the button was pressed: "POST 200 https://host/path". */
        val net: List<String> = emptyList(),
        /** Bodies and answers of join-related calls: "POST 200 https://host/path body=... resp=...". */
        val detail: List<String> = emptyList(),
        val netTotal: Int = 0,
    )

    /** evaluateJavascript hands back a JSON-encoded string containing our JSON payload. */
    private fun decode(raw: String?): Page? {
        if (raw == null || raw.isEmpty() || raw == "null") return null
        return try {
            val value = JSONTokener(raw).nextValue()
            val json = when (value) {
                is String -> value
                is JSONObject -> value.toString()
                else -> return null
            }
            val o = JSONObject(json)
            Page(
                url = o.optString("url"),
                text = o.optString("text"),
                clicked = if (o.isNull("clicked")) null else o.optString("clicked"),
                joinVisible = o.optBoolean("joinVisible", false),
                buttons = o.optJSONArray("buttons")?.let { arr ->
                    (0 until arr.length()).joinToString(" | ") { arr.optString(it) }
                } ?: "",
                net = o.optJSONArray("net")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                } ?: emptyList(),
                detail = o.optJSONArray("detail")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                } ?: emptyList(),
                netTotal = o.optInt("netTotal", 0),
            )
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        /** Reason shown for an expired account that a run skipped without opening Zealy. */
        const val SKIPPED_REASON = "Needs re-login (skipped)"

        @Volatile private var instance: RunEngine? = null

        fun get(ctx: Context): RunEngine = instance ?: synchronized(this) {
            instance ?: RunEngine(ctx.applicationContext).also { instance = it }
        }
    }
}

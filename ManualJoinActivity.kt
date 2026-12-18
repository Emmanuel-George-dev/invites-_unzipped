package io.zealyinvites.app

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Debug builds only. Opens the invite link for ONE saved account in a visible browser so the
 * person can press Join by hand. Every request the page sends is written to the run log, which
 * shows exactly what a manual join does, to compare with an automatic one.
 */
class ManualJoinActivity : Activity() {
    companion object {
        const val EXTRA_ACCOUNT_ID = "accountId"
        const val EXTRA_LINK = "link"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var accountId = ""
    private var label = ""
    private var seen = 0
    private var started = false

    private val poll = object : Runnable {
        override fun run() {
            val w = web ?: return
            w.evaluateJavascript(InviteRules.manualScript(seen)) { raw -> onNet(raw) }
            handler.postDelayed(this, 1500L)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        accountId = intent.getStringExtra(EXTRA_ACCOUNT_ID) ?: ""
        val link = intent.getStringExtra(EXTRA_LINK) ?: ""
        val account = AccountStore.get(this, accountId)
        if (account == null || !link.startsWith("http")) {
            Toast.makeText(this, "Account or link missing.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        label = account.label
        CookieJar.inject(account.cookies)
        started = true
        DebugLog.d("[by hand: $label] opened $link")

        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            fitsSystemWindows = true
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val title = TextView(this).apply {
            text = "By hand: $label"
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#111111"))
        }
        val done = Button(this).apply {
            text = "Done"
            setOnClickListener { finish() }
        }
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(done)
        val hint = TextView(this).apply {
            text = "Press Join yourself. Every request is written to the Run log. Tap Done when finished."
            textSize = 12f
            setTextColor(Color.parseColor("#666666"))
            setPadding(dp(12), 0, dp(12), dp(6))
        }
        val w = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    DebugLog.d("[by hand: $label] page finished: $url")
                }
            }
        }
        web = w
        root.addView(bar)
        root.addView(hint)
        root.addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        w.loadUrl(link)
        handler.postDelayed(poll, 1500L)
    }

    private fun onNet(raw: String?) {
        if (raw == null || raw == "null") return
        try {
            val inner = JSONTokener(raw).nextValue() as? String ?: return
            val o = JSONObject(inner)
            val items = o.optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) DebugLog.d("[by hand: $label] ${items.optString(i)}")
            }
            seen = o.optInt("total", seen)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (started) {
            started = false
            try {
                AccountStore.updateAfterRun(this, accountId, CookieJar.read(), false)
            } catch (_: Exception) {
            }
            CookieJar.clear()
            DebugLog.d("[by hand: $label] closed")
        }
        web?.destroy()
        web = null
        super.onDestroy()
    }
}

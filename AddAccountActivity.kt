package io.zealyinvites.app

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * The native "add account" screen: a plain WebView on Zealy's login page. The user logs in by
 * hand (password, Google, Discord — whatever Zealy offers), taps Save, and the resulting cookies
 * are copied into the encrypted store. No credentials ever touch this app.
 */
class AddAccountActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ACCOUNT_ID = "accountId"

        /** Input: the id of an existing account whose session should be replaced ("Log in again"). */
        const val EXTRA_REPLACE_ID = "replaceId"
        private const val LOGIN_URL = "https://zealy.io/login"
        private const val POLL_MS = 700L
    }

    private lateinit var web: WebView
    private lateinit var status: TextView
    private lateinit var saveButton: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var loggedIn = false
    private var saved = false
    private var replaceId: String? = null

    private val poll = object : Runnable {
        override fun run() {
            checkSession()
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        replaceId = intent.getStringExtra(EXTRA_REPLACE_ID)

        // A fresh login must not inherit the previous account's session.
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.removeAllCookies(null)
        cm.flush()

        setContentView(buildLayout())

        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                checkSession()
            }
        }
        web.webChromeClient = WebChromeClient()
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        cm.setAcceptThirdPartyCookies(web, true)

        web.loadUrl(LOGIN_URL)
        handler.postDelayed(poll, POLL_MS)
    }

    // --- UI ---------------------------------------------------------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F7F7F7"))
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val cancel = TextView(this).apply {
            text = "Cancel"
            textSize = 15f
            setTextColor(Color.parseColor("#666666"))
            setPadding(dp(8), dp(10), dp(16), dp(10))
            setOnClickListener { finish() }
        }

        val title = TextView(this).apply {
            text = if (replaceId != null) "Log in again" else "Add account"
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#111111"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        saveButton = TextView(this).apply {
            text = "Save"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#B3177A"))
            alpha = 0.35f
            isEnabled = false
            setPadding(dp(16), dp(10), dp(8), dp(10))
            setOnClickListener { onSave() }
        }

        bar.addView(cancel)
        bar.addView(title)
        bar.addView(saveButton)

        status = TextView(this).apply {
            text = if (replaceId != null) {
                "Log in to the same Zealy account again. Its saved session will be replaced."
            } else {
                "Log in to Zealy. The session is saved, not your password."
            }
            textSize = 12.5f
            setTextColor(Color.parseColor("#777777"))
            setBackgroundColor(Color.WHITE)
            setPadding(dp(20), 0, dp(20), dp(10))
        }

        web = WebView(this)
        root.addView(bar)
        root.addView(status)
        root.addView(
            web,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        return root
    }

    // --- session ----------------------------------------------------------

    private fun checkSession() {
        if (loggedIn || saved) return
        val cookies = CookieJar.read()
        if (cookies.containsKey("user_metadata")) {
            loggedIn = true
            status.text = if (replaceId != null) "Logged in. Tap Save to replace the saved session." else "Logged in. Tap Save to keep this account."
            status.setTextColor(Color.parseColor("#1B7F4B"))
            saveButton.alpha = 1f
            saveButton.isEnabled = true
        }
    }

    private fun onSave() {
        if (saved) return
        val cookies = CookieJar.read()
        if (!cookies.containsKey("user_metadata")) {
            Toast.makeText(this, "Zealy has not finished signing in yet.", Toast.LENGTH_SHORT).show()
            return
        }

        val rid = replaceId
        if (rid != null) {
            refresh(rid, cookies)
            return
        }

        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            hint = "Account ${AccountStore.count(this@AddAccountActivity) + 1}"
            setSingleLine()
            setText("Account ${AccountStore.count(this@AddAccountActivity) + 1}")
        }

        val box = android.widget.FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }

        AlertDialog.Builder(this)
            .setTitle("Name this account")
            .setMessage("Only you see this label.")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ -> persist(cookies, input.text.toString()) }
            .show()
    }

    private fun persist(cookies: Map<String, String>, label: String) {
        try {
            val account = AccountStore.add(this, label, cookies)
            saved = true
            setResult(RESULT_OK, Intent().putExtra(EXTRA_ACCOUNT_ID, account.id))
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "Could not save the account.", Toast.LENGTH_LONG).show()
        }
    }

    /** "Log in again": swap the new session into the existing account. */
    private fun refresh(id: String, cookies: Map<String, String>) {
        try {
            if (!AccountStore.refreshSession(this, id, cookies)) {
                Toast.makeText(this, "That account no longer exists.", Toast.LENGTH_LONG).show()
                return
            }
            saved = true
            setResult(RESULT_OK, Intent().putExtra(EXTRA_ACCOUNT_ID, id))
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "Could not save the session.", Toast.LENGTH_LONG).show()
        }
    }

    // --- lifecycle --------------------------------------------------------

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::web.isInitialized) {
            web.loadUrl("about:blank")
            web.destroy()
        }
        super.onDestroy()
    }
}

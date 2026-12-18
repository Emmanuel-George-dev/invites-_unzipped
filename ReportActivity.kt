package io.zealyinvites.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** Plain native text viewer with Copy / Share. Used for the run log and for crash reports. */
open class ReportActivity : Activity() {
    protected open fun heading(): String = "Debug log"
    protected open fun body(): String =
        DebugLog.read(this).ifEmpty { "Nothing logged yet. Run an invite, then open this again." }
    protected open fun canClear(): Boolean = true

    private lateinit var textView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val full = body()
        val shown = full.takeLast(60_000)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0D0D"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            fitsSystemWindows = true
        }
        val title = TextView(this).apply {
            text = heading()
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(8))
        }
        textView = TextView(this).apply {
            text = shown
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#D8D8D8"))
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(textView) }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        fun button(label: String, onClick: () -> Unit) {
            val b = Button(this).apply {
                text = label
                textSize = 13f
                setOnClickListener { onClick() }
            }
            row.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        button("Copy") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("log", full))
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
        }
        button("Share") {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, shown)
            }
            startActivity(Intent.createChooser(send, "Share"))
        }
        if (canClear()) {
            button("Clear") {
                DebugLog.clear(this)
                textView.text = "Cleared."
            }
        }
        button("Close") { finish() }

        root.addView(title)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(row)
        setContentView(root)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }
}

/** Opened by the run notification's "Log" action and by the "Run finished" note (debug builds). */
class LogActivity : ReportActivity() {
    override fun heading(): String = "Run log"
}

/** Opened automatically when the app crashes (debug builds). Runs in its own process. */
class CrashActivity : ReportActivity() {
    override fun heading(): String = "Invite Manager crashed. Copy this and send it."
    override fun canClear(): Boolean = false
    override fun body(): String = try {
        File(filesDir, CrashReporter.FILE).readText()
    } catch (_: Exception) {
        "No crash report found."
    }
}

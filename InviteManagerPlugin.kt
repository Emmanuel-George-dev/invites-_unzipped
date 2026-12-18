package io.zealyinvites.app

import android.app.Activity
import android.content.Intent
import androidx.activity.result.ActivityResult
import com.getcapacitor.annotation.ActivityCallback
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import org.json.JSONArray
import org.json.JSONObject

/**
 * The bridge the React app talks to. Every method here maps 1:1 to
 * `InviteManagerPlugin` in src/lib/native.ts.
 */
@CapacitorPlugin(name = "InviteManager")
class InviteManagerPlugin : Plugin() {

    /** Set while the native login screen is open, so only one can be open at a time. */
    private var addAccountCall: PluginCall? = null

    private val engineListener = object : RunEngine.Listener {
        override fun onProgress(run: Run) {
            notifyListeners("runProgress", statusJson())
        }

        override fun onFinished(run: Run) {
            notifyListeners("runProgress", statusJson())
        }
    }

    override fun load() {
        RunEngine.get(context).addListener(engineListener)
    }

    override fun handleOnDestroy() {
        RunEngine.get(context).removeListener(engineListener)
        super.handleOnDestroy()
    }

    // --- status -----------------------------------------------------------

    private fun statusJson(): JSObject {
        val engine = RunEngine.get(context)
        val run = engine.current() ?: RunStore.current(context)
        return JSObject()
            .put("state", run?.status ?: "idle")
            .put("run", run?.toJson() ?: JSONObject.NULL)
            .put("accountCount", AccountStore.count(context))
    }

    @PluginMethod
    fun getStatus(call: PluginCall) {
        call.resolve(statusJson())
    }

    // --- accounts ---------------------------------------------------------

    @PluginMethod
    fun listAccounts(call: PluginCall) {
        val arr = JSArray()
        AccountStore.list(context).forEach { arr.put(JSObject.fromJSONObject(it.toPublicJson())) }
        call.resolve(JSObject().put("accounts", arr).put("max", AccountStore.MAX))
    }

    @PluginMethod
    fun startAddAccount(call: PluginCall) {
        val act = activity
        if (act == null) {
            call.reject("The app is not in the foreground.")
            return
        }
        if (addAccountCall != null) {
            call.reject("The login screen is already open.")
            return
        }
        // The login screen clears the shared cookie jar, which would break a run in progress.
        if (RunEngine.get(context).isRunning()) {
            call.reject("Stop the run before logging in.")
            return
        }
        addAccountCall = call
        val intent = Intent(act, AddAccountActivity::class.java)
        // accountId = "Log in again" for an existing account instead of adding a new one.
        call.getString("accountId")?.let { intent.putExtra(AddAccountActivity.EXTRA_REPLACE_ID, it) }
        startActivityForResult(call, intent, "addAccountResult")
    }

    @ActivityCallback
    private fun addAccountResult(call: PluginCall?, result: ActivityResult) {
        addAccountCall = null
        if (result.resultCode == Activity.RESULT_OK) {
            val id = result.data?.getStringExtra(AddAccountActivity.EXTRA_ACCOUNT_ID)
            val account = id?.let { AccountStore.get(context, it) }
            notifyListeners("accountsChanged", JSObject())
            call?.resolve(
                JSObject()
                    .put("added", true)
                    .put("account", account?.let { JSObject.fromJSONObject(it.toPublicJson()) } ?: JSONObject.NULL),
            )
        } else {
            call?.resolve(JSObject().put("added", false))
        }
    }

    @PluginMethod
    fun removeAccount(call: PluginCall) {
        val id = call.getString("id")
        if (id == null) {
            call.reject("Missing account id.")
            return
        }
        AccountStore.remove(context, id)
        notifyListeners("accountsChanged", JSObject())
        call.resolve()
    }

    @PluginMethod
    fun removeAllAccounts(call: PluginCall) {
        AccountStore.clear(context)
        notifyListeners("accountsChanged", JSObject())
        call.resolve()
    }

    // --- runs -------------------------------------------------------------

    @PluginMethod
    fun startRun(call: PluginCall) {
        val link = call.getString("link")?.trim().orEmpty()
        if (!link.startsWith("http://") && !link.startsWith("https://")) {
            call.reject("Enter a valid invite link.")
            return
        }

        val engine = RunEngine.get(context)
        if (engine.isRunning()) {
            call.reject("A run is already in progress.")
            return
        }

        val accounts = AccountStore.list(context)
        if (accounts.isEmpty()) {
            call.reject("Add an account first.")
            return
        }

        // onlyIds is used by "Retry failed only": keep the given order, ignore unknown ids.
        val raw = call.getArray("onlyIds")
        val onlyIds = mutableListOf<String>()
        if (raw != null) {
            for (i in 0 until raw.length()) {
                val v = raw.optString(i, "")
                if (v.isNotEmpty()) onlyIds.add(v)
            }
        }
        val chosen = if (onlyIds.isEmpty()) accounts else accounts.filter { it.id in onlyIds }
        if (chosen.isEmpty()) {
            call.reject("No accounts to run.")
            return
        }

        // Accounts already in this community (remembered from earlier runs) are skipped.
        val slug = Ledger.slugOf(link)
        val inCommunity = if (slug != null) Ledger.used(context, slug) else emptySet()
        val usable = chosen.filter { it.id !in inCommunity }
        if (usable.isEmpty()) {
            call.reject("All your accounts are already in ${slug ?: "this community"}.")
            return
        }

        // How many NEW joins the user wants (0 = every account).
        val target = (call.getInt("target") ?: 0).coerceIn(0, 100)

        // With a target, only that many accounts start in the list. Healthy sessions go first, and
        // the others wait in the pool: whenever one does not join, the next one is pulled in.
        val ordered = if (target > 0) usable.sortedBy { if (it.health == "ok") 0 else 1 } else usable
        val first = if (target > 0) ordered.take(target) else ordered
        val waiting = if (target > 0) ordered.drop(target).map { it.id } else emptyList()

        val settings = SettingsStore.toJson(context)
        val run = Run.new(
            link = link,
            accounts = first,
            delayMin = settings.optInt("delayMin", 3),
            delayMax = settings.optInt("delayMax", 8),
            retry = onlyIds.isNotEmpty(),
            target = target,
            pool = waiting,
        )

        // Persist + start first, then raise the service: the service sees an active run and just
        // shows the progress notification.
        try {
            DebugLog.d("startRun: ${usable.size} accounts (${chosen.size - usable.size} already in ${slug ?: "-"}), target=$target")
            engine.start(run)
            RunService.start(context)
            call.resolve(JSObject().put("runId", run.id))
        } catch (e: Exception) {
            DebugLog.d("startRun failed: ${android.util.Log.getStackTraceString(e)}")
            call.reject("Could not start: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    @PluginMethod
    fun stopRun(call: PluginCall) {
        RunEngine.get(context).stop()
        call.resolve()
    }

    @PluginMethod
    fun getHistory(call: PluginCall) {
        val arr = JSArray()
        RunStore.history(context).forEach { arr.put(it.toJson()) }
        call.resolve(JSObject().put("runs", arr))
    }

    @PluginMethod
    fun clearHistory(call: PluginCall) {
        RunStore.clearHistory(context)
        call.resolve()
    }

    // --- settings ---------------------------------------------------------

    @PluginMethod
    fun getSettings(call: PluginCall) {
        call.resolve(JSObject.fromJSONObject(SettingsStore.toJson(context)))
    }

    @PluginMethod
    fun setSettings(call: PluginCall) {
        val current = SettingsStore.toJson(context)
        val min = call.getInt("delayMin") ?: current.optInt("delayMin", 3)
        val max = call.getInt("delayMax") ?: current.optInt("delayMax", 8)
        call.resolve(JSObject.fromJSONObject(SettingsStore.save(context, min, max)))
    }

    // --- debug ------------------------------------------------------------

    @PluginMethod
    fun getDebug(call: PluginCall) {
        if (!DevTools.ENABLED) {
            call.reject("Debug tools are not part of a release build.")
            return
        }
        val page = DevTools.last(context)
        call.resolve(JSObject().put("page", page?.let { JSObject.fromJSONObject(it) } ?: JSONObject.NULL))
    }

    /** Which saved accounts are already in the community of this invite link (from earlier runs). */
    @PluginMethod
    fun getLedger(call: PluginCall) {
        val link = call.getString("link")?.trim().orEmpty()
        val slug = Ledger.slugOf(link)
        val ids = JSONArray()
        if (slug != null) {
            val saved = AccountStore.list(context).map { it.id }.toSet()
            Ledger.used(context, slug).filter { it in saved }.forEach { ids.put(it) }
        }
        call.resolve(JSObject().put("community", slug ?: JSONObject.NULL).put("usedIds", ids))
    }

    /** Forget which accounts are in the community of this invite link. */
    @PluginMethod
    fun clearLedger(call: PluginCall) {
        val slug = Ledger.slugOf(call.getString("link")?.trim().orEmpty())
        if (slug == null) {
            call.reject("That is not a community invite link.")
            return
        }
        Ledger.clear(context, slug)
        call.resolve()
    }

    @PluginMethod
    fun getLog(call: PluginCall) {
        if (!DevTools.ENABLED) {
            call.reject("The run log is not part of a release build.")
            return
        }
        call.resolve(JSObject().put("log", DebugLog.read(context).takeLast(80_000)))
    }

    /** Debug builds: open the invite for one account in a visible browser, to join by hand. */
    @PluginMethod
    fun openByHand(call: PluginCall) {
        if (!DevTools.ENABLED) {
            call.reject("By-hand mode is not part of a release build.")
            return
        }
        val id = call.getString("accountId")
        val link = call.getString("link") ?: ""
        if (id == null || !link.startsWith("http")) {
            call.reject("An account and an invite link are required.")
            return
        }
        if (RunEngine.get(context).isRunning()) {
            call.reject("Stop the run first.")
            return
        }
        val intent = Intent(context, ManualJoinActivity::class.java)
        intent.putExtra(ManualJoinActivity.EXTRA_ACCOUNT_ID, id)
        intent.putExtra(ManualJoinActivity.EXTRA_LINK, link)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        call.resolve()
    }

    @PluginMethod
    fun clearLog(call: PluginCall) {
        if (!DevTools.ENABLED) {
            call.reject("The run log is not part of a release build.")
            return
        }
        DebugLog.clear(context)
        call.resolve()
    }
}

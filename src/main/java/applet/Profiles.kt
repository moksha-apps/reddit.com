package applet

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import java.security.SecureRandom
import kotlinx.coroutines.*

/** Only local slot numbers and opaque handles are visible before verification. */
class Profiles(private val context: Context) {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val handles = Regex("[0-9a-f]{32}")
    val order = mutableStateListOf<String>().apply {
        addAll(prefs.getString("order", "default").orEmpty().split(",").filter { it == "default" || handles.matches(it) }.distinct())
        if ("default" !in this) add("default")
    }
    val current = prefs.getString("active", null)?.takeIf { it in order } ?: "default"
    val handle get() = current.takeUnless { it == "default" }
    var switching by mutableStateOf(false)
        private set

    fun label(id: String) = if (id == "default") "Main account" else "Account " + prefs.getInt("number.$id", 0)

    fun local() = context.getSharedPreferences("local.$current", Context.MODE_PRIVATE)

    fun move(id: String, by: Int) {
        val index = order.indexOf(id)
        if (index < 0 || index + by !in order.indices) return
        order.add(index + by, order.removeAt(index))
        prefs.edit().putString("order", order.joinToString(",")).apply()
    }

    /** The slot disappears immediately. Erasure is retried before opening a new session. */
    suspend fun clean() = withContext(Dispatchers.IO) {
        for (id in prefs.getStringSet("pending", emptySet()).orEmpty().toList()) {
            if (!handles.matches(id) || id in order) continue
            if (!context.getSharedPreferences("local.$id", Context.MODE_PRIVATE).edit().clear().commit()) continue
            val removed = try { Session.removeProfile(context, Bindings.CONFIG, Bindings.MODULE, id) }
                catch (_: ClientFailure) { false }
            if (removed) prefs.edit().putStringSet("pending", prefs.getStringSet("pending", emptySet()).orEmpty() - id).commit()
        }
    }

    val pending get() = prefs.getStringSet("pending", emptySet()).orEmpty().isNotEmpty()

    fun select(app: App, target: String? = null, remove: String? = null) {
        if (switching || target != null && target !in order || remove == "default") return
        app.hide()
        switching = true
        app.scope.launch {
            try {
                val live = app.live
                if (live != null) {
                    val idle = withTimeoutOrNull(4_000) { while (live.actions.busy) delay(100); true }
                    if (idle != true) {
                        app.tell("A change is still pending. Check it on Reddit before switching.")
                        return@launch
                    }
                    val flushed = try { withTimeoutOrNull(3_000) { live.session.flushProfile() } }
                        catch (_: ClientFailure) { false }
                    if (flushed != true) prefs.edit().putBoolean("unconfirmed.$current", true).apply()
                }
                if (remove != null && remove !in order || target != null && target !in order) return@launch
                val next = order.toMutableList()
                val edit = prefs.edit()
                val destination = target ?: ByteArray(16).also { SecureRandom().nextBytes(it) }
                    .joinToString("") { "%02x".format(it) }.also {
                        next.add(it)
                        val n = prefs.getInt("last", 1) + 1
                        edit.putInt("number.$it", n).putInt("last", n)
                    }
                if (remove != null) {
                    next.remove(remove)
                    edit.remove("number.$remove").remove("unconfirmed.$remove")
                        .putStringSet("pending", prefs.getStringSet("pending", emptySet()).orEmpty() + remove)
                }
                if (destination !in next) return@launch
                val saved = withContext(Dispatchers.IO) {
                    edit.putString("order", next.joinToString(",")).putString("active", destination).commit()
                }
                if (!saved) { app.tell("Couldn’t save the account choice."); return@launch }
                app.end()
                live?.session?.close()
                app.context.recreate()
            } finally { switching = false }
        }
    }

    fun wasUnconfirmed(): Boolean {
        val key = "unconfirmed.$current"
        val value = prefs.getBoolean(key, false)
        if (value) prefs.edit().remove(key).apply()
        return value
    }
}

@Composable
fun Accounts(app: App) {
    val profiles = app.profiles
    SheetTitle("Accounts on this phone")
    profiles.order.forEachIndexed { index, id ->
        val active = profiles.current == id
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SheetChoice(profiles.label(id), active) { if (active) app.hide() else profiles.select(app, id) }
            }
            if (index > 0) Tap(Icons.Up, "Move up") { profiles.move(id, -1) }
            if (index < profiles.order.lastIndex) Tap(Icons.Down, "Move down") { profiles.move(id, 1) }
            if (id != "default") Tap(Icons.Trash, "Remove " + profiles.label(id)) {
                app.ask("Remove " + profiles.label(id) + "?", "This clears its sign-in and local drafts on this phone. Your Reddit account stays open on other devices.", "Remove") {
                    profiles.select(app, if (active) "default" else profiles.current, id)
                }
            }
        }
    }
    SheetRow("Add another account", Icons.Plus) { profiles.select(app) }
    Label("Each account uses a separate browser profile. To disconnect the main account, sign out on Reddit.", Modifier.padding(20.dp), 14, colors.quiet)
    if (profiles.pending) Label("Some browser data still needs removal. Reopen the app to retry.", Modifier.padding(20.dp), 14, colors.danger)
}

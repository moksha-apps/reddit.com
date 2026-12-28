package applet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import java.security.SecureRandom
import org.json.JSONObject
import kotlinx.coroutines.*

/** What an account looked like when it was last proven here. It holds nothing that is private on Reddit. */
class Face(val name: String, val icon: String, val karma: Long)

/** The accounts on this phone, each in a browser profile of its own. Until somebody is verified they only have numbers. */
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

    private val faces = mutableStateMapOf<String, Face>().apply {
        for (id in order) prefs.getString("face.$id", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?.let { put(id, Face(it.optString("name"), it.optString("icon"), it.optLong("karma", -1))) }
    }
    /** Somebody is proven to be here, so the names may be read. */
    var known by mutableStateOf(false)
    fun face(id: String) = if (known) faces[id] else null

    fun keep(face: Face?) {
        if (face == null) faces.remove(current) else faces[current] = face
        prefs.edit().putString("face.$current", face?.let { JSONObject().put("name", it.name).put("icon", it.icon).put("karma", it.karma).toString() }).apply()
    }

    /** Reddit ended the sign-in of the account in use. */
    var lapsed by mutableStateOf(false)
        private set
    fun lapse() { if (faces.containsKey(current)) { lapsed = true; keep(null) } }

    /** A link from another app asks which account opens it. */
    var asks by mutableStateOf(prefs.getBoolean("asks", true))
        private set
    fun ask(on: Boolean) { asks = on; prefs.edit().putBoolean("asks", on).apply() }

    fun name(id: String) = face(id)?.let { "u/" + it.name } ?: label(id)
    fun drafts(id: String) = context.getSharedPreferences("local.$id", Context.MODE_PRIVATE).all.keys.count { ".draft." in it }

    /** The account that was left for this one, said once. */
    fun left() = prefs.getString("left", null)?.takeIf { it in order }.also { prefs.edit().remove("left").apply() }
    /** This profile was opened to sign in, said once. */
    fun joining() = prefs.getBoolean("joining", false).also { if (it) prefs.edit().remove("joining").apply() }

    /** A sign-in that was started from the account [from] and has not ended. It [made] its own slot, or uses one that was here before. */
    class Attempt(val slot: String, val from: String, val made: Boolean)
    val attempt get() = prefs.getString("attempt", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        ?.let { Attempt(it.optString("slot"), it.optString("from"), it.optBoolean("made")) }?.takeIf { it.slot == current }
    /** Somebody is signed in here, so this slot is an account like any other. */
    fun joined() = prefs.edit().remove("joining").remove("attempt").apply()

    fun label(id: String) = if (id == "default") "Main account" else "Account " + prefs.getInt("number.$id", 0)

    fun local() = context.getSharedPreferences("local.$current", Context.MODE_PRIVATE)

    fun move(id: String, by: Int) {
        val index = order.indexOf(id)
        if (by == 0 || index < 0 || index + by !in order.indices) return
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

    fun select(app: App, id: String) = change(app) { edit, order ->
        if (id != current) edit.putString("left", current)
        id.takeIf { it in order }
    }

    /** Opens a new slot to sign in, or the slot [id] again. */
    fun join(app: App, id: String? = null) = change(app) { edit, order ->
        val slot = id ?: ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.also {
            order += it
            val number = prefs.getInt("last", 1) + 1
            edit.putInt("number.$it", number).putInt("last", number)
        }
        edit.putString("left", current).putBoolean("joining", true)
            .putString("attempt", JSONObject().put("slot", slot).put("from", current).put("made", id == null).toString())
        slot.takeIf { it in order }
    }

    /**
     * Ends a sign-in without an account and goes back to where it started. Its slot goes only when this attempt made
     * it, Reddit says that nobody is signed in there, and nothing was ever kept in it.
     */
    fun abandon(app: App) = change(app) { edit, order ->
        val attempt = attempt ?: return@change null
        val unused = attempt.made && app.live?.account?.phase == Phase.SIGN_IN && attempt.slot != attempt.from && local().all.isEmpty()
        if (unused) erase(edit, order, attempt.slot)
        attempt.from.takeIf { it in order } ?: "default"
    }

    /** Takes an account off this phone. Only the reader's own answer to that question may lead here. */
    fun remove(app: App, id: String) = change(app) { edit, order ->
        erase(edit, order, id)
        if (id == current) "default" else current
    }

    /** The first account always stays. */
    private fun erase(edit: SharedPreferences.Editor, order: MutableList<String>, id: String) {
        if (id == "default" || !order.remove(id)) return
        edit.remove("number.$id").remove("unconfirmed.$id").remove("face.$id")
            .putStringSet("pending", prefs.getStringSet("pending", emptySet()).orEmpty() + id)
    }

    /** Lets pending writes end, stores what [plan] changes and opens the slot it names. Without a name nothing is stored. */
    private fun change(app: App, plan: (SharedPreferences.Editor, MutableList<String>) -> String?) {
        if (switching) return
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
                val next = order.toMutableList()
                val edit = prefs.edit().remove("left").remove("joining").remove("attempt")
                val destination = plan(edit, next) ?: return@launch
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

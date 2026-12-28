package applet

import android.content.Context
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

    fun select(app: App, target: String? = null, remove: String? = null, join: Boolean = target == null) {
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
                    edit.remove("number.$remove").remove("unconfirmed.$remove").remove("face.$remove")
                        .putStringSet("pending", prefs.getStringSet("pending", emptySet()).orEmpty() + remove)
                }
                if (destination !in next) return@launch
                if (remove == null && destination != current) edit.putString("left", current) else edit.remove("left")
                edit.putBoolean("joining", join)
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

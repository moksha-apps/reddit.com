package applet

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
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
    init { restore() }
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

    /** The account that was left for this one, said once. It is forgotten when this one turns out to be signed out. */
    fun left() = prefs.getString("left", null)?.takeIf { it in order }.also { prefs.edit().remove("left").apply() }
    /** A slot where nobody has been proven since it was made or brought back. Only the reader removes it. */
    fun unfinished(id: String) = prefs.getBoolean("unfinished.$id", false)
    /** The slots with an account that can be used. */
    val ready get() = order.filterNot(::unfinished)

    /**
     * A sign-in in the slot in use that has not ended. It was started from the account [from], and [made] its own slot
     * or uses one that was started before. Reddit's page was [shown] for it once. It is kept until somebody is proven
     * here or it is cancelled, so closing the applet does not lose the way back. Cancelling never erases the slot.
     */
    class Attempt(val slot: String, val from: String, val made: Boolean, val shown: Boolean) {
        val text get() = JSONObject().put("slot", slot).put("from", from).put("made", made).put("shown", shown).toString()
    }
    var attempt by mutableStateOf(prefs.getString("attempt", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        ?.let { Attempt(it.optString("slot"), it.optString("from").takeIf { from -> from in order } ?: "default", it.optBoolean("made"), it.optBoolean("shown")) }
        ?.takeIf { it.slot == current })
        private set
    /** Stored before any page of Reddit's is shown for an attempt, so it opens by itself only once. False when it could not be stored. */
    suspend fun expose(): Boolean {
        val open = attempt?.takeIf { !it.shown } ?: return true
        val seen = Attempt(open.slot, open.from, open.made, true)
        if (!withContext(Dispatchers.IO) { prefs.edit().putString("attempt", seen.text).commit() }) return false
        attempt = seen
        return true
    }
    /** Somebody is proven here, so this slot is an account like any other. Returns the account that was left for it. */
    fun joined(): String? {
        val from = attempt?.from
        attempt = null
        prefs.edit().remove("attempt").remove("unfinished.$current").apply()
        return from
    }

    fun label(id: String) = if (id == "default") "Main account" else "Account " + prefs.getInt("number.$id", 0)

    fun local() = context.getSharedPreferences("local.$current", Context.MODE_PRIVATE)

    fun move(id: String, by: Int) {
        val index = order.indexOf(id)
        if (by == 0 || index < 0 || index + by !in order.indices) return
        order.add(index + by, order.removeAt(index))
        prefs.edit().putString("order", order.joinToString(",")).apply()
    }

    /**
     * Earlier versions queued a slot for erasure when a sign-in was cancelled, also one that held an account, and under
     * the same name as one the reader had removed. Those records erase nothing any more. Their slots come back as
     * unfinished, and the reader decides again. One edit does it all, so the old record stays until this is stored.
     */
    private fun restore() {
        val old = prefs.getStringSet("pending", null).orEmpty().filter { handles.matches(it) && it !in order }
        val edit = prefs.edit()
        var last = prefs.getInt("last", 1)
        for (id in old) { order.add(id); edit.putInt("number.$id", ++last).putBoolean("unfinished.$id", true) }
        // Neither did they mark the slot of a sign-in that had not ended.
        val begun = prefs.getString("attempt", null)?.let { runCatching { JSONObject(it) }.getOrNull() }?.takeIf { it.optBoolean("made") }?.optString("slot")
            ?: current.takeIf { prefs.getBoolean("joining", false) && prefs.getString("face.$it", null) == null }
        if (begun != null && begun != "default" && begun in order) edit.putBoolean("unfinished.$begun", true)
        if (old.isNotEmpty()) edit.putInt("last", last).putString("order", order.joinToString(","))
        edit.remove("pending").remove("joining").apply()
    }

    /** What the reader removed. The slot disappears immediately, and its erasure is tried again before a new session opens. */
    private val removals get() = prefs.getStringSet("removals.2", null).orEmpty()
    val pending get() = removals.isNotEmpty()

    suspend fun clean() = withContext(Dispatchers.IO) {
        for (id in removals.toList()) {
            if (!handles.matches(id) || id in order) continue
            if (!context.getSharedPreferences("local.$id", Context.MODE_PRIVATE).edit().clear().commit()) continue
            val removed = try { Session.removeProfile(context, Bindings.CONFIG, Bindings.MODULE, id) }
                catch (_: ClientFailure) { false }
            if (removed) prefs.edit().putStringSet("removals.2", removals - id).commit()
        }
    }

    fun select(app: App, id: String, link: String? = null) = change(app, link) { edit, order ->
        if (id != current) edit.putString("left", current)
        id.takeIf { it in order }
    }

    /** Opens a new slot to sign in, or the slot [id] again. The one in use goes on when its sign-in has not ended. */
    fun join(app: App, id: String? = null) {
        val open = attempt
        if (open != null && (id ?: open.slot.takeIf { open.made }) == current) { app.signIn(); return }
        change(app) { edit, order ->
            val slot = id ?: ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.also {
                order += it
                val number = prefs.getInt("last", 1) + 1
                edit.putInt("number.$it", number).putInt("last", number).putBoolean("unfinished.$it", true)
            }
            // Back still leads to the account that was in use before the first of several tries.
            edit.putString("attempt", Attempt(slot, open?.from?.takeIf { it in order } ?: current, id == null || unfinished(id), false).text)
            slot.takeIf { it in order }
        }
    }

    /** Leaves a sign-in and goes back to where it started. Its slot stays in the list as unfinished. */
    fun abandon(app: App) = change(app) { _, order -> attempt?.let { open -> open.from.takeIf { it in order } ?: "default" } }

    /** Takes an account off this phone. Nothing else erases one, and only the reader's own answer to that question leads here. The first account always stays. */
    fun remove(app: App, id: String) = change(app) { edit, order ->
        if (id != "default" && order.remove(id)) edit.remove("number.$id").remove("unconfirmed.$id").remove("face.$id").remove("unfinished.$id")
            .putStringSet("removals.2", removals + id)
        if (id == current) attempt?.from?.takeIf { it in order } ?: "default" else current
    }

    /** Lets pending writes end, stores what [plan] changes and opens the slot it names. Without a name nothing is stored. */
    private fun change(app: App, link: String? = null, plan: (SharedPreferences.Editor, MutableList<String>) -> String?) {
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
                val open = attempt
                val next = order.toMutableList()
                val edit = prefs.edit().remove("left").remove("attempt")
                val destination = plan(edit, next) ?: return@launch
                if (open != null && destination == current) edit.putString("attempt", open.text)
                val saved = withContext(Dispatchers.IO) {
                    edit.putString("order", next.joinToString(",")).putString("active", destination).commit()
                }
                if (!saved) { app.tell("Couldn’t save the account choice."); return@launch }
                app.end()
                live?.session?.close()
                // A link goes along only with the change it was chosen for.
                link?.let { app.context.intent.data = Uri.parse(Site.ORIGIN + it) }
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

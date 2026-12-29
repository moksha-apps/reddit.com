package applet

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.sdk.Session
import java.io.File
import java.security.SecureRandom
import org.json.JSONObject
import kotlinx.coroutines.*

/** What an account looked like when it was last proven here. It holds nothing that is private on Reddit. */
class Face(val name: String, val icon: String, val karma: Long)

/** The accounts on this phone, each in a browser profile of its own. Until somebody is verified they only have numbers. */
class Profiles(private val context: Context) {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val handles = Regex("[0-9a-f]{32}")
    private fun stored(key: String) = (prefs.all[key] as? Set<*>).orEmpty().filterIsInstance<String>().filter(handles::matches).toSet()

    /** The reader removed these, but some of their data is still here. They are never accounts to open or to choose. */
    var leaving by mutableStateOf(stored("removals.2"))
        private set
    /** The stored list, or null when there is none or it does not read as one. */
    private val listed = (prefs.all["order"] as? String)?.split(",")
        ?.takeIf { list -> "default" in list && list.toSet().size == list.size && list.all { it == "default" || handles.matches(it) } }
    /**
     * Earlier versions took these off the list. They wrote the same record for an account that was removed and for a
     * sign-in that was only cancelled, also when that one held an account. So the reader says which it was.
     */
    var unclear by mutableStateOf(stored("pending") - leaving - listed.orEmpty().toSet())
        private set

    private val file = File(context.dataDir, "shared_prefs/profiles.xml")
    /** Android reads a damaged file as an empty one, and the next change would replace it. */
    private val damaged = prefs.all.isEmpty() && runCatching { file.exists() && "<map />" !in file.readText() }.getOrDefault(true)
    /** Only one account was ever used here, so there is nothing to choose between. */
    private val single = !damaged && prefs.all.keys.none { it in setOf("order", "active", "last", "pending", "removals.2") } && found().isEmpty()
    val order = mutableStateListOf<String>().apply { addAll(if (single) listOf("default") else (listed ?: (listOf("default") + found())) - leaving) }
    /** The account in use. It is empty when the stored choice can't be trusted. Then nothing opens until the reader chooses. */
    val current = if (single) "default" else (prefs.all["active"] as? String)?.takeIf { listed != null && it in order }.orEmpty()
    val choosing get() = current.isEmpty()
    init { mark() }

    /** Every account that left a trace, for when the list itself can't be read. */
    private fun found(): List<String> {
        val named = prefs.all["order"].toString().split(",") + prefs.all.keys.map { it.substringAfter("number.") }
        val files = file.parentFile?.list().orEmpty().map { it.removePrefix("local.").removeSuffix(".xml") }
            .filter { handles.matches(it) && context.getSharedPreferences("local.$it", Context.MODE_PRIVATE).all.isNotEmpty() }
        return (named + files).filter(handles::matches).distinct() - leaving - unclear
    }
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
        ?.let { Attempt(it.optString("slot"), it.optString("from").takeIf { from -> from in order }.orEmpty(), it.optBoolean("made"), it.optBoolean("shown")) }
        ?.takeIf { !choosing && it.slot == current })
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
        val from = attempt?.from?.takeIf { it in order }
        attempt = null
        prefs.edit().remove("attempt").remove("unfinished.$current").apply()
        return from
    }

    fun label(id: String): String {
        val number = prefs.getInt("number.$id", 0)
        return if (id == "default") "Main account" else if (id.isEmpty()) "your accounts" else if (number > 0) "Account $number" else "Unnamed account" + if (id in order) " " + order.indexOf(id) else ""
    }

    fun local() = context.getSharedPreferences("local.$current", Context.MODE_PRIVATE)

    fun move(id: String, by: Int) {
        val index = order.indexOf(id)
        if (by == 0 || index < 0 || index + by !in order.indices) return
        order.add(index + by, order.removeAt(index))
        prefs.edit().putString("order", order.joinToString(",")).apply()
    }

    /** Earlier versions did not mark the slot of a sign-in that had not ended. */
    private fun mark() {
        if (choosing) return
        val begun = prefs.getString("attempt", null)?.let { runCatching { JSONObject(it) }.getOrNull() }?.takeIf { it.optBoolean("made") }?.optString("slot")
            ?: current.takeIf { prefs.getBoolean("joining", false) && prefs.getString("face.$it", null) == null }
        val edit = prefs.edit().remove("joining")
        if (begun != null && begun != "default" && begun in order) edit.putBoolean("unfinished.$begun", true)
        edit.apply()
    }

    /** Puts one of [unclear] back in the list, as a sign-in that was not finished. Only the reader's own tap leads here. */
    fun bring(id: String) {
        if (switching || id !in unclear) return
        unclear -= id
        order += id
        val number = prefs.getInt("last", 1) + 1
        val edit = prefs.edit().putInt("number.$id", number).putInt("last", number).putBoolean("unfinished.$id", true).putStringSet("pending", unclear)
        // A list that could not be read stays as it is until an account is chosen.
        if (single || listed != null) edit.putString("order", order.joinToString(","))
        edit.apply()
    }

    /**
     * Erases what the reader agreed to in this very run of the applet, before a session opens. A stored record alone
     * erases nothing: after a restart it is only shown, and the reader is asked again. False when some data is left.
     */
    suspend fun clean(): Boolean {
        val now = agreed.filter { it in leaving && it !in order }
        agreed.clear()
        for (id in now) {
            val gone = withContext(Dispatchers.IO) {
                context.getSharedPreferences("local.$id", Context.MODE_PRIVATE).edit().clear().commit() && erased(id) &&
                    prefs.edit().putStringSet("removals.2", leaving - id).remove("number.$id").commit()
            }
            if (gone) leaving -= id
        }
        return now.none { it in leaving }
    }

    /** The page that used this profile may need a moment to close. */
    private suspend fun erased(id: String): Boolean {
        repeat(5) {
            if (try { Session.removeProfile(context, Bindings.CONFIG, Bindings.MODULE, id) } catch (_: ClientFailure) { false }) return true
            delay(200)
        }
        return false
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
    fun abandon(app: App) = change(app) { _, order -> attempt?.let { open -> open.from.takeIf { it in order }.orEmpty() } }

    /**
     * Takes an account off this phone. Nothing else erases one, and only the reader's own answer to that question leads
     * here. The first account always stays. When the one in use goes, the reader chooses the next.
     */
    fun remove(app: App, id: String) = change(app, gone = id) { edit, order ->
        if (id == "default" || !order.remove(id) && id !in leaving && id !in unclear) return@change null
        edit.remove("unconfirmed.$id").remove("face.$id").remove("unfinished.$id")
            .putStringSet("pending", unclear - id).putStringSet("removals.2", leaving + id)
        if (id == current) attempt?.from?.takeIf { it in order }.orEmpty() else current
    }

    /**
     * Lets pending writes end, stores what [plan] changes and opens the slot it names. With an empty name the reader
     * chooses next, and with none nothing is stored. [gone] is what the reader agreed to erase.
     */
    private fun change(app: App, link: String? = null, gone: String? = null, plan: (SharedPreferences.Editor, MutableList<String>) -> String?) {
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
                    // What could not be read is kept beside the new list.
                    if (damaged && runCatching { file.copyTo(File(context.noBackupFilesDir, "profiles.${System.currentTimeMillis()}.xml")) }.isFailure) return@withContext false
                    if (listed == null) prefs.all["order"]?.let { edit.putString("order.unread.${System.currentTimeMillis()}", it.toString()) }
                    if (destination.isEmpty()) edit.remove("active") else edit.putString("active", destination)
                    edit.putString("order", next.joinToString(",")).commit()
                }
                if (!saved) { app.tell("Couldn’t save the account choice."); return@launch }
                gone?.let(agreed::add)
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

    private companion object {
        /** What the reader agreed to erase since this process started. It is never stored. */
        val agreed = mutableSetOf<String>()
    }
}

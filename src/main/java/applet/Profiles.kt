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

/**
 * What is left in the slot [id] of an account that was taken off the list, when erasing it did not finish. [person] is a
 * hash of whose it is, [scope] marks what was saved for them there, and [step] is the first part that is not done.
 */
class Rest(val id: String, val person: String, val scope: String, val step: Step) {
    enum class Step(val left: String) {
        BROWSER("Nothing confirms that its sign-in was erased. Its drafts and settings are still on this phone."),
        DRAFTS("Its sign-in was erased, but its drafts and settings may still be on this phone."),
        RECORD("Its sign-in, drafts and settings were erased. Only a note that it was removed is left."),
    }
    /** Whether [step] is on the disk. When it is not, the applet starts again at the step before it, which does no harm. */
    var noted = true
        private set
    fun at(step: Step, noted: Boolean = true) = Rest(id, person, scope, step).also { it.noted = noted }
    val left get() = step.left + if (noted) "" else " This phone couldn’t store that, so it may ask again after a restart."
    val text get() = JSONObject().put("person", person).put("scope", scope).put("step", step.name).toString()
}

/** The accounts on this phone, each in a browser profile of its own. Until somebody is verified they only have numbers. */
class Profiles(private val context: Context) {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val shape = Regex("[0-9a-f]{32}")
    // A stored value of another type than expected counts as missing. It never stops the applet from opening.
    private fun text(key: String) = prefs.all[key] as? String
    private fun flag(key: String, missing: Boolean = false) = prefs.all[key] as? Boolean ?: missing
    private fun number(key: String) = prefs.all[key] as? Int ?: 0
    private fun ids(value: Any?) = ((value as? Set<*>)?.map { it.toString() } ?: value?.toString()?.split(",")).orEmpty().filter(shape::matches)

    private val damaged = context.unreadable("profiles")
    /** The stored list, or null when there is none or it does not read as one. */
    private val listed = text("order")?.split(",")
        ?.takeIf { list -> "default" in list && list.toSet().size == list.size && list.all { it == "default" || shape.matches(it) } }
    private val began = text("attempt")?.let { runCatching { JSONObject(it) }.getOrNull() }
    /** What was taken off the list, now or by an earlier version. That one kept no word on why. */
    private val gone = ids(prefs.all["pending"]) + ids(prefs.all["removals.2"])
    /** Everything else that left a trace here: removed, taken off the list by an earlier version, or named by a list that can't be read. */
    private val traces = (gone + prefs.all.keys.map { it.substringAfterLast(".") }.filter(shape::matches) +
        prefs.all.filterKeys { it.startsWith("order") }.values.flatMap(::ids) +
        files("shared_prefs").orEmpty().map { it.name.removePrefix("local.").removeSuffix(".xml") }
            .filter { shape.matches(it) && (context.getSharedPreferences("local.$it", Context.MODE_PRIVATE).all.isNotEmpty() || context.unreadable("local.$it")) }).distinct()
    /**
     * Nothing was ever stored here: no account, no setting, nothing of either browser, and no file that can't be read or
     * was put aside for that. Only then does the first account open by itself. Anything else without a choice that can be
     * trusted waits for the reader, also with one account.
     */
    private val fresh = prefs.all.isEmpty() && files("app_webview")?.isEmpty() == true &&
        files("shared_prefs")?.filter { file -> STORES.any(file.name::startsWith) }?.all(::blank) == true &&
        files(context.noBackupFilesDir)?.none { file -> OPENED.any(file.name::startsWith) } == true
    /** What a folder of this applet holds, or null when it can't be read. */
    private fun files(folder: String) = files(File(context.dataDir, folder))
    private fun files(folder: File) = if (folder.exists()) folder.listFiles()?.toList() else emptyList()
    /** The accounts that can be opened. Only a list that reads as one names any besides the first, and never one that is [gone] or [doubtful]. */
    val order = mutableStateListOf<String>().apply { addAll(listed.orEmpty().filterNot { it in gone || doubtful(it) }.ifEmpty { listOf("default") }) }
    /**
     * How much saved data belongs to no account on the list. A trace does not tell whether its account was removed, so
     * it stays as it is and can't be opened, chosen or erased.
     */
    var unmatched by mutableIntStateOf(traces.count { it !in order })
        private set
    /** The removals that did not finish. Only a new answer from the same person goes on with one. */
    var rests by mutableStateOf(traces.filter { it !in order }.mapNotNull(::rest))
        private set
    private fun rest(id: String) = runCatching {
        JSONObject(text("removal.$id")!!).let { Rest(id, it.getString("person"), it.getString("scope"), Rest.Step.valueOf(it.getString("step"))) }
    }.getOrNull()
    /** The account in use. It is empty when the stored choice can't be trusted. Then nothing opens until the reader chooses. */
    var current by mutableStateOf(if (fresh) "default" else text("active")?.takeIf { listed != null && it in order }.orEmpty())
        private set
    val choosing get() = current.isEmpty()
    /** Stores the choice of a new start before anything else is stored, so a choice that is missing later is known to be lost. When that fails, the reader has to choose. */
    suspend fun settle() {
        if (fresh && text("active") == null && !withContext(Dispatchers.IO) { store(prefs.edit().putString("order", "default").putString("active", "default")) }) current = ""
    }
    /** Android goes on with values it could not put on the disk. Here they are taken back, so nothing that a restart would forget counts as stored. */
    private fun store(edit: SharedPreferences.Editor): Boolean {
        val before = prefs.all.toMap()
        if (edit.commit()) return true
        prefs.edit().clear().apply {
            for ((key, value) in before) when (value) {
                is String -> putString(key, value)
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is Set<*> -> putStringSet(key, value.mapTo(HashSet()) { it.toString() })
            }
        }.apply()
        return false
    }

    /** A sign-in that never ended, unless it is the one in use and still under way. Earlier versions made such records of removed accounts too. */
    private fun doubtful(id: String): Boolean {
        val active = id == text("active")
        val slot = began?.optString("slot") == id
        return id != "default" && !(active && slot) &&
            (flag("unfinished.$id") || slot && began?.optBoolean("made") == true || active && legacy())
    }
    /** An earlier version said only that some sign-in was under way in the account in use. */
    private fun legacy() = flag("joining") && text("face.${text("active")}") == null
    val handle get() = current.takeUnless { it == "default" }
    var switching by mutableStateOf(false)
        private set

    private var own by mutableStateOf(text("face.$current")?.let { runCatching { JSONObject(it) }.getOrNull() }
        ?.let { Face(it.optString("name"), it.optString("icon"), it.optLong("karma", -1)) })
    /** Somebody was signed in here the last time. Who that is stays unsaid until it is proven again. */
    val met get() = own != null
    /** This account was chosen in place of another one just now, and its first feed has not come yet. */
    var moved by mutableStateOf(text("left") != null)
        private set
    fun arrived() { moved = false }
    /** Somebody is proven to be here, so their own name may be read. */
    var known by mutableStateOf(false)
    /** Only the account in use is ever shown by name. Whoever that is may not be the owner of the others. */
    fun face(id: String) = own.takeIf { known && id == current }

    fun keep(face: Face?) {
        own = face
        prefs.edit().putString("face.$current", face?.let { JSONObject().put("name", it.name).put("icon", it.icon).put("karma", it.karma).toString() }).apply()
    }

    /** Reddit ended the sign-in of the account in use. */
    var lapsed by mutableStateOf(false)
        private set
    fun lapse() { if (own != null) { lapsed = true; keep(null) } }

    /** A link from another app asks which account opens it. */
    var asks by mutableStateOf(flag("asks", true))
        private set
    fun ask(on: Boolean) { asks = on; prefs.edit().putBoolean("asks", on).apply() }

    fun name(id: String) = face(id)?.let { "u/" + it.name } ?: label(id)

    /** The account that was left for this one, said once. It is forgotten when this one turns out to be signed out. */
    fun left() = text("left")?.takeIf { it in order }.also { prefs.edit().remove("left").apply() }
    /** The sign-in under way here has not proven anybody yet. */
    fun unfinished(id: String) = id == current && attempt?.made == true
    /** The slots with an account that can be used. */
    val ready get() = order.filterNot(::unfinished)

    /**
     * A sign-in in the slot in use that has not ended. It was started from the account [from], and [made] its own slot
     * or uses that of an account on the list. Reddit's page was [shown] for it once. It is kept until somebody is proven
     * here or it is cancelled, so closing the applet does not lose the way back. Cancelling never erases the slot.
     */
    class Attempt(val slot: String, val from: String, val made: Boolean, val shown: Boolean) {
        val text get() = JSONObject().put("slot", slot).put("from", from).put("made", made).put("shown", shown).toString()
    }
    var attempt by mutableStateOf(began?.let { Attempt(it.optString("slot"), it.optString("from").takeIf { from -> from in order }.orEmpty(), it.optBoolean("made"), it.optBoolean("shown")) }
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
        prefs.edit().remove("attempt").remove("unfinished.$current").remove("joining").apply()
        return from
    }

    fun label(id: String): String {
        val number = number("number.$id")
        return if (id == "default") "Main account" else if (id.isEmpty()) "your accounts" else if (number > 0) "Account $number" else "Unnamed account" + if (id in order) " " + order.indexOf(id) else ""
    }

    /**
     * Why the account in use has to stay, or null. Its slot can hold what other accounts saved, or somebody who was
     * signed out. Only this slot opens that, so it would be lost to them. An emptied list is nothing anybody saved.
     */
    fun holds(scope: String): String? {
        if (shut) return "What is saved for this account can’t be read, so it can’t be removed. You can still sign out."
        val others = others(local(), scope)
        return if (others.any { !it.startsWith("guest.") }) "Another account was signed in here before, and what it saved is kept with this one. Removing this account would lock that away, so it can’t be removed. To reach it, sign out here and sign in with that account."
        else if (others.isNotEmpty()) "Something was saved here while nobody was signed in. Removing this account would lock that away, so it can’t be removed. You can still sign out."
        else null
    }

    /** What a slot holds that was not saved for [scope]. Only a list this applet keeps counts as empty when it says so: a draft can say the same. */
    private fun others(local: SharedPreferences, scope: String) = local.all.filter { (key, value) ->
        !key.startsWith("$scope.") && !(value == "[]" && key.substringAfter('.').let { it in LISTS || it.startsWith("recents.") })
    }.keys

    /** The number of drafts [rest] would delete, or null when its file can't be read. */
    fun remains(rest: Rest): Int? {
        val name = "local.${rest.id}"
        if (context.unreadable(name)) return null
        return context.getSharedPreferences(name, Context.MODE_PRIVATE).all.keys.count { it.startsWith("${rest.scope}.draft.") }
    }

    /** Why [rest] can't be finished, or null. Its sign-in stays while it is the last thing that leads to what somebody else saved there. */
    fun blocks(rest: Rest): String? = when {
        rest.id in order -> "That account is on your list again, so nothing was removed."
        remains(rest) == null -> "What is saved for that account can’t be read, so nothing was removed."
        rest.step == Rest.Step.BROWSER && others(context.getSharedPreferences("local.${rest.id}", Context.MODE_PRIVATE), rest.scope).isNotEmpty() ->
            "Something else was saved with that account, by another account or while nobody was signed in. Nothing was removed, so that isn’t lost."
        else -> null
    }

    fun local() = context.getSharedPreferences("local.$current", Context.MODE_PRIVATE)
    /** What is saved for the account in use is there but can't be read. Nothing is written over it until the reader wants to start with an empty store. */
    var shut by mutableStateOf(false)
        private set
    /** Looks at that on a thread that may wait for the disk, before a session opens and so before anything can be stored there. */
    fun inspect() { shut = !choosing && context.unreadable("local.$current") }
    /** Keeps the bytes that can't be read and puts an empty store in their place. False when either did not work, and then it stays shut. */
    suspend fun reopen(): Boolean = withContext(NonCancellable) {
        shut = !withContext(Dispatchers.IO) {
            // Android writes nothing when nothing changes, so a value goes in and out again.
            val prefs = local()
            context.keepAside("local.$current") && prefs.edit().putString("reopened", "").commit().also { prefs.edit().remove("reopened").apply() }
        }
        !shut
    }

    fun move(id: String, by: Int) {
        val index = order.indexOf(id)
        if (by == 0 || index < 0 || index + by !in order.indices) return
        order.add(index + by, order.removeAt(index))
        prefs.edit().putString("order", order.joinToString(",")).apply()
    }

    /**
     * Erases what the reader agreed to in this very run of the applet, before a session opens. A stored record alone
     * erases nothing. The sign-in goes first: when the browser keeps it, the drafts stay too. Only what was saved for
     * the owner who agreed is deleted. Returns what is left when that did not finish.
     */
    suspend fun clean(): Rest? {
        val now = agreed.values.filter { it.id !in order }
        agreed.clear()
        val failed = now.mapNotNull { erase(it) }
        rests = rests.filterNot { old -> now.any { it.id == old.id } } + failed
        return failed.firstOrNull()
    }

    /**
     * Goes on with the first step that is not done, and stores each one that is before the next begins. What can't be
     * stored ends it. Doing a step again changes nothing when its part is already gone. Returns what is left, or null.
     */
    private suspend fun erase(rest: Rest): Rest? {
        val id = rest.id
        val local = context.getSharedPreferences("local.$id", Context.MODE_PRIVATE)
        fun reached(step: Rest.Step) = prefs.edit().putString("removal.$id", rest.at(step).text).commit()
        if (withContext(Dispatchers.IO) { blocks(rest) } != null) return rest
        if (rest.step == Rest.Step.BROWSER && !erased(id)) return rest
        return withContext(Dispatchers.IO) {
            if (rest.step == Rest.Step.BROWSER && !reached(Rest.Step.DRAFTS)) return@withContext rest.at(Rest.Step.DRAFTS, noted = false)
            if (!local.edit().apply { local.all.keys.filter { it.startsWith("${rest.scope}.") }.forEach(::remove) }.commit()) return@withContext rest.at(Rest.Step.DRAFTS)
            if (!reached(Rest.Step.RECORD)) return@withContext rest.at(Rest.Step.RECORD, noted = false)
            // What somebody else saved here stays, so this slot goes on being closed.
            val empty = local.all.isEmpty()
            val done = prefs.edit().apply { if (empty) putStringSet("removals.2", ids(prefs.all["removals.2"]).toSet() - id) }
                .remove("removal.$id").remove("number.$id").remove("unfinished.$id").remove("unconfirmed.$id").remove("unsent.$id").commit()
            if (!done) return@withContext rest.at(Rest.Step.RECORD)
            if (empty) unmatched--
            null
        }
    }

    /** The page that used this profile may need a moment to close. A failure can come after some of it was erased, so false says nothing about what is left. */
    private suspend fun erased(id: String): Boolean {
        repeat(5) {
            if (try { Session.removeProfile(context, Bindings.CONFIG, Bindings.MODULE, id) } catch (stopped: CancellationException) { throw stopped } catch (_: Exception) { false }) return true
            delay(200)
        }
        return false
    }

    fun select(app: App, id: String, link: String? = null) = change(app, link) { edit, order ->
        if (id != current) edit.putString("left", current)
        id.takeIf { it in order }
    }

    /** Opens a new slot to sign in, or that of the listed account [id] again. The one in use goes on when its sign-in has not ended. */
    fun join(app: App, id: String? = null) {
        val open = attempt
        if (open != null && (id ?: open.slot.takeIf { open.made }) == current) { app.signIn(); return }
        change(app) { edit, order ->
            val slot = id ?: ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.also {
                order += it
                val number = maxOf(number("last"), 1) + 1
                edit.putInt("number.$it", number).putInt("last", number).putBoolean("unfinished.$it", true)
            }
            // Back still leads to the account that was in use before the first of several tries.
            edit.putString("attempt", Attempt(slot, open?.from?.takeIf { it in order } ?: current, id == null, false).text)
            slot.takeIf { it in order }
        }
    }

    /** Leaves a sign-in and goes back to where it started. Its slot leaves the list, and what it holds stays closed. */
    fun abandon(app: App) = change(app) { _, order -> attempt?.let { open -> open.from.takeIf { it in order }.orEmpty() } }

    /**
     * Takes the account in use off this phone. Nothing else erases one, and only its [owner]'s own answer to that
     * question leads here. The first account always stays. The reader chooses the next.
     */
    fun remove(app: App, owner: String) {
        val rest = Rest(current, ownerKey(app.live?.account?.self?.id ?: return), owner, Rest.Step.BROWSER)
        change(app, owner = owner, erase = rest) { edit, order ->
            holds(owner)?.let { app.tell(it); return@change null }
            if (current == "default" || !order.remove(current)) return@change null
            edit.remove("face.$current").putStringSet("removals.2", ids(prefs.all["removals.2"]).toSet() + current).putString("removal.$current", rest.text)
            ""
        }
    }

    /** Whether the person who is proven to be here is the one [rest] was saved for. */
    fun owns(live: Live, rest: Rest) = live.account.owner != null && live.account.self?.let { ownerKey(it.id) } == rest.person

    /** Goes on erasing [rest], which its own person agreed to again. The account in use, that of [owner], stays as it is. */
    fun finish(app: App, owner: String, rest: Rest) = change(app, owner = owner, erase = rest) { _, _ ->
        blocks(rest)?.let { app.tell(it); return@change null }
        current.takeIf { app.live?.let { live -> owns(live, rest) } == true }
    }

    /**
     * Stops what was not sent yet, stores what [plan] changes and opens the slot it names. With an empty name the reader
     * chooses next, and with none nothing is stored. With an [owner] that happens only if the account in use is still theirs,
     * and what they agreed to [erase] goes once the page is closed.
     */
    private fun change(app: App, link: String? = null, owner: String? = null, erase: Rest? = null, plan: (SharedPreferences.Editor, MutableList<String>) -> String?) {
        if (switching) return
        app.hide()
        switching = true
        app.scope.launch {
            try {
                val live = app.live
                if (live != null) {
                    if (live.actions.freeze() > 0) prefs.edit().putBoolean("unsent.$current", true).apply()
                    val flushed = try { withTimeoutOrNull(3_000) { live.session.flushProfile() } }
                        catch (_: ClientFailure) { false }
                    if (flushed != true) prefs.edit().putBoolean("unconfirmed.$current", true).apply()
                }
                if (owner != null && live?.account?.still(owner) != true) {
                    app.tell("Reddit didn’t confirm who is signed in, so nothing was removed.")
                    return@launch
                }
                val open = attempt
                val next = order.toMutableList()
                val edit = prefs.edit().remove("left").remove("attempt").remove("joining")
                // What is not opened again now can't be told from a removed account later.
                if (open?.made == true) edit.putBoolean("unfinished.$current", true)
                if (legacy()) text("active")?.takeIf { it !in order }?.let { edit.putBoolean("unfinished.$it", true) }
                val destination = plan(edit, next) ?: return@launch
                if (open != null && destination == current) edit.putString("attempt", open.text)
                val saved = withContext(Dispatchers.IO) {
                    // What could not be read is kept beside the new list.
                    if (damaged && !context.keepAside("profiles")) return@withContext false
                    if (listed == null && !fresh) prefs.all["order"]?.let { edit.putString("order.unread.${System.currentTimeMillis()}", it.toString()) }
                    if (destination.isEmpty()) edit.remove("active") else edit.putString("active", destination)
                    store(edit.putString("order", next.joinToString(",")))
                }
                if (!saved) { app.tell("Couldn’t save the account choice."); return@launch }
                if (erase != null) agreed[erase.id] = erase
                app.end()
                live?.session?.close()
                // A link goes along only with the change it was chosen for.
                link?.let { app.context.intent.data = Uri.parse(Site.ORIGIN + it) }
                app.context.recreate()
            } finally {
                // Still the same account when nothing was changed after all.
                app.live?.actions?.thaw()
                switching = false
            }
        }
    }

    fun wasUnconfirmed() = once("unconfirmed.$current")
    /** A vote was still waiting to be sent when this account was left. */
    fun wasUnsent() = once("unsent.$current")
    private fun once(key: String): Boolean {
        val value = flag(key)
        if (value) prefs.edit().remove(key).apply()
        return value
    }

    private companion object {
        /** What the reader agreed to erase since this process started, by slot. The stored records say only what is left. */
        val agreed = mutableMapOf<String, Rest>()
        /** The preferences that say something about an account: what the applet keeps, and what the SDK notes about its browsers. */
        val STORES = listOf("profiles.", "local.", "appearance.", "moksha.gecko.", "moksha-site-grants.")
        /** What is left outside of them once a page was open, and the copies of files that could not be read. */
        val OPENED = listOf("launch-", "renderer-receipts", "moksha-documents", "profiles.", "local.")
        /** The keys that [LocalData.save] stores lists under, besides the searches inside one community. */
        val LISTS = setOf("opened", "recents", "hiddenWords", "interests", "rulesread", HIDDEN)
    }
}

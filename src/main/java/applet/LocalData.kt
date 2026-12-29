package applet

import android.content.SharedPreferences
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A separate preferences file per browser profile, and a separate key space per verified owner. */
class LocalData(private val prefs: SharedPreferences, private val account: Account) {
    private val prefix: String?
        get() = if (account.covered) null else when (account.phase) {
            Phase.READY -> account.ownerScope?.let { it + "." }
            Phase.GUEST -> "guest."
            else -> null
        }
    private var changes by mutableIntStateOf(0)
    /** Waits until this can be read. A covered page would take a draft for missing, and then store that. */
    suspend fun ready() { snapshotFlow { prefix != null }.first { it } }

    fun read(key: String): String? {
        changes
        val owner = prefix ?: return null
        return prefs.getString(owner + key, null)
    }

    fun write(key: String, value: String?) = write(key to value)

    /** Stores several values in one step, so none of them is ever on the disk without the others. */
    fun write(vararg values: Pair<String, String?>) {
        val owner = prefix ?: return
        if (values.all { (key, value) -> read(key) == value }) return
        prefs.edit().apply { for ((key, value) in values) putString(owner + key, value) }.apply()
        changes++
    }

    private fun decodeList(value: String?) = value?.let { runCatching { JSONArray(it).words() }.getOrNull() }.orEmpty()
    fun list(key: String) = decodeList(read(key))

    // Editing a draft also updates changes. Only parse the history again when its stored text changes.
    private val openedRows by derivedStateOf(structuralEqualityPolicy()) { read("opened") }
    internal val history by derivedStateOf { parseHistory(decodeList(openedRows)) }
    val openedIds by derivedStateOf { history.mapTo(HashSet()) { it.id } }

    fun save(key: String, list: List<String>) = write(key, JSONArray(list).toString())
    fun remember(key: String, value: String, limit: Int = 20) {
        val next = listOf(value) + list(key).filterNot { it.equals(value, true) }
        save(key, next.take(limit))
    }

    fun drafts(): Map<String, String> {
        changes
        val owner = prefix ?: return emptyMap()
        val start = owner + "draft."
        return prefs.all.filterKeys { it.startsWith(start) }.mapKeys { it.key.removePrefix(start) }
            .mapValues { it.value.toString() }
    }

    operator fun get(key: String) = read("draft.$key")
    operator fun set(key: String, text: String) {
        if (this[key] == text) return
        val now = text.takeUnless { it.isEmpty() }
        write("draft.$key" to now, "drafted.$key" to now?.let { System.currentTimeMillis().toString() })
    }

    /**
     * Stores what [text] says now and returns it once it is on the disk, reads back the same and is still what the page
     * holds. Words that were changed during the wait are stored again. Null when that did not work out.
     */
    suspend fun keep(key: String, text: () -> String): String? {
        repeat(3) {
            val now = text()
            this[key] = now
            if (!withContext(Dispatchers.IO) { prefs.edit().commit() }) return null
            if (this[key].orEmpty() == now && text() == now) return now
        }
        return null
    }

    /** When a draft was last changed. */
    fun drafted(key: String) = read("drafted.$key")?.toLongOrNull() ?: 0

    /** Stores the words together with what they answer, so their page can be opened again from the drafts. */
    fun saveDraft(key: String, text: String, parent: String?, place: JSONObject? = null) {
        if (text.isEmpty()) return remove(key)
        val at = if (this[key] == text) read("drafted.$key") else System.currentTimeMillis().toString()
        write("draft.$key" to text, "drafted.$key" to at,
            "parent.$key" to if (key.substringAfter(':').startsWith("t1_")) draftDiscussion(key, parent)?.first else read("parent.$key"),
            "place.$key" to (place?.toString() ?: read("place.$key")))
    }

    fun place(key: String) = read("place.$key")?.let { runCatching { JSONObject(it) }.getOrNull() }

    fun remove(key: String) = write(*Array(DRAFT.size) { "${DRAFT[it]}.$key" to null })
}

/** The parts one draft is stored in. */
private val DRAFT = listOf("draft", "drafted", "parent", "place")

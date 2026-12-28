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

    fun write(key: String, value: String?) {
        val owner = prefix ?: return
        if (read(key) == value) return
        prefs.edit().putString(owner + key, value).apply()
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
        write("draft.$key", text.takeUnless { it.isEmpty() })
        write("drafted.$key", text.takeUnless { it.isEmpty() }?.let { System.currentTimeMillis().toString() })
    }

    /** Stores a draft and says whether it reached the disk. A page that is covered stores nothing. */
    suspend fun keep(key: String, text: String): Boolean {
        this[key] = text
        return this[key].orEmpty() == text && withContext(Dispatchers.IO) { prefs.edit().commit() }
    }

    /** When a draft was last changed. */
    fun drafted(key: String) = read("drafted.$key")?.toLongOrNull() ?: 0

    fun saveDraft(key: String, text: String, parent: String?) {
        if (text.isEmpty()) return remove(key)
        this[key] = text
        if (key.substringAfter(':').startsWith("t1_")) write("parent.$key", draftDiscussion(key, parent)?.first)
    }

    /** What an unsent comment answers, so its page can be opened again from the drafts. */
    fun place(key: String, place: JSONObject) = write("place.$key", place.toString())
    fun place(key: String) = read("place.$key")?.let { runCatching { JSONObject(it) }.getOrNull() }

    fun remove(key: String) { for (part in listOf("draft", "drafted", "parent", "place")) write("$part.$key", null) }
}

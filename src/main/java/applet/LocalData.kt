package applet

import android.content.SharedPreferences
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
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
    operator fun set(key: String, text: String) = write("draft.$key", text.takeUnless { it.isEmpty() })

    fun saveDraft(key: String, text: String, parent: String?) {
        if (text.isEmpty()) return remove(key)
        this[key] = text
        if (key.substringAfter(':').startsWith("t1_")) write("parent.$key", draftDiscussion(key, parent)?.first)
    }

    fun remove(key: String) {
        write("draft.$key", null)
        write("parent.$key", null)
    }
}

@Composable
fun Drafts(app: App, live: Live) {
    SheetTitle("Drafts on this phone")
    val drafts = live.data.drafts()
    if (drafts.isEmpty()) Blank("No drafts yet", "Start writing a post, reply or message to keep a draft here.")
    for ((key, text) in drafts) {
        val post = key.startsWith("compose:")
        val message = key.startsWith("message:")
        val cross = key.startsWith("crosspost:")
        val fields = if (post || message || cross) runCatching { JSONObject(text) }.getOrNull() else null
        val discussion = draftDiscussion(key, live.data.read("parent.$key"))
        val malformed = (post || message || cross) && fields == null
        val title = fields?.optString("title").orEmpty().ifBlank { when {
            malformed -> "Unreadable draft"
            cross -> "Crosspost"
            post -> "Untitled post"
            message -> "Message"
            key.startsWith("reply:") -> "Reply"
            else -> "Edit"
        } }
        val detail = if (malformed) "" else fields?.optString(if (message) "to" else "sub") ?: text.take(120)
        Line(title, detail, glyph = Icons.Edit) {
            app.show {
                SheetTitle(title.take(100))
                if (malformed) Label("This draft couldn’t be opened.", androidx.compose.ui.Modifier.padding(16.dp))
                else if (post) SheetRow("Continue post", Icons.Edit) { app.open(ComposeScreen("", savedKey = key)) }
                else if (message) SheetRow("Continue message", Icons.Edit) { app.open(MessageScreen(key.substringAfter(":"))) }
                else if (discussion != null) {
                    val action = when {
                        cross -> "Crosspost"
                        key.startsWith("edit:") -> "Edit"
                        discussion.second.isEmpty() -> "Add a comment"
                        else -> "Reply"
                    }
                    Label("Choose $action in the discussion to continue this draft.", androidx.compose.ui.Modifier.padding(16.dp))
                    SheetRow("Open discussion", Icons.Comment) {
                        app.open(ThreadScreen(discussion.first, comment = discussion.second))
                    }
                } else Label("Open the original post or comment to continue this draft.", androidx.compose.ui.Modifier.padding(16.dp))
                val copy = when {
                    malformed -> ""
                    fields == null -> text
                    message -> listOf(fields.optString("title"), fields.optString("text")).filter { it.isNotBlank() }.joinToString("\n")
                    else -> {
                        val kind = fields.optString("kind")
                        draftCopy(fields.optString("title"), fields.optString("body"),
                            if (kind == "LINK") fields.optString("link") else "",
                            if (kind == "PHOTO") fields.optString("notes") else "",
                            if (kind == "POLL") fields.optJSONArray("options").words() else emptyList(),
                            fields.optInt("days", 3).coerceIn(1, 7))
                    }
                }
                if (copy.isNotBlank()) SheetRow("Copy text", Icons.Copy) {
                    app.copy(copy, "Draft")
                    app.hide()
                }
                SheetRow("Delete draft", Icons.Trash, colors.danger) {
                    app.ask("Delete draft?", "This removes only the draft on this phone.", "Delete") {
                        if (live.data[key] == text) live.data.remove(key)
                    }
                }
            }
        }
    }
}

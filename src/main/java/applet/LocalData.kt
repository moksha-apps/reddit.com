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

    fun list(key: String) = read(key)?.let { runCatching { JSONArray(it).words() }.getOrNull() }.orEmpty()
    // Keep the parsed rows and lookup shared across lists. Reading through prefix hides both on proof loss.
    private val openedRows by derivedStateOf(structuralEqualityPolicy()) { list("opened") }
    internal val history by derivedStateOf { parseHistory(openedRows) }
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
    fun remove(key: String) = write("draft.$key", null)
}

@Composable
fun Drafts(app: App, live: Live) {
    SheetTitle("Drafts on this phone")
    val drafts = live.data.drafts()
    if (drafts.isEmpty()) Blank("No drafts yet", "Start writing a post, reply or message to keep a draft here.")
    for ((key, text) in drafts) {
        val post = key.startsWith("compose:")
        val message = key.startsWith("message:")
        val fields = if (post || message || key.startsWith("crosspost:")) runCatching { JSONObject(text) }.getOrNull() else null
        val title = fields?.optString("title").orEmpty().ifBlank { when {
            post -> "Untitled post"
            message -> "Message"
            key.startsWith("reply:") -> "Reply"
            else -> "Edit"
        } }
        Line(title, fields?.optString(if (message) "to" else "sub") ?: text.take(120), glyph = Icons.Edit) {
            app.show {
                SheetTitle(title.take(100))
                if (post) SheetRow("Continue post", Icons.Edit) { app.open(ComposeScreen("", savedKey = key)) }
                else if (message) SheetRow("Continue message", Icons.Edit) { app.open(MessageScreen(key.substringAfter(":"))) }
                else Label("Open the original post or comment to continue this draft.", androidx.compose.ui.Modifier.padding(16.dp))
                SheetRow("Copy text", Icons.Copy) {
                    app.copy(fields?.optString(if (message) "text" else "body") ?: text, "Draft")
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

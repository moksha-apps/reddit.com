package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One line or a few, for a setting. [save] says whether Reddit took it. */
class WriteScreen(private val title: String, private val detail: String, private val before: String, private val most: Int, private val save: suspend (String) -> Boolean) : Screen {
    override val key = "write:$title"
    override val bare = true
    override val rises = true
    private var text by mutableStateOf(before)
    private var busy by mutableStateOf(false)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(Motion.arrive); runCatching { field.requestFocus() } }
        WriteBar(app, title, "Save", text != before && text.length <= most, busy) {
            busy = true
            live.actions.go { try { if (save(text.trim()) && app.visits.top === this@WriteScreen) app.leave() } finally { busy = false } }
        }
        Column(Modifier.padding(16.dp)) {
            Field(text, { text = it }, title, Modifier.focusRequester(field), one = most <= 40, enabled = !busy)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Label(detail, Modifier.weight(1f), 13, colors.quiet)
                Label("${text.length} of $most", size = 13, color = if (text.length > most) colors.danger else colors.quiet)
            }
        }
    }

    override val steady get() = true

    override fun back(app: App): Boolean {
        if (busy) return true
        if (text == before) return false
        app.ask("Leave without saving?", "What you changed here is lost.", "Leave") { app.leave() }
        return true
    }
}

/** A message to a person, as `u/name`, or to the moderators of a community, as `r/name`. When [joining] it asks them to be let in. */
class MessageScreen(private val to: String = "", title: String = "", private val joining: Boolean = false, private val sent: () -> Unit = {}) : Screen {
    override val key = "message:${to.lowercase()}"
    override val bare = true
    override val rises = true
    private var name by mutableStateOf(to)
    private var title by mutableStateOf(title)
    private val first = title
    private var text by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var trouble by mutableStateOf("")
    private var unsure by mutableStateOf(false)
    private val known = Regex("[ur]/[\\w-]{2,}")

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(Unit) {
            var unreadable = false
            if (text.isEmpty()) live.drafts[key]?.let { saved ->
                val old = runCatching { JSONObject(saved) }.getOrNull()
                if (old == null) {
                    unreadable = true
                    trouble = "This draft couldn’t be opened. Check Drafts on this phone."
                } else {
                    if (to.isEmpty()) name = old.optString("to")
                    title = old.optString("title")
                    text = old.optString("text")
                }
            }
            if (to.isNotEmpty()) live.scope.launch { live.desk.open(address(to)) }
            // Preserve an unreadable draft until the author starts a replacement.
            snapshotFlow { savedMessage() }.drop(if (unreadable) 1 else 0).collect {
                if (app.visits.top === this@MessageScreen && !busy && !live.account.covered) {
                    if (text.isNotBlank() || title != first || name != to) live.drafts[key] = it
                    else live.drafts.remove(key)
                }
            }
        }
        Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
            WriteBar(app, if (joining) "Ask to join" else if (to.startsWith("r/")) "Message mods" else "New message", "Send", known.matches(whom()) && title.isNotBlank() && text.isNotBlank() && text.length <= 10_000, busy) { send(app, live) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp)) {
                Trouble(trouble, unsure) { send(app, live, true) }
                if (joining) {
                    Entry("Why would you like to join?", "${text.length}/500") { Field(text, { text = it.take(500) }, "", Modifier.heightIn(min = 120.dp), enabled = !busy) }
                    Label("All moderators can read this.", Modifier.padding(top = 8.dp), 13, colors.quiet)
                    return@Column
                }
                if (to.isEmpty()) Field(name, { name = it.trim() }, "To: u/name or r/community", Modifier.padding(bottom = 12.dp), one = true, enabled = !busy, capitals = false)
                else Label("To $to", Modifier.padding(bottom = 12.dp), 15, colors.quiet, FontWeight.Bold)
                Field(title, { title = it.replace('\n', ' ').take(100) }, "Subject", size = 19, weight = FontWeight.Bold, plain = true, enabled = !busy)
                Divider(Modifier.padding(vertical = 8.dp))
                Field(text, { text = it }, "Message", Modifier.heightIn(min = 160.dp), size = 16, plain = true, enabled = !busy)
            }
        }
    }

    /** A name without its first letters is a person's. */
    private fun whom() = name.trim('/', ' ').let { if (it.startsWith("u/") || it.startsWith("r/")) it else "u/$it" }
    private fun address(whom: String) = "/message/compose/?to=$whom"

    private fun send(app: App, live: Live, sure: Boolean = false) {
        if (busy) return
        busy = true
        trouble = ""
        live.actions.go {
            try {
                val whom = whom()
                val ended = if (live.desk.open(address(whom))) live.actions.press("post", JSONObject().put("kind", "message").put("id", whom).put("title", title.trim()), text.trim(), sure = sure) else Ended(Outcome.FAILED)
                live.desk.left()
                unsure = ended.outcome == Outcome.UNSURE
                if (ended.outcome != Outcome.DONE) { trouble = word(ended); return@go }
                live.drafts.remove(key)
                if (app.visits.top === this@MessageScreen) app.leave()
                if (joining) sent() else app.tell(if (whom.startsWith("r/")) "Sent to the moderators" else "Your message is sent")
            } finally { busy = false }
        }
    }

    override val steady get() = true

    private fun savedMessage() = JSONObject().put("to", name).put("title", title).put("text", text).toString()
    override fun back(app: App) = busy || app.leaving(key, savedMessage(), text.isNotBlank() || title != first || name != to, "Keep this message?", "It stays in your drafts on this phone.")
}

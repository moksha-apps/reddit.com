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

/** A message to a person, as `u/name`, or to the moderators of a community, as `r/name`. When [joining] it asks them to be let in. */
class MessageScreen(private val to: String = "", title: String = "", private val joining: Boolean = false, private val sent: (() -> Unit)? = null) : Screen {
    // Asking to join and writing to the same moderators are two messages, so each keeps its own draft.
    override val key = (if (joining) JOIN else "message:") + to.lowercase()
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
            live.drafts.ready()
            if (text.isEmpty()) live.drafts[key]?.let { saved ->
                val old = runCatching { JSONObject(saved) }.getOrNull()
                if (old == null) {
                    unreadable = true
                    trouble = "This draft couldn’t be opened. Check Drafts on this phone."
                } else {
                    if (to.isEmpty()) name = old.optString("to")
                    // The reader never chose the subject of a request, so it is not theirs to bring back.
                    if (!joining) title = old.optString("title")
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
                    Label("To $to", size = 15, weight = FontWeight.Bold)
                    Label("Subject: $title", Modifier.padding(top = 4.dp), 15, colors.quiet)
                    Entry("Why would you like to join?", "${text.length}/500", Modifier.padding(top = 16.dp)) { Field(text, { text = it.take(500) }, "", Modifier.heightIn(min = 120.dp), enabled = !busy) }
                    Label("All moderators can read this.", Modifier.padding(top = 8.dp), 13, colors.quiet)
                    return@Column
                }
                if (to.isEmpty()) Entry("To") {
                    Column {
                        Field(name, { name = it.trim() }, "u/name", one = true, enabled = !busy, capitals = false)
                        Label("A username, or r/ and a community for its mods", Modifier.padding(top = 6.dp), 13, colors.quiet)
                    }
                } else Label("To $to", size = 15, weight = FontWeight.Bold)
                Entry("Subject", modifier = Modifier.padding(top = 16.dp)) { Field(title, { title = it.replace('\n', ' ').take(100) }, "", one = true, enabled = !busy) }
                Entry("Message", modifier = Modifier.padding(top = 16.dp)) { Field(text, { text = it }, "", Modifier.heightIn(min = 140.dp), enabled = !busy) }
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
                sent?.invoke() ?: app.tell(if (joining) "Your request is sent" else if (whom.startsWith("r/")) "Sent to the moderators" else "Your message is sent")
            } finally { busy = false }
        }
    }

    override val steady get() = true

    private fun savedMessage() = JSONObject().put("to", name).put("title", title).put("text", text).toString()
    override fun back(app: App) = busy || app.leaving(key, savedMessage(), text.isNotBlank() || title != first || name != to, "Keep this message?", "It stays in your drafts on this phone.")

    companion object {
        private const val JOIN = "message:join:"
        /** The page that wrote the draft [text] under [key], for the same person or moderators and the same purpose. */
        fun of(key: String, text: String): MessageScreen {
            if (!key.startsWith(JOIN)) return MessageScreen(key.substringAfter(':'))
            val to = runCatching { JSONObject(text).optString("to") }.getOrDefault("").ifEmpty { key.removePrefix(JOIN) }
            return request(to)
        }
        /** Asks the moderators of [to], as `r/name`, to be let in. */
        fun request(to: String, sent: (() -> Unit)? = null) = MessageScreen(to, "May I join $to?", true, sent)
        fun joins(key: String) = key.startsWith(JOIN)
    }
}

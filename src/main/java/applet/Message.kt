package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import org.json.JSONObject

/** A message to a person, as `u/name`, or to the moderators of a community, as `r/name`. When [joining] it asks them to be let in. */
class MessageScreen(private val to: String = "", title: String = "", private val joining: Boolean = false) : Screen {
    // Asking to join and writing to the same moderators are two messages, so each keeps its own draft.
    override val key = (if (joining) JOIN else "message:") + to.lowercase()
    override val bare = true
    override val rises = true
    private var name by mutableStateOf(to)
    private var title by mutableStateOf(title)
    private val first = title
    private var text by mutableStateOf("")
    private var paper by mutableStateOf<LocalData.Paper?>(null)
    /** The draft is in place. Letters from before that would be lost to it. */
    private var ready by mutableStateOf(false)
    /** What the stored draft looks like in here. It stays as it was stored, readable or not, until the reader changes something. */
    private var untouched: String? = null
    private var trouble by mutableStateOf("")
    private val known = Regex("[ur]/[\\w-]{2,}")

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(Unit) {
            live.drafts.ready()
            if (paper == null) paper = live.drafts.paper(key)?.also { it.text?.let { saved ->
                val old = runCatching { JSONObject(saved) }.getOrNull()
                if (old == null) {
                    trouble = "This draft couldn’t be opened. Check Drafts on this phone."
                } else {
                    if (to.isEmpty()) name = old.optString("to")
                    // The reader never chose the subject of a request, so it is not theirs to bring back.
                    if (!joining) title = old.optString("title")
                    text = old.optString("text")
                }
                untouched = savedMessage()
            } }
            ready = true
            snapshotFlow { savedMessage() }.collect {
                if (it == untouched) return@collect
                untouched = null
                if (app.visits.top === this@MessageScreen && !live.account.covered) live.store(paper) { if (changed) savedMessage() else "" }
            }
        }
        Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
            WriteBar(app, if (joining) "Ask to join" else if (to.startsWith("r/")) "Message mods" else "New message", "Open Reddit", ready && known.matches(whom()) && title.isNotBlank() && text.isNotBlank() && text.length <= 10_000) { send(app, live) }
            Unsaved(app, live, paper, ::savedMessage)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp)) {
                Trouble(app, trouble, Actions.target("message", whom()))
                HandNote(Modifier.padding(bottom = 14.dp))
                if (joining) {
                    Label("To $to", size = 15, weight = FontWeight.Bold)
                    Label("Subject: $title", Modifier.padding(top = 4.dp), 15, colors.quiet)
                    Entry("Why would you like to join?", "${text.length}/500", Modifier.padding(top = 16.dp)) { Field(text, { text = it.take(500) }, "", Modifier.heightIn(min = 120.dp), enabled = ready) }
                    Label("All moderators can read this.", Modifier.padding(top = 8.dp), 13, colors.quiet)
                    return@Column
                }
                if (to.isEmpty()) Entry("To") {
                    Column {
                        Field(name, { name = it.trim(); trouble = "" }, "u/name", one = true, capitals = false, enabled = ready)
                        Label("A username, or r/ and a community for its mods", Modifier.padding(top = 6.dp), 13, colors.quiet)
                    }
                } else Label("To $to", size = 15, weight = FontWeight.Bold)
                Entry("Subject", modifier = Modifier.padding(top = 16.dp)) { Field(title, { title = it.replace('\n', ' ').take(100) }, "", one = true, enabled = ready) }
                Entry("Message", modifier = Modifier.padding(top = 16.dp)) { Field(text, { text = it }, "", Modifier.heightIn(min = 140.dp), enabled = ready) }
            }
        }
    }

    /** A name without its first letters is a person's. */
    private fun whom() = name.trim('/', ' ').let { if (it.startsWith("u/") || it.startsWith("r/")) it else "u/$it" }

    private fun send(app: App, live: Live) {
        val whom = whom()
        if (live.actions.doubt(Actions.target("message", whom)) != null) return app.tell("Look for your last message to $whom first")
        app.handOver(paper, ::savedMessage, title.trim() + "\n\n" + text.trim(), "/message/compose/?to=$whom", "Message $whom")
    }

    override val steady get() = true

    private val changed get() = text.isNotBlank() || title != first || name != to
    private fun savedMessage() = JSONObject().put("to", name).put("title", title).put("text", text).toString()
    override fun back(app: App) = app.leaving(paper, ::savedMessage, changed, "Keep this message?", "It stays in your drafts on this phone.")

    companion object {
        private const val JOIN = "message:join:"
        /** The page that wrote the draft [text] under [key], for the same person or moderators and the same purpose. */
        fun of(key: String, text: String): MessageScreen {
            if (!key.startsWith(JOIN)) return MessageScreen(key.substringAfter(':'))
            val to = runCatching { JSONObject(text).optString("to") }.getOrDefault("").ifEmpty { key.removePrefix(JOIN) }
            return request(to)
        }
        /** Asks the moderators of [to], as `r/name`, to be let in. */
        fun request(to: String) = MessageScreen(to, "May I join $to?", true)
        fun joins(key: String) = key.startsWith(JOIN)
    }
}

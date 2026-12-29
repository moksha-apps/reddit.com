package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** An answer to a post, or to the comment [id] in it. [title] is what it answers and [author] wrote that. */
class ReplyScreen(private val id: String, private val post: String, private val path: String, private val sub: String, private val title: String, private val author: String) : Screen {
    override val key = "reply:$id"
    override val bare = true
    override val rises = true
    private val script = Script()
    /** Its draft, from when that was read. */
    private var paper by mutableStateOf<LocalData.Paper?>(null)

    @Composable
    override fun Draw(app: App, live: Live) {
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            live.drafts.ready()
            if (paper == null) paper = live.drafts.paper(key, post, place())?.also { script.text = it.text.orEmpty() }
            delay(Motion.arrive)
            runCatching { field.requestFocus() }
        }
        LaunchedEffect(script.text, paper) { live.store(paper) { script.text } }
        Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
            WriteBar(app, "Comment", "Open Reddit", script.text.isNotBlank()) { send(app, live) }
            Unsaved(live, paper) { script.text }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column(Modifier.fillMaxWidth().background(colors.page).ruled().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Label(if (author.isEmpty()) "Replying to a post" else "Replying to u/${author.removePrefix("u/")}", size = 13, color = colors.quiet)
                    Label(title, Modifier.padding(top = 3.dp), 15, weight = if (id == post) FontWeight.Bold else FontWeight.Normal, lines = 8, height = 22f)
                }
                Column(Modifier.padding(16.dp)) {
                    Trouble(app, "", Actions.target("comment", id))
                    live.account.self?.let { self ->
                        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(live.mine.picture, 26.dp, Modifier.padding(end = 8.dp), self.name)
                            Label("u/${self.name}", size = 14, weight = FontWeight.Bold, lines = 1)
                        }
                    }
                    ScriptField(script, "What do you think?", Modifier.heightIn(min = 160.dp).focusRequester(field), 17)
                    HandNote(Modifier.padding(top = 10.dp))
                }
            }
            Tools(app, script, true)
        }
    }

    private fun place() = JSONObject().put("id", id).put("post", post).put("path", path).put("sub", sub).put("title", title.take(600)).put("author", author)

    private fun send(app: App, live: Live) {
        if (live.actions.doubt(Actions.target("comment", id)) != null) return app.tell("Look for your last comment here first")
        app.handOver(paper, { script.text }, script.text.trim(), path, "Comment on Reddit") { app.reread(live, post) }
    }

    override val steady get() = true

    override fun back(app: App) = app.leaving(paper, { script.text }, script.text.isNotBlank(), "Keep this comment?", "It will be here when you come back to this post.")
}

/** New words for something the reader wrote before. [link] is its own address, and [cut] says that [body] is not all of it. */
class EditScreen(private val id: String, private val sub: String, private val link: String, body: List<Block>?, cut: Boolean, private val parent: String? = null, private val title: String = "") : Screen {
    override val key = "edit:$id"
    /** A post is edited on its own page, and a comment is not. */
    private val whole = id.startsWith("t3_")
    override val bare = true
    override val rises = true
    private var body by mutableStateOf(body)
    /** Saving here would throw away the end that never arrived. */
    private var cut by mutableStateOf(cut)
    private var before = plain(body.orEmpty())
    private val script = Script(before)
    /** A list shows only the start of a post, or nothing of a covered one. Its words are read before they can be changed. */
    private var waiting by mutableStateOf(whole && body == null)
    /** The words that were kept here are back in place. Storing anything before that could erase them. */
    private var ready by mutableStateOf(false)
    /** An edit from before is open. It stays until the reader discards it, even when Reddit shows the same words by now. */
    private var held = false
    private var paper by mutableStateOf<LocalData.Paper?>(null)
    private var trouble by mutableStateOf("")
    /** Pictures, lists and bold words are missing here, because this page only knows plain text. */
    private val rich get() = body.orEmpty().any { it.type != "p" || it.words.marks.isNotEmpty() || it.quoted }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            fill(live)
            delay(Motion.arrive)
            runCatching { field.requestFocus() }
        }
        LaunchedEffect(script.text, ready) { if (ready) live.store(paper, ::words) }
        val open = ready && !cut
        WriteBar(app, if (whole) "Edit post" else "Edit comment", "Open Reddit", open && script.text.isNotBlank() && script.text != before) { send(app, live) }
        Unsaved(live, paper, ::words)
        if (!ready) {
            if (trouble.isEmpty()) { if (waiting) Bones(count = 1, pictures = false) } else Failure("Your post didn’t load", "Check your connection and try again.") { live.scope.launch { fill(live) } }
        } else if (cut) Blank(Bare("This is too long to edit here", "Reddit’s own page has all of it.", Art.STRATA, "Edit on Reddit") { app.leave(); app.reveal(link, "Edit") })
        else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            if (whole && title.isNotEmpty()) {
                Label(title, size = 20, weight = FontWeight.Bold, height = 27f)
                Label("Titles can’t be changed.", Modifier.padding(top = 4.dp, bottom = 14.dp), 13, colors.quiet)
            }
            if (rich) Column(Modifier.fillMaxWidth().padding(bottom = 14.dp).background(colors.unread, colors.box).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Label("Links, lists and bold words are missing from this copy. Pasting it on Reddit would lose them.", size = 14, height = 21f)
                TextButton("Edit on Reddit instead", Modifier.offset(x = (-12).dp), size = 14) { app.leave(); app.reveal(link, "Edit") }
            }
            ScriptField(script, "Your words", Modifier.focusRequester(field), if (whole) 16 else 17)
            HandNote(Modifier.padding(top = 10.dp))
            if (!whole) Label("Edited comments are marked.", Modifier.padding(top = 10.dp), 13, colors.quiet)
        }
        if (open) Tools(app, script, true, post = whole)
    }

    /** Reads the words as they stand on Reddit, when they are not here, and then puts back what was kept of an edit. */
    private suspend fun fill(live: Live) {
        if (ready) return
        if (waiting) {
            trouble = ""
            val post = live.reader.read("post", "id" to id).rows.firstOrNull() as? Post
            if (post == null) { trouble = "Your post didn’t load."; return }
            body = post.body.orEmpty()
            cut = post.cut
            before = plain(body.orEmpty())
            waiting = false
        }
        live.drafts.ready()
        paper = live.drafts.paper(key, parent)
        val draft = paper?.text
        held = draft != null
        script.text = draft ?: before
        ready = true
    }

    private fun words() = script.text.takeIf { held || it != before }.orEmpty()

    private fun send(app: App, live: Live) {
        app.handOver(paper, { script.text }, script.text.trim(), link, if (whole) "Edit post" else "Edit comment") { app.reread(live, if (whole) id else parent.orEmpty()) }
    }

    override val steady get() = true

    override fun back(app: App): Boolean {
        if (!ready) return false
        return app.leaving(paper, { script.text }, script.text != before, "Keep your changes?", "They stay on this phone until you discard them.")
    }
}

/** Reads the discussion of the post [id] again wherever it is open, after the reader was on Reddit to write there. */
private fun App.reread(live: Live, id: String) = visits.stack.filterIsInstance<ThreadScreen>().filter { it.id == id }.forEach { it.reload(live) }

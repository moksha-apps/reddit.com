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
    private var busy by mutableStateOf(false)
    private var trouble by mutableStateOf("")

    @Composable
    override fun Draw(app: App, live: Live) {
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            live.drafts.ready()
            if (script.text.isEmpty()) script.text = live.drafts[key].orEmpty()
            // Reddit's own form is opened while the reader writes, so sending does not wait for it.
            live.scope.launch { live.desk.open(path) }
            delay(Motion.arrive)
            runCatching { field.requestFocus() }
        }
        LaunchedEffect(script.text) { if (!busy && script.text.isNotEmpty() && live.drafts[key] != script.text) keep(live) }
        Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
            WriteBar(app, "Comment", "Post", script.text.isNotBlank(), busy) { send(app, live) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column(Modifier.fillMaxWidth().background(colors.page).ruled().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Label(if (author.isEmpty()) "Replying to a post" else "Replying to u/${author.removePrefix("u/")}", size = 13, color = colors.quiet)
                    Label(title, Modifier.padding(top = 3.dp), 15, weight = if (id == post) FontWeight.Bold else FontWeight.Normal, lines = 8, height = 22f)
                }
                Column(Modifier.padding(16.dp)) {
                    Trouble(app, trouble, if (busy) "" else Actions.target("comment", id))
                    live.account.self?.let { self ->
                        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(live.mine.picture, 26.dp, Modifier.padding(end = 8.dp), self.name)
                            Label("u/${self.name}", size = 14, weight = FontWeight.Bold, lines = 1)
                        }
                    }
                    ScriptField(script, "What do you think?", Modifier.heightIn(min = 160.dp).focusRequester(field), 17, !busy) { if (it.isEmpty()) live.drafts.remove(key) }
                }
            }
            Tools(app, script, !busy)
        }
    }

    private fun keep(live: Live) {
        live.drafts.saveDraft(key, script.text, post)
        live.drafts.place(key, JSONObject().put("id", id).put("post", post).put("path", path).put("sub", sub).put("title", title.take(600)).put("author", author))
    }

    private fun send(app: App, live: Live) {
        if (busy) return
        busy = true
        trouble = ""
        live.actions.go {
            val words = script.text.trim()
            try {
                val ended = if (live.desk.open(path)) live.actions.press("post", JSONObject().put("kind", "comment").put("id", id), words) else Ended(Outcome.FAILED)
                if (ended.filled) return@go app.finish("Comment")
                val unsure = ended.outcome == Outcome.UNSURE
                if (ended.outcome != Outcome.DONE) {
                    live.desk.left()
                    if (!unsure && ended.message.isNotEmpty()) trouble = word(ended)
                    if (!unsure) app.tell("Not sent. Your comment is saved here.", "Try again") { if (app.visits.top === this@ReplyScreen) send(app, live) else app.open(this@ReplyScreen) }
                    return@go
                }
                live.drafts.remove(key)
                val self = live.account.self
                val new = ended.result
                if (new.isNotEmpty()) live.marks.of(new).let { it.vote = 1; it.score = 1; it.replies = true; it.at = System.currentTimeMillis() }
                if (new.isNotEmpty()) app.visits.stack.filterIsInstance<ThreadScreen>().filter { it.id == post }.forEach {
                    it.added(Remark(new, id, post, self?.name.orEmpty(), "", System.currentTimeMillis(), false, 1, false, 0, 1, false, false, false, false, false, "", path, false, false, true, false, false, paragraphs(words), false))
                }
                if (app.visits.top === this@ReplyScreen) app.leave()
                app.tell("Comment posted")
            } finally { busy = false }
        }
    }

    override val steady get() = true

    override fun back(app: App) = busy || app.leaving(key, script.text, script.text.isNotBlank(), "Keep this comment?", "It will be here when you come back to this post.")
}

/** New words for something the reader wrote before. [link] is its own address, and [cut] says that [body] is not all of it. */
class EditScreen(private val id: String, private val sub: String, private val link: String, body: List<Block>?, cut: Boolean, private val edited: String? = null, private val parent: String? = null, private val title: String = "") : Screen {
    override val key = "edit:$id"
    /** A post is edited on its own page, and a comment is not. */
    private val whole = id.startsWith("t3_")
    private val path = "/r/$sub/comments/${id.removePrefix("t3_")}/"
    override val bare = true
    override val rises = true
    private var body by mutableStateOf(body)
    /** Saving here would throw away the end that never arrived. */
    private var cut by mutableStateOf(cut)
    private var before = edited ?: plain(body.orEmpty())
    private val script = Script(before)
    /** A list shows only the start of a post, or nothing of a covered one. Its words are read before they can be changed. */
    private var waiting by mutableStateOf(whole && body == null && edited == null)
    /** The words that were kept here are back in place. Storing anything before that could erase them. */
    private var ready by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var trouble by mutableStateOf("")
    /** Pictures, lists and bold words would be lost here, because this page only knows plain text. */
    private val rich get() = edited == null && body.orEmpty().any { it.type != "p" || it.words.marks.isNotEmpty() || it.quoted }

    private val short get() = cut && edited == null

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            fill(live)
            if (whole) live.scope.launch { live.desk.open(path) }
            delay(Motion.arrive)
            runCatching { field.requestFocus() }
        }
        LaunchedEffect(script.text, ready) { if (ready && !busy) live.drafts.saveDraft(key, script.text.takeUnless { it == before }.orEmpty(), parent) }
        val open = ready && !short
        WriteBar(app, if (whole) "Edit post" else "Edit comment", "Save", open && script.text.isNotBlank() && script.text != before, busy) { send(app, live) }
        if (!ready) {
            if (trouble.isEmpty()) { if (waiting) Bones(count = 1, pictures = false) } else Failure("Your post didn’t load", "Check your connection and try again.") { live.scope.launch { fill(live) } }
        } else if (short) Blank(Bare("This is too long to edit here", "Reddit’s own page has all of it.", Art.STRATA, "Edit on Reddit") { app.leave(); app.reveal(link, "Edit") })
        else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            if (whole && title.isNotEmpty()) {
                Label(title, size = 20, weight = FontWeight.Bold, height = 27f)
                Label("Titles can’t be changed.", Modifier.padding(top = 4.dp, bottom = 14.dp), 13, colors.quiet)
            }
            if (rich) Column(Modifier.fillMaxWidth().padding(bottom = 14.dp).background(colors.unread, colors.box).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Label("Links, lists and bold words are lost when you save here.", size = 14, height = 21f)
                TextButton("Edit on Reddit instead", Modifier.offset(x = (-12).dp), size = 14) { app.leave(); app.reveal(link, "Edit") }
            }
            Trouble(app, trouble)
            ScriptField(script, "Your words", Modifier.focusRequester(field), if (whole) 16 else 17, !busy)
            if (!whole) Label("Edited comments are marked.", Modifier.padding(top = 10.dp), 13, colors.quiet)
        }
        if (open) Tools(app, script, !busy, post = whole)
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
        script.text = live.drafts[key] ?: before
        ready = true
    }

    private fun send(app: App, live: Live) {
        if (busy) return
        busy = true
        trouble = ""
        live.actions.go {
            try {
                val words = script.text.trim()
                val ended = if (!whole) live.actions.press("send", JSONObject().put("kind", "editComment").put("id", id).put("sub", sub), words)
                    else if (live.desk.open(path)) live.actions.press("post", JSONObject().put("kind", "editPost").put("id", id), words) else Ended(Outcome.FAILED)
                if (ended.filled) { trouble = word(ended); return@go app.finish("Edit") }
                if (whole) live.desk.left()
                if (ended.message == Actions.UNREAD) app.tell("Couldn’t save this from here. Your words are kept.", "Edit on Reddit") { app.reveal(link, "Edit") }
                if (ended.outcome != Outcome.DONE) { trouble = word(ended); return@go }
                live.drafts.remove(key)
                live.marks.of(id).let { it.edited = words; it.at = System.currentTimeMillis() }
                if (app.visits.top === this@EditScreen) app.leave()
                app.tell(if (whole) "Post saved" else "Comment saved")
            } finally { busy = false }
        }
    }

    override val steady get() = true

    override fun back(app: App) = busy || ready && app.leaving(key, script.text, script.text != before, "Keep your changes?", "They stay on this phone until you save or discard them.")
}

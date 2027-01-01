package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    /** The draft is in place. Letters from before that would be lost to it. */
    private var ready by mutableStateOf(false)
    private val start = Start()
    private val reply = ReplyTo(id, post, path, communityName(sub) ?: sub, author.removePrefix("u/"))
    private val supported = reply.valid()
    private var saving by mutableStateOf(false)
    private var notice by mutableStateOf("")
    private var unavailable by mutableStateOf<Long?>(null)

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(Unit) {
            live.drafts.ready()
            if (paper == null) paper = live.drafts.paper(key, post, place())?.also { script.text = it.text.orEmpty() }
            ready = true
        }
        LaunchedEffect(script.text, paper) { live.store(paper) { script.text } }
        Column(Modifier.fillMaxSize().background(colors.card).imePadding().settles(start)) {
            val step = live.actions.sending(reply.target)
            val attempt = live.actions.doubt(reply.target)
            val editable = ready && !saving && step == null
            val local = supported && plainComment(script.text.trim())
            val action = when {
                saving -> "Saving…"
                step != null -> if (step == Step.SENT) "Checking…" else step.word + "…"
                attempt != null -> "Review"
                script.text.isBlank() || local -> "Post"
                else -> "Open Reddit"
            }
            WriteBar(app, "Comment", action, editable && (script.text.isNotBlank() || attempt != null)) {
                if (attempt != null) review(app, live, attempt)
                else if (local) confirm(app, live)
                else manual(app, live)
            }
            Unsaved(app, live, paper) { script.text }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column(Modifier.fillMaxWidth().background(colors.page).ruled().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Label(if (author.isEmpty()) "Replying to a post" else "Replying to u/${author.removePrefix("u/")}", size = 13, color = colors.quiet)
                    Label(title, Modifier.padding(top = 3.dp), 15, weight = if (id == post) FontWeight.Bold else FontWeight.Normal, lines = 8, height = 22f)
                }
                Column(Modifier.padding(16.dp)) {
                    when {
                        attempt != null -> Banner("Your last comment needs review. Your draft is still here.", action = "Review") {
                            review(app, live, attempt)
                        }
                        step != null -> Banner(step.state)
                        saving -> Banner("Saving your draft before posting…")
                        unavailable == script.revision -> Banner("Reddit didn’t offer a matching editor. Nothing was posted.",
                            action = "Copy and open Reddit") { manual(app, live) }
                        notice.isNotEmpty() -> Banner(notice, action = "Dismiss") { notice = "" }
                    }
                    live.account.self?.let { self ->
                        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(live.mine.picture, 26.dp, Modifier.padding(end = 8.dp), self.name)
                            Label("u/${self.name}", size = 14, weight = FontWeight.Bold, lines = 1)
                        }
                    }
                    ScriptField(script, "What do you think?", Modifier.heightIn(min = 160.dp).starts(app, this@ReplyScreen, start, editable), 17, editable)
                    if (script.text.isNotBlank() && !local && attempt == null) HandNote(Modifier.padding(top = 10.dp))
                    else if (attempt == null && editable) Label("Review your comment before it goes live.",
                        Modifier.padding(top = 10.dp), 13, colors.quiet, height = 20f)
                }
            }
            Tools(app, script, editable)
        }
    }

    private fun place() = JSONObject().put("id", id).put("post", post).put("path", path).put("sub", sub).put("title", title.take(600)).put("author", author)

    private fun review(app: App, live: Live, attempt: String) {
        if (live.actions.doubt(reply.target) == attempt) app.show { ReplyReview(app, live, reply, title, attempt) }
    }

    private fun allowed(app: App, live: Live): Boolean {
        if (app.live !== live || app.visits.top !== this || saving || !ready || !app.front || app.away ||
            live.actions.sending(reply.target) != null || live.actions.doubt(reply.target) != null) return false
        if (live.actions.ready) return true
        live.actions.recover()
        notice = "Checking earlier comments. Try again in a moment."
        return false
    }

    private fun manual(app: App, live: Live) {
        if (!allowed(app, live)) return
        if (!answers(path, post, if (id == post) "" else id) || readingPath(Site.ORIGIN + path) != path) {
            notice = "This draft no longer has a matching link. Your words are still here."
            return
        }
        app.handOver(paper, { script.text }, script.text.trim(), path, "Comment on Reddit") { app.reread(live, post) }
    }

    private fun confirm(app: App, live: Live) {
        if (!allowed(app, live)) return
        val draft = paper
        val viewer = live.account.self
        val proof = live.account.stand
        if (draft == null || !draft.open || viewer == null || proof == null) {
            notice = "Check your account and draft before posting."
            return
        }
        val revision = script.revision
        val text = script.text.trim()
        if (!supported || !plainComment(text)) return
        val where = if (id == post) "Post in r/${reply.sub}?" else "Reply to u/${reply.author}?"
        val preview = if (text.length <= 160) text else text.take(159) + "…"
        app.ask(where, "Anyone who can read this discussion can see your comment as u/${viewer.name}.\n\n$preview",
            "Post", no = "Keep editing") {
            fun valid() = app.live === live && proof == live.account.stand && live.account.self?.id == viewer.id &&
                paper === draft && draft.open && !draft.moved && script.revision == revision && text == script.text.trim()
            val pass = live.actions.pass()
            if (pass == null || !live.actions.allowed(pass) || !valid() || !allowed(app, live)) {
                notice = "Your account or draft changed. Review the comment again."
            } else {
                notice = ""
                unavailable = null
                saving = true
                live.actions.go {
                    try {
                        val saved = draft.save({ live.actions.allowed(pass) && valid() }) { script.text }
                        if (saved != script.text || !valid() || !live.actions.allowed(pass)) {
                            notice = "Couldn’t confirm this draft. Nothing was sent."
                            return@go
                        }
                        saving = false
                        val result = live.actions.comment(pass, reply, text, ::valid) { valid() && draft.drop() }
                        if (!live.actions.holds(pass)) return@go
                        when (result.outcome) {
                            Outcome.DONE -> {
                                if (app.visits.top === this@ReplyScreen) app.leave()
                                app.reread(live, post)
                                app.tell("Comment posted", "View") {
                                    if (app.live === live && live.actions.holds(pass))
                                        app.open(ThreadScreen(post, reply.sub, result.created.removePrefix("t1_")))
                                }
                            }
                            Outcome.EXPIRED -> notice = "The check timed out. Nothing was sent. Your draft is still here."
                            Outcome.ABSENT -> unavailable = revision
                            Outcome.UNSURE, Outcome.HELD -> notice = "Check your comment before posting again."
                            else -> notice = "Couldn’t send this comment. Your draft is still here."
                        }
                    } finally { saving = false }
                }
            }
        }
    }

    override val steady get() = true

    override fun back(app: App): Boolean {
        if (saving) { app.tell("Saving your draft…"); return true }
        // Once preparation begins the exact draft has been stored. Back cancels any ungranted press.
        if (app.live?.actions?.sending(reply.target) != null) return false
        return app.leaving(paper, { script.text }, script.text.isNotBlank(), "Keep this comment?", "It will be here when you come back to this post.")
    }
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
    private val start = Start()
    /** Pictures, lists and bold words are missing here, because this page only knows plain text. */
    private val rich get() = body.orEmpty().any { it.type != "p" || it.words.marks.isNotEmpty() || it.quoted }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        LaunchedEffect(Unit) { fill(live) }
        LaunchedEffect(script.text, ready) { if (ready) live.store(paper, ::words) }
        val open = ready && !cut
        WriteBar(app, if (whole) "Edit post" else "Edit comment", "Open Reddit", open && script.text.isNotBlank() && script.text != before) { send(app, live) }
        Unsaved(app, live, paper, ::words)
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
            ScriptField(script, "Your words", Modifier.starts(app, this@EditScreen, start), if (whole) 16 else 17)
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

/** A reply or edit can affect the same post in several stacks. Never transfer it to another owner. */
private fun App.reread(live: Live, id: String) {
    if (this.live !== live) return
    visits.all.filterIsInstance<ThreadScreen>().filter { it.id == id }.forEach { it.reload() }
}

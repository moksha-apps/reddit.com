package applet

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import org.json.JSONArray
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.FileFailure
import computer.nirvana.moksha.runtime.FileGrant
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.drop
import org.json.JSONObject

/** The bar over a page the reader writes on. */
@Composable
private fun WriteBar(app: App, title: String, word: String, ready: Boolean, busy: Boolean, send: () -> Unit) = Column(Modifier.background(colors.card)) {
    TopBar(app, title, close = true) {
        if (busy) Box(Modifier.padding(end = 20.dp)) { Ring(size = 22.dp) } else Pill(word, Modifier.padding(end = 8.dp), enabled = ready, action = send)
    }
    Divider()
}

/** Ask whether to keep the local text after leaving the editor. */
private fun App.leaving(draft: String, text: String, changed: Boolean): Boolean {
    val live = live
    if (live == null || !changed) return false
    ask("Keep this draft?", "Text stays on this phone for this account. Pick attachments again when you return.", "Keep draft", "Discard", not = { live.drafts.remove(draft); leave() }) { live.drafts[draft] = text; leave() }
    return true
}

/** What Reddit said, or did not say, about something the reader wrote. */
private fun word(ended: Ended) = if (ended.outcome == Outcome.UNSURE) ended.message.ifEmpty { "Reddit did not confirm this. Look for it before you send it again." } else ended.message.ifEmpty { "Reddit didn’t take this. Your words are still here." }

/** What went wrong. When nobody knows whether it was sent, only the reader can say that it is fine to send it [again]. */
@Composable
private fun Trouble(text: String, unsure: Boolean, modifier: Modifier = Modifier, again: () -> Unit) {
    if (text.isEmpty()) return
    Column(modifier.padding(bottom = 8.dp)) {
        Label(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.danger)
        if (unsure) Pill("I looked. Send it", Modifier.padding(top = 4.dp), quiet = true, action = again)
    }
}

/** An answer to a post or to a comment. */
class ReplyScreen(private val id: String, private val post: String, private val path: String, private val sub: String, private val title: String, private val author: String? = null) : Screen {
    override val key = "reply:$id"
    override val bare = true
    override val rises = true
    private var text by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var trouble by mutableStateOf("")
    private var unsure by mutableStateOf(false)

    @Composable
    override fun Draw(app: App, live: Live) {
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            if (text.isEmpty()) text = live.drafts[key].orEmpty()
            // Reddit's own form is opened while the reader writes, so sending does not wait for it.
            live.scope.launch { live.desk.open(path) }
            delay(280)
            runCatching { field.requestFocus() }
        }
        Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
            WriteBar(app, if (author == null) "Add a comment" else "Reply", "Send", text.isNotBlank(), busy) { send(app, live) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp)) {
                author?.let { Label("u/$it", Modifier.padding(bottom = 4.dp), 13, colors.quiet, FontWeight.Bold) }
                Label(title, size = 15, color = colors.quiet, weight = if (author == null) FontWeight.Bold else FontWeight.Normal, lines = 8, height = 21f)
                Divider(Modifier.padding(vertical = 12.dp))
                Trouble(trouble, unsure) { send(app, live, true) }
                Field(text, { text = it; live.drafts.saveDraft(key, it, post) }, if (author == null) "What do you think?" else "Your reply", Modifier.heightIn(min = 160.dp).focusRequester(field), size = 17, plain = true, enabled = !busy, markdown = true)
            }
        }
    }

    private fun send(app: App, live: Live, sure: Boolean = false) {
        if (busy) return
        busy = true
        trouble = ""
        live.actions.go {
            val words = text.trim()
            try {
                val ended = if (live.desk.open(path)) live.actions.press("post", JSONObject().put("kind", "comment").put("id", id), words, sure = sure) else Ended(Outcome.FAILED)
                unsure = ended.outcome == Outcome.UNSURE
                if (ended.outcome != Outcome.DONE) { trouble = word(ended); live.desk.left(); return@go }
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

    override fun back(app: App) = busy || app.leaving(key, text, text.isNotBlank())
}

private val COVERED = Regex(">!(.+?)!<")

/** Words the reader wrote, as the rows of a body until Reddit's own copy is read. Only spoilers are worth marking here. */
internal fun paragraphs(text: String) = text.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }.map { part ->
    val marks = mutableListOf<Mark>()
    var cut = 0
    val shown = COVERED.replace(part) { found ->
        val start = found.range.first - cut
        cut += 4
        marks += Mark(start, start + found.groupValues[1].length, SPOILER, "")
        found.groupValues[1]
    }
    Block("p", 0, 0, false, Words(shown, marks), "", "", 0f, emptyList())
}

/** New words for something the reader wrote before. [link] is its own address, and [cut] says that [body] is not all of it. */
class EditScreen(private val id: String, private val sub: String, private val link: String, body: List<Block>?, cut: Boolean, private val edited: String? = null, private val parent: String? = null) : Screen {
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
    private var text by mutableStateOf(before)
    /** A list shows only the start of a post, or nothing of a covered one. Its words are read before they can be changed. */
    private var waiting by mutableStateOf(whole && body == null && edited == null)
    private var busy by mutableStateOf(false)
    private var trouble by mutableStateOf("")
    /** Pictures, lists and bold words would be lost here, because this page only knows plain text. */
    private val rich get() = edited == null && body.orEmpty().any { it.type != "p" || it.words.marks.isNotEmpty() || it.quoted }

    private val short get() = cut && edited == null

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (waiting) fill(live); live.drafts[key]?.let { text = it }; if (whole) live.scope.launch { live.desk.open(path) }; delay(280); runCatching { field.requestFocus() } }
        WriteBar(app, if (whole) "Edit post" else "Edit comment", "Save", !waiting && !short && text.isNotBlank() && text != before, busy) { send(app, live) }
        if (waiting) Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (trouble.isEmpty()) Label("Loading your post", size = 15, color = colors.quiet)
            else { Label(trouble, size = 15, color = colors.quiet); Pill("Try again") { live.scope.launch { fill(live) } } }
        } else if (short) Blank("This is too long to edit here", "Reddit has all of it.", action = "Edit on Reddit") { app.leave(); app.reveal(link, "Edit") }
        else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp)) {
            if (rich) Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).background(colors.unread, RoundedCornerShape(12.dp)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Links, lists and bold words are lost when you save here.", Modifier.weight(1f), 14)
                Pill("Edit on Reddit", quiet = true) { app.leave(); app.reveal(link, "Edit") }
            }
            if (trouble.isNotEmpty()) Label(trouble, Modifier.padding(bottom = 8.dp), 14, colors.danger)
            Field(text, { text = it; live.drafts.saveDraft(key, it.takeUnless { it == before }.orEmpty(), parent) }, "Your words", Modifier.heightIn(min = 200.dp).focusRequester(field), size = 17, plain = true, enabled = !busy, markdown = true)
        }
    }

    private suspend fun fill(live: Live) {
        trouble = ""
        val post = live.reader.read("post", "id" to id).rows.firstOrNull() as? Post
        if (post == null) { trouble = "Your post didn’t load."; return }
        body = post.body.orEmpty()
        cut = post.cut
        before = plain(body.orEmpty())
        text = before
        waiting = false
    }

    private fun send(app: App, live: Live) {
        if (busy) return
        busy = true
        trouble = ""
        live.actions.go {
            try {
                val words = text.trim()
                val ended = if (!whole) live.actions.press("send", JSONObject().put("kind", "editComment").put("id", id).put("sub", sub), words)
                    else if (live.desk.open(path)) live.actions.press("post", JSONObject().put("kind", "editPost").put("id", id), words) else Ended(Outcome.FAILED)
                if (whole) live.desk.left()
                if (ended.outcome != Outcome.DONE) { trouble = word(ended); return@go }
                live.drafts.remove(key)
                live.marks.of(id).let { it.edited = words; it.at = System.currentTimeMillis() }
                if (app.visits.top === this@EditScreen) app.leave()
                app.tell("Saved")
            } finally { busy = false }
        }
    }

    override val steady get() = true

    override fun back(app: App) = busy || app.leaving(key, text, text != before)
}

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
        LaunchedEffect(Unit) { delay(280); runCatching { field.requestFocus() } }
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
        app.ask("Discard this change?", "Nothing is saved yet.", "Discard") { app.leave() }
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
    override fun back(app: App) = busy || app.leaving(key, savedMessage(), text.isNotBlank() || title != first || name != to)
}

/** A new post. The form on Reddit is filled and pressed from here. With [cross] it shares that post in another community. */
class ComposeScreen(sub: String, private val cross: Post? = null, savedKey: String? = null) : Screen {
    override val key = if (cross == null) savedKey ?: "compose:${java.util.UUID.randomUUID()}" else "crosspost:${cross.id}"
    override val bare = true
    override val rises = true
    private enum class Kind(val label: String, val glyph: Glyph, val word: String) { TEXT("Text", Icons.Text, "TEXT"), PHOTO("Pictures", Icons.Photo, "IMAGE"), VIDEO("Video", Icons.Film, "VIDEO"), LINK("Link", Icons.Link, "LINK"), POLL("Poll draft", Icons.Comment, "POLL") }
    /** One transfer to the page can carry up to 16 files. */
    private val most get() = if (kind == Kind.VIDEO) 1 else 16
    private val files get() = kind == Kind.PHOTO || kind == Kind.VIDEO
    private class Shot(val file: FileGrant) {
        var picture by mutableStateOf<Bitmap?>(null)
        var caption by mutableStateOf("")
        var description by mutableStateOf("")
        var link by mutableStateOf("")
        fun note() = listOf(caption, description, link).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
    }
    private var selected by mutableStateOf<Shot?>(null)
    private var unassigned by mutableStateOf("")

    /** The community, or `u_name` for the reader's own profile. */
    private var sub by mutableStateOf(sub)
    private val person get() = sub.startsWith("u_")
    private val place get() = if (person) "u/${sub.drop(2)}" else "r/$sub"
    private val form get() = if (person) "/user/${sub.drop(2)}/submit/" else "/r/$sub/submit/"
    private var kind by mutableStateOf(Kind.TEXT)
    private var title by mutableStateOf(cross?.title.orEmpty())
    private var body by mutableStateOf("")
    private var link by mutableStateOf("")
    private val shots = mutableStateListOf<Shot>()
    private val options = mutableStateListOf("", "")
    private var days by mutableIntStateOf(3)
    private var restored = false
    private var rulesAttempt by mutableIntStateOf(0)
    private var rulesFailed by mutableStateOf(false)
    private var affiliate by mutableStateOf(false)
    private var selectionKind: Kind? = null
    private val titleLimit get() = rules?.head?.optInt("titleLimit")?.takeIf { it > 0 } ?: 300
    private val changed get() = title != cross?.title.orEmpty() || body.isNotBlank() ||
        link.isNotBlank() || shots.isNotEmpty() || unassigned.isNotEmpty() || options.any { it.isNotBlank() } ||
        (kind == Kind.POLL && (days != 3 || options.size != 2))
    private var savedFlair: String? = null
    private var flair by mutableStateOf<Flair?>(null)
    private var adult by mutableStateOf(false)
    private var spoiler by mutableStateOf(false)
    private var choosing by mutableStateOf(sub.isEmpty())
    private var filter by mutableStateOf("")
    private var others by mutableStateOf<List<Community>>(emptyList())
    private var busy by mutableStateOf("")
    private var trouble by mutableStateOf("")
    private var unsure by mutableStateOf(false)
    /** What this community lets people post, and its flairs. */
    private var rules by mutableStateOf<Answer?>(null)
    /** Reddit's form already has the pictures, so they are not given to it twice. */
    private var given = false

    private val types get() = rules?.head?.optJSONArray("types")?.words().orEmpty()
    private fun allowed(one: Kind) = one == Kind.POLL || cross != null || types.isEmpty() || one.word in types || one == Kind.PHOTO && "GALLERY" in types
    private val ready get() = rules != null && allowed(kind) && sub.isNotEmpty() && title.isNotBlank() &&
        title.length <= titleLimit && (!affiliate || rules?.head?.optBoolean("affiliate") == true) && when (kind) {
        Kind.TEXT -> cross != null || rules?.head?.optBoolean("body") != true || body.isNotBlank()
        Kind.POLL -> false
        Kind.PHOTO, Kind.VIDEO -> shots.isNotEmpty() && shots.all(::validLink)
        Kind.LINK -> Regex("https?://\\S+\\.\\S+").matches(link.trim())
    } && (flair != null || rules?.head?.optBoolean("required") != true)

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(Unit) {
            live.mine.start()
            if (!restored) {
                restored = true
                live.drafts[key]?.let { restore(it) }
            }
            snapshotFlow { if (busy.isEmpty() && !live.account.covered) kept() else null }.collect { value ->
                if (value == null) return@collect
                if (app.visits.top === this@ComposeScreen && !live.account.covered && busy.isEmpty()) {
                    if (changed)
                        live.drafts[key] = value
                    else live.drafts.remove(key)
                }
            }
        }
        LaunchedEffect(sub, rulesAttempt) {
            rules = null
            rulesFailed = false
            if (sub.isEmpty()) return@LaunchedEffect
            val found = live.reader.read("flairs", "name" to sub)
            if (found.good) {
                rules = found
                if (!allowed(kind)) kind = Kind.entries.firstOrNull(::allowed) ?: kind
                savedFlair?.let { id -> flair = found.rows.filterIsInstance<Flair>().find { it.id == id } }
                savedFlair = null
            }
            else {
                rulesFailed = true
                trouble = if (found.status == "gate") "Reddit doesn’t let you post in $place" else "Couldn’t check the posting rules."
            }
        }
        if (choosing) Picker(app, live) else Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
            if (kind == Kind.POLL) WriteBar(app, "Poll draft", "Keep", changed, false) {
                live.drafts[key] = kept()
                app.leave()
            } else WriteBar(app, if (cross == null) "New post" else "Crosspost", "Post", ready, busy.isNotEmpty()) { send(app, live) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp)) {
                val idle = busy.isEmpty()
                Row(Modifier.clip(CircleShape).background(colors.field).clickable(idle, role = Role.Button) { choosing = true }.heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(live.mine.communities.find { it.name.equals(sub, true) }?.icon.orEmpty(), 24.dp, Modifier.padding(end = 8.dp), sub, square = true)
                    Label(place, size = 15, weight = FontWeight.Bold)
                    Icon(Icons.Down, colors.quiet, Modifier.padding(start = 6.dp), 16.dp)
                }
                if (cross == null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                    for (one in Kind.entries) if (allowed(one)) Chip(one.label, glyph = one.glyph, on = one == kind) { if (idle && one != kind) turn(live, one) }
                }
                if (busy.isNotEmpty()) Label(busy, Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.quiet)
                if (rules == null && kind != Kind.POLL) {
                    if (rulesFailed) Pill("Check rules again", quiet = true) { trouble = ""; rulesAttempt++ }
                    else Label("Checking posting rules…", size = 14, color = colors.quiet)
                }
                Trouble(trouble, unsure && ready, Modifier.padding(top = 8.dp)) { send(app, live, true) }
                Field(title, { title = it.replace('\n', ' ') }, "Title", Modifier.padding(top = 12.dp), size = 21, weight = FontWeight.Bold, plain = true, enabled = idle)
                if (title.length > titleLimit - 50) Label("${title.length} of $titleLimit", size = 13, color = if (title.length > titleLimit) colors.danger else colors.quiet)
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    val flairs = rules?.rows.orEmpty().filterIsInstance<Flair>()
                    if (flairs.isNotEmpty()) Chip(flair?.text ?: if (rules?.head?.optBoolean("required") == true) "Add a flair (needed)" else "Add a flair", glyph = Icons.Tag, on = flair != null, more = true) {
                        app.show {
                            SheetTitle("Flair")
                            SheetChoice("None", flair == null) { flair = null; app.hide() }
                            for (one in flairs) SheetChoice(one.text, flair?.id == one.id) { flair = one; app.hide() }
                        }
                    }
                    if (affiliate || rules?.head?.optBoolean("affiliate") == true)
                        Chip("Brand affiliate", on = affiliate) { if (idle) affiliate = !affiliate }
                    Chip("NSFW", on = adult) { if (idle) adult = !adult }
                    if (rules?.head?.optBoolean("spoilers", true) != false) Chip("Spoiler", on = spoiler) { if (idle) spoiler = !spoiler }
                }
                Divider(Modifier.padding(vertical = 8.dp))
                cross?.let { CrossBox(app, it.shared, Modifier.padding(bottom = 12.dp), opens = false) }
                when (kind) {
                    Kind.LINK -> Field(link, { link = it.trim() }, "https://", Modifier.padding(bottom = 12.dp), one = true, glyph = Icons.Link, type = KeyboardType.Uri, enabled = idle)
                    Kind.PHOTO, Kind.VIDEO -> {
                        Shots(app, live, idle)
                        if (kind == Kind.PHOTO) Notes(app, idle)
                    }
                    Kind.POLL -> PollDraft(app)
                    Kind.TEXT -> Unit
                }
                Field(body, { body = it }, if (rules?.head?.optBoolean("body") == true && kind == Kind.TEXT && cross == null) "Body" else "Body (optional)", Modifier.heightIn(min = 160.dp), size = 16, plain = true, enabled = idle, markdown = true)
            }
        }
    }

    @Composable
    private fun PollDraft(app: App) {
        Label("Reddit’s mobile form can’t publish polls. Keep a draft here or copy it for another editor.", size = 14, color = colors.quiet)
        options.forEachIndexed { index, option ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(option, { options[index] = it }, "Choice " + (index + 1), Modifier.weight(1f), one = true)
                if (options.size > 2) Tap(Icons.Close, "Remove choice " + (index + 1)) { options.removeAt(index) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Chip("Add choice", glyph = Icons.Plus) { options.add("") }
            Chip(counted(days.toLong(), "day"), glyph = Icons.Clock, more = true) {
                app.show {
                    SheetTitle("Poll duration")
                    for (value in 1..7) SheetChoice(counted(value.toLong(), "day"), days == value) {
                        days = value
                        app.hide()
                    }
                }
            }
        }
        Pill("Copy poll draft", quiet = true, enabled = title.isNotBlank() && options.all { it.isNotBlank() }) {
            app.copy(draftCopy(title, body, "", "", options, days), "Poll draft")
        }
    }

    private fun notes() = shots.mapIndexedNotNull { i, shot ->
        shot.note().takeIf { it.isNotEmpty() }?.let { "Picture " + (i + 1) + " · " + it }
    }.joinToString("\n\n")

    @Composable
    private fun Notes(app: App, idle: Boolean) {
        if (unassigned.isNotEmpty()) {
            Label("These notes are saved here. Copy them to the new pictures before posting.", size = 14)
            Label(unassigned, color = colors.quiet)
            Pill("Copy notes", quiet = true) { app.copy(unassigned, "Picture notes") }
        }
        if (shots.isEmpty()) return
        Label("Hold a picture and drag to move it. Notes appear in the post body in picture order.", size = 14, color = colors.quiet)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            for ((index, shot) in shots.withIndex()) {
                Chip("Picture " + (index + 1), on = shot == selected) { selected = if (selected === shot) null else shot }
            }
        }
        selected?.takeIf { it in shots }?.let { shot ->
            Field(shot.caption, { shot.caption = it }, "Caption", one = true, enabled = idle)
            Field(shot.description, { shot.description = it }, "Picture description", enabled = idle)
            Field(shot.link, { shot.link = it.trim() }, "Link (https://)", one = true, type = KeyboardType.Uri, enabled = idle)
            if (!validLink(shot)) Label("Use a complete web address.", color = colors.danger, size = 14)
        }
        if (notes().isNotEmpty()) {
            Head("Included below your post")
            Label(notes(), size = 14, color = colors.quiet)
        }
    }

    private fun validLink(shot: Shot) = shot.link.isEmpty() || runCatching {
        val url = java.net.URI(shot.link)
        url.scheme in listOf("https", "http") && !url.host.isNullOrEmpty() && url.userInfo == null
    }.getOrDefault(false)

    @Composable
    private fun Shots(app: App, live: Live, idle: Boolean) = Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        for ((index, shot) in shots.withIndex()) androidx.compose.runtime.key(shot) {
            val drag = if (!idle || given || shots.size < 2) Modifier else Modifier.pointerInput(shot) {
                val step = 120.dp.toPx()
                var distance = 0f
                detectDragGesturesAfterLongPress(onDragStart = { distance = 0f }) { change, amount ->
                    change.consume()
                    distance += amount.x
                    val here = shots.indexOf(shot)
                    if (here < 0) return@detectDragGesturesAfterLongPress
                    val offset = kotlin.math.round(distance / step).toInt()
                    val there = (here + offset).coerceIn(shots.indices)
                    if (there != here) {
                        shots.add(there, shots.removeAt(here))
                        distance -= (there - here) * step
                    }
                }
            }
            Box(Modifier.size(112.dp).clip(RoundedCornerShape(12.dp)).background(colors.field).then(drag)) {
            shot.picture?.let { Image(it.asImageBitmap(), if (kind == Kind.VIDEO) "Video to post" else "Picture to post", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Icon(Icons.Film, colors.quiet, Modifier.align(Alignment.Center))
            if (idle) Box(Modifier.align(Alignment.TopEnd)) { Box(Modifier.align(Alignment.Center).size(28.dp).background(Color(0x99000000), CircleShape)); Tap(Icons.Close, if (kind == Kind.VIDEO) "Remove this video" else "Remove this picture", tint = Color.White, size = 18.dp) { shots -= shot; live.scope.launch { free(live, shot) }; if (given) { given = false; live.desk.left(); clear(live); if (kind == Kind.PHOTO) trouble = "Pick the pictures again" } } }
            if (idle && !given && shots.size > 1) Row(Modifier.align(Alignment.BottomCenter).background(Color(0x99000000))) {
                if (index > 0) Tap(Icons.Back, "Move picture earlier", tint = Color.White) { shots.add(index - 1, shots.removeAt(index)) }
                if (index < shots.lastIndex) Tap(Icons.Right, "Move picture later", tint = Color.White) { shots.add(index + 1, shots.removeAt(index)) }
            }
        } }
        if (shots.size < most) Column(Modifier.size(112.dp).clip(RoundedCornerShape(12.dp)).background(colors.field).clickable(idle && !given, role = Role.Button) { pick(app, live) }, Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(Icons.Plus, colors.strong)
            Label("Add", Modifier.padding(top = 4.dp), 14, colors.strong, FontWeight.Bold)
        }
    }

    private suspend fun free(live: Live, shot: Shot) { try { live.session.release(shot.file) } catch (_: ClientFailure) { } catch (_: FileFailure) { } }
    private fun keepNotes() {
        unassigned = listOf(unassigned, notes()).filter { it.isNotBlank() }.joinToString("\n\n")
    }
    private fun clear(live: Live) { selected = null; selectionKind = null; val old = shots.toList(); shots.clear(); live.scope.launch { old.forEach { free(live, it) } } }

    /** Pictures and a video go into different fields of Reddit's form, so changing between them starts over. */
    private fun turn(live: Live, next: Kind) {
        unsure = false
        if (shots.isNotEmpty() && next != selectionKind && (next == Kind.PHOTO || next == Kind.VIDEO)) { keepNotes(); clear(live); given = false; live.desk.left() }
        kind = next
        trouble = ""
    }

    /** Files are lent only to the page that is open then, so Reddit's form is opened before the picker. */
    private fun pick(app: App, live: Live) {
        busy = "Opening Reddit’s form…"
        trouble = ""
        live.scope.launch {
            try {
                if (!live.desk.open("$form?type=IMAGE")) { trouble = "Couldn’t open Reddit’s form. Try again."; return@launch }
                busy = "Choosing files…"
                val picked = live.session.pickFiles(listOf(if (kind == Kind.VIDEO) "video/*" else "image/*"), most > 1)
                val room = if (app.visits.top === this@ComposeScreen) (most - shots.size).coerceAtLeast(0) else 0
                picked.drop(room).forEach { free(live, Shot(it)) }
                if (picked.size > room) trouble = "You can attach up to $most files here."
                for (file in picked.take(room)) {
                    val shot = Shot(file)
                    selectionKind = kind
                    shots += shot
                    live.scope.launch { shot.picture = try { live.session.preview(file, 320, 320) } catch (_: ClientFailure) { null } catch (_: FileFailure) { null } }
                }
            } catch (_: ClientFailure) { trouble = "Couldn’t open your files" } catch (_: FileFailure) { trouble = "Couldn’t open your files" } finally { busy = "" }
        }
    }

    private fun send(app: App, live: Live, sure: Boolean = false) {
        if (busy.isNotEmpty() || !ready) return
        busy = "Opening Reddit’s form…"
        trouble = ""
        live.actions.go {
            try {
                val name = title.trim()
                val words = listOf(body.trim(), if (kind == Kind.PHOTO) notes() else "")
                    .filter { it.isNotEmpty() }.joinToString("\n\n")
                val open = if (cross != null) "$form?source_id=${cross.id}&composer_entry=crosspost_post_action_bar" else if (files) "$form?type=IMAGE" else "$form?type=${kind.word}" + if (kind == Kind.LINK) "&url=${encoded(link.trim())}" else ""
                if (!live.desk.open(open, again = !files)) { trouble = "Couldn’t open Reddit’s form. Nothing was posted."; unsure = false; return@go }
                val ask = JSONObject().put("kind", "post").put("title", name).put("body", words.isNotEmpty())
                if (files) {
                    busy = "Uploading…"
                    if (!given) {
                        val done = live.actions.attach(shots.map { it.file.handle }, kind == Kind.VIDEO)
                        if (done != Outcome.DONE) { keepNotes(); clear(live); live.desk.left(); trouble = if (kind == Kind.VIDEO) "Reddit didn’t take the video. Pick it again." else "Reddit didn’t take the pictures. Pick them again."; unsure = false; return@go }
                        given = true
                    }
                    ask.put("files", shots.size)
                }
                flair?.let { ask.put("flair", it.id) }
                if (adult) ask.put("adult", true)
                if (spoiler) ask.put("spoiler", true)
                if (affiliate) ask.put("affiliate", true)
                if (!files) busy = "Posting…"
                val ended = live.actions.press("post", ask, words.ifEmpty { null }, if (files) 200_000 else 30_000, sure)
                unsure = ended.outcome == Outcome.UNSURE
                if (ended.outcome != Outcome.DONE) { trouble = word(ended); return@go }
                live.desk.left()
                live.drafts.remove(key)
                clear(live)
                app.tell("Your post is on Reddit")
                if (app.visits.top === this@ComposeScreen) { if (ended.result.startsWith("t3_")) app.replace(ThreadScreen(ended.result, sub)) else app.replace(if (person) ProfileScreen(sub.drop(2)) else CommunityScreen(sub)) }
            } finally { busy = "" }
        }
    }

    @Composable
    private fun Picker(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        val focus = LocalFocusManager.current
        LaunchedEffect(filter) {
            if (filter.trim().length < 2) { others = emptyList(); return@LaunchedEffect }
            delay(250)
            live.reader.read("search", "at" to Site.search(filter.trim(), "communities", "", "", "")).let { if (it.good) others = it.rows.filterIsInstance<Community>() }
        }
        TopBar(app, if (cross == null) "Post to" else "Crosspost to", close = true)
        Field(filter, { filter = it }, "Find a community", Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), one = true, glyph = Icons.Search, capitals = false)
        Divider()
        val mine = live.mine.communities.filter { it.name.contains(filter.trim(), true) }
        val rest = others.filter { found -> mine.none { it.id == found.id } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            if (filter.isBlank()) live.account.self?.let { self -> item("self") { Line("u/${self.name}", "Your own profile", glyph = Icons.Person) { focus.clearFocus(); go(live, "u_${self.name}") } } }
            items(mine + rest, { it.id }) { one ->
                Line("r/${one.name}", if (one in rest) one.text else "", one.icon, Icons.Communities) { focus.clearFocus(); go(live, one.name) }
            }
            if (!live.mine.loaded && !live.mine.failed) item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { Ring() } }
        }
    }

    private fun go(live: Live, to: String) {
        if (!to.equals(sub, true)) { rules = null; savedFlair = null; flair = null; trouble = ""; given = false; if (shots.isNotEmpty()) { keepNotes(); clear(live); trouble = "Pick the pictures again for ${if (to.startsWith("u_")) "your profile" else "r/$to"}" } }
        sub = to
        choosing = false
    }

    private fun kept() = JSONObject().put("sub", sub).put("kind", kind.name).put("title", title).put("body", body).put("link", link).put("adult", adult).put("spoiler", spoiler).put("flair", flair?.id ?: savedFlair)
        .put("affiliate", affiliate).put("options", JSONArray(options)).put("days", days)
        .put("notes", listOf(unassigned, notes()).filter { it.isNotBlank() }.joinToString("\n\n")).toString()
    private fun restore(draft: String) {
        if (cross == null && title.isNotEmpty() || body.isNotEmpty() || link.isNotEmpty()) return
        val old = runCatching { JSONObject(draft) }.getOrNull() ?: return
        affiliate = old.optBoolean("affiliate")
        unassigned = old.optString("notes")
        days = old.optInt("days", 3).coerceIn(1, 7)
        old.optJSONArray("options")?.words()?.takeIf { it.size >= 2 }?.let { options.clear(); options.addAll(it) }
        if (sub.isEmpty()) { sub = old.optString("sub"); choosing = sub.isEmpty() }
        kind = Kind.entries.find { it.name == old.optString("kind") } ?: Kind.TEXT
        savedFlair = old.optString("flair").takeIf { it.isNotEmpty() }
        adult = old.optBoolean("adult")
        spoiler = old.optBoolean("spoiler")
        if (files) trouble = "Choose your attachments again before posting."
        title = old.optString("title"); body = old.optString("body"); link = old.optString("link")
    }

    override val steady get() = true

    override fun back(app: App): Boolean = when {
        busy.isNotEmpty() -> true
        choosing && sub.isNotEmpty() -> { choosing = false; true }
        else -> app.leaving(key, kept(), changed)
    }

    override fun close(app: App) { app.live?.let { live -> clear(live); if (given) live.desk.left() } }
}

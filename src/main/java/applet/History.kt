package applet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener

/**
 * A post as it was when it was opened. What an older entry did not keep, or Reddit hid, is null. [stored] is the entry as
 * it stands on this phone, so storing the list again leaves every other entry as it was.
 */
internal class Opened(val id: String, val community: String, val title: String, val at: Long?, val score: Long?, val comments: Long?, val stored: String)

internal fun opened(post: Post, held: Held): Opened {
    val title = held.named(if (held.known) post.title.take(300) else "Post")
    val score = if (post.hidden) null else held.score
    return Opened(post.id, post.sub, title, post.at, score, post.comments, JSONObject().put("id", post.id).put("sub", post.sub)
        .put("title", title).put("at", post.at).put("score", score).put("comments", post.comments).toString())
}

private val postId = Regex("t3_[a-z0-9]+")

/** The entries of a stored history, or null when any of them is not what this app stores. Such a list is only read, and never stored again. */
internal fun parseHistory(entries: List<String>): List<Opened>? {
    val seen = HashSet<String>()
    return entries.map { stored ->
        val row = wholeJson(stored) as? JSONObject ?: return null
        fun words(name: String) = row.opt(name) as? String
        // Older entries have no numbers. One that is there has to be a number.
        for (name in listOf("at", "score", "comments")) if (row.has(name) && row.opt(name) !is Number) return null
        fun count(name: String) = (row.opt(name) as? Number)?.toLong()
        val id = words("id")?.takeIf { postId.matches(it) && seen.add(it) } ?: return null
        Opened(id, words("sub") ?: return null, words("title") ?: return null, count("at"), count("score"), count("comments"), stored)
    }
}

/** The one JSON value in [text], or null when it does not parse or something follows it. */
internal fun wholeJson(text: String): Any? = runCatching { JSONTokener(text).run { nextValue().takeIf { nextClean() == '\u0000' } } }.getOrNull()

/** Whether the post was opened here. A row that asks this is only drawn again when its own answer changes. */
@Composable
fun LocalData.wasOpened(id: String): Boolean = remember(this, id) { derivedStateOf { id in openedIds } }.value

/** Forgets what was opened, once the reader agrees. */
fun App.clearHistory(live: Live) = if (live.data.shut) reopen() else ask("Clear your history?", "Removes posts you’ve opened from this list.", "Clear", danger = true) { live.data.forgetOpened() }

/** How the posts opened on this phone are ordered. */
enum class Past(val label: String, val detail: String) {
    RECENT("Recent", "Opened last"), OLDEST("Oldest", "Opened first"), COMMUNITY("Community", "Together, by name")
}

/** The posts opened on this phone, newest first unless [order] says otherwise. */
fun LazyListScope.phoneHistory(app: App, live: Live, order: Past = Past.RECENT) {
    val entries = when (order) {
        Past.RECENT -> live.data.history
        Past.OLDEST -> live.data.history.asReversed()
        Past.COMMUNITY -> live.data.history.sortedBy { it.community.lowercase() }
    }
    if (entries.isEmpty()) item("none") {
        if (live.data.shut) Blank("Couldn’t read your history", "What this phone saved for this account can’t be read. Nothing new is being stored.", art = Art.STRATA, action = "Details") { app.reopen() }
        else if (live.data.read("historyOff") == "true") Blank("History is off", "Turn it on under Feeds on this phone in Settings.", art = Art.STILL, action = "Open settings") { app.open(SettingsScreen()) }
        else if (live.data.openedDamaged) Blank("Couldn’t read this list", "What’s stored is kept as it is. Posts you open now aren’t added.", art = Art.STRATA)
        else Blank("Nothing opened yet", "Posts you open show here.", art = Art.STILL)
    }
    items(entries, key = { it.id }) { entry ->
        ListRow({ app.open(ThreadScreen(entry.id, entry.community)) }, Modifier.animateItem(null, Motion.grow(), Motion.fade()).widthIn(max = 720.dp), label = "Open post", trail = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PastVote(live.marks.of(entry.id).vote == 1) { app.open(ThreadScreen(entry.id, entry.community)) }
                Tap(Icons.Dots, "Post options", tint = colors.quiet, size = 20.dp) { app.show { EntrySheet(app, live, entry) } }
            }
        }) {
            PostSummary(live, entry, "when opened")
        }
    }
}

@Composable
private fun PostSummary(live: Live, entry: Opened, whenCounted: String) {
    Label(listOfNotNull("r/" + entry.community, entry.at?.takeIf { it > 0 }?.let(::ago)).joinToString(" · "), size = 13, color = colors.quiet, lines = 1)
    Label(live.marks.of(entry.id).named(entry.title), Modifier.padding(top = 2.dp), 15, weight = FontWeight.Bold, lines = 2, height = 20f)
    val counts = listOfNotNull(entry.score?.let { counted(it, "vote") }, entry.comments?.let { counted(it, "comment") })
    if (counts.isNotEmpty()) Label(counts.joinToString(" · ") + " $whenCounted", Modifier.padding(top = 2.dp), 13, colors.quiet)
}

private fun App.ownsPhoneList(live: Live, proof: Any) = this.live === live && !profiles.switching &&
    live.account.owner != null && live.account.stand == proof

private fun App.changePhonePost(live: Live, proof: Any, entry: Opened, add: Boolean) {
    val source = visits.top
    fun current() = ownsPhoneList(live, proof) && visits.top === source && front && !away
    fun change() {
        live.scope.launch {
            if (!current()) return@launch
            val done = live.data.changeSavedPost(proof, entry, add)
            if (!current()) return@launch
            tell(when {
                !done -> "Couldn’t update this phone’s list. Check Saved."
                add -> "Saved on this phone"
                else -> "Removed from this phone"
            })
        }
    }
    if (!current()) return
    hide()
    if (add) change()
    else ask("Remove from this phone?", "Only this local copy of the link will be removed. Reddit stays unchanged.", "Remove") { change() }
}

@Composable
internal fun PhonePostAction(app: App, live: Live, post: Post) {
    val proof = live.account.stand ?: return
    if (!app.ownsPhoneList(live, proof) || !postId.matches(post.id)) return
    val entries = live.data.savedOnPhone()
    val saved = entries?.find { it.id == post.id }
    if (saved == null && (post.gone || post.removed.isNotEmpty())) return
    if (saved != null) {
        SheetRow("Remove from this phone", Icons.Trash, detail = "Keeps Reddit unchanged") {
            app.changePhonePost(live, proof, saved, false)
        }
    } else {
        SheetRow("Save on this phone", Icons.Bookmark, detail = "Keep the link in You › Saved › This phone") {
            if (!app.ownsPhoneList(live, proof)) return@SheetRow
            when {
                entries == null -> { app.hide(); app.tell("Couldn’t read this phone’s list. Nothing changed.") }
                entries.size >= PHONE_LIMIT -> { app.hide(); app.tell("This phone holds $PHONE_LIMIT posts. Remove one to save another.") }
                else -> app.changePhonePost(live, proof, opened(post, live.marks.of(post.id)), true)
            }
        }
    }
}

/** Local links stay available independently of a slow or failed Saved request. Opening a link never edits the list. */
internal fun LazyListScope.phonePosts(app: App, live: Live, proof: Any, entries: List<Opened>?) {
    if (entries.isNullOrEmpty()) {
        item("phone-empty") {
            if (app.ownsPhoneList(live, proof)) {
                if (entries == null) Blank("Couldn’t read this list", "What’s stored on this phone stays untouched.", art = Art.STRATA)
                else Blank("Nothing saved on this phone", "Choose Save on this phone in a post’s menu. These links are separate from Reddit’s Saved list.", art = Art.STILL)
            }
        }
        return
    }
    item("phone-info") {
        if (app.ownsPhoneList(live, proof))
            Label("Links for this account only. Open posts online.", Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), 13, colors.quiet)
    }
    items(entries, key = { it.id }) { entry ->
        if (app.ownsPhoneList(live, proof)) {
            ListRow({
                if (app.ownsPhoneList(live, proof)) app.open(ThreadScreen(entry.id, entry.community))
            }, Modifier.widthIn(max = 720.dp), label = "Open post", trail = {
                Tap(Icons.Trash, "Remove from this phone", tint = colors.quiet, size = 20.dp) {
                    app.changePhonePost(live, proof, entry, false)
                }
            }) {
                PostSummary(live, entry, "when saved")
            }
        }
    }
}

/** Shows whether the reader's vote on an opened post is up, as far as this phone knows. Votes are cast on the post itself, so it opens that. */
@Composable
private fun PastVote(up: Boolean, open: () -> Unit) =
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Open post", onClick = open)
        .semantics { contentDescription = if (up) "You upvoted this post" else "Open post to vote" }, Alignment.Center) {
        Icon(if (up) Icons.VoteUpFill else Icons.VoteUp, if (up) colors.vote(1) else colors.quiet, size = 20.dp)
    }

/** What this phone can do with one entry. Its votes and comments are old, so voting is left to the post itself. */
@Composable
private fun EntrySheet(app: App, live: Live, entry: Opened) {
    val path = "/comments/${entry.id.removePrefix("t3_")}/"
    SheetTitle(live.marks.of(entry.id).named(entry.title))
    if (entry.community.isNotEmpty()) SheetRow("Open r/${entry.community}", Icons.Person) { app.hide(); app.open(CommunityScreen(entry.community)) }
    SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(Site.ORIGIN + path, "Link") }
    SheetRow("Share with another app", Icons.Share) { app.hide(); app.share(path) }
    SheetRow("Open on Reddit", Icons.Globe) { app.hide(); app.reveal(path, "Reddit") }
    SheetRow("Remove from history", Icons.Trash, detail = "Only from this phone") {
        app.hide()
        live.scope.launch { app.tell(if (live.data.forget(entry.id)) "Removed from your history" else "Couldn’t remove that. Try again") }
    }
}

/** The same list for somebody without a profile page of their own. */
class HistoryScreen : Screen {
    override val key = "opened"
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize()) {
        TopBar(app, "Opened on this phone") { if (live.data.history.isNotEmpty()) TextButton("Clear", size = 14) { app.clearHistory(live) } }
        LazyColumn(Modifier.weight(1f).navigationBarsPadding(), state, PaddingValues(bottom = BarHeight + 16.dp), horizontalAlignment = Alignment.CenterHorizontally) { phoneHistory(app, live) }
    }

    override suspend fun top(app: App) = state.toTop()
}

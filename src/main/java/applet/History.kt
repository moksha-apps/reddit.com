package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** A post as it was when it was opened. What an older entry did not keep, or Reddit hid, is null. */
internal data class Opened(val id: String, val community: String, val title: String, val at: Long? = null, val score: Long? = null, val comments: Long? = null)

/** Null when an entry can't be read, so that a list is never stored again without it. */
internal fun parseHistory(entries: List<String>): List<Opened>? = entries.map {
    val row = runCatching { JSONObject(it) }.getOrNull() ?: return null
    Opened(row.optString("id"), row.optString("sub"), row.optString("title"), row.count("at"), row.count("score"), row.count("comments"))
}

private fun JSONObject.count(name: String) = (opt(name) as? Number)?.toLong()

fun LocalData.opened(post: Post, held: Held) {
    if (read("historyOff") == "true" || post.gone || post.removed.isNotEmpty()) return
    val past = openedPosts ?: return
    val label = held.named(if (held.known) post.title.take(300) else "Post")
    val entries = listOf(Opened(post.id, post.sub, label, post.at, if (post.hidden) null else held.score, post.comments)) + past.filterNot { it.id == post.id }
    save("opened", entries.take(100).map {
        JSONObject().put("id", it.id).put("sub", it.community).put("title", it.title)
            .put("at", it.at).put("score", it.score).put("comments", it.comments).toString()
    })
}

/** Forgets what was opened, once the reader agrees. */
fun App.clearHistory(live: Live) = ask("Clear your history?", "Removes posts you’ve opened from this list.", "Clear", danger = true) { live.data.write("opened", null) }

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
        if (live.data.read("historyOff") == "true") Blank("History is off", "Turn it on under Feeds on this phone in Settings.", art = Art.STILL, action = "Open settings") { app.open(SettingsScreen()) }
        else if (live.data.openedPosts == null) Blank("Couldn’t read this list", "What’s stored is kept as it is. Posts you open now aren’t added.", art = Art.STRATA)
        else Blank("Nothing opened yet", "Posts you open show here.", art = Art.STILL)
    }
    items(entries, key = { it.id }) { entry ->
        ListRow({ app.open(ThreadScreen(entry.id, entry.community)) }, Modifier.animateItem(null, Motion.grow(), Motion.fade()).widthIn(max = 720.dp), label = "Open post") {
            Label(listOfNotNull("r/" + entry.community, entry.at?.takeIf { it > 0 }?.let(::ago)).joinToString(" · "), size = 13, color = colors.quiet, lines = 1)
            Label(live.marks.of(entry.id).named(entry.title), Modifier.padding(top = 2.dp), 15, weight = FontWeight.Bold, lines = 2, height = 20f)
            val counts = listOfNotNull(entry.score?.let { counted(it, "vote") }, entry.comments?.let { counted(it, "comment") })
            if (counts.isNotEmpty()) Label(counts.joinToString(" · ") + " when opened", Modifier.padding(top = 2.dp), 13, colors.quiet)
        }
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

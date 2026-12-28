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

internal data class Opened(val id: String, val community: String, val title: String)

internal fun parseHistory(entries: List<String>) = entries.mapNotNull {
    runCatching { JSONObject(it) }.getOrNull()?.let { row ->
        Opened(row.optString("id"), row.optString("sub"), row.optString("title"))
    }
}

fun LocalData.opened(post: Post) {
    if (read("historyOff") == "true" || post.gone || post.removed.isNotEmpty()) return
    val label = when {
        post.nsfw -> "Adult post"
        post.spoiler -> "Spoiler"
        else -> post.title.take(300)
    }
    val entries = listOf(Opened(post.id, post.sub, label)) + history.filterNot { it.id == post.id }
    save("opened", entries.take(100).map {
        JSONObject().put("id", it.id).put("sub", it.community).put("title", it.title).toString()
    })
}

/** Forgets what was opened, once the reader agrees. */
fun App.clearHistory(live: Live) = ask("Clear your history?", "Removes posts you’ve opened from this list.", "Clear", danger = true) { live.data.write("opened", null) }

/** The posts opened on this phone, newest first. */
fun LazyListScope.phoneHistory(app: App, live: Live) {
    val entries = live.data.history
    if (entries.isEmpty()) item("none") {
        if (live.data.read("historyOff") == "true") Blank("History is off", "Turn it on under Feeds on this phone in Settings.", art = Art.STILL, action = "Open settings") { app.open(SettingsScreen()) }
        else Blank("Nothing opened yet", "Posts you open show here.", art = Art.STILL)
    }
    items(entries, key = { it.id }) { entry ->
        ListRow({ app.open(ThreadScreen(entry.id, entry.community)) }, Modifier.animateItem(null, Motion.grow(), Motion.fade()).widthIn(max = 720.dp), label = "Open post") {
            Label("r/" + entry.community, size = 13, color = colors.quiet, lines = 1)
            Label(entry.title, Modifier.padding(top = 2.dp), 15, weight = FontWeight.Bold, lines = 2, height = 20f)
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

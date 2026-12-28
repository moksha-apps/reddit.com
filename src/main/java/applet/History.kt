package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private data class Opened(val id: String, val community: String, val title: String)

private fun LocalData.history() = list("opened").mapNotNull {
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
    val entries = listOf(Opened(post.id, post.sub, label)) + history().filterNot { it.id == post.id }
    save("opened", entries.take(100).map {
        JSONObject().put("id", it.id).put("sub", it.community).put("title", it.title).toString()
    })
}

class HistoryScreen : Screen {
    override val key = "opened"
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize()) {
        val enabled = live.data.read("historyOff") != "true"
        val entries = remember(live.data.read("opened")) { live.data.history() }
        TopBar(app, "Opened on this phone") {
            if (entries.isNotEmpty()) Tap(Icons.Trash, "Clear history") {
                app.ask("Clear history?", "This removes the list on this phone for the current profile. Your Reddit history stays as it is.", "Clear") {
                    live.data.write("opened", null)
                    app.seen.clear()
                }
            }
        }
        LazyColumn(Modifier.weight(1f).navigationBarsPadding(), state, PaddingValues(bottom = BarHeight + 16.dp)) {
            item {
                Toggle("Keep history", "Remember the last 100 discussions opened in this profile.", enabled) {
                    live.data.write("historyOff", (!it).toString())
                }
                Divider()
            }
            if (entries.isEmpty()) item {
                Blank("No discussions yet", if (enabled) "Open a post to find it here later." else "Turn on history to remember discussions.")
            }
            items(entries, key = { it.id }) { entry ->
                Line(entry.title, "r/" + entry.community, glyph = Icons.Comment) {
                    app.open(ThreadScreen(entry.id, entry.community))
                }
            }
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val INTERESTS = listOf(
    "Making" to listOf("Pottery", "Bookbinding", "Woodwork", "Sewing", "Small engines"),
    "Going places" to listOf("Trains", "Maps", "Bridges", "Walking", "Quiet places"),
    "Computers" to listOf("Programming", "Android", "Kotlin", "Old machines"),
)

/** What the reader likes. It stays on this phone and only decides which communities are searched for. */
class InterestsScreen : Screen {
    override val key = "interests"
    /** What was picked here while the stored list can't be read. */
    private var picked by mutableStateOf(emptyList<String>())
    override val bare = true

    @Composable
    override fun Draw(app: App, live: Live) {
        val stored = live.data.lists("interests")
        val chosen = stored ?: picked
        Column(Modifier.fillMaxSize().background(colors.card)) {
            TopBar(app, "What are you into?") { TextButton("Skip") { app.leave() } }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Label("Pick a few, then see communities to join. What you join shapes For you.", Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp), 15, colors.quiet, height = 22f)
                if (stored == null) Label("What you picked before couldn’t be read. It’s kept as it is, and what you pick now counts only here.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 14, colors.danger, height = 21f)
                // Something picked in an earlier version stays here, so it can be taken back.
                val others = remember { chosen - INTERESTS.flatMap { it.second }.toSet() }
                for ((group, topics) in if (others.isEmpty()) INTERESTS else INTERESTS + ("Also picked" to others)) {
                    Eyebrow(group)
                    FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                        for (topic in topics) Chip(topic, on = topic in chosen) {
                            val next = { list: List<String> -> if (topic in chosen) list - topic else list + topic }
                            if (stored == null) picked = next(picked) else app.keep(live, "interests", next)
                        }
                    }
                }
            }
            Divider()
            Pill("Show me communities", Modifier.background(colors.well).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth(), enabled = chosen.isNotEmpty(), height = 46.dp, wide = true) {
                app.open(SuggestedScreen(chosen))
            }
        }
    }
}

/** Communities Reddit finds for the picked topics. Joining is always a tap of its own. */
class SuggestedScreen(topics: List<String>) : Screen {
    private val at = Site.search(topics.joinToString(" OR "), "communities", "", "", "")
    override val key = "suggested:$at"
    override val address = at.removePrefix("/svc/shreddit")
    override val bare = true
    private var listing: Listing? = null
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = remember {
            listing ?: Listing(live, "search", at, guestPage = if (live.account.phase == Phase.GUEST) GuestPage(this, "Search on Reddit", "Communities for you", "Try again") else null).also { listing = it }
        }
        Framed(app, { TopBar(app, "Communities for you", close = true) { Pill("Done", Modifier.padding(end = 12.dp)) { app.choose(Tab.HOME) } } }) {
            Rows(app, live, listing, state, topInset(), bottom = 0.dp, empty = Bare("No communities found", "Go back and pick something else.", Art.BLOOM), bones = false,
                header = { item("why") { Label("From what you picked.", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), 14, colors.quiet) } })
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

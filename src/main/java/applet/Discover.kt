package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Communities worth a look, and the way into search. */
class DiscoverScreen : Screen {
    override val key = "discover"
    override val address = "/explore/"
    private var listing: Listing? = null
    private var topics by mutableStateOf<List<Topic>>(emptyList())
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = remember { listing ?: Listing(live, "explore", address, arrange = { rows -> topics = rows.filterIsInstance<Topic>(); placed(rows) }).also { this.listing = it } }
        Framed(app, {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(colors.field)
                .clickable(role = Role.Button) { app.open(SearchScreen("")) }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Search, colors.quiet, Modifier.padding(end = 10.dp), 20.dp)
                Label("Search Reddit", size = 16, color = colors.quiet)
            }
        }) {
            Rows(app, live, listing, state, topInset(), empty = Bare("Nothing to suggest", "Search for a community by name.", Art.BLOOM), bones = false, header = {
                item("answers") { Line("Reddit Answers", "Ask a question or review past questions on Reddit", glyph = Icons.Chat) { app.reveal("/answers/", "Reddit Answers") } }
                item("interests") { Line("Pick interests", "Find communities by topic", glyph = Icons.Tag) { app.show { Interests(app, live) } } }
                if (topics.isNotEmpty()) item("topics") {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                        for (one in topics) Chip(one.name) { app.open(TopicScreen(one.path, one.name)) }
                    }
                }
            })
        }
    }

    override suspend fun top(app: App) { if (state.firstVisibleItemIndex == 0) app.open(SearchScreen("")) else state.toTop() }
}

/** Without the topics, and without a heading that nothing stands under. */
private fun placed(rows: List<applet.Row>) = rows.filter { it !is Topic }.let { all -> all.filterIndexed { at, one -> one !is Heading || all.getOrNull(at + 1) is Community } }

class TopicScreen(private val path: String, private val name: String) : Screen {
    override val key = "topic:$path"
    override val address = path
    private var listing: Listing? = null
    private var under by mutableStateOf<List<Topic>>(emptyList())
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = remember { listing ?: Listing(live, "explore", path, arrange = { rows -> under = rows.filterIsInstance<Topic>().filter { it.path != path && it.path.startsWith(path.trimEnd('/') + "/") }; placed(rows) }).also { this.listing = it } }
        Framed(app, { Crown(app, name) }) {
            Rows(app, live, listing, state, topInset(), empty = Bare("Nothing to suggest", art = Art.BLOOM), bones = false, header = {
                if (under.isNotEmpty()) item("topics") {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { for (one in under) Chip(one.name) { app.open(TopicScreen(one.path, one.name)) } }
                }
            })
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

enum class Find(val label: String) { POSTS("Posts"), COMMUNITIES("Communities"), COMMENTS("Comments"), MEDIA("Media"), PEOPLE("People") }

enum class Rank(val label: String) { RELEVANCE("Relevance"), HOT("Hot"), TOP("Top"), NEW("New"), COMMENTS("Comment count") }

/** Search in all of Reddit, or only [inside] one community. */
class SearchScreen(text: String, inside: String = "", initial: Find = Find.POSTS) : Screen {
    private var inside by mutableStateOf(inside)
    override val key = "search:$inside:$initial:$text"
    override val address get() = if (writing || asked.isEmpty()) "/search/" else resultsPath.removePrefix("/svc/shreddit")
    private var text by mutableStateOf(text)
    /** The words the results on screen are for. */
    private var asked by mutableStateOf(text.trim())
    private var find by mutableStateOf(initial)
    private var rank by mutableStateOf(Rank.RELEVANCE)
    private var span by mutableStateOf(Span.ALL)
    private var writing by mutableStateOf(text.isBlank())
    private val lists = HashMap<String, Pair<Listing, LazyListState>>()
    private var ideas by mutableStateOf<List<Community>>(emptyList())
    private val field = FocusRequester()
    private var suggestionsBlocked = false

    private val resultsPath: String get() {
        // Reddit has no order for communities and people.
        val ranked = find != Find.COMMUNITIES && find != Find.PEOPLE
        return Site.search(asked, find.name.lowercase(), if (ranked) rank.name.lowercase() else "", if (ranked && span != Span.ALL) span.name.lowercase() else "", inside)
    }

    private fun held(live: Live): Pair<Listing, LazyListState> {
        val at = resultsPath
        return lists.getOrPut(at) {
            val page = if (live.account.phase == Phase.GUEST) GuestPage(this, "Search on Reddit", "Search Reddit", "Retry search") else null
            Listing(live, "search", at, guestPage = page) to LazyListState()
        }
    }

    private fun go(live: Live, words: String) {
        if (words.isBlank()) return
        text = words.trim()
        if (asked != text) lists.clear()
        asked = text
        writing = false
        live.recents.add(asked)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val focus = LocalFocusManager.current
        LaunchedEffect(Unit) { if (writing && asked.isEmpty()) { delay(250); runCatching { field.requestFocus() } } }
        LaunchedEffect(text, writing, inside) {
            ideas = emptyList()
            if (!writing || suggestionsBlocked || inside.isNotEmpty() || text.trim().length < 2 ||
                text.trim().removePrefix("/").startsWith("r/", true) || text.startsWith("u/")) return@LaunchedEffect
            delay(250)
            val reply = live.reader.read("search", "at" to Site.search(text.trim(), "communities", "", "", ""))
            if (reply.good) {
                live.marks.take(reply.rows)
                ideas = reply.rows.filterIsInstance<Community>().take(8)
            } else if (reply.code in setOf(401, 403, 429)) suggestionsBlocked = true
        }
        Framed(app, {
            Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(Icons.Back, "Back") { focus.clearFocus(); app.back() }
                if (inside.isNotEmpty()) Tap(Icons.Close, "Search all Reddit instead of r/$inside") {
                    inside = ""
                    lists.clear()
                }
                Field(text, { text = it; writing = true }, if (inside.isEmpty()) "Search Reddit" else "Search r/$inside", Modifier.weight(1f).focusRequester(field), one = true, act = ImeAction.Search, capitals = false, done = { focus.clearFocus(); go(live, text) }) {
                    if (text.isNotEmpty()) Tap(Icons.Close, "Clear", tint = colors.quiet, size = 18.dp) { text = ""; writing = true; runCatching { field.requestFocus() } }
                }
            }
            if (!writing) Tabs(if (inside.isEmpty()) Find.entries else listOf(Find.POSTS, Find.COMMENTS, Find.MEDIA), find, { it.label }) {
                find = it
                if (find == Find.COMMENTS && (rank == Rank.COMMENTS || rank == Rank.HOT)) rank = Rank.RELEVANCE
            }
        }) {
            if (writing) Ideas(app, live) { focus.clearFocus(); go(live, it) }
            else {
                val (listing, state) = held(live)
                Rows(app, live, listing, state, topInset(BarHeight + TabsHeight), empty = Bare("Nothing found", "Check the spelling, or use fewer words.", Art.STRATA), bones = find != Find.COMMUNITIES && find != Find.PEOPLE, header = {
                    val page = listing.guestPage
                    if (page != null && listing.rows.isEmpty() && !listing.failed)
                        item("website") { Line(page.label, glyph = Icons.Globe) { page.open(app, live) } }
                    if (find != Find.COMMUNITIES && find != Find.PEOPLE) item("rank") {
                        Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
                            Chip(rank.label, glyph = Icons.Sort, more = true) { app.show { SheetTitle("Sort by"); for (one in Rank.entries) if (find != Find.COMMENTS || one != Rank.HOT && one != Rank.COMMENTS) SheetChoice(one.label, one == rank) { rank = one; app.hide() } } }
                            Chip(span.label, glyph = Icons.Clock, more = true) { app.show { SheetTitle("Posts from"); for (one in Span.entries) SheetChoice(one.label, one == span) { span = one; app.hide() } } }
                        }
                    }
                }, row = { row -> if (find == Find.MEDIA && row is Found && row.image.isNotEmpty()) { Large(app, row); true } else false })
            }
        }
    }

    /** Before the search: what was searched before, and communities whose names fit. */
    @Composable
    private fun Ideas(app: App, live: Live, go: (String) -> Unit) = LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(top = topInset(), bottom = BarHeight + 24.dp)) {
        val words = text.trim()
        if (words.isNotEmpty()) item("go") { Line("Search for “$words”", if (inside.isEmpty()) "" else "in r/$inside", glyph = Icons.Search) { go(words) } }
        if (words.length > 1 && inside.isEmpty()) {
            // Someone who types u/ or r/ names one place, so it comes first.
            communityName(words)?.let { name ->
                item("community") { Line("Go to r/$name", glyph = Icons.Communities) { app.open(CommunityScreen(name)) } }
            }
            Regex("/?u/([A-Za-z0-9_-]{2,21})").matchEntire(words)?.groupValues?.get(1)?.let { name ->
                item("named") { Line("Go to u/$name", glyph = Icons.Person) { app.open(ProfileScreen(name)) } }
            }
            items(ideas, { it.id }) { CommunityRow(app, live, it) }
            if (Regex("[A-Za-z0-9_-]{3,20}").matches(words)) item("person") { Line("Go to u/$words", glyph = Icons.Person) { app.open(ProfileScreen(words)) } }
        }
        val past = live.recents.words.filter { it.contains(words, true) }
        if (past.isNotEmpty()) {
            item("recent") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("Recent searches", Modifier.weight(1f).semantics { heading() }, 17, colors.text, FontWeight.Bold)
                    Pill("Clear", quiet = true) { live.recents.wipe() }
                }
            }
            items(past, { "recent:$it" }) { one ->
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { go(one) }.heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Clock, colors.quiet, Modifier.padding(end = 12.dp), 20.dp)
                    Label(one, Modifier.weight(1f), 16, lines = 1)
                    Tap(Icons.Close, "Forget $one", tint = colors.quiet, size = 16.dp) { live.recents.drop(one) }
                }
            }
        }
    }

    override val steady get() = true

    override fun back(app: App): Boolean {
        if (!writing || asked.isEmpty()) return false
        text = asked
        writing = false
        return true
    }

    override suspend fun top(app: App) { app.live?.let { held(it).second.toTop() } }
}

/** A picture or video that was found, as large as the list is wide. */
@Composable
private fun Large(app: App, row: Found) = Column(Modifier.padding(bottom = 8.dp).fillMaxWidth().background(colors.card).clickable(role = Role.Button) { app.follow(row.path) }.padding(16.dp)) {
    Label(if (row.at > 0) "${row.subName} · ${ago(row.at)}" else row.subName, size = 13, color = colors.quiet, lines = 1)
    Label(row.title, Modifier.padding(vertical = 6.dp), 16, weight = FontWeight.Bold, lines = 2)
    val box = Modifier.fillMaxWidth().aspectRatio(row.ratio.coerceIn(.8f, 2f))
    if (row.spoiler || row.nsfw && app.appearance.blur) Box(box.background(colors.field, RoundedCornerShape(12.dp)), Alignment.Center) { Icon(Icons.EyeOff, colors.quiet, label = "Hidden picture") }
    else Picture(row.image, 640, box, RoundedCornerShape(12.dp), row.title)
}

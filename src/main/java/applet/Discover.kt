package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Communities worth a look, and the way into search. */
class DiscoverScreen : Screen {
    override val key = "discover"
    override val address = "/explore/"
    private var listing: Listing? = null
    private var topics by mutableStateOf<List<Topic>>(emptyList())
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = remember { listing ?: Listing(live, "explore", address, arrange = { rows -> topics = rows.filterIsInstance<Topic>().filter { it.path.trim('/').count { mark -> mark == '/' } == 1 }; placed(rows) }).also { this.listing = it } }
        val first = listing.rows.firstOrNull { it is Heading }?.id
        val pick = { app.open(InterestsScreen()) }
        // Nothing came, so the page says only that, and how to ask again.
        val missing = listing.failed && listing.rows.isEmpty()
        Framed(app, {
            Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(Icons.Menu, "Communities and feeds") { app.drawer = true }
                Label("Explore", Modifier.padding(start = 4.dp).weight(1f).semantics { heading() }, 18, colors.text, FontWeight.Bold)
                if (!missing) Tap(Icons.Chat, "Reddit Answers, on Reddit’s own page") { app.reveal("/answers/", "Reddit Answers") }
            }
            if (!missing) Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth().height(SearchHeight - 8.dp).clip(colors.box).background(colors.well).border(1.dp, colors.edge, colors.box)
                .clickable(role = Role.Button) { app.open(SearchScreen("")) }.padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Search, colors.quiet, Modifier.padding(end = 10.dp), 20.dp)
                Label("Search Reddit", size = 16, color = colors.quiet, lines = 1)
            }
        }) {
            Rows(app, live, listing, state, topInset(if (missing) BarHeight else BarHeight + SearchHeight), empty = Bare("Nothing to suggest", "Search for a community by name, or pick what you like.", Art.BLOOM, "Pick interests", run = pick), bones = false,
                // The place of the topics is there from the start, or the list would stay with the row below it.
                header = if (missing || listing.loaded && listing.rows.isEmpty()) null else ({ item("topics") { if (topics.isNotEmpty()) Topics(topics, null, { app.scope.launch { state.toTop() } }) { app.open(TopicScreen(it.path, it.name)) } } }),
                row = { row -> if (row is Heading && row.id == first) { Over(row.title, "Pick interests", pick); true } else { if (row is Heading) Over(row.title); row is Heading } })
        }
    }

    override suspend fun top(app: App) { if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) app.open(SearchScreen("")) else state.toTop() }
}

private val SearchHeight = 56.dp

/** The large heading over a group of communities. */
@Composable
private fun Over(title: String, link: String = "", run: () -> Unit = {}) = Column(Modifier.fillMaxWidth().background(colors.card).padding(top = 8.dp)) {
    val below = largeText && link.isNotEmpty()
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(title, Modifier.weight(1f).padding(vertical = 10.dp).semantics { heading() }, 18, colors.text, FontWeight.Bold)
        if (link.isNotEmpty() && !below) TextButton(link, size = 14, action = run)
    }
    if (below) TextButton(link, Modifier.padding(start = 4.dp), size = 14, action = run)
}

/** All, and the narrower choices. Nothing [chosen] means All. */
@Composable
private fun Topics(topics: List<Topic>, chosen: String?, all: () -> Unit, choose: (Topic) -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
        Chip("All", on = chosen == null, action = all)
        for (one in topics) Chip(one.name, on = one.path == chosen) { choose(one) }
    }

/** Without the topics, and without a heading that nothing stands under. */
private fun placed(rows: List<applet.Row>) = rows.filter { it !is Topic }.let { all -> all.filterIndexed { at, one -> one !is Heading || all.getOrNull(at + 1) is Community } }

/** Communities of one topic. Its narrower topics change the list in place. */
class TopicScreen(private val path: String, private val name: String) : Screen {
    override val key = "topic:$path"
    private var chosen by mutableStateOf<String?>(null)
    override val address get() = chosen ?: path
    private val lists = HashMap<String, Pair<Listing, LazyListState>>()
    private var under by mutableStateOf<List<Topic>>(emptyList())

    private fun held(live: Live) = address.let { at ->
        lists.getOrPut(at) {
            Listing(live, "explore", at, arrange = { rows ->
                if (at == path) under = rows.filterIsInstance<Topic>().filter { it.path != path && it.path.startsWith(path.trimEnd('/') + "/") }
                placed(rows)
            }) to LazyListState()
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val (listing, state) = held(live)
        Framed(app, { Crown(app, name) }) {
            Rows(app, live, listing, state, topInset(), empty = Bare("Nothing to suggest", "Try another topic, or search by name.", Art.BLOOM), bones = false,
                header = if (listing.loaded && listing.rows.isEmpty() && under.isEmpty()) null else ({ item("topics") { if (under.isNotEmpty()) Topics(under, chosen, { chosen = null }) { chosen = it.path } } }),
                row = { row -> if (row is Heading) Over(row.title); row is Heading })
        }
    }

    override suspend fun top(app: App) { app.live?.let { held(it).second.toTop() } }
}

enum class Find(val label: String) { POSTS("Posts"), COMMUNITIES("Communities"), COMMENTS("Comments"), MEDIA("Media"), PEOPLE("People") }

enum class Rank(val label: String) { RELEVANCE("Relevance"), HOT("Hot"), TOP("Top"), NEW("New"), COMMENTS("Most comments") }

/** What finds every post with the flair [name]. */
fun flaired(name: String) = "flair:\"${name.replace("\"", "")}\""

/** Search in all of Reddit, or only [inside] one community, which may bring the [flairs] of its posts. */
class SearchScreen(text: String, inside: String = "", initial: Find = Find.POSTS, private val flairs: List<String> = emptyList()) : Screen {
    private var inside by mutableStateOf(inside)
    override val key = "search:$inside:$initial:$text"
    override val low get() = writing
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
    /** The words [ideas] are for. */
    private var hinted = ""
    private val field = FocusRequester()
    private var suggestionsBlocked = false

    private val resultsPath: String get() {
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
        live.data.remember(past, asked)
    }

    /** What was searched in one community is kept apart from the rest. */
    private val past get() = if (inside.isEmpty()) "recents" else "recents.${inside.lowercase()}"

    /** Opens a place that was named in full, and keeps it with the recent searches. */
    private fun visit(app: App, live: Live, name: String) {
        if (inside.isEmpty()) live.data.remember(past, name)
        app.open(if (name.startsWith("u/")) ProfileScreen(name.drop(2)) else CommunityScreen(name.drop(2)))
    }

    private val start = Start()

    /** Reddit has no order for communities and people. */
    private val ranked get() = find != Find.COMMUNITIES && find != Find.PEOPLE

    @Composable
    override fun Draw(app: App, live: Live) {
        val focus = LocalFocusManager.current
        // In sight and in use: no sheet, question, other page or link from outside over it, and the applet itself in front.
        val used by remember(app) { derivedStateOf { app.shows(this) && app.incoming == null } }
        LaunchedEffect(text, writing, inside, used) {
            val words = text.trim()
            fun wanted() = used && writing && inside.isEmpty() && text.trim() == words
            if (!writing || words != hinted) { ideas = emptyList(); hinted = "" }
            // What is typed goes to Reddit only while this page is the one being used.
            if (!wanted() || hinted.isNotEmpty() || suggestionsBlocked || words.length < 2 ||
                words.removePrefix("/").startsWith("r/", true) || text.startsWith("u/")) return@LaunchedEffect
            delay(Motion.typing)
            if (!wanted()) return@LaunchedEffect
            val reply = live.reader.read("search", "at" to Site.search(words, "communities", "", "", ""), wanted = ::wanted)
            if (!wanted()) return@LaunchedEffect
            if (reply.good) {
                hinted = words
                live.marks.take(reply.rows)
                ideas = reply.rows.filterIsInstance<Community>().take(8)
            } else if (reply.code in setOf(401, 403, 429)) suggestionsBlocked = true
        }
        Framed(app, {
            Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(Icons.Back, "Back") { focus.clearFocus(); app.back() }
                Field(text, { text = it; writing = true }, if (inside.isEmpty()) "Search Reddit" else "Search r/$inside", Modifier.padding(start = 2.dp, end = 12.dp).weight(1f).focusRequester(field).starts(app, this@SearchScreen, start, writing && asked.isEmpty()), one = true, glyph = Icons.Search, act = ImeAction.Search, capitals = false, done = { focus.clearFocus(); go(live, text) }) {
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
                val wider = ranked && span != Span.ALL
                Rows(app, live, listing, state, topInset(BarHeight + TabsHeight), empty = Bare("Nothing for “$asked”" + if (wider) " " + span.past.lowercase() else "", if (wider) "Check the spelling or look further back." else "Check the spelling, or use fewer words.", Art.STRATA,
                    if (wider) "Search all time" else if (inside.isNotEmpty()) "Search all of Reddit" else "") { if (wider) span = Span.ALL else inside = "" },
                    bones = ranked && find != Find.MEDIA, group = if (find == Find.MEDIA) ::pairs else null, header = {
                    val page = listing.guestPage
                    if (page != null && listing.rows.isEmpty() && !listing.failed)
                        item("website") { Line(page.label, glyph = Icons.Globe) { page.open(app, live) } }
                    if (ranked || inside.isNotEmpty()) item("rank") {
                        Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().background(colors.card).ruled().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
                            if (inside.isNotEmpty()) Within()
                            if (ranked) Chip(rank.label, glyph = Icons.Sort, more = true) { app.show { SheetTitle("Sort by"); for (one in Rank.entries) if (find != Find.COMMENTS || one != Rank.HOT && one != Rank.COMMENTS) SheetChoice(one.label, one == rank) { rank = one; app.hide() } } }
                            if (ranked) Chip(span.past, on = span != Span.ALL, more = true) { app.show { SheetTitle("Posted in"); for (one in Span.entries.reversed()) SheetChoice(one.past, one == span) { span = one; app.hide() } } }
                        }
                    }
                })
            }
        }
    }

    /** Names the community that is searched. A tap searches everything instead. */
    @Composable
    private fun Within() = Chip("r/$inside", on = true, close = true) { inside = "" }

    /** Before the search: what was searched before, and communities whose names fit. */
    @Composable
    @OptIn(ExperimentalLayoutApi::class)
    private fun Ideas(app: App, live: Live, go: (String) -> Unit) = LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(top = topInset(), bottom = BarHeight + 24.dp)) {
        val words = text.trim()
        val kept = live.data.list(past).filter { it.contains(words, true) }
        if (inside.isNotEmpty()) item("inside") { Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).animateItem(null, null, Motion.fade())) { Within() } }
        if (words.isNotEmpty()) item("go") { Phrase(words, Icons.Search) { go(words) } }
        // The communities the reader joined are known here, so they come at the first letter and nothing is asked for them.
        val named = words.removePrefix("/").let { if (it.startsWith("r/", true)) it.drop(2) else it }
        val own = if (inside.isNotEmpty() || named.isEmpty()) emptyList() else live.mine.communities.filter { it.name.contains(named, true) }.sortedBy { !it.name.startsWith(named, true) }.take(3)
        if (words.isNotEmpty() && inside.isEmpty()) {
            // Someone who types u/ or r/ names one place, so it comes first.
            val place = communityName(words)?.takeIf { name -> words.length > 1 && own.none { it.name.equals(name, true) } }
            val person = Regex("/?u/([A-Za-z0-9_-]{2,21})").matchEntire(words)?.groupValues?.get(1) ?: words.takeIf { place == null && Regex("[A-Za-z0-9_-]{3,20}").matches(it) }
            if (place != null || own.isNotEmpty() || ideas.isNotEmpty()) item("communities") { Eyebrow("Communities") }
            place?.let { name -> item("community") { ListRow({ visit(app, live, "r/$name") }, lead = { Avatar("", 36.dp, name = name, square = true) }) { Label("r/$name", size = 15, weight = FontWeight.Medium, lines = 1) } } }
            items(own, { "own:${it.id}" }) { one ->
                ListRow({ visit(app, live, "r/${one.name}") }, Modifier.animateItem(null, Motion.grow(), Motion.fade()), lead = { Avatar(one.icon, 36.dp, name = one.name, square = true) }) {
                    Label("r/${one.name}", size = 15, weight = FontWeight.Medium, lines = 1)
                    Label("Joined", Modifier.padding(top = 1.dp), 13, colors.quiet, lines = 1)
                }
            }
            items(ideas.filterNot { idea -> idea.name.equals(place, true) || own.any { it.name.equals(idea.name, true) } }, { it.id }) { CommunityRow(app, live, it) { live.data.remember(past, "r/${it.name}") } }
            person?.let { name ->
                item("people") { Eyebrow("People") }
                item("person") { ListRow({ visit(app, live, "u/$name") }, lead = { Avatar("", 36.dp, name = name) }) { Label("u/$name", size = 15, weight = FontWeight.Medium, lines = 1); Label("Go to this profile", Modifier.padding(top = 2.dp), 13, colors.quiet) } }
            }
        }
        if (live.data.lists(past) == null) item("unread list") {
            Label("Your recent searches couldn’t be read. They’re kept as they are, and new ones aren’t added.", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp), 14, colors.quiet, height = 21f)
        }
        if (kept.isNotEmpty()) {
            item("recent") {
                Eyebrow(if (inside.isEmpty()) "Recent" else "Recent here", link = "Clear all") {
                    app.ask("Clear all recent searches?", "They’re only on this phone.", "Clear all") { app.keep(live, past, { emptyList() }) }
                }
            }
            items(kept, { "recent:$it" }) { one ->
                val place = inside.isEmpty() && (one.startsWith("r/") || one.startsWith("u/")) && one.drop(2).matches(Regex("[A-Za-z0-9_-]+"))
                ListRow({ if (place) visit(app, live, one) else go(one) }, Modifier.animateItem(null, Motion.grow(), Motion.fade()),
                    lead = { if (place) Avatar(live.mine.communities.find { one.startsWith("r/") && it.name.equals(one.drop(2), true) }?.icon.orEmpty(), 30.dp, name = one, square = one.startsWith("r/")) else Icon(Icons.Clock, colors.quiet, size = 20.dp) },
                    trail = { Tap(Icons.Close, "Forget $one", tint = colors.quiet, size = 22.dp) { app.keep(live, past, { it - one }) } }) { Label(one, size = 15, weight = FontWeight.Medium, lines = 1) }
            }
        } else if (words.isEmpty()) item("start") {
            Label(if (inside.isEmpty()) "Search for posts, communities, comments or people." else "Search the posts and comments of r/$inside.", Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 30.dp), 15, colors.quiet, align = TextAlign.Center)
        }
        if (inside.isNotEmpty() && words.isEmpty() && flairs.isNotEmpty()) {
            item("flair") { Eyebrow("Flair") }
            item("flairs") {
                FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { for (one in flairs) Chip(one) { go(flaired(one)) } }
            }
        }
    }

    @Composable
    private fun Phrase(words: String, glyph: Glyph, go: () -> Unit) = ListRow(go, lead = { Icon(glyph, colors.quiet, size = 20.dp) }) { Label(words, size = 15, weight = FontWeight.Medium, lines = 2) }

    override val steady get() = true

    override fun back(app: App): Boolean {
        if (!writing || asked.isEmpty()) return false
        text = asked
        writing = false
        return true
    }

    override suspend fun top(app: App) { app.live?.let { held(it).second.toTop() } }
}

private fun pairs(rows: List<applet.Row>) = tiles(rows, 2)

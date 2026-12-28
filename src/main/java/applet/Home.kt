package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

enum class Feed(val label: String, val at: String) {
    FOR_YOU("For you", "/svc/shreddit/feeds/interest-home-feed?feed=for-you"),
    FOLLOWING("Following", "/svc/shreddit/feeds/interest-home-feed?feed=following"),
    LATEST("Latest", "/svc/shreddit/feeds/home-feed?sort=new"),
    POPULAR("Popular", "/svc/shreddit/feeds/popular-feed?sort="),
    NEWS("News", "/svc/shreddit/feeds/news-feed?sort=BEST")
}

enum class Sort(val label: String) { BEST("Best"), HOT("Hot"), NEW("New"), TOP("Top"), RISING("Rising") }

/** The space a bar of one row takes at the top. */
@Composable
fun topInset(rows: Dp = BarHeight): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + rows

/** A bar over a list. It slides away with the list, and the clock keeps a plain ground. */
@Composable
fun Framed(app: App, bar: @Composable ColumnScope.() -> Unit, content: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) {
    content()
    Column(Modifier.fillMaxWidth().graphicsLayer { translationY = -app.bars.level * size.height }.background(colors.page)) {
        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        bar()
        Divider()
    }
    Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(colors.page))
}

/** A row in a sheet where one of several is chosen. */
@Composable
fun SheetChoice(label: String, chosen: Boolean, glyph: Glyph? = null, choose: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(chosen, role = Role.RadioButton, onClick = choose).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        glyph?.let { Icon(it, colors.text, Modifier.padding(end = 16.dp)) }
        Label(label, Modifier.weight(1f), 16, if (chosen) colors.strong else colors.text, if (chosen) FontWeight.Bold else FontWeight.Medium)
        if (chosen) Icon(Icons.Check, colors.accent, size = 20.dp)
    }

class HomeScreen : Screen {
    override val key = "home"
    override val address get() = when (feed) {
        Feed.POPULAR -> Site.POPULAR
        Feed.NEWS -> "/news/"
        else -> "/"
    }
    private var initialized = false
    private var span by mutableStateOf(Span.DAY)
    private var feed by mutableStateOf(Feed.FOR_YOU)
    private var sort by mutableStateOf(Sort.BEST)
    private val lists = HashMap<String, Pair<Listing, LazyListState>>()

    private fun held(live: Live): Pair<Listing, LazyListState> {
        if (feed == Feed.POPULAR && live.account.phase == Phase.GUEST)
            return lists.getOrPut(Site.POPULAR) { Listing(live, "popular", Site.POPULAR) to LazyListState() }
        val at = if (feed == Feed.POPULAR) feed.at + sort.name + (if (sort == Sort.TOP) "&t=${span.name}" else "") else feed.at
        return lists.getOrPut(at) { Listing(live, "posts", at) to LazyListState() }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val guest = live.account.phase == Phase.GUEST
        val choices = if (guest) listOf(Feed.POPULAR, Feed.NEWS) else Feed.entries
        if (!initialized) {
            feed = choices.find { it.name == live.data.read("opening") } ?: choices.first()
            initialized = true
        }
        val (listing, state) = held(live)
        val viewKey = "home.${feed.name}"
        Framed(app, {
            Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(Icons.Menu, "Communities and feeds") { app.show { Feeds(app, live) } }
                Label("Home", Modifier.weight(1f).semantics { heading() }, 22, colors.text, FontWeight.Bold)
                Tap(Icons.Search, "Search Reddit") { app.open(SearchScreen("")) }
                Tap(Icons.Person, "You") { app.choose(Tab.ME) }
            }
            Tabs(choices, feed, { it.label }) { feed = it; app.bars.show() }
        }) {
            Rows(app, live, listing, state, topInset(BarHeight + TabsHeight), viewKey = viewKey,
                empty = "Nothing here yet" to "Explore communities or try a different feed.", header = {
                    if (!listing.popular || listing.rows.isNotEmpty()) item("controls") {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
                            if (guest && feed == Feed.POPULAR) {
                                Chip("Sort and region on Reddit", glyph = Icons.Globe) { app.reveal(address, "Popular on Reddit") }
                            } else if (feed == Feed.POPULAR) {
                                Chip(sort.label, glyph = Icons.Sort, more = true) {
                                    app.show { SheetTitle("Sort by"); for (one in Sort.entries) SheetChoice(one.label, one == sort) { sort = one; app.hide() } }
                                }
                                if (sort == Sort.TOP) Chip(span.label, more = true) {
                                    app.show { SheetTitle("Top posts from"); for (one in Span.entries) SheetChoice(one.label, one == span) { span = one; app.hide() } }
                                }
                                Chip("Region on Reddit", glyph = Icons.Globe) { app.reveal(address, "Popular on Reddit") }
                            }
                            ViewChip(app, live, viewKey)
                        }
                    }
                })
        }
    }

    @Composable
    private fun Feeds(app: App, live: Live) {
        SheetRow("Explore communities", Icons.Search) { app.hide(); app.choose(Tab.DISCOVER) }
        SheetTitle("Feeds")
        for (one in if (live.account.phase == Phase.GUEST) listOf(Feed.POPULAR, Feed.NEWS) else Feed.entries) SheetChoice(one.label, one == feed) { feed = one; app.bars.show(); app.hide() }
        val custom = live.mine.custom
        if (custom.isNotEmpty()) SheetTitle("Custom feeds")
        for (one in custom) SheetRow(one.name, Icons.Folder) { app.open(CustomScreen(one.path, one.name)) }
        val starred = live.mine.communities.filter { live.marks.community(it.name).favorite }
        if (starred.isNotEmpty()) SheetTitle("Favorites")
        for (one in starred) SheetRow("r/${one.name}", Icons.StarFill) { app.open(CommunityScreen(one.name)) }
        if (live.account.phase == Phase.READY) SheetRow("All your communities", Icons.Communities) { app.open(MineScreen()) }
    }

    override suspend fun top(app: App) {
        val live = app.live ?: return
        val (listing, state) = held(live)
        if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) listing.refresh() else state.toTop()
    }
}

/** Far down a list, it first comes near and then moves, so nothing is drawn on the way that nobody sees. */
suspend fun LazyListState.toTop() {
    if (firstVisibleItemIndex > 6) scrollToItem(6)
    animateScrollToItem(0)
}

val LocalView = staticCompositionLocalOf<Density?> { null }

private fun density(app: App, live: Live, key: String) =
    Density.entries.find { it.name == live.data.read("view.$key") } ?: app.appearance.density

@Composable
fun ViewChip(app: App, live: Live, key: String) =
    Chip(density(app, live, key).label, glyph = Icons.Card, more = true) { app.show { DensitySheet(app, live, key) } }

@Composable
fun DensitySheet(app: App, live: Live? = null, key: String? = null) {
    SheetTitle(if (key == null) "Default post view" else "View for this feed")
    val custom = key?.let { live?.data?.read("view.$it") }
    if (key != null) SheetChoice("Default · ${app.appearance.density.label}", custom == null) {
        live?.data?.write("view.$key", null)
        app.hide()
    }
    for (one in Density.entries) SheetChoice(one.label, if (key == null) app.appearance.density == one else custom == one.name) {
        if (key == null) app.appearance.density = one else live?.data?.write("view.$key", one.name)
        app.hide()
    }
}

/** First appearance sets the order. A later page may add a second discussion to an existing story. */
class Story(val discussions: List<Post>) : applet.Row {
    override val id = discussions.first().id
}

fun stories(rows: List<applet.Row>): List<applet.Row> = rows.groupBy { row ->
    if (row is Post && !row.promoted && row.story.isNotEmpty()) row.story else row.id
}.values.map { group ->
    if (group.size == 1) group.first() else Story(group.filterIsInstance<Post>())
}

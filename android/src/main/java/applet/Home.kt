package applet

import androidx.compose.foundation.background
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
    FOR_YOU("Home", "/svc/shreddit/feeds/interest-home-feed?feed=for-you"),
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
    Column(Modifier.fillMaxWidth().graphicsLayer { translationY = -app.bars.level * size.height }.background(colors.card)) {
        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        bar()
        Divider()
    }
    Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(colors.card))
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
    override val address = "/"
    private var feed by mutableStateOf(Feed.FOR_YOU)
    private var sort by mutableStateOf(Sort.BEST)
    private val lists = HashMap<String, Pair<Listing, LazyListState>>()

    private fun held(live: Live): Pair<Listing, LazyListState> {
        val at = if (feed == Feed.POPULAR) feed.at + sort.name else feed.at
        return lists.getOrPut(at) { Listing(live, "posts", at) to LazyListState() }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val guest = live.account.phase == Phase.GUEST
        LaunchedEffect(guest) { if (guest) feed = Feed.POPULAR }
        val (listing, state) = held(live)
        Framed(app, {
            Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 8.dp, end = WheelRoom), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Choose a feed") { app.show { Feeds(app, live) } }.padding(horizontal = 8.dp).semantics(true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
                    Label(feed.label, size = 20, color = colors.strong, weight = FontWeight.Bold, lines = 1)
                    Icon(Icons.Down, colors.strong, Modifier.padding(start = 4.dp), 18.dp)
                }
                Spacer(Modifier.weight(1f))
                if (feed == Feed.POPULAR) Chip(sort.label, glyph = Icons.Sort, more = true) {
                    app.show { SheetTitle("Sort by"); for (one in Sort.entries) SheetChoice(one.label, one == sort) { sort = one; app.hide() } }
                }
                Tap(Icons.Settings, "How posts look", tint = colors.quiet) { app.show { DensitySheet(app) } }
            }
        }) {
            Rows(app, live, listing, state, topInset(), empty = "Nothing here yet" to "Join a few communities and their posts will show up here.")
        }
    }

    @Composable
    private fun Feeds(app: App, live: Live) {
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

@Composable
fun DensitySheet(app: App) {
    SheetTitle("How posts look")
    for (one in Density.entries) SheetChoice(one.label, app.appearance.density == one) { app.appearance.density = one; app.hide() }
}

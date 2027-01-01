package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

enum class Feed(val label: String, val at: String) {
    FOR_YOU("For you", "/svc/shreddit/feeds/interest-home-feed?feed=for-you"),
    FOLLOWING("Following", "/svc/shreddit/feeds/interest-home-feed?feed=following"),
    POPULAR("Popular", "/svc/shreddit/feeds/popular-feed?sort="),
    NEWS("News", "/svc/shreddit/feeds/news-feed?sort=BEST"),
    LATEST("Latest", "/svc/shreddit/feeds/home-feed?sort=new")
}

enum class Sort(val label: String, val detail: String) {
    BEST("Best", "Mixed for you"), HOT("Hot", "Busy right now"), NEW("New", "Newest first"), TOP("Top", "Most votes, then choose a time range"), RISING("Rising", "Picking up votes fast")
}

/** The space a bar of one row takes at the top. */
@Composable
fun topInset(rows: Dp = BarHeight): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + rows

/** A bar over a list. It slides away with the list, and the clock keeps a plain ground. */
@Composable
fun Framed(app: App, bar: @Composable ColumnScope.() -> Unit, content: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) {
    content()
    Column(Modifier.fillMaxWidth().graphicsLayer { translationY = -app.bars.level * size.height }.leaves { app.bars.away }.background(colors.bar)) {
        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        bar()
        Divider()
    }
    Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(colors.bar))
}

class HomeScreen(private val entry: Feed? = null, initialSort: Sort = Sort.BEST, initialSpan: Span = Span.DAY) : Screen {
    override val key = if (entry == null) "home" else "home:$entry:$initialSort:$initialSpan"
    override val address get() = when (feed) {
        Feed.POPULAR -> Site.POPULAR
        Feed.NEWS -> "/news/"
        else -> "/"
    }
    private var span by mutableStateOf(initialSpan)
    /** The feed that is shown. Null until the page has been drawn once, which goes by what this account opened with. */
    private var picked by mutableStateOf<Feed?>(null)
    internal val feed get() = picked ?: Feed.FOR_YOU
    private var sort by mutableStateOf(initialSort)
    /** The newest post of the last visit to Latest. What is older has been offered before. */
    private var met by mutableLongStateOf(0L)
    private val lists = HashMap<String, Pair<Listing, LazyListState>>()

    private fun held(live: Live, feed: Feed = this.feed): Pair<Listing, LazyListState> {
        if (feed == Feed.POPULAR && live.account.phase == Phase.GUEST)
            return lists.getOrPut(Site.POPULAR) { Listing(live, "popular", Site.POPULAR, feed = Feed.POPULAR) to LazyListState() }
        val at = if (feed == Feed.POPULAR) feed.at + sort.name + (if (sort == Sort.TOP) "&t=${span.name}" else "") else feed.at
        return lists.getOrPut(at) { Listing(live, "posts", at, feed = feed.takeIf { it != Feed.POPULAR || sort == Sort.BEST }) to LazyListState() }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val guest = live.account.phase == Phase.GUEST
        val choices = remember(guest) { if (guest) listOf(Feed.POPULAR, Feed.NEWS) else Feed.entries.toList() }
        val first = remember(choices) { entry?.takeIf { it in choices } ?: choices.find { it.name == live.data.read("opening") } ?: choices.first() }
        val open = picked ?: first
        LaunchedEffect(Unit) { if (picked == null) picked = first }
        val pager = rememberPagerState(choices.indexOf(open).coerceAtLeast(0)) { choices.size }
        // A tap on a name moves the pages, and a swipe over the pages moves the name.
        LaunchedEffect(open, choices) { val to = choices.indexOf(open); if (to >= 0 && to != pager.currentPage) pager.animateScrollToPage(to, animationSpec = Motion.page()) }
        LaunchedEffect(pager, choices) { snapshotFlow { pager.settledPage }.drop(1).collect { at -> choices.getOrNull(at)?.let { if (it != (picked ?: first)) { picked = it; app.bars.show() } } } }
        Framed(app, {
            Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (entry != null) Tap(Icons.Back, "Back") { app.back() }
                else Tap(Icons.Menu, "Communities and feeds") { app.drawer = true }
                Label("Home", Modifier.padding(start = 4.dp).weight(1f).semantics { heading() }, 18, colors.text, FontWeight.Bold)
                Tap(Icons.Search, "Search Reddit") { app.open(SearchScreen("")) }
                val me = live.account.self
                if (me == null) Tap(Icons.Person, "Accounts") { app.show { Accounts(app) } }
                else Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Switch account") { app.show { Accounts(app) } }.semantics { contentDescription = "Your accounts" }, Alignment.Center) {
                    Avatar(live.mine.picture, 30.dp, name = me.name)
                }
            }
            Tabs(choices, open, { it.label }) { if (it == open) app.scope.launch { top(app) } else { picked = it; app.bars.show() } }
        }) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { choices[it].name }, userScrollEnabled = !app.appearance.swipes) { at ->
                val one = choices[at]
                val (listing, state) = held(live, one)
                val viewKey = "home.${one.name}"
                LaunchedEffect(listing.loaded, listing.failed) { if (listing.loaded || listing.failed) { app.profiles.arrived(); live.fed = true } }
                if (one == Feed.LATEST) LaunchedEffect(listing.came) {
                    if (listing.came == 0L) return@LaunchedEffect
                    met = live.data.read("latest")?.toLongOrNull() ?: 0L
                    listing.rows.filterIsInstance<Post>().maxOfOrNull { it.at }?.let { live.data.write("latest", maxOf(it, met).toString()) }
                }
                val seam = if (one != Feed.LATEST || met == 0L) null else listing.rows.indexOfFirst { it is Post && it.at in 1..met }.takeIf { it > 0 }?.let { listing.rows[it].id }
                val front = LocalFront.current
                CompositionLocalProvider(LocalFront provides remember(front, one) { derivedStateOf { front.value && one == (picked ?: first) } },
                    LocalSeen provides remember(front, one, pager) { derivedStateOf { front.value && (one == (picked ?: first) || pager.isScrollInProgress) } }) {
                    Rows(app, live, listing, state, topInset(BarHeight + TabsHeight), viewKey = viewKey, hideable = true, group = if (one == Feed.NEWS) ::stories else null,
                        empty = when (one) {
                            Feed.FOLLOWING -> Bare("Join a community to fill this", "Posts from places you join show here.", Art.BLOOM, "Find communities") { app.choose(Tab.DISCOVER) }
                            else -> Bare("Nothing here yet", "Explore communities or try a different feed.", Art.BLOOM, "Find communities") { app.choose(Tab.DISCOVER) }
                        }, // Following without posts has nothing to view another way. Latest has no controls. A view that was chosen for it in an earlier version can still be changed.
                        header = if (one == Feed.FOR_YOU || one == Feed.FOLLOWING && listing.loaded && listing.rows.isEmpty() || one == Feed.LATEST && live.data.read("view.$viewKey") == null) null else ({ item("controls") { if (!listing.popular || listing.rows.isNotEmpty()) Column {
                            if (guest) Banner("You’re reading without an account.", glyph = Icons.Person, action = "Sign in") { app.signIn() }
                            Tools(app, live, one, guest, viewKey)
                        } } }), row = { (it.id == seam).also { first -> if (first) Column { Seam(); RowView(app, live, it) } } })
                }
            }
        }
    }

    @Composable
    private fun Tools(app: App, live: Live, feed: Feed, guest: Boolean, viewKey: String) =
        Row(Modifier.fillMaxWidth().background(colors.card).ruled().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
            if (feed == Feed.POPULAR && guest) Chip("Sort and region on Reddit", glyph = Icons.Globe) { app.reveal(address, "Popular on Reddit") }
            else if (feed == Feed.POPULAR) {
                SortChip(app, sort, span) { to, time -> sort = to; span = time }
                Chip("Region on Reddit", glyph = Icons.Globe) { app.reveal(address, "Popular on Reddit") }
            }
            ViewChip(app, live, viewKey)
        }

    @Composable
    private fun Seam() = Row(Modifier.fillMaxWidth().background(colors.unread).padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Check, colors.danger, Modifier.padding(end = 12.dp), 20.dp)
        Column {
            Label("That’s everything new", size = 15, weight = FontWeight.Medium)
            Label("Older posts carry on below.", size = 13, color = colors.quiet)
        }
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

/** The order of a feed. Top asks for a range of time next. */
@Composable
fun SortChip(app: App, sort: Sort, span: Span, orders: List<Sort> = Sort.entries, pick: (Sort, Span) -> Unit) =
    Chip(if (sort == Sort.TOP) "Top · ${span.label}" else sort.label, glyph = Icons.Sort, more = true) {
        app.show {
            SheetTitle("Sort by")
            for (one in orders) SheetChoice(one.label, one == sort, detail = one.detail) {
                if (one != Sort.TOP) { app.hide(); pick(one, span) }
                else app.show {
                    SheetTitle("Top posts from")
                    for (time in Span.entries) SheetChoice(time.label, time == span) { app.hide(); pick(Sort.TOP, time) }
                }
            }
        }
    }

/** Keeps the top of a page where it is when another list takes its place under [fixed] rows that both share. */
fun LazyListState.follow(before: LazyListState, fixed: Int) {
    if (before === this) return
    if (before.firstVisibleItemIndex < fixed) requestScrollToItem(before.firstVisibleItemIndex, before.firstVisibleItemScrollOffset)
    else if (firstVisibleItemIndex < fixed) requestScrollToItem(fixed)
}

val LocalView = staticCompositionLocalOf<Density?> { null }

private fun density(app: App, live: Live, key: String) =
    Density.entries.find { it.name == live.data.read("view.$key") } ?: app.appearance.density

@Composable
fun ViewChip(app: App, live: Live, key: String) =
    Chip(density(app, live, key).label, glyph = when (density(app, live, key)) { Density.CARD -> Icons.Card; Density.CLASSIC -> Icons.Rows; Density.COMPACT -> Icons.Lines }, more = true) { app.show { DensitySheet(app, live, key) } }

/** The view of one feed, or of every feed that has none of its own. */
@Composable
fun DensitySheet(app: App, live: Live? = null, key: String? = null) {
    SheetTitle("Show posts as")
    if (key == null) Label("A feed or community with a view of its own keeps it.", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), 14, colors.quiet)
    val now = if (live != null && key != null) density(app, live, key) else app.appearance.density
    var everywhere by remember { mutableStateOf(false) }
    val before = remember { app.appearance.density to live?.data?.views().orEmpty() }
    for (one in Density.entries) SheetChoice(one.label, now == one, when (one) { Density.CARD -> Icons.Card; Density.CLASSIC -> Icons.Rows; Density.COMPACT -> Icons.Lines }, one.detail) {
        if (key == null || everywhere) app.appearance.density = one else live?.data?.write("view.$key", one.name)
        if (key == null) app.hide()
    }
    // Every feed and community loses the view of its own. As long as the sheet is open, turning this off brings them back.
    if (live != null && key != null) Toggle("Use this for all feeds", "Changes the default, and clears the view each feed or community has of its own", everywhere) { on ->
        everywhere = on
        app.appearance.density = if (on) now else before.first
        live.data.write(*(if (on) live.data.views().mapValues { null } else before.second + ("view.$key" to now.name)).toList().toTypedArray())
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

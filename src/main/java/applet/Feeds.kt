package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The custom feeds of the person who is signed in. */
class FeedsScreen : Screen {
    override val key = "feeds"
    override val bare = true
    override val address = "/best/communities/1/"
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val mine = live.mine
        LaunchedEffect(Unit) { mine.start() }
        Column(Modifier.fillMaxSize().background(colors.card)) {
            TopBar(app, "Custom feeds") { Tap(Icons.Plus, "New feed") { live.marks.newFeed() } }
            Trouble(app, "", Actions.target("makeFolder", "new"), Modifier.padding(16.dp))
            when {
                !mine.customLoaded && mine.failed -> Failure("Your feeds didn’t load", "Check the connection, then try again.") { mine.stale() }
                !mine.customLoaded -> Bones(posts = false)
                mine.custom.isEmpty() -> Blank(Bare("Group communities your way", "A custom feed shows only the communities you put in it.", Art.WEAVE, "Make one") { live.marks.newFeed() }, Modifier.weight(1f))
                else -> LazyColumn(Modifier.weight(1f), state, PaddingValues(bottom = BarHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), horizontalAlignment = Alignment.CenterHorizontally) {
                    items(mine.custom, { it.path }) { one ->
                        ListRow({ app.open(CustomScreen(one.path, one.name)) }, Modifier.animateItem(Motion.fade(), Motion.grow(), Motion.fade()).widthIn(max = 720.dp), lead = { Avatar(one.icon, 44.dp, name = one.name, square = true) }) {
                            Label(one.name, size = 15, weight = FontWeight.Medium, lines = 2)
                            if (one.count > 0) Label(counted(one.count.toLong(), "communit", "y", "ies"), Modifier.padding(top = 2.dp), 13, colors.quiet)
                        }
                    }
                }
            }
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

private fun counted(count: Long, stem: String, one: String, many: String) = "${short(count)} $stem${if (count == 1L) one else many}"

/** A person's own collection of communities, as one list. */
class CustomScreen(private val path: String, private val name: String) : Screen {
    override val key = "custom:$path"
    override val bare = true
    override val address = path
    private var sort by mutableStateOf(Sort.HOT)
    private var span by mutableStateOf(Span.DAY)
    private val lists = HashMap<String, Pair<Listing, LazyListState>>()

    private fun held(live: Live): Pair<Listing, LazyListState> {
        val at = Site.custom(path, sort.name, if (sort == Sort.TOP) span.name else "")
        return lists.getOrPut(at) { Listing(live, "posts", at) to LazyListState() }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val (listing, state) = held(live)
        val own = path.split('/').getOrNull(2).equals(live.account.self?.name, true)
        val known = live.mine.custom.firstOrNull { it.path == path }
        val edit = { change(live) }
        Framed(app, {
            Crown(app, name, sub = known?.count?.takeIf { it > 0 }?.let { counted(it.toLong(), "communit", "y", "ies") }.orEmpty()) {
                if (own) Tap(Icons.Edit, "Edit feed on Reddit") { edit() }
                Tap(Icons.Dots, "Feed options") { app.show { Menu(app, live, own) } }
            }
        }) {
            Rows(app, live, listing, state, topInset(), viewKey = key, hideable = true, empty = Bare("No posts here", if (own) "Add a few communities and their posts show here." else "Nothing has been posted in these communities.", Art.WEAVE, if (own) "Add communities on Reddit" else "") { edit() }, header = {
                item("sort", "sort") {
                    Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
                        SortChip(app, sort, span, Sort.entries.filter { it != Sort.BEST }) { to, time -> sort = to; span = time }
                        ViewChip(app, live, key)
                    }
                }
            })
        }
    }

    @Composable
    private fun Menu(app: App, live: Live, own: Boolean) {
        SheetTitle(name)
        if (own) SheetRow("Edit name and privacy", Icons.Edit, detail = THERE) { change(live) }
        SheetRow("Make a copy", Icons.Copy, detail = THERE) { change(live) }
        SheetRow("Share", Icons.Share) { app.hide(); app.share(path) }
        if (own) SheetRow("Delete feed", Icons.Trash, colors.danger, THERE) { change(live) }
    }

    /** Opens this feed on Reddit, where its name, its communities and the feed itself are changed. */
    private fun change(live: Live) = live.marks.there("change custom feeds", path, name) { renew(live) }

    /** The feed may hold other communities now. What is shown stays until Reddit answered, and the other orders are read when they are chosen. */
    private suspend fun renew(live: Live) {
        live.mine.stale()
        val shown = held(live)
        lists.values.retainAll { it === shown }
        shown.first.refresh()
    }

    /** Reads the feed at [path] again wherever it is open. */
    companion object {
        suspend fun renew(app: App, live: Live, path: String) {
            live.mine.stale()
            app.visits.all.filterIsInstance<CustomScreen>().filter { it.path == path }.forEach { it.renew(live) }
        }
    }

    override suspend fun top(app: App) { app.live?.let { held(it).second.toTop() } }
}

/** The reader's custom feeds, and which of them hold one community or person. Each opens on Reddit, where that is changed. */
@Composable
fun FolderSheet(app: App, live: Live, id: String, name: String) {
    var answer by remember { mutableStateOf<Answer?>(null) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(id, round) { answer = null; answer = live.reader.read("folders", "id" to id) }
    SheetTitle("Add $name to")
    val now = answer
    when {
        now == null -> Label("Loading your custom feeds…", Modifier.padding(horizontal = 16.dp, vertical = 16.dp), 15, colors.quiet)
        !now.good -> Banner("Your custom feeds didn’t load.", action = "Try again") { round++ }
        else -> for (one in now.rows.filterIsInstance<Custom>()) SheetRow(one.name, if (one.added) Icons.Check else Icons.Folder, detail = if (one.added) "Already in this feed. $THERE" else THERE) {
            live.marks.there("change custom feeds", one.path, one.name) { CustomScreen.renew(app, live, one.path) }
        }
    }
    if (!id.matches(COMMUNITY_ID)) Label("Reddit doesn’t show which feeds already hold a person.", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), 13, colors.quiet)
    SheetRow("New custom feed", Icons.Plus, detail = THERE) { live.marks.newFeed() }
    Pill("Done", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), height = 46.dp, wide = true) { app.hide() }
}

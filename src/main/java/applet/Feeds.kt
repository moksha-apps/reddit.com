package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The custom feeds of the person who is signed in. */
class FeedsScreen : Screen {
    override val key = "feeds"
    override val address = "/best/communities/1/"
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val mine = live.mine
        LaunchedEffect(Unit) { mine.start() }
        Column(Modifier.fillMaxSize().background(colors.card)) {
            TopBar(app, "Custom feeds") { Tap(Icons.Plus, "New feed") { app.open(FolderScreen()) } }
            when {
                !mine.loaded && mine.failed -> Failure("Your feeds didn’t load", "Check the connection, then try again.") { mine.stale() }
                !mine.loaded -> Bones(posts = false)
                mine.custom.isEmpty() -> Blank(Bare("Group communities your way", "A custom feed shows only the communities you put in it.", Art.WEAVE, "Make one") { app.open(FolderScreen()) }, Modifier.weight(1f))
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
    override val address = path
    private var sort by mutableStateOf(Sort.HOT)
    private var span by mutableStateOf(Span.DAY)
    private val lists = mutableStateMapOf<String, Pair<Listing, LazyListState>>()

    private fun held(live: Live): Pair<Listing, LazyListState> {
        val at = Site.custom(path, sort.name, if (sort == Sort.TOP) span.name else "")
        return lists[at] ?: (Listing(live, "posts", at) to LazyListState()).also { lists[at] = it }
    }

    /** The communities the loaded posts came from. They are worth asking about, but only Reddit says which are in the feed. */
    private fun communities() = lists.values.flatMap { it.first.rows }.filterIsInstance<Post>()
        .filter { !it.personal && !it.promoted && it.subId.matches(COMMUNITY_ID) && communityName(it.sub) == it.sub && it.subName.equals("r/${it.sub}", true) }
        .distinctBy { it.subId }.map { it.subId to it.sub }.sortedBy { it.second.lowercase() }

    @Composable
    override fun Draw(app: App, live: Live) {
        val (listing, state) = held(live)
        val own = path.split('/').getOrNull(2).equals(live.account.self?.name, true)
        val known = live.mine.custom.firstOrNull { it.path == path }
        val edit = { app.open(EditFeedScreen(path, name, communities()) { lists.clear() }) }
        Framed(app, {
            Crown(app, name, sub = known?.count?.takeIf { it > 0 }?.let { counted(it.toLong(), "communit", "y", "ies") }.orEmpty()) {
                if (own) Tap(Icons.Edit, "Edit feed") { edit() }
                Tap(Icons.Dots, "Feed options") { app.show { Menu(app, live, own) } }
            }
        }) {
            Rows(app, live, listing, state, topInset(), viewKey = key, empty = Bare("No posts here", if (own) "Add a few communities and their posts show here." else "Nothing has been posted in these communities.", Art.WEAVE, if (own) "Add communities" else "") { edit() }, header = {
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
        if (own) SheetRow("Edit name and privacy", Icons.Edit, detail = "Opens on Reddit") { app.reveal(path, name) }
        SheetRow("Make a copy", Icons.Copy) { app.hide(); app.member("copy a feed") { app.open(FolderScreen(copy = FeedCopy(path, name, communities()))) } }
        SheetRow("Share", Icons.Share) { app.hide(); app.share(path) }
        if (own) SheetRow("Delete feed", Icons.Trash, colors.danger) {
            app.hide()
            app.ask("Delete $name?", "You stay a member of its communities.", "Delete", danger = true) { live.marks.deleteFolder(path) }
        }
    }

    override suspend fun top(app: App) { app.live?.let { held(it).second.toTop() } }
}

/**
 * Puts communities into a custom feed and takes them out. Each tap is a change of its own on Reddit. Reddit has no full
 * list for this, so it is asked about each community as its row comes on screen, and only what it confirms can be changed.
 */
class EditFeedScreen(private val path: String, private val name: String, private val found: List<Pair<String, String>>, private val offered: List<Pair<String, String>> = emptyList(), private val changed: () -> Unit = {}) : Screen {
    override val key = "edit:$path"
    override val address = path
    private var words by mutableStateOf("")
    private var results by mutableStateOf<List<Community>?>(null)
    private var failed by mutableStateOf(false)
    /** Communities added here, which no loaded post has named yet. */
    private var added by mutableStateOf<List<Pair<String, String>>>(emptyList())
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val marks = live.marks
        fun put(id: String, sub: String, to: Boolean) {
            if (to && found.none { it.first == id } && added.none { it.first == id }) added = added + (id to sub)
            marks.folder(path, name, id, to)
            changed()
        }
        LaunchedEffect(Unit) { live.mine.start() }
        LaunchedEffect(words) {
            results = null; failed = false
            if (words.isBlank()) return@LaunchedEffect
            delay(Motion.typing)
            val answer = live.reader.read("search", "at" to Site.search(words.trim(), "communities", "", "", ""))
            failed = !answer.good && answer.status != "empty"
            results = answer.rows.filterIsInstance<Community>()
        }
        // What this feed showed or got here stands at the top until Reddit says that it is not in it.
        val near = (found + added).mapTo(HashSet()) { it.first }
        val (here, more) = (found + added + offered + live.mine.communities.map { it.id to it.name }).distinctBy { it.first }
            .partition { (id) -> marks.filed(path, id).let { it == Filed.IN || id in near && it != Filed.OUT } }
        val icons = live.mine.communities.associate { it.id to it.icon }
        Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
            TopBar(app, name)
            LazyColumn(Modifier.weight(1f), state, PaddingValues(bottom = BarHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
                item("find") { Field(words, { words = it }, "Add a community", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), one = true, glyph = Icons.Search, capitals = false) }
                if (words.isNotBlank()) {
                    val now = results
                    if (now == null) item("wait") { Bones(posts = false, count = 3) }
                    else if (now.isEmpty()) item("none") { Label(if (failed) "Communities didn’t load. Check the connection and type again." else "No community matches.", Modifier.padding(16.dp), 15, colors.quiet) }
                    else items(now, { "found:${it.id}" }) { one -> Member(app, marks, one.id, one.name, one.icon) { put(one.id, one.name, it) } }
                } else {
                    item("head:in") { Eyebrow("In this feed") }
                    items(here, { "in:${it.first}" }) { (id, sub) -> Member(app, marks, id, sub, icons[id].orEmpty(), Modifier.animateItem(Motion.fade(), Motion.grow(), Motion.fade())) { put(id, sub, it) } }
                    item("note") { Label(if (here.isEmpty()) "No community confirmed yet. Search above, or add one from below." else "Reddit is asked about each one as you reach it. Others may be missing here.", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), 13, colors.quiet) }
                    item("whole") { Line("See the whole feed on Reddit", glyph = Icons.Link) { app.reveal(path, name) } }
                    if (more.isNotEmpty()) item("head:more") { Eyebrow("Suggested") }
                    items(more, { "more:${it.first}" }) { (id, sub) -> Member(app, marks, id, sub, icons[id].orEmpty(), Modifier.animateItem(Motion.fade(), Motion.grow(), Motion.fade())) { put(id, sub, it) } }
                }
            }
        }
    }

    /** One community. What Reddit did not say about it is asked when the row is shown, and again when it is tapped. */
    @Composable
    private fun Member(app: App, marks: Marks, id: String, sub: String, icon: String, modifier: Modifier = Modifier, change: (Boolean) -> Unit) {
        val now = marks.filed(path, id)
        val scope = rememberCoroutineScope()
        LaunchedEffect(id) { marks.check(path, id) }
        ListRow(if (now == Filed.UNKNOWN) ({ scope.launch { marks.check(path, id, again = true) } }) else null, modifier, lead = { Avatar(icon, 36.dp, name = sub, square = true) }, trail = {
            when (now) {
                Filed.IN -> Tap(Icons.Minus, "Remove r/$sub", tint = colors.danger) { change(false) }
                Filed.OUT -> Tap(Icons.Plus, "Add r/$sub", tint = colors.accent) { change(true) }
                Filed.UNKNOWN -> Tap(Icons.Link, "Open this feed on Reddit", tint = colors.quiet) { app.reveal(path, name) }
                else -> Label(if (now == Filed.PENDING) "Saving…" else "Checking…", Modifier.padding(end = 12.dp), 13, colors.quiet, lines = 1)
            }
        }) {
            Label("r/$sub", size = 15, weight = FontWeight.Medium, lines = 1)
            if (now == Filed.UNKNOWN) Label("Couldn’t check. Tap to try again.", size = 13, color = colors.quiet)
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

/** The reader's custom feeds, to put one community or person into. */
@Composable
fun FolderSheet(app: App, live: Live, id: String, name: String) {
    var answer by remember { mutableStateOf<Answer?>(null) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(id, round) { answer = null; answer = live.reader.read("folders", "id" to id).also { live.marks.heard(id, it.rows.filterIsInstance<Custom>()) } }
    SheetTitle("Add $name to")
    val now = answer
    when {
        now == null -> Label("Loading your custom feeds…", Modifier.padding(horizontal = 16.dp, vertical = 16.dp), 15, colors.quiet)
        !now.good && now.status != "empty" -> Banner("Your custom feeds didn’t load.", action = "Try again") { round++ }
        else -> for (one in now.rows.filterIsInstance<Custom>()) {
            val state = live.marks.filed(one.path, id) ?: Filed.UNKNOWN
            val on = state == Filed.IN
            val known = on || state == Filed.OUT
            Row(Modifier.fillMaxWidth().then(if (known) Modifier.toggleable(on, role = Role.Checkbox) { live.marks.folder(one.path, one.name, id, it) } else Modifier).ruled().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(one.name, Modifier.weight(1f), 15, weight = FontWeight.Medium, lines = 2)
                // Adding is safe where nothing is known, because Reddit's reply then says that it is in. Taking out is not.
                if (state == Filed.PENDING) Label("Saving…", size = 13, color = colors.quiet)
                else if (!known) {
                    TextButton("Add", size = 14) { live.marks.folder(one.path, one.name, id, true) }
                    Tap(Icons.Link, "Open ${one.name} on Reddit", tint = colors.quiet) { app.reveal(one.path, one.name) }
                }
                else Box(Modifier.size(22.dp).background(if (on) colors.accent else colors.field, colors.box).border(1.dp, if (on) colors.accent else colors.edge, colors.box), Alignment.Center) { if (on) Icon(Icons.Check, colors.card, size = 15.dp) }
            }
        }
    }
    if (!id.matches(COMMUNITY_ID)) Label("Reddit doesn’t show which feeds already hold a person. To take someone out, open the feed on Reddit.", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), 13, colors.quiet)
    SheetRow("New custom feed", Icons.Plus) { app.open(FolderScreen(id)) }
    Pill("Done", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), height = 46.dp, wide = true) { app.hide() }
}

class FeedCopy(val path: String, val name: String, val communities: List<Pair<String, String>>)

/** Makes a custom feed. It starts with the community or person [with], or offers the communities of the feed it is a [copy] of. */
class FolderScreen(private val with: String = "", private val copy: FeedCopy? = null) : Screen {
    override val key = "folder:$with"
    override val address = copy?.path ?: "/best/communities/1/"
    override val bare = true
    override val rises = true
    private var name by mutableStateOf(copy?.let { "Copy of ${it.name}".take(50) }.orEmpty())
    private var secret by mutableStateOf(true)
    private var busy by mutableStateOf(false)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        TopBar(app, "New custom feed", close = true) {
            Pill(if (busy) "Creating…" else "Create", Modifier.padding(end = 8.dp), enabled = name.isNotBlank() && !busy) { make(app, live) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Trouble(app, "", if (busy) "" else Actions.target("makeFolder", "new"), Modifier.padding(16.dp))
            Entry("Name", "${name.length}/50", Modifier.padding(16.dp)) { Field(name, { name = it.take(50) }, "", one = true, enabled = !busy) }
            Toggle("Private", "Only you can open it", secret, !busy) { secret = it }
            if (copy != null) Label("Next, choose which communities to add. Reddit shares only the ones in loaded posts, so quiet ones may be missing.", Modifier.padding(16.dp), 14, colors.quiet)
        }
    }

    override fun back(app: App) = busy

    private fun make(app: App, live: Live) {
        if (busy || live.account.covered || live.account.phase != Phase.READY) return
        val owner = live.account.self ?: return
        busy = true
        live.actions.go {
            try {
                val ended = live.marks.makeFolder(name.trim(), secret, with)
                if (live.account.self?.id != owner.id) return@go
                if (ended.outcome == Outcome.DONE) {
                    val path = copyDestination(ended.result, if (copy != null) address else "", owner.name)
                    if (app.visits.top === this@FolderScreen) {
                        if (with.isEmpty() && path != null) app.replace(EditFeedScreen(path, name.trim(), emptyList(), copy?.communities.orEmpty()))
                        else app.leave()
                    }
                    app.tell(if (path == null) "Check your custom feeds to find the new feed." else "${name.trim()} is ready")
                } else if (ended.outcome == Outcome.FAILED) app.tell(ended.message.ifEmpty { "Couldn’t create this feed" })
            } finally { busy = false }
        }
    }
}

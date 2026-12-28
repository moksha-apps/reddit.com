package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The part of time a list of the best posts covers. */
enum class Span(val label: String) { HOUR("Past hour"), DAY("Today"), WEEK("Past week"), MONTH("Past month"), YEAR("Past year"), ALL("All time") }

/** One community: what it is, and its posts. */
class CommunityScreen(val name: String) : Screen {
    override val key = "r/${name.lowercase()}"
    override val address = "/r/${encoded(name)}/"
    private enum class Section(val label: String) { POSTS("Posts"), HIGHLIGHTS("Highlights"), MEDIA("Media"), WIKI("Wiki") }
    private var section by mutableStateOf(Section.POSTS)
    private var flair by mutableStateOf("")
    private var about by mutableStateOf<About?>(null)
    private var checkedGuest = false
    private var checkingAccess by mutableStateOf(false)
    /** A 403 alone does not say whether a community is private. */
    private var gate by mutableStateOf<Pair<String, String>?>(null)
    private var sort by mutableStateOf(Sort.BEST)
    private var span by mutableStateOf(Span.DAY)
    private val lists = HashMap<String, Pair<Listing, LazyListState>>()

    private fun held(live: Live): Pair<Listing, LazyListState> {
        val at = Site.community(name, sort.name.lowercase(), if (sort == Sort.TOP) span.name else "")
        return lists.getOrPut(at) {
            val page = if (live.account.phase == Phase.GUEST) GuestPage(this, "Open r/$name on Reddit", "r/$name", "Retry posts") else null
            Listing(live, "posts", at, guestPage = page) to LazyListState()
        }
    }

    private suspend fun read(live: Live) {
        val answer = live.reader.read("community", "name" to name)
        (answer.rows.firstOrNull() as? About)?.let { live.marks.take(listOf(it)); about = it; gate = null }
        if (answer.status == "gate") gate = when (answer.head.optString("reason")) {
            "private" -> "r/$name is private" to "Only approved members can see it."
            "gold_only" -> "r/$name is for Premium members" to "Reddit Premium opens it."
            "banned" -> "r/$name was banned" to "Reddit closed it for breaking its rules."
            "quarantined" -> "r/$name is quarantined" to "Review Reddit’s warning and decide whether to continue."
            "gated" -> "Restricted community" to "Open Reddit to review the age or access requirements."
            else -> when (answer.code) {
                404 -> "There is no r/$name" to "It may have been removed or renamed."
                403 -> "Access to r/$name is restricted here" to "Check the community page on Reddit for details."
                else -> "r/$name doesn’t open" to "It may not exist, or Reddit keeps it closed."
            }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val guest = live.account.phase == Phase.GUEST
        LaunchedEffect(app.returns, app.away) {
            if (!app.away && about == null && !(guest && checkedGuest)) {
                if (guest) checkedGuest = true
                read(live)
            }
        }
        val (listing, state) = held(live)
        val page = listing.guestPage
        val flairs by remember(listing) { derivedStateOf { listing.rows.filterIsInstance<Post>().map { it.flair }.filter { it.isNotEmpty() }.distinct() } }
        Framed(app, {
            Crown(app, "r/${about?.name ?: name}") {
                if (page != null) Tap(Icons.Globe, page.label) { page.open(app, live) }
                Tap(Icons.Search, "Search in r/$name", tint = colors.quiet) { app.open(SearchScreen("", name, flairs = flairs)) }
                about?.let { found -> Tap(Icons.Dots, "More options", tint = colors.quiet) { app.show { Menu(app, live, found) } } }
            }
        }) {
            val closed = gate
            if (closed != null) Column(Modifier.padding(top = topInset(), bottom = BarHeight).verticalScroll(rememberScrollState())) {
                Blank(closed.first, closed.second, action = page?.label ?: "Open on Reddit") {
                    if (page != null) page.open(app, live) else app.reveal(address, "r/$name")
                }
                Pill("Check access again", Modifier.padding(horizontal = 32.dp), quiet = true, wrap = true, enabled = !checkingAccess) {
                    if (checkingAccess || page?.current(app, live) == false) return@Pill
                    checkingAccess = true
                    live.scope.launch {
                        try {
                            read(live)
                            if (gate == null && page?.current(app, live) != false) listing.refresh()
                        } finally { checkingAccess = false }
                    }
                }
            }
            else Rows(app, live, listing, state, topInset(), empty = Bare("No posts to show", if (guest) "Open r/$name on Reddit to check access." else "Try another sort or filter.", Art.BLOOM), inside = name, viewKey = key, include = { row ->
                row is Post && (flair.isEmpty() || row.flair == flair) && when (section) {
                    Section.POSTS -> true
                    Section.MEDIA -> row.media is Stills || row.media is Video
                    Section.HIGHLIGHTS -> row.pinned
                    Section.WIKI -> false
                }
            }, refresh = { live.scope.launch { read(live) } }, header = {
                item("about", "about") { Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { Top(app, live) } }
                item("sort", "sort") {
                    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                        Tabs(Section.entries.filter { it != Section.WIKI || about?.wiki == true }, section, { it.label }) {
                            if (it == Section.WIKI) app.open(WikiScreen(name)) else section = it
                        }
                        Order(app, live, flairs)
                    }
                }
            })
        }
    }

    @Composable
    private fun Top(app: App, live: Live) {
        val about = about
        val tie = live.marks.community(name)
        Column(Modifier.fillMaxWidth().background(colors.card)) {
            if (about != null && about.banner.isNotEmpty()) Picture(about.banner, with(LocalDensity.current) { 720.dp.roundToPx() }, Modifier.fillMaxWidth().height(96.dp))
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(about?.icon.orEmpty(), 52.dp, Modifier.padding(end = 12.dp), name, square = true)
                Column(Modifier.weight(1f)) {
                    Label(about?.name?.let { "r/$it" } ?: "r/$name", Modifier.semantics { heading() }, 20, colors.text, FontWeight.Bold, 1)
                    if (about != null) Label("${short(about.members)} members" + (if (about.nsfw) " · NSFW" else "") + if (about.type != "public") " · ${about.type}" else "", size = 13, color = colors.quiet, lines = 1)
                }
                if (about != null) {
                    if (tie.joined) Tap(if (tie.level == "OFF" || tie.level.isEmpty()) Icons.Bell else Icons.BellFill, "Notifications", tint = colors.quiet) { app.show { Levels(app, live, about) } }
                    Pill(if (tie.joined) "Joined" else "Join", quiet = tie.joined) {
                        if (tie.joined && about.type != "public") app.ask("Leave r/$name?", "You may need to be approved again to come back.", "Leave") { live.marks.join(name, about.id) } else live.marks.join(name, about.id)
                    }
                }
            }
            if (about != null && about.text.isNotEmpty()) Label(about.text.replace(Regex("\\s+"), " "), Modifier.clickable(role = Role.Button, onClickLabel = "About this community") { app.open(AboutScreen(name)) }.padding(horizontal = 16.dp, vertical = 10.dp), 14, colors.text, lines = 3, height = 20f)
            else Spacer(Modifier.height(12.dp))
            if (about?.banned == true) Label("You are banned from this community", Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp), 14, colors.danger)
            if (about?.quarantine == true) Label("Reddit has quarantined this community", Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp), 14, colors.danger)
        }
    }

    @Composable
    private fun Order(app: App, live: Live, flairs: List<String>) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Chip(sort.label, glyph = Icons.Sort, more = true) { app.show { SheetTitle("Sort by"); for (one in Sort.entries) SheetChoice(one.label, one == sort) { sort = one; app.hide() } } }
        if (sort == Sort.TOP) Chip(span.label, glyph = Icons.Clock, more = true) { app.show { SheetTitle("Top posts from"); for (one in Span.entries) SheetChoice(one.label, one == span) { span = one; app.hide() } } }
        ViewChip(app, live, key)
        if (flairs.isNotEmpty() || flair.isNotEmpty()) Chip(flair.ifEmpty { "Flair" }, more = true) {
            app.show {
                SheetTitle("Post flair")
                SheetChoice("All posts", flair.isEmpty()) { flair = ""; app.hide() }
                for (one in flairs) SheetChoice(one, one == flair) { flair = one; app.hide() }
            }
        }
        Chip("About", glyph = Icons.Info) { app.open(AboutScreen(name)) }
    }

    @Composable
    private fun Levels(app: App, live: Live, about: About) {
        SheetTitle("Notifications from r/$name")
        val now = live.marks.community(name).level
        for ((level, label) in listOf("FREQUENT" to "All new posts", "LOW" to "Popular posts", "OFF" to "Off")) SheetChoice(label, now == level) { app.hide(); live.marks.level(name, about.id, level) }
    }

    @Composable
    private fun Menu(app: App, live: Live, about: About) {
        val tie = live.marks.community(name)
        fun act(run: () -> Unit) { app.hide(); run() }
        SheetRow("Create a post", Icons.Plus) { act { app.member("post") { app.open(ComposeScreen(name)) } } }
        if (tie.joined) SheetRow(if (tie.favorite) "Remove from favorites" else "Add to favorites", if (tie.favorite) Icons.StarFill else Icons.Star) { act { live.marks.favorite(name, about.id) } }
        SheetRow("About this community", Icons.Info) { app.open(AboutScreen(name)) }
        if (about.wiki) SheetRow("Wiki", Icons.Text) { app.open(WikiScreen(name)) }
        SheetRow("Share", Icons.Share) { act { app.share(address) } }
        SheetRow("Copy link", Icons.Copy) { act { app.copy(Site.ORIGIN + address, "Link") } }
        SheetRow("Add to a custom feed", Icons.Folder) { app.member("use custom feeds") { app.show { FolderSheet(app, live, about.id) } } }
        SheetRow("Message the moderators", Icons.Mail) { act { app.member("send messages") { app.open(MessageScreen("r/$name")) } } }
        if (about.moderator) SheetRow("Moderate on Reddit", Icons.Lock) { app.reveal("/mod/$name/queue/", "Moderate r/$name") }
        SheetRow("Open on Reddit", Icons.Globe) { app.reveal(address, "r/$name") }
        SheetRow(if (tie.muted) "Unmute r/$name" else "Mute r/$name", Icons.EyeOff, colors.danger) {
            if (tie.muted) act { live.marks.mute(name, about.id) }
            else app.ask("Mute r/$name?", "Its posts will no longer show up in your feeds.", "Mute") { live.marks.mute(name, about.id) }
        }
    }

    override suspend fun top(app: App) { app.live?.let { held(it).second.toTop() } }
}

/** What a community is about, its rules and who looks after it. */
class AboutScreen(private val name: String) : Screen {
    override val key = "about:${name.lowercase()}"
    override val address = "/r/$name/about/"
    private var listing: Listing? = null
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = remember {
            listing ?: Listing(live, "about", "", "name" to name, arrange = { rows ->
                val rules = rows.filterIsInstance<Rule>()
                val people = rows.filterIsInstance<Person>()
                rows.filterIsInstance<Body>() + (if (rules.isEmpty()) emptyList() else listOf(Heading("heading:rules", "Rules")) + rules) + if (people.isEmpty()) emptyList() else listOf(Heading("heading:team", "Moderators")) + people
            }).also { this.listing = it }
        }
        Framed(app, { Crown(app, "About r/$name") { Tap(Icons.Globe, "Open on Reddit", tint = colors.quiet) { app.reveal("/r/$name/", "r/$name") } } }) {
            Rows(app, live, listing, state, topInset(), empty = Bare("Nothing to read here", "This community has not described itself."))
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

/** A page of a community's wiki. */
class WikiScreen(private val name: String, private val page: String = "index") : Screen {
    override val address = "/r/$name/wiki/$page/"
    override val key = "wiki:${address.lowercase()}"
    private var listing: Listing? = null
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = remember { listing ?: Listing(live, "wiki", address).also { this.listing = it } }
        Framed(app, { Crown(app, "r/$name wiki") { Tap(Icons.Globe, "Open on Reddit", tint = colors.quiet) { app.reveal(address, "r/$name wiki") } } }) {
            Rows(app, live, listing, state, topInset(), empty = Bare("Nothing to read here", "This community has no such page."))
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

/** A person's own collection of communities, as one list. */
class CustomScreen(private val path: String, private val name: String) : Screen {
    override val key = "custom:$path"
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
        Framed(app, {
            Crown(app, name) { Tap(Icons.Dots, "More", tint = colors.quiet) { app.show { Menu(app, live) } } }
        }) {
            Rows(app, live, listing, state, topInset(), viewKey = key, empty = Bare("No posts here", "Open a community, then choose Add to a custom feed in its menu.", Art.WEAVE), header = {
                item("sort", "sort") {
                    Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                        ViewChip(app, live, key)
                        Chip(sort.label, glyph = Icons.Sort, more = true) { app.show { SheetTitle("Sort by"); for (one in Sort.entries) if (one != Sort.BEST) SheetChoice(one.label, one == sort) { sort = one; app.hide() } } }
                        if (sort == Sort.TOP) Chip(span.label, glyph = Icons.Clock, more = true) { app.show { SheetTitle("Posts from"); for (one in Span.entries) SheetChoice(one.label, one == span) { span = one; app.hide() } } }
                    }
                }
            })
        }
    }

    @Composable
    private fun Menu(app: App, live: Live) {
        SheetRow("Copy link", Icons.Copy) { app.hide(); app.copy(Site.ORIGIN + path, "Link") }
        SheetRow("Share feed", Icons.Share) { app.hide(); app.share(path) }
        SheetRow("Copy custom feed", Icons.Folder) {
            app.member("copy a feed") {
                val communities = lists.values.asSequence().flatMap { it.first.rows.asSequence() }
                    .filterIsInstance<Post>().filter { !it.personal && !it.promoted && it.subId.matches(COMMUNITY_ID) &&
                        communityName(it.sub) == it.sub && it.subName.equals("r/${it.sub}", true) }
                    .distinctBy { it.subId }.map { it.subId to it.sub }.sortedBy { it.second.lowercase() }.toList()
                app.show {
                    SheetTitle("Copy custom feed")
                    Label("For a full copy, check the feed menu on Reddit for a duplicate option.",
                        Modifier.padding(horizontal = 24.dp, vertical = 8.dp), 15, colors.quiet)
                    SheetRow("Open feed on Reddit", Icons.Globe) { app.reveal(path, name) }
                    if (communities.isNotEmpty()) {
                        Label("Or start a private feed and add communities one by one. Only communities in loaded posts appear here. People and feed settings stay in the original.",
                            Modifier.padding(horizontal = 24.dp, vertical = 8.dp), 15, colors.quiet)
                        SheetRow("Choose from loaded communities", Icons.Plus) {
                            app.open(FolderScreen(copy = FeedCopy(path, name, communities)))
                        }
                    }
                }
            }
        }
        SheetRow("Edit on Reddit", Icons.Globe) { app.reveal(path, name) }
        if (path.split('/').getOrNull(2).equals(live.account.self?.name, true)) SheetRow("Delete custom feed", Icons.Trash, colors.danger) {
            app.ask("Delete $name?", "You stay a member of its communities.", "Delete") { live.marks.deleteFolder(path) }
        }
    }

    override suspend fun top(app: App) { app.live?.let { held(it).second.toTop() } }
}

/** The reader's custom feeds, to put one community or person into. */
@Composable
fun FolderSheet(app: App, live: Live, id: String) {
    var answer by remember { mutableStateOf<Answer?>(null) }
    LaunchedEffect(id) { answer = live.reader.read("folders", "id" to id) }
    SheetTitle("Add to a custom feed")
    val now = answer
    when {
        now == null -> Label("Loading your custom feeds…", Modifier.padding(horizontal = 24.dp, vertical = 16.dp), 15, colors.quiet)
        !now.good && now.status != "empty" -> Label("Couldn’t load your custom feeds. Close this and try again.", Modifier.padding(horizontal = 24.dp, vertical = 16.dp), 15, colors.quiet)
        else -> for (one in now.rows.filterIsInstance<Custom>()) {
            val on = live.marks.filed(one, id)
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Checkbox) { live.marks.folder(one, id, it) }.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Folder, colors.text, Modifier.padding(end = 16.dp))
                Label(one.name, Modifier.weight(1f), 16, weight = FontWeight.Medium, lines = 1)
                if (on) Icon(Icons.Check, colors.accent, size = 20.dp)
            }
        }
    }
    SheetRow("New custom feed", Icons.Plus) { app.open(FolderScreen(id)) }
}

/** Makes a custom feed. It starts with the community or person [with] when there is one. */
class FolderScreen(private val with: String = "", private val copy: FeedCopy? = null) : Screen {
    override val key = "folder:$with"
    override val address = copy?.path ?: "/best/communities/1/"
    private var name by mutableStateOf(copy?.let { "Copy of ${it.name}".take(50) }.orEmpty())
    private var secret by mutableStateOf(true)
    private var busy by mutableStateOf(false)
    private var unsure by mutableStateOf(false)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(app, "New custom feed", close = true) {
            Pill(if (busy) "Creating…" else "Create", enabled = name.isNotBlank() && !busy) { make(app, live) }
        }
        if (unsure) Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
            Label("Reddit did not confirm this feed. Look at your custom feeds before you make it again.", size = 14, color = colors.danger)
            Pill("I looked. Make it again", Modifier.padding(top = 4.dp), quiet = true, enabled = name.isNotBlank() && !busy) { make(app, live, true) }
        }
        Column(Modifier.padding(16.dp)) { Field(name, { name = it.take(50) }, "Name", one = true, enabled = !busy) }
        if (copy == null) Toggle("Private", "Only you can see this feed", secret, !busy) { secret = it }
        else Label("Create an empty private feed, then choose which communities to add.", Modifier.padding(horizontal = 16.dp), 15, colors.quiet)
    }

    override fun back(app: App) = busy

    private fun make(app: App, live: Live, sure: Boolean = false) {
        if (busy || live.account.covered || live.account.phase != Phase.READY) return
        val owner = live.account.self ?: return
        busy = true
        live.actions.go {
            try {
                val ended = live.marks.makeFolder(name.trim(), secret, with, sure)
                if (live.account.self?.id != owner.id) return@go
                unsure = ended.outcome == Outcome.UNSURE
                if (ended.outcome == Outcome.DONE) {
                    val path = copyDestination(ended.result, address, owner.name)
                    if (app.visits.top === this@FolderScreen) {
                        if (copy != null && path != null) app.replace(CopyCommunities(copy, Custom(path, name.trim(), path, "", 0, false)))
                        else app.leave()
                    }
                    app.tell(if (copy != null && path == null) "Check your custom feeds to find the new feed." else "${name.trim()} is ready")
                } else if (!unsure) app.tell(ended.message.ifEmpty { "Couldn’t create this feed" })
            } finally { busy = false }
        }
    }
}

private val COMMUNITY_ID = Regex("t5_[a-z0-9]+")
data class FeedCopy(val path: String, val name: String, val communities: List<Pair<String, String>>)

/** A feed page is not a complete membership list. Each change to the new feed needs its own tap. */
private class CopyCommunities(val source: FeedCopy, val destination: Custom) : Screen {
    override val key = "copy:${destination.path}"
    override val address = destination.path

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize()) {
        TopBar(app, "Add communities") {
            Pill("Done", Modifier.padding(end = 8.dp)) { app.replace(CustomScreen(destination.path, destination.name)) }
        }
        LazyColumn(Modifier.weight(1f).navigationBarsPadding(), contentPadding = PaddingValues(bottom = BarHeight)) {
            item {
                Label(destination.name, Modifier.padding(16.dp), 19, weight = FontWeight.Bold)
                Label("Each switch updates the new feed on Reddit. These communities appeared in posts loaded from ${source.name}.",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), 15, colors.quiet)
            }
            items(source.communities, key = { it.first }) { (id, name) ->
                Toggle("r/$name", "", live.marks.filed(destination, id)) { on ->
                    live.marks.folder(destination, id, on)
                }
            }
        }
    }
}

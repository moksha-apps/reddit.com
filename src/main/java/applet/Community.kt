package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** The part of time a list of the best posts covers. */
enum class Span(val label: String, val past: String = label) { HOUR("Past hour"), DAY("Today"), WEEK("This week", "Past week"), MONTH("This month", "Past month"), YEAR("This year", "Past year"), ALL("All time") }

private val BannerHeight = 112.dp

/** One community: what it is, and its posts. */
class CommunityScreen(val name: String, initialSort: Sort = Sort.BEST, initialSpan: Span = Span.DAY) : Screen {
    private val viewKey = "r/${name.lowercase()}"
    override val key = "$viewKey:$initialSort:$initialSpan"
    override val address = "/r/${encoded(name)}/"
    private enum class Section(val label: String) { POSTS("Posts"), HIGHLIGHTS("Highlights"), WIKI("Wiki"), MEDIA("Media") }
    private var section by mutableStateOf(Section.POSTS)
    private var flair by mutableStateOf("")
    private var about by mutableStateOf<About?>(null)
    private var checkedGuest = false
    private var checking by mutableStateOf(false)
    /** The word Reddit gives for a community that does not open. */
    private var gate by mutableStateOf("")
    /** The list that is open. */
    private var listed by mutableStateOf<Listing?>(null)
    private val none get() = listed?.let { about != null && it.loaded && it.rows.isEmpty() || it.closed != null } == true
    /** The community does not open, so its page stands alone, without the bar. */
    override val bare get() = gate.isNotEmpty() || about?.nsfw == true && section != Section.WIKI && none
    private var sort by mutableStateOf(initialSort)
    private var span by mutableStateOf(initialSpan)
    private val lists = HashMap<String, Listing>()
    private val states = HashMap<Section, LazyListState>()

    private fun state(of: Section) = states.getOrPut(of) { LazyListState() }

    private fun listing(live: Live): Listing = if (section == Section.WIKI) lists.getOrPut("wiki") { Listing(live, "wikiPages", "", "name" to name) } else {
        val at = Site.community(name, sort.name.lowercase(), if (sort == Sort.TOP) span.name else "")
        lists.getOrPut(at) {
            val page = if (live.account.phase == Phase.GUEST) GuestPage(this, "Open r/$name on Reddit", "r/$name", "Retry posts") else null
            Listing(live, "posts", at, guestPage = page)
        }
    }

    private var headerRequest = 0L
    private suspend fun read(live: Live) {
        val request = ++headerRequest
        val proof = live.account.stand ?: return
        fun current() = headerRequest == request && live.account.stand == proof
        val answer = live.reader.read("community", "name" to name, wanted = ::current)
        if (!current()) return
        (answer.rows.firstOrNull() as? About)?.let { live.marks.take(listOf(it)); about = it; gate = "" }
        if (answer.status == "gate") gate = answer.head.optString("reason").ifEmpty {
            // For somebody who is signed in, Reddit gives a reason with every community that exists.
            if (answer.code == 404 || answer.code == 403 && live.account.phase == Phase.READY) "missing" else "refused"
        }
    }

    private fun check(app: App, live: Live) {
        val page = listing(live).guestPage
        if (checking || page?.current(app, live) == false) return
        checking = true
        live.scope.launch {
            try {
                read(live)
                if (gate.isEmpty() && page?.current(app, live) != false) listing(live).refresh()
            } finally { checking = false }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val guest = live.account.phase == Phase.GUEST
        val front = LocalFront.current.value
        LaunchedEffect(app.returns, app.away, front, live.account.stand) {
            if (front && !app.away && live.account.stand != null && about == null && !(guest && checkedGuest)) {
                if (guest) checkedGuest = true
                read(live)
            }
        }
        val listing = listing(live)
        val state = state(section)
        val posts = section != Section.WIKI
        val flairs by remember(listing) { derivedStateOf { listing.rows.filterIsInstance<Post>().map { it.flair }.filter { it.isNotEmpty() }.distinct() } }
        SideEffect { listed = listing }
        if (bare) Column(Modifier.fillMaxSize()) {
            TopBar(app, when (gate) { "quarantined" -> "Quarantined"; "banned" -> "Not available"; "", "gated" -> "Adult community"; else -> "r/$name" })
            Blank(gateway(app, live), Modifier.weight(1f))
        } else Box(Modifier.fillMaxSize()) {
            Rows(app, live, listing, state, topInset(0.dp), empty = nothing(app, live, guest), inside = name, viewKey = viewKey.takeIf { posts }, bones = posts, hideable = section == Section.POSTS,
                none = when (section) {
                    Section.HIGHLIGHTS -> Bare("Nothing is pinned", "Posts the moderators pin show here.", Art.STILL)
                    Section.MEDIA -> Bare("No pictures yet", "None of the posts loaded so far has a picture or video.", Art.STILL)
                    else -> Bare("No matching posts", "No loaded post with this flair can be shown. Search all posts for it, or check your hidden words in Settings.", Art.STRATA)
                },
                include = if (!posts) null else ({ row -> row is Post && when (section) {
                    Section.MEDIA -> (row.media ?: row.cross?.media).let { it is Stills || it is Video }
                    Section.HIGHLIGHTS -> row.pinned
                    else -> flair.isEmpty() || row.flair == flair
                } }),
                refresh = { live.scope.launch { read(live) } },
                header = {
                    item("about", "about") { Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { Top(app, live) } }
                    item("tabs", "tabs") {
                        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().background(colors.card)) {
                            Tabs(Section.entries.filter { it != Section.WIKI || about?.wiki != false }, section, { it.label }) { to ->
                                state(to).follow(state(section), 1)
                                section = to
                            }
                            when (section) {
                                Section.POSTS -> Tools(app, live, flairs)
                                Section.WIKI -> if (listing.rows.isNotEmpty()) Eyebrow("Pages")
                                Section.MEDIA -> Spacer(Modifier.height(3.dp))
                                else -> Unit
                            }
                        }
                    }
                },
                group = if (section == Section.MEDIA) ::pictures else null) { row ->
                when (row) {
                    is Tiles -> { TileRow(app, live, row, 122.dp); true }
                    is Leaf -> { Way(row.name, glyph = Icons.Text) { app.open(WikiScreen(name, row.page)) }; true }
                    else -> false
                }
            }
            Bar(app, live, state, flairs)
        }
    }

    private fun nothing(app: App, live: Live, guest: Boolean) = when {
        section == Section.WIKI -> Bare("No wiki here", "This community has not written one.", Art.STILL)
        guest -> Bare("No posts to show", "Open r/$name on Reddit to check access.", Art.BLOOM)
        about?.closed == true || about?.banned == true -> Bare("No posts yet", "Only some members can post here.", Art.STILL)
        else -> Bare("No posts yet", "", null, "Write the first one") { app.member("post") { app.open(ComposeScreen(name)) } }
    }

    /** Why the community does not open, with the step that can help and always a way back. */
    private fun gateway(app: App, live: Live): Bare {
        val back: () -> Unit = { app.back() }
        val page: () -> Unit = { listing(live).guestPage?.open(app, live) ?: app.reveal(address, "r/$name") }
        return when (gate) {
            "private" -> Bare("This community is private", "Only approved members can read it. You can ask the moderators to let you in.", Art.BLOOM, "Ask to join", other = "Go back", also = back) {
                    app.member("ask to join") { app.open(MessageScreen.request("r/$name")) }
                }
            "gold_only" -> Bare("This community is for Premium members", "Reddit Premium opens it.", Art.PEAK, "Open original page", other = "Go back", also = back, run = page)
            "banned" -> Bare("Reddit closed this community", "It broke Reddit’s rules, so nothing in it can be read.", Art.STRATA, "Go home") { app.choose(Tab.HOME) }
            "quarantined" -> Bare("Reddit has set this one apart", "Many people find it offensive or misleading. It never shows in feeds or search. Reddit asks you to confirm on its own page.", Art.PEAK, "Go back", other = "Open anyway", also = page, run = back)
            "missing" -> Bare("There’s no r/$name", "Check the spelling, or start it yourself on reddit.com.", Art.DUNES, "Search", other = "Go back", also = back) { app.open(SearchScreen(name)) }
            "", "gated" -> Bare("This community is for adults", "You need to be 18 or over to look inside. Reddit may ask you to confirm your age on its own page.", Art.STRATA, "I’m 18 or over", other = "Go back", also = back, run = page)
            else -> Bare("Reddit didn’t open r/$name", "It may not exist, or Reddit may keep it closed to you.", Art.ORBIT, "Open original page", other = if (checking) "Checking…" else "Check again", also = { check(app, live) }, run = page)
        }
    }

    /** Buttons that stand on the banner, and become a bar of their own once it has gone. */
    @Composable
    private fun Bar(app: App, live: Live, state: LazyListState, flairs: List<String>) {
        val gone = with(LocalDensity.current) { (BannerHeight - BarHeight).toPx() }
        val solid = remember(state, gone) { derivedStateOf { if (state.firstVisibleItemIndex > 0) 1f else (state.firstVisibleItemScrollOffset / gone).coerceIn(0f, 1f) } }
        val (ground, line) = colors.bar to colors.line
        Column(Modifier.fillMaxWidth().graphicsLayer { translationY = -app.bars.level * size.height }.leaves { app.bars.away }) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(Modifier.fillMaxWidth().height(BarHeight).drawBehind {
                drawRect(ground, alpha = solid.value)
                drawRect(line, androidx.compose.ui.geometry.Offset(0f, size.height - 1f), size.copy(height = 1f), alpha = line.alpha * solid.value)
            }.padding(horizontal = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Lens(Icons.Back, "Back", solid::value) { app.back() }
                Label("r/${about?.name ?: name}", Modifier.weight(1f).graphicsLayer { alpha = solid.value }.clearAndSetSemantics { }, 18, colors.text, FontWeight.Bold, 1)
                Lens(Icons.Search, "Search in r/$name", solid::value) { app.open(SearchScreen("", name, flairs = flairs)) }
                Lens(Icons.Share, "Share", solid::value) { app.share(address) }
                Lens(Icons.Dots, "Community options", solid::value) {
                    app.show {
                        val known = about
                        if (known != null) Menu(app, live, known)
                        else {
                            SheetTitle("r/$name")
                            SheetRow("Copy link", Icons.Link) { app.hide(); app.copy(Site.ORIGIN + address, "Link") }
                            SheetRow("Search in r/$name", Icons.Search) { app.open(SearchScreen("", name)) }
                            SheetRow("Refresh community", Icons.Reload) { app.hide(); check(app, live) }
                            SheetRow("Open original page", Icons.Globe) { app.reveal(address, "r/$name") }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(colors.bar))
    }

    @Composable
    private fun Top(app: App, live: Live) {
        val about = about
        val tie = live.marks.community(name, about?.id.orEmpty())
        // Large text leaves no room for the buttons beside the name.
        val large = largeText
        val buttons: @Composable () -> Unit = {
            if (about != null) {
                if (tie.joined == true) Tap(if (tie.level == "OFF" || tie.level.isEmpty()) Icons.Bell else Icons.BellFill, "Notifications", tint = colors.accent) { app.show { Levels(app, live, name) } }
                JoinButton(live, tie, main = true)
            }
        }
        Column(Modifier.fillMaxWidth().background(colors.card).ruled()) {
            if (about != null && about.banner.isNotEmpty()) Picture(about.banner, with(LocalDensity.current) { 720.dp.roundToPx() }, Modifier.fillMaxWidth().height(BannerHeight))
            else Box(Modifier.fillMaxWidth().height(BannerHeight).background(colors.field)) { if (about != null) Artwork(Art.DUNES, Modifier.fillMaxSize(), wide = true) }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(about?.icon.orEmpty(), 48.dp, Modifier.padding(end = 12.dp), name, square = true)
                Column(Modifier.weight(1f)) {
                    val title = joined("r/${about?.name ?: name}")
                    val measure = rememberTextMeasurer()
                    val style = style(19, colors.text, FontWeight.Bold, height = 24f)
                    // A name that nearly fits gets a little smaller, because a line would end right after its "r/".
                    BoxWithConstraints(Modifier.semantics(mergeDescendants = true) { heading() }) {
                        val size = (19 downTo 14).firstOrNull { measure.measure(title, style.copy(fontSize = it.sp), maxLines = 1, softWrap = false).size.width <= constraints.maxWidth } ?: 19
                        Label(title, Modifier, size, colors.text, FontWeight.Bold, if (large) 3 else 2, height = 24f)
                    }
                    if (about != null) Label(listOfNotNull(counted(about.members, "member"), "${short(about.here)} here now".takeIf { about.here > 0 }, "NSFW".takeIf { about.nsfw }, about.type.takeIf { it != "public" }).joinToString(" · "), size = 13, color = colors.quiet, lines = 2)
                }
                if (!large) buttons()
            }
            if (large) Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { buttons() }
            if (about == null) { Spacer(Modifier.height(64.dp)); return@Column }
            if (about.text.isNotEmpty()) Label(about.text.replace(Regex("\\s+"), " "), Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), 14, colors.text, lines = 2, height = 21f)
            Row(Modifier.padding(start = 4.dp, bottom = 2.dp).heightIn(min = 44.dp).clip(colors.button).clickable(role = Role.Button) { app.open(AboutScreen(name, about)) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("About, rules and mods", size = 14, color = colors.accent, weight = FontWeight.Bold)
                Icon(Icons.Right, colors.accent, Modifier.padding(start = 4.dp), 16.dp)
            }
            if (about.banned) Banner("You can’t post here.", glyph = Icons.Block, action = "Why?") { app.barred(name) }
            if (about.quarantine) Banner("Reddit has set this community apart. Many people find it offensive or misleading.", glyph = Icons.Warn)
        }
    }

    @Composable
    private fun Tools(app: App, live: Live, flairs: List<String>) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).ruled().padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        SortChip(app, sort, span) { to, time -> sort = to; span = time }
        if (flair.isNotEmpty()) {
            Chip(flair, on = true, close = true) { flair = "" }
            // The filter knows only the posts that were loaded.
            Chip("Search all posts", glyph = Icons.Search) { app.open(SearchScreen(flaired(flair), name, flairs = flairs)) }
        }
        else {
            ViewChip(app, live, viewKey)
            if (flairs.isNotEmpty()) Chip("Flair", more = true) {
                app.show {
                    SheetTitle("Show only")
                    SheetChoice("All posts", flair.isEmpty()) { app.hide() }
                    for (one in flairs) SheetChoice(one, false) { flair = one; app.hide() }
                }
            }
        }
    }

    @Composable
    private fun Menu(app: App, live: Live, about: About) {
        val tie = live.marks.community(name, about.id)
        fun act(run: () -> Unit) { app.hide(); run() }
        SheetTitle("r/${about.name}")
        if (tie.joined == true) SheetRow(if (tie.favorite == true) "Remove from favorites" else "Add to favorites", if (tie.favorite == true) Icons.StarFill else Icons.Star, detail = THERE) { live.marks.place(name, "choose favorites", "Favorites") }
        SheetRow("Add to a custom feed", Icons.Folder) { app.member("use custom feeds") { app.show { FolderSheet(app, live, about.id, "r/${about.name}") } } }
        if (tie.joined == true) SheetRow("Notifications", Icons.Bell, value = when (tie.level) { "FREQUENT" -> "Frequent"; "LOW" -> "Low"; "OFF" -> "Off"; else -> "" }) { app.show { Levels(app, live, name) } }
        SheetRow("Message the mods", Icons.Mail) { act { app.member("send messages") { app.open(MessageScreen("r/$name")) } } }
        SheetRow("About", Icons.Info) { app.open(AboutScreen(name, about)) }
        SheetRow("Copy link", Icons.Link) { act { app.copy(Site.ORIGIN + address, "Link") } }
        SheetRow("Open original page", Icons.Globe) { app.reveal(address, "r/$name") }
        if (about.moderator) SheetRow("Moderate", Icons.Mod, detail = "Opens on Reddit") { app.reveal("/mod/$name/queue/", "Moderate r/$name") }
        SheetRow(if (tie.muted == true) "Unmute community" else "Mute community", Icons.SoundOff, detail = THERE) { live.marks.place(name, "mute communities", "Mute r/$name") }
        if (tie.joined == true) SheetRow("Leave", Icons.Leave, colors.danger) { live.marks.memberships.change(tie, false) }
    }

    override suspend fun top(app: App) = state(section).toTop()
}

private fun pictures(rows: List<applet.Row>) = tiles(rows, 3)

/** A button that keeps a dark ground of its own while a picture is behind it. */
@Composable
private fun Lens(glyph: Glyph, label: String, solid: () -> Float, action: () -> Unit) {
    val shape = RoundedCornerShape(3.dp)
    Box(Modifier.size(48.dp).padding(2.dp).clip(shape).drawBehind { drawRect(Color(0xFF22100C), alpha = .62f * (1f - solid())) }.clickable(role = Role.Button, onClickLabel = label, onClick = action), Alignment.Center) {
        Icon(glyph, colors.text, Modifier.graphicsLayer { alpha = solid() }, 22.dp)
        Icon(glyph, Color(0xFFF7F1E6), Modifier.graphicsLayer { alpha = 1f - solid() }, 22.dp, label)
    }
}

/** Says why there is nowhere to write in a community whose moderators have banned the reader. */
fun App.barred(name: String) = ask("You can’t post in this community", "Its moderators have banned your account. You can still read it.", "Message mods", "OK") {
    member("send messages") { open(MessageScreen("r/$name")) }
}

private val LEVELS = listOf(Triple("FREQUENT", "Frequent", "All new posts"), Triple("LOW", "Low", "Popular posts"), Triple("OFF", "Off", ""))

fun levelName(level: String) = LEVELS.find { it.first == level }?.second.orEmpty()

/** How much the community called [name] may tell. Only Reddit can change it. */
@Composable
fun Levels(app: App, live: Live, name: String) {
    SheetTitle("Tell me about")
    val now = live.marks.community(name).level
    for ((level, label, detail) in LEVELS) SheetChoice(label, now == level, detail = detail) { live.marks.place(name, "change notifications", "Notifications of r/$name") }
    Label(THERE, Modifier.padding(16.dp), 13, colors.quiet)
}

package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

/** The lists of a profile. The ones after comments exist only for the person themselves, and About only for others. */
enum class Part(val label: String, val path: String) {
    ALL("Overview", ""), POSTS("Posts", "submitted"), COMMENTS("Comments", "comments"), SAVED("Saved", "saved"), HISTORY("History", "history"), HIDDEN("Hidden", "hidden"), UPVOTED("Upvoted", "upvoted"), DOWNVOTED("Downvoted", "downvoted"),
    ABOUT("About", "about")
}

private val THEIRS = listOf(Part.ALL, Part.POSTS, Part.COMMENTS, Part.ABOUT)
private val MINE = Part.entries - Part.ABOUT
private enum class Kept(val label: String) { ALL("All on Reddit"), POSTS("Posts"), COMMENTS("Comments"), PHONE("This phone") }

/** A person on Reddit, and what they posted and wrote. As the [home] of the You tab it has no way back. */
class ProfileScreen(val name: String, part: Part = Part.ALL, private val home: Boolean = false, private val from: Rect = Rect.Zero) : Screen {
    override val key = "u/${name.lowercase()}:$part"
    override val address = "/user/$name/"
    private var part by mutableStateOf(part)
    private var person by mutableStateOf<Profile?>(null)
    /** Null when Reddit's list of them did not load. */
    private var trophies by mutableStateOf<List<Trophy>?>(emptyList())
    private var moderates by mutableStateOf<List<Community>>(emptyList())
    private var gate by mutableStateOf<String?>(null)
    override val bare get() = gate != null && !home
    private var failed by mutableStateOf(false)
    private var sort by mutableStateOf(Sort.NEW)
    private var span by mutableStateOf(Span.entries.last())
    private var past by mutableStateOf(Past.RECENT)
    private var kept by mutableStateOf(Kept.ALL)
    private var savedRevision = -1L
    /** History comes from this phone until the reader asks for Reddit's. */
    private var onReddit by mutableStateOf(false)
    private val lists = HashMap<String, Listing>()
    private val states = HashMap<Part, LazyListState>()

    private val phoneState = LazyListState()
    private fun state(of: Part) = if (of == Part.SAVED && kept == Kept.PHONE) phoneState
        else states.getOrPut(of) { LazyListState() }
    private fun list(live: Live, of: Part): Listing {
        val order = if (of != Part.POSTS) "" else "?sort=${sort.name.lowercase()}" + if (sort == Sort.TOP) "&t=${span.name.lowercase()}" else ""
        return lists.getOrPut("$of$order") { Listing(live, "posts", Site.user(name, of.path) + order) }
    }

    private var headerRequest = 0L
    private suspend fun read(live: Live) {
        val proof = live.account.stand ?: return
        val request = ++headerRequest
        fun current() = request == headerRequest && live.account.stand == proof
        val answer = live.reader.read("person", "name" to name, wanted = ::current)
        if (!current()) return
        if (answer.status == "gate") {
            failed = false
            person = null
            trophies = null
            moderates = emptyList()
            gate = answer.head.optString("reason").ifEmpty { if (answer.code == 404) "missing" else "closed" }
            return
        }
        val found = answer.rows.firstOrNull() as? Profile
        failed = !answer.good || found == null || !found.name.equals(name, true)
        if (failed || found == null) return
        gate = null
        live.marks.take(listOf(found))
        person = found
        trophies = answer.rows.filterIsInstance<Trophy>().takeIf { answer.head.optBoolean("trophies", true) }
    }

    /** Reads the person again for what they earned. */
    private suspend fun earned(live: Live): List<Trophy>? { read(live); return trophies.takeIf { person != null && !failed && gate == null } }

    @Composable
    private fun Reads(app: App, live: Live) {
        val front = LocalFront.current.value
        LaunchedEffect(app.returns, app.away, front, live.account.stand) {
            if (front && person == null && !app.away) read(live)
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        Reads(app, live)
        val own = name.equals(live.account.self?.name, true)
        val parts = if (own) MINE else THEIRS
        val shown = part.takeIf { it in parts } ?: Part.ALL
        val phone = own && shown == Part.SAVED && kept == Kept.PHONE
        if (own && shown == Part.SAVED && !phone) {
            val listing = list(live, shown)
            val front = LocalFront.current.value
            val revision = live.marks.savedRevision
            LaunchedEffect(listing, front, revision, listing.loading) {
                if (front && !listing.loading && savedRevision != revision) {
                    val refresh = savedRevision >= 0L
                    savedRevision = revision
                    if (refresh && listing.loaded) listing.refresh()
                }
            }
        }
        val blocked = !own && live.marks.person(name).blocked == true
        val state = state(shown)
        val top: LazyListScope.() -> Unit = {
            item("person", "person") {
                val opening by remember { derivedStateOf { !from.isEmpty && app.visits.cover.value < 1f } }
                // While it grows out of the page below, the picture passes over the tabs and the first posts.
                Wide(Modifier.zIndex(if (opening) 1f else 0f)) { Top(app, live, own) }
            }
            if (!blocked) item("parts", "parts") {
                Wide {
                    Column(Modifier.background(colors.card)) {
                        Tabs(parts, shown, { it.label }) { to -> state(to).follow(state(shown), 1); part = to }
                        Tools(app, live, shown)
                    }
                }
            }
        }
        Framed(app, {
            Crown(app, "u/${person?.name ?: name}", lead = if (home) ({ Tap(Icons.Menu, "Your communities") { app.drawer = true } }) else null) {
                if (gate == null) Tap(Icons.Share, "Share profile") { app.share(address) }
                if (own) Tap(Icons.Settings, "Settings") { app.open(SettingsScreen()) }
                else person?.let { found -> Tap(Icons.Dots, "More options") { app.show { Menu(app, live, found) } } }
            }
        }) {
            val why = gate
            when {
                why != null -> Blank(gone(app, why), Modifier.fillMaxSize().padding(top = topInset()))
                blocked -> Plain(state) {
                    top()
                    item("blocked") { Blank("You blocked u/$name", "Unblock to see their posts.", art = null) }
                }
                shown == Part.ABOUT -> {
                    LaunchedEffect(Unit) {
                        list(live, Part.ALL).start()
                        if (moderates.isEmpty()) moderates = live.reader.read("moderates", "name" to name).rows.filterIsInstance<Community>()
                    }
                    Plain(state) {
                        top()
                        item("facts") { Wide { PersonFacts(app, live, name, person, trophies, moderates, active(live), ::earned) } }
                    }
                }
                phone -> {
                    val proof = live.account.stand?.takeIf { live.account.owner != null }
                    val entries = live.data.savedOnPhone()
                    Plain(state) { top(); if (proof != null) phonePosts(app, live, proof, entries) }
                }
                shown == Part.HISTORY && !onReddit -> Plain(state) { top(); phoneHistory(app, live, past) }
                else -> Rows(app, live, list(live, shown), state, topInset(), refresh = { live.scope.launch { read(live) } }, empty = empty(app, shown, own), header = top,
                    viewKey = "profile".takeIf { shown == Part.POSTS || shown == Part.ALL },
                    view = when (shown) { Part.SAVED, Part.UPVOTED, Part.DOWNVOTED -> Density.CLASSIC; Part.HISTORY -> Density.COMPACT; else -> null },
                    include = if (shown != Part.SAVED) null else ({ row ->
                        !live.marks.of(row.id).removedFromSaved && (kept == Kept.ALL || (row is Said) == (kept == Kept.COMMENTS))
                    }),
                    none = if (kept == Kept.ALL && shown == Part.SAVED) empty(app, shown, own)
                    else Bare(if (kept == Kept.COMMENTS) "No saved comments" else "No saved posts", "None of what loaded so far is one.")) { row ->
                    when {
                        row is Said -> { SaidCard(app, live, row); true }
                        shown == Part.HIDDEN && row is Post -> { HiddenRow(app, live, row); true }
                        else -> false
                    }
                }
            }
        }
    }

    @Composable
    private fun Plain(state: LazyListState, content: LazyListScope.() -> Unit) = LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(top = topInset(), bottom = BarHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        horizontalAlignment = Alignment.CenterHorizontally, content = content)

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Tools(app: App, live: Live, shown: Part) {
        val content: @Composable RowScope.() -> Unit = when (shown) {
            Part.POSTS -> ({
                SortChip(app, sort, span, listOf(Sort.HOT, Sort.NEW, Sort.TOP)) { to, time -> sort = to; span = time }
                ViewChip(app, live, "profile")
            })
            Part.SAVED -> ({
                for (one in Kept.entries) Chip(one.label, on = kept == one) {
                    val before = state(shown)
                    kept = one
                    state(shown).follow(before, 1)
                }
            })
            Part.HISTORY -> ({
                Chip(if (onReddit) "On Reddit" else "This phone", glyph = Icons.Clock, more = true) {
                    app.show {
                        SheetTitle("Show history from")
                        SheetChoice("This phone", !onReddit, detail = "Posts you opened here") { app.hide(); onReddit = false }
                        SheetChoice("On Reddit", onReddit, detail = "What Reddit keeps for your account") { app.hide(); onReddit = true }
                    }
                }
                if (!onReddit && live.data.history.isNotEmpty()) {
                    Chip(past.label, glyph = Icons.Sort, more = true) {
                        app.show {
                            SheetTitle("Sort by")
                            for (one in Past.entries) SheetChoice(one.label, one == past, detail = one.detail) { app.hide(); past = one }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton("Clear", size = 14) { app.clearHistory(live) }
                }
            })
            else -> return
        }
        // Large text needs a second line.
        FlowRow(Modifier.fillMaxWidth().ruled().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { content() }
    }

    @Composable
    private fun Top(app: App, live: Live, own: Boolean) {
        val person = person
        val tie = live.marks.person(name)
        Column(Modifier.fillMaxWidth().background(colors.card).padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Avatar(person?.icon.orEmpty().ifEmpty { if (own) live.mine.picture else "" }, if (own) 64.dp else 68.dp, Modifier.padding(end = 14.dp).grows(app, this@ProfileScreen, from), name)
                if (own) OwnerDetails(app, live, person, Modifier.weight(1f))
                else Column(Modifier.weight(1f)) {
                    Label(person?.title?.ifEmpty { null } ?: person?.name ?: name, Modifier.semantics { heading() }, 20, colors.text, FontWeight.Bold, 2, height = 26f)
                    // The bar has no room for a long name in large text.
                    if (largeText) Label(joined("u/$name"), size = 13, color = colors.quiet, lines = 3)
                    if (person != null) {
                        Label("${short(person.karma)} karma · ${tenure(person.at)}", size = 13, color = colors.quiet)
                        Label(counted(person.followers, "follower") + if (person.admin) " · Reddit staff" else "", size = 13, color = colors.quiet)
                    } else if (failed) TextButton("Load details again", size = 14) { live.scope.launch { read(live) } }
                }
                if (own) Pill("Edit", Modifier.padding(start = 8.dp), quiet = true) { app.open(EditProfileScreen(person)) }
            }
            if (!own && person != null && person.text.isNotEmpty()) Label(person.text, Modifier.padding(top = 10.dp), 15, height = 23f)
            when {
                own -> Achievements(app, person == null)
                person == null -> return@Column
                tie.blocked == true -> Pill("Unblock on Reddit", Modifier.padding(top = 6.dp).fillMaxWidth(), quiet = true, height = 46.dp, wide = true) { live.marks.human(name, "unblock people", "Unblock u/$name") }
                else -> Beside {
                    if (person.follows || tie.joined == true) Pill(if (tie.joined == true) "Following" else "Follow", it, quiet = tie.joined == true, height = 46.dp, wide = true, glyph = Icons.Link) { live.marks.human(name, "follow people", if (tie.joined == true) "Stop following u/$name" else "Follow u/$name") }
                    if (person.chats) Pill("Chat on Reddit", it, quiet = true, height = 46.dp, wide = true) { app.chat(person) }
                }
            }
        }
    }

    // The owner's tabs are already usable during the profile read. Reserve the same number of
    // text lines before and after it, including at large font scales. Full details open on tap.
    @Composable
    private fun OwnerDetails(app: App, live: Live, person: Profile?, modifier: Modifier) {
        val large = largeText
        val lines = if (large) 2 else 1
        val title = person?.title?.ifEmpty { null } ?: name
        val karma = person?.let { "${short(it.karma)} karma · ${tenure(it.at)}" }
        val followers = person?.let { counted(it.followers, "follower") + if (it.admin) " · Reddit staff" else "" }
        Column(modifier.heightIn(min = 64.dp).clickable(
            enabled = person != null || failed, role = Role.Button,
            onClickLabel = if (person != null) "Show profile details" else "Load details again",
        ) {
            if (person == null) live.scope.launch { read(live) }
            else app.show {
                SheetTitle(title)
                Label("u/$name", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 14, colors.quiet)
                if (person.text.isNotEmpty()) Label(person.text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 15, height = 23f)
                Figure("Karma", person.karma.toString())
                Figure("Joined", date(person.at))
                Figure("Followers", person.followers.toString())
            }
        }, verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(title, Modifier.weight(1f).semantics { heading() }, style = style(20, colors.text, FontWeight.Bold),
                    minLines = lines, maxLines = lines, overflow = TextOverflow.Ellipsis)
                if (person != null) Icon(Icons.Info, colors.quiet, Modifier.padding(start = 4.dp), 15.dp)
            }
            if (large) Label(joined("u/$name"), size = 13, color = colors.quiet, lines = 3)
            val stat = style(13, colors.quiet)
            BasicText(karma ?: if (failed) "Load details again" else "Loading profile…", style = stat,
                minLines = lines, maxLines = lines, overflow = TextOverflow.Ellipsis)
            BasicText(followers.orEmpty(), style = stat, minLines = lines, maxLines = lines, overflow = TextOverflow.Ellipsis)
        }
    }

    @Composable
    private fun Achievements(app: App, pending: Boolean) {
        val large = largeText
        val won = when {
            pending && failed -> "Try again"
            pending -> "Loading…"
            else -> trophies?.let { if (it.isEmpty()) "" else "${it.size} unlocked" } ?: "Didn’t load"
        }
        Row(Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 48.dp).background(colors.page, colors.box)
            .border(1.dp, colors.edge, colors.box).clickable(role = Role.Button) {
                app.open(AchievementsScreen(name, if (pending) null else trophies, ::earned, loadOnOpen = pending))
            }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Crown, colors.accent, Modifier.padding(end = 10.dp), 18.dp)
            Column(Modifier.weight(1f)) {
                Label("Achievements", size = 15, weight = FontWeight.Bold, lines = if (large) 2 else 1)
                if (large) Label(won, size = 13, color = colors.quiet, lines = 1)
            }
            if (!large) Label(won, size = 13, color = colors.quiet, lines = 1)
            Icon(Icons.Right, colors.quiet, Modifier.padding(start = 8.dp), 17.dp)
        }
    }

    @Composable
    private fun Menu(app: App, live: Live, person: Profile) {
        fun act(run: () -> Unit) { app.hide(); run() }
        val blocked = live.marks.person(name).blocked == true
        if (!blocked && person.chats) SheetRow("Chat on Reddit", Icons.Chat) { act { app.chat(person) } }
        if (!blocked) SheetRow("Send a message", Icons.Mail) { act { app.member("send messages") { app.open(MessageScreen("u/$name")) } } }
        if (person.place.isNotEmpty()) SheetRow("Add to a custom feed", Icons.Folder) { app.member("use custom feeds") { app.show { FolderSheet(app, live, person.place, "u/$name") } } }
        SheetRow("Search their posts", Icons.Search) { act { app.open(SearchScreen("author:$name ")) } }
        SheetRow("Copy profile link", Icons.Copy) { act { app.copy(Site.ORIGIN + address, "Link") } }
        SheetRow("Open original page", Icons.Globe) { app.reveal(address, "u/$name") }
        SheetRow(if (blocked) "Unblock u/$name" else "Block u/$name", Icons.Block, detail = THERE) { live.marks.human(name, "block people", if (blocked) "Unblock u/$name" else "Block u/$name") }
        SheetRow("Report profile", Icons.Flag, colors.danger, "Opens on Reddit") { app.reveal(address, "Report u/$name") }
    }

    /** Where this person posts, as far as the lists read so far tell. */
    private fun active(live: Live): List<String> = listOf(Part.ALL, Part.POSTS, Part.COMMENTS).flatMap { list(live, it).rows }.distinctBy { it.id }.mapNotNull { row ->
        when (row) { is Post -> row.sub.takeUnless { row.personal }; is Said -> row.sub.removePrefix("r/"); else -> null }?.takeUnless { it.isEmpty() || it.startsWith("u/") || it.startsWith("u_") }
    }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(5).map { it.key }

    private fun empty(app: App, shown: Part, own: Boolean): Bare = when (shown) {
        Part.SAVED -> Bare("Nothing saved yet", "Save a post or a comment to find it here.", Art.STILL)
        Part.HISTORY -> Bare("Nothing opened yet", "Posts you open show here.", Art.STILL)
        Part.HIDDEN -> Bare("Nothing hidden", "Posts you hide wait here.", Art.STILL)
        Part.UPVOTED -> Bare("Nothing upvoted", "Only you can see this list.", null)
        Part.DOWNVOTED -> Bare("Nothing downvoted", "Only you can see this list.", null)
        else -> if (own) Bare(if (shown == Part.COMMENTS) "No comments yet" else "No posts yet", "What you write shows here.", Art.BLOOM, "Write a post") { app.open(ComposeScreen("")) }
            else Bare("Nothing to see here", "u/$name may keep their posts private. You can still see them inside communities you share.", null)
    }

    private fun gone(app: App, why: String) = when (why) {
        "suspended" -> Bare("This account is suspended", "Reddit has stopped it from posting.", Art.EMBER)
        "missing" -> Bare("Nobody goes by that name", "The account may have been deleted.", Art.DUNES)
        else -> Bare("Reddit won’t show this profile", "Its own page may say why.", Art.PEAK, "Open original page") { app.reveal(address, "u/$name") }
    }

    override suspend fun top(app: App) { state(part).toTop() }
}

@Composable
private fun Wide(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Box(modifier.widthIn(max = 720.dp).fillMaxWidth()) { content() }

private fun tenure(at: Long): String {
    val months = java.time.temporal.ChronoUnit.MONTHS.between(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()), java.time.ZonedDateTime.now())
    return when { months < 1 -> "New here"; months < 12 -> counted(months, "month") + " here"; else -> counted(months / 12, "year") + " here" }
}

/** Buttons that share a line, or stand below each other when the text is large. Each takes the modifier it is given. */
@Composable
private fun Beside(buttons: @Composable (Modifier) -> Unit) =
    if (largeText) Column(Modifier.padding(top = 6.dp).fillMaxWidth()) { buttons(Modifier.fillMaxWidth()) }
    else Row(Modifier.padding(top = 6.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) { buttons(Modifier.weight(1f)) }

/** Reddit's chat page is found by the ID of the person, so without one there is nothing to open. */
private val Profile.chats get() = Regex("t2_[a-z0-9]+").matches(id)
private fun App.chat(person: Profile) = member("chat") { reveal("/chat/user/${person.id}", "Chat") }

/** A post the reader hid, in one line, with the way to bring it back. */
@Composable
private fun HiddenRow(app: App, live: Live, post: Post) {
    val held = live.marks.of(post.id)
    if (held.gone) return
    ListRow({ app.open(ThreadScreen(post.id, post.sub, start = post)) }, label = "Open post", trail = {
        Pill("Unhide", Modifier.padding(end = 8.dp), quiet = true, glyph = Icons.Link) { live.marks.item(post.id, "unhide posts", "Unhide post") }
    }) {
        Label(post.subName + " · " + ago(post.at), size = 13, color = colors.quiet, lines = 1)
        Label(post.title, Modifier.padding(top = 2.dp), 15, weight = FontWeight.Bold, lines = 2, height = 20f)
    }
}

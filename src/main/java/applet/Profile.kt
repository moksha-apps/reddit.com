package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The lists of a profile. The ones after comments exist only for the person themselves. */
enum class Part(val label: String, val path: String) {
    ALL("Overview", ""), POSTS("Posts", "submitted"), COMMENTS("Comments", "comments"), SAVED("Saved", "saved"), HISTORY("History", "history"), HIDDEN("Hidden", "hidden"), UPVOTED("Upvoted", "upvoted"), DOWNVOTED("Downvoted", "downvoted")
}

/** A person on Reddit, and what they posted and wrote. */
class ProfileScreen(val name: String, part: Part = Part.ALL) : Screen {
    override val key = "u/${name.lowercase()}:$part"
    override val address = "/user/$name/"
    private var part by mutableStateOf(part)
    private var person by mutableStateOf<Profile?>(null)
    private var trophies by mutableStateOf<List<Trophy>>(emptyList())
    private var gate by mutableStateOf<String?>(null)
    private val lists = HashMap<Part, Pair<Listing, LazyListState>>()

    private fun held(live: Live, selected: Part) = lists.getOrPut(selected) {
        Listing(live, "posts", Site.user(name, selected.path), hiddenPosts = selected == Part.HIDDEN) to LazyListState()
    }

    private suspend fun read(live: Live) {
        val answer = live.reader.read("person", "name" to name)
        if (answer.status == "gate") {
            person = null
            trophies = emptyList()
            gate = when {
                answer.head.optString("reason") == "suspended" -> "This account is suspended"
                answer.code == 404 -> "There is no u/$name"
                answer.code == 403 -> "Reddit restricted access to this profile"
                else -> "This profile is unavailable"
            }
        }
        if (answer.good) gate = null
        (answer.rows.firstOrNull() as? Profile)?.let { live.marks.take(listOf(it)); person = it; trophies = answer.rows.filterIsInstance<Trophy>() }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(app.returns) { if (person == null && !app.away) read(live) }
        val own = name.equals(live.account.self?.name, true)
        val parts = if (own) Part.entries else Part.entries.take(3)
        val selected = part.takeIf { it in parts } ?: Part.ALL
        val (listing, state) = held(live, selected)
        Framed(app, {
            Crown(app, "u/${person?.name ?: name}") {
                Tap(Icons.Search, "Search posts by this person") { app.open(SearchScreen("author:$name ")) }
                Tap(Icons.Share, "Share", tint = colors.quiet) { app.share(address) }
                person?.let { found -> Tap(Icons.Dots, "More options", tint = colors.quiet) { app.show { Menu(app, live, found, own) } } }
            }
        }) {
            val notice = gate
            if (notice != null) Blank(notice, modifier = Modifier.padding(top = topInset()), action = "Open on Reddit") {
                app.reveal(address, "Profile")
            }
            else Rows(app, live, listing, state, topInset(), refresh = { live.scope.launch { read(live) } },
                empty = Bare(if (selected == Part.ALL || selected == Part.POSTS || selected == Part.COMMENTS) "Nothing to see here" else "Nothing here yet", if (own) "" else "u/$name may keep their posts and comments private."), header = {
                    item("person", "person") { Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { Top(app, live, own) } }
                    item("parts", "parts") {
                        Tabs(parts, selected, { it.label }, Modifier.widthIn(max = 720.dp).background(colors.card)) { part = it }
                        Spacer(Modifier.height(8.dp))
                    }
                })
        }
    }

    @Composable
    private fun Top(app: App, live: Live, own: Boolean) {
        val person = person
        val tie = live.marks.person(name)
        Column(Modifier.fillMaxWidth().background(colors.card)) {
            if (person != null && person.banner.isNotEmpty()) Picture(person.banner, with(LocalDensity.current) { 720.dp.roundToPx() }, Modifier.fillMaxWidth().height(96.dp))
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(person?.icon.orEmpty(), 72.dp, Modifier.padding(end = 16.dp), name)
                Column(Modifier.weight(1f)) {
                    Label(person?.title?.ifEmpty { person.name } ?: name, Modifier.semantics { heading() }, 22, colors.text, FontWeight.Bold, 2)
                    Label("u/${person?.name ?: name}" + if (person?.admin == true) " · Reddit staff" else "", size = 14, color = colors.quiet, lines = 1)
                }
            }
            if (person == null) return@Column
            if (person.text.isNotEmpty()) Label(person.text, Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), 15, height = 21f)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(24.dp)) {
                Fact(short(person.karma), "Karma")
                if (person.followers > 0) Fact(short(person.followers), if (person.followers == 1L) "Follower" else "Followers")
                Fact(date(person.at), "Cake day")
            }
            if (tie.blocked) Label("You blocked this person", Modifier.padding(start = 16.dp, top = 12.dp), 14, colors.danger)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                if (own) {
                    Pill("Edit profile", quiet = true) { app.open(SettingsPage(Page.PROFILE)) }
                    Pill("Settings", quiet = true) { app.open(SettingsScreen()) }
                } else if (tie.blocked) Pill("Unblock") { live.marks.block(name, person.id) }
                else {
                    if (person.follows || tie.joined) Pill(if (tie.joined) "Following" else "Follow", quiet = tie.joined) { live.marks.friend(name, person.id) }
                    if (person.chats) Pill("Chat", quiet = true) { app.member("chat") { app.reveal("/chat/user/${person.id}", "Chat") } }
                }
            }
            if (trophies.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
                for (one in trophies) Row(Modifier.background(colors.field, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(one.icon, 24.dp, Modifier.padding(end = 6.dp), one.name)
                    Column { Label(one.name, size = 13, weight = FontWeight.Bold, lines = 1); if (one.text.isNotEmpty()) Label(one.text, size = 11, color = colors.quiet, lines = 1) }
                }
            }
        }
    }

    @Composable
    private fun Fact(value: String, name: String) = Column(Modifier.semantics(true) { }) { Label(value, size = 16, weight = FontWeight.Bold, lines = 1); Label(name, size = 13, color = colors.quiet) }

    @Composable
    private fun Menu(app: App, live: Live, person: Profile, own: Boolean) {
        fun act(run: () -> Unit) { app.hide(); run() }
        SheetRow("Copy link", Icons.Copy) { act { app.copy(Site.ORIGIN + address, "Link") } }
        SheetRow("Open on Reddit", Icons.Globe) { app.reveal(address, "u/$name") }
        if (own) return
        SheetRow("Send a message", Icons.Mail) { app.member("send messages") { app.open(MessageScreen("u/$name")) } }
        if (person.place.isNotEmpty()) SheetRow("Add to a custom feed", Icons.Folder) { app.member("use custom feeds") { app.show { FolderSheet(app, live, person.place, "u/$name") } } }
        SheetRow("Report on Reddit", Icons.Flag, colors.danger) { app.reveal(address, "Report u/$name") }
        val blocked = live.marks.person(name).blocked
        SheetRow(if (blocked) "Unblock u/$name" else "Block u/$name", Icons.Block, colors.danger) { act { live.marks.block(name, person.id) } }
    }

    override suspend fun top(app: App) { lists[part]?.second?.toTop() }
}

/** The reader's own corner: their lists, their settings, and the way out. */
class MeScreen : Screen {
    override val key = "me"
    override val address get() = "/settings/"
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(scroll).navigationBarsPadding().padding(bottom = BarHeight + 16.dp)) {
        val self = live.account.self
        if (live.account.phase == Phase.GUEST || self == null) {
            Blank("You’re browsing as a guest", "Sign in to vote, comment, post and see your own communities.", action = "Sign in") { app.signIn() }
            Line("Switch or add account", glyph = Icons.Person) { app.show { Accounts(app) } }
            Line("Opened on this phone", glyph = Icons.Clock) { app.open(HistoryScreen()) }
            Head("App")
            Line("Theme", app.appearance.look.label, glyph = Icons.Theme) { app.show { LookSheet(app) } }
            Line("Settings", glyph = Icons.Settings) { app.open(SettingsScreen()) }
            return@Column
        }
        Row(Modifier.fillMaxWidth().background(colors.card).clickable(role = Role.Button) { app.open(ProfileScreen(self.name)) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(live.mine.picture, 56.dp, Modifier.padding(end = 14.dp), self.name)
            Column(Modifier.weight(1f)) {
                Label("u/${self.name}", Modifier.semantics { heading() }, 20, colors.text, FontWeight.Bold, 1)
                Label("See your profile", size = 14, color = colors.quiet)
            }
            Icon(Icons.Right, colors.quiet, size = 18.dp)
        }
        Line("Switch or add account", app.profiles.label(app.profiles.current), glyph = Icons.Person) { app.show { Accounts(app) } }
        Head("Your things")
        Line("Drafts on this phone", glyph = Icons.Edit) { app.show { Drafts(app, live) } }
        fun part(one: Part) = app.open(ProfileScreen(self.name, one))
        Line("Saved", glyph = Icons.Bookmark) { part(Part.SAVED) }
        Line("Opened on this phone", glyph = Icons.Clock) { app.open(HistoryScreen()) }
        Line("History on Reddit", glyph = Icons.Clock) { part(Part.HISTORY) }
        Line("Upvoted", glyph = Icons.VoteUp) { part(Part.UPVOTED) }
        Line("Downvoted", glyph = Icons.VoteDown) { part(Part.DOWNVOTED) }
        Line("Hidden", glyph = Icons.EyeOff) { part(Part.HIDDEN) }
        Line("Communities", glyph = Icons.Communities) { app.open(MineScreen()) }
        Head("App")
        Line("Theme", app.appearance.look.label, glyph = Icons.Theme) { app.show { LookSheet(app) } }
        Line("Settings", glyph = Icons.Settings) { app.open(SettingsScreen()) }
        Head("On Reddit’s website")
        Line("Chat", glyph = Icons.Chat) { app.reveal("/chat/", "Chat") }
        Line("Answers", glyph = Icons.Search) { app.reveal("/answers/", "Answers") }
        Line("Drafts on Reddit", glyph = Icons.Edit) { app.reveal("/drafts/", "Drafts") }
        Line("Achievements", glyph = Icons.Star) { app.reveal("/user/${self.name}/achievements/", "Achievements") }
        Line("Create a community", "Set up the community on Reddit", glyph = Icons.Plus) { app.reveal(Site.CREATE_COMMUNITY, "Create a community") }
        Line("Reddit Premium", glyph = Icons.StarFill) { app.reveal("/premium/", "Reddit Premium") }
        Line("Open Reddit", glyph = Icons.Globe) { app.reveal("/", "Reddit") }
        Line("Sign out", "Use the menu of your account on Reddit", glyph = Icons.Leave) {
            app.ask("Sign out on Reddit?", "Reddit opens. Tap your picture there, then Log Out.", "Open Reddit") { app.reveal("/", "Sign out") }
        }
    }

    override suspend fun top(app: App) { scroll.animateScrollTo(0) }
}

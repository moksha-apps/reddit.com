package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What a community is about, and the way to its rules and to who looks after it. */
class AboutScreen(private val name: String, private val about: About? = null) : Screen {
    override val key = "about:${name.lowercase()}"
    override val bare = true
    override val address = "/r/$name/about/"
    private var listing: Listing? = null
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = remember { listing ?: Listing(live, "about", "", "name" to name).also { this.listing = it } }
        val rules = listing.rows.filterIsInstance<Rule>()
        val team = listing.rows.filterIsInstance<Person>()
        Framed(app, { Crown(app, "About") { Tap(Icons.Globe, "Open original page") { app.reveal("/r/$name/", "r/$name") } } }) {
            Rows(app, live, listing, state, topInset(), empty = Bare("Nothing to read here", "This community has not described itself."), bones = false, include = { it is Body }, none = Bare(""), header = {
                item("about") {
                    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().background(colors.card)) {
                        Column(Modifier.fillMaxWidth().ruled().padding(16.dp)) {
                            Label("r/${about?.name ?: name}", Modifier.semantics { heading() }, 22, colors.text, FontWeight.Bold, height = 28f)
                            if (about != null && about.text.isNotEmpty()) Label(about.text, Modifier.padding(top = 6.dp), 15, height = 24f)
                            if (about != null) Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(26.dp)) {
                                Fact(short(about.members), "Members")
                                if (about.here > 0) Fact(short(about.here), "Here now")
                                if (about.at > 0) Fact(java.time.Instant.ofEpochMilli(about.at).atZone(java.time.ZoneId.systemDefault()).year.toString(), "Started")
                            }
                        }
                        if (rules.isNotEmpty()) Way("Rules", rules.size.toString()) { app.open(RulesScreen(name, rules)) }
                        else if (listing.head.opt("rules") == false) Way("Rules", detail = "They couldn’t be read here. Open them on Reddit") { app.reveal(rulesOf(name), "r/$name rules") }
                        if (team.isNotEmpty()) Way("Moderators", team.size.toString()) { app.open(TeamScreen(name, team)) }
                        Way("Your flair here", detail = "Reddit sets it on its own page") { app.reveal("/r/$name/", "r/$name") }
                        if (about?.wiki != false) Way("Wiki") { app.open(WikiScreen(name)) }
                        if (listing.rows.any { it is Body }) Eyebrow("From the moderators")
                    }
                }
            })
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

/** Where Reddit itself shows the rules of a community. */
fun rulesOf(name: String) = "/mod/$name/rules/"

@Composable
fun Fact(value: String, name: String) = Column(Modifier.semantics(true) { }) {
    Label(value, size = 19, weight = FontWeight.Bold, lines = 1)
    Label(name, size = 13, color = colors.quiet)
}

/** The rules of a community, in the order its moderators gave them. */
class RulesScreen(private val name: String, private val rules: List<Rule>) : Screen {
    override val key = "rules:${name.lowercase()}"
    override val bare = true
    override val address = "/r/$name/about/"
    private val scroll = androidx.compose.foundation.ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Rules", scroll) {
        rules.forEachIndexed { index, rule ->
            Row(Modifier.fillMaxWidth().ruled().padding(horizontal = 16.dp, vertical = 13.dp)) {
                Label("${index + 1}", Modifier.widthIn(min = 34.dp), 18, colors.accent, FontWeight.Bold)
                Column(Modifier.weight(1f)) {
                    Label(rule.title, size = 15, weight = FontWeight.Bold, height = 22f)
                    if (rule.body.isNotEmpty()) Prose(rule.body, Modifier.padding(top = 2.dp), 14, open = app::follow, show = app.lifting())
                }
            }
        }
    }

    override suspend fun top(app: App) { scroll.animateScrollTo(0, Motion.page()) }
}

/** Who looks after a community, and for what. */
class TeamScreen(private val name: String, private val team: List<Person>) : Screen {
    override val key = "team:${name.lowercase()}"
    override val bare = true
    override val address = "/r/$name/about/"
    private val scroll = androidx.compose.foundation.ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Moderators", scroll) {
        Pill("Message the mods", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), height = 46.dp, wide = true, glyph = Icons.Mail) { app.member("send messages") { app.open(MessageScreen("r/$name")) } }
        Divider()
        for (one in team) RowView(app, live, one)
    }

    override suspend fun top(app: App) { scroll.animateScrollTo(0, Motion.page()) }
}

/** A short page: its bar and everything under it. */
@Composable
fun Page(app: App, title: String, scroll: androidx.compose.foundation.ScrollState = rememberScrollState(), end: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().background(colors.card)) {
    TopBar(app, title, end = end)
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).imePadding().navigationBarsPadding().padding(bottom = BarHeight + 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), content = content)
    }
}

/** A page of a community's wiki. */
class WikiScreen(private val name: String, private val page: String = "index") : Screen {
    override val address = "/r/$name/wiki/$page/"
    override val key = "wiki:${address.lowercase()}"
    override val bare = true
    private var listing: Listing? = null
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val listing = remember { listing ?: Listing(live, "wiki", address).also { this.listing = it } }
        val title = listing.head.optString("title").ifEmpty { "r/$name wiki" }
        Framed(app, { Crown(app, title) {
            Tap(Icons.Share, "Share") { app.share(address) }
            Tap(Icons.Globe, "Open on Reddit") { app.reveal(address, "r/$name wiki") }
        } }) {
            Rows(app, live, listing, state, topInset(), empty = Bare("Nothing to read here", "This community has no such page."))
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.runtime.MokshaSettings

/** Keep the submitted search or named community even when a later batch fails.
 * Back can leave two screens composed. Ignore a tap after its screen, query or account changed. */
class GuestPage(private val source: Screen, val label: String, private val title: String, val retry: String) {
    private val path = source.address

    fun current(app: App, live: Live) = app.live === live && live.account.guestReadable &&
        !app.away && !app.opening && app.visits.top === source && source.address == path

    fun open(app: App, live: Live) {
        if (current(app, live)) app.reveal(path, title)
    }
}

/** Guests can navigate before Reddit supplies a single card. */
@Composable
fun GuestStart(app: App, live: Live, listing: Listing) {
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        val waiting = !listing.failed && !listing.loaded
        Column(Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (waiting) Ring(Modifier.padding(end = 12.dp), size = 18.dp)
                Label(if (waiting) "Checking Popular" else "No posts to show in Popular",
                    Modifier.semantics { heading() }, 20, colors.text, FontWeight.Bold)
            }
            val detail = if (waiting) "You can explore while Reddit loads."
            else if (listing.loaded) "Try another community or reload Popular."
            else when (listing.head.optString("notice").ifEmpty { live.account.popularNotice }) {
                "app" -> "Reddit suggests joining communities in its app."
                "login" -> "Reddit is asking you to sign in to continue."
                "restricted" -> "Reddit is restricting access to this page."
                else -> listing.problem
            }
            Label(detail, Modifier.padding(top = 6.dp), 15, colors.quiet)
        }
        Line("Explore interests", glyph = Icons.Tag) { app.open(InterestsScreen()) }
        Line("Popular communities", glyph = Icons.Communities) { app.show { CommunityShortcuts(app, live) } }
        Line("Find a community by name", glyph = Icons.Link) { app.show { CommunityLookup(app, live) } }
        Line("Search Reddit", glyph = Icons.Search) { app.open(SearchScreen("")) }
        Line("Sign in on reddit.com", glyph = Icons.Person) { app.signIn() }
        Divider()
        if (!waiting) Line("Reload Popular", glyph = Icons.Reload) { listing.retry() }
        Line("Open Popular on Reddit", glyph = Icons.Globe) { app.reveal(Site.POPULAR, "Popular on Reddit") }
        Line("Moksha Settings", glyph = Icons.Settings) { MokshaSettings.show(app.context) }
    }
}

// Shortcuts that do not depend on what Reddit ranks or shows today.
private val SHORTCUTS = listOf("Art", "books", "Cooking", "gaming", "Music", "nature", "science", "sports", "technology", "travel")

@Composable
private fun CommunityShortcuts(app: App, live: Live) {
    SheetTitle("Popular communities")
    Label("Suggested shortcuts. Reddit decides which posts are public.",
        Modifier.padding(horizontal = 24.dp, vertical = 4.dp), 14, colors.quiet)
    val linked = live.account.connection.collectAsState().value == ReaderState.CONNECTED
    for (name in SHORTCUTS) SheetRow(if (linked) "r/$name" else "Open r/$name on Reddit", Icons.Communities) { openCommunity(app, live, name, linked) }
    SheetRow("See Reddit’s community rankings", Icons.Globe) { app.reveal("/best/communities/1/", "Popular communities") }
}

@Composable
private fun CommunityLookup(app: App, live: Live) {
    var input by remember { mutableStateOf("") }
    val name = communityName(input)
    val linked = live.account.connection.collectAsState().value == ReaderState.CONNECTED
    fun go() { if (name != null) openCommunity(app, live, name, linked) }
    SheetTitle("Find a community")
    Column(Modifier.padding(horizontal = 24.dp)) {
        Field(input, { input = it }, "Name or r/name", one = true, capitals = false, act = ImeAction.Go, done = { go() })
        if (input.isNotBlank() && name == null) {
            Label("Enter one community name, such as r/books.", Modifier.padding(top = 8.dp), 14, colors.quiet)
        }
        Pill(if (linked) "View community" else "Open on Reddit", Modifier.padding(top = 12.dp),
            wide = true, enabled = name != null, height = 44.dp) { go() }
    }
}

private fun openCommunity(app: App, live: Live, name: String, linked: Boolean) {
    if (app.live !== live || live.account.phase != Phase.GUEST) return
    if (!live.account.guestReadable) {
        app.tell("Checking your Reddit account. Try again in a moment.")
        return
    }
    val screen = CommunityScreen(name)
    if (linked) app.open(screen) else app.reveal(screen.address, "r/$name")
}

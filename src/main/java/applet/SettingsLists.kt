package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

@Composable
private fun Rows(state: LazyListState, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) = LazyColumn(Modifier.fillMaxSize().imePadding(), state,
    PaddingValues(bottom = BarHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), horizontalAlignment = Alignment.CenterHorizontally, content = content)

private val wide = Modifier.widthIn(max = 720.dp).fillMaxWidth()

/** Words that keep a post out of every feed on this phone. */
class HiddenWordsScreen : Screen {
    override val key = "hiddenwords"
    override val bare = true
    private var text by mutableStateOf("")
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card)) {
        val stored = live.data.lists("hiddenWords")
        val words = stored.orEmpty()
        fun add() {
            val word = text.trim()
            if (word.isEmpty()) return
            app.keep(live, "hiddenWords", { list -> if (list.any { it.equals(word, true) }) list else list + word }) { if (text.trim() == word) text = "" }
        }
        TopBar(app, "Hidden words")
        if (stored == null) return Blank("Couldn’t read your hidden words", "They’re kept as they are, and can’t be changed. Posts aren’t hidden by them until they can be read.", art = Art.STRATA)
        Rows(state) {
            item("field") {
                Entry("Hide posts containing", modifier = wide.padding(16.dp)) {
                    Field(text, { text = it.take(80) }, "Add a word or phrase", one = true, act = ImeAction.Done, capitals = false, done = ::add) { if (text.isNotBlank()) TextButton("Add", size = 14, action = ::add) }
                }
            }
            if (words.isNotEmpty()) item("head") { Eyebrow("Hidden", wide) }
            else item("none") { Label("Posts with a word you add here stay out of your feeds on this phone.", wide.padding(horizontal = 16.dp), 14, colors.quiet, height = 21f) }
            items(words, { it.lowercase() }) { word ->
                Row(Modifier.animateItem(Motion.fade(), Motion.grow(), Motion.fade()).then(wide).ruled().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(word, Modifier.weight(1f), 15, weight = FontWeight.Medium)
                    Tap(Icons.Close, "Stop hiding $word", tint = colors.danger, size = 20.dp) { app.keep(live, "hiddenWords", { it - word }) }
                }
            }
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

/** Everybody the reader blocked, and a field to find somebody to block on Reddit. */
class BlockedScreen : Screen {
    override val key = "blocked"
    override val bare = true
    override val address = "/settings/privacy"
    private val prefs = Prefs("privacy")
    private val state = LazyListState()
    private var name by mutableStateOf("")

    private fun change(live: Live, who: String, title: String) = live.marks.there("block people", "/user/$who/", title) { prefs.read(live) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card)) {
        TopBar(app, "Blocked people")
        val people = prefs.rows.filterIsInstance<Person>()
        val typed = name.trim().removePrefix("u/")
        val find = { if (PERSON.matches(typed)) change(live, typed, "Block u/$typed") else app.tell("Enter a username") }
        Rows(state) {
            item("field") {
                Entry("Block a username", modifier = wide.padding(16.dp)) {
                    Column {
                        Field(name, { name = it.take(40) }, "u/", one = true, act = ImeAction.Done, capitals = false, done = find) {
                            if (typed.isNotEmpty()) TextButton("Open", size = 14, action = find)
                        }
                        Label("Opens the profile on Reddit, where you can block it.", Modifier.padding(top = 6.dp), 13, colors.quiet)
                    }
                }
            }
            item("wait") { prefs.Known(live) { if (people.isEmpty()) Blank("Nobody’s blocked", "Block someone from their profile or any comment.", art = Art.STILL) } }
            items(people, { it.id }) { one ->
                ListRow({ app.open(ProfileScreen(one.name)) }, Modifier.animateItem(Motion.fade(), Motion.grow(), Motion.fade()).then(wide), lead = { Avatar(one.icon, 36.dp, name = one.name) }, trail = {
                    Pill("Unblock", Modifier.padding(end = 8.dp), quiet = true, glyph = Icons.Link) { change(live, one.name, "Unblock u/${one.name}") }
                }) { Label("u/${one.name}", size = 15, weight = FontWeight.Bold, lines = 1) }
            }
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

private val PERSON = Regex("[\\w-]{2,}")

/** The communities that stay out of the reader's feeds, and a field to find one to mute on Reddit. */
class MutedScreen : Screen {
    override val key = "muted"
    override val bare = true
    override val address = "/settings/privacy"
    private val prefs = Prefs("privacy")
    private val state = LazyListState()
    private var text by mutableStateOf("")

    private fun change(live: Live, which: String, title: String) = live.marks.there("mute communities", "/r/$which/", title) { prefs.read(live) }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card)) {
        TopBar(app, "Muted communities")
        LaunchedEffect(Unit) { live.mine.start() }
        val muted = prefs.rows.filterIsInstance<Community>()
        val typed = text.trim().removePrefix("r/")
        val find = { communityName(typed)?.let { change(live, it, "Mute r/$it") } ?: app.tell("Enter a community name") }
        val offered = if (typed.isEmpty()) emptyList() else live.mine.communities.filter { one -> one.name.contains(typed, true) && muted.none { it.id == one.id } }.take(6)
        Rows(state) {
            item("field") {
                Column(wide.padding(16.dp)) {
                    Field(text, { text = it.take(40) }, "Mute a community", one = true, glyph = Icons.Search, act = ImeAction.Search, capitals = false, done = find) {
                        if (typed.isNotEmpty()) TextButton("Open", size = 14, action = find)
                    }
                    Label("Opens the community on Reddit, where you can mute it.", Modifier.padding(top = 6.dp), 13, colors.quiet)
                }
            }
            if (offered.isNotEmpty()) item("offered") { Eyebrow("Communities you joined", wide) }
            items(offered, { "offer:${it.id}" }) { one -> Muted(app, one, "Mute", Modifier) { change(live, one.name, "Mute r/${one.name}") } }
            item("wait") { prefs.Known(live) { if (muted.isEmpty() && offered.isEmpty()) Blank("Nothing is muted", "Posts from a muted community stay out of your feeds.", art = Art.STILL) } }
            if (offered.isNotEmpty() && muted.isNotEmpty()) item("head") { Eyebrow("Muted", wide) }
            items(muted, { it.id }) { one ->
                Muted(app, one, "Unmute", Modifier.animateItem(Motion.fade(), Motion.grow(), Motion.fade())) { change(live, one.name, "Unmute r/${one.name}") }
            }
        }
    }

    @Composable
    private fun Muted(app: App, one: Community, word: String, modifier: Modifier, act: () -> Unit) =
        ListRow({ app.open(CommunityScreen(one.name)) }, modifier.then(wide), lead = { Avatar(one.icon, 36.dp, name = one.name, square = true) }, trail = { Pill(word, Modifier.padding(end = 8.dp), quiet = true, glyph = Icons.Link, action = act) }) {
            Label("r/${one.name}", size = 15, weight = FontWeight.Bold, lines = 1)
        }

    override suspend fun top(app: App) = state.toTop()
}

/** How much each joined community may tell. Reddit answers for one community at a time, so only rows in view are asked for. */
class ByCommunityScreen : Screen {
    override val key = "bycommunity"
    override val bare = true
    override val address = "/settings/notifications"
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card)) {
        val mine = live.mine
        LaunchedEffect(Unit) { mine.start() }
        TopBar(app, "By community")
        Rows(state) {
            items(mine.communities, { it.id }) { one ->
                val level = live.marks.community(one.name, one.id).level
                LaunchedEffect(one.name) { if (level.isEmpty()) live.marks.about(one.name) }
                ListRow({ app.show { Levels(app, live, one.name) } }, wide, lead = { Avatar(one.icon, 32.dp, name = one.name, square = true) }, trail = {
                    Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label(levelName(level), size = 13, color = colors.quiet)
                        Icon(Icons.Right, colors.quiet, Modifier.padding(start = 8.dp), 17.dp)
                    }
                }) { Label("r/${one.name}", size = 15, weight = FontWeight.Medium, lines = 1) }
            }
            if (mine.communities.isEmpty()) item("none") {
                if (mine.loaded) Blank("No communities yet", "The ones you join show here, each with its own level.", art = Art.BLOOM)
                else if (mine.failed) Failure("Communities didn’t load", "Try again in a moment.") { mine.stale() }
                else Bones(posts = false)
            }
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

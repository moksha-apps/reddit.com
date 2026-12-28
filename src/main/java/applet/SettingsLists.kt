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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Composable
private fun Rows(state: LazyListState, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) = LazyColumn(Modifier.fillMaxSize().imePadding(), state,
    PaddingValues(bottom = BarHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), horizontalAlignment = Alignment.CenterHorizontally, content = content)

private val wide = Modifier.widthIn(max = 720.dp).fillMaxWidth()

/** Words that keep a post out of every feed on this phone. */
class HiddenWordsScreen : Screen {
    override val key = "hiddenwords"
    private var text by mutableStateOf("")
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card)) {
        val words = live.data.list("hiddenWords")
        fun add() {
            val word = text.trim()
            if (word.isEmpty()) return
            if (words.none { it.equals(word, true) }) live.data.save("hiddenWords", words + word)
            text = ""
        }
        TopBar(app, "Hidden words")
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
                    Tap(Icons.Close, "Stop hiding $word", tint = colors.danger, size = 20.dp) { live.data.save("hiddenWords", words - word) }
                }
            }
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

/** Everybody the reader blocked, and a field to block somebody by name. */
class BlockedScreen : Screen {
    override val key = "blocked"
    override val address = "/settings/privacy"
    private val prefs = Prefs("privacy")
    private val state = LazyListState()
    private var name by mutableStateOf("")
    private var trouble by mutableStateOf("")
    private var busy by mutableStateOf(false)
    /** People blocked here since the list was read. */
    private var added by mutableStateOf<List<Person>>(emptyList())

    private fun block(app: App, live: Live) {
        val who = name.trim().removePrefix("u/")
        if (busy || who.isEmpty()) return
        busy = true
        trouble = ""
        live.scope.launch {
            try {
                val answer = live.reader.read("person", "name" to who)
                val found = answer.rows.firstOrNull() as? Profile
                if (found == null) { trouble = if (answer.status == "gate") "Nobody goes by that name." else "Reddit didn’t answer. Try again."; return@launch }
                live.marks.take(listOf(found))
                if (added.none { it.id == found.id } && prefs.rows.none { it.id == found.id }) added = listOf(Person(found.id, found.name, found.icon, 0)) + added
                name = ""
                if (!live.marks.person(found.name).blocked) live.marks.block(found.name, found.id)
            } finally { busy = false }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card)) {
        TopBar(app, "Blocked people")
        LaunchedEffect(prefs.ready) { if (prefs.ready) for (one in prefs.rows) if (one is Person) live.marks.person(one.name).let { if (it.waiting == 0) it.blocked = true } }
        val people = added.filter { live.marks.person(it.name).blocked } + prefs.rows.filterIsInstance<Person>()
        Rows(state) {
            item("field") {
                Entry("Block a username", modifier = wide.padding(16.dp)) {
                    Column {
                        Field(name, { name = it.take(40); trouble = "" }, "u/", one = true, act = ImeAction.Done, capitals = false, done = { block(app, live) }) {
                            if (busy) Ring(size = 20.dp) else if (name.isNotBlank()) TextButton("Block", size = 14) { block(app, live) }
                        }
                        if (trouble.isNotEmpty()) Label(trouble, Modifier.padding(top = 6.dp), 13, colors.danger)
                    }
                }
            }
            item("wait") { prefs.Known(live) { if (people.isEmpty()) Blank("Nobody’s blocked", "Block someone from their profile or any comment.", art = Art.STILL) } }
            items(people, { it.id }) { one ->
                val blocked = live.marks.person(one.name).blocked
                ListRow({ app.open(ProfileScreen(one.name)) }, Modifier.animateItem(Motion.fade(), Motion.grow(), Motion.fade()).then(wide), lead = { Avatar(one.icon, 36.dp, name = one.name) }, trail = {
                    Pill(if (blocked) "Unblock" else "Block", Modifier.padding(end = 8.dp), quiet = true) { live.marks.block(one.name, one.id) }
                }) { Label("u/${one.name}", size = 15, weight = FontWeight.Bold, lines = 1) }
            }
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

/** The communities that stay out of the reader's feeds. */
class MutedScreen : Screen {
    override val key = "muted"
    override val address = "/settings/privacy"
    private val prefs = Prefs("privacy")
    private val state = LazyListState()
    private var text by mutableStateOf("")
    private var trouble by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var added by mutableStateOf<List<Community>>(emptyList())

    private fun mute(live: Live, one: Community) {
        if (prefs.rows.none { it.id == one.id } && added.none { it.id == one.id }) added = listOf(one) + added
        text = ""
        if (!live.marks.community(one.name).muted) live.marks.mute(one.name, one.id)
    }

    /** Takes the exact name, for a community the reader has not joined. */
    private fun find(live: Live) {
        val name = text.trim().removePrefix("r/")
        if (busy || name.isEmpty()) return
        live.mine.communities.find { it.name.equals(name, true) }?.let { mute(live, it); return }
        busy = true
        trouble = ""
        live.scope.launch {
            try {
                val answer = live.reader.read("community", "name" to name)
                val found = answer.rows.firstOrNull() as? About
                if (found == null) { trouble = if (answer.status == "gate") "No community goes by that name." else "Reddit didn’t answer. Try again."; return@launch }
                live.marks.take(listOf(found))
                mute(live, Community(found.id, found.name, found.icon, "", 0, found.joined, found.favorite, true))
            } finally { busy = false }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card)) {
        TopBar(app, "Muted communities")
        LaunchedEffect(Unit) { live.mine.start() }
        LaunchedEffect(prefs.ready) { if (prefs.ready) for (one in prefs.rows) if (one is Community) live.marks.community(one.name).let { if (it.waiting == 0) it.muted = true } }
        val muted = added.filter { live.marks.community(it.name).muted } + prefs.rows.filterIsInstance<Community>()
        val typed = text.trim().removePrefix("r/")
        val offered = if (typed.isEmpty()) emptyList() else live.mine.communities.filter { it.name.contains(typed, true) && !live.marks.community(it.name).muted }.take(6)
        Rows(state) {
            item("field") {
                Column(wide.padding(16.dp)) {
                    Field(text, { text = it.take(40); trouble = "" }, "Mute a community", one = true, glyph = Icons.Search, act = ImeAction.Search, capitals = false, done = { find(live) }) {
                        if (busy) Ring(size = 20.dp) else if (typed.isNotEmpty()) TextButton("Mute", size = 14) { find(live) }
                    }
                    if (trouble.isNotEmpty()) Label(trouble, Modifier.padding(top = 6.dp), 13, colors.danger)
                }
            }
            if (offered.isNotEmpty()) item("offered") { Eyebrow("Communities you joined", wide) }
            items(offered, { "offer:${it.id}" }) { one -> Muted(app, live, one, "Mute", Modifier) { mute(live, one) } }
            item("wait") { prefs.Known(live) { if (muted.isEmpty() && offered.isEmpty()) Blank("Nothing is muted", "Posts from a muted community stay out of your feeds.", art = Art.STILL) } }
            if (offered.isNotEmpty() && muted.isNotEmpty()) item("head") { Eyebrow("Muted", wide) }
            items(muted, { it.id }) { one ->
                Muted(app, live, one, if (live.marks.community(one.name).muted) "Unmute" else "Mute", Modifier.animateItem(Motion.fade(), Motion.grow(), Motion.fade())) { live.marks.mute(one.name, one.id) }
            }
        }
    }

    @Composable
    private fun Muted(app: App, live: Live, one: Community, word: String, modifier: Modifier, act: () -> Unit) =
        ListRow({ app.open(CommunityScreen(one.name)) }, modifier.then(wide), lead = { Avatar(one.icon, 36.dp, name = one.name, square = true) }, trail = { Pill(word, Modifier.padding(end = 8.dp), quiet = true, action = act) }) {
            Label("r/${one.name}", size = 15, weight = FontWeight.Bold, lines = 1)
        }

    override suspend fun top(app: App) = state.toTop()
}

/** How much each joined community may tell. Reddit answers for one community at a time, so only rows in view are asked for. */
class ByCommunityScreen : Screen {
    override val key = "bycommunity"
    override val address = "/settings/notifications"
    private val state = LazyListState()
    private val turn = Mutex()

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card)) {
        val mine = live.mine
        LaunchedEffect(Unit) { mine.start() }
        TopBar(app, "By community")
        Rows(state) {
            items(mine.communities, { it.id }) { one ->
                val level = live.marks.community(one.name).level
                LaunchedEffect(one.name) { if (level.isEmpty()) turn.withLock { live.marks.take(live.reader.read("community", "name" to one.name).rows) } }
                ListRow({ app.show { Levels(app, live, one.name, one.id) } }, wide, lead = { Avatar(one.icon, 32.dp, name = one.name, square = true) }, trail = {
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

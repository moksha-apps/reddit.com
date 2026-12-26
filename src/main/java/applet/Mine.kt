package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** The communities and custom feeds of the person who is signed in. The menus and the composer read them from here. */
@Stable
class Mine(private val live: Live) {
    var communities by mutableStateOf<List<Community>>(emptyList())
        private set
    var custom by mutableStateOf<List<Custom>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    /** The reader's own picture. */
    var picture by mutableStateOf("")
        private set
    private var job: Job? = null
    /** Reddit lists custom feeds from an old copy for a while after a change, so changes made here win over it. */
    private var made = emptyList<Custom>()
    private val gone = mutableSetOf<String>()

    fun start() { if (!loaded) stale() }
    fun add(feed: Custom) { gone -= feed.path; made = made.filter { it.path != feed.path } + feed; custom = settled(custom) }
    fun remove(path: String) { gone += path; made = made.filter { it.path != path }; custom = settled(custom) }
    private fun settled(found: List<Custom>) = (found + made.filter { one -> found.none { it.path == one.path } }).filter { it.path !in gone }
    /** Something changed, so the list is read again. */
    fun stale() { job?.cancel(); job = live.scope.launch { refresh() } }

    suspend fun refresh(): Boolean {
        live.scope.launch { (live.reader.read("me").rows.firstOrNull() as? Me)?.let { if (it.id == live.account.self?.id) picture = it.icon } }
        val answer = live.reader.read("mine")
        failed = !answer.good
        if (failed) return false
        live.marks.take(answer.rows)
        communities = answer.rows.filterIsInstance<Community>().sortedBy { it.name.lowercase() }
        custom = settled(answer.rows.filterIsInstance<Custom>())
        loaded = true
        return true
    }

    fun clear() { job?.cancel(); communities = emptyList(); custom = emptyList(); made = emptyList(); gone.clear(); loaded = false; failed = false; picture = "" }
}

/** How much came in since the inbox was last open. Reddit is asked at most once a minute, and only when the reader comes by. */
@Stable
class Unread(private val live: Live) {
    var count by mutableIntStateOf(0)
        private set
    private var at = 0L
    private var total = 0
    private var seen = 0

    fun look() {
        val now = System.currentTimeMillis()
        if (live.account.phase != Phase.READY || now - at < 60_000) return
        at = now
        live.scope.launch {
            val answer = live.reader.read("bell")
            val bell = answer.rows.firstOrNull() as? Bell
            if (!answer.good || bell == null) { at = 0; return@launch }
            total = bell.count
            // Reddit counts on until its own page is opened, so what was seen here is taken off.
            seen = minOf(seen, total)
            count = total - seen
        }
    }

    /** The reader has the inbox open. */
    fun opened() { seen = total; count = 0 }

    fun clear() { at = 0; count = 0; total = 0; seen = 0 }
}

/** The last searches of one account, kept on this phone. */
@Stable
class Recents(private val live: Live) {
    var words by mutableStateOf<List<String>>(emptyList())
        private set
    private var owner = ""
    private var known = false

    fun start() {
        val owner = live.account.self?.id ?: return
        if (owner == this.owner) return
        // What somebody searched for before they signed in is not part of this account.
        clear()
        this.owner = owner
        live.scope.launch {
            val kept = try { live.session.get(COLLECTION, ownerKey(owner), Json)?.value } catch (_: ClientFailure) {
                if (this@Recents.owner == owner) this@Recents.owner = ""
                return@launch
            }
            if (this@Recents.owner != owner) return@launch
            val early = words
            words = (early + kept?.optJSONArray("words").words().filter { old -> early.none { it.equals(old, true) } }).take(20)
            known = true
            if (early.isNotEmpty()) keep(words)
        }
    }

    fun add(text: String) = keep((listOf(text) + words.filter { !it.equals(text, true) }).take(20))
    fun drop(text: String) = keep(words - text)
    fun wipe() = keep(emptyList())
    fun clear() { words = emptyList(); owner = ""; known = false }

    private fun keep(next: List<String>) {
        words = next
        // Before the stored words arrived, writing would throw them away.
        if (!known) return
        val owner = owner
        live.scope.launch {
            try { live.session.put(COLLECTION, ownerKey(owner), JSONObject().put("words", JSONArray(next)), live.session.get(COLLECTION, ownerKey(owner), Json)?.revision, Json) } catch (_: ClientFailure) { }
        }
    }

    private companion object { const val COLLECTION = "recents" }
}

/** All communities the reader has joined, with the starred ones first. */
class MineScreen : Screen {
    override val key = "mine"
    override val address = "/best/communities/1/"
    private var filter by mutableStateOf("")
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val mine = live.mine
        LaunchedEffect(Unit) { mine.start() }
        val scope = rememberCoroutineScope()
        val pull = remember { Pull(scope) { if (!mine.refresh()) app.tell("Couldn’t refresh. Check the connection.") } }
        val found = mine.communities.filter { it.name.contains(filter.trim(), true) }
        val (starred, others) = found.partition { live.marks.community(it.name).favorite }
        Column(Modifier.fillMaxSize().imePadding()) {
            TopBar(app, "Your communities")
            Box(Modifier.background(colors.card).padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) { Field(filter, { filter = it }, "Find a community", one = true, glyph = Icons.Search, capitals = false) }
            Divider()
            Box(Modifier.weight(1f).nestedScroll(pull)) {
                LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(bottom = BarHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), horizontalAlignment = Alignment.CenterHorizontally) {
                    @Composable fun wide(content: @Composable () -> Unit) = Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { content() }
                    if (starred.isNotEmpty()) item("head:star") { wide { Head("Favorites") } }
                    items(starred, { it.id }) { wide { CommunityRow(app, live, it, star = true) } }
                    if (mine.loaded && filter.isBlank()) {
                        item("head:custom") { wide { Head("Custom feeds") } }
                        items(mine.custom, { it.id }) { wide { RowView(app, live, it) } }
                        item("make") { wide { Box(Modifier.background(colors.card)) { SheetRow("New custom feed", Icons.Plus) { app.open(FolderScreen()) } } } }
                    }
                    if (others.isNotEmpty()) item("head:all") { wide { Head("Communities") } }
                    items(others, { it.id }) { wide { CommunityRow(app, live, it, star = true) } }
                    item("foot") {
                        when {
                            mine.failed && !mine.loaded -> Blank("Couldn’t load your communities", "Check the connection, then try again.", action = "Try again") { mine.stale() }
                            !mine.loaded -> Bones(posts = false)
                            mine.communities.isEmpty() -> Blank("No communities yet", "Join one and it shows up here.", action = "Discover communities") { app.choose(Tab.DISCOVER) }
                            found.isEmpty() -> Blank("No community matches", "")
                        }
                    }
                }
                PullRing(pull, 0.dp)
            }
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

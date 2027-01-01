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

/** The communities and custom feeds of the person who is signed in. The menus and the composer read them from here. */
@Stable
class Mine(private val live: Live) {
    var communities by mutableStateOf<List<Community>>(emptyList())
        private set
    var custom by mutableStateOf<List<Custom>>(emptyList())
        private set
    /** Reddit named the communities at least once, so an empty list means that there are none. */
    var loaded by mutableStateOf(false)
        private set
    /** The same for the custom feeds. */
    var customLoaded by mutableStateOf(false)
        private set
    /** The last answer did not come, or left one of the two lists out. */
    var failed by mutableStateOf(false)
        private set
    /** The reader's own picture. */
    var picture by mutableStateOf("")
        private set
    var karma by mutableLongStateOf(-1)
        private set
    private var job: Job? = null
    private var request = 0L
    // The drawer can lag a confirmed membership change. A stale list cannot undo a fresh check.
    private data class Recent(val row: Community, val expires: Long)
    private val recent = mutableMapOf<String, Recent>()

    internal fun membership(about: About, joined: Boolean) {
        val row = Community(about.id, about.name, about.icon, about.text, 0, joined, about.favorite, about.muted, about.members)
        recent[row.id] = Recent(row, android.os.SystemClock.elapsedRealtime() + 60_000)
        communities = merged(communities)
        if (loaded) live.marks.members(communities)
    }

    internal fun confirmed(id: String) = recent[id]?.takeIf { it.expires >= android.os.SystemClock.elapsedRealtime() }?.row?.joined
    internal fun recheck(id: String) { recent.remove(id) }

    private fun merged(rows: List<Community>): List<Community> {
        val now = android.os.SystemClock.elapsedRealtime()
        recent.values.removeAll { it.expires < now }
        if (recent.isEmpty()) return rows.sortedBy { it.name.lowercase() }
        val byId = rows.associateByTo(linkedMapOf()) { it.id }
        for ((id, change) in recent) {
            if (change.row.joined == true) byId[id] = change.row else byId.remove(id)
        }
        return byId.values.sortedBy { it.name.lowercase() }
    }

    fun start() { if (!loaded || !customLoaded) stale() }
    /** Something changed, so the list is read again. */
    fun stale() { job?.cancel(); job = live.scope.launch { refresh() } }

    suspend fun refresh(): Boolean {
        val proof = live.account.stand ?: return false
        val latest = ++request
        fun current() = request == latest && proof == live.account.stand
        live.scope.launch {
            val me = live.reader.read("me", wanted = ::current).rows.firstOrNull() as? Me
            if (current() && me != null && me.id == live.account.self?.id) { picture = me.icon; karma = me.karma }
        }
        val answer = live.reader.read("mine", wanted = ::current)
        if (!current()) return false
        failed = !answer.good
        if (failed) return false
        // An answer without one of the two lists says nothing about it, so the last known one stays.
        val named = answer.head.optBoolean("communities")
        val grouped = answer.head.optBoolean("custom")
        if (named) {
            communities = merged(answer.rows.filterIsInstance<Community>())
            live.marks.members(communities)
            loaded = true
        }
        if (grouped) { custom = answer.rows.filterIsInstance<Custom>(); customLoaded = true }
        failed = !named || !grouped
        return named || grouped
    }

    fun clear() { request++; job?.cancel(); recent.clear(); communities = emptyList(); custom = emptyList(); loaded = false; customLoaded = false; failed = false; picture = ""; karma = -1 }
}

/** How much came in since the inbox was last open. Reddit is asked at most once a minute, and only when the reader wants to be told. */
@Stable
class Unread(private val live: Live) {
    var count by mutableIntStateOf(0)
        private set
    private var at = 0L
    private var total = 0
    private var seen = 0

    fun look() {
        val now = System.currentTimeMillis()
        if (!live.alerts.on || now - at < 60_000) return
        at = now
        live.scope.launch {
            val owner = live.account.owner
            if (owner == null || !live.alerts.on) { at = 0; return@launch }
            val answer = live.reader.read("bell", wanted = { live.alerts.on })
            if (owner != live.account.ownerScope || live.account.covered || at != now) return@launch
            val bell = answer.rows.firstOrNull() as? Bell
            if (!answer.good || bell == null) { at = 0; return@launch }
            total = bell.count
            // Reddit counts on until its own page is opened, so what was seen here is taken off.
            seen = minOf(seen, total)
            count = total - seen
            live.alerts.update(count)
        }
    }

    /** The reader has the inbox open. */
    fun opened() { seen = total; count = 0; live.alerts.dismiss() }

    fun clear() { at = 0; count = 0; total = 0; seen = 0; live.alerts.dismiss() }
}

/** Brings the last searches that an older version kept with the session to this phone's own store. */
@Stable
class Recents(private val live: Live, private val main: Boolean) {
    fun start() {
        // Import the original profile once. Never import into a new browser profile.
        val owner = live.account.self?.id ?: return
        val scope = live.account.ownerScope ?: return
        if (!main || live.data.read("recents") != null) return
        live.scope.launch {
            val old = try { live.session.get("recents", ownerKey(owner), Json)?.value } catch (_: ClientFailure) { return@launch }
            if (live.account.ownerScope == scope && live.data.read("recents") == null)
                live.data.save("recents", old?.optJSONArray("words").words().take(20))
        }
    }
}

/** All communities the reader has joined. */
class MineScreen : Screen {
    override val key = "mine"
    override val bare = true
    override val address = "/best/communities/1/"
    private var filter by mutableStateOf("")
    private val state = LazyListState()

    @Composable
    override fun Draw(app: App, live: Live) {
        val mine = live.mine
        LaunchedEffect(Unit) { mine.start() }
        val pull = rememberPull(app) { if (!mine.refresh()) app.tell("Couldn’t refresh. Check the connection.") }
        val found = mine.communities.filter { it.name.contains(filter.trim(), true) }
        Column(Modifier.fillMaxSize().imePadding()) {
            TopBar(app, "Your communities")
            Box(Modifier.background(colors.card).padding(horizontal = 16.dp, vertical = 8.dp)) { Field(filter, { filter = it }, "Filter", one = true, glyph = Icons.Search, capitals = false) }
            Divider()
            Box(Modifier.weight(1f).nestedScroll(pull)) {
                LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(bottom = BarHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), horizontalAlignment = Alignment.CenterHorizontally) {
                    @Composable fun wide(content: @Composable () -> Unit) = Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { content() }
                    items(found, { it.id }) { wide { CommunityRow(app, live, it) } }
                    item("foot") {
                        when {
                            mine.failed && !mine.loaded -> Failure("Your communities didn’t load", "Check the connection, then try again.") { mine.stale() }
                            !mine.loaded -> Bones(posts = false)
                            mine.communities.isEmpty() -> Blank("No communities yet", "Join one and it shows up here.", art = Art.BLOOM, action = "Discover communities") { app.choose(Tab.DISCOVER) }
                            found.isEmpty() -> Blank("No community matches", "Check the spelling.", art = Art.DUNES)
                        }
                    }
                }
                PullRing(pull, 0.dp)
            }
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

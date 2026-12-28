package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged

/** One list Reddit gives in parts. It lives in its screen, so it is still there when the reader comes back. [arrange] may add headings to one part, or leave rows out. */
@Stable
class Listing(private val live: Live, private val kind: String, private val at: String, private vararg val fields: Pair<String, Any>,
              val hiddenPosts: Boolean = false, val guestPage: GuestPage? = null, private val arrange: (List<applet.Row>) -> List<applet.Row> = { it }) {
    val rows = mutableStateListOf<applet.Row>()
    val popular get() = kind == "popular"
    /** Its loading shapes look like posts and not like lines. */
    val posts get() = popular || kind == "posts" || kind == "search"
    var loading by mutableStateOf(false)
        private set
    /** The last read did not work. */
    var failed by mutableStateOf(false)
        private set
    /** What Reddit says in place of the list, when it will not show it. */
    var closed by mutableStateOf<String?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set
    var next by mutableStateOf("")
        private set
    var head by mutableStateOf(org.json.JSONObject())
        private set
    /** The return after which this list last tried again by itself. */
    var tried = 0
    private val ids = HashSet<String>()
    private var autoRetry = true
    val canRetryOnReturn get() = if (live.account.phase == Phase.GUEST)
        popular && live.account.guestReadable && live.account.onPopular && (loaded || failed)
    else autoRetry && failed
    var refused by mutableStateOf(false)
        private set
    var problem by mutableStateOf("")
        private set
    private var job: Job? = null
    private var lastRequest = ""
    private var reconnect = false
    private val owner = live.account.ownerScope
    private val guest = live.account.phase == Phase.GUEST
    private fun sameOwner() = live.account.ownerScope == owner && guest == (live.account.phase == Phase.GUEST)

    fun start() { if (!failed && !loaded && job?.isActive != true) load("") }
    fun more() { if (loaded && next.isNotEmpty() && job?.isActive != true && !failed) load(next) }
    fun retry(onReturn: Boolean = false) {
        if (job?.isActive == true) return
        if (!onReturn && live.account.phase == Phase.GUEST) {
            if (popular) live.account.openPopular(refresh = true)
            else if (reconnect && live.account.connection.value != ReaderState.CONNECTED) live.account.reconnect()
        }
        failed = false
        closed = null
        load(lastRequest)
    }
    suspend fun refresh(): Boolean {
        job?.cancelAndJoin()
        if (popular) live.account.openPopular(refresh = true)
        load("")
        job?.join()
        return !failed
    }
    fun drop(id: String) { rows.removeAll { it.id == id } }

    private fun load(from: String) {
        lastRequest = from
        job = live.scope.launch {
            loading = true
            try {
                if (!sameOwner()) return@launch
                var answer = live.reader.read(kind, "at" to from.ifEmpty { at }, *fields)
                // One slow or dropped answer is common on a phone. The reader hears about it only when it happens twice.
                if (!guest && answer.status == "error" && answer.code >= 500) {
                    delay(800)
                    if (!sameOwner() || live.account.covered) return@launch
                    answer = live.reader.read(kind, "at" to from.ifEmpty { at }, *fields)
                }
                if (!sameOwner()) return@launch
                Snapshot.withMutableSnapshot {
                    val notice = if (guestPage != null) guestRefusal(answer.status, answer.code) else null
                    refused = notice != null
                    failed = if (popular) !answer.good || answer.rows.isEmpty()
                        else refused || !answer.good && answer.status != "gate"
                    closed = if (answer.status == "gate") answer.head.optString("text").ifEmpty { "closed" } else null
                    if (failed) {
                        if (popular) {
                            loaded = false
                            head = answer.head
                            ids.clear()
                            rows.clear()
                            next = ""
                        }
                        reconnect = answer.status == "unavailable"
                        autoRetry = !refused && answer.code != 429 && answer.code != 403 && answer.code != 401
                        problem = when {
                            notice != null -> closed?.takeUnless { it == "closed" } ?: notice
                            answer.status == "offline" -> "You’re offline. Reconnect and try again."
                            popular -> "No public posts came through. Try a community or search Reddit."
                            reconnect -> "Reddit didn’t send a readable page. Open Reddit to check for a notice, or reconnect."
                            answer.code == 429 -> "Reddit asked you to slow down. Wait before trying again."
                            answer.code == 401 && live.account.phase == Phase.GUEST -> "Reddit requires sign-in for this page."
                            answer.code == 401 -> "Your sign-in expired. Sign in again on Reddit."
                            answer.code == 403 -> "Reddit restricted access. Open the original page for details."
                            answer.status == "stale" -> "The page changed. Refresh to load a new copy."
                            else -> "Check your connection or try again in a moment."
                        }
                        return@withMutableSnapshot
                    }
                    if (from.isEmpty()) { ids.clear(); rows.clear(); head = answer.head; loaded = true }
                    live.marks.take(answer.rows, hiddenPosts)
                    rows += arrange(answer.rows).filter { ids.add(it.id) }
                    next = answer.next.takeIf { it != from } ?: ""
                }
            } finally { loading = false }
        }
        // Reddit's first part is only a few posts, so the second is on its way before anybody scrolls.
        job?.invokeOnCompletion { cause -> if (cause == null) live.scope.launch { if (from.isEmpty() && rows.size < 8) more() } }
    }
}

/** Pull down at the top of a list to run [refresh]. */
@Stable
class Pull(private val scope: CoroutineScope, private val refresh: suspend () -> Unit) : NestedScrollConnection {
    var offset by mutableFloatStateOf(0f)
        private set
    private var running = false
    private var motion: Job? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (running || offset <= 0f || available.y >= 0f) return Offset.Zero
        val used = maxOf(available.y, -offset)
        move(used)
        return Offset(0f, used)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (running || available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        move(available.y * .45f)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (running || offset <= 0f) return Velocity.Zero
        if (offset > THRESHOLD) run() else glide(0f)
        return available
    }

    fun run() {
        if (running) return
        running = true
        scope.launch {
            try { glide(THRESHOLD); refresh() } finally { running = false; glide(0f) }
        }
    }

    private fun move(by: Float) { motion?.cancel(); offset = (offset + by).coerceIn(0f, THRESHOLD * 2.2f) }
    private fun glide(to: Float) {
        motion?.cancel()
        motion = scope.launch { androidx.compose.animation.core.Animatable(offset).animateTo(to, Motion.quick()) { offset = value } }
    }

    companion object { const val THRESHOLD = 150f }
}

@Composable
fun BoxScope.PullRing(pull: Pull, top: Dp) {
    val shown by remember(pull) { derivedStateOf { pull.offset > 0f } }
    if (shown) Box(Modifier.align(Alignment.TopCenter).padding(top = top).graphicsLayer { translationY = pull.offset - 48.dp.toPx(); alpha = (pull.offset / 80f).coerceIn(0f, 1f) }
        .shadow(3.dp, CircleShape).background(colors.card, CircleShape).padding(8.dp)) { Ring(size = 24.dp) }
}

/**
 * A list that fills the screen, with everything around it: the first shapes, an empty or closed list, a failure, the next
 * part ahead of the reader, pulling to refresh, and the video in view.
 */
@Composable
fun Rows(app: App, live: Live, listing: Listing, state: LazyListState, top: Dp = 0.dp, bottom: Dp = BarHeight, empty: Pair<String, String> = "Nothing here yet" to "", inside: String = "",
         refresh: (suspend () -> Unit)? = null, bones: Boolean = true, viewKey: String? = null, include: ((applet.Row) -> Boolean)? = null, header: (LazyListScope.() -> Unit)? = null, row: (@Composable (applet.Row) -> Boolean)? = null) {
    LaunchedEffect(listing) {
        if (!listing.failed && !listing.loaded) listing.tried = app.returns
        listing.start()
    }
    LaunchedEffect(listing, app.returns, listing.failed, listing.loading) {
        if (listing.tried != app.returns && !listing.loading && listing.canRetryOnReturn) {
            listing.tried = app.returns
            listing.retry(onReturn = true)
        }
    }
    if (listing.loaded || listing.failed) SideEffect { app.fresh = false }
    // A short message cannot be scrolled, so bars that slid away over the loading shapes would never come back.
    val short = (listing.loaded || listing.failed) && listing.rows.isEmpty()
    LaunchedEffect(short) { if (short) app.bars.show() }
    var slow by remember(listing) { mutableStateOf(false) }
    LaunchedEffect(listing, listing.loading) {
        slow = false
        if (listing.loading) { delay(4_000); slow = true }
    }
    val scope = rememberCoroutineScope()
    val pull = remember(listing) {
        Pull(scope) {
            if (listing.guestPage?.current(app, live) == false) return@Pull
            refresh?.invoke()
            if (!listing.refresh() && !listing.refused) app.tell("Couldn’t refresh. Check the connection.")
        }
    }
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val reels = remember(listing) { Reels() }
    val words = remember(live.data.read("hiddenWords")) { live.data.list("hiddenWords") }
    val filtered = if (include == null && words.isEmpty()) listing.rows else listing.rows.filter { row ->
        include?.invoke(row) != false && (row !is Post || words.none { row.title.contains(it, true) || row.text.contains(it, true) })
    }
    val shown = if (viewKey == "home.NEWS") {
        val news = filtered.toList()
        remember(news) { stories(news) }
    } else filtered
    LaunchedEffect(listing, state) {
        snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= state.layoutInfo.totalItemsCount - 10 && state.layoutInfo.totalItemsCount >= listing.rows.size && listing.next.isNotEmpty() && !listing.loading }
            .distinctUntilChanged().collect { if (it) listing.more() }
    }
    reels.Watch(app, state)
    Box(Modifier.fillMaxSize().nestedScroll(pull)) {
        val view = viewKey?.let { key -> Density.entries.find { it.name == live.data.read("view.$key") } }
        CompositionLocalProvider(LocalReels provides reels, LocalView provides view) {
            LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(top = top, bottom = bottom + inset + 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                header?.invoke(this)
                itemsIndexed(shown, { _, one -> one.id }, { _, one -> one.javaClass }) { _, one ->
                    Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                        if (listing.hiddenPosts && one is Post) PostCard(app, live, one, inHidden = true)
                        else if (row?.invoke(one) != true) RowView(app, live, one, inside)
                    }
                }
                // The list stays with the row it shows, so the foot of a full list must not be the one that was waiting.
                item(if (listing.loaded) "foot" else "wait", "foot") {
                    when {
                        listing.popular && listing.rows.isEmpty() -> GuestStart(app, live, listing)
                        listing.failed -> Recovery(app, live, listing) { listing.retry() }
                        listing.closed != null && listing.rows.isEmpty() -> Blank("Reddit won’t show this", listing.closed.orEmpty().takeIf { it != "closed" }.orEmpty())
                        slow -> Recovery(app, live, listing, waiting = true) { pull.run() }
                        !listing.loaded -> if (bones) Bones(now = app.fresh, posts = listing.posts) else Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Ring() }
                        shown.isEmpty() && listing.rows.isNotEmpty() -> Blank("No matching posts", "Try another filter or change your hidden words in Settings.",
                            action = if (listing.next.isNotEmpty()) "Load more" else "") { listing.more() }
                        listing.next.isNotEmpty() && shown.size < listing.rows.size && !listing.loading -> Pill("Load more", quiet = true) { listing.more() }
                        listing.next.isNotEmpty() -> Box(Modifier.fillMaxWidth().height(88.dp), Alignment.Center) { Ring() }
                        listing.rows.isEmpty() -> Blank(empty.first, empty.second)
                        listing.popular -> Pill("Continue on Reddit", Modifier.padding(16.dp), quiet = true) {
                            app.reveal(Site.POPULAR, "Popular on Reddit")
                        }
                        viewKey != null && shown.all { row ->
                            when (row) {
                                is Post -> row.id in live.data.openedIds
                                is Story -> row.discussions.all { it.id in live.data.openedIds }
                                else -> false
                            }
                        } -> Label("You’ve opened all the posts shown here", Modifier.padding(24.dp), 14, colors.quiet)
                        else -> Label("That’s everything", Modifier.padding(24.dp), 14, colors.quiet)
                    }
                }
            }
        }
        PullRing(pull, top)
    }
}

@Composable
private fun Recovery(app: App, live: Live, listing: Listing, waiting: Boolean = false, retry: () -> Unit) {
    val page = listing.guestPage
    val refused = !waiting && listing.refused
    val detail = if (waiting) "You can wait or view the page on Reddit." else listing.problem
    val action = if (waiting) "Refresh" else page?.retry ?: "Reload feed"
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp)) {
        Label(if (waiting) "Waiting for Reddit" else "Couldn’t load this page",
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 20, colors.text)
        Label(detail, Modifier.padding(vertical = 8.dp), 15, colors.quiet)
        if (refused && page != null) {
            Pill(page.label, wide = true, height = 48.dp, wrap = true) { page.open(app, live) }
        }
        Pill(action, quiet = refused, height = 44.dp, wrap = true, enabled = waiting || !listing.loading) {
            if (page == null || page.current(app, live)) retry()
        }
        if (!refused) Pill(page?.label ?: "Open Reddit", quiet = true, wrap = true) {
            if (page != null) page.open(app, live)
            else app.reveal(app.visits.top.address.ifEmpty { "/" }, "Reddit")
        }
        Pill("Moksha Settings", quiet = true, wrap = true) { computer.nirvana.moksha.runtime.MokshaSettings.show(app.context) }
    }
}

package applet

import androidx.compose.ui.hapticfeedback.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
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
import kotlinx.coroutines.flow.first

/** Available only on ordinary feeds. Profile lists, search and conversations always retain access. */
internal val LocalHideableFeed = staticCompositionLocalOf<Listing?> { null }

/** One list Reddit gives in parts. It lives in its screen, so it is still there when the reader comes back. [arrange] may add headings to one part, or leave rows out. */
@Stable
class Listing(private val live: Live, private val kind: String, private val at: String, private vararg val fields: Pair<String, Any>,
              val guestPage: GuestPage? = null, /** The feed whose copy on this phone stands in when Reddit can't be reached. */ private val feed: Feed? = null, private val arrange: (List<applet.Row>) -> List<applet.Row> = { it }) {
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
    var trouble by mutableStateOf("Reddit didn’t answer")
        private set
    /** Reddit answered with a page this version cannot read. */
    var strange by mutableStateOf(false)
        private set
    /** When the first part came in. */
    var came by mutableLongStateOf(0L)
        private set
    /** The rows are from before a refresh that did not work. */
    val old get() = failed && loaded && lastRequest.isEmpty() && rows.isNotEmpty()
    val age get() = lately(came)
    var offline by mutableStateOf(false)
        private set
    /** The rows are the copy on this phone. */
    private var copied = false
    private var job: Job? = null
    private var request = 0L
    private var lastRequest by mutableStateOf("")
    private var reconnect = false
    /** The last read ended because the account was not proven, not because of Reddit. It says nothing about the list, so it is done again. */
    var interrupted by mutableStateOf(false)
        private set
    private val owner = live.account.ownerScope
    private val guest = live.account.phase == Phase.GUEST
    private fun sameOwner() = live.account.ownerScope == owner && guest == (live.account.phase == Phase.GUEST)

    // Keep the row and its position. Never treat a temporary choice as deletion or a Reddit preference.
    private val hidden = mutableStateMapOf<String, Any>()
    fun hidden(id: String) = hidden[id]

    fun hide(app: App, id: String) {
        if (app.live !== live || !sameOwner() || id in hidden) return
        if (live.account.stand == null) return app.tell("Couldn’t verify access to this feed. Try again in a moment.")
        if (app.playback.current == id && !app.playback.stop()) return app.tell("Pause the video before hiding this post.")
        val mark = Any()
        hidden[id] = mark
        app.tell("Post hidden in this feed", "Undo") { if (app.live === live) restore(id, mark) }
    }

    fun restore(id: String, mark: Any) {
        if (sameOwner() && hidden[id] === mark) hidden.remove(id)
    }

    fun start() { if (!failed && !loaded && !interrupted && job?.isActive != true) load("") }
    /** The next part. After an interruption the read that was cut short comes first, so nothing takes its place. */
    fun more() { if (!interrupted && loaded && next.isNotEmpty() && job?.isActive != true && (!failed || old)) load(next) }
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
    /** Does an interrupted read again once the same person is proven. For somebody else this list is over. */
    suspend fun resume() {
        // It can be cut short again at once, so it goes on until one read came through.
        while (interrupted && sameOwner()) {
            live.account.proof.first { it > 0L }
            snapshotFlow { live.account.covered || live.account.phase != Phase.READY }.first { !it }
            if (!interrupted || !sameOwner()) return
            if (job?.isActive != true) load(lastRequest)
            job?.join()
        }
    }
    suspend fun refresh(): Boolean {
        if (!sameOwner()) return true
        if (popular) live.account.openPopular(refresh = true)
        load("")
        val refreshing = job
        refreshing?.join()
        // Only the current pull owns the error message.
        return job !== refreshing || !failed
    }
    /** Reddit's first part is only a few posts, so the second is on its way before anybody scrolls. */
    fun fill() { if (!interrupted && lastRequest.isEmpty() && rows.size < 8 && !failed) more() }
    fun drop(id: String) { rows.removeAll { it.id == id } }

    private fun load(from: String) {
        // A pull, a returning tab and a bookmark change can all request the first page together.
        // Invalidate the old continuation before cancelling it, including its loading and retry flags.
        val turn = ++request
        job?.cancel()
        lastRequest = from
        interrupted = false
        job = live.scope.launch {
            loading = true
            try {
                if (!sameOwner()) return@launch
                val proof = live.account.stand
                fun current() = turn == request && sameOwner() && (guest || proof != null && proof == live.account.stand)
                fun interruptedRead(): Boolean {
                    if (current()) return false
                    if (turn == request) interrupted = !guest && sameOwner()
                    return true
                }
                if (interruptedRead()) return@launch
                var answer = live.reader.read(kind, "at" to from.ifEmpty { at }, *fields, wanted = ::current)
                if (interruptedRead()) return@launch
                // One slow or dropped answer is common on a phone. The reader hears about it only when it happens twice.
                if (!guest && answer.status == "error" && answer.code >= 500) {
                    delay(800)
                    if (interruptedRead()) return@launch
                    answer = live.reader.read(kind, "at" to from.ifEmpty { at }, *fields, wanted = ::current)
                    if (interruptedRead()) return@launch
                }
                // Reddit can't be reached, which is not the same as Reddit refusing. Posts that are already here are newer than any copy.
                val away = !answer.good && answer.status != "gate" && answer.code !in 400..499
                val copy = if (feed != null && away && from.isEmpty() && (copied || rows.isEmpty())) live.offline.open(feed) else null
                if (from.isEmpty()) live.rest()
                if (interruptedRead()) return@launch
                Snapshot.withMutableSnapshot {
                    val notice = if (guestPage != null) guestRefusal(answer.status, answer.code) else null
                    refused = notice != null
                    failed = if (popular) !answer.good || answer.rows.isEmpty()
                        else refused || !answer.good && answer.status != "gate"
                    closed = if (answer.status == "gate") answer.head.optString("text").ifEmpty { "closed" } else null
                    if (failed) {
                        if (popular && !away) {
                            // A network failure can keep the accepted list. A restriction cannot.
                            loaded = false
                            head = answer.head
                            ids.clear()
                            rows.clear()
                            next = ""
                        }
                        reconnect = answer.status == "unavailable"
                        autoRetry = !refused && answer.code != 429 && answer.code != 403 && answer.code != 401
                        offline = answer.status == "offline"
                        strange = reconnect && !popular && notice == null
                        trouble = when {
                            offline -> "You’re offline"
                            kind == "explore" && !strange -> "Communities didn’t load"
                            strange -> "This page couldn’t be read"
                            answer.code == 429 -> "Slow down a little"
                            answer.status == "channel" -> "The reader disconnected"
                            answer.status == "timeout" -> "Reddit took too long"
                            answer.code == 404 -> "Reddit couldn’t find this page"
                            answer === Reader.FAILED -> "The account check changed"
                            else -> "Reddit didn’t answer"
                        }
                        problem = when {
                            notice != null -> closed?.takeUnless { it == "closed" } ?: notice
                            offline -> "Reconnect, then try again."
                            popular -> "No public posts came through. Try a community or search Reddit."
                            reconnect -> "Reddit may have changed its pages, or has a notice for you. Its own page shows which."
                            answer.code == 429 -> "Reddit says you’re doing that too much. " + waiting(answer.head.optInt("wait"))
                            answer.code == 401 && live.account.phase == Phase.GUEST -> "Reddit requires sign-in for this page."
                            answer.code == 401 -> "Your sign-in expired. Sign in again on Reddit."
                            answer.code == 403 -> "Reddit restricted access. Open the original page for details."
                            answer.status == "stale" -> "The page changed. Refresh to load a new copy."
                            answer.status == "channel" -> "Try again to reconnect this list."
                            answer.status == "timeout" -> "Try again to load this list."
                            answer === Reader.FAILED -> "Try again once your profile has loaded."
                            answer.code == 404 -> "Try again or open the original page."
                            answer.code in 400..499 -> "Reddit declined this request. Try again later."
                            kind == "explore" -> "Pull down or try again."
                            answer.code >= 500 -> "Your connection is fine. This is usually short."
                            else -> "Check your connection or try again in a moment."
                        }
                        if (copy != null) {
                            ids.clear()
                            rows.clear()
                            rows += copy.posts.filter { ids.add(it.id) }
                            next = ""
                            came = copy.at
                            loaded = true
                            copied = true
                        }
                        return@withMutableSnapshot
                    }
                    if (from.isEmpty()) { ids.clear(); rows.clear(); head = answer.head; loaded = true; copied = false; came = System.currentTimeMillis() }
                    val saved = !guest && live.account.self?.name?.let { at.equals(Site.user(it, "saved"), true) } == true
                    live.marks.take(answer.rows, savedList = saved)
                    val fresh = arrange(answer.rows).filter { ids.add(it.id) }
                    // A row with clear links takes the place of its unclear copy, on whichever page either one came.
                    rows.removeAll { it is Stray && it.of in ids }
                    rows += fresh.filterNot { it is Stray && it.of in ids }
                    next = answer.next.takeIf { it != from } ?: ""
                }
            } finally { if (turn == request) loading = false }
        }
    }
}

/** When to try again, in the time Reddit gave as [seconds]. Without one, no time is named. */
private fun waiting(seconds: Int) = when {
    seconds <= 0 -> "Wait a little before trying again."
    seconds < 60 -> "Try again in ${counted(seconds.toLong(), "second")}."
    else -> "Try again in ${counted((seconds + 59) / 60L, "minute")}."
}

/** Pull down at the top of a list to run [refresh]. */
@Stable
class Pull(private val scope: CoroutineScope, private val threshold: Float, private val touch: HapticFeedback, private val held: () -> Boolean, private val refresh: suspend () -> Unit) : NestedScrollConnection {
    var offset by mutableFloatStateOf(0f)
        private set
    private var running = false
    private var motion: Job? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (running || held() || offset <= 0f || available.y >= 0f) return Offset.Zero
        val used = maxOf(available.y, -offset)
        move(used)
        return Offset(0f, used)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (running || held() || available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        move(available.y * .45f)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (running || held() || offset <= 0f) return Velocity.Zero
        if (offset > threshold) run() else glide(0f)
        return available
    }

    fun run() {
        if (running) return
        running = true
        scope.launch {
            try { glide(threshold); refresh() } finally { running = false; glide(0f) }
        }
    }

    /** Lets go of a pull that did not start anything yet. */
    fun drop() { if (!running) { motion?.cancel(); offset = 0f } }

    private fun move(by: Float) {
        motion?.cancel()
        val before = offset
        offset = (offset + by).coerceIn(0f, threshold * 2.2f)
        if (before <= threshold && offset > threshold) touch.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }
    private fun glide(to: Float) {
        motion?.cancel()
        motion = scope.launch { androidx.compose.animation.core.Animatable(offset).animateTo(to, Motion.settle()) { offset = value } }
    }
}

@Composable
fun rememberPull(app: App, key: Any? = Unit, refresh: suspend () -> Unit): Pull {
    val scope = rememberCoroutineScope()
    val far = with(LocalDensity.current) { 56.dp.toPx() }
    val touch = LocalHapticFeedback.current
    val pull = remember(key) { Pull(scope, far, touch, { app.unproven }, refresh) }
    LaunchedEffect(pull, app.unproven) { if (app.unproven) pull.drop() }
    return pull
}

@Composable
fun BoxScope.PullRing(pull: Pull, top: Dp) {
    val shown by remember(pull) { derivedStateOf { pull.offset > 0f } }
    if (shown) Box(Modifier.align(Alignment.TopCenter).padding(top = top).graphicsLayer { translationY = pull.offset - 48.dp.toPx(); alpha = (pull.offset / 32.dp.toPx()).coerceIn(0f, 1f) }
        .background(colors.card, CircleShape).border(1.dp, colors.edge, CircleShape).padding(8.dp)) { Ring(size = 24.dp) }
}

/** What a list does only while its page is in front. One that is kept out of sight asks Reddit for nothing and moves no bars. */
@Composable
private fun InFront(app: App, listing: Listing) {
    val front = LocalFront.current.value
    LaunchedEffect(listing, front, app.returns, listing.failed, listing.loading) {
        if (front && listing.tried != app.returns && !listing.loading && listing.canRetryOnReturn) {
            listing.tried = app.returns
            listing.retry(onReturn = true)
        }
    }
    LaunchedEffect(listing, front, listing.interrupted) { if (front && listing.interrupted) listing.resume() }
    LaunchedEffect(listing, front, listing.loaded, listing.loading) { if (front && !listing.loading) listing.fill() }
    // A short message cannot be scrolled, so bars that slid away over the loading shapes would never come back.
    val short = front && (listing.loaded || listing.failed) && listing.rows.isEmpty()
    LaunchedEffect(short) { if (short) app.bars.show() }
}

/**
 * A list that fills the screen, with everything around it: the first shapes, an empty or closed list, a failure, the next
 * part ahead of the reader, pulling to refresh, and the video in view.
 */
@Composable
fun Rows(app: App, live: Live, listing: Listing, state: LazyListState, top: Dp = 0.dp, bottom: Dp = BarHeight, empty: Bare = Bare("Nothing here yet"), inside: String = "",
         refresh: (suspend () -> Unit)? = null, bones: Boolean = true, hideable: Boolean = false, none: Bare = Bare("No matching posts", "Try another filter or change your hidden words in Settings.", Art.STRATA), viewKey: String? = null, view: Density? = null, include: ((applet.Row) -> Boolean)? = null, header: (LazyListScope.() -> Unit)? = null, group: ((List<applet.Row>) -> List<applet.Row>)? = null, row: (@Composable (applet.Row) -> Boolean)? = null) {
    val seen = LocalSeen.current
    LaunchedEffect(listing) {
        if (!listing.failed && !listing.loaded) listing.tried = app.returns
        snapshotFlow { seen.value }.first { it }
        listing.start()
    }
    InFront(app, listing)
    var slow by remember(listing) { mutableStateOf(false) }
    LaunchedEffect(listing, listing.loading) {
        slow = false
        if (listing.loading) { delay(4_000); slow = true }
    }
    val pull = rememberPull(app, listing) {
        if (listing.guestPage?.current(app, live) == false) return@rememberPull
        refresh?.invoke()
        if (!listing.refresh() && !listing.refused && !listing.old) app.tell("Couldn’t refresh. Check the connection.")
    }
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val reels = remember(listing) { Reels() }
    // Something else that is stored must not draw the list again.
    val stored by remember(live) { derivedStateOf { live.data.lists("hiddenWords") } }
    val words = stored.orEmpty()
    // Worked out again only when the rows, the hidden words or the filter change, not each time the list is drawn.
    val filtered by remember(listing, words, include) { derivedStateOf {
        if (include == null && words.isEmpty()) listing.rows.toList() else listing.rows.filter { row ->
            include?.invoke(row) != false && (if (row is KeptPost) row.post else row as? Post).let { post -> post == null || words.none { post.title.contains(it, true) || post.text.contains(it, true) } }
        }
    } }
    val shown by remember(listing, words, include, group) { derivedStateOf { group?.invoke(filtered) ?: filtered } }
    // Rows that arrive while the reader looks at the first shapes are built a few in each frame, and the shapes stay below
    // them until then. All of them in one frame would hold up what is moving.
    var built by remember(listing) { mutableIntStateOf(if (listing.loaded) Int.MAX_VALUE else STEP) }
    LaunchedEffect(listing, listing.loaded) {
        if (!listing.loaded) return@LaunchedEffect
        // Out of sight, or under the cover, it waits where it is.
        fun shows() = seen.value && !app.unproven
        while (built < SCREEN) { snapshotFlow { shows() }.first { it }; withFrameNanos { }; if (shows()) built += STEP }
        snapshotFlow { shows() }.first { it }
        built = Int.MAX_VALUE
    }
    val whole by remember(listing, words, include, group) { derivedStateOf { listing.loaded && shown.size <= built } }
    // A group takes one place in the list, so counting places says nothing there about what a filter hid.
    val grouped = group != null && filtered.size == listing.rows.size
    val front = LocalFront.current
    LaunchedEffect(listing, state, grouped, words, include, group, front) {
        // While only the first rows are built, the end of the list says nothing about how far the reader has come.
        snapshotFlow { front.value && whole && state.layoutInfo.totalItemsCount >= shown.size && (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= state.layoutInfo.totalItemsCount - 10 && (grouped || state.layoutInfo.totalItemsCount >= listing.rows.size) && listing.next.isNotEmpty() && !listing.loading }
            .distinctUntilChanged().collect { if (it) listing.more() }
    }
    val feed = listing.takeIf { hideable }
    SideEffect {
        reels.films = {
            shown.asSequence().filterIsInstance<Post>().filter { feed?.hidden(it.id) == null }
                .map { it.filled }.filter { it.media is Video && !app.covers(live, it) }.toList()
        }
    }
    reels.Watch(app, state)
    val density = LocalDensity.current
    val room by remember(state, density) { derivedStateOf { with(density) { state.layoutInfo.run { viewportSize.height - beforeContentPadding - afterContentPadding }.coerceAtLeast(0).toDp() } } }
    Box(Modifier.fillMaxSize().nestedScroll(pull)) {
        val chosen by remember(live, viewKey) { derivedStateOf { viewKey?.let { key -> live.data.read("view.$key") } } }
        val seen = view ?: chosen?.let { name -> Density.entries.find { it.name == name } }
        CompositionLocalProvider(LocalReels provides reels, LocalView provides seen, LocalHideableFeed provides feed) {
            LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(top = top, bottom = bottom + inset + 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                header?.invoke(this)
                // Its place is there from the start, so it opens in view when the reader is at the top.
                item("old") {
                    AnimatedVisibility(listing.old, enter = Motion.unfold(), exit = Motion.fold()) {
                        val shows = (if (listing.posts) "Showing posts from " else "Showing what loaded ") + listing.age + "."
                        Banner((if (listing.offline) "You’re offline. " else "Couldn’t refresh. ") + shows, glyph = if (listing.offline) Icons.Offline else Icons.Warn, action = "Try again") { pull.run() }
                    }
                }
                if (live.data.shut) { if (listing.posts) item("shut") { ShutNote(app, live) } }
                else if (stored == null && listing.posts) item("unread words") {
                    Banner("Your hidden words couldn’t be read, so no post is hidden by them.", glyph = Icons.Warn, action = "Details") { app.open(HiddenWordsScreen()) }
                }
                itemsIndexed(if (whole) shown else shown.take(built), { _, one -> one.id }, { _, one -> one.javaClass }) { _, one ->
                    // Keep the same item modifier while another page covers the feed. Only actual row moves animate.
                    Box(Modifier.animateItem(null, Motion.grow(), Motion.fade()).widthIn(max = 720.dp).fillMaxWidth()) {
                        if (row?.invoke(one) != true) RowView(app, live, one, inside)
                    }
                }
                // The list stays with the row it shows, so the foot of a full list must not be the one that was waiting.
                // For the same reason the shapes get a new name with every few rows that are built above them.
                item(if (whole) "foot" else if (listing.loaded) "wait $built" else "wait", "foot") {
                    // Words that stand alone sit in the middle of the page.
                    val tall = if (header == null && shown.isEmpty()) Modifier.heightIn(min = room) else Modifier
                    when {
                        listing.popular && listing.rows.isEmpty() -> GuestStart(app, live, listing)
                        listing.old -> Unit
                        listing.failed && listing.rows.isNotEmpty() -> Banner("The next part didn’t load.", glyph = Icons.Warn, action = "Try again") { listing.retry() }
                        listing.failed -> Recovery(app, live, listing, tall) { listing.retry() }
                        listing.closed != null && listing.rows.isEmpty() -> Blank("Reddit won’t show this", listing.closed.orEmpty().takeIf { it != "closed" }.orEmpty(), tall, Art.STRATA)
                        slow -> Recovery(app, live, listing, tall, waiting = true) { pull.run() }
                        !whole -> if (bones) Bones(posts = listing.posts && !app.profiles.moved) else Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Ring() }
                        shown.isEmpty() && listing.rows.isNotEmpty() -> Blank(none.title, none.detail, tall, none.art,
                            action = if (listing.next.isNotEmpty()) "Look further back" else "") { listing.more() }
                        listing.next.isNotEmpty() && filtered.size < listing.rows.size && !listing.loading -> Pill("Load more", quiet = true) { listing.more() }
                        listing.next.isNotEmpty() -> Box(Modifier.fillMaxWidth().height(88.dp), Alignment.Center) { Ring() }
                        listing.rows.isEmpty() -> Blank(empty, tall)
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

/** How many rows of a list that just arrived are built in one frame, and how many fill any screen. */
private const val STEP = 3
private const val SCREEN = 24

/** A list that didn’t come, or takes long. */
@Composable
private fun Recovery(app: App, live: Live, listing: Listing, modifier: Modifier, waiting: Boolean = false, retry: () -> Unit) {
    val page = listing.guestPage
    val refused = !waiting && listing.refused
    val again = { if (page == null || page.current(app, live)) retry() }
    val open = { if (page != null) page.open(app, live) else app.reveal(app.visits.top.address.ifEmpty { "/" }, "Reddit") }
    val other = page?.label ?: "Open original page"
    Blank(when {
        waiting -> Bare("Reddit is taking a while", "You can wait, or read its own page.", Art.ORBIT, "Try again", Icons.Reload, other, open, again)
        // Asking a site again that has said no does not help, so its own page comes first.
        refused && page != null -> Bare("Reddit didn’t show this", listing.problem, Art.PEAK, page.label, null, "Try again", again, open)
        listing.strange -> Bare(listing.trouble, listing.problem, Art.ORBIT, other, null, "Try again", again, open)
        else -> Bare(listing.trouble, listing.problem, Art.PEAK, "Try again", Icons.Reload, other, open, again)
    }, modifier)
}

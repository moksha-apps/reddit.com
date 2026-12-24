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
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged

/** One list Reddit gives in parts. It lives in its screen, so it is still there when the reader comes back. [arrange] may add headings to one part, or leave rows out. */
@Stable
class Listing(private val live: Live, private val kind: String, private val at: String, private vararg val fields: Pair<String, Any>,
              private val arrange: (List<applet.Row>) -> List<applet.Row> = { it }) {
    val rows = mutableStateListOf<applet.Row>()
    /** Its loading shapes look like posts and not like lines. */
    val posts get() = kind == "posts" || kind == "search"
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
    private var job: Job? = null

    fun start() { if (!loaded && job?.isActive != true) load("") }
    fun more() { if (loaded && next.isNotEmpty() && job?.isActive != true && !failed) load(next) }
    fun retry() { failed = false; load(if (loaded) next else "") }
    suspend fun refresh(): Boolean { job?.cancelAndJoin(); load(""); job?.join(); return !failed }
    fun drop(id: String) { rows.removeAll { it.id == id } }

    private fun load(from: String) {
        job = live.scope.launch {
            loading = true
            try {
                var answer = live.reader.read(kind, "at" to from.ifEmpty { at }, *fields)
                // One slow or dropped answer is common on a phone. The reader hears about it only when it happens twice.
                if (!answer.good && answer.status != "gate") { delay(800); answer = live.reader.read(kind, "at" to from.ifEmpty { at }, *fields) }
                Snapshot.withMutableSnapshot {
                    failed = !answer.good && answer.status != "gate"
                    closed = if (answer.status == "gate") answer.head.optString("text").ifEmpty { "closed" } else null
                    if (failed) return@withMutableSnapshot
                    if (from.isEmpty()) { ids.clear(); rows.clear(); head = answer.head; loaded = true }
                    live.marks.take(answer.rows)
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
         refresh: (suspend () -> Unit)? = null, bones: Boolean = true, header: (LazyListScope.() -> Unit)? = null, row: (@Composable (applet.Row) -> Boolean)? = null) {
    LaunchedEffect(listing) { listing.start() }
    LaunchedEffect(listing, app.returns, listing.failed) { if (listing.failed && listing.tried != app.returns) { listing.tried = app.returns; listing.retry() } }
    if (listing.loaded || listing.failed) SideEffect { app.fresh = false }
    // A short message cannot be scrolled, so bars that slid away over the loading shapes would never come back.
    val short = (listing.loaded || listing.failed) && listing.rows.isEmpty()
    LaunchedEffect(short) { if (short) app.bars.show() }
    val scope = rememberCoroutineScope()
    val pull = remember(listing) { Pull(scope) { refresh?.invoke(); if (!listing.refresh()) app.tell("Couldn’t refresh. Check the connection.") } }
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val reels = remember(listing) { Reels() }
    LaunchedEffect(listing, state) {
        snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= state.layoutInfo.totalItemsCount - 10 && listing.next.isNotEmpty() && !listing.loading }
            .distinctUntilChanged().collect { if (it) listing.more() }
    }
    reels.Watch(app, state)
    Box(Modifier.fillMaxSize().nestedScroll(pull)) {
        CompositionLocalProvider(LocalReels provides reels) {
            LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(top = top, bottom = bottom + inset + 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                header?.invoke(this)
                itemsIndexed(listing.rows, { _, one -> one.id }, { _, one -> one.javaClass }) { _, one ->
                    Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { if (row?.invoke(one) != true) RowView(app, live, one, inside) }
                }
                // The list stays with the row it shows, so the foot of a full list must not be the one that was waiting.
                item(if (listing.loaded) "foot" else "wait", "foot") {
                    when {
                        listing.failed -> if (listing.rows.isEmpty()) Blank("Couldn’t load this", "Check the connection, then try again.", action = "Try again") { listing.retry() }
                            else Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) { Label("Couldn’t load more", size = 14, color = colors.quiet); Pill("Try again", quiet = true) { listing.retry() } }
                        listing.closed != null && listing.rows.isEmpty() -> Blank("Reddit won’t show this", listing.closed.orEmpty().takeIf { it != "closed" }.orEmpty())
                        !listing.loaded -> if (bones) Bones(now = app.fresh, posts = listing.posts) else Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Ring() }
                        listing.next.isNotEmpty() -> Box(Modifier.fillMaxWidth().height(88.dp), Alignment.Center) { Ring() }
                        listing.rows.isEmpty() -> Blank(empty.first, empty.second)
                        else -> Label("That’s everything", Modifier.padding(24.dp), 14, colors.quiet)
                    }
                }
            }
        }
        PullRing(pull, top)
    }
}

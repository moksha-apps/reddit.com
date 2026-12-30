package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

enum class Order(val label: String, val detail: String = "") {
    CONFIDENCE("Best"), TOP("Top"), NEW("New"), CONTROVERSIAL("Controversial"), OLD("Old"), QA("Q&A", "Replies from the author first"), LIVE("Live", "Refreshes every 30 seconds while you’re at the top")
}

/** A post with its conversation. [comment] shows only one comment and what is under it. */
class ThreadScreen(val id: String, sub: String = "", private val comment: String = "", start: Post? = null) : Screen {
    override val key = "thread:$id:$comment"
    override val address get() = post?.path.orEmpty()
    override val bare = true

    private var sub by mutableStateOf(sub)
    private var post by mutableStateOf(start)
    /** The comments as they are listed now. Only [change] replaces it. */
    private var talk by mutableStateOf(Talk())
    private val lane = Mutex()
    private val taking = mutableStateMapOf<String, Boolean>()
    private var search by mutableStateOf(false)
    private var query by mutableStateOf("")
    private var authorOnly by mutableStateOf(false)
    private var autoFold by mutableStateOf(false)
    private var initialized = false
    /** This visit is in the history, or was kept out of it. */
    private var noted = false
    private var order by mutableStateOf<Order?>(null)
    private var loading by mutableStateOf(false)
    private var loaded by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var missing by mutableStateOf(false)
    /** The reader wants the comments of a post its author took down. */
    private var anyway by mutableStateOf(false)
    private val taken get() = !anyway && post?.let { it.gone && it.removed.isNotEmpty() && it.media == null } == true
    private var closed by mutableStateOf(false)
    /** The post itself has been asked for, whatever came of it. Until then only what the list said of it shows. */
    private var asked by mutableStateOf(false)
    private var job: Job? = null
    private val branches = mutableSetOf<Job>()
    /** The next screen of comments is built between frames, before the first slide needs it, and those just left stay built. */
    @OptIn(ExperimentalFoundationApi::class)
    private val state = LazyListState(cacheWindow = LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = .3f))
    /**
     * Works out the next list away from the main thread, one change after another, and shows it in one step together with
     * what [also] does. Null changes nothing.
     */
    private suspend fun change(also: () -> Unit = {}, next: Talk.() -> Talk?) = lane.withLock {
        val made = withContext(Dispatchers.Default) { talk.next() } ?: return@withLock
        Snapshot.withMutableSnapshot { talk = made; also() }
    }

    private fun load(live: Live, again: Boolean = false): Job {
        job?.cancel()
        drop()
        return live.scope.launch {
            loading = true
            missing = false
            failed = false
            try {
                coroutineScope {
                    val whole = async {
                        if (post?.let { it.body != null && it.kept == 0L } == true && !again) return@async true
                        val answer = live.reader.read("post", "id" to id)
                        val found = answer.rows.firstOrNull { it.id == id } as? Post
                        live.rest()
                        Snapshot.withMutableSnapshot {
                            if (found != null) { live.marks.take(listOf(found)); hold { post = found; sub = found.sub } } else if (post == null) { if (answer.good || answer.status == "gate") missing = true else failed = true }
                            asked = true
                        }
                        found != null
                    }
                    if (sub.isEmpty()) whole.await()
                    if (sub.isEmpty()) {
                        // Without its community the comments have no address here. The foot offers another try, or Reddit.
                        if (post != null) failed = true
                        return@coroutineScope
                    }
                    var first: Job? = null
                    val answer = live.reader.read("thread", "at" to if (comment.isEmpty()) Site.thread(sub, id, order?.name.orEmpty()) else Site.branch(sub, id, comment)) { part ->
                        first = launch { live.rest(); if (!loaded || again) put(live, part) }
                    }
                    live.rest()
                    first?.cancel()
                    if (answer.good) put(live, answer) else if (answer.status == "gate" || answer.code == 404) {
                        if (post == null) missing = true else failed = true
                    } else failed = true
                }
            } finally { loading = false }
        }.also { job = it }
    }

    /** How many rows of the list come before the first comment. */
    private fun above() = if (search || comment.isNotEmpty()) 1 else if (post == null) 0 else 2

    /** The place in the list of the comment, the sort bar or the foot with this [key], or -1. */
    private fun place(key: Any): Int = when (key) {
        "sort" -> if (search || post == null || comment.isNotEmpty()) -1 else above() - 1
        "foot" -> above() + talk.shown.size
        else -> talk.shown.indexOfFirst { it.row.id == key }.let { if (it < 0) -1 else it + above() }
    }

    /**
     * Runs [change] to the post and keeps the first comment on the screen where it is. Without one the sort bar or the foot
     * is kept. Rows can come in above it, so it is looked up again after the change. A reader at the very top, or one who
     * sees only the post, looks at the post, so there it grows downward.
     */
    private fun hold(change: () -> Unit) {
        val seen = if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) emptyList() else state.layoutInfo.visibleItemsInfo
        val ids = talk.rows.mapTo(HashSet<Any>()) { it.id }
        val marks = seen.filter { it.key in ids } + seen.filter { it.key == "sort" || it.key == "foot" }
        change()
        val kept = marks.firstOrNull { place(it.key) >= 0 } ?: return
        val at = place(kept.key)
        // A row at the very top that stays the same row in the list is kept there by the list itself.
        if (kept !== seen.first() || at != kept.index) state.requestScrollToItem(at, -kept.offset)
    }

    private suspend fun put(live: Live, answer: Answer) {
        var fresh = emptyList<Branch>()
        change({
            live.marks.take(fresh)
            if (order == null) order = Order.entries.find { it.name == answer.head.optString("sort").uppercase() }
            closed = answer.head.optBoolean("closed")
            loaded = true
        }) {
            fresh = answer.rows.filterIsInstance<Branch>().distinctBy { it.id }
            val shut = fresh.filter { it is Remark && (it.folded || autoFold && it.mod) && it.id !in folded }
            with(rows = fresh, folded = folded + shut.associate { it.id to true })
        }
    }

    private fun take(app: App, live: Live, more: More) {
        if (taking[more.id] == true) return
        taking[more.id] = true
        val branch = live.scope.launch {
            val answer = live.reader.read("more", "at" to more.at, "post" to id, "form" to JSONObject(more.form))
            taking.remove(more.id)
            if (!answer.good) { app.tell("Couldn’t load more replies"); return@launch }
            var fresh = emptyList<Branch>()
            change({ live.marks.take(fresh) }) {
                val at = rows.indexOfFirst { it.id == more.id }
                // Another load may have put a newer row with the same id here.
                if ((rows.getOrNull(at) as? More)?.at != more.at) return@change null
                val known = rows.mapTo(HashSet()) { it.id }.apply { remove(more.id) }
                fresh = answer.rows.filterIsInstance<Branch>().distinctBy { it.id }.map { if (it is More && it.id in known || it is More && it.id == more.id) it.copy(id = "${it.id}:${more.id}") else it }.filter { known.add(it.id) }
                with(rows = rows.subList(0, at) + fresh + rows.subList(at + 1, rows.size))
            }
        }
        branches += branch
        branch.invokeOnCompletion { branches -= branch }
    }

    /** Replies on their way belong to the rows that were there when they were asked for. */
    private fun drop() {
        branches.toList().forEach { it.cancel() }
        taking.clear()
    }

    override fun close(app: App) { job?.cancel(); drop() }

    override val steady get() = search
    override fun back(app: App): Boolean {
        if (!search) return false
        search = false
        query = ""
        return true
    }

    /** Reads everything again after the reader was on Reddit, where they may have voted or written. */
    fun reload(live: Live) = load(live, true)

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(Unit) {
            if (!initialized) {
                initialized = true
                autoFold = live.data.read("foldMods") != "false"
                if (comment.isEmpty()) order = applet.Order.entries.find { it.name == live.data.read("commentOrder") }
            }
            if (!loaded && !loading) load(live)
        }
        val visible = LocalFront.current.value && app.front && !app.away && !live.account.covered
        // It counts as opened once its title can be read in front with nothing over it. Back only shows it from below, and a
        // later clear is not undone by coming back to it.
        val open by remember { derivedStateOf { app.shows(this@ThreadScreen) } }
        // One thread of comments and a search stand without the post, so nobody has read it there.
        val headed by remember { derivedStateOf { state.layoutInfo.visibleItemsInfo.any { it.key == "post" } } }
        val readable = open && headed && !missing && post?.let { asked || live.marks.of(it.id).known } == true
        LaunchedEffect(readable) {
            if (readable && !noted) post?.let { noted = true; live.scope.launch(start = CoroutineStart.UNDISPATCHED) { live.data.opened(it, live.marks.of(it.id)) } }
        }
        LaunchedEffect(query, authorOnly) {
            val term = query.trim()
            change { if (this.term == term && writer == authorOnly) null else with(term = term, writer = authorOnly) }
        }
        LaunchedEffect(order, visible, failed) {
            if (visible && !failed && order == applet.Order.LIVE && comment.isEmpty()) {
                while (isActive) {
                    delay(30_000)
                    if (!loading && taking.isEmpty() && state.firstVisibleItemIndex < 3) load(live).join()
                }
            }
        }
        LaunchedEffect(post?.waits == true, visible) {
            var left = 20
            while (visible && post?.waits == true && left-- > 0) {
                delay(6_000)
                if (app.visits.top !== this@ThreadScreen || !app.front || app.away || live.account.covered) break
                val found = live.reader.read("post", "id" to id).rows.firstOrNull() as? Post ?: continue
                if (!found.waits) { live.marks.take(listOf(found)); post = found }
            }
        }
        val scope = rememberCoroutineScope()
        val pull = rememberPull(app) { load(live, true).join() }
        val reels = remember { Reels() }
        reels.Watch(app, state)
        val top = topInset()
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).nestedScroll(pull)) {
                CompositionLocalProvider(LocalReels provides reels) {
                    LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(top = top, bottom = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val post = post
                        if (missing) item { Blank("This post isn’t here", "It may have been deleted, or it is in a community you can’t see.", art = Art.STRATA, action = "Go back") { app.back() } }
                        else if (taken) item { Blank(Bare("Reddit doesn’t show this post", post?.removed.orEmpty().trim().trimEnd('.').ifEmpty { "What was here can’t be seen" } + ". The comments may still open.", Art.STRATA, other = "See comments", also = { anyway = true })) }
                        else if (post == null && !failed && comment.isEmpty()) item { Bones(count = 1, pictures = false) }
                        if (search) item("found") {
                            Wide { if (query.isNotBlank()) Eyebrow(counted(talk.shown.size.toLong(), "comment")) else Label("Type a word to find it in the comments that are loaded.", Modifier.padding(16.dp), 15, colors.quiet) }
                        } else if (!taken) {
                            // One thread stands without its post, which is a tap away under All comments.
                            if (comment.isNotEmpty()) { if (!missing) item("single") { Wide { Banner("You’re looking at one thread.", glyph = Icons.Comment, action = "All comments") { app.open(ThreadScreen(id, sub, start = this@ThreadScreen.post)) } } } }
                            else if (post != null) {
                                item("post", "post") { Wide { Head(app, live, post) } }
                                item("sort", "sort") { Wide { Order(app, live, post) } }
                            }
                        }
                        if (!taken && (!search || talk.term.isNotEmpty())) items(talk.shown, { it.row.id }, { it.row.javaClass }) { one ->
                            Box((if (LocalSeen.current.value) Modifier.animateItem(Motion.fade(), Motion.grow(), Motion.press()) else Modifier).widthIn(max = 720.dp).fillMaxWidth()) {
                                when (val row = one.row) {
                                    is Remark -> Comment(app, live, row, one)
                                    is More -> if (row.at.isEmpty()) Link(row, "More replies on Reddit") { app.reveal(address.ifEmpty { "/comments/${id.removePrefix("t3_")}/" }, "Reddit") } else Link(row, if (taking[row.id] == true) "Loading…" else if (row.count > 0) "${row.count} more ${if (row.count == 1) "reply" else "replies"}" else "More replies") { take(app, live, row) }
                                    is Stray -> Link(row, when { row.several -> "Comment with links to different places. See it on Reddit"; row.host.isEmpty() -> "Comment without a link. See it on Reddit"; else -> "Comment with an unclear link. Open ${row.host}" }) { if (row.host.isEmpty()) app.reveal(address.ifEmpty { "/comments/${id.removePrefix("t3_")}/" }, "Reddit") else app.wander(row) }
                                    is Deeper -> Link(row, "Continue this thread") { app.follow(row.path) }
                                }
                            }
                        }
                        if (!taken && (post != null || failed || comment.isNotEmpty() && !missing) && !(search && query.isBlank())) item("foot", "foot") {
                            when {
                                failed -> Failure("The comments didn’t load", "Check your connection, then try again.", open = if (address.isEmpty()) null else ({ app.reveal(address, "Reddit") })) { load(live) }
                                !loaded -> Bones(count = 2, posts = false)
                                talk.shown.isEmpty() && (talk.writer || talk.term.isNotEmpty()) -> Blank("No comments match", "Only comments that are already loaded are searched.", art = Art.STRATA, action = "Show all comments") { authorOnly = false; query = ""; search = false }
                                talk.rows.isEmpty() -> Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 26.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                                    Label("No comments yet", size = 17, weight = FontWeight.Bold)
                                    if (!closed) Label("Say the first thing.", size = 15, color = colors.quiet)
                                }
                            }
                        }
                    }
                }
                PullRing(pull, top)
                // It comes while the end of the post still shows, as long as there is another comment to go to.
                val past by remember { derivedStateOf { state.firstVisibleItemIndex.let { at -> (at > 0 || state.firstVisibleItemScrollOffset > 0) && talk.tops > if (at > above() - 1) 1 else 0 } } }
                if (live.data.read("jump") != "false") {
                    val touch = LocalHapticFeedback.current
                    val shown = past && !search
                    // Out of sight it is built and drawn once the comments are there and nothing moves, so the first scroll only shows it.
                    var built by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        snapshotFlow { open && talk.tops > 1 }.first { it }
                        repeat(2) { withFrameNanos { } }
                        app.visits.rest()
                        built = true
                    }
                    if (shown || built) {
                        val here = animateFloatAsState(if (shown) 1f else 0f, if (shown) Motion.quick() else Motion.press(), label = "next")
                        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp).graphicsLayer {
                            if (here.value == 0f && !shown) aside() else { alpha = here.value; scaleX = .85f + .15f * here.value; scaleY = scaleX }
                        }.leaves { !shown }.size(52.dp).clip(colors.button).background(Brush.verticalGradient(0f to colors.gold[0], .48f to colors.gold[1], 1f to colors.gold[2])).border(1.dp, colors.goldEdge, colors.button)
                            .combinedClickable(role = Role.Button, onClickLabel = "Next top comment", onLongClickLabel = "Previous top comment", onLongClick = { touch.performHapticFeedback(HapticFeedbackType.LongPress); scope.launch { next(-1) } }) { scope.launch { next(1) } }
                            .semantics { contentDescription = "Next top comment" }, Alignment.Center) { Icon(Icons.Down, colors.onChip) }
                    }
                }
            }
            if (!search && !taken) Bar(app, live)
        }
        AnimatedContent(search, transitionSpec = { Motion.swap() }, label = "bar") { on ->
            // The bar on its way out takes nothing any more, and gives the cursor back at once.
            val out = Modifier.leaves { on != search }
            if (on) Row(out.fillMaxWidth().background(colors.bar).ruled().statusBarsPadding().height(BarHeight).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(Icons.Back, "Close search") { back(app) }
                val start = remember(search) { Start() }
                Field(query, { query = it }, "Search comments", Modifier.weight(1f).starts(app, this@ThreadScreen, start, search), one = true, glyph = Icons.Search) {
                    if (query.isNotEmpty()) Tap(Icons.Close, "Clear", tint = colors.quiet, size = 18.dp) { query = "" }
                }
            } else Row(out.fillMaxWidth().background(colors.bar).ruled().statusBarsPadding().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tap(Icons.Back, "Back") { app.back() }
                val post = post
                if (comment.isNotEmpty() || post == null || taken) Label(if (comment.isNotEmpty()) "Single thread" else "Post", Modifier.padding(start = 4.dp).weight(1f).semantics { heading() }, 18, colors.text, FontWeight.Bold, 1)
                else Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = if (post.personal) "Open profile" else "Open community") { app.open(if (post.personal) ProfileScreen(post.author) else CommunityScreen(post.sub)) }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(post.icon, 26.dp, Modifier.padding(end = 9.dp), if (post.personal) post.author else post.sub, square = !post.personal)
                    Label(post.subName, size = 16, weight = FontWeight.Bold, lines = 1)
                }
                if (post != null && !post.personal && comment.isEmpty() && !taken) Tap(Icons.Search, "Search in community") { app.open(SearchScreen("", post.sub)) }
            }
        }
    }

    private fun options(app: App, live: Live) = app.show {
        val post = post
        SheetRow("Fold all replies", Icons.Minus) {
            authorOnly = false
            live.scope.launch { change { with(folded = folded + rows.filter { it is Remark && it.depth == 0 }.associate { it.id to true }) } }
            app.hide()
        }
        if (talk.folded.any { it.value }) SheetRow("Open all replies", Icons.Plus) { live.scope.launch { change { with(folded = folded.mapValues { false }) } }; app.hide() }
        if (post != null && !post.gone) SheetRow(if (authorOnly) "Show everyone’s comments" else "Show only u/${post.author}’s comments", Icons.Person) { authorOnly = !authorOnly; app.hide() }
        val held = live.marks.of(id)
        SheetRow(if (held.followed) "Stop following new comments" else "Follow new comments", if (held.followed) Icons.BellOff else Icons.Bell, detail = THERE) { live.marks.item(id, "follow this", "Follow post") }
        SheetRow("Reload comments", Icons.Reload) { app.hide(); load(live, true) }
        if (address.isNotEmpty()) SheetRow("Open original page", Icons.Globe) { app.reveal(address, "Reddit") }
    }

    @Composable
    private fun Wide(content: @Composable () -> Unit) = Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { content() }

    /** Moves to the next comment that answers the post itself, or back to the one before. */
    private suspend fun next(way: Int) {
        val before = above()
        // The first row under the bar is where the reader is now.
        val now = state.layoutInfo.visibleItemsInfo.firstOrNull { it.offset + it.size > 4 }
        val index = now?.index ?: 0
        val shown = talk.shown
        val tops = shown.indices.filter { shown[it].row.let { row -> row is Remark && row.depth == 0 } }.map { it + before }
        val at = if (way > 0) tops.firstOrNull { it > index } else tops.lastOrNull { it < index || it == index && (now?.offset ?: 0) < -4 }
        if (at != null) state.animateScrollToItem(at) else if (way < 0) state.animateScrollToItem(before - 1)
    }

    /** Folds or opens a comment. One that starts above the screen comes into view, so the reader sees what closed. */
    private fun fold(app: App, id: String, shut: Boolean = true) = app.scope.launch {
        change { with(folded = folded + (id to shut)) }
        val at = place(id)
        if (shut && at in 0..state.firstVisibleItemIndex) state.animateScrollToItem(at)
    }

    @Composable
    private fun Head(app: App, live: Live, post: Post) {
        val held = live.marks.of(id)
        val covered = app.covers(held)
        Column(Modifier.fillMaxWidth().background(colors.card).ruled().padding(top = 4.dp)) {
            PostHead(app, live, post, "", { app.show { PostSheet(app, live, post) } }, detail = true)
            androidx.compose.foundation.text.BasicText(post.title, Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 8.dp).semantics { heading() }, style = style(21, colors.text, FontWeight.Bold, height = 28f))
            Flags(post, held, Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp))
            Taken(post, Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp))
            MediaBox(app, post, held, Modifier.padding(horizontal = 16.dp))
            if (covered) {
                if (post.media == null && !post.bare) Cover(app, held, Modifier.padding(horizontal = 16.dp)) { app.bare[id] = Unit }
            }
            else if (post.body != null) { if (post.body.isNotEmpty()) Prose(post.body, Modifier.padding(horizontal = 16.dp).padding(top = if (post.media != null) 12.dp else 0.dp, bottom = 8.dp), open = app::follow, show = app.lifting()) }
            else if (post.text.isNotEmpty()) Label(post.text, Modifier.padding(horizontal = 16.dp), 16, height = 23f)
            // The rest of the post and its buttons come together, so what the reader is about to press does not move away.
            if (post.body == null && !asked) { Coming(!covered && post.text.isNotEmpty()); return@Column }
            if (!covered && post.body != null && post.cut) Pill("Read the rest on Reddit", Modifier.padding(horizontal = 16.dp), quiet = true) { app.reveal(post.path, "Reddit") }
            if (!covered) post.poll?.let { PollBox(app, live, post, it, Modifier.padding(horizontal = 16.dp)) }
            if (!covered) post.cross?.let { CrossBox(app, live, post, it, Modifier.padding(horizontal = 16.dp)) }
            if (post.ratio > 0 && post.kept == 0L) Label("${(post.ratio * 100).toInt()}% upvoted", Modifier.padding(start = 16.dp, top = 8.dp), 13, colors.quiet)
            PostBar(app, live, post, reply = { if (!closed && !post.locked && !post.archived && post.comments == 0L) answer(app) else app.scope.launch { state.animateScrollToItem(1) } })
        }
    }

    /** Holds the place of what is still being read: the row of buttons, and the rest of the text if there is [more]. */
    @Composable
    private fun Coming(more: Boolean) = Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clearAndSetSemantics { contentDescription = "Loading" }) {
        if (more) for (wide in listOf(.94f, .6f)) Spacer(Modifier.padding(top = 10.dp).fillMaxWidth(wide).height(9.dp).background(colors.fog, RoundedCornerShape(2.dp)))
        Box(Modifier.height(60.dp), Alignment.CenterStart) { Spacer(Modifier.fillMaxWidth(.5f).height(42.dp).background(colors.fog, colors.button)) }
    }

    @Composable
    private fun Order(app: App, live: Live, post: Post) = Column {
        Row(Modifier.fillMaxWidth().background(colors.unread).ruled().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val now = order ?: applet.Order.CONFIDENCE
            Chip(now.label, glyph = Icons.Sort, more = true) {
                app.show { SheetTitle("Sort comments"); for (one in applet.Order.entries) SheetChoice(one.label, one == now, detail = one.detail) { app.hide(); if (order != one) { order = one; loaded = false; live.scope.launch { change { with(rows = emptyList()) }; load(live) } } } }
            }
            Spacer(Modifier.weight(1f))
            Tap(Icons.Search, "Search comments", tint = colors.quiet) { authorOnly = false; search = true }
            Tap(Icons.Dots, "Thread options", tint = colors.quiet) { options(app, live) }
        }
        if (authorOnly) Banner("Only u/${post.author}’s comments", glyph = Icons.Person, action = "Show all") { authorOnly = false }
        if (order == applet.Order.LIVE) Row(Modifier.fillMaxWidth().background(colors.unread).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(9.dp).background(colors.danger, CircleShape))
            Label("Live · refreshes every 30 seconds while you’re at the top", Modifier.padding(start = 8.dp), 14, weight = FontWeight.Bold)
        }
    }

    private val Branch.level get() = depth.coerceAtMost(6)
    private val Branch.inset get() = 16 + level * 16

    @Composable
    private fun Modifier.rails(row: Branch): Modifier {
        val line = colors.edge
        val top = colors.line
        return drawBehind {
            if (row.depth == 0) drawRect(top, Offset.Zero, Size(size.width, 1.dp.toPx()))
            repeat(row.level) { drawRect(line, Offset((16 + it * 16).dp.toPx(), 0f), Size(1.dp.toPx(), size.height)) }
        }
    }

    @Composable
    private fun Link(row: Branch, text: String, act: () -> Unit) =
        Row(Modifier.fillMaxWidth().background(colors.card).rails(row).clickable(role = Role.Button, onClick = act).padding(start = (row.inset + if (row.depth > 0) 2 else 0).dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Down, colors.accent, Modifier.padding(end = 6.dp), 16.dp)
            Label(text, size = 14, color = colors.accent, weight = FontWeight.Bold)
        }

    private fun answer(app: App) { post?.let { app.member("comment") { app.open(ReplyScreen(id, id, it.path, sub, it.title, it.author)) } } }

    @OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
    @Composable
    private fun Comment(app: App, live: Live, row: Remark, one: Shown) {
        val held = live.marks.of(row.id)
        val flat = one.flat
        val shut = one.shut
        val under = one.under
        val gone = row.gone || held.gone
        val still = row.locked || post?.locked == true || post?.archived == true
        val touch = LocalHapticFeedback.current
        val menu = { touch.performHapticFeedback(HapticFeedbackType.LongPress); app.show { RemarkSheet(app, live, row, sub, id, shut) { fold(app, row.id, !shut) } } }
        val turn: () -> Unit = { fold(app, row.id, !shut) }
        val reply = { if (gone || still) app.tell("Replies are closed") else app.member("reply") { app.open(ReplyScreen(row.id, id, row.path, sub, glance(row.body), row.author)) } }
        val lit = comment.isNotEmpty() && row.id.removePrefix("t1_") == comment.removePrefix("t1_")
        val start = if (flat) 16 else row.inset + if (row.depth > 0) 2 else 0
        Swipes(app, live, row.id, { swipe -> when (swipe) {
            Swipe.UPVOTE -> app.vote(live, row.id, 1, post?.archived == true)
            Swipe.DOWNVOTE -> app.vote(live, row.id, -1, post?.archived == true)
            Swipe.SAVE -> app.save(live, row.id)
            Swipe.REPLY -> reply()
            Swipe.OFF -> Unit
        } }) {
            Box {
                Column(Modifier.fillMaxWidth().background(if (lit) colors.unread else colors.card).then(if (flat) Modifier.ruled() else Modifier.rails(row)).padding(top = 8.dp)) {
                    Row(Modifier.fillMaxWidth().combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = if (shut) "Open thread" else "Fold thread", onLongClickLabel = "Comment options", onLongClick = menu, onClick = { if (flat) app.follow(row.path) else turn() })
                        .semantics { if (!flat) stateDescription = if (shut) "Folded" else "Open" }.padding(start = start.dp, end = 16.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (gone) Icon(Icons.PersonOff, colors.quiet, Modifier.padding(end = 7.dp), 20.dp)
                        else {
                            val spot = rememberSpot()
                            Avatar(row.avatar, 24.dp, Modifier.padding(end = 7.dp).spot(spot).clip(CircleShape).clickable(onClickLabel = "Open profile") { app.open(ProfileScreen(row.author, from = spot.rect)) }, row.author)
                        }
                        val large = largeText
                        val name: @Composable (Modifier) -> Unit = {
                            Label(if (gone) "[deleted]" else row.author, it, 14, if (gone) colors.quiet else if (row.author == live.account.self?.name) colors.accent else colors.text, FontWeight.Bold, if (large) 3 else 1)
                        }
                        val tags: @Composable (Modifier) -> Unit = {
                            if (row.op) Mini("OP", colors.down)
                            if (row.mod) Mini("MOD", colors.accent)
                            if (row.admin) Mini("Admin", colors.danger)
                            if (row.flair.isNotEmpty() && !gone) Label(row.flair, it.padding(start = 6.dp).background(colors.field, RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp), 12, weight = FontWeight.Medium, lines = 1)
                            if (row.pinned) Icon(Icons.Pin, colors.quiet, Modifier.padding(start = 6.dp), 14.dp, "Pinned")
                            if (row.locked) Icon(Icons.Lock, colors.quiet, Modifier.padding(start = 6.dp), 14.dp, "Locked")
                            Label("· ${ago(row.at)}" + if (row.edited) " · edited" else "", Modifier.padding(start = 6.dp), 13, colors.quiet, lines = 1)
                        }
                        // Large text gives the name its own line, and what stands beside it goes below.
                        if (large) Column(Modifier.weight(1f)) { name(Modifier); FlowRow(verticalArrangement = Arrangement.Center) { tags(Modifier) } }
                        else { name(Modifier.weight(1f, false)); tags(Modifier.weight(1f, false)) }
                    }
                    // A folded comment keeps its first words, so one that Reddit folds itself is not a mystery.
                    val brief: @Composable () -> Unit = {
                        val first = if (gone) "" else one.first
                        val low = row.folded && !row.mod && held.score < -5
                        Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open thread", onClick = turn).padding(start = (start + if (row.depth > 0) 31 else 31).dp, end = 16.dp, bottom = 10.dp)) {
                            Label(listOfNotNull(if (first.isEmpty()) null else "“$first”", if (under > 0) "$under ${if (under == 1) "reply" else "replies"} folded" else null).joinToString(" · ").ifEmpty { "Folded" }, size = 14, color = colors.quiet, lines = 2)
                            if (low) Label("Show anyway", Modifier.padding(top = 6.dp), 14, colors.accent, FontWeight.Bold)
                        }
                    }
                    val whole: @Composable () -> Unit = {
                        Column(Modifier.fillMaxWidth().padding(start = start.dp)) {
                            val find = if (search) query.trim() else ""
                            when {
                                held.gone -> Label("Comment deleted by its author.", Modifier.padding(bottom = 12.dp), 15, colors.quiet)
                                row.gone && row.body.isEmpty() -> Label("This comment is no longer here.", Modifier.padding(bottom = 12.dp), 15, colors.quiet)
                                else -> Prose(row.body, Modifier.padding(end = 16.dp, bottom = if (gone) 12.dp else 0.dp), 15, if (gone) colors.quiet else colors.text, find, app::follow, app.lifting())
                            }
                            if (row.cut) TextButton("Read the rest on Reddit") { app.reveal(row.path, "Reddit") }
                            if (!gone) Row(Modifier.fillMaxWidth().padding(end = 12.dp), Arrangement.End, Alignment.CenterVertically) {
                                Tap(Icons.Dots, "Comment options", tint = colors.quiet, size = 20.dp, action = menu)
                                if (!still) Row(Modifier.clip(colors.button).clickable(role = Role.Button, onClick = reply).heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Reply, colors.text, Modifier.padding(end = 6.dp), 17.dp)
                                    Label("Reply", size = 14, weight = FontWeight.Bold)
                                }
                                Votes(held, row.hidden, { app.vote(live, row.id, it, post?.archived == true) }, height = 36.dp, shut = post?.archived == true)
                            }
                        }
                    }
                    // Only a comment that was folded or opened here needs something to move. The rest are built without it.
                    val began = remember { shut }
                    var moves by remember { mutableStateOf(false) }
                    if (shut != began) moves = true
                    if (!moves) { if (shut) brief() else whole() }
                    else {
                        AnimatedVisibility(remember { MutableTransitionState(began) }.apply { targetState = shut }, enter = Motion.unfold(), exit = Motion.fold()) { brief() }
                        AnimatedVisibility(remember { MutableTransitionState(!began) }.apply { targetState = !shut }, enter = Motion.unfold(), exit = Motion.fold()) { whole() }
                    }
                }
                // Each line at the side belongs to one comment above, and a tap on it folds that one.
                if (row.depth > 0 && !flat) Spacer(Modifier.matchParentSize().padding(end = 0.dp).wrapContentWidth(Alignment.Start).width(row.inset.dp).pointerInput(row.id, row.depth) {
                    detectTapGestures { at ->
                        val level = ((at.x - 8.dp.toPx()) / 16.dp.toPx()).toInt().coerceIn(0, row.level - 1)
                        val parents = talk.parents
                        var above = parents[row.parent]
                        while (above != null && above.depth > level && parents[above.parent] != null) above = parents[above.parent]
                        above?.let { fold(app, it.id) }
                    }
                }.semantics { contentDescription = "Fold the thread above"; role = Role.Button; onClick { talk.parents[row.parent]?.let { fold(app, it.id) }; true } })
            }
        }
    }

    @Composable
    private fun Mini(text: String, fill: Color) =
        Label(text, Modifier.padding(start = 6.dp).background(fill, RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp), 11, colors.page, FontWeight.Bold, 1)

    @Composable
    private fun Bar(app: App, live: Live) {
        val post = post ?: return
        val shut = when { post.locked -> "Moderators have locked this post. No new comments."; post.archived || closed -> "This post is archived. No new comments."; else -> null }
        val edge = colors.line
        Row(Modifier.fillMaxWidth().background(colors.page).drawBehind { drawRect(edge, size = Size(size.width, 1.dp.toPx())) }.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 44.dp)
            .then(if (shut != null) Modifier else Modifier.clip(colors.box).background(colors.card).border(1.dp, colors.edge, colors.box).clickable(role = Role.Button) { answer(app) }.padding(horizontal = 12.dp)), verticalAlignment = Alignment.CenterVertically) {
            if (shut != null) Icon(Icons.Lock, colors.quiet, Modifier.padding(end = 9.dp), 19.dp)
            else Avatar(live.mine.picture, 26.dp, Modifier.padding(end = 10.dp), live.account.self?.name.orEmpty())
            Label(shut ?: "Add a comment", size = 15, color = colors.quiet)
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

/** One line of a thread. A comment that is [shut] tells how many rows are [under] it and how it begins. A [flat] one stands alone, without its thread. */
@Immutable
private class Shown(val row: Branch, val under: Int = 0, val shut: Boolean = false, val first: String = "", val flat: Boolean = false)

/** The comments of a thread, what the reader folded and looks for in them, and the lines that makes. It never changes, so it can be made on any thread. */
@Immutable
private class Talk(val rows: List<Branch> = emptyList(), val folded: Map<String, Boolean> = emptyMap(), val term: String = "", val writer: Boolean = false) {
    val parents = rows.filterIsInstance<Remark>().associateBy { it.id }
    val shown = if (term.isNotEmpty() || writer) found() else open()
    /** How many of the lines answer the post itself. */
    val tops = shown.count { it.row is Remark && it.row.depth == 0 }

    fun with(rows: List<Branch> = this.rows, folded: Map<String, Boolean> = this.folded, term: String = this.term, writer: Boolean = this.writer) = Talk(rows, folded, term, writer)

    private fun found() = rows.filter { row ->
        row is Remark && !row.gone && (!writer || row.op) && (term.isEmpty() || row.author.contains(term, true) || glance(row.body).contains(term, true))
    }.map { Shown(it, flat = true) }

    /** The rows that are not inside a folded comment. */
    private fun open(): List<Shown> {
        val list = ArrayList<Shown>(rows.size)
        var skip = Int.MAX_VALUE
        rows.forEachIndexed { index, row ->
            if (row.depth > skip) return@forEachIndexed
            skip = Int.MAX_VALUE
            if (row !is Remark || row.id !in folded) { list += Shown(row); return@forEachIndexed }
            // One that opened again keeps its first words too, for while it still unfolds.
            val first = glance(row.body).replace('\n', ' ').let { if (it.length > 90) it.take(90).ending() else it }
            val shut = folded[row.id] == true
            var under = 0
            if (shut) skip = row.depth
            var at = index + 1
            while (at < rows.size && rows[at].depth > row.depth) { rows[at].let { under += if (it is More) it.count.coerceAtLeast(1) else 1 }; at++ }
            list += Shown(row, under, shut, first)
        }
        return list
    }
}

/** Lets the pictures and videos inside a text open on the whole screen, each growing from its place. */
fun App.lifting(): Modifier.(Block) -> Modifier = { block ->
    val film = block.type == "film"
    lifts(this@lifting, "${block.url}/0", if (film) "Open video" else "Open picture", if (film) Role.Button else Role.Image) { from ->
        open(if (film) ViewerScreen(video = Video(block.poster, emptyList(), block.url, "", block.ratio, 0, false), from = from)
        else ViewerScreen(listOf(Still(block.url, block.poster, block.url, (block.ratio * 1000).toInt(), if (block.ratio > 0) 1000 else 0, block.words.text)), from = from))
    }
}

@Composable
private fun RemarkSheet(app: App, live: Live, row: Remark, sub: String, postId: String, shut: Boolean, fold: () -> Unit) {
    val held = live.marks.of(row.id)
    fun act(run: () -> Unit) { app.hide(); run() }
    val own = row.author == live.account.self?.name
    SheetTitle(if (own) "Your comment" else "u/${row.author}")
    if (own) {
        SheetRow("Edit", Icons.Edit) { act { app.open(EditScreen(row.id, sub, row.path, row.body, row.cut, postId)) } }
        SheetRow(if (held.replies) "Turn off reply notifications" else "Turn on reply notifications", if (held.replies) Icons.BellOff else Icons.Bell, detail = THERE) { live.marks.item(row.id, "change this", "Reply notifications") }
    }
    SheetRow("Share", Icons.Share) { act { app.share(row.path) } }
    SheetRow(if (held.saved) "Remove from saved" else "Save", if (held.saved) Icons.BookmarkFill else Icons.Bookmark, detail = THERE) { app.save(live, row.id) }
    SheetRow("Copy text", Icons.Copy) { act { app.copy(plain(row.body), "Text") } }
    SheetRow("Copy link", Icons.Link) { act { app.copy(Site.ORIGIN + row.path, "Link") } }
    SheetRow(if (shut) "Open thread" else "Fold thread", if (shut) Icons.Plus else Icons.Minus) { act(fold) }
    if (own) SheetRow("Delete", Icons.Trash, colors.danger, THERE) { live.marks.item(row.id, "delete this", "Delete comment") }
    else {
        SheetRow(if (held.followed) "Stop following replies" else "Follow replies", if (held.followed) Icons.BellOff else Icons.Bell, detail = THERE) { live.marks.item(row.id, "follow this", "Follow comment") }
        SheetRow("See profile", Icons.Person) { app.open(ProfileScreen(row.author)) }
        SheetRow("Report on Reddit", Icons.Flag, colors.danger) { app.reveal(row.path, "Report this comment") }
    }
}

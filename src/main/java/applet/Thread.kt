package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONObject

enum class Order(val label: String) { CONFIDENCE("Best"), TOP("Top"), NEW("New"), CONTROVERSIAL("Controversial"), OLD("Old"), QA("Q&A"), LIVE("Live") }

/** A post with its conversation. [comment] shows only one comment and what is under it. */
class ThreadScreen(val id: String, sub: String = "", private val comment: String = "", start: Post? = null) : Screen {
    override val key = "thread:$id:$comment"
    override val address get() = post?.path.orEmpty()
    override val bare = true

    private var sub by mutableStateOf(sub)
    private var post by mutableStateOf(start)
    private val rows = mutableStateListOf<Branch>()
    private val folded = mutableStateMapOf<String, Boolean>()
    private val taking = mutableStateMapOf<String, Boolean>()
    private var search by mutableStateOf(false)
    private var query by mutableStateOf("")
    private var authorOnly by mutableStateOf(false)
    private var autoFold by mutableStateOf(false)
    private var initialized = false
    private var order by mutableStateOf<Order?>(null)
    private var loading by mutableStateOf(false)
    private var loaded by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var missing by mutableStateOf(false)
    private var closed by mutableStateOf(false)
    private var job: Job? = null
    private val branches = mutableSetOf<Job>()
    private val state = LazyListState()

    private val parents by derivedStateOf { rows.filterIsInstance<Remark>().associateBy { it.id } }
    private class Shown(val row: Branch, val under: Int)

    /** The rows that are not inside a folded comment. */
    private val shown by derivedStateOf {
        val term = query.trim()
        if (term.isNotEmpty() || authorOnly) {
            return@derivedStateOf rows.filterIsInstance<Remark>().filter { row ->
                !row.gone && (!authorOnly || row.op) &&
                    (term.isEmpty() || row.author.contains(term, true) || glance(row.body).contains(term, true))
            }.map { Shown(it, 0) }
        }
        val list = ArrayList<Shown>(rows.size)
        var skip = Int.MAX_VALUE
        rows.forEachIndexed { index, row ->
            if (row.depth > skip) return@forEachIndexed
            skip = Int.MAX_VALUE
            var under = 0
            if (row is Remark && folded[row.id] == true) {
                skip = row.depth
                var at = index + 1
                while (at < rows.size && rows[at].depth > row.depth) { rows[at].let { under += if (it is More) it.count.coerceAtLeast(1) else 1 }; at++ }
            }
            list += Shown(row, under)
        }
        list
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
                        if (post?.body != null && !again) return@async true
                        val answer = live.reader.read("post", "id" to id)
                        val found = answer.rows.firstOrNull() as? Post
                        if (found != null) { live.marks.take(listOf(found)); post = found; sub = found.sub } else if (post == null) { if (answer.good || answer.status == "gate") missing = true else failed = true }
                        found != null
                    }
                    if (sub.isEmpty()) whole.await()
                    if (sub.isEmpty()) return@coroutineScope
                    val answer = live.reader.read("thread", "at" to if (comment.isEmpty()) Site.thread(sub, id, order?.name.orEmpty()) else Site.branch(sub, id, comment)) { if (!loaded || again) put(live, it) }
                    if (answer.good) put(live, answer) else if (answer.status == "gate" || answer.code == 404) {
                        if (post == null) missing = true else failed = true
                    } else failed = true
                }
            } finally { loading = false }
        }.also { job = it }
    }

    private fun put(live: Live, answer: Answer) = Snapshot.withMutableSnapshot {
        val fresh = answer.rows.filterIsInstance<Branch>().distinctBy { it.id }
        live.marks.take(fresh)
        for (row in fresh) if (row is Remark && (row.folded || autoFold && row.mod) && row.id !in folded) folded[row.id] = true
        rows.clear()
        rows += fresh
        if (order == null) order = Order.entries.find { it.name == answer.head.optString("sort").uppercase() }
        closed = answer.head.optBoolean("closed")
        loaded = true
    }

    private fun take(app: App, live: Live, more: More) {
        if (taking[more.id] == true) return
        taking[more.id] = true
        val branch = live.scope.launch {
            val answer = live.reader.read("more", "at" to more.at, "form" to JSONObject(more.form))
            taking.remove(more.id)
            if (!answer.good) { app.tell("Couldn’t load more replies"); return@launch }
            Snapshot.withMutableSnapshot {
                val at = rows.indexOfFirst { it.id == more.id }
                // Another load may have put a newer row with the same id here.
                if ((rows.getOrNull(at) as? More)?.at != more.at) return@withMutableSnapshot
                rows.removeAt(at)
                val known = rows.mapTo(HashSet()) { it.id }
                val fresh = answer.rows.filterIsInstance<Branch>().distinctBy { it.id }.map { if (it is More && it.id in known || it is More && it.id == more.id) it.copy(id = "${it.id}:${more.id}") else it }.filter { known.add(it.id) }
                live.marks.take(fresh)
                rows.addAll(at, fresh)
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

    /** Puts what the reader just wrote under what it answers. */
    fun added(remark: Remark) {
        val at = rows.indexOfFirst { it.id == remark.parent }
        val depth = if (at < 0) 0 else rows[at].depth + 1
        if (rows.any { it.id == remark.id }) return
        rows.add(at + 1, remark.copy(depth = depth))
        post = post?.let { it.copy(comments = it.comments + 1) }
        folded.remove(remark.parent)
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(Unit) {
            app.seen[id] = Unit
            if (!initialized) {
                initialized = true
                autoFold = live.data.read("foldMods") == "true"
                if (comment.isEmpty()) order = applet.Order.entries.find { it.name == live.data.read("commentOrder") }
            }
            if (!loaded && !loading) load(live)
        }
        LaunchedEffect(post?.id, live.account.covered) {
            if (!live.account.covered) post?.let(live.data::opened)
        }
        val visible = LocalFront.current && app.front && !app.away && !live.account.covered
        LaunchedEffect(order, visible, failed) {
            if (visible && !failed && order == applet.Order.LIVE && comment.isEmpty()) {
                while (isActive) {
                    delay(30_000)
                    if (!loading && taking.isEmpty() && state.firstVisibleItemIndex < 3) load(live).join()
                }
            }
        }
        LaunchedEffect(post?.waits == true) {
            var left = 20
            while (post?.waits == true && left-- > 0) {
                delay(6_000)
                val found = live.reader.read("post", "id" to id).rows.firstOrNull() as? Post ?: continue
                if (!found.waits) { live.marks.take(listOf(found)); post = found }
            }
        }
        val scope = rememberCoroutineScope()
        val pull = remember { Pull(scope) { load(live, true).join() } }
        val reels = remember { Reels() }
        reels.Watch(app, state)
        val top = topInset()
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).nestedScroll(pull)) {
                CompositionLocalProvider(LocalReels provides reels) {
                    LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(top = top, bottom = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val post = post
                        if (missing) item { Blank("This post isn’t here", "It may have been deleted, or it is in a community you can’t see.") }
                        else if (post == null && !failed) item { Bones(count = 1) }
                        post?.let { item("post", "post") { Wide { Head(app, live, it) } } }
                        if (post != null) item("sort", "sort") { Wide { Order(app, live, post) } }
                        items(shown, { it.row.id }, { it.row.javaClass }) { one ->
                            Wide {
                                when (val row = one.row) {
                                    is Remark -> Comment(app, live, row, one.under)
                                    is More -> Link(row, if (taking[row.id] == true) "Loading…" else if (row.count > 0) "${row.count} more ${if (row.count == 1) "reply" else "replies"}" else "More replies") { take(app, live, row) }
                                    is Deeper -> Link(row, "Continue this thread") { app.follow(row.path) }
                                }
                            }
                        }
                        if (post != null || failed) item("foot", "foot") {
                            when {
                                failed -> Blank("Couldn’t load the comments", "Check the connection, then try again.", action = "Try again") { load(live) }
                                !loaded -> Bones(count = 4, pictures = false)
                                shown.isEmpty() && (authorOnly || query.isNotBlank()) -> Blank("No matching comments", "Search covers loaded comments. Clear the filters to load more.", action = "Clear filters") { authorOnly = false; query = ""; search = false }
                                rows.isEmpty() -> Blank("No comments yet", if (closed) "" else "Be the first to say something.")
                            }
                        }
                    }
                }
                PullRing(pull, top)
                val many by remember { derivedStateOf { shown.count { it.row.depth == 0 && it.row is Remark } > 1 } }
                // It must not cover the choice of order.
                val clear by remember { derivedStateOf { state.layoutInfo.run { visibleItemsInfo.none { it.key == "sort" && it.offset + it.size > viewportEndOffset - afterContentPadding * 5 / 4 } } } }
                if (many && clear && live.data.read("jump") != "false") Box(Modifier.align(Alignment.BottomEnd).padding(12.dp).shadow(4.dp, CircleShape).background(colors.card, CircleShape)) {
                    Tap(Icons.NextRoot, "Next comment", tint = colors.strong) { scope.launch { next() } }
                }
            }
            Bar(app)
        }
        Column(Modifier.background(colors.card)) {
            TopBar(app, post?.subName.orEmpty()) {
                Tap(Icons.Search, "Search comments") {
                    search = !search
                    if (!search) query = ""
                    scope.launch { if (post != null) state.scrollToItem(1) }
                }
                Tap(Icons.Dots, "Discussion options") { app.show {
                    SheetTitle("Discussion")
                    SheetRow(if (authorOnly) "Show all authors" else "Post author only", Icons.Person) {
                        authorOnly = !authorOnly
                        app.hide()
                        scope.launch { if (post != null) state.scrollToItem(1) }
                    }
                    SheetRow("Fold all threads", Icons.Down) {
                        query = ""; search = false; authorOnly = false
                        rows.filterIsInstance<Remark>().filter { it.depth == 0 }.forEach { folded[it.id] = true }
                        app.hide()
                    }
                    SheetRow("Expand all threads", Icons.Up) { folded.clear(); app.hide() }
                    SheetRow("Reload comments") { app.hide(); load(live, true) }
                    if (address.isNotEmpty()) SheetRow("Open on Reddit", Icons.Globe) { app.reveal(address, "Reddit") }
                } }
            }
            Divider()
        }
    }

    @Composable
    private fun Wide(content: @Composable () -> Unit) = Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { content() }

    /** Moves to the next comment that answers the post itself. */
    private suspend fun next() {
        val before = if (post == null) 0 else 2
        val inset = state.layoutInfo.beforeContentPadding
        // The first row under the bar is where the reader is now.
        val now = state.layoutInfo.visibleItemsInfo.firstOrNull { it.offset + it.size > 4 }?.index ?: 0
        val at = shown.withIndex().firstOrNull { (index, one) -> index + before > now && one.row.depth == 0 }?.index ?: return
        if (inset >= 0) state.animateScrollToItem(at + before)
    }

    @Composable
    private fun Head(app: App, live: Live, post: Post) {
        val held = live.marks.of(id)
        val covered = held.spoiler && !app.bare.containsKey(id)
        Column(Modifier.fillMaxWidth().background(colors.card).padding(top = 8.dp, bottom = 4.dp)) {
            PostHead(app, live, post, "", { app.show { PostSheet(app, live, post) } }, detail = true)
            Flags(post, held, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            androidx.compose.foundation.text.BasicText(post.title, Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp).semantics { heading() }, style = style(23, colors.text, FontWeight.SemiBold, height = 30f))
            if (post.removed.isNotEmpty()) Label(post.removed, Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp), 15, colors.danger)
            MediaBox(app, post, held, Modifier.padding(horizontal = 16.dp))
            val edited = held.edited
            if (covered && post.media == null && (post.text.isNotEmpty() || !post.body.isNullOrEmpty())) Pill("Show spoiler", Modifier.padding(horizontal = 16.dp), quiet = true) { app.bare[id] = Unit }
            else if (edited != null) Prose(paragraphs(edited), Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), open = app::follow, show = { app.show(it) })
            else if (post.body != null) { if (post.body.isNotEmpty()) Prose(post.body, Modifier.padding(horizontal = 16.dp).padding(top = if (post.media != null) 12.dp else 0.dp, bottom = 8.dp), open = app::follow, show = { app.show(it) }) }
            else if (post.text.isNotEmpty()) Label(post.text, Modifier.padding(horizontal = 16.dp), 16, height = 23f)
            if (post.body != null && post.cut) Pill("Read the rest on Reddit", Modifier.padding(horizontal = 16.dp), quiet = true) { app.reveal(post.path, "Reddit") }
            post.poll?.let { PollBox(app, live, post, it, Modifier.padding(horizontal = 16.dp)) }
            post.cross?.let { CrossBox(app, it, Modifier.padding(horizontal = 16.dp)) }
            if (post.ratio > 0) Label("${(post.ratio * 100).toInt()}% upvoted", Modifier.padding(start = 16.dp, top = 8.dp), 13, colors.quiet)
            PostBar(app, live, post) { app.scope.launch { state.animateScrollToItem(1) } }
        }
    }

    @Composable
    private fun Order(app: App, live: Live, post: Post) = Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(counted(post.comments, "comment"), Modifier.weight(1f).semantics { heading() }, 15, colors.text, FontWeight.Bold)
            if (comment.isEmpty()) Chip((order ?: applet.Order.CONFIDENCE).label, glyph = Icons.Sort, more = true) {
                app.show { SheetTitle("Sort comments by"); for (one in applet.Order.entries) SheetChoice(one.label, one == (order ?: applet.Order.CONFIDENCE)) { app.hide(); if (order != one) { order = one; rows.clear(); loaded = false; load(live) } } }
            }
        }
        if (search) Field(query, { query = it }, "Search loaded comments", Modifier.fillMaxWidth().padding(horizontal = 16.dp), one = true) {
            Tap(Icons.Close, "Close search") { query = ""; search = false }
        }
        if (authorOnly || query.isNotBlank()) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("${shown.size} " + (if (shown.size == 1) "match" else "matches") + if (authorOnly) " · Post author" else "", Modifier.weight(1f), 14)
            Pill("Clear filters", quiet = true) { authorOnly = false; query = ""; search = false }
        }
        if (order == applet.Order.LIVE) Label("Checks for new comments every 30 seconds near the top.", Modifier.padding(16.dp), 14, colors.quiet)
        if (comment.isNotEmpty()) Row(Modifier.fillMaxWidth().background(colors.unread).clickable(role = Role.Button) { app.open(ThreadScreen(id, sub, start = this@ThreadScreen.post)) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("You’re seeing one conversation", Modifier.weight(1f), 14); Label("View all comments", size = 14, color = colors.strong, weight = FontWeight.Bold)
        }
    }

    private val Branch.inset get() = 16 + depth.coerceAtMost(6) * 12

    @Composable
    private fun Modifier.rails(row: Branch): Modifier {
        val line = colors.line
        return drawBehind { repeat(row.depth.coerceAtMost(6)) { drawRect(line, Offset((16 + it * 12).dp.toPx(), 0f), Size(1.5.dp.toPx(), size.height)) } }
    }

    @Composable
    private fun Link(row: Branch, text: String, act: () -> Unit) =
        Row(Modifier.fillMaxWidth().background(colors.card).rails(row).clickable(role = Role.Button, onClick = act).padding(start = row.inset.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Down, colors.strong, Modifier.padding(end = 8.dp), 16.dp)
            Label(text, size = 14, color = colors.strong, weight = FontWeight.SemiBold)
        }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Comment(app: App, live: Live, row: Remark, under: Int) {
        val held = live.marks.of(row.id)
        val shut = folded[row.id] == true && query.isBlank() && !authorOnly
        val gone = row.gone || held.gone
        val menu = { app.show { RemarkSheet(app, live, row, sub) } }
        val fold = { if (shut) folded[row.id] = false else folded[row.id] = true }
        val reply = { if (gone || row.locked || post?.locked == true || post?.archived == true) app.tell("Replies are closed") else app.member("reply") { app.open(ReplyScreen(row.id, id, row.path, sub, glance(row.body), row.author)) } }
        Column(Modifier.fillMaxWidth()) {
            if (row.depth > 0 && (authorOnly || query.isNotBlank() || row.parent !in parents)) {
                Line("View conversation", glyph = Icons.Reply) { app.follow(row.path) }
            }
            if (row.depth == 0) Spacer(Modifier.height(8.dp))
            Swipes(app, { live.marks.vote(row.id, sub, 1) }, reply, { live.marks.save(row.id, sub) }) {
                Box {
                Column(Modifier.fillMaxWidth().background(if (comment.isNotEmpty() && row.id.removePrefix("t1_") == comment.removePrefix("t1_")) colors.unread else colors.card).rails(row)
                    .combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "More options", onLongClick = menu, onClick = fold).semantics { stateDescription = if (shut) "Collapsed" else "Expanded" }.padding(start = row.inset.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(top = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(if (gone) "" else row.avatar, 24.dp, Modifier.padding(end = 8.dp).clip(CircleShape).clickable(enabled = !gone, onClickLabel = "Open profile") { app.open(ProfileScreen(row.author)) }, if (gone) "" else row.author)
                        Label(if (gone) "[deleted]" else row.author, Modifier.weight(1f, false), 13, if (row.author == live.account.self?.name) colors.accent else colors.text, FontWeight.SemiBold, 1)
                        if (row.op) Mini("OP", colors.accent, colors.onAccent)
                        if (row.mod) Mini("Mod", colors.chip, colors.onChip)
                        if (row.admin) Mini("Admin", colors.danger, colors.page)
                        if (row.pinned) Icon(Icons.Pin, colors.quiet, Modifier.padding(start = 6.dp), 14.dp, "Pinned")
                        if (row.locked) Icon(Icons.Lock, colors.quiet, Modifier.padding(start = 6.dp), 14.dp, "Locked")
                        Label(" · ${ago(row.at)}" + (if (row.edited || held.edited != null) " · edited" else "") + if (shut && under > 0) " · $under hidden" else "", size = 13, color = colors.quiet, lines = 1)
                        // A folded comment keeps its first words, so one that Reddit folds itself is not a mystery.
                        if (shut && !gone) Label(" · " + glance(row.body).take(120).replace('\n', ' '), Modifier.weight(1f), 13, colors.quiet, lines = 1)
                    }
                    if (!shut) {
                        if (row.flair.isNotEmpty()) Label(row.flair, Modifier.padding(bottom = 4.dp, end = 16.dp), 12, colors.quiet, lines = 1)
                        when {
                            held.gone -> Label("You deleted this comment", Modifier.padding(bottom = 12.dp), 15, colors.quiet)
                            held.edited != null -> Prose(remember(held.edited) { paragraphs(held.edited.orEmpty()) }, Modifier.padding(end = 16.dp), 15, open = app::follow, show = { app.show(it) })
                            else -> Prose(row.body, Modifier.padding(end = 16.dp, bottom = if (gone) 12.dp else 0.dp), 15, open = app::follow, show = { app.show(it) })
                        }
                        if (row.cut) Pill("Read the rest on Reddit", quiet = true) { app.reveal(row.path, "Reddit") }
                        if (!gone) Row(Modifier.fillMaxWidth().padding(end = 4.dp), Arrangement.End, Alignment.CenterVertically) {
                            if (held.waiting > 0) Spacer(Modifier.size(6.dp).background(colors.quiet, CircleShape).semantics { contentDescription = "Waiting for Reddit" })
                            Tap(Icons.Dots, "More options", tint = colors.quiet, size = 20.dp, action = menu)
                            if (!row.locked && post?.locked != true && post?.archived != true) Tap(Icons.Reply, "Reply", tint = colors.quiet, size = 20.dp, action = reply)
                            Votes(held, row.hidden, { live.marks.vote(row.id, sub, it) })
                        }
                    }
                }
                if (row.depth > 0 && !authorOnly && query.isBlank()) {
                    val parent = parents[row.parent]
                    if (parent != null) Box(Modifier.matchParentSize()) {
                        Spacer(Modifier.width((row.inset - 2).dp).fillMaxHeight().clickable(
                            role = Role.Button, onClickLabel = "Collapse parent branch"
                        ) { folded[parent.id] = true }.semantics { contentDescription = "Collapse parent branch" })
                    }
                }
                }
            }
        }
    }

    @Composable
    private fun Mini(text: String, fill: androidx.compose.ui.graphics.Color, ink: androidx.compose.ui.graphics.Color) =
        Label(text, Modifier.padding(start = 6.dp).background(fill, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp), 11, ink, FontWeight.Bold, 1)

    @Composable
    private fun Bar(app: App) = Column(Modifier.fillMaxWidth().background(colors.card)) {
        Divider()
        val post = post
        val shut = when { post == null -> ""; post.locked -> "Comments are locked"; post.archived -> "This post is archived"; else -> null }
        Box(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(colors.field)
            .clickable(enabled = shut == null, role = Role.Button) { app.member("comment") { app.open(ReplyScreen(id, id, post!!.path, sub, post.title)) } }.padding(horizontal = 16.dp), Alignment.CenterStart) {
            Label(shut ?: "Add a comment", size = 15, color = colors.quiet)
        }
    }

    override suspend fun top(app: App) = state.toTop()
}

/** A picture or video inside a text, on the whole screen. */
fun App.show(block: Block) = open(if (block.type == "film") ViewerScreen(video = Video(block.poster, emptyList(), block.url, "", block.ratio, 0, false)) else ViewerScreen(listOf(Still(block.url, block.poster, block.url, 0, 0, block.words.text))))

@Composable
fun RemarkSheet(app: App, live: Live, row: Remark, sub: String) {
    val held = live.marks.of(row.id)
    fun act(run: () -> Unit) { app.hide(); run() }
    val own = row.author == live.account.self?.name
    SheetRow(if (held.saved) "Remove from saved" else "Save", if (held.saved) Icons.BookmarkFill else Icons.Bookmark) { act { live.marks.save(row.id, sub) } }
    if (own) {
        SheetRow("Edit", Icons.Edit) { act { app.open(EditScreen(row.id, sub, row.path, row.body, row.cut, held.edited)) } }
        SheetRow(if (held.replies) "Turn reply notifications off" else "Turn reply notifications on", Icons.Bell) { act { live.marks.replies(row.id, sub) } }
    } else SheetRow(if (held.followed) "Stop following comment" else "Follow comment", Icons.Bell) { act { live.marks.follow(row.id, sub) } }
    SheetRow("Share", Icons.Share) { act { app.share(row.path) } }
    SheetRow("Copy link", Icons.Copy) { act { app.copy(Site.ORIGIN + row.path, "Link") } }
    SheetRow("Copy text", Icons.Text) { act { app.copy(held.edited ?: plain(row.body), "Text") } }
    if (!row.gone) SheetRow("Open u/${row.author}", Icons.Person) { app.open(ProfileScreen(row.author)) }
    if (!own) SheetRow("Report on Reddit", Icons.Flag, colors.danger) { app.reveal(row.path, "Report this comment") }
    if (own) SheetRow("Delete", Icons.Trash, colors.danger) { app.ask("Delete this comment?", "It can’t be brought back.", "Delete") { live.marks.delete(row.id, sub) } }
}

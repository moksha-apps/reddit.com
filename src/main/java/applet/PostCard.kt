package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

val Corner = RoundedCornerShape(3.dp)

/** Whether a post is out of sight: because of a warning, or because Reddit has not said yet whether it needs one. */
fun App.covers(held: Held) =
    (!held.known || held.nsfw == true && appearance.blur || held.spoiler == true) && !bare.containsKey(held.id)

/** Asks for the warnings of a post on screen that came without them, when it has [something] to cover. */
@Composable
fun Looks(live: Live, held: Held, something: Boolean) {
    if (!something || held.known) return
    val seen = LocalSeen.current
    LaunchedEffect(held.id, seen) { live.marks.look(held.id) { seen.value } }
}

/** It has a title and nothing else, so there is nothing to cover. */
val Post.bare get() = media == null && poll == null && cross == null && text.isEmpty() && body.isNullOrEmpty()

/** The post with what it shows: a crosspost has no pictures of its own, only those of the first post. */
val Post.filled get() = if (media == null && cross?.media != null) copy(media = cross.media) else this

/** Whether the pictures of a post are out of sight, by its own warnings or by those of the post they come from. */
fun App.covers(live: Live, post: Post) = covers(live.marks.of(post.id)) || post.cross?.takeIf { it.id.isNotEmpty() }?.let { covers(live.marks.of(it.id)) } == true

/** A post in a list, in the shape the reader chose. [inside] is the community whose own page this is. */
@Composable
fun PostCard(app: App, live: Live, post: Post, inside: String = "") {
    val held = live.marks.of(post.id)
    if (held.gone) return
    val feed = LocalHideableFeed.current
    Box(Modifier.animateContentSize(Motion.grow())) {
        val mark = feed?.hidden(post.id)
        if (feed != null && mark != null) {
            Banner("Hidden on this phone", glyph = Icons.EyeOff, action = "Show post") { feed.restore(post.id, mark) }
            return@Box
        }
        Looks(live, held, !post.bare)
        Swipes(app, live, post.id, { swipe ->
            when (swipe) {
                Swipe.UPVOTE -> app.vote(live, post.id, 1, post.archived)
                Swipe.DOWNVOTE -> app.vote(live, post.id, -1, post.archived)
                Swipe.SAVE -> app.save(live, post.id)
                Swipe.REPLY -> if (post.locked || post.archived || post.removed.isNotEmpty()) app.tell("Replies are closed")
                else app.member("comment") {
                    app.open(ThreadScreen(post.id, post.sub, start = post))
                    app.open(ReplyScreen(post.id, post.id, post.path, post.sub, post.title, post.author))
                }
                Swipe.OFF -> {}
            }
        }) { Card(app, live, post, held, inside) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Card(app: App, live: Live, post: Post, held: Held, inside: String) {
    val opened = live.data.wasOpened(post.id)
    val density = LocalView.current ?: app.appearance.density
    val touch = LocalHapticFeedback.current
    val feed = LocalHideableFeed.current
    val menu = { app.show { PostSheet(app, live, post, feed) } }
    val ink = if (opened) colors.quiet else colors.text
    val edge = Modifier.padding(horizontal = 16.dp)
    Column(Modifier.fillMaxWidth().background(colors.card).ruled().semantics { if (opened) stateDescription = "Opened before" }
        .combinedClickable(onLongClickLabel = "More options", onLongClick = { touch.performHapticFeedback(HapticFeedbackType.LongPress); menu() }) { app.open(ThreadScreen(post.id, post.sub, start = post)) }) {
        if (density == Density.COMPACT) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label((if (inside.isNotEmpty() || post.personal) who(post) else post.subName) + " · " + ago(post.at), size = 13, color = colors.quiet, lines = 1)
                    Label(post.title, Modifier.padding(vertical = 3.dp), 15, ink, FontWeight.Bold, 2, height = 20f)
                    Label(listOfNotNull(if (post.hidden) null else counted(held.score, "vote"), post.comments?.let { counted(it, "comment") }, if (held.nsfw == true) "18+" else null, if (held.spoiler == true) "Spoiler" else null).joinToString(" · "), size = 13, color = colors.quiet, lines = 1)
                }
                VoteTap(1, held, post.archived) { app.vote(live, post.id, 1, post.archived) }
                Tap(Icons.Dots, "More options", tint = colors.quiet, size = 20.dp, action = menu)
            }
            return@Column
        }
        PostHead(app, live, post, inside, menu)
        if (density == Density.CARD) {
            Label(post.title, edge, 17, ink, FontWeight.Bold, 6, height = 23f)
            Flags(post, held, edge.padding(top = 8.dp))
            Taken(post, edge.padding(top = 8.dp))
            val covered = app.covers(held)
            if (post.media != null) MediaBox(app, post, held, edge.padding(top = 10.dp))
            else if (covered && !post.bare) Cover(app, held, edge.padding(top = 10.dp)) { app.bare[post.id] = Unit }
            else if (post.text.isNotEmpty()) Label(post.text, edge.padding(top = 6.dp), 15, colors.quiet, lines = 3, height = 23f)
            if (!covered) post.poll?.let { PollBox(app, live, post, it, edge) }
            if (!covered) post.cross?.let { CrossBox(app, live, post, it, edge) }
        } else {
            Row(edge.fillMaxWidth()) {
                Label(post.title, Modifier.weight(1f), 16, ink, FontWeight.Bold, 3, height = 21f)
                Thumb(app, live, post, Modifier.padding(start = 12.dp))
            }
            Flags(post, held, edge.padding(top = 8.dp))
            Taken(post, edge.padding(top = 8.dp))
        }
        PostBar(app, live, post)
    }
}

private fun who(post: Post) = if (post.gone) "[deleted]" else "u/${post.author}"

/** Who wrote it and where, and when. A name can be tapped, and in detail so can the writer under the community. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostHead(app: App, live: Live, post: Post, inside: String, menu: () -> Unit, detail: Boolean = false) = Column {
    val home = inside.isNotEmpty() || post.personal
    val tie = live.marks.community(post.sub, post.subId)
    // The button stays for a moment after joining, so the reader sees that it worked.
    val asked = remember(post.id) { !home && tie.joined != true && (detail || post.suggested.isNotEmpty()) }
    val large = largeText
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        val spot = rememberSpot()
        val open = { if (home) { if (!post.gone) app.open(ProfileScreen(post.author, from = spot.rect)) } else app.open(CommunityScreen(post.sub)) }
        val author = { app.open(ProfileScreen(post.author)) }
        val plain = remember { MutableInteractionSource() }
        // One target for a screen reader. A second one inside it would cover the community's name, so the writer is an action of the first.
        Row(Modifier.weight(1f).heightIn(min = 48.dp).semantics { if (detail && !home && !post.gone) customActions = listOf(CustomAccessibilityAction("Open profile") { author(); true }) }.clickable(plain, null, role = Role.Button, onClickLabel = if (home) "Open profile" else "Open community", onClick = open), verticalAlignment = Alignment.CenterVertically) {
            Avatar(post.icon, 30.dp, Modifier.padding(end = 10.dp).spot(spot), if (home) post.author else post.sub, square = !home)
            Column {
                Label(joined(if (home) who(post) else post.subName), size = if (detail) 15 else 14, color = colors.text, weight = FontWeight.Bold, lines = if (large) 3 else 1)
                val more = listOfNotNull(if (post.promoted) "Promoted" else ago(post.at), if (post.suggested.isNotEmpty() && !detail) "Suggested for you" else null)
                // Only the name itself leads to the writer. The time beside it belongs to the row. Large text puts the two on their own lines.
                if (detail && !home) FlowRow(horizontalArrangement = Arrangement.spacedBy(if (large) 8.dp else 0.dp)) {
                    Label(joined(who(post)), if (post.gone) Modifier else Modifier.pointerInput(post.author) { detectTapGestures { author() } }, 13, colors.quiet, lines = if (large) 3 else 1)
                    Label((if (large) "" else " · ") + more.joinToString(" · "), size = 13, color = colors.quiet, lines = 1)
                } else Label(more.joinToString(" · "), size = 13, color = colors.quiet, lines = if (large) 3 else 1)
            }
        }
        if (asked && !large) JoinButton(live, tie)
        Tap(Icons.Dots, "More options", tint = colors.quiet, size = 20.dp, action = menu)
    }
    if (asked && large) JoinButton(live, tie, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp))
}

/** The direction comes from the label at the time of the tap, never from a later refresh. */
@Composable
fun JoinButton(live: Live, tie: Tie, modifier: Modifier = Modifier, main: Boolean = false) {
    val pending = tie.pending
    val review = live.marks.memberships.unresolved(tie)
    val joined = tie.joined == true
    val label = when {
        pending -> "Checking…"
        review -> "Check"
        joined -> "Joined"
        else -> "Join"
    }
    Pill(label, modifier.semantics { contentDescription = "$label r/${tie.name}" },
        quiet = joined || !main, height = 44.dp, enabled = !pending) {
        live.marks.memberships.change(tie, !joined, checkOnly = review)
    }
}

/** Who took a post down, in Reddit's own words. */
@Composable
fun Taken(post: Post, modifier: Modifier) {
    if (post.removed.isNotEmpty()) Label(post.removed, modifier.fillMaxWidth().background(colors.page, colors.box).border(1.dp, colors.edge, colors.box).padding(horizontal = 14.dp, vertical = 12.dp), 15, weight = FontWeight.Medium, height = 21f)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Flags(post: Post, held: Held, modifier: Modifier) {
    val flair = post.flair
    if (!post.affiliate && !post.promoted && !post.pinned && held.nsfw != true && held.spoiler != true && !post.locked && !post.archived && flair.isEmpty() && post.removed.isEmpty()) return
    FlowRow(modifier, Arrangement.spacedBy(6.dp), Arrangement.spacedBy(4.dp)) {
        if (post.pinned) Badge("Pinned", Icons.Pin)
        if (post.locked) Badge("Locked", Icons.Lock)
        if (post.archived) Badge("Archived", Icons.Archive)
        if (held.nsfw == true) Badge("18+", ink = colors.danger, outline = true)
        if (held.spoiler == true) Badge("Spoiler", Icons.EyeOff)
        if (post.removed.isNotEmpty()) Badge("Removed", ink = colors.danger, outline = true)
        if (post.affiliate) Badge("Brand affiliate")
        if (flair.isNotEmpty()) Badge(flair)
    }
}

@Composable
fun Badge(text: String, glyph: Glyph? = null, ink: Color = colors.text, outline: Boolean = false) {
    val shape = RoundedCornerShape(if (colors.square) 2.dp else 6.dp)
    Row(Modifier.then(if (outline) Modifier.border(1.dp, ink, shape) else Modifier.background(colors.field, shape)).padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        glyph?.let { Icon(it, ink, Modifier.padding(end = 4.dp), 13.dp) }
        Label(text, size = 12, color = ink, weight = FontWeight.Bold, lines = 1)
    }
}

/** [least], or more when large text needs it. */
@Composable
fun tall(least: Dp): Dp = with(LocalDensity.current) { maxOf(least, 21.sp.toDp()) }

/** The arrows with the score between them. The box takes the colour of the vote that was cast. */
@Composable
fun Votes(held: Held, hidden: Boolean, vote: (Int) -> Unit, modifier: Modifier = Modifier, height: Dp = 42.dp, shut: Boolean = false) {
    val cast = held.vote ?: 0
    val ground by animateColorAsState(colors.ground(cast), Motion.quick(), label = "ground")
    val edge by animateColorAsState(if (cast != 0) colors.vote(cast) else colors.edge, Motion.quick(), label = "edge")
    val ink by animateColorAsState(colors.vote(cast), Motion.quick(), label = "ink")
    val shape = colors.button
    Box(modifier.heightIn(min = 48.dp), Alignment.Center) {
        Row(Modifier.height(tall(height)).clip(shape).background(ground).border(1.dp, edge, shape), verticalAlignment = Alignment.CenterVertically) {
            VoteTap(1, held, shut) { vote(1) }
            // Keep the score width while the change is pending so a second finger never hits a different arrow.
            val step = held.step
            Box(Modifier.widthIn(min = 16.dp).clearAndSetSemantics {
                contentDescription = step?.state ?: if (hidden) "Score hidden" else counted(held.score, "point")
                if (step != null) liveRegion = LiveRegionMode.Polite
            }, Alignment.Center) {
                Box(Modifier.alpha(if (step == null) 1f else 0f)) {
                    if (hidden) Label("Vote", size = 14, color = ink, weight = FontWeight.Bold) else Count(held.score, ink, held.touched)
                }
                if (step != null) Ring(size = 15.dp)
            }
            VoteTap(-1, held, shut) { vote(-1) }
        }
    }
}

/** Votes, unless the post is archived: Reddit takes no more votes on it or on its comments. */
fun App.vote(live: Live, id: String, way: Int, archived: Boolean) {
    if (archived) tell("This post is archived. Votes are closed.") else live.marks.vote(id, way)
}

fun App.save(live: Live, id: String) = live.marks.save(id)

/** A tap on a loading indicator can explain the wait but can never toggle the bookmark. */
@Composable
fun Bookmark(app: App, live: Live, held: Held) {
    if (held.pending == ChangeType.SAVE) {
        Box(Modifier.size(48.dp).clickable { app.tell("Checking saved status") }
            .semantics { contentDescription = "Checking saved status"; disabled() }, Alignment.Center) { Ring(size = 20.dp) }
    } else Tap(if (held.saved) Icons.BookmarkFill else Icons.Bookmark, if (held.saved) "Remove from saved" else "Save",
        Modifier.pops(held.saved), if (held.saved) colors.accent else colors.quiet, 22.dp) { app.save(live, held.id) }
}

/** Said about everything that only Reddit's own page can do. */
const val THERE = "Opens on Reddit"

/** An active arrow takes back the vote. */
@Composable
private fun VoteTap(way: Int, held: Held, shut: Boolean, act: () -> Unit) {
    val touch = LocalHapticFeedback.current
    val on = held.vote == way
    val glyph = if (way > 0) { if (on) Icons.VoteUpFill else Icons.VoteUp } else if (on) Icons.VoteDownFill else Icons.VoteDown
    Box(Modifier.size(44.dp, 48.dp).clickable(role = Role.Button, onClickLabel = if (on && !shut && held.step == null) "Take back vote" else null) { if (!shut) touch.performHapticFeedback(HapticFeedbackType.TextHandleMove); act() }
        .semantics { contentDescription = if (way > 0) "Upvote" else "Downvote"; stateDescription = held.step?.state ?: if (shut) "Closed" else if (held.vote == null) "Unknown" else if (on) "On" else "Off" }, Alignment.Center) {
        Icon(glyph, if (on) colors.vote(way) else colors.quiet, Modifier.pops(on).alpha(if (shut && !on) .4f else 1f), 21.dp)
    }
}

/** An unresolved attempt stays reachable after returning to this item. */
@Composable
fun CheckChange(live: Live, id: String, modifier: Modifier = Modifier, ink: Color = colors.quiet, mark: Color = colors.accent, side: Int = 16) {
    val one = live.marks.of(id)
    val pending = live.marks.uncertain(id)
    val notice = one.notice
    if (notice == null && pending == null) return
    Column(modifier.fillMaxWidth().padding(start = side.dp, end = (side / 2).dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(notice ?: "Change not confirmed", Modifier.weight(1f).padding(vertical = 7.dp, horizontal = 2.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }, 14, ink)
            if (notice != null) Tap(Icons.Close, "Dismiss status", tint = ink, size = 18.dp) { one.notice = null }
            else if (pending != null) TextButton(pending.check, color = mark, size = 14) { live.marks.check(id) }
        }
        if (notice != null && (pending != null || one.checkSaved))
            TextButton(pending?.check ?: "Check saved status", color = mark, size = 14) {
                if (pending != null) live.marks.check(id) else live.marks.inspectSaved(id)
            }
        if (notice != null && pending == null && one.checkSaved && one.originalPost == one.path)
            TextButton("Open this post on Reddit", color = mark, size = 14) { live.marks.openSavedPost(id) }
    }
}

/** What a reader does with a post most: vote, read the comments, save and share. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostBar(app: App, live: Live, post: Post, modifier: Modifier = Modifier, reply: (() -> Unit)? = null, vote: (Int) -> Unit = { app.vote(live, post.id, it, post.archived) }) = Column {
    val held = live.marks.of(post.id)
    val edge = modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
    val votes: @Composable () -> Unit = { Votes(held, post.hidden, vote, shut = post.archived) }
    val say: @Composable () -> Unit = {
        val source = remember { MutableInteractionSource() }
        Box(Modifier.heightIn(min = 48.dp).clickable(source, null, role = Role.Button, onClickLabel = "Open comments") { reply?.invoke() ?: app.open(ThreadScreen(post.id, post.sub, start = post, commentsFirst = true)) }
            .semantics(true) { contentDescription = remarks(post.comments) }, Alignment.Center) {
            Row(Modifier.height(tall(42.dp)).clip(colors.button).indication(source, LocalIndication.current).background(colors.well).border(1.dp, colors.edge, colors.button).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Comment, colors.text, size = 19.dp)
                post.comments?.let { Label(short(it), Modifier.padding(start = 7.dp).clearAndSetSemantics { }, 14, colors.text, FontWeight.Bold, 1) }
            }
        }
    }
    val keep: @Composable RowScope.() -> Unit = {
        if (post.author.isNotEmpty() && post.author == live.account.self?.name) Tap(Icons.Stats, "Open your post on Reddit", tint = colors.quiet, size = 22.dp) { app.reveal(post.path, "Your post") }
        else Bookmark(app, live, held)
        Tap(Icons.Share, "Share", tint = colors.quiet, size = 22.dp) { app.show { ShareSheet(app, live, post) } }
    }
    // Large numbers need more room, so what no longer fits beside them goes below.
    if (largeText) FlowRow(edge, Arrangement.spacedBy(8.dp)) {
        votes()
        say()
        Row(verticalAlignment = Alignment.CenterVertically, content = keep)
    } else Row(edge, verticalAlignment = Alignment.CenterVertically) { votes(); Spacer(Modifier.width(8.dp)); say(); Spacer(Modifier.weight(1f)); keep() }
    CheckChange(live, post.id)
}

/** Pictures and videos of a post, or the page it links to. */
@Composable
fun MediaBox(app: App, post: Post, held: Held, modifier: Modifier = Modifier) {
    val media = post.media ?: return
    val covered = app.covers(held)
    var requested by remember(post.id) { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val wide = constraints.maxWidth.coerceIn(320, 1080)
        when {
            covered -> Cover(app, held) { app.bare[held.id] = Unit }
            app.appearance.asks && !requested -> {
                Pill(if (media is Video) "Load video preview" else "Load preview", Modifier.padding(vertical = 6.dp), quiet = true) { requested = true }
            }
            media is Video -> VideoBox(app, post, media, wide)
            media is Stills -> Gallery(app, post, media, wide)
            media is Preview -> LinkBox(app, post, media, wide)
        }
    }
}

private val Media.shape: Float get() = when (this) {
    is Video -> ratio.coerceIn(.8f, 1.91f)
    is Stills -> (items.first().ratio.takeIf { it > 0 } ?: 1.33f).coerceIn(.75f, 2.4f)
    is Preview -> 1.91f
}

/** Hides a spoiler, or something the reader's settings keep out of sight, until it is asked for. */
@Composable
fun Cover(app: App, held: Held, modifier: Modifier = Modifier, open: () -> Unit) {
    val box = modifier.fillMaxWidth().clip(Corner).background(colors.field).border(1.dp, colors.line, Corner)
    val adult = held.nsfw == true && app.appearance.blur
    if (adult || !held.known) Column(box.padding(start = 13.dp, end = 13.dp, top = 13.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.EyeOff, colors.text, Modifier.padding(end = 8.dp), 18.dp)
            Label(if (adult) "Adult content" else "Not checked yet", size = 15, weight = FontWeight.Bold)
        }
        Label(if (adult) "Hidden because of your settings." else "Reddit hasn’t said yet whether this needs a warning.", Modifier.padding(top = 4.dp, bottom = 4.dp), 14, colors.quiet)
        Pill("Show it", quiet = true, action = open)
    } else Box(box.heightIn(min = 96.dp), Alignment.Center) { Pill("Show spoiler", quiet = true, action = open) }
}

@Composable
private fun Gallery(app: App, post: Post, media: Stills, wide: Int) {
    val ratio = media.shape
    if (media.items.size == 1) { One(app, post, media, 0, ratio, wide); return }
    val pager = rememberPagerState { media.items.size }
    Box(Modifier.fillMaxWidth().clip(Corner)) {
        HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(ratio), key = { it }) { One(app, post, media, it, ratio, wide, true) }
        Note("${pager.currentPage + 1} of ${media.items.size}", Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

@Composable
private fun One(app: App, post: Post, media: Stills, index: Int, ratio: Float, wide: Int, fit: Boolean = false) {
    val still = media.items[index]
    Picture(still.url, wide, Modifier.fillMaxWidth().aspectRatio(ratio).clip(Corner).lifts(app, "${post.id}/$index", "Open picture") { app.open(ViewerScreen(media.items, index, post, from = it)) }, Corner,
        still.text.ifEmpty { "Picture ${index + 1} of ${media.items.size}: ${post.title}" }, before = still.small, also = still.also, fit = fit)
}

@Composable
private fun VideoBox(app: App, post: Post, video: Video, wide: Int) {
    val playback = app.playback
    val playing = playback.current == post.id
    val reels = LocalReels.current
    val front = LocalFront.current
    Box(Modifier.fillMaxWidth().aspectRatio(video.shape).clip(Corner).reel(post.id)
        .lifts(app, "${post.id}/0", "Open video", Role.Button) {
            app.open(ViewerScreen(video = video, post = post, from = it, films = reels?.films?.invoke().orEmpty()))
            playback.want(post.id, rests = true)
        }.background(Color.Black).semantics { contentDescription = "Video: ${post.title}" }, Alignment.Center) {
        if (playing && front.value) Reel(playback, post.id, video, Modifier.fillMaxSize())
        // The still picture stays until the first frame is really there.
        if (!playing || !playback.drawn) Picture(video.poster, wide, Modifier.fillMaxSize(), back = Color.Black)
        if (!playing) PlayMark()
        if (video.seconds > 0) Note(clock(video.seconds), Modifier.align(Alignment.BottomStart).padding(8.dp))
        if (playing && (!playback.muted || !video.silent && !playback.silent)) Box(Modifier.align(Alignment.BottomEnd).size(48.dp).clip(CircleShape).clickable(role = Role.Button) { playback.sound(post.id, front.value && app.shows(app.visits.top) && !app.visits.moving) }.semantics { contentDescription = if (playback.muted) "Turn sound on" else "Turn sound off" }, Alignment.Center) {
            Box(Modifier.size(30.dp).background(Color.Black.copy(alpha = .65f), CircleShape), Alignment.Center) { Icon(if (playback.muted) Icons.SoundOff else Icons.SoundOn, Color.White, size = 16.dp) }
        }
    }
}

@Composable
private fun LinkBox(app: App, post: Post, media: Preview, wide: Int) {
    val still = media.items.firstOrNull()
    // Reddit often has only a tiny picture of a page, which would blur when it fills the card.
    if (still != null && still.tiny) {
        Row(Modifier.fillMaxWidth().clip(Corner).background(colors.field).clickable(role = Role.Button, onClickLabel = "Open link") { app.article(post) }, verticalAlignment = Alignment.CenterVertically) {
            Picture(still.url, 320, Modifier.size(96.dp, 64.dp), also = still.also)
            LinkName(media, post)
        }
        return
    }
    Column(Modifier.fillMaxWidth().clip(Corner).background(colors.field).clickable(role = Role.Button, onClickLabel = "Open link") { app.article(post) }) {
        still?.let { Picture(it.url, wide, Modifier.fillMaxWidth().aspectRatio(1.91f), before = it.small, also = it.also) }
        LinkName(media, post)
    }
}

@Composable
private fun LinkName(media: Preview, post: Post) = Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(if (post.waits) Icons.Film else Icons.Link, colors.quiet, Modifier.padding(end = 8.dp), 16.dp)
    Label(if (post.waits) "Reddit is still preparing this video" else media.from.ifEmpty { post.domain }, Modifier.weight(1f), 14, colors.text, FontWeight.Medium, 1)
}

/** A post in a grid, as its picture alone. */
@Composable
fun PostTile(app: App, live: Live, post: Post, modifier: Modifier) {
    val source = remember(post) { post.filled }
    val covered = app.covers(live, post)
    if (source.still.isNotEmpty()) Looks(live, post)
    Box(modifier.background(colors.field).clickable(role = Role.Button) { app.open(ThreadScreen(post.id, post.sub, start = post)) }.semantics { contentDescription = post.title }, Alignment.Center) {
        val still = source.still
        when {
            still.isEmpty() -> Icon(if (source.media is Preview) Icons.Link else Icons.Photo, colors.quiet)
            covered -> Icon(Icons.EyeOff, colors.quiet, label = "Hidden picture")
            else -> Picture(still, 480, Modifier.fillMaxSize(), label = "Preview", also = source.spare)
        }
        (source.media as? Video)?.takeIf { it.seconds > 0 }?.let { Note(clock(it.seconds), Modifier.align(Alignment.BottomEnd).padding(5.dp)) }
    }
}

@Composable
private fun Looks(live: Live, post: Post) {
    Looks(live, live.marks.of(post.id), true)
    post.cross?.takeIf { it.id.isNotEmpty() }?.let { Looks(live, live.marks.of(it.id), true) }
}

/** The smallest picture that stands for the post. */
private val Post.still get() = when (val media = media) {
    is Video -> media.poster
    is Stills -> media.items.first().let { it.small.ifEmpty { it.url } }
    is Preview -> media.items.firstOrNull()?.let { it.small.ifEmpty { it.url } }.orEmpty()
    null -> ""
}

/** Other addresses of that picture, for when it does not load. */
private val Post.spare get() = when (val media = media) {
    is Stills -> media.items.firstOrNull()
    is Preview -> media.items.firstOrNull()
    else -> null
}?.let { listOf(it.url) + it.also }.orEmpty()

@Composable
private fun Thumb(app: App, live: Live, shown: Post, modifier: Modifier) {
    val post = remember(shown) { shown.filled }
    val media = post.media ?: return
    val place = modifier.size(84.dp, 64.dp)
    val still = post.still
    if (still.isNotEmpty()) Looks(live, post)
    if (still.isEmpty() || app.covers(live, post)) {
        Box(place.background(colors.field, Corner), Alignment.Center) { Icon(if (still.isNotEmpty()) Icons.EyeOff else if (media is Preview) Icons.Link else Icons.Photo, colors.quiet) }
        return
    }
    Box(place.clip(Corner).background(colors.fog).lifts(app, "${post.id}/0", "Open media", Role.Button) { from ->
        when (media) { is Video -> app.open(ViewerScreen(video = media, post = post, from = from)); is Stills -> app.open(ViewerScreen(media.items, 0, post, from = from)); else -> app.article(post) }
    }, Alignment.Center) {
        if (app.appearance.asks) Icon(Icons.Photo, colors.quiet)
        else Picture(still, 320, Modifier.fillMaxSize(), label = "Preview", also = post.spare)
        if (media is Video) Icon(Icons.Play, Color.White, Modifier.background(Color.Black.copy(alpha = .6f), Corner).padding(6.dp), 16.dp)
        if (media is Stills && media.items.size > 1) Note(media.items.size.toString(), Modifier.align(Alignment.BottomEnd).padding(4.dp))
    }
}

/** A few words on top of a picture. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) =
    Label(text, modifier.background(Color(0xd9231a1d), RoundedCornerShape(2.dp)).padding(horizontal = 7.dp, vertical = 2.dp), 12, Color.White, FontWeight.Medium, 1, mono = true)

/** A poll. The vote is cast on Reddit, and once it is, the options show the results. */
@Composable
fun PollBox(app: App, live: Live, post: Post, poll: Poll, modifier: Modifier = Modifier) = Column(modifier.padding(top = 8.dp).fillMaxWidth().border(1.dp, colors.line, Corner).padding(12.dp), Arrangement.spacedBy(8.dp)) {
    val asks = poll.options.any { it.id.isNotEmpty() }
    val fill = colors.field
    val lit = colors.accent
    for (option in poll.options) {
        val part = if (poll.total > 0 && !asks) option.votes.coerceAtLeast(0).toFloat() / poll.total else 0f
        val share by animateFloatAsState(part, Motion.grow(), label = "share")
        val shape = Corner
        Row(Modifier.fillMaxWidth().heightIn(min = if (asks) 48.dp else 40.dp).clip(shape).border(1.dp, colors.line, shape)
            .drawBehind { drawRect(fill, size = size.copy(width = size.width * share)) }
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(option.text, Modifier.weight(1f), 15, colors.text, if (option.chosen) FontWeight.Bold else FontWeight.Normal)
            if (option.chosen) Icon(Icons.Check, lit, Modifier.padding(horizontal = 6.dp), 16.dp, "Your vote")
            if (!asks && option.votes >= 0) Label(short(option.votes), size = 13, color = colors.quiet)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("${short(poll.total)} ${if (poll.total == 1L) "vote" else "votes"}" + if (!poll.open) " · Closed" else if (poll.ends > 0) " · Ends ${date(poll.ends)}" else "", Modifier.weight(1f), 13, colors.quiet)
        if (asks) Pill("Vote", Modifier.semantics { onClick("Vote on Reddit", null) }, glyph = Icons.Link) { live.marks.item(post.id, "vote", "Vote on Reddit") }
    }
}

@Composable
fun CrossBox(app: App, live: Live, post: Post, cross: Cross, modifier: Modifier = Modifier) {
    // Its parts did not all name the same post, so nothing of it is shown and nothing can be uncovered.
    if (cross.id.isEmpty()) return Way("Crosspost", "Opens on Reddit", glyph = Icons.Cross) { app.reveal(cross.path.ifEmpty { post.path }, "Crosspost") }
    val held = live.marks.of(cross.id)
    val something = cross.media != null || cross.text.isNotEmpty()
    val source = remember(post) { post.filled }
    val film = cross.media is Video
    Looks(live, held, something)
    val covered = something && app.covers(held)
    Column(modifier.padding(top = 8.dp).fillMaxWidth().clip(Corner).border(1.dp, colors.line, Corner).clickable(role = Role.Button, onClickLabel = "Open original post") { app.follow(cross.path) }.padding(12.dp)) { Row {
        Column(Modifier.weight(1f)) {
            Label("Crossposted from ${cross.sub}", size = 13, color = colors.quiet, lines = 1)
            Label(cross.title, Modifier.padding(top = 4.dp), 15, colors.text, FontWeight.Bold, 3)
            if (covered) { if (!film) Label(if (held.known) held.named("") else "Not checked yet", Modifier.padding(top = 4.dp), 14, colors.quiet) }
            else if (cross.text.isNotEmpty()) Label(cross.text, Modifier.padding(top = 4.dp), 14, colors.quiet, lines = 3)
        }
        source.still.takeIf { it.isNotEmpty() && !film }?.let {
            val place = Modifier.padding(start = 12.dp).size(72.dp)
            if (covered) Box(place.background(colors.field, Corner), Alignment.Center) { Icon(Icons.EyeOff, colors.quiet, label = "Hidden picture") }
            else Picture(it, 320, place, Corner, also = source.spare)
        }
    }
        if (film) MediaBox(app, source, held, Modifier.padding(top = 10.dp))
    }
}

/** Everything that can be done with a post, with what the reader wants most often first. */
@Composable
fun PostSheet(app: App, live: Live, post: Post, feed: Listing? = null) {
    val held = live.marks.of(post.id)
    fun act(run: () -> Unit) { app.hide(); run() }
    if (post.promoted) {
        SheetTitle(if (post.author.isEmpty()) "Promoted" else "Promoted by u/${post.author}")
        SheetRow("Why you see this ad", Icons.Info, detail = "Opens on Reddit") { app.reveal(post.path, "Why you see this ad") }
        SheetRow("Hide this ad", Icons.EyeOff) { act { held.gone = true; app.tell("Ad hidden on this phone", "Undo") { held.gone = false } } }
        SheetRow("Report ad", Icons.Flag, colors.danger, "Opens on Reddit") { app.reveal(post.path, "Report this ad") }
        return
    }
    val own = post.author == live.account.self?.name
    @Composable
    fun crosspost() = SheetRow("Crosspost", Icons.Cross) { act { app.member("crosspost") { app.open(ComposeScreen("", post)) } } }
    SheetTitle(if (own) "Your post" else post.subName)
    if (own) {
        if (post.type == "text" || post.body != null) SheetRow("Edit text", Icons.Edit) { act { app.open(EditScreen(post.id, post.sub, post.path, post.body, post.cut, title = post.title)) } }
        if (!post.sub.startsWith("u_")) SheetRow("Change flair", Icons.Tag, detail = THERE) { live.marks.item(post.id, "change the flair", "Change flair") }
        SheetRow(if (held.nsfw == true) "Remove 18+ mark" else "Mark as 18+", Icons.Warn, detail = THERE) { live.marks.item(post.id, "change this post", "18+ mark") }
        SheetRow(if (held.spoiler == true) "Remove spoiler mark" else "Mark as spoiler", Icons.EyeOff, detail = THERE) { live.marks.item(post.id, "change this post", "Spoiler mark") }
        SheetRow(if (held.replies) "Turn off reply notifications" else "Turn on reply notifications", if (held.replies) Icons.BellOff else Icons.Bell, detail = THERE) { live.marks.item(post.id, "change this", "Reply notifications") }
        SheetRow("Open your post on Reddit", Icons.Stats, detail = "Look for its insights there") { app.reveal(post.path, "Your post") }
        if (post.crosspostable) crosspost()
    } else SheetRow(if (held.followed) "Stop following this post" else "Follow this post", if (held.followed) Icons.BellOff else Icons.Bell) { live.marks.follow(post.id) }
    SheetRow(if (held.saved) "Remove from saved" else "Save", if (held.saved) Icons.BookmarkFill else Icons.Bookmark, detail = "On Reddit") { app.save(live, post.id) }
    if (live.account.owner != null) {
        SheetRow("Check saved status", Icons.Reload, detail = "Read only") { live.marks.inspectSaved(post.id) }
        PhonePostAction(app, live, post)
    }
    if (!own && post.crosspostable) crosspost()
    if (post.text.isNotEmpty() || post.body != null) SheetRow("Copy text", Icons.Copy) { act { app.copy(post.title + "\n\n" + (post.body?.let(::plain) ?: post.text), "Text") } }
    SheetRow("Copy link", Icons.Link) { act { app.copy(Site.ORIGIN + post.path, "Link") } }
    if (post.flair.isNotEmpty() && !post.personal) SheetRow("More with ${post.flair}", Icons.Tag) {
        app.open(SearchScreen("flair:\"${post.flair.replace("\"", "")}\"", post.sub))
    }
    if (post.suggested.isNotEmpty()) SheetRow("Show fewer like this", Icons.VoteDown, detail = THERE) { live.marks.item(post.id, "change your suggestions", "Show fewer like this") }
    if (feed != null) SheetRow("Hide on this phone", Icons.EyeOff, detail = "Temporarily in this feed and sort") {
        act { feed.hide(app, post.id) }
    }
    SheetRow("Hide on Reddit", Icons.EyeOff, detail = THERE) { live.marks.item(post.id, "hide this post", "Hide post") }
    if (!post.personal && post.subId.isNotEmpty()) {
        val muted = live.marks.community(post.sub, post.subId).muted == true
        SheetRow(if (muted) "Unmute ${post.subName}" else "Mute ${post.subName}", if (muted) Icons.SoundOn else Icons.SoundOff, detail = THERE) { live.marks.place(post.sub, "mute communities", "Mute ${post.subName}") }
    }
    if (!own && !post.gone && !post.personal) SheetRow("Open u/${post.author}", Icons.Person) { app.open(ProfileScreen(post.author)) }
    if (!own && !post.gone) {
        SheetRow("Block u/${post.author}", Icons.Block, detail = THERE) { live.marks.human(post.author, "block people", "Block u/${post.author}") }
        SheetRow("Get help for the author", Icons.Help) {
            app.ask("Get them support", "Reddit can send a private message with crisis lines. They won’t know who asked. Choose Get them help and support in the menu on their profile.", "Open their profile") { app.reveal(Site.user(post.author), "Help and support") }
        }
    }
    SheetRow("Open original page", Icons.Globe) { app.reveal(post.path, "Reddit") }
    if (own) SheetRow("Delete", Icons.Trash, colors.danger, THERE) { live.marks.item(post.id, "delete this", "Delete post") }
    else SheetRow("Report", Icons.Flag, colors.danger, "Opens on Reddit") { app.reveal(post.path, "Report this post") }
}

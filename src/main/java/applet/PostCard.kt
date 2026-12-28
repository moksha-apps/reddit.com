package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

private val Corner = RoundedCornerShape(3.dp)

fun App.covers(post: Post, held: Held) =
    (held.nsfw && appearance.blur || held.spoiler) && !bare.containsKey(post.id)

/** A post in a list, in the shape the reader chose. [inside] is the community whose own page this is. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PostCard(app: App, live: Live, post: Post, inside: String = "", inHidden: Boolean = false) {
    val held = live.marks.of(post.id)
    if (held.gone) return
    if (held.hidden != inHidden) {
        Row(Modifier.padding(bottom = 8.dp).fillMaxWidth().background(colors.card).padding(start = 16.dp, end = 16.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(if (inHidden) "Post shown again" else "Post hidden", Modifier.weight(1f), 15, colors.quiet)
            Pill("Undo", quiet = true) { live.marks.hide(post.id, inHidden) }
        }
        return
    }
    val opened = post.id in live.data.openedIds
    val density = (LocalView.current ?: app.appearance.density)
    val menu = { app.show { PostSheet(app, live, post) } }
    val card = Modifier.fillMaxWidth().background(colors.card)
        .combinedClickable(onLongClickLabel = "More options", onLongClick = menu) { app.open(ThreadScreen(post.id, post.sub, start = post)) }
    // The gap below stays outside the part that moves, so the page shows through it.
    Box(Modifier.padding(bottom = if (density == Density.CARD) 8.dp else 1.dp)) { Swipes(app, { live.marks.vote(post.id, post.sub, 1) }, {
        if (post.locked || post.archived || post.removed.isNotEmpty()) app.tell("Replies are closed")
        else app.member("comment") {
            app.open(ThreadScreen(post.id, post.sub, start = post))
            app.open(ReplyScreen(post.id, post.id, post.path, post.sub, post.title))
        }
    }, { live.marks.save(post.id, post.sub) }) {
        Column(card.padding(top = 4.dp, bottom = 4.dp)) {
            PostHead(app, live, post, inside, menu)
            if (density == Density.CARD) {
                Flags(post, held, Modifier.padding(horizontal = 16.dp), opened)
                Label(post.title, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), 18, if (opened) colors.quiet else colors.text, FontWeight.SemiBold, 6, height = 24f)
                val covered = app.covers(post, held)
                if (post.media != null) MediaBox(app, post, held, Modifier.padding(horizontal = 16.dp))
                else if (covered) Pill("Show post", Modifier.padding(horizontal = 16.dp), quiet = true) { app.bare[post.id] = Unit }
                else if (post.text.isNotEmpty()) Label(post.text, Modifier.padding(horizontal = 16.dp), 15, colors.quiet, lines = 4, height = 21f)
                if (!covered) post.poll?.let { PollBox(app, live, post, it, Modifier.padding(horizontal = 16.dp)) }
                if (!covered) post.cross?.let { CrossBox(app, it, Modifier.padding(horizontal = 16.dp)) }
            } else Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                val side = if (density == Density.COMPACT) 72.dp else 64.dp
                if (density == Density.CLASSIC) Thumb(app, post, held, side, Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Flags(post, held, Modifier, opened)
                    Label(post.title, size = 16, color = if (opened) colors.quiet else colors.text, weight = FontWeight.SemiBold, lines = 3, height = 21f)
                }
                if (density == Density.COMPACT) Thumb(app, post, held, side, Modifier.padding(start = 12.dp))
            }
            if (inHidden) Pill("Show post again", Modifier.padding(horizontal = 16.dp), quiet = true) { live.marks.hide(post.id, false) }
            PostBar(app, live, post)
        }
    } }
}

@Composable
fun PostHead(app: App, live: Live, post: Post, inside: String, menu: () -> Unit, detail: Boolean = false) =
    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        val home = inside.isNotEmpty() || post.personal
        val who = if (post.gone) "[deleted]" else "u/${post.author}"
        val open = { if (home) { if (!post.gone) app.open(ProfileScreen(post.author)) } else app.open(CommunityScreen(post.sub)) }
        Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = if (home) "Open profile" else "Open community", onClick = open), verticalAlignment = Alignment.CenterVertically) {
            Avatar(post.icon, if (detail) 32.dp else 24.dp, Modifier.padding(end = 8.dp), if (home) post.author else post.sub, square = !home)
            if (detail) Column {
                Label(if (home) who else post.subName, size = 14, color = colors.text, weight = FontWeight.SemiBold, lines = 1)
                Label((if (home) "" else "$who · ") + ago(post.at), if (post.gone || home) Modifier else Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Open profile") { app.open(ProfileScreen(post.author)) }, 13, colors.quiet, lines = 1)
            } else {
                Label(if (home) who else post.subName, Modifier.weight(1f, false), 13, colors.text, FontWeight.SemiBold, 1)
                Label(" · " + (if (home || (LocalView.current ?: app.appearance.density) == Density.CARD) "" else "$who · ") + ago(post.at), size = 13, color = colors.quiet, lines = 1)
            }
        }
        if (!home && live.marks.community(post.sub).let { !it.joined } && detail) Pill("Join", height = 32.dp) { live.marks.join(post.sub, post.subId) }
        Tap(Icons.Dots, "More options", tint = colors.quiet, size = 20.dp, action = menu)
    }

@Composable
fun Flags(post: Post, held: Held, modifier: Modifier, opened: Boolean = false) {
    val flair = held.flair ?: post.flair
    if (!opened && !post.affiliate && !post.promoted && !post.pinned && !held.nsfw && !held.spoiler && !post.locked && !post.archived && flair.isEmpty() && post.removed.isEmpty()) return
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(modifier.padding(bottom = 6.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(4.dp)) {
        if (post.promoted) Badge("Promoted")
        if (post.affiliate) Badge("Brand affiliate")
        if (opened) Badge("Previously opened", Icons.Clock)
        if (post.pinned) Badge("Pinned", Icons.Pin)
        if (held.nsfw) Badge("NSFW", ink = colors.danger)
        if (held.spoiler) Badge("Spoiler", Icons.EyeOff)
        if (post.locked) Badge("Locked", Icons.Lock)
        if (post.archived) Badge("Archived", Icons.Clock)
        if (post.removed.isNotEmpty()) Badge("Removed", ink = colors.danger)
        if (flair.isNotEmpty()) Badge(flair)
    }
}

@Composable
fun Badge(text: String, glyph: Glyph? = null, ink: Color = colors.text) =
    Row(Modifier.background(colors.field, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        glyph?.let { Icon(it, ink, Modifier.padding(end = 4.dp), 12.dp) }
        Label(text, size = 12, color = ink, weight = FontWeight.SemiBold, lines = 1)
    }

/** The arrows with the score between them. */
@Composable
fun Votes(held: Held, hidden: Boolean, vote: (Int) -> Unit, modifier: Modifier = Modifier) {
    val (up, down) = (held.vote == 1) to (held.vote == -1)
    val shape = if (colors === MokshaLight) RoundedCornerShape(3.dp) else RoundedCornerShape(50)
    Row(modifier.clip(shape).background(colors.field), verticalAlignment = Alignment.CenterVertically) {
        VoteTap(if (up) Icons.VoteUpFill else Icons.VoteUp, "Upvote", up, if (up) colors.up else colors.quiet) { vote(1) }
        val ink = if (up) colors.up else if (down) colors.down else colors.text
        Box(Modifier.clearAndSetSemantics { contentDescription = if (hidden) "Score hidden" else counted(held.score, "point") }) {
            if (hidden) Label("Vote", size = 14, color = ink, weight = FontWeight.SemiBold) else Count(held.score, ink, held.touched)
        }
        VoteTap(if (down) Icons.VoteDownFill else Icons.VoteDown, "Downvote", down, if (down) colors.down else colors.quiet) { vote(-1) }
    }
}

@Composable
private fun VoteTap(glyph: Glyph, name: String, on: Boolean, tint: Color, act: () -> Unit) {
    val touch = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { touch.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); act() }
        .semantics { contentDescription = name; stateDescription = if (on) "On" else "Off" }, Alignment.Center) { Icon(glyph, tint) }
}

@Composable
fun PostBar(app: App, live: Live, post: Post, modifier: Modifier = Modifier, reply: (() -> Unit)? = null) {
    val held = live.marks.of(post.id)
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Votes(held, post.hidden, { live.marks.vote(post.id, post.sub, it) })
        Row(Modifier.padding(start = 4.dp).height(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Open comments") { reply?.invoke() ?: app.open(ThreadScreen(post.id, post.sub, start = post)) }.padding(horizontal = 10.dp)
            .semantics(true) { contentDescription = counted(post.comments, "comment") }, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Comment, colors.quiet)
            Label(short(post.comments), Modifier.padding(start = 6.dp).clearAndSetSemantics { }, 14, colors.text, FontWeight.SemiBold, 1, mono = true)
        }
        Spacer(Modifier.weight(1f))
        if (held.waiting > 0) Spacer(Modifier.size(6.dp).background(colors.quiet, CircleShape).semantics { contentDescription = "Waiting for Reddit" })
        Tap(Icons.Share, "Share", tint = colors.quiet) { app.share(post.path) }
        Tap(if (held.saved) Icons.BookmarkFill else Icons.Bookmark, if (held.saved) "Remove from saved" else "Save", tint = if (held.saved) colors.accent else colors.quiet) { live.marks.save(post.id, post.sub) }
    }
}

/** Pictures and videos of a post, or the page it links to. */
@Composable
fun MediaBox(app: App, post: Post, held: Held, modifier: Modifier = Modifier) {
    val media = post.media ?: return
    val covered = app.covers(post, held)
    var requested by remember(post.id) { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val wide = constraints.maxWidth.coerceIn(320, 1080)
        when {
            covered -> Cover(held, media.shape) { app.bare[post.id] = Unit }
            app.appearance.tapMedia && !requested -> {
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

@Composable
private fun Cover(held: Held, ratio: Float, open: () -> Unit) =
    Column(Modifier.fillMaxWidth().aspectRatio(ratio.coerceAtLeast(1.4f)).clip(Corner).background(colors.field).clickable(role = Role.Button, onClickLabel = "Show", onClick = open), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(Icons.EyeOff, colors.quiet, size = 28.dp)
        Label(if (held.nsfw) "Adult content" else "Spoiler", Modifier.padding(top = 8.dp), 16, colors.text, FontWeight.SemiBold)
        Label("Tap to show", size = 13, color = colors.quiet)
    }

@Composable
private fun Gallery(app: App, post: Post, media: Stills, wide: Int) {
    val ratio = media.shape
    if (media.items.size == 1) { One(app, post, media, 0, ratio, wide); return }
    val pager = rememberPagerState { media.items.size }
    Box(Modifier.fillMaxWidth().clip(Corner)) {
        HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(ratio), key = { it }) { One(app, post, media, it, ratio, wide, true) }
        Label("${pager.currentPage + 1} of ${media.items.size}", Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha = .65f), CircleShape).padding(horizontal = 10.dp, vertical = 3.dp), 12, Color.White, FontWeight.SemiBold)
    }
}

@Composable
private fun One(app: App, post: Post, media: Stills, index: Int, ratio: Float, wide: Int, fit: Boolean = false) {
    val still = media.items[index]
    Picture(still.url, wide, Modifier.fillMaxWidth().aspectRatio(ratio).clip(Corner).clickable(role = Role.Image, onClickLabel = "Open picture") { app.open(ViewerScreen(media.items, index, post)) }, Corner,
        still.text.ifEmpty { "Picture ${index + 1} of ${media.items.size}: ${post.title}" }, before = still.small, fit = fit)
}

@Composable
private fun VideoBox(app: App, post: Post, video: Video, wide: Int) {
    val playback = app.playback
    val playing = playback.current == post.id
    Box(Modifier.fillMaxWidth().aspectRatio(video.shape).clip(Corner).background(Color.Black).reel(post.id)
        .clickable(role = Role.Button, onClickLabel = "Open video") { app.open(ViewerScreen(video = video, post = post)) }.semantics { contentDescription = "Video: ${post.title}" }, Alignment.Center) {
        if (playing && LocalFront.current) Reel(playback, post.id, video.file, Modifier.fillMaxSize(), spare = video.source)
        // The still picture stays until the first frame is really there.
        if (!playing || !playback.drawn) Picture(video.poster, wide, Modifier.fillMaxSize(), back = Color.Black)
        if (!playing) PlayMark()
        if (video.seconds > 0) Label(clock(video.seconds), Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color.Black.copy(alpha = .65f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp), 12, Color.White, FontWeight.SemiBold)
        if (playing && !video.silent && !playback.silent) Box(Modifier.align(Alignment.BottomEnd).size(48.dp).clip(CircleShape).clickable(role = Role.Button) { playback.sound() }.semantics { contentDescription = if (playback.muted) "Turn sound on" else "Turn sound off" }, Alignment.Center) {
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
            Picture(still.url, 320, Modifier.size(96.dp, 64.dp))
            LinkName(media, post)
        }
        return
    }
    Column(Modifier.fillMaxWidth().clip(Corner).background(colors.field).clickable(role = Role.Button, onClickLabel = "Open link") { app.article(post) }) {
        still?.let { Picture(it.url, wide, Modifier.fillMaxWidth().aspectRatio(1.91f), before = it.small) }
        LinkName(media, post)
    }
}

@Composable
private fun LinkName(media: Preview, post: Post) = Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(if (post.waits) Icons.Film else Icons.Link, colors.quiet, Modifier.padding(end = 8.dp), 16.dp)
    Label(if (post.waits) "Reddit is still preparing this video" else media.from.ifEmpty { post.domain }, Modifier.weight(1f), 14, colors.text, FontWeight.Medium, 1)
}

@Composable
private fun Thumb(app: App, post: Post, held: Held, side: Dp, modifier: Modifier) {
    val shape = RoundedCornerShape(8.dp)
    val still = when (val media = post.media) { is Video -> media.poster; is Stills -> media.items.first().small.ifEmpty { media.items.first().url }; is Preview -> media.items.firstOrNull()?.let { it.small.ifEmpty { it.url } }.orEmpty(); null -> "" }
    if (still.isEmpty()) { if ((LocalView.current ?: app.appearance.density) == Density.CLASSIC || post.media != null) Box(modifier.size(side).background(colors.field, shape), Alignment.Center) { Icon(if (post.media is Preview) Icons.Link else Icons.Text, colors.quiet) }; return }
    if (app.covers(post, held)) { Box(modifier.size(side).background(colors.field, shape), Alignment.Center) { Icon(Icons.EyeOff, colors.quiet) }; return }
    Box(modifier.size(side).clip(shape).clickable(role = Role.Button, onClickLabel = "Open media") {
        when (val media = post.media) { is Video -> app.open(ViewerScreen(video = media, post = post)); is Stills -> app.open(ViewerScreen(media.items, 0, post)); else -> app.article(post) }
    }, Alignment.Center) {
        if (app.appearance.tapMedia) Icon(Icons.Photo, colors.quiet)
        else Picture(still, 320, Modifier.fillMaxSize(), label = "Preview")
        if (post.media is Video) Icon(Icons.Play, Color.White, Modifier.background(Color.Black.copy(alpha = .6f), CircleShape).padding(6.dp), 16.dp)
        if (post.media is Stills && post.media.items.size > 1) Label(post.media.items.size.toString(), Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = .65f), RoundedCornerShape(topStart = 6.dp)).padding(horizontal = 5.dp), 11, Color.White, FontWeight.Bold)
    }
}

/** A poll. Its options can be chosen until the reader has voted, and then they show the results. */
@Composable
fun PollBox(app: App, live: Live, post: Post, first: Poll, modifier: Modifier = Modifier) = Column(modifier.padding(top = 8.dp).fillMaxWidth().border(1.dp, colors.line, Corner).padding(12.dp), Arrangement.spacedBy(8.dp)) {
    val held = live.marks.of(post.id)
    val poll = held.poll ?: first
    val asks = poll.options.any { it.id.isNotEmpty() }
    var choice by remember(post.id) { mutableStateOf("") }
    val fill = colors.field
    val lit = colors.accent
    for (option in poll.options) {
        val share = if (poll.total > 0 && !asks) option.votes.coerceAtLeast(0).toFloat() / poll.total else 0f
        val picked = asks && option.id == choice
        val shape = RoundedCornerShape(8.dp)
        Row(Modifier.fillMaxWidth().heightIn(min = if (asks) 48.dp else 40.dp).clip(shape).border(1.dp, if (picked) lit else colors.line, shape)
            .drawBehind { drawRect(fill, size = size.copy(width = size.width * share)) }
            .then(if (asks) Modifier.selectable(picked, !held.voting, Role.RadioButton) { choice = option.id } else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(option.text, Modifier.weight(1f), 15, colors.text, if (option.chosen || picked) FontWeight.Bold else FontWeight.Normal)
            if (option.chosen || picked) Icon(Icons.Check, lit, Modifier.padding(horizontal = 6.dp), 16.dp, if (option.chosen) "Your vote" else null)
            if (!asks && option.votes >= 0) Label(short(option.votes), size = 13, color = colors.quiet)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("${short(poll.total)} ${if (poll.total == 1L) "vote" else "votes"}" + if (!poll.open) " · Closed" else if (poll.ends > 0) " · Ends ${date(poll.ends)}" else "", Modifier.weight(1f), 13, colors.quiet)
        if (asks) Pill(if (held.voting) "Voting…" else "Vote", quiet = choice.isEmpty() || held.voting) { poll.options.find { it.id == choice }?.let { live.marks.ballot(post, poll, it) } }
    }
}

@Composable
fun CrossBox(app: App, cross: Cross, modifier: Modifier = Modifier, opens: Boolean = true) =
    Row(modifier.padding(top = 8.dp).fillMaxWidth().clip(Corner).border(1.dp, colors.line, Corner).clickable(opens, role = Role.Button, onClickLabel = "Open original post") { app.follow(cross.path) }.padding(12.dp)) {
        Column(Modifier.weight(1f)) {
            Label("Crossposted from ${cross.sub}", size = 13, color = colors.quiet, lines = 1)
            Label(cross.title, Modifier.padding(top = 4.dp), 15, colors.text, FontWeight.SemiBold, 3)
            if (cross.text.isNotEmpty()) Label(cross.text, Modifier.padding(top = 4.dp), 14, colors.quiet, lines = 3)
        }
        cross.still?.let { Picture(it.small.ifEmpty { it.url }, 320, Modifier.padding(start = 12.dp).size(72.dp), RoundedCornerShape(8.dp)) }
    }

/** The flairs that the post's community offers. */
@Composable
fun FlairSheet(app: App, live: Live, post: Post) {
    val held = live.marks.of(post.id)
    val now = held.flair ?: post.flair
    var offered by remember { mutableStateOf<Answer?>(null) }
    LaunchedEffect(post.id) { offered = live.reader.read("flairs", "name" to post.sub) }
    val flairs = offered?.rows.orEmpty().filterIsInstance<Flair>()
    fun pick(flair: Flair?) { app.hide(); live.marks.flair(post, flair) }
    SheetTitle("Flair")
    when {
        offered == null -> Label("Loading…", Modifier.padding(24.dp), 15, colors.quiet)
        offered?.good != true -> Label("The flairs didn’t load. Try again in a moment.", Modifier.padding(24.dp), 15, colors.quiet)
        flairs.isEmpty() -> Label("r/${post.sub} has no flairs to choose from.", Modifier.padding(24.dp), 15, colors.quiet)
        else -> {
            if (offered?.head?.optBoolean("required") != true) SheetChoice("None", now.isEmpty()) { pick(null) }
            for (one in flairs) SheetChoice(one.text, one.text == now) { pick(one) }
        }
    }
}

/** Everything that can be done with a post. */
@Composable
fun PostSheet(app: App, live: Live, post: Post) {
    val held = live.marks.of(post.id)
    fun act(run: () -> Unit) { app.hide(); run() }
    val own = post.author == live.account.self?.name
    SheetRow(if (held.saved) "Remove from saved" else "Save", if (held.saved) Icons.BookmarkFill else Icons.Bookmark) { act { live.marks.save(post.id, post.sub) } }
    if (own) {
        if (post.type == "text" || post.body != null) SheetRow("Edit post", Icons.Edit) { act { app.open(EditScreen(post.id, post.sub, post.path, post.body, post.cut, held.edited)) } }
        SheetRow(if (held.replies) "Turn reply notifications off" else "Turn reply notifications on", Icons.Bell) { act { live.marks.replies(post.id, post.sub) } }
        SheetRow(if (held.nsfw) "Remove NSFW mark" else "Mark as NSFW", Icons.Eye) { act { live.marks.adult(post.id) } }
        SheetRow(if (held.spoiler) "Remove spoiler mark" else "Mark as spoiler", Icons.EyeOff) { act { live.marks.spoiler(post.id) } }
        if (!post.sub.startsWith("u_")) SheetRow("Change flair", Icons.Tag) { app.show { FlairSheet(app, live, post) } }
    } else SheetRow(if (held.followed) "Stop following post" else "Follow post", Icons.Bell) { act { live.marks.follow(post.id, post.sub) } }
    SheetRow(if (held.hidden) "Show post again" else "Hide post", Icons.EyeOff) { act { live.marks.hide(post.id, !held.hidden) } }
    if (post.flair.isNotEmpty() && !post.personal) SheetRow("More with ${post.flair}", Icons.Tag) {
        app.open(SearchScreen("flair:\"${post.flair.replace("\"", "")}\"", post.sub))
    }
    if (!post.personal && post.subId.isNotEmpty()) {
        val muted = live.marks.community(post.sub).muted
        SheetRow(if (muted) "Unmute ${post.subName}" else "Mute ${post.subName}", Icons.EyeOff) {
            app.ask(if (muted) "Unmute ${post.subName}?" else "Mute ${post.subName}?", "This changes which communities appear in your Reddit feeds.", if (muted) "Unmute" else "Mute") { live.marks.mute(post.sub, post.subId) }
        }
    }
    if (post.suggested.isNotEmpty()) SheetRow("Show fewer posts like this", Icons.VoteDown) { act { live.marks.fewer(post) } }
    if (post.crosspostable) SheetRow("Crosspost", Icons.Cross) { act { app.member("crosspost") { app.open(ComposeScreen("", post)) } } }
    SheetRow("Share", Icons.Share) { act { app.share(post.path) } }
    SheetRow("Copy link", Icons.Copy) { act { app.copy(Site.ORIGIN + post.path, "Link") } }
    if (post.text.isNotEmpty() || post.body != null) SheetRow("Copy text", Icons.Text) { act { app.copy(post.title + "\n\n" + (held.edited ?: post.body?.let(::plain) ?: post.text), "Text") } }
    if (!post.gone && !post.personal) SheetRow("Open u/${post.author}", Icons.Person) { app.open(ProfileScreen(post.author)) }
    if (!own && !post.gone) SheetRow("Block u/${post.author}", Icons.Block) { act { app.member("block people") { live.marks.block(post.author, post.authorId) } } }
    if (own) SheetRow("Post insights on Reddit", Icons.Globe) { app.reveal(post.path, "Post insights") }
    if (!own && !post.gone) SheetRow("Get help for the author", Icons.Person) {
        app.ask("Open this profile on Reddit?", "Choose Get them help and support in the profile menu if Reddit offers it.", "Open profile") { app.reveal(Site.user(post.author), "Help and support") }
    }
    if (!own) SheetRow("Report on Reddit", Icons.Flag, colors.danger) { app.reveal(post.path, "Report this post") }
    if (own) SheetRow("Delete post", Icons.Trash, colors.danger) { app.ask("Delete this post?", "It can’t be brought back.", "Delete") { live.marks.delete(post.id, post.sub) } }
    SheetRow("Open on Reddit", Icons.Globe) { app.reveal(post.path, "Reddit") }
}

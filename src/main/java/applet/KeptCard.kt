package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

/**
 * A post that this phone keeps. It is read from the phone alone, so nothing on it asks Reddit for anything: it has no votes,
 * no menu and no page of its own. Only its last button goes to Reddit.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeptCard(app: App, live: Live, row: KeptPost) {
    if (live.marks.of(row.id).gone) return
    val post = row.post
    val edge = Modifier.padding(horizontal = 16.dp)
    var bare by rememberSaveable(row.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(colors.card).ruled().padding(top = 10.dp, bottom = 6.dp)) {
        Row(edge.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val side = 30.dp
            val shape = if (post.personal) CircleShape else if (colors.square) RoundedCornerShape(3.dp) else RoundedCornerShape(side * .22f)
            KeptPicture(live, row, post.icon, 90, Modifier.padding(end = 10.dp).size(side), shape) { Box(Modifier.padding(end = 10.dp)) { Avatar("", side, name = post.subName) } }
            Column {
                Label(post.subName, size = 14, weight = FontWeight.Bold, lines = if (largeText) 3 else 1)
                Label(listOf(if (post.personal) "" else "u/${post.author}", ago(post.at)).filter { it.isNotEmpty() }.joinToString(" · "), size = 13, color = colors.quiet, lines = if (largeText) 3 else 1)
            }
        }
        Label(post.title, edge.semantics { heading() }, 17, weight = FontWeight.Bold, height = 23f)
        if (post.locked || post.archived || post.affiliate || post.spoiler == true || post.flair.isNotEmpty()) FlowRow(edge.padding(top = 8.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(4.dp)) {
            if (post.locked) Badge("Locked", Icons.Lock)
            if (post.archived) Badge("Archived", Icons.Archive)
            if (post.spoiler == true) Badge("Spoiler", Icons.EyeOff)
            if (post.affiliate) Badge("Brand affiliate")
            if (post.flair.isNotEmpty()) Badge(post.flair)
        }
        if (post.spoiler == true && !bare) { if (!post.bare) Pill("Show spoiler", edge.padding(top = 10.dp), quiet = true, glyph = Icons.EyeOff) { bare = true } }
        else {
            post.media?.let { Stored(live, row, it) }
            Told(row, edge)
            post.poll?.let { Counted(it, edge) }
        }
        val counts = listOfNotNull(if (post.hidden) null else "${short(post.score)} ${if (post.score == 1L) "vote" else "votes"}", post.comments?.let { counted(it, "comment") }).joinToString(" and ")
        Label((if (counts.isEmpty()) "Saved " else "$counts, ") + lately(row.at), edge.padding(top = 10.dp), 14, colors.quiet)
        FlowRow(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp), Arrangement.spacedBy(8.dp), Arrangement.Center) {
            Pill("Open on Reddit", Modifier.align(Alignment.CenterVertically), quiet = true, glyph = Icons.Link) { app.reveal(post.path, "Reddit") }
            Tap(Icons.Share, "Share", tint = colors.quiet, size = 22.dp) { app.share(post.path) }
        }
    }
}

/** What it says. A long text opens in its place. */
@Composable
private fun Told(row: KeptPost, edge: Modifier) {
    val post = row.post
    var whole by rememberSaveable(row.id) { mutableStateOf(false) }
    // Its links are only words here, and pictures inside the text weren't kept.
    val body = remember(post) { post.body.orEmpty().filter { it.type != "img" && it.type != "film" }.map { it.copy(words = it.words.still(), cells = it.cells.map { cells -> cells.map(Words::still) }) } }
    val brief = remember(post) { if (body.isEmpty()) post.text else glance(body) }
    if (brief.isEmpty()) return
    val long = body.isNotEmpty() && (brief.length > 280 || body.size > 3 || body.any { it.words.hides || it.type == "table" })
    if (whole && long) Prose(body, edge.padding(top = 6.dp), 15, open = { })
    else Label(brief, edge.padding(top = 6.dp), 15, colors.quiet, lines = if (long) 4 else Int.MAX_VALUE, height = 23f)
    if (long) Pill(if (whole) "Show less" else "Read all", edge.padding(top = 8.dp), quiet = true) { whole = !whole }
    val more = listOfNotNull(if (post.cut) "The rest of the text" else null, if (post.body.orEmpty().any { it.type == "img" || it.type == "film" }) "What the text shows" else null)
    if (more.isNotEmpty()) Label(more.joinToString(" and ").replace("and What", "and what") + " wasn’t kept.", edge.padding(top = 6.dp), 13, colors.quiet)
}

private fun Words.still() = if (!links) this else copy(marks = marks.mapNotNull { if (it.link.isEmpty()) it else if (it.marks == 0) null else it.copy(link = "") })

/** The pictures that were kept, or that of a video or a link. */
@Composable
private fun Stored(live: Live, row: KeptPost, media: Media) {
    val shots = remember(media) { Offline.shots(media) }
    val ratio = when (media) { is Video -> media.ratio; is Stills -> 0f; is Preview -> 1.91f }
    val many = shots.size > 1
    Row(Modifier.padding(top = 10.dp).fillMaxWidth().then(if (many) Modifier.horizontalScroll(rememberScrollState()) else Modifier).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        shots.forEachIndexed { index, shot ->
            val shape = (if (media is Stills) shot.ratio else ratio).takeIf { it > 0 }?.coerceIn(.5f, 2.4f) ?: 1.33f
            val word = if (media is Video) "Picture of a video" else shot.text.ifEmpty { if (many) "Picture ${index + 1}" else "Picture" }
            val place = if (many) Modifier.height(240.dp).aspectRatio(shape, true) else Modifier.fillMaxWidth().aspectRatio(shape)
            KeptPicture(live, row, shot.url, 1080, place, Corner, word) {
                Box(place.clip(Corner).background(colors.field), Alignment.Center) { Label("This picture isn’t on your phone", Modifier.padding(12.dp), 13, colors.quiet) }
            }
        }
    }
    val said = when (media) {
        is Video -> "Videos aren’t kept. This one plays on Reddit."
        is Stills -> if (media.items.size > shots.size) "${counted((media.items.size - shots.size).toLong(), "more picture")} on Reddit" else ""
        is Preview -> row.post.domain.let { if (it.isEmpty()) "Leads to another page" else "Leads to $it" }
    }
    if (said.isNotEmpty()) Label(said, Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp), 13, colors.quiet)
}

/** A poll as it stood. Voting is on Reddit. */
@Composable
private fun Counted(poll: Poll, edge: Modifier) = Column(edge.padding(top = 8.dp).fillMaxWidth().border(1.dp, colors.line, Corner).padding(12.dp), Arrangement.spacedBy(8.dp)) {
    for (option in poll.options) Row(Modifier.fillMaxWidth().semantics(true) { }, verticalAlignment = Alignment.CenterVertically) {
        Label(option.text, Modifier.weight(1f), 15)
        if (option.votes >= 0 && option.id.isEmpty()) Label(short(option.votes), Modifier.padding(start = 12.dp), 13, colors.quiet)
    }
    Label("Poll · ${counted(poll.total, "vote")}", size = 13, color = colors.quiet)
}

/** A picture from the files that were kept with [row], or [missing] when it isn't one of them. */
@Composable
private fun KeptPicture(live: Live, row: KeptPost, url: String, width: Int, modifier: Modifier, shape: Shape, label: String = "", missing: @Composable () -> Unit) {
    val images = LocalImages.current
    var picture by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    var sought by remember(url) { mutableStateOf(url.isEmpty()) }
    val covered = live.account.covered
    LaunchedEffect(url, covered) {
        if (covered || picture != null || url.isEmpty()) return@LaunchedEffect
        picture = live.offline.picture(row.feed, url)?.let { images.open(it, width) }
        sought = true
    }
    val shown = picture
    if (shown == null && sought) missing()
    else Canvas(modifier.then(if (label.isEmpty()) Modifier else Modifier.semantics { contentDescription = label }).clip(shape).background(colors.field)) { shown?.let { fill(it, 1f, true) } }
}

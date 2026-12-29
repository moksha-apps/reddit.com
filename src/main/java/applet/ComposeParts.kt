package applet

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** What a post is made of. [word] is Reddit's own name for it. */
enum class Kind(val label: String, val glyph: Glyph, val word: String) {
    TEXT("Text", Icons.Letter, "TEXT"), PHOTO("Images", Icons.Photo, "IMAGE"), VIDEO("Video", Icons.Film, "VIDEO"), LINK("Link", Icons.Link, "LINK"), POLL("Poll", Icons.Poll, "POLL")
}

/** The five kinds side by side. The ground glides to the chosen one, and a kind the community does not take is faint. */
@Composable
fun Kinds(chosen: Kind, allowed: (Kind) -> Boolean, choose: (Kind) -> Unit) {
    val at = animateFloatAsState(chosen.ordinal.toFloat(), Motion.tab(), label = "kind")
    val ground = colors.strong
    // Five words share one narrow row, so they stop growing before they would be cut.
    val scale = LocalDensity.current.fontScale
    val word = (if (scale > 1.5f) 12 * 1.5f / scale else 12f).toInt()
    Row(Modifier.fillMaxWidth().padding(8.dp).drawBehind {
        val wide = size.width / Kind.entries.size
        drawRoundRect(ground, Offset(at.value * wide, 0f), Size(wide, size.height), CornerRadius(3.dp.toPx()))
    }) {
        for (one in Kind.entries) {
            val on = one == chosen
            val ink = if (on) colors.onStrong else colors.quiet.copy(alpha = if (allowed(one)) 1f else .45f)
            Column(Modifier.weight(1f).heightIn(min = 54.dp).selectable(on, role = Role.Tab) { choose(one) }, Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(one.glyph, ink, size = 20.dp)
                Label(one.label, Modifier.padding(top = 4.dp), word, ink, FontWeight.Bold, 1)
            }
        }
    }
}

/** The flairs of a community as chips. Choosing the chosen one again takes it away, unless the community needs one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Flairs(flairs: List<Flair>, chosen: (Flair) -> Boolean, needed: Boolean, pick: (Flair?) -> Unit) {
    Eyebrow(if (needed) "Flair (this community needs one)" else "Flair")
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        for (one in flairs) Chip(one.text, on = chosen(one)) { if (!chosen(one)) pick(one) else if (!needed) pick(null) }
    }
}

/** Where a post can go: the reader's own page, a community they joined, or any other they look for. */
class PickScreen(private val title: String, private val pick: (String) -> Unit) : Screen {
    override val key = "pick"
    override val bare = true
    override val rises = true
    private var filter by mutableStateOf("")
    private var others by mutableStateOf<List<Community>>(emptyList())
    private var looking by mutableStateOf(false)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        val focus = LocalFocusManager.current
        val words = filter.trim()
        fun choose(name: String) { focus.clearFocus(); pick(name); app.leave() }
        LaunchedEffect(Unit) { live.mine.start() }
        LaunchedEffect(words) {
            if (words.length < 2) { others = emptyList(); looking = false; return@LaunchedEffect }
            looking = true
            delay(Motion.typing)
            live.reader.read("search", "at" to Site.search(words, "communities", "", "", "")).let { if (it.good) others = it.rows.filterIsInstance<Community>() }
            looking = false
        }
        TopBar(app, title, close = true) { }
        Field(filter, { filter = it }, "Find a community", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), one = true, glyph = Icons.Search, capitals = false)
        val mine = live.mine.communities.filter { it.name.contains(words, true) }
        val rest = others.filter { found -> mine.none { it.id == found.id } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            if (words.isEmpty()) live.account.self?.let { self -> item("self") { Place("u/${self.name}", "Your profile", live.mine.picture, false) { choose("u_${self.name}") } } }
            items(mine, { it.id }) { one -> Place("r/${one.name}", "Joined", one.icon, true, Modifier.animateItem()) { choose(one.name) } }
            items(rest, { it.id }) { one -> Place("r/${one.name}", one.text, one.icon, true, Modifier.animateItem()) { choose(one.name) } }
            if (looking || !live.mine.loaded && !live.mine.failed) item("wait") { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { Ring() } }
            else if (words.length > 1 && mine.isEmpty() && rest.isEmpty()) item("none") { Blank("No community by that name", "Check the spelling, or try fewer letters.", art = Art.DUNES) }
        }
    }

    @Composable
    private fun Place(name: String, detail: String, icon: String, square: Boolean, modifier: Modifier = Modifier, open: () -> Unit) =
        ListRow(open, modifier, lead = { Avatar(icon, 36.dp, name = name.drop(2), square = square) }) {
            Label(name, size = 15, weight = FontWeight.Bold, lines = 1)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 1.dp), 13, colors.quiet, lines = 2)
        }
}

/** The post that is posted again somewhere else. */
@Composable
fun Origin(post: Post, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth().clip(colors.box).background(colors.page).border(1.dp, colors.edge, colors.box).padding(horizontal = 13.dp, vertical = 11.dp).semantics(mergeDescendants = true) { }) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Avatar(post.icon, 22.dp, Modifier.padding(end = 8.dp), post.sub, square = !post.personal)
        Label(listOf(post.subName, "u/${post.author}").distinct().joinToString(" · "), size = 13, color = colors.quiet, lines = 1)
    }
    Label(post.title, Modifier.padding(top = 5.dp), 16, weight = FontWeight.Bold, lines = 4, height = 22f)
    Label(listOf(counted(post.score, "vote").takeUnless { post.hidden }, post.comments?.let { counted(it, "comment") }).filterNotNull().joinToString(" · "), Modifier.padding(top = 2.dp), 13, colors.quiet)
}

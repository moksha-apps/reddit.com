package applet

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How each kind of row looks in a list. */
@Composable
fun RowView(app: App, live: Live, row: applet.Row, inside: String = "") {
    when (row) {
        is Post -> PostCard(app, live, row, inside)
        is Story -> Column {
            PostCard(app, live, row.discussions.first(), inside)
            Line("More discussions of this story", counted(row.discussions.size.toLong(), "post"), glyph = Icons.Comment) {
                app.show {
                    SheetTitle("Discussions")
                    for (post in row.discussions) {
                        val title = when {
                            post.spoiler -> "Spoiler"
                            post.nsfw -> "Adult post"
                            else -> post.title
                        }
                        Line(post.subName, title, glyph = Icons.Comment) {
                            app.open(ThreadScreen(post.id, post.sub, start = post))
                        }
                    }
                }
            }
        }
        is Said -> SaidCard(app, live, row)
        is Found -> FoundCard(app, live, row)
        is Community -> CommunityRow(app, live, row)
        is Person -> PersonRow(app, row)
        is Tiles -> TileRow(app, live, row, 150.dp)
        is Custom -> Line(row.name, "Custom feed", row.icon, Icons.Folder) { app.open(CustomScreen(row.path, row.name)) }
        is Topic -> Line(row.name, "", "", Icons.Tag) { app.open(TopicScreen(row.path, row.name)) }
        is Heading -> Head(row.title)
        is Notice -> NoticeRow(app, row)
        is Message -> MessageRow(app, row)
        is Body -> Box(Modifier.fillMaxWidth().background(colors.card).padding(16.dp)) { Prose(row.body, open = app::follow, show = { app.show(it) }) }
        is Rule -> RuleRow(app, row)
        is Trophy -> Line(row.name, row.text, row.icon, Icons.Star, null)
        else -> Unit
    }
}

/** The heading over a group of results or suggestions. */
@Composable
fun Head(text: String, link: String = "", run: () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 10.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(text, Modifier.weight(1f).semantics { heading() }, 18, colors.text, FontWeight.Bold)
        if (link.isNotEmpty()) TextButton(link, size = 14, action = run)
    }

/** The frame of every row in a list: something in front, words, and something behind, over a thin line. */
@Composable
fun ListRow(open: (() -> Unit)?, modifier: Modifier = Modifier, label: String? = null, lead: (@Composable () -> Unit)? = null, trail: (@Composable () -> Unit)? = null, words: @Composable ColumnScope.() -> Unit) =
    Row(modifier.fillMaxWidth().background(colors.card).ruled().then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = label, onClick = open)).heightIn(min = 56.dp)
        .padding(start = 16.dp, end = if (trail == null) 16.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        lead?.let { Box(Modifier.padding(end = 12.dp)) { it() } }
        Column(Modifier.weight(1f).padding(vertical = 11.dp), content = words)
        trail?.let { Box(Modifier.padding(start = 8.dp)) { it() } }
    }

/** A plain line with a picture or a drawing in front. */
@Composable
fun Line(title: String, detail: String = "", icon: String = "", glyph: Glyph? = null, open: (() -> Unit)?) = ListRow(open, lead = when {
    icon.isNotEmpty() -> ({ Avatar(icon, 32.dp) })
    glyph != null -> ({ Icon(glyph, colors.quiet, size = 21.dp) })
    else -> null
}, trail = if (open == null) null else ({ Icon(Icons.Right, colors.quiet, Modifier.padding(end = 8.dp), 17.dp) })) {
    Label(title, size = 15, weight = FontWeight.Medium)
    if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, colors.quiet, lines = 3)
}

/** A comment on its own: where it was said, what it says, and how it was received. */
@Composable
fun SaidCard(app: App, live: Live, row: Said) {
    val held = live.marks.of(row.id)
    if (held.gone) return
    val place = row.sub.let { if (it.isEmpty() || it.startsWith("r/") || it.startsWith("u/")) it else "r/$it" }
    Column(Modifier.fillMaxWidth().background(colors.card).ruled().clickable(role = Role.Button, onClickLabel = "Open comment") { app.follow(row.path) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Label(listOf(place, row.title).filter { it.isNotEmpty() }.joinToString(" · "), size = 13, color = colors.quiet, lines = 1)
        Label(held.edited ?: row.text, Modifier.padding(vertical = 5.dp), 15, lines = 6, height = 22f)
        Label(listOf(if (row.author.isEmpty()) "" else "u/${row.author.removePrefix("u/")}", counted(held.score, "vote"), ago(row.at)).filter { it.isNotEmpty() }.joinToString(" · "), size = 13, color = colors.quiet, lines = 1)
    }
}

/** What search tells of a post, as a post. Its writer, its whole text and its video are only known once it is open. */
private val Found.post get() = Post(id, "", title, path, "", "", "", true, sub, subName, "", icon, score, false, comments, 0, 0f, at, "", "", nsfw, spoiler, false, false, false, "",
    0, false, false, false, false, "", "", null, true, null, null, null, "", false, false)

@Composable
fun FoundCard(app: App, live: Live, row: Found) {
    val post = remember(row) { row.post }
    val held = live.marks.of(row.id)
    if (held.gone || held.hidden) return
    val opened = row.id in live.data.openedIds
    val open = { app.open(ThreadScreen(row.id, row.sub)) }
    Column(Modifier.fillMaxWidth().background(colors.card).ruled().semantics { if (opened) stateDescription = "Opened before" }.clickable(role = Role.Button, onClickLabel = "Open post", onClick = open)) {
        PostHead(app, live, post, "", { app.show { PostSheet(app, live, post) } })
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Label(row.title, Modifier.weight(1f), 16, if (opened) colors.quiet else colors.text, FontWeight.Bold, 3, height = 21f)
            if (row.image.isNotEmpty()) Shot(app, row, held, Modifier.padding(start = 12.dp).size(84.dp, 64.dp).clip(Corner))
        }
        Flags(post, held, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        PostBar(app, live, post, reply = open)
    }
}

/** The picture of a found post, unless it should stay covered. */
@Composable
private fun Shot(app: App, row: Found, held: Held, modifier: Modifier, wide: Int = 320) = Box(modifier.background(colors.field), Alignment.Center) {
    if (app.covers(row.post, held)) Icon(Icons.EyeOff, colors.quiet, label = "Hidden picture")
    else Picture(row.image, wide, Modifier.fillMaxSize(), label = "Preview")
}

/** Rows that share one line of a grid. */
class Tiles(val items: List<applet.Row>, val columns: Int) : applet.Row { override val id = "tiles:" + items.first().id }

/** Puts what has a picture into lines of [columns]. */
fun tiles(rows: List<applet.Row>, columns: Int): List<applet.Row> = rows.filter { it is Found && it.image.isNotEmpty() || it is Post && it.media != null }.chunked(columns) { Tiles(it.toList(), columns) }

@Composable
fun TileRow(app: App, live: Live, row: Tiles, height: Dp, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth().padding(bottom = 3.dp), Arrangement.spacedBy(3.dp)) {
        for (one in row.items) {
            val place = Modifier.weight(1f).height(height)
            when (one) {
                is Found -> Shot(app, one, live.marks.of(one.id), place.clickable(role = Role.Button) { app.open(ThreadScreen(one.id, one.sub)) }.semantics { contentDescription = one.title }, 480)
                is Post -> PostTile(app, live, one, place)
                else -> Unit
            }
        }
        repeat(row.columns - row.items.size) { Spacer(Modifier.weight(1f)) }
    }

@Composable
fun CommunityRow(app: App, live: Live, row: Community, star: Boolean = false, seen: () -> Unit = {}) {
    val tie = live.marks.community(row.name)
    ListRow({ seen(); app.open(CommunityScreen(row.name)) }, lead = { Avatar(row.icon, 36.dp, name = row.name, square = true) }, trail = {
        if (star) Tap(if (tie.favorite) Icons.StarFill else Icons.Star, if (tie.favorite) "Remove from favorites" else "Add to favorites", Modifier.pops(tie.favorite), if (tie.favorite) colors.accent else colors.quiet, 22.dp) { live.marks.favorite(row.name, row.id) }
        else JoinButton(tie.joined, Modifier.padding(end = 8.dp)) { live.marks.join(row.name, row.id) }
    }) {
        Label("r/${row.name}", size = 15, weight = FontWeight.Bold, lines = 1)
        if (row.weekly > 0) Label(counted(row.weekly, "weekly visitor"), Modifier.padding(top = 1.dp), 13, colors.quiet, lines = 1)
        if (row.text.isNotEmpty()) Label(row.text, Modifier.padding(top = 2.dp), 13, colors.quiet, lines = 2)
    }
}

@Composable
private fun PersonRow(app: App, row: Person) = ListRow({ app.open(ProfileScreen(row.name)) }, lead = { Avatar(row.icon, 40.dp, name = row.name) }, trail = { Icon(Icons.Right, colors.quiet, Modifier.padding(end = 8.dp), 17.dp) }) {
    Label("u/${row.name}", size = 15, weight = FontWeight.Bold, lines = 1)
    if (row.karma > 0) Label("${short(row.karma)} karma", Modifier.padding(top = 2.dp), 13, colors.quiet, lines = 1)
}

@Composable
private fun NoticeRow(app: App, row: Notice) =
    Row(Modifier.fillMaxWidth().background(if (row.fresh) colors.unread else colors.card).ruled().clickable(role = Role.Button) { app.follow(row.path) }.padding(16.dp).semantics { if (row.fresh) stateDescription = "Unread" }) {
        Avatar(row.icon, 36.dp, Modifier.padding(end = 12.dp), row.title)
        Column(Modifier.weight(1f)) {
            Label(row.title, size = 15, weight = if (row.fresh) FontWeight.Bold else FontWeight.Medium, lines = 3)
            if (row.text.isNotEmpty()) Label(row.text, Modifier.padding(top = 2.dp), 14, colors.quiet, lines = 3)
            Label(ago(row.at), Modifier.padding(top = 4.dp), 13, if (row.fresh) colors.danger else colors.quiet, if (row.fresh) FontWeight.Medium else FontWeight.Normal, mono = true)
        }
    }

@Composable
private fun MessageRow(app: App, row: Message) {
    var open by remember { mutableStateOf(false) }
    val sent = row.author.equals(app.live?.account?.self?.name, true)
    val who = if (sent && row.to.isNotEmpty()) "To " + row.to else if (row.author.isEmpty()) "" else "u/" + row.author
    val whom = if (row.author.isNotEmpty()) "u/${row.author}" else row.sub
    Column(Modifier.fillMaxWidth().background(if (row.fresh) colors.unread else colors.card).ruled().clickable(role = Role.Button) { if (row.path.isNotEmpty()) app.follow(row.path) else open = !open }.padding(16.dp).semantics { if (row.fresh) stateDescription = "Unread" }) {
        Label(row.title, size = 16, weight = if (row.fresh) FontWeight.Bold else FontWeight.Bold, lines = 2)
        Label(listOf(who, row.sub, ago(row.at)).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 2.dp, bottom = 6.dp), 13, colors.quiet)
        if (open || row.path.isEmpty() && row.body.size < 3) Prose(row.body, size = 15, open = app::follow) else Label(glance(row.body), size = 15, lines = 3, height = 21f)
        // Only a message can be answered with one. A reply to a comment belongs in its thread.
        if (row.path.isEmpty() && whom.isNotEmpty() && !sent) Pill("Reply", Modifier.padding(top = 8.dp), quiet = true) { app.open(MessageScreen(whom, if (row.title.startsWith("re:", true)) row.title else "re: ${row.title}")) }
    }
}

@Composable
private fun RuleRow(app: App, row: Rule) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(colors.card).ruled().animateContentSize(Motion.grow()).clickable(enabled = row.body.isNotEmpty(), role = Role.Button) { open = !open }.semantics { if (row.body.isNotEmpty()) stateDescription = if (open) "Expanded" else "Collapsed" }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("${row.id.substringAfter(':').toIntOrNull()?.plus(1) ?: ""}. ${row.title}", Modifier.weight(1f), 15, weight = FontWeight.Bold)
            if (row.body.isNotEmpty()) Icon(if (open) Icons.Up else Icons.Down, colors.quiet, size = 16.dp)
        }
        if (open) Prose(row.body, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), 15, open = app::follow)
    }
}

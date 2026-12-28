package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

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

@Composable
fun Head(text: String) = Label(text.uppercase(), Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 10.dp).semantics { heading() }, 11, colors.danger, FontWeight.Medium, mono = true, spacing = 0.08.em)

/** A plain line with a picture or a drawing in front. */
@Composable
fun Line(title: String, detail: String = "", icon: String = "", glyph: Glyph? = null, open: (() -> Unit)?) =
    Row(Modifier.fillMaxWidth().background(colors.card).then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClick = open)).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon.isNotEmpty()) Avatar(icon, 32.dp, Modifier.padding(end = 12.dp)) else glyph?.let { Box(Modifier.padding(end = 12.dp).size(32.dp), Alignment.Center) { Icon(it, colors.quiet) } }
        Column(Modifier.weight(1f)) {
            Label(title, size = 16, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, size = 13, color = colors.quiet, lines = 3)
        }
        if (open != null) Icon(Icons.Right, colors.quiet, size = 18.dp)
    }

@Composable
fun SaidCard(app: App, live: Live, row: Said) {
    val held = live.marks.of(row.id)
    if (held.gone) return
    Column(Modifier.padding(bottom = 1.dp).fillMaxWidth().background(colors.card).clickable(role = Role.Button) { app.follow(row.path) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(row.icon, 20.dp, Modifier.padding(end = 6.dp), row.sub, square = true)
            Label(listOf(row.sub.let { if (it.isEmpty() || it.startsWith("r/") || it.startsWith("u/")) it else "r/$it" }, ago(row.at)).filter { it.isNotEmpty() }.joinToString(" · "), size = 13, color = colors.quiet, lines = 1)
        }
        Label(row.title, Modifier.padding(top = 6.dp), 15, colors.quiet, FontWeight.Medium, 2)
        Row(Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Label(row.author, size = 13, weight = FontWeight.SemiBold)
                Label(held.edited ?: row.text, Modifier.padding(top = 2.dp), 15, lines = 6, height = 22f)
                Label(counted(held.score, "point"), Modifier.padding(top = 6.dp), 13, colors.quiet)
                if (row.post.startsWith("t3_") && row.post.length > 3) Pill("Parent post", quiet = true) { app.open(ThreadScreen(row.post)) }
            }
        }
    }
}

@Composable
fun FoundCard(app: App, live: Live, row: Found) =
    Row(Modifier.padding(bottom = 1.dp).fillMaxWidth().background(colors.card).clickable(role = Role.Button) { app.follow(row.path) }.padding(16.dp)) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(row.icon, 20.dp, Modifier.padding(end = 6.dp), row.subName, square = true)
                Label("${row.subName} · ${ago(row.at)}", size = 13, color = colors.quiet, lines = 1)
            }
            val opened = row.id in live.data.openedIds
            if (opened) Badge("Previously opened", Icons.Clock)
            Label(row.title, Modifier.padding(vertical = 6.dp), 16, if (opened) colors.quiet else colors.text, FontWeight.SemiBold, 3, height = 22f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.nsfw) Label("NSFW · ", size = 13, color = colors.danger, weight = FontWeight.SemiBold)
                if (row.spoiler) Label("Spoiler · ", size = 13, color = colors.quiet)
                Label("${counted(row.score, "vote")} · ${counted(row.comments, "comment")}", size = 13, color = colors.quiet)
            }
        }
        if (row.image.isNotEmpty()) {
            val shape = RoundedCornerShape(8.dp)
            if ((row.nsfw && app.appearance.blur || row.spoiler)) Box(Modifier.padding(start = 12.dp).size(80.dp).background(colors.field, shape), Alignment.Center) { Icon(Icons.EyeOff, colors.quiet) }
            else Picture(row.image, 320, Modifier.padding(start = 12.dp).size(80.dp), shape, "Preview")
        }
    }

@Composable
fun CommunityRow(app: App, live: Live, row: Community, star: Boolean = false) {
    val tie = live.marks.community(row.name)
    Row(Modifier.fillMaxWidth().background(colors.card).clickable(role = Role.Button) { app.open(CommunityScreen(row.name)) }.heightIn(min = 60.dp).padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(row.icon, 36.dp, Modifier.padding(end = 12.dp), row.name, square = true)
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Label("r/${row.name}", size = 16, weight = FontWeight.SemiBold, lines = 1)
            if (row.weekly > 0) Label(counted(row.weekly, "weekly visitor"), size = 13, color = colors.quiet, lines = 1)
            if (row.text.isNotEmpty()) Label(row.text, size = 13, color = colors.quiet, lines = 2)
        }
        if (star) Tap(if (tie.favorite) Icons.StarFill else Icons.Star, if (tie.favorite) "Remove from favorites" else "Add to favorites", tint = if (tie.favorite) colors.accent else colors.quiet) { live.marks.favorite(row.name, row.id) }
        else Pill(if (tie.joined) "Joined" else "Join", quiet = tie.joined) { live.marks.join(row.name, row.id) }
    }
}

@Composable
private fun PersonRow(app: App, row: Person) = Line("u/${row.name}", if (row.karma > 0) "${short(row.karma)} karma" else "", row.icon, Icons.Person) { app.open(ProfileScreen(row.name)) }

@Composable
private fun NoticeRow(app: App, row: Notice) =
    Row(Modifier.padding(bottom = 1.dp).fillMaxWidth().background(if (row.fresh) colors.unread else colors.card).clickable(role = Role.Button) { app.follow(row.path) }.padding(16.dp).semantics { if (row.fresh) stateDescription = "Unread" }) {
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
    Column(Modifier.padding(bottom = 1.dp).fillMaxWidth().background(if (row.fresh) colors.unread else colors.card).clickable(role = Role.Button) { if (row.path.isNotEmpty()) app.follow(row.path) else open = !open }.padding(16.dp).semantics { if (row.fresh) stateDescription = "Unread" }) {
        Label(row.title, size = 16, weight = if (row.fresh) FontWeight.Bold else FontWeight.SemiBold, lines = 2)
        Label(listOf(who, row.sub, ago(row.at)).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 2.dp, bottom = 6.dp), 13, colors.quiet)
        if (open || row.path.isEmpty() && row.body.size < 3) Prose(row.body, size = 15, open = app::follow) else Label(glance(row.body), size = 15, lines = 3, height = 21f)
        // Only a message can be answered with one. A reply to a comment belongs in its thread.
        if (row.path.isEmpty() && whom.isNotEmpty() && !sent) Pill("Reply", Modifier.padding(top = 8.dp), quiet = true) { app.open(MessageScreen(whom, if (row.title.startsWith("re:", true)) row.title else "re: ${row.title}")) }
    }
}

@Composable
private fun RuleRow(app: App, row: Rule) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(bottom = 1.dp).fillMaxWidth().background(colors.card).clickable(enabled = row.body.isNotEmpty(), role = Role.Button) { open = !open }.semantics { if (row.body.isNotEmpty()) stateDescription = if (open) "Expanded" else "Collapsed" }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("${row.id.substringAfter(':').toIntOrNull()?.plus(1) ?: ""}. ${row.title}", Modifier.weight(1f), 15, weight = FontWeight.SemiBold)
            if (row.body.isNotEmpty()) Icon(if (open) Icons.Up else Icons.Down, colors.quiet, size = 16.dp)
        }
        if (open) Prose(row.body, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), 15, open = app::follow)
    }
}

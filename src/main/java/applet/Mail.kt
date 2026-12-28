package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** What a notification without a face is about, told from Reddit's own words for it. */
private fun glyph(title: String) = when {
    title.contains("upvote", true) -> Icons.VoteUp
    title.contains("follow", true) -> Icons.Person
    title.contains("achievement", true) || title.contains("streak", true) -> Icons.Crown
    title.contains("repl", true) || title.contains("comment", true) || title.contains("mention", true) -> Icons.Comment
    title.contains("popular", true) || title.contains("trending", true) -> Icons.Trend
    else -> Icons.Bell
}

@Composable
fun NoticeRow(app: App, live: Live, row: Notice) = ListRow({ app.follow(row.path) }, Modifier.semantics { if (row.fresh) stateDescription = "Unread" }, lead = {
    if (row.icon.isNotEmpty()) Avatar(row.icon, 40.dp, square = !row.title.startsWith("u/"))
    else Box(Modifier.size(40.dp).background(colors.field, colors.box), Alignment.Center) { Icon(glyph(row.title), colors.accent, size = 20.dp) }
}, trail = {
    Tap(Icons.Dots, "Notification options", tint = colors.quiet) { app.show { NoticeMenu(app, live, row) } }
}) {
    val sub = if (row.path.startsWith("/r/")) "r/" + row.path.split('/')[2] else ""
    Label(row.title, size = 15, weight = if (row.fresh) FontWeight.Bold else FontWeight.Medium, lines = 3)
    Label(listOf(since(row.at), sub).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 2.dp), 13, colors.quiet, lines = if (largeText) 2 else 1)
    if (row.text.isNotEmpty()) Label(row.text, Modifier.padding(top = 3.dp), 14, lines = 3)
}

@Composable
private fun NoticeMenu(app: App, live: Live, row: Notice) {
    SheetTitle(row.title)
    SheetRow("Hide this notification", Icons.EyeOff, detail = "On this phone") {
        app.hide()
        live.data.save(HIDDEN, (listOf(row.id) + live.data.list(HIDDEN)).take(300))
        app.tell("Notification hidden", "Undo") { live.data.save(HIDDEN, live.data.list(HIDDEN) - row.id) }
    }
    SheetRow("Turn off notifications like this", Icons.BellOff, detail = "In notification settings") { app.open(notificationSettings()) }
}

/** Who is on the other side of a message: a person as `u/name`, or the moderators of a community as `r/name`. */
private fun Message.other(live: Live): String {
    val sent = author.equals(live.account.self?.name, true)
    val whom = if (sent) to.removePrefix("#") else author
    return if (whom.isEmpty() || sent && sub.isNotEmpty()) sub else if (whom.startsWith("r/") || whom.startsWith("u/")) whom else "u/$whom"
}

private fun called(whom: String) = if (whom.startsWith("r/")) "$whom mods" else whom.removePrefix("u/")

@Composable
fun MessageRow(app: App, live: Live, row: Message) {
    val whom = row.other(live)
    ListRow({ if (row.path.isNotEmpty()) app.follow(row.path) else app.open(ExchangeScreen(row, whom)) }, Modifier.semantics { if (row.fresh) stateDescription = "Unread" },
        lead = { Avatar("", 40.dp, name = whom.substringAfter('/'), square = whom.startsWith("r/")) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(called(whom), Modifier.weight(1f), 15, weight = if (row.fresh) FontWeight.Bold else FontWeight.Medium, lines = 1)
            Label(ago(row.at), Modifier.padding(start = 10.dp), 12, if (row.fresh) colors.danger else colors.quiet, if (row.fresh) FontWeight.Medium else FontWeight.Normal, mono = true)
        }
        Label(row.title, Modifier.padding(top = 1.dp), 14, lines = 1)
        Label(glance(row.body), Modifier.padding(top = 1.dp), 14, colors.quiet, lines = 1)
    }
}

/** A whole exchange of messages, starting from the [last] one, which the list already had. */
class ExchangeScreen(private val last: Message, private val whom: String) : Screen {
    override val key = "exchange:${last.thread.ifEmpty { last.id }}"
    override val address = "/message/messages/${last.thread.ifEmpty { last.id }.removePrefix("t4_")}"
    override val bare = true
    private val scroll = ScrollState(0)
    private var rows by mutableStateOf(listOf(last))
    private var phase by mutableStateOf("")

    private suspend fun read(live: Live) {
        phase = "loading"
        val answer = live.reader.read("exchange", "id" to last.thread.ifEmpty { last.id })
        val found = answer.rows.filterIsInstance<Message>()
        phase = if (answer.good && found.isNotEmpty()) { rows = found; "loaded" } else "failed"
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card)) {
        LaunchedEffect(Unit) { if (phase.isEmpty()) read(live) }
        TopBar(app, last.title.ifEmpty { "Message" }) { Tap(Icons.Dots, "Message options") { app.show { Menu(app, live) } } }
        Column(Modifier.weight(1f).verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
            for (one in rows) Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().ruled().padding(16.dp)) {
                val mods = one.author.isEmpty()
                Row(Modifier.fillMaxWidth().clickable(!mods, role = Role.Button) { app.open(ProfileScreen(one.author)) }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(if (one.author.equals(live.account.self?.name, true)) live.mine.picture else "", 32.dp, name = one.author.ifEmpty { one.sub.removePrefix("r/") }, square = mods)
                    Column(Modifier.padding(start = 10.dp)) {
                        Label(one.author.ifEmpty { "${one.sub} mods" }, size = 14, weight = FontWeight.Bold, lines = 1)
                        Label(since(one.at), size = 12, color = colors.quiet)
                    }
                }
                Prose(one.body, Modifier.padding(top = 10.dp), size = 15, open = app::follow, show = app.lifting())
            }
            if (phase == "loading") Box(Modifier.padding(24.dp)) { Ring() }
            if (phase == "failed") Banner("The rest of this exchange didn’t load.", glyph = Icons.Warn, action = "Try again") { live.scope.launch { read(live) } }
        }
        if (whom.isNotEmpty()) Column(Modifier.fillMaxWidth().background(colors.bar)) {
            Divider()
            Pill("Reply", Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), quiet = true, height = 46.dp, wide = true, glyph = Icons.Reply) {
                app.open(MessageScreen(whom, if (last.title.startsWith("re:", true)) last.title else "re: ${last.title}"))
            }
        }
    }

    @Composable
    private fun Menu(app: App, live: Live) {
        val person = whom.removePrefix("u/").takeIf { whom.startsWith("u/") }
        if (person != null) SheetRow("See profile", Icons.Person) { app.open(ProfileScreen(person)) }
        if (person != null) SheetRow("Block sender", Icons.Block) {
            app.hide()
            live.scope.launch {
                val found = live.reader.read("person", "name" to person).rows.firstOrNull() as? Profile
                if (found == null) app.tell("Reddit didn’t answer. Nobody was blocked.")
                else { live.marks.take(listOf(found)); if (live.marks.person(found.name).blocked) app.tell("u/${found.name} is already blocked") else live.marks.block(found.name, found.id) }
            }
        }
        SheetRow("Delete or mark as unread", Icons.Trash, detail = "Opens on Reddit") { app.reveal(address, "Message") }
        SheetRow("Report", Icons.Flag, colors.danger, "Opens on Reddit") { app.reveal(address, "Message") }
    }

    override suspend fun top(app: App) = scroll.animateScrollTo(0, Motion.page())
}

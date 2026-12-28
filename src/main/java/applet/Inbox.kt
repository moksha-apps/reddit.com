package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What happened to the reader's posts and comments, and the messages they got. */
class InboxScreen : Screen {
    override val key = "inbox"
    override val address = "/notifications"
    private enum class Side(val label: String) { ACTIVITY("Activity"), MESSAGES("Messages"), CHAT("Chat") }
    private var side by mutableStateOf(Side.ACTIVITY)
    private enum class Folder(val label: String, val route: String) {
        RECEIVED("Received", "inbox"), UNREAD("Unread", "unread"), SENT("Sent", "sent")
    }
    private var folder by mutableStateOf(Folder.RECEIVED)
    private val lists = HashMap<String, Pair<Listing, LazyListState>>()

    private fun held(live: Live) = lists.getOrPut(if (side == Side.ACTIVITY) "activity" else folder.route) {
        val list = if (side == Side.ACTIVITY) Listing(live, "activity", Site.NOTIFICATIONS, arrange = { split(it) { row -> (row as? Notice)?.fresh == true } })
        else Listing(live, "messages", "/message/${folder.route}.json", arrange = { split(it) { row -> (row as? Message)?.fresh == true } })
        list to LazyListState()
    }

    /** New ones stand above the ones that were read. Later parts of the list only add to the end. */
    private fun split(rows: List<applet.Row>, fresh: (applet.Row) -> Boolean): List<applet.Row> {
        val (now, before) = rows.partition(fresh)
        return if (now.isEmpty()) before else listOf(Heading("heading:unread", "Unread")) + now + if (before.isEmpty()) emptyList() else listOf(Heading("heading:earlier", "Earlier")) + before
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        if (live.account.phase == Phase.GUEST) {
            Blank("Sign in to see your inbox", "Replies to your posts and comments show up here.", Modifier.statusBarsPadding().padding(top = 24.dp), action = "Sign in") { app.signIn() }
            return
        }
        val (listing, state) = held(live)
        LaunchedEffect(live.inbox.count) { live.inbox.opened() }
        Framed(app, {
            Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Inbox", Modifier.weight(1f).semantics { heading() }, 20, colors.text, FontWeight.Bold)
                Tap(Icons.Edit, "Write a message", tint = colors.quiet) { app.open(MessageScreen()) }
                Tap(Icons.Dots, "More options", tint = colors.quiet) {
                    app.show {
                        SheetRow("Notification settings", Icons.Settings) { app.open(SettingsPage(Page.NOTIFICATIONS)) }
                        SheetRow("Write a message", Icons.Edit) { app.open(MessageScreen()) }
                        if (side == Side.ACTIVITY) SheetRow("Mark all as read", Icons.Check) { app.hide(); live.marks.readAll { listing.refresh() } }
                    }
                }
            }
            Tabs(Side.entries, side, { it.label }) { if (it == Side.CHAT) app.reveal("/chat/", "Chat and requests") else side = it }
        }) {
            Rows(app, live, listing, state, topInset(BarHeight + TabsHeight), empty = if (side == Side.ACTIVITY) Bare("You don’t have any activity yet", "Replies, votes and mentions show here.", Art.BLOOM, "Find a community") { app.choose(Tab.DISCOVER) } else Bare("No messages yet", "Messages from people and communities show here."),
                refresh = { live.inbox.clear(); live.inbox.look() },
                header = {
                    if (side == Side.MESSAGES) item("folders") {
                        Tabs(Folder.entries, folder, { it.label }) { folder = it; app.bars.show() }
                    }
                })
        }
    }

    override suspend fun top(app: App) {
        val (listing, state) = held(app.live ?: return)
        if (state.firstVisibleItemIndex == 0) listing.refresh() else state.toTop()
    }
}

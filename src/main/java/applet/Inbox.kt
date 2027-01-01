package applet

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.*
import java.time.LocalDate
import java.time.ZoneId

/** What happened to the reader's posts and comments, and the messages they got. */
class InboxScreen(private val entry: String? = null) : Screen {
    override val key = if (entry == null) "inbox" else "inbox:$entry"
    override val address get() = if (side == Side.NOTICES) "/notifications" else "/message/${folder.route}/"
    private enum class Side(val label: String) { NOTICES("Notifications"), MESSAGES("Messages"), CHAT("Chat") }
    private var side by mutableStateOf(if (entry == null || entry == "notifications") Side.NOTICES else Side.MESSAGES)
    private enum class Folder(val label: String, val route: String) { ALL("All messages", "messages"), UNREAD("Unread", "unread"), SENT("Sent", "sent") }
    private var folder by mutableStateOf(Folder.entries.find { it.route == entry } ?: Folder.ALL)
    private val lists = HashMap<String, Pair<Listing, LazyListState>>()

    private fun held(live: Live) = lists.getOrPut(if (side == Side.NOTICES) "notices" else folder.route) {
        (if (side == Side.NOTICES) Listing(live, "activity", Site.NOTIFICATIONS) else Listing(live, "messages", "/message/${folder.route}.json")) to LazyListState()
    }

    private val byDay = { rows: List<applet.Row> ->
        val start = midnight()
        val (today, earlier) = rows.partition { it is Notice && it.at >= start }
        (if (today.isEmpty()) today else listOf(Heading(TODAY, "Today")) + today) + if (earlier.isEmpty()) earlier else listOf(Heading(EARLIER, "Earlier")) + earlier
    }

    private fun readAll(live: Live, listing: Listing) = live.marks.there("mark notifications as read", "/notifications", "Mark all as read") {
        live.inbox.clear()
        listing.refresh()
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        if (live.account.phase == Phase.GUEST) {
            Column(if (entry == null) Modifier.statusBarsPadding() else Modifier) {
                if (entry != null) TopBar(app, "Inbox")
                Blank("Sign in to see your inbox", "Replies to your posts and comments show up here.", Modifier.padding(top = 24.dp), action = "Sign in") { app.signIn() }
            }
            return
        }
        val (listing, state) = held(live)
        val notices = side == Side.NOTICES
        Seen(live)
        Framed(app, {
            Crown(app, "Inbox", lead = if (entry == null) ({ Tap(Icons.Menu, "Your communities") { app.drawer = true } }) else null) {
                Tap(Icons.Edit, "New message") { app.open(MessageScreen()) }
                Tap(Icons.Dots, "More options") { app.show { Menu(app, live, listing) } }
            }
            Tabs(Side.entries, side, { it.label }, fit = true) { if (it == Side.CHAT) app.reveal("/chat/", "Chat") else { side = it; app.bars.show() } }
        }) {
            val hidden by remember(live) { derivedStateOf { live.data.lists(HIDDEN)?.toSet() } }
            val include = remember(notices, hidden) { hidden?.takeIf { notices && it.isNotEmpty() }?.let { ids -> { row: applet.Row -> row.id !in ids } } }
            // Only the first heading offers to read everything, and only while something is new.
            val first by remember(listing, include) { derivedStateOf {
                val rows = listing.rows.filterIsInstance<Notice>()
                if (rows.none { it.fresh }) null else midnight().let { start -> if (rows.any { it.at >= start && include?.invoke(it) != false }) TODAY else EARLIER }
            } }
            val row: @Composable (applet.Row) -> Boolean = remember(listing, include) { { one ->
                if (one is Heading && one.id == first) { Eyebrow(one.title, link = "Mark all read on Reddit") { readAll(live, listing) }; true } else false
            } }
            Rows(app, live, listing, state, topInset(BarHeight + TabsHeight),
                empty = if (notices) Bare("You don’t have any activity yet", "Replies, votes and mentions show here.", Art.BLOOM, "Find a community") { app.choose(Tab.DISCOVER) }
                    else Bare(if (folder == Folder.UNREAD) "No unread messages" else "No messages yet", "Messages from people and moderators show here.", Art.STILL, "New message") { app.open(MessageScreen()) },
                none = Bare("Everything here is hidden", "You hid these notifications on this phone.", Art.STILL, "Show them again") { app.keep(live, HIDDEN, { emptyList() }) },
                refresh = { live.inbox.clear(); live.inbox.look() },
                include = include,
                header = if (notices && hidden == null) ({ item("unread list") { Banner("The notifications you hid couldn’t be read, so all of them show.", glyph = Icons.Warn) } })
                    else if (!notices && folder != Folder.ALL) ({ item("folder") { Chip(folder.label, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), on = true, close = true) { folder = Folder.ALL } } }) else null,
                group = if (notices) byDay else null,
                row = row)
        }
    }

    /** What is new counts as seen while this page is the one in front. It stands alone, so the number never draws the whole page again. */
    @Composable
    private fun Seen(live: Live) {
        val front = LocalFront.current.value
        LaunchedEffect(live, front) { if (front) snapshotFlow { live.inbox.count }.collect { live.inbox.opened() } }
    }

    @Composable
    private fun Menu(app: App, live: Live, listing: Listing) {
        SheetRow("New message", Icons.Mail) { app.open(MessageScreen()) }
        if (side == Side.NOTICES) SheetRow("Mark all as read", Icons.Check, detail = THERE) { readAll(live, listing) }
        else SheetRow("Show", Icons.Filter, value = folder.label) { app.show { Folders(app) } }
        SheetRow("Notification settings", Icons.Settings) { app.open(notificationSettings()) }
    }

    @Composable
    private fun Folders(app: App) {
        SheetTitle("Show")
        for (one in Folder.entries) SheetChoice(one.label, one == folder) { folder = one; app.hide(); app.bars.show() }
    }

    override suspend fun top(app: App) {
        val (listing, state) = held(app.live ?: return)
        if (state.firstVisibleItemIndex == 0) listing.refresh() else state.toTop()
    }
}

private const val TODAY = "heading:today"
private const val EARLIER = "heading:earlier"
private fun midnight() = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Where this phone keeps the notifications the reader hid. */
const val HIDDEN = "hiddenNotices"

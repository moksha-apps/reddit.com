package applet

import computer.nirvana.moksha.runtime.MokshaSettings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The app's own settings, and the doors to the account's. */
class SettingsScreen : Screen {
    override val key = "settings"
    override val address = "/settings/"
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize()) {
        TopBar(app, "Settings")
        Divider()
        Column(Modifier.weight(1f).verticalScroll(scroll).navigationBarsPadding().padding(bottom = BarHeight + 16.dp)) {
            val look = app.appearance
            Head("This app")
            Line("Theme", look.look.label, glyph = Icons.Theme) { app.show { LookSheet(app) } }
            Line("Moksha Settings", "Browser and diagnostics", glyph = Icons.Settings) { MokshaSettings.show(app.context) }
            Line("How posts look", look.density.label, glyph = Icons.Card) { app.show { DensitySheet(app) } }
            Line("Text size", look.textSize.label, glyph = Icons.Letter) {
                app.show {
                    SheetTitle("Text size")
                    for (size in TextSize.entries) SheetChoice(size.label, size == look.textSize) { look.textSize = size; app.hide() }
                }
            }
            Toggle("Tap to load media", "Skip post previews until you choose to load them", look.tapMedia) { look.tapMedia = it }
            Toggle("Play videos by themselves", "Without sound, while they are in view", look.autoplay) { look.autoplay = it }
            Toggle("Swipe a post to vote or save", "Comments too. With this on, swiping no longer changes the feed.", look.swipes) { look.swipes = it }
            if (look.swipes) {
                Line("Swipe right", look.swipeRight.label) { app.show { SheetTitle("Swipe right"); for (one in Swipe.entries) SheetChoice(one.label, one == look.swipeRight, one.glyph) { look.swipeRight = one; app.hide() } } }
                Line("Swipe left", look.swipeLeft.label) { app.show { SheetTitle("Swipe left"); for (one in Swipe.entries) SheetChoice(one.label, one == look.swipeLeft, one.glyph) { look.swipeLeft = one; app.hide() } } }
            }
            Toggle("Cover adult pictures", "Tap one to see it", look.blur) { look.blur = it }
            Head("Reading")
            val feeds = if (live.account.phase == Phase.GUEST) listOf(Feed.POPULAR, Feed.NEWS) else Feed.entries
            val opening = feeds.find { it.name == live.data.read("opening") } ?: feeds.first()
            Line("Opening feed", opening.label, glyph = Icons.Home) {
                app.show {
                    SheetTitle("Opening feed")
                    for (one in feeds) SheetChoice(one.label, opening == one) { live.data.write("opening", one.name); app.hide() }
                }
            }
            val hidden = live.data.list("hiddenWords")
            Line("Hidden words", if (hidden.isEmpty()) "Show all posts" else counted(hidden.size.toLong(), "filter"), glyph = Icons.EyeOff) {
                app.open(WriteScreen("Hidden words", "Separate words or phrases with commas. Matching posts will be hidden from feeds.", hidden.joinToString(", "), 1000) {
                    live.data.save("hiddenWords", it.split(",").map(String::trim).filter(String::isNotEmpty).distinctBy { word -> word.lowercase() })
                    true
                })
            }
            if (hidden.isNotEmpty()) Line("Clear hidden words") { live.data.save("hiddenWords", emptyList()) }
            val order = Order.entries.find { it.name == live.data.read("commentOrder") }
            Line("Comment order", order?.label ?: "Reddit default", glyph = Icons.Sort) {
                app.show {
                    SheetTitle("Comment order")
                    SheetChoice("Reddit default", order == null) { live.data.write("commentOrder", null); app.hide() }
                    for (one in Order.entries) SheetChoice(one.label, order == one) { live.data.write("commentOrder", one.name); app.hide() }
                }
            }
            Toggle("Fold moderator comments", "Applies when you open a discussion", live.data.read("foldMods") == "true") { live.data.write("foldMods", it.toString()) }
            Toggle("Jump to next comment", "Show a shortcut in discussions", live.data.read("jump") != "false") { live.data.write("jump", it.toString()) }
            Toggle("Return to discussion", "When opening an article from a feed, show its discussion after you close the page.", live.data.read("articleThread") == "true") { live.data.write("articleThread", it.toString()) }
            Toggle("Confirm outside links", "Ask before leaving Reddit for another website.", live.data.read("askLinks") == "true") { live.data.write("askLinks", it.toString()) }
            Head("Storage")
            var refresh by remember { mutableIntStateOf(0) }
            val media by produceState<Long?>(null, refresh) { value = app.images.diskBytes() }
            fun bytes(value: Long) = android.text.format.Formatter.formatFileSize(app.context, value)
            val scope = rememberCoroutineScope()
            Line("Clear picture cache", media?.let { bytes(it) + " on disk, " + bytes(app.images.memoryBytes()) + " in memory" } ?: "Checking size…", glyph = Icons.Photo) {
                app.ask("Clear cached pictures?", "This clears previews for all profiles. Saved pictures and drafts stay on your phone.", "Clear") {
                    scope.launch {
                        val cleared = app.images.clearPictures()
                        refresh++
                        app.tell(if (cleared) "Picture cache cleared" else "Some cached pictures couldn’t be cleared")
                    }
                }
            }
            Line("Offline feeds", "Feed lists stay in memory. No offline copies.", open = null)
            Head("About")
            val version = remember { app.context.run { packageManager.getPackageInfo(packageName, 0).versionName } }
            Line("Reddit", "Version $version", glyph = Icons.Globe) { app.reveal("/", "Reddit") }
            Line("Help center", glyph = Icons.Globe) { app.away("https://support.reddithelp.com/") }
            Line("Content policy", glyph = Icons.Globe) { app.away("https://redditinc.com/policies/content-policy") }
            Line("App info", "Permissions, storage and installation details", glyph = Icons.Settings) {
                val details = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", app.context.packageName, null))
                if (runCatching { app.context.startActivity(details) }.isFailure) app.tell("Open App info in Android settings")
            }
            if (live.account.phase != Phase.READY) return@Column
            live.alerts.Settings()
            Head("Your Reddit account")
            for (page in Page.entries) Line(page.label, page.detail, glyph = page.glyph) { app.open(SettingsPage(page)) }
            Head("On Reddit’s website")
            Line("Account", "Email, password, sign-in methods and language", glyph = Icons.Lock) { app.reveal("/settings/account", "Account settings") }
            Line("Avatar, banner and links", glyph = Icons.Photo) { app.reveal("/settings/profile", "Profile settings") }
            Line("Privacy and connected apps", glyph = Icons.Lock) { app.reveal("/settings/privacy", "Privacy settings") }
            Line("Request your data", glyph = Icons.Globe) { app.reveal("/settings/data-request", "Request your data") }
            Line("Email settings", glyph = Icons.Mail) { app.reveal("/settings/email", "Email settings") }
        }
    }

    override suspend fun top(app: App) { scroll.animateScrollTo(0) }
}

enum class Page(val label: String, val detail: String, val glyph: Glyph) {
    PROFILE("Profile", "Your name, description and what others see", Icons.Person),
    PRIVACY("Privacy", "Who can reach you, and what ads know", Icons.Lock),
    PREFERENCES("Preferences", "Adult content and how Reddit behaves", Icons.Settings),
    NOTIFICATIONS("Notifications", "What Reddit tells you about", Icons.Bell)
}

/** One setting. [mark] is the name Reddit's own page gives its row, and [value] is where its state is found. */
private sealed interface Item { val value: String; val mark: String; val title: String; val detail: String }
private class Switch(override val value: String, override val mark: String, override val title: String, override val detail: String = "", val turned: Boolean = false, val part: String = "") : Item
private class Pick(override val value: String, override val mark: String, override val title: String, val options: List<Pair<String, String>>, override val detail: String = "") : Item
private class Text(override val value: String, override val mark: String, override val title: String, val most: Int, override val detail: String = "") : Item

private val ITEMS: Map<Page, List<Pair<String, List<Item>>>> = mapOf(
    Page.PROFILE to listOf(
        "About you" to listOf(Text("displayName", "display-name", "Display name", 30, "Your username stays the same"), Text("about", "description", "About", 200)),
        "Your profile" to listOf(Switch("isNsfw", "is-nsfw", "Mark as mature (18+)", "Your profile is for adults"))),
    Page.PRIVACY to listOf(
        "Who can reach you" to listOf(
            Switch("isFollowersEnabled", "allow-followers", "Allow people to follow you", "Followers hear about what you post to your profile"),
            Pick("acceptChatRequestsFrom", "allow-chat-requests", "Who can send you chat requests", listOf("ANYBODY" to "Everyone", "ACCOUNT_AGE_30_DAYS" to "Accounts older than 30 days", "NOBODY" to "Nobody"))),
        "Who can find you" to listOf(Switch("isProfileHiddenFromRobots", "search-results", "Show up in search results", "Search engines such as Google may link to your profile", turned = true)),
        "Ads" to listOf(Switch("isThirdPartyInfoAdPersonalizationAllowed", "3p-ad-personalization", "Personalize ads with partners’ information"))),
    Page.PREFERENCES to listOf(
        "Content" to listOf(
            Switch("isNsfwContentShown", "is-nsfw-shown", "Show mature content (18+)", "See adult pictures, posts and communities"),
            Switch("isNsfwMediaBlocked", "safe-browsing-mode", "Blur mature pictures on the website")),
        "Sensitive ads" to listOf(
            Switch("isAlcoholAllowed", "sensitive-ads", "Allow alcohol ads", part = "Allow alcohol ads"),
            Switch("isDatingAllowed", "sensitive-ads", "Allow dating ads", part = "Allow dating ads"),
            Switch("isGamblingAllowed", "sensitive-ads", "Allow gambling ads", part = "Allow gambling ads"),
            Switch("isPoliticsAllowed", "sensitive-ads", "Allow politics and activism ads", part = "Allow politics and activism ads"),
            Switch("isPregnancyAndParentingAllowed", "sensitive-ads", "Allow pregnancy and parenting ads", part = "Allow pregnancy and parenting ads"),
            Switch("isReligionAllowed", "sensitive-ads", "Allow religion and spirituality ads", part = "Allow religion and spirituality ads"),
            Switch("isWeightLossAllowed", "sensitive-ads", "Allow weight loss ads", part = "Allow weight loss ads")),
        "The website" to listOf(
            Switch("isCommunityStylingEnabled", "community-themes", "Community themes"),
            Switch("isVideoAutoplayDisabled", "video-autoplay", "Play videos by themselves", turned = true),
            Switch("isReduceAnimationsFromAwardsEnabled", "reduce-animation", "Reduce animations"),
            Switch("isRichEntityHighlightsEnabled", "comment-highlights", "Highlights in comments"),
            Switch("isMarkdownDefaultEditorMode", "markdown", "Write in Markdown by default"),
            Switch("isNewTabOpenedForPostView", "open-in-new-tab", "Open posts in a new tab"))),
)

private val LEVELS = listOf("PUSH_AND_INBOX" to "All on", "INBOX_ONLY" to "Inbox", "NONE" to "All off")

/** One page of the account's settings. A change shows at once and goes back when Reddit does not take it. */
class SettingsPage(private val page: Page) : Screen {
    override val key = "settings:$page"
    override val address = "/settings/${page.name.lowercase()}"
    private val values = mutableStateMapOf<String, Any>()
    private var rows by mutableStateOf<List<applet.Row>>(emptyList())
    private var fixed by mutableStateOf<Set<String>>(emptySet())
    private var phase by mutableStateOf("")
    private val state = LazyListState()

    private suspend fun read(live: Live) {
        phase = "loading"
        val answer = live.reader.read("settings", "name" to page.name.lowercase())
        if (!answer.good) { phase = "failed"; return }
        rows = answer.rows.filter { it !is Values }
        answer.rows.filterIsInstance<Values>().firstOrNull()?.let { found ->
            fixed = found.fixed
            for (name in found.values.keys()) values[name] = found.values.get(name)
        }
        for (one in rows) if (one is Choice) values[one.id] = one.chosen
        phase = "loaded"
    }

    private fun <T : Any> change(app: App, live: Live, name: String, mark: String, from: T, to: T, part: String = "", said: (T) -> Any) =
        live.actions.wish("setting $page $mark $part", from, to, {}, { values[name] = it }, { wanted ->
            val ask = JSONObject().put("kind", "setting").put("id", listOf(mark, part).filter { it.isNotEmpty() }.joinToString(":").replace(' ', '-').lowercase()).put("name", page.name.lowercase()).put("at", mark).put("value", said(wanted))
            if (part.isNotEmpty()) ask.put("part", part)
            live.actions.turn(ask)
        }) { ended, last ->
            if (ended.outcome == Outcome.FAILED) { values[name] = last; app.tell("Reddit didn’t take this change") } else app.tell("Not confirmed by Reddit")
        }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize()) {
        LaunchedEffect(Unit) { if (phase.isEmpty()) live.scope.launch { read(live) } }
        TopBar(app, page.label) { Tap(Icons.Globe, "Open on Reddit", tint = colors.quiet) { app.reveal(address, "Reddit settings") } }
        Divider()
        LazyColumn(Modifier.weight(1f), state, PaddingValues(bottom = BarHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), horizontalAlignment = Alignment.CenterHorizontally) {
            if (phase == "failed") item { Failure("Your settings didn’t load", "Check the connection, then try again.") { live.scope.launch { read(live) } } }
            else if (phase != "loaded") item { Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { Ring() } }
            else {
                for ((title, items) in ITEMS[page].orEmpty()) {
                    item("head:$title") { Wide { Head(title) } }
                    items(items, { it.value }) { Wide { Setting(app, live, it) } }
                }
                items(rows, { it.id }) { Wide { Extra(app, live, it) } }
                if (page == Page.PROFILE) item("site") { Wide { Column { Head("On Reddit’s website"); Line("Avatar, banner, links and who sees your posts", glyph = Icons.Photo) { app.reveal(address, "Profile settings") } } } }
                if (page == Page.PRIVACY) item("blocks") { Wide { Column { Head("Blocked and muted"); Line("Add or remove accounts and communities", "You can also unblock a person on their profile", glyph = Icons.Block) { app.reveal(address, "Privacy settings") } } } }
            }
        }
    }

    @Composable
    private fun Wide(content: @Composable () -> Unit) = Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { content() }

    @Composable
    private fun Setting(app: App, live: Live, item: Item) {
        val free = item.value !in fixed
        when (item) {
            is Switch -> {
                val on = (values[item.value] as? Boolean ?: false) != item.turned
                Toggle(item.title, item.detail, on, free) { to -> change(app, live, item.value, item.mark, on != item.turned, to != item.turned, item.part) { it != item.turned } }
            }
            is Pick -> {
                val now = values[item.value]?.toString().orEmpty()
                Line(item.title, item.options.find { it.first == now }?.second ?: now, open = {
                    app.show { SheetTitle(item.title); for ((name, label) in item.options) SheetChoice(label, name == now) { app.hide(); change(app, live, item.value, item.mark, now, name) { wanted -> item.options.first { it.first == wanted }.second } } }
                })
            }
            is Text -> {
                val now = values[item.value]?.toString().orEmpty()
                Line(item.title, now.ifEmpty { "Not set" }, open = { app.open(WriteScreen(item.title, item.detail, now, item.most) { text -> send(app, live, item, text) }) })
            }
        }
    }

    private suspend fun send(app: App, live: Live, item: Item, text: String): Boolean {
        val ended = live.actions.press("send", JSONObject().put("kind", "setting").put("id", item.mark).put("name", page.name.lowercase()).put("at", item.mark), text)
        if (ended.outcome == Outcome.DONE) { values[item.value] = text; app.tell("Saved"); return true }
        app.tell(if (ended.outcome == Outcome.UNSURE) "Not confirmed by Reddit" else ended.message.ifEmpty { "Reddit didn’t take this change" })
        return false
    }

    @Composable
    private fun Extra(app: App, live: Live, row: applet.Row) {
        if (row !is Choice) { if (row is Heading) Head(row.title) else RowView(app, live, row); return }
        val now = values[row.id]?.toString().orEmpty()
        val options = LEVELS.filter { it.first in row.options }
        val label = options.find { it.first == now }?.second ?: now
        if (options.isEmpty() || row.id in fixed) Line(row.title, label, open = { app.reveal(address, "Notification settings") })
        else if (options.size == 2) Toggle(row.title, "", now != "NONE") { on -> change(app, live, row.id, row.id, now, if (on) options.first { it.first != "NONE" }.first else "NONE") { wanted -> LEVELS.first { it.first == wanted }.second } }
        else Line(row.title, label, open = { app.show { SheetTitle(row.title); for ((name, word) in options) SheetChoice(word, name == now) { app.hide(); change(app, live, row.id, row.id, now, name) { wanted -> LEVELS.first { it.first == wanted }.second } } } })
    }

    override suspend fun top(app: App) = state.toTop()
}

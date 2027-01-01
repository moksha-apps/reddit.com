package applet

import computer.nirvana.moksha.runtime.MokshaSettings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** One page of settings under its bar. */
open class SettingsPage(private val title: String, override val address: String = "", private val body: @Composable ColumnScope.(App, Live) -> Unit) : Screen {
    override val key = "settings:$title"
    override val bare = true
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, title, scroll) { ShutNote(app, live); body(app, live) }

    override suspend fun top(app: App) = scroll.animateScrollTo(0, Motion.page())
}

/** How much this applet keeps on the phone for the reader, or null while that is counted. It is the number the Storage page opens with. */
@Composable
private fun stored(app: App, live: Live): Long? {
    val offline = live.offline
    LaunchedEffect(offline, app.returns, live.account.covered) { offline.look() }
    val disk by produceState<Long?>(null, app.returns) { value = app.images.diskBytes() }
    val kept = offline.copies ?: return null
    return disk?.plus(kept.values.sumOf { it.pictures + it.words })
}

/** The doors to every setting: Reddit's, which follow the account, and this applet's, which stay on the phone. */
class SettingsScreen : SettingsPage("Settings", "/settings/", { app, live ->
    val self = live.account.self
    if (self != null) {
        Eyebrow("u/${self.name}")
        Way("Account", glyph = Icons.Person) { app.open(accountSettings()) }
        Way("Profile", glyph = Icons.Edit) { app.open(profileSettings()) }
        Way("Privacy", glyph = Icons.Lock) { app.open(privacySettings()) }
        Way("Preferences", glyph = Icons.Sliders) { app.open(preferences()) }
        Way("Notifications", glyph = Icons.Bell) { app.open(notificationSettings()) }
        Way("Chat and messages", glyph = Icons.Chat) { app.open(chatSettings()) }
        Way("Blocked and muted", glyph = Icons.Block) { app.open(blockedAndMuted()) }
    }
    Eyebrow("This applet")
    if (self == null) Way("Preferences", glyph = Icons.Sliders) { app.open(preferences()) }
    Way("Feeds on this phone", glyph = Icons.Card) { app.open(feedSettings()) }
    Way("Theme", app.appearance.look.label, glyph = Icons.Theme) { app.show { LookSheet(app) } }
    Way("Storage", stored(app, live)?.let(app::bytes).orEmpty(), glyph = Icons.Data) { app.open(storageSettings()) }
    Way("Accounts", app.profiles.order.size.toString(), glyph = Icons.Communities) { app.open(AccountsScreen()) }
    Way("Help and about", glyph = Icons.Help) { app.open(aboutSettings()) }
    Way("Moksha Settings", glyph = Icons.Settings) { MokshaSettings.show(app.context) }
    if (self != null) {
        Spacer(Modifier.height(8.dp))
        SheetRow("Sign out", Icons.Leave, colors.danger) { app.signOut() }
    }
})

private fun App.bytes(value: Long) = android.text.format.Formatter.formatShortFileSize(context, value)

private fun accountSettings() = SettingsPage("Account", "/settings/account") { app, _ ->
    val site = { app.reveal("/settings/account", "Account settings") }
    Way("Email", open = site)
    Way("Password", open = site)
    Way("Gender", open = site)
    Way("Location for feeds", open = site)
    Way("Connected apps") { app.reveal("/settings/privacy", "Connected apps") }
    Way("Two-step sign-in", open = site)
    Way("Email notifications") { app.reveal("/settings/email", "Email settings") }
    Spacer(Modifier.height(16.dp))
    SheetRow("Delete account on reddit.com", Icons.Trash, colors.danger, action = site)
    Label("These open Reddit’s own page.", Modifier.padding(16.dp), 14, colors.quiet)
}

private fun profileSettings(prefs: Prefs = Prefs("profile"), privacy: Prefs = Prefs("privacy")) = SettingsPage("Profile", prefs.address) { app, live ->
    Way("Name, picture, banner") { app.open(EditProfileScreen(null)) }
    prefs.Known(live) { Column { prefs.Flag(live, "isNsfw", "Mark my profile as 18+") } }
    if (prefs.ready) privacy.Known(live) { privacy.Flag(live, "isFollowersEnabled", "Let people follow me") }
    Eyebrow("Who can see what you do")
    Way("Posts, comments and followers", detail = "Reddit sets this on its own page") { app.reveal(prefs.address, "Profile settings") }
}

private val TOPICS = listOf(
    "isAlcoholAllowed" to "Alcohol", "isDatingAllowed" to "Dating", "isGamblingAllowed" to "Gambling",
    "isPregnancyAndParentingAllowed" to "Pregnancy and parenting", "isWeightLossAllowed" to "Weight loss",
    "isPoliticsAllowed" to "Politics and activism", "isReligionAllowed" to "Religion and spirituality")

private fun privacySettings(prefs: Prefs = Prefs("privacy"), more: Prefs = Prefs("preferences")) = SettingsPage("Privacy", prefs.address) { app, live ->
    prefs.Known(live) {
        Column {
            prefs.Flag(live, "isFollowersEnabled", "Let people follow me")
            prefs.Flag(live, "isProfileHiddenFromRobots", "Show me in search engines", turned = true)
            prefs.Flag(live, "isThirdPartyInfoAdPersonalizationAllowed", "Personalise ads from partners")
        }
    }
    LaunchedEffect(Unit) { if (!more.ready) more.read(live) }
    Way("Ad topics to see less", if (more.ready && TOPICS.all { more.on(it.first) != null }) TOPICS.count { more.on(it.first) == false }.toString() else "") {
        app.open(SettingsPage("Ad topics to see less", more.address) { _, _ ->
            more.Known(live) { Column { for ((name, topic) in TOPICS) more.Flag(live, name, "See fewer: $topic", turned = true) } }
        })
    }
    Way("Clear history") { app.clearHistory(live) }
    Way("Request my data") { app.reveal("/settings/data-request", "Request your data") }
}

private fun preferences(prefs: Prefs = Prefs("preferences")) = SettingsPage("Preferences", prefs.address) { app, live ->
    val member = live.account.self != null
    val data = live.data
    if (member) {
        Eyebrow("Language")
        for (name in listOf("App language", "Content languages", "Show posts translated")) Way(name, detail = "Opens on Reddit") { app.reveal(prefs.address, "Preferences") }
    }
    Eyebrow("Content")
    if (member) prefs.Known(live) { prefs.Flag(live, "isNsfwContentShown", "Show 18+ posts") }
    Toggle("Blur 18+ pictures", on = app.appearance.blur) { app.appearance.blur = it }
    if (member) Way("Suggestions in Home", detail = "Opens on Reddit") { app.reveal(prefs.address, "Preferences") }
    if (member) Way("Muted communities") { app.open(MutedScreen()) }
    Way("Hidden words", data.lists("hiddenWords")?.size?.toString() ?: "Can’t be read") { app.open(HiddenWordsScreen()) }
    Eyebrow("Reading")
    val order = Order.entries.find { it.name == data.read("commentOrder") }
    Way("Default comment sort", order?.label ?: "Reddit’s choice") {
        app.show {
            SheetTitle("Default comment sort")
            SheetChoice("Reddit’s choice", order == null, detail = "The order Reddit gives each post, unless you pick one here") { data.write("commentOrder", null); app.hide() }
            // Live is for one post at a time. Whoever chose it for all in an earlier version still sees it.
            for (one in Order.entries) if (one != Order.LIVE || order == one) SheetChoice(one.label, order == one, detail = one.detail) { data.write("commentOrder", one.name); app.hide() }
        }
    }
    Toggle("Fold AutoModerator comments", on = data.read("foldMods") != "false") { data.write("foldMods", it.toString()) }
    Toggle("Open links inside the applet", "When off, other websites open in your browser", data.read("browserLinks") != "true") { data.write("browserLinks", (!it).toString()) }
    Toggle("Ask before opening other websites", on = data.read("askLinks") == "true") { data.write("askLinks", it.toString()) }
    if (data.read("browserLinks") != "true") {
        Toggle("Prefer Reader view", "Show the article text first when available", data.read("articleReader") == "true") { data.write("articleReader", it.toString()) }
    }
    Toggle("Show the discussion after an article", "When you close a page you opened from a feed", data.read("articleThread") == "true") { data.write("articleThread", it.toString()) }
    if (member && prefs.ready) {
        Eyebrow("On reddit.com")
        prefs.Flag(live, "isNsfwMediaBlocked", "Blur 18+ pictures")
        prefs.Flag(live, "isCommunityStylingEnabled", "Community themes")
        prefs.Flag(live, "isVideoAutoplayDisabled", "Play videos by themselves", turned = true)
        prefs.Flag(live, "isReduceAnimationsFromAwardsEnabled", "Reduce animations")
        prefs.Flag(live, "isRichEntityHighlightsEnabled", "Highlights in comments")
        prefs.Flag(live, "isMarkdownDefaultEditorMode", "Write in Markdown by default")
        prefs.Flag(live, "isNewTabOpenedForPostView", "Open posts in a new tab")
    }
}

/** Also opened from the inbox. */
fun notificationSettings(prefs: Prefs = Prefs("notifications")) = SettingsPage("Notifications", prefs.address) { app, live ->
    live.alerts.Settings()
    prefs.Known(live) { Column { prefs.Notices(live) } }
    Way("By community", if (live.mine.loaded) live.mine.communities.size.toString() else "") { app.open(ByCommunityScreen()) }
}

class QuietScreen : SettingsPage("Quiet hours", body = { _, live -> live.alerts.Quiet() })

private fun chatSettings(prefs: Prefs = Prefs("privacy")) = SettingsPage("Chat and messages", prefs.address) { app, live ->
    Eyebrow("Who can start a chat")
    prefs.Known(live) {
        Column { prefs.Pick(live, "acceptChatRequestsFrom", listOf("ANYBODY" to "Everyone", "ACCOUNT_AGE_30_DAYS" to "Accounts older than 30 days", "NOBODY" to "Nobody")) }
    }
    Eyebrow("On Reddit’s page")
    Way("Who can send messages") { app.reveal(prefs.address, "Privacy settings") }
    Way("Show when I’m online") { app.reveal("/settings/profile", "Profile settings") }
}

private fun blockedAndMuted(prefs: Prefs = Prefs("privacy")) = SettingsPage("Blocked and muted", prefs.address) { app, live ->
    LaunchedEffect(app.returns) { prefs.read(live) }
    fun count(size: Int) = if (prefs.ready) size.toString() else ""
    Way("Blocked people", count(prefs.rows.count { it is Person })) { app.open(BlockedScreen()) }
    Way("Muted communities", count(prefs.rows.count { it is Community })) { app.open(MutedScreen()) }
}

private fun feedSettings() = SettingsPage("Feeds on this phone") { app, live ->
    val look = app.appearance
    val data = live.data
    val feeds = if (live.account.phase == Phase.GUEST) listOf(Feed.POPULAR, Feed.NEWS) else Feed.entries
    val opening = feeds.find { it.name == data.read("opening") } ?: feeds.first()
    Way("Open on", opening.label) {
        app.show { SheetTitle("Open on"); for (one in feeds) SheetChoice(one.label, opening == one) { data.write("opening", one.name); app.hide() } }
    }
    Way("Default view", look.density.label) { app.show { DensitySheet(app) } }
    Toggle("Play videos by themselves", if (!look.autoplay) "Off, so a tap plays them" else if (look.wifiFilms) "Without sound, on Wi-Fi only" else "Without sound, on any connection", look.autoplay) { look.autoplay = it }
    if (look.autoplay) Toggle("Only on Wi-Fi", "On mobile data, tap a video to play it", look.wifiFilms) { look.wifiFilms = it }
    Toggle("Load pictures by themselves", "When off, tap a post to load its picture", !look.tapMedia) { look.tapMedia = !it }
    if (!look.tapMedia) Toggle("Show pictures on mobile data", on = look.mobilePictures) { look.mobilePictures = it }
    Toggle("Keep history", "The last 100 posts you opened, only on this phone", data.read("historyOff") != "true") { data.write("historyOff", (!it).toString()) }
    Eyebrow("Swipes")
    Toggle("Swipe a post to vote or save", "Comments too. Swiping then no longer changes the feed.", look.swipes) { look.swipes = it }
    Way("Swipe right", look.swipeRight.label) { app.show { SheetTitle("Swipe right"); for (one in Swipe.entries) SheetChoice(one.label, one == look.swipeRight, one.glyph) { look.swipeRight = one; app.hide() } } }
    Way("Swipe left", look.swipeLeft.label) { app.show { SheetTitle("Swipe left"); for (one in Swipe.entries) SheetChoice(one.label, one == look.swipeLeft, one.glyph) { look.swipeLeft = one; app.hide() } } }
    Eyebrow("Thread")
    Toggle("Jump button", "Goes to the next comment", data.read("jump") != "false") { data.write("jump", it.toString()) }
    Way("Text size", look.textSize.label) {
        app.show { SheetTitle("Text size"); for (size in TextSize.entries) SheetChoice(size.label, size == look.textSize) { look.textSize = size; app.hide() } }
    }
}

private fun storageSettings() = SettingsPage("Storage") { app, live ->
    val offline = live.offline
    var round by remember { mutableIntStateOf(0) }
    val disk by produceState<Long?>(null, round, app.returns) { value = app.images.diskBytes() }
    LaunchedEffect(offline, app.returns, live.account.covered) { offline.look() }
    val copies = offline.copies
    val shots = copies?.values?.sumOf { it.pictures } ?: 0
    val words = copies?.values?.sumOf { it.words } ?: 0
    val media = disk?.plus(shots)
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(16.dp).semantics(true) { heading() }) {
        Label(media?.let { app.bytes(it + words) } ?: "…", size = 28, color = colors.accent, weight = FontWeight.Bold)
        Label("Pictures, videos and saved feeds", size = 14, color = colors.quiet)
    }
    Way("Pictures and video", media?.let(app::bytes) ?: "…") { app.open(mediaStorage()) }
    Way("Feeds for offline reading", if (copies == null) "…" else app.bytes(words)) { app.open(offlineFeeds()) }
    Pill("Clear downloaded media", Modifier.fillMaxWidth().padding(16.dp), enabled = offline.idle && copies != null, quiet = true, height = 46.dp, wide = true) {
        app.ask("Clear downloaded media?", "Pictures load again when you need them, on every account. Your kept feeds stay without their pictures.", "Clear") {
            scope.launch {
                val kept = offline.clearPictures()
                val cleared = if (kept == null) null else app.images.clearPictures() && kept
                round++
                app.tell(cleared("Downloaded media", cleared))
            }
        }
    }
    Note("Drafts and accounts are kept.")
}

@Composable
private fun Note(text: String) = Label(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), 14, colors.quiet, height = 21f)

private fun cleared(what: String, done: Boolean?) = when (done) {
    true -> "$what cleared"
    false -> "Some files couldn’t be cleared"
    null -> "Nothing was cleared. Try again in a moment."
}

private fun mediaStorage() = SettingsPage("Pictures and video") { app, live ->
    val disk by produceState<Long?>(null, app.returns) { value = app.images.diskBytes() }
    LaunchedEffect(live.offline, app.returns, live.account.covered) { live.offline.look() }
    Figure("Pictures of kept feeds", live.offline.copies?.values?.sumOf { it.pictures }?.let(app::bytes) ?: "…")
    disk?.takeIf { it > 0 }?.let { Figure("From older versions", app.bytes(it)) }
    Figure("Held in memory now", remember(disk) { app.bytes(app.images.memoryBytes()) })
    Note("Videos play from Reddit and aren’t stored. Only their still pictures are.")
}

/** One block for each feed: what is kept of it, how a download goes, and the steps for it. */
private fun offlineFeeds() = SettingsPage("Feeds for offline reading") { app, live ->
    val offline = live.offline
    val account = live.account
    val scope = rememberCoroutineScope()
    LaunchedEffect(offline, app.returns, account.covered) { offline.look() }
    val copies = offline.copies
    if (copies == null) Note("Kept feeds show here once Reddit has confirmed who is here.")
    else {
        if (app.appearance.metered) Banner("Feeds download only on Wi-Fi or another connection without a data limit.", glyph = Icons.Offline)
        for (feed in if (account.phase == Phase.GUEST) listOf(Feed.POPULAR, Feed.NEWS) else Feed.entries) key(feed) { Keeping(app, offline, feed, copies[feed]) }
        if (copies.size > 1) Pill("Clear all kept feeds", Modifier.fillMaxWidth().padding(16.dp), enabled = offline.idle, quiet = true, height = 46.dp, wide = true) {
            app.ask("Clear all kept feeds?", "This deletes their posts and pictures from this phone. Nothing changes on Reddit.", "Clear") {
                scope.launch { app.tell(cleared("Kept feeds", offline.clear())) }
            }
        }
    }
    Note("Each feed keeps up to ${Offline.POSTS} posts and ${Offline.SPACE / 1_000_000} MB of pictures. Posts that Reddit limits, removed posts and those shared from another post are left out, and so are comments and videos. Stay in Reddit until a download ends.")
    if (account.phase != Phase.GUEST) Note("Only this account sees them, and only after Reddit has confirmed it. Open Reddit before you lose the connection and leave it open.")
}

@Composable
private fun Keeping(app: App, offline: Offline, feed: Feed, copy: Offline.Copy?) = Column(Modifier.fillMaxWidth().ruled().padding(horizontal = 16.dp, vertical = 10.dp)) {
    val scope = rememberCoroutineScope()
    val run = offline.run?.takeIf { it.feed == feed }
    val end = offline.ends[feed]
    Label(feed.label, Modifier.semantics { heading() }, 15, weight = FontWeight.Medium)
    Label(when {
        copy == null -> "Not kept"
        copy.posts == 0 -> "This copy can’t be read. Download it again or clear it."
        else -> listOfNotNull(counted(copy.posts.toLong(), "post"), "from ${lately(copy.at)}", if (copy.pictures > 0) "${app.bytes(copy.words)} and ${app.bytes(copy.pictures)} of pictures" else app.bytes(copy.words),
            if (copy.left > 0) "${counted(copy.left.toLong(), "post")} missing" else null, if (copy.missing > 0) "${counted(copy.missing.toLong(), "picture")} missing" else null).joinToString(" · ")
    }, Modifier.padding(top = 2.dp), 13, colors.quiet)
    AnimatedVisibility(run != null, enter = Motion.unfold(), exit = Motion.fold()) {
        // The numbers stay while the bar folds away.
        val shown = remember { mutableStateOf(run) }.apply { if (run != null) value = run }.value
        Column(Modifier.padding(top = 10.dp)) {
            val part by animateFloatAsState(shown?.run { if (of == 0) 0f else done / of.toFloat() } ?: 0f, Motion.grow(), label = "kept")
            val full = colors.accent
            val empty = colors.line
            Spacer(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).drawBehind { drawRect(empty); drawRect(full, size = size.copy(width = size.width * part)) })
            Label(shown?.run { if (of == 0) "Looking for posts…" else "$done of $of posts" }.orEmpty(), Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, 13, colors.quiet)
        }
    }
    AnimatedVisibility(run == null && end != null, enter = Motion.unfold(), exit = Motion.fold()) {
        val shown = remember { mutableStateOf(end) }.apply { if (end != null) value = end }.value
        Row(Modifier.padding(top = 8.dp).semantics(true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            Icon(if (shown?.good == true) Icons.Check else Icons.Info, if (shown?.good == true) colors.accent else colors.danger, Modifier.padding(end = 8.dp), 17.dp)
            Label(shown?.text.orEmpty(), Modifier.weight(1f), 13)
        }
    }
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
        if (run != null) Pill("Cancel", quiet = true) { offline.stop() }
        else {
            Pill(if (copy == null) "Download" else "Update", enabled = offline.idle && !app.appearance.metered) { offline.keep(feed) }
            if (copy != null) Pill("Clear", enabled = offline.idle, quiet = true) {
                app.ask("Clear ${feed.label}?", "This deletes its kept posts and pictures from this phone. Nothing changes on Reddit.", "Clear") {
                    scope.launch { app.tell(cleared(feed.label, offline.clear(feed))) }
                }
            }
        }
    }
}

private fun aboutSettings() = SettingsPage("Help and about") { app, _ ->
    val version = remember { app.context.run { packageManager.getPackageInfo(packageName, 0).versionName }.orEmpty() }
    Figure("Version", version)
    Way("App info in Android", detail = "Permissions, storage and installation") {
        val details = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", app.context.packageName, null))
        if (runCatching { app.context.startActivity(details) }.isFailure) app.tell("Open App info in Android settings")
    }
    Way("Reddit help") { app.away("https://support.reddithelp.com/") }
    Way("Content policy") { app.away("https://redditinc.com/policies/content-policy") }
    Way("Open source licences", detail = "In Moksha Settings") { MokshaSettings.show(app.context) }
    Way("Open original page", glyph = Icons.Globe) { app.reveal("/", "Reddit") }
}

package applet

import computer.nirvana.moksha.runtime.MokshaSettings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** One page of settings under its bar. */
open class SettingsPage(private val title: String, override val address: String = "", private val body: @Composable ColumnScope.(App, Live) -> Unit) : Screen {
    override val key = "settings:$title"
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, title, scroll) { body(app, live) }

    override suspend fun top(app: App) = scroll.animateScrollTo(0, Motion.page())
}

/** The doors to every setting: Reddit's, which follow the account, and this applet's, which stay on the phone. */
class SettingsScreen : SettingsPage("Settings", "/settings/", { app, live ->
    val self = live.account.self?.takeIf { live.account.phase == Phase.READY }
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
    val media by produceState<Long?>(null, app.returns) { value = app.images.diskBytes() }
    Way("Storage", media?.let(app::bytes).orEmpty(), glyph = Icons.Data) { app.open(storageSettings()) }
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
    prefs.Known(live) { Column { prefs.Flag(app, live, "isNsfw", "is-nsfw", "Mark my profile as 18+") } }
    if (prefs.ready) privacy.Known(live) { privacy.Flag(app, live, "isFollowersEnabled", "allow-followers", "Let people follow me") }
    Eyebrow("Who can see what you do")
    Way("Posts, comments and followers", detail = "Reddit sets this on its own page") { app.reveal(prefs.address, "Profile settings") }
}

private val TOPICS = listOf(
    Triple("isAlcoholAllowed", "Alcohol", "Allow alcohol ads"), Triple("isDatingAllowed", "Dating", "Allow dating ads"), Triple("isGamblingAllowed", "Gambling", "Allow gambling ads"),
    Triple("isPregnancyAndParentingAllowed", "Pregnancy and parenting", "Allow pregnancy and parenting ads"), Triple("isWeightLossAllowed", "Weight loss", "Allow weight loss ads"),
    Triple("isPoliticsAllowed", "Politics and activism", "Allow politics and activism ads"), Triple("isReligionAllowed", "Religion and spirituality", "Allow religion and spirituality ads"))

private fun privacySettings(prefs: Prefs = Prefs("privacy"), more: Prefs = Prefs("preferences")) = SettingsPage("Privacy", prefs.address) { app, live ->
    prefs.Known(live) {
        Column {
            prefs.Flag(app, live, "isFollowersEnabled", "allow-followers", "Let people follow me")
            prefs.Flag(app, live, "isProfileHiddenFromRobots", "search-results", "Show me in search engines", turned = true)
            prefs.Flag(app, live, "isThirdPartyInfoAdPersonalizationAllowed", "3p-ad-personalization", "Personalise ads from partners")
        }
    }
    LaunchedEffect(Unit) { if (!more.ready) more.read(live) }
    Way("Ad topics to see less", if (more.ready && TOPICS.all { more.on(it.first) != null }) TOPICS.count { more.on(it.first) == false }.toString() else "") {
        app.open(SettingsPage("Ad topics to see less", more.address) { _, _ ->
            more.Known(live) { Column { for ((name, topic, part) in TOPICS) more.Flag(app, live, name, "sensitive-ads", "See fewer: $topic", turned = true, part = part) } }
        })
    }
    Way("Clear history") { app.clearHistory(live) }
    Way("Request my data") { app.reveal("/settings/data-request", "Request your data") }
}

private fun preferences(prefs: Prefs = Prefs("preferences")) = SettingsPage("Preferences", prefs.address) { app, live ->
    val member = live.account.phase == Phase.READY
    val data = live.data
    if (member) {
        Eyebrow("Language")
        Way("Languages and translation", detail = "Reddit sets these on its own page") { app.reveal(prefs.address, "Preferences") }
    }
    Eyebrow("Content")
    if (member) prefs.Known(live) { prefs.Flag(app, live, "isNsfwContentShown", "is-nsfw-shown", "Show 18+ posts") }
    Toggle("Blur 18+ pictures", on = app.appearance.blur) { app.appearance.blur = it }
    if (member) Way("Suggestions in Home", detail = "Opens on Reddit") { app.reveal(prefs.address, "Preferences") }
    if (member) Way("Muted communities") { app.open(MutedScreen()) }
    Way("Hidden words", data.list("hiddenWords").size.toString()) { app.open(HiddenWordsScreen()) }
    Eyebrow("Reading")
    val order = Order.entries.find { it.name == data.read("commentOrder") }
    Way("Default comment sort", order?.label ?: "Reddit’s choice") {
        app.show {
            SheetTitle("Default comment sort")
            SheetChoice("Reddit’s choice", order == null) { data.write("commentOrder", null); app.hide() }
            for (one in Order.entries) SheetChoice(one.label, order == one) { data.write("commentOrder", one.name); app.hide() }
        }
    }
    Toggle("Fold AutoModerator comments", on = data.read("foldMods") != "false") { data.write("foldMods", it.toString()) }
    Toggle("Open links inside the applet", "When off, other websites open in your browser", data.read("browserLinks") != "true") { data.write("browserLinks", (!it).toString()) }
    Toggle("Ask before opening other websites", on = data.read("askLinks") == "true") { data.write("askLinks", it.toString()) }
    Toggle("Show the discussion after an article", "When you close a page you opened from a feed", data.read("articleThread") == "true") { data.write("articleThread", it.toString()) }
    if (member && prefs.ready) {
        Eyebrow("On reddit.com")
        prefs.Flag(app, live, "isNsfwMediaBlocked", "safe-browsing-mode", "Blur 18+ pictures")
        prefs.Flag(app, live, "isCommunityStylingEnabled", "community-themes", "Community themes")
        prefs.Flag(app, live, "isVideoAutoplayDisabled", "video-autoplay", "Play videos by themselves", turned = true)
        prefs.Flag(app, live, "isReduceAnimationsFromAwardsEnabled", "reduce-animation", "Reduce animations")
        prefs.Flag(app, live, "isRichEntityHighlightsEnabled", "comment-highlights", "Highlights in comments")
        prefs.Flag(app, live, "isMarkdownDefaultEditorMode", "markdown", "Write in Markdown by default")
        prefs.Flag(app, live, "isNewTabOpenedForPostView", "open-in-new-tab", "Open posts in a new tab")
    }
}

/** Also opened from the inbox. */
fun notificationSettings(prefs: Prefs = Prefs("notifications")) = SettingsPage("Notifications", prefs.address) { app, live ->
    live.alerts.Settings()
    prefs.Known(live) { Column { prefs.Notices(app, live) } }
    Way("By community", if (live.mine.loaded) live.mine.communities.size.toString() else "") { app.open(ByCommunityScreen()) }
}

class QuietScreen : SettingsPage("Quiet hours", body = { _, live -> live.alerts.Quiet() })

private fun chatSettings(prefs: Prefs = Prefs("privacy")) = SettingsPage("Chat and messages", prefs.address) { app, live ->
    Eyebrow("Who can start a chat")
    prefs.Known(live) {
        Column { prefs.Pick(app, live, "acceptChatRequestsFrom", "allow-chat-requests", listOf("ANYBODY" to "Everyone", "ACCOUNT_AGE_30_DAYS" to "Accounts older than 30 days", "NOBODY" to "Nobody")) }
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
    Toggle("Play videos by themselves", "Without sound, while they are in view", look.autoplay) { look.autoplay = it }
    if (look.autoplay) Toggle("Only on Wi-Fi", "On mobile data, tap a video to play it", look.wifiFilms) { look.wifiFilms = it }
    Toggle("Load pictures by themselves", "When off, tap a post to load its picture", !look.tapMedia) { look.tapMedia = !it }
    if (!look.tapMedia) Toggle("Show pictures on mobile data", on = look.mobilePictures) { look.mobilePictures = it }
    Toggle("Keep history", "The last 100 posts you opened, only on this phone", data.read("historyOff") != "true") { data.write("historyOff", (!it).toString()) }
    Eyebrow("Swipes")
    Toggle("Swipe a post to vote or save", "Comments too. Swiping then no longer changes the feed.", look.swipes) { look.swipes = it }
    if (look.swipes) {
        Way("Swipe right", look.swipeRight.label) { app.show { SheetTitle("Swipe right"); for (one in Swipe.entries) SheetChoice(one.label, one == look.swipeRight, one.glyph) { look.swipeRight = one; app.hide() } } }
        Way("Swipe left", look.swipeLeft.label) { app.show { SheetTitle("Swipe left"); for (one in Swipe.entries) SheetChoice(one.label, one == look.swipeLeft, one.glyph) { look.swipeLeft = one; app.hide() } } }
    }
    Eyebrow("Thread")
    Toggle("Jump button", "Goes to the next comment", data.read("jump") != "false") { data.write("jump", it.toString()) }
    Way("Text size", look.textSize.label) {
        app.show { SheetTitle("Text size"); for (size in TextSize.entries) SheetChoice(size.label, size == look.textSize) { look.textSize = size; app.hide() } }
    }
}

private fun storageSettings() = SettingsPage("Storage") { app, _ ->
    var round by remember { mutableIntStateOf(0) }
    val media by produceState<Long?>(null, round) { value = app.images.diskBytes() }
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(16.dp)) {
        Label(media?.let(app::bytes) ?: "…", Modifier.semantics { heading() }, 28, colors.accent, FontWeight.Bold)
        Label("Pictures kept on this phone", size = 14, color = colors.quiet)
    }
    Figure("Pictures", media?.let(app::bytes).orEmpty())
    Figure("Held in memory now", remember(round, media) { app.bytes(app.images.memoryBytes()) })
    Pill("Clear downloaded media", Modifier.fillMaxWidth().padding(16.dp), quiet = true, height = 46.dp, wide = true) {
        app.ask("Clear downloaded media?", "Pictures load again when you need them. This covers every account on this phone.", "Clear") {
            scope.launch {
                val cleared = app.images.clearPictures()
                round++
                app.tell(if (cleared) "Downloaded media cleared" else "Some files couldn’t be cleared")
            }
        }
    }
    Label("Drafts and accounts are kept. Feeds are never stored for offline reading.", Modifier.padding(horizontal = 16.dp), 14, colors.quiet, height = 21f)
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

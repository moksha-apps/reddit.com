package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val NAME = 30
private const val ABOUT = 200

/** The reader's own name and words. Pictures and links are changed on Reddit's page. */
class EditProfileScreen(private val person: Profile?) : Screen {
    override val key = "editprofile"
    override val address = "/settings/profile"
    override val bare = true
    override val rises = true
    override val steady get() = true
    private val prefs = Prefs("profile")
    private val privacy = Prefs("privacy")
    private val scroll = ScrollState(0)
    private var name by mutableStateOf<String?>(null)
    private var about by mutableStateOf<String?>(null)
    private var busy by mutableStateOf(false)
    private var trouble by mutableStateOf("")

    private fun changed(text: String?, value: String) = text != null && prefs.text(value).let { it != null && it != text.trim() }
    private val edited get() = changed(name, "displayName") || changed(about, "about")

    private fun save(app: App, live: Live) {
        if (busy) return
        busy = true
        trouble = ""
        live.actions.go {
            try {
                for ((text, value, mark) in listOf(Triple(name, "displayName", "display-name"), Triple(about, "about", "description"))) {
                    if (text == null || !changed(text, value)) continue
                    val ended = prefs.write(live, value, mark, text.trim())
                    if (ended.outcome == Outcome.DONE) continue
                    val what = if (value == "about") "your description" else "your name"
                    trouble = if (ended.outcome == Outcome.UNSURE) "Reddit didn’t confirm $what. Check your profile before you save again." else ended.message.ifEmpty { "Reddit didn’t take $what. Nothing else was sent." }
                    return@go
                }
                app.tell("Profile saved")
                if (app.visits.top === this@EditProfileScreen) app.leave()
            } finally { busy = false }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        val shownName = name ?: prefs.text("displayName").orEmpty()
        val shownAbout = about ?: prefs.text("about").orEmpty()
        WriteBar(app, "Edit profile", "Save", prefs.ready && edited && shownName.length <= NAME && shownAbout.length <= ABOUT, busy) { save(app, live) }
        Column(Modifier.weight(1f).verticalScroll(scroll).navigationBarsPadding().padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                val site = { app.reveal(address, "Profile settings") }
                Box(Modifier.fillMaxWidth().height(112.dp).clipToBounds()) {
                    if (person != null && person.banner.isNotEmpty()) Picture(person.banner, with(LocalDensity.current) { 720.dp.roundToPx() }, Modifier.fillMaxSize())
                    else Artwork(Art.DUNES, Modifier.fillMaxSize(), wide = true)
                    Pill("Change banner", Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 4.dp), fill = colors.page, ink = colors.text, action = site)
                }
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(person?.icon.orEmpty().ifEmpty { live.mine.picture }, 64.dp, Modifier.padding(end = 14.dp), live.account.self?.name.orEmpty())
                    Pill("Change picture", quiet = true, action = site)
                }
                if (trouble.isNotEmpty()) Banner(trouble, glyph = Icons.Warn)
                prefs.Known(live) {
                    Column {
                        Entry("Display name", "${shownName.length}/$NAME", Modifier.padding(horizontal = 16.dp)) { Field(shownName, { name = it }, live.account.self?.name.orEmpty(), one = true, enabled = !busy && prefs.text("displayName") != null) }
                        Entry("About", "${shownAbout.length}/$ABOUT", Modifier.padding(16.dp)) { Field(shownAbout, { about = it }, "A few words about you", Modifier.heightIn(min = 84.dp), enabled = !busy && prefs.text("about") != null) }
                        if (prefs.text("displayName") == null || prefs.text("about") == null) Label("Part of your profile couldn’t be read from Reddit, so it can’t be changed here now.", Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), 13, colors.quiet)
                        if (shownName.length > NAME || shownAbout.length > ABOUT) Label("Reddit takes up to $NAME characters for the name and $ABOUT for the rest.", Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), 13, colors.danger)
                        Way("Social links", detail = "Opens on Reddit", open = site)
                        Way("Active communities", detail = "Reddit’s page sets who sees them", open = site)
                        privacy.Known(live) { privacy.Flag(app, live, "isProfileHiddenFromRobots", "search-results", "Let search engines find me", turned = true) }
                    }
                }
            }
        }
    }

    override fun back(app: App): Boolean {
        if (busy) return true
        if (!edited) return false
        app.ask("Discard your changes?", "Your profile stays as it was.", "Discard", "Keep editing", danger = true) { app.leave() }
        return true
    }
}

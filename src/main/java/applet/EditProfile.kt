package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** The reader's own name, words and pictures, as Reddit has them. They are changed on Reddit's page. */
class EditProfileScreen(private val person: Profile?) : Screen {
    override val key = "editprofile"
    override val address = "/settings/profile"
    override val bare = true
    override val rises = true
    private val prefs = Prefs("profile")
    private val privacy = Prefs("privacy")
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        TopBar(app, "Edit profile", close = true)
        Column(Modifier.weight(1f).verticalScroll(scroll).navigationBarsPadding().padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                val site = { prefs.change(live) }
                Box(Modifier.fillMaxWidth().height(112.dp).clipToBounds()) {
                    if (person != null && person.banner.isNotEmpty()) Picture(person.banner, with(LocalDensity.current) { 720.dp.roundToPx() }, Modifier.fillMaxSize())
                    else Artwork(Art.DUNES, Modifier.fillMaxSize(), wide = true)
                    Pill("Change banner", Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 4.dp), fill = colors.page, ink = colors.text, action = site)
                }
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(person?.icon.orEmpty().ifEmpty { live.mine.picture }, 64.dp, Modifier.padding(end = 14.dp), live.account.self?.name.orEmpty())
                    Pill("Change picture", quiet = true, action = site)
                }
                prefs.Known(live) {
                    Column {
                        for ((title, value) in listOf("Display name" to "displayName", "About" to "about")) {
                            val now = prefs.text(value)
                            Way(title, detail = if (now == null) "Couldn’t be read. $THERE" else now.ifEmpty { THERE }) { prefs.change(live) }
                        }
                        Way("Social links", detail = "Opens on Reddit", open = site)
                        Way("Active communities", detail = "Reddit’s page sets who sees them", open = site)
                        privacy.Known(live) { privacy.Flag(live, "isProfileHiddenFromRobots", "Let search engines find me", turned = true) }
                    }
                }
            }
        }
    }
}

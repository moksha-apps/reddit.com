package applet

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The You tab: the reader's own profile, or the way to have one. */
class MeScreen : Screen {
    override val key = "me"
    override val address get() = profile?.address ?: "/settings/"
    private var profile: ProfileScreen? = null
    private val scroll = ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) {
        val self = live.account.self
        if (live.account.phase == Phase.GUEST || self == null) { profile = null; Guest(app); return }
        val mine = profile?.takeIf { it.name == self.name } ?: ProfileScreen(self.name, home = true).also { profile = it }
        androidx.compose.runtime.key(mine) { mine.Draw(app, live) }
    }

    @Composable
    private fun Guest(app: App) = Column(Modifier.fillMaxSize().background(colors.card)) {
        Box(Modifier.background(colors.bar).ruled().statusBarsPadding()) {
            Crown(app, "You", lead = { Tap(Icons.Menu, "Communities") { app.drawer = true } }) { Tap(Icons.Settings, "Settings") { app.open(SettingsScreen()) } }
        }
        Column(Modifier.weight(1f).verticalScroll(scroll).navigationBarsPadding().padding(bottom = BarHeight + 16.dp)) {
            Blank("You’re reading signed out", "Sign in to vote, comment, post and see your own communities.", action = "Sign in", art = Art.BLOOM) { app.signIn() }
            Way("Accounts", app.profiles.label(app.profiles.current), glyph = Icons.Person) { app.show { Accounts(app) } }
            Way("Opened on this phone", glyph = Icons.Clock) { app.open(HistoryScreen()) }
            Way("Theme", app.appearance.look.label, glyph = Icons.Theme) { app.show { LookSheet(app) } }
        }
    }

    override suspend fun top(app: App) { profile?.top(app) ?: scroll.animateScrollTo(0, Motion.page()) }
}

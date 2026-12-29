package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Reddit has not said yet whether somebody is signed in, or the account is being changed. Home stands in until then. */
val App.connecting: Boolean get() {
    val phase = live?.account?.phase
    return profiles.switching || !profiles.choosing && profiles.attempt == null && phase != Phase.SIGN_IN && phase != Phase.READY && phase != Phase.GUEST
}

/** Why the check takes long, with what can be done about it. */
private class Snag(val title: String, val detail: String, val restart: Boolean = false)

/**
 * Home while it is still being found out who is signed in: its bars over grey posts. Nothing of the last account is in it.
 * When that fails or takes long, it says so here, so somebody who is signed in never lands on the page for signing in.
 */
@Composable
fun Connecting(app: App, restart: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().background(colors.ground)) {
    val wide = maxWidth >= 720.dp
    val live = app.live
    val account = live?.account
    var slow by remember(live) { mutableStateOf(false) }
    LaunchedEffect(live) { if (live == null) { delay(8_000); slow = true } }
    val connection = account?.connection?.collectAsState()?.value
    val snag = when {
        app.profiles.switching -> null
        app.ended -> Snag("The browser disconnected", "Restart it, or choose another browser in Moksha Settings.", true)
        live == null && slow -> Snag("The browser is taking long", "Restart it, or choose another browser in Moksha Settings.", true)
        account?.phase != Phase.STUCK -> null
        connection == ReaderState.TIMEOUT -> Snag("Reddit hasn’t answered yet", "Check your connection, or open Reddit to look for a notice.")
        connection == ReaderState.UNAVAILABLE -> Snag("Reddit didn’t load", "Open Reddit to look for a notice, or choose another browser in Moksha Settings.")
        else -> Snag("Still checking your account", "Reddit is open but hasn’t said who is signed in.")
    }
    // The bars look as they do on Home. They have nothing to open before the account is known, so they take no touch and no focus.
    Row(Modifier.fillMaxSize().leaves { true }) {
        if (wide) BottomBar(app, null, Modifier, rail = true)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.background(colors.bar).statusBarsPadding()) {
                val ink = if (snag == null) colors.text else colors.quiet
                Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp), Alignment.Center) { Icon(Icons.Menu, ink) }
                    Label("Home", Modifier.padding(start = 4.dp).weight(1f), 18, colors.text, FontWeight.Bold)
                    Box(Modifier.size(48.dp), Alignment.Center) { Icon(Icons.Search, ink) }
                    Box(Modifier.size(48.dp), Alignment.Center) { Spacer(Modifier.size(30.dp).background(colors.fog, CircleShape)) }
                }
                Tabs(Feed.entries, Feed.FOR_YOU, { it.label }) { }
                Divider()
            }
            // As many as fill a tall screen. What does not fit is cut off.
            Box(Modifier.weight(1f).fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true)) {
                if (snag == null) Bones(count = if (app.profiles.moved || app.profiles.switching) 6 else 5, posts = !app.profiles.moved && !app.profiles.switching)
            }
            if (!wide) BottomBar(app, null, Modifier)
        }
    }
    if (snag == null) Spacer(Modifier.size(1.dp).semantics {
        contentDescription = if (app.profiles.switching) "Switching accounts" else "Connecting to Reddit"
        liveRegion = LiveRegionMode.Polite
    })
    else Snagged(app, snag, Modifier.align(Alignment.Center).statusBarsPadding().padding(start = if (wide) 80.dp else 0.dp, top = BarHeight + TabsHeight, bottom = if (wide) 0.dp else BarHeight), restart)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Snagged(app: App, snag: Snag, modifier: Modifier, restart: () -> Unit) =
    Column(modifier.widthIn(max = 560.dp).fillMaxWidth().leaves { app.sheet != null || app.question != null }.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(28.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        val account = app.live?.account
        val still = !app.opening
        // Somebody was proven here in this run, so only their own account may come back.
        val known = account?.covered == true || account?.self != null
        Artwork(Art.PEAK, Modifier.padding(bottom = 22.dp))
        Label(snag.title, Modifier.semantics { heading() }, 23, colors.text, FontWeight.Bold, height = 29f)
        Label(if (still) snag.detail else "Opening Reddit…", Modifier.padding(top = 10.dp), 15, colors.quiet, height = 23f)
        FlowRow(Modifier.padding(top = 20.dp), Arrangement.spacedBy(10.dp)) {
            if (snag.restart) Pill("Restart browser", height = 46.dp, wrap = true, action = restart)
            else {
                Pill("Reconnect", height = 46.dp, wrap = true, glyph = Icons.Reload, enabled = still) { account?.reconnect() }
                Pill("Open Reddit", quiet = true, height = 46.dp, wrap = true, enabled = still) { app.reveal("/", "Reddit") }
            }
        }
        FlowRow(Modifier.padding(top = 6.dp).offset(x = (-12).dp)) {
            TextButton("Moksha Settings") { computer.nirvana.moksha.runtime.MokshaSettings.show(app.context) }
            if (!known) TextButton("Switch or add account", enabled = still) { app.show { Accounts(app) } }
            if (!known && account != null && !app.profiles.met) TextButton("Browse without an account", enabled = still) { account.browse() }
        }
    }

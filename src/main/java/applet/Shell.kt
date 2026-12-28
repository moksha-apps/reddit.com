package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

/** Everything on screen: the open pages, the bars and what floats over them. */
@Composable
fun Shell(app: App, reconnect: () -> Unit) {
    app.bars.travel = with(LocalDensity.current) { (BarHeight + TabsHeight).toPx() }
    val live = app.live
    Box(Modifier.fillMaxSize()) {
        val reading = live != null && live.account.phase in setOf(Phase.READY, Phase.GUEST)
        val modal = live?.account?.covered != true && (app.sheet != null || app.question != null)
        if (live != null && reading) Pages(app, live)
        else Box(Modifier.fillMaxSize().then(if (modal) Modifier.clearAndSetSemantics { } else Modifier)) {
            Welcome(app, live, reconnect)
        }
        if ((!reading || live.account.covered) && !modal) {
            Tap(Icons.Settings, "Moksha Settings", Modifier.align(Alignment.TopEnd).statusBarsPadding()
                .padding(4.dp).background(colors.card, androidx.compose.foundation.shape.CircleShape)) {
                computer.nirvana.moksha.runtime.MokshaSettings.show(app.context)
            }
        }
        if (!reading && live?.account?.covered != true) {
            SheetHost(app)
            AskHost(app)
        }
        if (!app.ended && live?.account?.covered != true) ToastHost(app)
        if (app.profiles.switching) Box(Modifier.fillMaxSize().background(colors.page)
            .pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) { Label("Switching accounts…") }
    }
}

@Composable
private fun Pages(app: App, live: Live) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = maxWidth >= 720.dp
    val focus = LocalFocusManager.current
    LaunchedEffect(app.away) { if (app.away) focus.clearFocus() }
    key(live.account.self?.id) {
        val visits = app.visits
        val leaving = visits.leaving
        val bare = visits.top.bare
        // The page below stays composed, so Back shows it at once.
        val pages = visits.stack.takeLast(if (leaving == null) 2 else 1) + listOfNotNull(leaving)
        Beneath(app) {
            if (wide && !bare) BottomBar(app, live, Modifier, rail = true)
            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().nestedScroll(app.bars)) {
                pages.forEachIndexed { index, page ->
                    key(page) {
                        val upper = index == pages.lastIndex && pages.size > 1
                        val under = index < pages.lastIndex
                        // The view behind all pages has this colour already. Only a page that moves over another one paints its own.
                        val paper = colors.page
                        // Covered, it cannot be reached. It is still drawn when the page above lets it through.
                        val covered by remember(under) { derivedStateOf { under && visits.leaving == null && visits.cover.value == 1f } }
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            if (upper && page.clear) alpha = visits.cover.value
                            else if (upper && page.rises) translationY = (1f - visits.cover.value) * size.height
                            else if (upper) translationX = (1f - visits.cover.value) * size.width
                            else if (under && !pages.last().rises && !pages.last().clear) translationX = -visits.cover.value * size.width * .2f
                        }.drawWithContent { if (!covered || pages.last().clear) drawContent() }.then(if (covered) Modifier.clearAndSetSemantics { } else Modifier).drawBehind { if (upper && !page.clear && (visits.leaving != null || visits.cover.value < 1f)) drawRect(paper) }
                            .pointerInput(Unit) { detectTapGestures { } }) { CompositionLocalProvider(LocalFront provides (page === visits.top)) { page.Draw(app, live) } }
                    }
                }
            }
        }
        if (!bare && !wide) Beneath(app) {
            BottomBar(app, live, Modifier.align(Alignment.Bottom).graphicsLayer { translationY = app.bars.level * size.height })
        }
        Box(if (live.account.covered) Modifier.fillMaxSize().clearAndSetSemantics { } else Modifier.fillMaxSize()) {
            SheetHost(app)
            AskHost(app)
        }
        if (app.opening) Box(Modifier.fillMaxSize().background(colors.page.copy(alpha = .7f)).pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) { Ring() }
        if (live.account.covered) Box(Modifier.fillMaxSize().background(colors.page).pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) { Ring() }
    }
}

/** What a sheet, a question or an account that is not proven covers. A screen reader cannot reach it until then. */
@Composable
private fun Beneath(app: App, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxSize().then(if (app.sheet != null || app.question != null || app.live?.account?.covered == true) Modifier.clearAndSetSemantics { } else Modifier), content = content)

/** Public choices are independent of the website's account check. */
@Composable
private fun Welcome(app: App, live: Live?, restart: () -> Unit) {
    val account = live?.account
    val stuck = account?.phase == Phase.STUCK
    val waiting = account == null || account.phase == Phase.STARTING
    val hidden = account?.covered == true || account?.self != null
    val connection = account?.connection?.collectAsState()?.value
    var slow by remember(live) { mutableStateOf(false) }
    LaunchedEffect(live) { if (live == null && !app.ended) { kotlinx.coroutines.delay(8_000); slow = true } }
    val detail = when {
        app.ended -> "The browser disconnected. Reconnect or choose a browser in Moksha Settings."
        app.opening -> "Opening Reddit…"
        stuck && connection == ReaderState.TIMEOUT -> "Reddit hasn’t answered yet. Check your connection or open Reddit to look for a notice."
        stuck -> "The browser couldn’t read Reddit. Check the website or choose a browser in Moksha Settings."
        slow -> "The browser is taking longer than usual. Restart or choose a browser in Moksha Settings."
        waiting -> "Connecting to Reddit…"
        else -> "Read Popular and explore communities, or sign in for your own feed."
    }
    Box(Modifier.fillMaxSize().systemBarsPadding(), Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 60.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label("MOKSHA  ·  REDDIT.COM", size = 11, color = colors.quiet, weight = FontWeight.Medium, mono = true, spacing = 0.08.em)
            Label("Reddit", Modifier.semantics { heading() }, 32, colors.strong, FontWeight.Bold)
            Label(detail, Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                16, colors.text, height = 23f)
            if (app.ended || slow) Pill("Restart browser", wide = true, action = restart)
            if (live != null) {
                if (!hidden) {
                    Pill("Browse without an account", wide = true, height = 50.dp, enabled = !app.opening) { live.account.browse() }
                }
                if (stuck) Pill("Reconnect", wide = true, enabled = !app.opening) { live.account.reconnect() }
                Pill("Open Reddit", wide = true, quiet = true, enabled = !app.opening) { app.reveal("/", "Reddit") }
                if (!hidden) {
                    Pill("Sign in on reddit.com", wide = true, quiet = true, enabled = !app.opening) { app.signIn() }
                    Pill("Explore interests", wide = true, quiet = true, enabled = !app.opening) {
                        live.account.browse()
                        app.choose(Tab.DISCOVER)
                        app.show { Interests(app, live) }
                    }
                }
            }
            if (!hidden) {
                Pill("Theme", wide = true, quiet = true) { app.show { LookSheet(app) } }
                if (live != null || app.ended)
                    Pill("Switch or add account", wide = true, quiet = true) { app.show { Accounts(app) } }
            }
        }
    }
}

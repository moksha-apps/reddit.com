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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** Everything on screen: the open pages, the bars and what floats over them. */
@Composable
fun Shell(app: App, reconnect: () -> Unit) {
    app.bars.travel = with(LocalDensity.current) { (BarHeight + TabsHeight).toPx() }
    val live = app.live
    Box(Modifier.fillMaxSize()) {
        val reading = live != null && live.account.phase in setOf(Phase.READY, Phase.GUEST)
        val modal = live?.account?.covered != true && (app.sheet != null || app.question != null)
        if (live != null && reading) Pages(app, live)
        else if (!app.connecting) Box(Modifier.fillMaxSize().leaves { modal }) {
            Welcome(app, live, reconnect)
        }
        // It fades away from the feed that has taken its place below.
        androidx.compose.animation.AnimatedVisibility(app.connecting, enter = androidx.compose.animation.EnterTransition.None, exit = androidx.compose.animation.fadeOut(Motion.fade())) { Connecting(app, reconnect) }
        if ((if (reading) live.account.covered else !app.connecting) && !modal) {
            Tap(Icons.Settings, "Moksha Settings", Modifier.align(Alignment.TopEnd).statusBarsPadding()
                .padding(4.dp).background(colors.card, androidx.compose.foundation.shape.CircleShape)) {
                computer.nirvana.moksha.runtime.MokshaSettings.show(app.context)
            }
        }
        if (!reading && live?.account?.covered != true && !app.profiles.switching) {
            SheetHost(app)
            AskHost(app)
        }
        if (!app.ended && live?.account?.covered != true) ToastHost(app)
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
        val pages = listOfNotNull(visits.past) + visits.stack.takeLast(if (leaving == null) 2 else 1) + listOfNotNull(leaving)
        Beneath(app) {
            if (wide && !bare) BottomBar(app, live, Modifier, rail = true)
            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().onSizeChanged { app.pageWidth = it.width.toFloat() }.nestedScroll(app.bars)) {
                pages.forEachIndexed { index, page ->
                    key(page) {
                        // The page of the tab before fades out in place, below those of the open tab.
                        val old = page === visits.past
                        val under = !old && index < pages.lastIndex
                        val upper = index == pages.lastIndex && index > 0 && pages[index - 1] !== visits.past
                        // The view behind all pages has this colour already. Only a page that moves over another one paints its own.
                        val paper = colors.ground
                        // Covered, it cannot be reached. It is still drawn when the page above lets it through.
                        val covered by remember(under) { derivedStateOf { under && visits.leaving == null && visits.cover.value == 1f } }
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            val entry = visits.entry.value
                            if (old) {
                                alpha = visits.seen * (1f - entry)
                                translationX = -entry * 28.dp.toPx() * visits.way
                                return@graphicsLayer
                            }
                            alpha = entry
                            translationX = (1f - entry) * 28.dp.toPx() * visits.way
                            // The viewer moves its own picture, from where it was tapped and back.
                            if (upper && page.clear) Unit // The viewer moves its own picture.
                            else if (upper && page.rises) translationY = (1f - visits.cover.value) * size.height
                            else if (upper) {
                                // It comes in from close by while it fades, so the eye never has to cross the whole screen.
                                translationX = (1f - visits.cover.value) * size.width * Motion.step
                                alpha = entry * (visits.cover.value / .6f).coerceAtMost(1f)
                            } else if (under && !pages.last().rises && !pages.last().clear) translationX = -visits.cover.value * size.width * Motion.step / 3
                        }.drawWithContent { if (!covered || pages.last().clear) drawContent() }.leaves { old || page === visits.leaving || under && visits.leaving == null || upper && visits.cover.value < FAINT || visits.entry.value < FAINT }.drawBehind { if (upper && !page.clear && (visits.leaving != null || visits.cover.value < 1f)) drawRect(paper) }
                            .pointerInput(Unit) { detectTapGestures { } }) { CompositionLocalProvider(LocalFront provides (page === visits.top)) { Page(page, app, live) } }
                    }
                }
            }
        }
        // Each of these guards only its own place. A guard on a box that fills the screen would take the touches of the pages below.
        if (!bare && !wide) BottomBar(app, live, Modifier.align(Alignment.BottomStart).graphicsLayer { translationY = app.bars.level * size.height }.leaves { app.bars.away || app.busy })
        val shut = { live.account.covered || app.opening }
        DrawerHost(app, live, shut)
        SheetHost(app, shut)
        AskHost(app, shut)
        LaunchedEffect(app.unproven) { if (app.unproven) app.settle() }
        if (app.opening) Box(Modifier.fillMaxSize().background(colors.ground.copy(alpha = .7f)).pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) { Ring() }
        if (live.account.covered) Box(Modifier.fillMaxSize().background(colors.ground).pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) { Ring() }
    }
}

/** A page of its own to Compose, so one page coming or going leaves the others alone. */
@Composable
private fun Page(page: Screen, app: App, live: Live) { page.Draw(app, live) }

/** What a sheet, a question, the way to Reddit or an account that is not proven covers. Nothing in it can be used until then. */
@Composable
private fun Beneath(app: App, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxSize().leaves { app.busy }, content = content)

/** Something stands over the pages and the bars. */
private val App.busy get() = sheet != null || question != null || drawer || opening || profiles.switching || live?.account?.covered == true

/** Public choices are independent of the website's account check. */
@Composable
private fun Welcome(app: App, live: Live?, restart: () -> Unit) {
    val account = live?.account
    val stuck = account?.phase == Phase.STUCK
    val choosing = app.profiles.choosing
    val waiting = account == null || account.phase == Phase.STARTING && !account.open
    val hidden = account?.covered == true || account?.self != null
    val attempt = app.profiles.attempt
    val connection = account?.connection?.collectAsState()?.value
    var slow by remember(live) { mutableStateOf(false) }
    LaunchedEffect(live) { if (live == null && !app.ended && !choosing) { kotlinx.coroutines.delay(8_000); slow = true } }
    val detail = when {
        app.ended -> "The browser disconnected. Reconnect or choose a browser in Moksha Settings."
        choosing -> "Nothing opens until you choose which one to use."
        app.opening -> "Opening Reddit…"
        stuck && connection == ReaderState.TIMEOUT -> "Reddit hasn’t answered yet. Check your connection or open Reddit to look for a notice."
        stuck -> "The browser couldn’t read Reddit. Check the website or choose a browser in Moksha Settings."
        slow -> "The browser is taking longer than usual. Restart or choose a browser in Moksha Settings."
        waiting -> "Connecting to Reddit…"
        attempt?.made == true -> "This opens a separate session. Your other accounts stay signed in. Cancel goes back to ${app.profiles.label(attempt.from)}."
        attempt != null -> "Sign in again to use this account, or cancel to go back to ${app.profiles.label(attempt.from)}."
        app.profiles.lapsed -> "Reddit signed this account out. Sign in again to see your feeds, drafts and inbox."
        else -> "Read Popular and explore communities, or sign in for your own feed."
    }
    val title = if (choosing) "Choose an account" else if (attempt == null) "Look around first" else if (attempt.made) "Add an account" else "Sign in again"
    // Signing in and browsing live in a bar pinned to the foot, so they never need a scroll to reach.
    val signs = live != null && !hidden
    val footer = signs || attempt != null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val artHeight = (maxHeight * .38f).coerceAtMost(330.dp)
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    WelcomeFace(title, detail, artHeight, Modifier.fillMaxWidth())
                    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (choosing) Choices(app)
                        if (app.ended || slow) Pill("Restart browser", wide = true, action = restart)
                        if (live != null) {
                            if (stuck) Pill("Reconnect", wide = true, enabled = !app.opening) { live.account.reconnect() }
                            Pill("Open Reddit", wide = true, quiet = true, enabled = !app.opening) { app.reveal("/", "Reddit") }
                            if (!hidden && attempt == null) Pill("Explore interests", wide = true, quiet = true, enabled = !app.opening) {
                                live.account.browse()
                                app.choose(Tab.DISCOVER)
                                app.open(InterestsScreen())
                            }
                        }
                        if (!hidden) {
                            Pill("Theme", wide = true, quiet = true) { app.show { LookSheet(app) } }
                            if (live != null || app.ended)
                                Pill("Switch or add account", wide = true, quiet = true) { app.show { Accounts(app) } }
                        }
                    }
                }
                if (footer) Column(Modifier.fillMaxWidth().background(colors.page).navigationBarsPadding()) {
                    Divider()
                    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (attempt != null) Pill("Cancel", wide = true, height = 50.dp, quiet = true, enabled = !app.opening) { app.profiles.abandon(app) }
                        else Pill("Browse without an account", wide = true, height = 50.dp, quiet = true, enabled = !app.opening) { live?.account?.browse() }
                        if (signs) Pill("Sign in on reddit.com", wide = true, height = 50.dp, enabled = !app.opening) { app.signIn() }
                    }
                }
            }
        }
    }
}

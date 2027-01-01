package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/** Everything on screen: the open pages, the bars and what floats over them. */
@Composable
fun Shell(app: App, reconnect: () -> Unit) {
    app.bars.travel = with(LocalDensity.current) { (BarHeight + TabsHeight).toPx() }
    val live = app.live
    Box(Modifier.fillMaxSize()) {
        // Somebody who was proven here keeps their pages while a check fails or starts over. They are covered, and only that person gets them back.
        val reading = live != null && (live.account.phase == Phase.READY || live.account.phase == Phase.GUEST || live.account.self != null)
        val modal by remember(live) { derivedStateOf { app.raised && !app.unproven } }
        if (live != null && reading) Pages(app, live)
        else if (!app.connecting) Box(Modifier.fillMaxSize().leaves { modal }) {
            Welcome(app, live, reconnect)
        }
        // It fades away from the feed that has taken its place below.
        androidx.compose.animation.AnimatedVisibility(app.connecting, enter = androidx.compose.animation.EnterTransition.None, exit = androidx.compose.animation.fadeOut(Motion.fade())) { Connecting(app, reconnect) }
        if (!app.connecting && (!reading || live.account.covered) && !modal) {
            Tap(Icons.Settings, "Moksha Settings", Modifier.align(Alignment.TopEnd).statusBarsPadding()
                .padding(4.dp).background(colors.card, androidx.compose.foundation.shape.CircleShape)) {
                computer.nirvana.moksha.runtime.MokshaSettings.show(app.context)
            }
        }
        if (!reading) {
            if (!app.ended && live?.account?.covered != true) ToastHost(app)
            if (live?.account?.covered != true && !app.profiles.switching) {
                SheetHost(app)
                AskHost(app)
            }
        }
    }
}

@Composable
private fun Pages(app: App, live: Live) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = maxWidth >= 720.dp
    val focus = LocalFocusManager.current
    LaunchedEffect(app.away) { if (app.away) focus.clearFocus() }
    key(live.account.self?.id) {
        val visits = app.visits
        val pages = visits.pages
        val resting = visits.resting
        val moved = visits.leaving ?: visits.top.takeIf { visits.stack.size > 1 }
        val below = if (visits.leaving != null) visits.top else visits.stack.getOrNull(visits.stack.size - 2)
        Beneath(app) {
            if (wide && !visits.top.bare) BottomBar(app, live, Modifier, rail = true)
            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().onSizeChanged { app.pageWidth = it.width.toFloat() }.nestedScroll(app.bars).steady()) {
                // Pages at rest are in the same row as the others, so one that comes back or goes is moved and never built again.
                (resting + pages).forEachIndexed { index, page ->
                    key(page) {
                        val rests = index < resting.size
                        // The page of the tab before fades out in place, below those of the open tab.
                        val old = page === visits.past
                        val upper = !old && page === moved
                        val under = !old && page === below
                        // One that no longer has a place stays where a movement was broken off, and fades.
                        val spare = !old && !upper && !under && page !== visits.top
                        // The view behind all pages has this colour already. Only a page that moves over another one paints its own.
                        val paper = colors.ground
                        // Covering a page should not discard the display list needed by the first frame of Back.
                        val opaqueTop = !pages.last().clear
                        val over = index > resting.size
                        val background by remember(page, upper, over) {
                            derivedStateOf {
                                !page.clear && (upper && (visits.leaving != null || visits.cover.value < 1f) ||
                                    over && visits.held.isNotEmpty())
                            }
                        }
                        val front = remember { derivedStateOf { page === visits.top } }
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            if (rests) { aside(); visits.drawn.remove(page); return@graphicsLayer }
                            val entry = visits.entry.value
                            val cover = visits.cover.value
                            var x = if (old) -entry * 28.dp.toPx() * visits.way else (1f - entry) * 28.dp.toPx() * visits.way
                            var y = 0f
                            var solid = if (old) 1f - entry else entry
                            if (old || page.clear) Unit // The viewer moves its own picture, from where it was tapped and back.
                            else if (upper && page.rises) y = (1f - cover) * size.height
                            else if (upper) {
                                // It comes in from close by while it fades, so the eye never has to cross the whole screen.
                                x = (1f - cover) * size.width * Motion.step
                                solid = entry * (cover / .6f).coerceAtMost(1f)
                            } else if (under && moved?.rises != true && moved?.clear != true) x = -cover * size.width * Motion.step / 3
                            visits.held[page]?.let { from ->
                                val blend = visits.blend.value
                                if (spare) { x = from.x; y = from.y; solid = if (page in visits.stack) from.alpha else from.alpha * (1f - blend) }
                                else { x = lerp(from.x, x, blend); y = lerp(from.y, y, blend); solid = lerp(from.alpha, solid, blend) }
                            }
                            val covered = under && opaqueTop && visits.leaving == null && cover == 1f && visits.held.isEmpty()
                            alpha = if (covered) 0f else solid
                            translationX = x
                            translationY = y
                            visits.drawn[page] = Visits.Place(x, y, solid, visits.come(page))
                        }.leaves { !visits.ready(page) }
                            .drawBehind { if (background) drawRect(paper) }
                            .pointerInput(Unit) { detectTapGestures { } }) { CompositionLocalProvider(LocalFront provides front, LocalSeen provides front) { Page(page, app, live) } }
                    }
                }
            }
        }
        val low = visits.top.low
        val sunk = remember { Animatable(if (low) 1f else 0f) }
        LaunchedEffect(low) { sunk.animateTo(if (low) 1f else 0f, Motion.quick()) }
        ToastHost(app)
        // Each of these guards only its own place. A guard on a box that fills the screen would take the touches of the pages below.
        // It slides out below a page that has none, and comes back the same way. What is leaving takes no press.
        if (!wide) BottomBar(app, live, Modifier.align(Alignment.BottomStart).graphicsLayer {
            if (sunk.value == 1f) aside() else translationY = maxOf(app.bars.level, sunk.value) * size.height
        }.leaves { app.bars.away || app.busy || visits.top.low })
        val shut = { app.unproven || app.opening }
        DrawerHost(app, live, shut)
        SheetHost(app, shut)
        AskHost(app, shut)
        LaunchedEffect(app.unproven) { if (app.unproven) app.settle() }
        if (app.opening) Box(Modifier.fillMaxSize().background(colors.ground.copy(alpha = .7f)).pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) { Ring() }
        if (app.unproven) Veil(app, wide)
    }
}

/**
 * Lets nothing below take a finger that comes up away from where it went down as a press. A list takes such a finger for itself
 * only once it is told of a move, and a busy phone may tell only where the finger went down and where it came up. A finger that
 * something already moves with, or one of several, is left alone.
 */
private fun Modifier.steady() = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(false, PointerEventPass.Initial)
        var taken = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val finger = event.changes.find { it.id == down.id }
            if (event.changes.size > 1) taken = true
            if (finger == null || !finger.pressed) {
                if (!taken && finger != null && (finger.position - down.position).getDistance() > viewConfiguration.touchSlop) finger.consume()
                break
            }
            // What moves with the finger says so on the way back up.
            if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) taken = true
        }
    }
}

/**
 * Keeps what was built and drawn, but out of sight and a long way off, where no finger finds it. Bringing it back only moves it.
 */
fun androidx.compose.ui.graphics.GraphicsLayerScope.aside() { alpha = 0f; translationX = -4f * size.width }

/** A page of its own to Compose, so one page coming or going leaves the others alone. */
@Composable
private fun Page(page: Screen, app: App, live: Live) { page.Draw(app, live) }

/** What a sheet, a question, the way to Reddit or an account that is not proven covers. Nothing in it can be used until then. */
@Composable
private fun Beneath(app: App, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxSize().leaves { app.busy }, content = content)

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
        else -> "Your communities in a calm native app. Sign in on Reddit’s own page; your password stays there."
    }
    val title = if (choosing) "Choose an account" else if (attempt == null) "Look around first" else if (attempt.made) "Add an account" else "Sign in again"
    // Signing in lives in a bar pinned to the foot, so it never needs a scroll to reach.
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
                        if (signs && attempt == null) Pill("Browse without an account", wide = true, quiet = true, enabled = !app.opening) { live.account.browse() }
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
                        if (signs) Pill("Sign in on reddit.com", wide = true, height = 50.dp, enabled = !app.opening) { app.signIn() }
                    }
                }
            }
        }
    }
}

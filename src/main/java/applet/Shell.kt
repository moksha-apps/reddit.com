package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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

/** Everything on screen: the open pages, the bars and what floats over them. */
@Composable
fun Shell(app: App, reconnect: () -> Unit) {
    app.bars.travel = with(LocalDensity.current) { (BarHeight + TabsHeight).toPx() }
    val live = app.live
    Box(Modifier.fillMaxSize()) {
        when {
            app.ended -> Column(Modifier.align(Alignment.Center)) {
                Blank("Reddit was disconnected", "Reconnect or choose another browser profile.", action = "Reconnect", run = reconnect)
                Pill("Accounts", Modifier.padding(start = 32.dp), quiet = true) { app.show { Accounts(app) } }
            }
            live == null || live.account.phase == Phase.STARTING -> Opening(app)
            live.account.phase == Phase.SIGN_IN -> { SignIn(app, live) }
            live.account.phase == Phase.STUCK -> Column(Modifier.align(Alignment.Center)) {
                Blank("Couldn’t reach Reddit", "Check the connection, then try again.", action = "Try again") { live.account.retry() }
                Pill("Open Reddit", Modifier.padding(start = 32.dp), quiet = true, height = 44.dp) { app.signIn() }
                if (live.account.self == null) {
                    Pill("Browse without an account", Modifier.padding(start = 32.dp), quiet = true) { live.account.browse() }
                    Pill("Theme", Modifier.padding(start = 32.dp), quiet = true) { app.show { LookSheet(app) } }
                }
            }
            else -> Pages(app, live)
        }
        if (app.ended || live == null || live.account.phase !in listOf(Phase.GUEST, Phase.READY) || live.account.covered) {
            Tap(Icons.Settings, "Moksha Settings", Modifier.align(Alignment.TopEnd).statusBarsPadding()
                .padding(4.dp).background(colors.card, androidx.compose.foundation.shape.CircleShape)) {
                computer.nirvana.moksha.runtime.MokshaSettings.show(app.context)
            }
        }
        if (live == null || !live.account.covered && live.account.phase !in listOf(Phase.GUEST, Phase.READY)) {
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

/** The first moment, before the session answers. It already looks like Home. */
@Composable
private fun Opening(app: App) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = maxWidth >= 720.dp
    Row(Modifier.fillMaxSize()) {
        if (wide) BottomBar(app, null, Modifier, rail = true)
        Column(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            Spacer(Modifier.fillMaxWidth().background(colors.card).statusBarsPadding())
            Box(Modifier.fillMaxWidth().background(colors.card).height(BarHeight).padding(horizontal = 16.dp), Alignment.CenterStart) { Label(app.visits.tab.label, size = 20, color = colors.strong, weight = FontWeight.Bold) }
            var slow by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { kotlinx.coroutines.delay(6_000); slow = true }
            if (slow) Blank("Still connecting to Reddit", "You can wait or choose a browser in Moksha Settings.",
                action = "Try again") { app.live?.account?.retry() ?: app.context.recreate() }
            else Bones(now = true)
        }
    }
    if (!wide) BottomBar(app, null, Modifier.align(Alignment.BottomCenter))
}

@Composable
private fun SignIn(app: App, live: Live) = Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp), Arrangement.Center) {
    Spacer(Modifier.height(56.dp))
    Label("MOKSHA  ·  REDDIT.COM", size = 13, color = colors.quiet, weight = FontWeight.Medium)
    Label("Reddit", Modifier.padding(top = 12.dp).semantics { heading() }, 32, colors.strong, FontWeight.Bold)
    Label("Look around first", size = 26, color = colors.strong, weight = FontWeight.Bold)
    Label("Your communities, their posts and the conversations under them.", Modifier.padding(top = 8.dp, bottom = 40.dp), 18, colors.text, height = 26f)
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(if (colors === MokshaLight) RoundedCornerShape(3.dp) else RoundedCornerShape(50)).background(colors.strong).clickable(role = Role.Button) { app.signIn() }, Alignment.Center) {
        Label("Sign in on reddit.com", size = 17, color = colors.onStrong, weight = FontWeight.Bold)
    }
    Pill("Browse without an account", Modifier.padding(top = 4.dp).fillMaxWidth(), quiet = true, height = 52.dp, wide = true) { live.account.browse() }
    Pill("Explore interests", Modifier.fillMaxWidth(), quiet = true, wide = true) { live.account.browse(); app.choose(Tab.DISCOVER); app.show { Interests(app, live) } }
    Pill("Switch or add account", Modifier.fillMaxWidth(), quiet = true, wide = true) { app.show { Accounts(app) } }
    Pill("Theme", Modifier.fillMaxWidth(), quiet = true, wide = true) { app.show { LookSheet(app) } }
    Label("Your password stays on Reddit’s website.", Modifier.padding(top = 16.dp), 14, colors.quiet)
}

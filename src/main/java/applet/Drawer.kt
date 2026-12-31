package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The panel at the side of Home. It follows the finger, and its content leaves with it. It is built out of sight once the
 * communities are there and nothing moves, so opening it only moves it.
 */
@Composable
fun DrawerHost(app: App, live: Live, shut: () -> Boolean) {
    val open = remember { Animatable(0f) }
    var built by remember(live) { mutableStateOf(false) }
    LaunchedEffect(live) {
        snapshotFlow { live.fed && (live.mine.loaded || live.mine.failed) }.first { it }
        delay(1_000)
        live.rest()
        built = true
    }
    LaunchedEffect(app.drawer) {
        if (!app.drawer) return@LaunchedEffect open.animateTo(0f, Motion.fall()).let { }
        built = true
        // The frame that shows the panel for the first time is a long one, and would take the first part of the movement with it.
        withFrameNanos { }
        open.animateTo(1f, Motion.rise())
    }
    val there = remember { derivedStateOf { open.value > 0f || app.drawer } }
    if (there.value) Layer(app)
    if (built || there.value) CompositionLocalProvider(LocalSeen provides there) { Panel(app, live, open, { there.value }, shut) }
}

@Composable
private fun Panel(app: App, live: Live, open: Animatable<Float, *>, there: () -> Boolean, shut: () -> Boolean) {
    val here by come(app.drawer) { open.value }
    val scope = rememberCoroutineScope()
    val edge = colors.edge
    // Closed, all of it is a long way off and only the list is kept. What takes touches is there from opening until it has left.
    val on = there()
    // Read here and not only in the guard, which would miss that the panel has come and keep it hidden from a screen reader.
    val gone = !here || shut()
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { if (!there()) aside() }.leaves(on) { gone }) {
        val room = minOf(326.dp, maxWidth - 48.dp)
        val width = with(androidx.compose.ui.platform.LocalDensity.current) { room.toPx() }
        val drag = if (!on) Modifier else Modifier.draggable(rememberDraggableState { by -> scope.launch { if (app.drawer) open.snapTo((open.value + by / width).coerceIn(0f, 1f)) } }, Orientation.Horizontal,
            onDragStopped = { speed -> if (!app.drawer) Unit else if (speed < -900f || speed < 200f && open.value < .6f) app.drawer = false else open.animateTo(1f, Motion.settle(), speed / width) })
        // Both parts have a layer of their own, so a frame of the movement changes two numbers and draws nothing again.
        if (on) Spacer(Modifier.fillMaxSize().graphicsLayer { alpha = .5f * open.value; compositingStrategy = CompositingStrategy.ModulateAlpha }.background(Color.Black).then(drag).pointerInput(Unit) { detectTapGestures { app.drawer = false } }
            .semantics { contentDescription = "Close"; onClick { app.drawer = false; true } })
        Column(Modifier.width(room).fillMaxHeight().graphicsLayer { translationX = (open.value * (1f - app.lean.value * .15f) - 1f) * size.width }.background(colors.page)
            .drawBehind { drawRect(edge, Offset(size.width - 1.dp.toPx(), 0f), size.copy(width = 1.dp.toPx())) }.then(drag).then(if (on) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier).semantics { paneTitle = "Communities" }.statusBarsPadding()) {
            Side(app, live)
        }
    }
}

@Composable
private fun Side(app: App, live: Live) {
    val member = live.account.self != null
    val mine = live.mine
    fun go(run: () -> Unit) { app.drawer = false; run() }
    Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("Communities", Modifier.weight(1f).semantics { heading() }, 20, colors.text, FontWeight.Bold)
        Tap(Icons.Settings, "Settings") { go { app.open(SettingsScreen()) } }
    }
    // Out of sight it is built a few rows in each frame, because the reader may be scrolling meanwhile.
    var some by remember { mutableIntStateOf(if (app.drawer) Int.MAX_VALUE else 0) }
    LaunchedEffect(Unit) { while (some < 20) { withFrameNanos { }; some += 2 }; some = Int.MAX_VALUE }
    val starred = mine.communities.filter { live.marks.community(it.name, it.id).favorite == true }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
        if (!member) {
            item("guest") {
                Column(Modifier.padding(16.dp)) {
                    Label("Sign in to see the communities you joined and your custom feeds.", size = 15, color = colors.quiet, height = 23f)
                    Pill("Sign in", Modifier.padding(top = 10.dp), height = 46.dp) { go { app.signIn() } }
                }
            }
        } else {
            item("make") { SheetRow("Create a community", Icons.Plus, detail = "Opens on Reddit") { go { app.reveal(Site.CREATE_COMMUNITY, "Create a community") } } }
            if (starred.isNotEmpty()) item("head:star") { Eyebrow("Favourites") }
            items(starred.take(some), { "star:${it.id}" }) { Place(app, live, it, glides(Motion.fade())) }
            item("head:custom") { Eyebrow("Custom feeds", link = if (mine.custom.isEmpty()) "New" else "Manage") { go { if (mine.custom.isEmpty()) live.marks.newFeed() else app.open(FeedsScreen()) } } }
            items(mine.custom.take(some), { "feed:${it.path}" }) { one ->
                Nook({ go { app.open(CustomScreen(one.path, one.name)) } }, one.name, { if (one.icon.isEmpty()) Box(Modifier.size(30.dp), Alignment.Center) { Icon(Icons.Folder, colors.quiet, size = 21.dp) } else Avatar(one.icon, 30.dp, name = one.name, square = true) })
            }
            item("head:joined") { Eyebrow("Joined") }
            items(mine.communities.take(some), { "joined:${it.id}" }) { Place(app, live, it, glides()) }
            if (!mine.loaded) item("wait") {
                if (mine.failed) Column(Modifier.padding(16.dp)) {
                    Label("Your communities didn’t load.", size = 15, color = colors.quiet)
                    Pill("Try again", Modifier.padding(top = 6.dp), quiet = true, glyph = Icons.Reload) { mine.stale() }
                } else Bones(posts = false, count = 2)
            } else if (mine.communities.isEmpty()) item("none") { Label("Communities you join show up here.", Modifier.padding(16.dp), 15, colors.quiet) }
        }
        item("all") { SheetRow("All communities", Icons.Lines) { go { if (member) app.open(MineScreen()) else app.choose(Tab.DISCOVER) } } }
    }
}

@Composable
private fun Place(app: App, live: Live, one: Community, modifier: Modifier) =
    Nook({ app.open(CommunityScreen(one.name)) }, "r/${one.name}", { Avatar(one.icon, 30.dp, name = one.name, square = true) }, modifier) {
        val tie = live.marks.community(one.name, one.id)
        Tap(if (tie.favorite == true) Icons.StarFill else Icons.Star, if (tie.favorite == true) "Remove r/${one.name} from favourites on Reddit" else "Add r/${one.name} to favourites on Reddit", Modifier.pops(tie.favorite == true),
            if (tie.favorite == true) colors.accent else colors.quiet, 22.dp) { live.marks.place(one.name, "choose favorites", "Favorites") }
    }

/** A place under a heading, set in from the rows that stand on their own. */
@Composable
private fun Nook(open: () -> Unit, name: String, lead: @Composable () -> Unit, modifier: Modifier = Modifier, trail: @Composable () -> Unit = {}) =
    Row(modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).ruled().heightIn(min = 48.dp).padding(start = 32.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(end = 12.dp)) { lead() }
        Label(name, Modifier.weight(1f).padding(vertical = 4.dp), 15, weight = FontWeight.Medium, lines = 2)
        trail()
    }

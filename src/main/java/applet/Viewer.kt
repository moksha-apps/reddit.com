package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.*

private val Night = Color(0xff231a1d)
private val Shade = Color(0xff22100c)
private val Paper = Color(0xfff7f1e6)
private val Peach = Color(0xffecc6a0)

/** A tap that knows where on the screen its picture is, so that the picture can grow from there. */
fun Modifier.lifts(app: App, mark: String, label: String, role: Role = Role.Image, open: (Rect) -> Unit) = composed {
    val spot = rememberSpot()
    spot(spot).drawWithContent { if (!app.visits.lifted(mark)) drawContent() }.clickable(role = role, onClickLabel = label) { open(spot.rect) }
}

/** While the viewer shows a picture, its place in the page stays empty. */
private fun Visits.lifted(mark: String) = ((leaving ?: top) as? ViewerScreen)?.lifted == mark

/**
 * Pictures or a video on the whole screen. It grows out of [from], its place in the page, and goes back there.
 * [films] are the other videos of the list it was opened from, which come after it.
 */
class ViewerScreen(private val items: List<Still> = emptyList(), private val first: Int = 0, private val post: Post? = null, private val video: Video? = null,
                   private val from: Rect = Rect.Zero, private val films: List<Post> = emptyList()) : Screen {
    private val mark = post?.id ?: items.firstOrNull()?.url ?: video?.source.orEmpty()
    override val key = "viewer:$mark"
    override val address = post?.path.orEmpty()
    override val bare = true
    override val clear = true
    override val tall = true
    private var chrome by mutableStateOf(true)
    /** Which picture or video shows, counted from the one that was opened. */
    private var moved by mutableIntStateOf(0)
    val plays get() = video != null
    val lifted get() = if (moved == 0 && !from.isEmpty) "$mark/$first" else ""

    /** How much of the viewer is here, from 0 in the page to 1 on the whole screen. */
    private fun here(visits: Visits) = visits.come(this)

    private fun Modifier.flies(visits: Visits, ratio: Float, drag: () -> Float) = graphicsLayer {
        val here = here(visits)
        val down = drag()
        val shrink = 1f - abs(down) / size.height * .3f
        if (here >= 1f || lifted.isEmpty() || ratio <= 0f) {
            alpha = here
            translationY = down
            scaleX = shrink * (.94f + .06f * here)
            scaleY = scaleX
            return@graphicsLayer
        }
        // The page cuts its picture to a frame. The frame opens while the picture grows to its whole shape.
        val wide = minOf(size.width, size.height * ratio)
        val tall = wide / ratio
        val whole = Rect(size.width / 2 - wide * shrink / 2, size.height / 2 + down - tall * shrink / 2, size.width / 2 + wide * shrink / 2, size.height / 2 + down + tall * shrink / 2)
        val now = lerp(from, whole, here)
        val scale = maxOf(now.width / wide, now.height / tall)
        scaleX = scale
        scaleY = scale
        translationX = now.center.x - size.width / 2
        translationY = now.center.y - size.height / 2
        clip = true
        shape = Frame(Size(now.width / scale, now.height / scale))
    }

    private class Frame(private val seen: Size) : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: androidx.compose.ui.unit.Density) =
            Outline.Rectangle(Rect(Offset((size.width - seen.width) / 2, (size.height - seen.height) / 2), seen))
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        if (video == null && items.isEmpty()) {
            Blank("Picture unavailable", action = "Close") { app.leave() }
            return
        }
        val drag = remember { Animatable(0f) }
        val far = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.toPx() }
        fun shown() = (here(app.visits) * (1f - abs(drag.value) / (far * 5))).coerceIn(0f, 1f)
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Night, alpha = shown()) }) {
            if (video != null) Films(app, live, video, drag, far, ::shown) else Pictures(app, live, drag, far, ::shown)
        }
    }

    /** Dragging a picture away closes the viewer from where the finger left it. */
    private suspend fun drop(app: App, drag: Animatable<Float, *>, far: Float, speed: Float) {
        if (app.unproven) drag.snapTo(0f)
        else if (abs(drag.value) > far || abs(speed) > 2400f && speed * drag.value > 0f) app.leave() else drag.animateTo(0f, Motion.settle(), speed)
    }

    @Composable
    private fun Chrome(modifier: Modifier, shown: () -> Float, content: @Composable () -> Unit) =
        AnimatedVisibility(chrome, modifier.graphicsLayer { alpha = shown() }.leaves { !chrome || shown() < HALF }, fadeIn(Motion.quick()), fadeOut(Motion.fade())) { content() }

    @Composable
    private fun Pictures(app: App, live: Live, drag: Animatable<Float, *>, far: Float, shown: () -> Float) {
        val scope = rememberCoroutineScope()
        val pager = rememberPagerState(first.coerceIn(0, items.lastIndex)) { items.size }
        LaunchedEffect(pager.currentPage) { moved = pager.currentPage - first }
        fun stands() = app.visits.top === this && !app.visits.moving && drag.value == 0f && !pager.isScrollInProgress && pager.settledPage == pager.currentPage && abs(pager.currentPageOffsetFraction) < .01f
        Box(Modifier.fillMaxSize().draggable(rememberDraggableState { by -> scope.launch(start = CoroutineStart.UNDISPATCHED) { drag.snapTo(drag.value + by) } }, Orientation.Vertical,
            enabled = !app.unproven, onDragStopped = { drop(app, drag, far, it) })) {
            HorizontalPager(pager, Modifier.fillMaxSize().flies(app.visits, items[pager.currentPage].ratio) { drag.value }, pageSpacing = 16.dp, key = { it }) { Zoomed(app, items[it], it) }
            Chrome(Modifier.align(Alignment.TopCenter), shown) {
                Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Night.copy(alpha = .75f), Night.copy(alpha = 0f)))).statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tap(Icons.Close, "Close", tint = Paper, size = 22.dp) { app.leave() }
                    Label(if (items.size > 1) "${pager.currentPage + 1} of ${items.size}" else "", Modifier.weight(1f), 15, Paper, FontWeight.Bold, 1, TextAlign.Center)
                    Tap(Icons.Dots, "Options", tint = Paper, size = 22.dp) {
                        // The options are for the picture that stood still at the tap, not for one that comes in meanwhile.
                        val at = pager.settledPage
                        if (app.shows(this@ViewerScreen) && stands()) app.show { Options(app, items[at]) { stands() && pager.settledPage == at } }
                    }
                }
            }
            val still = items[pager.currentPage]
            Chrome(Modifier.align(Alignment.BottomCenter), shown) {
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Night.copy(alpha = 0f), Night.copy(alpha = .8f)))).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 22.dp)) {
                    val words = still.text.ifEmpty { if (items.size == 1) post?.title.orEmpty() else "" }
                    if (words.isNotEmpty()) Label(words, size = if (items.size > 1) 15 else 16, color = Paper, weight = if (items.size > 1) FontWeight.Normal else FontWeight.Bold, lines = 6)
                    if (still.link.isNotEmpty()) Label(still.link.removePrefix("https://"), Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { app.follow(still.link) }.padding(vertical = 14.dp), 14, Peach, FontWeight.Bold, 1)
                    if (items.size > 1) Strip(pager.currentPage) { scope.launch { pager.animateScrollToPage(it, animationSpec = Motion.page()) } }
                    else if (post != null) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp)) { Doings(app, live, post, true) }
                    if (post != null) CheckVote(live, post.id, ink = Paper, mark = Peach, side = 0)
                }
            }
        }
    }

    /** Every picture of the gallery, small. */
    @Composable
    private fun Strip(at: Int, choose: (Int) -> Unit) {
        @Composable
        fun One(index: Int, modifier: Modifier) {
            val on by animateFloatAsState(if (index == at) 1f else 0f, Motion.quick(), label = "chosen")
            val still = items[index]
            Box(modifier.height(56.dp).selectable(index == at, role = Role.Tab) { choose(index) }.drawWithContent {
                drawContent()
                val line = 2.dp.toPx()
                if (on > 0f) drawRoundRect(Peach, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()), androidx.compose.ui.graphics.drawscope.Stroke(line), on)
            }.padding(2.dp)) { Picture(still.small.ifEmpty { still.url }, 320, Modifier.fillMaxSize(), RoundedCornerShape(2.dp), "Picture ${index + 1}", Shade, also = listOf(still.url) + still.also) }
        }
        if (items.size <= 5) Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(6.dp)) { items.indices.forEach { One(it, Modifier.weight(1f)) } }
        else {
            val state = rememberLazyListState((at - 1).coerceAtLeast(0))
            LaunchedEffect(at) { state.animateScrollToItem((at - 1).coerceAtLeast(0)) }
            LazyRow(Modifier.fillMaxWidth().padding(top = 12.dp), state, horizontalArrangement = Arrangement.spacedBy(6.dp)) { itemsIndexed(items, { index, _ -> index }) { index, _ -> One(index, Modifier.width(76.dp)) } }
        }
    }

    /** Vote and read the comments without leaving the picture first. */
    @Composable
    private fun RowScope.Doings(app: App, live: Live, post: Post, words: Boolean) {
        Votes(live.marks.of(post.id), post.hidden, { app.vote(live, post.id, it, post.archived) }, shut = post.archived)
        val source = remember { MutableInteractionSource() }
        Box(Modifier.heightIn(min = 48.dp).clickable(source, null, role = Role.Button, onClickLabel = "Open comments") {
            app.leave()
            if ((app.visits.top as? ThreadScreen)?.id != post.id) app.open(ThreadScreen(post.id, post.sub, start = post))
        }.semantics(true) { contentDescription = remarks(post.comments) }, Alignment.Center) {
            Row(Modifier.height(tall(42.dp)).clip(colors.button).indication(source, LocalIndication.current).background(colors.well).border(1.dp, colors.edge, colors.button).padding(horizontal = 14.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                Icon(Icons.Comment, colors.text, size = 19.dp)
                Label(if (words && !largeText || post.comments == null) remarks(post.comments) else short(post.comments), Modifier.clearAndSetSemantics { }, 14, colors.text, FontWeight.Bold, 1)
            }
        }
    }

    @Composable
    private fun Options(app: App, still: Still, there: () -> Boolean) {
        val address = still.full.ifEmpty { still.url }
        SheetRow("Save to phone", Icons.Download) {
            app.hide()
            if (!there()) app.tell("Another picture is in front now, so nothing was saved.")
            else app.live?.let { live -> app.exports.start(live, "photo") { work -> app.images.bytes(address)?.let { app.exports.picture(work, it) } } }
        }
        SheetRow("Share picture", Icons.Share) { app.hide(); app.share(address) }
        SheetRow("Copy picture link", Icons.Link) { app.hide(); app.copy(address, "Link") }
        SheetRow("Open original", Icons.Open) { app.hide(); app.away(address) }
    }

    /** Two fingers or a double tap make it larger, up to four times. */
    @Composable
    private fun Zoomed(app: App, still: Still, index: Int) {
        val scale = remember { Animatable(1f) }
        var shift by remember { mutableStateOf(Offset.Zero) }
        val scope = rememberCoroutineScope()
        // A large picture has to fit its frame again before it can go back into the page.
        val leaves = app.visits.leaving === this
        LaunchedEffect(leaves) {
            if (!leaves || scale.value == 1f) return@LaunchedEffect
            val (from, began) = shift to scale.value
            scale.animateTo(1f, Motion.quick()) { shift = from * ((value - 1f) / (began - 1f)) }
        }
        /** How far the picture may move at [zoom] in a box of [box], so its own edge never comes past the edge of the screen. */
        fun held(wanted: Offset, zoom: Float, box: IntSize): Offset {
            val ratio = still.ratio.takeIf { it > 0f } ?: (box.width.toFloat() / box.height)
            val wide = minOf(box.width.toFloat(), box.height * ratio)
            val across = ((wide * zoom - box.width) / 2).coerceAtLeast(0f)
            val down = ((wide / ratio * zoom - box.height) / 2).coerceAtLeast(0f)
            return Offset(wanted.x.coerceIn(-across, across), wanted.y.coerceIn(-down, down))
        }
        BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { at ->
                val to = if (scale.value > 1.05f) 1f else 2f
                val target = if (to == 1f) Offset.Zero else held((Offset(size.width / 2f, size.height / 2f) - at) * (to - 1f), to, size)
                val from = shift
                val began = scale.value
                scope.launch { scale.animateTo(to, Motion.grow()) { shift = from + (target - from) * if (to == began) 1f else (value - began) / (to - began) } }
            }, onTap = { chrome = !chrome })
        }.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                // A still finger is a tap, which belongs to the taps above.
                var moved = Offset.Zero
                var moving = false
                do {
                    val event = awaitPointerEvent()
                    val fingers = event.changes.count { it.pressed }
                    val pan = event.calculatePan()
                    moved += pan
                    if (fingers >= 2 || moved.getDistance() > viewConfiguration.touchSlop) moving = true
                    if (moving && (fingers >= 2 || scale.value > 1.01f)) {
                        val now = (scale.value * event.calculateZoom()).coerceIn(1f, 4f)
                        val wanted = shift * (now / scale.value) + pan
                        val kept = held(wanted, now, size)
                        // At its edge the next picture may come.
                        val pushed = fingers == 1 && kept.x != wanted.x && abs(pan.x) > abs(pan.y) * 1.5f
                        shift = kept
                        scope.launch { scale.snapTo(now) }
                        if (!pushed) event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }) {
            val wide = (constraints.maxWidth * 2).coerceAtMost(2400)
            Picture(still.full.ifEmpty { still.url }, wide, Modifier.fillMaxSize().graphicsLayer { scaleX = scale.value; scaleY = scale.value; translationX = shift.x; translationY = shift.y },
                label = still.text.ifEmpty { "Picture ${index + 1} of ${items.size}" }, back = Color.Transparent, before = still.url, fit = true, also = listOf(still.url) + still.also)
        }
    }

    /** The video, and under it the next ones of the same list. */
    @Composable
    private fun Films(app: App, live: Live, video: Video, drag: Animatable<Float, *>, far: Float, shown: () -> Float) {
        val playback = app.playback
        val queue = remember { listOf(post to video) + films.dropWhile { it.id != post?.id }.drop(1).map { it to it.media as Video } }
        val pager = rememberPagerState { queue.size }
        val scope = rememberCoroutineScope()
        fun name(at: Int) = queue[at].first?.id ?: queue[at].second.poster
        fun stands() = app.visits.top === this && !app.visits.moving && drag.value == 0f && !pager.isScrollInProgress && pager.settledPage == pager.currentPage && abs(pager.currentPageOffsetFraction) < .01f
        /** One film stands still in front of the reader, so a press is meant for that one. */
        fun rests() = app.shows(this) && stands()
        // It decides what plays only as the page in front. Leaving the applet or looking at Reddit itself lets go of the video.
        val front = LocalFront.current.value && app.front && !app.away && live.account.covered != true
        LaunchedEffect(front, pager.settledPage) {
            moved = pager.settledPage
            if (front && playback.failed != name(pager.settledPage)) playback.want(name(pager.settledPage), rests = true)
        }
        LaunchedEffect(chrome, playback.paused, pager.settledPage, app.sheet != null) { if (chrome && !playback.paused && app.sheet == null) { delay(3_500); chrome = false } }
        // A finger going up brings the next video. One going down closes the first, and brings back the one before from the others.
        val pull = rememberDraggableState { by ->
            // The sound belongs to the video that stood still. Once it moves it takes another press, also when the finger goes back.
            if (pager.currentPage == 0 && pager.currentPageOffsetFraction <= 0f && (drag.value > 0f || by > 0f || queue.size == 1)) {
                val to = if (queue.size == 1) drag.value + by else (drag.value + by).coerceAtLeast(0f)
                if (to != drag.value) playback.silence()
                scope.launch(start = CoroutineStart.UNDISPATCHED) { drag.snapTo(to) }
            }
            else if (pager.dispatchRawDelta(-by) != 0f) playback.silence()
        }
        Box(Modifier.fillMaxSize().draggable(pull, Orientation.Vertical, enabled = !app.unproven, onDragStopped = { speed ->
            if (drag.value != 0f) drop(app, drag, far, speed)
            else {
                val offset = pager.currentPage + pager.currentPageOffsetFraction
                val to = when { speed < -900f -> kotlin.math.floor(offset).toInt() + 1; speed > 900f -> kotlin.math.ceil(offset).toInt() - 1; else -> offset.roundToInt() }
                pager.animateScrollToPage(to.coerceIn(0, queue.lastIndex), animationSpec = Motion.settle())
            }
        })) {
            VerticalPager(pager, Modifier.fillMaxSize().flies(app.visits, queue[pager.currentPage].second.ratio) { drag.value }, userScrollEnabled = false, key = { name(it) }) { at ->
                Film(app, name(at), queue[at].second)
            }
            val (one, film) = queue[pager.currentPage]
            Chrome(Modifier.align(Alignment.TopCenter), shown) {
                Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Shade.copy(alpha = .8f), Shade.copy(alpha = 0f)))).statusBarsPadding().padding(start = 4.dp, end = 4.dp, bottom = 40.dp)) {
                    Tap(Icons.Close, "Close", tint = Paper, size = 22.dp) { app.leave() }
                    Spacer(Modifier.weight(1f))
                    if (!playback.muted || !film.silent && !playback.silent) Tap(if (playback.muted) Icons.SoundOff else Icons.SoundOn, if (playback.muted) "Turn sound on" else "Turn sound off", tint = Paper, size = 22.dp) { playback.sound(name(pager.currentPage), rests()) }
                    Tap(Icons.Settings, "Video settings", tint = Paper, size = 22.dp) {
                        val at = pager.settledPage
                        if (rests()) app.show { Choices(app, queue[at].second) { stands() && pager.settledPage == at } }
                    }
                }
            }
            Chrome(Modifier.align(Alignment.BottomCenter), shown) {
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Shade.copy(alpha = 0f), Shade.copy(alpha = .88f)))).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 60.dp, bottom = 14.dp)) {
                    if (one != null) {
                        Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                            Avatar(one.icon, 30.dp, name = if (one.personal) one.author else one.sub, square = !one.personal)
                            Label(listOfNotNull(one.subName.takeIf { !one.personal }, if (one.gone) null else "u/${one.author}").joinToString(" · "), size = 14, color = Paper, weight = FontWeight.Bold, lines = 1)
                        }
                        Label(one.title, size = 17, color = Paper, weight = FontWeight.Bold, lines = 3)
                        Row(Modifier.padding(top = 10.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            Doings(app, live, one, false)
                            Tap(Icons.Share, "Share", tint = Paper, size = 22.dp) { val post = queue[pager.settledPage].first; if (post != null && rests()) app.show { ShareSheet(app, live, post) } }
                        }
                        CheckVote(live, one.id, ink = Paper, mark = Peach, side = 0)
                    }
                    if (playback.failed != name(pager.currentPage)) Scrub(playback, film.seconds * 1000)
                }
            }
        }
    }

    @Composable
    private fun Film(app: App, id: String, video: Video) {
        val playback = app.playback
        val mine = playback.current == id
        var words by remember { mutableStateOf<List<Caption>>(emptyList()) }
        LaunchedEffect(video, mine) { if (mine && words.isEmpty()) words = captions(app.images.bytes(video.captions)) }
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { if (chrome) playback.toggle() else chrome = true }) }
            .semantics { contentDescription = if (playback.paused) "Video, paused" else "Video"; onClick(if (playback.paused) "Play" else "Pause") { playback.toggle(); chrome = true; true } }, Alignment.Center) {
            if (mine) Reel(playback, id, video, Modifier.fillMaxSize(), fit = true)
            if (!mine || !playback.drawn) { Picture(video.poster, 1080, Modifier.fillMaxSize(), back = Color.Transparent, fit = true); if (mine && !playback.paused) Ring() }
            if (playback.failed == id) Column(horizontalAlignment = Alignment.CenterHorizontally) { Label("This video can’t be played", size = 16, color = Paper); Spacer(Modifier.height(12.dp)); Pill("Try again") { playback.want(id) } }
            AnimatedVisibility(mine && playback.paused, enter = fadeIn(Motion.quick()), exit = fadeOut(Motion.press())) { PlayMark() }
            if (mine && playback.captions && words.isNotEmpty()) {
                val now by produceState(0) { while (true) { value = playback.at().first; delay(200) } }
                val lift by animateFloatAsState(if (chrome) 230f else 48f, Motion.grow(), label = "captions")
                words.find { now in it.from..it.to }?.let {
                    Label(it.text, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 24.dp).offset { IntOffset(0, -lift.dp.roundToPx()) }.background(Shade.copy(alpha = .8f), Corner).padding(horizontal = 8.dp, vertical = 5.dp), 16, Paper, align = TextAlign.Center)
                }
            }
        }
    }

    /** How the video plays. */
    @Composable
    private fun ColumnScope.Choices(app: App, video: Video, there: () -> Boolean) {
        val playback = app.playback
        SheetTitle("Video")
        if (playback.qualities.size > 1) SheetRow("Quality", value = if (playback.quality == 0) "Auto" else "${playback.quality}p") {
            app.show {
                SheetTitle("Quality")
                (listOf(0) + playback.qualities).forEach { SheetChoice(if (it == 0) "Auto" else "${it}p", playback.quality == it) { app.hide(); playback.choose(it) } }
            }
        }
        SheetRow("Speed", value = pace(playback.speed)) {
            app.show {
                SheetTitle("Speed")
                listOf(.5f, 1f, 1.25f, 1.5f, 2f).forEach { SheetChoice(pace(it), playback.speed == it) { app.hide(); playback.hurry(it) } }
            }
        }
        if (video.captions.isNotEmpty()) { Toggle("Captions", on = playback.captions) { playback.captions = it }; Divider() }
        Toggle("Loop", on = playback.loops) { playback.loop(it) }
        Divider()
        // A stream without whole files has its sound apart, so there is no one file to keep.
        val file = video.cuts.maxByOrNull { it.short }?.url
        if (file != null) SheetRow("Save to phone", Icons.Download) {
            app.hide()
            if (!there()) app.tell("Another video is in front now, so nothing was saved.")
            else app.live?.let { live ->
                app.tell("Saving the video…")
                app.exports.start(live, "video") { app.exports.video(it, file) }
            }
        }
    }

    private fun pace(speed: Float) = if (speed == 1f) "Normal" else "${speed.toString().removeSuffix(".0")}×"

    /** Where the video is, and a way to another place in it. */
    @Composable
    private fun Scrub(playback: Playback, known: Int) {
        var at by remember { mutableStateOf(0 to 0) }
        var held by remember { mutableStateOf<Float?>(null) }
        LaunchedEffect(Unit) { while (true) { at = playback.at(); delay(200) } }
        fun length() = at.second.takeIf { it > 0 } ?: known
        fun share() = (held ?: if (length() > 0) at.first.toFloat() / length() else 0f).coerceIn(0f, 1f)
        fun seek(share: Float) { val to = (share.coerceIn(0f, 1f) * length()).toInt(); playback.seek(to); at = to to at.second }
        val grip by animateFloatAsState(if (held != null) 1f else 0f, Motion.press(), label = "grip")
        Spacer(Modifier.fillMaxWidth().height(32.dp).semantics {
            contentDescription = "Position"
            progressBarRangeInfo = ProgressBarRangeInfo(share(), 0f..1f)
            setProgress { seek(it); true }
        }.pointerInput(Unit) { detectTapGestures { seek(it.x / size.width) } }.pointerInput(Unit) {
            detectHorizontalDragGestures(onDragStart = { held = it.x / size.width }, onDragEnd = { held?.let { seek(it) }; held = null }, onDragCancel = { held = null }) { change, _ -> held = (change.position.x / size.width).coerceIn(0f, 1f); change.consume() }
        }.drawBehind {
            val y = size.height / 2
            val tall = 3.dp.toPx() + grip * 2.dp.toPx()
            val knob = 12.dp.toPx() + grip * 4.dp.toPx()
            val x = size.width * share()
            drawRect(Paper, Offset(0f, y - tall / 2), Size(size.width, tall), alpha = .3f)
            drawRect(Peach, Offset(0f, y - tall / 2), Size(x, tall))
            drawRoundRect(Paper, Offset((x - knob / 2).coerceIn(0f, size.width - knob), y - knob / 2), Size(knob, knob), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
        })
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Label(clock((share() * length()).toInt() / 1000), size = 13, color = Paper)
            Label(clock(length() / 1000), size = 13, color = Paper)
        }
    }
}

class Caption(val from: Int, val to: Int, val text: String)

/** Reads the lines of a WebVTT file. */
fun captions(file: ByteArray?): List<Caption> {
    if (file == null) return emptyList()
    fun time(text: String) = text.trim().substringBefore(' ').split(':').fold(0.0) { sum, part -> sum * 60 + (part.toDoubleOrNull() ?: .0) }.times(1000).toInt()
    return String(file).replace("\r", "").split("\n\n").mapNotNull { part ->
        val lines = part.lines()
        val at = lines.indexOfFirst { "-->" in it }.takeIf { it >= 0 } ?: return@mapNotNull null
        val (from, to) = lines[at].split("-->")
        Caption(time(from), time(to), lines.drop(at + 1).joinToString("\n").replace(Regex("<[^>]+>"), "").trim()).takeIf { it.text.isNotEmpty() }
    }
}

package applet

import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

/** Pictures or a video on the whole screen. Dragging up or down lets go of it. */
class ViewerScreen(private val items: List<Still> = emptyList(), private val first: Int = 0, private val post: Post? = null, private val video: Video? = null) : Screen {
    override val key = "viewer:${post?.id ?: items.firstOrNull()?.url}"
    override val address = post?.path.orEmpty()
    override val bare = true
    override val clear = true
    override val tall = true
    private var chrome by mutableStateOf(true)
    private var discussing by mutableStateOf(false)
    private var answer by mutableStateOf<Answer?>(null)
    private var attempt by mutableIntStateOf(0)
    private val comments = LazyListState()
    override val steady get() = discussing

    override fun back(app: App): Boolean {
        if (!discussing) return false
        discussing = false
        chrome = true
        return true
    }

    @Composable
    private fun Discussion(app: App, live: Live, post: Post) {
        LaunchedEffect(post.id, attempt) {
            if (answer == null) answer = live.reader.read("thread", "at" to Site.thread(post.sub, post.id, ""))
        }
        Column(Modifier.fillMaxSize().background(colors.card).navigationBarsPadding()) {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Comments", Modifier.weight(1f), 17, weight = FontWeight.SemiBold)
                Pill("Full discussion", quiet = true) {
                    app.leave()
                    if ((app.visits.top as? ThreadScreen)?.id != post.id)
                        app.open(ThreadScreen(post.id, post.sub, start = post))
                }
                Tap(Icons.Down, "Hide comments") { discussing = false; chrome = true }
            }
            Divider()
            val result = answer
            val remarks = remember(result) { result?.rows?.filterIsInstance<Remark>()?.distinctBy { it.id }.orEmpty() }
            when {
                result == null -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Ring() }
                !result.good -> Blank("Couldn’t load comments", action = "Try again") { answer = null; attempt++ }
                remarks.isEmpty() -> Blank("No comments here", "Open the full discussion for more options.")
                else -> LazyColumn(Modifier.weight(1f), comments) {
                    items(remarks, key = { it.id }) { remark ->
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).padding(start = (remark.depth.coerceIn(0, 4) * 10).dp)) {
                            Label(if (remark.gone) "Deleted" else remark.author + if (remark.op) " · OP" else "", size = 14, color = colors.quiet)
                            if (!remark.gone) Prose(remark.body, size = 15, open = app::follow, show = { app.show(it) })
                        }
                        Divider()
                    }
                }
            }
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        val drag = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val far = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.toPx() }
        if (video == null && items.isEmpty()) {
            Blank("Picture unavailable", action = "Close") { app.leave() }
            return
        }
        val pager = rememberPagerState(first.coerceIn(0, items.lastIndex.coerceAtLeast(0))) { items.size.coerceAtLeast(1) }
        Column(Modifier.fillMaxSize().background(if (discussing) Color.Black else Color.Transparent)) {
            Box(Modifier.weight(if (discussing) .45f else 1f).fillMaxWidth().drawBehind { drawRect(Color.Black, alpha = (1f - kotlin.math.abs(drag.value) / (far * 6)).coerceIn(.4f, 1f)) }
                .draggable(rememberDraggableState { by -> scope.launch { drag.snapTo(drag.value + by) } }, Orientation.Vertical,
                    onDragStopped = { speed -> if (kotlin.math.abs(drag.value) > far || kotlin.math.abs(speed) > 2400f) app.leave() else drag.animateTo(0f, Motion.quick()) })) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = drag.value }) {
                    if (video != null) Film(app, video) else HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 16.dp, key = { it }) { Zoomed(items[it], it) }
                }
                if (chrome) {
                    Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .45f)).statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tap(Icons.Close, "Close", tint = Color.White) { app.leave() }
                        Label(if (items.size > 1) "${pager.currentPage + 1} of ${items.size}" else "", Modifier.weight(1f).padding(start = 8.dp), 15, Color.White, FontWeight.SemiBold)
                        if (video == null) Tap(Icons.Photo, "Save picture", tint = Color.White) { scope.launch { app.tell(if (keep(app, items[pager.currentPage])) "Saved to your pictures" else "Couldn’t save the picture") } }
                        Tap(Icons.Share, "Share", tint = Color.White) { app.share(post?.path ?: items.firstOrNull()?.full.orEmpty()) }
                        if (post != null) Tap(Icons.Comment, if (discussing) "Hide comments" else "Comments", tint = Color.White) { discussing = !discussing }
                    }
                    val still = items.getOrNull(pager.currentPage)
                    if (still != null && (still.text.isNotEmpty() || still.link.isNotEmpty())) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .55f)).navigationBarsPadding().padding(16.dp)) {
                        if (still.text.isNotEmpty()) Label(still.text, size = 15, color = Color.White, lines = 6)
                        if (still.link.isNotEmpty()) Label(still.link, Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { app.follow(still.link) }.padding(vertical = 12.dp), 14, Color(0xff91b5ff), lines = 1)
                    }
                }
            }
            if (discussing && post != null) Box(Modifier.weight(.55f)) { Discussion(app, live, post) }
        }
    }

    /** Two fingers or a double tap make it larger, up to four times. */
    @Composable
    private fun Zoomed(still: Still, index: Int) {
        val scale = remember { Animatable(1f) }
        var shift by remember { mutableStateOf(Offset.Zero) }
        val scope = rememberCoroutineScope()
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
                scope.launch { scale.animateTo(to, Motion.rise()) { shift = from + (target - from) * if (to == began) 1f else (value - began) / (to - began) } }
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
                        val pushed = fingers == 1 && kept.x != wanted.x && kotlin.math.abs(pan.x) > kotlin.math.abs(pan.y) * 1.5f
                        shift = kept
                        scope.launch { scale.snapTo(now) }
                        if (!pushed) event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }) {
            val wide = (constraints.maxWidth * 2).coerceAtMost(2400)
            Picture(still.full.ifEmpty { still.url }, wide, Modifier.fillMaxSize().graphicsLayer { scaleX = scale.value; scaleY = scale.value; translationX = shift.x; translationY = shift.y },
                label = still.text.ifEmpty { "Picture ${index + 1} of ${items.size}" }, back = Color.Transparent, before = still.url, fit = true)
        }
    }

    @Composable
    private fun Film(app: App, video: Video) {
        val playback = app.playback
        val id = post?.id ?: video.poster
        var words by remember { mutableStateOf<List<Caption>>(emptyList()) }
        var reading by remember { mutableStateOf(false) }
        var at by remember { mutableStateOf(0 to 0) }
        DisposableEffect(Unit) {
            playback.held = true
            playback.want(id, rests = true)
            if (playback.muted && !video.silent) playback.sound()
            onDispose { playback.held = false; if (!playback.muted) playback.sound() }
        }
        // Leaving the applet or looking at Reddit itself lets go of the video.
        val here = app.front && !app.away && app.live?.account?.covered != true
        LaunchedEffect(here) { if (here && playback.failed != id) playback.want(id, rests = true) }
        LaunchedEffect(video) { words = captions(app.images.bytes(video.captions)) }
        LaunchedEffect(Unit) { while (true) { at = playback.at(); delay(200) } }
        LaunchedEffect(chrome, playback.paused) { if (chrome && !playback.paused) { delay(3_500); chrome = false } }
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { chrome = !chrome }) }, Alignment.Center) {
            if (playback.current == id) Reel(playback, id, video.file, Modifier.fillMaxSize(), fit = true, spare = video.source)
            if (!playback.drawn) { Picture(video.poster, 1080, Modifier.fillMaxSize(), back = Color.Transparent, fit = true); if (playback.failed != id) Ring() }
            if (playback.failed == id) Column(horizontalAlignment = Alignment.CenterHorizontally) { Label("This video can’t be played", size = 16, color = Color.White); Spacer(Modifier.height(12.dp)); Pill("Try again") { playback.want(id) } }
            if (reading) words.find { at.first in it.from..it.to }?.let { Label(it.text, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp, start = 24.dp, end = 24.dp).background(Color.Black.copy(alpha = .7f)).padding(6.dp), 16, Color.White) }
            if (chrome && playback.failed != id) {
                if (playback.drawn) Box(Modifier.size(72.dp).background(Color.Black.copy(alpha = .5f), androidx.compose.foundation.shape.CircleShape).clickable(role = Role.Button) { playback.toggle() }.semantics { contentDescription = if (playback.paused) "Play" else "Pause" }, Alignment.Center) { Icon(if (playback.paused) Icons.Play else Icons.Pause, Color.White, size = 32.dp) }
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .45f)).navigationBarsPadding().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("${clock(at.first / 1000)} / ${clock(at.second / 1000)}", size = 13, color = Color.White)
                    Scrub(at.first, at.second, Modifier.weight(1f).padding(horizontal = 12.dp)) { playback.seek(it); at = it to at.second }
                    if (words.isNotEmpty()) Tap(Icons.Captions, if (reading) "Hide captions" else "Show captions", tint = if (reading) colors.chip else Color.White) { reading = !reading }
                    if (!video.silent && !playback.silent) Tap(if (playback.muted) Icons.SoundOff else Icons.SoundOn, if (playback.muted) "Turn sound on" else "Turn sound off", tint = Color.White) { playback.sound() }
                }
            }
        }
    }

    @Composable
    private fun Scrub(at: Int, whole: Int, modifier: Modifier, seek: (Int) -> Unit) {
        var held by remember { mutableStateOf<Float?>(null) }
        val length by rememberUpdatedState(whole)
        val share = held ?: if (whole > 0) at.toFloat() / whole else 0f
        Spacer(modifier.height(48.dp).semantics {
            contentDescription = "Position"
            progressBarRangeInfo = ProgressBarRangeInfo(share.coerceIn(0f, 1f), 0f..1f)
            setProgress { seek((it * length).toInt()); true }
        }.pointerInput(Unit) { detectTapGestures { seek((it.x / size.width * length).toInt()) } }.pointerInput(Unit) {
            detectHorizontalDragGestures(onDragStart = { held = it.x / size.width }, onDragEnd = { held?.let { seek((it * length).toInt()) }; held = null }, onDragCancel = { held = null }) { change, _ -> held = (change.position.x / size.width).coerceIn(0f, 1f); change.consume() }
        }.drawBehind {
            val (y, tall) = size.height / 2 to 3.dp.toPx()
            drawRect(Color.White.copy(alpha = .35f), Offset(0f, y - tall / 2), Size(size.width, tall))
            drawRect(Color.White, Offset(0f, y - tall / 2), Size(size.width * share, tall))
            drawCircle(Color.White, 7.dp.toPx(), Offset(size.width * share, y))
        })
    }

    private suspend fun keep(app: App, still: Still): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val address = still.full.ifEmpty { still.url }
        val bytes = app.images.bytes(address) ?: return false
        return withContext(Dispatchers.IO) {
            runCatching {
                val type = when { bytes[0] == 0x89.toByte() -> "image/png"; bytes[0] == 'G'.code.toByte() -> "image/gif"; bytes[0] == 'R'.code.toByte() -> "image/webp"; else -> "image/jpeg" }
                val store = app.context.contentResolver
                val place = store.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "reddit-${System.currentTimeMillis()}")
                    put(MediaStore.Images.Media.MIME_TYPE, type)
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Reddit")
                })!!
                store.openOutputStream(place)!!.use { it.write(bytes) }
            }.isSuccess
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

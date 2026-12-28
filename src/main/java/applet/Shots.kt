package applet

import android.graphics.Bitmap
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import computer.nirvana.moksha.client.*
import computer.nirvana.moksha.runtime.*
import kotlinx.coroutines.launch

/** A picture or a video that waits to be posted, with what the reader says about it. */
@Stable
class Shot(val file: FileGrant) {
    var picture by mutableStateOf<Bitmap?>(null)
    var caption by mutableStateOf("")
    var description by mutableStateOf("")
    var link by mutableStateOf("")
    var held by mutableStateOf(false)
    fun note() = listOf(caption, description, link).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
    val good get() = whole(link)
}

/** An empty address, or one that is complete and names nobody. */
private fun whole(link: String) = link.isEmpty() || runCatching {
    val url = java.net.URI(link)
    url.scheme in listOf("https", "http") && !url.host.isNullOrEmpty() && url.userInfo == null
}.getOrDefault(false)

/** The pictures of a post in the order they will have. Holding one lifts it, and the others make room for it. */
@Composable
fun ShotGrid(shots: MutableList<Shot>, enabled: Boolean, movable: Boolean, add: (() -> Unit)?, remove: (Shot) -> Unit, open: (Shot) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val density = LocalDensity.current
    val touch = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val gap = 8.dp
    val high = 104.dp
    val wide = (maxWidth - gap * 2) / 3
    val rows = (shots.size + (if (add == null) 0 else 1) + 2) / 3
    fun slot(index: Int) = with(density) { Offset((wide + gap).toPx() * (index % 3), (high + gap).toPx() * (index / 3)) }
    Box(Modifier.fillMaxWidth().height(high * rows + gap * (rows - 1).coerceAtLeast(0))) {
        shots.forEachIndexed { index, shot ->
            key(shot) {
                val rest = slot(index)
                val at = remember { Animatable(rest, Offset.VectorConverter) }
                val lift by animateFloatAsState(if (shot.held) 1.05f else 1f, Motion.quick(), label = "lift")
                LaunchedEffect(rest, shot.held) { if (!shot.held) at.animateTo(rest, Motion.settle()) }
                fun move(to: Int): Boolean {
                    if (!movable || to !in shots.indices) return false
                    shots.add(to, shots.removeAt(shots.indexOf(shot)))
                    return true
                }
                val drag = if (!movable || shots.size < 2) Modifier else Modifier.pointerInput(shot, wide) {
                    detectDragGesturesAfterLongPress({ shot.held = true; touch.performHapticFeedback(HapticFeedbackType.LongPress) }, { shot.held = false }, { shot.held = false }) { change, amount ->
                        change.consume()
                        val next = at.value + amount
                        scope.launch { at.snapTo(next) }
                        val across = ((next.x + wide.toPx() / 2) / (wide + gap).toPx()).toInt().coerceIn(0, 2)
                        val down = ((next.y + high.toPx() / 2) / (high + gap).toPx()).toInt().coerceAtLeast(0)
                        val there = (down * 3 + across).coerceIn(shots.indices)
                        if (there != shots.indexOf(shot)) move(there)
                    }
                }
                Box(Modifier.zIndex(if (shot.held) 1f else 0f).offset { IntOffset(at.value.x.toInt(), at.value.y.toInt()) }.graphicsLayer { scaleX = lift; scaleY = lift }.size(wide, high).then(drag).clip(colors.box).background(colors.field)
                    .clickable(enabled, onClickLabel = "Add a caption") { open(shot) }.semantics(mergeDescendants = false) {
                        contentDescription = "Picture ${index + 1}" + if (shot.caption.isEmpty()) "" else ", ${shot.caption}"
                        if (movable) customActions = listOfNotNull(
                            CustomAccessibilityAction("Move earlier") { move(index - 1) }.takeIf { index > 0 },
                            CustomAccessibilityAction("Move later") { move(index + 1) }.takeIf { index < shots.lastIndex })
                    }) {
                    Still(shot, Icons.Photo)
                    if (enabled) Cut("Remove picture ${index + 1}", Modifier.align(Alignment.TopEnd)) { remove(shot) }
                    if (shot.note().isNotEmpty()) Icon(Icons.Captions, NIGHT_INK, Modifier.align(Alignment.BottomStart).padding(6.dp).background(NIGHT, colors.box).padding(4.dp), 16.dp)
                }
            }
        }
        if (add != null) {
            val at = slot(shots.size)
            val ink = colors.accent
            Box(Modifier.offset { IntOffset(at.x.toInt(), at.y.toInt()) }.size(wide, high).clip(colors.box).clickable(enabled, role = Role.Button, onClickLabel = "Add pictures", onClick = add)
                .drawBehind { drawRoundRect(ink, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))), cornerRadius = CornerRadius(3.dp.toPx())) }
                .semantics { contentDescription = "Add pictures" }, Alignment.Center) { Icon(Icons.Plus, ink) }
        }
    }
}

/** The ground and the ink of marks that lie on a picture, whatever the theme is. */
private val NIGHT = Color(0xb822100c)
private val NIGHT_INK = Color(0xfff7f1e6)

@Composable
private fun Cut(label: String, modifier: Modifier, run: () -> Unit) = Box(modifier.background(NIGHT, colors.box)) { Tap(Icons.Close, label, tint = NIGHT_INK, size = 20.dp, action = run) }

@Composable
private fun BoxScope.Still(shot: Shot, glyph: Glyph) {
    val picture = shot.picture
    if (picture != null) Image(picture.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else Icon(glyph, colors.quiet, Modifier.align(Alignment.Center))
}

/** The one video of a post. */
@Composable
fun VideoShot(shot: Shot, enabled: Boolean, remove: () -> Unit) = Column {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(colors.box).background(colors.field).semantics { contentDescription = "Video to post" }) { Still(shot, Icons.Film) }
    TextButton("Remove", enabled = enabled, size = 14, action = remove)
}

/** What the reader says about one picture. Reddit's phone form has no place for it, so it goes into the text of the post. */
class CaptionScreen(private val shot: Shot, private val place: Int, private val total: Int) : Screen {
    override val key = "caption:$place"
    override val bare = true
    override val rises = true
    private var caption by mutableStateOf(shot.caption)
    private var description by mutableStateOf(shot.description)
    private var link by mutableStateOf(shot.link)
    private var large by mutableStateOf<Bitmap?>(null)
    private val changed get() = caption != shot.caption || description != shot.description || link != shot.link

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
        LaunchedEffect(Unit) { large = try { live.session.preview(shot.file, 900, 900) } catch (_: ClientFailure) { null } catch (_: FileFailure) { null } }
        val good = whole(link)
        WriteBar(app, "Picture $place of $total", "Save", caption.length <= MOST && good, false) {
            shot.caption = caption.trim(); shot.description = description.trim(); shot.link = link
            app.leave()
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(280.dp).background(colors.field)) {
                (large ?: shot.picture)?.let { Image(it.asImageBitmap(), "Picture $place", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(14.dp)) {
                Entry("Caption", "${caption.length}/$MOST") { Field(caption, { caption = it.replace('\n', ' ') }, "") }
                Entry("Link") {
                    Field(link, { link = it.trim() }, "Optional", one = true, type = KeyboardType.Uri, capitals = false)
                    if (!good) Label("Use a complete web address, such as https://example.com", Modifier.padding(top = 6.dp), 13, colors.danger)
                }
                Entry("Describe the picture") { Field(description, { description = it }, "For people who can’t see it") }
                Label("These go under the text of your post, in the order of the pictures.", size = 13, color = colors.quiet)
            }
        }
    }

    override fun back(app: App): Boolean {
        if (!changed) return false
        app.ask("Discard these words?", "They were not saved to the picture yet.", "Discard", "Keep writing", danger = true) { app.leave() }
        return true
    }

    private companion object { const val MOST = 180 }
}

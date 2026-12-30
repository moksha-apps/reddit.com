package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.node.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Pieces every screen shares. Colours come from Theme.kt.

/** A soft tint on press and focus. Clip the target before making it clickable. */
object Press : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1
}

private class PressNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private val level = Animatable(0f)
    private var focused = 0
    override fun onAttach() {
        coroutineScope.launch {
            val held = mutableSetOf<Interaction>()
            source.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> held.add(event)
                    is PressInteraction.Release -> held.remove(event.press)
                    is PressInteraction.Cancel -> held.remove(event.press)
                    is FocusInteraction.Focus -> { focused++; invalidateDraw() }
                    is FocusInteraction.Unfocus -> { focused--; invalidateDraw() }
                }
                val target = if (held.isEmpty()) 0f else 1f
                launch { level.animateTo(target, if (target > 0) Motion.press() else Motion.release()) }
            }
        }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        if (level.value > 0f) drawRect(Color.Gray, alpha = .16f * level.value)
        if (focused > 0) { val ring = 2.dp.toPx(); drawRect(Color(0xff4c7ef3), Offset(ring / 2, ring / 2), Size(size.width - ring, size.height - ring), style = Stroke(ring)) }
    }
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, size: Int = 16, color: Color = colors.text, weight: FontWeight = FontWeight.Normal,
          lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified, height: Float = size * 1.3f, mono: Boolean = false, spacing: TextUnit = TextUnit.Unspecified) =
    style(size, color, weight, align, height, mono, spacing).let {
        if (lines in 2..99 && text.length > lines * 20 && text.any(STOPS::contains)) Shortened(text, modifier, lines, it)
        else BasicText(text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis, style = it)
    }

private const val STOPS = " .,;:…"
/** The start of a longer text, without a stop or comma right before the dots. */
fun String.ending() = trimEnd { it in STOPS || it == '\n' } + "…"

/**
 * Where its last line is cut decides which words end it, so stops and commas before the dots go once that is known.
 * The cut holds for one width. In another one the whole text is laid out again.
 */
@Composable
private fun Shortened(text: String, modifier: Modifier, lines: Int, style: TextStyle) {
    val scale = LocalDensity.current
    var end by remember(text, lines, style, scale) { mutableIntStateOf(0) }
    val width = remember { intArrayOf(-1) }
    BasicText(if (end > 0) text.take(end).ending() else text, modifier.layout { it, room ->
        // Changing this while measuring lays the text out once more, from all of it.
        if (width[0] != room.maxWidth) { width[0] = room.maxWidth; end = 0 }
        it.measure(room).run { layout(this.width, this.height) { place(0, 0) } }
    }, maxLines = lines, overflow = TextOverflow.Ellipsis, style = style, onTextLayout = { drawn ->
        if (end == 0 && drawn.hasVisualOverflow && drawn.lineCount > 0) {
            val cut = drawn.getLineEnd(drawn.lineCount - 1, visibleEnd = true).coerceAtMost(text.length)
            if (cut in 2 until text.length && (text[cut - 1] in STOPS || text[cut - 1] == '\n')) end = cut
        }
    })
}

/** Text large enough that a row has to give it more room. */
val largeText @Composable get() = LocalDensity.current.fontScale > 1.3f

/** A name such as r/trains that is not broken after its first letter when it takes more than one line. */
fun joined(name: String) = name.replace("/", "/\u2060")

/** One line that gets smaller before it loses its end, for a name or title with little room. */
@Composable
fun Fitted(text: String, modifier: Modifier, size: Int, least: Int, color: Color = colors.text) =
    BasicText(text, modifier, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style(size, color, FontWeight.Bold),
        autoSize = TextAutoSize.StepBased(least.sp, size.sp, 1.sp))

@Composable
fun style(size: Int, color: Color, weight: FontWeight = FontWeight.Normal, align: TextAlign = TextAlign.Unspecified, height: Float = size * 1.3f, mono: Boolean = false, spacing: TextUnit = TextUnit.Unspecified) =
    remember(size, color, weight, align, height, mono, spacing) {
        TextStyle(color, size.sp, weight, fontFamily = if (mono) Mono else Sans, letterSpacing = spacing, lineHeight = height.sp, textAlign = align)
    }

@Composable
fun Divider(modifier: Modifier = Modifier) {
    val color = colors.line
    Spacer(modifier.fillMaxWidth().height(1.dp).drawBehind { drawRect(color, Offset(0f, size.height - 1f), Size(size.width, 1f)) })
}

/** A round icon button with a full 48 dp touch target. */
@Composable
fun Tap(glyph: Glyph, label: String, modifier: Modifier = Modifier, tint: Color = colors.text, size: Dp = 24.dp, action: () -> Unit) =
    Box(modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = action), Alignment.Center) { Icon(glyph, tint, size = size, label = label) }

/**
 * A button with words. A [quiet] one has only an outline, a [wide] one fills its place,
 * and [gold] is for the one main step of a screen.
 */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, quiet: Boolean = false, fill: Color = colors.strong, ink: Color = if (quiet) colors.text else colors.onStrong,
         enabled: Boolean = true, wide: Boolean = false, height: Dp = if (wide) 46.dp else 44.dp, wrap: Boolean = false, gold: Boolean = false, glyph: Glyph? = null, action: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val shape = colors.button
    val tint = when { !enabled && !quiet -> colors.quiet; gold -> colors.onChip; else -> ink }
    Box(modifier.heightIn(min = 48.dp).clickable(source, null, enabled, role = Role.Button, onClick = action), Alignment.Center) {
        Row((if (wide) Modifier.fillMaxWidth() else Modifier).alpha(if (enabled || !quiet) 1f else .5f).heightIn(min = height).clip(shape).indication(source, LocalIndication.current)
            .then(when {
                !enabled && !quiet -> Modifier.background(colors.fog)
                gold -> Modifier.background(Brush.verticalGradient(0f to colors.gold[0], .48f to colors.gold[1], 1f to colors.gold[2])).border(1.dp, colors.goldEdge, shape)
                quiet -> Modifier.border(1.dp, if (ink != colors.text) ink else if (colors.square) ink.copy(alpha = .55f) else colors.edge, shape)
                else -> Modifier.background(fill)
            }).padding(horizontal = if (height > 44.dp) 20.dp else 14.dp, vertical = 6.dp), Arrangement.Center, Alignment.CenterVertically) {
            glyph?.let { Icon(it, tint, Modifier.padding(end = 8.dp), 18.dp) }
            Label(text, size = if (height > 44.dp) 15 else 14, color = tint, weight = FontWeight.Bold, lines = if (wrap) Int.MAX_VALUE else 1, align = TextAlign.Center)
        }
    }
}

/** A few words that do something, without a box around them. */
@Composable
fun TextButton(text: String, modifier: Modifier = Modifier, color: Color = colors.accent, enabled: Boolean = true, size: Int = 15, action: () -> Unit) =
    Box(modifier.heightIn(min = 48.dp).clip(colors.button).clickable(enabled = enabled, role = Role.Button, onClick = action).alpha(if (enabled) 1f else .5f).padding(horizontal = 12.dp), Alignment.Center) {
        Label(text, size = size, color = color, weight = FontWeight.Bold, lines = 1)
    }

/** What a page says when it has nothing else: a small picture, a few words, and what to do next. */
class Bare(val title: String, val detail: String = "", val art: Art? = Art.STILL, val action: String = "", val glyph: Glyph? = null, val other: String = "", val also: () -> Unit = {}, val run: () -> Unit = {})

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Blank(bare: Bare, modifier: Modifier = Modifier) =
    if (bare.art == null && bare.action.isNotEmpty()) Column(modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 30.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Label(bare.title, Modifier.fillMaxWidth().semantics { heading() }, 18, colors.text, FontWeight.Bold, align = TextAlign.Center)
        if (bare.detail.isNotEmpty()) Label(bare.detail, Modifier.fillMaxWidth().padding(top = 4.dp), 14, colors.quiet, height = 21f, align = TextAlign.Center)
        Pill(bare.action, Modifier.padding(top = 11.dp).fillMaxWidth(), height = 46.dp, wide = true, wrap = true, action = bare.run)
    } else if (bare.art == null) Column(modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 28.dp, vertical = 36.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.Center, Alignment.CenterHorizontally) {
        Label(bare.title, Modifier.semantics { heading() }, 17, colors.text, FontWeight.Bold, align = TextAlign.Center)
        if (bare.detail.isNotEmpty()) Label(bare.detail, Modifier.padding(top = 4.dp), 14, colors.quiet, height = 21f, align = TextAlign.Center)
    } else Column(modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 44.dp, bottom = 60.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.Center) {
        Artwork(bare.art, Modifier.padding(bottom = 22.dp))
        Label(bare.title, Modifier.semantics { heading() }, 23, colors.text, FontWeight.Bold, height = 29f)
        if (bare.detail.isNotEmpty()) Label(bare.detail, Modifier.padding(top = 10.dp), 15, colors.quiet, height = 23f)
        if (bare.action.isNotEmpty() || bare.other.isNotEmpty()) FlowRow(Modifier.padding(top = 20.dp), Arrangement.spacedBy(10.dp)) {
            if (bare.action.isNotEmpty()) Pill(bare.action, height = 46.dp, wrap = true, glyph = bare.glyph, action = bare.run)
            if (bare.other.isNotEmpty()) Pill(bare.other, quiet = true, height = 46.dp, wrap = true, action = bare.also)
        }
    }

@Composable
fun Blank(title: String, detail: String = "", modifier: Modifier = Modifier, art: Art? = Art.STILL, action: String = "", other: String = "", also: () -> Unit = {}, run: () -> Unit = {}) =
    Blank(Bare(title, detail, art, action, null, other, also, run), modifier)

/** Something didn’t load. It can be asked for again, or read on Reddit’s own page. */
@Composable
fun Failure(title: String, detail: String, modifier: Modifier = Modifier, open: (() -> Unit)? = null, again: () -> Unit) =
    Blank(Bare(title, detail, Art.PEAK, "Try again", Icons.Reload, if (open == null) "" else "Open original page", open ?: {}, again), modifier)

/** A strip under the bar that says something about the whole list, with a next step. */
@Composable
fun Banner(text: String, modifier: Modifier = Modifier, glyph: Glyph = Icons.Info, action: String = "", run: () -> Unit = {}) =
    Row(modifier.fillMaxWidth().background(colors.unread).heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        Icon(glyph, colors.danger, Modifier.padding(end = 12.dp), 19.dp)
        Label(text, Modifier.weight(1f).padding(vertical = 10.dp), 14, colors.text)
        if (action.isNotEmpty()) TextButton(action, size = 14, action = run)
    }

/** The small heading over a group of rows. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, link: String = "", run: () -> Unit = {}) {
    val below = largeText && link.isNotEmpty()
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(text.uppercase(), Modifier.weight(1f).semantics { heading(); contentDescription = text }, 11, colors.danger, FontWeight.Medium, mono = true, spacing = 1.sp)
            if (link.isNotEmpty() && !below) TextButton(link, size = 14, action = run)
        }
        if (below) TextButton(link, Modifier.padding(start = 4.dp), size = 14, action = run)
    }
}

/** A round mark that is filled in for the choice that is on. */
@Composable
fun Dot(on: Boolean) {
    val at = animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "dot")
    val (rest, mark) = colors.quiet to colors.accent
    Spacer(Modifier.size(22.dp).drawBehind {
        val width = 1.5.dp.toPx() + 5.5.dp.toPx() * at.value
        drawCircle(lerp(rest, mark, at.value), (size.minDimension - width) / 2, style = Stroke(width))
    })
}

/** The turning ring, about 26 dp wide. It turns while drawing only, so nothing is laid out again, and stands still out of sight. */
@Composable
fun Ring(modifier: Modifier = Modifier, size: Dp = 26.dp) {
    val turn = if (LocalSeen.current.value) rememberInfiniteTransition(label = "ring").animateFloat(0f, 360f, infiniteRepeatable(Motion.turn()), label = "ring") else null
    val color = colors.accent
    Spacer(modifier.size(size).semantics { contentDescription = "Loading" }.drawBehind {
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color, this.size.minDimension / 2 - stroke.width, alpha = .2f, style = stroke)
        val inset = stroke.width
        drawArc(color, turn?.value ?: 0f, 90f, false, Offset(inset, inset), Size(this.size.width - inset * 2, this.size.height - inset * 2), style = stroke)
    })
}

/** The shapes of a few posts, or of rows with a round picture such as comments. They stand still and are there at once, so a page is never empty. */
@Composable
fun Bones(modifier: Modifier = Modifier, count: Int = 5, pictures: Boolean = true, posts: Boolean = true) {
    val fill = colors.fog
    // Each shape is drawn, not built from parts, since they are what a page shows in its very first frame.
    fun DrawScope.bars(top: Float, vararg bars: Triple<Float, Dp, Dp>) {
        drawCircle(fill, 18.5.dp.toPx(), Offset(34.5.dp.toPx(), top + 31.5.dp.toPx()))
        for ((width, height, at) in bars)
            drawRoundRect(fill, Offset(64.dp.toPx(), top + 13.dp.toPx() + at.toPx()), Size((size.width - 80.dp.toPx()) * width, height.toPx()), CornerRadius(2.dp.toPx()))
    }
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Loading" }) {
        if (!posts) repeat(count * 2) {
            Spacer(Modifier.fillMaxWidth().height(73.dp).background(colors.card).ruled().drawBehind { bars(0f, Triple(.55f, 11.dp, 0.dp), Triple(.97f, 9.dp, 20.dp), Triple(.68f, 9.dp, 38.dp)) })
        } else repeat(count) {
            val picture = if (pictures) 212.dp else 0.dp
            Spacer(Modifier.fillMaxWidth().height(picture + 63.dp).background(colors.card).drawBehind {
                drawRect(fill, size = Size(size.width, picture.toPx()))
                bars(picture.toPx(), Triple(.86f, 11.dp, 0.dp), Triple(.54f, 9.dp, 21.dp))
            })
        }
    }
}

/** 1234 as "1.2K". */
/** A number with its word, as "1 comment" or "2.1K comments". */
fun counted(value: Long, word: String) = "${short(value)} $word" + if (value == 1L) "" else "s"

/** What the button to the comments says. The number stays away when Reddit did not give one. */
fun remarks(comments: Long?) = if (comments == null) "Comments" else counted(comments, "comment")

fun short(value: Long): String {
    val size = kotlin.math.abs(value)
    fun cut(by: Double, mark: String) = (value / by).let { if (kotlin.math.abs(it) >= 100) "${it.toLong()}$mark" else String.format(java.util.Locale.US, "%.1f", kotlin.math.floor(it * 10) / 10).removeSuffix(".0") + mark }
    return when { size < 1_000 -> value.toString(); size < 1_000_000 -> cut(1e3, "K"); else -> cut(1e6, "M") }
}

/** How long ago something was, as short as it can be said. */
fun ago(at: Long): String {
    if (at <= 0) return ""
    val minutes = (System.currentTimeMillis() - at) / 60_000
    return when {
        minutes < 1 -> "now"; minutes < 60 -> "${minutes}m"; minutes < 1440 -> "${minutes / 60}h"
        minutes < 43_200 -> "${minutes / 1440}d"; minutes < 525_600 -> "${minutes / 43_200}mo"; else -> "${minutes / 525_600}y"
    }
}

/** The same in whole words, for a list that is read slowly. */
fun since(at: Long): String {
    if (at <= 0) return ""
    val minutes = (System.currentTimeMillis() - at) / 60_000
    return when {
        minutes < 1 -> "Just now"; minutes < 60 -> counted(minutes, "minute") + " ago"; minutes < 1440 -> counted(minutes / 60, "hour") + " ago"
        minutes < 2880 -> "Yesterday"; minutes < 10_080 -> "${minutes / 1440} days ago"; else -> date(at)
    }
}

/** The same inside a sentence. */
fun lately(at: Long) = since(at).replaceFirstChar { it.lowercase() }.replace("just now", "a moment ago")

/** When a message came: its age within a day, then the weekday, then the day, and for another year only that year. */
fun stamp(at: Long): String {
    val now = System.currentTimeMillis()
    if (at <= 0 || now - at < 86_400_000) return ago(at)
    val zone = java.time.ZoneId.systemDefault()
    val day = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val form = if (day > today.minusDays(7)) "EEE" else if (day.year == today.year) "MMMd" else "y"
    return android.icu.text.DateFormat.getInstanceForSkeleton(form).format(java.util.Date(at))
}

fun date(at: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(at))

/** A row of choices of which one is on. The line glides to a new choice, and [fit] shares the width between them. */
@Composable
fun <T> Tabs(all: List<T>, chosen: T, name: (T) -> String, modifier: Modifier = Modifier, fit: Boolean = false, choose: (T) -> Unit) {
    // Large words need more than a share of the width, so then the row scrolls.
    val even = fit && LocalDensity.current.fontScale < 1.4f
    val places = remember(all) { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val left = remember(all) { Animatable(-1f) }
    val width = remember(all) { Animatable(0f) }
    val scroll = rememberScrollState()
    val at = all.indexOf(chosen)
    val place = places[at]
    LaunchedEffect(place) {
        place ?: return@LaunchedEffect
        if (left.value < 0f) { left.snapTo(place.first); width.snapTo(place.second); return@LaunchedEffect }
        launch { left.animateTo(place.first, Motion.quick()) }
        launch { width.animateTo(place.second, Motion.quick()) }
        if (!even) scroll.animateScrollTo((place.first + place.second / 2 - scroll.viewportSize / 2).toInt().coerceAtLeast(0), Motion.quick())
    }
    val mark = colors.accent
    Row(modifier.fillMaxWidth().height(TabsHeight).then(if (even) Modifier else Modifier.horizontalScroll(scroll)).selectableGroup().padding(horizontal = if (even) 0.dp else 5.dp).drawBehind {
        if (left.value >= 0f) { val line = 2.dp.toPx(); drawRect(mark, Offset(left.value, size.height - line), Size(width.value, line)) }
    }) {
        all.forEachIndexed { index, one ->
            val on = index == at
            // The line is as wide as the word, or as the share of the width.
            fun mark(part: LayoutCoordinates, row: LayoutCoordinates?) {
                if (row?.isAttached != true) return
                val next = row.localPositionOf(part, Offset.Zero).x to part.size.width.toFloat()
                if (places[index] != next) places[index] = next
            }
            Box((if (even) Modifier.weight(1f).onPlaced { mark(it, it.parentLayoutCoordinates) } else Modifier).fillMaxHeight().selectable(on, role = Role.Tab) { choose(one) }, Alignment.Center) {
                Label(name(one), Modifier.padding(horizontal = if (even) 4.dp else 11.dp).then(if (even) Modifier else Modifier.onPlaced { mark(it, it.parentLayoutCoordinates?.parentLayoutCoordinates) }), 15, if (on) colors.accent else colors.quiet, if (on) FontWeight.Bold else FontWeight.Medium, 1)
            }
        }
    }
}

/** A small button that opens a choice, such as the sort of a list. */
@Composable
fun Chip(text: String, modifier: Modifier = Modifier, glyph: Glyph? = null, on: Boolean = false, more: Boolean = false, close: Boolean = false, action: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val at by animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "chip")
    Box(modifier.heightIn(min = 48.dp).clickable(source, null, role = Role.Button, onClick = action).semantics { if (on) selected = true }, Alignment.Center) {
        val ink = lerp(colors.text, colors.onStrong, at)
        Row(Modifier.clip(colors.button).indication(source, LocalIndication.current).background(lerp(colors.well, colors.strong, at)).border(1.dp, lerp(colors.edge, colors.strong, at), colors.button)
            .heightIn(min = 36.dp).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            glyph?.let { Icon(it, ink, Modifier.padding(end = 7.dp), 17.dp) }
            Label(text, size = 14, color = ink, weight = FontWeight.Medium, lines = 1)
            if (more) Icon(Icons.Down, ink, Modifier.padding(start = 5.dp), 15.dp)
            if (close) Icon(Icons.Close, ink, Modifier.padding(start = 7.dp), 15.dp, "Remove")
        }
    }
}

/** A number that rolls when the reader changes it, and simply shows otherwise. */
@Composable
fun Count(value: Long, color: Color, touched: Boolean, modifier: Modifier = Modifier, size: Int = 14) {
    val text = short(value)
    if (!touched) Label(text, modifier, size, color, FontWeight.Bold, 1)
    else AnimatedContent(value, modifier, transitionSpec = {
        // A bigger number comes up from below, and a smaller one down from above.
        val way = if (targetState > initialState) 1 else -1
        (slideInVertically(Motion.quick()) { it * way } + fadeIn(Motion.quick())) togetherWith (slideOutVertically(Motion.quick()) { -it * way } + fadeOut(Motion.quick()))
    }, label = "count") { Label(short(it), size = size, color = color, weight = FontWeight.Bold, lines = 1) }
}

/** A box to write in. A [plain] one has no ground of its own, for a page that is all text. */
@Composable
fun Field(value: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier, size: Int = 16, weight: FontWeight = FontWeight.Normal, one: Boolean = false, plain: Boolean = false,
          glyph: Glyph? = null, type: KeyboardType = KeyboardType.Text, act: ImeAction = ImeAction.Default, capitals: Boolean = true, enabled: Boolean = true, done: () -> Unit = {}, end: @Composable () -> Unit = {}) {
    val shape = colors.box
    val source = remember { MutableInteractionSource() }
    val focus = animateFloatAsState(if (source.collectIsFocusedAsState().value) 1f else 0f, Motion.quick(), label = "field")
    val (rest, lit) = colors.edge to colors.danger
    // Writing goes on after the words that are there, also when they were put there from outside.
    var held by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val now = if (held.text == value) held else TextFieldValue(value, TextRange(value.length))
    val update: (TextFieldValue) -> Unit = { next -> held = next; if (next.text != value) change(next.text) }
    BasicTextField(now, update, modifier.fillMaxWidth().semantics { contentDescription = hint }, enabled, textStyle = style(size, colors.text, weight, height = size * 1.4f), singleLine = one,
        keyboardOptions = KeyboardOptions(if (capitals && type == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, keyboardType = type, imeAction = act),
        keyboardActions = KeyboardActions { done() }, interactionSource = source, cursorBrush = SolidColor(colors.accent)) { inner ->
        Row((if (plain) Modifier else Modifier.drawBehind {
            val ring = 2.dp.toPx() * focus.value
            if (ring > 0f) drawRoundRect(lit, Offset(-ring, -ring), Size(this.size.width + ring * 2, this.size.height + ring * 2), CornerRadius(5.dp.toPx()), alpha = .12f)
        }.background(if (glyph == null) colors.card else colors.well, shape).drawWithContent { drawContent(); drawOutline(shape.createOutline(this.size, layoutDirection, this), lerp(rest, lit, focus.value), style = Stroke(1.dp.toPx())) }.padding(start = 13.dp, end = 4.dp)).heightIn(min = 48.dp), verticalAlignment = if (one) Alignment.CenterVertically else Alignment.Top) {
            glyph?.let { Icon(it, colors.quiet, Modifier.padding(end = 10.dp), 20.dp) }
            Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                if (value.isEmpty()) Label(hint, Modifier.clearAndSetSemantics { }, size, colors.quiet, weight, if (one) 1 else 3, height = size * 1.4f)
                inner()
            }
            end()
        }
    }
}

/** The name of a field, above it, with how much is written at the end. */
@Composable
fun Entry(name: String, count: String = "", modifier: Modifier = Modifier, field: @Composable () -> Unit) = Column(modifier) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Label(name, Modifier.weight(1f), 13, colors.text, FontWeight.Bold)
        if (count.isNotEmpty()) Label(count, size = 12, color = colors.quiet, mono = true)
    }
    field()
}

/** A line that leads to a page, with what is set there now or how many things it holds. */
@Composable
fun Way(name: String, value: String = "", detail: String = "", glyph: Glyph? = null, open: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).ruled().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        glyph?.let { Icon(it, colors.quiet, Modifier.padding(end = 14.dp), 21.dp) }
        Column(Modifier.weight(1f)) {
            Label(name, size = 15, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, colors.quiet, lines = 3)
        }
        if (value.isNotEmpty()) Label(value, Modifier.padding(start = 12.dp).widthIn(max = if (largeText) 110.dp else 150.dp), 13, colors.quiet, lines = if (largeText) 2 else 1)
        Icon(Icons.Right, colors.quiet, Modifier.padding(start = 6.dp), 17.dp)
    }

/** A line with a switch. */
@Composable
fun Toggle(title: String, detail: String = "", on: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    val at = animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "toggle")
    Row(Modifier.fillMaxWidth().toggleable(on, enabled, Role.Switch, onValueChange = change).ruled().alpha(if (enabled) 1f else .5f).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Label(title, size = 15, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, colors.quiet)
        }
        val square = colors.square
        val off = if (square) colors.fog else colors.edge
        val (ground, edge) = colors.accent to colors.edge
        Spacer(Modifier.size(width = 46.dp, height = 26.dp).drawBehind {
            val (outer, inner) = if (square) 4.dp.toPx() to 3.dp.toPx() else size.height / 2 to size.height / 2
            val knob = 20.dp.toPx()
            val inset = (size.height - knob) / 2
            drawRoundRect(lerp(off, ground, at.value), cornerRadius = CornerRadius(outer))
            if (square) (1.dp.toPx()).let { drawRoundRect(edge, Offset(it / 2, it / 2), Size(size.width - it, size.height - it), CornerRadius(outer), Stroke(it), alpha = 1 - at.value) }
            drawRoundRect(Color.White, Offset(inset + at.value * (size.width - knob - inset * 2), inset), Size(knob, knob), CornerRadius(inner))
        })
    }
}

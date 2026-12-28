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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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

object Motion {
    val ease = CubicBezierEasing(.2f, 0f, 0f, 1f)
    fun <T> page(): TweenSpec<T> = tween(320, easing = ease)
    fun <T> rise(): TweenSpec<T> = tween(240, easing = ease)
    fun <T> fall(): TweenSpec<T> = tween(180, easing = ease)
    fun <T> quick(): TweenSpec<T> = tween(160, easing = ease)
}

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
                launch { level.animateTo(target, tween(if (target > 0) 60 else 220)) }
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
    BasicText(text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis, style = style(size, color, weight, align, height, mono, spacing))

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

/** A button with words. A [quiet] one has only an outline, and a [wide] one fills its place. */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, quiet: Boolean = false, fill: Color = colors.strong, ink: Color = colors.onStrong,
         enabled: Boolean = true, height: Dp = 34.dp, wide: Boolean = false, wrap: Boolean = false, action: () -> Unit) =
    Box(modifier.heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, enabled, role = Role.Button, onClick = action), Alignment.Center) {
        val shape = if (colors === MokshaLight) RoundedCornerShape(3.dp) else RoundedCornerShape(50)
        Box(Modifier.then(if (wide) Modifier.fillMaxWidth() else Modifier).alpha(if (enabled) 1f else .5f).heightIn(min = height).clip(shape)
            .then(if (quiet) Modifier.border(1.dp, colors.line, shape) else Modifier.background(fill)).padding(horizontal = 18.dp, vertical = 6.dp), Alignment.Center) {
            Label(text, size = 15, color = if (quiet) colors.strong else ink, weight = FontWeight.Bold,
                lines = if (wrap) Int.MAX_VALUE else 1, align = TextAlign.Center)
        }
    }

/** What a screen says when it has nothing to list, with the next step when there is one. */
@Composable
fun Blank(title: String, detail: String = "", modifier: Modifier = Modifier, action: String = "", run: () -> Unit = {}) =
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Label(title, size = 22, color = colors.text, weight = FontWeight.Bold, height = 28f)
        if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 8.dp), 15, colors.quiet)
        if (action.isNotEmpty()) Pill(action, Modifier.padding(top = 16.dp), height = 44.dp, wrap = true, action = run)
    }

/** The turning ring, about 26 dp wide. It turns while drawing only, so nothing is laid out again. */
@Composable
fun Ring(modifier: Modifier = Modifier, size: Dp = 26.dp) {
    val turn = rememberInfiniteTransition(label = "ring").animateFloat(0f, 360f, infiniteRepeatable(tween(750, easing = LinearEasing)), label = "ring")
    val color = colors.accent
    Spacer(modifier.size(size).semantics { contentDescription = "Loading" }.drawBehind {
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color, this.size.minDimension / 2 - stroke.width, alpha = .2f, style = stroke)
        val inset = stroke.width
        drawArc(color, turn.value, 90f, false, Offset(inset, inset), Size(this.size.width - inset * 2, this.size.height - inset * 2), style = stroke)
    })
}

/** The shapes of a few posts. They appear after a moment, so a fast answer never flashes them. */
@Composable
fun Bones(modifier: Modifier = Modifier, count: Int = 5, pictures: Boolean = true, now: Boolean = false, posts: Boolean = true) {
    val shown = remember { Animatable(if (now) 1f else 0f) }
    LaunchedEffect(Unit) { delay(120); shown.animateTo(1f, tween(200)) }
    val fill = colors.field
    @Composable fun bar(width: Float, height: Dp, top: Dp) =
        Spacer(Modifier.padding(top = top).fillMaxWidth(width).height(height).background(fill, RoundedCornerShape(4.dp)))
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Loading" }.graphicsLayer { alpha = shown.value }) {
        if (!posts) repeat(count * 2) {
            Row(Modifier.fillMaxWidth().background(colors.card).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.padding(end = 12.dp).size(40.dp).background(fill, CircleShape))
                Column(Modifier.weight(1f)) { bar(.5f, 14.dp, 0.dp); bar(.8f, 12.dp, 8.dp) }
            }
        } else repeat(count) { index ->
            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).background(colors.card).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.padding(end = 8.dp).size(24.dp).background(fill, CircleShape))
                    bar(.4f, 12.dp, 0.dp)
                }
                bar(.95f, 16.dp, 14.dp)
                bar(.6f, 16.dp, 8.dp)
                if (pictures && index % 2 == 0) Spacer(Modifier.padding(top = 12.dp).fillMaxWidth().height(180.dp).background(fill, RoundedCornerShape(12.dp)))
                bar(.5f, 24.dp, 14.dp)
            }
        }
    }
}

/** 1234 as "1.2K". */
/** A number with its word, as "1 comment" or "2.1K comments". */
fun counted(value: Long, word: String) = "${short(value)} $word" + if (value == 1L) "" else "s"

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

fun date(at: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(at))

/** A row of choices of which one is on. */
@Composable
fun <T> Tabs(all: List<T>, chosen: T, name: (T) -> String, modifier: Modifier = Modifier, choose: (T) -> Unit) =
    Row(modifier.fillMaxWidth().height(TabsHeight).horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 8.dp)) {
        for (one in all) {
            val on = one == chosen
            val line = colors.accent
            Box(Modifier.fillMaxHeight().selectable(on, role = Role.Tab) { choose(one) }.drawBehind {
                if (on) drawRoundRect(line, Offset(12.dp.toPx(), size.height - 3.dp.toPx()), Size(size.width - 24.dp.toPx(), 3.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
            }.padding(horizontal = 14.dp), Alignment.Center) { Label(name(one), size = 15, color = if (on) colors.text else colors.quiet, weight = if (on) FontWeight.Bold else FontWeight.Medium, lines = 1) }
        }
    }

/** A small button that opens a choice, such as the sort of a list. */
@Composable
fun Chip(text: String, modifier: Modifier = Modifier, glyph: Glyph? = null, on: Boolean = false, more: Boolean = false, action: () -> Unit) =
    Box(modifier.heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = action), Alignment.Center) {
        val ink = if (on) colors.onStrong else colors.text
        val shape = if (colors === MokshaLight) RoundedCornerShape(3.dp) else RoundedCornerShape(50)
        Row(Modifier.clip(shape).background(if (on) colors.strong else colors.field).heightIn(min = 34.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            glyph?.let { Icon(it, ink, Modifier.padding(end = 6.dp), 16.dp) }
            Label(text, size = 14, color = ink, weight = FontWeight.SemiBold, lines = 1)
            if (more) Icon(Icons.Down, ink, Modifier.padding(start = 4.dp), 14.dp)
        }
    }

/** A number that rolls when the reader changes it, and simply shows otherwise. */
@Composable
fun Count(value: Long, color: Color, touched: Boolean, modifier: Modifier = Modifier, size: Int = 14) {
    val text = short(value)
    if (!touched) Label(text, modifier, size, color, FontWeight.SemiBold, 1, mono = true)
    else AnimatedContent(text, modifier, transitionSpec = {
        (slideInVertically(Motion.quick()) { it } + fadeIn(Motion.quick())) togetherWith (slideOutVertically(Motion.quick()) { -it } + fadeOut(Motion.quick()))
    }, label = "count") { Label(it, size = size, color = color, weight = FontWeight.SemiBold, lines = 1, mono = true) }
}

/** A box to write in. A [plain] one has no ground of its own, for a page that is all text. */
@Composable
fun Field(value: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier, size: Int = 16, weight: FontWeight = FontWeight.Normal, one: Boolean = false, plain: Boolean = false,
          glyph: Glyph? = null, type: KeyboardType = KeyboardType.Text, act: ImeAction = ImeAction.Default, capitals: Boolean = true, enabled: Boolean = true, markdown: Boolean = false, done: () -> Unit = {}, end: @Composable () -> Unit = {}) {
    val shape = RoundedCornerShape(12.dp)
    // Writing goes on after the words that are there, also when they were put there from outside.
    var held by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val now = if (held.text == value) held else TextFieldValue(value, TextRange(value.length))
    val update: (TextFieldValue) -> Unit = { next -> held = next; if (next.text != value) change(next.text) }
    if (markdown && enabled) DraftTools(now, update)
    BasicTextField(now, update, modifier.fillMaxWidth().semantics { contentDescription = hint }, enabled, textStyle = style(size, colors.text, weight, height = size * 1.4f), singleLine = one,
        keyboardOptions = KeyboardOptions(if (capitals && type == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, keyboardType = type, imeAction = act),
        keyboardActions = KeyboardActions { done() }, cursorBrush = SolidColor(colors.accent)) { inner ->
        Row((if (plain) Modifier else Modifier.background(colors.field, shape).padding(start = 14.dp, end = 4.dp)).heightIn(min = 48.dp), verticalAlignment = if (one) Alignment.CenterVertically else Alignment.Top) {
            glyph?.let { Icon(it, colors.quiet, Modifier.padding(end = 10.dp), 20.dp) }
            Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                if (value.isEmpty()) Label(hint, Modifier.clearAndSetSemantics { }, size, colors.quiet, weight, if (one) 1 else 3, height = size * 1.4f)
                inner()
            }
            end()
        }
    }
}

/** A line with a switch. */
@Composable
fun Toggle(title: String, detail: String = "", on: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    val at by animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "toggle")
    Row(Modifier.fillMaxWidth().background(colors.card).toggleable(on, enabled, Role.Switch, onValueChange = change).alpha(if (enabled) 1f else .5f).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Label(title, size = 16, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, colors.quiet)
        }
        val (off, ground, edge) = Triple(colors.field, colors.accent, colors.line)
        Spacer(Modifier.size(width = 46.dp, height = 28.dp).drawBehind {
            val round = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
            drawRoundRect(lerp(off, ground, at), cornerRadius = round)
            if (at < 1f) drawRoundRect(edge, cornerRadius = round, style = Stroke(1.5.dp.toPx()), alpha = 1f - at)
            drawCircle(Color.White, 10.dp.toPx(), Offset(14.dp.toPx() + at * 18.dp.toPx(), size.height / 2))
        })
    }
}

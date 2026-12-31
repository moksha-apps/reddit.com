package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

val BarHeight = 56.dp
val TabsHeight = 44.dp

/** The bars slide away while the reader moves down a list, and return as soon as they move up. */
@Stable
class Bars : NestedScrollConnection {
    /** 0 is shown and 1 is hidden. Read it only while drawing. */
    val hidden = Animatable(0f)
    private var shift by mutableFloatStateOf(0f)
    val level get() = shift
    var travel = 1f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) shift = (shift - consumed.y / travel).coerceIn(0f, 1f)
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (shift > 0f && shift < 1f) {
            hidden.snapTo(shift)
            hidden.animateTo(if (shift > .5f) 1f else 0f, Motion.settle(), -available.y / travel) { shift = value }
        }
        return Velocity.Zero
    }

    /** Nothing of a bar shows anymore, so nothing in it may be used either. */
    val away get() = shift >= 1f

    fun show() { shift = 0f }
}

/** The bar at the bottom, or the rail at the side when the screen is wide. */
@Composable
fun BottomBar(app: App, live: Live?, modifier: Modifier, rail: Boolean = false) {
    val edge = colors.line
    val spot = remember { Animatable(app.visits.tab.ordinal.toFloat()) }
    LaunchedEffect(app.visits.tab) { spot.animateTo(app.visits.tab.ordinal.toFloat(), Motion.quick()) }
    val mark = colors.accent
    val place = @Composable { tab: Tab, box: Modifier ->
        val chosen = app.visits.tab == tab
        val count = if (tab == Tab.INBOX) live?.inbox?.count ?: 0 else 0
        val tint = if (chosen) colors.accent else colors.quiet
        Column(box.clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { app.choose(tab) }.clearAndSetSemantics {
            selected = chosen; role = Role.Tab; contentDescription = tab.label + if (count > 0) ", $count unread" else ""; onClick { app.choose(tab); true }
        }, Arrangement.Center, Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                if (chosen) Icon(tab.fill, tint.copy(alpha = .14f), size = 23.dp)
                Icon(tab.line, tint, size = 23.dp)
                if (count > 0) Box(Modifier.offset(11.dp, (-8).dp).defaultMinSize(16.dp, 16.dp).background(colors.danger, if (colors.square) colors.button else CircleShape).padding(horizontal = 4.dp), Alignment.Center) {
                    Label(if (count > 99) "99+" else count.toString(), size = 11, color = colors.onDanger, weight = FontWeight.Bold, lines = 1)
                }
            }
            Label(tab.label, Modifier.padding(top = 2.dp), if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) 8 else 11, tint, if (chosen) FontWeight.Bold else FontWeight.Medium, 1, height = 14f)
        }
    }
    if (rail) Column(modifier.fillMaxHeight().background(colors.page).drawBehind { drawRect(edge, Offset(size.width - 1f, 0f), size.copy(width = 1f)) }
        .systemBarsPadding().width(80.dp).selectableGroup().drawBehind {
            val (step, tall) = 68.dp.toPx() to 60.dp.toPx()
            drawRect(mark, Offset(0f, size.height / 2 + (spot.value - 2.5f) * step + (step - tall) / 2), androidx.compose.ui.geometry.Size(2.dp.toPx(), tall))
        }, Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        for (tab in Tab.entries) place(tab, Modifier.fillMaxWidth().height(60.dp))
    } else Row(modifier.fillMaxWidth().background(colors.page).drawBehind { drawRect(edge, size = size.copy(height = 1f)) }
        .navigationBarsPadding().height(BarHeight).drawBehind {
            // One line marks the open tab, and glides to the next one.
            val step = size.width / Tab.entries.size
            drawRect(mark, Offset(spot.value * step, 0f), androidx.compose.ui.geometry.Size(step, 2.dp.toPx()))
        }.selectableGroup()) {
        for (tab in Tab.entries) place(tab, Modifier.weight(1f).fillMaxHeight())
    }
}

/** A page's own bar, with Back. */
@Composable
fun TopBar(app: App, title: String, close: Boolean = false, end: @Composable RowScope.() -> Unit = {}) =
    Box(Modifier.fillMaxWidth().background(colors.bar).ruled().statusBarsPadding()) { Crown(app, title, close, end = end) }

/** The row of a page's bar on its own, for a bar that slides away. */
@Composable
fun Crown(app: App, title: String, close: Boolean = false, sub: String = "", lead: (@Composable () -> Unit)? = null, end: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (lead != null) lead() else Tap(if (close) Icons.Close else Icons.Back, if (close) "Close" else "Back") { app.back() }
        Column(Modifier.padding(start = 4.dp).weight(1f)) {
            Fitted(title, Modifier.semantics { heading() }, 18, 11)
            // A second line does not fit the bar when the text is large.
            if (sub.isNotEmpty() && androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.3f) Label(sub, size = 12, color = colors.quiet, lines = 1)
        }
        end()
    }

/** A picture of a person or a community: round for people, a rounded square for communities. Without one it shows the first letter of [name]. */
@Composable
fun Avatar(url: String, size: Dp, modifier: Modifier = Modifier, name: String = "", square: Boolean = false) {
    val shape = if (square) if (colors.square) RoundedCornerShape(3.dp) else RoundedCornerShape((size.value * .22f).dp) else CircleShape
    if (url.isNotEmpty()) Picture(url, with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }, modifier.size(size), shape)
    else Box(modifier.size(size).background(colors.field, shape).clearAndSetSemantics { }, Alignment.Center) {
        Label(name.removePrefix("r/").removePrefix("u/").take(1).uppercase(), size = (size.value * .5f / androidx.compose.ui.platform.LocalDensity.current.fontScale).toInt().coerceAtLeast(5), color = colors.strong, weight = FontWeight.Bold, lines = 1)
    }
}

/** The message above the bottom bar, with at most one next step. */
@Composable
fun ToastHost(app: App) {
    var last by remember { mutableStateOf<Toast?>(null) }
    val shown = remember { Animatable(0f) }
    val current = app.toast
    LaunchedEffect(current) {
        if (current != null) {
            last = current
            shown.animateTo(1f, Motion.rise())
            // Under a sheet or a question it can't be read or pressed, so its time waits.
            var left = if (current.action == null) 12 else 24
            while (left > 0) { delay(250); if (!app.busy) left-- }
            app.quiet(current)
        } else {
            shown.animateTo(0f, Motion.fall())
            last = null
        }
    }
    val toast = last ?: return
    val here by come(app.toast === last) { shown.value }
    Box(Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(bottom = BarHeight + 12.dp, start = 12.dp, end = 12.dp), Alignment.BottomCenter) {
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().leaves { !here || app.busy }.graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * 24.dp.toPx() }
            .clip(colors.box).background(colors.toast).pointerInput(Unit) { detectTapGestures { } }.semantics { liveRegion = LiveRegionMode.Polite }
            .heightIn(min = 48.dp).padding(start = 16.dp, end = if (toast.action == null) 16.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            toast.glyph?.let { Icon(it, colors.onToast, Modifier.padding(end = 12.dp), 20.dp) }
            Label(toast.text, Modifier.weight(1f).padding(vertical = 13.dp), 15, colors.onToast, height = 21f)
            toast.action?.let { action -> TextButton(action, color = colors.onToastAction) {
                // The message is still drawn while it fades, but its time is over.
                if (app.toast === toast) { app.quiet(toast); toast.run() }
            } }
        }
    }
}

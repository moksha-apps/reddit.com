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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

val BarHeight = 56.dp
val TabsHeight = 48.dp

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
            hidden.animateTo(if (shift > .5f) 1f else 0f, Motion.quick()) { shift = value }
        }
        return Velocity.Zero
    }

    fun show() { shift = 0f }
}

/** The bar at the bottom, or the rail at the side when the screen is wide. */
@Composable
fun BottomBar(app: App, live: Live?, modifier: Modifier, rail: Boolean = false) {
    val edge = colors.line
    val place = @Composable { tab: Tab, box: Modifier ->
        val chosen = app.visits.tab == tab
        val count = if (tab == Tab.INBOX) live?.inbox?.count ?: 0 else 0
        Column(box.clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { app.choose(tab) }.clearAndSetSemantics {
            selected = chosen; role = Role.Tab; contentDescription = tab.label + if (count > 0) ", $count unread" else ""; onClick { app.choose(tab); true }
        }, Arrangement.Center, Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                if (tab.make == null) {
                    val gold = Brush.verticalGradient(0f to Color(0xFFF7D98C), .48f to Color(0xFFE8BA5C), 1f to Color(0xFFD29A3C))
                    Box(Modifier.size(width = 44.dp, height = 30.dp).clip(RoundedCornerShape(3.dp)).background(gold)
                        .border(1.dp, Color(0xFFC99636), RoundedCornerShape(3.dp)), Alignment.Center) { Icon(tab.line, Color(0xFF2A1406), size = 20.dp) }
                } else Icon(if (chosen) tab.fill else tab.line, if (chosen) colors.accent else colors.quiet)
                if (count > 0) Box(Modifier.offset(11.dp, (-8).dp).defaultMinSize(16.dp, 16.dp).background(colors.danger, CircleShape).padding(horizontal = 4.dp), Alignment.Center) {
                    Label(if (count > 99) "99+" else count.toString(), size = 11, color = Color.White, weight = FontWeight.Bold, lines = 1)
                }
            }
            if (tab.make != null) Label(tab.label, Modifier.padding(top = 2.dp), 11, if (chosen) colors.text else colors.quiet, if (chosen) FontWeight.Bold else FontWeight.Medium, 1, height = 14f)
        }
    }
    if (rail) Column(modifier.fillMaxHeight().background(colors.page).drawBehind { drawRect(edge, Offset(size.width - 1f, 0f), size.copy(width = 1f)) }
        .systemBarsPadding().width(80.dp).selectableGroup(), Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        for (tab in Tab.entries) place(tab, Modifier.fillMaxWidth().height(60.dp))
    } else Row(modifier.fillMaxWidth().background(colors.page).drawBehind { drawRect(edge, size = size.copy(height = 1f)) }
        .navigationBarsPadding().height(BarHeight).selectableGroup()) {
        for (tab in Tab.entries) place(tab, Modifier.weight(1f).fillMaxHeight())
    }
}

/** A page's own bar, with Back. */
@Composable
fun TopBar(app: App, title: String, close: Boolean = false, end: @Composable RowScope.() -> Unit = {}) =
    Box(Modifier.fillMaxWidth().background(colors.page).statusBarsPadding()) { Crown(app, title, close, end) }

/** The row of a page's bar on its own, for a bar that slides away. */
@Composable
fun Crown(app: App, title: String, close: Boolean = false, end: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().height(BarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tap(if (close) Icons.Close else Icons.Back, if (close) "Close" else "Back") { app.back() }
        Label(title, Modifier.padding(start = 8.dp).weight(1f).semantics { heading() }, 20, colors.text, FontWeight.Bold, 1)
        end()
    }

/** A round picture of a person or a community. Without one it shows the first letter of [name]. */
@Composable
fun Avatar(url: String, size: Dp, modifier: Modifier = Modifier, name: String = "") {
    if (url.isNotEmpty()) Picture(url, with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }, modifier.size(size), CircleShape)
    else Box(modifier.size(size).background(colors.field, CircleShape).clearAndSetSemantics { }, Alignment.Center) {
        Label(name.removePrefix("r/").removePrefix("u/").take(1).uppercase(), size = (size.value * .5f).toInt().coerceAtLeast(8), color = colors.strong, weight = FontWeight.Bold, lines = 1)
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
            delay(if (current.action == null) 3_000 else 6_000)
            app.quiet(current)
        } else {
            shown.animateTo(0f, Motion.fall())
            last = null
        }
    }
    val toast = last ?: return
    Box(Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(bottom = BarHeight + 12.dp, start = 24.dp, end = 24.dp), Alignment.BottomCenter) {
        Column(Modifier.widthIn(max = 340.dp).width(IntrinsicSize.Max).graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * 40.dp.toPx() }
            .clip(RoundedCornerShape(18.dp)).background(colors.text).pointerInput(Unit) { detectTapGestures { } }.semantics { liveRegion = LiveRegionMode.Polite }.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                toast.glyph?.let { Icon(it, colors.page, Modifier.padding(end = 10.dp), 20.dp) }
                Label(toast.text, Modifier.weight(1f, false), 15, colors.page, FontWeight.Medium)
            }
            toast.action?.let { action ->
                Box(Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 36.dp).clip(RoundedCornerShape(10.dp)).background(colors.page.copy(alpha = .16f))
                    .clickable(role = Role.Button) { app.quiet(toast); toast.run() }.padding(horizontal = 24.dp), Alignment.Center) {
                    Label(action, size = 15, color = colors.page, weight = FontWeight.Bold, lines = 1)
                }
            }
        }
    }
}

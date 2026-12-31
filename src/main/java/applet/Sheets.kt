package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * While something is [gone], such as a page that slides away or lies under another one, nothing in it can be used. It takes
 * no touches, no key presses and no focus, gives up the focus it had, and a screen reader doesn't find it.
 *
 * It takes every touch inside its bounds away from whatever lies below, also when nothing is [gone]. So it belongs on what is
 * there to be touched, never on a wrapper that fills the screen above the pages while it is empty. What is kept a long way off
 * needs no guard against [touches].
 */
@Composable
fun Modifier.leaves(touches: Boolean = true, gone: () -> Boolean): Modifier {
    val now by rememberUpdatedState(gone)
    val out by remember { derivedStateOf { now() } }
    val focus = LocalFocusManager.current
    val inside = remember { booleanArrayOf(false) }
    LaunchedEffect(out) { if (out && inside[0]) focus.clearFocus() }
    return then(if (out) Modifier.clearAndSetSemantics { } else Modifier)
        .onFocusChanged { inside[0] = it.hasFocus }
        .focusProperties { onEnter = { if (now()) cancelFocusChange() } }.focusGroup()
        .onPreviewKeyEvent { now() && it.key in PRESSES }
        .then(if (touches) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { val event = awaitPointerEvent(PointerEventPass.Initial); if (now()) event.changes.forEach { it.consume() } } } } else Modifier)
}

/** The keys that press what has the focus. */
private val PRESSES = setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter)

/** Counts something that is drawn over the pages, until it has left. */
@Composable
fun Layer(app: App) = DisposableEffect(Unit) { app.layers++; onDispose { app.layers-- } }

/**
 * Whether what moves in can be used: from when half of it is there until it is closed. A finger that pulls it back down does not
 * take that away, since the same finger still holds it.
 */
@Composable
fun come(wanted: Boolean, open: () -> Float): State<Boolean> {
    val here = remember(wanted) { mutableStateOf(false) }
    LaunchedEffect(wanted) { if (wanted) { snapshotFlow { open() >= HALF }.first { it }; here.value = true } }
    return here
}

/** What the panel at the bottom shows. A [long] one has a list that scrolls by itself. */
class Sheet(val long: Boolean, val draw: @Composable ColumnScope.() -> Unit)

/** The panel at the bottom for menus and choices. It follows the finger, and keeps its content while it slides away. */
@Composable
fun SheetHost(app: App, shut: () -> Boolean = { false }) {
    var last by remember { mutableStateOf<Sheet?>(null) }
    val open = remember { Animatable(0f) }
    val current = app.sheet
    LaunchedEffect(current) {
        if (current != null) { last = current; open.animateTo(1f, Motion.rise()) }
        else { open.animateTo(0f, Motion.fall()); last = null }
    }
    val sheet = last ?: return
    Layer(app)
    val here by come(app.sheet != null) { open.value }
    val scope = rememberCoroutineScope()
    val height = remember { floatArrayOf(1f) }
    // Once the sheet is closed only the slide above moves it. A finger that is still down would stop that slide halfway.
    fun drag(delta: Float) { scope.launch { if (app.sheet != null) open.snapTo((open.value - delta / height[0]).coerceIn(0f, 1f)) } }
    suspend fun drop(speed: Float) {
        if (app.sheet == null) return
        if (speed > 900f || speed > -200f && open.value < .7f) app.hide()
        else open.animateTo(1f, Motion.settle(), -speed / height[0])
    }
    // A long sheet scrolls first. Once it is at its top, the same finger moves the sheet.
    val pull = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f || open.value >= 1f) return Offset.Zero
                drag(available.y)
                return Offset(0f, available.y)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                drag(available.y)
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (open.value >= 1f) return Velocity.Zero
                drop(available.y)
                return available
            }
        }
    }
    val edge = colors.edge
    Box(Modifier.fillMaxSize().leaves { !here || shut() }) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = .5f * open.value) }.pointerInput(Unit) { detectTapGestures { app.hide() } }
            .semantics { contentDescription = "Close"; onClick { app.hide(); true } })
        Column(Modifier.align(Alignment.BottomCenter).statusBarsPadding().padding(top = 24.dp).widthIn(max = 640.dp).fillMaxWidth()
            .onSizeChanged { height[0] = it.height.coerceAtLeast(1).toFloat() }.graphicsLayer { translationY = (1f - open.value * (1f - app.lean.value * .15f)) * size.height }
            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).background(colors.page).drawBehind { drawRect(edge, size = size.copy(height = 1.dp.toPx())) }.pointerInput(Unit) { detectTapGestures { } }
            .draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, onDragStopped = { drop(it) })
            .semantics { paneTitle = "Options" }.nestedScroll(pull).navigationBarsPadding().imePadding()) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 9.dp, bottom = 5.dp).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(colors.edge))
            CompositionLocalProvider(LocalGround provides colors.page) {
                Column(Modifier.weight(1f, false).then(if (sheet.long) Modifier else Modifier.verticalScroll(rememberScrollState())).padding(bottom = 18.dp)) { sheet.draw(this) }
            }
        }
    }
}

/** The box in the middle of the screen that asks before something that is not easily undone. */
@Composable
fun AskHost(app: App, shut: () -> Boolean = { false }) {
    var last by remember { mutableStateOf<Question?>(null) }
    val open = remember { Animatable(0f) }
    val current = app.question
    LaunchedEffect(current) {
        if (current != null) { last = current; open.animateTo(1f, Motion.ask()) }
        else { open.animateTo(0f, Motion.answer()); last = null }
    }
    // The guard reads [last], since one question can follow another without this box leaving.
    val question = last ?: return
    Layer(app)
    val here by come(app.question === last) { open.value }
    val shape = RoundedCornerShape(if (colors.square) 4.dp else 12.dp)
    Box(Modifier.fillMaxSize().leaves { !here || shut() }.drawBehind { drawRect(Color.Black, alpha = .5f * open.value) }.pointerInput(Unit) { detectTapGestures { app.answered() } }
        .systemBarsPadding().imePadding().padding(24.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().graphicsLayer { alpha = open.value; scaleX = .96f + .04f * open.value; scaleY = scaleX }
            .clip(shape).background(colors.page).border(1.dp, colors.edge, shape).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = question.title }
            .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp)) {
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
                Label(question.title, Modifier.semantics { heading() }, 19, colors.text, FontWeight.Bold, height = 24f)
                if (question.text.isNotEmpty()) Label(question.text, Modifier.padding(top = 8.dp), 15, colors.text, height = 22f)
                question.form?.invoke()
            }
            FlowRow(Modifier.align(Alignment.End).padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
                TextButton(question.no) { app.answered(); question.not() }
                if (question.danger) Pill(question.yes, quiet = true, ink = colors.danger, height = 46.dp) { app.answered(); question.run() }
                else Pill(question.yes, enabled = question.can(), height = 46.dp) { app.answered(); question.run() }
            }
        }
    }
}

/** One thing to do in a sheet. A [danger] one is red, and [detail] says what happens after it. */
@Composable
fun SheetRow(label: String, glyph: Glyph? = null, tint: Color = colors.text, detail: String = "", value: String = "", action: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = action).ruled().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (glyph != null) Icon(glyph, if (tint == colors.text) colors.quiet else tint, Modifier.padding(end = 14.dp), 21.dp)
        Column(Modifier.weight(1f)) {
            Label(label, size = 15, color = tint, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, colors.quiet)
        }
        if (value.isNotEmpty()) {
            Label(value, Modifier.padding(start = 12.dp, end = 4.dp), 14, colors.quiet, lines = 1)
            Icon(Icons.Right, colors.quiet, size = 18.dp)
        }
    }

/** A row in a sheet where one of several is chosen. */
@Composable
fun SheetChoice(label: String, chosen: Boolean, glyph: Glyph? = null, detail: String = "", enabled: Boolean = true, choose: () -> Unit) =
    Row(Modifier.fillMaxWidth().selectable(chosen, enabled = enabled, role = Role.RadioButton, onClick = choose).ruled().alpha(if (enabled) 1f else .5f).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        glyph?.let { Icon(it, colors.quiet, Modifier.padding(end = 14.dp), 21.dp) }
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Label(label, size = 15, weight = FontWeight.Medium)
            if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, colors.quiet)
        }
        Dot(chosen)
    }

/** A thin line under a row, drawn with it. */
@Composable
fun Modifier.ruled(color: Color = colors.line) = drawBehind { drawRect(color, Offset(0f, size.height - 1.dp.toPx()), size.copy(height = 1.dp.toPx())) }

@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier) =
    Label(text, modifier.fillMaxWidth().ruled().padding(start = 16.dp, end = 16.dp, top = 5.dp, bottom = 12.dp).semantics { heading() }, 17, colors.text, FontWeight.Bold)

@Composable
fun LookSheet(app: App) {
    SheetTitle("Theme")
    for (look in Look.entries) SheetChoice(look.label, app.appearance.look == look) { app.appearance.look = look }
}

/** Something that needs an account was tapped without one. */
@Composable
fun SignInSheet(app: App, word: String) {
    SheetTitle("Sign in to $word")
    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        Label("Voting, commenting, saving and joining need a Reddit account.", Modifier.padding(top = 14.dp, bottom = 3.dp), 15, colors.quiet, height = 22f)
        Pill("Sign in on reddit.com", Modifier.fillMaxWidth(), height = 46.dp, wide = true) { app.hide(); app.signIn() }
        Pill("Keep reading", Modifier.fillMaxWidth(), quiet = true, height = 46.dp, wide = true) { app.hide() }
    }
}

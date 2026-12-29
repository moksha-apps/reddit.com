package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What a swipe across a post or a comment does. */
enum class Swipe(val label: String, val glyph: Glyph) {
    UPVOTE("Upvote", Icons.VoteUp), DOWNVOTE("Downvote", Icons.VoteDown), SAVE("Save", Icons.Bookmark), REPLY("Reply", Icons.Reply), OFF("Nothing", Icons.Close)
}

/** What a swipe does to [id], and that it leads to Reddit when only Reddit's own page can do it. */
private fun Swipe.said(id: String, held: Held) = when (this) {
    Swipe.UPVOTE -> if (id.startsWith("t3_")) label else "$label on Reddit"
    Swipe.DOWNVOTE -> "$label on Reddit"
    Swipe.SAVE -> if (held.saved) "Remove from saved on Reddit" else "$label on Reddit"
    else -> label
}

/** Where a swipe began. Letting go does something only if it is still the same there. */
private class Began(val page: Screen, val owner: String?, val right: Swipe, val left: Swipe)

/**
 * When the reader turned swipes on, a swipe to either side of [id] does what they chose for it. The row follows the finger,
 * and the ground behind it takes the action's colour once letting go would do it. A swipe that something else takes over
 * was not let go, so it does nothing.
 */
@Composable
fun Swipes(app: App, live: Live, id: String, act: (Swipe) -> Unit, content: @Composable () -> Unit) {
    val look = app.appearance
    if (!look.swipes) { content(); return }
    val shift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    val end = with(LocalDensity.current) { 76.dp.toPx() }
    var armed by remember { mutableStateOf(false) }
    // How far the finger went in this swipe, or nothing while nobody swipes. Only this counts, not where the row still stood.
    var pull by remember { mutableStateOf<Float?>(null) }
    fun near() = (pull ?: shift.value).let { if (it * shift.value < 0f) 0f else (abs(it) / end).coerceIn(0f, 1f) }
    val doing by rememberUpdatedState(act)
    val front by rememberUpdatedState(LocalFront.current)
    val right by remember { derivedStateOf { shift.value >= 0f } }
    val chosen = if (right) look.swipeRight else look.swipeLeft
    val (rest, lit) = colors.field to when (chosen) { Swipe.UPVOTE -> colors.up; Swipe.DOWNVOTE -> colors.down; else -> colors.strong }
    Box(Modifier.drawBehind { if (shift.value != 0f) drawRect(lerp(rest, lit, near().let { it * it })) }) {
        // Most rows are never swiped, so what is behind one is only made when it moves.
        val moves by remember { derivedStateOf { shift.value != 0f } }
        if (moves) Row(Modifier.matchParentSize().graphicsLayer { alpha = (abs(shift.value) / end).coerceIn(0f, 1f) }.padding(horizontal = 22.dp),
            if (right) Arrangement.Start else Arrangement.End, Alignment.CenterVertically) {
            val ink = if (armed) colors.onStrong else colors.text
            Icon(chosen.glyph, ink, Modifier.padding(end = 8.dp), 22.dp)
            Label(chosen.said(id, live.marks.of(id)), size = 14, color = ink, weight = FontWeight.Bold, lines = 1)
        }
        Box(Modifier.graphicsLayer { translationX = shift.value }.background(colors.card).pointerInput(id, app.unproven) {
            if (app.unproven) return@pointerInput
            var began: Began? = null
            var at = 0f
            // Where the row stood when it was caught on its way back.
            var caught = 0f
            fun back() {
                began = null; at = 0f; armed = false; pull = null
                scope.launch { shift.animateTo(0f, Motion.settle()) }
            }
            try {
                detectHorizontalDragGestures(
                    onDragStart = { at = 0f; caught = shift.value; pull = 0f; began = if (front) Began(app.visits.top, live.account.owner, look.swipeRight, look.swipeLeft) else null },
                    onDragEnd = {
                        val from = began
                        val far = at
                        back()
                        if (from != null && abs(far) > end && front && !app.unproven && app.live === live && app.visits.top === from.page &&
                            live.account.owner == from.owner) doing(if (far >= 0f) from.right else from.left)
                    },
                    onDragCancel = ::back,
                ) { change, by ->
                    change.consume()
                    val from = began ?: return@detectHorizontalDragGestures
                    val next = (at + by * if (abs(at) > end) .35f else 1f).coerceIn(-end * 1.8f, end * 1.8f)
                    at = if ((if (next >= 0f) from.right else from.left) == Swipe.OFF) 0f else next
                    val far = abs(at) > end
                    if (far != armed) { armed = far; if (far) touch.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
                    pull = at
                    val to = at + caught * (1f - (abs(at) / end).coerceAtMost(1f))
                    scope.launch { shift.snapTo(to) }
                }
            } finally { if (pull != null) back() }
        }) { content() }
    }
}

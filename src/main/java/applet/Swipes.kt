package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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

/**
 * When the reader turned swipes on, a swipe to either side does what they chose for it. The row follows the finger,
 * and the ground behind it takes the action's colour once letting go would do it.
 */
@Composable
fun Swipes(app: App, act: (Swipe) -> Unit, content: @Composable () -> Unit) {
    val look = app.appearance
    if (!look.swipes) { content(); return }
    val shift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    val end = with(LocalDensity.current) { 76.dp.toPx() }
    var armed by remember { mutableStateOf(false) }
    fun side(at: Float) = if (at >= 0f) look.swipeRight else look.swipeLeft
    val right by remember { derivedStateOf { shift.value >= 0f } }
    val chosen = if (right) look.swipeRight else look.swipeLeft
    val (rest, lit) = colors.field to when (chosen) { Swipe.UPVOTE -> colors.up; Swipe.DOWNVOTE -> colors.down; else -> colors.strong }
    Box(Modifier.drawBehind { if (shift.value != 0f) drawRect(lerp(rest, lit, (abs(shift.value) / end).coerceIn(0f, 1f).let { it * it })) }) {
        Row(Modifier.matchParentSize().graphicsLayer { alpha = (abs(shift.value) / end).coerceIn(0f, 1f) }.padding(horizontal = 22.dp),
            if (right) Arrangement.Start else Arrangement.End, Alignment.CenterVertically) {
            val ink = if (armed) colors.onStrong else colors.text
            Icon(chosen.glyph, ink, Modifier.padding(end = 8.dp), 22.dp)
            Label(chosen.label, size = 14, color = ink, weight = FontWeight.Bold, lines = 1)
        }
        Box(Modifier.graphicsLayer { translationX = shift.value }.background(colors.card).draggable(rememberDraggableState { by ->
            var next = shift.value + by * if (abs(shift.value) > end) .35f else 1f
            if (side(next) == Swipe.OFF) next = 0f
            val far = abs(next) > end
            if (far != armed) { armed = far; if (far) touch.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
            scope.launch { shift.snapTo(next.coerceIn(-end * 1.8f, end * 1.8f)) }
        }, Orientation.Horizontal, enabled = !app.unproven, onDragStopped = { speed ->
            val at = shift.value
            if (abs(at) > end && !app.unproven) act(side(at))
            armed = false
            launch { shift.animateTo(0f, Motion.settle(), speed.coerceIn(-2000f, 2000f)) }
        })) { content() }
    }
}

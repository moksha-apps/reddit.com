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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** When the reader turned swipes on: to the left votes up, and to the right saves or opens a reply. */
@Composable
fun Swipes(app: App, vote: () -> Unit, reply: () -> Unit, save: () -> Unit, content: @Composable () -> Unit) {
    if (!app.appearance.swipes) { content(); return }
    val shift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val (start, end) = with(LocalDensity.current) { 48.dp.toPx() to 72.dp.toPx() }
    Box(Modifier.background(colors.chip)) {
        Row(Modifier.matchParentSize().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (app.appearance.swipeSave) Icons.Bookmark else Icons.Reply, colors.onChip); Spacer(Modifier.weight(1f)); Icon(Icons.VoteUp, colors.onChip)
        }
        Box(Modifier.graphicsLayer { translationX = shift.value }.background(colors.card).draggable(rememberDraggableState { by -> scope.launch { shift.snapTo((shift.value + by * if (kotlin.math.abs(shift.value) > start) .5f else 1f).coerceIn(-end * 1.4f, end * 1.4f)) } }, Orientation.Horizontal,
            onDragStopped = { val at = shift.value; launch { shift.animateTo(0f, Motion.quick()) }; if (at < -end) vote() else if (at > end) { if (app.appearance.swipeSave) save() else reply() } })) { content() }
    }
}

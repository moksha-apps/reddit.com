package applet

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

val LocalReels = staticCompositionLocalOf<Reels?> { null }
/** The page is the one on top, so its videos may play. It comes as a state, so only what reads it is drawn again when that changes, not every row. */
val LocalFront = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(true) }
/** This part can be seen, also while a finger still moves it into place. Out of sight nothing turns, fades or loads a picture. */
val LocalSeen = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(true) }

/** Rows glide to a new place and fade when they go, and [enter] when they come. Out of sight they are just where they belong. */
@Composable
fun LazyItemScope.glides(enter: FiniteAnimationSpec<Float>? = null) =
    if (LocalSeen.current.value) Modifier.animateItem(enter, Motion.grow(), Motion.fade()) else Modifier

/** Which video of a list is in view. One plays at a time: the one that shows most, once the list has rested on it. */
class Reels {
    private val boxes = HashMap<String, LayoutCoordinates>()
    /** The videos of the whole list, in order. */
    var films: () -> List<Post> = { emptyList() }
    private var count by mutableIntStateOf(0)

    fun place(id: String, at: LayoutCoordinates) { if (boxes.put(id, at) == null) count++ }
    fun gone(id: String) { if (boxes.remove(id) != null) count-- }

    private fun share(id: String): Float = boxes[id]?.takeIf { it.isAttached && it.size.height > 0 }?.let { it.boundsInWindow().height / it.size.height } ?: 0f

    @Composable
    fun Watch(app: App, state: LazyListState) {
        val front = LocalFront.current.value && app.linked == null
        LaunchedEffect(front, state, app.appearance.plays) {
            if (!front || !app.appearance.plays) return@LaunchedEffect
            snapshotFlow { listOf(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset, count, app.playback.held, app.visits.moving, app.away || !app.front, app.sheet != null) }.collectLatest {
                val playback = app.playback
                if (playback.held || app.visits.moving || app.away || !app.front) return@collectLatest
                if (playback.current in boxes && share(playback.current) < .4f) playback.stop()
                delay(250)
                // Things may have changed while this waited.
                if (app.sheet != null || playback.held || app.visits.moving || app.away || !app.front || !app.appearance.plays || app.live?.account?.covered != false) return@collectLatest
                val best = boxes.keys.maxByOrNull(::share) ?: return@collectLatest
                if (share(best) >= .65f && best != playback.current && share(playback.current) < .65f) playback.want(best)
            }
        }
    }
}

/** Tells the list where a video is. */
@Composable
fun Modifier.reel(id: String): Modifier {
    val reels = LocalReels.current ?: return this
    DisposableEffect(id) { onDispose { reels.gone(id) } }
    return onGloballyPositioned { reels.place(id, it) }
}

@Composable
fun PlayMark(modifier: Modifier = Modifier) =
    Box(modifier.size(56.dp).background(Color.Black.copy(alpha = .6f), CircleShape), Alignment.Center) { Icon(Icons.Play, Color.White, size = 26.dp) }

fun clock(seconds: Int): String = if (seconds >= 3600) String.format(java.util.Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(java.util.Locale.US, "%d:%02d", seconds / 60, seconds % 60)

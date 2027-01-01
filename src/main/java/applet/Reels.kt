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
import computer.nirvana.moksha.sdk.PlaybackChoice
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
    private val choice = PlaybackChoice<String>(start = START, retain = KEEP)
    private var revision by mutableLongStateOf(0L)

    fun place(id: String, at: LayoutCoordinates) { if (boxes.put(id, at) == null) revision++ }
    fun gone(id: String) { if (boxes.remove(id) != null) revision++ }

    private fun share(id: String): Float = boxes[id]?.takeIf { it.isAttached && it.size.height > 0 }?.let { it.boundsInWindow().height / it.size.height } ?: 0f

    private sealed interface Position
    private enum class Pause : Position { WAIT, STOP }
    private data class Rest(val revision: Long, val first: Int, val offset: Int) : Position

    @Composable
    fun Watch(app: App, state: LazyListState) {
        val front = LocalFront.current
        LaunchedEffect(this@Reels, front, state, app.appearance.plays) {
            if (!app.appearance.plays) return@LaunchedEffect
            val playback = app.playback
            fun ready() = front.value && app.focused && !app.visits.moving && app.shows(app.visits.top) && !playback.held && app.appearance.plays
            snapshotFlow<Position> {
                if (!ready()) return@snapshotFlow Pause.WAIT
                // Register a placement change even when one card immediately replaces another.
                val version = revision
                if (boxes.isEmpty()) return@snapshotFlow Pause.WAIT
                val current = playback.current
                when {
                    current in boxes && state.layoutInfo.viewportSize.height > 0 && share(current) < KEEP -> Pause.STOP
                    state.isScrollInProgress -> Pause.WAIT
                    else -> Rest(version, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
                }
            }.collectLatest { position ->
                if (position == Pause.STOP && ready()) playback.stop()
                if (position !is Rest) return@collectLatest
                val live = app.live ?: return@collectLatest
                val proof = live.account.stand ?: return@collectLatest
                delay(250)
                if (!ready() || app.live !== live || proof != live.account.stand || state.isScrollInProgress ||
                    position.revision != revision || position.first != state.firstVisibleItemIndex ||
                    position.offset != state.firstVisibleItemScrollOffset) return@collectLatest
                val current = playback.current
                val visible = boxes.keys.filterNot { it == playback.failed }.map { it to share(it) }
                // Keep an established picture when two clips are fully visible. Preserve an explicit pause.
                val playing = visible.any { it.first == current && it.second >= START }
                val next = choice.choose(visible, { it == current }, autoplay = !playing)
                if (next != null && next != current) playback.want(next, rests = true)
            }
        }
    }

    private companion object {
        const val START = .65f
        const val KEEP = .4f
    }
}

/** Tells the list where a video is. */
@Composable
fun Modifier.reel(id: String): Modifier {
    val reels = LocalReels.current ?: return this
    DisposableEffect(reels, id) { onDispose { reels.gone(id) } }
    return onGloballyPositioned { reels.place(id, it) }
}

@Composable
fun PlayMark(modifier: Modifier = Modifier) =
    Box(modifier.size(56.dp).background(Color.Black.copy(alpha = .6f), CircleShape), Alignment.Center) { Icon(Icons.Play, Color.White, size = 26.dp) }

fun clock(seconds: Int): String = if (seconds >= 3600) String.format(java.util.Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(java.util.Locale.US, "%d:%02d", seconds / 60, seconds % 60)

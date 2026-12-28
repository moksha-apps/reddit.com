package applet

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.*
import androidx.compose.ui.util.lerp

/** Where something is on the screen, asked for when it is tapped, so that the next page can grow from there. */
class Spot {
    internal var at: LayoutCoordinates? = null
    val rect get() = at?.takeIf { it.isAttached }?.let { Rect(it.positionInWindow(), Size(it.size.width.toFloat(), it.size.height.toFloat())) } ?: Rect.Zero
}

@Composable
fun rememberSpot() = remember { Spot() }

fun Modifier.spot(spot: Spot) = onPlaced { spot.at = it }

/** This part of [page] comes out of [from] while the page opens, and goes back there with it. */
@Composable
fun Modifier.grows(app: App, page: Screen, from: Rect): Modifier {
    if (from.isEmpty) return this
    val rest = remember { arrayOfNulls<Rect>(1) }
    val visits = app.visits
    fun moves() = page === (visits.leaving ?: visits.top)
    // The page itself slides in too. That part is taken off again, so the path between the two places is straight.
    fun aside(width: Float) = (1f - visits.cover.value) * width * Motion.step
    return onGloballyPositioned { at ->
        if (moves() && (visits.cover.value == 1f || rest[0] == null))
            rest[0] = Rect(at.positionInWindow().let { it.copy(x = it.x - aside(app.pageWidth)) }, Size(at.size.width.toFloat(), at.size.height.toFloat()))
    }.graphicsLayer {
        val cover = visits.cover.value
        val own = rest[0]
        if (own == null || own.isEmpty || cover == 1f || !moves()) return@graphicsLayer
        scaleX = lerp(from.width / own.width, 1f, cover)
        scaleY = scaleX
        translationX = (from.center.x - own.center.x) * (1f - cover) - aside(app.pageWidth)
        translationY = (from.center.y - own.center.y) * (1f - cover)
    }
}

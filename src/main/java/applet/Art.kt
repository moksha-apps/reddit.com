package applet

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

private val dawn = listOf(Color(0xfff6ebe0), Color(0xffeba985), Color(0xffd8673f), Color(0xffa0322f), Color(0xff4e1430))
private val sand = listOf(Color(0xfff7f1e6), Color(0xffecc6a0), Color(0xffd9a443), Color(0xff8a3a22), Color(0xff3b2116))
private val stone = listOf(Color(0xfffbf7ef), Color(0xffe4d9c7), Color(0xffa47f70), Color(0xff5e1a14), Color(0xff231a1d))
private val ember = listOf(Color(0xfff3d58e), Color(0xffd9a443), Color(0xffb4491f), Color(0xff7a2a1e), Color(0xff45130f))
private val clay = listOf(Color(0xffe9e1d1), Color(0xffc9b79a), Color(0xff80540f), Color(0xff4a1a16), Color(0xff231a1d))

/** The small pictures over a screen that has nothing else to show. Each one stands for a kind of nothing. */
enum class Art(val ink: List<Color>) {
    /** Something could grow here. */
    BLOOM(dawn),
    /** Something didn’t load. */
    PEAK(stone),
    /** Nothing kept. */
    STILL(clay),
    /** Closed or gone. */
    STRATA(dawn),
    /** An account that Reddit stopped. */
    EMBER(ember),
    /** Nobody and nothing by that name. */
    DUNES(clay),
    /** Something to put together. */
    WEAVE(dawn),
    /** Reddit changed. */
    ORBIT(sand),
}

/** Draws [art] on a square of two hundred units. A [wide] one fills its width and is cut off below. */
@Composable
fun Artwork(art: Art, modifier: Modifier = Modifier, wide: Boolean = false) = Spacer((if (wide) modifier.clipToBounds() else modifier.size(120.dp).clip(colors.box)).drawWithCache {
    val sky = Brush.verticalGradient(art.ink.take(2))
    onDrawBehind {
        drawRect(sky)
        scale(size.width / 200f, Offset.Zero) { paint(art) }
    }
})

private fun DrawScope.paint(art: Art) {
    val ink = art.ink
    fun shape(color: Color, draw: Path.() -> Unit) = drawPath(Path().apply(draw).apply { close() }, color)
    when (art) {
        Art.BLOOM -> {
            for (petal in 0..9) rotate(petal * 36f, Offset(100f, 100f)) { drawOval(ink[1 + petal % 3], Offset(85f, 14f), Size(30f, 88f), .85f) }
            drawCircle(ink[4], 17f, Offset(100f, 100f))
        }
        Art.PEAK -> {
            drawCircle(ink[2], 18f, Offset(132f, 55f))
            shape(ink[3]) { moveTo(0f, 200f); lineTo(60f, 90f); lineTo(95f, 140f); lineTo(140f, 65f); lineTo(200f, 170f); lineTo(200f, 200f) }
            shape(ink[4]) { moveTo(0f, 200f); lineTo(40f, 150f); lineTo(90f, 185f); lineTo(150f, 130f); lineTo(200f, 200f) }
        }
        Art.STILL -> {
            drawRect(ink[2], Offset(0f, 135f), Size(200f, 65f))
            shape(ink[4]) {
                moveTo(75f, 140f); lineTo(75f, 95f); quadraticTo(75f, 73f, 89f, 67f); lineTo(89f, 48f)
                lineTo(111f, 48f); lineTo(111f, 67f); quadraticTo(125f, 73f, 125f, 95f); lineTo(125f, 140f)
            }
            drawCircle(ink[3], 18f, Offset(148f, 124f))
        }
        Art.STRATA, Art.EMBER -> {
            var top = 0f
            val bands = if (art == Art.STRATA) listOf(22f to 2, 14f to 4, 31f to 1, 18f to 3, 27f to 2, 16f to 4, 30f to 3, 42f to 1)
                else listOf(14f to 3, 16f to 4, 22f to 3, 15f to 3, 26f to 3, 31f to 3, 30f to 3, 27f to 0, 19f to 1)
            bands.forEach { (tall, tone) -> drawRect(ink[tone], Offset(0f, top), Size(200f, tall)); top += tall }
            drawCircle(ink[0], 38f, Offset(100f, 100f))
        }
        Art.DUNES -> {
            drawCircle(ink[0], 24f, Offset(136f, 62f), .9f)
            listOf(100f, 124f, 148f, 170f).forEachIndexed { index, top ->
                val lift = 24f - index * 3
                shape(ink[index + 1]) {
                    moveTo(0f, top); quadraticTo(33f, top - lift, 67f, top + 3); quadraticTo(100f, top + lift, 134f, top - 4)
                    quadraticTo(167f, top - lift, 201f, top + 2); lineTo(201f, 200f); lineTo(0f, 200f)
                }
            }
        }
        Art.WEAVE -> for (line in 0..8) {
            val y = line * 24f + 4
            drawPath(Path().apply { moveTo(0f, y); quadraticTo(50f, y - 14 - line % 3 * 8, 100f, y - 4); quadraticTo(150f, y + 8 + line % 3 * 8, 200f, y) }, ink[1 + line % 4], style = Stroke(6f + line % 4 * 2))
        }
        Art.ORBIT -> {
            listOf(95f, 72f, 50f).forEachIndexed { index, wide -> drawCircle(ink[index + 1], wide, Offset(96f, 104f), style = Stroke(3f - index * .5f)) }
            drawCircle(ink[3], 26f, Offset(96f, 104f))
            drawCircle(ink[4], 9f, Offset(146f, 54f))
        }
    }
}

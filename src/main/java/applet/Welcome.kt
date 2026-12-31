package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlin.math.sin

// The welcome screen's artwork and face are kept here, free of app state, so they can be drawn on their own.

/** The peach-to-orange wave banner at the top of the welcome screen, drawn natively rather than from an image. */
@Composable
fun WelcomeArt(modifier: Modifier = Modifier) {
    // Flowing wave ribbons over a peach-to-orange ground. Thin at the sides, fuller in the middle, in brick, plum,
    // near-black and orange. Geometry is built once per size and cached, so nothing is rebuilt frame to frame.
    val inks = listOf(Color(0xFFB4402C), Color(0xFF6B2340), Color(0xFF2A0E1C), Color(0xFFE9833F))
    // The base half-thickness of each ribbon, as a fraction of the gap between them, so widths vary line to line.
    val weights = listOf(.16f, .30f, .12f, .24f, .18f, .32f, .13f, .26f, .20f, .14f)
    Spacer(modifier.clipToBounds().drawWithCache {
        val w = size.width
        val h = size.height
        val ground = Brush.verticalGradient(
            0f to Color(0xFFF1CFB4), .55f to Color(0xFFEC8C50), 1f to Color(0xFFDF7329),
            startY = 0f, endY = h,
        )
        val n = weights.size
        val gap = h / (n + .5f)
        val amp = h * .055f
        val lambda = w * 1.15f
        val phase = .5f
        fun centre(x: Float, base: Float) = base + amp * sin(x / lambda * 6.2831853f + phase)
        fun taper(x: Float) = .35f + .65f * sin(x / w * 3.14159265f) // 0 at the edges, 1 at the centre
        val ribbons = ArrayList<Pair<Path, Color>>(n)
        for (i in 0 until n) {
            val base = gap * (i + .9f)
            val thick = gap * weights[i]
            val path = Path()
            var x = 0f
            var first = true
            while (x <= w) {
                val y = centre(x, base) - thick * taper(x)
                if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
                x += 8f
            }
            path.lineTo(w, centre(w, base) - thick * taper(w))
            path.lineTo(w, centre(w, base) + thick * taper(w))
            x = w
            while (x >= 0f) { path.lineTo(x, centre(x, base) + thick * taper(x)); x -= 8f }
            path.close()
            ribbons += path to inks[i % inks.size]
        }
        onDrawBehind {
            drawRect(ground)
            ribbons.forEach { drawPath(it.first, it.second) }
        }
    })
}

/** The stateless face of the welcome screen: the banner, the wordmark overline, the two-line title and the body line. */
@Composable
fun WelcomeFace(title: String, body: String, artHeight: Dp, modifier: Modifier = Modifier) =
    Column(modifier) {
        WelcomeArt(Modifier.fillMaxWidth().height(artHeight))
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label("MOKSHA  ·  REDDIT.COM", size = 11, color = colors.danger, weight = FontWeight.Medium, mono = true, spacing = 0.08.em)
            Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                Label("Reddit,", size = 32, color = colors.text, weight = FontWeight.Bold, height = 38f)
                Label(title, size = 32, color = colors.strong, weight = FontWeight.Bold, height = 38f)
            }
            Label(body, Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, 16, colors.text, height = 23f)
        }
    }

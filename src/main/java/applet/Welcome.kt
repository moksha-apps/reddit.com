package applet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
    // Parallel wavy bands, top to bottom: peach ground giving way to orange, crossed by brick, plum and near-black.
    val bands = listOf(
        Color(0xFFEFCBB0), Color(0xFFB4402C), Color(0xFFEAAE88), Color(0xFF6B2340),
        Color(0xFFEAAE88), Color(0xFF2A0E1C), Color(0xFFE9833F), Color(0xFFB4402C),
        Color(0xFFE9833F), Color(0xFF6B2340), Color(0xFFE9833F), Color(0xFF2A0E1C),
    )
    Canvas(modifier.clearAndSetSemantics { }) {
        val w = size.width
        val n = bands.size
        val step = size.height / (n - 2f)
        val amp = step * .72f
        val phase = .6f
        fun wave(x: Float) = amp * sin(x / w * 6.2831853f + phase)
        // A base coat so no rounding seam ever shows between bands.
        drawRect(bands.first())
        for (i in bands.indices) {
            val top = (i - 1) * step
            val path = Path()
            path.moveTo(0f, top + wave(0f))
            var x = 0f
            while (x <= w) { path.lineTo(x, top + wave(x)); x += 8f }
            path.lineTo(w, top + wave(w))
            path.lineTo(w, top + step + wave(w))
            x = w
            while (x >= 0f) { path.lineTo(x, top + step + wave(x)); x -= 8f }
            path.close()
            drawPath(path, bands[i])
        }
    }
}

/** The stateless face of the welcome screen: the banner, the wordmark overline, the two-line title and the body line. */
@Composable
fun WelcomeFace(body: String, artHeight: Dp, modifier: Modifier = Modifier) =
    Column(modifier) {
        WelcomeArt(Modifier.fillMaxWidth().height(artHeight))
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label("MOKSHA  ·  REDDIT.COM", size = 11, color = colors.danger, weight = FontWeight.Medium, mono = true, spacing = 0.08.em)
            Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                Label("Reddit,", size = 32, color = colors.text, weight = FontWeight.Bold, height = 38f)
                Label("Look around first", size = 32, color = colors.strong, weight = FontWeight.Bold, height = 38f)
            }
            Label(body, Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, 16, colors.text, height = 23f)
        }
    }

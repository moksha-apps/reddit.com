package applet

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import applet.android.R

// The theme's bundled fonts. Zen Maru Gothic carries reading and headings; IBM Plex Mono
// carries counts, times, code and short labels. Both are subset copies from Google Fonts,
// with their licence notices in assets/licenses. The files cover the Latin the app needs;
// the platform's own fonts fill in anything outside them.

/** Zen Maru Gothic, the rounded sans for titles and body. */
val Sans = FontFamily(
    Font(R.font.zen_maru_regular, FontWeight.Normal),
    Font(R.font.zen_maru_medium, FontWeight.Medium),
    // 600 has no cut of its own; the medium file keeps semibold from jumping to the heavy weight.
    Font(R.font.zen_maru_medium, FontWeight.SemiBold),
    Font(R.font.zen_maru_bold, FontWeight.Bold),
)

/** IBM Plex Mono Regular, for figures, times and uppercase labels. */
val Mono = FontFamily(Font(R.font.ibm_plex_mono, FontWeight.Normal))

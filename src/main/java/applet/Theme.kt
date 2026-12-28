package applet

import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/** Every colour a screen may use. A theme is one of these. */
@Immutable
class Palette(
    val dark: Boolean,
    val page: Color,
    /** A post, a sheet or a menu, which lies on the page. */
    val card: Color,
    /** A text field, and the shapes shown while something loads. */
    val field: Color,
    /** Edges, and the line that joins a conversation. */
    val line: Color,
    val text: Color,
    val quiet: Color,
    /** Headings, the brand and the main button. */
    val strong: Color,
    val onStrong: Color,
    /** The open tab, Join, focus and a vote up. */
    val accent: Color,
    val onAccent: Color,
    /** Links and a vote down. */
    val link: Color,
    val danger: Color,
    /** Gold is only ever a fill. */
    val chip: Color,
    val onChip: Color,
    val unread: Color,
)

val Light = Palette(
    dark = false, page = Color(0xfff6f7f9), card = Color(0xffffffff), field = Color(0xffe9edf2), line = Color(0xffcad1dc),
    text = Color(0xff181c22), quiet = Color(0xff505b69), strong = Color(0xff9f3100), onStrong = Color.White,
    accent = Color(0xffa63800), onAccent = Color.White, link = Color(0xff244dc0), danger = Color(0xffaf1f38),
    chip = Color(0xfff5c557), onChip = Color(0xff21160c), unread = Color(0xfffff3d6),
)

val Dark = Palette(
    dark = true, page = Color(0xff101216), card = Color(0xff191d23), field = Color(0xff262c34), line = Color(0xff39414d),
    text = Color(0xfff5f7fb), quiet = Color(0xffbcc5d1), strong = Color(0xffff9766), onStrong = Color(0xff281005),
    accent = Color(0xffff9061), onAccent = Color(0xff281005), link = Color(0xff91b5ff), danger = Color(0xffff939f),
    chip = Color(0xffffd16a), onChip = Color(0xff21160c), unread = Color(0xff30291f),
)

/** White reading surfaces, warm controls and wine headings. */
val MokshaLight = Palette(
    dark = false, page = Color(0xfffbf7ef), card = Color.White, field = Color(0xfff1e8da), line = Color(0xffcfc5c9),
    text = Color(0xff1e1419), quiet = Color(0xff65585e), strong = Color(0xff5e1a14), onStrong = Color(0xffffffff),
    accent = Color(0xff5e1a14), onAccent = Color.White, link = Color(0xff254ca3), danger = Color(0xffa0322f),
    chip = Color(0xffd9a441), onChip = Color(0xff22100c), unread = Color(0xfffff0bf),
)

private val current = staticCompositionLocalOf { MokshaLight }

val colors: Palette @Composable get() = current.current

fun Color.argb() = toArgb()

@Composable
fun Themed(palette: Palette, content: @Composable () -> Unit) =
    CompositionLocalProvider(current provides palette, LocalIndication provides Press, content = content)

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
    /** The surround behind cards, and the ground of bars and sheets. */
    val page: Color,
    /** A post, a row or a menu, which reads on its own. */
    val card: Color,
    /** A resting chip, a text field, and the shapes shown while something loads. */
    val field: Color,
    /** Edges, and the line that joins a conversation. */
    val line: Color,
    val text: Color,
    val quiet: Color,
    /** Headings keep [text]; this is the brand and the main button. */
    val strong: Color,
    val onStrong: Color,
    /** The open tab, Join, focus and a saved mark. */
    val accent: Color,
    val onAccent: Color,
    /** Links in text. */
    val link: Color,
    val danger: Color,
    /** Text or an icon on a [danger] fill, such as the unread count. */
    val onDanger: Color,
    /** Gold is only ever a fill. */
    val chip: Color,
    val onChip: Color,
    /** A selected row, and the ground a fresh message keeps. */
    val unread: Color,
    /** A vote up and a vote down, shown only once one is cast. */
    val up: Color,
    val down: Color,
)

/** Reddit Classic light: familiar neutral surfaces with a legible blue accent. */
val Light = Palette(
    dark = false, page = Color(0xfff5f5f5), card = Color(0xffffffff), field = Color(0xffeceef0), line = Color(0xffdadde0),
    text = Color(0xff191c1b), quiet = Color(0xff454746), strong = Color(0xff174ea6), onStrong = Color.White,
    accent = Color(0xff174ea6), onAccent = Color.White, link = Color(0xff1a66c9), danger = Color(0xffa02020), onDanger = Color.White,
    chip = Color(0xffe8ba5c), onChip = Color(0xff2a1406), unread = Color(0xffe6efff), up = Color(0xffae3509), down = Color(0xff5b67b0),
)

/** Reddit Classic dark: familiar neutral surfaces with a legible blue accent. */
val Dark = Palette(
    dark = true, page = Color(0xff121212), card = Color(0xff202124), field = Color(0xff2a2d31), line = Color(0xff3a3d42),
    text = Color(0xfff5f5f5), quiet = Color(0xffc4c7c5), strong = Color(0xffa8c7fa), onStrong = Color(0xff062e6f),
    accent = Color(0xffa8c7fa), onAccent = Color(0xff062e6f), link = Color(0xffa8c7fa), danger = Color(0xffffb4ab), onDanger = Color(0xff410002),
    chip = Color(0xffe8ba5c), onChip = Color(0xff2a1406), unread = Color(0xff253856), up = Color(0xffff6a3d), down = Color(0xff9aa6ff),
)

/** The warm, paper-like Moksha theme. Reading stays white; bars and sheets are cream. */
val MokshaLight = Palette(
    dark = false, page = Color(0xfffbf7ef), card = Color.White, field = Color(0xfff1e8da), line = Color(0x333c1828),
    text = Color(0xff1e1419), quiet = Color(0xff65585e), strong = Color(0xff5e1a14), onStrong = Color(0xffffffff),
    accent = Color(0xff5e1a14), onAccent = Color.White, link = Color(0xff254ca3), danger = Color(0xffa0322f), onDanger = Color.White,
    chip = Color(0xffe8ba5c), onChip = Color(0xff2a1406), unread = Color(0xfff7f1e6), up = Color(0xffa53c11), down = Color(0xff4e4a78),
)

private val current = staticCompositionLocalOf { MokshaLight }

val colors: Palette @Composable get() = current.current

fun Color.argb() = toArgb()

@Composable
fun Themed(palette: Palette, content: @Composable () -> Unit) =
    CompositionLocalProvider(current provides palette, LocalIndication provides Press, content = content)

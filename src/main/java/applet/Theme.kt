package applet

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

/** Every colour a screen may use. A theme is one of these. */
@Immutable
class Palette(
    val dark: Boolean,
    /** What lies under every screen, and shows where no row does. */
    val ground: Color,
    /** Bars, sheets and small raised boxes. */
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
    /** The ground of the bar at the top of a page. */
    val bar: Color,
    /** The ground of a control that rests on a card, such as the vote box, a chip or a search box. */
    val well: Color,
    /** The outline of a control. It is a little stronger than [line]. */
    val edge: Color,
    /** The shapes shown while something loads. */
    val fog: Color,
    /** The ground behind a cast vote. */
    val upSoft: Color,
    val downSoft: Color,
    /** The message at the foot of the screen, and what is read on it. */
    val toast: Color,
    val onToast: Color,
    val onToastAction: Color,
    /** The three stops of the one main button a screen may have, and its edge. */
    val gold: List<Color>,
    val goldEdge: Color,
    /** The corner of buttons, chips and the vote box. */
    val button: CornerBasedShape,
    /** The corner of pictures, fields and boxes. */
    val box: CornerBasedShape,
    /** Whether controls are cut square, as on paper, or fully rounded. */
    val square: Boolean,
) {
    /** The ground behind a vote that was cast. */
    fun ground(vote: Int) = if (vote > 0) upSoft else if (vote < 0) downSoft else well
    fun vote(vote: Int) = if (vote > 0) up else if (vote < 0) down else text
}

private val Gold = listOf(Color(0xfff7d98c), Color(0xffe8ba5c), Color(0xffd29a3c))
private val Round = RoundedCornerShape(50)
private val Soft = RoundedCornerShape(8.dp)
private val Square = RoundedCornerShape(3.dp)

/** Reddit Classic light: familiar neutral surfaces with a legible blue accent. */
val Light = Palette(
    dark = false, ground = Color(0xfff5f5f5), page = Color(0xfff5f5f5), card = Color(0xffffffff), field = Color(0xffeceef0), line = Color(0xffdadde0),
    text = Color(0xff191c1b), quiet = Color(0xff454746), strong = Color(0xff174ea6), onStrong = Color.White,
    accent = Color(0xff174ea6), onAccent = Color.White, link = Color(0xff1a66c9), danger = Color(0xffa02020), onDanger = Color.White,
    chip = Color(0xffe8ba5c), onChip = Color(0xff2a1406), unread = Color(0xffe6efff), up = Color(0xffae3509), down = Color(0xff5b67b0),
    bar = Color.White, well = Color(0xffeceef0), edge = Color(0xffc9cdd1), fog = Color(0xffe3e6e8), upSoft = Color(0xffffe6dc), downSoft = Color(0xffe6e8fb),
    toast = Color(0xff202124), onToast = Color.White, onToastAction = Color(0xffa8c7fa), gold = Gold, goldEdge = Color(0xffc99636), button = Round, box = Soft, square = false,
)

/** Reddit Classic dark: familiar neutral surfaces with a legible blue accent. */
val Dark = Palette(
    dark = true, ground = Color(0xff121212), page = Color(0xff121212), card = Color(0xff202124), field = Color(0xff2a2d31), line = Color(0xff3a3d42),
    text = Color(0xfff5f5f5), quiet = Color(0xffc4c7c5), strong = Color(0xffa8c7fa), onStrong = Color(0xff062e6f),
    accent = Color(0xffa8c7fa), onAccent = Color(0xff062e6f), link = Color(0xffa8c7fa), danger = Color(0xffffb4ab), onDanger = Color(0xff410002),
    chip = Color(0xffe8ba5c), onChip = Color(0xff2a1406), unread = Color(0xff253856), up = Color(0xffff8a65), down = Color(0xff9aa6ff),
    bar = Color(0xff202124), well = Color(0xff2a2d31), edge = Color(0xff4a4e54), fog = Color(0xff2f3237), upSoft = Color(0xff4a2a1f), downSoft = Color(0xff2c3056),
    toast = Color(0xffe8eaed), onToast = Color(0xff191c1b), onToastAction = Color(0xff174ea6), gold = Gold, goldEdge = Color(0xffc99636), button = Round, box = Soft, square = false,
)

/** The warm, paper-like Moksha theme. Reading stays white; bars and sheets are cream. */
val MokshaLight = Palette(
    dark = false, ground = Color.White, page = Color(0xfffbf7ef), card = Color.White, field = Color(0xfff1e8da), line = Color(0x1f3c1828),
    text = Color(0xff1e1419), quiet = Color(0xff65585e), strong = Color(0xff5e1a14), onStrong = Color(0xffffffff),
    accent = Color(0xff5e1a14), onAccent = Color.White, link = Color(0xff254ca3), danger = Color(0xffa0322f), onDanger = Color.White,
    chip = Color(0xffe8ba5c), onChip = Color(0xff2a1406), unread = Color(0xfff7f1e6), up = Color(0xffb4491f), down = Color(0xff4e4a78),
    bar = Color.White, well = Color(0xfffbf7ef), edge = Color(0x3d3c1828), fog = Color(0xffe9e1d1), upSoft = Color(0xfffbe6d8), downSoft = Color(0xffe6e5f1),
    toast = Color(0xff22100c), onToast = Color(0xfff7f1e6), onToastAction = Color(0xffecc6a0), gold = Gold, goldEdge = Color(0xffc99636), button = Square, box = Square, square = true,
)

private val current = staticCompositionLocalOf { MokshaLight }

/** The colour a row lies on where that is not the page itself, such as a sheet. */
val LocalGround = staticCompositionLocalOf<Color?> { null }

val colors: Palette @Composable get() = current.current

fun Color.argb() = toArgb()

@Composable
fun Themed(palette: Palette, content: @Composable () -> Unit) =
    CompositionLocalProvider(current provides palette, LocalIndication provides Press, content = content)

package applet

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One icon on a 24 by 24 grid. The shape is parsed the first time it is drawn. */
class Glyph(private val data: String, val line: Float = 0f) {
    val path: Path by lazy(LazyThreadSafetyMode.NONE) { PathParser().parsePathString(data).toPath() }
}

@Composable
fun Icon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp, label: String? = null) {
    val named = if (label == null) modifier else modifier.semantics { contentDescription = label }
    Spacer(named.size(size).drawBehind {
        scale(this.size.width / 24f, this.size.height / 24f, Offset.Zero) {
            if (glyph.line > 0f) drawPath(glyph.path, tint, style = Stroke(glyph.line, cap = StrokeCap.Round, join = StrokeJoin.Round))
            else drawPath(glyph.path, tint)
        }
    })
}

/** Drawn for this applet, on one grid and with one line width. */
object Icons {
    val Menu = Glyph("M4 6 H20 M4 12 H20 M4 18 H20", 1.8f)
    val Home = Glyph("M3.5 10.6 L12 3.5 L20.5 10.6 V20 a.8 .8 0 0 1 -.8 .8 H15 V15 H9 V20.8 H4.3 a.8 .8 0 0 1 -.8 -.8 Z", 1.8f)
    val HomeFill = Glyph("M3.5 10.6 L12 3.5 L20.5 10.6 V20 a.8 .8 0 0 1 -.8 .8 H15 V15 H9 V20.8 H4.3 a.8 .8 0 0 1 -.8 -.8 Z")
    val Search = Glyph("M4.200000000000001 10.8 a6.6 6.6 0 1 0 13.2 0 a6.6 6.6 0 1 0 -13.2 0 Z M15.6 15.6 L20.6 20.6", 1.8f)
    val SearchFill = Glyph("M4.200000000000001 10.8 a6.6 6.6 0 1 0 13.2 0 a6.6 6.6 0 1 0 -13.2 0 Z M15.6 15.6 L20.6 20.6", 2.8f)
    val Bell = Glyph("M6 10 a6 6 0 0 1 12 0 c0 4.6 1.9 6.3 1.9 6.3 H4.1 S6 14.6 6 10 Z M9.8 19.4 a2.4 2.4 0 0 0 4.4 0", 1.8f)
    val BellFill = Glyph("M6 10 a6 6 0 0 1 12 0 c0 4.6 1.9 6.3 1.9 6.3 H4.1 S6 14.6 6 10 Z M9.2 18.4 h5.6 a2.9 2.9 0 0 1 -5.6 0 Z")
    val Person = Glyph("M8 8 a4 4 0 1 0 8 0 a4 4 0 1 0 -8 0 Z M4.2 20.4 c.5 -3.9 3.6 -6 7.8 -6 s7.3 2.1 7.8 6 Z", 1.8f)
    val PersonFill = Glyph("M8 8 a4 4 0 1 0 8 0 a4 4 0 1 0 -8 0 Z M4.2 20.4 c.5 -3.9 3.6 -6 7.8 -6 s7.3 2.1 7.8 6 Z")
    val VoteUp = Glyph("M12 3.4 L20.2 12 H15.6 V20.4 H8.4 V12 H3.8 Z", 1.8f)
    val VoteUpFill = Glyph("M12 3.4 L20.2 12 H15.6 V20.4 H8.4 V12 H3.8 Z")
    val VoteDown = Glyph("M12 20.6 L3.8 12 H8.4 V3.6 H15.6 V12 H20.2 Z", 1.8f)
    val VoteDownFill = Glyph("M12 20.6 L3.8 12 H8.4 V3.6 H15.6 V12 H20.2 Z")
    val Comment = Glyph("M5.6 4 H18.4 A1.8 1.8 0 0 1 20.2 5.8 V14.4 A1.8 1.8 0 0 1 18.4 16.2 H11.4 L6.8 20.2 V16.2 H5.6 A1.8 1.8 0 0 1 3.8 14.4 V5.8 A1.8 1.8 0 0 1 5.6 4 Z", 1.8f)
    val CommentFill = Glyph("M5.6 4 H18.4 A1.8 1.8 0 0 1 20.2 5.8 V14.4 A1.8 1.8 0 0 1 18.4 16.2 H11.4 L6.8 20.2 V16.2 H5.6 A1.8 1.8 0 0 1 3.8 14.4 V5.8 A1.8 1.8 0 0 1 5.6 4 Z")
    val Bookmark = Glyph("M7 3.8 H17 a1 1 0 0 1 1 1 V20.4 L12 16 L6 20.4 V4.8 a1 1 0 0 1 1 -1 Z", 1.8f)
    val BookmarkFill = Glyph("M7 3.8 H17 a1 1 0 0 1 1 1 V20.4 L12 16 L6 20.4 V4.8 a1 1 0 0 1 1 -1 Z")
    val Share = Glyph("M12 14.6 V3.8 M8 7.6 L12 3.6 L16 7.6 M5 12.6 V19 a1.2 1.2 0 0 0 1.2 1.2 H17.8 a1.2 1.2 0 0 0 1.2 -1.2 V12.6", 1.8f)
    val Dots = Glyph("M3.5 12 a1.7 1.7 0 1 0 3.4 0 a1.7 1.7 0 1 0 -3.4 0 ZM10.3 12 a1.7 1.7 0 1 0 3.4 0 a1.7 1.7 0 1 0 -3.4 0 ZM17.1 12 a1.7 1.7 0 1 0 3.4 0 a1.7 1.7 0 1 0 -3.4 0 Z")
    val Plus = Glyph("M12 4.8 V19.2 M4.8 12 H19.2", 2f)
    val Close = Glyph("M6 6 L18 18 M18 6 L6 18", 2f)
    val Back = Glyph("M20 12 H4.4 M10.6 5.6 L4.2 12 L10.6 18.4", 2f)
    val Down = Glyph("M6 9.4 L12 15.4 L18 9.4", 2f)
    val Up = Glyph("M6 14.6 L12 8.6 L18 14.6", 2f)
    val Right = Glyph("M9.4 6 L15.4 12 L9.4 18", 2f)
    val Check = Glyph("M4.8 12.6 L9.8 17.6 L19.4 7", 2.4f)
    val NextRoot = Glyph("M6 6.4 L12 12.4 L18 6.4 M6 12.6 L12 18.6 L18 12.6", 2f)
    val Play = Glyph("M8 4.8 a.9 .9 0 0 1 1.4 -.8 L20 11.2 a.9 .9 0 0 1 0 1.6 L9.4 20 a.9 .9 0 0 1 -1.4 -.8 Z")
    val Pause = Glyph("M6.6 4.6 h3.6 v14.8 h-3.6 Z M13.8 4.6 h3.6 v14.8 h-3.6 Z")
    val SoundOff = Glyph("M4 9.4 H7.4 L12 5.4 V18.6 L7.4 14.6 H4 Z M15.6 9.6 L20.4 14.4 M20.4 9.6 L15.6 14.4", 1.8f)
    val SoundOn = Glyph("M4 9.4 H7.4 L12 5.4 V18.6 L7.4 14.6 H4 Z M15.4 9 a4.4 4.4 0 0 1 0 6 M17.8 6.6 a7.8 7.8 0 0 1 0 10.8", 1.8f)
    val Captions = Glyph("M5 5.4 H19 a1.6 1.6 0 0 1 1.6 1.6 V17 a1.6 1.6 0 0 1 -1.6 1.6 H5 A1.6 1.6 0 0 1 3.4 17 V7 A1.6 1.6 0 0 1 5 5.4 Z M7 14.6 H12 M14.6 14.6 H17 M7 11 H9 M11.6 11 H17", 1.8f)
    val Settings = Glyph("M3.6 7.4 H12.4 M17.6 7.4 H20.4 M12.4 7.4 a2.6 2.6 0 1 0 5.2 0 a2.6 2.6 0 1 0 -5.2 0 Z M3.6 16.6 H6.4 M11.6 16.6 H20.4 M6.4 16.6 a2.6 2.6 0 1 0 5.2 0 a2.6 2.6 0 1 0 -5.2 0 Z", 1.8f)
    val Pin = Glyph("M9 3.8 H15 L14.4 9.6 L17.6 13 H6.4 L9.6 9.6 Z M12 13 V20.4", 1.8f)
    val Lock = Glyph("M6.4 10.8 H17.6 a.8 .8 0 0 1 .8 .8 V19.4 a.8 .8 0 0 1 -.8 .8 H6.4 a.8 .8 0 0 1 -.8 -.8 V11.6 a.8 .8 0 0 1 .8 -.8 Z M8.4 10.8 V8 a3.6 3.6 0 0 1 7.2 0 V10.8", 1.8f)
    val Edit = Glyph("M4.4 19.6 L5.4 15.4 L15.6 5.2 a1.9 1.9 0 0 1 2.7 0 L18.8 5.7 a1.9 1.9 0 0 1 0 2.7 L8.6 18.6 Z M14 6.8 L17.2 10", 1.8f)
    val Trash = Glyph("M4.6 6.8 H19.4 M9.4 6.6 V4.4 H14.6 V6.6 M6.4 6.8 L7.2 20 H16.8 L17.6 6.8 M10.2 10.6 V16.4 M13.8 10.6 V16.4", 1.8f)
    val Link = Glyph("M10.2 13.8 a4 4 0 0 0 5.7 0 L19 10.7 A4 4 0 0 0 13.3 5 L12 6.3 M13.8 10.2 a4 4 0 0 0 -5.7 0 L5 13.3 A4 4 0 0 0 10.7 19 L12 17.7", 1.8f)
    val Reload = Glyph("M19.6 12 a7.6 7.6 0 1 1 -2.4 -5.5 M19.8 3.8 V8 H15.6", 1.8f)
    val Globe = Glyph("M3.8000000000000007 12 a8.2 8.2 0 1 0 16.4 0 a8.2 8.2 0 1 0 -16.4 0 Z M3.8 12 H20.2 M12 3.8 c-4.6 4.8 -4.6 11.6 0 16.4 c4.6 -4.8 4.6 -11.6 0 -16.4", 1.8f)
    val Info = Glyph("M3.8000000000000007 12 a8.2 8.2 0 1 0 16.4 0 a8.2 8.2 0 1 0 -16.4 0 Z M12 11 V16.4 M12 7.6 V7.7", 1.8f)
    val Block = Glyph("M3.8000000000000007 12 a8.2 8.2 0 1 0 16.4 0 a8.2 8.2 0 1 0 -16.4 0 Z M6.2 6.2 L17.8 17.8", 1.8f)
    val Flag = Glyph("M5.4 20.6 V4.2 C9 2.6 12 6 18.8 4.2 V13.4 C12 15.2 9 11.8 5.4 13.4", 1.8f)
    val Photo = Glyph("M5 4.6 H19 a1.4 1.4 0 0 1 1.4 1.4 V18 a1.4 1.4 0 0 1 -1.4 1.4 H5 A1.4 1.4 0 0 1 3.6 18 V6 A1.4 1.4 0 0 1 5 4.6 Z M3.8 16.4 L9 11.4 L16.8 19.2 M13.6 15.8 L16.4 13.2 L20.2 16.8 M15.4 8.6 V8.7", 1.8f)
    val Film = Glyph("M4.8 5.4 H15 a1.2 1.2 0 0 1 1.2 1.2 V17.4 a1.2 1.2 0 0 1 -1.2 1.2 H4.8 a1.2 1.2 0 0 1 -1.2 -1.2 V6.6 a1.2 1.2 0 0 1 1.2 -1.2 Z M16.4 10.6 L20.4 7.8 V16.2 L16.4 13.4", 1.8f)
    val Text = Glyph("M5 6 H19 M5 10.4 H19 M5 14.8 H14", 1.8f)
    val Poll = Glyph("M5.4 20 V10.4 M12 20 V4 M18.6 20 V14", 2.4f)
    val Eye = Glyph("M2.8 12 C6 6.6 9 5.4 12 5.4 s6 1.2 9.2 6.6 C18 17.4 15 18.6 12 18.6 S6 17.4 2.8 12 Z M9.2 12 a2.8 2.8 0 1 0 5.6 0 a2.8 2.8 0 1 0 -5.6 0 Z", 1.8f)
    val EyeOff = Glyph("M4 4 L20 20 M9.2 6 C14 4.4 18 6.6 21.2 12 a17 17 0 0 1 -2.6 3.4 M6.2 7.4 A17 17 0 0 0 2.8 12 C6.8 18.8 11.6 19.8 16.2 17.4", 1.8f)
    val Sort = Glyph("M7.4 5 V19 M3.8 15.4 L7.4 19 L11 15.4 M16.6 19 V5 M13 8.6 L16.6 5 L20.2 8.6", 1.8f)
    val Sun = Glyph("M8 12 a4 4 0 1 0 8 0 a4 4 0 1 0 -8 0 Z M12 3 V5 M12 19 V21 M3 12 H5 M19 12 H21 M5.6 5.6 L7 7 M17 17 L18.4 18.4 M18.4 5.6 L17 7 M7 17 L5.6 18.4", 1.8f)
    val Star = Glyph("M12 3.6 L14.6 9 L20.4 9.8 L16.2 13.9 L17.2 19.8 L12 17 L6.8 19.8 L7.8 13.9 L3.6 9.8 L9.4 9 Z", 1.8f)
    val StarFill = Glyph("M12 3.6 L14.6 9 L20.4 9.8 L16.2 13.9 L17.2 19.8 L12 17 L6.8 19.8 L7.8 13.9 L3.6 9.8 L9.4 9 Z")
    val Clock = Glyph("M3.8000000000000007 12 a8.2 8.2 0 1 0 16.4 0 a8.2 8.2 0 1 0 -16.4 0 Z M12 7.4 V12.2 L15.4 14.2", 1.8f)
    val Communities = Glyph("M5.6 9 a3.4 3.4 0 1 0 6.8 0 a3.4 3.4 0 1 0 -6.8 0 Z M2.8 19.4 c.4 -3.4 2.9 -5.2 6.2 -5.2 s5.8 1.8 6.2 5.2 M15.6 5.8 a3.3 3.3 0 0 1 0 6.4 M17.4 14.6 c2.2 .6 3.6 2.2 3.9 4.8", 1.8f)
    val Chat = Glyph("M12 4 c4.8 0 8.4 3.2 8.4 7.4 S16.8 18.8 12 18.8 c-1 0 -2 -.2 -2.9 -.4 L4.6 20.2 L5.8 16.4 A7 7 0 0 1 3.6 11.4 C3.6 7.2 7.2 4 12 4 Z", 1.8f)
    val Mail = Glyph("M4.6 5.6 H19.4 a1 1 0 0 1 1 1 V17.4 a1 1 0 0 1 -1 1 H4.6 a1 1 0 0 1 -1 -1 V6.6 a1 1 0 0 1 1 -1 Z M4 7 L12 13 L20 7", 1.8f)
    val Reply = Glyph("M9.6 6 L4 11.4 L9.6 16.8 M4.4 11.4 H14 a6 6 0 0 1 6 6 V18.6", 1.8f)
    val Copy = Glyph("M8.6 8.6 H19 a1 1 0 0 1 1 1 V19 a1 1 0 0 1 -1 1 H9.6 a1 1 0 0 1 -1 -1 Z M15.4 8.4 V5 a1 1 0 0 0 -1 -1 H5 a1 1 0 0 0 -1 1 V14.4 a1 1 0 0 0 1 1 H8.4", 1.8f)
    val Tag = Glyph("M4 11.6 V5 a1 1 0 0 1 1 -1 H11.6 L20 12.4 a1 1 0 0 1 0 1.4 L13.8 20 a1 1 0 0 1 -1.4 0 Z M8.2 8.2 V8.3", 1.8f)
    val Folder = Glyph("M3.8 6.4 a1 1 0 0 1 1 -1 H9.4 L11.6 7.8 H19.2 a1 1 0 0 1 1 1 V17.8 a1 1 0 0 1 -1 1 H4.8 a1 1 0 0 1 -1 -1 Z", 1.8f)
    val Leave = Glyph("M13.6 4.4 H6 a1 1 0 0 0 -1 1 V18.6 a1 1 0 0 0 1 1 H13.6 M10 12 H20 M16.4 8.2 L20.2 12 L16.4 15.8", 1.8f)
    val Card = Glyph("M4.6 4.6 H19.4 V13.4 H4.6 Z M4.6 17.6 H19.4", 1.8f)
    val Cross = Glyph("M4 7 H8 L16 17 H20 M4 17 H8 L10.4 14 M13.6 10 L16 7 H20 M17.6 4.6 L20 7 L17.6 9.4 M17.6 14.6 L20 17 L17.6 19.4", 1.8f)
}

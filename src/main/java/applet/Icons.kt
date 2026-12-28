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
    val Handle = Glyph("M4 9h16M4 15h16", 1.8f)
    val Menu = Glyph("M4 7h16M4 12h16M4 17h16", 1.8f)
    val Home = Glyph("M4 11l8-7 8 7v8.5a1 1 0 0 1-1 1h-4.5V14h-5v6.5H5a1 1 0 0 1-1-1z", 1.8f)
    val Search = Glyph("M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0M20 20l-4.2-4.2", 1.8f)
    val Bell = Glyph("M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15zM10 20.5h4", 1.8f)
    val BellOff = Glyph("M6 16.5V11c0-1.3.4-2.4 1-3.4M9.5 5.5A6 6 0 0 1 18 11v4M4.5 18H17M10 20.5h4M4 4l16 16", 1.8f)
    val Person = Glyph("M8.2 8a3.8 3.8 0 1 0 7.6 0a3.8 3.8 0 1 0 -7.6 0M4.5 20c.7-4 3.5-6 7.5-6s6.8 2 7.5 6", 1.8f)
    val PersonOff = Glyph("M6.4 8a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0M3.5 19.5c.6-3.8 3-5.5 6.5-5.5 1.5 0 2.8.3 3.9 1M16 15l4 4M20 15l-4 4", 1.8f)
    val VoteUp = Glyph("M12 4l7 8h-4v7.5H9V12H5z", 1.8f)
    val VoteDown = Glyph("M12 20l7-8h-4V4.5H9V12H5z", 1.8f)
    val Comment = Glyph("M4 5h16v11.5h-8L7.5 20v-3.5H4z", 1.8f)
    val Bookmark = Glyph("M6.5 4.5h11V20L12 16l-5.5 4z", 1.8f)
    val Share = Glyph("M12 15V4M8 8l4-4 4 4M5 12v6.5A1.5 1.5 0 0 0 6.5 20h11a1.5 1.5 0 0 0 1.5-1.5V12", 1.8f)
    val Plus = Glyph("M12 5v14M5 12h14", 1.8f)
    val Minus = Glyph("M5 12h14", 1.8f)
    val Close = Glyph("M6 6l12 12M18 6 6 18", 1.8f)
    val Back = Glyph("M19 12H5M11 6l-6 6 6 6", 1.8f)
    val Down = Glyph("m6 9 6 6 6-6", 1.8f)
    val Up = Glyph("m6 15 6-6 6 6", 1.8f)
    val Right = Glyph("m9 6 6 6-6 6", 1.8f)
    val Check = Glyph("m5 12.5 4.5 4.5L19 7.5", 1.8f)
    val Explore = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M15 9l-1.7 4.3L9 15l1.7-4.3z", 1.8f)
    val SoundOff = Glyph("M4 10v4h3.5L12 18V6L7.5 10zM15.5 10l4 4M19.5 10l-4 4", 1.8f)
    val SoundOn = Glyph("M4 10v4h3.5L12 18V6L7.5 10zM15 9.5a4 4 0 0 1 0 5M17.5 7a7.5 7.5 0 0 1 0 10", 1.8f)
    val Captions = Glyph("M4 6h16v12H4zM10.5 10.5a2 2 0 1 0 0 3M17 10.5a2 2 0 1 0 0 3", 1.8f)
    val Settings = Glyph("M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0M12 3.5v3M12 17.5v3M3.5 12h3M17.5 12h3M6 6l2.1 2.1M15.9 15.9 18 18M6 18l2.1-2.1M15.9 8.1 18 6", 1.8f)
    val Sliders = Glyph("M4 7h9M17 7h3M4 17h3M11 17h9M13 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M7 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", 1.8f)
    val Filter = Glyph("M4 7h16M7 12h10M10 17h4", 1.8f)
    val Pin = Glyph("M9 4h6l-1 6 3 3H7l3-3zM12 13v7", 1.8f)
    val Lock = Glyph("M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3", 1.8f)
    val Unlock = Glyph("M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 6.8-1.2", 1.8f)
    val Edit = Glyph("M4 20l1-4L16.5 4.5l3 3L8 19zM14 7l3 3", 1.8f)
    val Trash = Glyph("M5 7h14M9.5 7V4.5h5V7M7 7l.8 13h8.4L17 7M10.5 10.5v6M13.5 10.5v6", 1.8f)
    val Link = Glyph("M10 14a4 4 0 0 0 5.7 0l3-3A4 4 0 0 0 13 5.3l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3A4 4 0 0 0 11 18.7l1-1", 1.8f)
    val Reload = Glyph("M19 9a7.5 7.5 0 1 0 .5 5M19.5 4.5V9H15", 1.8f)
    val Globe = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M4 12h16M12 4c-5 5-5 11 0 16M12 4c5 5 5 11 0 16", 1.8f)
    val Info = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 11v5M12 8v.01", 1.8f)
    val Help = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M9.7 9.7a2.3 2.3 0 1 1 3.3 2.2c-.7.4-1 .8-1 1.6M12 16v.01", 1.8f)
    val Warn = Glyph("M12 4.5 21 19.5H3zM12 10v4.5M12 17v.01", 1.8f)
    val Block = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M6.5 6.5l11 11", 1.8f)
    val Flag = Glyph("M6 21V4.5h11l-2 4 2 4H6", 1.8f)
    val Photo = Glyph("M4 5h16v14H4zM4 16l5-5 4 4 2-2 5 4M14.3 9a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0 -2.4 0", 1.8f)
    val Camera = Glyph("M4 8h3.5L9 5.5h6L16.5 8H20v11H4zM8.7 13a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0 -6.6 0", 1.8f)
    val Film = Glyph("M4 6.5h11v11H4zM15 11l5-3v8l-5-3z", 1.8f)
    val Letter = Glyph("M5 6h14M12 6v13M9 19h6", 1.8f)
    val Text = Glyph("M6 3.5h8l4 4v13H6zM14 3.5v4h4M9 12h6M9 15.5h4", 1.8f)
    val Poll = Glyph("M5 5v14M5 7.5h9v3H5zM5 13.5h14v3H5z", 1.8f)
    val Eye = Glyph("M3 12c2.5-4.5 5.5-6.5 9-6.5s6.5 2 9 6.5c-2.5 4.5-5.5 6.5-9 6.5S5.5 16.5 3 12zM9.4 12a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0 -5.2 0", 1.8f)
    val EyeOff = Glyph("M9.5 5.9A9 9 0 0 1 12 5.5c3.5 0 6.5 2 9 6.5a17 17 0 0 1-2.6 3.5M6 7.5A16 16 0 0 0 3 12c2.5 4.5 5.5 6.5 9 6.5 1.5 0 2.9-.4 4.2-1.1M4 4l16 16", 1.8f)
    val Sort = Glyph("M7 5v14M4 16l3 3 3-3M13 7h7M13 12h5M13 17h3", 1.8f)
    val Moon = Glyph("M19.5 14A8 8 0 0 1 10 4.5a8 8 0 1 0 9.5 9.5z", 1.8f)
    val Star = Glyph("m12 3.8 2.5 5.1 5.6.8-4 4 .9 5.6-5-2.7-5 2.7.9-5.6-4-4 5.6-.8z", 1.8f)
    val Clock = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 7.5V12l3 2", 1.8f)
    val Communities = Glyph("M5.7 8.5a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0 -6.6 0M3 19.5c.5-3.7 2.7-5.5 6-5.5s5.5 1.8 6 5.5M15.5 5.5a3.3 3.3 0 0 1 0 6M17.5 14.3c2 .7 3.2 2.5 3.5 5.2", 1.8f)
    val Chat = Glyph("M4 5h12v9H9l-3 3v-3H4zM18.5 9H20v9h-2v2.5L15 18h-4.5", 1.8f)
    val Mail = Glyph("M4 6.5h16v11.5H4zM4 7l8 6 8-6", 1.8f)
    val Reply = Glyph("M10 7 4.5 12l5.5 5v-3.2c5 0 7.5 1.2 9.5 4.2 0-6-3.5-9-9.5-9z", 1.8f)
    val Send = Glyph("M4 12 20 4.5 15 20l-3.5-6.5zM11.5 13.5 20 4.5", 1.8f)
    val Copy = Glyph("M9.5 8h9A1.5 1.5 0 0 1 20 9.5v9a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 8 18.5v-9A1.5 1.5 0 0 1 9.5 8zM16 8V5.5A1.5 1.5 0 0 0 14.5 4h-9A1.5 1.5 0 0 0 4 5.5v9A1.5 1.5 0 0 0 5.5 16H8", 1.8f)
    val Tag = Glyph("M4 4.5h7.5L20 13l-7 7-8.5-8.5zM8 8h.01", 1.8f)
    val Folder = Glyph("M3.5 7.5A1.5 1.5 0 0 1 5 6h4l2 2h8a1.5 1.5 0 0 1 1.5 1.5v8A1.5 1.5 0 0 1 19 19H5a1.5 1.5 0 0 1-1.5-1.5z", 1.8f)
    val Leave = Glyph("M14 5H5v14h9M10 12h10M17 9l3 3-3 3", 1.8f)
    val Card = Glyph("M4 5h16v14H4zM4 14h16", 1.8f)
    val Rows = Glyph("M8.5 6H20M8.5 12H20M8.5 18H20M4 6h.01M4 12h.01M4 18h.01", 1.8f)
    val Lines = Glyph("M4 7h16M4 12h16M4 17h16", 1.8f)
    val Grid = Glyph("M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z", 1.8f)
    val Cross = Glyph("M5 11V8.5A1.5 1.5 0 0 1 6.5 7H18M15 4l3 3-3 3M19 13v2.5a1.5 1.5 0 0 1-1.5 1.5H6M9 20l-3-3 3-3", 1.8f)
    val Shield = Glyph("M12 3.5l7 2.5v5.5c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9V6z", 1.8f)
    val News = Glyph("M4 5h13v14H5.5A1.5 1.5 0 0 1 4 17.5zM17 9h3v8.5a1.5 1.5 0 0 1-3 0M7 9h7M7 12.5h7M7 16h4", 1.8f)
    val Trend = Glyph("M4 16l5-5 4 4 7-8M15 7h5v5", 1.8f)
    val Crown = Glyph("M4 8l4 4 4-6 4 6 4-4-1.5 10.5h-13z", 1.8f)
    val Gift = Glyph("M4 9h16v4H4zM5.5 13v7h13v-7M12 9v11M12 9c-5 0-5-5-2.5-5C11 4 12 6 12 9c0-3 1-5 2.5-5C17 4 17 9 12 9", 1.8f)
    val Download = Glyph("M12 4v11M8 11l4 4 4-4M5 19.5h14", 1.8f)
    val Upload = Glyph("M12 20V9M8 13l4-4 4 4M5 4.5h14", 1.8f)
    val Open = Glyph("M13 4h7v7M20 4l-9 9M18 14v6H4V6h6", 1.8f)
    val Offline = Glyph("M4 4l16 16M7.5 12.5a6.5 6.5 0 0 1 3-1.7M4.5 9.5a11 11 0 0 1 3.8-2.3M12 7a11 11 0 0 1 7.5 2.5M15.5 11.8l1 .7M12 17.5v.01", 1.8f)
    val Speed = Glyph("M4 16a8 8 0 1 1 16 0M12 16l4-5", 1.8f)
    val Full = Glyph("M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5", 1.8f)
    val Bold = Glyph("M8 5h5a3.3 3.3 0 0 1 0 6.6H8zM8 11.6h6a3.5 3.5 0 0 1 0 7H8z", 1.8f)
    val Italic = Glyph("M10 5h7M7 19h7M14 5l-4 14", 1.8f)
    val Quote = Glyph("M5 7h5v5c0 2.5-1.5 4-4 5M14 7h5v5c0 2.5-1.5 4-4 5", 1.8f)
    val Code = Glyph("M9 7l-5 5 5 5M15 7l5 5-5 5", 1.8f)
    val Bullets = Glyph("M8.5 6H20M8.5 12H20M8.5 18H20M4 6h.01M4 12h.01M4 18h.01", 1.8f)
    val Bulb = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M9.7 9.7a2.3 2.3 0 1 1 3.3 2.2c-.7.4-1 .8-1 1.6M12 16v.01", 1.8f)
    val Language = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M4 12h16M12 4c-5 5-5 11 0 16M12 4c5 5 5 11 0 16", 1.8f)
    val Data = Glyph("M8 4v16M5 7l3-3 3 3M16 20V4M13 17l3 3 3-3", 1.8f)
    val Bank = Glyph("M4 10l8-5.5 8 5.5zM6 10v7M10 10v7M14 10v7M18 10v7M4 19.5h16", 1.8f)
    val Swap = Glyph("M4 9h14M15 5.5 18.5 9 15 12.5M20 16H6M9 12.5 5.5 16 9 19.5", 1.8f)
    val Archive = Glyph("M4 5h16v4H4zM5.5 9v10.5h13V9M10 13h4", 1.8f)
    val Stats = Glyph("M5 19.5V12M10 19.5V7M15 19.5v-5M20 19.5V4.5", 1.8f)
    val At = Glyph("M8.6 12a3.4 3.4 0 1 0 6.8 0a3.4 3.4 0 1 0 -6.8 0M15.4 8.6V13a2.2 2.2 0 0 0 4.6 0v-1a8 8 0 1 0-3.5 6.6", 1.8f)
    val Emoji = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M8.5 14a4 4 0 0 0 7 0M9 9.5v.01M15 9.5v.01", 1.8f)
    val Mic = Glyph("M12 4a2.5 2.5 0 0 1 2.5 2.5v5a2.5 2.5 0 0 1-5 0v-5A2.5 2.5 0 0 1 12 4zM6.5 11.5a5.5 5.5 0 0 0 11 0M12 17v3.5", 1.8f)
    val Mod = Glyph("M12 3.5l7 2.5v5.5c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9V6z", 1.8f)
    val Access = Glyph("M10.6 5a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0 -2.8 0M5 9l7 1 7-1M12 10v4l-3 6M12 14l3 6", 1.8f)
    val Theme = Glyph("M12 4a8 8 0 1 0 0 16c1.5 0 1.5-1.5 1-2.5s0-2 1.5-2H17a3 3 0 0 0 3-3C20 7.5 16.5 4 12 4zM8 11v.01M11 8v.01M15 8.5v.01", 1.8f)
    val HomeFill = Glyph("M4 11l8-7 8 7v8.5a1 1 0 0 1-1 1h-4.5V14h-5v6.5H5a1 1 0 0 1-1-1z")
    val BellFill = Glyph("M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15zM10 20.5h4")
    val PersonFill = Glyph("M8.2 8a3.8 3.8 0 1 0 7.6 0a3.8 3.8 0 1 0 -7.6 0M4.5 20c.7-4 3.5-6 7.5-6s6.8 2 7.5 6")
    val ExploreFill = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M15 9l-1.7 4.3L9 15l1.7-4.3z")
    val VoteUpFill = Glyph("M12 4l7 8h-4v7.5H9V12H5z")
    val VoteDownFill = Glyph("M12 20l7-8h-4V4.5H9V12H5z")
    val CommentFill = Glyph("M4 5h16v11.5h-8L7.5 20v-3.5H4z")
    val BookmarkFill = Glyph("M6.5 4.5h11V20L12 16l-5.5 4z")
    val StarFill = Glyph("m12 3.8 2.5 5.1 5.6.8-4 4 .9 5.6-5-2.7-5 2.7.9-5.6-4-4 5.6-.8z")
    val Dots = Glyph("M11.4 5.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0M11.4 12a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0M11.4 18.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0", 2.2f)
    val NextRoot = Glyph("M6 6.5l6 6 6-6M6 12.5l6 6 6-6", 1.8f)
    val Play = Glyph("M8 5.5v13l11-6.5z")
    val Pause = Glyph("M6.8 5h3.4v14H6.800zM13.800 5h3.400v14h-3.400z")
}

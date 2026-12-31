package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray

private const val BOLD = 1
private const val ITALIC = 2
private const val CODE = 4
private const val STRIKE = 8
internal const val SPOILER = 16
private const val RAISED = 32

@Immutable data class Mark(val start: Int, val end: Int, val marks: Int, val link: String)

/** Text and what is special about its parts. */
@Immutable
data class Words(val text: String, val marks: List<Mark>) {
    val hides = marks.any { it.marks and SPOILER != 0 }
    val links = marks.any { it.link.isNotEmpty() }

    fun styled(link: Color, ink: Color, field: Color, open: Boolean) = buildAnnotatedString {
        append(text)
        for (one in marks) {
            val covered = one.marks and SPOILER != 0 && !open
            val lines = listOfNotNull(TextDecoration.LineThrough.takeIf { one.marks and STRIKE != 0 }, TextDecoration.Underline.takeIf { one.link.isNotEmpty() && !covered })
            addStyle(SpanStyle(
                color = if (covered) ink else if (one.link.isNotEmpty()) link else Color.Unspecified,
                background = if (covered) ink else if (one.marks and (CODE or SPOILER) != 0) field else Color.Unspecified,
                fontWeight = if (one.marks and BOLD != 0) FontWeight.Bold else null,
                fontStyle = if (one.marks and ITALIC != 0) FontStyle.Italic else null,
                fontFamily = if (one.marks and CODE != 0) FontFamily.Monospace else null,
                fontSize = if (one.marks and (CODE or RAISED) != 0) 0.88f.em() else androidx.compose.ui.unit.TextUnit.Unspecified,
                baselineShift = if (one.marks and RAISED != 0) BaselineShift.Superscript else null,
                textDecoration = if (lines.isEmpty()) null else TextDecoration.combine(lines)), one.start, one.end)
        }
    }

    fun at(offset: Int) = marks.find { offset >= it.start && offset < it.end }
}

private fun Float.em() = androidx.compose.ui.unit.TextUnit(this, androidx.compose.ui.unit.TextUnitType.Em)

/** One part of a body. [type] is p, h, li, quote, code, table, img, film or hr. */
@Immutable
data class Block(val type: String, val depth: Int, val number: Int, val quoted: Boolean, val words: Words, val url: String, val poster: String, val ratio: Float, val cells: List<List<Words>>)

private fun words(from: JSONArray?): Words {
    if (from == null) return Words("", emptyList())
    val text = StringBuilder()
    val marks = ArrayList<Mark>()
    for (index in 0 until from.length()) {
        val part = from.optJSONArray(index) ?: continue
        val start = text.length
        text.append(part.optString(0))
        val (kind, link) = part.optInt(1) to if (part.length() > 2) part.optString(2) else ""
        if (kind != 0 || link.isNotEmpty()) marks += Mark(start, text.length, kind, link)
    }
    return Words(text.toString(), marks)
}

fun blocks(from: JSONArray?): List<Block> = from.each { one ->
    val rows = one.optJSONArray("r")
    Block(one.text("t"), one.optInt("d"), one.optInt("n"), one.optInt("w") == 1, words(one.optJSONArray("x")), one.text("u"), one.text("s"),
        if (one.optInt("w") > 0 && one.optInt("h") > 0) one.optInt("w").toFloat() / one.optInt("h") else 0f,
        if (rows == null) emptyList() else (0 until rows.length()).map { row -> rows.getJSONArray(row).let { cells -> (0 until cells.length()).map { words(cells.optJSONArray(it)) } } })
}

/** A body as plain text, which is what the editor starts from. */
fun plain(body: List<Block>): String = body.joinToString("\n\n") { block ->
    when (block.type) {
        "li" -> "  ".repeat((block.depth - 1).coerceAtLeast(0)) + (if (block.number > 0) "${block.number}. " else "• ") + block.words.text
        "table" -> block.cells.joinToString("\n") { row -> row.joinToString(" | ") { it.text } }
        else -> block.words.text
    }
}.replace(Regex("\n\n( *(?:•|\\d+\\.) )"), "\n$1").trim()

/** [plain] for a glance, with every spoiler covered. */
fun glance(body: List<Block>): String = plain(body.map { block -> block.copy(words = block.words.covered(), cells = block.cells.map { row -> row.map(Words::covered) }) })

private fun Words.covered() = if (!hides) this else Words(marks.filter { it.marks and SPOILER != 0 }.sortedByDescending { it.start }.fold(text) { whole, one -> whole.replaceRange(one.start, one.end, "▇▇▇") }, emptyList())

/** The same text with every place that holds [term] in bold. */
private fun AnnotatedString.marked(term: String, ink: Color) = AnnotatedString.Builder(this).apply {
    var at = text.indexOf(term, ignoreCase = true)
    while (at >= 0) { addStyle(SpanStyle(ink, fontWeight = FontWeight.Bold), at, at + term.length); at = text.indexOf(term, at + term.length, true) }
}.toAnnotatedString()

/** Text whose links react. A touch anywhere else belongs to whatever holds the text. A tap uncovers a spoiler. */
@Composable
fun Linked(words: Words, style: TextStyle, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, find: String = "", open: (String) -> Unit) {
    var bare by remember(words) { mutableStateOf(false) }
    val laid = remember { arrayOfNulls<TextLayoutResult>(1) }
    val palette = colors
    val text = remember(words, palette, bare, find) { words.styled(palette.link, palette.text, palette.field, bare).let { if (find.isEmpty()) it else it.marked(find, palette.strong) } }
    val live = words.links || words.hides
    val named = if (words.hides && !bare) Modifier.semantics {
        contentDescription = words.marks.filter { it.marks and SPOILER != 0 }.sortedByDescending { it.start }.fold(words.text) { whole, one -> whole.replaceRange(one.start, one.end, "hidden spoiler") }
        onClick("Show spoiler") { bare = true; true }
    } else if (words.links) Modifier.semantics {
        customActions = words.marks.filter { it.link.isNotEmpty() }.distinctBy { it.link }.take(8).map { CustomAccessibilityAction("Open " + words.text.substring(it.start, it.end).take(60)) { open(it.link); true } }
    } else Modifier
    BasicText(text, if (!live) modifier else modifier.then(named).pointerInput(words) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val layout = laid[0] ?: return@awaitEachGesture
            val line = layout.getLineForVerticalPosition(down.position.y)
            if (down.position.x > layout.getLineRight(line)) return@awaitEachGesture
            val mark = words.at(layout.getOffsetForPosition(down.position)) ?: return@awaitEachGesture
            val covered = mark.marks and SPOILER != 0 && !bare
            if (!covered && mark.link.isEmpty()) return@awaitEachGesture
            down.consume()
            waitForUpOrCancellation()?.let { it.consume(); if (covered) bare = true else open(mark.link) }
        }
    }, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis, onTextLayout = { laid[0] = it })
}

/** A whole body: paragraphs, lists, quotes, code, tables and pictures. */
@Composable
fun Prose(body: List<Block>, modifier: Modifier = Modifier, size: Int = 16, color: Color = colors.text, find: String = "", open: (String) -> Unit, show: Modifier.(Block) -> Modifier = { this }) {
    val base = style(size, color, height = size * if (size < 16) 1.55f else 1.5f)
    val edge = colors.line
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        for (block in body) {
            val quote = when { block.type == "quote" -> block.depth.coerceIn(1, 4); block.quoted -> 1; else -> 0 }
            val held = if (quote == 0) Modifier else Modifier.drawBehind {
                repeat(quote) { drawRoundRect(edge, Offset(it * 10.dp.toPx(), 0f), Size(3.dp.toPx(), this.size.height), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())) }
            }.padding(start = (quote * 10 + 2).dp)
            when (block.type) {
                "h" -> Linked(block.words, style(when (block.depth) { 1 -> size + 6; 2 -> size + 4; 3 -> size + 2; else -> size }, colors.text, FontWeight.Bold), Modifier.padding(top = 4.dp).semantics { heading() }, open = open)
                "li" -> Row(held.padding(start = ((block.depth - 1).coerceIn(0, 5) * 16).dp)) {
                    BasicText(if (block.number > 0) "${block.number}." else "•", Modifier.widthIn(min = 20.dp).padding(end = 6.dp), style = base)
                    Linked(block.words, base, Modifier.weight(1f), find = find, open = open)
                }
                "code" -> Box(Modifier.fillMaxWidth().clip(colors.box).background(colors.field).horizontalScroll(rememberScrollState()).padding(12.dp)) {
                    BasicText(block.words.text, style = base.copy(fontFamily = FontFamily.Monospace, fontSize = (size - 2).sp), softWrap = false)
                }
                "table" -> Table(block, size, open)
                "hr" -> Divider(Modifier.padding(vertical = 4.dp))
                "img", "film" -> {
                    val shape = colors.box
                    val ratio = if (block.ratio > 0) block.ratio.coerceIn(.6f, 2.4f) else 1.5f
                    Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(shape).show(block), androidx.compose.ui.Alignment.Center) {
                        Picture(if (block.type == "film") block.poster else block.url, 960, Modifier.fillMaxSize(), shape, block.words.text.ifEmpty { if (block.type == "film") "Video" else "Picture" })
                        if (block.type == "film") PlayMark()
                    }
                    if (block.words.text.isNotEmpty()) Label(block.words.text, size = 13, color = colors.quiet)
                }
                else -> if (block.words.text.isNotEmpty()) Linked(block.words, if (quote > 0) base.copy(color = colors.quiet) else base, held, find = find, open = open)
            }
        }
    }
}

@Composable
private fun Table(block: Block, size: Int, open: (String) -> Unit) {
    val edge = colors.line
    val columns = block.cells.maxOfOrNull { it.size } ?: return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Column(Modifier.clip(colors.box).border(1.dp, edge, colors.box)) {
            block.cells.forEachIndexed { index, row ->
                val head = index == 0 && block.number == 1
                // People leave the first row empty when a table needs no heading.
                if (head && row.all { it.text.isBlank() }) return@forEachIndexed
                Row(Modifier.height(IntrinsicSize.Min).then(if (head) Modifier.background(colors.field) else Modifier)) {
                    repeat(columns) { at ->
                        Linked(row.getOrNull(at) ?: Words("", emptyList()), style(size - 1, colors.text, if (head) FontWeight.Bold else FontWeight.Normal),
                            Modifier.width(if (columns < 3) 168.dp else 132.dp).fillMaxHeight().drawBehind { drawRect(edge, size = this.size.copy(height = 1f)) }.padding(8.dp), open = open)
                    }
                }
            }
        }
    }
}

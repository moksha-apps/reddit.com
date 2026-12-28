package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Words that are being written, with the place of the cursor, so the tools below them know where to work. */
@Stable
class Script(start: String = "") {
    var value by mutableStateOf(TextFieldValue(start, TextRange(start.length)))
    /** The marks are shown as typed and not as they will look. */
    var raw by mutableStateOf(false)
    var text: String
        get() = value.text
        set(next) { if (next != value.text) value = TextFieldValue(next, TextRange(next.length)) }

    fun wrap(format: DraftFormat) = take(formatDraft(text, value.selection.min, value.selection.max, format))
    fun lines(mark: String) = take(markLines(text, value.selection.min, value.selection.max, mark))
    fun link(at: TextRange, words: String, address: String) = take(formatDraft(text, at.min, at.max, DraftFormat.LINK, address, words))
    /** False when the marks cannot stand there, such as around several lines. */
    fun take(edit: DraftEdit?): Boolean {
        value = TextFieldValue(edit?.text ?: return false, TextRange(edit.start, edit.end))
        return true
    }
}

/** Shows marked words as they will look, and their marks faintly beside them. */
private class Marked(private val faint: Color, private val link: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(buildAnnotatedString {
        append(text)
        draftMarks(text.text) { all, words, format ->
            addStyle(SpanStyle(color = faint), all.first, words.first)
            addStyle(SpanStyle(color = faint), words.last + 1, all.last + 1)
            addStyle(when (format) {
                DraftFormat.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                DraftFormat.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                DraftFormat.STRIKE -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                DraftFormat.CODE -> SpanStyle(fontFamily = Mono)
                DraftFormat.LINK -> SpanStyle(color = link, textDecoration = TextDecoration.Underline)
            }, words.first, words.last + 1)
        }
    }, OffsetMapping.Identity)
    override fun equals(other: Any?) = other is Marked && other.faint == faint && other.link == link
    override fun hashCode() = faint.hashCode()
}

/** The open page of an editor, without a box around it. [changed] hears of every new word. */
@Composable
fun ScriptField(script: Script, hint: String, modifier: Modifier = Modifier, size: Int = 16, enabled: Boolean = true, changed: (String) -> Unit = {}) =
    BasicTextField(script.value, { next -> val new = next.text != script.text; script.value = next; if (new) changed(next.text) },
        modifier.fillMaxWidth().semantics { contentDescription = hint }, enabled,
        textStyle = if (script.raw) style(14, colors.text, height = 22f, mono = true) else style(size, colors.text, height = size * 1.55f),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), cursorBrush = SolidColor(colors.danger),
        visualTransformation = if (script.raw) VisualTransformation.None else Marked(colors.quiet, colors.link)) { inner ->
        Box {
            if (script.text.isEmpty()) Label(hint, Modifier.clearAndSetSemantics { }, size, colors.quiet, height = size * 1.55f)
            inner()
        }
    }

/** The row of tools that stands on the keyboard. A post also gets lists and the switch to plain marks. */
@Composable
fun Tools(app: App, script: Script, enabled: Boolean, post: Boolean = false) {
    val edge = colors.line
    fun mark(format: DraftFormat) { if (!script.wrap(format)) app.tell("Choose words on one line") }
    @Composable
    fun link() = Tap(Icons.Link, "Add a link", size = 21.dp) { if (enabled) app.linking(script) }
    Row(Modifier.fillMaxWidth().background(colors.page).drawBehind { drawRect(edge, size = size.copy(height = 1.dp.toPx())) }.navigationBarsPadding().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            if (!post) link()
            Tap(Icons.Bold, "Bold", size = 21.dp) { if (enabled) mark(DraftFormat.BOLD) }
            Tap(Icons.Italic, "Italic", size = 21.dp) { if (enabled) mark(DraftFormat.ITALIC) }
            if (post) link()
            if (post) Tap(Icons.Bullets, "List", size = 21.dp) { if (enabled) script.lines("- ") }
            Tap(Icons.Quote, "Quote", size = 21.dp) { if (enabled) script.lines("> ") }
            Tap(Icons.Code, "Code", size = 21.dp) { if (enabled && !script.wrap(DraftFormat.CODE)) script.lines("    ") }
        }
        if (post) Box(Modifier.semantics { selected = script.raw }.clip(colors.button).background(if (script.raw) colors.field else Color.Transparent)) { TextButton("Markdown", size = 14) { script.raw = !script.raw } }
    }
}

/** Asks for the words and the address of a link, and puts it where the cursor was. */
private fun App.linking(script: Script) {
    val at = script.value.selection
    var words by mutableStateOf(script.text.substring(at.min, at.max).replace('\n', ' '))
    var address by mutableStateOf("https://")
    fun made() = formatDraft(script.text, at.min, at.max, DraftFormat.LINK, address, words)
    fill("Add a link", "Add", { made() != null }, {
        Entry("Words", modifier = Modifier.padding(top = 14.dp)) { Field(words, { words = it }, "", one = true) }
        Entry("Address", modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) { Field(address, { address = it.trim() }, "", one = true, type = KeyboardType.Uri, capitals = false) }
    }) { script.take(made()) }
}

/** The bar over a page the reader writes on. */
@Composable
fun WriteBar(app: App, title: String, word: String, ready: Boolean, busy: Boolean, more: @Composable () -> Unit = {}, send: () -> Unit) =
    TopBar(app, title, close = true) {
        more()
        if (busy) Box(Modifier.padding(horizontal = 20.dp)) { Ring(size = 22.dp) } else Pill(word, Modifier.padding(end = 8.dp), enabled = ready, action = send)
    }

/** Closes the page once what was written in it is stored. Otherwise the page stays, since it has the only copy. */
fun App.keepDraft(draft: String, text: String, then: () -> Unit = {}) {
    val drafts = live?.drafts ?: return
    val page = visits.top
    scope.launch {
        if (!drafts.keep(draft, text)) return@launch tell("Couldn’t save the draft. It’s still open here.")
        if (visits.top === page) leave()
        then()
    }
}

/** Asks whether to keep what was written, before the page closes. */
fun App.leaving(draft: String, text: String, changed: Boolean, title: String, detail: String): Boolean {
    val live = live
    if (live == null || !changed) return false
    ask(title, detail, "Keep draft", "Discard", not = { live.drafts.remove(draft); leave() }) { keepDraft(draft, text) }
    return true
}

/** What Reddit said, or did not say, about something the reader wrote. */
fun word(ended: Ended) = if (ended.outcome == Outcome.UNSURE) ended.message.ifEmpty { "Reddit did not confirm this. Look at it on Reddit before you save again." } else ended.message.ifEmpty { "Reddit didn’t take this. Your words are still here." }

/**
 * What went wrong. While Reddit neither took nor refused the last one sent to [target], this says so instead, and
 * nothing more goes there until the reader says that they looked for it.
 */
@Composable
fun Trouble(app: App, words: String, target: String = "", modifier: Modifier = Modifier, heading: String = "") {
    val attempt = app.live?.actions?.doubt(target)
    val filled = attempt != null && app.live?.actions?.filled(attempt) == true
    val text = if (filled) "This is filled in on Reddit’s own form. If you sent it there, don’t send it again here. Look for it first." else if (attempt != null) "Reddit did not confirm the last one you sent here. Look for it before you send this." else words
    val title = if (filled) "Finish this on Reddit" else if (attempt != null) "Reddit didn’t confirm this" else heading
    var last by remember { mutableStateOf(title to text) }
    if (text.isNotEmpty()) last = title to text
    AnimatedVisibility(text.isNotEmpty(), enter = Motion.unfold(), exit = Motion.fold()) {
        Column(modifier.padding(bottom = 12.dp).fillMaxWidth().border(1.dp, colors.danger, colors.box).background(colors.card, colors.box).padding(horizontal = 14.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            if (last.first.isNotEmpty()) Label(last.first, Modifier.padding(bottom = 2.dp), 15, colors.danger, FontWeight.Bold)
            Label(last.second, size = 14, color = if (last.first.isEmpty()) colors.danger else colors.text, height = 21f)
            if (attempt != null) Pill("I looked for it", Modifier.padding(top = 4.dp), quiet = true) { app.live?.actions?.looked(target, attempt) }
        }
    }
}

private val COVERED = Regex(">!(.+?)!<")

/** Words the reader wrote, as the rows of a body until Reddit's own copy is read. Only spoilers are worth marking here. */
internal fun paragraphs(text: String) = text.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }.map { part ->
    val marks = mutableListOf<Mark>()
    var cut = 0
    val shown = COVERED.replace(part) { found ->
        val start = found.range.first - cut
        cut += 4
        marks += Mark(start, start + found.groupValues[1].length, SPOILER, "")
        found.groupValues[1]
    }
    Block("p", 0, 0, false, Words(shown, marks), "", "", 0f, emptyList())
}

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
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Words that are being written, with the place of the cursor, so the tools below them know where to work. */
@Stable
class Script(start: String = "") {
    private var contents by mutableStateOf(TextFieldValue(start, TextRange(start.length)))
    var revision = 0L
        private set
    var value: TextFieldValue
        get() = contents
        set(next) {
            if (contents.text != next.text) revision++
            contents = next
        }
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

/** Whether a page has put the cursor into its field once, or the reader put it somewhere. The page keeps it, so coming back to it does not open the keyboard again. */
class Start { var done = false }

/** Around the fields of a page: once one of them has the cursor, [start] does not move it any more. */
fun Modifier.settles(start: Start) = onFocusChanged { if (it.hasFocus) start.done = true }

/**
 * Puts the cursor into this field as soon as its page can be used: in front, at rest, nothing over it. It stands on the field itself,
 * so there is always one to take it, also after a slow load. Asking can fail without a word, so it looks whether it worked and asks
 * once more. Without that the keyboard could stand there while no field takes the letters.
 */
@Composable
fun Modifier.starts(app: App, page: Screen, start: Start, wanted: Boolean = true): Modifier {
    val field = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    val has = remember { mutableStateOf(false) }
    LaunchedEffect(wanted) {
        if (!wanted || start.done) return@LaunchedEffect
        repeat(2) {
            snapshotFlow { app.shows(page) && !app.visits.moving && window.isWindowFocused }.first { it }
            if (start.done) return@LaunchedEffect
            runCatching { field.requestFocus() }
            withTimeoutOrNull(250) { snapshotFlow { has.value }.first { it } }
        }
        start.done = true
    }
    return focusRequester(field).onFocusChanged { has.value = it.isFocused; if (it.isFocused) start.done = true }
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
fun WriteBar(app: App, title: String, word: String, ready: Boolean, more: @Composable () -> Unit = {}, send: () -> Unit) =
    TopBar(app, title, close = true) {
        more()
        Pill(word, Modifier.padding(end = 8.dp), enabled = ready, action = send)
    }

/**
 * Stores what changed while the reader writes, or what the disk did not take before. It goes on when the page closes, so the
 * last words are not lost with it, and waits while nobody knows for sure who is here.
 */
fun Live.store(draft: LocalData.Paper?, text: () -> String) {
    if (draft != null && (draft.trouble != null || draft.text.orEmpty() != text())) scope.launch { draft.keep(text) }
}

/** Stays on a page for writing while its words are not stored. */
@Composable
fun Unsaved(app: App, live: Live, draft: LocalData.Paper?, text: () -> String) = when (draft?.trouble) {
    // Once there is an empty store, these words go into it by themselves.
    Trouble.SHUT -> { ShutNote(app, live, "These words are only on this page, because what is saved on this phone can’t be read."); LaunchedEffect(live.data.shut) { if (!live.data.shut) live.store(draft, text) } }
    Trouble.FAILED -> Banner("Couldn’t save your draft. These words are only on this page.", action = "Try again") { live.store(draft, text) }
    Trouble.MOVED -> Banner("This draft was changed or deleted somewhere else, so these words aren’t being saved.", action = "Save these") { draft.claim(); live.store(draft, text) }
    null -> if (draft?.damaged == true) Banner("The draft kept here can’t be opened. What you write now is saved apart from it.", glyph = Icons.Warn) else Unit
}

/** Whether [text] reads as the fields of a form, which a post and a message are kept as. */
fun formDraft(text: String) = runCatching { JSONObject(text) }.isSuccess

/** Says that nothing is stored for this account, for as long as that is so, and leads to the way out. */
@Composable
fun ShutNote(app: App, live: Live, text: String = "What this phone saved for this account can’t be read. Nothing new is being stored.") {
    if (live.data.shut) Banner(text, glyph = Icons.Warn, action = "Details") { app.reopen() }
}

/** Offers to start with an empty store. What can't be read is kept aside first, and only the reader decides this. */
fun App.reopen() = ask("Your saved data can’t be read", "The file with this account’s drafts, history, hidden words and settings on this phone is damaged. It has not been changed. You can start with an empty one. The damaged file is kept on this phone, but nothing here can open it.", "Start empty", "Not now") {
    scope.launch { tell(when (profiles.reopen()) {
        Emptied.DONE -> "Started empty. Drafts and settings are saved again."
        Emptied.NOT_COPIED -> "Couldn’t keep a copy of the damaged file, so nothing was changed."
        Emptied.NOT_REPLACED -> "A copy of the damaged file was kept, but an empty one couldn’t be stored. Nothing new is being saved yet."
    }) }
}

/** Says why [draft] could not be stored, on the page that still has the words. */
private fun App.unsaved(draft: LocalData.Paper?, page: Screen, also: String = "") {
    if (page in visits.stack) tell(if (draft?.moved == true) "This draft was changed or deleted somewhere else, so it wasn’t replaced$also. Your words are still here." else "Couldn’t save the draft$also. It’s still open here.")
}

/** Closes the page once what was written in it is stored. Otherwise the page stays, since it has the only copy. */
fun App.keepDraft(draft: LocalData.Paper?, text: () -> String, then: () -> Unit = {}) {
    val page = visits.top
    scope.launch {
        if (draft?.save({ visits.top === page }, text) == null) return@launch unsaved(draft, page)
        if (!draft.open) return@launch
        if (visits.top === page) leave()
        then()
    }
}

/** Closes the page and deletes its draft. */
fun App.discard(draft: LocalData.Paper?) {
    leave()
    if (draft != null) scope.launch { if (!draft.drop() && draft.open) tell("Couldn’t delete the draft. Look for it in Drafts.") }
}

/** Asks whether to keep what was written, before the page closes. */
fun App.leaving(draft: LocalData.Paper?, text: () -> String, changed: Boolean, title: String, detail: String): Boolean {
    if (live == null || !changed) return false
    ask(title, detail, "Keep draft", "Discard", not = { discard(draft) }) { keepDraft(draft, text) }
    return true
}

/**
 * Opens Reddit's own page for what was written, with [words] copied, because only Reddit's page can send it. The draft is
 * stored first, the copied words are the stored ones, and it stays until the reader throws it away: nothing here can tell whether Reddit got it.
 */
fun App.handOver(draft: LocalData.Paper?, text: () -> String, words: String, path: String, title: String, after: suspend () -> Unit = {}) = member("write on Reddit") {
    val live = live ?: return@member
    val page = visits.top
    val owner = live.account.owner
    val asked = text()
    fun same() = owner != null && live.account.owner == owner && visits.top === page && front && !away
    scope.launch {
        val kept = draft?.save(::same, text) ?: return@launch unsaved(draft, page, ", so Reddit was not opened")
        if (!same() || kept != asked) return@launch tell("Something changed while your draft was being saved, so Reddit was not opened. Try again.")
        copy(words, "Your words")
        live.marks.there("write on Reddit", path, title, after)
    }
}

/** Says on a page for writing what its button does, and what the reader has to choose [again] on Reddit. */
@Composable
fun HandNote(modifier: Modifier = Modifier, again: String = "") = Label("This is sent on Reddit’s own page. Your words are copied for you to paste there, and stay in your drafts until you discard them." + if (again.isEmpty()) "" else " Reddit’s page doesn’t take over $again, so choose that there again.", modifier, 13, colors.quiet, height = 20f)

/**
 * What went wrong. While Reddit neither took nor refused the last one sent to [target], this says so instead, until the
 * reader has looked at the place where it would be and told what they found.
 */
@Composable
fun Trouble(app: App, words: String, target: String = "", modifier: Modifier = Modifier, heading: String = "") {
    val live = app.live
    val attempt = live?.actions?.doubt(target)
    val text = if (attempt != null) "Reddit did not confirm the last one you sent here. Look for it before you send this." else words
    var last by remember { mutableStateOf(heading to text) }
    if (text.isNotEmpty()) last = (if (attempt != null) "Reddit didn’t confirm this" else heading) to text
    if (attempt == null && live?.actions?.aside(target) == true) Label("Reddit never confirmed an earlier one you sent from here.", modifier.padding(bottom = 12.dp), 13, colors.quiet, height = 19f)
    AnimatedVisibility(text.isNotEmpty(), enter = Motion.unfold(), exit = Motion.fold()) {
        Column(modifier.padding(bottom = 12.dp).fillMaxWidth().border(1.dp, colors.danger, colors.box).background(colors.card, colors.box).padding(horizontal = 14.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            if (last.first.isNotEmpty()) Label(last.first, Modifier.padding(bottom = 2.dp), 15, colors.danger, FontWeight.Bold)
            Label(last.second, size = 14, color = if (last.first.isEmpty()) colors.danger else colors.text, height = 21f)
            if (live != null && attempt != null) Pill("Look for it", Modifier.padding(top = 4.dp), quiet = true) { app.show { Review(app, live, target, attempt) } }
        }
    }
}

/** Where something sent to a target would be listed: what was asked for and how its rows read. */
private class Place(val title: String, val kind: String, val at: String)

private fun place(target: String, name: String) = when (target.substringBefore(' ')) {
    "post" -> Place("Your newest posts", "posts", Site.user(name, "submitted") + "?sort=new")
    "comment" -> Place("Your newest comments", "posts", Site.user(name, "comments"))
    "message" -> Place("Messages you sent", "messages", "/message/sent.json")
    else -> Place("Your custom feeds", "mine", "")
}

/**
 * Reads the list that would show what was sent to [target], for the account that sent it. Only once that list is on
 * screen can the reader say whether it is there. A list that did not load answers nothing.
 */
@Composable
private fun Review(app: App, live: Live, target: String, attempt: String) {
    val name = live.account.self?.name ?: return
    val place = remember(target, name) { place(target, name) }
    val owner = remember { live.account.ownerScope }
    var round by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf<Answer?>(null) }
    LaunchedEffect(round) { found = null; found = live.reader.read(place.kind, "at" to place.at) }
    SheetTitle(place.title)
    val answer = found
    val whole = answer != null && answer.good && (place.kind != "mine" || answer.head.optBoolean("custom"))
    if (answer == null) return Label("Asking Reddit…", Modifier.padding(16.dp), 15, colors.quiet)
    if (!whole || owner == null || owner != live.account.ownerScope) return Banner("Reddit didn’t show this list, so nothing is decided yet.", action = "Try again") { round++ }
    val rows = answer.rows.mapNotNull { row ->
        when (row) {
            is Post -> row.title to row.subName + " · " + since(row.at)
            is Said -> row.text to listOf(row.title, since(row.at)).filter { it.isNotEmpty() }.joinToString(" · ")
            is Message -> row.title to listOf(row.to, since(row.at)).filter { it.isNotEmpty() }.joinToString(" · ")
            is Custom -> row.name to ""
            else -> null
        }
    }.take(10)
    if (rows.isEmpty()) Label("This list is empty.", Modifier.padding(16.dp), 15, colors.quiet)
    for ((words, detail) in rows) Column(Modifier.fillMaxWidth().ruled().padding(horizontal = 16.dp, vertical = 11.dp)) {
        Label(words, size = 15, weight = FontWeight.Medium, lines = 2, height = 21f)
        if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, colors.quiet, lines = 1)
    }
    Label("A new one can take a minute to show up. Is the one you sent here?", Modifier.padding(16.dp), 14, colors.text, height = 21f)
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        Pill("It’s there", wide = true) { app.hide(); live.actions.looked(target, attempt) { app.tell("Put aside as not confirmed. Your draft stays until you discard it.") } }
        Pill("It isn’t", quiet = true, wide = true) { app.hide(); live.actions.looked(target, attempt) { app.tell("Put aside as not confirmed. Your draft is still here.") } }
        TextButton("Look again") { round++ }
    }
}

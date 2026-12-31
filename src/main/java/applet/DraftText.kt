package applet

import java.net.URI

/** Changes are made to the draft text. Reddit's editor decides how the submitted text renders. */
enum class DraftFormat(val label: String, val marker: String) {
    BOLD("Bold", "**"), ITALIC("Italic", "*"), STRIKE("Strike", "~~"), CODE("Code", "`"), LINK("Link", "[")
}

data class DraftEdit(val text: String, val start: Int, val end: Int)

fun formatDraft(text: String, start: Int, end: Int, format: DraftFormat, link: String = "", words: String? = null): DraftEdit? {
    if (start !in 0..text.length || end !in start..text.length) return null
    val selected = words ?: text.substring(start, end)
    if ('\n' in selected || '\r' in selected) return null
    if (format == DraftFormat.LINK) {
        val uri = runCatching { URI(link) }.getOrNull() ?: return null
        if (uri.scheme !in setOf("https", "http") || uri.host.isNullOrEmpty() || uri.userInfo != null) return null
        if ('[' in selected || ']' in selected) return null
        val label = selected.ifBlank { uri.host }
        val address = link.replace("(", "%28").replace(")", "%29")
        val insert = "[$label]($address)"
        val caret = start + insert.length
        return DraftEdit(text.replaceRange(start, end, insert), caret, caret)
    }
    val marker = format.marker
    val wrapped = marker + selected + marker
    return DraftEdit(text.replaceRange(start, end, wrapped), start + marker.length, end + marker.length)
}

/** The marks that the editor shows as they will look. */
private val inline = Regex("""\*\*([^*\r\n]+)\*\*|\*([^*\r\n]+)\*|~~([^~\r\n]+)~~|`([^`\r\n]+)`|\[([^\[\]\r\n]+)]\((https?://[^()\s]+)\)""")

/** Where the marks of the toolbar stand in [text]: the whole of each, and the words inside it. */
fun draftMarks(text: String, emit: (IntRange, IntRange, DraftFormat) -> Unit) {
    for (match in inline.findAll(text)) {
        val format = DraftFormat.entries.first { match.groups[it.ordinal + 1] != null }
        emit(match.range, match.groups[format.ordinal + 1]!!.range, format)
    }
}

/** Puts [mark] before every line that [start]..[end] touches, or takes it away when all of them have it. */
fun markLines(text: String, start: Int, end: Int, mark: String): DraftEdit {
    val from = text.lastIndexOf('\n', start - 1) + 1
    val to = text.indexOf('\n', end).let { if (it < 0) text.length else it }
    val lines = text.substring(from, to).split('\n')
    val off = lines.all { it.startsWith(mark) }
    val next = lines.joinToString("\n") { if (off) it.removePrefix(mark) else mark + it }
    val first = if (off) -mark.length else mark.length
    val caret = (end + next.length - (to - from)).coerceIn(from, from + next.length)
    return DraftEdit(text.replaceRange(from, to, next), if (start == end) caret else (start + first).coerceIn(from, caret), caret)
}

fun draftDiscussion(key: String, parent: String?): Pair<String, String>? {
    val (kind, id) = key.split(':', limit = 2).takeIf { it.size == 2 } ?: return null
    if (kind !in setOf("reply", "edit", "crosspost")) return null
    if (id.matches(Regex("t3_[a-z0-9]+"))) return id to ""
    if (kind == "crosspost" || !id.matches(Regex("t1_[a-z0-9]+"))) return null
    return parent?.takeIf { it.matches(Regex("t3_[a-z0-9]+")) }?.let { it to id }
}

/** Whether an address of Reddit's leads to this very post, or to this very [comment] in it. */
fun answers(address: String, post: String, comment: String): Boolean {
    val found = Regex("(?:https://www\\.reddit\\.com)?(?:/(?:r|u|user)/[^/?#]+)?/comments/([a-z0-9]+)(?:/[^/?#]*(?:/([a-z0-9]+))?)?/?(?:[?#].*)?").matchEntire(address) ?: return false
    return "t3_${found.groupValues[1]}" == post && found.groupValues[2] == comment.removePrefix("t1_")
}

fun draftCopy(title: String, body: String, link: String, notes: String, options: List<String>, days: Int): String =
    buildList {
        add(title)
        add(link)
        add(body)
        add(notes)
        if (options.isNotEmpty()) {
            options.forEachIndexed { index, option -> if (option.isNotBlank()) add("${index + 1}. $option") }
            add(if (days == 1) "1 day" else "$days days")
        }
    }.filter { it.isNotBlank() }.joinToString("\n")

package applet

import java.net.URI

/** Changes are made to the draft text. Reddit's editor decides how the submitted text renders. */
enum class DraftFormat(val label: String, val marker: String) {
    BOLD("Bold", "**"), ITALIC("Italic", "*"), STRIKE("Strike", "~~"), CODE("Code", "`"), LINK("Link", "[")
}

data class DraftEdit(val text: String, val start: Int, val end: Int)

fun formatDraft(text: String, start: Int, end: Int, format: DraftFormat, link: String = ""): DraftEdit? {
    if (start !in 0..text.length || end !in start..text.length) return null
    val selected = text.substring(start, end)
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

/** The inline subset offered by the toolbar. Keep unsupported syntax visible. */
private val inline = Regex("""\*\*([^*\r\n]+)\*\*|\*([^*\r\n]+)\*|~~([^~\r\n]+)~~|`([^`\r\n]+)`|\[([^\[\]\r\n]+)]\((https?://[^()\s]+)\)""")

fun draftPreview(text: String, emit: (String, DraftFormat?) -> Unit) {
    var at = 0
    for (match in inline.findAll(text)) {
        if (match.range.first > at) emit(text.substring(at, match.range.first), null)
        val format = DraftFormat.entries.first { match.groups[it.ordinal + 1] != null }
        emit(match.groupValues[format.ordinal + 1], format)
        at = match.range.last + 1
    }
    if (at < text.length) emit(text.substring(at), null)
}

fun draftDiscussion(key: String, parent: String?): Pair<String, String>? {
    val (kind, id) = key.split(':', limit = 2).takeIf { it.size == 2 } ?: return null
    if (kind !in setOf("reply", "edit", "crosspost")) return null
    if (id.matches(Regex("t3_[a-z0-9]+"))) return id to ""
    if (kind == "crosspost" || !id.matches(Regex("t1_[a-z0-9]+"))) return null
    return parent?.takeIf { it.matches(Regex("t3_[a-z0-9]+")) }?.let { it to id }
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

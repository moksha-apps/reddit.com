package applet

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

@Composable
internal fun DraftTools(value: TextFieldValue, change: (TextFieldValue) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var selection by remember(value.text) { mutableStateOf<TextRange?>(null) }
    var link by remember(value.text) { mutableStateOf("") }
    var error by remember(value.text) { mutableStateOf("") }
    fun insert(format: DraftFormat, range: TextRange) {
        val result = formatDraft(value.text, range.min, range.max, format, link)
        if (result == null) {
            error = if (format == DraftFormat.LINK) "Use a web address and a single line of text without brackets."
                else "Select text on one line."
            return
        }
        change(TextFieldValue(result.text, TextRange(result.start, result.end)))
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("Markdown", on = expanded) { expanded = !expanded }
        if (expanded) {
            Chip("Preview", on = preview) { preview = !preview }
            for (format in DraftFormat.entries) Chip(format.label, on = format == DraftFormat.LINK && selection != null) {
                error = ""
                if (format == DraftFormat.LINK) selection = if (selection == null) value.selection else null
                else insert(format, value.selection)
            }
        }
    }
    if (!expanded) return
    Label("Select text or place the cursor. Reddit may show the Markdown symbols as typed.", size = 13, color = colors.quiet)
    selection?.let { range ->
        Field(link, { link = it.trim(); error = "" }, "Web address", type = KeyboardType.Uri, capitals = false, one = true)
        Pill("Insert link", quiet = true, enabled = link.isNotBlank()) { insert(DraftFormat.LINK, range) }
    }
    if (error.isNotEmpty()) Label(error, size = 14, color = colors.danger)
    if (preview && value.text.isNotBlank()) {
        val ink = colors.link
        val rendered = remember(value.text, ink) {
            buildAnnotatedString {
                draftPreview(value.text) { part, format ->
                    val style = when (format) {
                        DraftFormat.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                        DraftFormat.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                        DraftFormat.STRIKE -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                        DraftFormat.CODE -> SpanStyle(fontFamily = Mono)
                        DraftFormat.LINK -> SpanStyle(color = ink, textDecoration = TextDecoration.Underline)
                        null -> null
                    }
                    if (style == null) append(part) else withStyle(style) { append(part) }
                }
            }
        }
        Head("Local preview")
        BasicText(rendered, Modifier.padding(vertical = 8.dp), style = style(16, colors.text, height = 24f))
        Divider()
    }
}

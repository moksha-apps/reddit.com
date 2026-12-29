package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** One [page] of the account's settings on Reddit. They are read here and changed there. */
class Prefs(val page: String) {
    private val values = mutableStateMapOf<String, Any>()
    private var phase by mutableStateOf("")
    /** What the page lists apart from its switches. */
    var rows by mutableStateOf<List<applet.Row>>(emptyList())
        private set
    val address = "/settings/$page"
    val ready get() = phase == "loaded"

    /** Whether [name] is on, or null when Reddit did not say so plainly. Nothing may be made of that. */
    fun on(name: String) = values[name] as? Boolean
    fun text(name: String) = values[name] as? String

    suspend fun read(live: Live) {
        if (phase == "loading") return
        phase = "loading"
        val answer = live.reader.read("settings", "name" to page)
        if (!answer.good) { phase = "failed"; return }
        rows = answer.rows.filter { it !is Values }
        values.clear()
        answer.rows.filterIsInstance<Values>().firstOrNull()?.let { found ->
            for (name in found.values.keys()) if (!found.values.isNull(name)) values[name] = found.values.get(name)
        }
        for (one in rows) if (one is Choice && one.chosen in one.options) values[one.id] = one.chosen
        phase = "loaded"
    }

    /** [content] once Reddit has told how things stand. */
    @Composable
    fun Known(live: Live, content: @Composable () -> Unit) {
        LaunchedEffect(this) { if (phase.isEmpty()) live.scope.launch { read(live) } }
        when (phase) {
            "loaded" -> content()
            "failed" -> Failure("Your settings didn’t load", "Reddit didn’t answer. Try again in a moment.") { live.scope.launch { read(live) } }
            else -> Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Ring() }
        }
    }

    /** Opens this page of settings on Reddit, where they are changed, and reads them again afterwards. */
    fun change(live: Live) = live.marks.there("change settings", address, "Settings on Reddit") { read(live) }

    /** Whether something is on. With [turned] Reddit keeps the opposite of what the row says. */
    @Composable
    fun Flag(live: Live, name: String, title: String, detail: String = "", turned: Boolean = false) {
        val now = on(name)
        Way(title, if (now == null) "" else if (now != turned) "On" else "Off", listOf(if (now == null) UNREAD else detail, THERE).filter { it.isNotEmpty() }.joinToString(". ")) { change(live) }
    }

    /** One of a few, each shown on the page. */
    @Composable
    fun Pick(live: Live, name: String, options: List<Pair<String, String>>) {
        val now = text(name).orEmpty()
        val known = options.any { it.first == now }
        for ((value, label) in options) SheetChoice(label, value == now) { change(live) }
        Label(if (known) THERE else "$UNREAD. $THERE", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13, colors.quiet)
    }

    /** What Reddit tells about, in the groups and words of its own page. */
    @Composable
    fun Notices(live: Live) {
        for (row in rows) when (row) {
            is Heading -> Eyebrow(row.title)
            is Choice -> {
                val now = text(row.id).orEmpty()
                Way(row.title, SAID[now] ?: "", if (now in SAID) THERE else "$UNREAD. $THERE") { change(live) }
            }
            else -> Unit
        }
    }
}

private const val UNREAD = "Couldn’t be read from Reddit"

/** What Reddit's values are called here. */
private val SAID = mapOf("PUSH_AND_INBOX" to "On", "INBOX_ONLY" to "Inbox only", "NONE" to "Off")

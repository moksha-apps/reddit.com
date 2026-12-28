package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One [page] of the account's settings on Reddit. A change shows at once and goes back when Reddit does not take it. */
class Prefs(val page: String) {
    private val values = mutableStateMapOf<String, Any>()
    private var fixed by mutableStateOf<Set<String>>(emptySet())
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
        fixed = emptySet()
        answer.rows.filterIsInstance<Values>().firstOrNull()?.let { found ->
            fixed = found.fixed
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

    /** [mark] is the name Reddit's page gives the row, [part] the switch in the list it opens, and [said] how Reddit words the value. */
    private fun <T : Any> change(app: App, live: Live, name: String, mark: String, from: T, to: T, part: String, said: (T) -> Any) =
        live.actions.wish("setting $page $mark $part", from, to, {}, { values[name] = it }, { wanted ->
            val ask = JSONObject().put("kind", "setting").put("id", listOf(mark, part).filter { it.isNotEmpty() }.joinToString(":").replace(' ', '-').lowercase()).put("name", page).put("at", mark).put("value", said(wanted))
            if (part.isNotEmpty()) ask.put("part", part)
            live.actions.turn(ask)
        }) { ended, last ->
            if (ended.outcome == Outcome.FAILED) { values[name] = last; app.tell(ended.message.ifEmpty { "Reddit didn’t take this change" }) } else app.tell("Not confirmed by Reddit")
        }

    /** Sends the text of one field. The answer says whether Reddit has it. */
    suspend fun write(live: Live, name: String, mark: String, text: String): Ended =
        live.actions.press("send", JSONObject().put("kind", "setting").put("id", mark).put("name", page).put("at", mark), text)
            .also { if (it.outcome == Outcome.DONE) values[name] = text }

    /** A switch. With [turned] Reddit keeps the opposite of what the row says. */
    @Composable
    fun Flag(app: App, live: Live, name: String, mark: String, title: String, detail: String = "", turned: Boolean = false, part: String = "") {
        val now = on(name)
        Toggle(title, if (now == null) UNREAD else detail, now != null && now != turned, now != null && name !in fixed) { to -> if (now != null) change(app, live, name, mark, now, to != turned, part) { it } }
    }

    /** One of a few, each shown on the page. */
    @Composable
    fun Pick(app: App, live: Live, name: String, mark: String, options: List<Pair<String, String>>, words: Map<String, String> = emptyMap()) {
        val now = text(name).orEmpty()
        val known = options.any { it.first == now }
        if (!known) Label(UNREAD, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), 13, colors.quiet)
        for ((value, label) in options) SheetChoice(label, value == now, enabled = known) {
            if (value != now) change(app, live, name, mark, now, value, "") { wanted -> words[wanted] ?: options.first { it.first == wanted }.second }
        }
    }

    /** What Reddit tells about, in the groups and words of its own page. */
    @Composable
    fun Notices(app: App, live: Live) {
        for (row in rows) when (row) {
            is Heading -> Eyebrow(row.title)
            is Choice -> {
                val now = text(row.id).orEmpty()
                val options = LEVELS.filter { it.first in row.options }
                val change = { to: String -> change(app, live, row.id, row.id, now, to, "") { wanted -> LEVELS.first { it.first == wanted }.second } }
                val label = SAID[now] ?: now
                if (options.isEmpty() || row.id in fixed) Way(row.title, label) { app.reveal(address, "Notification settings") }
                else if (options.none { it.first == now }) Way(row.title, detail = "$UNREAD. Opens on Reddit") { app.reveal(address, "Notification settings") }
                else if (options.size == 2) Toggle(row.title, "", now != "NONE") { on -> change(if (on) options.first { it.first != "NONE" }.first else "NONE") }
                else Way(row.title, label) { app.show { SheetTitle(row.title); for ((name, _) in options) SheetChoice(SAID.getValue(name), name == now) { app.hide(); change(name) } } }
            }
            else -> Unit
        }
    }
}

private const val UNREAD = "Couldn’t be read from Reddit"

/** The words on Reddit's own page, which the page is asked for, and the words shown here. */
private val LEVELS = listOf("PUSH_AND_INBOX" to "All on", "INBOX_ONLY" to "Inbox", "NONE" to "All off")
private val SAID = mapOf("PUSH_AND_INBOX" to "On", "INBOX_ONLY" to "Inbox only", "NONE" to "Off")

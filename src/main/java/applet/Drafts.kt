package applet

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One thing that was written and not sent. [sub] is the community it was meant for, when that is known. */
@Immutable
private class Unsent(val key: String, val title: String, val sub: String, val detail: String, val glyph: Glyph, val at: Long)

/** What the reader wrote and did not send. [from] is the draft whose composer is open under this page. */
class DraftsScreen(private val from: String = "") : Screen {
    override val key = "drafts"
    override val bare = true
    private val list = LazyListState()
    private var choosing by mutableStateOf(false)
    private var chosen by mutableStateOf(emptySet<String>())

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().background(colors.card)) {
        LaunchedEffect(Unit) { live.mine.start() }
        val rows = live.drafts.drafts().mapNotNull { (key, text) -> read(live, key, text) }.sortedByDescending { it.at }
        TopBar(app, if (choosing) "${chosen.size} selected" else "Drafts") {
            if (rows.isNotEmpty() || choosing) TextButton(if (choosing) "Done" else "Select", size = 14) { choosing = !choosing; chosen = emptySet() }
        }
        if (live.data.shut) Blank("Couldn’t read your drafts", "What this phone saved for this account can’t be read. Nothing new is being stored.", Modifier.weight(1f), action = "Details") { app.reopen() }
        else if (rows.isEmpty()) Blank("No drafts", "Anything you start and don’t post waits here.", Modifier.weight(1f))
        else LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            items(rows, { it.key }) { one ->
                val on = one.key in chosen
                ListRow({ if (choosing) chosen = if (on) chosen - one.key else chosen + one.key else open(app, live, one) }, Modifier.animateItem().semantics { if (choosing) selected = on },
                    lead = { if (one.sub.isEmpty()) Box(Modifier.size(36.dp).background(colors.field, colors.box), Alignment.Center) { Icon(one.glyph, colors.accent, size = 19.dp) } else Avatar(live.mine.communities.find { it.name.equals(one.sub, true) }?.icon.orEmpty(), 36.dp, name = one.sub.removePrefix("u_"), square = !one.sub.startsWith("u_")) },
                    trail = {
                        if (choosing) Box(Modifier.size(48.dp), Alignment.Center) { Box(Modifier.size(22.dp).border(1.5.dp, if (on) colors.strong else colors.quiet, colors.box).background(if (on) colors.strong else colors.card, colors.box), Alignment.Center) { if (on) Icon(Icons.Check, colors.onStrong, size = 16.dp) } }
                        else Tap(Icons.Trash, "Delete draft", tint = colors.quiet, size = 21.dp) { delete(app, live, setOf(one.key)) }
                    }) {
                    Label(one.title, size = 15, weight = FontWeight.Medium, lines = 2, height = 21f)
                    Label(listOf(one.detail, since(one.at)).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 2.dp), 13, colors.quiet, lines = if (largeText) 2 else 1)
                }
            }
        }
        if (choosing && chosen.isNotEmpty()) Box(Modifier.fillMaxWidth().background(colors.page).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Pill("Delete ${chosen.size}", wide = true, fill = colors.danger, ink = colors.card) { delete(app, live, chosen) }
        }
    }

    private fun delete(app: App, live: Live, keys: Set<String>) {
        // What the reader is asked about is what may be deleted, not what is written there later.
        val picked = live.drafts.choose(keys)
        app.ask(if (keys.size == 1) "Delete this draft?" else "Delete ${keys.size} drafts?", if (keys.size == 1) "It can’t be brought back." else "They can’t be brought back.", "Delete", danger = true) {
            // The composer under this page still holds what was in its draft, and the reader can go back to it while this is on its way.
            val editor = if (from in keys) app.visits.stack.filterIsInstance<ComposeScreen>().find { it.key == from } else null
            val before = editor?.kept()
            app.scope.launch {
                val gone = picked?.let { live.drafts.discard(it) } ?: return@launch app.tell("Couldn’t delete that. Try again.")
                if (gone.size < keys.size) app.tell("A draft changed meanwhile, so it was kept.")
                if (editor != null && from in gone) editor.lost(live, before)
            }
            choosing = false
            chosen = emptySet()
        }
    }

    private fun read(live: Live, key: String, text: String): Unsent? {
        val at = live.drafts.drafted(key)
        if (key.startsWith(DAMAGE) || key.startsWith("compose:") && !formDraft(text)) return Unsent(key, "Draft that can’t be opened", "", "You can copy what is left of it", Icons.Warn, at)
        if (key.startsWith("compose:")) {
            val post = JSONObject(text)
            val sub = post.optString("sub")
            val files = post.optInt("files")
            return Unsent(key, post.optString("title").ifBlank { post.optString("body") }.ifBlank { "Untitled post" }, sub,
                listOf(name(sub).ifEmpty { "No community yet" }, if (files == 0) "" else if (post.optString("kind") == "VIDEO") "video" else counted(files.toLong(), "picture"), if (post.optString("kind") == "POLL") "poll" else "").filter { it.isNotEmpty() }.joinToString(" · "), Icons.Edit, at)
        }
        if (key.startsWith("message:")) {
            val message = runCatching { JSONObject(text) }.getOrNull()
            val kind = if (MessageScreen.joins(key)) "Request to join" else "Message"
            // The subject of a request is always the same, so the reader's own words tell more.
            val words = if (message == null) text else message.optString("title").takeUnless { MessageScreen.joins(key) }.orEmpty().ifBlank { message.optString("text") }
            return Unsent(key, words.ifBlank { kind }, "", listOf(kind, message?.optString("to").orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "), Icons.Mail, at)
        }
        val place = live.drafts.place(key)
        val sub = place?.optString("sub").orEmpty()
        val kind = when (key.substringBefore(':')) { "reply" -> "Comment"; "edit" -> "Edit"; "crosspost" -> "Crosspost"; "write" -> key.substringAfter(':'); else -> return null }
        val words = if (key.startsWith("crosspost:")) runCatching { JSONObject(text).optString("title") }.getOrDefault("") else text
        return Unsent(key, words.ifBlank { kind }, sub, listOf(kind, name(sub)).filter { it.isNotEmpty() }.joinToString(" · "), if (place == null && !key.startsWith("reply:")) Icons.Edit else Icons.Comment, at)
    }

    private fun name(sub: String) = if (sub.isEmpty()) "" else if (sub.startsWith("u_")) "Your profile" else "r/$sub"

    private fun open(app: App, live: Live, draft: Unsent) {
        val key = draft.key
        if (key == from) { app.leave(); return }
        if (key.startsWith(DAMAGE)) return app.show {
            SheetTitle("This draft can’t be opened")
            Label("What is stored for it is damaged. You can copy it as it is and look for your words.", Modifier.padding(16.dp), 15, colors.quiet)
            SheetRow("Copy what is stored", Icons.Copy) { app.hide(); app.copy(live.drafts.drafts()[key].orEmpty(), "The draft") }
        }
        if (key.startsWith("compose:")) {
            app.leave()
            val next = ComposeScreen("", savedKey = key)
            // A composer that is open under this page has saved its own words, so the draft takes its place.
            if (app.visits.top is ComposeScreen) app.replace(next) else app.open(next)
            return
        }
        val place = live.drafts.place(key)
        val post = draftDiscussion(key, live.drafts.read("parent.$key"))
        when {
            key.startsWith("message:") -> app.open(MessageScreen.of(key, live.drafts[key].orEmpty()))
            place != null && key.startsWith("reply:") -> reply(app, place)
            key.startsWith("reply:") -> app.show {
                val origin = live.drafts.origin(key)
                SheetTitle("Where this comment goes isn’t clear")
                Label(if (origin == null) "What was saved about it names no single post. You can still copy your words." else "The address saved with it doesn’t fit, but the ${if (origin.optString("id").startsWith("t3_")) "post" else "comment"} it answers is known. Check on Reddit’s page that it is the right one.", Modifier.padding(16.dp), 15, colors.quiet)
                if (origin != null) SheetRow("Continue writing", Icons.Edit) { app.hide(); reply(app, origin) }
                if (post != null) SheetRow("Open the discussion", Icons.Comment) { app.hide(); app.open(ThreadScreen(post.first, comment = post.second)) }
                SheetRow("Copy text", Icons.Copy) { app.hide(); app.copy(live.drafts[key].orEmpty(), "Your words") }
            }
            post != null -> app.open(ThreadScreen(post.first, comment = post.second))
            else -> app.tell("Open the post it belongs to and it will be there")
        }
    }

    private fun reply(app: App, place: JSONObject) =
        app.open(ReplyScreen(place.optString("id"), place.optString("post"), place.optString("path"), place.optString("sub"), place.optString("title"), place.optString("author")))

    override suspend fun top(app: App) { list.animateScrollToItem(0) }

    override fun back(app: App): Boolean {
        if (!choosing) return false
        choosing = false
        chosen = emptySet()
        return true
    }
}

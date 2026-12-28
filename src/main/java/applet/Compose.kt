package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.*
import computer.nirvana.moksha.runtime.*
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** A new post. The form on Reddit is filled and pressed from here. With [cross] it shares that post in another community. */

class ComposeScreen(sub: String, private val cross: Post? = null, savedKey: String? = null) : Screen {
    override val key = if (cross == null) savedKey ?: "compose:${java.util.UUID.randomUUID()}" else "crosspost:${cross.id}"
    override val bare = true
    override val rises = true
    /** One transfer to the page can carry up to 16 files. */
    private val most get() = if (kind == Kind.VIDEO) 1 else 16
    private val files get() = kind == Kind.PHOTO || kind == Kind.VIDEO

    /** The community, or `u_name` for the reader's own profile. */
    private var sub by mutableStateOf(sub)
    private val person get() = sub.startsWith("u_")
    private val place get() = if (person) "u/${sub.drop(2)}" else "r/$sub"
    private val form get() = if (person) "/user/${sub.drop(2)}/submit/" else "/r/$sub/submit/"
    private var kind by mutableStateOf(Kind.TEXT)
    private var title by mutableStateOf(cross?.title.orEmpty())
    private val body = Script()
    private var link by mutableStateOf("")
    private val shots = mutableStateListOf<Shot>()
    /** What was said about pictures that are gone, because the phone does not lend them again after a restart. */
    private var unassigned by mutableStateOf("")
    private val options = mutableStateListOf("", "")
    private var days by mutableIntStateOf(3)
    private var flair by mutableStateOf<Flair?>(null)
    private var savedFlair: String? = null
    private var adult by mutableStateOf(false)
    private var spoiler by mutableStateOf(false)
    private var affiliate by mutableStateOf(false)
    private var replies by mutableStateOf(true)
    private var restored = false

    /** What this community lets people post, and its flairs. */
    private var rules by mutableStateOf<Answer?>(null)
    private var rulesAttempt by mutableIntStateOf(0)
    private var rulesFailed by mutableStateOf(false)
    /** The community takes no posts from this account. */
    private var barred by mutableStateOf(false)

    private var busy by mutableStateOf("")
    /** Nothing is on its way to Reddit yet, so [busy] can still be stopped. */
    private var early by mutableStateOf(false)
    private var stopped = false
    private var trouble by mutableStateOf("")
    private var refusal by mutableStateOf("")
    private var unsure by mutableStateOf(false)
    /** The reader looked for the post Reddit did not confirm, and it was not there. It holds for the next one sent. */
    private var looked = false
    private var selectionKind: Kind? = null

    private val titleLimit get() = rules?.head?.optInt("titleLimit")?.takeIf { it > 0 } ?: 300
    private val needsFlair get() = rules?.head?.optBoolean("required") == true
    private val needsBody get() = kind == Kind.TEXT && cross == null && rules?.head?.optBoolean("body") == true
    private val changed get() = title != cross?.title.orEmpty() || body.text.isNotBlank() || link.isNotBlank() || shots.isNotEmpty() || unassigned.isNotEmpty() || options.any { it.isNotBlank() }

    private val types get() = rules?.head?.optJSONArray("types")?.words().orEmpty()
    private fun allowed(one: Kind) = one == Kind.POLL || cross != null || types.isEmpty() || one.word in types || one == Kind.PHOTO && "GALLERY" in types

    /** What has to change before Reddit can be asked to take this. */
    private fun lacks() = buildList {
        if (title.length > titleLimit) add("Titles can have up to $titleLimit characters.")
        if (needsFlair && flair == null) add("Choose a flair.")
        if (!allowed(kind)) add("$place doesn’t take this kind of post.")
        when (kind) {
            Kind.TEXT -> if (needsBody && body.text.isBlank()) add("Write some body text.")
            Kind.PHOTO -> if (shots.isEmpty()) add("Add a picture.") else if (!shots.all { it.good }) add("One picture’s link isn’t a complete web address.")
            Kind.VIDEO -> if (shots.isEmpty()) add("Add a video.")
            Kind.LINK -> if (!Regex("https?://\\S+\\.\\S+").matches(link.trim())) add("Enter a complete web address.")
            Kind.POLL -> Unit
        }
    }

    @Composable
    override fun Draw(app: App, live: Live) {
        LaunchedEffect(Unit) {
            live.mine.start()
            if (!restored) {
                live.drafts.ready()
                live.drafts[key]?.let { restore(it) }
                restored = true
            }
            snapshotFlow { if (busy.isEmpty() && !live.account.covered) kept() else null }.collect { value ->
                if (value == null) return@collect
                if (app.visits.top === this@ComposeScreen && !live.account.covered && busy.isEmpty()) {
                    if (changed) live.drafts[key] = value else live.drafts.remove(key)
                }
            }
        }
        LaunchedEffect(sub, rulesAttempt) {
            rules = null
            rulesFailed = false
            barred = false
            if (sub.isEmpty()) return@LaunchedEffect
            val found = live.reader.read("flairs", "name" to sub)
            if (found.good) {
                rules = found
                if (!allowed(kind)) kind = Kind.entries.firstOrNull(::allowed) ?: kind
                if (!found.head.optBoolean("affiliate")) affiliate = false
                savedFlair?.let { id -> flair = found.rows.filterIsInstance<Flair>().find { it.id == id } }
                savedFlair = null
            } else if (found.status == "gate") barred = true else rulesFailed = true
        }
        val idle = busy.isEmpty()
        Column(Modifier.fillMaxSize().background(colors.card).imePadding()) {
            if (kind == Kind.POLL) WriteBar(app, "New post", "Keep draft", changed, false, { DraftsLink(app, true) }) { live.drafts[key] = kept(); app.leave() }
            else WriteBar(app, if (cross == null) "New post" else "Crosspost", "Post", sub.isNotEmpty() && title.isNotBlank(), !idle, { if (cross == null) DraftsLink(app, idle) }) { check(app, live) }
            Row(Modifier.fillMaxWidth().background(colors.page).ruled().heightIn(min = 52.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable(idle, role = Role.Button, onClickLabel = "Choose where to post") { app.open(PickScreen(if (cross == null) "Post to" else "Crosspost to") { go(live, it) }) }.heightIn(min = 52.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (sub.isEmpty()) Icon(Icons.Communities, colors.accent, Modifier.padding(end = 10.dp), 22.dp)
                    else Avatar(if (person) live.mine.picture else live.mine.communities.find { it.name.equals(sub, true) }?.icon.orEmpty(), 30.dp, Modifier.padding(end = 10.dp), if (person) sub.drop(2) else sub, square = !person)
                    Label(if (sub.isEmpty()) "Choose a community" else place, Modifier.weight(1f, false), 15, weight = FontWeight.Bold, lines = 1)
                    Icon(Icons.Down, colors.quiet, Modifier.padding(start = 8.dp), 18.dp)
                }
                if (sub.isNotEmpty() && !person) TextButton("Rules", size = 14) { openRules(app, live) }
            }
            AnimatedVisibility(!idle, enter = Motion.unfold(), exit = Motion.fold()) {
                var last by remember { mutableStateOf("") }
                if (!idle) last = busy
                Row(Modifier.fillMaxWidth().background(colors.unread).ruled().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(last, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, 14, weight = FontWeight.Medium)
                    if (early) TextButton("Cancel", size = 14) { stopped = true; busy = "Stopping…"; early = false }
                }
            }
            if (barred) Banner("$place doesn’t take posts from this account.", glyph = Icons.Block, action = "Why?") { app.barred(sub) }
            if (rulesFailed) Banner("Couldn’t check what $place takes.", glyph = Icons.Warn, action = "Try again") { rulesAttempt++ }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (cross == null) Kinds(kind, ::allowed) { one ->
                    if (!allowed(one)) app.tell("$place doesn’t take this kind of post") else if (idle && one != kind) turn(live, one)
                }
                Heading(app, live, idle)
                Divider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Trouble(trouble, unsure, title = refusal) { again(app, live) }
                    Attached(app, live, idle)
                    if (cross == null || body.text.isNotEmpty()) ScriptField(body, if (needsBody) "Body text" else "Body text (optional)", Modifier.heightIn(min = 160.dp), 16, idle)
                }
            }
            if (cross == null || body.text.isNotEmpty()) Tools(app, body, idle, post = true) else Spacer(Modifier.navigationBarsPadding())
        }
    }

    @Composable
    private fun DraftsLink(app: App, enabled: Boolean) = TextButton("Drafts", enabled = enabled, size = 14) { app.open(DraftsScreen(key)) }

    /** The title with its length, and the flair and tags under it. */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Heading(app: App, live: Live, idle: Boolean) = Column(Modifier.fillMaxWidth().padding(top = if (cross == null) 4.dp else 14.dp)) {
        val over = title.length > titleLimit
        Field(title, { title = it.replace('\n', ' ') }, "Title", Modifier.padding(horizontal = 16.dp), size = 21, weight = FontWeight.Bold, plain = true, enabled = idle)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Label(if (over) "Titles here can have up to $titleLimit characters" else "", Modifier.weight(1f), 13, colors.danger, FontWeight.Medium)
            Label("${title.length}/$titleLimit", size = 12, color = if (over) colors.danger else colors.quiet, mono = true)
        }
        val tags = listOfNotNull(flair?.text, "Adult (18+)".takeIf { adult }, "Spoiler".takeIf { spoiler }, "Brand affiliate".takeIf { affiliate }, "Replies off".takeIf { !replies })
        if (tags.isNotEmpty()) FlowRow(Modifier.padding(horizontal = 16.dp).padding(top = 6.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
            for (tag in tags) Label(tag, Modifier.background(colors.field, colors.box).padding(horizontal = 7.dp, vertical = 3.dp), 12, weight = FontWeight.Bold)
        }
        Row(Modifier.clickable(idle, role = Role.Button) { tag(app) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Tag, colors.accent, Modifier.padding(end = 8.dp), 17.dp)
            Label("Flair and tags", size = 14, color = colors.accent, weight = FontWeight.Bold)
        }
    }

    private fun tag(app: App) { if (sub.isEmpty()) app.tell("Choose a community first") else app.show { Tagging(app) } }

    @Composable
    private fun ColumnScope.Tagging(app: App) {
        SheetTitle("Flair and tags")
        val flairs = rules?.rows.orEmpty().filterIsInstance<Flair>()
        when {
            rules == null && !rulesFailed && !barred -> Label("Loading the flairs of $place…", Modifier.padding(16.dp), 14, colors.quiet)
            flairs.isNotEmpty() -> Flairs(flairs, { it.id == flair?.id }, needsFlair) { flair = it }
        }
        Toggle("Adult (18+)", on = adult) { adult = it }
        if (rules?.head?.optBoolean("spoilers", true) != false) Toggle("Spoiler", on = spoiler) { spoiler = it }
        if (rules?.head?.optBoolean("affiliate") == true) Toggle("Brand affiliate", "You’re paid or gain from this", affiliate) { affiliate = it }
        Toggle("Reply notifications", on = replies) { replies = it }
        Pill("Done", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), wide = true) { app.hide() }
    }

    /** What the post carries besides its words. */
    @Composable
    private fun Attached(app: App, live: Live, idle: Boolean) {
        cross?.let { Origin(it, Modifier.padding(bottom = 14.dp)) }
        when (kind) {
            Kind.LINK -> Entry("Link", modifier = Modifier.padding(bottom = 16.dp)) { Field(link, { link = it.trim() }, "https://", one = true, type = KeyboardType.Uri, capitals = false, enabled = idle) }
            Kind.PHOTO -> {
                if (unassigned.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(bottom = 14.dp).background(colors.unread, colors.box).padding(14.dp)) {
                    Label("Your captions were kept, but the pictures have to be picked again.", size = 14)
                    Label(unassigned, Modifier.padding(top = 6.dp), 14, colors.quiet)
                    Row { TextButton("Copy captions", Modifier.offset(x = (-12).dp), size = 14) { app.copy(unassigned, "Captions") }; TextButton("Remove", enabled = idle, size = 14) { unassigned = "" } }
                }
                ShotGrid(shots, idle, idle && !given(live), if (shots.size < most && !given(live)) ({ pick(app, live) }) else null, { drop(live, it) }) { app.open(CaptionScreen(it, shots.indexOf(it) + 1, shots.size)) }
                Label("${shots.size} of $most." + if (shots.isEmpty()) "" else " Hold to reorder, tap to add a caption.", Modifier.padding(top = 10.dp, bottom = 14.dp), 14, colors.quiet)
            }
            Kind.VIDEO -> Column(Modifier.padding(bottom = 14.dp)) {
                val video = shots.firstOrNull()
                if (video != null) VideoShot(video, idle) { drop(live, video) }
                else Pill("Choose a video", quiet = true, enabled = idle, glyph = Icons.Film, wide = true) { pick(app, live) }
            }
            Kind.POLL -> Choices(app)
            Kind.TEXT -> Unit
        }
    }

    @Composable
    private fun Choices(app: App) = Column(Modifier.padding(bottom = 14.dp)) {
        options.forEachIndexed { index, option ->
            Entry("Option ${index + 1}", modifier = Modifier.padding(bottom = 12.dp)) {
                Field(option, { options[index] = it }, "Add an option", one = true) { if (options.size > 2) Tap(Icons.Close, "Remove option ${index + 1}", tint = colors.quiet, size = 18.dp) { options.removeAt(index) } }
            }
        }
        if (options.size < 6) Pill("Add an option", quiet = true, glyph = Icons.Plus, height = 44.dp) { options.add("") }
        Box(Modifier.padding(vertical = 8.dp)) {
            Way("Ends after", counted(days.toLong(), "day"), glyph = Icons.Clock) {
                app.show {
                    SheetTitle("Poll ends after")
                    for (value in 1..7) SheetChoice(counted(value.toLong(), "day"), days == value) { days = value; app.hide() }
                }
            }
        }
        Label("Reddit’s phone site can’t publish polls. Keep this as a draft, or copy it to post from a computer.", size = 14, color = colors.quiet, height = 21f)
        TextButton("Copy poll", Modifier.offset(x = (-12).dp), enabled = title.isNotBlank() && options.all { it.isNotBlank() }, size = 14) { app.copy(draftCopy(title, body.text, "", "", options, days), "Poll") }
    }

    private fun openRules(app: App, live: Live) {
        val name = sub
        live.scope.launch {
            val found = live.reader.read("about", "name" to name)
            val list = found.rows.filterIsInstance<Rule>()
            if (app.visits.top !== this@ComposeScreen) return@launch
            if (list.isNotEmpty()) app.open(RulesScreen(name, list)) else app.tell(if (found.good) "r/$name lists no rules" else "The rules didn’t load")
        }
    }

    /** Says what is missing, and shows the rules before the first post in a community. */
    private fun check(app: App, live: Live) {
        if (busy.isNotEmpty()) return
        unsure = false
        if (barred) return app.barred(sub)
        if (rules == null) {
            if (rulesFailed) rulesAttempt++
            return app.tell("Still checking what $place takes. Try again in a moment")
        }
        val lacks = lacks()
        if (lacks.isNotEmpty()) { refusal = "This isn’t ready to post yet"; trouble = lacks.joinToString(" "); return }
        trouble = ""
        val name = sub
        if (person || live.data.list("rulesread").any { it.equals(name, true) }) return send(app, live)
        busy = "Checking the rules…"
        live.scope.launch {
            val found = live.reader.read("about", "name" to name)
            busy = ""
            if (app.visits.top !== this@ComposeScreen || sub != name) return@launch
            val list = found.rows.filterIsInstance<Rule>()
            if (list.isEmpty()) return@launch send(app, live)
            app.show {
                SheetTitle("Before you post in r/$name")
                for (rule in list) Column(Modifier.fillMaxWidth().ruled().padding(horizontal = 16.dp, vertical = 11.dp)) {
                    Label(rule.title, size = 15, weight = FontWeight.Bold)
                    if (rule.body.isNotEmpty()) Label(plain(rule.body), Modifier.padding(top = 2.dp), 14, colors.quiet, lines = 3)
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                    Pill("Post", wide = true) { app.hide(); live.data.remember("rulesread", name, 200); send(app, live) }
                    Pill("Go back", wide = true, quiet = true) { app.hide() }
                }
            }
        }
    }

    private fun notes() = shots.mapIndexedNotNull { i, shot -> shot.note().takeIf { it.isNotEmpty() }?.let { "Picture ${i + 1} · $it" } }.joinToString("\n\n")
    private fun keepNotes() { unassigned = listOf(unassigned, notes()).filter { it.isNotBlank() }.joinToString("\n\n") }

    /** A form that was sent keeps what it was given, so another try gets a new form, and its pictures anew. */
    private fun spent(live: Live) { if (files) { keepNotes(); clear(live) }; live.desk.left() }
    private val anew get() = if (!files) "" else if (kind == Kind.VIDEO) " Pick the video again before you post." else " Pick the pictures again before you post."

    /** The reader looked, and wants it sent. */
    private fun again(app: App, live: Live) {
        looked = true
        if (files && shots.isEmpty()) say(anew.trim()) else send(app, live)
    }

    private suspend fun free(live: Live, shot: Shot) { try { live.session.release(shot.file) } catch (_: ClientFailure) { } catch (_: FileFailure) { } }
    private fun clear(live: Live) { selectionKind = null; val old = shots.toList(); shots.clear(); live.scope.launch { old.forEach { free(live, it) } } }

    /** Reddit's form already has the pictures, or may have some of them, so they are not given to it twice. */
    private fun given(live: Live) = live.desk.filler === this
    /** Throws away the form that has these pictures. Nothing else could take them out of it. */
    private fun discard(live: Live) { if (given(live)) live.desk.left() }

    private fun drop(live: Live, shot: Shot) {
        // Reddit's form cannot give back a single file, so what it has is thrown away with it.
        if (given(live)) { shots -= shot; keepNotes(); clear(live); discard(live); if (kind == Kind.PHOTO) say("Pick the pictures again.") }
        else shots -= shot
        live.scope.launch { free(live, shot) }
    }

    private fun say(text: String, title: String = "") { refusal = title; trouble = text; unsure = false }

    /** Pictures and a video go into different fields of Reddit's form, so changing between them starts over. */
    private fun turn(live: Live, next: Kind) {
        if (shots.isNotEmpty() && next != selectionKind && (next == Kind.PHOTO || next == Kind.VIDEO)) { keepNotes(); clear(live); discard(live) }
        kind = next
        say("")
    }

    private fun go(live: Live, to: String) {
        if (!to.equals(sub, true)) {
            rules = null; savedFlair = null; flair = null; discard(live)
            say("")
            if (shots.isNotEmpty()) { keepNotes(); clear(live); say("Pick the pictures again for ${if (to.startsWith("u_")) "your profile" else "r/$to"}.") }
        }
        sub = to
    }

    /** Files are lent only to the page that is open then, so Reddit's form is opened before the picker. */
    private fun pick(app: App, live: Live) {
        if (sub.isEmpty()) return app.tell("Choose a community first")
        busy = "Opening your files…"
        say("")
        live.scope.launch {
            try {
                if (!live.desk.open("$form?type=IMAGE", by = this@ComposeScreen)) return@launch say("Couldn’t open Reddit’s form. Try again.")
                val picked = live.session.pickFiles(listOf(if (kind == Kind.VIDEO) "video/*" else "image/*"), most > 1)
                val room = if (app.visits.top === this@ComposeScreen) (most - shots.size).coerceAtLeast(0) else 0
                picked.drop(room).forEach { free(live, Shot(it)) }
                if (picked.size > room) say("You can add up to $most files here.")
                for (file in picked.take(room)) {
                    val shot = Shot(file)
                    selectionKind = kind
                    shots += shot
                    live.scope.launch { shot.picture = try { live.session.preview(file, 480, 480) } catch (_: ClientFailure) { null } catch (_: FileFailure) { null } }
                }
            } catch (_: ClientFailure) { say("Couldn’t open your files.") } catch (_: FileFailure) { say("Couldn’t open your files.") } finally { busy = "" }
        }
    }

    /** The reader stays here until Reddit answers, because its one form is shared with comments and messages. */
    private fun send(app: App, live: Live) {
        if (busy.isNotEmpty() || rules == null || lacks().isNotEmpty()) return
        // Asked before the pictures are given away, because a form that was not sent takes them along.
        if (!looked) live.actions.doubt("post")?.let { say(it, "Reddit didn’t confirm this"); unsure = true; return }
        val posting = if (person) "Posting to your profile…" else "Posting to $place…"
        busy = posting
        early = true
        stopped = false
        say("")
        live.actions.go {
            try {
                val words = listOf(body.text.trim(), if (kind == Kind.PHOTO) notes() else "").filter { it.isNotEmpty() }.joinToString("\n\n")
                val open = if (cross != null) "$form?source_id=${cross.id}&composer_entry=crosspost_post_action_bar" else if (files) "$form?type=IMAGE" else "$form?type=${kind.word}" + if (kind == Kind.LINK) "&url=${encoded(link.trim())}" else ""
                val opened = live.desk.open(open, again = !files, by = this@ComposeScreen)
                if (stopped) return@go
                if (!opened) return@go failed(app, "Couldn’t open Reddit’s form. Nothing was posted.")
                val ask = JSONObject().put("kind", "post").put("place", form).put("title", title.trim()).put("body", words.isNotEmpty())
                if (files) {
                    if (!given(live)) {
                        busy = if (kind == Kind.VIDEO) "Uploading video…" else "Uploading ${counted(shots.size.toLong(), "picture")}…"
                        live.desk.fill(this@ComposeScreen)
                        val done = live.actions.attach(shots.map { it.file.handle }, kind == Kind.VIDEO)
                        if (done != Outcome.DONE) { spent(live); return@go failed(app, if (kind == Kind.VIDEO) "Reddit didn’t take the video. Pick it again." else "Reddit didn’t take the pictures. Pick them again.") }
                    }
                    ask.put("files", shots.size)
                }
                if (stopped) return@go
                early = false
                busy = posting
                flair?.let { ask.put("flair", it.id) }
                if (adult) ask.put("adult", true)
                if (spoiler) ask.put("spoiler", true)
                if (affiliate) ask.put("affiliate", true)
                val sure = looked
                looked = false
                val ended = live.actions.press("post", ask, words.ifEmpty { null }, if (files) 200_000 else 30_000, sure)
                if (ended.outcome != Outcome.DONE) spent(live)
                if (ended.outcome == Outcome.UNSURE) { say(word(ended) + anew, "Reddit didn’t confirm this"); unsure = true; return@go }
                if (ended.outcome != Outcome.DONE) return@go if (ended.message.isEmpty()) failed(app, word(ended) + anew) else say(ended.message + anew, "$place didn’t accept this yet")
                live.desk.left()
                live.drafts.remove(key)
                clear(live)
                posted(app, live, ended.result)
            } finally { busy = ""; early = false }
        }
    }

    private fun failed(app: App, why: String) {
        say(why)
        app.live?.let { it.drafts[key] = kept() }
        app.tell("Not posted. It’s in your drafts.")
    }

    private fun posted(app: App, live: Live, id: String) {
        val real = id.startsWith("t3_")
        // Reddit gives every new post its author's own vote, and tells them about replies. Its warnings are known from here.
        if (real) live.marks.of(id).let { it.nsfw = adult; it.spoiler = spoiler; it.vote = 1; it.score = 1; it.replies = true; it.at = System.currentTimeMillis() }
        if (app.visits.top === this) app.replace(if (real) ThreadScreen(id, sub) else if (person) ProfileScreen(sub.drop(2)) else CommunityScreen(sub))
        if (real) app.tell("Posted to $place", "Share") { app.share(form.removeSuffix("submit/") + "comments/${id.removePrefix("t3_")}/") } else app.tell("Posted to $place")
        if (real && !replies) live.marks.replies(id, sub, aloud = false)
    }

    private fun kept() = JSONObject().put("sub", sub).put("kind", kind.name).put("title", title).put("body", body.text).put("link", link).put("adult", adult).put("spoiler", spoiler).put("flair", flair?.id ?: savedFlair)
        .put("affiliate", affiliate).put("silent", !replies).put("options", JSONArray(options)).put("days", days).put("files", shots.size)
        .put("notes", listOf(unassigned, notes()).filter { it.isNotBlank() }.joinToString("\n\n")).toString()

    private fun restore(draft: String) {
        if (cross == null && title.isNotEmpty() || body.text.isNotEmpty() || link.isNotEmpty()) return
        val old = runCatching { JSONObject(draft) }.getOrNull() ?: return
        affiliate = old.optBoolean("affiliate")
        replies = !old.optBoolean("silent")
        unassigned = old.optString("notes")
        days = old.optInt("days", 3).coerceIn(1, 7)
        old.optJSONArray("options")?.words()?.takeIf { it.size >= 2 }?.let { options.clear(); options.addAll(it) }
        if (sub.isEmpty()) sub = old.optString("sub")
        kind = Kind.entries.find { it.name == old.optString("kind") } ?: Kind.TEXT
        savedFlair = old.optString("flair").takeIf { it.isNotEmpty() }
        adult = old.optBoolean("adult")
        spoiler = old.optBoolean("spoiler")
        title = old.optString("title"); body.text = old.optString("body"); link = old.optString("link")
        if (files && old.optInt("files", 1) > 0) say(if (kind == Kind.VIDEO) "Pick the video again before posting." else "Pick the pictures again before posting.")
    }

    /** Forgets everything written here, because its draft was deleted. */
    fun empty(live: Live) {
        title = cross?.title.orEmpty(); body.text = ""; link = ""; unassigned = ""; flair = null; savedFlair = null
        options.clear(); options.addAll(listOf("", ""))
        kind = Kind.TEXT; adult = false; spoiler = false; affiliate = false; replies = true; days = 3
        clear(live)
        discard(live)
        looked = false
        say("")
    }

    override val steady get() = true

    override fun back(app: App): Boolean {
        val live = app.live
        if (busy.isNotEmpty()) return true
        if (live == null || !changed) return false
        app.show {
            SheetTitle("Save this post?")
            SheetRow("Save draft", Icons.Text) { app.hide(); live.drafts[key] = kept(); app.leave(); app.tell("Draft saved", "Open drafts") { app.open(DraftsScreen()) } }
            SheetRow("Discard", Icons.Trash, colors.danger) { app.hide(); live.drafts.remove(key); app.leave() }
            SheetRow("Keep writing", Icons.Edit) { app.hide() }
        }
        return true
    }

    override fun close(app: App) { app.live?.let { live -> stopped = true; clear(live); discard(live) } }
}

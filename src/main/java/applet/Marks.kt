package applet

import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

enum class ChangeType(val word: String, val check: String) {
    VOTE("vote", "Check vote"),
    SAVE("save this", "Check saved"),
    FOLLOW("follow replies", "Check following");

    fun kind(id: String) = name.lowercase() + if (id.startsWith("t3_")) "Post" else "Comment"
    fun target(id: String) = Actions.target(kind(id), id)
    fun description(value: Int) = when (this) {
        VOTE -> when (value) { 1 -> "You upvoted this."; -1 -> "You downvoted this."; else -> "You have no vote here." }
        SAVE -> if (value == 1) "This item is saved." else "This item isn’t saved."
        FOLLOW -> if (value == 1) "You follow replies here." else "You don’t follow replies here."
    }
}

/** What can change about a post or a comment while it is on screen. Every place that shows it reads the same one. */
@Stable
class Held(val id: String) {
    /** 1 for up, -1 for down, 0 for none, or null while Reddit has not said. */
    var vote by mutableStateOf<Int?>(null)
    var score by mutableLongStateOf(0)
    var saved by mutableStateOf(false)
    var removedFromSaved by mutableStateOf(false)
    var followed by mutableStateOf(false)
    /** The writer hears about replies to it. */
    var replies by mutableStateOf(false)
    /** The warnings Reddit has for it: yes, no, or null while Reddit has not said. What is not known stays covered. */
    var nsfw by mutableStateOf<Boolean?>(null)
    var spoiler by mutableStateOf<Boolean?>(null)
    val known get() = nsfw != null && spoiler != null
    /** Takes what Reddit says now. A yes counts at once. A no counts when it is [fresh], or when nothing was known. */
    fun warned(nsfw: Boolean?, spoiler: Boolean?, fresh: Boolean) {
        fun next(now: Boolean?, said: Boolean?) = if (said == null || said == false && now != null && !fresh) now else said
        this.nsfw = next(this.nsfw, nsfw)
        this.spoiler = next(this.spoiler, spoiler)
    }
    /** What to call it where only its title would show. */
    fun named(title: String) = if (nsfw == true) "Adult post" else if (spoiler == true) "Spoiler" else title
    /** An ad the reader does not want to see on this phone. */
    var gone by mutableStateOf(false)
    /** The reader changed the vote here, so its number rolls. */
    var touched by mutableStateOf(false)
    /** All copies of the same item share the in-flight state. */
    var pending by mutableStateOf<ChangeType?>(null)
    var step by mutableStateOf<Step?>(null)
    /** A refusal or status result stays next to its control until the reader dismisses it. */
    var notice by mutableStateOf<String?>(null)
    var checkSaved by mutableStateOf(false)
    /** A refused bookmark remains actionable only for this owner, post and desired state. */
    internal class Refusal(val owner: String, val path: String, val wanted: Int)
    internal var refused by mutableStateOf<Refusal?>(null)
    internal val originalPost get() = refused?.path
    internal var at = 0L
    /** Its address on Reddit, for what only Reddit's own page can do. */
    internal var path = ""
}

/** What the reader has with the community or person [id]. A name can pass to somebody else, and then this starts anew. */
@Stable
class Tie(val name: String, id: String, private val scope: CoroutineScope) {
    internal var id by mutableStateOf(id)
    internal var pending by mutableStateOf(false)
    private data class Facts(val joined: Boolean? = null, val favorite: Boolean? = null, val muted: Boolean? = null, val blocked: Boolean? = null, val level: String = "", val at: Long = 0)
    private var facts by mutableStateOf(Facts())
    private var expiry: Job? = null
    /** What Reddit said counts for a while. After that nothing is known until it is read again. */
    private val now get() = if (System.currentTimeMillis() - facts.at < LIFE) facts else NOTHING
    val joined get() = now.joined
    val favorite get() = now.favorite
    val muted get() = now.muted
    val blocked get() = now.blocked
    val level get() = now.level

    /** Takes over what an answer says. What it leaves out is not known any more. */
    internal fun take(joined: Boolean? = null, favorite: Boolean? = null, muted: Boolean? = null, blocked: Boolean? = null, level: String = "") {
        facts = Facts(joined, favorite, muted, blocked, level, System.currentTimeMillis())
        expiry?.cancel()
        expiry = scope.launch { delay(LIFE); forget() }
    }
    /** Takes over only what a list says. The rest stays as it was known, and no longer than it would have. */
    internal fun add(joined: Boolean?, favorite: Boolean?, muted: Boolean?) {
        if (joined == null && favorite == null && muted == null) return
        val old = now
        // Only a member can have it as a favorite.
        val star = if (joined == false) false else favorite ?: old.favorite
        if (old === NOTHING) take(joined, star, muted) else facts = old.copy(joined = joined ?: old.joined, favorite = star, muted = muted ?: old.muted)
    }
    /** The clock above stands still while the phone sleeps. */
    internal fun check() { if (facts.at > 0 && now === NOTHING) forget() }
    /** Something may have changed on Reddit's own page. */
    internal fun forget() { facts = NOTHING }

    private companion object { const val LIFE = 10 * 60_000L; val NOTHING = Facts() }
}

internal val COMMUNITY_ID = Regex("t5_[a-z0-9]+")

/** Live item and membership state shared across lists, search, media and discussion screens. */
class Marks(private val app: App, private val live: Live) {
    private val held = HashMap<String, Held>()
    var savedRevision by mutableLongStateOf(0L)
        private set
    private val ties = HashMap<String, Tie>()
    /** The communities the reader is in, as the last complete answer named them, and when that was. */
    private var member: Pair<Set<String>, Long>? = null
    /** Reads again what the reader went to Reddit to change. */
    private var review: (suspend () -> Unit)? = null
    val asks = Asks(live)
    internal val memberships = Memberships(app, live)

    fun of(id: String) = held.getOrPut(id) { Held(id) }
    fun community(name: String, id: String = "") = tie("r/${name.lowercase()}", name, id.takeIf(COMMUNITY_ID::matches).orEmpty()) { one ->
        member?.takeIf { System.currentTimeMillis() - it.second < 60_000 }?.let { one.take(joined = name.lowercase() in it.first) }
    }
    fun person(name: String, id: String = "") = tie("u/${name.lowercase()}", name, id) {}
    private fun tie(key: String, name: String, id: String, start: (Tie) -> Unit): Tie {
        val old = ties[key]
        if (old != null && (id.isEmpty() || old.id.isEmpty() || old.id == id)) return old.also { if (id.isNotEmpty()) it.id = id }
        return Tie(name, id, live.scope).also { start(it); ties[key] = it }
    }
    /** The reader is back in the applet, and some of this may have grown old meanwhile. */
    fun check() = ties.values.forEach { it.check() }
    fun clear() { asks.stop(); held.clear(); ties.clear(); member = null; review = null }

    /** Takes over what Reddit says now, but not over what the reader changed a moment ago, unless it is [sure] to be newer. */
    fun take(rows: List<applet.Row>, sure: Boolean = false, savedList: Boolean = false) {
        val now = System.currentTimeMillis()
        fun fresh(one: Held) = one.step == null && (sure || now - one.at > 30_000)
        for (row in rows) when (row) {
            is Post -> of(row.id).let {
                it.path = row.path
                if (fresh(it) && row.saved) it.removedFromSaved = false
                it.warned(row.nsfw, row.spoiler, fresh(it))
                row.cross?.takeIf { first -> first.id.isNotEmpty() }?.let { first -> of(first.id).let { one -> one.warned(first.nsfw, first.spoiler, fresh(one)) } }
                if (fresh(it)) { it.vote = row.vote; it.score = row.score; it.saved = row.saved; it.followed = row.followed; it.replies = row.replies; it.touched = false }
            }
            is Remark -> of(row.id).let { it.path = row.path; if (fresh(it)) { it.vote = row.vote; it.score = row.score; it.saved = row.saved; it.followed = row.followed; it.replies = row.replies; it.touched = false } }
            is Said -> of(row.id).let {
                it.path = row.path
                if (fresh(it)) {
                    it.vote = row.vote
                    it.score = row.score
                    if (savedList) { it.saved = true; it.removedFromSaved = false }
                }
            }
            // Sparse search results carry no vote or bookmark. Never use them to erase a known state.
            is Found -> of(row.id).let {
                it.path = row.path
                it.warned(row.nsfw, row.spoiler, fresh(it))
                if (fresh(it)) it.score = row.score
            }
            is About -> {
                val joined = live.mine.confirmed(row.id) ?: row.joined
                community(row.name, row.id).take(joined, if (joined == false) false else row.favorite, row.muted, level = if (joined == false) "" else row.level)
            }
            is Community -> community(row.name, row.id).add(live.mine.confirmed(row.id) ?: row.joined, row.favorite, row.muted)
            is Profile -> person(row.name, row.id).take(joined = row.followed, blocked = row.blocked)
            else -> Unit
        }
    }

    /** Takes the whole list of the reader's communities. Whatever it does not name is not joined, also when it is empty. */
    fun members(all: List<Community>) {
        val names = all.mapTo(HashSet()) { it.name.lowercase() }
        member = names to System.currentTimeMillis()
        for ((key, tie) in ties) if (key.startsWith("r/") && key.drop(2) !in names) tie.add(false, false, null)
        for (one in all) community(one.name, one.id).add(true, one.favorite, one.muted)
    }

    /** Asks for the warnings of a post on screen that came without them. It stays covered until Reddit tells, or the reader shows it. Nothing is asked while it can't be [seen]. */
    suspend fun look(id: String, seen: () -> Boolean) {
        if (!POST.matches(id)) return
        snapshotFlow { seen() && app.front && !app.away && !app.unproven }.takeWhile { !of(id).known }.collectLatest { shown ->
            while (shown && !of(id).known) {
                asks.ask("post", id) { answer -> take(answer.rows.filter { it.id == id }) }
                if (!of(id).known) delay(asks.rest("post", id))
            }
        }
    }

    /** Reads one community while its row is on screen. */
    suspend fun about(name: String) { asks.ask("community", name) { take(it.rows) } }

    /** All entry points use the same item, proof, receipt and recovery action. */
    fun vote(id: String, way: Int) = change(id, ChangeType.VOTE, way)
    fun save(id: String) = change(id, ChangeType.SAVE)
    fun follow(id: String) = change(id, ChangeType.FOLLOW)

    /** A separate read for someone who wants to know whether an item is saved. No write can follow this read. */
    fun inspectSaved(id: String) {
        app.hide()
        val one = of(id)
        val path = one.path
        if (one.step != null) return
        if (!validPath(id, path)) { one.notice = "This item has no verified link."; return }
        val pass = live.actions.pass() ?: return app.tell(UNPROVEN)
        readSaved(pass, one, returning = false)
    }

    /** Keep a refused post reachable while a read cannot confirm the requested state. */
    private fun readSaved(pass: Pass, one: Held, returning: Boolean) {
        val path = one.path
        val owner = live.account.owner ?: return app.tell(UNPROVEN)
        val refused = one.refused?.takeIf { it.owner == pass.owner && it.path == path && one.notice != null }
        run(one, ChangeType.SAVE) {
            val status = if (returning) {
                val value = standing(pass, one, ChangeType.SAVE, path)
                if (value == null) Ended(Outcome.FAILED, "Couldn’t verify this bookmark. Check its saved status.")
                else Ended(Outcome.SAME, ChangeType.SAVE.description(value), value)
            } else live.actions.inspectSaved(pass, one.id, path, one.saved)
            if (app.live !== live || live.account.owner != owner || !live.actions.holds(pass) ||
                held[one.id] !== one || one.path != path || refused != null && uncertain(one.id) != null) return@run
            val visible = live.actions.visible(pass)
            if (refused != null && (!visible || status.now != refused.wanted)) {
                one.refused = refused
                one.checkSaved = true
                // A navigation interruption cannot publish a result. Leave only a neutral prompt.
                if (!visible) one.notice = CHECK_BOOKMARK
            }
            if (!visible) return@run
            status.now?.let { apply(one, ChangeType.SAVE, it) }
            one.notice = status.message
            if (!returning) app.tell(status.message)
        }
    }

    /** Only the reader can open a refused post. Returning checks the bookmark without pressing a control. */
    fun openSavedPost(id: String) {
        val one = held[id] ?: return
        val refused = one.refused ?: return
        val path = refused.path
        val owner = live.account.owner ?: return app.tell(UNPROVEN)
        val source = app.visits.top
        fun offered() = app.live === live && live.account.owner == owner && live.account.self?.id == refused.owner &&
            app.visits.top === source && held[id] === one && one.path == path && uncertain(id) == null &&
            one.refused === refused && one.step == null && one.notice != null
        if (!POST.matches(id) || !validPath(id, path) || !offered()) return
        one.notice = CHECK_BOOKMARK
        there("check this bookmark", path, "Post on Reddit") {
            if (!offered()) return@there
            val pass = live.actions.pass()?.takeIf(live.actions::allowed) ?: return@there
            readSaved(pass, one, returning = true)
        }
    }

    private fun change(id: String, type: ChangeType, way: Int = 0, checkOnly: Boolean = false) {
        app.hide()
        app.member(type.word) {
            val one = of(id)
            one.step?.let { return@member app.tell(it.said) }
            if (!live.actions.ready) {
                val why = if (live.actions.blind) "Couldn’t read earlier changes on this phone." else "Checking earlier changes. Try again in a moment."
                live.actions.recover()
                return@member app.tell(why)
            }
            if (!validPath(id, one.path)) return@member app.tell("This item has no verified link.")
            val pass = live.actions.pass() ?: return@member app.tell(UNPROVEN)
            val pending = uncertain(id)
            if (pending != null) {
                val attempt = live.actions.doubt(pending.target(id)) ?: return@member
                return@member run(one, pending) { review(pass, one, pending, attempt) }
            }

            if (checkOnly) return@member
            val from = when (type) {
                ChangeType.VOTE -> one.vote ?: 0
                ChangeType.SAVE -> if (one.saved) 1 else 0
                ChangeType.FOLLOW -> if (one.followed) 1 else 0
            }
            val to = if (type == ChangeType.VOTE) (if (from == way) 0 else way) else 1 - from
            val path = one.path
            run(one, type) {
                val ended = live.actions.press(pass, Change(type.kind(id), from, to), id, path) { one.step = it }
                if (!live.actions.holds(pass)) return@run
                if (ended.outcome == Outcome.EXPIRED && (!live.actions.visible(pass) || one.path != path)) return@run
                when (ended.outcome) {
                    Outcome.DONE -> apply(one, type, to, adjustScore = true)
                    Outcome.SAME -> apply(one, type, to)
                    Outcome.CHANGED -> ended.now?.let { apply(one, type, it) }
                    else -> Unit
                }
                when (ended.outcome) {
                    Outcome.EXPIRED -> one.notice = "The check timed out. Nothing was sent."
                    Outcome.CHANGED -> one.notice = "The status changed on Reddit. Check the item before choosing again."
                    Outcome.HELD -> one.notice = ended.message
                    Outcome.ABSENT -> one.notice = ended.message.ifEmpty { "This control isn’t available." } + " Nothing was sent."
                    Outcome.FAILED -> one.notice = ended.message.ifEmpty { "Couldn’t make this change. Check the item’s status." }
                    else -> Unit
                }
                one.checkSaved = type == ChangeType.SAVE && one.notice != null
                if (!live.actions.visible(pass) || one.path != path) return@run
                when (ended.outcome) {
                    Outcome.EXPIRED -> app.tell("The check timed out. Nothing was sent.")
                    Outcome.DONE, Outcome.SAME -> when (type) {
                        ChangeType.SAVE -> if (one.saved) {
                            app.tell("Saved", "See saved", Icons.BookmarkFill) {
                                live.account.self?.let { app.open(ProfileScreen(it.name, Part.SAVED)) }
                            }
                        } else app.tell("Removed from saved")
                        ChangeType.FOLLOW -> app.tell(if (one.followed) "Following replies" else "Stopped following replies")
                        ChangeType.VOTE -> if (ended.outcome == Outcome.SAME) app.tell(type.description(to))
                    }
                    Outcome.CHANGED, Outcome.HELD -> Unit
                    Outcome.ABSENT, Outcome.FAILED -> if (type == ChangeType.SAVE) {
                        if (ended.noChoice && POST.matches(id) && uncertain(id) == null)
                            one.refused = Held.Refusal(pass.owner, path, to)
                        app.tell("Couldn’t change this bookmark.", "Check status") {
                            if (live.actions.visible(pass) && one.path == path) inspectSaved(id)
                        }
                    } else offer(one, type, "Couldn’t make this change.")
                    Outcome.UNSURE -> app.tell("Reddit didn’t confirm this change.", "Check again") { check(id) }
                }
            }
        }
    }

    private fun offer(one: Held, type: ChangeType, message: String) {
        app.tell(message, "Open Reddit") { item(one.id, type.word, "Reddit") }
    }

    private fun apply(one: Held, type: ChangeType, value: Int, adjustScore: Boolean = false) {
        when (type) {
            ChangeType.VOTE -> {
                val before = one.vote
                if (adjustScore && before != null) one.score += value - before
                one.vote = value
                one.touched = true
            }
            ChangeType.SAVE -> {
                val saved = value == 1
                if (one.saved != saved) savedRevision++
                one.saved = saved
                one.removedFromSaved = !saved
            }
            ChangeType.FOLLOW -> one.followed = value == 1
        }
        one.at = System.currentTimeMillis()
    }

    private fun run(one: Held, type: ChangeType, act: suspend () -> Unit) {
        one.notice = null
        one.checkSaved = false
        one.refused = null
        one.pending = type
        one.step = Step.READING
        live.actions.go {
            try { act() } finally { one.step = null; one.pending = null }
        }
    }

    fun uncertain(id: String) = ChangeType.entries.firstOrNull { live.actions.doubt(it.target(id)) != null }

    fun check(id: String) {
        val type = uncertain(id) ?: return
        change(id, type, checkOnly = true)
    }

    /** A fresh read of the exact item. A missing or mismatched state cannot settle a change. */
    private suspend fun standing(pass: Pass, one: Held, type: ChangeType, path: String): Int? {
        val kind = type.kind(one.id)
        val reply = live.actions.check(pass) {
            live.reader.read("standing", "action" to kind, "id" to one.id, "path" to path,
                wanted = { live.actions.allowed(pass) && one.path == path })
        } ?: return null
        if (!reply.good || !live.actions.allowed(pass) || one.path != path) return null
        val state = reply.head.optJSONObject("standing") ?: return null
        if (state.optString("owner") != pass.owner || state.optString("id") != one.id ||
            state.optString("path") != path || state.optString("kind") != kind) return null
        val value = state.opt("value") as? Int ?: return null
        return value.takeIf { it in (if (type == ChangeType.VOTE) -1..1 else 0..1) }
    }

    /** A matching independent state permits review. Only explicit acknowledgement releases a lost attempt. */
    private suspend fun review(pass: Pass, one: Held, type: ChangeType, attempt: String) {
        val path = one.path
        val value = standing(pass, one, type, path)
        if (!live.actions.visible(pass) || one.path != path || live.actions.doubt(type.target(one.id)) != attempt) return
        if (!live.actions.allowed(pass)) {
            one.notice = "The check timed out. Your earlier change still needs review."
            return
        }
        if (value == null) {
            one.notice = "Couldn’t check the earlier change. It’s still unconfirmed."
            return
        }
        apply(one, type, value)
        app.ask("Review earlier change?", type.description(value) +
            " Reddit didn’t confirm the earlier tap. Mark it reviewed to allow a new change. This won’t send anything.",
            "Mark reviewed", no = "Keep pending") {
            live.actions.go {
                if (live.actions.checked(pass, type.target(one.id), attempt)) app.tell("Marked as reviewed")
                else app.tell("Couldn’t finish reviewing. Check again.")
            }
        }
    }

    /** Opens the post or comment [id] on Reddit, where the reader makes a change themselves. [word] says which, for a guest. */
    fun item(id: String, word: String, title: String) = there(word, of(id).path.ifEmpty { "/comments/${id.removePrefix("t3_")}/" }, title) { reread(id) }
    fun place(name: String, word: String, title: String) = there(word, "/r/$name/", title) {
        val tie = community(name)
        live.mine.recheck(tie.id)
        tie.forget()
        take(live.reader.read("community", "name" to name, "fresh" to true).rows)
        live.mine.stale()
    }
    fun newFeed() = there("make a custom feed", "/best/communities/1/", "New custom feed") { live.mine.stale() }
    fun human(name: String, word: String, title: String) = there(word, "/user/$name/", title) {
        person(name).forget()
        take(live.reader.read("person", "name" to name).rows)
    }
    fun there(word: String, path: String, title: String, after: suspend () -> Unit = {}) = app.member(word) { review = after; app.reveal(path, title) }

    /** The reader is back from Reddit. What they went there for is read again, because only Reddit knows what they did. */
    fun returned() { review?.let { after -> review = null; live.scope.launch { after() } } }

    /** Whether Reddit answered about the post [id]. */
    private suspend fun reread(id: String): Boolean {
        val one = of(id)
        if (POST.matches(id)) {
            one.vote = null
            val rows = live.reader.read("post", "id" to id).rows.filter { it.id == id }
            take(rows, sure = true)
            return rows.isNotEmpty()
        }
        // Comments are only read with their thread.
        (app.visits.top as? ThreadScreen)?.reload()
        return false
    }

    private companion object {
        val POST = Regex("t3_[a-z0-9]+")
        fun validPath(id: String, path: String): Boolean {
            if (readingPath(Site.ORIGIN + path) != path) return false
            val parts = path.trim('/').split('/')
            if (parts.size !in 4..6 || parts[0] !in listOf("r", "user") || parts[2] != "comments") return false
            return if (parts.size == 6) id == "t1_${parts.last()}" else id == "t3_${parts[3]}"
        }
        const val CHECK_BOOKMARK = "Check this post’s saved status."
        const val UNPROVEN = "Reddit is still checking who is signed in, so nothing was sent. Try again in a moment."
    }
}
